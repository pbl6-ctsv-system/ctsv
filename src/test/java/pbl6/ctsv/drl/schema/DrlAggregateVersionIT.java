package pbl6.ctsv.drl.schema;

import java.sql.Connection;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.drl.fixture.DrlDossierFixture;
import pbl6.ctsv.drl.fixture.DrlSqlTestSupport;
import pbl6.ctsv.drl.fixture.DrlTestDatabase;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("drl-sql")
class DrlAggregateVersionIT {
    private static DataSource source;

    @BeforeAll
    static void migrate() throws Exception {
        source = DrlTestDatabase.migrateFresh();
    }

    @Test
    void storesAggregateTokensOnTheThreeWritableScopeRoots() {
        var jdbc = new JdbcTemplate(source);
        assertThat(jdbc.queryForList("""
                SELECT OBJECT_NAME(c.object_id) + '.' + c.name
                FROM sys.columns c
                WHERE c.object_id IN (OBJECT_ID('dbo.RLDot'), OBJECT_ID('dbo.RLKhoaDot'), OBJECT_ID('dbo.RLLopDot'))
                  AND c.name = 'PhienBan' AND TYPE_NAME(c.user_type_id) = 'timestamp'
                ORDER BY OBJECT_NAME(c.object_id)
                """, String.class)).containsExactly(
                "RLDot.PhienBan", "RLKhoaDot.PhienBan", "RLLopDot.PhienBan");
    }

    @Test
    void removesTheLegacyCompanionVersionTablesAndProcedure() {
        var jdbc = new JdbcTemplate(source);
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM sys.tables
                WHERE schema_id = SCHEMA_ID('dbo')
                  AND name IN ('RLDotPhienBan', 'RLKhoaDotPhienBan', 'RLLopDotPhienBan',
                               'RLPhieuPhienBan', 'RLHopLopPhienBan')
                """, Integer.class)).isZero();
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM sys.objects
                WHERE schema_id = SCHEMA_ID('dbo') AND name = 'RL_TouchAggregateVersions'
                  AND type = 'P'
                """, Integer.class)).isZero();
    }

    @Test
    void meetingAndAttendanceEditsLeaveAssignmentTokensUnchanged() throws Exception {
        withClass((jdbc, data, connection) -> {
            assertThat(version(jdbc, "RLDot", data.round())).hasSize(8);
            assertThat(version(jdbc, "RLKhoaDot", data.facultyRound())).hasSize(8);
            assertThat(version(jdbc, "RLLopDot", data.root())).hasSize(8);
            byte[] before = version(jdbc, "RLLopDot", data.root());
            jdbc.update("UPDATE dbo.RLHopLop SET NoiDung = N'updated' WHERE ID = ?", data.meeting());
            jdbc.update("UPDATE dbo.RLPhieu SET ThamDuHop=NULL WHERE ID=?", data.second());
            jdbc.update("UPDATE dbo.RLPhieu SET ThamDuHop=0 WHERE ID=?", data.second());
            assertThat(version(jdbc, "RLLopDot", data.root())).isEqualTo(before);
        });
    }

    @Test
    void directCasAdvancesTheRootAndRejectsTheStaleToken() throws Exception {
        withClass((jdbc, data, connection) -> {
            var checkpoint = connection.setSavepoint();
            byte[] before = version(jdbc, "RLDot", data.round());
            assertThat(jdbc.update("UPDATE dbo.RLDot SET TenDot = N'Changed' WHERE ID = ? AND PhienBan = ?",
                    data.round(), before)).isOne();
            byte[] after = version(jdbc, "RLDot", data.round());
            assertThat(after).hasSize(8).isNotEqualTo(before);
            assertThat(jdbc.update("UPDATE dbo.RLDot SET TenDot = N'Changed' WHERE ID = ? AND PhienBan = ?",
                    data.round(), before)).isZero();
            connection.rollback(checkpoint);
            assertThat(version(jdbc, "RLDot", data.round())).isEqualTo(before);
        });
    }

    @Test
    void directClassAndFacultyVersionsAdvanceWithTheirOwnEdits() throws Exception {
        withClass((jdbc, data, connection) -> {
            byte[] faculty = version(jdbc, "RLKhoaDot", data.facultyRound());
            byte[] classroom = version(jdbc, "RLLopDot", data.root());
            jdbc.update("UPDATE dbo.RLKhoaDot SET DaiDienKhoaID = NULL WHERE ID = ?", data.facultyRound());
            jdbc.update("UPDATE dbo.RLLopDot SET GVCNID = NULL WHERE ID = ?", data.root());
            assertThat(version(jdbc, "RLKhoaDot", data.facultyRound())).isNotEqualTo(faculty);
            assertThat(version(jdbc, "RLLopDot", data.root())).isNotEqualTo(classroom);
        });
    }

    private static byte[] version(JdbcTemplate jdbc, String table, long id) {
        return jdbc.queryForObject("SELECT PhienBan FROM dbo." + table + " WHERE ID = ?",
                byte[].class, id);
    }

    private static void withClass(Scenario scenario) throws Exception {
        DrlSqlTestSupport.inRollback(source, (connection, jdbc) ->
                scenario.run(jdbc, DrlDossierFixture.create(jdbc), connection));
    }

    @FunctionalInterface
    private interface Scenario {
        void run(JdbcTemplate jdbc, DrlDossierFixture.ClassData data, Connection connection) throws Exception;
    }
}
