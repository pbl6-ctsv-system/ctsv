package pbl6.ctsv.drl.assignment;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.drl.assignment.DrlAssignmentModels.Opening;
import pbl6.ctsv.drl.assignment.DrlAssignmentModels.Round;
import pbl6.ctsv.drl.assignment.DrlAssignmentModels.Scope;
import pbl6.ctsv.drl.round.DrlRoundReader.WireSchedule;
import pbl6.ctsv.drl.support.DrlProblem;
import pbl6.ctsv.drl.support.DrlWire;
import pbl6.ctsv.drl.support.DrlWire.RoundStatus;
import pbl6.ctsv.foundation.api.StudentReferenceSource.SemesterIdentity;

final class DrlAssignmentStore {
    private static final String SCOPES_SELECT = """
            SELECT k.ID AS FacultyRoundId, k.KhoaID, k.DaiDienKhoaID, k.NgayGuiCTSV,
                   l.ID AS ClassRoundId, l.LopID, l.LopTruongID, l.GVCNID,
                   l.XacNhanGVCN, l.NgayXNGVCN, l.NgayGuiKhoa, l.NgayKhoaKy,
                   %s, d.Documents, d.HasSummary
            FROM dbo.RLKhoaDot AS k WITH (HOLDLOCK)
            LEFT JOIN dbo.RLLopDot AS l WITH (HOLDLOCK) ON l.KhoaDotID = k.ID
            %s
            CROSS APPLY (
                SELECT COUNT_BIG(*) AS Documents, MAX(CASE WHEN LoaiVanBan = 2 THEN 1 ELSE 0 END) AS HasSummary
                FROM dbo.RLVanBanKy WITH (HOLDLOCK) WHERE LopDotID = l.ID
            ) AS d
            WHERE k.DotID = ?
            """;
    private static final String BALLOT_JOIN = """
            CROSS APPLY (
                SELECT COUNT_BIG(*) AS Ballots, MAX(CASE WHEN LoaiLopGhep = 1 THEN 1 ELSE 0 END) AS HasCombined
                FROM dbo.RLPhieu %s WHERE LopDotID = l.ID
            ) AS p
            """;
    private static final String SCOPES_LOCKED = SCOPES_SELECT.formatted("p.Ballots, p.HasCombined",
            BALLOT_JOIN.formatted("WITH (HOLDLOCK)"));
    private static final String SCOPES_UNLOCKED = SCOPES_SELECT.formatted("p.Ballots, p.HasCombined",
            BALLOT_JOIN.formatted(""));
    private static final String FACULTY_SCOPES = SCOPES_SELECT.formatted("0 AS Ballots, 0 AS HasCombined", "")
            + " AND k.ID = ?";

    private final JdbcTemplate jdbc;

    DrlAssignmentStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    boolean published(long roundId) {
        return jdbc.query("SELECT TrangThai FROM dbo.RLDot WHERE ID = ?", (row, index) -> row.getInt(1) == 2, roundId)
                .stream().findFirst().orElseThrow(DrlProblem::notFound);
    }

    Round lockRound(long roundId) {
        return jdbc.query("""
                SELECT HocKyID, TrangThai FROM dbo.RLDot WITH (HOLDLOCK, INDEX(PK_RLDot)) WHERE ID = ?
                """, (row, index) -> new Round(roundId, row.getLong(1), DrlWire.roundStatus(row.getInt(2))),
                roundId).stream().findFirst().orElseThrow(DrlProblem::notFound);
    }

    // Read under the same round lock as the assignments. Only window transitions change the time-dependent fields.
    Opening opening(long roundId, SemesterIdentity semester) {
        return jdbc.queryForObject("""
                SELECT d.TenDot, b.MaBieuMau, b.SoPhienBan, d.BatDauSV, d.KetThucSV, d.BatDauLop, d.KetThucLop,
                       TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00') AS NowUtc
                FROM dbo.RLDot d JOIN dbo.RLBieuMau b ON b.ID = d.BieuMauID WHERE d.ID = ?
                """, (row, index) -> {
            var start = row.getObject("BatDauSV", OffsetDateTime.class).toInstant();
            var end = row.getObject("KetThucSV", OffsetDateTime.class).toInstant();
            var now = row.getObject("NowUtc", OffsetDateTime.class).toInstant();
            var schedule = new WireSchedule(DrlWire.wire(start), DrlWire.wire(end),
                    DrlWire.wire(row.getObject("BatDauLop", OffsetDateTime.class).toInstant()),
                    DrlWire.wire(row.getObject("KetThucLop", OffsetDateTime.class).toInstant()));
            return new Opening(row.getString("TenDot"), semester == null ? null : semester.code(),
                    semester == null ? null : semester.name(), row.getString("MaBieuMau"), row.getInt("SoPhienBan"),
                    schedule, !now.isBefore(end), !now.isBefore(start));
        }, roundId);
    }

    List<Scope> scopes(long roundId, RoundStatus status, Long classRoundId, Long facultyRoundId) {
        List<Scope> rows;
        if (facultyRoundId != null) {
            rows = jdbc.query(FACULTY_SCOPES, DrlAssignmentStore::scope, roundId, facultyRoundId);
        } else if (classRoundId != null) {
            String sql = (status != RoundStatus.PUBLISHED ? SCOPES_LOCKED : SCOPES_UNLOCKED) + " AND l.ID = ?";
            rows = jdbc.query(sql, DrlAssignmentStore::scope, roundId, classRoundId);
        } else {
            // Only DRAFT overviews emit ETag; skip HOLDLOCK on RLPhieu for OPEN/PUBLISHED overviews to avoid lock escalation.
            String sql = status == RoundStatus.DRAFT ? SCOPES_LOCKED : SCOPES_UNLOCKED;
            return jdbc.query(sql, DrlAssignmentStore::scope, roundId);
        }
        if (rows.isEmpty()) {
            throw DrlProblem.notFound();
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
                row.getObject("GVCNID", Long.class), row.getLong("Ballots"), row.getBoolean("HasCombined"),
                row.getBoolean("XacNhanGVCN"),
                confirmedAt == null ? null : confirmedAt.toInstant(), row.getObject("NgayGuiKhoa") != null,
                row.getObject("NgayKhoaKy") != null, row.getObject("NgayGuiCTSV") != null,
                row.getLong("Documents") > 0, row.getBoolean("HasSummary"));
    }
}
