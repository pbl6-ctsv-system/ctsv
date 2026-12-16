package pbl6.ctsv.foundation.authz.admin;

import jakarta.servlet.http.HttpServletRequest;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import pbl6.ctsv.foundation.authz.AuthzWebAdvice.AuthzException;
import pbl6.ctsv.foundation.authz.AuthzWebAdvice.FieldError;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.ActorSession;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.AuditEntryResponse;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.AuditQuery;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.CreateGrantCommand;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.GrantDetailResponse;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.GrantSummaryResponse;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.PageResponse;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.PermissionSummaryResponse;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.RoleSummaryResponse;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.RoleTemplateResponse;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.UpdateGrantCommand;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.UserEffectivePermissionsResponse;

/** REST controller exposing the 14 3-tier authorization administration endpoints (Groups 3A, 3B, 3C). */
@RestController
@RequestMapping(AuthzAdminHttp.BASE_PATH)
@ConditionalOnProperty(name = {"ctsv.foundation.enabled", "ctsv.auth.enabled"}, havingValue = "true")
public final class AuthzAdminController {

    private static final String ROLE_TEMPLATE_ROUTE = "/vai-tro/{roleCode}/phan-he/{moduleCode}/quyen";
    private static final Set<String> CREATE_GRANT_FIELDS = Set.of(
            "userId", "roleCode", "moduleCode", "effectiveFrom", "effectiveTo", "deniedPermissionCodes", "reason",
            "confirmEmployment");
    private static final Set<String> UPDATE_GRANT_FIELDS = Set.of(
            "effectiveFrom", "effectiveTo", "clearEffectiveTo", "reason");
    private static final Set<String> REASON_ONLY_FIELDS = Set.of("reason");
    private static final Set<String> DENY_FIELDS = Set.of("deniedPermissionCodes", "reason");
    private static final Set<String> TEMPLATE_FIELDS = Set.of("permissionCodes", "reason");
    private static final Set<String> STATUS_FIELDS = Set.of("active", "reason");

    private final AuthzGrantAdminService grantService;
    private final AuthzCatalogAdminService catalogService;
    private final AuthzAdminSupport support;
    private final AuthzAdminHttp http;

    public AuthzAdminController(
            AuthzGrantAdminService grantService,
            AuthzCatalogAdminService catalogService,
            AuthzAdminSupport support) {
        this.grantService = grantService;
        this.catalogService = catalogService;
        this.support = support;
        this.http = support.http();
    }

    // -------------------------------------------------------------------------
    // Group 3A — 7 endpoints
    // -------------------------------------------------------------------------

    @GetMapping(AuthzAdminHttp.GRANTS_ROUTE)
    public PageResponse<GrantSummaryResponse> listGrants(
            HttpServletRequest request,
            @RequestParam(required = false) String userId,
            @RequestParam(required = false) String roleCode,
            @RequestParam(required = false) String moduleCode,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String profileType,
            @RequestParam(required = false) String page,
            @RequestParam(required = false) String size) {
        var actor = ActorSession.from(http.requireContext(request));
        return support.executeAuthorizedRead(actor, () -> {
            Long parsedUserId = userId == null || userId.isBlank() ? null : http.parsePositiveId(userId, "userId");
            Integer parsedPage = http.parseOptionalIntParam(page, "page");
            Integer parsedSize = http.parseOptionalIntParam(size, "size");
            return grantService.listGrantsInAuthorizedReadTx(
                    actor, parsedUserId, roleCode, moduleCode, status, keyword, profileType, parsedPage, parsedSize);
        });
    }

    @PostMapping(AuthzAdminHttp.GRANTS_ROUTE)
    public ResponseEntity<GrantDetailResponse> createGrant(
            HttpServletRequest request,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKeyHeader,
            @RequestBody(required = false) String rawBody) {
        var ctx = http.requireContext(request);
        var actor = ActorSession.from(ctx);
        support.precheckLiveRolesManage(actor);

        var idempotencyKey = http.requireIdempotencyKey(idempotencyKeyHeader);
        var json = http.parseStrictObject(rawBody, CREATE_GRANT_FIELDS);

        long targetUserId = http.parsePositiveId(http.requireTextField(json, "userId"), "userId");
        String roleCode = http.requireTextField(json, "roleCode");
        String moduleCode = http.requireTextField(json, "moduleCode");
        Instant effectiveFrom = http.parseInstant(http.requireTextField(json, "effectiveFrom"), "effectiveFrom");
        String effectiveToRaw = http.optionalTextField(json, "effectiveTo");
        Instant effectiveTo = effectiveToRaw == null ? null : http.parseInstant(effectiveToRaw, "effectiveTo");
        List<String> denied = http.parseStringListField(json, "deniedPermissionCodes", false);
        String reason = http.requireTextField(json, "reason");
        boolean confirmEmployment = json.has("confirmEmployment") && http.requireBooleanField(json, "confirmEmployment");

        var cmd = new CreateGrantCommand(targetUserId, roleCode, moduleCode, effectiveFrom, effectiveTo, denied, reason,
                confirmEmployment);
        return http.toResponse(ctx, grantService.createGrant(actor, idempotencyKey, cmd));
    }

    @GetMapping(AuthzAdminHttp.GRANTS_ROUTE + "/{grantId}")
    public ResponseEntity<GrantDetailResponse> getGrant(
            HttpServletRequest request, @PathVariable String grantId) {
        var ctx = http.requireContext(request);
        var actor = ActorSession.from(ctx);
        var result = support.executeAuthorizedRead(actor, () -> {
            long id = http.parsePositiveId(grantId, "grantId");
            return grantService.getGrantInAuthorizedReadTx(actor, id);
        });
        return http.toResponse(ctx, result);
    }

    @PatchMapping(AuthzAdminHttp.GRANTS_ROUTE + "/{grantId}")
    public ResponseEntity<GrantDetailResponse> updateGrant(
            HttpServletRequest request,
            @PathVariable String grantId,
            @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @RequestBody(required = false) String rawBody) {
        var ctx = http.requireContext(request);
        var actor = ActorSession.from(ctx);
        support.precheckLiveRolesManage(actor);

        String validIfMatch = http.requireStrongIfMatch(ifMatch);
        long id = http.parsePositiveId(grantId, "grantId");
        var json = http.parseStrictObject(rawBody, UPDATE_GRANT_FIELDS);

        boolean hasFrom = json.has("effectiveFrom");
        Instant from = hasFrom ? http.parseInstant(http.requireTextField(json, "effectiveFrom"), "effectiveFrom") : null;
        boolean clearTo = Boolean.TRUE.equals(http.optionalBooleanField(json, "clearEffectiveTo"));
        boolean hasToKey = json.has("effectiveTo");
        if (hasToKey && json.get("effectiveTo").isNull() && !clearTo) {
            throw AuthzException.validation(
                    "Để xóa ngày kết thúc hiệu lực, bắt buộc gửi clearEffectiveTo=true.",
                    List.of(new FieldError("effectiveTo", "Không chấp nhận effectiveTo=null khi thiếu clearEffectiveTo=true.", "VALIDATION_ERROR")));
        }
        boolean hasTo = hasToKey && !json.get("effectiveTo").isNull();
        Instant to = hasTo ? http.parseInstant(http.requireTextField(json, "effectiveTo"), "effectiveTo") : null;
        String reason = http.requireTextField(json, "reason");

        var cmd = new UpdateGrantCommand(hasFrom, from, hasTo, to, clearTo, reason);
        return http.toResponse(ctx, grantService.updateGrant(actor, id, validIfMatch, cmd));
    }

    @PostMapping(AuthzAdminHttp.GRANTS_ROUTE + "/{grantId}/thu-hoi")
    public ResponseEntity<GrantDetailResponse> revokeGrant(
            HttpServletRequest request,
            @PathVariable String grantId,
            @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @RequestBody(required = false) String rawBody) {
        var ctx = http.requireContext(request);
        var actor = ActorSession.from(ctx);
        support.precheckLiveRolesManage(actor);

        String validIfMatch = http.requireStrongIfMatch(ifMatch);
        long id = http.parsePositiveId(grantId, "grantId");
        var json = http.parseStrictObject(rawBody, REASON_ONLY_FIELDS);
        String reason = http.requireTextField(json, "reason");
        return http.toResponse(ctx, grantService.revokeGrant(actor, id, validIfMatch, reason));
    }

    @PutMapping(AuthzAdminHttp.GRANTS_ROUTE + "/{grantId}/ngoai-le-chan")
    public ResponseEntity<GrantDetailResponse> updateDeniedPermissions(
            HttpServletRequest request,
            @PathVariable String grantId,
            @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @RequestBody(required = false) String rawBody) {
        var ctx = http.requireContext(request);
        var actor = ActorSession.from(ctx);
        support.precheckLiveRolesManage(actor);

        String validIfMatch = http.requireStrongIfMatch(ifMatch);
        long id = http.parsePositiveId(grantId, "grantId");
        var json = http.parseStrictObject(rawBody, DENY_FIELDS);
        List<String> denied = http.parseStringListField(json, "deniedPermissionCodes", true);
        String reason = http.requireTextField(json, "reason");
        return http.toResponse(ctx, grantService.updateDeniedPermissions(actor, id, validIfMatch, denied, reason));
    }

    @GetMapping(AuthzAdminHttp.IDENTITIES_ROUTE + "/{userId}/hieu-luc")
    public UserEffectivePermissionsResponse getUserEffectivePermissions(
            HttpServletRequest request, @PathVariable String userId) {
        var actor = ActorSession.from(http.requireContext(request));
        return support.executeAuthorizedRead(actor, () -> {
            long targetUserId = http.parsePositiveId(userId, "userId");
            return grantService.getUserEffectivePermissionsInAuthorizedReadTx(actor, targetUserId);
        });
    }

    // -------------------------------------------------------------------------
    // Group 3B — 3 endpoints
    // -------------------------------------------------------------------------

    @GetMapping("/vai-tro")
    public List<RoleSummaryResponse> listRoles(HttpServletRequest request,
            @RequestParam(required = false) String includeTemplates) {
        var actor = ActorSession.from(http.requireContext(request));
        return support.executeAuthorizedRead(actor, () -> catalogService.listRolesInAuthorizedReadTx(
                Boolean.TRUE.equals(http.parseOptionalBooleanParam(includeTemplates, "includeTemplates"))));
    }

    @GetMapping(ROLE_TEMPLATE_ROUTE)
    public ResponseEntity<RoleTemplateResponse> getRoleTemplate(
            HttpServletRequest request,
            @PathVariable String roleCode,
            @PathVariable String moduleCode) {
        var ctx = http.requireContext(request);
        var actor = ActorSession.from(ctx);
        return http.toResponse(ctx, catalogService.getRoleTemplate(actor, roleCode, moduleCode));
    }

    @PutMapping(ROLE_TEMPLATE_ROUTE)
    public ResponseEntity<RoleTemplateResponse> updateRoleTemplate(
            HttpServletRequest request,
            @PathVariable String roleCode,
            @PathVariable String moduleCode,
            @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @RequestBody(required = false) String rawBody) {
        var ctx = http.requireContext(request);
        var actor = ActorSession.from(ctx);
        support.precheckLiveRolesManage(actor);

        String validIfMatch = http.requireStrongIfMatch(ifMatch);
        var json = http.parseStrictObject(rawBody, TEMPLATE_FIELDS);
        List<String> permissionCodes = http.parseStringListField(json, "permissionCodes", true);
        String reason = http.requireTextField(json, "reason");
        return http.toResponse(
                ctx, catalogService.updateRoleTemplate(actor, roleCode, moduleCode, validIfMatch, permissionCodes, reason));
    }

    // -------------------------------------------------------------------------
    // Group 3C — 4 endpoints
    // -------------------------------------------------------------------------

    @GetMapping("/quyen")
    public List<PermissionSummaryResponse> listPermissions(
            HttpServletRequest request,
            @RequestParam(required = false) String moduleCode,
            @RequestParam(required = false) String applicableModuleCode,
            @RequestParam(required = false) String requiredScope,
            @RequestParam(required = false) String active) {
        var actor = ActorSession.from(http.requireContext(request));
        return support.executeAuthorizedRead(actor, () -> {
            Boolean parsedActive = http.parseOptionalBooleanParam(active, "active");
            return catalogService.listPermissionsInAuthorizedReadTx(
                    moduleCode, applicableModuleCode, requiredScope, parsedActive);
        });
    }

    @PatchMapping("/vai-tro/{roleCode}/trang-thai")
    public ResponseEntity<RoleSummaryResponse> updateRoleStatus(
            HttpServletRequest request,
            @PathVariable String roleCode,
            @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @RequestBody(required = false) String rawBody) {
        var ctx = http.requireContext(request);
        var actor = ActorSession.from(ctx);
        support.precheckLiveRolesManage(actor);

        String validIfMatch = http.requireStrongIfMatch(ifMatch);
        var json = http.parseStrictObject(rawBody, STATUS_FIELDS);
        Boolean active = http.optionalBooleanField(json, "active");
        String reason = http.requireTextField(json, "reason");
        return http.toResponse(ctx, catalogService.updateRoleStatus(actor, roleCode, validIfMatch, active, reason));
    }

    @PatchMapping("/quyen/{permissionCode}/trang-thai")
    public ResponseEntity<PermissionSummaryResponse> updatePermissionStatus(
            HttpServletRequest request,
            @PathVariable String permissionCode,
            @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @RequestBody(required = false) String rawBody) {
        var ctx = http.requireContext(request);
        var actor = ActorSession.from(ctx);
        support.precheckLiveRolesManage(actor);

        String validIfMatch = http.requireStrongIfMatch(ifMatch);
        var json = http.parseStrictObject(rawBody, STATUS_FIELDS);
        Boolean active = http.optionalBooleanField(json, "active");
        String reason = http.requireTextField(json, "reason");
        return http.toResponse(
                ctx, catalogService.updatePermissionStatus(actor, permissionCode, validIfMatch, active, reason));
    }

    @GetMapping("/nhat-ky")
    public PageResponse<AuditEntryResponse> listAuditLogs(
            HttpServletRequest request,
            @RequestParam(required = false) String actorUserId,
            @RequestParam(required = false) String targetType,
            @RequestParam(required = false) String targetId,
            @RequestParam(required = false) String action,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String from,
            @RequestParam(required = false) String to,
            @RequestParam(required = false) String page,
            @RequestParam(required = false) String size) {
        var actor = ActorSession.from(http.requireContext(request));
        return support.executeAuthorizedRead(actor, () -> {
            Long parsedActor = actorUserId == null || actorUserId.isBlank()
                    ? null
                    : http.parsePositiveId(actorUserId, "actorUserId");
            Instant parsedFrom = from == null || from.isBlank() ? null : http.parseInstant(from, "from");
            Instant parsedTo = to == null || to.isBlank() ? null : http.parseInstant(to, "to");
            Integer parsedPage = http.parseOptionalIntParam(page, "page");
            Integer parsedSize = http.parseOptionalIntParam(size, "size");
            var query = new AuditQuery(parsedActor, targetType, targetId, action, keyword,
                    parsedFrom, parsedTo, parsedPage, parsedSize);
            return catalogService.listAuditLogsInAuthorizedReadTx(actor, query);
        });
    }
}
