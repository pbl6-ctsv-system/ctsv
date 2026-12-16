package pbl6.ctsv.drl.assignment;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.drl.assignment.DrlAssignmentModels.Round;
import pbl6.ctsv.drl.assignment.DrlAssignmentModels.Scope;
import pbl6.ctsv.drl.round.DrlRoundReader;
import pbl6.ctsv.drl.web.DrlProblemAdvice;

final class DrlAssignmentStore {
    private static final String SCOPES = """
            SELECT k.ID AS FacultyRoundId, k.KhoaID, k.DaiDienKhoaID,
                   l.ID AS ClassRoundId, l.LopID, l.LopTruongID, l.GVCNID,
                   l.XacNhanGVCN, l.NgayXNGVCN, l.NgayGuiKhoa, l.NgayKhoaKy,
                   p.Ballots, d.Documents, d.HasSummary
            FROM dbo.RLKhoaDot AS k WITH (HOLDLOCK)
            LEFT JOIN dbo.RLLopDot AS l WITH (HOLDLOCK) ON l.KhoaDotID = k.ID
            CROSS APPLY (
                SELECT COUNT_BIG(*) AS Ballots
                FROM dbo.RLPhieu WITH (HOLDLOCK) WHERE LopDotID = l.ID
            ) AS p
            CROSS APPLY (
                SELECT COUNT_BIG(*) AS Documents, MAX(CASE WHEN LoaiVanBan = 2 THEN 1 ELSE 0 END) AS HasSummary
                FROM dbo.RLVanBanKy WITH (HOLDLOCK) WHERE LopDotID = l.ID
            ) AS d
            WHERE k.DotID = ?
            """;

    private final JdbcTemplate jdbc;

    DrlAssignmentStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    boolean published(long roundId) {
        return jdbc.query("SELECT TrangThai FROM dbo.RLDot WHERE ID = ?", (row, index) -> row.getInt(1) == 2, roundId)
                .stream().findFirst().orElseThrow(DrlProblemAdvice::notFound);
    }

    Round lockRound(long roundId) {
        return jdbc.query("""
                SELECT HocKyID, TrangThai FROM dbo.RLDot WITH (HOLDLOCK, INDEX(PK_RLDot)) WHERE ID = ?
                """, (row, index) -> new Round(roundId, row.getLong(1), DrlRoundReader.roundStatus(row.getInt(2))),
                roundId).stream().findFirst().orElseThrow(DrlProblemAdvice::notFound);
    }

    List<Scope> scopes(long roundId, Long classRoundId, Long facultyRoundId) {
        List<Scope> rows;
        if (classRoundId != null) {
            rows = jdbc.query(SCOPES + " AND l.ID = ?", DrlAssignmentStore::scope, roundId, classRoundId);
        } else if (facultyRoundId != null) {
            rows = jdbc.query(SCOPES + " AND k.ID = ?", DrlAssignmentStore::scope, roundId, facultyRoundId);
        } else {
            return jdbc.query(SCOPES, DrlAssignmentStore::scope, roundId);
        }
        if (rows.isEmpty()) {
            throw DrlProblemAdvice.notFound();
        }
        return rows;
    }

    byte[] version(long roundId, Long classRoundId, Long facultyRoundId) {
        if (classRoundId != null) {
            return jdbc.queryForObject("SELECT PhienBan FROM dbo.RLLopDotPhienBan WHERE LopDotID = ?",
                    byte[].class, classRoundId);
        }
        if (facultyRoundId != null) {
            return jdbc.queryForObject("SELECT PhienBan FROM dbo.RLKhoaDotPhienBan WHERE KhoaDotID = ?",
                    byte[].class, facultyRoundId);
        }
        return jdbc.queryForObject("SELECT PhienBan FROM dbo.RLDotPhienBan WHERE DotID = ?", byte[].class, roundId);
    }

    private static Scope scope(ResultSet row, int index) throws SQLException {
        var confirmedAt = row.getObject("NgayXNGVCN", OffsetDateTime.class);
        return new Scope(row.getLong("FacultyRoundId"), row.getLong("KhoaID"),
                row.getObject("DaiDienKhoaID", Long.class), row.getObject("ClassRoundId", Long.class),
                row.getObject("LopID", Long.class), row.getObject("LopTruongID", Long.class),
                row.getObject("GVCNID", Long.class), row.getLong("Ballots"), row.getBoolean("XacNhanGVCN"),
                confirmedAt == null ? null : confirmedAt.toInstant(), row.getObject("NgayGuiKhoa") != null,
                row.getObject("NgayKhoaKy") != null, row.getLong("Documents") > 0, row.getBoolean("HasSummary"));
    }
}
