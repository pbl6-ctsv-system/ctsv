package pbl6.ctsv.foundation.sync;

import jakarta.servlet.ServletInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static pbl6.ctsv.foundation.sync.SyncAdminFixture.AUTH;
import static pbl6.ctsv.foundation.sync.SyncAdminFixture.PATH;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class SyncAdminApiIT {
    private SyncAdminFixture f;
    private static final String PLANS = """
            {"scope":"CUSTOM","resources":["plans"],"reason":"Test data"}
            """;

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
                .andExpect(jsonPath("$.readiness.missingCount").value(21))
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
        f = new SyncAdminFixture();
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
        SyncTargetTestSupport.applyFull(new DurableSyncStore(f.ds, SyncTargetTestDatabase.DATABASE_NAME, "DEV2022"),
                source.sourceId(), "units", source.epoch(), 1);
        MockMvc mvc = f.mvc(source.code(), null);
        mvc.perform(get(PATH + "/tong-quan").header("Authorization", AUTH))
                .andExpect(status().isOk())
                .andExpect(header().exists("X-Authz-Revision"))
                .andExpect(header().string("Cache-Control", "no-store, private"))
                .andExpect(header().string("Vary", "Authorization"))
                .andExpect(jsonPath("$.source.configured").value(false))
                .andExpect(jsonPath("$.source.sourceId").value(Long.toString(source.sourceId())))
                .andExpect(jsonPath("$.readiness.totalCount").value(24))
                .andExpect(jsonPath("$.resources.length()").value(24))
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
            SyncOrchestrationSchemaAndLifecycleIT.awaitTerminalGroup(worker, UUID.fromString(id), Duration.ofSeconds(10));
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
        SyncTargetTestSupport.applyFull(new DurableSyncStore(f.ds, SyncTargetTestDatabase.DATABASE_NAME, "DEV2022"),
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
}
