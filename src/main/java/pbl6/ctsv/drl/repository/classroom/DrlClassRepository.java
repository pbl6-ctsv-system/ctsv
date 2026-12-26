package pbl6.ctsv.drl.repository.classroom;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.Optional;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.drl.dto.DrlWire;
import pbl6.ctsv.drl.dto.DrlWire.RoundStatus;
import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.drl.repository.DrlScoreSql;
import pbl6.ctsv.drl.repository.DrlSqlSupport;
import pbl6.ctsv.drl.service.scoring.DrlScoring.ColumnScore;
import pbl6.ctsv.shared.audit.AuditWriter;

/** Class-scoped projections, ordered locks and atomic column/snapshot writes. */
public final class DrlClassRepository {
    public record Classroom(long classRoundId, long facultyRoundId, long roundId, long classId, long facultyId,
                            long semesterId, long formVersionId, Long leaderId, Long advisorId, String roundCode,
                            String roundName, RoundStatus status, Instant selfStartAt, Instant selfDeadline,
                            Instant classStartAt, Instant classDeadline, Instant classLockedAt,
                            boolean advisorConfirmed, Instant advisorConfirmedAt) {}
    public record Ballot(long ballotId, long classRoundId, long studentId, boolean selfConfirmed, Instant selfConfirmedAt,
                         Instant extendedDeadline, boolean classScored, Instant classScoredAt,
                         String lockedTotal, String lockedSource, String selfTotal, String classTotal,
                         String officeTotal, String classRating, String finalRating) {}
    public record Cell(long ballotId, String criterionId, String selfScore, String classScore) {}
    public record Snapshot(long ballotId, String total, String source) {}
    public record AssignmentRoles(boolean leader, boolean advisor) {}

    private static final String CLASSES = """
            SELECT l.ID AS ClassRoundId, k.ID AS FacultyRoundId, d.ID AS RoundId, l.LopID, k.KhoaID,
                   d.HocKyID, d.BieuMauID, l.LopTruongID, l.GVCNID, d.MaDot, d.TenDot, d.TrangThai,
                   d.BatDauSV, d.KetThucSV, d.BatDauLop, d.KetThucLop, l.NgayChotLop, l.XacNhanGVCN, l.NgayXNGVCN
            FROM dbo.RLDot d JOIN dbo.RLKhoaDot k ON k.DotID=d.ID JOIN dbo.RLLopDot l ON l.KhoaDotID=k.ID
            """;
    private final JdbcTemplate jdbc;
    private final AuditWriter audit = new AuditWriter();

    public DrlClassRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record Milestones(Instant created, Instant submitted, Instant signed, Instant published,
                             String minutes, String summary, String leaderMinutes, String leaderSummary) {}

    public Map<Long, Milestones> milestones(List<Long> ids) {
        if (ids.isEmpty()) return Map.of();
        var rows = new HashMap<Long, Milestones>();
        jdbc.query("""
                SELECT l.ID,l.NgayLapHoSo,l.NgayGuiKhoa,l.NgayKhoaKy,a.published_at,s.minutes,s.summary,s.leader_minutes,s.leader_summary
                FROM OPENJSON(?) WITH (id bigint '$') wanted
                JOIN dbo.RLLopDot l ON l.ID=wanted.id
                JOIN dbo.RLKhoaDot k ON k.ID=l.KhoaDotID
                JOIN dbo.RLDot d ON d.ID=k.DotID
                OUTER APPLY (SELECT MAX(thoi_diem_tao) published_at FROM dbo.nhat_ky_thao_tac
                    WHERE d.TrangThai=2 AND hanh_dong=N'RL_CONG_BO' AND loai_doi_tuong=N'RLDot'
                        AND doi_tuong_id=d.ID HAVING COUNT_BIG(*)=1) a
                OUTER APPLY (
                    SELECT MAX(CASE WHEN v.LoaiVanBan=1 AND b.vai_tro_nguoi_ky='gvcn' THEN slot.state END) minutes,
                           MAX(CASE WHEN v.LoaiVanBan=1 AND b.vai_tro_nguoi_ky='lop_truong' THEN slot.state END) leader_minutes,
                           MAX(CASE WHEN v.LoaiVanBan=2 AND b.vai_tro_nguoi_ky='lop_truong' THEN slot.state END) leader_summary,
                           MAX(CASE WHEN v.LoaiVanBan=2 AND b.vai_tro_nguoi_ky='gvcn' THEN slot.state END) summary
                    FROM dbo.RLVanBanKy v
                    JOIN dbo.yeu_cau_ky r ON r.phien_ban_van_ban_id=v.PhienBanVanBanID
                    JOIN dbo.buoc_ky b ON b.yeu_cau_ky_id=r.id AND b.vai_tro_nguoi_ky IN ('gvcn','lop_truong')
                    LEFT JOIN dbo.RLLenhKy x ON x.BuocKyID=b.id AND x.KetThuc IS NULL
                    CROSS APPLY (VALUES (CASE WHEN b.trang_thai='signed' THEN 'SIGNED'
                        WHEN x.TrangThai IN ('PENDING_SAVE','PENDING_RECONCILIATION','IN_PROGRESS') THEN x.TrangThai
                        WHEN b.trang_thai='prepared' THEN 'PREPARED' END)) slot(state)
                    WHERE v.LopDotID=l.ID AND l.NgayLapHoSo IS NOT NULL
                ) s
                """, rs -> {
            rows.put(rs.getLong("ID"), new Milestones(instant(rs, "NgayLapHoSo"), instant(rs, "NgayGuiKhoa"),
                    instant(rs, "NgayKhoaKy"), instant(rs, "published_at"), rs.getString("minutes"), rs.getString("summary"),
                    rs.getString("leader_minutes"), rs.getString("leader_summary")));
        }, ids.toString());
        return rows;
    }

    public Optional<Classroom> find(long id) {
        return jdbc.query(CLASSES + " WHERE l.ID=?", DrlClassRepository::classroom, id).stream().findFirst();
    }

    public AssignmentRoles assignedRoles(Long studentId, Long staffId) {
        return jdbc.queryForObject("""
                SELECT CASE WHEN EXISTS (
                    SELECT 1 FROM dbo.RLLopDot l
                    JOIN dbo.RLKhoaDot k ON k.ID=l.KhoaDotID JOIN dbo.RLDot d ON d.ID=k.DotID
                    WHERE l.LopTruongID=? AND l.LopTruongID IS NOT NULL AND d.TrangThai IN (1,2)
                ) THEN 1 ELSE 0 END AS IsLeader,
                CASE WHEN EXISTS (
                    SELECT 1 FROM dbo.RLLopDot l
                    JOIN dbo.RLKhoaDot k ON k.ID=l.KhoaDotID JOIN dbo.RLDot d ON d.ID=k.DotID
                    WHERE l.GVCNID=? AND l.GVCNID IS NOT NULL AND d.TrangThai IN (1,2)
                ) THEN 1 ELSE 0 END AS IsAdvisor
                """, (rs, index) -> new AssignmentRoles(rs.getBoolean("IsLeader"), rs.getBoolean("IsAdvisor")),
                studentId, staffId);
    }

    public List<Classroom> assigned(Long studentId, Long staffId, boolean leader, boolean advisor, RoundStatus status) {
        return jdbc.query(CLASSES + """
                WHERE d.TrangThai=? AND ((?=1 AND l.LopTruongID=?) OR (?=1 AND l.GVCNID=?))
                ORDER BY d.ID DESC, l.ID
                """, DrlClassRepository::classroom, DrlWire.statusValue(status), leader ? 1 : 0,
                studentId, advisor ? 1 : 0, staffId);
    }

    private static final String BALLOT = """
            SELECT p.ID,p.LopDotID,p.SinhVienID,p.XacNhanSV,p.NgayXNSV,p.HanGiaHanSV,p.XacNhanLop,p.NgayXNLop,
                   p.TongDiemLopChot,p.NguonDiemLopChot,
            """;
    private static final String WITHOUT_TOTALS = BALLOT + """
                   NULL AS SelfTotal, NULL AS StoredClassTotal, NULL AS TongDiemCTSV,
                   NULL AS XepLoaiLop, NULL AS XepLoai FROM dbo.RLPhieu p
            """;

    public List<Ballot> ballots(long classRoundId) {
        return jdbc.query(WITHOUT_TOTALS + " WHERE p.LopDotID=? ORDER BY p.ID", DrlClassRepository::ballot, classRoundId);
    }

    /** Keep flags, timestamps and totals in one projection, even if the leader saves during label lookup. */
    public List<Ballot> scoredRoster(long classRoundId) {
        return jdbc.query(BALLOT + "r.TongDiemCTSV,r.XepLoaiLop,r.XepLoai, CASE WHEN p.XacNhanSV=1 THEN summary.StoredTotal END AS SelfTotal, "
                + DrlScoreSql.CLASS_TOTAL + """
                FROM dbo.RLPhieu p
                JOIN dbo.RLKetQuaSV r ON r.PhieuID=p.ID
                JOIN dbo.RLLopDot l ON l.ID=p.LopDotID
                JOIN dbo.RLKhoaDot k ON k.ID=l.KhoaDotID
                JOIN dbo.RLDot d ON d.ID=k.DotID
                """ + DrlScoreSql.JOINS + " WHERE p.LopDotID=? ORDER BY p.ID",
                DrlClassRepository::ballot, classRoundId);
    }

    /** A ballot command must not scan siblings while it owns an exclusive lock on its target. */
    public Optional<Ballot> findBallot(long classRoundId, long ballotId) {
        return jdbc.query(WITHOUT_TOTALS + " WHERE p.ID=? AND p.LopDotID=?",
                DrlClassRepository::ballot, ballotId, classRoundId).stream().findFirst();
    }

    /** Never project an unconfirmed self-assessment into the class service. */
    private static final String CELLS = """
            SELECT p.ID AS PhieuID,ct.BieuMauCTID,
                   CASE WHEN p.XacNhanSV=1 THEN ct.DiemCN END AS DiemCN,
                   CASE WHEN p.XacNhanLop=1 THEN ct.DiemLop END AS DiemLop
            FROM dbo.RLPhieu p JOIN dbo.RLPhieuDiemCT ct ON ct.PhieuID=p.ID
            WHERE p.LopDotID=?
            """;

    public List<Cell> ballotCells(long classRoundId, long ballotId) {
        return jdbc.query(CELLS + " AND p.ID=? ORDER BY ct.BieuMauCTID", DrlClassRepository::cell,
                classRoundId, ballotId);
    }

    public List<Cell> cells(long classRoundId) {
        return jdbc.query(CELLS + " ORDER BY p.ID,ct.BieuMauCTID", DrlClassRepository::cell, classRoundId);
    }

    private static Cell cell(ResultSet rs, int index) throws SQLException {
        return new Cell(rs.getLong("PhieuID"), rs.getString("BieuMauCTID"), score(rs, "DiemCN"), score(rs, "DiemLop"));
    }

    public Instant serverTime() {
        return DrlSqlSupport.serverTime(jdbc);
    }

    public void lockClass(Classroom row, boolean exclusive) {
        lockClass(row, exclusive, false);
    }

    public void lockClass(Classroom row, boolean exclusive, boolean submittingFaculty) {
        lock("SELECT ID FROM dbo.RLDot WITH(HOLDLOCK,INDEX(PK_RLDot)) WHERE ID=?", row.roundId());
        String facultyHint = submittingFaculty ? "XLOCK,HOLDLOCK" : "HOLDLOCK";
        lock("SELECT ID FROM dbo.RLKhoaDot WITH(" + facultyHint + ",INDEX(PK_RLKhoaDot)) WHERE ID=? AND DotID=?",
                row.facultyRoundId(), row.roundId());
        String hint = exclusive ? "XLOCK,HOLDLOCK" : "HOLDLOCK";
        lock("SELECT ID FROM dbo.RLLopDot WITH(" + hint + ",INDEX(PK_RLLopDot)) WHERE ID=? AND KhoaDotID=?",
                row.classRoundId(), row.facultyRoundId());
    }

    public void lockBallot(long classRoundId, long ballotId, boolean write) {
        String hint = write ? "XLOCK,HOLDLOCK" : "HOLDLOCK";
        lock("SELECT ID FROM dbo.RLPhieu WITH(" + hint + ",INDEX(PK_RLPhieu)) WHERE ID=? AND LopDotID=?",
                ballotId, classRoundId);
        if (write) {
            DrlSqlSupport.lockScoreRange(jdbc, ballotId);
        }
    }

    public void lockBallots(long classRoundId) {
        // The exclusive class lock prevents new commands from reaching a child while closing.
        jdbc.queryForList("SELECT ID FROM dbo.RLPhieu WITH(XLOCK,HOLDLOCK,INDEX(IX_RLPhieu_LopDot_ID)) "
                + "WHERE LopDotID=? ORDER BY ID", Long.class, classRoundId);
    }

    private void lock(String sql, Object... values) {
        if (jdbc.queryForList(sql, Long.class, values).isEmpty()) {
            throw DrlProblem.notFound();
        }
    }

    public void save(long actor, Ballot row, ColumnScore score, Instant now) {
        String payload = score.scores().stream().map(cell -> "{\"criterionId\":\"" + cell.criterionId()
                + "\",\"classScore\":" + cell.value() + "}").collect(Collectors.joining(",", "[", "]"));
        jdbc.update("""
                INSERT dbo.RLPhieuDiemCT(PhieuID,BieuMauCTID,DiemCN,DiemLop)
                SELECT ?,x.CriterionId,NULL,NULL FROM OPENJSON(?) WITH(CriterionId bigint '$.criterionId') x
                WHERE NOT EXISTS(SELECT 1 FROM dbo.RLPhieuDiemCT ct WHERE ct.PhieuID=? AND ct.BieuMauCTID=x.CriterionId)
                """, row.ballotId(), payload, row.ballotId());
        jdbc.update("""
                UPDATE ct SET DiemLop=x.ClassScore
                FROM dbo.RLPhieuDiemCT ct WITH (INDEX(UQ_RLPhieuDiemCT_Phieu_TieuChi))
                JOIN OPENJSON(?) WITH(CriterionId bigint '$.criterionId',ClassScore decimal(5,2) '$.classScore') x
                  ON x.CriterionId=ct.BieuMauCTID WHERE ct.PhieuID=?
                """, payload, row.ballotId());
        DrlSqlSupport.requireWrite(jdbc.update("""
                UPDATE dbo.RLPhieu SET XacNhanLop=1,NgayXNLop=CONVERT(datetimeoffset(7),?) WHERE ID=?
                """, DrlWire.wire(now), row.ballotId()), "Locked class ballot could not be saved");
        append(actor, "DRL_CLASS_SCORE_SAVED", "RLPhieu", row.ballotId());
    }

    public void close(long actor, Classroom classroom, List<Snapshot> snapshots, Instant now) {
        String payload = snapshots.stream().map(value -> "{\"ballotId\":" + value.ballotId()
                + ",\"total\":" + value.total() + ",\"source\":\"" + value.source() + "\"}")
                .collect(Collectors.joining(",", "[", "]"));
        jdbc.update("""
                UPDATE p SET TongDiemLopChot=x.Total,NguonDiemLopChot=x.Source
                FROM dbo.RLPhieu p JOIN OPENJSON(?) WITH(BallotId bigint '$.ballotId',
                    Total decimal(5,2) '$.total',Source nvarchar(32) '$.source') x ON x.BallotId=p.ID
                WHERE p.LopDotID=?
                """, payload, classroom.classRoundId());
        append(actor, "RL_CHOT_LOP", "RLLopDot", classroom.classRoundId());
        DrlSqlSupport.requireWrite(jdbc.update("""
                UPDATE dbo.RLLopDot SET NgayChotLop=CONVERT(datetimeoffset(7),?) WHERE ID=? AND NgayChotLop IS NULL
                """, DrlWire.wire(now), classroom.classRoundId()), "Locked class could not be closed");
    }

    private void append(long actor, String action, String type, long id) {
        jdbc.execute((ConnectionCallback<Long>) connection -> audit.append(connection, actor, null, null,
                action, type, Long.toString(id), null, null));
    }

    private static Classroom classroom(ResultSet rs, int index) throws SQLException {
        return new Classroom(rs.getLong("ClassRoundId"), rs.getLong("FacultyRoundId"), rs.getLong("RoundId"),
                rs.getLong("LopID"), rs.getLong("KhoaID"), rs.getLong("HocKyID"), rs.getLong("BieuMauID"),
                rs.getObject("LopTruongID", Long.class), rs.getObject("GVCNID", Long.class), rs.getString("MaDot"),
                rs.getString("TenDot"), DrlWire.roundStatus(rs.getInt("TrangThai")), instant(rs, "BatDauSV"),
                instant(rs, "KetThucSV"), instant(rs, "BatDauLop"), instant(rs, "KetThucLop"), instant(rs, "NgayChotLop"),
                rs.getBoolean("XacNhanGVCN"), instant(rs, "NgayXNGVCN"));
    }

    private static Ballot ballot(ResultSet rs, int index) throws SQLException {
        return new Ballot(rs.getLong("ID"), rs.getLong("LopDotID"), rs.getLong("SinhVienID"), rs.getBoolean("XacNhanSV"),
                instant(rs, "NgayXNSV"), instant(rs, "HanGiaHanSV"), rs.getBoolean("XacNhanLop"), instant(rs, "NgayXNLop"),
                score(rs, "TongDiemLopChot"), rs.getString("NguonDiemLopChot"),
                score(rs, "SelfTotal"), score(rs, "StoredClassTotal"), score(rs, "TongDiemCTSV"),
                rs.getString("XepLoaiLop"), rs.getString("XepLoai"));
    }

    private static Instant instant(ResultSet rs, String field) throws SQLException {
        var value = rs.getObject(field, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    private static String score(ResultSet rs, String field) throws SQLException {
        BigDecimal value = rs.getBigDecimal(field);
        return value == null ? null : value.setScale(1).toPlainString();
    }
}
