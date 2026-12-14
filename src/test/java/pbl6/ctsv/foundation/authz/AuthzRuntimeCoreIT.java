package pbl6.ctsv.foundation.authz;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManagerFactory;
import java.time.Clock;
import java.util.Map;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.auth.AuthzAuthTestBridge;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.DenialReason;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.SubsystemCode;
import pbl6.ctsv.foundation.api.FoundationAuthzRequestContext;
import pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicRoleCode;
import pbl6.ctsv.foundation.authz.AuthzWebAdvice.AuthzException;
import pbl6.ctsv.foundation.authz.AuthzWebAdvice.AuthzRequestContext;
import pbl6.ctsv.foundation.repository.FoundationRepository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Real SQL Server runtime IT covering PermissionCatalogCache, AuthzGrantReader, FoundationAuthzService
 * (multi-role UNION, per-grant DENY, time windows, kill-switch), and legacy isolation in FoundationRepository.roles.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AuthzRuntimeCoreIT {

    private DataSource source;

    @BeforeAll
    void connectFreshDatabase() throws Exception {
        source = AuthzTestDatabase.migrateFresh();
    }

    @Test
    void loadsRealCatalogAndUnionsMultipleDirectRolesWithPerGrantDenyTimeWindowAndKillSwitch() throws Exception {
        try (var connection = source.getConnection()) {
            connection.setAutoCommit(false);
            var jdbc = new JdbcTemplate(new SingleConnectionDataSource(connection, true));
            try {
                var catalogCache = new PermissionCatalogCache(jdbc, Clock.systemUTC());
                var grantReader = new AuthzGrantReader(jdbc);
                var authz = new FoundationAuthzService(catalogCache, grantReader, new PermissionResolver());

                var snapshot = catalogCache.currentSnapshot();
                assertThat(snapshot.roles()).hasSize(8);
                assertThat(snapshot.permissions().keySet()).containsExactlyInAnyOrderElementsOf(
                        jdbc.queryForList("SELECT ma FROM dbo.quyen", String.class));
                assertThat(authz.isPermissionActive("drl.round.read")).isTrue();
                assertThat(authz.isRoleActive(DynamicRoleCode.KHOA)).isTrue();
                assertThat(authz.checkDynamic(DynamicRoleCode.KHOA, SubsystemCode.DRL, "drl.unit.read").allowed()).isTrue();
                assertThat(authz.checkDynamic(DynamicRoleCode.KHOA, SubsystemCode.DRL, "drl.round.manage").reason())
                        .isEqualTo(DenialReason.PERMISSION_DENIED);

                long userId = createStaffUser(jdbc, "cb-union");
                long cvGrantId = insertCanonicalGrant(jdbc, userId, "cv_ctsv", "DRL", -60, null);
                insertCanonicalGrant(jdbc, userId, "pho_truong_phong", "DRL", -60, null);

                // DENY 4 permissions on cv_ctsv; drl.round.read remains effective via pho_truong_phong UNION
                for (String perm : new String[]{
                        "drl.round.manage", "drl.round.read", "ctsv.files.uploadDocument", "drl.signing.reconcile"}) {
                    insertDeny(jdbc, cvGrantId, perm, userId);
                }

                var resolved = authz.resolveManagementPermissions(userId, SubsystemCode.DRL);
                assertThat(resolved.permissions()).containsExactlyInAnyOrder(
                        "drl.config.manage",
                        "drl.record.review",
                        "drl.record.adjust",
                        "drl.round.read",
                        "drl.approval.read",
                        "drl.round.approve");
                assertThat(authz.checkManagement(userId, SubsystemCode.DRL, "drl.round.read").allowed()).isTrue();
                assertThat(authz.checkManagement(userId, SubsystemCode.DRL, "drl.round.manage").reason())
                        .isEqualTo(DenialReason.PERMISSION_REVOKED_OR_CHANGED);

                // Future grant is NOT active yet -> PERMISSION_DENIED
                long futureUser = createStaffUser(jdbc, "cb-future");
                insertCanonicalGrant(jdbc, futureUser, "cv_ctsv", "DRL", 3600, null);
                assertThat(authz.resolveManagementPermissions(futureUser, SubsystemCode.DRL).isEmpty()).isTrue();
                assertThat(authz.checkManagement(futureUser, SubsystemCode.DRL, "drl.round.read").reason())
                        .isEqualTo(DenialReason.PERMISSION_DENIED);

                // Soft-revoked grant (hieu_luc_den <= @now) -> PERMISSION_REVOKED_OR_CHANGED
                long revokedUser = createStaffUser(jdbc, "cb-revoked");
                insertCanonicalGrant(jdbc, revokedUser, "cv_ctsv", "DRL", -120, -10);
                assertThat(authz.checkManagement(revokedUser, SubsystemCode.DRL, "drl.round.read").reason())
                        .isEqualTo(DenialReason.PERMISSION_REVOKED_OR_CHANGED);

                // Kill-switch on real DB + catalog_version bump + reload -> FEATURE_DISABLED_BY_KILLSWITCH
                jdbc.update("UPDATE dbo.quyen SET dang_hoat_dong = 0 WHERE ma = N'drl.record.review'");
                jdbc.update("UPDATE dbo.authz_catalog_meta SET catalog_version = catalog_version + 1 WHERE id = 1");
                catalogCache.reload();
                assertThat(authz.isPermissionActive("drl.record.review")).isFalse();
                assertThat(authz.checkManagement(userId, SubsystemCode.DRL, "drl.record.review").reason())
                        .isEqualTo(DenialReason.FEATURE_DISABLED_BY_KILLSWITCH);
            } finally {
                connection.rollback();
            }
        }
        assertCleanL1Tables(new JdbcTemplate(source));
    }

    @Test
    void foundationRepositoryRolesFiltersOutCanonicalGrantsAndIsolatesLegacyCtsvRolesManage() throws Exception {
        try (var connection = source.getConnection()) {
            var singleSource = new SingleConnectionDataSource(connection, true);
            var jdbc = new JdbcTemplate(singleSource);
            EntityManagerFactory emf = buildEntityManagerFactory(singleSource);
            connection.setAutoCommit(false);
            try {
                long legacyAndCanonicalUser = createStaffUser(jdbc, "cb-legacy-iso");

                // Legacy MGHP role (la_grant_chuan = 0)
                jdbc.update(
                        """
                        INSERT dbo.phan_quyen_nguoi_dung(nguoi_dung_id, vai_tro_id, ma_phan_he, la_grant_chuan)
                        SELECT ?, id, N'MGHP', 0 FROM dbo.vai_tro WHERE ma = N'mghp_chuyen_vien'
                        """,
                        legacyAndCanonicalUser);

                // Canonical MGHP role (la_grant_chuan = 1) - must NOT appear in FoundationRepository.roles()
                insertCanonicalGrant(jdbc, legacyAndCanonicalUser, "cv_ctsv", "MGHP", -60, null);

                // Legacy CTSV role named 'ctsv.roles.manage' (la_grant_chuan = 0) - must NOT grant new permission
                jdbc.update(
                        """
                        INSERT dbo.phan_quyen_nguoi_dung(nguoi_dung_id, vai_tro_id, ma_phan_he, la_grant_chuan)
                        SELECT ?, id, N'CTSV', 0 FROM dbo.vai_tro WHERE ma = N'ctsv.roles.manage'
                        """,
                        legacyAndCanonicalUser);

                try (var em = emf.createEntityManager()) {
                    var repository = new FoundationRepository(em, jdbc);
                    var currentLegacyRoles = repository.roles(legacyAndCanonicalUser, true);
                    var allLegacyRoles = repository.roles(legacyAndCanonicalUser, false);

                    assertThat(currentLegacyRoles).hasSize(1);
                    assertThat(currentLegacyRoles.getFirst().getVaiTro().getMa()).isEqualTo("mghp_chuyen_vien");
                    assertThat(currentLegacyRoles.getFirst().isLaGrantChuan()).isFalse();
                    assertThat(allLegacyRoles).hasSize(1);
                    assertThat(allLegacyRoles.getFirst().getVaiTro().getMa()).isEqualTo("mghp_chuyen_vien");

                    var before = repository.users("cb-legacy-iso", 0, 10, 0);
                    assertThat(before.items()).singleElement().satisfies(row ->
                            assertThat(row.code()).endsWith("@ctsv.test"));
                    jdbc.update("UPDATE dbo.nguoi_dung SET dia_chi_email=NULL WHERE id=?", legacyAndCanonicalUser);
                    em.clear();
                    var after = repository.users("cb-legacy-iso", 0, 10, 0);
                    assertThat(after.totalElements()).isEqualTo(1);
                    assertThat(after.items()).singleElement().satisfies(row -> {
                        assertThat(row.id()).isEqualTo(Long.toString(legacyAndCanonicalUser));
                        assertThat(row.name()).isEqualTo("Synthetic cb-legacy-iso");
                        assertThat(row.code()).isNull();
                    });
                }

                var catalogCache = new PermissionCatalogCache(jdbc, Clock.systemUTC());
                var authz = new FoundationAuthzService(catalogCache, new AuthzGrantReader(jdbc), new PermissionResolver());

                // Legacy role 'ctsv.roles.manage' NEVER grants new platform permission 'ctsv.roles.manage'
                assertThat(authz.checkPlatformPermission(legacyAndCanonicalUser, "ctsv.roles.manage").allowed()).isFalse();
                assertThat(authz.resolveDirectBootstrap(legacyAndCanonicalUser).platformPermissions()).isEmpty();

                // Canonical admin_ctsv grants new platform permissions, and never satisfies legacy role 'ctsv.roles.manage'
                long canonicalAdmin = createStaffUser(jdbc, "cb-canon-admin");
                long adminGrant = insertCanonicalGrant(jdbc, canonicalAdmin, "admin_ctsv", "CTSV", -60, null);
                assertThat(authz.checkPlatformPermission(canonicalAdmin, "ctsv.roles.manage").allowed()).isTrue();
                assertThat(authz.resolveDirectBootstrap(canonicalAdmin).platformPermissions())
                        .containsExactlyInAnyOrder("ctsv.roles.manage", "ctsv.sync.manage", "ctsv.users.manage");
                assertThat(authz.checkPlatformPermission(canonicalAdmin, "ctsv.users.manage").allowed()).isTrue();
                insertDeny(jdbc, adminGrant, "ctsv.users.manage", canonicalAdmin);
                assertThat(authz.checkPlatformPermission(canonicalAdmin, "ctsv.users.manage").allowed()).isFalse();
                assertThat(authz.resolveDirectBootstrap(canonicalAdmin).platformPermissions())
                        .containsExactlyInAnyOrder("ctsv.roles.manage", "ctsv.sync.manage");
                jdbc.update("DELETE FROM dbo.phan_quyen_nguoi_dung_tu_choi WHERE grant_id = ?", adminGrant);
                assertThat(authz.checkPlatformPermission(canonicalAdmin, "ctsv.users.manage").allowed()).isTrue();
                jdbc.update("UPDATE dbo.quyen SET dang_hoat_dong=0 WHERE ma=N'ctsv.users.manage'");
                jdbc.update("UPDATE dbo.authz_catalog_meta SET catalog_version=catalog_version+1 WHERE id=1");
                catalogCache.reload();
                assertThat(authz.checkPlatformPermission(canonicalAdmin, "ctsv.users.manage").reason())
                        .isEqualTo(DenialReason.FEATURE_DISABLED_BY_KILLSWITCH);
                assertThat(authz.checkPlatformPermission(canonicalAdmin, "ctsv.roles.manage").allowed()).isTrue();

                Integer legacyMatches = jdbc.queryForObject(
                        """
                        SELECT COUNT(*)
                        FROM dbo.phan_quyen_nguoi_dung p
                        JOIN dbo.vai_tro r ON r.id = p.vai_tro_id
                        WHERE p.nguoi_dung_id = ?
                          AND r.ma = N'ctsv.roles.manage'
                          AND p.ma_phan_he = N'CTSV'
                        """,
                        Integer.class,
                        canonicalAdmin);
                assertThat(legacyMatches).isZero();
            } finally {
                emf.close();
                connection.rollback();
            }
        }
        assertCleanL1Tables(new JdbcTemplate(source));
    }

    @Test
    void grantReaderVerifiedIdentityStaffProfileAndEntryFilterTransactionalLoaderWorkEndToEnd() throws Exception {
        var jdbc = new JdbcTemplate(source);
        var txManager = new DataSourceTransactionManager(source);
        Long dualUser = null;
        Long noStaffUser = null;
        UUID accountId = UUID.randomUUID();
        UUID unverifiedAccount = UUID.randomUUID();
        try {
            var grantReader = new AuthzGrantReader(jdbc);
            String issuer = "https://auth.ctsv.test";

            // 1. Verified binding with BOTH staff and student profiles (0..1 independent)
            dualUser = createStaffUser(jdbc, "dual-id");
            String mssv = "102" + UUID.randomUUID().toString().substring(0, 6);
            jdbc.update(
                    "INSERT dbo.sinh_vien(mssv, ho_ten, nguoi_dung_id) VALUES (?, ?, ?)",
                    mssv, "Dual Student", dualUser);
            jdbc.update(
                    """
                    INSERT dbo.dinh_danh_dang_nhap(
                        nguoi_dung_id, ma_nha_cung_cap, ma_chu_the_dang_nhap, thoi_diem_xac_minh, thoi_diem_tao)
                    VALUES (?, ?, ?, TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00'), TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00'))
                    """,
                    dualUser, issuer, accountId.toString());

            var found = grantReader.findVerifiedIdentity(issuer, accountId).orElseThrow();
            assertThat(found.userId()).isEqualTo(dualUser);
            assertThat(found.active()).isTrue();
            assertThat(found.deleted()).isFalse();
            assertThat(found.staffId()).isNotNull();
            assertThat(found.studentId()).isNotNull();
            assertThat(grantReader.hasStaffProfile(dualUser)).isTrue();

            // Wrong case / wrong issuer rejected by Latin1_General_100_BIN2 collation
            assertThat(grantReader.findVerifiedIdentity(issuer.toUpperCase(), accountId)).isEmpty();

            // Unverified binding (thoi_diem_xac_minh IS NULL) is ignored
            noStaffUser = jdbc.queryForObject(
                    """
                    SET NOCOUNT ON;
                    INSERT dbo.nguoi_dung(ho_ten, dia_chi_email, dang_hoat_dong) VALUES (?, ?, 0);
                    SELECT CAST(SCOPE_IDENTITY() AS bigint);
                    """,
                    Long.class,
                    "Disabled User",
                    "disabled-" + unverifiedAccount.toString().substring(0, 8) + "@ctsv.test");
            assertThat(grantReader.hasStaffProfile(noStaffUser)).isFalse();
            jdbc.update(
                    """
                    INSERT dbo.dinh_danh_dang_nhap(
                        nguoi_dung_id, ma_nha_cung_cap, ma_chu_the_dang_nhap, thoi_diem_xac_minh, thoi_diem_tao)
                    VALUES (?, ?, ?, NULL, TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00'))
                    """,
                    noStaffUser, issuer, unverifiedAccount.toString());
            assertThat(grantReader.findVerifiedIdentity(issuer, unverifiedAccount)).isEmpty();

            // Verify binding on disabled user -> returns active=false so Entry Filter emits 403 ACCOUNT_DISABLED
            jdbc.update(
                    "UPDATE dbo.dinh_danh_dang_nhap SET thoi_diem_xac_minh = TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00') WHERE ma_chu_the_dang_nhap = ?",
                    unverifiedAccount.toString());
            var disabledFound = grantReader.findVerifiedIdentity(issuer, unverifiedAccount).orElseThrow();
            assertThat(disabledFound.active()).isFalse();
            assertThat(disabledFound.deleted()).isFalse();

            // 2. Exercise 6-arg production AuthzEntryFilter transactional loader against real SQL Server
            var authHandle = AuthzAuthTestBridge.create(jdbc, txManager, () -> null);
            long ctsvUserRole = jdbc.queryForObject("SELECT ID FROM dbo.VaiTro WHERE MaVaiTro = N'CTSV_USER'", Long.class);
            String loginName = "entry." + accountId.toString().substring(0, 8);
            jdbc.update(
                    """
                    INSERT dbo.TaiKhoan(ID, TenDangNhap, TenDangNhapChuanHoa, MatKhauHash, TrangThai, PhienBanToken)
                    VALUES (?, ?, ?, N'$argon2id$v=19$m=19456,t=2,p=1$test$test', 1, 2)
                    """,
                    accountId.toString(), loginName, loginName);
            jdbc.update("INSERT dbo.TaiKhoan_VaiTro(TaiKhoanID, VaiTroID) VALUES (?, ?)", accountId.toString(), ctsvUserRole);

            AuthAccess authAccess = new AuthAccess() {
                @Override
                public Principal verifyAccessToken(String token) {
                    return new Principal(issuer, accountId, 2L);
                }

                @Override
                public State requireCtsvAccess(Principal principal, UUID mappedAccountId) {
                    throw new UnsupportedOperationException();
                }
            };
            var catalogCache = new PermissionCatalogCache(jdbc, Clock.systemUTC());
            var filter = new AuthzEntryFilter(
                    authAccess, authHandle.readPort(), grantReader, catalogCache, txManager, new ObjectMapper());
            var req = new MockHttpServletRequest("GET", "/api/ctsv/nen-tang/toi/quyen-han");
            req.addHeader("Authorization", "Bearer live-jwt");
            var res = new MockHttpServletResponse();
            var chain = new MockFilterChain();
            filter.doFilter(req, res, chain);
            assertThat(res.getStatus()).isEqualTo(200);
            var ctx = AuthzRequestContext.from(req);
            assertThat(ctx).isNotNull();
            assertThat(FoundationAuthzRequestContext.requireIdentity(req)).isEqualTo(ctx.identity());
            assertThat(ctx.identity().userId()).isEqualTo(dualUser);
            assertThat(ctx.identity().staffId()).isEqualTo(found.staffId());
            assertThat(ctx.identity().studentId()).isEqualTo(found.studentId());
            assertThat(ctx.authFunctions()).contains("ctsv.access");

            // 3. Soft-deleted user flags deleted=true; duplicate student per user blocked by UK or 503
            jdbc.update(
                    "UPDATE dbo.nguoi_dung SET thoi_diem_xoa = TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00') WHERE id = ?",
                    noStaffUser);
            assertThat(grantReader.findVerifiedIdentity(issuer, unverifiedAccount).orElseThrow().deleted()).isTrue();
            long dualUserId = dualUser;
            assertThatThrownBy(() -> {
                jdbc.update(
                        "INSERT dbo.sinh_vien(mssv, ho_ten, nguoi_dung_id) VALUES (?, ?, ?)",
                        "202" + UUID.randomUUID().toString().substring(0, 6), "Dup Student", dualUserId);
                grantReader.findVerifiedIdentity(issuer, accountId);
            }).isInstanceOfSatisfying(RuntimeException.class, ex -> {
                if (ex instanceof AuthzException authzEx) {
                    assertThat(authzEx.status()).isEqualTo(503);
                }
            });
        } finally {
            for (Long uid : new Long[]{dualUser, noStaffUser}) {
                if (uid == null) {
                    continue;
                }
                jdbc.update("DELETE FROM dbo.sinh_vien WHERE nguoi_dung_id = ?", uid);
                jdbc.update("DELETE FROM dbo.dinh_danh_dang_nhap WHERE nguoi_dung_id = ?", uid);
                jdbc.update("DELETE FROM dbo.can_bo WHERE nguoi_dung_id = ?", uid);
                jdbc.update(
                        "UPDATE dbo.nguoi_dung SET dang_hoat_dong = 0, thoi_diem_xoa = TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00') WHERE id = ?",
                        uid);
            }
            jdbc.update("DELETE FROM dbo.TaiKhoan_VaiTro WHERE TaiKhoanID = ?", accountId.toString());
            jdbc.update(
                    "UPDATE dbo.TaiKhoan SET TrangThai = 0, PhienBanToken = PhienBanToken + 1 WHERE ID = ? AND TrangThai = 1",
                    accountId.toString());
        }
        assertCleanL1Tables(jdbc);
    }

    private static EntityManagerFactory buildEntityManagerFactory(DataSource dataSource) {
        var adapter = new HibernateJpaVendorAdapter();
        var bean = new LocalContainerEntityManagerFactoryBean();
        bean.setDataSource(dataSource);
        bean.setPackagesToScan("pbl6.ctsv.foundation.entity", "pbl6.ctsv.foundation.units.entity");
        bean.setJpaVendorAdapter(adapter);
        bean.setJpaPropertyMap(Map.of(
                "hibernate.hbm2ddl.auto", "validate",
                "hibernate.dialect", "org.hibernate.dialect.SQLServerDialect"));
        bean.afterPropertiesSet();
        return bean.getObject();
    }

    private static long createStaffUser(JdbcTemplate jdbc, String prefix) {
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
        jdbc.update(
                "INSERT dbo.can_bo(ma_cb, ho_ten, nguoi_dung_id) VALUES (?, ?, ?)",
                "CB" + token,
                "Synthetic Staff " + prefix,
                userId);
        return userId;
    }

    private static long insertCanonicalGrant(
            JdbcTemplate jdbc, long userId, String roleCode, String moduleCode, int fromOffsetSec, Integer toOffsetSec) {
        String toExpr = toOffsetSec == null
                ? "NULL"
                : "DATEADD(second, " + toOffsetSec + ", TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00'))";
        return jdbc.queryForObject(
                """
                SET NOCOUNT ON;
                INSERT dbo.phan_quyen_nguoi_dung(
                    nguoi_dung_id, vai_tro_id, ma_phan_he, don_vi_id, bao_gom_don_vi_con,
                    hieu_luc_tu, hieu_luc_den, nguoi_cap_quyen_id, thoi_diem_tao, la_grant_chuan)
                SELECT ?, id, ?, NULL, 0,
                       DATEADD(second, ?, TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00')),
                       """ + toExpr + """
                       , ?, TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00'), 1
                FROM dbo.vai_tro
                WHERE ma = ?;
                SELECT CAST(SCOPE_IDENTITY() AS bigint);
                """,
                Long.class,
                userId,
                moduleCode,
                fromOffsetSec,
                userId,
                roleCode);
    }

    private static void insertDeny(JdbcTemplate jdbc, long grantId, String permissionCode, long actorUserId) {
        jdbc.update(
                """
                INSERT dbo.phan_quyen_nguoi_dung_tu_choi(grant_id, quyen_id, nguoi_tao_id)
                SELECT ?, id, ? FROM dbo.quyen WHERE ma = ?
                """,
                grantId,
                actorUserId,
                permissionCode);
    }

    private static void assertCleanL1Tables(JdbcTemplate jdbc) {
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.nguoi_dung WHERE thoi_diem_xoa IS NULL", Long.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.phan_quyen_nguoi_dung", Long.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.phan_quyen_nguoi_dung_tu_choi", Long.class)).isZero();
    }
}
