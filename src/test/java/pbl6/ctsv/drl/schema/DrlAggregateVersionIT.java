package pbl6.ctsv.drl.schema;

import org.junit.jupiter.api.Tag;
import pbl6.ctsv.drl.fixture.DrlDossierFixture;
import pbl6.ctsv.drl.fixture.DrlTestDatabase;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.SharedEntityManagerCreator;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.drl.config.DrlPhysicalNamingStrategy;
import pbl6.ctsv.drl.entity.RlPhieu;
import pbl6.ctsv.drl.repository.DrlRepository;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("drl-sql")
class DrlAggregateVersionIT {
    private static DataSource source;

    @BeforeAll
    static void migrate() throws Exception {
        source = DrlTestDatabase.migrateFresh();
    }

    @Test
    void initializesEveryRootVersionAndDeletesOnlyTheCompanionOnMeetingRemoval() throws Exception {
        withClass((jdbc, data, connection) -> {
            assertThat(roundVersion(jdbc, data.round())).hasSize(8);
            assertThat(facultyVersion(jdbc, data.facultyRound())).hasSize(8);
            assertThat(classVersion(jdbc, data.root())).hasSize(8);
            assertThat(ballotVersion(jdbc, data.first())).hasSize(8);
            assertThat(meetingVersion(jdbc, data.meeting())).hasSize(8);

            byte[] previousClass = classVersion(jdbc, data.root());
            assertThat(jdbc.update("DELETE dbo.RLHopLop WHERE ID = ?", data.meeting())).isOne();
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.RLHopLopPhienBan WHERE HopLopID = ?",
                    Integer.class, data.meeting())).isZero();
            assertThat(classVersion(jdbc, data.root())).isNotEqualTo(previousClass);
        });
    }

    @Test
    void multiballotScoreWriteInvalidatesOnlyTheAffectedBallotTokensAndRollsBack() throws Exception {
        withClass((jdbc, data, connection) -> {
            byte[] round = roundVersion(jdbc, data.round());
            byte[] faculty = facultyVersion(jdbc, data.facultyRound());
            byte[] classroom = classVersion(jdbc, data.root());
            byte[] meeting = meetingVersion(jdbc, data.meeting());
            byte[] first = ballotVersion(jdbc, data.first());
            byte[] second = ballotVersion(jdbc, data.second());
            var beforeScores = connection.setSavepoint();

            assertThat(jdbc.update("""
                    INSERT dbo.RLPhieuDiemCT (PhieuID, BieuMauCTID, DiemCN)
                    VALUES (?, ?, 1), (?, ?, 2)
                    """, data.first(), data.criterion(), data.second(), data.criterion())).isEqualTo(2);
            assertThat(ballotVersion(jdbc, data.first())).isNotEqualTo(first);
            assertThat(ballotVersion(jdbc, data.second())).isNotEqualTo(second);
            assertThat(jdbc.update("""
                    UPDATE dbo.RLPhieuPhienBan SET LanGhi = LanGhi + 1 WHERE PhieuID = ? AND PhienBan = ?
                    """, data.first(), first)).isZero();
            assertThat(roundVersion(jdbc, data.round())).isEqualTo(round);
            assertThat(facultyVersion(jdbc, data.facultyRound())).isEqualTo(faculty);
            assertThat(classVersion(jdbc, data.root())).isEqualTo(classroom);
            assertThat(meetingVersion(jdbc, data.meeting())).isEqualTo(meeting);

            connection.rollback(beforeScores);
            assertThat(ballotVersion(jdbc, data.first())).isEqualTo(first);
            assertThat(ballotVersion(jdbc, data.second())).isEqualTo(second);
        });
    }

    @Test
    void attendanceDistinguishesZeroFromNullButIgnoresANoopForClassAndMeeting() throws Exception {
        withClass((jdbc, data, connection) -> {
            byte[] round = roundVersion(jdbc, data.round());
            byte[] classroom = classVersion(jdbc, data.root());
            byte[] meeting = meetingVersion(jdbc, data.meeting());

            assertThat(jdbc.update("UPDATE dbo.RLPhieu SET ThamDuHop = NULL WHERE ID = ?", data.second())).isOne();
            byte[] currentClass = classVersion(jdbc, data.root());
            byte[] currentMeeting = meetingVersion(jdbc, data.meeting());
            assertThat(currentClass).isNotEqualTo(classroom);
            assertThat(currentMeeting).isNotEqualTo(meeting);

            assertThat(jdbc.update("UPDATE dbo.RLPhieu SET ThamDuHop = NULL WHERE ID = ?", data.second())).isOne();
            assertThat(classVersion(jdbc, data.root())).isEqualTo(currentClass);
            assertThat(meetingVersion(jdbc, data.meeting())).isEqualTo(currentMeeting);
            assertThat(roundVersion(jdbc, data.round())).isEqualTo(round);
        });
    }

    @Test
    void movingMeetingInvalidatesBothClassTokensWithoutChangingRoundMembership() throws Exception {
        withClass((jdbc, data, connection) -> {
            long destination = DrlDossierFixture.anotherRoot(jdbc, data);
            byte[] round = roundVersion(jdbc, data.round());
            byte[] faculty = facultyVersion(jdbc, data.facultyRound());
            byte[] originalClass = classVersion(jdbc, data.root());
            byte[] destinationClass = classVersion(jdbc, destination);
            byte[] meeting = meetingVersion(jdbc, data.meeting());

            assertThat(jdbc.update("UPDATE dbo.RLHopLop SET LopDotID = ? WHERE ID = ?",
                    destination, data.meeting())).isOne();
            assertThat(classVersion(jdbc, data.root())).isNotEqualTo(originalClass);
            assertThat(classVersion(jdbc, destination)).isNotEqualTo(destinationClass);
            assertThat(meetingVersion(jdbc, data.meeting())).isNotEqualTo(meeting);
            assertThat(roundVersion(jdbc, data.round())).isEqualTo(round);
            assertThat(facultyVersion(jdbc, data.facultyRound())).isEqualTo(faculty);
        });
    }

    @Test
    void sessionRowLimitDoesNotSkipTheSecondClassWhenMovingOneMeeting() throws Exception {
        withClass((jdbc, data, connection) -> {
            long destination = DrlDossierFixture.anotherRoot(jdbc, data);
            byte[] originalClass = classVersion(jdbc, data.root());
            byte[] destinationClass = classVersion(jdbc, destination);

            jdbc.execute("SET ROWCOUNT 1");
            try {
                jdbc.update("UPDATE dbo.RLHopLop SET LopDotID = ? WHERE ID = ?", destination, data.meeting());
            } finally {
                jdbc.execute("SET ROWCOUNT 0");
            }

            assertThat(classVersion(jdbc, data.root())).isNotEqualTo(originalClass);
            assertThat(classVersion(jdbc, destination)).isNotEqualTo(destinationClass);
        });
    }

    @Test
    @Timeout(35)
    void concurrentDeadlineEditorsCanOnlyWriteOnceAndReloadTheManagedBallotAfterWaiting() throws Exception {
        DrlDossierFixture.ClassData data;
        try (var setup = source.getConnection()) {
            setup.setAutoCommit(false);
            var jdbc = jdbc(setup);
            data = DrlDossierFixture.createWithRevision(jdbc);
            jdbc.update("UPDATE dbo.RLDot SET TrangThai = 1 WHERE ID = ?", data.round());
            setup.commit();
        }

        var observer = new JdbcTemplate(source);
        byte[] sharedToken = ballotVersion(observer, data.first());
        var factory = new LocalContainerEntityManagerFactoryBean();
        factory.setDataSource(source);
        factory.setPackagesToScan("pbl6.ctsv.drl.entity");
        factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
        factory.setJpaPropertyMap(Map.of("hibernate.physical_naming_strategy", new DrlPhysicalNamingStrategy()));
        factory.afterPropertiesSet();

        var loserMayLock = new CompletableFuture<Void>();
        try (var winner = source.getConnection(); var worker = Executors.newSingleThreadExecutor()) {
            winner.setAutoCommit(false);
            var winningSql = jdbc(winner);
            var transactionManager = new JpaTransactionManager(factory.getObject());
            var losingSql = new JdbcTemplate(source);
            var repo = new DrlRepository(SharedEntityManagerCreator.createSharedEntityManager(factory.getObject()), losingSql);
            var loserSession = new CompletableFuture<Integer>();
            var loss = worker.submit(() -> new TransactionTemplate(transactionManager).execute(status -> {
                status.setRollbackOnly();
                losingSql.execute("SET LOCK_TIMEOUT 10000");
                var cachedBallot = repo.find(RlPhieu.class, data.first()).orElseThrow();
                assertThat(cachedBallot.getHanGiaHanSv()).isNull();
                loserSession.complete(losingSql.queryForObject("SELECT @@SPID", Integer.class));

                loserMayLock.orTimeout(10, TimeUnit.SECONDS).join();
                lockRound(losingSql, data.round());
                assertThat(repo.lockLopDot(data.root())).isPresent();
                lockBallot(losingSql, data.first());
                assertThat(cachedBallot.getHanGiaHanSv()).isNull();
                repo.refresh(cachedBallot);
                assertThat(cachedBallot.getHanGiaHanSv()).isNotNull();
                byte[] tokenAfterWaiting = ballotVersion(losingSql, data.first());
                int changed = grantDeadline(losingSql, data, sharedToken, -1);
                assertThat(ballotVersion(losingSql, data.first())).isEqualTo(tokenAfterWaiting);
                assertThat(minutesBeforeClassEnd(losingSql, data)).isEqualTo(120);
                return changed;
            }));

            try {
                int waiter = loserSession.get(10, TimeUnit.SECONDS);
                lockRound(winningSql, data.round());
                winningSql.queryForObject("SELECT ID FROM dbo.RLLopDot WITH (UPDLOCK, HOLDLOCK) WHERE ID = ?",
                        Long.class, data.root());
                lockBallot(winningSql, data.first());
                assertThat(grantDeadline(winningSql, data, sharedToken, -2)).isOne();
                byte[] committedVersion = ballotVersion(winningSql, data.first());
                loserMayLock.complete(null);
                awaitSqlBlock(observer, waiter, winningSql.queryForObject("SELECT @@SPID", Integer.class));
                winner.commit();

                assertThat(loss.get(10, TimeUnit.SECONDS)).isZero();
                assertThat(ballotVersion(observer, data.first())).isEqualTo(committedVersion).isNotEqualTo(sharedToken);
                assertThat(minutesBeforeClassEnd(observer, data)).isEqualTo(120);
            } finally {
                loserMayLock.complete(null);
                winner.rollback();
            }
        } finally {
            factory.destroy();
        }
    }

    @Test
    @Timeout(25)
    void meetingsInDifferentClassesAdvanceTheirOwnClassVersionsWithTheOtherClassLocked() throws Exception {
        var rows = prepareDifferentFaculties();
        var observer = new JdbcTemplate(source);
        byte[] originalRound = roundVersion(observer, rows.first().round());
        byte[] originalFirst = classVersion(observer, rows.first().root());
        byte[] originalSecond = classVersion(observer, rows.secondClass());

        try (var first = source.getConnection(); var second = source.getConnection()) {
            first.setAutoCommit(false);
            second.setAutoCommit(false);
            var firstSql = jdbc(first);
            var secondSql = jdbc(second);
            firstSql.execute("SET LOCK_TIMEOUT 7000");
            secondSql.execute("SET LOCK_TIMEOUT 7000");
            try {
                lockRound(firstSql, rows.first().round());
                lockRound(secondSql, rows.first().round());
                long firstClass = rows.first().root();
                firstSql.queryForObject("SELECT ID FROM dbo.RLLopDot WITH (UPDLOCK, HOLDLOCK) WHERE ID = ?",
                        Long.class, firstClass);
                secondSql.queryForObject("SELECT ID FROM dbo.RLLopDot WITH (UPDLOCK, HOLDLOCK) WHERE ID = ?",
                        Long.class, rows.secondClass());
                String cas = """
                        UPDATE dbo.RLLopDotPhienBan SET LanGhi = LanGhi + 1 WHERE LopDotID = ? AND PhienBan = ?
                        """;
                assertThat(firstSql.update(cas, firstClass, originalFirst)).isOne();
                byte[] firstAfterCas = classVersion(firstSql, firstClass);
                assertThat(firstSql.update("UPDATE dbo.RLHopLop SET NoiDung = N'First edit' WHERE ID = ?",
                        rows.first().meeting())).isOne();
                assertThat(secondSql.update(cas, rows.secondClass(), originalSecond)).isOne();
                byte[] secondAfterCas = classVersion(secondSql, rows.secondClass());
                assertThat(secondSql.update("UPDATE dbo.RLHopLop SET NoiDung = N'Second edit' WHERE ID = ?",
                        rows.secondMeeting())).isOne();
                assertThat(classVersion(firstSql, firstClass)).isNotEqualTo(firstAfterCas);
                assertThat(classVersion(secondSql, rows.secondClass())).isNotEqualTo(secondAfterCas);
                assertThat(roundVersion(secondSql, rows.first().round())).isEqualTo(originalRound);
            } finally {
                second.rollback();
                first.rollback();
            }
        }
        assertThat(classVersion(observer, rows.first().root())).isEqualTo(originalFirst);
        assertThat(classVersion(observer, rows.secondClass())).isEqualTo(originalSecond);
    }

    @Test
    @Timeout(25)
    void updatingOneFacultyCanBeUncommittedWhileAnIndependentFacultyUsesItsOriginalToken() throws Exception {
        var rows = prepareDifferentFaculties();
        var observer = new JdbcTemplate(source);
        byte[] originalRound = roundVersion(observer, rows.first().round());
        long firstFaculty = rows.first().facultyRound();
        byte[] originalFirst = facultyVersion(observer, firstFaculty);
        byte[] originalSecond = facultyVersion(observer, rows.secondFaculty());

        try (var first = source.getConnection(); var second = source.getConnection()) {
            first.setAutoCommit(false);
            second.setAutoCommit(false);
            var firstSql = jdbc(first);
            var secondSql = jdbc(second);
            firstSql.execute("SET LOCK_TIMEOUT 7000");
            secondSql.execute("SET LOCK_TIMEOUT 7000");
            try {
                lockRound(firstSql, rows.first().round());
                lockRound(secondSql, rows.first().round());
                firstSql.queryForObject("SELECT ID FROM dbo.RLKhoaDot WITH (UPDLOCK, HOLDLOCK) WHERE ID = ?",
                        Long.class, firstFaculty);
                secondSql.queryForObject("SELECT ID FROM dbo.RLKhoaDot WITH (UPDLOCK, HOLDLOCK) WHERE ID = ?",
                        Long.class, rows.secondFaculty());
                String cas = """
                        UPDATE dbo.RLKhoaDotPhienBan SET LanGhi = LanGhi + 1 WHERE KhoaDotID = ? AND PhienBan = ?
                        """;
                assertThat(firstSql.update(cas, firstFaculty, originalFirst)).isOne();
                assertThat(firstSql.update("UPDATE dbo.RLKhoaDot SET DaiDienKhoaID = ? WHERE ID = ?", rows.advisor(), firstFaculty)).isOne();
                assertThat(secondSql.update(cas, rows.secondFaculty(), originalSecond)).isOne();
                assertThat(secondSql.update("UPDATE dbo.RLKhoaDot SET DaiDienKhoaID = ? WHERE ID = ?", rows.advisor(), rows.secondFaculty())).isOne();
                assertThat(facultyVersion(firstSql, firstFaculty)).isNotEqualTo(originalFirst);
                assertThat(facultyVersion(secondSql, rows.secondFaculty())).isNotEqualTo(originalSecond);
                assertThat(roundVersion(firstSql, rows.first().round())).isEqualTo(originalRound);
            } finally {
                second.rollback();
                first.rollback();
            }
        }
        assertThat(facultyVersion(observer, firstFaculty)).isEqualTo(originalFirst);
        assertThat(facultyVersion(observer, rows.secondFaculty())).isEqualTo(originalSecond);
    }

    private static int grantDeadline(JdbcTemplate jdbc, DrlDossierFixture.ClassData data, byte[] token, int hoursBeforeClassEnd) {
        int changed = jdbc.update("""
                UPDATE dbo.RLPhieuPhienBan SET LanGhi = LanGhi + 1 WHERE PhieuID = ? AND PhienBan = ?
                """, data.first(), token);
        if (changed == 1) {
            assertThat(jdbc.update("""
                    UPDATE dbo.RLPhieu
                    SET HanGiaHanSV = (SELECT DATEADD(hour, ?, KetThucLop) FROM dbo.RLDot WHERE ID = ?)
                    WHERE ID = ?
                    """, hoursBeforeClassEnd, data.round(), data.first())).isOne();
        }
        return changed;
    }

    private static void lockRound(JdbcTemplate jdbc, long round) {
        jdbc.queryForObject("SELECT ID FROM dbo.RLDot WITH (HOLDLOCK, INDEX(PK_RLDot)) WHERE ID = ?", Long.class, round);
    }

    private static int minutesBeforeClassEnd(JdbcTemplate jdbc, DrlDossierFixture.ClassData data) {
        return jdbc.queryForObject("""
                SELECT DATEDIFF(minute, p.HanGiaHanSV, d.KetThucLop)
                FROM dbo.RLPhieu AS p CROSS JOIN dbo.RLDot AS d
                WHERE p.ID = ? AND d.ID = ?
                """, Integer.class, data.first(), data.round());
    }

    private static void lockBallot(JdbcTemplate jdbc, long ballot) {
        jdbc.queryForObject("SELECT ID FROM dbo.RLPhieu WITH (UPDLOCK, HOLDLOCK, INDEX(PK_RLPhieu)) WHERE ID = ?", Long.class, ballot);
    }

    private static void awaitSqlBlock(JdbcTemplate observer, int waiter, int owner) throws InterruptedException {
        long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
        while (System.nanoTime() < deadline) {
            if (observer.queryForObject("""
                    SELECT COUNT(*) FROM sys.dm_exec_requests
                    WHERE session_id = ? AND blocking_session_id = ? AND wait_type LIKE 'LCK_M_%'
                    """, Integer.class, waiter, owner) == 1) {
                return;
            }
            Thread.sleep(25);
        }
        throw new AssertionError("Expected the second deadline editor to wait on the first editor's class lock");
    }

    private record FacultyPair(DrlDossierFixture.ClassData first, long secondFaculty, long secondClass,
                               long secondMeeting, long advisor) {}

    private static FacultyPair prepareDifferentFaculties() throws SQLException {
        // Both connections need visibility of the same synthetic rows in the test database.
        try (var setup = source.getConnection()) {
            setup.setAutoCommit(false);
            var jdbc = jdbc(setup);
            var first = DrlDossierFixture.createWithRevision(jdbc);
            String code = "V103-" + UUID.randomUUID();
            long faculty = DrlDossierFixture.insert(jdbc, "INSERT dbo.don_vi (ma) VALUES (?)", code);
            long secondFaculty = DrlDossierFixture.insert(jdbc, "INSERT dbo.RLKhoaDot (DotID, KhoaID) VALUES (?, ?)",
                    first.round(), faculty);
            long classroom = DrlDossierFixture.insert(jdbc, "INSERT dbo.lop_sinh_hoat (ma, khoa_quan_ly_id) VALUES (?, ?)",
                    code, faculty);
            long secondClass = DrlDossierFixture.insert(jdbc, "INSERT dbo.RLLopDot (KhoaDotID, LopID) VALUES (?, ?)",
                    secondFaculty, classroom);
            long secondMeeting = DrlDossierFixture.insert(jdbc, "INSERT dbo.RLHopLop (LopDotID) VALUES (?)", secondClass);
            long advisor = DrlDossierFixture.insert(jdbc, "INSERT dbo.can_bo (ma_cb) VALUES (?)", code);
            setup.commit();
            return new FacultyPair(first, secondFaculty, secondClass, secondMeeting, advisor);
        }
    }

    private static byte[] roundVersion(JdbcTemplate jdbc, long id) {
        return jdbc.queryForObject("SELECT PhienBan FROM dbo.RLDotPhienBan WHERE DotID = ?", byte[].class, id);
    }

    private static byte[] facultyVersion(JdbcTemplate jdbc, long id) {
        return jdbc.queryForObject("SELECT PhienBan FROM dbo.RLKhoaDotPhienBan WHERE KhoaDotID = ?", byte[].class, id);
    }

    private static byte[] classVersion(JdbcTemplate jdbc, long id) {
        return jdbc.queryForObject("SELECT PhienBan FROM dbo.RLLopDotPhienBan WHERE LopDotID = ?", byte[].class, id);
    }

    private static byte[] ballotVersion(JdbcTemplate jdbc, long id) {
        return jdbc.queryForObject("SELECT PhienBan FROM dbo.RLPhieuPhienBan WHERE PhieuID = ?", byte[].class, id);
    }

    private static byte[] meetingVersion(JdbcTemplate jdbc, long id) {
        return jdbc.queryForObject("SELECT PhienBan FROM dbo.RLHopLopPhienBan WHERE HopLopID = ?", byte[].class, id);
    }

    private static JdbcTemplate jdbc(Connection connection) {
        return new JdbcTemplate(new SingleConnectionDataSource(connection, true));
    }

    private static void withClass(Scenario scenario) throws SQLException {
        try (var connection = source.getConnection()) {
            connection.setAutoCommit(false);
            var jdbc = jdbc(connection);
            try {
                scenario.run(jdbc, DrlDossierFixture.create(jdbc), connection);
            } finally {
                connection.rollback();
            }
        }
    }

    @FunctionalInterface
    private interface Scenario {
        void run(JdbcTemplate jdbc, DrlDossierFixture.ClassData data, Connection connection) throws SQLException;
    }
}
