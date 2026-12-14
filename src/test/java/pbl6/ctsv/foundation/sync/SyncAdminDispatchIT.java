package pbl6.ctsv.foundation.sync;

import java.sql.Connection;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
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
import static pbl6.ctsv.foundation.sync.SyncAdminFixture.AUTH;
import static pbl6.ctsv.foundation.sync.SyncAdminFixture.PATH;
import static pbl6.ctsv.foundation.sync.SyncTestSupport.awaitTerminalGroup;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class SyncAdminDispatchIT {
    private static final String ALL = """
            {"scope":"ALL","resources":[],"reason":"Run all"}
            """;
    private static final String PLANS = """
            {"scope":"CUSTOM","resources":["plans"],"reason":"Run plans"}
            """;
    private static final String RETRY = """
            {"reason":"Retry group"}
            """;
    private SyncAdminFixture f;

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
        var source = f.source("plans", "national-majors");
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
                    .andExpect(jsonPath("$.items.length()").value(24)).andReturn().getResponse();
            mvc.perform(get(accepted.getHeader("Location")).header("Authorization", AUTH))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("INTERRUPTED"))
                    .andExpect(jsonPath("$.summary.skipped").value(24))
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
        var source = f.source("plans");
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
            java.util.concurrent.Callable<MockHttpServletResponse> send = () -> {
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
                assertThat(java.util.List.of(first.getHeader("Idempotency-Replayed"),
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
            var tx = new org.springframework.transaction.support.TransactionTemplate(f.tx);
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
        var server = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        var calls = new java.util.concurrent.atomic.AtomicInteger();
        server.createContext("/api/dao-tao/don-vi", exchange -> {
            calls.incrementAndGet();
            SyncTestSupport.sendProblem(exchange, 409, "FULL_SYNC_REQUIRED");
        });
        server.start();
        var store = new DurableSyncStore(f.ds, SyncTargetTestDatabase.DATABASE_NAME, "DEV2022") {
            @Override protected void fault(String point, java.sql.Connection c) {
                if (point.equals("failure.beforeAudit")) throw new IllegalStateException("injected");
            }
        };
        try (var http = SyncTestSupport.fastCtClient(
                     java.net.URI.create("http://127.0.0.1:" + server.getAddress().getPort()), "units", 1);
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
        var server = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        var attempt = new java.util.concurrent.atomic.AtomicInteger();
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

    private UUID groupId(MockHttpServletResponse response) throws Exception {
        return UUID.fromString(f.mapper.readTree(response.getContentAsString()).get("groupId").asText());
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
        var parsed1 = SyncAdminHttp.dispatch(http, body1);
        String hash1 = http.computeRequestFingerprint("POST", SyncAdminHttp.DISPATCH, Map.of(), Map.of(), parsed1);
        var pre08aAccepted = new SyncAdminDtos.Accepted(
                pre08aGroup, SyncResourceRegistry.Scope.CUSTOM, "RUNNING",
                List.of(new SyncAdminDtos.Item(
                        11, "programs", SyncResourceRegistry.Domain.PROFILES_CLASSES,
                        "PENDING", null, 0L, null, null, null, null)));
        receiptSupport.storeCompletedReceipt(
                f.user, "POST", SyncAdminHttp.DISPATCH, replayKey1, hash1,
                202, null, SyncAdminHttp.DISPATCH + "/" + pre08aGroup, pre08aAccepted);

        UUID replayKey2 = UUID.randomUUID();
        String body2 = """
                {"scope":"CUSTOM","resources":["internal-majors","programs"],"reason":"Pre-08A retired replay"}
                """;
        String hash2 = http.computeRequestFingerprint(
                "POST", SyncAdminHttp.DISPATCH, Map.of(), Map.of(),
                new SyncAdminHttp.DispatchInput(
                        SyncResourceRegistry.Scope.CUSTOM,
                        List.of("internal-majors", "programs"),
                        "Pre-08A retired replay"));
        receiptSupport.storeCompletedReceipt(
                f.user, "POST", SyncAdminHttp.DISPATCH, replayKey2, hash2,
                202, null, SyncAdminHttp.DISPATCH + "/" + groupWithRetired, pre08aAccepted);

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
}
