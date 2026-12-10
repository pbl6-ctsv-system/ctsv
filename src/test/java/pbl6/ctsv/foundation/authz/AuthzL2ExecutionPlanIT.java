package pbl6.ctsv.foundation.authz;

import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.xpath.XPathFactory;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.xml.sax.InputSource;

import static org.assertj.core.api.Assertions.assertThat;

/** Unhinted parameterized queries; actual runtime XML, not estimated plans or source string matching. */
class AuthzL2ExecutionPlanIT {
    private static final List<String> FIXTURE_TABLES = List.of(
            "RLDot", "RLKhoaDot", "RLLopDot", "can_bo", "sinh_vien", "don_vi",
            "lop_sinh_hoat", "hoc_ky", "RLBieuMau", "RLXepLoai");

    private record AssignmentFixture(long staffId, long studentId, long roundId) {}

    @Test
    void allFourIndexesAreActuallySoughtWithParameterizedExistsAndFixtureRollsBack() throws Exception {
        var source = AuthzTestDatabase.migrateFresh();
        var verificationSql = new JdbcTemplate(source);
        var baseline = fixtureRowCounts(verificationSql);
        Path planDirectory = Path.of("target/authz-actual-plans");
        Files.createDirectories(planDirectory);

        try (var connection = source.getConnection()) {
            connection.setAutoCommit(false);
            var fixtureSql = new JdbcTemplate(new SingleConnectionDataSource(connection, true));
            try {
                var fixture = createAssignmentFixture(fixtureSql);
                assertThat(fixtureSql.queryForObject("""
                        SELECT COUNT(*) FROM dbo.RLLopDot l
                        JOIN dbo.RLKhoaDot k ON k.ID = l.KhoaDotID WHERE k.DotID = ?
                        """, Integer.class, fixture.roundId())).isEqualTo(4000);

                assertCoveringIndexSeek(connection, "khoa", """
                        SELECT CASE WHEN EXISTS (
                            SELECT 1 FROM dbo.RLKhoaDot k
                            WHERE k.DaiDienKhoaID = ? AND k.DaiDienKhoaID IS NOT NULL AND k.DotID = ?
                        ) THEN 1 ELSE 0 END
                        """, new long[]{fixture.staffId(), fixture.roundId()},
                        "IX_RLKhoaDot_Authz_DaiDien", planDirectory);
                assertCoveringIndexSeek(connection, "gvcn", """
                        SELECT CASE WHEN EXISTS (
                            SELECT 1 FROM dbo.RLLopDot l JOIN dbo.RLKhoaDot k ON k.ID = l.KhoaDotID
                            WHERE l.GVCNID = ? AND l.GVCNID IS NOT NULL AND k.DotID = ?
                        ) THEN 1 ELSE 0 END
                        """, new long[]{fixture.staffId(), fixture.roundId()},
                        "IX_RLLopDot_Authz_GVCN", planDirectory);
                assertCoveringIndexSeek(connection, "lop-truong", """
                        SELECT CASE WHEN EXISTS (
                            SELECT 1 FROM dbo.RLLopDot l JOIN dbo.RLKhoaDot k ON k.ID = l.KhoaDotID
                            WHERE l.LopTruongID = ? AND l.LopTruongID IS NOT NULL AND k.DotID = ?
                        ) THEN 1 ELSE 0 END
                        """, new long[]{fixture.studentId(), fixture.roundId()},
                        "IX_RLLopDot_Authz_LopTruong", planDirectory);
                assertCoveringIndexSeek(connection, "dot", """
                        SELECT CASE WHEN EXISTS (
                            SELECT 1 FROM dbo.RLDot d WHERE d.TrangThai = ? AND d.ID >= ?
                        ) THEN 1 ELSE 0 END
                        """, new long[]{0, fixture.roundId()}, "IX_RLDot_Authz_TrangThai", planDirectory);
            } finally {
                connection.rollback();
            }
        }

        baseline.forEach((table, count) -> assertThat(verificationSql.queryForObject(
                "SELECT COUNT(*) FROM dbo." + table, Long.class))
                .as("rollback " + table)
                .isEqualTo(count));
    }

    private Map<String, Long> fixtureRowCounts(JdbcTemplate sql) {
        var counts = new LinkedHashMap<String, Long>();
        for (String table : FIXTURE_TABLES) {
            counts.put(table, sql.queryForObject("SELECT COUNT(*) FROM dbo." + table, Long.class));
        }
        return counts;
    }

    private AssignmentFixture createAssignmentFixture(JdbcTemplate sql) {
        String prefix = "SYNTHETIC-AUTHZ-PLAN-" + UUID.randomUUID();
        long staffId = sql.queryForObject(
                "INSERT dbo.can_bo(ma_cb) OUTPUT inserted.id VALUES (?)", Long.class, prefix + "-target");
        long otherStaffId = sql.queryForObject(
                "INSERT dbo.can_bo(ma_cb) OUTPUT inserted.id VALUES (?)", Long.class, prefix + "-other");
        long studentId = sql.queryForObject(
                "INSERT dbo.sinh_vien(mssv) OUTPUT inserted.id VALUES (?)", Long.class, prefix + "-target");
        long otherStudentId = sql.queryForObject(
                "INSERT dbo.sinh_vien(mssv) OUTPUT inserted.id VALUES (?)", Long.class, prefix + "-other");
        long formId = sql.queryForObject("""
                INSERT dbo.RLBieuMau(MaBieuMau, SoPhienBan, TenBieuMau, DiemToiDa)
                OUTPUT inserted.ID VALUES (?, 1, N'Synthetic', 100)
                """, Long.class, prefix);
        sql.update("INSERT dbo.RLXepLoai(BieuMauID, DiemToiThieu, TenXepLoai) VALUES (?, 0, N'Synthetic')", formId);
        long semesterId = sql.queryForObject(
                "INSERT dbo.hoc_ky(ma) OUTPUT inserted.id VALUES (?)", Long.class, prefix);
        sql.update("""
                INSERT dbo.RLDot(MaDot, TenDot, HocKyID, BieuMauID, BatDauSV, KetThucSV,
                                 BatDauLop, KetThucLop, BatDauKhoa, KetThucKhoa)
                VALUES (?, N'Synthetic', ?, ?, '2099-01-01', '2099-02-01',
                        '2099-02-01', '2099-03-01', '2099-03-01', '2099-04-01')
                """, prefix, semesterId, formId);
        long roundId = sql.queryForObject("SELECT ID FROM dbo.RLDot WHERE MaDot = ?", Long.class, prefix);

        // Selective assignee among 4,000 roster rows; no RLPhieu or fake source checkpoints.
        sql.update("""
                ;WITH n AS (
                    SELECT TOP (4000) ROW_NUMBER() OVER(ORDER BY (SELECT NULL)) n
                    FROM sys.all_objects a CROSS JOIN sys.all_objects b
                )
                INSERT dbo.don_vi(ma) SELECT ? + CONVERT(nvarchar(10), n) FROM n
                """, prefix);
        sql.update("""
                INSERT dbo.RLKhoaDot(DotID, KhoaID, DaiDienKhoaID)
                SELECT ?, id,
                       CASE WHEN id = (SELECT MIN(id) FROM dbo.don_vi WHERE ma LIKE ? + '%')
                            THEN ? ELSE ? END
                FROM dbo.don_vi WHERE ma LIKE ? + '%'
                """, roundId, prefix, staffId, otherStaffId, prefix);
        sql.update("""
                INSERT dbo.lop_sinh_hoat(ma, khoa_quan_ly_id)
                SELECT ma, id FROM dbo.don_vi WHERE ma LIKE ? + '%'
                """, prefix);
        sql.update("""
                INSERT dbo.RLLopDot(KhoaDotID, LopID, GVCNID, LopTruongID)
                SELECT k.ID, l.id,
                       CASE WHEN k.DaiDienKhoaID = ? THEN ? ELSE ? END,
                       CASE WHEN k.DaiDienKhoaID = ? THEN ? ELSE ? END
                FROM dbo.RLKhoaDot k JOIN dbo.lop_sinh_hoat l ON l.khoa_quan_ly_id = k.KhoaID
                WHERE k.DotID = ?
                """, staffId, staffId, otherStaffId, staffId, studentId, otherStudentId, roundId);
        return new AssignmentFixture(staffId, studentId, roundId);
    }

    private void assertCoveringIndexSeek(
            Connection connection, String name, String query, long[] parameters,
            String expectedIndex, Path directory) throws Exception {
        String xml = captureActualPlan(connection, name, query, parameters);
        Path planFile = directory.resolve(name + ".sqlplan");
        Files.writeString(planFile, xml);

        var factory = DocumentBuilderFactory.newInstance();
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
        var document = factory.newDocumentBuilder().parse(new InputSource(new StringReader(xml)));
        var xpath = XPathFactory.newInstance().newXPath();
        assertThat(Double.parseDouble(xpath.evaluate("count(//RunTimeCountersPerThread)", document)))
                .as(name + " actual runtime counters")
                .isGreaterThan(0);
        assertThat(Double.parseDouble(xpath.evaluate(
                "count(//RelOp[@PhysicalOp='Index Seek'][IndexScan/Object[@Index='[" + expectedIndex + "]']])",
                document)))
                .as(name + " unhinted actual Index Seek on " + expectedIndex)
                .isGreaterThan(0);
        assertThat(Double.parseDouble(xpath.evaluate(
                "count(//RelOp[@LogicalOp='Key Lookup' or @LogicalOp='RID Lookup'])", document)))
                .as(name + " covering access")
                .isZero();
        System.out.println("ACTUAL PLAN: " + name + " -> Index Seek " + expectedIndex + "; " + planFile);
    }

    private String captureActualPlan(
            Connection connection, String name, String query, long[] parameters) throws Exception {
        var plans = new ArrayList<String>();
        boolean resultSeen = false;
        try (var setting = connection.createStatement()) {
            setting.execute("SET STATISTICS XML ON");
        }
        try (var statement = connection.prepareStatement(query)) {
            for (int index = 0; index < parameters.length; index++) {
                statement.setLong(index + 1, parameters[index]);
            }

            boolean hasResultSet = statement.execute();
            while (true) {
                if (hasResultSet) {
                    try (var resultSet = statement.getResultSet()) {
                        while (resultSet.next()) {
                            String value = resultSet.getString(1);
                            if (value != null && value.contains("<ShowPlanXML")) {
                                plans.add(value);
                            } else {
                                assertThat(resultSet.getInt(1)).as(name + " EXISTS result").isEqualTo(1);
                                resultSeen = true;
                            }
                        }
                    }
                } else if (statement.getUpdateCount() == -1) {
                    break;
                }
                hasResultSet = statement.getMoreResults();
            }
        } finally {
            try (var setting = connection.createStatement()) {
                setting.execute("SET STATISTICS XML OFF");
            }
        }

        assertThat(resultSeen).isTrue();
        assertThat(plans).hasSize(1);
        return plans.getFirst();
    }
}
