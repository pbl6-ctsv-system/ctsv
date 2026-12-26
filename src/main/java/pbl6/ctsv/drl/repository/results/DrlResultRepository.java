package pbl6.ctsv.drl.repository.results;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import pbl6.ctsv.drl.dto.DrlWire;
import pbl6.ctsv.drl.exception.DrlProblem;

public final class DrlResultRepository {
    public record Filter(Long round, Long representative, Long facultyRound, Long classRound) {}
    public record Row(long round, long root, long classId, long ballot, long student, String self, String classTotal,
                      String locked, String source, String classRating, String office, String score, String rating,
                      boolean published) {}
    public record Count(String label, long total) {}
    public record Progress(long round, String code, long facultyRound, long faculty, long root, long classId,
                           long total, long confirmed, long scored, boolean locked, String submittedAt,
                           String signedAt, String confirmedAt, Long minutes, Long summary,
                           boolean advisorConfirmed, String advisorConfirmedAt, boolean published,
                           Long minutesDocument, Long summaryDocument) {}

    private static final String RESULT = """
            SELECT r.DotID,r.LopDotID,l.LopID,r.PhieuID,r.SinhVienID,r.TongDiemCN,r.TongDiemLop,r.TongDiemLopChot,
                   r.NguonDiemLopChot,r.XepLoaiLop,r.TongDiemCTSV,r.DiemCuoi,r.XepLoai,r.DaCongBo
            FROM dbo.RLKetQuaSV r JOIN dbo.RLLopDot l ON l.ID=r.LopDotID
            """;
    private static final String PAGING = " ORDER BY r.DotID,r.LopDotID,r.PhieuID OFFSET ? ROWS FETCH NEXT ? ROWS ONLY";
    private final JdbcTemplate jdbc;
    private final NamedParameterJdbcTemplate named;

    public DrlResultRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
        this.named = new NamedParameterJdbcTemplate(jdbc);
    }

    public List<Long> semesters() {
        return jdbc.queryForList("""
                SELECT DISTINCT HocKyID FROM dbo.RLDot WHERE TrangThai=2 ORDER BY HocKyID DESC
                """, Long.class);
    }

    public List<Long> publishedRounds(long semester) {
        return jdbc.queryForList("SELECT ID FROM dbo.RLDot WHERE HocKyID=? AND TrangThai=2", Long.class, semester);
    }

    public record Scope(long root, long classId, long faculty, long round, String code, String name) {}
    public record GroupCount(long faculty, long classId, String label, long total) {}

    public List<Scope> scopes(List<Long> rounds) {
        if (rounds.isEmpty()) return List.of();
        return named.query("""
                SELECT l.ID,l.LopID,k.KhoaID,d.ID,d.MaDot,d.TenDot
                FROM dbo.RLDot d JOIN dbo.RLKhoaDot k ON k.DotID=d.ID
                JOIN dbo.RLLopDot l ON l.KhoaDotID=k.ID
                WHERE d.ID IN (:rounds) AND EXISTS (SELECT 1 FROM dbo.RLPhieu p WHERE p.LopDotID=l.ID)
                ORDER BY d.ID,l.ID
                """, Map.of("rounds", rounds), (rs, i) -> new Scope(rs.getLong(1), rs.getLong(2), rs.getLong(3),
                        rs.getLong(4), rs.getString(5), rs.getString(6)));
    }

    public List<GroupCount> groups(List<Long> rounds) {
        if (rounds.isEmpty()) return List.of();
        return named.query("""
                SELECT k.KhoaID,l.LopID,r.XepLoai,COUNT_BIG(*)
                FROM dbo.RLKetQuaSV r JOIN dbo.RLLopDot l ON l.ID=r.LopDotID
                JOIN dbo.RLKhoaDot k ON k.ID=l.KhoaDotID
                WHERE r.DotID IN (:rounds) AND r.DaCongBo=1
                GROUP BY k.KhoaID,l.LopID,r.XepLoai
                ORDER BY k.KhoaID,l.LopID
                """, Map.of("rounds", rounds), (rs, i) -> new GroupCount(rs.getLong(1), rs.getLong(2),
                        rs.getString(3), rs.getLong(4)));
    }

    public List<Long> publishedStudents(List<Long> rounds) {
        if (rounds.isEmpty()) return List.of();
        return named.queryForList("""
                SELECT SinhVienID FROM dbo.RLKetQuaSV WHERE DotID IN (:rounds) AND DaCongBo=1
                ORDER BY DotID,LopDotID,PhieuID
                """, Map.of("rounds", rounds), Long.class);
    }

    public List<Row> byStudent(List<Long> rounds, List<Long> students) {
        if (students.isEmpty()) return List.of();
        return named.query(RESULT + """
                WHERE r.DotID IN (:rounds) AND r.DaCongBo=1 AND r.SinhVienID IN (:students)
                """, Map.of("rounds", rounds, "students", students), DrlResultRepository::row);
    }

    public record Selection(List<Row> rows, long total) {}

    public Selection filtered(List<Long> roots, String rating, int page, int size) {
        if (roots.isEmpty()) return new Selection(List.of(), 0);
        var params = new MapSqlParameterSource("roots", roots).addValue("rating", rating)
                .addValue("offset", (long) page * size).addValue("size", size);
        String where = " WHERE r.LopDotID IN (:roots) AND r.DaCongBo=1"
                + (rating == null ? "" : " AND r.XepLoai=:rating");
        long total = named.queryForObject("SELECT COUNT_BIG(*) FROM dbo.RLKetQuaSV r" + where, params, Long.class);
        var rows = named.query(RESULT + where + " ORDER BY r.DotID,r.LopDotID,r.PhieuID "
                + "OFFSET :offset ROWS FETCH NEXT :size ROWS ONLY", params, DrlResultRepository::row);
        return new Selection(rows, total);
    }

    public boolean roundVisible(long round) {
        return !jdbc.queryForList("SELECT ID FROM dbo.RLDot WHERE ID=? AND TrangThai IN (1,2)", Long.class, round)
                .isEmpty();
    }

    public List<Count> distribution(List<Long> rounds) {
        if (rounds.isEmpty()) {
            return List.of();
        }
        return named.query("""
                SELECT XepLoai,COUNT_BIG(*) AS Total FROM dbo.RLKetQuaSV
                WHERE DotID IN (:rounds) AND DaCongBo=1 GROUP BY XepLoai
                """, new MapSqlParameterSource("rounds", rounds), (rs, i) -> new Count(rs.getString(1), rs.getLong(2)));
    }

    public List<Row> published(List<Long> rounds, int page, int size) {
        if (rounds.isEmpty()) {
            return List.of();
        }
        var params = new MapSqlParameterSource("rounds", rounds)
                .addValue("offset", (long) page * size).addValue("size", size);
        return named.query(RESULT + """
                WHERE r.DotID IN (:rounds) AND r.DaCongBo=1
                ORDER BY r.DotID,r.LopDotID,r.PhieuID OFFSET :offset ROWS FETCH NEXT :size ROWS ONLY
                """, params, DrlResultRepository::row);
    }

    public List<Row> results(long root, int page, int size) {
        return jdbc.query(RESULT + " WHERE r.LopDotID=?" + PAGING,
                DrlResultRepository::row, root, (long) page * size, size);
    }

    public long count(long root) {
        return jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.RLPhieu WHERE LopDotID=?", Long.class, root);
    }

    public Row require(long root, long ballot) {
        return jdbc.query(RESULT + " WHERE r.LopDotID=? AND r.PhieuID=?", DrlResultRepository::row, root, ballot)
                .stream().findFirst().orElseThrow(DrlProblem::notFound);
    }

    /** Only the document versions of the authorized classes, including those beyond the current page. */
    public Map<Long, Integer> signedSlotCounts(Set<Long> versions) {
        if (versions.isEmpty()) {
            return Map.of();
        }
        String ids = versions.stream().map(String::valueOf).collect(Collectors.joining(",", "[", "]"));
        Map<Long, Integer> counts = new HashMap<>();
        jdbc.query("""
                SELECT p.id, COUNT(b.id) AS signed_count
                FROM OPENJSON(?) WITH (id bigint '$') wanted
                JOIN dbo.phien_ban_van_ban p ON p.id=wanted.id
                JOIN dbo.van_ban v ON v.id=p.van_ban_id AND v.ma_phan_he='DRL'
                JOIN dbo.tep_dinh_kem t ON t.id=p.tep_goc_id
                JOIN dbo.yeu_cau_ky r ON r.phien_ban_van_ban_id=p.id
                LEFT JOIN dbo.buoc_ky b ON b.yeu_cau_ky_id=r.id
                    AND b.trang_thai COLLATE Latin1_General_100_BIN2 = N'signed'
                    AND DATALENGTH(b.trang_thai) = DATALENGTH(N'signed')
                GROUP BY p.id,r.id
                """, rs -> {
            // A second request for one version is ambiguous, even when neither has a signed slot.
            if (counts.put(rs.getLong("id"), rs.getInt("signed_count")) != null) {
                throw DrlProblem.publicFailure(409, "DOCUMENT_STATE_CONFLICT");
            }
        }, ids);
        return counts;
    }

    public record FacultyRound(long round, String code, String title, long semester, boolean published,
                               String publishedAt, long facultyRound, long faculty, long classes, long students, long pending) {}

    public List<FacultyRound> facultyRounds(long staff) {
        return jdbc.query("""
                SELECT d.ID,d.MaDot,d.TenDot,d.HocKyID,d.TrangThai,a.published_at,k.ID,k.KhoaID,
                       COUNT_BIG(*),SUM(p.students),
                       COUNT_BIG(CASE WHEN l.NgayGuiKhoa IS NOT NULL AND l.NgayKhoaKy IS NULL THEN 1 END) pending
                FROM dbo.RLKhoaDot k JOIN dbo.RLDot d ON d.ID=k.DotID
                JOIN dbo.RLLopDot l ON l.KhoaDotID=k.ID
                CROSS APPLY (SELECT COUNT_BIG(*) students FROM dbo.RLPhieu WHERE LopDotID=l.ID) p
                OUTER APPLY (SELECT MAX(thoi_diem_tao) published_at FROM dbo.nhat_ky_thao_tac
                    WHERE d.TrangThai=2 AND hanh_dong=N'RL_CONG_BO' AND loai_doi_tuong=N'RLDot'
                      AND doi_tuong_id=d.ID HAVING COUNT_BIG(*)=1) a
                WHERE d.TrangThai IN (1,2) AND k.DaiDienKhoaID=?
                GROUP BY d.ID,d.MaDot,d.TenDot,d.HocKyID,d.TrangThai,a.published_at,k.ID,k.KhoaID
                ORDER BY d.TrangThai, pending DESC, a.published_at DESC, d.ID DESC, k.ID
                """, (rs, i) -> new FacultyRound(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getLong(4),
                rs.getInt(5)==2, time(rs,6), rs.getLong(7), rs.getLong(8), rs.getLong(9), rs.getLong(10), rs.getLong(11)), staff);
    }

    public List<Progress> progress(Filter filter) {
        var params = new MapSqlParameterSource();
        var sql = new StringBuilder("""
                SELECT d.ID,d.MaDot,k.ID,k.KhoaID,l.ID,l.LopID,p.Total,p.Confirmed,p.Scored,
                    l.NgayChotLop,l.NgayGuiKhoa,l.NgayKhoaKy,l.NgayXNCTSV,b.PhienBanVanBanID,s.PhienBanVanBanID,
                    l.XacNhanGVCN,l.NgayXNGVCN,d.TrangThai,bp.van_ban_id,sp.van_ban_id
                FROM dbo.RLDot d JOIN dbo.RLKhoaDot k ON k.DotID=d.ID JOIN dbo.RLLopDot l ON l.KhoaDotID=k.ID
                LEFT JOIN dbo.RLVanBanKy b ON b.LopDotID=l.ID AND b.LoaiVanBan=1
                LEFT JOIN dbo.RLVanBanKy s ON s.LopDotID=l.ID AND s.LoaiVanBan=2
                LEFT JOIN dbo.phien_ban_van_ban bp ON bp.id=b.PhienBanVanBanID AND l.NgayGuiKhoa IS NOT NULL
                LEFT JOIN dbo.phien_ban_van_ban sp ON sp.id=s.PhienBanVanBanID AND l.NgayGuiKhoa IS NOT NULL
                CROSS APPLY (
                    SELECT COUNT_BIG(*) AS Total,COUNT_BIG(CASE WHEN a.XacNhanSV=1 THEN 1 END) AS Confirmed,
                        COUNT_BIG(CASE WHEN a.XacNhanLop=1 THEN 1 END) AS Scored
                    FROM dbo.RLPhieu a WHERE a.LopDotID=l.ID
                ) p WHERE d.TrangThai IN (1,2)
                """);
        if (filter.round() != null) {
            sql.append(" AND d.ID=:round");
            params.addValue("round", filter.round());
        }
        if (filter.representative() != null) {
            sql.append(" AND k.DaiDienKhoaID=:staff");
            params.addValue("staff", filter.representative());
        }
        if (filter.facultyRound() != null) {
            sql.append(" AND k.ID=:faculty");
            params.addValue("faculty", filter.facultyRound());
        }
        if (filter.classRound() != null) {
            sql.append(" AND l.ID=:root");
            params.addValue("root", filter.classRound());
        }
        sql.append(" ORDER BY d.ID DESC,k.ID,l.ID");
        return named.query(sql.toString(), params, (rs, index) -> new Progress(rs.getLong(1), rs.getString(2),
                rs.getLong(3), rs.getLong(4), rs.getLong(5), rs.getLong(6), rs.getLong(7), rs.getLong(8),
                rs.getLong(9), rs.getObject(10) != null, time(rs, 11), time(rs, 12), time(rs, 13),
                rs.getObject(14, Long.class), rs.getObject(15, Long.class), rs.getBoolean(16), time(rs, 17),
                rs.getInt(18)==2, rs.getObject(19, Long.class), rs.getObject(20, Long.class)));
    }

    public boolean stillAssigned(long staff, List<Long> faculties) {
        if (faculties.isEmpty()) {
            return true;
        }
        var params = new MapSqlParameterSource("staff", staff).addValue("faculties", faculties);
        return named.queryForObject("""
                SELECT COUNT_BIG(*) FROM dbo.RLKhoaDot WHERE DaiDienKhoaID=:staff AND ID IN (:faculties)
                """, params, Long.class) == faculties.size();
    }

    private static String time(ResultSet rs, int column) throws SQLException {
        var value = rs.getObject(column, OffsetDateTime.class);
        return value == null ? null : DrlWire.wire(value.toInstant());
    }

    private static Row row(ResultSet rs, int index) throws SQLException {
        return new Row(rs.getLong(1), rs.getLong(2), rs.getLong(3), rs.getLong(4), rs.getLong(5),
                score(rs.getBigDecimal(6)), score(rs.getBigDecimal(7)), score(rs.getBigDecimal(8)), rs.getString(9),
                rs.getString(10), score(rs.getBigDecimal(11)), score(rs.getBigDecimal(12)), rs.getString(13),
                rs.getBoolean(14));
    }

    private static String score(BigDecimal value) {
        return value == null ? null : value.setScale(1).toPlainString();
    }
}
