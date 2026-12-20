package pbl6.ctsv.drl.round;

import org.junit.jupiter.api.Tag;
import pbl6.ctsv.drl.fixture.DrlDossierFixture;
import pbl6.ctsv.drl.fixture.DrlSqlTestSupport;
import pbl6.ctsv.drl.fixture.DrlTestDatabase;
import java.util.function.BiConsumer;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("drl-sql")
class DrlRoundRevisionIT {
    private static DataSource source;

    @BeforeAll
    static void migrate() throws Exception {
        source = DrlTestDatabase.migrateFresh();
    }

    @Test
    void roundRevisionCanStartAtZeroWithoutChangingAggregateVersion() throws Exception {
        withRound((jdbc, round) -> {
            var token = aggregateVersion(jdbc, round);
            assertThat(jdbc.update("INSERT dbo.RLDotPhienBanKetQua (DotID) VALUES (?)", round)).isOne();
            assertThat(jdbc.queryForObject(
                    "SELECT PhienBanKetQua FROM dbo.RLDotPhienBanKetQua WHERE DotID = ?", Long.class, round))
                    .isZero();
            assertThat(aggregateVersion(jdbc, round)).isEqualTo(token);
            assertThat(jdbc.queryForObject("SELECT PhienBanKetQuaCongBo FROM dbo.RLDot WHERE ID = ?", Long.class, round))
                    .isNull();
        });
    }

    @Test
    void cannotSetPublicationRevisionBeforePublishing() throws Exception {
        withRound((jdbc, round) -> rejectsCheck(() -> jdbc.update(
                "UPDATE dbo.RLDot SET PhienBanKetQuaCongBo = 0 WHERE ID = ?", round), "CK_RLDot_PhienBanKetQuaCongBo"));
    }

    @Test
    void publishingRequiresPublicationRevisionEvenWhenTheRoundIsOpen() throws Exception {
        withRound((jdbc, round) -> {
            jdbc.update("UPDATE dbo.RLDot SET TrangThai = 1 WHERE ID = ?", round);
            rejectsCheck(() -> jdbc.update("UPDATE dbo.RLDot SET TrangThai = 2 WHERE ID = ?", round),
                    "CK_RLDot_PhienBanKetQuaCongBo");
        });
    }

    @Test
    void negativeResultRevisionIsRejected() throws Exception {
        withRound((jdbc, round) -> rejectsCheck(() -> jdbc.update(
                "INSERT dbo.RLDotPhienBanKetQua (DotID, PhienBanKetQua) VALUES (?, -1)", round),
                "CK_RLDotPhienBanKetQua_KhongAm"));
    }

    private static byte[] aggregateVersion(JdbcTemplate jdbc, long round) {
        return jdbc.queryForObject("SELECT PhienBan FROM dbo.RLDotPhienBan WHERE DotID = ?", byte[].class, round);
    }

    private static void withRound(BiConsumer<JdbcTemplate, Long> scenario) throws Exception {
        DrlSqlTestSupport.inRollback(source, (connection, jdbc) ->
                scenario.accept(jdbc, DrlDossierFixture.create(jdbc).round()));
    }

    private static void rejectsCheck(Runnable mutation, String constraint) {
        DrlSqlTestSupport.assertSqlError(547, constraint, mutation);
    }
}
