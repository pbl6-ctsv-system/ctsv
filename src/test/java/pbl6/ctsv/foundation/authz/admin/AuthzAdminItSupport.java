package pbl6.ctsv.foundation.authz.admin;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javax.sql.DataSource;
import org.mockito.Mockito;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.StringHttpMessageConverter;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.http.converter.json.ProblemDetailJacksonMixin;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.DefaultTransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.auth.AuthIdentityReadPort.AccountAuthState;
import pbl6.ctsv.auth.AuthzAuthTestBridge;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort;
import pbl6.ctsv.foundation.authz.AdminProtectionGuard;
import pbl6.ctsv.foundation.authz.AuthzEntryFilter;
import pbl6.ctsv.foundation.authz.AuthzEntryFilter.LoadedEntry;
import pbl6.ctsv.foundation.authz.AuthzGrantReader;
import pbl6.ctsv.foundation.authz.AuthzGrantReader.L1IdentityRecord;
import pbl6.ctsv.foundation.authz.AuthzInternalErrorAdvice;
import pbl6.ctsv.foundation.authz.AuthzWebAdvice;
import pbl6.ctsv.foundation.authz.AuthzWebAdvice.AuthzException;
import pbl6.ctsv.foundation.authz.FoundationAuthzService;
import pbl6.ctsv.foundation.authz.PermissionCatalogCache;
import pbl6.ctsv.foundation.authz.PermissionResolver;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.ActorSession;

import static org.assertj.core.api.Assertions.assertThat;

/** Package-private shared SQL Server IT harness for all foundation.authz.admin integration tests. */
final class AuthzAdminItSupport {

    static final String BASE = AuthzAdminHttp.BASE_PATH;
    static final String RACE_REASON_PREFIX = "SYNTHETIC-AUTHZ-RACE ";
    static final String SYNTHETIC_PHC_HASH = "$argon2id$v=19$m=19456,t=2,p=1$test$test";

    private AuthzAdminItSupport() {}

    @FunctionalInterface
    interface SavepointAction {
        void run(SavepointEnv env) throws Exception;
    }

    record SyntheticUser(long userId, UUID accountId, String username, Long staffId) {
        ActorSession session(long tokenVersion) {
            return new ActorSession(userId, accountId, tokenVersion);
        }
    }

    record SavepointEnv(
            JdbcTemplate jdbc,
            MockMvc mvc,
            String issuer,
            AtomicReference<LoadedEntry> entryRef,
            PermissionCatalogCache catalogCache,
            AuthzGrantAdminService grantService,
            AuthzCatalogAdminService catalogService,
            AuthzIdentityAdminService identityService,
            AuthzAuthTestBridge.Handle auth,
            AuthzAdminSupport support,
            UserAdminService users) {

        void setActor(long userId, UUID accountId, String username, Long staffId) {
            entryRef.set(new LoadedEntry(
                    new AccountAuthState(accountId, username, true, 1L, true, List.of("ctsv.access")),
                    new L1IdentityRecord(userId, true, false, 0L, null, staffId)));
        }

        void setActor(SyntheticUser user) {
            setActor(user.userId(), user.accountId(), user.username(), user.staffId());
        }
    }

    record RaceOutcome<T>(T value, AuthzException authzError, Throwable unexpected) {}

    record RaceSummary<T>(int successCount, List<T> successResults, List<String> failureErrorCodes, int deadlockCount) {}

    record LiveAdminServices(
            JdbcTemplate jdbc,
            DataSourceTransactionManager txManager,
            AuthzAuthTestBridge.Handle auth,
            PermissionCatalogCache catalogCache,
            AuthzGrantReader grantReader,
            FoundationAuthzService authzService,
            AdminProtectionGuard adminGuard,
            AuthzAdminSupport support,
            AuthzGrantAdminService grantService,
            AuthzCatalogAdminService catalogService,
            AuthzIdentityAdminService identityService) {}

    static LiveAdminServices createLiveAdminServices(DataSource source, ObjectMapper mapper) {
        var jdbc = new JdbcTemplate(source);
        var txManager = new DataSourceTransactionManager(source);
        var auth = AuthzAuthTestBridge.create(jdbc, txManager, () -> null);
        var catalogCache = new PermissionCatalogCache(jdbc, Clock.systemUTC());
        var grantReader = new AuthzGrantReader(jdbc);
        var authzService = new FoundationAuthzService(catalogCache, grantReader, new PermissionResolver());
        var adminGuard = new AdminProtectionGuard(jdbc, auth.readPort(), auth.issuer());
        var support = new AuthzAdminSupport(
                jdbc, auth.readPort(), authzService, new AuthzAdminHttp(mapper), txManager, auth.issuer(), fixtureGate(jdbc));
        var grantService = new AuthzGrantAdminService(
                jdbc, catalogCache, grantReader, authzService, adminGuard, support);
        var catalogService = new AuthzCatalogAdminService(jdbc, catalogCache, support);
        var identityService = new AuthzIdentityAdminService(jdbc, auth.readPort(), adminGuard, support, List.of());
        return new LiveAdminServices(
                jdbc, txManager, auth, catalogCache, grantReader, authzService, adminGuard, support,
                grantService, catalogService, identityService);
    }

    private static FoundationSyncReadPort fixtureGate(JdbcTemplate jdbc) {
        return resources -> new FoundationSyncReadPort.VerifiedSourceContext(
                fixtureSource(jdbc), new UUID(0, 1), null);
    }

    static long fixtureSource(JdbcTemplate db) {
        var ids = db.queryForList("SELECT id FROM dbo.he_thong_ngoai WHERE ma='DAOTAO'", Long.class);
        return ids.isEmpty() ? db.queryForObject("""
                SET NOCOUNT ON; INSERT dbo.he_thong_ngoai(ma,ten,dang_hoat_dong) VALUES (?,'Synthetic SIS',1);
                SELECT CAST(SCOPE_IDENTITY() AS bigint)
                """, Long.class, "DAOTAO") : ids.getFirst();
    }

    static long fixtureStaff(JdbcTemplate db, long source, String code, String retired, String unit, String ended) {
        return db.queryForObject("""
                SET NOCOUNT ON;
                INSERT dbo.can_bo(he_thong_nguon_id,ma_dinh_danh_ben_ngoai,ma_cb,ho_ten,huu_tri_nguon,
                                  ma_bo_phan_nguon,het_hieu_luc_nguon,dang_hien_dien_nguon)
                VALUES (?,?,?,N'Synthetic staff',?,?,?,1);
                SELECT CAST(SCOPE_IDENTITY() AS bigint)
                """, Long.class, source, "ext-" + code, code, retired, unit, ended);
    }

    static long fixtureGrantUnit(JdbcTemplate db, long sourceId, String code) {
        return db.queryForObject("""
                SET NOCOUNT ON;
                INSERT dbo.don_vi(ma,ten,ma_bo_phan_nguon,he_thong_nguon_id,ma_dinh_danh_ben_ngoai,dang_hien_dien_nguon)
                VALUES (?, N'Synthetic unit', N'100', ?, ?, 1);
                SELECT CAST(SCOPE_IDENTITY() AS bigint);
                """, Long.class, code, sourceId, "grant-eligibility-unit-" + code);
    }

    static void fixtureCtsvEmployment(JdbcTemplate db, SyntheticUser user, long unitId, String position) {
        long sourceId = fixtureSource(db);
        db.update("""
                UPDATE dbo.can_bo SET he_thong_nguon_id=?, ma_dinh_danh_ben_ngoai=?, don_vi_nguon_id=?,
                                       dang_hien_dien_nguon=1, huu_tri_nguon=N'0', ma_chuc_vu_nguon=?
                WHERE id=?
                """, sourceId, "ext-" + user.username(), unitId, position, user.staffId());
    }

    static int count(JdbcTemplate db, String sql, Object... args) {
        Integer value = db.queryForObject(sql, Integer.class, args);
        return value == null ? 0 : value;
    }

    static void insertVerifiedProfileLink(
            JdbcTemplate jdbc, UUID actorAccId, UUID targetAccId, String sourceSystem, String profileType, String sourceId) {
        UUID eventId = UUID.randomUUID();
        jdbc.update("""
                DECLARE @now datetimeoffset(7) = TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00');
                INSERT dbo.NhatKyAuth(SuKienID, MaTuongQuan, ThoiDiem, ActorID, TaiKhoanDichID, HanhDong, LyDo)
                VALUES (?, ?, @now, ?, ?, N'ACCOUNT_LINKS_CHANGED', N'Synthetic AUTHZ IT')
                """, eventId.toString(), UUID.randomUUID().toString(), actorAccId.toString(), targetAccId.toString());
        long auditId = jdbc.queryForObject("SELECT ID FROM dbo.NhatKyAuth WHERE SuKienID = ?", Long.class, eventId.toString());
        jdbc.update("""
                DECLARE @now datetimeoffset(7) = TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00');
                INSERT dbo.LienKetHoSo(TaiKhoanID, HeThongNguon, LoaiHoSo, DinhDanhNguon, TaoLuc, XacMinhLuc, CanCuXacMinh, NhatKyTaoID)
                VALUES (?, ?, ?, ?, @now, @now, N'Verified synthetic test', ?)
                """, targetAccId.toString(), sourceSystem, profileType, sourceId, auditId);
    }

    static long insertUnboundStudent(JdbcTemplate jdbc, long sourceId, String extId, String mssv, String fullName) {
        return jdbc.queryForObject("""
                SET NOCOUNT ON;
                INSERT dbo.sinh_vien(he_thong_nguon_id, ma_dinh_danh_ben_ngoai, mssv, ho_ten, nguoi_dung_id)
                VALUES (?, ?, ?, ?, NULL);
                SELECT CAST(SCOPE_IDENTITY() AS bigint);
                """, Long.class, sourceId, extId, mssv, fullName);
    }

    static ObjectMapper isoProblemMapper() {
        return new ObjectMapper()
                .registerModule(new JavaTimeModule())
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
                .addMixIn(ProblemDetail.class, ProblemDetailJacksonMixin.class);
    }

    static void withSavepointRollback(DataSource source, ObjectMapper mapper, SavepointAction action) throws Exception {
        withSavepointRollback(source, mapper, false, action);
    }

    static void withSavepointRollback(DataSource source, ObjectMapper mapper, boolean observeWrites,
                                      SavepointAction action) throws Exception {
        try (var connection = source.getConnection()) {
            connection.setAutoCommit(false);
            var singleSource = new SingleConnectionDataSource(connection, true);
            var jdbc = new JdbcTemplate(singleSource);
            var outerTxManager = new DataSourceTransactionManager(singleSource);
            outerTxManager.setNestedTransactionAllowed(true);
            var savepointTxManager = new SavepointTxManager(outerTxManager);

            var auth = AuthzAuthTestBridge.create(jdbc, savepointTxManager, () -> null);
            var catalogCache = new PermissionCatalogCache(jdbc, Clock.systemUTC());
            var grantReader = new AuthzGrantReader(jdbc);
            var authzService = new FoundationAuthzService(catalogCache, grantReader, new PermissionResolver());
            var adminGuard = new AdminProtectionGuard(jdbc, auth.readPort(), auth.issuer());
            var http = new AuthzAdminHttp(mapper);
            var baseSupport = new AuthzAdminSupport(
                    jdbc, auth.readPort(), authzService, http, savepointTxManager, auth.issuer(), fixtureGate(jdbc));
            var support = observeWrites ? Mockito.spy(baseSupport) : baseSupport;

            var grantService = new AuthzGrantAdminService(
                    jdbc, catalogCache, grantReader, authzService, adminGuard, support);
            var catalogService = new AuthzCatalogAdminService(jdbc, catalogCache, support);
            var identities = new AuthzIdentityAdminService(jdbc, auth.readPort(), adminGuard, support, List.of());
            var identityService = observeWrites ? Mockito.spy(identities) : identities;
            var users = new UserAdminService(jdbc, auth.management(), support, adminGuard, identityService);

            var entryRef = new AtomicReference<LoadedEntry>();
            var entryFilter = new AuthzEntryFilter(
                    validAuthAccess(auth.issuer(), entryRef), p -> entryRef.get(), catalogCache, mapper);
            var mvc = MockMvcBuilders.standaloneSetup(
                            new AuthzAdminController(grantService, catalogService, support),
                            new AuthzIdentityAdminController(identityService, support),
                            new UserAdminController(users))
                    .setControllerAdvice(new AuthzWebAdvice(catalogCache), new AuthzInternalErrorAdvice(catalogCache))
                    .setMessageConverters(
                            new StringHttpMessageConverter(StandardCharsets.UTF_8),
                            new MappingJackson2HttpMessageConverter(mapper))
                    .addFilters(entryFilter)
                    .build();

            try {
                new TransactionTemplate(outerTxManager).executeWithoutResult(outerStatus -> {
                    try {
                        action.run(new SavepointEnv(
                                jdbc, mvc, auth.issuer(), entryRef, catalogCache,
                                grantService, catalogService, identityService, auth, support, users));
                    } catch (Exception ex) {
                        throw new RuntimeException(ex);
                    } finally {
                        outerStatus.setRollbackOnly();
                    }
                });
            } catch (RuntimeException ex) {
                if (ex.getCause() instanceof Exception checked) {
                    throw checked;
                }
                throw ex;
            } finally {
                connection.rollback();
            }
        }
    }

    /**
     * Wraps nested savepoints inside a rollback-only outer TX and dispatches ONLY TransactionSynchronization
     * callbacks registered during the nested TX when it commits cleanly (never forces reload if production forgot).
     */
    private static final class SavepointTxManager implements PlatformTransactionManager {
        private final DataSourceTransactionManager delegate;
        private final Deque<Integer> syncCountsBeforeNested = new ArrayDeque<>();

        SavepointTxManager(DataSourceTransactionManager delegate) {
            this.delegate = delegate;
        }

        @Override
        public TransactionStatus getTransaction(TransactionDefinition definition) {
            int currentCount = TransactionSynchronizationManager.isSynchronizationActive()
                    ? TransactionSynchronizationManager.getSynchronizations().size()
                    : 0;
            syncCountsBeforeNested.push(currentCount);
            var nested = new DefaultTransactionDefinition(definition);
            nested.setPropagationBehavior(TransactionDefinition.PROPAGATION_NESTED);
            return delegate.getTransaction(nested);
        }

        @Override
        public void commit(TransactionStatus status) {
            boolean rolledBack = status.isRollbackOnly();
            var newlyRegistered = extractNewSynchronizations();
            delegate.commit(status);
            if (!rolledBack) {
                for (var sync : newlyRegistered) {
                    sync.afterCommit();
                }
            }
        }

        @Override
        public void rollback(TransactionStatus status) {
            extractNewSynchronizations();
            delegate.rollback(status);
        }

        private List<TransactionSynchronization> extractNewSynchronizations() {
            int baselineCount = syncCountsBeforeNested.isEmpty() ? 0 : syncCountsBeforeNested.pop();
            if (!TransactionSynchronizationManager.isSynchronizationActive()) {
                return List.of();
            }
            var all = new ArrayList<>(TransactionSynchronizationManager.getSynchronizations());
            if (all.size() <= baselineCount) {
                return List.of();
            }
            var added = List.copyOf(all.subList(baselineCount, all.size()));
            TransactionSynchronizationManager.clearSynchronization();
            TransactionSynchronizationManager.initSynchronization();
            for (int i = 0; i < baselineCount; i++) {
                TransactionSynchronizationManager.registerSynchronization(all.get(i));
            }
            return added;
        }
    }

    static UUID createAuthAccount(
            JdbcTemplate jdbc, long ctsvUserRoleId, String username, boolean active, boolean withCtsvAccess) {
        UUID accountId = UUID.randomUUID();
        jdbc.update("""
                DECLARE @now datetimeoffset(7) = TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00');
                INSERT dbo.TaiKhoan(ID, TenDangNhap, TenDangNhapChuanHoa, MatKhauHash, TrangThai, PhienBanToken, ThoiDiemTao, ThoiDiemCapNhat)
                VALUES (?, ?, ?, ?, ?, 1, @now, @now)
                """, accountId.toString(), username, username.toLowerCase(), SYNTHETIC_PHC_HASH, active ? 1 : 0);
        if (withCtsvAccess) {
            jdbc.update("INSERT dbo.TaiKhoan_VaiTro(TaiKhoanID, VaiTroID) VALUES (?, ?)",
                    accountId.toString(), ctsvUserRoleId);
        }
        return accountId;
    }

    static long insertL1User(JdbcTemplate jdbc, String fullName, String email, boolean active) {
        return jdbc.queryForObject("""
                SET NOCOUNT ON;
                DECLARE @now datetimeoffset(7) = TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00');
                INSERT dbo.nguoi_dung(ho_ten, dia_chi_email, dang_hoat_dong, thoi_diem_tao, thoi_diem_cap_nhat, authz_version)
                VALUES (?, ?, ?, @now, @now, 0);
                SELECT CAST(SCOPE_IDENTITY() AS bigint);
                """, Long.class, fullName, email, active ? 1 : 0);
    }

    static void bindVerifiedLogin(JdbcTemplate jdbc, long userId, String issuer, UUID accountId) {
        jdbc.update("""
                DECLARE @now datetimeoffset(7) = TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00');
                INSERT dbo.dinh_danh_dang_nhap(nguoi_dung_id, ma_nha_cung_cap, ma_chu_the_dang_nhap, thoi_diem_xac_minh, thoi_diem_tao)
                VALUES (?, ?, ?, @now, @now)
                """, userId, issuer, accountId.toString());
    }

    static SyntheticUser createVerifiedUser(
            JdbcTemplate jdbc, long ctsvUserRoleId, String issuer, String tag, boolean active, boolean withStaff, boolean withCtsvAccess) {
        String username = "u." + tag;
        UUID accountId = createAuthAccount(jdbc, ctsvUserRoleId, username, true, withCtsvAccess);
        long userId = insertL1User(jdbc, "Nguoi dung " + tag, tag + "@dut.udn.vn", active);
        bindVerifiedLogin(jdbc, userId, issuer, accountId);
        Long staffId = null;
        if (withStaff) {
            staffId = jdbc.queryForObject("""
                    SET NOCOUNT ON;
                    INSERT dbo.can_bo(nguoi_dung_id, ma_cb, ho_ten)
                    VALUES (?, ?, ?);
                    SELECT CAST(SCOPE_IDENTITY() AS bigint);
                    """, Long.class, userId, "CB-" + tag.substring(0, Math.min(tag.length(), 14)), "Can bo " + tag);
        }
        return new SyntheticUser(userId, accountId, username, staffId);
    }

    static long insertCanonicalGrant(JdbcTemplate jdbc, long userId, String roleCode, String moduleCode) {
        return insertCanonicalGrant(jdbc, userId, roleCode, moduleCode, null);
    }

    static long insertCanonicalGrant(
            JdbcTemplate jdbc, long userId, String roleCode, String moduleCode, Instant effectiveTo) {
        Long roleId = jdbc.queryForObject("SELECT id FROM dbo.vai_tro WHERE ma = ?", Long.class, roleCode);
        return jdbc.queryForObject("""
                SET NOCOUNT ON;
                DECLARE @now datetimeoffset(7) = TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00');
                INSERT dbo.phan_quyen_nguoi_dung(
                    nguoi_dung_id, vai_tro_id, ma_phan_he, don_vi_id, bao_gom_don_vi_con,
                    hieu_luc_tu, hieu_luc_den, nguoi_cap_quyen_id, thoi_diem_tao, la_grant_chuan)
                VALUES (?, ?, ?, NULL, 0, DATEADD(minute, -5, @now), ?, ?, @now, 1);
                SELECT CAST(SCOPE_IDENTITY() AS bigint);
                """, Long.class, userId, roleId, moduleCode, AuthzAdminSupport.toUtcOffset(effectiveTo), userId);
    }

    static void insertDeny(JdbcTemplate jdbc, long grantId, String permCode, long actorUserId) {
        Long permId = jdbc.queryForObject("SELECT id FROM dbo.quyen WHERE ma = ?", Long.class, permCode);
        jdbc.update("""
                INSERT dbo.phan_quyen_nguoi_dung_tu_choi(grant_id, quyen_id, nguoi_tao_id, tao_luc)
                VALUES (?, ?, ?, TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00'))
                """, grantId, permId, actorUserId);
    }

    static Instant dbUtcNow(JdbcTemplate jdbc) {
        return jdbc.queryForObject(
                "SELECT TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00')", OffsetDateTime.class).toInstant();
    }

    static <T> RaceSummary<T> runConcurrent(Callable<T> first, Callable<T> second) throws Exception {
        var ready = new CountDownLatch(2);
        var start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            Future<RaceOutcome<T>> f1 = pool.submit(() -> runAfterLatch(ready, start, first));
            Future<RaceOutcome<T>> f2 = pool.submit(() -> runAfterLatch(ready, start, second));
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();

            var successes = new ArrayList<T>();
            var errorCodes = new ArrayList<String>();
            int deadlocks = 0;
            for (var outcome : List.of(f1.get(30, TimeUnit.SECONDS), f2.get(30, TimeUnit.SECONDS))) {
                if (outcome.authzError() != null) {
                    errorCodes.add(outcome.authzError().errorCode());
                } else if (outcome.unexpected() != null) {
                    if (AuthzAdminSupport.sqlErrorCode(outcome.unexpected()) == 1205) {
                        deadlocks++;
                    } else {
                        throw new AssertionError("Unexpected exception in race", outcome.unexpected());
                    }
                } else {
                    successes.add(outcome.value());
                }
            }
            return new RaceSummary<>(successes.size(), successes, errorCodes, deadlocks);
        }
    }

    private static <T> RaceOutcome<T> runAfterLatch(CountDownLatch ready, CountDownLatch start, Callable<T> task) {
        ready.countDown();
        try {
            if (!start.await(5, TimeUnit.SECONDS)) {
                return new RaceOutcome<>(null, null, new IllegalStateException("Start latch timed out"));
            }
            return new RaceOutcome<>(task.call(), null, null);
        } catch (AuthzException ex) {
            return new RaceOutcome<>(null, ex, null);
        } catch (Throwable ex) {
            return new RaceOutcome<>(null, null, ex);
        }
    }

    static void cleanupRaceRows(
            JdbcTemplate jdbc, List<UUID> raceKeys, List<Long> createdUsers, List<UUID> createdAccounts) {
        for (UUID key : raceKeys) {
            jdbc.update("DELETE FROM dbo.authz_idempotency_receipt WHERE idempotency_key = ?", key.toString());
        }
        var allUsers = new LinkedHashSet<Long>(createdUsers);
        for (UUID acc : createdAccounts) {
            allUsers.addAll(jdbc.queryForList(
                    "SELECT nguoi_dung_id FROM dbo.dinh_danh_dang_nhap WHERE ma_chu_the_dang_nhap = ?",
                    Long.class, acc.toString()));
        }
        for (long userId : allUsers) {
            jdbc.update(
                    "DELETE FROM dbo.phan_quyen_nguoi_dung_tu_choi WHERE grant_id IN (SELECT id FROM dbo.phan_quyen_nguoi_dung WHERE nguoi_dung_id = ?)",
                    userId);
            jdbc.update("DELETE FROM dbo.phan_quyen_nguoi_dung WHERE nguoi_dung_id = ?", userId);
            jdbc.update("DELETE FROM dbo.dinh_danh_dang_nhap WHERE nguoi_dung_id = ?", userId);
            jdbc.update("DELETE FROM dbo.can_bo WHERE nguoi_dung_id = ?", userId);
            jdbc.update("DELETE FROM dbo.sinh_vien WHERE nguoi_dung_id = ?", userId);
            jdbc.update(
                    "UPDATE dbo.nguoi_dung SET dang_hoat_dong = 0, thoi_diem_xoa = TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00') WHERE id = ?",
                    userId);
        }
        for (UUID acc : createdAccounts) {
            // LienKetHoSo (51103) and RefreshToken (51102) are append-only ledgers guarded by SQL triggers.
            jdbc.update("DELETE FROM dbo.TaiKhoan_VaiTro WHERE TaiKhoanID = ?", acc.toString());
            jdbc.update(
                    "UPDATE dbo.TaiKhoan SET TrangThai = 0, PhienBanToken = PhienBanToken + 1 WHERE ID = ?",
                    acc.toString());
        }
    }

    static void assertCleanBaseline(JdbcTemplate jdbc, Long expectedCatalogVersion) {
        if (expectedCatalogVersion != null) {
            assertThat(jdbc.queryForObject("SELECT catalog_version FROM dbo.authz_catalog_meta WHERE id = 1", Long.class))
                    .isEqualTo(expectedCatalogVersion);
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.nguoi_dung WHERE thoi_diem_xoa IS NULL", Long.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.phan_quyen_nguoi_dung", Long.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.phan_quyen_nguoi_dung_tu_choi", Long.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.dinh_danh_dang_nhap", Long.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.authz_idempotency_receipt", Long.class)).isZero();
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM dbo.nhat_ky_phan_quyen WHERE reason NOT LIKE N'SYNTHETIC-AUTHZ-RACE%'",
                Long.class)).isZero();
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM sys.triggers
                WHERE name = 'TR_nkpq_append_only'
                  AND parent_id = OBJECT_ID('dbo.nhat_ky_phan_quyen')
                  AND is_disabled = 0
                """, Integer.class)).isEqualTo(1);
    }

    private static AuthAccess validAuthAccess(String issuer, AtomicReference<LoadedEntry> entryRef) {
        return new AuthAccess() {
            @Override
            public Principal verifyAccessToken(String token) {
                if ("valid-token".equals(token)) {
                    var entry = entryRef.get();
                    return new Principal(issuer, entry.authState().accountId(), entry.authState().tokenVersion());
                }
                throw AuthzAuthTestBridge.failure(401, "UNAUTHENTICATED");
            }

            @Override
            public State requireCtsvAccess(Principal principal, UUID mappedAccountId) {
                throw new AssertionError("Unexpected requireCtsvAccess call");
            }
        };
    }
}
