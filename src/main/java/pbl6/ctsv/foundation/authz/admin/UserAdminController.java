package pbl6.ctsv.foundation.authz.admin;

import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpHeaders;
import org.springframework.http.InvalidMediaTypeException;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.ActorSession;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.HasNextPageResponse;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.ProfileAttachment;
import pbl6.ctsv.foundation.authz.admin.UserAdminDtos.BatchItem;
import pbl6.ctsv.foundation.authz.admin.UserAdminDtos.BatchResult;
import pbl6.ctsv.foundation.authz.admin.UserAdminDtos.Complete;
import pbl6.ctsv.foundation.authz.admin.UserAdminDtos.Create;
import pbl6.ctsv.foundation.authz.admin.UserAdminDtos.FilterOption;
import pbl6.ctsv.foundation.authz.admin.UserAdminDtos.FilterQuery;
import pbl6.ctsv.foundation.authz.admin.UserAdminDtos.Page;
import pbl6.ctsv.foundation.authz.admin.UserAdminDtos.PreviewResponse;
import pbl6.ctsv.foundation.authz.admin.UserAdminDtos.Query;
import pbl6.ctsv.foundation.authz.admin.UserAdminDtos.Reconciled;

import static pbl6.ctsv.foundation.authz.admin.UserAdminDtos.STATUSES;
import static pbl6.ctsv.foundation.authz.admin.UserAdminDtos.TABS;
import static pbl6.ctsv.foundation.authz.admin.UserAdminDtos.invalid;

@RestController
@RequestMapping(AuthzAdminHttp.USERS_PATH)
@ConditionalOnProperty(name = { "ctsv.foundation.enabled", "ctsv.auth.enabled" }, havingValue = "true")
public final class UserAdminController {
    private static final Pattern STRONG_ETAG_PATTERN = Pattern.compile("\"[a-zA-Z0-9_-]{43}\"");

    private final UserAdminService service;
    private final UserBatchService batch;
    private final AuthzAdminHttp http;

    public UserAdminController(UserAdminService service) {
        this.service = service;
        this.batch = new UserBatchService(service);
        this.http = service.http;
    }

    private ActorSession authorize(HttpServletRequest request) {
        var actor = ActorSession.from(http.requireContext(request));
        service.support.precheckLivePlatformPermission(actor, AuthzAdminSupport.USERS_MANAGE_PERMISSION);
        if (request.getQueryString() != null || !request.getParameterMap().isEmpty()) {
            throw invalid("query");
        }
        return actor;
    }

    // Reading directly keeps credentials out of Spring's request-body debug/trace formatter.
    private ObjectNode body(HttpServletRequest request, Set<String> fields) {
        final int limit = 1024 * 1024;
        if (request.getContentLengthLong() > limit) {
            throw invalid("body");
        }
        byte[] raw = null;
        try {
            String encoding = request.getHeader("Content-Encoding");
            if (encoding != null && !"identity".equalsIgnoreCase(encoding)) {
                throw invalid("body");
            }
            if (request.getContentType() == null) {
                throw invalid("body");
            }
            var media = MediaType.parseMediaType(request.getContentType());
            if (!MediaType.APPLICATION_JSON.includes(media)) {
                throw invalid("body");
            }
            raw = request.getInputStream().readNBytes(limit + 1);
            if (raw.length > limit) {
                throw invalid("body");
            }
            var json = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(raw));
            return http.parseStrictObject(json.toString(), fields);
        } catch (IOException | InvalidMediaTypeException invalidBody) {
            throw invalid("body");
        } finally {
            if (raw != null) {
                Arrays.fill(raw, (byte) 0);
            }
        }
    }

    @GetMapping
    public Page list(HttpServletRequest request) {
        var actor = ActorSession.from(http.requireContext(request));
        service.support.precheckLivePlatformPermission(actor, AuthzAdminSupport.USERS_MANAGE_PERMISSION);
        var params = parameters(request);
        int page = http.parsePage(http.parseOptionalIntParam(params.remove("page"), "page"));
        int size = http.parseSize(http.parseOptionalIntParam(params.remove("size"), "size"));
        return service.list(actor, query(params.remove("tab"), params, page, size));
    }

    private Map<String, String> parameters(HttpServletRequest request) {
        Map<String, String> params = new HashMap<>();
        request.getParameterMap().forEach((key, values) -> {
            if (values.length != 1) {
                throw invalid(key);
            }
            params.put(key, values[0]);
        });
        return params;
    }

    @GetMapping("/bo-loc")
    public HasNextPageResponse<FilterOption> filters(HttpServletRequest request) {
        var actor = ActorSession.from(http.requireContext(request));
        service.support.precheckLivePlatformPermission(actor, AuthzAdminSupport.USERS_MANAGE_PERMISSION);
        var params = parameters(request);
        var kind = choice(params, "kind", List.of("classes", "units", "cohorts"));
        if (kind == null) {
            throw invalid("kind");
        }
        var id = id(params, "id");
        var allowed = new HashSet<>(id == null ? Set.of("kind", "keyword", "page", "size") : Set.of("kind", "id"));
        if ("classes".equals(kind)) {
            allowed.add("facultyId");
        }
        if (!allowed.containsAll(params.keySet())) {
            throw invalid("query");
        }
        String keyword = keyword(params);
        int page = http.parsePage(http.parseOptionalIntParam(params.get("page"), "page"));
        int size = http.parseSize(http.parseOptionalIntParam(params.get("size"), "size"));
        return service.filters(actor, new FilterQuery(kind, id, id(params, "facultyId"), keyword, page, size));
    }

    Query query(String tab, Map<String, String> filters, int page, int size) {
        if (tab == null || !TABS.contains(tab) && !"accounts".equals(tab)) {
            throw invalid("tab");
        }
        var allowed = new HashSet<>(Set.of("keyword", "status"));
        switch (tab) {
        case "student" -> allowed.addAll(Set.of("classId", "facultyId", "cohortId", "studyStatus"));
        case "staff" -> allowed.addAll(Set.of("unitId", "employmentStatus"));
        case "system" -> allowed.add("accountType");
        case "accounts" -> {
            allowed.add("profileType");
            if ("NO_ACCOUNT".equals(filters.get("status"))) {
                throw invalid("status");
            }
        }
        }
        for (var key : filters.keySet()) {
            if (!allowed.contains(key)) {
                throw invalid(key);
            }
        }
        String keyword = keyword(filters);
        return new Query(tab, keyword == null ? null : keyword.strip(), choice(filters, "status", STATUSES),
                id(filters, "classId"), id(filters, "facultyId"), id(filters, "cohortId"),
                choice(filters, "studyStatus", List.of("STUDYING", "UNKNOWN")), id(filters, "unitId"),
                choice(filters, "employmentStatus", List.of("WORKING", "EXCLUDED", "UNKNOWN")),
                choice(filters, "accountType", List.of("STANDARD", "AUTH_ADMIN")),
                choice(filters, "profileType", List.of("student", "staff", "system")), page, size);
    }

    private String keyword(Map<String, String> params) {
        String value = params.get("keyword");
        if (value != null && value.length() > 512) {
            throw invalid("keyword");
        }
        return value;
    }

    private Long id(Map<String, String> params, String name) {
        return params.containsKey(name) ? http.parsePositiveId(params.get(name), name) : null;
    }

    private String choice(Map<String, String> params, String name, List<String> choices) {
        String value = params.get(name);
        if (value != null && !choices.contains(value)) {
            throw invalid(name);
        }
        return value;
    }

    @GetMapping(AuthzAdminHttp.ACCOUNTS_ROUTE + "/{accountId}")
    public ResponseEntity<Map<String, Object>> detail(HttpServletRequest request, @PathVariable String accountId) {
        var ctx = http.requireContext(request);
        var actor = ActorSession.from(ctx);
        var result = service.support.executeUserRead(actor, () -> {
            if (request.getQueryString() != null || !request.getParameterMap().isEmpty()) {
                throw invalid("query");
            }
            return service.detailInAuthorizedReadTx(actor, http.parseUuid(accountId, "accountId"));
        });
        return http.toResponse(ctx, result);
    }

    @PostMapping(AuthzAdminHttp.ACCOUNTS_ROUTE)
    public ResponseEntity<Map<String, Object>> create(HttpServletRequest request) {
        var actor = authorize(request);
        var key = http.requireIdempotencyKey(request.getHeader("Idempotency-Key"));
        var json = body(request,
                Set.of("tab", "profileId", "username", "fullName", "email", "initialPassword", "reason"));
        String tab = http.requireTextField(json, "tab");
        if (!TABS.contains(tab)) {
            throw invalid("tab");
        }
        boolean system = tab.equals("system");
        if (system && json.has("profileId") || !system && (json.has("username") || json.has("fullName"))) {
            throw invalid("tab");
        }
        var command = new Create(tab,
                system ? null : http.parsePositiveId(http.requireTextField(json, "profileId"), "profileId"),
                system ? http.requireTextField(json, "username") : null,
                system ? http.requireTextField(json, "fullName") : null, http.optionalTextField(json, "email"),
                http.requireTextField(json, "initialPassword"), http.requireTextField(json, "reason"));
        return http.toResponse(http.requireContext(request), service.create(actor, key, command));
    }

    @PostMapping(AuthzAdminHttp.ACCOUNTS_ROUTE + "/{accountId}/hoan-tat")
    public ResponseEntity<Map<String, Object>> complete(HttpServletRequest request, @PathVariable String accountId) {
        var actor = authorize(request);
        String tag = http.requireStrongIfMatch(request.getHeader(HttpHeaders.IF_MATCH));
        ObjectNode json = body(request, Set.of("profiles", "fullName", "email", "reason"));
        var profiles = json.path("profiles");
        if (!profiles.isArray() || profiles.size() > 2) {
            throw invalid("profiles");
        }
        var attachments = new ArrayList<ProfileAttachment>();
        for (var item : profiles) {
            if (!(item instanceof ObjectNode p) || p.size() != 2) {
                throw invalid("profiles");
            }
            attachments.add(new ProfileAttachment(http.requireTextField(p, "profileType"),
                    http.parsePositiveId(http.requireTextField(p, "profileId"), "profileId")));
        }
        var command = new Complete(attachments, http.optionalTextField(json, "fullName"),
                http.optionalTextField(json, "email"), http.requireTextField(json, "reason"));
        return http.toResponse(http.requireContext(request),
                service.complete(actor, http.parseUuid(accountId, "accountId"), tag, command));
    }

    @PutMapping(AuthzAdminHttp.ACCOUNTS_ROUTE + "/{accountId}/trang-thai")
    public ResponseEntity<Map<String, Object>> status(HttpServletRequest request, @PathVariable String accountId) {
        var actor = authorize(request);
        String tag = http.requireStrongIfMatch(request.getHeader(HttpHeaders.IF_MATCH));
        var json = body(request, Set.of("active", "reason"));
        return http.toResponse(http.requireContext(request),
                service.setActive(actor, http.parseUuid(accountId, "accountId"), tag,
                        http.requireBooleanField(json, "active"), http.requireTextField(json, "reason")));
    }

    @PutMapping(AuthzAdminHttp.ACCOUNTS_ROUTE + "/{accountId}/mat-khau")
    public ResponseEntity<Void> reset(HttpServletRequest request, @PathVariable String accountId) {
        var actor = authorize(request);
        String tag = http.requireStrongIfMatch(request.getHeader(HttpHeaders.IF_MATCH));
        var json = body(request, Set.of("newPassword", "reason"));
        service.reset(actor, http.parseUuid(accountId, "accountId"), tag, http.requireTextField(json, "newPassword"),
                http.requireTextField(json, "reason"));
        return ResponseEntity.noContent().build();
    }

    private String profileTab(ObjectNode input) {
        String tab = http.requireTextField(input, "tab");
        if (!Set.of("student", "staff").contains(tab)) {
            throw invalid("tab");
        }
        return tab;
    }

    private String mode(ObjectNode input) {
        String mode = http.requireTextField(input, "passwordMode");
        if (!Set.of("SHARED", "PROFILE_CODE").contains(mode)) {
            throw invalid("passwordMode");
        }
        return mode;
    }

    private Integer pageValue(ObjectNode input, String field) {
        if (!input.has(field)) {
            return null;
        }
        var number = input.get(field);
        if (!number.isIntegralNumber() || !number.canConvertToInt()) {
            throw invalid(field);
        }
        return number.intValue();
    }

    @PostMapping(AuthzAdminHttp.BATCH_ROUTE + "/xem-truoc")
    public PreviewResponse preview(HttpServletRequest request) {
        var actor = authorize(request);
        var json = body(request, Set.of("tab", "passwordMode", "selection", "page", "size", "format"));
        boolean compact = json.has("format");
        if (compact && (!"compact".equals(json.path("format").textValue()) || json.has("page") || json.has("size"))) {
            throw invalid("format");
        }
        String tab = profileTab(json);
        String mode = mode(json);
        if (!(json.get("selection") instanceof ObjectNode selection) || selection.size() != 1) {
            throw invalid("selection");
        }
        Map<String, String> filters = new HashMap<>();
        var selected = new HashSet<Long>();
        if (selection.get("filters") instanceof ObjectNode values) {
            values.fields().forEachRemaining(item -> {
                if (!item.getValue().isTextual()) {
                    throw invalid(item.getKey());
                }
                filters.put(item.getKey(), item.getValue().asText());
            });
        } else if (selection.path("profileIds").isArray() && !selection.path("profileIds").isEmpty()) {
            for (var id : selection.get("profileIds")) {
                if (!id.isTextual()) {
                    throw invalid("profileIds");
                }
                selected.add(http.parsePositiveId(id.asText(), "profileIds"));
            }
        } else {
            throw invalid("selection");
        }
        var q = query(tab, filters, http.parsePage(pageValue(json, "page")), http.parseSize(pageValue(json, "size")));
        return compact ? batch.compactPreview(actor, q, selected, mode) : batch.preview(actor, q, selected, mode);
    }

    private List<BatchItem> items(ObjectNode input, boolean writing) {
        var array = input.path("items");
        if (!array.isArray() || array.size() < 1 || array.size() > 100) {
            throw invalid("items");
        }
        var keys = new HashSet<UUID>();
        var profiles = new HashSet<Long>();
        var result = new ArrayList<BatchItem>();
        for (var element : array) {
            if (!(element instanceof ObjectNode item) || item.size() != (writing ? 3 : 2)) {
                throw invalid("items");
            }
            String key = http.requireTextField(item, "requestId");
            UUID id = http.requireBatchRequestId(key);
            long profileId = http.parsePositiveId(http.requireTextField(item, "profileId"), "profileId");
            if (!keys.add(id) || !profiles.add(profileId)) {
                throw invalid("items");
            }
            String etag = writing ? http.requireTextField(item, "etag") : null;
            if (writing && !STRONG_ETAG_PATTERN.matcher(etag).matches()) {
                throw invalid("etag");
            }
            result.add(new BatchItem(id, profileId, etag));
        }
        return List.copyOf(result);
    }

    @PostMapping(AuthzAdminHttp.BATCH_ROUTE)
    public BatchResult createBatch(HttpServletRequest request) {
        var actor = authorize(request);
        var json = body(request, Set.of("tab", "items", "passwordMode", "sharedPassword", "reason"));
        String mode = mode(json);
        if (mode.equals("SHARED") != json.has("sharedPassword")) {
            throw invalid("sharedPassword");
        }
        return batch.create(actor, profileTab(json), items(json, true), mode,
                mode.equals("SHARED") ? http.requireTextField(json, "sharedPassword") : null,
                http.requireTextField(json, "reason"));
    }

    @PostMapping(AuthzAdminHttp.BATCH_ROUTE + "/doi-chieu")
    public Map<String, List<Reconciled>> reconcile(HttpServletRequest request) {
        var actor = authorize(request);
        var json = body(request, Set.of("tab", "items"));
        return batch.reconcile(actor, profileTab(json), items(json, false));
    }
}
