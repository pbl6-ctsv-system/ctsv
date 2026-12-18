package pbl6.ctsv.drl.fixture;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Types;
import java.util.UUID;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

import static org.assertj.core.api.Assertions.assertThat;

public final class DrlFormFixture {
    private static final String TREE = """
            "title":"Mẫu điểm rèn luyện tổng hợp",
            "maxScore":"10","generalInstructions":"Hướng dẫn chung",
            "groups":[{
              "displayOrder":3,"name":"Nhóm tiêu chí","maxScore":"10","criteria":[
                {"criterionCode":"NOTE","kind":"GUIDANCE","displayOrder":4,"content":"Dòng hướng dẫn",
                 "maxScore":null,"parentCriterionCode":"ZERO"},
                {"criterionCode":"ZERO","kind":"SCORING","displayOrder":8,"content":"Tiêu chí 0 điểm",
                 "maxScore":"0"},
                {"criterionCode":"ONE","kind":"SCORING","displayOrder":5,"content":"Tiêu chí chính",
                 "outlineLabel":"I.1","maxScore":"7.2"},
                {"criterionCode":"TWO","kind":"SCORING","displayOrder":6,"content":"Tiêu chí tiếp theo",
                 "maxScore":"5"}
              ]
            }],
            "ratingThresholds":[{"minScore":"0","label":"Kém"},{"minScore":"8.1","label":"Tốt"}]
            """;

    private DrlFormFixture() {}

    public static String newCode() {
        return "DRL102-IT-" + UUID.randomUUID();
    }

    public static long legacyFormWithoutZeroRating(JdbcTemplate jdbc) {
        return legacyForm(jdbc, BigDecimal.valueOf(100), null);
    }

    public static long legacyFormWithCeiling(JdbcTemplate jdbc, String criterionMaximum) {
        // Keep the form and group caps high to isolate the original criterion ceiling.
        return legacyForm(jdbc, new BigDecimal("999.99"), new BigDecimal(criterionMaximum));
    }

    // Reproduce pre-migration data inside a fixture transaction without relaxing the creation procedure.
    private static long legacyForm(JdbcTemplate jdbc, BigDecimal maximum, BigDecimal criterionMaximum) {
        jdbc.execute("EXECUTE AS USER = 'drl_form_executor'");
        try {
            long form = DrlDossierFixture.insert(jdbc, """
                    INSERT dbo.RLBieuMau (MaBieuMau, SoPhienBan, TenBieuMau, DiemToiDa, DaNiemPhong)
                    VALUES (?, 1, N'Synthetic legacy form', ?, 0)
                    """, newCode(), maximum);
            if (criterionMaximum != null) {
                long group = DrlDossierFixture.insert(jdbc, """
                        INSERT dbo.RLNhomTieuChi (BieuMauID, TenNhom, ThuTu, DiemToiDa)
                        VALUES (?, N'Test', 1, ?)
                        """, form, maximum);
                jdbc.update("""
                        INSERT dbo.RLBieuMauCT (NhomTieuChiID, MaNoiDung, LoaiDong, NoiDung, ThuTu, DiemToiDa)
                        VALUES (?, N'SCORE', 0, N'Test score', 1, ?)
                        """, group, criterionMaximum);
                jdbc.update("""
                        INSERT dbo.RLXepLoai (BieuMauID, DiemToiThieu, TenXepLoai)
                        VALUES (?, 0, N'Test'), (?, ?, N'Legacy')
                        """, form, form, criterionMaximum);
            }
            jdbc.update("UPDATE dbo.RLBieuMau SET DaNiemPhong=1 WHERE ID=?", form);
            return form;
        } finally {
            jdbc.execute("REVERT");
        }
    }

    public static String createPayload(String code) {
        return "{\"formCode\":\"" + code + "\"," + TREE + "}";
    }

    public static String derivePayload() {
        return "{" + TREE + "}";
    }

    public static JdbcTemplate jdbc(Connection connection) {
        return new JdbcTemplate(new SingleConnectionDataSource(connection, true));
    }

    public static void begin(Connection connection) throws SQLException {
        connection.setAutoCommit(false);
        startServerTransaction(connection);
    }

    public static FormVersion call(Connection connection, Long baseId, String payload) throws SQLException {
        try (var statement = connection.prepareStatement("EXEC dbo.RL_TaoBieuMau @BaseFormVersionID=?, @Payload=?")) {
            statement.setQueryTimeout(15);
            if (baseId == null) {
                statement.setNull(1, Types.BIGINT);
            } else {
                statement.setLong(1, baseId);
            }
            statement.setNString(2, payload);
            try (var result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                var version = new FormVersion(result.getLong("FormVersionId"), result.getNString("FormCode"),
                        result.getInt("FormVersion"), result.getObject("BaseFormVersionId", Long.class));
                assertThat(result.next()).isFalse();
                return version;
            }
        }
    }

    public static FormVersion call(JdbcTemplate jdbc, Long baseId, String payload) {
        return jdbc.execute((ConnectionCallback<FormVersion>) connection -> {
            if (!connection.getAutoCommit()) {
                startServerTransaction(connection);
            }
            return call(connection, baseId, payload);
        });
    }

    public static long criterionId(JdbcTemplate jdbc, long formVersionId, int groupOrder, String criterionCode) {
        return jdbc.queryForObject("""
                SELECT c.ID FROM dbo.RLBieuMauCT c JOIN dbo.RLNhomTieuChi n ON n.ID=c.NhomTieuChiID
                WHERE n.BieuMauID=? AND n.ThuTu=? AND c.MaNoiDung=?
                """, Long.class, formVersionId, groupOrder, criterionCode);
    }

    private static void startServerTransaction(Connection connection) throws SQLException {
        // JDBC implicit transactions begin at a statement that reads or writes a table.
        try (var statement = connection.createStatement();
             var result = statement.executeQuery("SELECT COUNT(*) FROM dbo.RLBieuMau WHERE ID=0")) {
            assertThat(result.next()).isTrue();
        }
    }

    public record FormVersion(long id, String code, int version, Long baseId) {}
}
