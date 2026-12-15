package pbl6.ctsv.foundation.authz.admin;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.auth.AuthAdminGuardHook.PreMutationSnapshot;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort.VerifiedSourceContext;
import pbl6.ctsv.foundation.authz.AdminProtectionGuard;
import pbl6.ctsv.foundation.authz.AuthzGrantReader;
import pbl6.ctsv.foundation.authz.AuthzWebAdvice.AuthzException;
import pbl6.ctsv.foundation.authz.AuthzWebAdvice.FieldError;
import pbl6.ctsv.foundation.authz.FoundationAuthzService;
import pbl6.ctsv.foundation.authz.PermissionCatalogCache;
import pbl6.ctsv.foundation.authz.PermissionResolver;
import pbl6.ctsv.foundation.authz.PermissionResolver.GrantModuleCode;
import pbl6.ctsv.foundation.authz.PermissionResolver.PermissionCatalog;
import pbl6.ctsv.foundation.authz.PermissionResolver.RoleModuleKey;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.ActorSession;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.AdminResult;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.CreateGrantCommand;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.GrantDetailResponse;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.GrantSummaryResponse;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.PageResponse;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.UpdateGrantCommand;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.UserEffectivePermissionsResponse;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminSupport.IdentityVisibility;
import pbl6.ctsv.foundation.authz.admin.AuthzGrantAdminReadModel.GrantRow;

/** Group 3A application service: canonical direct grants (TT) and per-grant manual DENY management. */
public final class AuthzGrantAdminService {

    private record LockedGrantContext(
            GrantRow row,
            List<String> denied,
            PermissionCatalog catalog,
            Instant now,
            boolean adminGrant,
            PreMutationSnapshot beforeAdminSnapshot,
            IdentityVisibility visibility,
            boolean selfAdminGrant,
            Set<Long> protectedUsers) {}

    private final JdbcTemplate jdbc;
    private final PermissionCatalogCache catalogCache;
    private final AuthzGrantReader grantReader;
    private final FoundationAuthzService authzService;
    private final AdminProtectionGuard adminGuard;
    private final AuthzAdminSupport support;
    private final AuthzAdminHttp http;
    private final AuthzGrantAdminReadModel readModel;

    public AuthzGrantAdminService(
            JdbcTemplate jdbc,
            PermissionCatalogCache catalogCache,
            AuthzGrantReader grantReader,
            FoundationAuthzService authzService,
            AdminProtectionGuard adminGuard,
            AuthzAdminSupport support) {
        this.jdbc = jdbc;
        this.catalogCache = catalogCache;
        this.grantReader = grantReader;
        this.authzService = authzService;
        this.adminGuard = adminGuard;
        this.support = support;
        this.http = support.http();
        this.readModel = new AuthzGrantAdminReadModel(jdbc, http);
    }

    PageResponse<GrantSummaryResponse> listGrantsInAuthorizedReadTx(
            ActorSession actor, Long userId,
            String roleCode,
            String moduleCode,
            String status,
            String keyword,
            Integer page,
            Integer size) {
        int pageNum = http.parsePage(page);
        int pageSize = http.parseSize(size);
        GrantModuleCode parsedModule = http.parseOptionalModule(moduleCode, "moduleCode");
        String parsedStatus = AuthzGrantAdminReadModel.parseOptionalStatus(status);
        String keywordPattern = http.escapeLikePrefix(keyword);
        Instant now = support.dbUtcNow().toInstant();
        return readModel.queryGrantsPage(
                userId, roleCode, parsedModule, parsedStatus, keywordPattern, pageNum, pageSize,
                now, catalogCache.currentSnapshot(), support.visibility(actor));
    }

    public AdminResult<GrantDetailResponse> getGrant(ActorSession actor, long grantId) {
        return support.executeAuthorizedRead(actor, () -> getGrantInAuthorizedReadTx(actor, grantId));
    }

    AdminResult<GrantDetailResponse> getGrantInAuthorizedReadTx(ActorSession actor, long grantId) {
        var catalog = catalogCache.currentSnapshot();
        Instant now = support.dbUtcNow().toInstant();
        var row = readModel.findGrantRow(grantId)
                .orElseThrow(() -> AuthzAdminHttp.notFound("Không tìm thấy bản cấp quyền."));
        var denied = readModel.readDeniedPermissionCodes(grantId);
        var detail = readModel.toDetail(catalog, row.visibleTo(support.visibility(actor)), denied, now, null);
        return AdminResult.ok(detail, detail.etag());
    }

    private AdminResult<GrantDetailResponse> visibleReplay(
            IdentityVisibility visibility, AdminResult<GrantDetailResponse> result) {
        var detail = result.body();
        if (detail.email() == null || visibility.allows(Long.parseLong(detail.userId()))) {
            return result;
        }
        long id = Long.parseLong(detail.grantId());
        // An older receipt must never authorize a write to a more recent version of the grant.
        String tag = http.computeStrongEtag("historical-grant:" + id, detail.etag());
        var row = readModel.findGrantRow(id).orElse(null);
        if (row != null) {
            var catalog = catalogCache.currentSnapshot();
            var denied = readModel.readDeniedPermissionCodes(id);
            var now = support.dbUtcNow().toInstant();
            if (readModel.toDetail(catalog, row, denied, now, null).etag().equals(detail.etag())) {
                tag = readModel.toDetail(catalog, row.visibleTo(visibility), denied, now, null).etag();
            }
        }
        var minimal = new GrantDetailResponse(detail.grantId(), detail.userId(), detail.fullName(), null, detail.roleCode(),
                detail.roleName(), detail.moduleCode(), detail.effectiveFrom(), detail.effectiveTo(),
                tag, detail.reused(), detail.effectiveBreakdown());
        return AdminResult.replayed(result.status(), minimal, tag, result.location());
    }

    public AdminResult<GrantDetailResponse> createGrant(
            ActorSession actor, UUID idempotencyKey, CreateGrantCommand cmd) {
        String reason = http.requireReason(cmd.reason());
        var moduleCode = http.requireGrantModule(cmd.moduleCode(), false);
        String trimmedRoleCode = cmd.roleCode() == null ? "" : cmd.roleCode().trim();
        var recipientRule = GrantRecipientRule.forGrant(trimmedRoleCode, moduleCode);
        if (cmd.effectiveFrom() == null) {
            throw AuthzException.validation(
                    "Thời điểm bắt đầu hiệu lực là bắt buộc.",
                    List.of(new FieldError("effectiveFrom", "Vui lòng chọn thời điểm bắt đầu.", "VALIDATION_ERROR")));
        }
        if (cmd.effectiveTo() != null && !cmd.effectiveFrom().isBefore(cmd.effectiveTo())) {
            throw AuthzException.validation(
                    "Thời điểm kết thúc phải lớn hơn thời điểm bắt đầu.",
                    List.of(new FieldError("effectiveTo", "effectiveTo phải lớn hơn effectiveFrom.", "VALIDATION_ERROR")));
        }

        var normalizedDenied = http.normalizePermissionCodes(cmd.deniedPermissionCodes(), "deniedPermissionCodes");
        var fingerprintBody = new LinkedHashMap<String, Object>();
        fingerprintBody.put("userId", Long.toString(cmd.userId()));
        fingerprintBody.put("roleCode", trimmedRoleCode);
        fingerprintBody.put("moduleCode", moduleCode.name());
        fingerprintBody.put("effectiveFrom", cmd.effectiveFrom());
        fingerprintBody.put("effectiveTo", cmd.effectiveTo());
        fingerprintBody.put("deniedPermissionCodes", normalizedDenied);
        fingerprintBody.put("reason", reason);
        if (cmd.confirmEmployment()) {
            fingerprintBody.put("confirmEmployment", true);
        }
        String payloadHash = http.computeRequestFingerprint(
                "POST", AuthzAdminHttp.GRANTS_PATH, Map.of(), Map.of(), fingerprintBody);

        return support.executeInTx(() -> {
            // Keep the current staff and unit snapshot verified until the grant commits.
            VerifiedSourceContext source = null;
            AuthzException readinessFailure = null;
            if (recipientRule != null) {
                try {
                    source = support.source(GrantRecipientRule.SOURCE_RESOURCES);
                } catch (AuthzException failure) {
                    if (failure.status() != 503 || !failure.errorCode().startsWith("SYNC_")) {
                        throw failure;
                    }
                    readinessFailure = failure;
                }
            }
            // Check 3-layer live permission BEFORE receipt lookup
            support.requireLiveRolesManage(actor);
            var earlyReplay = support.lookupReceipt(
                    actor.userId(), "POST", AuthzAdminHttp.GRANTS_PATH, idempotencyKey, payloadHash,
                    GrantDetailResponse.class);
            if (earlyReplay.isPresent()) {
                return visibleReplay(support.visibility(actor), earlyReplay.get());
            }
            // A committed receipt is safe to replay without creating or extending any grant.
            if (readinessFailure != null) {
                throw readinessFailure;
            }

            var catalog = catalogCache.currentSnapshot();
            var role = validateDirectRoleModulePair(catalog, trimmedRoleCode, moduleCode);
            validateDeniedAgainstCeiling(catalog, role.roleCode(), moduleCode, normalizedDenied);

            // Lock ordering (DB §4.2): applock for admin_ctsv -> target user UPDLOCK, HOLDLOCK -> re-check live guard & receipt.
            // For non-admin grants (no admin applock), read TaiKhoan_VaiTro visibility BEFORE acquiring nguoi_dung locks
            // so RCSI=0 S-locks on TaiKhoan_VaiTro never invert AuthAdministration's TaiKhoan_VaiTro -> nguoi_dung order.
            boolean isAdminGrant = PermissionResolver.ADMIN_ROLE_CODE.equals(role.roleCode());
            IdentityVisibility visibility;
            if (isAdminGrant) {
                adminGuard.acquireAdminGuardLock();
                adminGuard.lockUsersAscending(List.of(cmd.userId()));
                support.requireLiveRolesManage(actor);
                visibility = support.visibility(actor);
            } else {
                visibility = support.visibility(actor);
                adminGuard.lockUsersAscending(List.of(cmd.userId()));
                support.requireLiveRolesManage(actor);
                if (visibility.expanded() && !support.hasUsersManage(actor)) {
                    visibility = IdentityVisibility.MINIMAL;
                }
            }

            // Re-check receipt under lock to close concurrent same-key TOCTOU window
            var postLockReplay = support.lookupReceipt(
                    actor.userId(), "POST", AuthzAdminHttp.GRANTS_PATH, idempotencyKey, payloadHash,
                    GrantDetailResponse.class);
            if (postLockReplay.isPresent()) {
                return visibleReplay(visibility, postLockReplay.get());
            }

            Instant now = support.dbUtcNow().toInstant();
            if (cmd.effectiveTo() != null && !cmd.effectiveTo().isAfter(now)) {
                throw AuthzException.validation(
                        "Thời điểm kết thúc phải lớn hơn thời điểm hiện tại.",
                        List.of(new FieldError("effectiveTo", "effectiveTo phải ở tương lai.", "VALIDATION_ERROR")));
            }

            var targetUser = readModel.findTargetUser(cmd.userId())
                    .orElseThrow(() -> AuthzAdminHttp.notFound("Không tìm thấy người dùng đích."));
            if (!targetUser.active()) {
                throw AuthzException.conflict(
                        "TARGET_ACCOUNT_DISABLED",
                        "Tài khoản đích đang bị khóa",
                        "Không thể cấp quyền cho tài khoản CTSV đang bị vô hiệu hóa.");
            }
            adminGuard.requireStaffIdentityIfRequired(role.roleCode(), targetUser.staffId() != null);
            boolean employmentConfirmed = recipientRule != null
                    && recipientRule.verifyRecipient(jdbc, source.sourceId(), cmd.userId(), cmd.confirmEmployment());

            // Exact 2-bound match on existing ACTIVE/SCHEDULED grant -> reuse as-is, preserving existing DENY
            var exactExisting = readModel.findExactActiveOrScheduledGrant(
                    cmd.userId(), role.id(), moduleCode, cmd.effectiveFrom(), cmd.effectiveTo(), now);
            if (exactExisting.isPresent()) {
                var row = exactExisting.get();
                var existingDenied = readModel.readDeniedPermissionCodes(row.grantId());
                var detail = readModel.toDetail(catalog, row.visibleTo(visibility), existingDenied, now, Boolean.TRUE);
                String location = AuthzAdminHttp.GRANTS_PATH + "/" + row.grantId();
                support.storeCompletedReceipt(
                        actor.userId(), "POST", AuthzAdminHttp.GRANTS_PATH, idempotencyKey, payloadHash,
                        200, detail.etag(), location, detail);
                return new AdminResult<>(200, detail, detail.etag(), location, Boolean.FALSE, null);
            }

            // Partial overlap on same (user, role, module) -> 409 GRANT_TIME_OVERLAP
            adminGuard.requireNoSameRoleOverlap(
                    cmd.userId(),
                    role.id(),
                    moduleCode,
                    AuthzAdminSupport.toUtcOffset(cmd.effectiveFrom()),
                    AuthzAdminSupport.toUtcOffset(cmd.effectiveTo()),
                    null);

            long newGrantId = insertCanonicalGrantRow(
                    cmd.userId(), role.id(), moduleCode, cmd.effectiveFrom(), cmd.effectiveTo(), actor.userId());
            insertDeniedRows(catalog, newGrantId, normalizedDenied, actor.userId());
            long newUserVersion = bumpUserAuthzVersion(cmd.userId());

            var createdRow = readModel.findGrantRow(newGrantId).orElseThrow(AuthzException::unavailable);
            var detail = readModel.toDetail(catalog, createdRow.visibleTo(visibility), normalizedDenied, now, null);
            String location = AuthzAdminHttp.GRANTS_PATH + "/" + newGrantId;
            var auditSnapshot = AuthzGrantAdminReadModel.grantAuditSnapshot(createdRow, normalizedDenied);
            if (employmentConfirmed) {
                auditSnapshot.put("employmentConfirmed", true);
            }

            support.insertAudit(
                    actor.userId(),
                    "GRANT",
                    Long.toString(newGrantId),
                    "GRANT_CREATE",
                    null,
                    auditSnapshot,
                    reason,
                    idempotencyKey);
            support.storeCompletedReceipt(
                    actor.userId(), "POST", AuthzAdminHttp.GRANTS_PATH, idempotencyKey, payloadHash,
                    201, detail.etag(), location, detail);

            return AdminResult.created(
                    detail,
                    detail.etag(),
                    location,
                    cmd.userId() == actor.userId() ? newUserVersion : null);
        });
    }

    public AdminResult<GrantDetailResponse> updateGrant(
            ActorSession actor, long grantId, String ifMatch, UpdateGrantCommand cmd) {
        http.requireStrongIfMatch(ifMatch);
        String reason = http.requireReason(cmd.reason());
        if (!cmd.hasEffectiveFrom() && !cmd.hasEffectiveTo() && !cmd.clearEffectiveTo()) {
            throw AuthzException.validation(
                    "Cần cung cấp ít nhất một thay đổi thời hạn hiệu lực.",
                    List.of(new FieldError("body", "Không có trường thời hạn nào được cập nhật.", "VALIDATION_ERROR")));
        }
        if (cmd.clearEffectiveTo() && cmd.effectiveTo() != null) {
            throw AuthzException.validation(
                    "Không thể gửi đồng thời clearEffectiveTo=true và effectiveTo.",
                    List.of(new FieldError("effectiveTo", "Xung đột giữa clearEffectiveTo và effectiveTo.", "VALIDATION_ERROR")));
        }

        return support.executeInTx(() -> {
            var locked = lockAndVerifyGrant(actor, grantId, ifMatch, true);
            var row = locked.row();
            var denied = locked.denied();

            Instant now = locked.now();
            String currentStatus = AuthzGrantAdminReadModel.computeGrantStatus(row.effectiveFrom(), row.effectiveTo(), now);
            if ("ENDED".equals(currentStatus)) {
                throw AuthzException.conflict(
                        "GRANT_ALREADY_ENDED",
                        "Bản cấp quyền đã kết thúc",
                        "Không thể sửa bản cấp quyền đã hết hạn hoặc đã thu hồi.");
            }
            if ("ACTIVE".equals(currentStatus)
                    && cmd.hasEffectiveFrom()
                    && !Objects.equals(cmd.effectiveFrom(), row.effectiveFrom())) {
                throw AuthzException.conflict(
                        "GRANT_ALREADY_ACTIVE",
                        "Bản cấp quyền đang hiệu lực",
                        "Không thể thay đổi thời điểm bắt đầu của bản cấp đang hiệu lực.");
            }

            Instant newFrom = cmd.hasEffectiveFrom() ? cmd.effectiveFrom() : row.effectiveFrom();
            Instant newTo = cmd.clearEffectiveTo()
                    ? null
                    : (cmd.hasEffectiveTo() ? cmd.effectiveTo() : row.effectiveTo());

            if (newFrom == null) {
                throw AuthzException.validation(
                        "Thời điểm bắt đầu không hợp lệ.",
                        List.of(new FieldError("effectiveFrom", "effectiveFrom không được rỗng.", "VALIDATION_ERROR")));
            }
            if (newTo != null && (!newFrom.isBefore(newTo) || !newTo.isAfter(now))) {
                throw AuthzException.validation(
                        "Thời điểm kết thúc phải lớn hơn thời điểm bắt đầu và ở tương lai.",
                        List.of(new FieldError("effectiveTo", "effectiveTo không hợp lệ.", "VALIDATION_ERROR")));
            }

            if (locked.adminGrant()
                    && row.userId() == actor.userId()
                    && (newTo != null || newFrom.isAfter(now))) {
                throw AuthzException.selfLockout();
            }

            adminGuard.requireNoSameRoleOverlap(
                    row.userId(),
                    row.roleId(),
                    row.moduleCode(),
                    AuthzAdminSupport.toUtcOffset(newFrom),
                    AuthzAdminSupport.toUtcOffset(newTo),
                    grantId);

            var catalog = locked.catalog();

            int updated = jdbc.update(
                    """
                    UPDATE dbo.phan_quyen_nguoi_dung
                    SET hieu_luc_tu = ?, hieu_luc_den = ?
                    WHERE id = ? AND rowversion = ?
                    """,
                    AuthzAdminSupport.toUtcOffset(newFrom),
                    AuthzAdminSupport.toUtcOffset(newTo),
                    grantId,
                    row.rowversion());
            if (updated != 1) {
                throw AuthzAdminHttp.etagMismatch();
            }
            long newUserVersion = bumpUserAuthzVersion(row.userId());

            if (locked.adminGrant()) {
                adminGuard.verifyAdminCtsvInvariant(actor.userId(), Set.of(row.userId()), locked.beforeAdminSnapshot());
            }

            var updatedRow = readModel.findGrantRow(grantId).orElseThrow(AuthzException::unavailable);
            var detail = readModel.toDetail(catalog, updatedRow.visibleTo(locked.visibility()), denied, now, null);
            support.insertAudit(
                    actor.userId(),
                    "GRANT",
                    Long.toString(grantId),
                    "GRANT_UPDATE",
                    AuthzGrantAdminReadModel.grantAuditSnapshot(row, denied),
                    AuthzGrantAdminReadModel.grantAuditSnapshot(updatedRow, denied),
                    reason,
                    UUID.randomUUID());

            return AdminResult.ok(detail, detail.etag(), row.userId() == actor.userId() ? newUserVersion : null);
        });
    }

    public AdminResult<GrantDetailResponse> revokeGrant(
            ActorSession actor, long grantId, String ifMatch, String rawReason) {
        http.requireStrongIfMatch(ifMatch);
        String reason = http.requireReason(rawReason);

        return support.executeInTx(() -> {
            var locked = lockAndVerifyGrant(actor, grantId, ifMatch, true);
            var row = locked.row();
            var denied = locked.denied();

            Instant now = locked.now();
            String currentStatus = AuthzGrantAdminReadModel.computeGrantStatus(row.effectiveFrom(), row.effectiveTo(), now);
            if ("ENDED".equals(currentStatus)) {
                throw AuthzException.conflict(
                        "GRANT_ALREADY_ENDED",
                        "Bản cấp quyền đã kết thúc",
                        "Bản cấp quyền này đã kết thúc hoặc đã được thu hồi trước đó.");
            }

            if (locked.adminGrant() && row.userId() == actor.userId()) {
                throw AuthzException.selfLockout();
            }
            var catalog = locked.catalog();

            // ACTIVE -> soft revoke at @now; SCHEDULED -> empty interval [hieu_luc_tu, hieu_luc_tu)
            Instant newEffectiveTo = "SCHEDULED".equals(currentStatus) ? row.effectiveFrom() : now;
            int updated = jdbc.update(
                    """
                    UPDATE dbo.phan_quyen_nguoi_dung
                    SET hieu_luc_den = ?
                    WHERE id = ? AND rowversion = ?
                    """,
                    AuthzAdminSupport.toUtcOffset(newEffectiveTo),
                    grantId,
                    row.rowversion());
            if (updated != 1) {
                throw AuthzAdminHttp.etagMismatch();
            }
            long newUserVersion = bumpUserAuthzVersion(row.userId());

            if (locked.adminGrant()) {
                adminGuard.verifyAdminCtsvInvariant(actor.userId(), Set.of(row.userId()), locked.beforeAdminSnapshot());
            }

            var updatedRow = readModel.findGrantRow(grantId).orElseThrow(AuthzException::unavailable);
            var detail = readModel.toDetail(catalog, updatedRow.visibleTo(locked.visibility()), denied, now, null);
            support.insertAudit(
                    actor.userId(),
                    "GRANT",
                    Long.toString(grantId),
                    "SCHEDULED".equals(currentStatus) ? "GRANT_CANCEL" : "GRANT_REVOKE",
                    AuthzGrantAdminReadModel.grantAuditSnapshot(row, denied),
                    AuthzGrantAdminReadModel.grantAuditSnapshot(updatedRow, denied),
                    reason,
                    UUID.randomUUID());

            return AdminResult.ok(detail, detail.etag(), row.userId() == actor.userId() ? newUserVersion : null);
        });
    }

    public AdminResult<GrantDetailResponse> updateDeniedPermissions(
            ActorSession actor, long grantId, String ifMatch, List<String> deniedPermissionCodes, String rawReason) {
        http.requireStrongIfMatch(ifMatch);
        String reason = http.requireReason(rawReason);
        var desiredDenied = http.normalizePermissionCodes(deniedPermissionCodes, "deniedPermissionCodes");

        return support.executeInTx(() -> {
            var locked = lockAndVerifyGrant(actor, grantId, ifMatch, false);
            var row = locked.row();
            var existingDenied = locked.denied();

            Instant now = locked.now();
            if ("ENDED".equals(AuthzGrantAdminReadModel.computeGrantStatus(row.effectiveFrom(), row.effectiveTo(), now))) {
                throw AuthzException.conflict(
                        "GRANT_ALREADY_ENDED",
                        "Bản cấp quyền đã kết thúc",
                        "Không thể chỉnh ngoại lệ chặn trên bản cấp quyền đã kết thúc.");
            }

            var catalog = locked.catalog();
            validateDeniedAgainstCeiling(catalog, row.roleCode(), row.moduleCode(), desiredDenied);

            // Bump parent grant rowversion via CAS so concurrent DENY edits conflict cleanly with 412
            int bumped = jdbc.update(
                    """
                    UPDATE dbo.phan_quyen_nguoi_dung
                    SET bao_gom_don_vi_con = bao_gom_don_vi_con
                    WHERE id = ? AND rowversion = ?
                    """,
                    grantId,
                    row.rowversion());
            if (bumped != 1) {
                throw AuthzAdminHttp.etagMismatch();
            }

            var existingSet = new LinkedHashSet<>(existingDenied);
            var desiredSet = new LinkedHashSet<>(desiredDenied);

            for (String permCode : existingSet) {
                if (!desiredSet.contains(permCode)) {
                    var meta = catalog.permissions().get(permCode);
                    if (meta != null) {
                        jdbc.update(
                                "DELETE FROM dbo.phan_quyen_nguoi_dung_tu_choi WHERE grant_id = ? AND quyen_id = ?",
                                grantId,
                                meta.id());
                    } else {
                        jdbc.update(
                                """
                                DELETE d
                                FROM dbo.phan_quyen_nguoi_dung_tu_choi d
                                JOIN dbo.quyen q ON q.id = d.quyen_id
                                WHERE d.grant_id = ? AND q.ma = ?
                                """,
                                grantId,
                                permCode);
                    }
                }
            }

            var toAdd = desiredSet.stream().filter(p -> !existingSet.contains(p)).toList();
            insertDeniedRows(catalog, grantId, toAdd, actor.userId());

            long newUserVersion = bumpUserAuthzVersion(row.userId());
            var updatedRow = readModel.findGrantRow(grantId).orElseThrow(AuthzException::unavailable);
            // Re-evaluate L1B ctsv.users.manage after self-DENY mutation without reading TaiKhoan_VaiTro post-DML.
            var postVisibility = locked.selfAdminGrant()
                    ? (support.hasUsersManage(actor)
                            ? new IdentityVisibility(true, locked.protectedUsers())
                            : IdentityVisibility.MINIMAL)
                    : locked.visibility();
            var detail = readModel.toDetail(catalog, updatedRow.visibleTo(postVisibility), desiredDenied, now, null);

            support.insertAudit(
                    actor.userId(),
                    "GRANT",
                    Long.toString(grantId),
                    "GRANT_DENY_UPDATE",
                    AuthzGrantAdminReadModel.grantAuditSnapshot(row, existingDenied),
                    AuthzGrantAdminReadModel.grantAuditSnapshot(updatedRow, desiredDenied),
                    reason,
                    UUID.randomUUID());

            return AdminResult.ok(detail, detail.etag(), row.userId() == actor.userId() ? newUserVersion : null);
        });
    }

    UserEffectivePermissionsResponse getUserEffectivePermissionsInAuthorizedReadTx(ActorSession actor, long targetUserId) {
        var target = readModel.findTargetUser(targetUserId)
                .orElseThrow(() -> AuthzAdminHttp.notFound("Không tìm thấy người dùng."));
        if (!target.active()) {
            return new UserEffectivePermissionsResponse(
                    Long.toString(target.userId()),
                    target.fullName(),
                    support.visibility(actor).allows(targetUserId) ? target.email() : null,
                    false,
                    target.staffId() == null ? null : Long.toString(target.staffId()),
                    target.studentId() == null ? null : Long.toString(target.studentId()),
                    Set.of(),
                    Map.of());
        }
        var projection = authzService.resolveDirectBootstrap(targetUserId);
        return new UserEffectivePermissionsResponse(
                Long.toString(target.userId()),
                target.fullName(),
                support.visibility(actor).allows(targetUserId) ? target.email() : null,
                target.active(),
                target.staffId() == null ? null : Long.toString(target.staffId()),
                target.studentId() == null ? null : Long.toString(target.studentId()),
                projection.platformPermissions(),
                projection.managementPermissions());
    }

    /** Unified preview -> lock (with admin applock if needed) -> live 3-layer re-check -> strong If-Match verification. */
    private LockedGrantContext lockAndVerifyGrant(
            ActorSession actor, long grantId, String ifMatch, boolean guardAdminInvariant) {
        support.requireLiveRolesManage(actor);
        var preview = readModel.findGrantRow(grantId)
                .orElseThrow(() -> AuthzAdminHttp.notFound("Không tìm thấy bản cấp quyền."));
        boolean isAdminGrant = guardAdminInvariant && PermissionResolver.ADMIN_ROLE_CODE.equals(preview.roleCode());
        boolean selfAdminGrant = !isAdminGrant
                && PermissionResolver.ADMIN_ROLE_CODE.equals(preview.roleCode())
                && preview.userId() == actor.userId();
        PreMutationSnapshot beforeAdminSnapshot = null;
        IdentityVisibility visibility;
        Set<Long> protectedUsers = Set.of();
        if (isAdminGrant) {
            adminGuard.acquireAdminGuardLock();
            adminGuard.lockAccountsThenUsers(support.findVerifiedAccountUuids(preview.userId()), List.of(preview.userId()));
            beforeAdminSnapshot = adminGuard.captureAdminCtsvSnapshotBeforeAuthMutation();
            support.requireLiveRolesManage(actor);
            visibility = support.visibility(actor);
        } else if (selfAdminGrant) {
            // Snapshot protected users from TaiKhoan_VaiTro BEFORE locking nguoi_dung so self-DENY of ctsv.users.manage
            // can accurately flip email/ETag visibility post-DML (both deny and un-deny) without RCSI=0 lock inversion.
            protectedUsers = support.loadProtectedUsers();
            adminGuard.lockUsersAscending(List.of(preview.userId()));
            support.requireLiveRolesManage(actor);
            visibility = support.hasUsersManage(actor)
                    ? new IdentityVisibility(true, protectedUsers)
                    : IdentityVisibility.MINIMAL;
        } else {
            // Read TaiKhoan_VaiTro visibility before locking nguoi_dung to avoid RCSI=0 AB-BA deadlocks with AuthAdministration.
            visibility = support.visibility(actor);
            adminGuard.lockUsersAscending(List.of(preview.userId()));
            support.requireLiveRolesManage(actor);
            if (visibility.expanded() && !support.hasUsersManage(actor)) {
                visibility = IdentityVisibility.MINIMAL;
            }
        }

        var row = readModel.findGrantRow(grantId)
                .orElseThrow(() -> AuthzAdminHttp.notFound("Không tìm thấy bản cấp quyền."));
        var denied = readModel.readDeniedPermissionCodes(grantId);
        // Use the same representation as GET and one DB time for both validation and mutation.
        var catalog = catalogCache.currentSnapshot();
        Instant now = support.dbUtcNow().toInstant();
        http.verifyIfMatch(ifMatch, readModel.toDetail(catalog, row.visibleTo(visibility), denied, now, null).etag());
        return new LockedGrantContext(
                row, denied, catalog, now, isAdminGrant, beforeAdminSnapshot, visibility, selfAdminGrant, protectedUsers);
    }

    private PermissionResolver.RoleMeta validateDirectRoleModulePair(
            PermissionCatalog catalog, String roleCode, GrantModuleCode moduleCode) {
        var role = roleCode == null ? null : catalog.roles().get(roleCode.trim());
        if (role == null || !PermissionResolver.DIRECT_ASSIGNMENT.equals(role.assignmentType())) {
            throw AuthzException.unprocessable(
                    "SCOPE_CEILING_VIOLATION",
                    "Vai trò không hợp lệ",
                    "Chỉ cho phép cấp trực tiếp một trong 4 vai trò cố định toàn trường.",
                    List.of(new FieldError("roleCode", "Vai trò không thuộc nhóm gán trực tiếp.", "SCOPE_CEILING_VIOLATION")));
        }
        boolean validPair = PermissionResolver.ADMIN_ROLE_CODE.equals(role.roleCode())
                ? moduleCode == GrantModuleCode.CTSV
                : moduleCode != GrantModuleCode.CTSV;
        if (!validPair) {
            throw AuthzException.unprocessable(
                    "SCOPE_CEILING_VIOLATION",
                    "Cặp vai trò và phân hệ không hợp lệ",
                    "Vai trò quản trị chỉ áp dụng trên CTSV; các vai trò nghiệp vụ chỉ áp dụng trên 4 phân hệ.",
                    List.of(new FieldError("moduleCode", "Phân hệ không hợp lệ cho vai trò này.", "SCOPE_CEILING_VIOLATION")));
        }
        return role;
    }

    private void validateDeniedAgainstCeiling(
            PermissionCatalog catalog, String roleCode, GrantModuleCode moduleCode, List<String> deniedCodes) {
        if (deniedCodes.isEmpty()) {
            return;
        }
        var ceiling = catalog.ceilings().getOrDefault(new RoleModuleKey(roleCode, moduleCode), Map.of());
        for (String permCode : deniedCodes) {
            if (!ceiling.containsKey(permCode)) {
                throw AuthzException.unprocessable(
                        "SCOPE_CEILING_VIOLATION",
                        "Quyền ngoại lệ nằm ngoài trần vai trò",
                        "Quyền '" + permCode + "' không thuộc trần cho phép của cặp vai trò/phân hệ này.",
                        List.of(new FieldError("deniedPermissionCodes", "Quyền không thuộc trần vai trò.", "SCOPE_CEILING_VIOLATION")));
            }
            adminGuard.requireNotProtectedPermission(catalog, permCode);
        }
    }

    private long insertCanonicalGrantRow(
            long userId, long roleId, GrantModuleCode moduleCode, Instant from, Instant to, long actorUserId) {
        // Check the live template in the INSERT. Replays and exact reuse never reach this point.
        Long id = jdbc.queryForObject(
                """
                SET NOCOUNT ON;
                INSERT dbo.phan_quyen_nguoi_dung(
                    nguoi_dung_id, vai_tro_id, ma_phan_he, don_vi_id, bao_gom_don_vi_con,
                    hieu_luc_tu, hieu_luc_den, nguoi_cap_quyen_id, thoi_diem_tao, la_grant_chuan)
                SELECT ?, ?, ?, NULL, 0, ?, ?, ?, TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00'), 1
                WHERE EXISTS (
                    SELECT 1 FROM dbo.vai_tro_quyen
                    WHERE vai_tro_id = ? AND ma_phan_he_ap_dung = ?
                );
                SELECT CAST(SCOPE_IDENTITY() AS bigint);
                """,
                Long.class,
                userId,
                roleId,
                moduleCode.name(),
                AuthzAdminSupport.toUtcOffset(from),
                AuthzAdminSupport.toUtcOffset(to),
                actorUserId,
                roleId,
                moduleCode.name());
        if (id == null) {
            throw AuthzException.conflict(
                    "BUSINESS_STATE_CONFLICT",
                    "Chưa có mẫu quyền áp dụng",
                    "Vai trò chưa có quyền nào trong mẫu của phân hệ này. Vui lòng kiểm tra ma trận quyền.");
        }
        return id;
    }

    private void insertDeniedRows(PermissionCatalog catalog, long grantId, List<String> deniedCodes, long actorUserId) {
        for (String permCode : deniedCodes) {
            var perm = catalog.permissions().get(permCode);
            if (perm == null) {
                throw AuthzException.unprocessable(
                        "SCOPE_CEILING_VIOLATION",
                        "Mã quyền không tồn tại",
                        "Mã quyền '" + permCode + "' không tồn tại trong danh mục.",
                        List.of(new FieldError("deniedPermissionCodes", "Mã quyền không hợp lệ.", "SCOPE_CEILING_VIOLATION")));
            }
            jdbc.update(
                    """
                    INSERT dbo.phan_quyen_nguoi_dung_tu_choi(grant_id, quyen_id, nguoi_tao_id, tao_luc)
                    VALUES (?, ?, ?, TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00'))
                    """,
                    grantId,
                    perm.id(),
                    actorUserId);
        }
    }

    private long bumpUserAuthzVersion(long userId) {
        Long next = jdbc.queryForObject(
                """
                SET NOCOUNT ON;
                UPDATE dbo.nguoi_dung
                SET authz_version = authz_version + 1,
                    thoi_diem_cap_nhat = TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00')
                OUTPUT inserted.authz_version
                WHERE id = ? AND thoi_diem_xoa IS NULL;
                """,
                Long.class,
                userId);
        if (next == null) {
            throw AuthzAdminHttp.notFound("Không tìm thấy người dùng.");
        }
        return next;
    }
}
