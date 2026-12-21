package pbl6.ctsv.drl.repository.personal;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.math.BigDecimal;
import java.util.HashMap;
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

/** Personal projections and set-based score writes in the service's transaction. */
public final class DrlPersonalRepository {
    public record Row(long ballotId, long studentId, long roundId, long facultyRoundId, long classRoundId,
                      long classId, long semesterId, long formVersionId, String roundCode, String roundName,
                      RoundStatus status, Instant selfStartAt, Instant commonSelfDeadline, Instant extendedSelfDeadline,
                      boolean selfConfirmed, Instant selfConfirmedAt, Instant classLockedAt, int detailCount,
                      String storedTotal, String storedClassTotal, String lockedClassTotal, String lockedClassScoreSource) {
        public Row(long ballotId, long studentId, long roundId, long facultyRoundId, long classRoundId,
                   long classId, long semesterId, long formVersionId, String roundCode, String roundName,
                   RoundStatus status, Instant selfStartAt, Instant commonSelfDeadline, Instant extendedSelfDeadline,
                   boolean selfConfirmed, Instant selfConfirmedAt, Instant classLockedAt, int detailCount, String storedTotal) {
            this(ballotId, studentId, roundId, facultyRoundId, classRoundId, classId, semesterId, formVersionId,
                    roundCode, roundName, status, selfStartAt, commonSelfDeadline, extendedSelfDeadline,
                    selfConfirmed, selfConfirmedAt, classLockedAt, detailCount, storedTotal, null, null, null);
        }
    }
    public record Page(List<Row> rows, long total) {}

    private static final String COLUMNS = """
            p.ID AS BallotId, p.SinhVienID, d.ID AS RoundId, k.ID AS FacultyRoundId, l.ID AS ClassRoundId,
            l.LopID, d.HocKyID, d.BieuMauID, d.MaDot, d.TenDot, d.TrangThai, d.BatDauSV,
            d.KetThucSV, p.HanGiaHanSV, p.XacNhanSV, p.NgayXNSV, l.NgayChotLop,
            p.TongDiemLopChot, p.NguonDiemLopChot
            """;
    private static final String JOINS = """
            FROM dbo.RLPhieu p
            JOIN dbo.RLLopDot l ON l.ID=p.LopDotID
            JOIN dbo.RLKhoaDot k ON k.ID=l.KhoaDotID
            JOIN dbo.RLDot d ON d.ID=k.DotID
            """;
    // A class total requires complete pinned criteria, valid cells and valid group/ballot totals.
    // Missing or invalid class data stays null; a genuine saved zero remains 0.0.
    private static final String SCORE_COLUMNS = """
            , summary.DetailCount, summary.StoredTotal,
              CASE WHEN p.XacNhanLop=1 AND expected.CriteriaCount>0
                    AND summary.DetailCount=expected.CriteriaCount AND summary.FilledClassCount=expected.CriteriaCount
                    AND summary.InvalidClassCount=0 AND summary.StoredClassTotal<=m.DiemToiDa
                    AND NOT EXISTS (
                        SELECT 1 FROM dbo.RLPhieuDiemCT ct JOIN dbo.RLBieuMauCT c ON c.ID=ct.BieuMauCTID
                        JOIN dbo.RLNhomTieuChi n ON n.ID=c.NhomTieuChiID
                        WHERE ct.PhieuID=p.ID AND n.BieuMauID<>d.BieuMauID
                    ) AND NOT EXISTS (
                        SELECT 1 FROM dbo.RLPhieuDiemCT ct JOIN dbo.RLBieuMauCT c ON c.ID=ct.BieuMauCTID
                        JOIN dbo.RLNhomTieuChi n ON n.ID=c.NhomTieuChiID
                        WHERE ct.PhieuID=p.ID GROUP BY n.ID,n.DiemToiDa HAVING SUM(ct.DiemLop)>n.DiemToiDa
                    ) THEN summary.StoredClassTotal END AS StoredClassTotal
            """;
    private static final String SCORE_JOINS = """
            JOIN dbo.RLBieuMau m ON m.ID=d.BieuMauID
            CROSS APPLY (
                SELECT COUNT(*) AS CriteriaCount FROM dbo.RLBieuMauCT c
                JOIN dbo.RLNhomTieuChi n ON n.ID=c.NhomTieuChiID
                WHERE n.BieuMauID=d.BieuMauID AND c.LoaiDong=0
            ) expected
            OUTER APPLY (
                SELECT COUNT(*) AS DetailCount, SUM(ct.DiemCN) AS StoredTotal,
                       COUNT(ct.DiemLop) AS FilledClassCount, SUM(ct.DiemLop) AS StoredClassTotal,
                       SUM(CASE WHEN c.LoaiDong<>0 OR ct.DiemLop<0 OR ct.DiemLop>c.DiemToiDa
                                     OR ct.DiemLop%0.1<>0 THEN 1 ELSE 0 END) AS InvalidClassCount
                FROM dbo.RLPhieuDiemCT ct JOIN dbo.RLBieuMauCT c ON c.ID=ct.BieuMauCTID
                WHERE ct.PhieuID=p.ID
            ) summary
            """;
    private final JdbcTemplate jdbc;
    private final AuditWriter audit = new AuditWriter();

    public DrlPersonalRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<Row> find(long ballotId) {
        return jdbc.query("SELECT " + COLUMNS + SCORE_COLUMNS + JOINS + SCORE_JOINS + " WHERE p.ID=?",
                DrlPersonalRepository::row, ballotId).stream().findFirst();
    }

    public Page list(long studentId, RoundStatus status, int page, int size) {
        int state = DrlWire.statusValue(status);
        Long total = jdbc.queryForObject("SELECT COUNT_BIG(*) " + JOINS + " WHERE p.SinhVienID=? AND d.TrangThai=?",
                Long.class, studentId, state);
        // Return flags and aggregates from one statement without retaining ballot locks before
        // reading their parents. Confirmation owns an exclusive ballot lock before changing scores.
        var rows = jdbc.query("SELECT " + COLUMNS + SCORE_COLUMNS + JOINS + SCORE_JOINS + """
                WHERE p.SinhVienID=? AND d.TrangThai=?
                ORDER BY d.ID DESC, p.ID DESC OFFSET ? ROWS FETCH NEXT ? ROWS ONLY
                """, DrlPersonalRepository::row, studentId, state, (long) page * size, size);
        return new Page(rows, total == null ? 0 : total);
    }

    public Instant serverTime() {
        return DrlSqlSupport.serverTime(jdbc);
    }

    public void lock(Row row, boolean write) {
        lockExisting("SELECT ID FROM dbo.RLDot WITH (HOLDLOCK, INDEX(PK_RLDot)) WHERE ID=?", row.roundId());
        lockExisting("SELECT ID FROM dbo.RLKhoaDot WITH (HOLDLOCK, INDEX(PK_RLKhoaDot)) WHERE ID=? AND DotID=?",
                row.facultyRoundId(), row.roundId());
        lockExisting("SELECT ID FROM dbo.RLLopDot WITH (HOLDLOCK, INDEX(PK_RLLopDot)) WHERE ID=? AND KhoaDotID=?",
                row.classRoundId(), row.facultyRoundId());
        // A reader holds S on the ballot while it reads flags and child scores. Taking X here
        // prevents a writer from changing children then waiting to upgrade U when confirming.
        String hint = write ? "XLOCK, HOLDLOCK" : "HOLDLOCK";
        lockExisting("SELECT ID FROM dbo.RLPhieu WITH (" + hint + ", INDEX(PK_RLPhieu)) WHERE ID=? AND LopDotID=?",
                row.ballotId(), row.classRoundId());
        if (write) {
            DrlSqlSupport.lockScoreRange(jdbc, row.ballotId());
        }
    }

    private void lockExisting(String sql, Object... values) {
        if (jdbc.queryForList(sql, Long.class, values).isEmpty()) {
            throw DrlProblem.notFound();
        }
    }

    public Map<String, String> scores(long ballotId) {
        Map<String, String> result = new HashMap<>();
        jdbc.query("SELECT BieuMauCTID, DiemCN FROM dbo.RLPhieuDiemCT WHERE PhieuID=?", rs -> {
            result.put(rs.getString("BieuMauCTID"), score(rs, "DiemCN"));
        }, ballotId);
        return result;
    }

    public void save(long actor, Row row, ColumnScore score, boolean confirm, Instant now) {
        String payload = score.scores().stream().map(cell -> "{\"criterionId\":\"" + cell.criterionId()
                        + "\",\"selfScore\":" + (cell.value() == null ? "null" : cell.value()) + "}")
                .collect(Collectors.joining(",", "[", "]"));
        jdbc.update("""
                INSERT dbo.RLPhieuDiemCT(PhieuID, BieuMauCTID, DiemCN, DiemLop)
                SELECT ?, x.CriterionId, NULL, NULL
                FROM OPENJSON(?) WITH (CriterionId bigint '$.criterionId') x
                WHERE NOT EXISTS (SELECT 1 FROM dbo.RLPhieuDiemCT ct WHERE ct.PhieuID=? AND ct.BieuMauCTID=x.CriterionId)
                """, row.ballotId(), payload, row.ballotId());
        // Replace the column in one statement. Per-cell updates could violate a group ceiling
        // midway through a valid redistribution such as 60+40 -> 40+60.
        jdbc.update("""
                UPDATE ct SET DiemCN=x.SelfScore
                FROM dbo.RLPhieuDiemCT ct
                JOIN OPENJSON(?) WITH (CriterionId bigint '$.criterionId', SelfScore decimal(5,2) '$.selfScore') x
                  ON x.CriterionId=ct.BieuMauCTID
                WHERE ct.PhieuID=?
                """, payload, row.ballotId());
        if (confirm) {
            DrlSqlSupport.requireWrite(jdbc.update("""
                    UPDATE dbo.RLPhieu SET XacNhanSV=1, NgayXNSV=CONVERT(datetimeoffset(7), ?)
                    WHERE ID=? AND XacNhanSV=0
                    """, DrlWire.wire(now), row.ballotId()), "Personal confirmation could not update its locked ballot");
        }
        jdbc.execute((ConnectionCallback<Long>) connection -> audit.append(connection, actor, null, null,
                confirm ? "DRL_SELF_CONFIRMED" : "DRL_SELF_DRAFT_SAVED", "RLPhieu", Long.toString(row.ballotId()),
                null, null));
    }

    private static Row row(ResultSet rs, int index) throws SQLException {
        return new Row(rs.getLong("BallotId"), rs.getLong("SinhVienID"), rs.getLong("RoundId"),
                rs.getLong("FacultyRoundId"), rs.getLong("ClassRoundId"), rs.getLong("LopID"), rs.getLong("HocKyID"),
                rs.getLong("BieuMauID"), rs.getString("MaDot"), rs.getString("TenDot"),
                DrlWire.roundStatus(rs.getInt("TrangThai")), instant(rs, "BatDauSV"), instant(rs, "KetThucSV"),
                instant(rs, "HanGiaHanSV"), rs.getBoolean("XacNhanSV"), instant(rs, "NgayXNSV"),
                instant(rs, "NgayChotLop"), rs.getInt("DetailCount"), score(rs, "StoredTotal"),
                score(rs, "StoredClassTotal"), score(rs, "TongDiemLopChot"), rs.getString("NguonDiemLopChot"));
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
