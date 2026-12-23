package pbl6.ctsv.drl.schema;

import java.time.OffsetDateTime;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Tag;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.drl.fixture.DrlDossierFixture;
import pbl6.ctsv.drl.fixture.DrlTestDatabase;

import static org.assertj.core.api.Assertions.assertThat;
import static pbl6.ctsv.drl.fixture.DrlDossierFixture.insert;
import static pbl6.ctsv.drl.fixture.DrlSqlTestSupport.assertSqlError;
import static pbl6.ctsv.drl.fixture.DrlSqlTestSupport.inRollback;

/** SQL Server evidence for DRL-114 review state and class-scoped reads. */
@Tag("drl-sql")
class DrlRecordReviewIT {
    private static DataSource source;

    @BeforeAll
    static void migrate() throws Exception {
        source = DrlTestDatabase.migrateFresh();
    }

    @Test
    void reviewMilestoneColumnsAndPairConstraintExist() {
        var jdbc = new JdbcTemplate(source);
        var columns = jdbc.queryForList("""
                SELECT name FROM sys.columns WHERE object_id=OBJECT_ID('dbo.RLLopDot')
                AND name IN ('NgayGuiKhoa','NgayKhoaKy','NguoiXNCTSVID','NgayXNCTSV')
                """, String.class);
        assertThat(columns).containsExactlyInAnyOrder("NgayGuiKhoa", "NgayKhoaKy", "NguoiXNCTSVID", "NgayXNCTSV");
        assertThat(jdbc.queryForList("""
                SELECT name FROM sys.check_constraints WHERE parent_object_id=OBJECT_ID('dbo.RLLopDot')
                AND name='CK_RLLopDot_XacNhan'
                """, String.class)).containsExactly("CK_RLLopDot_XacNhan");
    }

    @Test
    void confirmationColumnsCannotBeWrittenPartially() throws Exception {
        inRollback(source, (connection, jdbc) -> {
            var data = DrlDossierFixture.create(jdbc);
            long user = insert(jdbc, "INSERT dbo.nguoi_dung (dia_chi_email) VALUES (?)", "review-" + data.root() + "@example.invalid");
            assertSqlError(547, () -> jdbc.update("UPDATE dbo.RLLopDot SET NguoiXNCTSVID=? WHERE ID=?", user, data.root()));
            assertSqlError(547, () -> jdbc.update("UPDATE dbo.RLLopDot SET NgayXNCTSV=SYSDATETIMEOFFSET() WHERE ID=?", data.root()));
        });
    }

    @Test
    void reviewPageSelectsOnlyFacultySignedClassesAndCarriesConfirmationState() throws Exception {
        inRollback(source, (connection, jdbc) -> {
            var data = DrlDossierFixture.create(jdbc);
            long second = DrlDossierFixture.anotherRoot(jdbc, data);
            DrlDossierFixture.pair(jdbc, data.root());
            DrlDossierFixture.closeClass(jdbc, data.root());
            DrlDossierFixture.complete(jdbc, data.root());
            jdbc.update("UPDATE dbo.RLLopDot SET NgayGuiKhoa=? WHERE ID=?", OffsetDateTime.parse("2098-12-31T00:00:00Z"), data.root());
            jdbc.update("UPDATE dbo.RLLopDot SET NgayKhoaKy=? WHERE ID=?", OffsetDateTime.parse("2099-01-01T00:00:00Z"), data.root());
            long user = insert(jdbc, "INSERT dbo.nguoi_dung (dia_chi_email) VALUES (?)", "review-page-" + data.root() + "@example.invalid");
            jdbc.update("UPDATE dbo.RLLopDot SET NguoiXNCTSVID=?, NgayXNCTSV=? WHERE ID=?", user,
                    OffsetDateTime.parse("2099-01-02T00:00:00Z"), data.root());
            var rows = jdbc.queryForList("""
                    SELECT l.ID, l.NgayKhoaKy, l.NgayXNCTSV
                    FROM dbo.RLLopDot l JOIN dbo.RLKhoaDot k ON k.ID=l.KhoaDotID
                    WHERE k.DotID=? AND l.NgayKhoaKy IS NOT NULL
                    ORDER BY l.ID OFFSET 0 ROWS FETCH NEXT 20 ROWS ONLY
                    """, data.round());
            assertThat(rows).hasSize(1);
            assertThat(((Number) rows.getFirst().get("ID")).longValue()).isEqualTo(data.root());
            assertThat(rows.getFirst().get("NgayXNCTSV")).isNotNull();
            assertThat(jdbc.queryForObject("SELECT NgayKhoaKy FROM dbo.RLLopDot WHERE ID=?", Object.class, second)).isNull();
        });
    }
}
