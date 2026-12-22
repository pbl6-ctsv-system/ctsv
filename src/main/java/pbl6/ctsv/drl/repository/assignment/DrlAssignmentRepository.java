package pbl6.ctsv.drl.repository.assignment;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.drl.dto.DrlWire.RoundStatus;
import pbl6.ctsv.drl.dto.DrlWire;
import pbl6.ctsv.drl.dto.assignment.DrlAssignmentResponse.Opening;
import pbl6.ctsv.drl.dto.round.DrlRoundResponse.WireSchedule;
import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.drl.repository.DrlSqlSupport;
import pbl6.ctsv.foundation.api.StudentReferenceSource.SemesterIdentity;
import pbl6.ctsv.shared.audit.AuditWriter;

/** Assignment queries, locks and audited writes share the service transaction. */
public final class DrlAssignmentRepository {
    public record Scope(long facultyRoundId, long facultyId, Long representativeStaffId,
                        Long classRoundId, Long evaluationClassId, Long leaderStudentId, Long advisorStaffId,
                        long ballotCount, boolean hasCombinedStudents, boolean advisorConfirmed, Instant advisorConfirmedAt,
                        boolean submitted, boolean facultySigned, boolean facultySubmitted,
                        boolean hasDocuments, boolean hasSummary) {}

    public record Round(long id, long semesterId, RoundStatus status) {}

    public record DocumentLink(long classRoundId, int type, long versionId) {}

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

    private static final String LOCK_FOR_OPEN = """
            SELECT HocKyID, TrangThai FROM dbo.RLDot WITH (XLOCK, HOLDLOCK, ROWLOCK, INDEX(PK_RLDot))
            WHERE ID = ?
            """;
    private static final String LOCK_FOR_ASSIGNMENT = """
            SELECT HocKyID, TrangThai FROM dbo.RLDot WITH (HOLDLOCK, ROWLOCK, INDEX(PK_RLDot))
            WHERE ID = ?
            """;

    private static final String LOCK_FACULTY = """
            SELECT ID FROM dbo.RLKhoaDot WITH (XLOCK, ROWLOCK, INDEX(PK_RLKhoaDot))
            WHERE ID = ? AND DotID = ?
            """;
    // Lock the parent first, then verify the class still belongs to it when taking the write lock.
    private static final String LOCK_CLASS = """
            DECLARE @class bigint = ?, @faculty bigint;
            SELECT @faculty = ID FROM dbo.RLKhoaDot WITH (HOLDLOCK, ROWLOCK, INDEX(PK_RLKhoaDot))
            WHERE DotID = ? AND ID = (SELECT KhoaDotID FROM dbo.RLLopDot WHERE ID = @class);
            SELECT ID FROM dbo.RLLopDot WITH (XLOCK, ROWLOCK, INDEX(PK_RLLopDot))
            WHERE ID = @class AND KhoaDotID = @faculty;
            """;

    private final JdbcTemplate jdbc;
    private final AuditWriter audit = new AuditWriter();

    public DrlAssignmentRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public boolean published(long roundId) {
        return jdbc.query("SELECT TrangThai FROM dbo.RLDot WHERE ID = ?", (row, index) -> row.getInt(1) == 2, roundId)
                .stream().findFirst().orElseThrow(DrlProblem::notFound);
    }

    public Round lockRound(long roundId) {
        return jdbc.query("""
                SELECT HocKyID, TrangThai FROM dbo.RLDot WITH (HOLDLOCK, INDEX(PK_RLDot)) WHERE ID = ?
                """, (row, index) -> new Round(roundId, row.getLong(1), DrlWire.roundStatus(row.getInt(2))),
                roundId).stream().findFirst().orElseThrow(DrlProblem::notFound);
    }

    // Read under the same round lock as the assignments. Only window transitions change the time-dependent fields.
    public Opening opening(long roundId, SemesterIdentity semester) {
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

    public List<Scope> scopes(long roundId, RoundStatus status, Long classRoundId, Long facultyRoundId) {
        List<Scope> rows;
        if (facultyRoundId != null) {
            rows = jdbc.query(FACULTY_SCOPES, DrlAssignmentRepository::scope, roundId, facultyRoundId);
        } else if (classRoundId != null) {
            String sql = (status != RoundStatus.PUBLISHED ? SCOPES_LOCKED : SCOPES_UNLOCKED) + " AND l.ID = ?";
            rows = jdbc.query(sql, DrlAssignmentRepository::scope, roundId, classRoundId);
        } else {
            // Only DRAFT overviews emit ETag; skip HOLDLOCK on RLPhieu for OPEN/PUBLISHED overviews to avoid lock escalation.
            String sql = status == RoundStatus.DRAFT ? SCOPES_LOCKED : SCOPES_UNLOCKED;
            return jdbc.query(sql, DrlAssignmentRepository::scope, roundId);
        }
        if (rows.isEmpty()) {
            throw DrlProblem.notFound();
        }
        return rows;
    }

    public byte[] version(long roundId, Long classRoundId, Long facultyRoundId) {
        if (classRoundId != null) {
            return jdbc.queryForObject("SELECT PhienBan FROM dbo.RLLopDot WHERE ID = ?",
                    byte[].class, classRoundId);
        }
        if (facultyRoundId != null) {
            return jdbc.queryForObject("SELECT PhienBan FROM dbo.RLKhoaDot WHERE ID = ?",
                    byte[].class, facultyRoundId);
        }
        return jdbc.queryForObject("SELECT PhienBan FROM dbo.RLDot WHERE ID = ?", byte[].class, roundId);
    }

    public List<DocumentLink> documentLinks(List<Long> classRoundIds) {
        if (classRoundIds.isEmpty()) {
            return List.of();
        }
        String ids = classRoundIds.stream().map(String::valueOf).collect(java.util.stream.Collectors.joining(",", "[", "]"));
        return jdbc.query("""
                SELECT LopDotID, LoaiVanBan, PhienBanVanBanID FROM dbo.RLVanBanKy
                WHERE LopDotID IN (SELECT id FROM OPENJSON(?) WITH(id bigint '$'))
                ORDER BY LopDotID, LoaiVanBan, ID
                """, (row, index) -> new DocumentLink(row.getLong(1), row.getInt(2), row.getLong(3)), ids);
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

    public Optional<Round> lock(long roundId, Long classRoundId, Long facultyRoundId) {
        boolean opening = classRoundId == null && facultyRoundId == null;
        var round = jdbc.query(opening ? LOCK_FOR_OPEN : LOCK_FOR_ASSIGNMENT,
                (row, index) -> new Round(roundId, row.getLong(1), DrlWire.roundStatus(row.getInt(2))),
                roundId).stream().findFirst();
        // Opening holds X on the round. The subsequent scope query holds the reviewed rows and signing milestones.
        if (round.isEmpty() || opening) {
            return round;
        }
        var target = classRoundId != null
                ? jdbc.queryForList(LOCK_CLASS, Long.class, classRoundId, roundId)
                : jdbc.queryForList(LOCK_FACULTY, Long.class, facultyRoundId, roundId);
        if (target.isEmpty()) {
            return Optional.empty();
        }
        if (facultyRoundId != null) {
            // Dossier completion owns X on one class. A faculty replacement fences all
            // affected classes in the same order before reading/changing their slots.
            var classes = jdbc.queryForList("SELECT ID FROM dbo.RLLopDot WHERE KhoaDotID=? ORDER BY ID",
                    Long.class, facultyRoundId);
            for (long id : classes) {
                jdbc.queryForList("SELECT ID FROM dbo.RLLopDot WITH(XLOCK,HOLDLOCK,INDEX(PK_RLLopDot)) WHERE ID=?",
                        Long.class, id);
            }
        }
        return round;
    }

    public void saveClass(long actor, Round round, Scope before, Long leaderId, Long advisorId,
                          String reason, byte[] version) {
        long id = before.classRoundId();
        DrlSqlSupport.requireCas(jdbc.update("""
                UPDATE dbo.RLLopDot SET LopTruongID = ?, GVCNID = ?
                WHERE ID = ? AND KhoaDotID = ? AND PhienBan = ?
                """, leaderId, advisorId, id, before.facultyRoundId(), version));
        long auditId = appendAudit(actor, action(round), "RLLopDot", id, reason);
        auditReference(auditId, "LopTruongID", before.leaderStudentId(), leaderId);
        auditReference(auditId, "GVCNID", before.advisorStaffId(), advisorId);
    }

    public void saveFaculty(long actor, Round round, Scope before, Long representativeId,
                            String reason, byte[] version) {
        long id = before.facultyRoundId();
        DrlSqlSupport.requireCas(jdbc.update("""
                UPDATE dbo.RLKhoaDot SET DaiDienKhoaID = ?
                WHERE ID = ? AND DotID = ? AND PhienBan = ?
                """, representativeId, id, round.id(), version));
        long auditId = appendAudit(actor, action(round), "RLKhoaDot", id, reason);
        auditReference(auditId, "DaiDienKhoaID", before.representativeStaffId(), representativeId);
    }

    public void open(long actor, long roundId, byte[] version, boolean reviewedAfterStart) {
        // Crossing the start during validation requires a new preview with the late-opening warning.
        int changed = jdbc.update("""
                UPDATE dbo.RLDot SET TrangThai = 1
                WHERE ID = ? AND PhienBan = ? AND TrangThai = 0 AND SYSUTCDATETIME() < KetThucSV
                    AND (? = 1 OR SYSUTCDATETIME() < BatDauSV)
                """, roundId, version, reviewedAfterStart);
        if (changed == 0 && !jdbc.queryForList("""
                SELECT ID FROM dbo.RLDot
                WHERE ID = ? AND PhienBan = ? AND TrangThai = 0 AND SYSUTCDATETIME() >= KetThucSV
                """, Long.class, roundId, version).isEmpty()) {
            throw DrlProblem.conflict("DRL_ROUND_SELF_DEADLINE_PASSED",
                    "Đã hết thời gian tự đánh giá. Hãy điều chỉnh lịch trước khi mở đợt.");
        }
        DrlSqlSupport.requireCas(changed);
        appendAudit(actor, "RL_MO_DOT", "RLDot", roundId, null);
    }

    private static String action(Round round) {
        return round.status() == RoundStatus.OPEN ? "RL_THAY_NGUOI" : "RL_PHAN_CONG";
    }

    private long appendAudit(long actor, String action, String type, long id, String reason) {
        return jdbc.execute((ConnectionCallback<Long>) connection -> audit.append(
                connection, actor, null, null, action, type, Long.toString(id), reason, null));
    }

    private void auditReference(long auditId, String field, Long before, Long after) {
        if (Objects.equals(before, after)) {
            return;
        }
        jdbc.update("""
                INSERT dbo.chi_tiet_nhat_ky_thao_tac
                    (nhat_ky_id, ten_truong, kieu_gia_tri, trang_thai_gia_tri_cu, trang_thai_gia_tri_moi,
                     tham_chieu_cu, tham_chieu_moi)
                VALUES (?, ?, N'tham_chieu', ?, ?, ?, ?)
                """, auditId, field, before == null ? "null" : "co_gia_tri", after == null ? "null" : "co_gia_tri",
                Objects.toString(before, null), Objects.toString(after, null));
    }
}
