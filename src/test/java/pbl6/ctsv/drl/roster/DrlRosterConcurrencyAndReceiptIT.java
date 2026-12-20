package pbl6.ctsv.drl.roster;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.security.MessageDigest;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.ResultActions;
import pbl6.ctsv.drl.fixture.DrlDossierFixture;
import pbl6.ctsv.drl.fixture.DrlManagementWebFixture;
import pbl6.ctsv.drl.fixture.DrlManagementWebFixture.OpenWindow;
import pbl6.ctsv.drl.fixture.DrlSqlTestSupport;
import pbl6.ctsv.drl.reference.DrlReferenceData;
import pbl6.ctsv.drl.roster.DrlRosterTestSupport.Counts;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.AuthorizationDecision;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.DenialReason;
import pbl6.ctsv.foundation.api.StudentReferenceSource.CandidateFilter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static pbl6.ctsv.drl.fixture.DrlFormWebFixture.as;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.ACCESS;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.AUDIT;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.JSON;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.MANAGE;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.REPLAYED;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.SNAPSHOT;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.STUDENTS;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.SYNC;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.add;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.allow;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.assign;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.assignable;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.body;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.candidateSource;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.command;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.eligible;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.fixtures;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.insertRound;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.jdbc;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.manager;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.mvc;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.path;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.publish;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.receipt;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.requireGateFailure;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.seed;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.students;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.submit;
import static pbl6.ctsv.drl.roster.DrlRosterTestSupport.ballotStudents;
import static pbl6.ctsv.drl.roster.DrlRosterTestSupport.counts;
import static pbl6.ctsv.foundation.api.FoundationAuthzPort.SubsystemCode.DRL;

/** Real SQL Server concurrency, idempotency receipt replay, atomicity, and V17 trigger IT for DRL rosters. */
@Tag("drl-sql")
class DrlRosterConcurrencyAndReceiptIT {
    @BeforeAll
    static void start() throws Exception {
        DrlManagementWebFixture.start();
    }

    @BeforeEach
    void resetSourceAndPermissions() {
        DrlManagementWebFixture.resetSourceAndPermissions();
    }

    @AfterAll
    static void stop() {
        DrlManagementWebFixture.stop();
    }

    @Test
    void commitsDistinctDraftBallotsAndReplaysOnlyTheOwnersOriginalReceiptAfterSourceStops() throws Exception {
        var fixture = seed(false, OpenWindow.ACTIVE);
        long actor = manager();
        long otherActor = manager();
        candidateSource(fixture, List.of(eligible(fixture.first(), fixture.classroom()),
                eligible(fixture.second(), fixture.classroom())));
        UUID key = UUID.randomUUID();
        long missing = Long.MAX_VALUE;
        ObjectNode selection = students(fixture.first(), fixture.second(), fixture.first(), missing);
        var added = add(actor, fixture.round(), key, selection)
                .andExpect(status().isOk())
                .andExpect(header().string(REPLAYED, "false"))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store, private"))
                .andExpect(jsonPath("$.roundId").value(Long.toString(fixture.round())))
                .andExpect(jsonPath("$.consideredCount").value(3))
                .andExpect(jsonPath("$.addedCount").value(2))
                .andExpect(jsonPath("$.skippedCount").value(1))
                .andExpect(jsonPath("$.skippedByReason.UNAVAILABLE_FOR_ROUND").value(1))
                .andReturn().getResponse();
        assertThat(counts(fixture.round())).isEqualTo(new Counts(1, 1, 2, 1, 1));
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.RLPhieuDiemCT ct JOIN dbo.RLPhieu p ON p.ID=ct.PhieuID
                JOIN dbo.RLLopDot l ON l.ID=p.LopDotID JOIN dbo.RLKhoaDot k ON k.ID=l.KhoaDotID WHERE k.DotID=?
                """, Integer.class, fixture.round())).isZero();
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.nhat_ky_thao_tac WHERE nguoi_dung_id=? AND hanh_dong=?
                AND ma_lien_ket_yeu_cau=CONVERT(uniqueidentifier, ?)
                """, Integer.class, actor, AUDIT, key.toString())).isOne();

        requireGateFailure("SYNC_DATA_INCONSISTENT");
        assertThat(body(receipt(actor, fixture.round(), key).andExpect(status().isOk()))).isEqualTo(body(added));
        receipt(otherActor, fixture.round(), key).andExpect(status().isNotFound());
        receipt(actor, Long.MAX_VALUE, key).andExpect(status().isNotFound());
        var reordered = students(missing, fixture.second(), fixture.first());
        assertThat(body(add(actor, fixture.round(), key, reordered).andExpect(status().isOk())
                .andExpect(header().string(REPLAYED, "true")))).isEqualTo(body(added));
        add(actor, fixture.round(), key, students(fixture.first())).andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("IDEMPOTENCY_KEY_REUSED"));
        add(actor, fixture.round(), UUID.randomUUID(), selection).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.errorCode").value("SYNC_DATA_INCONSISTENT"));
        mvc.perform(as(actor, get(path(fixture.round())))).andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(2))
                .andExpect(jsonPath("$.items[*].studentId", containsInAnyOrder(
                        Long.toString(fixture.first()), Long.toString(fixture.second()))))
                .andExpect(jsonPath("$.items[0].scores").doesNotHaveJsonPath());
        when(ACCESS.checkManagement(actor, DRL, MANAGE))
                .thenReturn(AuthorizationDecision.deny(DenialReason.PERMISSION_REVOKED_OR_CHANGED));
        receipt(actor, fixture.round(), key).andExpect(status().isForbidden());
        add(actor, fixture.round(), key, selection).andExpect(status().isForbidden());
        assertThat(counts(fixture.round())).isEqualTo(new Counts(1, 1, 2, 1, 1));

        allow(actor);
        doReturn(SNAPSHOT).when(SYNC).acquireVerifiedSnapshotGate(DrlReferenceData.REQUIRED_RESOURCES);
        add(actor, fixture.round(), UUID.randomUUID(), students(fixture.first(), fixture.second()))
                .andExpect(status().isOk()).andExpect(header().string(REPLAYED, "false"))
                .andExpect(jsonPath("$.addedCount").value(0))
                .andExpect(jsonPath("$.skippedByReason.ALREADY_IN_ROUND").value(2));
        assertThat(counts(fixture.round())).isEqualTo(new Counts(1, 1, 2, 2, 2));
    }

    @Test
    void replaysLegacyUnfilteredReceiptButRejectsChangingClassTypeOnTheSameKey() throws Exception {
        var fixture = seed(false, OpenWindow.ACTIVE);
        long actor = manager();
        UUID legacyKey = UUID.randomUUID();
        // Old ALL_FILTERED wire: three absent IDs, empty curriculum, two empty lists and two empty maps.
        var bytes = new ByteArrayOutputStream();
        try (var legacy = new DataOutputStream(bytes)) {
            legacy.writeUTF("POST /api/ctsv/drl/quan-ly/dot/{roundId}/danh-sach-xet");
            legacy.writeLong(fixture.round());
            legacy.writeUTF("ALL_FILTERED");
            legacy.write(new byte[3 * Long.BYTES + Short.BYTES + 4 * Integer.BYTES]);
        }
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(bytes.toByteArray());
        jdbc.update("""
                INSERT INTO dbo.RLDanhSachXetBienNhan
                    (NguoiDungID, DotID, ThaoTac, MaChongTrung, MaBamYeuCau, PhanHoi, SinhVienDaXacDinh)
                VALUES (?, ?, 'ADD_STUDENTS', CONVERT(uniqueidentifier, ?), ?, N'{"addedCount":0}', N'[]')
                """, actor, fixture.round(), legacyKey.toString(), digest);
        var selection = JSON.createObjectNode().put("mode", "ALL_FILTERED");
        var filter = selection.putObject("filter");
        add(actor, fixture.round(), legacyKey, selection).andExpect(status().isOk())
                .andExpect(header().string(REPLAYED, "true")).andExpect(jsonPath("$.addedCount").value(0));

        filter.put("classType", "REGULAR");
        add(actor, fixture.round(), legacyKey, selection).andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("IDEMPOTENCY_KEY_REUSED"));
        candidateSource(fixture, List.of(eligible(fixture.first(), fixture.classroom())));
        UUID typedKey = UUID.randomUUID();
        add(actor, fixture.round(), typedKey, selection).andExpect(status().isOk())
                .andExpect(jsonPath("$.addedCount").value(1));
        filter.put("classType", "COMBINED");
        add(actor, fixture.round(), typedKey, selection).andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("IDEMPOTENCY_KEY_REUSED"));
        assertThat(counts(fixture.round())).isEqualTo(new Counts(1, 1, 1, 2, 1));
    }

    @Test
    void replaysReceiptAfterCommonWindowClosesAndRejectsChangedAssignmentsOnSameKey() throws Exception {
        var fixture = seed(true, OpenWindow.ACTIVE);
        long actor = manager();
        candidateSource(fixture, List.of(
                eligible(fixture.first(), fixture.classroom()),
                eligible(fixture.second(), fixture.classroom())));
        assignable(fixture);

        UUID key = UUID.randomUUID();
        var original = command(students(fixture.first()));
        assign(original, fixture.classroom(), fixture.leader());
        var committed = submit(actor, fixture.round(), key, original)
                .andExpect(status().isOk())
                .andExpect(header().string(REPLAYED, "false"))
                .andReturn().getResponse();

        var modified = command(students(fixture.first()));
        assign(modified, fixture.classroom(), fixture.otherLeader());
        submit(actor, fixture.round(), key, modified)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("IDEMPOTENCY_KEY_REUSED"));

        jdbc.update("""
                UPDATE dbo.RLDot
                SET BatDauSV = DATEADD(hour, -4, SYSDATETIMEOFFSET()),
                    KetThucSV = DATEADD(hour, -2, SYSDATETIMEOFFSET()),
                    BatDauLop = DATEADD(hour, -2, SYSDATETIMEOFFSET()),
                    KetThucLop = DATEADD(hour, 1, SYSDATETIMEOFFSET())
                WHERE ID = ?
                """, fixture.round());
        assertThat(body(receipt(actor, fixture.round(), key).andExpect(status().isOk()))).isEqualTo(body(committed));
        assertThat(body(submit(actor, fixture.round(), key, original)
                .andExpect(status().isOk())
                .andExpect(header().string(REPLAYED, "true")))).isEqualTo(body(committed));
        add(actor, fixture.round(), UUID.randomUUID(), students(fixture.second()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("DRL_ROSTER_WINDOW_CLOSED"));
    }

    @Test
    void secondTransactionWaitsDeterministicallyOnRoundLockAndV17ProtectsCrossRoundDuplicate() throws Exception {
        var fixture = seed(false, OpenWindow.AFTER);
        long actor = manager();
        candidateSource(fixture, List.of(eligible(fixture.first(), fixture.classroom())));

        try (var holder = jdbc.getDataSource().getConnection();
             var workers = Executors.newSingleThreadExecutor()) {
            holder.setAutoCommit(false);
            Future<ResultActions> waiting;
            try {
                try (var lock = holder.prepareStatement("""
                        SELECT ID FROM dbo.RLDot WITH (UPDLOCK, HOLDLOCK, ROWLOCK, INDEX(PK_RLDot)) WHERE ID = ?
                        """)) {
                    lock.setLong(1, fixture.round());
                    try (var rs = lock.executeQuery()) {
                        assertThat(rs.next()).isTrue();
                    }
                }
                waiting = workers.submit(() -> add(actor, fixture.round(), UUID.randomUUID(),
                        students(fixture.first())));
                DrlSqlTestSupport.awaitBlockedOnCurrentSession(DrlSqlTestSupport.jdbc(holder), waiting);
            } finally {
                holder.rollback();
            }
            var response = waiting.get(10, TimeUnit.SECONDS).andReturn().getResponse();
            assertThat(response.getStatus()).isEqualTo(200);
            assertThat(body(response).path("addedCount").asInt()).isEqualTo(1);
        }

        long form = publish(fixture, actor);
        long secondRound = fixtures.execute(tx -> insertRound(fixture.semester(), form, OpenWindow.ACTIVE));
        long facultyRound = DrlDossierFixture.insert(jdbc,
                "INSERT dbo.RLKhoaDot(DotID, KhoaID) VALUES (?, ?)",
                secondRound, fixture.classroom().faculty());
        long classRound = DrlDossierFixture.insert(jdbc,
                "INSERT dbo.RLLopDot(KhoaDotID, LopID) VALUES (?, ?)",
                facultyRound, fixture.classroom().id());
        DrlSqlTestSupport.inRollback(jdbc.getDataSource(), (connection, txJdbc) ->
                DrlSqlTestSupport.assertSqlError(51711, () -> txJdbc.update(
                        "INSERT dbo.RLPhieu (LopDotID, SinhVienID) VALUES (?, ?)", classRound, fixture.first())));
    }

    @Test
    void overlappingCommandsUseSeparateSqlTransactionsAndNeverCreateADuplicate() throws Exception {
        var fixture = seed(false, OpenWindow.ACTIVE);
        long actor = manager();
        long otherActor = manager();
        candidateSource(fixture, List.of(eligible(fixture.first(), fixture.classroom()),
                eligible(fixture.second(), fixture.classroom())));
        var start = new CountDownLatch(1);
        var firstKey = UUID.randomUUID();
        var secondKey = UUID.randomUUID();
        var firstInput = students(fixture.first(), fixture.second());
        var secondInput = students(fixture.first());
        try (var workers = Executors.newFixedThreadPool(2)) {
            var first = workers.submit(() -> {
                assertThat(start.await(10, TimeUnit.SECONDS)).isTrue();
                return add(actor, fixture.round(), firstKey, firstInput).andReturn().getResponse();
            });
            var second = workers.submit(() -> {
                assertThat(start.await(10, TimeUnit.SECONDS)).isTrue();
                return add(otherActor, fixture.round(), secondKey, secondInput).andReturn().getResponse();
            });
            start.countDown();
            var responses = List.of(
                    resolveBusy(first.get(15, TimeUnit.SECONDS), actor, fixture.round(), firstKey, firstInput),
                    resolveBusy(second.get(15, TimeUnit.SECONDS), otherActor, fixture.round(), secondKey, secondInput));
            assertThat(responses.stream().mapToInt(DrlRosterConcurrencyAndReceiptIT::readAdded).sum()).isEqualTo(2);
        }
        assertThat(ballotStudents(fixture.round())).containsExactlyInAnyOrder(fixture.first(), fixture.second());
        assertThat(counts(fixture.round())).isEqualTo(new Counts(1, 1, 2, 2, 2));
    }

    @Test
    void differentCommandTimesOutOnTheRoundLockThenCanUseTheSameKey() throws Exception {
        var fixture = seed(false, OpenWindow.ACTIVE);
        long actor = manager();
        candidateSource(fixture, List.of(eligible(fixture.first(), fixture.classroom())));
        UUID key = UUID.randomUUID();
        try (var holder = jdbc.getDataSource().getConnection()) {
            holder.setAutoCommit(false);
            try {
                try (var lock = holder.prepareStatement("""
                        SELECT ID FROM dbo.RLDot WITH (UPDLOCK,HOLDLOCK,ROWLOCK,INDEX(PK_RLDot)) WHERE ID = ?
                        """)) {
                    lock.setLong(1, fixture.round());
                    try (var row = lock.executeQuery()) {
                        assertThat(row.next()).isTrue();
                    }
                }
                add(actor, fixture.round(), key, students(fixture.first())).andExpect(status().isConflict())
                        .andExpect(jsonPath("$.errorCode").value("DRL_ROSTER_BUSY"));
            } finally {
                holder.rollback();
            }
        }
        receipt(actor, fixture.round(), key).andExpect(status().isNotFound());
        add(actor, fixture.round(), key, students(fixture.first())).andExpect(status().isOk())
                .andExpect(header().string(REPLAYED, "false")).andExpect(jsonPath("$.addedCount").value(1));
    }

    @Test
    void sameCommandReportsInProgressWhileFirstRequestHoldsItsTransactionThenReplays() throws Exception {
        var fixture = seed(false, OpenWindow.ACTIVE);
        long actor = manager();
        var candidate = eligible(fixture.first(), fixture.classroom());
        candidateSource(fixture, List.of(candidate));
        var reachingSources = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        when(STUDENTS.select(eq(SNAPSHOT), any(CandidateFilter.class))).thenAnswer(invocation -> {
            reachingSources.countDown();
            assertThat(release.await(20, TimeUnit.SECONDS)).isTrue();
            return List.of(candidate.selection());
        });
        UUID key = UUID.randomUUID();
        ObjectNode selection = students(fixture.first());
        try (var worker = Executors.newSingleThreadExecutor()) {
            var first = worker.submit(() -> add(actor, fixture.round(), key, selection)
                    .andExpect(status().isOk()).andExpect(header().string(REPLAYED, "false")).andReturn().getResponse());
            try {
                assertThat(reachingSources.await(10, TimeUnit.SECONDS)).isTrue();
                add(actor, fixture.round(), key, selection).andExpect(status().isConflict())
                        .andExpect(jsonPath("$.errorCode").value("IDEMPOTENCY_IN_PROGRESS"));
            } finally {
                release.countDown();
            }
            var committed = first.get(10, TimeUnit.SECONDS);
            assertThat(body(add(actor, fixture.round(), key, selection).andExpect(status().isOk())
                    .andExpect(header().string(REPLAYED, "true"))))
                    .isEqualTo(body(committed));
        }
        assertThat(counts(fixture.round())).isEqualTo(new Counts(1, 1, 1, 1, 1));
    }

    @Test
    void failureAfterInsertingRosterRollsBackItsScopesBallotsAndReceipt() throws Exception {
        var fixture = seed(false, OpenWindow.ACTIVE);
        long invalidActor = Long.MAX_VALUE;
        allow(invalidActor);
        candidateSource(fixture, List.of(eligible(fixture.first(), fixture.classroom())));
        add(invalidActor, fixture.round(), UUID.randomUUID(), students(fixture.first()))
                .andExpect(status().isInternalServerError());
        assertThat(counts(fixture.round())).isEqualTo(Counts.EMPTY);
    }

    @Test
    void rejectsARevokedGrantBeforeWritingEvenIfTheSourceReturnedEligibleStudents() throws Exception {
        var fixture = seed(false, OpenWindow.ACTIVE);
        long actor = manager();
        var candidate = eligible(fixture.first(), fixture.classroom());
        candidateSource(fixture, List.of(candidate));
        var revoked = new AtomicBoolean();
        when(ACCESS.checkManagement(actor, DRL, MANAGE)).thenAnswer(invocation -> revoked.get()
                ? AuthorizationDecision.deny(DenialReason.PERMISSION_REVOKED_OR_CHANGED) : AuthorizationDecision.allow());
        when(STUDENTS.select(eq(SNAPSHOT), any(CandidateFilter.class))).thenAnswer(invocation -> {
            revoked.set(true);
            return List.of(candidate.selection());
        });

        add(actor, fixture.round(), UUID.randomUUID(), students(fixture.first()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("PERMISSION_REVOKED_OR_CHANGED"));
        assertThat(revoked).isTrue();
        assertThat(counts(fixture.round())).isEqualTo(Counts.EMPTY);
    }

    private static MockHttpServletResponse resolveBusy(MockHttpServletResponse response, long actor, long round, UUID key,
                                                        ObjectNode selection) throws Exception {
        if (response.getStatus() == 409) {
            assertThat(body(response).path("errorCode").asText()).isEqualTo("DRL_ROSTER_BUSY");
            return add(actor, round, key, selection).andExpect(status().isOk()).andReturn().getResponse();
        }
        assertThat(response.getStatus()).isEqualTo(200);
        return response;
    }

    private static int readAdded(MockHttpServletResponse response) {
        try {
            return body(response).path("addedCount").asInt(-1);
        } catch (Exception exception) {
            throw new AssertionError("Expected a JSON receipt", exception);
        }
    }
}
