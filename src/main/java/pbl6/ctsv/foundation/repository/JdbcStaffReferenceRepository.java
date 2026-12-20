package pbl6.ctsv.foundation.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort.VerifiedSourceContext;
import pbl6.ctsv.foundation.api.StaffReferenceSource;

import static pbl6.ctsv.foundation.sync.JdbcFoundationSyncReadPort.requireSource;

public final class JdbcStaffReferenceRepository implements StaffReferenceSource {
    private static final String STAFF_FIELDS = """
            c.id, c.ma_cb, c.ho_ten, c.nguoi_dung_id, c.don_vi_nguon_id, %s AS dang_hien_dien_nguon,
            %s AS unit_group_code,
            CASE CONVERT(varbinary(1024), c.ma_chuc_vu_nguon)
                WHEN CONVERT(varbinary(1024), N'CV1209') THEN 'TRUONG_KHOA'
                WHEN CONVERT(varbinary(1024), N'CV1210') THEN 'PHO_TRUONG_KHOA'
                ELSE 'NONE' END AS faculty_position
            FROM dbo.can_bo c
            """;
    private static final String STAFF = STAFF_FIELDS.formatted("CAST(1 AS bit)", "TRIM(u.ma_bo_phan_nguon)");
    private static final String HISTORICAL = STAFF_FIELDS.formatted("c.dang_hien_dien_nguon", "NULL");
    private static final String SERVING = """
            WHERE c.he_thong_nguon_id = :source AND c.dang_hien_dien_nguon = 1
              AND COALESCE(TRIM(c.huu_tri_nguon), N'') IN (N'', N'0')
              AND COALESCE(TRIM(c.het_hieu_luc_nguon), N'') IN (N'', N'0')
              AND COALESCE(TRIM(c.ma_bo_phan_nguon), N'') <> N'990'
            """;
    private static final String CURRENT_UNIT = """
            JOIN dbo.don_vi u ON u.id = c.don_vi_nguon_id
              AND u.he_thong_nguon_id = :source AND u.dang_hien_dien_nguon = 1
            """;

    private final NamedParameterJdbcTemplate jdbc;

    public JdbcStaffReferenceRepository(JdbcTemplate jdbc) {
        this.jdbc = new NamedParameterJdbcTemplate(jdbc);
    }

    @Override
    public Map<Long, Staff> staffIdentities(Set<Long> staffIds) {
        ReferenceQueries.requireTransaction();
        String ids = ReferenceQueries.ids(staffIds);
        if (staffIds.isEmpty()) {
            return Map.of();
        }
        var rows = jdbc.query("SELECT " + HISTORICAL + """
                JOIN OPENJSON(:ids) WITH (id bigint '$') i ON i.id = c.id
                """, Map.of("ids", ids), (row, index) -> staff(row));
        return rows.stream().collect(Collectors.toUnmodifiableMap(Staff::id, Function.identity()));
    }

    @Override
    public List<Staff> findServingStaff(VerifiedSourceContext context, Set<Long> unitIds,
                                        Set<FacultyPosition> positions) {
        long source = requireSource(context, "staff", "units");
        if (positions == null || positions.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException("Expected faculty positions");
        }
        String ids = ReferenceQueries.ids(unitIds);
        if (unitIds.isEmpty() || positions.isEmpty()) {
            return List.of();
        }
        // Avoid the fixed OPENJSON cardinality estimate on single-unit suggestions.
        boolean single = unitIds.size() == 1;
        String scope = single ? " = :units" : " IN (SELECT id FROM OPENJSON(:units) WITH (id bigint '$'))";
        var parameters = Map.of("source", source, "units", single ? unitIds.iterator().next() : ids,
                "positions", positions.stream().map(Enum::name).toList());
        String sql = "SELECT * FROM (SELECT " + STAFF + CURRENT_UNIT + SERVING
                + " AND c.don_vi_nguon_id" + scope + """
                ) filtered WHERE faculty_position IN (:positions)
                ORDER BY ma_cb, id
                OPTION (RECOMPILE)
                """;
        return List.copyOf(jdbc.query(sql, parameters, (row, index) -> staff(row)));
    }

    @Override
    public List<Staff> findServingStaffByUnitGroup(VerifiedSourceContext context, String groupCode) {
        long source = requireSource(context, "staff", "units");
        if (groupCode == null || groupCode.isBlank()) {
            throw new IllegalArgumentException("Expected unit group code");
        }
        String sql = "SELECT " + STAFF + CURRENT_UNIT + SERVING + """
                AND TRIM(u.ma_bo_phan_nguon) = :groupCode
                ORDER BY c.ma_cb, c.id
                """;
        return List.copyOf(jdbc.query(sql, Map.of("source", source, "groupCode", groupCode.strip()),
                (row, index) -> staff(row)));
    }

    @Override
    public List<Staff> findStaffByClassManagingUnit(VerifiedSourceContext context, long classId, String query) {
        ReferenceQueries.requirePositive(classId);
        long source = requireSource(context, "staff", "units", "classes");
        String sql = "SELECT " + STAFF + CURRENT_UNIT + """
                JOIN dbo.lop_sinh_hoat l ON l.khoa_quan_ly_id = u.id
                  AND l.he_thong_nguon_id = :source AND l.dang_hien_dien_nguon = 1
                """ + SERVING + """
                AND l.id = :classId
                AND (:query = N'' OR CHARINDEX(:query, c.ho_ten) > 0 OR CHARINDEX(:query, c.ma_cb) > 0)
                ORDER BY c.ma_cb, c.id
                """;
        return List.copyOf(jdbc.query(sql, Map.of("source", source, "classId", classId,
                "query", query == null ? "" : query.strip()), (row, index) -> staff(row)));
    }

    @Override
    public Map<Long, List<Staff>> findAssignedHomeroomTeachers(
            VerifiedSourceContext context, long semesterId, Set<Long> classIds) {
        long source = requireSource(context, "staff", "units", "classes", "class-advisors", "plans");
        ReferenceQueries.requirePositive(semesterId);
        String ids = ReferenceQueries.ids(classIds);
        if (classIds.isEmpty()) {
            return Map.of();
        }
        ReferenceQueries.requireSemester(jdbc, context, semesterId);
        String sql = "SELECT DISTINCT p.lop_id, " + STAFF + """
                JOIN dbo.phan_cong_co_van_lop p WITH (INDEX(ix_sync_read_class_advisors), FORCESEEK)
                  ON p.can_bo_chu_nhiem_id = c.id
                  AND p.he_thong_nguon_id = :source AND p.dang_hien_dien_nguon = 1
                JOIN dbo.lop_sinh_hoat l ON l.id = p.lop_id
                  AND l.he_thong_nguon_id = :source AND l.dang_hien_dien_nguon = 1
                JOIN OPENJSON(:ids) WITH (class_id bigint '$') chosen ON chosen.class_id = p.lop_id
                """ + CURRENT_UNIT + SERVING + """
                AND p.hoc_ky_id = :semester
                ORDER BY p.lop_id, c.id
                OPTION (RECOMPILE)
                """;
        var params = Map.of("source", source, "semester", semesterId, "ids", ids);
        var rows = jdbc.query(sql, params, (row, index) -> Map.entry(row.getLong("lop_id"), staff(row)));
        return Map.copyOf(rows.stream().collect(Collectors.groupingBy(Map.Entry::getKey,
                LinkedHashMap::new, Collectors.mapping(Map.Entry::getValue, Collectors.toUnmodifiableList()))));
    }

    private static Staff staff(ResultSet row) throws SQLException {
        return new Staff(row.getLong("id"), row.getString("ma_cb"), row.getString("ho_ten"),
                row.getObject("nguoi_dung_id", Long.class), row.getObject("don_vi_nguon_id", Long.class),
                FacultyPosition.valueOf(row.getString("faculty_position")), row.getBoolean("dang_hien_dien_nguon"),
                row.getString("unit_group_code"));
    }
}
