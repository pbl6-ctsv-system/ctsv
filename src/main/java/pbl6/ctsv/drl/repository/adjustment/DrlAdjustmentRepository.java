package pbl6.ctsv.drl.repository.adjustment;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.drl.dto.DrlWire;
import pbl6.ctsv.drl.dto.adjustment.DrlAdjustmentResponse.Entry;
import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.drl.repository.DrlSqlSupport;
import pbl6.ctsv.shared.audit.AuditWriter;

public final class DrlAdjustmentRepository {
    public record ScoreRow(long ballot, long student, String locked, String source, String classRating,
                           String office, String total, String rating, boolean published) {}
    public record Saved(Entry entry, String fingerprint) {}
    public record Change(long ballot, long form, int number, String before, String after, String beforeThreshold,
                         String afterThreshold, String reason, long file, long actor, UUID key, String fingerprint,
                         boolean correction) {}

    private static final String SCORES = """
            SELECT PhieuID,SinhVienID,TongDiemLopChot,NguonDiemLopChot,XepLoaiLop,TongDiemCTSV,DiemCuoi,XepLoai,DaCongBo
            FROM dbo.RLKetQuaSV WHERE LopDotID=? AND TongDiemLopChot IS NOT NULL
            """;
    private static final String HISTORY = """
            SELECT a.ID,a.PhieuID,a.LanDieuChinh,a.TongDiemTruoc,a.TongDiemSau,
                   old.TenXepLoai AS BeforeLabel,cur.TenXepLoai AS AfterLabel,a.LyDo,a.TepToTrinhID,
                   a.NguoiDieuChinhID,a.ThoiDiemDieuChinh,a.MaBamYeuCau
            FROM dbo.RLDieuChinhDiem a
            JOIN dbo.RLXepLoai old ON old.ID=a.XepLoaiTruocID
            JOIN dbo.RLXepLoai cur ON cur.ID=a.XepLoaiSauID
            """;
    private final JdbcTemplate jdbc;
    private final AuditWriter audit = new AuditWriter();

    public DrlAdjustmentRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record Candidate(long ballot, long student, long root, long classId, long facultyRound,
                            long unit, boolean adjusted) {}

    public record LookupScope(String maximum, boolean published) {}

    public LookupScope lookupScope(long round) {
        return jdbc.query("""
                SELECT m.DiemToiDa,d.TrangThai FROM dbo.RLDot d JOIN dbo.RLBieuMau m ON m.ID=d.BieuMauID
                WHERE d.ID=? AND d.TrangThai IN (1,2)
                """, (rs, i) -> new LookupScope(rs.getBigDecimal(1).toPlainString(), rs.getInt(2) == 2), round)
                .stream().findFirst().orElseThrow(DrlProblem::notFound);
    }

    // Only identifiers and presence of history. The result view is read for the requested page only.
    public List<Candidate> candidates(long round) {
        return jdbc.query("""
                SELECT p.ID,p.SinhVienID,l.ID,l.LopID,k.ID,k.KhoaID,
                       CASE WHEN EXISTS (SELECT 1 FROM dbo.RLDieuChinhDiem a WHERE a.PhieuID=p.ID)
                            THEN 1 ELSE 0 END
                FROM dbo.RLKhoaDot k JOIN dbo.RLLopDot l ON l.KhoaDotID=k.ID
                JOIN dbo.RLPhieu p ON p.LopDotID=l.ID
                WHERE k.DotID=? AND l.NgayChotLop IS NOT NULL AND l.NgayKhoaKy IS NOT NULL
                  AND p.TongDiemLopChot IS NOT NULL ORDER BY p.ID
                """, (rs, i) -> new Candidate(rs.getLong(1), rs.getLong(2), rs.getLong(3), rs.getLong(4),
                    rs.getLong(5), rs.getLong(6), rs.getBoolean(7)), round);
    }

    public Map<Long, ScoreRow> pageScores(long round, List<Long> ballots, boolean published) {
        if (ballots.isEmpty()) return Map.of();
        var rows = jdbc.query("""
                SELECT r.PhieuID,r.SinhVienID,r.TongDiemLopChot,r.NguonDiemLopChot,r.XepLoaiLop,
                       r.TongDiemCTSV,r.DiemCuoi,r.XepLoai,r.DaCongBo
                FROM dbo.RLKetQuaSV r JOIN dbo.RLLopDot l ON l.ID=r.LopDotID
                JOIN OPENJSON(?) WITH (ballot bigint '$') requested ON requested.ballot=r.PhieuID
                WHERE r.DotID=? AND r.DaCongBo=? AND l.NgayKhoaKy IS NOT NULL
                    AND l.NgayChotLop IS NOT NULL AND r.TongDiemLopChot IS NOT NULL
                """, DrlAdjustmentRepository::score, ballots.toString(), round, published);
        return rows.stream().collect(java.util.stream.Collectors.toMap(ScoreRow::ballot, row -> row));
    }

    public long count(long root) {
        return jdbc.queryForObject("""
                SELECT COUNT_BIG(*) FROM dbo.RLPhieu WHERE LopDotID=? AND TongDiemLopChot IS NOT NULL
                """, Long.class, root);
    }

    public List<ScoreRow> page(long root, int page, int size) {
        return jdbc.query(SCORES + " ORDER BY PhieuID OFFSET ? ROWS FETCH NEXT ? ROWS ONLY",
                DrlAdjustmentRepository::score, root, (long) page * size, size);
    }

    public ScoreRow require(long root, long ballot) {
        return jdbc.query(SCORES + " AND PhieuID=?", DrlAdjustmentRepository::score, root, ballot)
                .stream().findFirst().orElseThrow(DrlProblem::notFound);
    }

    public long historyCount(long ballot) {
        return jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.RLDieuChinhDiem WHERE PhieuID=?", Long.class, ballot);
    }

    public List<Entry> history(long ballot, int page, int size) {
        return jdbc.query(HISTORY + """
                 WHERE a.PhieuID=? ORDER BY a.LanDieuChinh DESC OFFSET ? ROWS FETCH NEXT ? ROWS ONLY
                """, (rs, index) -> entry(rs), ballot, (long) page * size, size);
    }

    public void lockCommand(long actor, UUID key) {
        DrlSqlSupport.acquireCommandLock(jdbc, DrlSqlSupport.LockProbe.ADJUSTMENT,
                "drl:adjust:" + actor + ":" + key, "Cannot lock adjustment command");
    }

    public Optional<Saved> receipt(long actor, UUID key) {
        return jdbc.query(HISTORY + " WHERE a.NguoiDieuChinhID=? AND a.MaChongTrung=CONVERT(uniqueidentifier,?)",
                (rs, index) -> new Saved(entry(rs), rs.getString("MaBamYeuCau")), actor, key.toString())
                .stream().findFirst();
    }

    public boolean linked(long ballot, long file) {
        return !jdbc.queryForList("""
                SELECT TOP (1) ID FROM dbo.RLDieuChinhDiem WHERE PhieuID=? AND TepToTrinhID=?
                """, Long.class, ballot, file).isEmpty();
    }

    public boolean usedByClass(long root, long file) {
        return !jdbc.queryForList("""
                SELECT TOP (1) a.ID FROM dbo.RLDieuChinhDiem a JOIN dbo.RLPhieu p ON p.ID=a.PhieuID
                WHERE a.TepToTrinhID=? AND p.LopDotID=?
                """, Long.class, file, root).isEmpty();
    }

    public Entry append(long round, Change change) {
        long revision = jdbc.query("""
                UPDATE dbo.RLDotPhienBanKetQua SET PhienBanKetQua=PhienBanKetQua+1
                OUTPUT inserted.PhienBanKetQua WHERE DotID=?
                """, (rs, index) -> rs.getLong(1), round).stream().findFirst().orElseThrow(DrlProblem::notFound);
        int changed = jdbc.update("""
                INSERT dbo.RLDieuChinhDiem(PhieuID,LanDieuChinh,TongDiemTruoc,TongDiemSau,XepLoaiTruocID,
                    XepLoaiSauID,LyDo,TepToTrinhID,NguoiDieuChinhID,ThoiDiemDieuChinh,PhienBanKetQuaSau,
                    MaChongTrung,MaBamYeuCau)
                SELECT ?,?,?,?,old.ID,cur.ID,?,?,?,TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00'),?,
                       CONVERT(uniqueidentifier,?),?
                FROM dbo.RLXepLoai old JOIN dbo.RLXepLoai cur ON cur.BieuMauID=old.BieuMauID
                WHERE old.BieuMauID=? AND old.DiemToiThieu=? AND cur.DiemToiThieu=?
                """, change.ballot(), change.number(), new BigDecimal(change.before()), new BigDecimal(change.after()),
                change.reason(), change.file(), change.actor(), revision, change.key().toString(), change.fingerprint(),
                change.form(), new BigDecimal(change.beforeThreshold()), new BigDecimal(change.afterThreshold()));
        DrlSqlSupport.requireWrite(changed, "Missing pinned adjustment rating");
        Entry saved = receipt(change.actor(), change.key()).orElseThrow(DrlProblem::notFound).entry();
        String action = change.correction() ? "DINH_CHINH_DIEM" : "DIEU_CHINH_DIEM";
        jdbc.execute((ConnectionCallback<Void>) connection -> {
            audit.append(connection, change.actor(), null, null, action, "RLDieuChinhDiem", saved.adjustmentId(),
                    change.reason(), Map.of("ballotId", saved.ballotId(), "adjustmentNumber", Integer.toString(saved.adjustmentNumber()),
                            "previousScore", saved.previousScore(), "finalScore", saved.finalScore()));
            return null;
        });
        return saved;
    }

    private static ScoreRow score(ResultSet rs, int index) throws SQLException {
        return new ScoreRow(rs.getLong("PhieuID"), rs.getLong("SinhVienID"), decimal(rs, "TongDiemLopChot"),
                rs.getString("NguonDiemLopChot"), rs.getString("XepLoaiLop"), decimal(rs, "TongDiemCTSV"),
                decimal(rs, "DiemCuoi"), rs.getString("XepLoai"), rs.getBoolean("DaCongBo"));
    }

    private static Entry entry(ResultSet rs) throws SQLException {
        return new Entry(rs.getString("ID"), rs.getString("PhieuID"), rs.getInt("LanDieuChinh"),
                decimal(rs, "TongDiemTruoc"), decimal(rs, "TongDiemSau"), rs.getString("BeforeLabel"),
                rs.getString("AfterLabel"), rs.getString("LyDo"), rs.getString("TepToTrinhID"),
                rs.getString("NguoiDieuChinhID"),
                DrlWire.wire(rs.getObject("ThoiDiemDieuChinh", OffsetDateTime.class).toInstant()), List.of("downloadPdf"));
    }

    private static String decimal(ResultSet rs, String field) throws SQLException {
        var value = rs.getBigDecimal(field);
        return value == null ? null : value.setScale(1).toPlainString();
    }
}
