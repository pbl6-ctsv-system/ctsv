package pbl6.ctsv.foundation.sync;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.sun.net.httpserver.HttpServer;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import jakarta.servlet.ServletInputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.StringHttpMessageConverter;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.http.converter.json.ProblemDetailJacksonMixin;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.support.TransactionTemplate;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static pbl6.ctsv.foundation.sync.SyncTestSupport.awaitTerminalGroup;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class SyncAdminApiIT {
    private static final String PATH = "/api/ctsv/nen-tang/quan-tri/dong-bo";
    private static final String AUTH = "Bearer synthetic-operator";
    private static final String ALL = """
            {"scope":"ALL","resources":[],"reason":"Run all"}
            """;
    private static final String PLANS = """
            {"scope":"CUSTOM","resources":["plans"],"reason":"Test data"}
            """;
    private static final String RETRY = """
            {"reason":"Retry group"}
            """;
    private Fixture f;

    @Test
    void overviewShowsDirtyMixedEpochAndPreRunFailuresWithoutDisclosingDiagnostics() throws Exception {
        var source = f.source("units", "nationalities", "plans");
        f.jdbc.update("""
                UPDATE dbo.dong_bo_trang_thai SET source_epoch=NEWID(),dang_ghi_do=1
                WHERE he_thong_nguon_id=? AND tai_nguyen='plans'
                """, source.sourceId());
        f.jdbc.update("""
                UPDATE dbo.dong_bo_trang_thai SET ma_loi_cuoi=N'SOURCE_EPOCH_CHANGED',
                    chi_tiet_loi_cuoi=N'DO_NOT_ECHO',thoi_diem_loi_cuoi=SYSUTCDATETIME()
                WHERE he_thong_nguon_id=? AND tai_nguyen='nationalities'
                """, source.sourceId());
        var overview = f.mvc(source.code(), null).perform(get(PATH + "/tong-quan").header("Authorization", AUTH))
                .andExpect(status().isOk()).andExpect(jsonPath("$.readiness.dirtyCount").value(1))
                .andExpect(jsonPath("$.readiness.missingCount").value(24))
                .andExpect(jsonPath("$.readiness.errorCount").value(1))
                .andExpect(jsonPath("$.readiness.epochConsistent").value(false))
                .andExpect(jsonPath("$.readiness.sourceEpoch").doesNotExist())
                .andExpect(jsonPath("$.resources[0].status").value("READY"))
                .andExpect(jsonPath("$.resources[0].checkpoint.ctVersion").value(0))
                .andExpect(jsonPath("$.resources[1].status").value("UNINITIALIZED"))
                .andExpect(jsonPath("$.resources[1].readIneligibleReason").value("SYNC_BASELINE_REQUIRED"))
                .andExpect(jsonPath("$.resources[2].status").value("ACTION_REQUIRED"))
                .andExpect(jsonPath("$.resources[2].lastError.errorCode").value("SOURCE_EPOCH_CHANGED"))
                .andExpect(jsonPath("$.resources[2].readEligible").value(true))
                .andExpect(jsonPath("$.resources[4].status").value("TRANSIENT_ERROR"))
                .andExpect(jsonPath("$.resources[4].readIneligibleReason").value("SYNC_DATA_INCONSISTENT"))
                .andReturn().getResponse();
        assertThat(overview.getContentAsString()).doesNotContain("DO_NOT_ECHO");
    }

    @Test
    void onlyDeadGroupTriggersRecoveryAndExactlyOneReadProbeAudit() throws Exception {
        var source = f.source();
        var mvc = f.mvc(source.code(), null);
        UUID id = UUID.randomUUID();
        f.jdbc.update("""
                INSERT dbo.dong_bo_goi(id,he_thong_nguon_id,pham_vi,tai_nguyen_yeu_cau_json,trang_thai,chu_so_huu,tong_so_muc)
                VALUES(?,?,N'CUSTOM',N'["nationalities"]',N'RUNNING',NEWID(),1)
                """, id, source.sourceId());
        f.jdbc.update("""
                INSERT dbo.dong_bo_goi_muc(goi_id,tai_nguyen,thu_tu,trang_thai)
                VALUES(?,N'nationalities',1,N'RUNNING')
                """, id);
        mvc.perform(get(PATH + "/tong-quan").header("Authorization", AUTH))
                .andExpect(status().isOk()).andExpect(jsonPath("$.latestGroup.status").value("INTERRUPTED"))
                .andExpect(jsonPath("$.activeGroups").isEmpty());
        mvc.perform(get(PATH + "/goi/" + id).header("Authorization", AUTH))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("INTERRUPTED"))
                .andExpect(jsonPath("$.items[0].status").value("INTERRUPTED"));
        mvc.perform(get(PATH + "/luot?groupId=" + id).header("Authorization", AUTH))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty());
        assertThat(f.jdbc.queryForList("""
                SELECT d.chuoi_moi FROM dbo.nhat_ky_thao_tac a
                JOIN dbo.chi_tiet_nhat_ky_thao_tac d ON a.id=d.nhat_ky_id
                WHERE a.he_thong_ngoai_id=? AND a.hanh_dong=N'SYNC_GROUP_RECONCILED' AND d.ten_truong=N'trigger'
                """, String.class, source.sourceId())).containsExactly("READ_PROBE");
    }

    @Test
    void bothCommandsLimitBodyBytesBeforeDispatch() throws Exception {
        var source = f.source();
        var mvc = f.mvc(source.code(), null);
        var oversized = " ".repeat(1024 * 1024) + PLANS;
        for (String path : List.of("/goi", "/goi/" + UUID.randomUUID() + "/chay-lai")) {
            var key = UUID.randomUUID();
            mvc.perform(post(PATH + path).header("Authorization", AUTH).header("Idempotency-Key", key)
                            .contentType(MediaType.APPLICATION_JSON).content(oversized))
                    .andExpect(status().isPayloadTooLarge())
                    .andExpect(jsonPath("$.errorCode").value("PAYLOAD_TOO_LARGE"))
                    .andExpect(header().exists("X-Authz-Revision"));
            assertThat(f.jdbc.queryForObject("SELECT COUNT(*) FROM dbo.authz_idempotency_receipt WHERE idempotency_key=?",
                    Integer.class, key)).isZero();
        }
    }

    @Test
    void invalidUtf8CannotBeSilentlySubstitutedInAnAuditReason() throws Exception {
        var mvc = f.mvc(f.source().code(), null);
        for (String path : List.of("/goi", "/goi/" + UUID.randomUUID() + "/chay-lai")) {
            String json = path.equals("/goi") ? PLANS : "{\"reason\":\"Test data\"}";
            byte[] malformed = json.getBytes(StandardCharsets.UTF_8);
            malformed[json.indexOf("Test")] = (byte) 0xff;
            mvc.perform(post(PATH + path).header("Authorization", AUTH).header("Idempotency-Key", UUID.randomUUID())
                            .contentType(MediaType.APPLICATION_JSON).content(malformed))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"));
        }
    }

    @Test
    void unsupportedMediaTypeUsesTheSamePrivateProblemResponseForBothCommands() throws Exception {
        var mvc = f.mvc(f.source().code(), null);
        for (var path : List.of("/goi", "/goi/" + UUID.randomUUID() + "/chay-lai")) {
            mvc.perform(post(PATH + path).header("Authorization", AUTH)
                            .contentType(MediaType.TEXT_PLAIN).content(PLANS))
                    .andExpect(status().isUnsupportedMediaType())
                    .andExpect(header().exists("X-Authz-Revision"))
                    .andExpect(header().string("Cache-Control", "no-store, private"))
                    .andExpect(header().string("Vary", "Authorization"))
                    .andExpect(jsonPath("$.errorCode").value("UNSUPPORTED_MEDIA_TYPE"))
                    .andExpect(jsonPath("$.authzAction").value("NONE"));
            mvc.perform(post(PATH + path).header("Authorization", AUTH)
                            .header("Content-Type", "invalid-type").content(PLANS))
                    .andExpect(status().isUnsupportedMediaType())
                    .andExpect(header().exists("X-Authz-Revision"))
                    .andExpect(jsonPath("$.errorCode").value("UNSUPPORTED_MEDIA_TYPE"));
        }
    }

    @Test
    void unitsHistoryKeepsRecoveryCodesAndMasksUnknownDiagnostics() throws Exception {
        var source = f.source("units");
        f.jdbc.update("""
                INSERT dbo.dong_bo_luot(id,he_thong_nguon_id,tai_nguyen,the_he,chu_so_huu,export_id,
                       source_epoch,che_do,den_version,as_of,trang_thai,ma_loi,thoi_diem_tao)
                SELECT NEWID(),?,N'units',seq,NEWID(),NEWID(),?,'full',1,SYSUTCDATETIME(),
                       state,code,DATEADD(second,seq,SYSUTCDATETIME())
                FROM (VALUES (1,'INTERRUPTED','INTERRUPTED'),(2,'FAILED','FULL_SYNC_REQUIRED'),
                             (3,'FAILED','DO_NOT_ECHO')) AS fault(seq,state,code)
                """, source.sourceId(), source.epoch());
        var mvc = f.mvc(source.code(), null);
        mvc.perform(get(PATH + "/luot?status=INTERRUPTED").header("Authorization", AUTH))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].errorCode").value("INTERRUPTED"));
        var failed = mvc.perform(get(PATH + "/luot?status=FAILED").header("Authorization", AUTH))
                .andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(2))
                .andExpect(jsonPath("$.items[0].errorCode").value("SYNC_PROVIDER_UNAVAILABLE"))
                .andExpect(jsonPath("$.items[1].errorCode").value("FULL_SYNC_REQUIRED")).andReturn().getResponse();
        assertThat(failed.getContentAsString()).doesNotContain("DO_NOT_ECHO");
    }

    @Test
    void shutdownBeforeDispatchReturnsUnavailableAndCommitsNoReceipt() throws Exception {
        var source = f.source();
        var worker = f.worker(source.code(), (s, r, g, c) -> { throw new AssertionError(); });
        worker.close();
        var mvc = f.mvc(source.code(), worker);
        UUID key = UUID.randomUUID();
        mvc.perform(post(PATH + "/goi").header("Authorization", AUTH)
                        .header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON).content(PLANS))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.errorCode").value("SYNC_PROVIDER_UNAVAILABLE"))
                .andExpect(jsonPath("$.authzAction").value("NONE"));
        assertThat(f.jdbc.queryForObject("SELECT COUNT(*) FROM dbo.authz_idempotency_receipt WHERE idempotency_key=?",
                Integer.class, key)).isZero();
    }

    @BeforeAll
    void start() throws Exception {
        f = new Fixture();
    }

    @AfterAll
    void stop() {
        if (f != null) {
            f.close();
        }
    }

    @Test
    void disabledWorkerKeepsReadModelsAvailableButRejectsNewWork() throws Exception {
        var source = f.source("units", "plans");
        SyncTestSupport.applyFull(new DurableSyncStore(f.ds, SyncTargetTestDatabase.DATABASE_NAME, "DEV2022"),
                source.sourceId(), "units", source.epoch(), 1);
        MockMvc mvc = f.mvc(source.code(), null);
        mvc.perform(get(PATH + "/tong-quan").header("Authorization", AUTH))
                .andExpect(status().isOk())
                .andExpect(header().exists("X-Authz-Revision"))
                .andExpect(header().string("Cache-Control", "no-store, private"))
                .andExpect(header().string("Vary", "Authorization"))
                .andExpect(jsonPath("$.source.configured").value(false))
                .andExpect(jsonPath("$.source.sourceId").value(Long.toString(source.sourceId())))
                .andExpect(jsonPath("$.readiness.totalCount").value(27))
                .andExpect(jsonPath("$.resources.length()").value(27))
                .andExpect(jsonPath("$.resources[0].resource").value("units"))
                .andExpect(jsonPath("$.resources[0].checkpoint.sourceEpoch").value(source.epoch().toString()))
                .andExpect(jsonPath("$.resources[13].resource").value("class-officers"));
        mvc.perform(get(PATH + "/luot").header("Authorization", AUTH))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].resource").value("units"))
                .andExpect(jsonPath("$.items[0].runId").isString())
                .andExpect(jsonPath("$.items[0].unitRunId").doesNotExist())
                .andExpect(jsonPath("$.items[0].status").value("SUCCESS"))
                .andExpect(jsonPath("$.page.totalElements").value(1))
                .andExpect(jsonPath("$.allowedActions").isArray()).andExpect(jsonPath("$.meta").isMap());
        mvc.perform(post(PATH + "/goi").header("Authorization", AUTH)
                        .header("Idempotency-Key", UUID.randomUUID()).contentType(MediaType.APPLICATION_JSON).content(PLANS))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.errorCode").value("SYNC_SOURCE_NOT_OPEN"));
    }

    @Test
    void committedResponseSurvivesAWorkerRestartAndRejectsChangedPayload() throws Exception {
        var source = f.source();
        String key = UUID.randomUUID().toString();
        String first;
        try (var worker = f.worker(source.code(), (s, r, g, c) ->
                new SyncGroupOrchestrator.ResourceExecutionResult(null, 6))) {
            var mvc = f.mvc(source.code(), worker);
            var response = mvc.perform(post(PATH + "/goi").header("Authorization", AUTH)
                            .header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON).content(PLANS))
                    .andExpect(status().isAccepted()).andExpect(jsonPath("$.status").value("RUNNING"))
                    .andExpect(header().string("Idempotency-Replayed", "false")).andReturn().getResponse();
            first = response.getContentAsString();
            String id = f.mapper.readTree(first).get("groupId").asText();
            assertThat(response.getHeader("Location")).isEqualTo(PATH + "/goi/" + id);
            SyncTestSupport.awaitTerminalGroup(worker, UUID.fromString(id), Duration.ofSeconds(10));
            mvc.perform(get(PATH + "/goi/" + id).header("Authorization", AUTH))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("SUCCESS"))
                    .andExpect(jsonPath("$.triggeredByUserId").value(Long.toString(f.user)))
                    .andExpect(jsonPath("$.triggeredByName").value("SYNC-05 Operator"))
                    .andExpect(jsonPath("$.items[0].processedRows").value(6));
        }
        try (var restarted = f.worker(source.code(), (s, r, g, c) -> {
            throw new AssertionError("A replay must not start another export");
        })) {
            var mvc = f.mvc(source.code(), restarted);
            var replay = mvc.perform(post(PATH + "/goi").header("Authorization", AUTH)
                            .header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON).content(PLANS))
                    .andExpect(status().isAccepted()).andExpect(header().string("Idempotency-Replayed", "true"))
                    .andReturn().getResponse();
            assertThat(replay.getContentAsString()).isEqualTo(first);
            mvc.perform(post(PATH + "/goi").header("Authorization", AUTH)
                            .header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON)
                            .content(PLANS.replace("plans", "units")))
                    .andExpect(status().isConflict()).andExpect(jsonPath("$.errorCode").value("IDEMPOTENCY_KEY_REUSED"));
            assertThat(f.jdbc.queryForObject("SELECT COUNT(*) FROM dbo.dong_bo_goi WHERE he_thong_nguon_id=?",
                    Integer.class, source.sourceId())).isOne();
        }
    }

    @Test
    void historyFiltersBeforePagingAndNeverReturnsRawFailureText() throws Exception {
        var source = f.source("units", "plans");
        SyncTestSupport.applyFull(new DurableSyncStore(f.ds, SyncTargetTestDatabase.DATABASE_NAME, "DEV2022"),
                source.sourceId(), "units", source.epoch(), 1);
        UUID run = UUID.randomUUID();
        f.jdbc.update("""
                INSERT dbo.dong_bo_luot(id,he_thong_nguon_id,tai_nguyen,the_he,chu_so_huu,export_id,
                   source_epoch,che_do,den_version,as_of,trang_thai,so_ban_ghi,ma_loi,chi_tiet_loi,thoi_diem_tao)
                VALUES(?,?,N'plans',1,NEWID(),NEWID(),?,'full',4,SYSUTCDATETIME(),'FAILED',5,
                   'SOURCE_UNAVAILABLE','DO_NOT_ECHO SQL diagnostics',DATEADD(day,1,SYSUTCDATETIME()))
                """, run, source.sourceId(), source.epoch());
        var mvc = f.mvc(source.code(), null);
        var response = mvc.perform(get(PATH + "/luot?size=1").header("Authorization", AUTH))
                .andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(2))
                .andExpect(jsonPath("$.page.totalPages").value(2)).andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].runId").value(run.toString()))
                .andExpect(jsonPath("$.items[0].errorCode").value("SOURCE_UNAVAILABLE"))
                .andReturn().getResponse();
        assertThat(response.getContentAsString()).doesNotContain("DO_NOT_ECHO");
        mvc.perform(get(PATH + "/luot?resource=units&status=SUCCESS").header("Authorization", AUTH))
                .andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(1));
        mvc.perform(get(PATH + "/luot?size=2&page=9").header("Authorization", AUTH))
                .andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(2))
                .andExpect(jsonPath("$.items").isEmpty());
        mvc.perform(get(PATH + "/luot?groupId=" + UUID.randomUUID()).header("Authorization", AUTH))
                .andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(0));
    }

    @Test
    void rightsAreCheckedForDirectUrlsEvenBeforeTheWorkerIsAvailable() throws Exception {
        var source = f.source();
        var mvc = f.mvc(source.code(), null);
        mvc.perform(get(PATH + "/tong-quan")).andExpect(status().isUnauthorized());
        String id = UUID.randomUUID().toString();
        var tx = new TransactionTemplate(f.tx);
        tx.executeWithoutResult(transaction -> {
            transaction.setRollbackOnly();
            f.jdbc.update("DELETE dbo.phan_quyen_nguoi_dung WHERE id=?", f.grant);
            try {
                mvc.perform(context -> {
                    var denied = new MockHttpServletRequest(context, "POST", PATH + "/goi") {
                        @Override public ServletInputStream getInputStream() {
                            throw new AssertionError("Must check ctsv.sync.manage before reading the body");
                        }
                    };
                    denied.addHeader("Authorization", AUTH);
                    denied.addHeader("Idempotency-Key", UUID.randomUUID().toString());
                    denied.setContentType(MediaType.APPLICATION_JSON_VALUE);
                    denied.setContent(PLANS.getBytes(StandardCharsets.UTF_8));
                    return denied;
                }).andExpect(status().isForbidden());
                mvc.perform(post(PATH + "/goi").header("Authorization", AUTH)
                                .header("Content-Type", "invalid-type").content(PLANS))
                        .andExpect(header().exists("X-Authz-Revision"))
                        .andExpect(status().isForbidden()).andExpect(jsonPath("$.errorCode").value("PERMISSION_DENIED"));
                for (var request : List.of(get(PATH + "/tong-quan"), get(PATH + "/luot"),
                        get(PATH + "/goi/" + id), post(PATH + "/goi"), post(PATH + "/goi/" + id + "/chay-lai"))) {
                    mvc.perform(request.header("Authorization", AUTH).contentType(MediaType.APPLICATION_JSON))
                            .andExpect(status().isForbidden())
                            .andExpect(jsonPath("$.errorCode").value("PERMISSION_DENIED"));
                }
            } catch (Exception failure) {
                throw new AssertionError(failure);
            }
        });
        tx.executeWithoutResult(transaction -> {
            transaction.setRollbackOnly();
            f.jdbc.update("UPDATE dbo.quyen SET dang_hoat_dong=0 WHERE ma=N'ctsv.sync.manage'");
            f.jdbc.update("UPDATE dbo.authz_catalog_meta SET catalog_version=catalog_version+1 WHERE id=1");
            var killed = f.mvc(source.code(), null);
            try {
                killed.perform(get(PATH + "/tong-quan").header("Authorization", AUTH))
                        .andExpect(status().isForbidden())
                        .andExpect(jsonPath("$.errorCode").value("FEATURE_DISABLED_BY_KILLSWITCH"))
                        .andExpect(jsonPath("$.authzAction").value("RELOAD_CAPABILITIES"));
            } catch (Exception failure) {
                throw new AssertionError(failure);
            }
        });
    }

    @Test
    void apiReportsStrictErrorsAndNeverReadsAnotherSourceGroup() throws Exception {
        var source = f.source();
        var mvc = f.mvc(source.code(), null);
        for (String suffix : List.of("/goi/1-1-1-1-1", "/luot?page=0&page=1", "/luot?size=101",
                "/luot?status=PARTIAL", "/luot?resource=student-progress")) {
            mvc.perform(get(PATH + suffix).header("Authorization", AUTH))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"))
                    .andExpect(jsonPath("$.errors[0].field").exists()).andExpect(jsonPath("$.traceId").exists());
        }
        mvc.perform(post(PATH + "/goi").header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON).content(PLANS))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("Idempotency-Key"));
        mvc.perform(post(PATH + "/goi").header("Authorization", AUTH).header("Idempotency-Key", UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON).content(PLANS.replace("scope", "scopeExtra")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"));
        var missing = f.mvc("unknown-" + UUID.randomUUID(), null);
        missing.perform(get(PATH + "/tong-quan").header("Authorization", AUTH))
                .andExpect(status().isOk()).andExpect(jsonPath("$.source.active").value(false))
                .andExpect(jsonPath("$.resources[0].status").value("SOURCE_UNOPENED"));
        String otherCode = f.source().code();
        try (var other = f.worker(otherCode, (s, r, g, c) ->
                new SyncGroupOrchestrator.ResourceExecutionResult(null, 0))) {
            var foreign = f.mvc(otherCode, other);
            var response = foreign.perform(post(PATH + "/goi").header("Authorization", AUTH)
                            .header("Idempotency-Key", UUID.randomUUID()).contentType(MediaType.APPLICATION_JSON).content(PLANS))
                    .andExpect(status().isAccepted()).andReturn().getResponse();
            mvc.perform(get(response.getHeader("Location")).header("Authorization", AUTH))
                    .andExpect(status().isNotFound()).andExpect(jsonPath("$.errorCode").value("RESOURCE_NOT_FOUND"))
                    .andExpect(jsonPath("$.authzAction").value("NONE"))
                    .andExpect(header().exists("X-Authz-Revision"));
        }
    }

    // ---- Dispatch, retry, idempotency receipts, revocation races, and retired-history compatibility ----

    @Nested
    class DispatchRetryAndIdempotencyTests {

        @Test
        void retiredResourceRemainsInHistoryButCannotBeDispatchedOrRetried() throws Exception {
            var source = f.source("internal-majors");
            UUID groupId = UUID.randomUUID();
            f.jdbc.update("""
                    INSERT dbo.dong_bo_goi(id,he_thong_nguon_id,pham_vi,tai_nguyen_yeu_cau_json,trang_thai,
                        chu_so_huu,tong_so_muc,so_muc_that_bai,thoi_diem_ket_thuc)
                    VALUES(?,?,N'CUSTOM',N'["internal-majors"]',N'FAILED',NEWID(),1,1,SYSUTCDATETIME())
                    """, groupId, source.sourceId());
            f.jdbc.update("""
                    INSERT dbo.dong_bo_goi_muc(goi_id,tai_nguyen,thu_tu,trang_thai,thoi_diem_ket_thuc)
                    VALUES(?,N'internal-majors',1,N'FAILED',SYSUTCDATETIME())
                    """, groupId);
            f.jdbc.update("""
                    INSERT dbo.dong_bo_luot(id,goi_id,he_thong_nguon_id,tai_nguyen,the_he,chu_so_huu,export_id,
                        source_epoch,che_do,den_version,as_of,trang_thai)
                    VALUES(NEWID(),?,?,N'internal-majors',1,NEWID(),NEWID(),?,'full',4,SYSUTCDATETIME(),'FAILED')
                    """, groupId, source.sourceId(), source.epoch());
            try (var worker = f.worker(source.code(), (s, r, g, c) -> {
                throw new AssertionError("Retired resource dispatched");
            })) {
                var mvc = f.mvc(source.code(), worker);
                mvc.perform(submit("", UUID.randomUUID(), PLANS.replace("plans", "internal-majors")))
                        .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"));
                mvc.perform(get(PATH + "/luot?resource=internal-majors").header("Authorization", AUTH))
                        .andExpect(status().isBadRequest());
                mvc.perform(get(PATH + "/luot?groupId=" + groupId).header("Authorization", AUTH))
                        .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].resource").value("internal-majors"));
                mvc.perform(get(PATH + "/goi/" + groupId).header("Authorization", AUTH))
                        .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].resource").value("internal-majors"))
                        .andExpect(jsonPath("$.items[0].dagOrder").value(8))
                        .andExpect(jsonPath("$.retryable").value(false));
                mvc.perform(submit("/" + groupId + "/chay-lai", UUID.randomUUID(), RETRY))
                        .andExpect(status().isConflict()).andExpect(jsonPath("$.errorCode").value("SYNC_GROUP_NOT_RETRYABLE"));
            }
        }

        @Test
        void mixedHistoryKeepsTheOriginalParentDiagnosticButOnlyRetriesCurrentItems() throws Exception {
            var source = f.source("units", "plans", "national-majors");
            UUID groupId = UUID.randomUUID();
            f.jdbc.update("""
                    INSERT dbo.dong_bo_goi(id,he_thong_nguon_id,pham_vi,tai_nguyen_yeu_cau_json,trang_thai,
                        chu_so_huu,tong_so_muc,so_muc_that_bai,so_muc_bo_qua,thoi_diem_ket_thuc)
                    VALUES(?,?,N'CUSTOM',N'["internal-majors","programs"]',N'FAILED',NEWID(),2,1,1,SYSUTCDATETIME())
                    """, groupId, source.sourceId());
            f.jdbc.update("""
                    INSERT dbo.dong_bo_goi_muc(goi_id,tai_nguyen,thu_tu,trang_thai,thoi_diem_ket_thuc,ma_loi,chi_tiet_loi)
                    VALUES(?,N'internal-majors',1,N'FAILED',SYSUTCDATETIME(),NULL,NULL),
                          (?,N'programs',2,N'SKIPPED',SYSUTCDATETIME(),N'PARENT_FAILED',N'DO_NOT_ECHO ''internal-majors''')
                    """, groupId, groupId);
            try (var worker = f.worker(source.code(), (s, r, g, c) ->
                    new SyncGroupOrchestrator.ResourceExecutionResult(null, 1))) {
                var mvc = f.mvc(source.code(), worker);
                var old = mvc.perform(get(PATH + "/goi/" + groupId).header("Authorization", AUTH))
                        .andExpect(status().isOk()).andExpect(jsonPath("$.items[1].dagOrder").value(11))
                        .andExpect(jsonPath("$.items[1].errorDetail", containsString("internal-majors")))
                        .andExpect(jsonPath("$.retryable").value(true)).andReturn().getResponse();
                assertThat(old.getContentAsString()).doesNotContain("DO_NOT_ECHO");
                var retry = mvc.perform(submit("/" + groupId + "/chay-lai", UUID.randomUUID(), RETRY))
                        .andExpect(status().isAccepted()).andExpect(jsonPath("$.items.length()").value(1))
                        .andExpect(jsonPath("$.items[0].resource").value("programs")).andReturn().getResponse();
                awaitTerminalGroup(worker, groupId(retry), Duration.ofSeconds(10));
            }
        }

        @Test
        void replayKeepsTheAcceptedReceiptWhenWorkerOrSourceGoesOffline() throws Exception {
            var source = f.source();
            UUID key = UUID.randomUUID();
            try (var worker = f.worker(source.code(), (s, r, g, c) ->
                    new SyncGroupOrchestrator.ResourceExecutionResult(null, 0))) {
                var mvc = f.mvc(source.code(), worker);
                var first = mvc.perform(submit("", key, PLANS)).andExpect(status().isAccepted()).andReturn().getResponse();
                awaitTerminalGroup(worker, groupId(first), Duration.ofSeconds(10));
                var disabled = f.mvc(source.code(), null);
                assertReplay(disabled, "", key, PLANS, first);
                conflict(disabled, "", key, ALL, "IDEMPOTENCY_KEY_REUSED");
                conflict(disabled, "", UUID.randomUUID(), PLANS, "SYNC_SOURCE_NOT_OPEN");

                f.jdbc.update("UPDATE dbo.he_thong_ngoai SET dang_hoat_dong=0 WHERE id=?", source.sourceId());
                assertReplay(mvc, "", key, PLANS, first);
                conflict(mvc, "", key, ALL, "IDEMPOTENCY_KEY_REUSED");
                conflict(mvc, "", UUID.randomUUID(), PLANS, "SYNC_SOURCE_NOT_OPEN");
                assertThat(f.jdbc.queryForObject("SELECT COUNT(*) FROM dbo.dong_bo_goi WHERE he_thong_nguon_id=?",
                        Integer.class, source.sourceId())).isOne();
                assertThat(f.jdbc.queryForObject("""
                        SELECT COUNT(*) FROM dbo.nhat_ky_thao_tac
                        WHERE he_thong_ngoai_id=? AND hanh_dong='SYNC_GROUP_DISPATCH'
                        """, Integer.class, source.sourceId())).isOne();
            }
        }

        @Test
        void rejectedHandoffAfterCommitKeepsReceiptAndCanBePolledAsInterrupted() throws Exception {
            var source = f.source();
            var executor = Executors.newSingleThreadExecutor();
            executor.shutdown();
            try (var worker = new SyncGroupOrchestrator(f.ds, f.tx, SyncDedicatedDataSource.wrapExternal(f.ds),
                    f.properties(source.code(), true), new SyncReconciler(), new SyncReadinessInspector(),
                    (s, r, g, c) -> { throw new AssertionError(); }, executor)) {
                var mvc = f.mvc(source.code(), worker);
                UUID key = UUID.randomUUID();
                var accepted = mvc.perform(submit("", key, ALL)).andExpect(status().isAccepted())
                        .andExpect(jsonPath("$.items.length()").value(27)).andReturn().getResponse();
                mvc.perform(get(accepted.getHeader("Location")).header("Authorization", AUTH))
                        .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("INTERRUPTED"))
                        .andExpect(jsonPath("$.summary.skipped").value(27))
                        .andExpect(jsonPath("$.summary.interrupted").value(0))
                        .andExpect(jsonPath("$.items[0].errorCode").value("INTERRUPTED"))
                        .andExpect(jsonPath("$.retryable").value(true));
                assertThat(f.jdbc.queryForObject("""
                        SELECT COUNT(*) FROM dbo.nhat_ky_thao_tac d JOIN dbo.nhat_ky_thao_tac e
                          ON e.ma_lien_ket_yeu_cau=d.ma_lien_ket_yeu_cau AND e.nguoi_dung_id=d.nguoi_dung_id
                         AND e.doi_tuong_id=d.doi_tuong_id
                        WHERE d.hanh_dong='SYNC_GROUP_DISPATCH' AND e.hanh_dong='SYNC_GROUP_FINISHED'
                          AND d.nguoi_dung_id=? AND d.doi_tuong_id=?
                        """, Integer.class, f.user, groupId(accepted).toString())).isOne();
                mvc.perform(submit("", key, ALL)).andExpect(status().isAccepted())
                        .andExpect(header().string("Idempotency-Replayed", "true"))
                        .andExpect(header().string("Location", accepted.getHeader("Location")));
            }
        }

        @Test
        void retriesOnlyUnfinishedBranchesAndAuditsBothGroupsWithoutRawDiagnostics() throws Exception {
            var source = f.source("units", "plans");
            var first = new AtomicBoolean(true);
            try (var worker = f.worker(source.code(), (s, r, g, c) -> {
                if ("national-majors".equals(r) && first.getAndSet(false)) {
                    throw new IllegalStateException("DO_NOT_ECHO SQL diagnostics");
                }
                return new SyncGroupOrchestrator.ResourceExecutionResult(null, 1);
            })) {
                var mvc = f.mvc(source.code(), worker);
                String body = """
                        {"scope":"CUSTOM","resources":["programs","national-majors","plans"],"reason":"Branch test"}
                        """;
                var initial = mvc.perform(submit("", UUID.randomUUID(), body)).andExpect(status().isAccepted())
                        .andExpect(jsonPath("$.items[0].resource").value("plans")).andReturn().getResponse();
                UUID parent = groupId(initial);
                awaitTerminalGroup(worker, parent, Duration.ofSeconds(10));
                String poll = initial.getHeader("Location");
                var detail = mvc.perform(get(poll).header("Authorization", AUTH))
                        .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PARTIAL"))
                        .andExpect(jsonPath("$.summary.failed").value(1)).andExpect(jsonPath("$.summary.skipped").value(1))
                        .andExpect(jsonPath("$.items[2].errorCode").value("PARENT_FAILED"))
                        .andExpect(jsonPath("$.items[2].errorDetail", containsString("national-majors")))
                        .andReturn().getResponse();
                assertThat(detail.getContentAsString()).doesNotContain("DO_NOT_ECHO");
                String path = "/" + parent + "/chay-lai";
                UUID key = UUID.randomUUID();
                var retry = mvc.perform(submit(path, key, RETRY)).andExpect(status().isAccepted())
                        .andExpect(jsonPath("$.items.length()").value(2))
                        .andExpect(jsonPath("$.items[0].resource").value("national-majors"))
                        .andExpect(jsonPath("$.items[1].resource").value("programs"))
                        .andReturn().getResponse();
                UUID child = groupId(retry);
                assertThat(child).isNotEqualTo(parent);
                awaitTerminalGroup(worker, child, Duration.ofSeconds(10));
                mvc.perform(get(retry.getHeader("Location")).header("Authorization", AUTH))
                        .andExpect(jsonPath("$.parentGroupId").value(parent.toString()))
                        .andExpect(jsonPath("$.status").value("SUCCESS")).andExpect(jsonPath("$.retryable").value(false));
                mvc.perform(get(poll).header("Authorization", AUTH)).andExpect(jsonPath("$.status").value("PARTIAL"));
                mvc.perform(submit(path, key, RETRY)).andExpect(status().isAccepted())
                        .andExpect(header().string("Idempotency-Replayed", "true"))
                        .andExpect(header().string("Location", retry.getHeader("Location")));
                String childPath = "/" + child + "/chay-lai";
                var disabled = f.mvc(source.code(), null);
                assertReplay(disabled, path, key, RETRY, retry);
                conflict(disabled, childPath, key, RETRY, "IDEMPOTENCY_KEY_REUSED");
                conflict(mvc, childPath, key, RETRY, "IDEMPOTENCY_KEY_REUSED");
                conflict(mvc, childPath, UUID.randomUUID(), RETRY, "SYNC_GROUP_NOT_RETRYABLE");
                mvc.perform(submit("/" + UUID.randomUUID() + "/chay-lai", UUID.randomUUID(), RETRY))
                        .andExpect(status().isNotFound()).andExpect(jsonPath("$.errorCode").value("RESOURCE_NOT_FOUND"));
                assertThat(f.jdbc.queryForList("""
                        SELECT hanh_dong FROM dbo.nhat_ky_thao_tac
                        WHERE he_thong_ngoai_id=? AND nguoi_dung_id=? ORDER BY id
                        """, String.class, source.sourceId(), f.user)).containsExactly(
                        "SYNC_GROUP_DISPATCH", "SYNC_GROUP_FINISHED", "SYNC_GROUP_RETRY", "SYNC_GROUP_FINISHED");
            }
        }

        @Test
        void simultaneousSubmissionsShareOneGroupAndLiveWorkerPreventsOverlapOrRetry() throws Exception {
            var source = f.source();
            var release = new CountDownLatch(1);
            var started = new CountDownLatch(1);
            var gate = new CountDownLatch(1);
            try (var clients = Executors.newFixedThreadPool(2);
                 var worker = f.worker(source.code(), (s, r, g, c) -> {
                     started.countDown();
                     try {
                         if (!release.await(15, TimeUnit.SECONDS)) {
                             throw new IllegalStateException("Timeout");
                         }
                     } catch (InterruptedException ex) {
                         Thread.currentThread().interrupt();
                         throw new IllegalStateException(ex);
                     }
                     return new SyncGroupOrchestrator.ResourceExecutionResult(null, 1);
                 })) {
                var mvc = f.mvc(source.code(), worker);
                UUID key = UUID.randomUUID();
                Callable<MockHttpServletResponse> send = () -> {
                    gate.await(5, TimeUnit.SECONDS);
                    return mvc.perform(submit("", key, PLANS)).andExpect(status().isAccepted()).andReturn().getResponse();
                };
                var a = clients.submit(send);
                var b = clients.submit(send);
                gate.countDown();
                var first = a.get(10, TimeUnit.SECONDS);
                var second = b.get(10, TimeUnit.SECONDS);
                UUID id = groupId(first);
                try {
                    assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
                    assertThat(first.getContentAsString()).isEqualTo(second.getContentAsString());
                    assertThat(List.of(first.getHeader("Idempotency-Replayed"),
                            second.getHeader("Idempotency-Replayed"))).containsExactlyInAnyOrder("true", "false");
                    mvc.perform(get(PATH + "/tong-quan").header("Authorization", AUTH))
                            .andExpect(status().isOk()).andExpect(jsonPath("$.activeGroups.length()").value(1))
                            .andExpect(jsonPath("$.latestGroup.groupId").value(id.toString()))
                            .andExpect(jsonPath("$.resources[4].status").value("RUNNING"))
                            .andExpect(jsonPath("$.resources[4].activeGroupId").value(id.toString()))
                            .andExpect(jsonPath("$.resources[4].readIneligibleReason").value("SYNC_IN_PROGRESS"));
                    conflict(mvc, "", UUID.randomUUID(), PLANS, "SYNC_SCOPE_OVERLAP");
                    conflict(mvc, "/" + id + "/chay-lai", UUID.randomUUID(), RETRY, "SYNC_GROUP_NOT_RETRYABLE");
                    f.jdbc.update("UPDATE dbo.he_thong_ngoai SET dang_hoat_dong=0 WHERE id=?", source.sourceId());
                    mvc.perform(get(PATH + "/tong-quan").header("Authorization", AUTH))
                            .andExpect(status().isOk()).andExpect(jsonPath("$.source.active").value(false))
                            .andExpect(jsonPath("$.activeGroups[0].groupId").value(id.toString()))
                            .andExpect(jsonPath("$.resources[4].status").value("RUNNING"))
                            .andExpect(jsonPath("$.resources[4].sourceOpened").value(false))
                            .andExpect(jsonPath("$.resources[4].readEligible").value(false))
                            .andExpect(jsonPath("$.resources[4].readIneligibleReason").value("SYNC_BASELINE_REQUIRED"))
                            .andExpect(jsonPath("$.resources[0].status").value("SOURCE_UNOPENED"))
                            .andExpect(jsonPath("$.readiness.runningCount").value(1));
                } finally {
                    release.countDown();
                }
                awaitTerminalGroup(worker, id, Duration.ofSeconds(10));
                assertThat(f.jdbc.queryForObject("SELECT COUNT(*) FROM dbo.dong_bo_goi WHERE he_thong_nguon_id=?",
                        Integer.class, source.sourceId())).isOne();
            }
        }

        @Test
        void unexpectedDedicatedTargetFailsClosedWithoutExposingGuardDiagnostics() throws Exception {
            var source = f.source();
            var config = f.properties(source.code(), true);
            var mismatch = new SyncOrchestratorProperties(true, source.code(), config.baseUrl(), config.serviceKey(),
                    SyncTargetTestDatabase.DATABASE_NAME, "MISMATCH", null, 300, 2, 120000);
            var key = UUID.randomUUID();
            try (var worker = new SyncGroupOrchestrator(f.ds, f.tx, SyncDedicatedDataSource.wrapExternal(f.ds),
                         mismatch, new SyncReconciler(), new SyncReadinessInspector(),
                         (s, r, g, c) -> { throw new AssertionError("Guard must stop dispatch"); })) {
                var response = f.mvc(source.code(), worker).perform(submit("", key, PLANS))
                        .andExpect(status().isInternalServerError())
                        .andExpect(header().exists("X-Authz-Revision"))
                        .andExpect(header().string("Cache-Control", "no-store, private"))
                        .andExpect(header().string("Vary", "Authorization"))
                        .andExpect(jsonPath("$.errorCode").value("INTERNAL_ERROR"))
                        .andExpect(jsonPath("$.traceId").isNotEmpty())
                        .andExpect(jsonPath("$.authzAction").value("NONE")).andReturn().getResponse();
                assertThat(response.getContentAsString()).doesNotContain("Unexpected sync database", "MISMATCH", "DEV2022");
                assertThat(f.jdbc.queryForObject("SELECT COUNT(*) FROM dbo.dong_bo_goi WHERE he_thong_nguon_id=?",
                        Integer.class, source.sourceId())).isZero();
                assertThat(f.jdbc.queryForObject("SELECT COUNT(*) FROM dbo.nhat_ky_thao_tac WHERE he_thong_ngoai_id=?",
                        Integer.class, source.sourceId())).isZero();
                assertThat(f.jdbc.queryForObject("SELECT COUNT(*) FROM dbo.authz_idempotency_receipt WHERE idempotency_key=?",
                        Integer.class, key)).isZero();
            }
        }

        @Test
        void gateTimeoutAndMissingParentsDoNotConsumeAReceiptOrDispatchWork() throws Exception {
            var source = f.source();
            try (var worker = f.worker(source.code(), (s, r, g, c) ->
                    new SyncGroupOrchestrator.ResourceExecutionResult(null, 0))) {
                var mvc = f.mvc(source.code(), worker);
                UUID key = UUID.randomUUID();
                conflict(mvc, "", key, PLANS.replace("plans", "students"), "SYNC_PARENT_NOT_READY");
                try (var reader = f.ds.getConnection()) {
                    reader.setAutoCommit(false);
                    assertThat(SyncLockProtocol.tryAcquireReadGateShared(reader, source.sourceId())).isTrue();
                    conflict(mvc, "", key, PLANS, "SYNC_READER_BUSY");
                    reader.rollback();
                }
                assertThat(f.jdbc.queryForObject("SELECT COUNT(*) FROM dbo.nhat_ky_thao_tac WHERE he_thong_ngoai_id=?",
                        Integer.class, source.sourceId())).isZero();
                assertThat(f.jdbc.queryForObject("SELECT COUNT(*) FROM dbo.authz_idempotency_receipt WHERE idempotency_key=?",
                        Integer.class, key)).isZero();
                var accepted = mvc.perform(submit("", key, PLANS)).andExpect(status().isAccepted())
                        .andExpect(header().string("Idempotency-Replayed", "false")).andReturn().getResponse();
                awaitTerminalGroup(worker, groupId(accepted), Duration.ofSeconds(10));
            }
        }

        @Test
        void permissionRevokedWhileWaitingForReadersRollsBackGroupAuditAndReceipt() throws Exception {
            var source = f.source();
            try {
                assertRejectedAfterGate(source, () -> f.jdbc.update("""
                        INSERT dbo.phan_quyen_nguoi_dung_tu_choi(grant_id,quyen_id,nguoi_tao_id)
                        SELECT ?,id,? FROM dbo.quyen WHERE ma=N'ctsv.sync.manage'
                        """, f.grant, f.user), 403, "PERMISSION_REVOKED_OR_CHANGED");
            } finally {
                f.jdbc.update("DELETE dbo.phan_quyen_nguoi_dung_tu_choi WHERE grant_id=?", f.grant);
            }
        }

        @Test
        void sourceClosedWhileWaitingForReadersRejectsNewDispatchWithoutReceipt() throws Exception {
            var source = f.source();
            assertRejectedAfterGate(source, () -> f.jdbc.update(
                    "UPDATE dbo.he_thong_ngoai SET dang_hoat_dong=0 WHERE id=?", source.sourceId()),
                    409, "SYNC_SOURCE_NOT_OPEN");
        }

        private void assertRejectedAfterGate(SyncReadFixture source, Runnable revoke, int expectedStatus, String errorCode)
                throws Exception {
            var key = UUID.randomUUID();
            try (var worker = new SyncGroupOrchestrator(f.ds, f.tx, SyncDedicatedDataSource.wrapExternal(f.ds),
                         f.properties(source.code(), true, 10000), new SyncReconciler(), new SyncReadinessInspector(),
                         (s, r, g, c) -> { throw new AssertionError("Revoked dispatch must not start a worker"); });
                 var client = Executors.newSingleThreadExecutor();
                 var reader = f.ds.getConnection()) {
                var mvc = f.mvc(source.code(), worker);
                reader.setAutoCommit(false);
                assertThat(SyncLockProtocol.tryAcquireReadGateShared(reader, source.sourceId())).isTrue();
                var pending = client.submit(() -> mvc.perform(submit("", key, PLANS))
                        .andExpect(status().is(expectedStatus))
                        .andExpect(jsonPath("$.errorCode").value(errorCode)));
                try {
                    await().pollInSameThread().atMost(Duration.ofSeconds(5)).until(() ->
                            SyncLockProtocol.isSessionLockAlive(reader, SyncLockProtocol.dispatchLock(source.sourceId())));
                    revoke.run();
                } finally {
                    reader.rollback();
                }
                pending.get(10, TimeUnit.SECONDS);
                assertThat(f.jdbc.queryForObject("SELECT COUNT(*) FROM dbo.dong_bo_goi WHERE he_thong_nguon_id=?",
                        Integer.class, source.sourceId())).isZero();
                assertThat(f.jdbc.queryForObject("SELECT COUNT(*) FROM dbo.nhat_ky_thao_tac WHERE he_thong_ngoai_id=?",
                        Integer.class, source.sourceId())).isZero();
                assertThat(f.jdbc.queryForObject("SELECT COUNT(*) FROM dbo.authz_idempotency_receipt WHERE idempotency_key=?",
                        Integer.class, key)).isZero();
            }
        }

        @Test
        void explicitDenyBlocksReceiptReplayAndRevokedSessionCannotPoll() throws Exception {
            var source = f.source();
            try (var worker = f.worker(source.code(), (s, r, g, c) ->
                    new SyncGroupOrchestrator.ResourceExecutionResult(null, 0))) {
                var mvc = f.mvc(source.code(), worker);
                UUID key = UUID.randomUUID();
                var initial = mvc.perform(submit("", key, PLANS)).andExpect(status().isAccepted()).andReturn().getResponse();
                awaitTerminalGroup(worker, groupId(initial), Duration.ofSeconds(10));
                var tx = new TransactionTemplate(f.tx);
                tx.executeWithoutResult(status -> {
                    status.setRollbackOnly();
                    f.jdbc.update("""
                            INSERT dbo.phan_quyen_nguoi_dung_tu_choi(grant_id,quyen_id,nguoi_tao_id)
                            SELECT ?,id,? FROM dbo.quyen WHERE ma=N'ctsv.sync.manage'
                            """, f.grant, f.user);
                    try {
                        mvc.perform(submit("", key, PLANS)).andExpect(status().isForbidden())
                                .andExpect(jsonPath("$.errorCode").value("PERMISSION_REVOKED_OR_CHANGED"));
                        mvc.perform(get(PATH + "/luot?size=101").header("Authorization", AUTH))
                                .andExpect(status().isForbidden());
                        f.jdbc.update("UPDATE dbo.TaiKhoan SET PhienBanToken=PhienBanToken+1 WHERE ID=?", f.account);
                        mvc.perform(get(initial.getHeader("Location")).header("Authorization", AUTH))
                                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.errorCode").value("TOKEN_REVOKED"));
                    } catch (Exception ex) {
                        throw new AssertionError(ex);
                    }
                });
            }
        }

        @Test
        void auditFailureUnderResourceFenceCannotBeOverwrittenByGroupCleanup() throws Exception {
            var source = f.source("units");
            var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            var calls = new AtomicInteger();
            server.createContext("/api/dao-tao/don-vi", exchange -> {
                calls.incrementAndGet();
                SyncTestSupport.sendProblem(exchange, 409, "FULL_SYNC_REQUIRED");
            });
            server.start();
            var store = new DurableSyncStore(f.ds, SyncTargetTestDatabase.DATABASE_NAME, "DEV2022") {
                @Override protected void fault(String point, Connection c) {
                    if (point.equals("failure.beforeAudit")) throw new IllegalStateException("injected");
                }
            };
            try (var http = SyncTestSupport.fastCtClient(
                         URI.create("http://127.0.0.1:" + server.getAddress().getPort()), "units", 1);
                 var worker = f.worker(source.code(), (id, resource, group, started) -> {
                     var out = new CtSyncService(store, http, new JdbcFoundationTarget(resource), id, 1, 10000)
                             .syncInGroup(group, started);
                     return new SyncGroupOrchestrator.ResourceExecutionResult(out.run(), out.processed());
                 })) {
                var accepted = f.mvc(source.code(), worker).perform(submit("", UUID.randomUUID(), PLANS.replace("plans", "units")))
                        .andExpect(status().isAccepted()).andReturn().getResponse();
                var group = groupId(accepted);
                assertThat(awaitTerminalGroup(worker, group, Duration.ofSeconds(15)).status()).isEqualTo("FAILED");
                assertThat(calls.get()).isOne();
                assertThat(f.jdbc.queryForObject("""
                        SELECT COUNT(*) FROM dbo.dong_bo_trang_thai WHERE he_thong_nguon_id=?
                          AND tai_nguyen='units' AND ct_version=0 AND ma_loi_cuoi IS NULL
                        """, Integer.class, source.sourceId())).isOne();
                assertThat(f.jdbc.queryForObject("""
                        SELECT COUNT(*) FROM dbo.nhat_ky_thao_tac WHERE ma_lien_ket_yeu_cau=?
                          AND hanh_dong='SYNC_EXPORT_ATTEMPT_FAILED'
                        """, Integer.class, group.toString())).isZero();
            } finally {
                server.stop(0);
            }
        }

        @Test
        void unitsAutoRecoveryKeepsEveryAttemptInGroupHistory() throws Exception {
            var source = f.source("units");
            var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            var attempt = new AtomicInteger();
            server.createContext("/api/dao-tao/don-vi", exchange -> {
                switch (attempt.incrementAndGet()) {
                    case 1 -> SyncTestSupport.sendProblem(exchange, 409, "FULL_SYNC_REQUIRED");
                    case 2 -> SyncTestSupport.sendJson(exchange, 200,
                            SyncTestSupport.ctPage(source.epoch(), 2, "retry",
                                    SyncTestSupport.unitItem("101", "U-" + source.sourceId(), "Unit")));
                    case 3 -> SyncTestSupport.sendProblem(exchange, 409, "EXPORT_EXPIRED");
                    default -> SyncTestSupport.sendJson(exchange, 200,
                            SyncTestSupport.ctPage(source.epoch(), 2, null));
                }
            });
            server.start();
            try (var worker = new SyncGroupOrchestrator(f.ds, f.tx, SyncDedicatedDataSource.wrapExternal(f.ds),
                    SyncTestSupport.testProperties(server, source.code(), 300),
                    new SyncReconciler(), new SyncReadinessInspector())) {
                var mvc = f.mvc(source.code(), worker);
                var accepted = mvc.perform(submit("", UUID.randomUUID(), PLANS.replace("plans", "units")))
                        .andExpect(status().isAccepted()).andReturn().getResponse();
                UUID id = groupId(accepted);
                awaitTerminalGroup(worker, id, Duration.ofSeconds(15));
                mvc.perform(get(accepted.getHeader("Location")).header("Authorization", AUTH))
                        .andExpect(jsonPath("$.status").value("SUCCESS"));
                mvc.perform(get(PATH + "/luot?groupId=" + id).header("Authorization", AUTH))
                        .andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(2))
                        .andExpect(jsonPath("$.items[0].status").value("SUCCESS"))
                        .andExpect(jsonPath("$.items[0].groupId").value(id.toString()))
                        .andExpect(jsonPath("$.items[1].groupId").value(id.toString()))
                        .andExpect(jsonPath("$.items[1].status").value("FAILED"))
                        .andExpect(jsonPath("$.items[1].errorCode").value("EXPORT_EXPIRED"));
                assertThat(f.jdbc.queryForObject("""
                        SELECT COUNT(*) FROM dbo.nhat_ky_thao_tac a JOIN dbo.chi_tiet_nhat_ky_thao_tac d
                          ON a.id=d.nhat_ky_id WHERE a.hanh_dong='SYNC_EXPORT_ATTEMPT_FAILED'
                          AND a.ma_lien_ket_yeu_cau=? AND d.ten_truong='error_code' AND d.chuoi_moi='FULL_SYNC_REQUIRED'
                        """, Integer.class, id.toString())).isOne();
            } finally {
                server.stop(0);
            }
        }

        @Test
        void historicalGroupsPreserveDagOrderAndImmutableReceiptsWithAndWithoutRetiredInternalMajors() throws Exception {
            var fixture = SyncReadFixture.create(f.jdbc, Set.of("units", "plans", "national-majors"));
            long sourceId = fixture.sourceId();

            UUID groupWithRetired = UUID.randomUUID();
            f.jdbc.update("""
                    INSERT dbo.dong_bo_goi(id, he_thong_nguon_id, pham_vi, tai_nguyen_yeu_cau_json,
                        trang_thai, chu_so_huu, tong_so_muc, so_muc_thanh_cong, so_muc_that_bai, so_muc_bo_qua, thoi_diem_ket_thuc)
                    VALUES (?, ?, N'CUSTOM', N'["units","internal-majors","reference-values","programs"]',
                        N'PARTIAL', NEWID(), 4, 1, 1, 2, SYSUTCDATETIME())
                    """, groupWithRetired, sourceId);
            f.jdbc.update("""
                    INSERT dbo.dong_bo_goi_muc(goi_id, tai_nguyen, thu_tu, trang_thai, thoi_diem_ket_thuc, ma_loi)
                    VALUES (?, N'units', 1, N'SUCCESS', SYSUTCDATETIME(), NULL),
                           (?, N'internal-majors', 2, N'FAILED', SYSUTCDATETIME(), N'SOURCE_UNAVAILABLE'),
                           (?, N'reference-values', 3, N'SKIPPED', SYSUTCDATETIME(), N'INTERRUPTED'),
                           (?, N'programs', 4, N'SKIPPED', SYSUTCDATETIME(), N'PARENT_FAILED')
                    """, groupWithRetired, groupWithRetired, groupWithRetired, groupWithRetired);

            UUID groupWithoutRetired = UUID.randomUUID();
            f.jdbc.update("""
                    INSERT dbo.dong_bo_goi(id, he_thong_nguon_id, pham_vi, tai_nguyen_yeu_cau_json,
                        trang_thai, chu_so_huu, tong_so_muc, so_muc_that_bai, thoi_diem_ket_thuc)
                    VALUES (?, ?, N'CUSTOM', N'["programs"]', N'FAILED', NEWID(), 1, 1, SYSUTCDATETIME())
                    """, groupWithoutRetired, sourceId);
            f.jdbc.update("""
                    INSERT dbo.dong_bo_goi_muc(goi_id, tai_nguyen, thu_tu, trang_thai, thoi_diem_ket_thuc, ma_loi)
                    VALUES (?, N'programs', 1, N'FAILED', SYSUTCDATETIME(), N'SOURCE_UNAVAILABLE')
                    """, groupWithoutRetired);

            var groupStore = new SyncGroupStore();
            try (Connection c = f.ds.getConnection()) {
                var detailWith = groupStore.readGroupDetail(c, groupWithRetired);
                assertThat(detailWith.items()).extracting(SyncGroupOrchestrator.GroupItemView::resource)
                        .containsExactly("units", "internal-majors", "reference-values", "programs");
                assertThat(detailWith.items()).extracting(SyncGroupOrchestrator.GroupItemView::order)
                        .containsExactly(1, 8, 9, 11);
                assertThat(detailWith.retryable()).isTrue();

                var detailWithout = groupStore.readGroupDetail(c, groupWithoutRetired);
                assertThat(detailWithout.items()).singleElement().satisfies(item -> {
                    assertThat(item.resource()).isEqualTo("programs");
                    assertThat(item.order()).isEqualTo(10);
                });
                assertThat(detailWithout.retryable()).isTrue();
            }

            var adminSource = f.source("units", "plans", "national-majors", "internal-majors");
            long adminSourceId = adminSource.sourceId();
            UUID pre08aGroup = UUID.randomUUID();
            f.jdbc.update("""
                    INSERT dbo.dong_bo_goi(id, he_thong_nguon_id, pham_vi, tai_nguyen_yeu_cau_json,
                        trang_thai, chu_so_huu, tong_so_muc, so_muc_that_bai, thoi_diem_ket_thuc)
                    VALUES (?, ?, N'CUSTOM', N'["programs"]', N'FAILED', NEWID(), 1, 1, SYSUTCDATETIME())
                    """, pre08aGroup, adminSourceId);
            f.jdbc.update("""
                    INSERT dbo.dong_bo_goi_muc(goi_id, tai_nguyen, thu_tu, trang_thai, thoi_diem_ket_thuc, ma_loi)
                    VALUES (?, N'programs', 1, N'FAILED', SYSUTCDATETIME(), N'SOURCE_UNAVAILABLE')
                    """, pre08aGroup);

            var http = new AuthzAdminHttp(f.mapper);
            var receiptSupport = new AuthzAdminSupport(
                    f.jdbc, f.auth.readPort(), null, http, f.tx, f.auth.issuer());

            UUID replayKey1 = UUID.randomUUID();
            String body1 = """
                    {"scope":"CUSTOM","resources":["programs"],"reason":"Pre-08A replay programs"}
                    """;
            var parsed1 = SyncAdminController.parseDispatch(http, body1);
            String hash1 = http.computeRequestFingerprint("POST", SyncAdminController.DISPATCH, Map.of(), Map.of(), parsed1);
            var pre08aAccepted = new SyncAdminDtos.Accepted(
                    pre08aGroup, SyncResourceRegistry.Scope.CUSTOM, "RUNNING",
                    List.of(new SyncAdminDtos.Item(
                            11, "programs", SyncResourceRegistry.Domain.PROFILES_CLASSES,
                            "PENDING", null, 0L, null, null, null, null)));
            receiptSupport.storeCompletedReceipt(
                    f.user, "POST", SyncAdminController.DISPATCH, replayKey1, hash1,
                    202, null, SyncAdminController.DISPATCH + "/" + pre08aGroup, pre08aAccepted);

            UUID replayKey2 = UUID.randomUUID();
            String body2 = """
                    {"scope":"CUSTOM","resources":["internal-majors","programs"],"reason":"Pre-08A retired replay"}
                    """;
            String hash2 = http.computeRequestFingerprint(
                    "POST", SyncAdminController.DISPATCH, Map.of(), Map.of(),
                    new SyncAdminController.DispatchInput(
                            SyncResourceRegistry.Scope.CUSTOM,
                            List.of("internal-majors", "programs"),
                            "Pre-08A retired replay"));
            receiptSupport.storeCompletedReceipt(
                    f.user, "POST", SyncAdminController.DISPATCH, replayKey2, hash2,
                    202, null, SyncAdminController.DISPATCH + "/" + groupWithRetired, pre08aAccepted);

            String savedReceipt2Body = f.jdbc.queryForObject("""
                    SELECT response_body FROM dbo.authz_idempotency_receipt
                    WHERE actor_user_id = ? AND idempotency_key = ?
                    """, String.class, f.user, replayKey2.toString());
            int auditBefore = f.jdbc.queryForObject(
                    "SELECT COUNT(*) FROM dbo.nhat_ky_thao_tac WHERE he_thong_ngoai_id = ?",
                    Integer.class, adminSourceId);
            Long retiredCpBefore = f.jdbc.queryForObject(
                    "SELECT ct_version FROM dbo.dong_bo_trang_thai WHERE he_thong_nguon_id = ? AND tai_nguyen = N'internal-majors'",
                    Long.class, adminSourceId);

            try (var worker = f.worker(adminSource.code(), (src, res, gid, cb) ->
                    new SyncGroupOrchestrator.ResourceExecutionResult(null, 0))) {
                var mvc = f.mvc(adminSource.code(), worker);

                mvc.perform(post(PATH + "/goi")
                                .header("Authorization", AUTH)
                                .header("Idempotency-Key", replayKey1.toString())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body1))
                        .andExpect(status().isAccepted())
                        .andExpect(header().string("Idempotency-Replayed", "true"))
                        .andExpect(jsonPath("$.groupId").value(pre08aGroup.toString()))
                        .andExpect(jsonPath("$.items[0].resource").value("programs"))
                        .andExpect(jsonPath("$.items[0].dagOrder").value(11));

                mvc.perform(get(PATH + "/goi/" + pre08aGroup)
                                .header("Authorization", AUTH))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.items[0].resource").value("programs"))
                        .andExpect(jsonPath("$.items[0].dagOrder").value(10));

                mvc.perform(post(PATH + "/goi")
                                .header("Authorization", AUTH)
                                .header("Idempotency-Key", replayKey2.toString())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body2))
                        .andExpect(status().isBadRequest())
                        .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"));

                assertThat(f.jdbc.queryForObject("""
                        SELECT response_body FROM dbo.authz_idempotency_receipt
                        WHERE actor_user_id = ? AND idempotency_key = ?
                        """, String.class, f.user, replayKey2.toString())).isEqualTo(savedReceipt2Body);
                assertThat(f.jdbc.queryForObject(
                        "SELECT COUNT(*) FROM dbo.nhat_ky_thao_tac WHERE he_thong_ngoai_id = ?",
                        Integer.class, adminSourceId)).isEqualTo(auditBefore);
                assertThat(f.jdbc.queryForObject(
                        "SELECT ct_version FROM dbo.dong_bo_trang_thai WHERE he_thong_nguon_id = ? AND tai_nguyen = N'internal-majors'",
                        Long.class, adminSourceId)).isEqualTo(retiredCpBefore);

                var retried = worker.retryGroup(new SyncGroupOrchestrator.RetryCommand(
                        sourceId, groupWithRetired, "08B.2 chạy lại nhóm lịch sử bỏ internal-majors", null, null, null));
                assertThat(retried.items()).extracting(SyncGroupOrchestrator.GroupItemView::resource)
                        .containsExactly("reference-values", "programs");
                assertThat(retried.items()).extracting(SyncGroupOrchestrator.GroupItemView::order)
                        .containsExactly(8, 10);
                var done = awaitTerminalGroup(worker, retried.groupId(), Duration.ofSeconds(15));
                assertThat(done.status()).isEqualTo("SUCCESS");
            }
        }
    }

    // ---- Shared fixture & HTTP helpers ----

    private UUID groupId(MockHttpServletResponse response) throws Exception {
        return UUID.fromString(f.mapper.readTree(response.getContentAsString()).get("groupId").asText());
    }

    private static MockHttpServletRequestBuilder submit(String suffix, UUID key, String body) {
        return post(PATH + "/goi" + suffix).header("Authorization", AUTH).header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private static void assertReplay(MockMvc mvc, String path, UUID key, String body,
                                     MockHttpServletResponse original) throws Exception {
        var replay = mvc.perform(submit(path, key, body)).andExpect(status().isAccepted())
                .andExpect(header().string("Idempotency-Replayed", "true"))
                .andExpect(header().string("Location", original.getHeader("Location"))).andReturn().getResponse();
        assertThat(replay.getContentAsString()).isEqualTo(original.getContentAsString());
    }

    private static void conflict(MockMvc mvc, String path, UUID key, String body, String code) throws Exception {
        mvc.perform(submit(path, key, body)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value(code)).andExpect(jsonPath("$.authzAction").value("NONE"));
    }

    /** Real SQL auth state, grants, receipts, audit and worker. Only token decoding and the SIS runner are doubles. */
    private static final class Fixture implements AutoCloseable {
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

        Fixture() throws Exception {
            var config = new HikariConfig();
            config.setDataSource(SyncTargetTestDatabase.ensureLatestSchema());
            config.setMinimumIdle(0);
            config.setMaximumPoolSize(8);
            ds = new HikariDataSource(config);
            jdbc = new JdbcTemplate(ds);
            tx = new DataSourceTransactionManager(ds);
            auth = AuthzAuthTestBridge.create(jdbc, tx, () -> null);
            String tag = "s07." + account.toString().substring(0, 10);
            user = SyncTestSupport.insertUser(jdbc, tag + "@example.invalid");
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
}
