package pbl6.ctsv.drl.classroom;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.drl.fixture.DrlTestDatabase;
import pbl6.ctsv.drl.repository.form.DrlFormRepository;
import pbl6.ctsv.drl.repository.personal.DrlPersonalRepository;
import pbl6.ctsv.drl.service.personal.DrlPersonalService;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.AuthorizationDecision;
import pbl6.ctsv.foundation.api.StudentReferenceSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Reproduces the first-insert range-lock race through real personal commands, without child-row seeding. */
@Tag("drl-sql")
class DrlFirstDraftRaceSqlIT {
    private static DataSource database;
    private static JdbcTemplate jdbc;
    private static JdbcTransactionManager transactions;

    @BeforeAll
    static void start() throws Exception {
        database = DrlTestDatabase.migrateFresh();
        jdbc = new JdbcTemplate(database);
        transactions = new JdbcTransactionManager(database);
    }

    @Test
    void firstDraftsForFiftyStudentsInDifferentClassesMustAllCommitWithoutRangeDeadlocks() throws Exception {
        var transaction = new TransactionTemplate(transactions);
        long form = transaction.execute(status -> DrlScoringBenchmarkFixture.form(jdbc));
        var data = DrlScoringBenchmarkFixture.create(jdbc, transaction, form, 50, false);
        var access = mock(FoundationAuthzPort.class);
        when(access.checkDynamic(any(), any(), anyString())).thenReturn(AuthorizationDecision.allow());
        var students = mock(StudentReferenceSource.class);
        when(students.studentIdentities(anySet())).thenReturn(Map.of());
        when(students.classIdentities(anySet())).thenReturn(Map.of());
        when(students.semesterIdentities(anySet())).thenReturn(Map.of());
        var service = new DrlPersonalService(new DrlPersonalRepository(jdbc), new DrlFormRepository(jdbc),
                transactions, access, students);
        var payloadsReady = new CountDownLatch(50);
        var startTransactions = new CountDownLatch(1);
        assertThat(data.drafts()).hasSize(50);
        assertThat(data.drafts().stream().map(DrlScoringBenchmarkFixture.Ballot::classRound).distinct()).hasSize(50);
        assertThat(detailCount(data.round())).isZero();
        try (var executor = Executors.newFixedThreadPool(50)) {
            List<Future<?>> writes = new ArrayList<>();
            try {
                for (var ballot : data.drafts()) {
                    writes.add(executor.submit(() -> service.write(ballot.owner(), ballot.id(), false, () -> {
                        payloadsReady.countDown();
                        await(startTransactions);
                        return data.scores("1.1");
                    })));
                }
                assertThat(payloadsReady.await(30, TimeUnit.SECONDS)).isTrue();
                startTransactions.countDown();
                List<Executable> completions = writes.stream().<Executable>map(write ->
                        () -> write.get(30, TimeUnit.SECONDS)).toList();
                assertAll("Every first draft must commit", completions);
            } finally {
                startTransactions.countDown();
            }
        }
        assertThat(detailCount(data.round())).isEqualTo(800);
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.RLPhieuDiemCT ct JOIN dbo.RLPhieu p ON p.ID=ct.PhieuID
                JOIN dbo.RLLopDot l ON l.ID=p.LopDotID JOIN dbo.RLKhoaDot k ON k.ID=l.KhoaDotID
                WHERE k.DotID=? AND (ct.DiemCN<>1.1 OR ct.DiemCN IS NULL OR ct.DiemLop IS NOT NULL)
                """, Integer.class, data.round())).isZero();
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.nhat_ky_thao_tac a
                JOIN dbo.RLPhieu p ON CONVERT(nvarchar(128),p.ID)=a.doi_tuong_id
                JOIN dbo.RLLopDot l ON l.ID=p.LopDotID JOIN dbo.RLKhoaDot k ON k.ID=l.KhoaDotID
                WHERE k.DotID=? AND a.loai_doi_tuong=N'RLPhieu' AND a.hanh_dong=N'DRL_SELF_DRAFT_SAVED'
                """, Integer.class, data.round())).isEqualTo(50);
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.RLPhieu p JOIN dbo.RLLopDot l ON l.ID=p.LopDotID
                JOIN dbo.RLKhoaDot k ON k.ID=l.KhoaDotID
                WHERE k.DotID=? AND (p.XacNhanSV=1 OR p.XacNhanLop=1 OR p.NgayXNSV IS NOT NULL OR p.NgayXNLop IS NOT NULL)
                """, Integer.class, data.round())).isZero();
        for (var ballot : List.of(data.drafts().getFirst(), data.drafts().getLast())) {
            assertThat(service.detail(ballot.owner(), ballot.id()).draftTotal()).isEqualTo("17.6");
        }
    }

    private static int detailCount(long round) {
        return jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.RLPhieuDiemCT ct JOIN dbo.RLPhieu p ON p.ID=ct.PhieuID
                JOIN dbo.RLLopDot l ON l.ID=p.LopDotID JOIN dbo.RLKhoaDot k ON k.ID=l.KhoaDotID
                WHERE k.DotID=?
                """, Integer.class, round);
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(30, TimeUnit.SECONDS)) throw new AssertionError("First-draft requests were not released");
        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            throw new AssertionError(failure);
        }
    }
}
