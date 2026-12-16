package pbl6.ctsv.foundation.authz;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.auth.AuthIdentityReadPort.AccountAuthState;
import pbl6.ctsv.auth.AuthzAuthTestBridge;
import pbl6.ctsv.drl.authz.DrlContextualRoleContributor;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.SubsystemCode;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;
import pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor;
import pbl6.ctsv.foundation.authz.AuthzEntryFilter.LoadedEntry;
import pbl6.ctsv.foundation.authz.AuthzGrantReader.L1IdentityRecord;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Real SQL Server V79 integration test for AUTHZ-04:
 * GET /api/ctsv/nen-tang/toi/quyen-han + DrlContextualRoleContributor against real RLDot/RLKhoaDot/RLLopDot
 * (TrangThai = 0, 1, 2), multi-role direct UNION + dynamic roles, HISTORY_ONLY readOnly filtering,
 * RLDot RAM cache invalidation, and SPI error isolation into degradedModules[].
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AuthzBootstrapAndDrlSpiIT {

    private static final List<String> MONITORED_TABLES = List.of(
            "RLDot", "RLKhoaDot", "RLLopDot", "RLPhieu",
            "phan_quyen_nguoi_dung_tu_choi", "phan_quyen_nguoi_dung",
            "can_bo", "sinh_vien", "don_vi", "lop_sinh_hoat", "hoc_ky",
            "RLBieuMau", "RLNhomTieuChi", "RLBieuMauCT", "RLXepLoai");

    private static final UUID ACCOUNT_ID = UUID.fromString("44444444-4444-4444-8444-444444444444");
    private static final AuthAccess.Principal VALID_PRINCIPAL =
            new AuthAccess.Principal("https://auth.local", ACCOUNT_ID, 1L);

    private DataSource source;

    @BeforeAll
    void connectFreshDatabase() throws Exception {
        source = AuthzTestDatabase.migrateFresh();
    }

    @Test
    void bootstrapAndDrlSpiHandleLifecycleTransitionsMultiRoleHistoryOnlyAndDegradedIsolation() throws Exception {
        var verificationSql = new JdbcTemplate(source);
        var baseline = rowCounts(verificationSql);
        long activeUsersBefore = verificationSql.queryForObject(
                "SELECT COUNT(*) FROM dbo.nguoi_dung WHERE thoi_diem_xoa IS NULL", Long.class);

        try (var connection = source.getConnection()) {
            connection.setAutoCommit(false);
            var singleSource = new SingleConnectionDataSource(connection, true);
            var jdbc = new JdbcTemplate(singleSource);
            try {
                String prefix = "SYNTH-AUTHZ04-" + UUID.randomUUID().toString().substring(0, 8);
                long catalogVersion = jdbc.queryForObject(
                        "SELECT catalog_version FROM dbo.authz_catalog_meta WHERE id = 1", Long.class);
                var clock = Clock.fixed(Instant.parse("2026-12-09T00:00:00Z"), ZoneOffset.UTC);

                // Shared runtime wiring on real V79 schema
                var catalogCache = new PermissionCatalogCache(jdbc, clock);
                var grantReader = new AuthzGrantReader(jdbc);
                var authzService = new FoundationAuthzService(catalogCache, grantReader, new PermissionResolver());
                var drlContributor = new DrlContextualRoleContributor(singleSource, clock);
                var currentEntry = new AtomicReference<LoadedEntry>();

                var mvc = buildMvc(authzService, catalogCache, List.of(drlContributor), currentEntry);

                // Create L1 users + staff/student identities
                var admin = createUser(jdbc, prefix + "-admin", false, false);
                var cbUnion = createUser(jdbc, prefix + "-cb-union", false, true);
                var cbMulti = createUser(jdbc, prefix + "-cb-multi", false, true);
                var svMulti = createUser(jdbc, prefix + "-sv-multi", true, false);
                var svAndGvcn = createUser(jdbc, prefix + "-sv-gvcn", true, true);
                var initOnlyStaff = createUser(jdbc, prefix + "-init-only", false, true);
                var noRoleUser = createUser(jdbc, prefix + "-plain", false, false);

                // Direct canonical grants
                long adminGrantId = insertCanonicalGrant(jdbc, admin.userId(), "admin_ctsv", "CTSV");
                insertDeny(jdbc, adminGrantId, "ctsv.sync.manage", admin.userId());

                long cvGrantId = insertCanonicalGrant(jdbc, cbUnion.userId(), "cv_ctsv", "DRL");
                insertCanonicalGrant(jdbc, cbUnion.userId(), "pho_truong_phong", "DRL");
                for (String denied : List.of(
                        "drl.round.manage", "drl.round.read", "drl.signing.reconcile")) {
                    insertDeny(jdbc, cvGrantId, denied, admin.userId());
                }

                // Shared form, faculty, and classes
                long formId = createForm(jdbc, prefix + "-form");
                long facultyId = createFaculty(jdbc, prefix + "-khoa");
                long classAId = createClass(jdbc, prefix + "-lopA", facultyId);
                long classBId = createClass(jdbc, prefix + "-lopB", facultyId);

                // Phase 1: Only KHOI_TAO (TrangThai = 0) round exists -> contextualAreas must be completely empty
                long initRoundId = createRound(jdbc, prefix + "-init", formId, 2099);
                long initKhoaDotId = insertKhoaDot(jdbc, initRoundId, facultyId, initOnlyStaff.staffId());
                insertLopDot(jdbc, initKhoaDotId, classAId, svMulti.studentId(), initOnlyStaff.staffId(), null);

                setActiveUser(currentEntry, svMulti, List.of("ctsv.access"));
                mvc.perform(get(AuthzBootstrapController.BOOTSTRAP_PATH)
                                .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"))
                        .andExpect(status().isOk())
                        .andExpect(header().string(AuthzWebAdvice.HEADER_REVISION, "c" + catalogVersion + "-u0"))
                        .andExpect(jsonPath("$.contextualAreas").isEmpty())
                        .andExpect(jsonPath("$.degradedModules").doesNotExist());

                setActiveUser(currentEntry, initOnlyStaff, List.of("ctsv.access"));
                mvc.perform(get(AuthzBootstrapController.BOOTSTRAP_PATH)
                                .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.contextualAreas").isEmpty());

                // Phase 2: Publish a historical round (0 -> 1 -> 2) where cbMulti=KHOA, svMulti=LOP_TRUONG, svAndGvcn=LOP_TRUONG
                long histRoundId = createRound(jdbc, prefix + "-hist", formId, 2025);
                jdbc.update("UPDATE dbo.RLDot SET TrangThai = 1 WHERE ID = ?", histRoundId);
                long histKhoaDotId = insertKhoaDot(jdbc, histRoundId, facultyId, cbMulti.staffId());
                insertLopDot(jdbc, histKhoaDotId, classAId, svMulti.studentId(), null, admin.userId());
                insertLopDot(jdbc, histKhoaDotId, classBId, svAndGvcn.studentId(), null, admin.userId());
                jdbc.update("UPDATE dbo.RLKhoaDot SET NgayGuiCTSV = SYSUTCDATETIME() WHERE ID = ?", histKhoaDotId);
                jdbc.update("INSERT dbo.RLDotPhienBanKetQua (DotID) VALUES (?)", histRoundId);
                jdbc.update("UPDATE dbo.RLDot SET TrangThai = 2, PhienBanKetQuaCongBo = 0 WHERE ID = ?", histRoundId);

                // Invalidate RLDot cache (as DRL-116 will do after commit) -> now only published round exists
                drlContributor.invalidate();
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.RLPhieu", Long.class)).isZero();

                // Student with 0 RLPhieu rows sees CA_NHAN + LOP in HISTORY_ONLY (readOnly permissions only)
                setActiveUser(currentEntry, svMulti, List.of("ctsv.access"));
                mvc.perform(get(AuthzBootstrapController.BOOTSTRAP_PATH)
                                .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.identity.userId").value(Long.toString(svMulti.userId())))
                        .andExpect(jsonPath("$.identity.studentId").value(Long.toString(svMulti.studentId())))
                        .andExpect(jsonPath("$.identity.staffId").value(nullValue()))
                        .andExpect(jsonPath("$.contextualAreas.DRL.CA_NHAN.mode").value("HISTORY_ONLY"))
                        .andExpect(jsonPath("$.contextualAreas.DRL.CA_NHAN.navPermissions", contains("drl.self.read")))
                        .andExpect(jsonPath("$.contextualAreas.DRL.LOP.mode").value("HISTORY_ONLY"))
                        .andExpect(jsonPath("$.contextualAreas.DRL.LOP.navPermissions", contains("drl.class.read")))
                        .andExpect(jsonPath("$.degradedModules").doesNotExist());

                // Phase 3: Open an active round (0 -> 1) where cbMulti=GVCN(ACTIVE) and svAndGvcn=GVCN(ACTIVE)
                long openRoundId = createRound(jdbc, prefix + "-open", formId, 2099);
                jdbc.update("UPDATE dbo.RLDot SET TrangThai = 1 WHERE ID = ?", openRoundId);
                long openKhoaDotId = insertKhoaDot(jdbc, openRoundId, facultyId, null);
                insertLopDot(jdbc, openKhoaDotId, classAId, null, cbMulti.staffId(), null);
                insertLopDot(jdbc, openKhoaDotId, classBId, null, svAndGvcn.staffId(), null);

                // Invalidate RLDot cache (as DRL-105 will do after commit)
                drlContributor.invalidate();

                // 3a) CB Multi: KHOA (HISTORY_ONLY) + GVCN (ACTIVE)
                setActiveUser(currentEntry, cbMulti, List.of("ctsv.access"));
                mvc.perform(get(AuthzBootstrapController.BOOTSTRAP_PATH)
                                .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.platformPermissions", hasSize(0)))
                        .andExpect(jsonPath("$.managementPermissions").isEmpty())
                        .andExpect(jsonPath("$.contextualAreas.DRL.DON_VI.mode").value("HISTORY_ONLY"))
                        .andExpect(jsonPath("$.contextualAreas.DRL.DON_VI.roleAccess[0].roleCode").value("khoa"))
                        .andExpect(jsonPath("$.contextualAreas.DRL.DON_VI.roleAccess[0].mode").value("HISTORY_ONLY"))
                        .andExpect(jsonPath("$.contextualAreas.DRL.DON_VI.navPermissions", contains("drl.unit.read")))
                        .andExpect(jsonPath("$.contextualAreas.DRL.LOP.mode").value("ACTIVE"))
                        .andExpect(jsonPath("$.contextualAreas.DRL.LOP.roleAccess[0].roleCode").value("gvcn"))
                        .andExpect(jsonPath("$.contextualAreas.DRL.LOP.roleAccess[0].mode").value("ACTIVE"))
                        .andExpect(jsonPath("$.contextualAreas.DRL.LOP.navPermissions", contains("drl.class.read", "drl.signing.sign")));

                // 3b) SV Multi: SINH_VIEN (ACTIVE) + LOP_TRUONG (HISTORY_ONLY)
                setActiveUser(currentEntry, svMulti, List.of("ctsv.access"));
                mvc.perform(get(AuthzBootstrapController.BOOTSTRAP_PATH)
                                .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.contextualAreas.DRL.CA_NHAN.mode").value("ACTIVE"))
                        .andExpect(jsonPath("$.contextualAreas.DRL.CA_NHAN.navPermissions", contains("drl.self.interact", "drl.self.read")))
                        .andExpect(jsonPath("$.contextualAreas.DRL.LOP.mode").value("HISTORY_ONLY"))
                        .andExpect(jsonPath("$.contextualAreas.DRL.LOP.navPermissions", contains("drl.class.read")));

                // 3c) Same LOP area mixing LOP_TRUONG (HISTORY_ONLY) + GVCN (ACTIVE): drl.class.manage MUST NOT leak
                setActiveUser(currentEntry, svAndGvcn, List.of("ctsv.access"));
                mvc.perform(get(AuthzBootstrapController.BOOTSTRAP_PATH)
                                .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.contextualAreas.DRL.LOP.mode").value("ACTIVE"))
                        .andExpect(jsonPath("$.contextualAreas.DRL.LOP.roleAccess", hasSize(2)))
                        .andExpect(jsonPath("$.contextualAreas.DRL.LOP.navPermissions", contains("drl.class.read", "drl.signing.sign")));

                // 3d) CB Union: cv_ctsv (3 DENY) + pho_truong_phong on DRL -> UNION preserves drl.round.read; platformPermissions=[]
                setActiveUser(currentEntry, cbUnion, List.of("ctsv.access"));
                mvc.perform(get(AuthzBootstrapController.BOOTSTRAP_PATH)
                                .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.platformPermissions", hasSize(0)))
                        .andExpect(jsonPath("$.managementPermissions.DRL", containsInAnyOrder(
                                "drl.record.review",
                                "drl.record.adjust",
                                "drl.round.read",
                                "drl.round.approve")))
                        .andExpect(jsonPath("$.contextualAreas").isEmpty());

                // 3e) Admin CTSV: platformPermissions strictly from admin_ctsv/CTSV minus DENY; no managementPermissions
                setActiveUser(currentEntry, admin, List.of("ctsv.access", "auth.accounts.manage", "auth.rbac.read"));
                mvc.perform(get(AuthzBootstrapController.BOOTSTRAP_PATH)
                                .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.authFunctions", contains("auth.accounts.manage", "auth.rbac.read", "ctsv.access")))
                        .andExpect(jsonPath("$.platformPermissions", containsInAnyOrder("ctsv.roles.manage", "ctsv.users.manage")))
                        .andExpect(jsonPath("$.managementPermissions").isEmpty())
                        .andExpect(jsonPath("$.contextualAreas").isEmpty());

                // 3f) Plain user with no grants and no student/staff IDs -> empty areas & empty management
                setActiveUser(currentEntry, noRoleUser, List.of("ctsv.access"));
                mvc.perform(get(AuthzBootstrapController.BOOTSTRAP_PATH)
                                .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.platformPermissions", hasSize(0)))
                        .andExpect(jsonPath("$.managementPermissions").isEmpty())
                        .andExpect(jsonPath("$.contextualAreas").isEmpty())
                        .andExpect(jsonPath("$.degradedModules").doesNotExist());

                // 3g) initOnlyStaff still sees nothing despite open & published rounds existing
                setActiveUser(currentEntry, initOnlyStaff, List.of("ctsv.access"));
                mvc.perform(get(AuthzBootstrapController.BOOTSTRAP_PATH)
                                .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.contextualAreas").isEmpty());

                // Phase 4: SPI error isolation alongside healthy real DrlContextualRoleContributor
                var failingShcn = new SubsystemContextualRoleContributor() {
                    @Override
                    public SubsystemCode subsystem() {
                        return SubsystemCode.SHCN;
                    }

                    @Override
                    public List<DynamicRolePresence> findDynamicRoles(UserIdentity identity) {
                        throw new QueryTimeoutException("Simulated SHCN SPI timeout");
                    }
                };
                var degradedMvc = buildMvc(authzService, catalogCache, List.of(drlContributor, failingShcn), currentEntry);
                setActiveUser(currentEntry, svMulti, List.of("ctsv.access"));
                degradedMvc.perform(get(AuthzBootstrapController.BOOTSTRAP_PATH)
                                .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"))
                        .andExpect(status().isOk())
                        .andExpect(header().string(AuthzWebAdvice.HEADER_REVISION, "c" + catalogVersion + "-u0"))
                        .andExpect(header().string(HttpHeaders.CACHE_CONTROL, AuthzWebAdvice.CACHE_CONTROL_PRIVATE_NO_STORE))
                        .andExpect(header().string(HttpHeaders.VARY, containsString(HttpHeaders.AUTHORIZATION)))
                        .andExpect(jsonPath("$.contextualAreas.DRL.CA_NHAN.mode").value("ACTIVE"))
                        .andExpect(jsonPath("$.contextualAreas.SHCN").doesNotExist())
                        .andExpect(jsonPath("$.degradedModules", contains("SHCN")));
            } finally {
                connection.rollback();
            }
        }

        // Verify full rollback left ctsv_authz_fresh_test spotless
        baseline.forEach((table, count) -> assertThat(
                verificationSql.queryForObject("SELECT COUNT(*) FROM dbo." + table, Long.class))
                .as("rollback " + table)
                .isEqualTo(count));
        assertThat(verificationSql.queryForObject(
                "SELECT COUNT(*) FROM dbo.nguoi_dung WHERE thoi_diem_xoa IS NULL", Long.class))
                .isEqualTo(activeUsersBefore);
    }

    private MockMvc buildMvc(
            FoundationAuthzService authzService,
            PermissionCatalogCache catalogCache,
            List<SubsystemContextualRoleContributor> contributors,
            AtomicReference<LoadedEntry> currentEntry) {
        AuthAccess authAccess = new AuthAccess() {
            @Override
            public Principal verifyAccessToken(String token) {
                if ("valid-token".equals(token)) {
                    return VALID_PRINCIPAL;
                }
                throw AuthzAuthTestBridge.failure(401, "UNAUTHENTICATED");
            }

            @Override
            public State requireCtsvAccess(Principal principal, UUID mappedAccountId) {
                throw new UnsupportedOperationException("Must not call requireCtsvAccess");
            }
        };
        var entryFilter = new AuthzEntryFilter(authAccess, p -> currentEntry.get(), catalogCache, new ObjectMapper());
        return MockMvcBuilders.standaloneSetup(new AuthzBootstrapController(authzService, contributors))
                .setControllerAdvice(new AuthzWebAdvice(catalogCache))
                .addFilters(entryFilter)
                .build();
    }

    private static void setActiveUser(
            AtomicReference<LoadedEntry> entryRef, TestUser user, List<String> authFunctions) {
        entryRef.set(new LoadedEntry(
                new AccountAuthState(ACCOUNT_ID, "u-" + user.userId(), true, 1L, true, authFunctions),
                new L1IdentityRecord(user.userId(), true, false, 0L, user.studentId(), user.staffId())));
    }

    private record TestUser(long userId, Long studentId, Long staffId) {}

    private static TestUser createUser(JdbcTemplate jdbc, String code, boolean withStudent, boolean withStaff) {
        long userId = jdbc.queryForObject(
                "SET NOCOUNT ON; INSERT dbo.nguoi_dung(ho_ten, dia_chi_email, dang_hoat_dong) VALUES (?, ?, 1); SELECT CAST(SCOPE_IDENTITY() AS bigint);",
                Long.class,
                code,
                code + "@dut.udn.vn");
        Long studentId = null;
        if (withStudent) {
            studentId = jdbc.queryForObject(
                    "SET NOCOUNT ON; INSERT dbo.sinh_vien(mssv, nguoi_dung_id) VALUES (?, ?); SELECT CAST(SCOPE_IDENTITY() AS bigint);",
                    Long.class,
                    code + "-sv",
                    userId);
        }
        Long staffId = null;
        if (withStaff) {
            staffId = jdbc.queryForObject(
                    "SET NOCOUNT ON; INSERT dbo.can_bo(ma_cb, nguoi_dung_id) VALUES (?, ?); SELECT CAST(SCOPE_IDENTITY() AS bigint);",
                    Long.class,
                    code + "-cb",
                    userId);
        }
        return new TestUser(userId, studentId, staffId);
    }

    private static long insertCanonicalGrant(JdbcTemplate jdbc, long userId, String roleCode, String moduleCode) {
        return jdbc.queryForObject(
                """
                SET NOCOUNT ON;
                DECLARE @now datetimeoffset(7) = TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00');
                INSERT dbo.phan_quyen_nguoi_dung(
                    nguoi_dung_id, vai_tro_id, ma_phan_he, don_vi_id, bao_gom_don_vi_con,
                    hieu_luc_tu, hieu_luc_den, nguoi_cap_quyen_id, thoi_diem_tao, la_grant_chuan)
                SELECT ?, r.id, ?, NULL, 0, DATEADD(second, -60, @now), NULL, ?, @now, 1
                FROM dbo.vai_tro r WHERE r.ma = ?;
                SELECT CAST(SCOPE_IDENTITY() AS bigint);
                """,
                Long.class,
                userId,
                moduleCode,
                userId,
                roleCode);
    }

    private static void insertDeny(JdbcTemplate jdbc, long grantId, String permCode, long actorUserId) {
        jdbc.update(
                """
                INSERT dbo.phan_quyen_nguoi_dung_tu_choi(grant_id, quyen_id, nguoi_tao_id)
                SELECT ?, q.id, ?
                FROM dbo.quyen q WHERE q.ma = ?
                """,
                grantId,
                actorUserId,
                permCode);
    }

    private static long createForm(JdbcTemplate jdbc, String code) {
        String payload = """
                {"formCode":"%s","title":"Synthetic AUTHZ-04","maxScore":"100","groups":[
                  {"displayOrder":1,"name":"Synthetic group","maxScore":"100","criteria":[
                    {"criterionCode":"SCORE","kind":"SCORING","displayOrder":1,"content":"Synthetic score","maxScore":"100"}
                  ]}
                ],"ratingThresholds":[{"minScore":"0","label":"Kem"}]}
                """.formatted(code);
        return jdbc.queryForObject("EXEC dbo.RL_TaoBieuMau @BaseFormVersionID=NULL, @Payload=?",
                (rs, rowNum) -> rs.getLong("FormVersionId"), payload);
    }

    private static long createFaculty(JdbcTemplate jdbc, String code) {
        return jdbc.queryForObject("INSERT dbo.don_vi(ma) OUTPUT inserted.id VALUES (?)", Long.class, code);
    }

    private static long createClass(JdbcTemplate jdbc, String code, long facultyId) {
        return jdbc.queryForObject(
                "INSERT dbo.lop_sinh_hoat(ma, khoa_quan_ly_id) OUTPUT inserted.id VALUES (?, ?)",
                Long.class,
                code,
                facultyId);
    }

    private static long createRound(JdbcTemplate jdbc, String code, long formId, int scheduleYear) {
        long semesterId = jdbc.queryForObject("INSERT dbo.hoc_ky(ma) OUTPUT inserted.id VALUES (?)", Long.class, code);
        jdbc.update(
                """
                INSERT dbo.RLDot(MaDot, TenDot, HocKyID, BieuMauID, BatDauSV, KetThucSV,
                                 BatDauLop, KetThucLop, BatDauKhoa, KetThucKhoa)
                SELECT ?, N'Synthetic AUTHZ-04', ?, ?,
                       SelfStart, DATEADD(month, 1, SelfStart), DATEADD(month, 1, SelfStart),
                       DATEADD(month, 2, SelfStart), DATEADD(month, 2, SelfStart), DATEADD(month, 3, SelfStart)
                FROM (VALUES (CAST(DATEFROMPARTS(?, 1, 1) AS datetimeoffset(7)))) AS schedule(SelfStart)
                """,
                code,
                semesterId,
                formId,
                scheduleYear);
        return jdbc.queryForObject("SELECT ID FROM dbo.RLDot WHERE MaDot = ?", Long.class, code);
    }

    private static long insertKhoaDot(JdbcTemplate jdbc, long roundId, long facultyId, Long facultyRepId) {
        return jdbc.queryForObject(
                """
                SET NOCOUNT ON;
                INSERT dbo.RLKhoaDot(DotID, KhoaID, DaiDienKhoaID) VALUES (?, ?, ?);
                SELECT CAST(SCOPE_IDENTITY() AS bigint);
                """,
                Long.class,
                roundId,
                facultyId,
                facultyRepId);
    }

    private static void insertLopDot(
            JdbcTemplate jdbc, long khoaDotId, long classId, Long studentMonitorId, Long gvcnId, Long confirmedByUserId) {
        long classRoundId = jdbc.queryForObject(
                """
                SET NOCOUNT ON;
                INSERT dbo.RLLopDot(KhoaDotID, LopID, LopTruongID, GVCNID) VALUES (?, ?, ?, ?);
                SELECT CAST(SCOPE_IDENTITY() AS bigint);
                """,
                Long.class,
                khoaDotId,
                classId,
                studentMonitorId,
                gvcnId);
        if (confirmedByUserId != null) {
            completeHistoricalDossier(jdbc, classRoundId, confirmedByUserId);
        }
    }

    private static void completeHistoricalDossier(JdbcTemplate jdbc, long classRoundId, long confirmedByUserId) {
        // This lifecycle fixture has no ballots, so class closure needs only the audit event and marker.
        jdbc.update("""
                INSERT dbo.nhat_ky_thao_tac (su_kien_id, loai_doi_tuong, doi_tuong_id, hanh_dong)
                VALUES (NEWID(), N'RLLopDot', CONVERT(nvarchar(128), ?), N'RL_CHOT_LOP');
                """, classRoundId);
        jdbc.update("UPDATE dbo.RLLopDot SET NgayChotLop = SYSUTCDATETIME() WHERE ID = ?", classRoundId);

        // Synthetic metadata for the two stored originals required by the dossier guard.
        for (int documentType : List.of(1, 2)) {
            jdbc.update("""
                    INSERT dbo.van_ban (ma_van_ban) VALUES (NEWID());
                    DECLARE @documentId bigint = SCOPE_IDENTITY();
                    INSERT dbo.tep_dinh_kem (ten_tep, kieu_noi_dung, trang_thai_luu_tru, sha256)
                    VALUES (N'synthetic-authz-drl.pdf', N'application/pdf', N'available', REPLICATE('a', 64));
                    DECLARE @fileId bigint = SCOPE_IDENTITY();
                    INSERT dbo.phien_ban_van_ban (van_ban_id, so_phien_ban, tep_goc_id, sha256_tap_du_lieu, thoi_diem_chot)
                    VALUES (@documentId, 1, @fileId, REPLICATE('a', 64), SYSUTCDATETIME());
                    INSERT dbo.RLVanBanKy (LopDotID, LoaiVanBan, PhienBanVanBanID)
                    VALUES (?, ?, SCOPE_IDENTITY());
                    """, classRoundId, documentType);
        }

        jdbc.update("UPDATE dbo.RLLopDot SET NgayLapHoSo = SYSUTCDATETIME() WHERE ID = ?", classRoundId);
        jdbc.update("UPDATE dbo.RLLopDot SET NgayGuiKhoa = SYSUTCDATETIME() WHERE ID = ?", classRoundId);
        jdbc.update("UPDATE dbo.RLLopDot SET NgayKhoaKy = SYSUTCDATETIME() WHERE ID = ?", classRoundId);
        jdbc.update("""
                UPDATE dbo.RLLopDot SET NguoiXNCTSVID = ?, NgayXNCTSV = SYSUTCDATETIME() WHERE ID = ?
                """, confirmedByUserId, classRoundId);
    }

    private static Map<String, Long> rowCounts(JdbcTemplate sql) {
        var counts = new LinkedHashMap<String, Long>();
        for (String table : MONITORED_TABLES) {
            counts.put(table, sql.queryForObject("SELECT COUNT(*) FROM dbo." + table, Long.class));
        }
        return counts;
    }
}
