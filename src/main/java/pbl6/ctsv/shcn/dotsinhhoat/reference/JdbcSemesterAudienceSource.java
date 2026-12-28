package pbl6.ctsv.shcn.dotsinhhoat.reference;

import pbl6.ctsv.shcn.shared.roster.SemesterRosterSql;

import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.shcn.dotsinhhoat.exception.DotFailure;
import pbl6.ctsv.shcn.dotsinhhoat.reference.SemesterAudienceResolver.*;

/** SHCN read-only adapter over the existing CTSV projection; never connects to SIS. */
final class JdbcSemesterAudienceSource {
    private final JdbcTemplate jdbc;

    JdbcSemesterAudienceSource(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private static final String MAPPING_ERROR = """
      SELECT CASE WHEN EXISTS(
          SELECT 1 FROM dbo.du_lieu_hoc_vu_dong_bo a WITH(HOLDLOCK)
          JOIN dbo.hoc_ky k WITH(HOLDLOCK) ON k.he_thong_nguon_id=a.he_thong_nguon_id
          WHERE a.he_thong_nguon_id=? AND k.id=? AND a.dang_hien_dien_nguon=1
            AND ((a.hoc_ky_id=k.id AND a.sinh_vien_id IS NULL)
              OR (a.hoc_ky_id IS NULL AND a.hoc_ky_id_goc_nguon=k.ma_dinh_danh_ben_ngoai))
      ) THEN 1 ELSE 0 END
      """;
    private static final String MEMBERS = SemesterRosterSql.AUDIENCE
            + """
      SELECT TOP(200001) e.student_id,e.mssv,e.ho_ten,e.class_id,e.class_code,e.class_name,
             k.id,k.ma,k.nam_tuyen_sinh_nguon,e.class_cohort_id,e.faculty_code,e.faculty_name,c.ma,c.ten,e.delayed
      FROM eligible e
      LEFT JOIN dbo.khoa_hoc k WITH(HOLDLOCK) ON k.id=e.cohort_id
        AND k.he_thong_nguon_id=e.he_thong_nguon_id AND k.dang_hien_dien_nguon=1
      LEFT JOIN dbo.chuong_trinh_dao_tao c WITH(HOLDLOCK) ON c.id=e.program_id
        AND c.he_thong_nguon_id=e.he_thong_nguon_id AND c.dang_hien_dien_nguon=1
      OPTION(RECOMPILE)
      """;

    Projection load(long source, long semester) {
        if (Boolean.TRUE.equals(jdbc.queryForObject(MAPPING_ERROR, Boolean.class, source, semester)))
            throw new DotFailure(409, "SOURCE_MAPPING_INCOMPLETE");
        var rows = jdbc.query(MEMBERS, (r, n) -> member(r, r.getBoolean(15)), source, semester);
        if (rows.size() > 200000)
            throw DotFailure.unavailable();
        var academic = new java.util.ArrayList<Member>();
        var delayed = new java.util.ArrayList<Member>();
        for (var row : rows)
            ("TRE_TIEN_DO".equals(row.kind()) ? delayed : academic).add(row);
        return SemesterAudienceResolver.resolve(academic, delayed);
    }

    private static Member member(java.sql.ResultSet r, boolean delayed) throws java.sql.SQLException {
        return new Member(r.getLong(1), r.getString(2), r.getString(3), r.getLong(4), r.getString(5),
                r.getString(6), (Long) r.getObject(7), r.getString(8), r.getString(9),
                delayed ? "TRE_TIEN_DO" : "THUONG", (Long) r.getObject(10), r.getString(11), r.getString(12),
                r.getString(13), r.getString(14));
    }
}
