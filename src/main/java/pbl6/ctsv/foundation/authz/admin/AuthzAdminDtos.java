package pbl6.ctsv.foundation.authz.admin;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.SubsystemCode;
import pbl6.ctsv.foundation.authz.AuthzWebAdvice.AuthzRequestContext;
import pbl6.ctsv.foundation.authz.PermissionResolver.GrantModuleCode;

/** Request and response DTOs for the 14 AUTHZ 3A/3B/3C admin APIs and 6 L1A identity APIs. */
public final class AuthzAdminDtos {

    private AuthzAdminDtos() {}

    /** Authenticated actor session passed from controllers into services for live guard checks. */
    public record ActorSession(long userId, UUID accountId, long tokenVersion, boolean entryVerified) {
        public ActorSession(long userId, UUID accountId, long tokenVersion) {
            this(userId, accountId, tokenVersion, false);
        }

        public static ActorSession from(AuthzRequestContext ctx) {
            return new ActorSession(
                    ctx.identity().userId(),
                    ctx.principal().accountId(),
                    ctx.principal().tokenVersion(),
                    true);
        }
    }

    public record OffsetPage(int number, int size, long totalElements, int totalPages) {}

    public record HasNextPage(int number, int size, boolean hasNext) {}

    public record PageResponse<T>(List<T> items, OffsetPage page) {}

    public record HasNextPageResponse<T>(List<T> items, HasNextPage page) {}

    // -------------------------------------------------------------------------
    // Group 3A — Direct Grants & per-grant DENY
    // -------------------------------------------------------------------------

    public record CreateGrantCommand(
            long userId,
            String roleCode,
            String moduleCode,
            Instant effectiveFrom,
            Instant effectiveTo,
            List<String> deniedPermissionCodes,
            String reason,
            boolean confirmEmployment) {
        public CreateGrantCommand(long userId, String roleCode, String moduleCode, Instant effectiveFrom,
                Instant effectiveTo, List<String> deniedPermissionCodes, String reason) {
            this(userId, roleCode, moduleCode, effectiveFrom, effectiveTo, deniedPermissionCodes, reason, false);
        }
    }

    public record UpdateGrantCommand(
            boolean hasEffectiveFrom,
            Instant effectiveFrom,
            boolean hasEffectiveTo,
            Instant effectiveTo,
            boolean clearEffectiveTo,
            String reason) {}

    public record EffectiveBreakdownResponse(
            String grantStatus,
            Set<String> templatePermissions,
            Set<String> deniedPermissions,
            Set<String> inactiveDeniedPermissions,
            Set<String> killSwitchedPermissions,
            Set<String> projectedPermissions,
            Set<String> effectivePermissions) {}

    public record GrantSummaryResponse(
            String grantId,
            String userId,
            String fullName,
            @JsonInclude(JsonInclude.Include.NON_NULL) String email,
            String roleCode,
            String roleName,
            String moduleCode,
            String grantStatus,
            Instant effectiveFrom,
            Instant effectiveTo,
            int deniedCount,
            String etag) {}

    public record GrantDetailResponse(
            String grantId,
            String userId,
            String fullName,
            @JsonInclude(JsonInclude.Include.NON_NULL) String email,
            String roleCode,
            String roleName,
            String moduleCode,
            Instant effectiveFrom,
            Instant effectiveTo,
            String etag,
            @JsonInclude(JsonInclude.Include.NON_NULL) Boolean reused,
            EffectiveBreakdownResponse effectiveBreakdown) {}

    record ActiveGrantFilter(String roleCode, GrantModuleCode moduleCode, boolean required) {}

    public record UserEffectivePermissionsResponse(
            String userId,
            String fullName,
            @JsonInclude(JsonInclude.Include.NON_NULL) String email,
            boolean active,
            String staffId,
            String studentId,
            Set<String> platformPermissions,
            Map<SubsystemCode, Set<String>> managementPermissions,
            Map<String, Long> grantCounts,
            @JsonInclude(JsonInclude.Include.NON_NULL) List<String> accountIds) {}

    // -------------------------------------------------------------------------
    // Group 3B & 3C — Role Templates, Permissions, Kill-switch, Audit
    // -------------------------------------------------------------------------

    public record RoleSummaryResponse(
            String roleCode,
            String name,
            String assignmentType,
            String defaultScope,
            boolean active,
            @JsonProperty("protected") boolean protectedRole,
            List<String> supportedModuleCodes,
            int permissionCount,
            String etag,
            @JsonInclude(JsonInclude.Include.NON_NULL) List<RoleTemplateResponse> templates) {}

    public record RoleCeilingPermissionResponse(
            String permissionCode,
            String requiredScope,
            boolean readOnly,
            boolean granted,
            boolean locked,
            boolean permissionActive) {}

    public record RoleTemplateResponse(
            String roleCode,
            String moduleCode,
            String etag,
            List<RoleCeilingPermissionResponse> permissions) {}

    public record PermissionSummaryResponse(
            String permissionCode,
            String moduleCode,
            boolean readOnly,
            boolean active,
            @JsonProperty("protected") boolean protectedPermission,
            List<String> supportedScopes,
            String etag) {}

    record AuditQuery(Long actorUserId, String targetType, String targetId, String action, String keyword,
                      Instant from, Instant to, Integer page, Integer size) {}

    public record AuditEntryResponse(
            String id,
            String actorUserId,
            String actorDisplayName,
            String targetType,
            String targetId,
            String action,
            String beforeSnapshot,
            String afterSnapshot,
            String reason,
            String correlationId,
            Instant createdAt) {}

    // -------------------------------------------------------------------------
    // Group L1A (§5.4) — Identity Directory, User Picker & Activation
    // -------------------------------------------------------------------------

    public record ProfileAttachment(String profileType, long profileId) {}

    public record CreateIdentityCommand(
            String accountIdRaw,
            String fullName,
            String email,
            List<ProfileAttachment> profiles,
            String reason) {}

    public record UpdateIdentityCommand(
            boolean hasFullName,
            String fullName,
            boolean hasEmail,
            String email,
            boolean hasActive,
            Boolean active,
            boolean hasProfiles,
            List<ProfileAttachment> profiles,
            String reason) {}

    public record ActiveGrantSummary(String roleCode, String roleName, String moduleCode) {}

    public record IdentitySummaryResponse(
            String userId,
            String fullName,
            @JsonInclude(JsonInclude.Include.NON_NULL) String email,
            boolean active,
            String staffId,
            String studentId,
            @JsonInclude(JsonInclude.Include.NON_NULL) List<String> accountIds,
            @JsonInclude(JsonInclude.Include.NON_NULL) String etag,
            @JsonInclude(JsonInclude.Include.NON_NULL) Boolean employmentConfirmationRequired,
            @JsonInclude(JsonInclude.Include.NON_NULL) List<ActiveGrantSummary> activeGrants) {}

    public record IdentityDetailResponse(
            String userId,
            String fullName,
            String email,
            boolean active,
            String staffId,
            String studentId,
            List<String> accountIds,
            long authzVersion,
            String etag) {}

    public record VerifiedProfileLinkResponse(String sourceSystem, String profileType, String sourceId) {}

    public record UnactivatedAccountResponse(
            String accountId,
            String username,
            boolean active,
            boolean ctsvAccess,
            List<VerifiedProfileLinkResponse> verifiedProfileLinks) {}

    public record UnboundProfileResponse(
            String profileId,
            String profileType,
            String sourceSystem,
            String sourceId,
            String code,
            String fullName) {}

    /** Wrapper carrying HTTP status, ETag, Location, replay flag, and updated actor authzVersion for controllers. */
    public record AdminResult<T>(
            int status,
            T body,
            String etag,
            String location,
            Boolean idempotencyReplayed,
            Long updatedActorAuthzVersion) {

        public static <T> AdminResult<T> ok(T body, String etag) {
            return new AdminResult<>(200, body, etag, null, null, null);
        }

        public static <T> AdminResult<T> ok(T body, String etag, Long updatedActorAuthzVersion) {
            return new AdminResult<>(200, body, etag, null, null, updatedActorAuthzVersion);
        }

        public static <T> AdminResult<T> created(T body, String etag, String location, Long updatedActorAuthzVersion) {
            return new AdminResult<>(201, body, etag, location, Boolean.FALSE, updatedActorAuthzVersion);
        }

        public static <T> AdminResult<T> replayed(int status, T body, String etag, String location) {
            return new AdminResult<>(status, body, etag, location, Boolean.TRUE, null);
        }
    }
}
