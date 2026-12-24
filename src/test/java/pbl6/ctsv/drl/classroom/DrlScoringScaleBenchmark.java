package pbl6.ctsv.drl.classroom;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.drl.classroom.DrlScoringBenchmarkFixture.Ballot;
import pbl6.ctsv.drl.classroom.DrlScoringBenchmarkFixture.Data;
import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.drl.repository.classroom.DrlClassRepository;
import pbl6.ctsv.drl.repository.form.DrlFormRepository;
import pbl6.ctsv.drl.repository.personal.DrlPersonalRepository;
import pbl6.ctsv.drl.service.classroom.DrlClassService;
import pbl6.ctsv.drl.service.personal.DrlPersonalService;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.AuthorizationDecision;
import pbl6.ctsv.foundation.api.StaffReferenceSource;
import pbl6.ctsv.foundation.api.StudentReferenceSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Opt-in committed service/SQL measurements. The PowerShell runner restores the verified backup. */
@Tag("drl-sql")
class DrlScoringScaleBenchmark {
    private static final ObjectMapper JSON = new ObjectMapper().findAndRegisterModules();
    private static final List<Map<String, Object>> RESULTS = new ArrayList<>();
    private static JdbcTemplate jdbc;
    private static TransactionTemplate transaction;
    private static DrlPersonalService personal;
    private static DrlClassService classes;
    private static long form;
    private static Path output;

    @BeforeAll
    static void prepare() throws Exception {
        if (!Boolean.getBoolean("drl.benchmark.commit") || !Boolean.getBoolean("drl.benchmark.backup.verified")) {
            throw new IllegalStateException("Run Drl.Benchmark.ps1 -Scenario Scoring after exclusive access and verified backup");
        }
        DataSource database = DrlScoringBenchmarkValidation.validatedSource();
        jdbc = new JdbcTemplate(database);
        var transactions = new JdbcTransactionManager(database);
        transaction = new TransactionTemplate(transactions);
        var access = mock(FoundationAuthzPort.class);
        when(access.checkDynamic(any(), any(), anyString())).thenReturn(AuthorizationDecision.allow());
        var students = mock(StudentReferenceSource.class);
        when(students.studentIdentities(anySet())).thenReturn(Map.of());
        when(students.classIdentities(anySet())).thenReturn(Map.of());
        when(students.semesterIdentities(anySet())).thenReturn(Map.of());
        var staff = mock(StaffReferenceSource.class);
        when(staff.staffIdentities(anySet())).thenReturn(Map.of());
        var forms = new DrlFormRepository(jdbc);
        personal = new DrlPersonalService(new DrlPersonalRepository(jdbc), forms, transactions, access, students);
        classes = new DrlClassService(new DrlClassRepository(jdbc), forms, transactions, access, students, staff);
        form = transaction.execute(status -> DrlScoringBenchmarkFixture.form(jdbc));
        output = Path.of(System.getProperty("drl.benchmark.output", "target/drl-109-benchmark-measurements.json"));
        Files.createDirectories(output.toAbsolutePath().getParent());
        saveReport();
    }

    @Test
    void measureCommittedScoringAtOneTenAndFiftyWorkers() throws Exception {
        for (int workers : new int[]{1, 10, 50}) {
            for (boolean sameClass : new boolean[]{true, false}) {
                measure(workers, sameClass);
            }
        }
    }

    @Test
    void measureQueuedWritesThatCrossTheServerDeadline() throws Exception {
        for (int workers : new int[]{1, 10, 50}) {
            for (boolean sameClass : new boolean[]{true, false}) {
                Data data = DrlScoringBenchmarkFixture.create(jdbc, transaction, form, workers, sameClass);
                var payloadReached = new CountDownLatch(workers);
                var releasePayload = new CountDownLatch(1);
                try (var coordinator = Executors.newSingleThreadExecutor()) {
                    var holder = coordinator.submit(() -> {
                        try {
                            if (!payloadReached.await(30, TimeUnit.SECONDS)) {
                                throw new IllegalStateException("Benchmark writers did not finish their preliminary checks");
                            }
                            transaction.executeWithoutResult(status -> {
                                jdbc.queryForObject("SELECT ID FROM dbo.RLDot WITH(XLOCK,HOLDLOCK) WHERE ID=?",
                                        Long.class, data.round());
                                jdbc.update("UPDATE dbo.RLDot SET KetThucSV=DATEADD(second,2,SYSDATETIMEOFFSET()) WHERE ID=?",
                                        data.round());
                                releasePayload.countDown();
                                long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
                                while (System.nanoTime() < until) {
                                    long remaining = jdbc.queryForObject("""
                                            SELECT DATEDIFF_BIG(millisecond,SYSDATETIMEOFFSET(),KetThucSV)
                                            FROM dbo.RLDot WHERE ID=?
                                            """, Long.class, data.round());
                                    if (remaining < -50) {
                                        return;
                                    }
                                    try {
                                        Thread.sleep(25);
                                    } catch (InterruptedException interrupted) {
                                        Thread.currentThread().interrupt();
                                        throw new IllegalStateException("Deadline benchmark holder interrupted", interrupted);
                                    }
                                }
                                throw new IllegalStateException("SQL server deadline did not pass within the controlled wait");
                            });
                        } finally {
                            releasePayload.countDown();
                        }
                        return null;
                    });
                    try {
                        run(data, workers, sameClass ? "SAME_CLASS" : "DIFFERENT_CLASSES", "SELF_WAIT_PAST_DEADLINE",
                                tasks(data.drafts(), ballot -> personal.write(ballot.owner(), ballot.id(), false, () -> {
                                    payloadReached.countDown();
                                    try {
                                        if (!releasePayload.await(30, TimeUnit.SECONDS)) {
                                            throw new IllegalStateException("Deadline benchmark payload wait timed out");
                                        }
                                    } catch (InterruptedException interrupted) {
                                        Thread.currentThread().interrupt();
                                        throw new IllegalStateException("Deadline benchmark payload interrupted", interrupted);
                                    }
                                    return data.scores("1.15");
                                })), Map.of("ACTION_FORBIDDEN_IN_STATE", workers));
                    } finally {
                        releasePayload.countDown();
                        holder.get(30, TimeUnit.SECONDS);
                    }
                }
                assertThat(detailCount(data.round())).isZero();
            }
        }
    }

    private static void measure(int workers, boolean sameClass) throws Exception {
        int samples = Math.max(20, workers);
        Data data = DrlScoringBenchmarkFixture.create(jdbc, transaction, form, samples, sameClass);
        assertThat(data.criteria()).hasSize(16);
        String topology = sameClass ? "SAME_CLASS" : "DIFFERENT_CLASSES";

        run(data, workers, topology, "SELF_FIRST_DRAFT", tasks(data.drafts(), ballot ->
                personal.write(ballot.owner(), ballot.id(), false, () -> data.scores("1.15"))), Map.of());
        assertDetails(data.drafts(), "19.2", null, false);
        run(data, workers, topology, "SELF_REPLACE_DRAFT", tasks(data.drafts(), ballot ->
                personal.write(ballot.owner(), ballot.id(), false, () -> data.scores("2.05"))), Map.of());
        assertDetails(data.drafts(), "33.6", null, false);

        var twoTabs = new ArrayList<Callable<Void>>();
        for (Ballot ballot : data.drafts()) {
            twoTabs.add(command(() -> personal.write(ballot.owner(), ballot.id(), false, () -> data.scores("1.15"))));
            twoTabs.add(command(() -> personal.write(ballot.owner(), ballot.id(), false, () -> data.scores("2.05"))));
        }
        run(data, workers, topology, "SELF_TWO_TAB_REPLACE", twoTabs, Map.of());
        for (Ballot ballot : data.drafts()) {
            assertThat(total(ballot.id(), "DiemCN")).isIn("19.2", "33.6");
        }
        run(data, workers, topology, "SELF_CONFIRM_SAVED", tasks(data.drafts(), ballot ->
                personal.write(ballot.owner(), ballot.id(), true, () -> data.scores("2.35"))), Map.of());
        assertDetails(data.drafts(), "38.4", null, true);

        run(data, workers, topology, "SELF_FIRST_DIRECT_CONFIRM", tasks(data.direct(), ballot ->
                personal.write(ballot.owner(), ballot.id(), true, () -> data.scores(null))), Map.of());
        assertDetails(data.direct(), "0.0", null, true);

        var confirmations = new ArrayList<Callable<Void>>();
        for (Ballot ballot : data.duplicateConfirmations()) {
            confirmations.add(command(() -> personal.write(ballot.owner(), ballot.id(), true, () -> data.scores("1.25"))));
            confirmations.add(command(() -> personal.write(ballot.owner(), ballot.id(), true, () -> data.scores("1.25"))));
        }
        run(data, workers, topology, "SELF_TWO_TAB_CONFIRM", confirmations,
                Map.of("DRL_INDIVIDUAL_SCORE_CONFIRMED", samples));
        assertDetails(data.duplicateConfirmations(), "20.8", null, true);

        // Preserve a real private draft on each class's unconfirmed ballot before it expires.
        for (Ballot ballot : data.unconfirmed()) {
            personal.write(ballot.owner(), ballot.id(), false, () -> data.scores("0.5"));
        }
        DrlScoringBenchmarkFixture.enterClassWindow(jdbc, data.round());
        run(data, workers, topology, "CLASS_FIRST_SAVE", tasks(data.scored(), ballot ->
                classes.save(ballot.leader(), ballot.classRound(), ballot.id(), () -> data.scores("3.15"))), Map.of());
        assertDetails(data.drafts(), "38.4", "51.2", true);
        assertDetails(data.direct(), "0.0", "51.2", true);
        assertDetails(data.duplicateConfirmations(), "20.8", "51.2", true);
        run(data, workers, topology, "CLASS_REPLACE_SAVE", tasks(data.scored(), ballot ->
                classes.save(ballot.leader(), ballot.classRound(), ballot.id(), () -> data.scores("2.25"))), Map.of());
        assertDetails(data.drafts(), "38.4", "36.8", true);
        assertDetails(data.direct(), "0.0", "36.8", true);
        assertDetails(data.duplicateConfirmations(), "20.8", "36.8", true);
        int beforeClosure = detailCount(data.round());
        boolean competingClosure = sameClass && workers > 1;
        List<Ballot> closingRequests = competingClosure
                ? Collections.nCopies(workers, data.classLeaders().getFirst()) : data.classLeaders();
        Map<String, Integer> closeRejections = competingClosure
                ? Map.of("DRL_CLASS_RESULT_LOCKED", workers - 1) : Map.of();
        var closeReady = new CountDownLatch(competingClosure ? workers : 0);
        Runnable closePayloadCheck = () -> {
            closeReady.countDown();
            try {
                if (!closeReady.await(30, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("Competing class closures did not finish their preliminary checks");
                }
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Competing class closure interrupted", interrupted);
            }
        };
        run(data, workers, topology, competingClosure ? "CLASS_CLOSE_SAME_CLASS_CONTENTION" : "CLASS_CLOSE",
                tasks(closingRequests, ballot -> classes.close(ballot.leader(), ballot.classRound(), closePayloadCheck)),
                closeRejections);
        assertThat(detailCount(data.round())).isEqualTo(beforeClosure);
        for (Ballot ballot : data.scored()) {
            assertThat(jdbc.queryForMap("SELECT TongDiemLopChot AS score,NguonDiemLopChot AS source FROM dbo.RLPhieu WHERE ID=?",
                    ballot.id())).containsEntry("score", new BigDecimal("36.80")).containsEntry("source", "LT_CHAM");
        }
        for (Ballot ballot : data.unconfirmed()) {
            assertThat(total(ballot.id(), "DiemCN")).isEqualTo("8.0");
            var row = jdbc.queryForMap("""
                    SELECT XacNhanSV,NgayXNSV,XacNhanLop,NgayXNLop,TongDiemLopChot,NguonDiemLopChot
                    FROM dbo.RLPhieu WHERE ID=?
                    """, ballot.id());
            assertThat(row).containsEntry("XacNhanSV", false).containsEntry("XacNhanLop", false)
                    .containsEntry("NgayXNSV", null).containsEntry("NgayXNLop", null)
                    .containsEntry("TongDiemLopChot", new BigDecimal("0.00"))
                    .containsEntry("NguonDiemLopChot", "KHONG_TU_DANH_GIA");
        }
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.nhat_ky_thao_tac audit JOIN dbo.RLLopDot l
                    ON audit.doi_tuong_id=CONVERT(nvarchar(128),l.ID)
                JOIN dbo.RLKhoaDot k ON k.ID=l.KhoaDotID
                WHERE k.DotID=? AND audit.loai_doi_tuong=N'RLLopDot' AND audit.hanh_dong=N'RL_CHOT_LOP'
                """, Integer.class, data.round())).isEqualTo(data.classLeaders().size());
        // Per scored cohort: seven personal commits and six class saves; one private draft and one close per class.
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.nhat_ky_thao_tac audit
                WHERE (audit.loai_doi_tuong=N'RLPhieu' AND EXISTS (
                    SELECT 1 FROM dbo.RLPhieu p JOIN dbo.RLLopDot l ON l.ID=p.LopDotID
                    JOIN dbo.RLKhoaDot k ON k.ID=l.KhoaDotID
                    WHERE k.DotID=? AND audit.doi_tuong_id=CONVERT(nvarchar(128),p.ID)))
                   OR (audit.loai_doi_tuong=N'RLLopDot' AND EXISTS (
                    SELECT 1 FROM dbo.RLLopDot l JOIN dbo.RLKhoaDot k ON k.ID=l.KhoaDotID
                    WHERE k.DotID=? AND audit.doi_tuong_id=CONVERT(nvarchar(128),l.ID)))
                """, Integer.class, data.round(), data.round()))
                .isEqualTo(13 * samples + 2 * data.classLeaders().size());
    }

    @FunctionalInterface
    private interface BallotCommand {
        void execute(Ballot ballot);
    }

    private static List<Callable<Void>> tasks(List<Ballot> ballots, BallotCommand action) {
        return ballots.stream().map(ballot -> command(() -> action.execute(ballot))).toList();
    }

    private static Callable<Void> command(Runnable action) {
        return () -> {
            action.run();
            return null;
        };
    }

    private record Sample(double milliseconds, String outcome, Integer sqlError, String failure) {}

    private static void run(Data data, int workers, String topology, String operation,
                            List<Callable<Void>> commands, Map<String, Integer> expectedRejections) throws Exception {
        var startGate = new CountDownLatch(1);
        int activeWorkers = Math.min(workers, commands.size());
        var ready = new CountDownLatch(activeWorkers);
        var samples = Collections.synchronizedList(new ArrayList<Sample>());
        Map<String, Long> outcomes = new LinkedHashMap<>();
        var waits = new WaitMonitor(jdbc);
        int detailRowsBefore = detailCount(data.round());
        long started = System.nanoTime();
        try (var pool = Executors.newFixedThreadPool(activeWorkers)) {
            var futures = commands.stream().map(command -> pool.submit(() -> {
                ready.countDown();
                if (!startGate.await(30, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("Benchmark worker start timeout");
                }
                long callStarted = System.nanoTime();
                String outcome = "COMMITTED";
                Integer sqlError = null;
                String failure = null;
                Exception rejected = null;
                try {
                    command.call();
                } catch (DrlProblem problem) {
                    outcome = problem.errorCode();
                    sqlError = sqlError(problem);
                    failure = problem.getMessage();
                    rejected = problem;
                } catch (Exception error) {
                    outcome = error.getClass().getSimpleName();
                    sqlError = sqlError(error);
                    failure = error.getMessage();
                    rejected = error;
                }
                samples.add(new Sample((System.nanoTime() - callStarted) / 1_000_000.0, outcome, sqlError, failure));
                if (rejected != null && !expectedRejections.containsKey(outcome)) {
                    rejected.printStackTrace(System.err);
                }
                return null;
            })).toList();
            assertThat(ready.await(30, TimeUnit.SECONDS)).isTrue();
            waits.start();
            startGate.countDown();
            for (var future : futures) {
                future.get(120, TimeUnit.SECONDS);
            }
        } finally {
            startGate.countDown();
            try {
                waits.close();
            } finally {
                for (Sample sample : samples) {
                    outcomes.merge(sample.outcome(), 1L, Long::sum);
                }
                var result = new LinkedHashMap<String, Object>();
                result.put("workers", workers);
                result.put("activeWorkers", activeWorkers);
                result.put("topology", topology);
                result.put("operation", operation);
                result.put("payloadSynchronization", "CLASS_CLOSE_SAME_CLASS_CONTENTION".equals(operation)
                        ? "Every closing request completes preliminary checks before any starts its write transaction."
                        : "SELF_WAIT_PAST_DEADLINE".equals(operation)
                        ? "Writers wait outside their transaction while the coordinator holds the round past its server deadline."
                        : "None beyond the concurrent service-entry start gate.");
                result.put("roundId", data.round());
                result.put("classCount", data.classLeaders().size());
                result.put("ballotCount", data.scored().size() + data.unconfirmed().size());
                result.put("criteriaPerBallot", 16);
                result.put("samples", samples.size());
                result.put("outcomes", outcomes);
                result.put("committedRequests", outcomes.getOrDefault("COMMITTED", 0L));
                result.put("expectedRejections", expectedRejections);
                result.put("expectedRejectedRequests", outcomes.entrySet().stream()
                        .filter(entry -> expectedRejections.containsKey(entry.getKey())).mapToLong(Map.Entry::getValue).sum());
                result.put("unexpectedRejectedRequests", outcomes.entrySet().stream()
                        .filter(entry -> !"COMMITTED".equals(entry.getKey()) && !expectedRejections.containsKey(entry.getKey()))
                        .mapToLong(Map.Entry::getValue).sum());
                result.put("failureExamples", samples.stream().filter(sample -> sample.failure() != null)
                        .map(Sample::failure).distinct().limit(5).toList());
                result.put("wallMs", (System.nanoTime() - started) / 1_000_000.0);
                result.put("detailRowsBefore", detailRowsBefore);
                try {
                    int detailRowsAfter = detailCount(data.round());
                    result.put("detailRowsAfter", detailRowsAfter);
                    result.put("detailRowsCreated", detailRowsAfter - detailRowsBefore);
                } catch (RuntimeException failure) {
                    result.put("detailCountError", failure.getMessage());
                }
                result.put("allLatency", latency(samples));
                result.put("committedLatency", latency(samples.stream().filter(sample -> "COMMITTED".equals(sample.outcome())).toList()));
                result.put("observedLockWaits", waits.evidence());
                result.put("deadlocks", samples.stream().filter(sample -> Integer.valueOf(1205).equals(sample.sqlError())).count());
                result.put("sqlTimeouts", samples.stream().filter(sample -> Integer.valueOf(-2).equals(sample.sqlError())
                        || Integer.valueOf(1222).equals(sample.sqlError())).count());
                RESULTS.add(result);
                saveReport();
                System.out.printf("DRL109-BENCH workers=%d topology=%s operation=%s samples=%d committed=%d outcomes=%s%n",
                        workers, topology, operation, samples.size(), outcomes.getOrDefault("COMMITTED", 0L), outcomes);
            }
        }
        assertThat(samples).hasSize(commands.size());
        var rejected = new LinkedHashMap<>(outcomes);
        rejected.remove("COMMITTED");
        assertThat(rejected).isEqualTo(expectedRejections.entrySet().stream().collect(
                java.util.stream.Collectors.toMap(Map.Entry::getKey, entry -> entry.getValue().longValue())));
        assertThat(outcomes.getOrDefault("COMMITTED", 0L))
                .isEqualTo(commands.size() - expectedRejections.values().stream().mapToInt(Integer::intValue).sum());
        assertThat(waits.errors).isEmpty();
    }

    private static Map<String, Object> latency(List<Sample> samples) {
        var result = new LinkedHashMap<String, Object>();
        result.put("count", samples.size());
        if (samples.isEmpty()) {
            return result;
        }
        var sorted = samples.stream().mapToDouble(Sample::milliseconds).sorted().toArray();
        result.put("minMs", sorted[0]);
        result.put("meanMs", java.util.Arrays.stream(sorted).average().orElseThrow());
        result.put("p50Ms", sorted[(int) Math.ceil(sorted.length * .50) - 1]);
        result.put("p95Ms", sorted.length >= 20 ? sorted[(int) Math.ceil(sorted.length * .95) - 1] : null);
        result.put("maxMs", sorted[sorted.length - 1]);
        return result;
    }

    private static void assertDetails(List<Ballot> ballots, String selfTotal, String classTotal, boolean confirmed) {
        for (Ballot ballot : ballots) {
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.RLPhieuDiemCT WHERE PhieuID=?", Integer.class,
                    ballot.id())).isEqualTo(16);
            assertThat(total(ballot.id(), "DiemCN")).isEqualTo(selfTotal);
            assertThat(total(ballot.id(), "DiemLop")).isEqualTo(classTotal);
            var flags = jdbc.queryForMap("SELECT XacNhanSV,NgayXNSV,XacNhanLop,NgayXNLop FROM dbo.RLPhieu WHERE ID=?",
                    ballot.id());
            assertThat(flags).containsEntry("XacNhanSV", confirmed).containsEntry("XacNhanLop", classTotal != null);
            assertThat(flags.get("NgayXNSV") != null).isEqualTo(confirmed);
            assertThat(flags.get("NgayXNLop") != null).isEqualTo(classTotal != null);
        }
    }

    private static int detailCount(long round) {
        return jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.RLPhieuDiemCT ct JOIN dbo.RLPhieu p ON p.ID=ct.PhieuID
                JOIN dbo.RLLopDot l ON l.ID=p.LopDotID JOIN dbo.RLKhoaDot k ON k.ID=l.KhoaDotID WHERE k.DotID=?
                """, Integer.class, round);
    }

    private static String total(long ballot, String column) {
        if (!List.of("DiemCN", "DiemLop").contains(column)) {
            throw new IllegalArgumentException("Unexpected score column");
        }
        var value = jdbc.queryForObject("SELECT SUM(" + column + ") FROM dbo.RLPhieuDiemCT WHERE PhieuID=?",
                BigDecimal.class, ballot);
        return value == null ? null : value.setScale(1).toPlainString();
    }

    private static Integer sqlError(Throwable failure) {
        Integer first = null;
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof java.sql.SQLTimeoutException || cause instanceof java.net.SocketTimeoutException) {
                return -2;
            }
            if (cause instanceof java.sql.SQLException sql) {
                for (var entry = sql; entry != null; entry = entry.getNextException()) {
                    int code = entry.getErrorCode();
                    if (code == 1205 || code == -2 || code == 1222) {
                        return code;
                    }
                    if ("HYT00".equals(entry.getSQLState()) || "HYT01".equals(entry.getSQLState())) {
                        return -2;
                    }
                    if (first == null || first == 0) {
                        first = code;
                    }
                }
            }
        }
        return first;
    }

    private static void saveReport() throws Exception {
        JSON.writerWithDefaultPrettyPrinter().writeValue(output.toFile(), Map.of(
                "capturedAt", Instant.now().toString(), "database", "DEV2022/ctsv_drl_fresh_test",
                "data", "SYNTHETIC",
                "real", List.of("Service", "Repository", "Scoring", "SQL Server", "Transaction", "Audit"),
                "mock", List.of("FoundationAuthzPort", "StudentReferenceSource", "StaffReferenceSource"),
                "measurement", "Service entry to return after commit. Excludes HTTP, fixture seeding and assertions.",
                "connections", "SimpleDriverDataSource, physical JDBC connections; no HTTP server connection pool.",
                "lockWaitSamplingMs", 50, "results", RESULTS));
    }

    private static final class WaitMonitor implements AutoCloseable {
        private final JdbcTemplate monitor;
        private final Map<String, Long> types = new ConcurrentHashMap<>();
        private final List<String> errors = Collections.synchronizedList(new ArrayList<>());
        private final java.util.concurrent.ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor();
        private int samples;
        private int peakBlocked;
        private long maxWait;

        WaitMonitor(JdbcTemplate jdbc) {
            monitor = new JdbcTemplate(jdbc.getDataSource());
        }

        void start() {
            executor.scheduleAtFixedRate(() -> {
                try {
                    for (var row : monitor.queryForList("""
                            SELECT wait_type AS kind,COUNT(*) AS blocked,MAX(wait_time) AS max_wait
                            FROM sys.dm_exec_requests WHERE database_id=DB_ID() AND session_id<>@@SPID
                              AND wait_type LIKE 'LCK_M_%' GROUP BY wait_type
                            """)) {
                        samples++;
                        int blocked = ((Number) row.get("blocked")).intValue();
                        peakBlocked = Math.max(peakBlocked, blocked);
                        maxWait = Math.max(maxWait, ((Number) row.get("max_wait")).longValue());
                        types.merge((String) row.get("kind"), (long) blocked, Long::sum);
                    }
                } catch (RuntimeException failure) {
                    errors.add(failure.getClass().getSimpleName());
                }
            }, 0, 50, TimeUnit.MILLISECONDS);
        }

        Map<String, Object> evidence() {
            return Map.of("blockedSamples", samples, "peakBlockedRequestsByType", peakBlocked,
                    "maxObservedWaitMs", maxWait, "requestSamplesByWaitType", Map.copyOf(types),
                    "samplingErrors", List.copyOf(errors));
        }

        @Override
        public void close() throws InterruptedException {
            executor.shutdown();
            if (!executor.awaitTermination(10, TimeUnit.SECONDS)) {
                executor.shutdownNow();
                throw new IllegalStateException("Lock wait sampler did not stop");
            }
        }
    }
}
