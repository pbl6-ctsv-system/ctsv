package pbl6.ctsv.foundation.authz;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.auth.AuthAccess.Principal;
import pbl6.ctsv.auth.AuthAdminGuardHook;
import pbl6.ctsv.auth.AuthFailure;
import pbl6.ctsv.auth.AuthzAuthTestBridge;
import pbl6.ctsv.foundation.authz.AuthzWebAdvice.AuthzException;
import pbl6.ctsv.foundation.authz.PermissionResolver.GrantModuleCode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Real SQL Server V79 IT for cross-layer admin_ctsv protection, independent AUTH_ADMIN guard (with Foundation ON/OFF),
 * protected catalog/staff/overlap guards, and 2-connection CountDownLatch concurrency races (0 Error 1205 deadlocks).
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AuthzAdminGuardIT {

    private DataSource source;
    private JdbcTemplate jdbc;
    private DataSourceTransactionManager txManager;
    private TransactionTemplate tx;
    private long authAdminRoleId;
    private long ctsvUserRoleId;
    private long adminCtsvL1RoleId;
    private long cvCtsvL1RoleId;

    private final List<Long> createdUsers = new ArrayList<>();
    private final List<UUID> createdAuthAccounts = new ArrayList<>();

    @BeforeAll
    void connectFreshDatabase() throws Exception {
        source = AuthzTestDatabase.migrateFresh();
        jdbc = new JdbcTemplate(source);
        txManager = new DataSourceTransactionManager(source);
        tx = new TransactionTemplate(txManager);
        tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRED);
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);

        authAdminRoleId = jdbc.queryForObject("SELECT ID FROM dbo.VaiTro WHERE MaVaiTro = N'AUTH_ADMIN'", Long.class);
        ctsvUserRoleId = jdbc.queryForObject("SELECT ID FROM dbo.VaiTro WHERE MaVaiTro = N'CTSV_USER'", Long.class);
        adminCtsvL1RoleId = jdbc.queryForObject("SELECT id FROM dbo.vai_tro WHERE ma = N'admin_ctsv'", Long.class);
        cvCtsvL1RoleId = jdbc.queryForObject("SELECT id FROM dbo.vai_tro WHERE ma = N'cv_ctsv'", Long.class);
    }

    @AfterEach
    void cleanupSyntheticFixtures() {
        for (long userId : createdUsers) {
            jdbc.update(
                    "DELETE FROM dbo.phan_quyen_nguoi_dung_tu_choi WHERE grant_id IN (SELECT id FROM dbo.phan_quyen_nguoi_dung WHERE nguoi_dung_id = ?)",
                    userId);
            jdbc.update("DELETE FROM dbo.phan_quyen_nguoi_dung WHERE nguoi_dung_id = ?", userId);
            jdbc.update("DELETE FROM dbo.dinh_danh_dang_nhap WHERE nguoi_dung_id = ?", userId);
            jdbc.update("DELETE FROM dbo.can_bo WHERE nguoi_dung_id = ?", userId);
            // dbo.nguoi_dung has 94 incoming FKs (SQL Server 2022 Error 8624 on hard DELETE); soft-delete matches production.
            jdbc.update(
                    "UPDATE dbo.nguoi_dung SET dang_hoat_dong = 0, thoi_diem_xoa = TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00') WHERE id = ?",
                    userId);
        }
        createdUsers.clear();

        for (UUID accountId : createdAuthAccounts) {
            jdbc.update("DELETE FROM dbo.TaiKhoan_VaiTro WHERE TaiKhoanID = ?", accountId.toString());
            jdbc.update(
                    "UPDATE dbo.TaiKhoan SET TrangThai = 0, PhienBanToken = PhienBanToken + 1 WHERE ID = ? AND TrangThai = 1",
                    accountId.toString());
        }
        createdAuthAccounts.clear();

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.nguoi_dung WHERE thoi_diem_xoa IS NULL", Long.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.phan_quyen_nguoi_dung", Long.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.phan_quyen_nguoi_dung_tu_choi", Long.class)).isZero();
    }

    @Test
    void protectsAdminCtsvFourInvariantsPrioritySelfLockoutAndDistinctUserCount() {
        var hookRef = new AtomicReference<AuthAdminGuardHook>();
        var auth = AuthzAuthTestBridge.create(jdbc, txManager, hookRef::get);
        var guard = new AdminProtectionGuard(jdbc, auth.readPort(), auth.issuer());
        hookRef.set(guard);

        var admin1 = createVerifiedAdminCtsv("admin1", true, true);
        // Add a second verified binding to admin1 to verify distinct nguoi_dung.id counting (still counts as 1!)
        UUID extraAccount = createAuthAccount("admin1-extra", false, true);
        bindAuthAccount(admin1.userId, auth.issuer(), extraAccount);

        // 1. Self-lockout priority over LAST_ADMIN_PROTECTED when actor is the sole admin
        assertThatThrownBy(() -> tx.executeWithoutResult(status -> {
            guard.acquireAdminGuardLock();
            guard.lockAccountsThenUsers(List.of(admin1.accountId), List.of(admin1.userId));
            var before = guard.captureAdminCtsvSnapshotBeforeAuthMutation();
            assertThat(before.validIndefiniteAdminUserIds()).containsExactly(admin1.userId);
            jdbc.update(
                    "UPDATE dbo.phan_quyen_nguoi_dung SET hieu_luc_den = TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00') WHERE id = ?",
                    admin1.grantId);
            guard.verifyAdminCtsvInvariant(admin1.userId, Set.of(admin1.userId), before);
        })).isInstanceOfSatisfying(AuthzException.class, ex -> {
            assertThat(ex.status()).isEqualTo(409);
            assertThat(ex.errorCode()).isEqualTo("SELF_LOCKOUT_FORBIDDEN");
        });

        // 2. Time-bomb effectiveTo = NOW + 5s on sole admin -> 409 LAST_ADMIN_PROTECTED (called by another actor)
        long otherActor = createL1User("other-actor", false);
        assertThatThrownBy(() -> tx.executeWithoutResult(status -> {
            guard.acquireAdminGuardLock();
            guard.lockUsersAscending(List.of(otherActor, admin1.userId));
            var before = guard.captureAdminCtsvSnapshotBeforeAuthMutation();
            jdbc.update(
                    "UPDATE dbo.phan_quyen_nguoi_dung SET hieu_luc_den = DATEADD(second, 5, TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00')) WHERE id = ?",
                    admin1.grantId);
            guard.verifyAdminCtsvInvariant(otherActor, Set.of(admin1.userId), before);
        })).isInstanceOfSatisfying(AuthzException.class, ex -> {
            assertThat(ex.status()).isEqualTo(409);
            assertThat(ex.errorCode()).isEqualTo("LAST_ADMIN_PROTECTED");
        });

        // 3. Pushing effectiveFrom > NOW on sole admin -> 409 LAST_ADMIN_PROTECTED
        assertThatThrownBy(() -> tx.executeWithoutResult(status -> {
            guard.acquireAdminGuardLock();
            guard.lockUsersAscending(List.of(otherActor, admin1.userId));
            var before = guard.captureAdminCtsvSnapshotBeforeAuthMutation();
            jdbc.update(
                    "UPDATE dbo.phan_quyen_nguoi_dung SET hieu_luc_tu = DATEADD(hour, 1, TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00')) WHERE id = ?",
                    admin1.grantId);
            guard.verifyAdminCtsvInvariant(otherActor, Set.of(admin1.userId), before);
        })).isInstanceOfSatisfying(AuthzException.class, ex -> assertThat(ex.errorCode()).isEqualTo("LAST_ADMIN_PROTECTED"));

        // 4. Soft-disabling L1A nguoi_dung.dang_hoat_dong = 0 on sole admin -> 409 LAST_ADMIN_PROTECTED
        assertThatThrownBy(() -> tx.executeWithoutResult(status -> {
            guard.acquireAdminGuardLock();
            guard.lockUsersAscending(List.of(otherActor, admin1.userId));
            var before = guard.captureAdminCtsvSnapshotBeforeAuthMutation();
            jdbc.update("UPDATE dbo.nguoi_dung SET dang_hoat_dong = 0 WHERE id = ?", admin1.userId);
            guard.verifyAdminCtsvInvariant(otherActor, Set.of(admin1.userId), before);
        })).isInstanceOfSatisfying(AuthzException.class, ex -> assertThat(ex.errorCode()).isEqualTo("LAST_ADMIN_PROTECTED"));

        // 5. Removing all verified bindings of sole admin -> 409 LAST_ADMIN_PROTECTED
        assertThatThrownBy(() -> tx.executeWithoutResult(status -> {
            guard.acquireAdminGuardLock();
            guard.lockUsersAscending(List.of(otherActor, admin1.userId));
            var before = guard.captureAdminCtsvSnapshotBeforeAuthMutation();
            jdbc.update("DELETE FROM dbo.dinh_danh_dang_nhap WHERE nguoi_dung_id = ?", admin1.userId);
            guard.verifyAdminCtsvInvariant(otherActor, Set.of(admin1.userId), before);
        })).isInstanceOfSatisfying(AuthzException.class, ex -> assertThat(ex.errorCode()).isEqualTo("LAST_ADMIN_PROTECTED"));

        // 6. Batch revoke of BOTH admins in 1 TX -> 409 LAST_ADMIN_PROTECTED, while self-revoke with 2 admins -> SELF_LOCKOUT
        var admin2 = createVerifiedAdminCtsv("admin2", false, true);
        assertThatThrownBy(() -> tx.executeWithoutResult(status -> {
            guard.acquireAdminGuardLock();
            guard.lockUsersAscending(List.of(admin1.userId, admin2.userId));
            var before = guard.captureAdminCtsvSnapshotBeforeAuthMutation();
            assertThat(before.validIndefiniteAdminUserIds()).containsExactlyInAnyOrder(admin1.userId, admin2.userId);
            jdbc.update(
                    "UPDATE dbo.phan_quyen_nguoi_dung SET hieu_luc_den = TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00') WHERE id = ?",
                    admin1.grantId);
            guard.verifyAdminCtsvInvariant(admin1.userId, Set.of(admin1.userId), before);
        })).isInstanceOfSatisfying(AuthzException.class, ex -> assertThat(ex.errorCode()).isEqualTo("SELF_LOCKOUT_FORBIDDEN"));

        // 7. Finite-term active admin_ctsv attempting self-revoke (even with indefinite admin1 present) -> SELF_LOCKOUT_FORBIDDEN
        var finiteAdmin = createVerifiedAdminCtsv("finite-admin", false, true, 3600);
        assertThatThrownBy(() -> tx.executeWithoutResult(status -> {
            guard.acquireAdminGuardLock();
            guard.lockUsersAscending(List.of(finiteAdmin.userId));
            var before = guard.captureAdminCtsvSnapshotBeforeAuthMutation();
            assertThat(before.validIndefiniteAdminUserIds()).doesNotContain(finiteAdmin.userId);
            assertThat(before.activeAdminUserIds()).contains(finiteAdmin.userId);
            jdbc.update(
                    "UPDATE dbo.phan_quyen_nguoi_dung SET hieu_luc_den = TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00') WHERE id = ?",
                    finiteAdmin.grantId);
            guard.verifyAdminCtsvInvariant(finiteAdmin.userId, Set.of(finiteAdmin.userId), before);
        })).isInstanceOfSatisfying(AuthzException.class, ex -> assertThat(ex.errorCode()).isEqualTo("SELF_LOCKOUT_FORBIDDEN"));

        assertThatThrownBy(() -> tx.executeWithoutResult(status -> {
            guard.acquireAdminGuardLock();
            guard.lockUsersAscending(List.of(otherActor, admin1.userId, admin2.userId));
            var before = guard.captureAdminCtsvSnapshotBeforeAuthMutation();
            jdbc.update(
                    "UPDATE dbo.phan_quyen_nguoi_dung SET hieu_luc_den = TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00') WHERE id IN (?, ?)",
                    admin1.grantId, admin2.grantId);
            guard.verifyAdminCtsvInvariant(otherActor, Set.of(admin1.userId, admin2.userId), before);
        })).isInstanceOfSatisfying(AuthzException.class, ex -> assertThat(ex.errorCode()).isEqualTo("LAST_ADMIN_PROTECTED"));
    }

    @Test
    void enforcesCatalogProtectionStaffIdentityAndSameRoleOverlapGuards() {
        var auth = AuthzAuthTestBridge.create(jdbc, txManager, () -> null);
        var guard = new AdminProtectionGuard(jdbc, auth.readPort(), auth.issuer());
        var catalog = new PermissionCatalogCache(jdbc, Clock.systemUTC()).currentSnapshot();

        assertThatThrownBy(() -> guard.requireNotProtectedRole(catalog, "admin_ctsv"))
                .isInstanceOfSatisfying(AuthzException.class, ex -> assertThat(ex.errorCode()).isEqualTo("PROTECTED_ROLE_LOCKED"));
        assertThatThrownBy(() -> guard.requireNotProtectedPermission(catalog, "ctsv.roles.manage"))
                .isInstanceOfSatisfying(AuthzException.class, ex -> assertThat(ex.errorCode()).isEqualTo("PROTECTED_PERMISSION_LOCKED"));
        // ctsv.sync.manage is NOT protected (can be unticked/denied per grant)
        guard.requireNotProtectedPermission(catalog, "ctsv.sync.manage");

        // Business direct roles require staffId; admin_ctsv does not
        guard.requireStaffIdentityIfRequired("admin_ctsv", false);
        assertThatThrownBy(() -> guard.requireStaffIdentityIfRequired("cv_ctsv", false))
                .isInstanceOfSatisfying(AuthzException.class, ex -> {
                    assertThat(ex.status()).isEqualTo(422);
                    assertThat(ex.errorCode()).isEqualTo("STAFF_IDENTITY_REQUIRED");
                });
        guard.requireStaffIdentityIfRequired("cv_ctsv", true);

        // Same-role overlap blocked, different role on same module allowed, adjacent interval allowed
        long staffUser = createL1User("staff-overlap", true);
        OffsetDateTime t1 = OffsetDateTime.of(2026, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC);
        OffsetDateTime t2 = OffsetDateTime.of(2026, 6, 1, 0, 0, 0, 0, ZoneOffset.UTC);
        OffsetDateTime t3 = OffsetDateTime.of(2026, 12, 1, 0, 0, 0, 0, ZoneOffset.UTC);

        tx.executeWithoutResult(status -> {
            guard.lockUsersAscending(List.of(staffUser));
            long existingGrantId = jdbc.queryForObject(
                    """
                    SET NOCOUNT ON;
                    INSERT dbo.phan_quyen_nguoi_dung(
                        nguoi_dung_id, vai_tro_id, ma_phan_he, don_vi_id, bao_gom_don_vi_con,
                        hieu_luc_tu, hieu_luc_den, nguoi_cap_quyen_id, thoi_diem_tao, la_grant_chuan)
                    VALUES (?, ?, N'DRL', NULL, 0, ?, ?, ?, TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00'), 1);
                    SELECT CAST(SCOPE_IDENTITY() AS bigint);
                    """,
                    Long.class,
                    staffUser, cvCtsvL1RoleId, t1, t2, staffUser);

            // Overlapping same role -> 409 GRANT_TIME_OVERLAP (both bounded and indefinite newTo == null)
            assertThatThrownBy(() -> guard.requireNoSameRoleOverlap(
                    staffUser, cvCtsvL1RoleId, GrantModuleCode.DRL, t1.plusDays(10), t3, null))
                    .isInstanceOfSatisfying(AuthzException.class, ex -> assertThat(ex.errorCode()).isEqualTo("GRANT_TIME_OVERLAP"));
            assertThatThrownBy(() -> guard.requireNoSameRoleOverlap(
                    staffUser, cvCtsvL1RoleId, GrantModuleCode.DRL, t1.plusDays(10), null, null))
                    .isInstanceOfSatisfying(AuthzException.class, ex -> assertThat(ex.errorCode()).isEqualTo("GRANT_TIME_OVERLAP"));

            // Self-update excluding existingGrantId -> allowed; indefinite starting at t2 -> allowed
            guard.requireNoSameRoleOverlap(staffUser, cvCtsvL1RoleId, GrantModuleCode.DRL, t1, t3, existingGrantId);
            guard.requireNoSameRoleOverlap(staffUser, cvCtsvL1RoleId, GrantModuleCode.DRL, t2, null, null);

            // Empty [t, t) even with different timezone offsets (Z vs +07:00) -> does NOT overlap
            OffsetDateTime sameInstantPlus7 = t1.plusDays(15).withOffsetSameInstant(ZoneOffset.ofHours(7));
            guard.requireNoSameRoleOverlap(staffUser, cvCtsvL1RoleId, GrantModuleCode.DRL, t1.plusDays(15), sameInstantPlus7, null);

            // Inverted interval newTo < newFrom -> 400 VALIDATION_ERROR
            assertThatThrownBy(() -> guard.requireNoSameRoleOverlap(
                    staffUser, cvCtsvL1RoleId, GrantModuleCode.DRL, t2, t1, null))
                    .isInstanceOfSatisfying(AuthzException.class, ex -> {
                        assertThat(ex.status()).isEqualTo(400);
                        assertThat(ex.errorCode()).isEqualTo("VALIDATION_ERROR");
                    });

            // Different role (pho_truong_phong) on same overlapping [t1, t2) -> allowed
            long ptpRoleId = jdbc.queryForObject("SELECT id FROM dbo.vai_tro WHERE ma = N'pho_truong_phong'", Long.class);
            guard.requireNoSameRoleOverlap(staffUser, ptpRoleId, GrantModuleCode.DRL, t1, t2, null);
        });
    }

    @Test
    void enforcesCrossLayerL0MutationGuardAndIndependentAuthAdminGuardWhenFoundationOff() {
        // Part A: Foundation OFF (guardHook == null) -> independent AUTH_ADMIN guard still runs!
        var authStandalone = AuthzAuthTestBridge.create(jdbc, txManager, () -> null);
        UUID authAdmin1 = createAuthAccount("standalone-aa1", true, false);
        UUID authAdmin2 = createAuthAccount("standalone-aa2", true, false);
        var p1 = authStandalone.principal(authAdmin1, 0L);

        // Cannot self-revoke AUTH_ADMIN or self-disable even when another AUTH_ADMIN exists
        String etag1 = authStandalone.readEtag(p1, authAdmin1);
        assertThatThrownBy(() -> authStandalone.revokeRole(p1, authAdmin1, authAdminRoleId, etag1))
                .isInstanceOfSatisfying(AuthFailure.class, ex -> {
                    assertThat(ex.status()).isEqualTo(409);
                    assertThat(ex.code()).isEqualTo("SELF_LOCKOUT_FORBIDDEN");
                });
        assertThatThrownBy(() -> authStandalone.disableAccount(p1, authAdmin1, etag1, "Self lock attempt"))
                .isInstanceOfSatisfying(AuthFailure.class, ex -> {
                    assertThat(ex.status()).isEqualTo(409);
                    assertThat(ex.code()).isEqualTo("SELF_LOCKOUT_FORBIDDEN");
                });

        // Admin1 CAN disable Admin2 (still leaves Admin1 active)
        String etag2 = authStandalone.readEtag(p1, authAdmin2);
        authStandalone.disableAccount(p1, authAdmin2, etag2, "Disable second admin");

        // Now Admin1 is the SOLE active AUTH_ADMIN (no L1 user, no CTSV_USER).
        // Exercise BOTH countActiveAuthAdmins() < 1 -> 409 LAST_ADMIN_PROTECTED branches via an operator holding
        // auth.accounts.manage through a non-AUTH_ADMIN role (temporarily mapped on CTSV_USER and cleaned in finally).
        long manageFuncId = jdbc.queryForObject(
                "SELECT ID FROM dbo.ChucNang WHERE MaChucNang = N'auth.accounts.manage'", Long.class);
        UUID nonAuthAdminOperator = createAuthAccount("standalone-op", false, true);
        jdbc.update("INSERT dbo.VaiTro_ChucNang(VaiTroID, ChucNangID) VALUES (?, ?)", ctsvUserRoleId, manageFuncId);
        try {
            var opPrincipal = authStandalone.principal(nonAuthAdminOperator, 0L);
            String admin1Etag = authStandalone.readEtag(opPrincipal, authAdmin1);
            assertThatThrownBy(() -> authStandalone.revokeRole(opPrincipal, authAdmin1, authAdminRoleId, admin1Etag))
                    .isInstanceOfSatisfying(AuthFailure.class, ex -> {
                        assertThat(ex.status()).isEqualTo(409);
                        assertThat(ex.code()).isEqualTo("LAST_ADMIN_PROTECTED");
                    });
            assertThatThrownBy(() -> authStandalone.disableAccount(opPrincipal, authAdmin1, admin1Etag, "Lock sole AUTH_ADMIN"))
                    .isInstanceOfSatisfying(AuthFailure.class, ex -> {
                        assertThat(ex.status()).isEqualTo(409);
                        assertThat(ex.code()).isEqualTo("LAST_ADMIN_PROTECTED");
                    });
        } finally {
            jdbc.update(
                    "DELETE FROM dbo.VaiTro_ChucNang WHERE VaiTroID = ? AND ChucNangID = ?",
                    ctsvUserRoleId, manageFuncId);
        }

        // Part B: Foundation ON -> L0 disable / revoke ctsv.access on sole admin_ctsv is blocked in the same root TX!
        var hookRef = new AtomicReference<AuthAdminGuardHook>();
        var authWithFoundation = AuthzAuthTestBridge.create(jdbc, txManager, hookRef::get);
        var guard = new AdminProtectionGuard(jdbc, authWithFoundation.readPort(), authWithFoundation.issuer());
        hookRef.set(guard);

        // Standby L1 admin_ctsv whose L0 account NEVER held ctsv.access: locking it must NOT false-positive 409!
        var standbyNoCtsv = createVerifiedAdminCtsv("standby-no-ctsv", false, false);
        var actorP1 = authWithFoundation.principal(authAdmin1, 0L);
        String standbyEtag = authWithFoundation.readEtag(actorP1, standbyNoCtsv.accountId);
        authWithFoundation.disableAccount(actorP1, standbyNoCtsv.accountId, standbyEtag, "Lock standby without ctsv.access");

        // Hook applock failure must surface cleanly as AuthFailure(503, DEPENDENCY_UNAVAILABLE), never AuthzException!
        var failingHookAuth = AuthzAuthTestBridge.create(jdbc, txManager, () -> new AuthAdminGuardHook() {
            @Override
            public boolean tryAcquireAdminGuardLock() {
                return false;
            }

            @Override
            public PreMutationSnapshot captureAdminCtsvSnapshotBeforeAuthMutation() {
                return new PreMutationSnapshot(Set.of(), Set.of());
            }

            @Override
            public Optional<Violation> verifyAdminCtsvAfterAuthMutation(
                    UUID actorAccountId, Collection<UUID> affectedAccountIds, PreMutationSnapshot before) {
                return Optional.empty();
            }
        });
        UUID dummyTarget = createAuthAccount("lock-fail-target", false, true);
        String dummyEtag = failingHookAuth.readEtag(actorP1, dummyTarget);
        assertThatThrownBy(() -> failingHookAuth.disableAccount(actorP1, dummyTarget, dummyEtag, "Applock timeout"))
                .isInstanceOfSatisfying(AuthFailure.class, ex -> {
                    assertThat(ex.status()).isEqualTo(503);
                    assertThat(ex.code()).isEqualTo("DEPENDENCY_UNAVAILABLE");
                });

        var soleAdminCtsv = createVerifiedAdminCtsv("sole-ctsv", false, true);

        // Revoking CTSV_USER from sole admin_ctsv at L0 -> 409 LAST_ADMIN_PROTECTED (and rolled back!)
        String soleEtag = authWithFoundation.readEtag(actorP1, soleAdminCtsv.accountId);
        assertThatThrownBy(() -> authWithFoundation.revokeRole(actorP1, soleAdminCtsv.accountId, ctsvUserRoleId, soleEtag))
                .isInstanceOfSatisfying(AuthFailure.class, ex -> {
                    assertThat(ex.status()).isEqualTo(409);
                    assertThat(ex.code()).isEqualTo("LAST_ADMIN_PROTECTED");
                });

        // Disabling sole admin_ctsv at L0 -> 409 LAST_ADMIN_PROTECTED (and L0 account stays active!)
        assertThatThrownBy(() -> authWithFoundation.disableAccount(actorP1, soleAdminCtsv.accountId, soleEtag, "Lock sole"))
                .isInstanceOfSatisfying(AuthFailure.class, ex -> {
                    assertThat(ex.status()).isEqualTo(409);
                    assertThat(ex.code()).isEqualTo("LAST_ADMIN_PROTECTED");
                });
        assertThat(jdbc.queryForObject(
                "SELECT TrangThai FROM dbo.TaiKhoan WHERE ID = ?", Boolean.class, soleAdminCtsv.accountId.toString()))
                .isTrue();

        // Self-revoking own CTSV_USER when actor IS also finite-term admin_ctsv -> 409 SELF_LOCKOUT_FORBIDDEN
        var selfFiniteAdmin = createVerifiedAdminCtsv("self-finite-ctsv", true, true, 3600);
        var selfP = authWithFoundation.principal(selfFiniteAdmin.accountId, 0L);
        String selfEtag = authWithFoundation.readEtag(selfP, selfFiniteAdmin.accountId);
        assertThatThrownBy(() -> authWithFoundation.revokeRole(selfP, selfFiniteAdmin.accountId, ctsvUserRoleId, selfEtag))
                .isInstanceOfSatisfying(AuthFailure.class, ex -> {
                    assertThat(ex.status()).isEqualTo(409);
                    assertThat(ex.code()).isEqualTo("SELF_LOCKOUT_FORBIDDEN");
                });
    }

    @Test
    void twoConnectionConcurrentAdminRevocationRacesLeaveAtLeastOneValidAdminWithZeroDeadlocks() throws Exception {
        var hookRef = new AtomicReference<AuthAdminGuardHook>();
        var auth = AuthzAuthTestBridge.create(jdbc, txManager, hookRef::get);
        var guard = new AdminProtectionGuard(jdbc, auth.readPort(), auth.issuer());
        hookRef.set(guard);

        // Race 1 (L1 <-> L1): Admin A and Admin B race to revoke each other's admin_ctsv grant
        var a1 = createVerifiedAdminCtsv("race-l1-a", false, true);
        var b1 = createVerifiedAdminCtsv("race-l1-b", false, true);

        var r1 = runRace(
                () -> revokeAdminGrantInTx(guard, a1.userId, b1.userId, b1.grantId),
                () -> revokeAdminGrantInTx(guard, b1.userId, a1.userId, a1.grantId));
        assertThat(r1).containsExactlyInAnyOrder("OK", "LAST_ADMIN_PROTECTED");
        int remainingL1 = tx.execute(s -> guard.findValidIndefiniteAdminCtsvUserIds().size());
        assertThat(remainingL1).isEqualTo(1);

        // Cleanup Race 1 before Race 2
        cleanupSyntheticFixtures();

        // Race 2 (L0 <-> L1): AuthAdmin A disables B at L0 while B revokes A's admin_ctsv grant at L1 concurrently
        var a2 = createVerifiedAdminCtsv("race-x-a", true, true);
        var b2 = createVerifiedAdminCtsv("race-x-b", false, true);
        var pA2 = auth.principal(a2.accountId, 0L);
        String etagB2 = auth.readEtag(pA2, b2.accountId);

        var r2 = runRace(
                () -> {
                    try {
                        auth.disableAccount(pA2, b2.accountId, etagB2, "Concurrent L0 lock");
                        return "OK";
                    } catch (AuthFailure ex) {
                        return ex.code();
                    }
                },
                () -> revokeAdminGrantInTx(guard, b2.userId, a2.userId, a2.grantId));
        assertThat(r2).containsExactlyInAnyOrder("OK", "LAST_ADMIN_PROTECTED");
        int remainingCross = tx.execute(s -> guard.findValidIndefiniteAdminCtsvUserIds().size());
        assertThat(remainingCross).isEqualTo(1);

        // Cleanup Race 2 before Race 3
        cleanupSyntheticFixtures();

        // Race 3 (L0 <-> L0 AUTH_ADMIN with Foundation OFF): A and B race to disable each other
        var authOff = AuthzAuthTestBridge.create(jdbc, txManager, () -> null);
        UUID aaA = createAuthAccount("race-aa-a", true, false);
        UUID aaB = createAuthAccount("race-aa-b", true, false);
        var pAaA = authOff.principal(aaA, 0L);
        var pAaB = authOff.principal(aaB, 0L);
        String etagAaB = authOff.readEtag(pAaA, aaB);
        String etagAaA = authOff.readEtag(pAaB, aaA);

        var r3 = runRace(
                () -> disableAuthAccountOutcome(authOff, pAaA, aaB, etagAaB),
                () -> disableAuthAccountOutcome(authOff, pAaB, aaA, etagAaA));
        assertThat(r3).containsExactlyInAnyOrder("OK", "TOKEN_REVOKED");
        assertThat(countActiveAuthAdmins()).isEqualTo(1);

        // Cleanup Race 3 before Race 4
        cleanupSyntheticFixtures();

        // Race 4 (L0 <-> L0 AUTH_ADMIN with Foundation ON): A and B (both AUTH_ADMIN + verified L1) race to disable each other
        var aaOnA = createVerifiedAdminCtsv("race-aa-on-a", true, true);
        var aaOnB = createVerifiedAdminCtsv("race-aa-on-b", true, true);
        var pAaOnA = auth.principal(aaOnA.accountId, 0L);
        var pAaOnB = auth.principal(aaOnB.accountId, 0L);
        String etagAaOnB = auth.readEtag(pAaOnA, aaOnB.accountId);
        String etagAaOnA = auth.readEtag(pAaOnB, aaOnA.accountId);

        var r4 = runRace(
                () -> disableAuthAccountOutcome(auth, pAaOnA, aaOnB.accountId, etagAaOnB),
                () -> disableAuthAccountOutcome(auth, pAaOnB, aaOnA.accountId, etagAaOnA));
        assertThat(r4).containsExactlyInAnyOrder("OK", "TOKEN_REVOKED");
        assertThat(countActiveAuthAdmins()).isEqualTo(1);
        int remainingAdminsOn = tx.execute(s -> guard.findValidIndefiniteAdminCtsvUserIds().size());
        assertThat(remainingAdminsOn).isEqualTo(1);
    }

    private int countActiveAuthAdmins() {
        Integer count = jdbc.queryForObject(
                """
                SELECT COUNT(DISTINCT a.ID) FROM dbo.TaiKhoan a
                JOIN dbo.TaiKhoan_VaiTro tv ON tv.TaiKhoanID = a.ID
                JOIN dbo.VaiTro r ON r.ID = tv.VaiTroID
                WHERE a.TrangThai = 1 AND r.MaVaiTro = N'AUTH_ADMIN' AND r.TrangThai = 1
                """,
                Integer.class);
        return count == null ? 0 : count;
    }

    private String revokeAdminGrantInTx(AdminProtectionGuard guard, long actorUserId, long targetUserId, long targetGrantId) {
        try {
            tx.executeWithoutResult(status -> {
                guard.acquireAdminGuardLock();
                guard.lockUsersAscending(List.of(actorUserId, targetUserId));
                var before = guard.captureAdminCtsvSnapshotBeforeAuthMutation();
                jdbc.update(
                        "UPDATE dbo.phan_quyen_nguoi_dung SET hieu_luc_den = TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00') WHERE id = ?",
                        targetGrantId);
                guard.verifyAdminCtsvInvariant(actorUserId, Set.of(targetUserId), before);
            });
            return "OK";
        } catch (AuthzException ex) {
            return ex.errorCode();
        }
    }

    private static String disableAuthAccountOutcome(
            AuthzAuthTestBridge.Handle auth, Principal actor, UUID target, String etag) {
        try {
            auth.disableAccount(actor, target, etag, "Concurrent AUTH_ADMIN race");
            return "OK";
        } catch (AuthFailure ex) {
            return ex.code();
        }
    }

    private static List<String> runRace(Callable<String> task1, Callable<String> task2)
            throws Exception {
        var ready = new CountDownLatch(2);
        var go = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            Future<String> f1 = pool.submit(() -> {
                ready.countDown();
                go.await(10, TimeUnit.SECONDS);
                return task1.call();
            });
            Future<String> f2 = pool.submit(() -> {
                ready.countDown();
                go.await(10, TimeUnit.SECONDS);
                return task2.call();
            });
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            go.countDown();
            return List.of(f1.get(20, TimeUnit.SECONDS), f2.get(20, TimeUnit.SECONDS));
        }
    }

    private record AdminFixture(UUID accountId, long userId, long grantId) {}

    private AdminFixture createVerifiedAdminCtsv(String prefix, boolean alsoAuthAdmin, boolean ctsvAccess) {
        return createVerifiedAdminCtsv(prefix, alsoAuthAdmin, ctsvAccess, null);
    }

    private AdminFixture createVerifiedAdminCtsv(
            String prefix, boolean alsoAuthAdmin, boolean ctsvAccess, Integer toOffsetSec) {
        UUID accountId = createAuthAccount(prefix, alsoAuthAdmin, ctsvAccess);
        long userId = createL1User(prefix, false);
        bindAuthAccount(userId, "https://auth.ctsv.test", accountId);
        String toExpr = toOffsetSec == null
                ? "NULL"
                : "DATEADD(second, " + toOffsetSec + ", TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00'))";
        long grantId = jdbc.queryForObject(
                """
                SET NOCOUNT ON;
                INSERT dbo.phan_quyen_nguoi_dung(
                    nguoi_dung_id, vai_tro_id, ma_phan_he, don_vi_id, bao_gom_don_vi_con,
                    hieu_luc_tu, hieu_luc_den, nguoi_cap_quyen_id, thoi_diem_tao, la_grant_chuan)
                VALUES (?, ?, N'CTSV', NULL, 0,
                        DATEADD(minute, -1, TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00')),
                        """ + toExpr + """
                        , ?, TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00'), 1);
                SELECT CAST(SCOPE_IDENTITY() AS bigint);
                """,
                Long.class,
                userId, adminCtsvL1RoleId, userId);
        return new AdminFixture(accountId, userId, grantId);
    }

    private UUID createAuthAccount(String prefix, boolean authAdmin, boolean ctsvUser) {
        UUID id = UUID.randomUUID();
        String name = prefix + "." + id.toString().substring(0, 8);
        jdbc.update(
                """
                INSERT dbo.TaiKhoan(ID, TenDangNhap, TenDangNhapChuanHoa, MatKhauHash, TrangThai, PhienBanToken)
                VALUES (?, ?, ?, N'$argon2id$v=19$m=19456,t=2,p=1$test$test', 1, 0)
                """,
                id.toString(), name, name.toLowerCase());
        if (authAdmin) {
            jdbc.update("INSERT dbo.TaiKhoan_VaiTro(TaiKhoanID, VaiTroID) VALUES (?, ?)", id.toString(), authAdminRoleId);
        }
        if (ctsvUser) {
            jdbc.update("INSERT dbo.TaiKhoan_VaiTro(TaiKhoanID, VaiTroID) VALUES (?, ?)", id.toString(), ctsvUserRoleId);
        }
        createdAuthAccounts.add(id);
        return id;
    }

    private long createL1User(String prefix, boolean withStaff) {
        String token = UUID.randomUUID().toString().substring(0, 8);
        long userId = jdbc.queryForObject(
                """
                SET NOCOUNT ON;
                INSERT dbo.nguoi_dung(ho_ten, dia_chi_email, dang_hoat_dong) VALUES (?, ?, 1);
                SELECT CAST(SCOPE_IDENTITY() AS bigint);
                """,
                Long.class,
                "Synthetic " + prefix,
                prefix + "-" + token + "@ctsv.test");
        createdUsers.add(userId);
        if (withStaff) {
            jdbc.update(
                    "INSERT dbo.can_bo(ma_cb, ho_ten, nguoi_dung_id) VALUES (?, ?, ?)",
                    "CB" + token, "Staff " + prefix, userId);
        }
        return userId;
    }

    private void bindAuthAccount(long userId, String issuer, UUID accountId) {
        jdbc.update(
                """
                INSERT dbo.dinh_danh_dang_nhap(
                    nguoi_dung_id, ma_nha_cung_cap, ma_chu_the_dang_nhap, thoi_diem_xac_minh, thoi_diem_tao)
                VALUES (?, ?, ?, TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00'), TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00'))
                """,
                userId, issuer, accountId.toString());
    }
}
