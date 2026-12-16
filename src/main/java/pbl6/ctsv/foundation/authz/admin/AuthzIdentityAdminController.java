package pbl6.ctsv.foundation.authz.admin;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.servlet.http.HttpServletRequest;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import pbl6.ctsv.foundation.authz.AuthzWebAdvice.AuthzException;
import pbl6.ctsv.foundation.authz.AuthzWebAdvice.FieldError;
import pbl6.ctsv.foundation.authz.PermissionResolver;
import pbl6.ctsv.foundation.authz.PermissionResolver.GrantModuleCode;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.ActiveGrantFilter;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.ActorSession;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.CreateIdentityCommand;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.HasNextPageResponse;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.IdentityDetailResponse;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.IdentitySummaryResponse;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.PageResponse;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.ProfileAttachment;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.UnactivatedAccountResponse;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.UnboundProfileResponse;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.UpdateIdentityCommand;
import pbl6.ctsv.foundation.authz.admin.GrantRecipientRule.PickerScope;

/** REST controller exposing the 6 L1A identity and User Picker endpoints (§5.4). */
@RestController
@RequestMapping(AuthzAdminHttp.BASE_PATH)
@ConditionalOnProperty(name = {"ctsv.foundation.enabled", "ctsv.auth.enabled"}, havingValue = "true")
public final class AuthzIdentityAdminController {

    private static final Set<String> CREATE_IDENTITY_FIELDS =
            Set.of("accountId", "fullName", "email", "profiles", "reason");
    private static final Set<String> UPDATE_IDENTITY_FIELDS =
            Set.of("fullName", "email", "active", "profiles", "reason");
    private static final Set<String> PROFILE_ATTACHMENT_FIELDS = Set.of("profileType", "profileId");
    private static final Set<String> DIRECT_ROLES = Set.of(
            PermissionResolver.ADMIN_ROLE_CODE, "pho_hieu_truong", "pho_truong_phong", "cv_ctsv");

    private final AuthzIdentityAdminService identityService;
    private final AuthzAdminSupport support;
    private final AuthzAdminHttp http;

    public AuthzIdentityAdminController(AuthzIdentityAdminService identityService, AuthzAdminSupport support) {
        this.identityService = identityService;
        this.support = support;
        this.http = support.http();
    }

    @GetMapping(AuthzAdminHttp.IDENTITIES_ROUTE)
    public PageResponse<IdentitySummaryResponse> listIdentities(
            HttpServletRequest request,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String active,
            @RequestParam(required = false) String profileType,
            @RequestParam(required = false) String page,
            @RequestParam(required = false) String size,
            @RequestParam(required = false) String roleCode,
            @RequestParam(required = false) String moduleCode,
            @RequestParam(required = false) String userId,
            @RequestParam(required = false) String grantRoleCode,
            @RequestParam(required = false) String grantModuleCode,
            @RequestParam(required = false) String hasActiveGrant) {
        var actor = ActorSession.from(http.requireContext(request));
        if (roleCode == null && moduleCode == null && userId == null) {
            return support.executeAuthorizedRead(actor,
                    () -> listIdentitiesInReadTx(actor, keyword, active, profileType, page, size, null,
                            parseActiveGrantFilter(grantRoleCode, grantModuleCode, hasActiveGrant)));
        }

        support.precheckLiveRolesManage(actor);
        if (grantRoleCode != null || grantModuleCode != null || hasActiveGrant != null) {
            throw AuthzException.validation("Không kết hợp bộ lọc lượt cấp với bộ lọc ứng viên.",
                    List.of(new FieldError("roleCode", "Chỉ dùng một nhóm bộ lọc.", "VALIDATION_ERROR")));
        }
        var module = http.parseOptionalModule(moduleCode, "moduleCode");
        var rule = GrantRecipientRule.forGrant(roleCode == null ? null : roleCode.trim(), module);
        if (rule == null) {
            throw AuthzException.validation("Bộ lọc ứng viên cần vai trò và phân hệ được hỗ trợ.",
                    List.of(new FieldError("roleCode", "Chọn Chuyên viên CTSV hoặc Phó Trưởng phòng CTSV.", "VALIDATION_ERROR"),
                            new FieldError("moduleCode", "Chọn ĐRL hoặc Học bổng.", "VALIDATION_ERROR")));
        }
        Long targetId = userId == null ? null : http.parsePositiveId(userId, "userId");
        return support.executeInReadTx(() -> {
            var source = support.source(GrantRecipientRule.SOURCE_RESOURCES);
            support.requireLiveRolesManageForRead(actor);
            return listIdentitiesInReadTx(actor, keyword, active, profileType, page, size,
                    new PickerScope(rule, source.sourceId(), targetId), null);
        });
    }

    private ActiveGrantFilter parseActiveGrantFilter(String roleCode, String moduleCode, String hasActiveGrant) {
        String role = roleCode == null || roleCode.isBlank() ? null : roleCode.trim();
        var module = http.parseOptionalModule(moduleCode, "grantModuleCode");
        var required = http.parseOptionalBooleanParam(hasActiveGrant, "hasActiveGrant");
        if (role == null && module == null && required == null) {
            return null;
        }
        if (role != null && !DIRECT_ROLES.contains(role)) {
            throw AuthzException.validation("Vai trò không thể được cấp trực tiếp.",
                    List.of(new FieldError("grantRoleCode", "Chọn vai trò gán trực tiếp.", "VALIDATION_ERROR")));
        }
        if (role != null && module != null
                && PermissionResolver.ADMIN_ROLE_CODE.equals(role) != (module == GrantModuleCode.CTSV)) {
            throw AuthzException.validation("Vai trò và phân hệ không tương thích.",
                    List.of(new FieldError("grantModuleCode", "Chọn phân hệ phù hợp với vai trò.", "VALIDATION_ERROR")));
        }
        return new ActiveGrantFilter(role, module, !Boolean.FALSE.equals(required));
    }

    private PageResponse<IdentitySummaryResponse> listIdentitiesInReadTx(ActorSession actor, String keyword,
            String active, String profileType, String page, String size, PickerScope scope, ActiveGrantFilter grants) {
        Boolean parsedActive = http.parseOptionalBooleanParam(active, "active");
        Integer parsedPage = http.parseOptionalIntParam(page, "page");
        Integer parsedSize = http.parseOptionalIntParam(size, "size");
        return identityService.listIdentitiesInAuthorizedReadTx(
                actor, keyword, parsedActive, profileType, parsedPage, parsedSize, scope, grants);
    }

    @GetMapping(AuthzAdminHttp.IDENTITIES_ROUTE + "/{userId}")
    public ResponseEntity<IdentityDetailResponse> getIdentity(
            HttpServletRequest request, @PathVariable String userId) {
        var ctx = http.requireContext(request);
        var actor = ActorSession.from(ctx);
        var result = support.executeUserRead(actor, () -> {
            long id = http.parsePositiveId(userId, "userId");
            return identityService.getIdentityInAuthorizedReadTx(id);
        });
        return http.toResponse(ctx, result);
    }

    @GetMapping("/tai-khoan-chua-kich-hoat")
    public HasNextPageResponse<UnactivatedAccountResponse> listUnactivatedAccounts(
            HttpServletRequest request,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String page,
            @RequestParam(required = false) String size) {
        var actor = ActorSession.from(http.requireContext(request));
        return support.executeUserRead(actor, () -> {
            Integer parsedPage = http.parseOptionalIntParam(page, "page");
            Integer parsedSize = http.parseOptionalIntParam(size, "size");
            return identityService.listUnactivatedAccountsInAuthorizedReadTx(keyword, parsedPage, parsedSize);
        });
    }

    @GetMapping("/ho-so-chua-gan")
    public PageResponse<UnboundProfileResponse> listUnboundProfiles(
            HttpServletRequest request,
            @RequestParam(required = false) String accountId,
            @RequestParam(required = false) String profileType,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String page,
            @RequestParam(required = false) String size) {
        var actor = ActorSession.from(http.requireContext(request));
        support.precheckLivePlatformPermission(actor, AuthzAdminSupport.USERS_MANAGE_PERMISSION);
        return identityService.listUnboundProfiles(actor, http.parseUuid(accountId, "accountId"), profileType, keyword,
                http.parseOptionalIntParam(page, "page"), http.parseOptionalIntParam(size, "size"));
    }

    @PostMapping(AuthzAdminHttp.IDENTITIES_ROUTE)
    public ResponseEntity<IdentityDetailResponse> createIdentity(
            HttpServletRequest request,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKeyHeader,
            @RequestBody(required = false) String rawBody) {
        var ctx = http.requireContext(request);
        var actor = ActorSession.from(ctx);
        support.precheckLivePlatformPermission(actor, AuthzAdminSupport.USERS_MANAGE_PERMISSION);

        var idempotencyKey = http.requireIdempotencyKey(idempotencyKeyHeader);
        var json = http.parseStrictObject(rawBody, CREATE_IDENTITY_FIELDS);

        String accountId = http.requireTextField(json, "accountId");
        String fullName = http.requireTextField(json, "fullName");
        String email = http.optionalTextField(json, "email");
        List<ProfileAttachment> profiles = parseProfilesArray(json);
        String reason = http.requireTextField(json, "reason");

        var cmd = new CreateIdentityCommand(accountId, fullName, email, profiles, reason);
        return http.toResponse(ctx, identityService.createIdentity(actor, idempotencyKey, cmd));
    }

    @PatchMapping(AuthzAdminHttp.IDENTITIES_ROUTE + "/{userId}")
    public ResponseEntity<IdentityDetailResponse> updateIdentity(
            HttpServletRequest request,
            @PathVariable String userId,
            @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @RequestBody(required = false) String rawBody) {
        var ctx = http.requireContext(request);
        var actor = ActorSession.from(ctx);
        support.precheckLivePlatformPermission(actor, AuthzAdminSupport.USERS_MANAGE_PERMISSION);

        String validIfMatch = http.requireStrongIfMatch(ifMatch);
        long id = http.parsePositiveId(userId, "userId");
        var json = http.parseStrictObject(rawBody, UPDATE_IDENTITY_FIELDS);

        boolean hasFullName = json.has("fullName");
        String fullName = hasFullName ? http.requireTextField(json, "fullName") : null;
        boolean hasEmail = json.has("email");
        String email = http.optionalTextField(json, "email");
        boolean hasActive = json.has("active");
        Boolean active = hasActive ? http.requireBooleanField(json, "active") : null;
        boolean hasProfiles = json.has("profiles");
        List<ProfileAttachment> profiles = hasProfiles ? parseProfilesArray(json) : List.of();
        String reason = http.requireTextField(json, "reason");

        var cmd = new UpdateIdentityCommand(
                hasFullName, fullName, hasEmail, email, hasActive, active, hasProfiles, profiles, reason);
        return http.toResponse(ctx, identityService.updateIdentity(actor, id, validIfMatch, cmd));
    }

    private List<ProfileAttachment> parseProfilesArray(ObjectNode node) {
        var child = node.get("profiles");
        if (child == null) {
            throw AuthzException.validation(
                    "Thiếu mảng profiles.",
                    List.of(new FieldError("profiles", "Trường profiles là bắt buộc.", "VALIDATION_ERROR")));
        }
        if (!child.isArray()) {
            throw AuthzException.validation(
                    "Trường profiles phải là mảng.",
                    List.of(new FieldError("profiles", "profiles phải là mảng JSON.", "VALIDATION_ERROR")));
        }
        var result = new ArrayList<ProfileAttachment>(child.size());
        for (JsonNode element : child) {
            if (element == null || !element.isObject()) {
                throw AuthzException.validation(
                        "Phần tử trong profiles phải là JSON object.",
                        List.of(new FieldError("profiles", "Phần tử profiles không hợp lệ.", "VALIDATION_ERROR")));
            }
            var obj = (ObjectNode) element;
            obj.fieldNames().forEachRemaining(field -> {
                if (!PROFILE_ATTACHMENT_FIELDS.contains(field)) {
                    throw AuthzException.validation(
                            "Phần tử profiles chứa trường không hỗ trợ.",
                            List.of(new FieldError("profiles." + field, "Trường không hợp lệ.", "VALIDATION_ERROR")));
                }
            });
            String profileType = http.requireTextField(obj, "profileType");
            long profileId = http.parsePositiveId(http.requireTextField(obj, "profileId"), "profiles.profileId");
            result.add(new ProfileAttachment(profileType, profileId));
        }
        return List.copyOf(result);
    }
}
