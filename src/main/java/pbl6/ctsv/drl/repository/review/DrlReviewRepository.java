package pbl6.ctsv.drl.repository.review;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.drl.dto.DrlWire;
import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.shared.audit.AuditWriter;

public final class DrlReviewRepository {
    public record Row(long id, long classId, boolean open, String signedAt, String confirmedAt, String confirmerId,
                      long facultyRoundId, long unitId) {}

    private static final String FROM = """
             FROM dbo.RLLopDot l
             JOIN dbo.RLKhoaDot k ON k.ID=l.KhoaDotID
             JOIN dbo.RLDot d ON d.ID=k.DotID
             WHERE d.ID=? AND d.TrangThai IN (1,2) AND l.NgayKhoaKy IS NOT NULL
            """;
    private static final String SELECT = """
            SELECT l.ID,l.LopID,d.TrangThai,l.NgayKhoaKy,l.NgayXNCTSV,l.NguoiXNCTSVID,l.KhoaDotID,k.KhoaID
            """ + FROM;
    private final JdbcTemplate jdbc;
    private final AuditWriter audit = new AuditWriter();

    public DrlReviewRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private void requireRound(long roundId) {
        if (jdbc.queryForList("SELECT ID FROM dbo.RLDot WHERE ID=? AND TrangThai IN (1,2)", Long.class, roundId).isEmpty()) {
            throw DrlProblem.notFound();
        }
    }

    public long count(long roundId) {
        requireRound(roundId);
        return jdbc.queryForObject("SELECT COUNT_BIG(*) " + FROM, Long.class, roundId);
    }

    public List<Row> page(long roundId, int page, int size) {
        return jdbc.query(SELECT + " ORDER BY l.ID OFFSET ? ROWS FETCH NEXT ? ROWS ONLY",
                DrlReviewRepository::row, roundId, (long) page * size, size);
    }

    public long confirmedCount(long roundId) {
        requireRound(roundId);
        return jdbc.queryForObject("SELECT COUNT_BIG(*) " + FROM + " AND l.NgayXNCTSV IS NOT NULL", Long.class, roundId);
    }

    public List<Row> confirmedPage(long roundId, int page, int size) {
        return jdbc.query(SELECT + " AND l.NgayXNCTSV IS NOT NULL ORDER BY l.ID OFFSET ? ROWS FETCH NEXT ? ROWS ONLY",
                DrlReviewRepository::row, roundId, (long) page * size, size);
    }

    public Row require(long roundId, long classRoundId) {
        return jdbc.query(SELECT + " AND l.ID=?", DrlReviewRepository::row, roundId, classRoundId)
                .stream().findFirst().orElseThrow(DrlProblem::notFound);
    }

    public void confirm(long roundId, long classRoundId, long actor) {
        int changed = jdbc.update("""
                UPDATE dbo.RLLopDot SET NguoiXNCTSVID=?,NgayXNCTSV=TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00')
                WHERE ID=? AND NgayKhoaKy IS NOT NULL AND NgayXNCTSV IS NULL
                """, actor, classRoundId);
        if (changed != 1) {
            throw DrlProblem.conflict("DRL_DOSSIER_STATE_CONFLICT", "Trạng thái hồ sơ đã thay đổi.");
        }
        jdbc.execute((ConnectionCallback<Void>) connection -> {
            audit.append(connection, actor, null, null, "RL_XAC_NHAN_CTSV", "RLLopDot", Long.toString(classRoundId),
                    "CTSV confirmed class dossier", Map.of("roundId", Long.toString(roundId)));
            return null;
        });
    }

    private static Row row(ResultSet rs, int index) throws SQLException {
        var confirmed = rs.getObject("NgayXNCTSV", OffsetDateTime.class);
        return new Row(rs.getLong("ID"), rs.getLong("LopID"), rs.getInt("TrangThai") == 1,
                DrlWire.wire(rs.getObject("NgayKhoaKy", OffsetDateTime.class).toInstant()),
                confirmed == null ? null : DrlWire.wire(confirmed.toInstant()), rs.getString("NguoiXNCTSVID"),
                rs.getLong("KhoaDotID"), rs.getLong("KhoaID"));
    }
}
