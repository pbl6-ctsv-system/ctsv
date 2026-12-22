package pbl6.ctsv.drl.schema;

import java.util.List;
import java.util.Map;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.drl.fixture.DrlTestDatabase;

import static org.assertj.core.api.Assertions.assertThat;
import static pbl6.ctsv.drl.fixture.DrlDossierFixture.*;
import static pbl6.ctsv.drl.fixture.DrlSqlTestSupport.*;

/** B5H layout persistence and upgrade on the guarded real SQL Server database. */
@Tag("drl-sql")
class DrlDossierLayoutIT {
    private static DataSource source;
    private static final String LAYOUT = "drl-dossier-1";

    @BeforeAll
    static void migrateWithoutChangingExistingOriginals() throws Exception {
        source = DrlTestDatabase.verifiedSource();
        var jdbc = new JdbcTemplate(source);
        boolean upgrade = jdbc.queryForObject(
                "SELECT COL_LENGTH('dbo.RLVanBanKy','LayoutVersion')", Integer.class) == null;
        if (upgrade) {
            try (var connection = source.getConnection()) {
                connection.setAutoCommit(false);
                try {
                    var setup = jdbc(connection);
                    var data = createWithRevision(setup);
                    setup.update("UPDATE dbo.RLDot SET TrangThai=1 WHERE ID=?", data.round());
                    closeClass(setup, data.root());
                    legacyOriginal(setup, data.root(), 1);
                    legacyOriginal(setup, data.root(), 2);
                    complete(setup, data.root());
                    connection.commit();
                } finally {
                    connection.rollback();
                }
            }
        }
        List<Map<String, Object>> originals = originals(jdbc);
        List<Map<String, Object>> completions = completions(jdbc);
        DrlTestDatabase.migrateFresh();
        assertThat(originals(jdbc)).as("migration preserves every existing original link").isEqualTo(originals);
        assertThat(completions(jdbc)).as("migration preserves every existing completion time").isEqualTo(completions);
        if (upgrade && jdbc.queryForObject(
                "SELECT COL_LENGTH('dbo.RLVanBanKy','LayoutVersion')", Integer.class) != null) {
            assertThat(jdbc.queryForObject(
                    "SELECT COUNT(*) FROM dbo.RLVanBanKy WHERE LayoutVersion IS NOT NULL", Integer.class))
                    .as("upgrade does not invent a layout for any historical original").isZero();
            System.out.printf("B5H upgrade preserved %d originals and %d completed classes; historical layout remains NULL.%n",
                    originals.size(), completions.size());
        }
    }

    /** Runs only before the layout column exists; no guard is disabled to seed history. */
    private static void legacyOriginal(JdbcTemplate jdbc, long root, int type) {
        long document = insert(jdbc, "INSERT dbo.van_ban(ma_van_ban) VALUES (NEWID())");
        long file = insert(jdbc, """
                INSERT dbo.tep_dinh_kem(ten_tep,kieu_noi_dung,trang_thai_luu_tru,sha256)
                VALUES (N'legacy-synthetic-drl.pdf',N'application/pdf',N'available',?)
                """, HASH);
        long version = insert(jdbc, """
                INSERT dbo.phien_ban_van_ban(van_ban_id,so_phien_ban,tep_goc_id,sha256_tap_du_lieu,thoi_diem_chot)
                VALUES (?,1,?,?,SYSDATETIMEOFFSET())
                """, document, file, HASH);
        insert(jdbc, "INSERT dbo.RLVanBanKy(LopDotID,LoaiVanBan,PhienBanVanBanID) VALUES (?,?,?)",
                root, type, version);
    }

    private static List<Map<String, Object>> originals(JdbcTemplate jdbc) {
        return jdbc.queryForList("SELECT ID,LopDotID,LoaiVanBan,PhienBanVanBanID FROM dbo.RLVanBanKy ORDER BY ID");
    }

    private static List<Map<String, Object>> completions(JdbcTemplate jdbc) {
        return jdbc.queryForList("""
                SELECT ID,CONVERT(varchar(42),NgayChotLop,127) AS Chot,
                    CONVERT(varchar(42),NgayLapHoSo,127) AS Lap
                FROM dbo.RLLopDot WHERE NgayLapHoSo IS NOT NULL ORDER BY ID
                """);
    }

    @Test
    void storesAnOptionalUnicodeLayoutWithoutADefaultOrBackfill() {
        var columns = new JdbcTemplate(source).queryForList("""
                SELECT TYPE_NAME(user_type_id) AS kind,max_length,is_nullable,default_object_id
                FROM sys.columns WHERE object_id=OBJECT_ID('dbo.RLVanBanKy') AND name='LayoutVersion'
                """);
        assertThat(columns).as("original metadata must persist its layout version").hasSize(1);
        var column = columns.getFirst();
        assertThat(column).containsEntry("kind", "nvarchar").containsEntry("is_nullable", true);
        assertThat(((Number) column.get("max_length")).intValue()).isEqualTo(128);
        assertThat(((Number) column.get("default_object_id")).intValue()).isZero();
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   ", "drl-dossier-2", "DRL-DOSSIER-1"})
    void rejectsANewCompletionWithMissingEmptyOrDifferentLayouts(String secondLayout) throws Exception {
        inRollback(source, (connection, jdbc) -> {
            var data = create(jdbc);
            closeClass(jdbc, data.root());
            var first = original(jdbc, data.root(), 1);
            var second = original(jdbc, data.root(), 2);
            jdbc.update("UPDATE dbo.RLVanBanKy SET LayoutVersion=? WHERE ID=?", LAYOUT, first.link());
            jdbc.update("UPDATE dbo.RLVanBanKy SET LayoutVersion=? WHERE ID=?", secondLayout, second.link());
            assertSqlError(51716, () -> complete(jdbc, data.root()));
        });
    }

    @Test
    void commitsMatchingLayoutsAndThenFreezesThemWithTheOriginals() throws Exception {
        inRollback(source, (connection, jdbc) -> {
            var data = create(jdbc);
            closeClass(jdbc, data.root());
            pair(jdbc, data.root());
            jdbc.update("UPDATE dbo.RLVanBanKy SET LayoutVersion=? WHERE LopDotID=?", LAYOUT, data.root());
            complete(jdbc, data.root());
            assertThat(jdbc.queryForList("SELECT LayoutVersion FROM dbo.RLVanBanKy WHERE LopDotID=?",
                    String.class, data.root())).containsExactly(LAYOUT, LAYOUT);
            assertSqlError(51716, () -> jdbc.update(
                    "UPDATE dbo.RLVanBanKy SET LayoutVersion=N'drl-dossier-2' WHERE LopDotID=?", data.root()));
        });
    }

    @Test
    void rejectsTheWholeMultiClassCompletionIfOnePairHasNoLayout() throws Exception {
        inRollback(source, (connection, jdbc) -> {
            var valid = create(jdbc);
            var invalid = create(jdbc);
            closeClass(jdbc, valid.root());
            closeClass(jdbc, invalid.root());
            pair(jdbc, valid.root());
            pair(jdbc, invalid.root());
            jdbc.update("UPDATE dbo.RLVanBanKy SET LayoutVersion=? WHERE LopDotID=?", LAYOUT, valid.root());
            jdbc.update("UPDATE dbo.RLVanBanKy SET LayoutVersion=NULL WHERE LopDotID=?", invalid.root());
            assertSqlError(51716, () -> jdbc.update("""
                    UPDATE dbo.RLLopDot SET NgayLapHoSo=SYSDATETIMEOFFSET() WHERE ID IN (?,?)
                    """, valid.root(), invalid.root()));
        });
    }
}
