package pbl6.ctsv.foundation.sync;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.StringHttpMessageConverter;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.http.converter.json.ProblemDetailJacksonMixin;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.auth.AuthzAuthTestBridge;
import pbl6.ctsv.foundation.authz.AuthzEntryFilter;
import pbl6.ctsv.foundation.authz.AuthzGrantReader;
import pbl6.ctsv.foundation.authz.AuthzWebAdvice;
import pbl6.ctsv.foundation.authz.FoundationAuthzService;
import pbl6.ctsv.foundation.authz.PermissionCatalogCache;
import pbl6.ctsv.foundation.authz.PermissionResolver;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminHttp;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminSupport;

/** Real SQL auth state, grants, receipts, audit and worker. Only token decoding and the SIS runner are doubles. */
final class SyncAdminFixture implements AutoCloseable {
    static final String PATH = "/api/ctsv/nen-tang/quan-tri/dong-bo";
    static final String AUTH = "Bearer synthetic-operator";
    final ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .addMixIn(ProblemDetail.class, ProblemDetailJacksonMixin.class);
    final HikariDataSource ds;
    final JdbcTemplate jdbc;
    final DataSourceTransactionManager tx;
    final AuthzAuthTestBridge.Handle auth;
    final UUID account = UUID.randomUUID();
    final long user;
    final long grant;

    SyncAdminFixture() throws Exception {
        var config = new HikariConfig();
        config.setDataSource(SyncTargetTestDatabase.ensureLatestSchema());
        config.setMinimumIdle(0);
        config.setMaximumPoolSize(8);
        ds = new HikariDataSource(config);
        jdbc = new JdbcTemplate(ds);
        tx = new DataSourceTransactionManager(ds);
        auth = AuthzAuthTestBridge.create(jdbc, tx, () -> null);
        String tag = "s07." + account.toString().substring(0, 10);
        user = SyncOrchestrationSchemaAndLifecycleIT.insertUser(jdbc, tag + "@example.invalid");
        jdbc.update("""
                INSERT dbo.TaiKhoan(ID,TenDangNhap,TenDangNhapChuanHoa,MatKhauHash,TrangThai,PhienBanToken,ThoiDiemTao,ThoiDiemCapNhat)
                VALUES(?,?,?,?,1,1,SYSUTCDATETIME(),SYSUTCDATETIME())
                """, account, tag, tag, "$argon2id$v=19$m=19456,t=2,p=1$test$test");
        jdbc.update("INSERT dbo.TaiKhoan_VaiTro(TaiKhoanID,VaiTroID) SELECT ?,ID FROM dbo.VaiTro WHERE MaVaiTro=N'CTSV_USER'", account);
        jdbc.update("""
                INSERT dbo.dinh_danh_dang_nhap(nguoi_dung_id,ma_nha_cung_cap,ma_chu_the_dang_nhap,thoi_diem_xac_minh,thoi_diem_tao)
                VALUES(?,?,?,SYSUTCDATETIME(),SYSUTCDATETIME())
                """, user, auth.issuer(), account.toString());
        grant = jdbc.queryForObject("""
                SET NOCOUNT ON;
                INSERT dbo.phan_quyen_nguoi_dung(nguoi_dung_id,vai_tro_id,ma_phan_he,bao_gom_don_vi_con,
                    hieu_luc_tu,nguoi_cap_quyen_id,thoi_diem_tao,la_grant_chuan)
                SELECT ?,id,N'CTSV',0,DATEADD(minute,-5,SYSUTCDATETIME()),?,SYSUTCDATETIME(),1
                FROM dbo.vai_tro WHERE ma=N'admin_ctsv';
                SELECT CAST(SCOPE_IDENTITY() AS bigint);
                """, Long.class, user, user);
    }

    SyncReadFixture source(String... checkpoints) {
        return SyncReadFixture.create(jdbc, Set.of(checkpoints));
    }

    SyncOrchestratorProperties properties(String code, boolean enabled) {
        return properties(code, enabled, 300);
    }

    SyncOrchestratorProperties properties(String code, boolean enabled, int readGateTimeoutMs) {
        return new SyncOrchestratorProperties(enabled, code, URI.create("http://127.0.0.1:9"), "fixture",
                SyncTargetTestDatabase.DATABASE_NAME, "DEV2022", null, readGateTimeoutMs, 2, 120000);
    }

    SyncGroupOrchestrator worker(String code, SyncGroupOrchestrator.ResourceRunner runner) {
        return new SyncGroupOrchestrator(ds, tx, SyncDedicatedDataSource.wrapExternal(ds), properties(code, true),
                new SyncReconciler(), new SyncReadinessInspector(), runner);
    }

    MockMvc mvc(String code, SyncGroupOrchestrator worker) {
        var cache = new PermissionCatalogCache(jdbc, Clock.systemUTC());
        var authAccess = new AuthAccess() {
            @Override
            public Principal verifyAccessToken(String token) {
                if (!"synthetic-operator".equals(token)) {
                    throw AuthzAuthTestBridge.failure(401, "UNAUTHENTICATED");
                }
                return auth.principal(account, 1);
            }

            @Override
            public State requireCtsvAccess(Principal principal, UUID mappedAccountId) {
                throw new AssertionError("Entry filter must use live auth state");
            }
        };
        var reader = new AuthzGrantReader(jdbc);
        var filter = new AuthzEntryFilter(authAccess, auth.readPort(), reader, cache, tx, mapper);
        var http = new AuthzAdminHttp(mapper);
        var support = new AuthzAdminSupport(jdbc, auth.readPort(),
                new FoundationAuthzService(cache, reader, new PermissionResolver()), http, tx, auth.issuer());
        var queries = new SyncAdminQueries(jdbc, properties(code, worker != null), new SyncReadinessInspector());
        var service = new SyncAdminService(support, queries, Optional.ofNullable(worker), tx);
        return MockMvcBuilders.standaloneSetup(new SyncAdminController(service, http))
                .setControllerAdvice(new AuthzWebAdvice(cache))
                .setMessageConverters(new StringHttpMessageConverter(StandardCharsets.UTF_8),
                        new MappingJackson2HttpMessageConverter(mapper))
                .addFilters(filter).build();
    }

    @Override
    public void close() {
        try {
            jdbc.update("UPDATE dbo.TaiKhoan SET TrangThai=0,PhienBanToken=PhienBanToken+1 WHERE ID=?", account);
            jdbc.update("DELETE dbo.phan_quyen_nguoi_dung WHERE id=?", grant);
            jdbc.update("UPDATE dbo.nguoi_dung SET dang_hoat_dong=0 WHERE id=?", user);
        } finally {
            ds.close();
        }
    }
}
