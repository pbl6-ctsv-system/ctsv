package pbl6.ctsv.drl.classroom;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.support.DefaultTransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.drl.dto.round.DrlRoundRequest.DeadlineInput;
import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.drl.fixture.DrlSqlTestSupport;
import pbl6.ctsv.drl.fixture.DrlTestDatabase;
import pbl6.ctsv.drl.repository.classroom.DrlClassRepository;
import pbl6.ctsv.drl.repository.form.DrlFormRepository;
import pbl6.ctsv.drl.repository.personal.DrlPersonalRepository;
import pbl6.ctsv.drl.repository.round.DrlRoundRepository;
import pbl6.ctsv.drl.repository.round.DrlRoundWrites;
import pbl6.ctsv.drl.service.classroom.DrlClassService;
import pbl6.ctsv.drl.service.personal.DrlPersonalService;
import pbl6.ctsv.drl.service.round.DrlRoundChanges;
import pbl6.ctsv.drl.service.round.DrlRoundReader;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.AuthorizationDecision;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.DenialReason;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort;
import pbl6.ctsv.foundation.api.StaffReferenceSource;
import pbl6.ctsv.foundation.api.StudentReferenceSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Independent physical transactions and observed SQL lock waits, never timing-only race guesses. */
@Tag("drl-sql")
class DrlClassRaceSqlIT {
    private static final ObjectMapper JSON = new ObjectMapper().findAndRegisterModules();
    private static DataSource database;
    private static JdbcTemplate jdbc;
    private static JdbcTransactionManager transactions;
    private FoundationAuthzPort access;
    private StudentReferenceSource students;
    private DrlClassService service;
    private DrlPersonalService personal;

    @BeforeAll
    static void start() throws Exception {
        database = DrlTestDatabase.migrateFresh();
        jdbc = new JdbcTemplate(database);
        transactions = new JdbcTransactionManager(database);
    }

    @BeforeEach
    void configurePorts() {
        access = mock(FoundationAuthzPort.class);
        students = mock(StudentReferenceSource.class);
        var staff = mock(StaffReferenceSource.class);
        when(access.checkDynamic(any(), any(), anyString())).thenReturn(AuthorizationDecision.allow());
        when(students.studentIdentities(anySet())).thenReturn(Map.of());
        when(students.classIdentities(anySet())).thenReturn(Map.of());
        when(students.unitIdentities(anySet())).thenReturn(Map.of());
        when(students.semesterIdentities(anySet())).thenReturn(Map.of());
        when(staff.staffIdentities(anySet())).thenReturn(Map.of());
        service = new DrlClassService(new DrlClassRepository(jdbc), new DrlFormRepository(jdbc),
                transactions, access, students, staff);
        personal = new DrlPersonalService(new DrlPersonalRepository(jdbc), new DrlFormRepository(jdbc),
                transactions, access, students);
    }

    @Test
    void rosterNeverPairsAnEarlierSaveTimeWithTheNextClassTotal() throws Exception {
        var data = scoredFixture();
        var before = service.detail(data.leaderIdentity(), data.classRound(), data.ballot()).ballot();
        assertThat(before.classTotal()).isEqualTo("7.0");
        var lookupStarted = new CountDownLatch(1);
        var saved = new CountDownLatch(1);
        when(students.studentIdentities(anySet())).thenAnswer(call -> {
            lookupStarted.countDown();
            await(saved);
            return Map.of();
        });
        try (var pool = Executors.newSingleThreadExecutor()) {
            var reading = pool.submit(() -> service.ballots(data.advisorIdentity(), data.classRound(), "", "ALL", 0, 20));
            try {
                await(lookupStarted);
                service.save(data.leaderIdentity(), data.classRound(), data.ballot(), () -> data.scores("2.35", null));
            } finally {
                saved.countDown();
            }
            var row = reading.get(10, TimeUnit.SECONDS).items().stream()
                    .filter(item -> item.ballotId().equals(before.ballotId())).findFirst().orElseThrow();
            var after = service.detail(data.advisorIdentity(), data.classRound(), data.ballot()).ballot();
            assertThat(after.classTotal()).isEqualTo("2.4");
            assertThat(after.classScoredAt()).isNotEqualTo(before.classScoredAt());
            assertThat(List.of(row.classScoredAt(), row.classTotal())).isIn(
                    List.of(before.classScoredAt(), before.classTotal()), List.of(after.classScoredAt(), after.classTotal()));
        }
    }

    @Test
    void aClassSaveWaitingBehindClosureCannotChangeTheLockedSnapshot() throws Exception {
        var data = scoredFixture();
        waitingSave(data, () -> service.close(data.leaderIdentity(), data.classRound(), () -> {}), null,
                "DRL_CLASS_RESULT_LOCKED");
        assertThat(detail(data).path("lockedClassTotal").asText()).isEqualTo("7.0");
        assertThat(ballotAudit(data.ballot())).containsExactly("DRL_CLASS_SCORE_SAVED");
        assertThat(classAudit(data.classRound())).containsExactly("RL_CHOT_LOP");
    }

    @Test
    void closureWaitingBehindAClassSaveSnapshotsTheNewCommittedTotal() throws Exception {
        var data = confirmedFixture();
        waitingClose(data, () -> service.save(data.leaderIdentity(), data.classRound(), data.ballot(), () -> data.scores("2.35", null)), null);
        assertThat(detail(data).path("lockedClassTotal").asText()).isEqualTo("2.4");
        assertThat(detail(data).path("lockedClassScoreSource").asText()).isEqualTo("LT_CHAM");
        assertThat(classAudit(data.classRound())).containsExactly("RL_CHOT_LOP");
    }

    @Test
    void aSecondCloseWaitingBehindTheFirstProducesOnlyOneClassAudit() throws Exception {
        var data = scoredFixture();
        waitingClose(data, () -> service.close(data.leaderIdentity(), data.classRound(), () -> {}), "DRL_CLASS_RESULT_LOCKED");
        assertThat(classAudit(data.classRound())).containsExactly("RL_CHOT_LOP");
        assertThat(snapshotCount(data.classRound())).isEqualTo(3);
    }

    @Test
    void closureSeesAnExtensionGrantedWhileItWaitsAndDoesNotWriteAnySnapshot() throws Exception {
        var data = fixture();
        waitingClose(data, () -> jdbc.update("UPDATE dbo.RLPhieu SET HanGiaHanSV=DATEADD(hour,4,SYSDATETIMEOFFSET()) WHERE ID=?",
                data.studentBallot()), "DRL_CLASS_LOCK_NOT_READY");
        assertThat(classAudit(data.classRound())).isEmpty();
        assertThat(snapshotCount(data.classRound())).isZero();
    }

    @Test
    void closureSeesAnExtensionRevokedWhileItWaitsAndCanCloseTheNowExpiredBallot() throws Exception {
        var data = fixture();
        jdbc.update("UPDATE dbo.RLPhieu SET HanGiaHanSV=DATEADD(hour,4,SYSDATETIMEOFFSET()) WHERE ID=?", data.studentBallot());
        waitingClose(data, () -> jdbc.update("UPDATE dbo.RLPhieu SET HanGiaHanSV=NULL WHERE ID=?", data.studentBallot()), null);
        assertThat(snapshotCount(data.classRound())).isEqualTo(3);
        assertThat(classAudit(data.classRound())).containsExactly("RL_CHOT_LOP");
    }

    @Test
    void closureRechecksEffectiveWritePermissionAfterWaitingForTheClassLock() throws Exception {
        var data = fixture();
        var revoked = new AtomicBoolean();
        when(access.checkDynamic(any(), any(), anyString())).thenAnswer(call ->
                "drl.class.manage".equals(call.getArgument(2)) && revoked.get()
                        ? AuthorizationDecision.deny(DenialReason.PERMISSION_REVOKED_OR_CHANGED) : AuthorizationDecision.allow());
        waitingClose(data, () -> revoked.set(true), "PERMISSION_REVOKED_OR_CHANGED");
        assertThat(snapshotCount(data.classRound())).isZero();
        assertThat(classAudit(data.classRound())).isEmpty();
    }

    @Test
    void aWaitingClassSaveRechecksRevokedWritePermissionAndPreservesThePreviousColumn() throws Exception {
        var data = scoredFixture();
        var revoked = new AtomicBoolean();
        when(access.checkDynamic(any(), any(), anyString())).thenAnswer(call ->
                "drl.class.manage".equals(call.getArgument(2)) && revoked.get()
                        ? AuthorizationDecision.deny(DenialReason.PERMISSION_REVOKED_OR_CHANGED) : AuthorizationDecision.allow());
        waitingSave(data, () -> lockClass(data), () -> revoked.set(true), "PERMISSION_REVOKED_OR_CHANGED");
        assertThat(storedTotal(data.ballot())).isEqualTo("7.0");
        assertThat(ballotAudit(data.ballot())).containsExactly("DRL_CLASS_SCORE_SAVED");
    }

    @Test
    void twoClassTabsKeepTheLastSuccessfulWholeColumnAndBothAuditEvents() throws Exception {
        var data = confirmedFixture();
        waitingSave(data, () -> service.save(data.leaderIdentity(), data.classRound(), data.ballot(),
                () -> data.scores("3", "4")), null, null);
        assertThat(storedTotal(data.ballot())).isEqualTo("11.0");
        assertThat(ballotAudit(data.ballot())).containsExactly("DRL_CLASS_SCORE_SAVED", "DRL_CLASS_SCORE_SAVED");
        assertThat(detail(data).path("selfTotal").asText()).isEqualTo("7.0");
        assertThat(detail(data).path("classTotal").asText()).isEqualTo("11.0");
    }

    @Test
    void classSavesForDifferentBallotsInTheSameClassMustBothCommitAfterEachOwnsItsBallotLock() throws Exception {
        var data = confirmedFixture();
        new TransactionTemplate(transactions).executeWithoutResult(tx ->
                DrlClassSqlFixture.confirm(jdbc, data, data.studentBallot(), "1", "2"));
        var payloadsReady = new CountDownLatch(2);
        var startTransactions = new CountDownLatch(1);
        var ballotsLocked = new CountDownLatch(2);
        var continueAfterLocks = new CountDownLatch(1);
        Set<Long> racingBallots = Set.of(data.ballot(), data.studentBallot());
        Map<Long, Integer> sessions = new ConcurrentHashMap<>();
        // This probe delegates every statement to real JDBC. It only pauses the two writers
        // after their own X-lock statements, preserving the production service/repository path.
        var probedJdbc = new JdbcTemplate(database) {
            @Override
            public <T> List<T> queryForList(String sql, Class<T> type, Object... values) {
                List<T> result = super.queryForList(sql, type, values);
                if (sql.contains("FROM dbo.RLPhieu WITH(") && sql.contains("XLOCK")
                        && sql.contains("PK_RLPhieu") && values.length == 2
                        && values[0] instanceof Long ballotId && racingBallots.contains(ballotId)) {
                    sessions.put(ballotId, super.queryForObject("SELECT @@SPID", Integer.class));
                    ballotsLocked.countDown();
                    await(continueAfterLocks);
                }
                return result;
            }
        };
        var writers = new DrlClassService(new DrlClassRepository(probedJdbc), new DrlFormRepository(probedJdbc),
                transactions, access, students, mock(StaffReferenceSource.class));
        try (var executor = Executors.newFixedThreadPool(2)) {
            try {
                Future<?> first = executor.submit(() -> writers.save(data.leaderIdentity(), data.classRound(), data.ballot(), () -> {
                    payloadsReady.countDown();
                    await(startTransactions);
                    return data.scores("5", "6");
                }));
                Future<?> second = executor.submit(() -> writers.save(data.leaderIdentity(), data.classRound(), data.studentBallot(), () -> {
                    payloadsReady.countDown();
                    await(startTransactions);
                    return data.scores("9", "1");
                }));
                assertThat(payloadsReady.await(5, TimeUnit.SECONDS)).isTrue();
                startTransactions.countDown();
                assertThat(ballotsLocked.await(5, TimeUnit.SECONDS)).isTrue();
                assertThat(sessions.values()).hasSize(2).doesNotHaveDuplicates();
                assertThat(jdbc.queryForObject("""
                        SELECT COUNT(DISTINCT request_session_id) FROM sys.dm_tran_locks
                        WHERE resource_database_id=DB_ID() AND request_mode='X' AND request_status='GRANT'
                          AND resource_type='KEY' AND request_session_id IN (?,?)
                          AND resource_associated_entity_id IN (
                              SELECT p.hobt_id FROM sys.partitions p JOIN sys.indexes i
                                ON i.object_id=p.object_id AND i.index_id=p.index_id
                              WHERE p.object_id=OBJECT_ID(N'dbo.RLPhieu') AND i.name=N'PK_RLPhieu')
                        """, Integer.class, sessions.get(data.ballot()), sessions.get(data.studentBallot()))).isEqualTo(2);
                continueAfterLocks.countDown();
                assertAll(() -> first.get(10, TimeUnit.SECONDS), () -> second.get(10, TimeUnit.SECONDS));
            } finally {
                startTransactions.countDown();
                continueAfterLocks.countDown();
            }
        }
        assertThat(storedTotal(data.ballot())).isEqualTo("11.0");
        assertThat(storedTotal(data.studentBallot())).isEqualTo("10.0");
        assertThat(ballotAudit(data.ballot())).containsExactly("DRL_CLASS_SCORE_SAVED");
        assertThat(ballotAudit(data.studentBallot())).containsExactly("DRL_CLASS_SCORE_SAVED");
        assertThat(detail(data).path("selfTotal").asText()).isEqualTo("7.0");
        assertThat(tree(service.detail(data.leaderIdentity(), data.classRound(), data.studentBallot()))
                .path("selfTotal").asText()).isEqualTo("3.0");
    }

    @Test
    void aWaitingClassSaveRechecksChangedAssignmentAndPreservesThePreviousColumn() throws Exception {
        var data = scoredFixture();
        waitingSave(data, () -> lockClass(data),
                () -> jdbc.update("UPDATE dbo.RLLopDot SET LopTruongID=? WHERE ID=?", data.student(), data.classRound()), "RESOURCE_NOT_FOUND");
        assertThat(storedTotal(data.ballot())).isEqualTo("7.0");
        assertThat(ballotAudit(data.ballot())).hasSize(1);
    }

    @Test
    void aWaitingClosureRechecksChangedAssignmentInsteadOfClosingTheFormerLeadersClass() throws Exception {
        var data = fixture();
        waitingClose(data, () -> jdbc.update("UPDATE dbo.RLLopDot SET LopTruongID=? WHERE ID=?", data.student(), data.classRound()), "RESOURCE_NOT_FOUND");
        assertThat(classAudit(data.classRound())).isEmpty();
        assertThat(snapshotCount(data.classRound())).isZero();
    }

    @Test
    void aClassListWaitingForItsPageLockMustNotReturnAClassReassignedAfterTheInitialSelection() throws Exception {
        var data = fixture();
        var selected = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var readChecks = new AtomicInteger();
        when(access.checkDynamic(any(), any(), anyString())).thenAnswer(call -> {
            if ("drl.class.read".equals(call.getArgument(2)) && TransactionSynchronizationManager.isActualTransactionActive()
                    && readChecks.incrementAndGet() == 2) {
                // The first check authorizes the actual runtime role. The next check is
                // after selecting this page and immediately before its ordered parent locks.
                selected.countDown();
                await(release);
            }
            return AuthorizationDecision.allow();
        });
        try (var executor = Executors.newSingleThreadExecutor()) {
            Future<?> listing = executor.submit(() -> service.list(data.leaderIdentity(), "ACTIVE", 0, 20));
            assertThat(selected.await(5, TimeUnit.SECONDS)).isTrue();
            var owner = transactions.getTransaction(new DefaultTransactionDefinition());
            try {
                lockClass(data);
                jdbc.update("UPDATE dbo.RLLopDot SET LopTruongID=? WHERE ID=?", data.student(), data.classRound());
                int ownerSession = jdbc.queryForObject("SELECT @@SPID", Integer.class);
                release.countDown();
                awaitBlocked(listing, ownerSession);
                transactions.commit(owner);
            } finally {
                release.countDown();
                if (!owner.isCompleted()) transactions.rollback(owner);
            }
            rejectsFuture("RESOURCE_NOT_FOUND", listing);
        }
        assertThat(jdbc.queryForObject("SELECT LopTruongID FROM dbo.RLLopDot WHERE ID=?", Long.class,
                data.classRound())).isEqualTo(data.student());
        assertThat(classAudit(data.classRound())).isEmpty();
    }

    @Test
    void aClassSaveWaitingPastTheDeadlineUsesTheLaterSqlTime() throws Exception {
        var data = DrlClassSqlFixture.create(jdbc, new TransactionTemplate(transactions), false);
        // Set a near boundary while the original class start is still in the future.
        jdbc.update("""
                UPDATE dbo.RLDot SET BatDauSV=DATEADD(day,-2,SYSDATETIMEOFFSET()),
                    KetThucSV=DATEADD(hour,-2,SYSDATETIMEOFFSET()), BatDauLop=DATEADD(hour,-1,SYSDATETIMEOFFSET()),
                    KetThucLop=DATEADD(second,4,SYSDATETIMEOFFSET()) WHERE ID=?
                """, data.round());
        confirm(data);
        waitingSave(data, () -> lockClass(data), () -> waitForSql("SELECT CASE WHEN SYSDATETIMEOFFSET()>=KetThucLop THEN 1 ELSE 0 END FROM dbo.RLDot WHERE ID=?", data.round()),
                "ACTION_FORBIDDEN_IN_STATE");
        assertThat(storedTotal(data.ballot())).isNull();
        assertThat(ballotAudit(data.ballot())).isEmpty();
    }

    @Test
    void aPersonalDraftWaitingOnItsScoreRangePastTheDeadlineMustNotWriteChildrenOrAudit() throws Exception {
        var data = DrlClassSqlFixture.create(jdbc, new TransactionTemplate(transactions), false);
        jdbc.update("UPDATE dbo.RLDot SET KetThucSV=DATEADD(second,6,SYSDATETIMEOFFSET()) WHERE ID=?", data.round());
        var reached = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        try (var executor = Executors.newSingleThreadExecutor()) {
            Future<?> waiting = executor.submit(() -> personal.write(data.leaderIdentity(), data.ballot(), false, () -> {
                reached.countDown();
                await(release);
                return data.scores("2.35", null);
            }));
            assertThat(reached.await(5, TimeUnit.SECONDS)).isTrue();
            var owner = transactions.getTransaction(new DefaultTransactionDefinition());
            try {
                lockScoreRange(data);
                int ownerSession = jdbc.queryForObject("SELECT @@SPID", Integer.class);
                release.countDown();
                awaitBlocked(waiting, ownerSession);
                waitForSql("SELECT CASE WHEN SYSDATETIMEOFFSET()>=KetThucSV THEN 1 ELSE 0 END FROM dbo.RLDot WHERE ID=?", data.round());
                transactions.commit(owner);
            } finally {
                release.countDown();
                if (!owner.isCompleted()) transactions.rollback(owner);
            }
            rejectsFuture("ACTION_FORBIDDEN_IN_STATE", waiting);
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.RLPhieuDiemCT WHERE PhieuID=?", Integer.class,
                data.ballot())).isZero();
        assertThat(jdbc.queryForObject("SELECT CONVERT(int,XacNhanSV)+CONVERT(int,XacNhanLop) FROM dbo.RLPhieu WHERE ID=?",
                Integer.class, data.ballot())).isZero();
        assertThat(ballotAudit(data.ballot())).isEmpty();
    }

    @Test
    void aClassSaveWaitingOnItsScoreRangePastTheDeadlineMustPreserveThePreviousColumns() throws Exception {
        var data = DrlClassSqlFixture.create(jdbc, new TransactionTemplate(transactions), false);
        jdbc.update("""
                UPDATE dbo.RLDot SET KetThucSV=DATEADD(hour,-2,SYSDATETIMEOFFSET()),
                    BatDauLop=DATEADD(hour,-1,SYSDATETIMEOFFSET()),
                    KetThucLop=DATEADD(second,6,SYSDATETIMEOFFSET()) WHERE ID=?
                """, data.round());
        confirm(data);
        waitingSave(data, () -> lockScoreRange(data),
                () -> waitForSql("SELECT CASE WHEN SYSDATETIMEOFFSET()>=KetThucLop THEN 1 ELSE 0 END FROM dbo.RLDot WHERE ID=?",
                        data.round()), "ACTION_FORBIDDEN_IN_STATE");
        assertThat(storedTotal(data.ballot())).isNull();
        assertThat(detail(data).path("selfTotal").asText()).isEqualTo("7.0");
        assertThat(detail(data).path("classScored").asBoolean()).isFalse();
        assertThat(detail(data).path("classScoredAt").isNull()).isTrue();
        assertThat(ballotAudit(data.ballot())).isEmpty();
    }

    @Test
    void aClassSaveWaitingBehindScheduleExtensionUsesTheNewDeadlineAfterTheOldOnePasses() throws Exception {
        var data = DrlClassSqlFixture.create(jdbc, new TransactionTemplate(transactions), false);
        jdbc.update("""
                UPDATE dbo.RLDot SET BatDauSV=DATEADD(day,-2,SYSDATETIMEOFFSET()),
                    KetThucSV=DATEADD(hour,-2,SYSDATETIMEOFFSET()), BatDauLop=DATEADD(hour,-1,SYSDATETIMEOFFSET()),
                    KetThucLop=DATEADD(second,4,SYSDATETIMEOFFSET()) WHERE ID=?
                """, data.round());
        confirm(data);
        waitingSave(data, () -> {
            jdbc.queryForObject("SELECT ID FROM dbo.RLDot WITH(XLOCK,HOLDLOCK) WHERE ID=?", Long.class, data.round());
            jdbc.update("UPDATE dbo.RLDot SET KetThucLop=DATEADD(hour,1,KetThucLop) WHERE ID=?", data.round());
        }, () -> waitForSql("SELECT CASE WHEN SYSDATETIMEOFFSET()>=DATEADD(hour,-1,KetThucLop) THEN 1 ELSE 0 END FROM dbo.RLDot WHERE ID=?",
                data.round()), null);
        assertThat(storedTotal(data.ballot())).isEqualTo("11.0");
        assertThat(detail(data).path("allowedActions").toString()).isEqualTo("[\"update\"]");
        assertThat(ballotAudit(data.ballot())).containsExactly("DRL_CLASS_SCORE_SAVED");
    }

    @Test
    void closureWaitingForStudentConfirmationMustReclassifyItAsMissingClassScores() throws Exception {
        var data = fixture();
        jdbc.update("UPDATE dbo.RLPhieu SET HanGiaHanSV=DATEADD(hour,4,SYSDATETIMEOFFSET()) WHERE ID=?", data.ballot());
        waitingClose(data, () -> personal.write(data.leaderIdentity(), data.ballot(), true, () -> data.scores("2.35", null)),
                "DRL_CLASS_LOCK_NOT_READY");
        assertThat(detail(data).path("selfConfirmed").asBoolean()).isTrue();
        assertThat(detail(data).path("selfTotal").asText()).isEqualTo("2.4");
        assertThat(snapshotCount(data.classRound())).isZero();
        assertThat(classAudit(data.classRound())).isEmpty();
    }

    @Test
    void studentConfirmationWaitingBehindClosureCannotReopenTheExpiredBallot() throws Exception {
        var data = fixture();
        jdbc.update("UPDATE dbo.RLPhieu SET HanGiaHanSV=DATEADD(second,4,SYSDATETIMEOFFSET()) WHERE ID=?", data.ballot());
        var reached = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        try (var executor = Executors.newSingleThreadExecutor()) {
            Future<?> waiting = executor.submit(() -> personal.write(data.leaderIdentity(), data.ballot(), true, () -> {
                reached.countDown();
                await(release);
                return data.scores("2.35", null);
            }));
            assertThat(reached.await(5, TimeUnit.SECONDS)).isTrue();
            waitForSql("SELECT CASE WHEN SYSDATETIMEOFFSET()>=HanGiaHanSV THEN 1 ELSE 0 END FROM dbo.RLPhieu WHERE ID=?", data.ballot());
            var owner = transactions.getTransaction(new DefaultTransactionDefinition());
            try {
                service.close(data.leaderIdentity(), data.classRound(), () -> {});
                int ownerSession = jdbc.queryForObject("SELECT @@SPID", Integer.class);
                release.countDown();
                awaitBlocked(waiting, ownerSession);
                transactions.commit(owner);
            } finally {
                release.countDown();
                if (!owner.isCompleted()) transactions.rollback(owner);
            }
            rejectsFuture("DRL_CLASS_RESULT_LOCKED", waiting);
        }
        assertThat(detail(data).path("selfConfirmed").asBoolean()).isFalse();
        assertThat(detail(data).path("lockedClassScoreSource").asText()).isEqualTo("KHONG_TU_DANH_GIA");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.RLPhieuDiemCT WHERE PhieuID=?", Integer.class, data.ballot())).isZero();
    }

    @Test
    void classReadersWaitForTheWholeClosureAndNeverSeeOnlySomeSnapshots() throws Exception {
        var data = scoredFixture();
        try (var executor = Executors.newSingleThreadExecutor()) {
            Future<JsonNode> reader;
            var owner = transactions.getTransaction(new DefaultTransactionDefinition());
            try {
                service.close(data.leaderIdentity(), data.classRound(), () -> {});
                int ownerSession = jdbc.queryForObject("SELECT @@SPID", Integer.class);
                reader = executor.submit(() -> tree(service.overview(data.advisorIdentity(), data.classRound())));
                awaitBlocked(reader, ownerSession);
                transactions.commit(owner);
            } finally {
                if (!owner.isCompleted()) transactions.rollback(owner);
            }
            JsonNode result = reader.get(10, TimeUnit.SECONDS);
            assertThat(result.path("classLockedAt").isTextual()).isTrue();
            assertThat(result.path("completedCount").asInt()).isEqualTo(3);
            assertThat(result.path("classScoredCount").asInt()).isEqualTo(1);
            assertThat(result.path("blockerCount").asInt()).isZero();
        }
    }

    @Test
    void aDeadlineChangeScopedBeforeStudentConfirmationMustWaitWithoutDeadlockingAndThenRejectTheConfirmedBallot() throws Exception {
        var data = fixture();
        jdbc.update("UPDATE dbo.RLPhieu SET HanGiaHanSV=DATEADD(hour,1,SYSDATETIMEOFFSET()) WHERE ID=?", data.ballot());
        var proposed = jdbc.queryForObject("SELECT DATEADD(hour,2,SYSDATETIMEOFFSET())", OffsetDateTime.class).toInstant();
        var roundRepository = new DrlRoundRepository(jdbc);
        var roundReader = new DrlRoundReader(roundRepository, transactions, access,
                mock(FoundationSyncReadPort.class), students, JSON);
        var deadlines = new DrlRoundChanges(access, new DrlRoundWrites(jdbc), transactions, roundReader, roundRepository);
        var scoped = new CountDownLatch(1);
        var releaseDeadline = new CountDownLatch(1);
        var ownsBallot = new CountDownLatch(1);
        var releaseConfirmation = new CountDownLatch(1);
        var pausedDeadline = new AtomicBoolean();
        var pausedConfirmation = new AtomicBoolean();
        var confirmationSession = new AtomicInteger();
        when(access.checkManagement(anyLong(), any(), anyString())).thenAnswer(call -> {
            if (TransactionSynchronizationManager.isActualTransactionActive() && pausedDeadline.compareAndSet(false, true)) {
                scoped.countDown();
                await(releaseDeadline);
            }
            return AuthorizationDecision.allow();
        });
        when(access.checkDynamic(any(), any(), anyString())).thenAnswer(call -> {
            if ("drl.self.interact".equals(call.getArgument(2)) && TransactionSynchronizationManager.isActualTransactionActive()
                    && pausedConfirmation.compareAndSet(false, true)) {
                confirmationSession.set(jdbc.queryForObject("SELECT @@SPID", Integer.class));
                ownsBallot.countDown();
                await(releaseConfirmation);
            }
            return AuthorizationDecision.allow();
        });
        try (var executor = Executors.newFixedThreadPool(2)) {
            try {
                Future<?> deadline = executor.submit(() -> deadlines.patchDeadline(data.actor(), data.round(), data.ballot(),
                        new DeadlineInput(proposed, "Synthetic confirmation race")));
                assertThat(scoped.await(5, TimeUnit.SECONDS)).isTrue();
                Future<?> confirmation = executor.submit(() -> personal.write(data.leaderIdentity(), data.ballot(), true,
                        () -> data.scores("2.35", null)));
                assertThat(ownsBallot.await(5, TimeUnit.SECONDS)).isTrue();
                releaseDeadline.countDown();
                awaitBlocked(deadline, confirmationSession.get());
                releaseConfirmation.countDown();
                assertAll(
                        () -> confirmation.get(10, TimeUnit.SECONDS),
                        () -> rejectsFuture("DRL_PERSONAL_DEADLINE_CONFLICT", deadline));
            } finally {
                releaseDeadline.countDown();
                releaseConfirmation.countDown();
            }
        }
        assertThat(detail(data).path("selfConfirmed").asBoolean()).isTrue();
        assertThat(detail(data).path("selfTotal").asText()).isEqualTo("2.4");
        assertThat(ballotAudit(data.ballot())).containsExactly("DRL_SELF_CONFIRMED");
    }

    private void waitingSave(DrlClassSqlFixture.Data data, Runnable ownerCommand, Runnable whileWaiting,
                             String expectedError) throws Exception {
        var reached = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        try (var executor = Executors.newSingleThreadExecutor()) {
            Future<?> waiting = executor.submit(() -> service.save(data.leaderIdentity(), data.classRound(), data.ballot(), () -> {
                reached.countDown();
                await(release);
                return data.scores("5", "6");
            }));
            assertThat(reached.await(5, TimeUnit.SECONDS)).isTrue();
            var owner = transactions.getTransaction(new DefaultTransactionDefinition());
            try {
                ownerCommand.run();
                int ownerSession = jdbc.queryForObject("SELECT @@SPID", Integer.class);
                release.countDown();
                awaitBlocked(waiting, ownerSession);
                if (whileWaiting != null) whileWaiting.run();
                transactions.commit(owner);
            } finally {
                release.countDown();
                if (!owner.isCompleted()) transactions.rollback(owner);
            }
            if (expectedError == null) waiting.get(10, TimeUnit.SECONDS);
            else rejectsFuture(expectedError, waiting);
        }
    }

    private void waitingClose(DrlClassSqlFixture.Data data, Runnable changeWhileWaiting,
                              String expectedError) throws Exception {
        var reached = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        try (var executor = Executors.newSingleThreadExecutor()) {
            Future<?> waiting = executor.submit(() -> service.close(data.leaderIdentity(), data.classRound(), () -> {
                reached.countDown();
                await(release);
            }));
            assertThat(reached.await(5, TimeUnit.SECONDS)).isTrue();
            var owner = transactions.getTransaction(new DefaultTransactionDefinition());
            try {
                lockClass(data);
                int ownerSession = jdbc.queryForObject("SELECT @@SPID", Integer.class);
                release.countDown();
                awaitBlocked(waiting, ownerSession);
                changeWhileWaiting.run();
                transactions.commit(owner);
            } finally {
                release.countDown();
                if (!owner.isCompleted()) transactions.rollback(owner);
            }
            if (expectedError == null) waiting.get(10, TimeUnit.SECONDS);
            else rejectsFuture(expectedError, waiting);
        }
    }

    private DrlClassSqlFixture.Data fixture() {
        return DrlClassSqlFixture.create(jdbc, new TransactionTemplate(transactions), true);
    }

    private DrlClassSqlFixture.Data confirmedFixture() {
        var data = fixture();
        confirm(data);
        return data;
    }

    private DrlClassSqlFixture.Data scoredFixture() {
        var data = confirmedFixture();
        service.save(data.leaderIdentity(), data.classRound(), data.ballot(), () -> data.scores("3", "4"));
        return data;
    }

    private static void confirm(DrlClassSqlFixture.Data data) {
        new TransactionTemplate(transactions).executeWithoutResult(tx -> DrlClassSqlFixture.confirm(jdbc, data, data.ballot(), "3", "4"));
    }

    private static void lockClass(DrlClassSqlFixture.Data data) {
        jdbc.queryForObject("SELECT ID FROM dbo.RLDot WITH(HOLDLOCK) WHERE ID=?", Long.class, data.round());
        jdbc.queryForObject("SELECT ID FROM dbo.RLKhoaDot WITH(HOLDLOCK) WHERE ID=?", Long.class, data.facultyRound());
        jdbc.queryForObject("SELECT ID FROM dbo.RLLopDot WITH(XLOCK,HOLDLOCK) WHERE ID=?", Long.class, data.classRound());
    }

    private static void lockScoreRange(DrlClassSqlFixture.Data data) {
        jdbc.queryForList("""
                SELECT BieuMauCTID FROM dbo.RLPhieuDiemCT
                WITH(UPDLOCK,HOLDLOCK,INDEX(UQ_RLPhieuDiemCT_Phieu_TieuChi),FORCESEEK)
                WHERE PhieuID=? ORDER BY BieuMauCTID
                """, Long.class, data.ballot());
    }

    private JsonNode detail(DrlClassSqlFixture.Data data) {
        return tree(service.detail(data.leaderIdentity(), data.classRound(), data.ballot()));
    }

    private static JsonNode tree(Object value) {
        return JSON.valueToTree(value);
    }

    private static String storedTotal(long ballot) {
        return jdbc.queryForObject("SELECT CONVERT(varchar(32),CONVERT(decimal(5,1),SUM(DiemLop))) FROM dbo.RLPhieuDiemCT WHERE PhieuID=?", String.class, ballot);
    }

    private static int snapshotCount(long classRound) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM dbo.RLPhieu WHERE LopDotID=? AND TongDiemLopChot IS NOT NULL", Integer.class, classRound);
    }

    private static List<String> ballotAudit(long ballot) {
        return audit("RLPhieu", ballot);
    }

    private static List<String> classAudit(long classRound) {
        return audit("RLLopDot", classRound);
    }

    private static List<String> audit(String type, long id) {
        return jdbc.queryForList("SELECT hanh_dong FROM dbo.nhat_ky_thao_tac WHERE loai_doi_tuong=? AND doi_tuong_id=? ORDER BY id",
                String.class, type, Long.toString(id));
    }

    private static void rejectsFuture(String code, Future<?> future) throws Exception {
        try {
            future.get(10, TimeUnit.SECONDS);
            throw new AssertionError("Expected the competing command to reject with " + code);
        } catch (ExecutionException failure) {
            var trace = new StringWriter();
            failure.getCause().printStackTrace(new PrintWriter(trace));
            assertThat(failure.getCause()).isInstanceOfSatisfying(DrlProblem.class,
                    error -> assertThat(error.errorCode()).as("Competing SQL command failed:%n%s", trace).isEqualTo(code));
        }
    }

    private static void awaitBlocked(Future<?> future, int ownerSession) throws Exception {
        try (var observerConnection = database.getConnection()) {
            JdbcTemplate observer = DrlSqlTestSupport.jdbc(observerConnection);
            long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (System.nanoTime() < until) {
                if (future.isDone()) {
                    future.get(1, TimeUnit.SECONDS);
                    throw new AssertionError("Competing command finished before the owner committed");
                }
                if (observer.queryForObject("""
                        SELECT COUNT(*) FROM sys.dm_exec_requests
                        WHERE blocking_session_id=? AND database_id=DB_ID() AND wait_type LIKE 'LCK_M_%'
                        """, Integer.class, ownerSession) > 0) return;
                Thread.sleep(20);
            }
            throw new AssertionError("No physical SQL transaction waited on the owner lock");
        }
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(10, TimeUnit.SECONDS)) throw new AssertionError("The controlled payload was not released");
        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            throw new AssertionError(failure);
        }
    }

    private static void waitForSql(String query, long id) {
        long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
        while (jdbc.queryForObject(query, Integer.class, id) == 0) {
            if (System.nanoTime() > until) throw new AssertionError("The SQL deadline did not arrive");
            try {
                Thread.sleep(20);
            } catch (InterruptedException failure) {
                Thread.currentThread().interrupt();
                throw new AssertionError(failure);
            }
        }
    }
}
