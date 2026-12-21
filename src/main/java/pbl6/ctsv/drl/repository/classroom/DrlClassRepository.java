package pbl6.ctsv.drl.repository.classroom;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.drl.dto.DrlWire;
import pbl6.ctsv.drl.dto.DrlWire.RoundStatus;
import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.drl.repository.DrlSqlSupport;
import pbl6.ctsv.drl.service.scoring.DrlScoring.ColumnScore;
import pbl6.ctsv.shared.audit.AuditWriter;

/** Class-scoped projections, ordered locks and atomic column/snapshot writes. */
public final class DrlClassRepository {
    public record Classroom(long classRoundId, long facultyRoundId, long roundId, long classId, long facultyId,
                            long semesterId, long formVersionId, Long leaderId, Long advisorId, String roundCode,
                            String roundName, RoundStatus status, Instant selfStartAt, Instant selfDeadline,
                            Instant classStartAt, Instant classDeadline, Instant classLockedAt) {}
    public record Ballot(long ballotId, long classRoundId, long studentId, boolean selfConfirmed, Instant selfConfirmedAt,
                         Instant extendedDeadline, boolean classScored, Instant classScoredAt,
                         String lockedTotal, String lockedSource) {}
    public record Cell(long ballotId, String criterionId, String selfScore, String classScore) {}
    public record Totals(long ballotId, String selfTotal, String classTotal) {}
    public record Snapshot(long ballotId, String total, String source) {}
    public record AssignmentRoles(boolean leader, boolean advisor) {}

    private static final String CLASSES = """
            SELECT l.ID AS ClassRoundId, k.ID AS FacultyRoundId, d.ID AS RoundId, l.LopID, k.KhoaID,
                   d.HocKyID, d.BieuMauID, l.LopTruongID, l.GVCNID, d.MaDot, d.TenDot, d.TrangThai,
                   d.BatDauSV, d.KetThucSV, d.BatDauLop, d.KetThucLop, l.NgayChotLop
            FROM dbo.RLDot d JOIN dbo.RLKhoaDot k ON k.DotID=d.ID JOIN dbo.RLLopDot l ON l.KhoaDotID=k.ID
            """;
    private final JdbcTemplate jdbc;
    private final AuditWriter audit = new AuditWriter();

    public DrlClassRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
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

    public List<Ballot> ballots(long classRoundId) {
        return jdbc.query("""
                SELECT ID,LopDotID,SinhVienID,XacNhanSV,NgayXNSV,HanGiaHanSV,XacNhanLop,NgayXNLop,
                       TongDiemLopChot,NguonDiemLopChot FROM dbo.RLPhieu WHERE LopDotID=? ORDER BY ID
                """, DrlClassRepository::ballot, classRoundId);
    }

    /** A ballot command must not scan siblings while it owns an exclusive lock on its target. */
    public Optional<Ballot> findBallot(long classRoundId, long ballotId) {
        return jdbc.query("""
                SELECT ID,LopDotID,SinhVienID,XacNhanSV,NgayXNSV,HanGiaHanSV,XacNhanLop,NgayXNLop,
                       TongDiemLopChot,NguonDiemLopChot FROM dbo.RLPhieu WHERE ID=? AND LopDotID=?
                """, DrlClassRepository::ballot, ballotId, classRoundId).stream().findFirst();
    }

    /** Never project an unconfirmed self-assessment into the class service. */
    public List<Cell> cells(long classRoundId) {
        return jdbc.query("""
                SELECT p.ID AS PhieuID,ct.BieuMauCTID,
                       CASE WHEN p.XacNhanSV=1 THEN ct.DiemCN ELSE NULL END AS DiemCN,
                       CASE WHEN p.XacNhanLop=1 THEN ct.DiemLop ELSE NULL END AS DiemLop
                FROM dbo.RLPhieu p JOIN dbo.RLPhieuDiemCT ct ON ct.PhieuID=p.ID
                WHERE p.LopDotID=? ORDER BY p.ID,ct.BieuMauCTID
                """, (rs, index) -> new Cell(rs.getLong("PhieuID"), rs.getString("BieuMauCTID"),
                score(rs, "DiemCN"), score(rs, "DiemLop")), classRoundId);
    }

    /**
     * Aggregates the complete class without returning each stored criterion to a list reader.
     * A class total requires complete pinned criteria, valid cells and valid group/ballot totals.
     * Missing or invalid class data stays null; a genuine saved zero remains 0.0.
     */
    public Map<Long, Totals> totals(long classRoundId) {
        return jdbc.query("""
                SELECT p.ID,
                       CASE WHEN p.XacNhanSV=1 THEN summary.SelfTotal END AS SelfTotal,
                       CASE WHEN p.XacNhanLop=1 AND expected.CriteriaCount>0
                            AND summary.DetailCount=expected.CriteriaCount AND summary.FilledCount=expected.CriteriaCount
                            AND summary.InvalidCount=0 AND summary.ClassTotal<=m.DiemToiDa
                            AND NOT EXISTS (
                                SELECT 1 FROM dbo.RLPhieuDiemCT ct
                                JOIN dbo.RLBieuMauCT c ON c.ID=ct.BieuMauCTID
                                JOIN dbo.RLNhomTieuChi n ON n.ID=c.NhomTieuChiID
                                WHERE ct.PhieuID=p.ID AND n.BieuMauID<>d.BieuMauID
                            )
                            AND NOT EXISTS (
                                SELECT 1 FROM dbo.RLPhieuDiemCT ct
                                JOIN dbo.RLBieuMauCT c ON c.ID=ct.BieuMauCTID
                                JOIN dbo.RLNhomTieuChi n ON n.ID=c.NhomTieuChiID
                                WHERE ct.PhieuID=p.ID GROUP BY n.ID,n.DiemToiDa
                                HAVING SUM(ct.DiemLop)>n.DiemToiDa
                            ) THEN summary.ClassTotal END AS ClassTotal
                FROM dbo.RLPhieu p
                JOIN dbo.RLLopDot l ON l.ID=p.LopDotID
                JOIN dbo.RLKhoaDot k ON k.ID=l.KhoaDotID
                JOIN dbo.RLDot d ON d.ID=k.DotID
                JOIN dbo.RLBieuMau m ON m.ID=d.BieuMauID
                CROSS APPLY (
                    SELECT COUNT(*) AS CriteriaCount FROM dbo.RLBieuMauCT c
                    JOIN dbo.RLNhomTieuChi n ON n.ID=c.NhomTieuChiID
                    WHERE n.BieuMauID=d.BieuMauID AND c.LoaiDong=0
                ) expected
                OUTER APPLY (
                    SELECT COUNT(*) AS DetailCount, COUNT(ct.DiemLop) AS FilledCount,
                           SUM(ct.DiemCN) AS SelfTotal,
                           SUM(ct.DiemLop) AS ClassTotal,
                           SUM(CASE WHEN c.LoaiDong<>0
                                    OR ct.DiemLop<0 OR ct.DiemLop>c.DiemToiDa OR ct.DiemLop%0.1<>0
                                    THEN 1 ELSE 0 END) AS InvalidCount
                    FROM dbo.RLPhieuDiemCT ct JOIN dbo.RLBieuMauCT c ON c.ID=ct.BieuMauCTID
                    JOIN dbo.RLNhomTieuChi n ON n.ID=c.NhomTieuChiID WHERE ct.PhieuID=p.ID
                ) summary
                WHERE p.LopDotID=?
                """, (rs, index) -> new Totals(rs.getLong("ID"), score(rs, "SelfTotal"), score(rs, "ClassTotal")),
                classRoundId).stream().collect(Collectors.toMap(Totals::ballotId, value -> value));
    }

    public Instant serverTime() {
        return DrlSqlSupport.serverTime(jdbc);
    }

    public void lockClass(Classroom row, boolean exclusive) {
        lock("SELECT ID FROM dbo.RLDot WITH(HOLDLOCK,INDEX(PK_RLDot)) WHERE ID=?", row.roundId());
        lock("SELECT ID FROM dbo.RLKhoaDot WITH(HOLDLOCK,INDEX(PK_RLKhoaDot)) WHERE ID=? AND DotID=?",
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
                UPDATE ct SET DiemLop=x.ClassScore FROM dbo.RLPhieuDiemCT ct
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
                instant(rs, "KetThucSV"), instant(rs, "BatDauLop"), instant(rs, "KetThucLop"), instant(rs, "NgayChotLop"));
    }

    private static Ballot ballot(ResultSet rs, int index) throws SQLException {
        return new Ballot(rs.getLong("ID"), rs.getLong("LopDotID"), rs.getLong("SinhVienID"), rs.getBoolean("XacNhanSV"),
                instant(rs, "NgayXNSV"), instant(rs, "HanGiaHanSV"), rs.getBoolean("XacNhanLop"), instant(rs, "NgayXNLop"),
                score(rs, "TongDiemLopChot"), rs.getString("NguonDiemLopChot"));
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
