package pbl6.ctsv.foundation.authz;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.auth.AuthAdminGuardHook;
import pbl6.ctsv.auth.AuthIdentityReadPort;
import pbl6.ctsv.foundation.authz.AuthzWebAdvice.AuthzException;
import pbl6.ctsv.foundation.authz.AuthzWebAdvice.FieldError;
import pbl6.ctsv.foundation.authz.PermissionResolver.GrantModuleCode;
import pbl6.ctsv.foundation.authz.PermissionResolver.PermissionCatalog;

/**
 * Stateless cross-layer L0/L1 admin protection guard and concurrency lock coordinator.
 * All methods require an active root SQL transaction and never open REQUIRES_NEW.
 */
public final class AdminProtectionGuard implements AuthAdminGuardHook {

    public static final String ADMIN_APPLOCK_RESOURCE = "ctsv:authz:admin-ctsv-guard";
    private static final int APPLOCK_TIMEOUT_MS = 5000;
    private static final Set<String> STAFF_REQUIRED_DIRECT_ROLES =
            Set.of("cv_ctsv", "pho_truong_phong", "pho_hieu_truong");

    private final JdbcTemplate jdbc;
    private final AuthIdentityReadPort authReadPort;
    private final String trustedIssuer;

    public AdminProtectionGuard(JdbcTemplate jdbc, AuthIdentityReadPort authReadPort, String trustedIssuer) {
        this.jdbc = jdbc;
        this.authReadPort = authReadPort;
        this.trustedIssuer = trustedIssuer;
    }

    /** Materializes physical SQL TX (@@TRANCOUNT > 0) then acquires Exclusive Transaction applock; throws AuthzException on failure. */
    public void acquireAdminGuardLock() {
        if (!tryAcquireAdminGuardLock()) {
            throw AuthzException.unavailable();
        }
    }

    /** Hook entry point for AuthAdministration; never throws AuthzException so L0 stays on AuthFailure. */
    @Override
    public boolean tryAcquireAdminGuardLock() {
        requireActiveTransaction();
        jdbc.query("SELECT id FROM dbo.authz_catalog_meta WHERE id = 1", (rs, n) -> rs.getInt(1));
        Integer tranCount = jdbc.queryForObject("SELECT @@TRANCOUNT", Integer.class);
        if (tranCount == null || tranCount < 1) {
            return false;
        }
        Integer result = jdbc.queryForObject(
                """
                SET NOCOUNT ON;
                DECLARE @result int;
                EXEC @result = sys.sp_getapplock
                    @Resource = ?,
                    @LockMode = 'Exclusive',
                    @LockOwner = 'Transaction',
                    @LockTimeout = ?;
                SELECT @result;
                """,
                Integer.class,
                ADMIN_APPLOCK_RESOURCE,
                APPLOCK_TIMEOUT_MS);
        return result != null && result >= 0;
    }

    /** Locks L0 Auth accounts (UUID.compareTo ascending) then L1 nguoi_dung rows (ID ascending). */
    public void lockAccountsThenUsers(Collection<UUID> authAccountIds, Collection<Long> userIds) {
        requireActiveTransaction();
        if (authAccountIds != null && !authAccountIds.isEmpty()) {
            authReadPort.lockAndReadAccountsInCurrentTx(authAccountIds);
        }
        lockUsersAscending(userIds);
    }

    /** Locks L1 dbo.nguoi_dung rows in ascending ID order with UPDLOCK, HOLDLOCK to prevent phantom overlaps. */
    public void lockUsersAscending(Collection<Long> userIds) {
        requireActiveTransaction();
        if (userIds == null || userIds.isEmpty()) {
            return;
        }
        var sorted = userIds.stream().filter(Objects::nonNull).distinct().sorted().toList();
        for (long userId : sorted) {
            jdbc.query(
                    "SELECT id FROM dbo.nguoi_dung WITH (UPDLOCK, HOLDLOCK) WHERE id = ?",
                    (rs, n) -> rs.getLong(1),
                    userId);
        }
    }

    /** Captures both indefinite-valid and any-active admin_ctsv sets under lock at SQL @now in one SQL + Auth pass. */
    @Override
    public PreMutationSnapshot captureAdminCtsvSnapshotBeforeAuthMutation() {
        requireActiveTransaction();
        var candidatesByUser = new LinkedHashMap<Long, Set<UUID>>();
        var indefiniteUsers = new LinkedHashSet<Long>();

        jdbc.query(
                """
                DECLARE @now datetimeoffset(7) = TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00');
                SELECT p.nguoi_dung_id,
                       d.ma_chu_the_dang_nhap,
                       MAX(CASE WHEN p.hieu_luc_den IS NULL THEN 1 ELSE 0 END) AS has_indefinite
                FROM dbo.phan_quyen_nguoi_dung p
                JOIN dbo.vai_tro r ON r.id = p.vai_tro_id
                JOIN dbo.nguoi_dung u ON u.id = p.nguoi_dung_id
                JOIN dbo.dinh_danh_dang_nhap d ON d.nguoi_dung_id = u.id
                WHERE p.ma_phan_he = N'CTSV'
                  AND p.la_grant_chuan = 1
                  AND p.don_vi_id IS NULL
                  AND (p.hieu_luc_den IS NULL OR p.hieu_luc_den > @now)
                  AND p.hieu_luc_tu <= @now
                  AND r.ma = N'admin_ctsv'
                  AND r.dang_hoat_dong = 1
                  AND u.dang_hoat_dong = 1
                  AND u.thoi_diem_xoa IS NULL
                  AND d.thoi_diem_xac_minh IS NOT NULL
                  AND d.ma_nha_cung_cap = ?
                  AND d.ma_nha_cung_cap COLLATE Latin1_General_100_BIN2 = ?
                GROUP BY p.nguoi_dung_id, d.ma_chu_the_dang_nhap
                """,
                rs -> {
                    long userId = rs.getLong("nguoi_dung_id");
                    UUID accountId = parseCanonicalUuidOrNull(rs.getString("ma_chu_the_dang_nhap"));
                    if (accountId != null) {
                        candidatesByUser.computeIfAbsent(userId, ignored -> new LinkedHashSet<>()).add(accountId);
                        if (rs.getInt("has_indefinite") == 1) {
                            indefiniteUsers.add(userId);
                        }
                    }
                },
                trustedIssuer,
                trustedIssuer);

        if (candidatesByUser.isEmpty()) {
            return new PreMutationSnapshot(Set.of(), Set.of());
        }
        // Exclusive sp_getapplock already serializes all L0/L1 admin-affecting writes; reading candidate Auth accounts
        // without extra UPDLOCK avoids locking unrelated admins against concurrent login/refresh/password-reset TXs.
        var validAccountCache = new LinkedHashMap<UUID, Boolean>();
        var validActive = new LinkedHashSet<Long>();
        var validIndefinite = new LinkedHashSet<Long>();
        for (var entry : candidatesByUser.entrySet()) {
            boolean hasValidAccount = false;
            for (var accountId : entry.getValue()) {
                boolean valid = validAccountCache.computeIfAbsent(accountId, id -> {
                    var state = authReadPort.findAccountStateInCurrentTx(id, false);
                    return state.isPresent() && state.get().active() && state.get().ctsvAccess();
                });
                if (valid) {
                    hasValidAccount = true;
                    break;
                }
            }
            if (hasValidAccount) {
                long userId = entry.getKey();
                validActive.add(userId);
                if (indefiniteUsers.contains(userId)) {
                    validIndefinite.add(userId);
                }
            }
        }
        return new PreMutationSnapshot(Set.copyOf(validIndefinite), Set.copyOf(validActive));
    }

    /** Returns distinct nguoi_dung.id qualifying as valid indefinite active admin_ctsv at SQL @now. */
    public Set<Long> findValidIndefiniteAdminCtsvUserIds() {
        return captureAdminCtsvSnapshotBeforeAuthMutation().validIndefiniteAdminUserIds();
    }

    /** Returns distinct nguoi_dung.id holding any currently active admin_ctsv grant (finite or indefinite) at SQL @now. */
    public Set<Long> findActiveAdminCtsvUserIds() {
        return captureAdminCtsvSnapshotBeforeAuthMutation().activeAdminUserIds();
    }

    /**
     * Evaluates post-mutation admin_ctsv invariants in the same TX:
     * Priority 1: SELF_LOCKOUT_FORBIDDEN (covers finite and indefinite self-revocation/self-time-bomb).
     * Priority 2: LAST_ADMIN_PROTECTED (requires >= 1 valid indefinite admin_ctsv when a previously valid indefinite admin was affected).
     */
    public void verifyAdminCtsvInvariant(
            long actorUserId, Set<Long> affectedUserIds, PreMutationSnapshot before) {
        requireActiveTransaction();
        if (affectedUserIds == null || affectedUserIds.isEmpty() || before == null) {
            return;
        }
        var violation = evaluateViolation(Set.of(actorUserId), affectedUserIds, before);
        if (violation.isEmpty()) {
            return;
        }
        throw switch (violation.get()) {
            case SELF_LOCKOUT_FORBIDDEN -> AuthzException.selfLockout();
            case LAST_ADMIN_PROTECTED -> AuthzException.lastAdminProtected();
            case DEPENDENCY_UNAVAILABLE -> AuthzException.unavailable();
        };
    }

    /** Cross-layer hook invoked by AuthAdministration after L0 role revoke or account disable in the same root TX. */
    @Override
    public Optional<Violation> verifyAdminCtsvAfterAuthMutation(
            UUID actorAccountId, Collection<UUID> affectedAccountIds, PreMutationSnapshot before) {
        requireActiveTransaction();
        if (affectedAccountIds == null || affectedAccountIds.isEmpty() || before == null) {
            return Optional.empty();
        }
        var affectedUsers = findL1UsersForAccounts(affectedAccountIds);
        if (affectedUsers.isEmpty()) {
            return Optional.empty();
        }
        var actorUsers = actorAccountId == null ? Set.<Long>of() : findL1UsersForAccounts(List.of(actorAccountId));
        return evaluateViolation(actorUsers, affectedUsers, before);
    }

    public void requireNotProtectedRole(PermissionCatalog catalog, String roleCode) {
        var role = catalog == null ? null : catalog.roles().get(roleCode);
        if (role != null && role.protectedRole()) {
            throw AuthzException.conflict(
                    "PROTECTED_ROLE_LOCKED",
                    "Vai trò được bảo vệ",
                    "Không thể tắt vai trò quản trị được bảo vệ.");
        }
    }

    public void requireNotProtectedPermission(PermissionCatalog catalog, String permissionCode) {
        var perm = catalog == null ? null : catalog.permissions().get(permissionCode);
        if (perm != null && perm.protectedPermission()) {
            throw AuthzException.conflict(
                    "PROTECTED_PERMISSION_LOCKED",
                    "Quyền được bảo vệ",
                    "Không thể tắt, gỡ hoặc chặn quyền được bảo vệ.");
        }
    }

    public void requireStaffIdentityIfRequired(String roleCode, boolean hasStaffProfile) {
        if (STAFF_REQUIRED_DIRECT_ROLES.contains(roleCode) && !hasStaffProfile) {
            throw AuthzException.unprocessable(
                    "STAFF_IDENTITY_REQUIRED",
                    "Thiếu hồ sơ cán bộ",
                    "Vai trò nghiệp vụ trực tiếp yêu cầu người dùng đã gắn hồ sơ cán bộ.",
                    List.of(new FieldError("userId", "Người dùng chưa có hồ sơ cán bộ hợp lệ.", "STAFF_IDENTITY_REQUIRED")));
        }
    }

    /**
     * Checks same-(user, role, module) interval overlap on canonical grants (la_grant_chuan = 1)
     * after dbo.nguoi_dung is locked with UPDLOCK, HOLDLOCK. Empty [t, t) and adjacent intervals do not overlap.
     */
    public void requireNoSameRoleOverlap(
            long userId,
            long roleId,
            GrantModuleCode moduleCode,
            OffsetDateTime newFrom,
            OffsetDateTime newTo,
            Long excludeGrantId) {
        requireActiveTransaction();
        if (moduleCode == null || newFrom == null) {
            throw AuthzException.validation(
                    "Thiếu thời điểm bắt đầu hiệu lực.",
                    List.of(new FieldError("effectiveFrom", "Thời điểm bắt đầu hiệu lực là bắt buộc.", "VALIDATION_ERROR")));
        }
        if (newTo != null && newTo.isBefore(newFrom)) {
            throw AuthzException.validation(
                    "Thời điểm kết thúc hiệu lực không được nhỏ hơn thời điểm bắt đầu.",
                    List.of(new FieldError("effectiveTo", "Thời điểm kết thúc không hợp lệ.", "VALIDATION_ERROR")));
        }
        if (newTo != null && newTo.isEqual(newFrom)) {
            return;
        }

        var sql = new StringBuilder("""
                SELECT COUNT(*)
                FROM dbo.phan_quyen_nguoi_dung
                WHERE nguoi_dung_id = ?
                  AND vai_tro_id = ?
                  AND ma_phan_he = ?
                  AND la_grant_chuan = 1
                  AND (hieu_luc_den IS NULL OR hieu_luc_tu < hieu_luc_den)
                  AND (hieu_luc_den IS NULL OR ? < hieu_luc_den)
                """);
        var args = new ArrayList<Object>();
        args.add(userId);
        args.add(roleId);
        args.add(moduleCode.name());
        args.add(newFrom);

        if (excludeGrantId != null) {
            sql.append(" AND id <> ?");
            args.add(excludeGrantId);
        }
        if (newTo != null) {
            sql.append(" AND hieu_luc_tu < ?");
            args.add(newTo);
        }

        Integer overlapCount = jdbc.queryForObject(sql.toString(), Integer.class, args.toArray());
        if (overlapCount != null && overlapCount > 0) {
            throw AuthzException.conflict(
                    "GRANT_TIME_OVERLAP",
                    "Trùng khoảng hiệu lực",
                    "Đã tồn tại bản cấp hiệu lực chồng khoảng cho cùng người dùng, vai trò và phân hệ.");
        }
    }

    private Optional<Violation> evaluateViolation(
            Set<Long> actorUserIds, Set<Long> affectedUserIds, PreMutationSnapshot before) {
        boolean touchedAnyActiveAdmin = affectedUserIds.stream()
                .anyMatch(id -> before.activeAdminUserIds().contains(id) || before.validIndefiniteAdminUserIds().contains(id));
        if (!touchedAnyActiveAdmin) {
            return Optional.empty();
        }
        var after = captureAdminCtsvSnapshotBeforeAuthMutation();
        for (long actorUserId : actorUserIds) {
            if (!affectedUserIds.contains(actorUserId)) {
                continue;
            }
            boolean lostIndefinite = before.validIndefiniteAdminUserIds().contains(actorUserId)
                    && !after.validIndefiniteAdminUserIds().contains(actorUserId);
            boolean lostActive = before.activeAdminUserIds().contains(actorUserId)
                    && !after.activeAdminUserIds().contains(actorUserId);
            if (lostIndefinite || lostActive) {
                return Optional.of(Violation.SELF_LOCKOUT_FORBIDDEN);
            }
        }
        boolean touchedAnyValidIndefiniteAdmin = affectedUserIds.stream()
                .anyMatch(before.validIndefiniteAdminUserIds()::contains);
        if (touchedAnyValidIndefiniteAdmin && after.validIndefiniteAdminUserIds().isEmpty()) {
            return Optional.of(Violation.LAST_ADMIN_PROTECTED);
        }
        return Optional.empty();
    }

    private Set<Long> findL1UsersForAccounts(Collection<UUID> accountIds) {
        var result = new LinkedHashSet<Long>();
        for (var accountId : accountIds) {
            if (accountId == null) {
                continue;
            }
            var rows = jdbc.query(
                    """
                    SELECT DISTINCT d.nguoi_dung_id
                    FROM dbo.dinh_danh_dang_nhap d
                    WHERE d.ma_nha_cung_cap = ?
                      AND d.ma_chu_the_dang_nhap = ?
                      AND d.ma_nha_cung_cap COLLATE Latin1_General_100_BIN2 = ?
                      AND d.ma_chu_the_dang_nhap COLLATE Latin1_General_100_BIN2 = ?
                      AND d.thoi_diem_xac_minh IS NOT NULL
                    """,
                    (rs, n) -> rs.getLong(1),
                    trustedIssuer,
                    accountId.toString(),
                    trustedIssuer,
                    accountId.toString());
            result.addAll(rows);
        }
        return Set.copyOf(result);
    }

    private static void requireActiveTransaction() {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("AdminProtectionGuard requires an active root transaction");
        }
    }

    public static UUID parseCanonicalUuidOrNull(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            UUID parsed = UUID.fromString(raw);
            return parsed.toString().equals(raw) ? parsed : null;
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }
}
