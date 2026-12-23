package pbl6.ctsv.drl.repository.signing;

import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.shared.ca.CaPdfPreflight;
import pbl6.ctsv.shared.files.ManagedFiles;

/** No locks across storage I/O. Re-evaluate the milestone after the caller locks the class. */
public final class DrlSigningCompanion {
    public static final class Changed extends RuntimeException {}
    public record Snapshot(long attemptId, List<Part> signed) {}
    private record Part(boolean companion, long version, long request, long requestVersion, String state,
                        long slot, String role, long command, long commandVersion, long receipt, long result,
                        int sequence, long file, String sha256) {}

    private final JdbcTemplate jdbc;
    private final ManagedFiles files;

    public DrlSigningCompanion(JdbcTemplate jdbc, ManagedFiles files) {
        this.jdbc = jdbc;
        this.files = files;
    }

    public Snapshot verify(long attemptId) {
        var snapshot = current(attemptId);
        if (snapshot.signed().isEmpty()) return snapshot;
        var other = snapshot.signed().stream().filter(Part::companion)
                .max(java.util.Comparator.comparingInt(Part::sequence)).orElseThrow(DrlSigningCompanion::invalid);
        var pdf = files.read(other.file());
        if (pdf.id() != other.file() || !other.sha256().equals(pdf.sha256())
                || !other.sha256().equals(CaPdfPreflight.sha256(pdf.bytes()))) throw invalid();
        return snapshot;
    }

    public void requireCurrent(long attemptId, Snapshot snapshot) {
        if (!current(attemptId).equals(snapshot)) throw new Changed();
    }

    private Snapshot current(long attemptId) {
        var rows = jdbc.query("""
                SELECT candidate.vai_tro_nguoi_ky AS candidateRole,
                       CASE WHEN r.id=active.YeuCauKyID THEN 0 ELSE 1 END AS companion,
                       v.PhienBanVanBanID,r.id AS requestId,CONVERT(bigint,r.phien_ban_ky_thuat) AS requestVersion,
                       r.trang_thai,b.id AS slotId,b.vai_tro_nguoi_ky,l.ID AS commandId,
                       CONVERT(bigint,l.PhienBan) AS commandVersion,n.id AS receiptId,o.id AS resultId,
                       l.ThuTuBanKy,t.id AS fileId,t.sha256
                FROM dbo.RLLenhKy active
                JOIN dbo.buoc_ky candidate ON candidate.id=active.BuocKyID AND candidate.yeu_cau_ky_id=active.YeuCauKyID
                JOIN dbo.yeu_cau_ky origin ON origin.id=active.YeuCauKyID
                JOIN dbo.RLVanBanKy own ON own.PhienBanVanBanID=origin.phien_ban_van_ban_id
                JOIN dbo.RLVanBanKy v ON v.LopDotID=own.LopDotID
                JOIN dbo.yeu_cau_ky r ON r.phien_ban_van_ban_id=v.PhienBanVanBanID
                JOIN dbo.buoc_ky b ON b.yeu_cau_ky_id=r.id AND b.trang_thai='signed'
                JOIN dbo.RLLenhKy l ON l.YeuCauKyID=r.id AND l.BuocKyID=b.id AND l.TrangThai='SIGNED'
                LEFT JOIN dbo.bien_nhan_ky n ON n.id=l.BienNhanKyID AND n.lan_goi_id=l.LanKyID
                    AND n.yeu_cau_ky_id=r.id AND n.buoc_ky_id=b.id AND n.duoc_chon=1
                LEFT JOIN dbo.tep_ket_qua_ky o ON o.id=l.KetQuaTepID AND o.yeu_cau_ky_id=r.id
                    AND o.bien_nhan_ky_id=n.id AND o.trang_thai_toan_ven='verified'
                LEFT JOIN dbo.tep_dinh_kem t ON t.id=o.tep_dinh_kem_id AND t.sha256=n.sha256_pdf_da_ky
                    AND t.trang_thai_luu_tru='available' AND t.pham_vi_hien_thi='module:drl'
                    AND t.kieu_noi_dung='application/pdf' AND t.kich_thuoc_tep BETWEEN 1 AND 10000000
                WHERE active.ID=? AND active.TrangThai='PENDING_SAVE'
                ORDER BY v.PhienBanVanBanID,l.ThuTuBanKy
                """, (r, i) -> new Row(r.getString("candidateRole"), new Part(
                r.getBoolean("companion"), r.getLong("PhienBanVanBanID"), r.getLong("requestId"),
                r.getLong("requestVersion"), r.getString("trang_thai"), r.getLong("slotId"),
                r.getString("vai_tro_nguoi_ky"), r.getLong("commandId"), r.getLong("commandVersion"),
                r.getLong("receiptId"), r.getLong("resultId"), r.getInt("ThuTuBanKy"),
                r.getLong("fileId"), r.getString("sha256"))), attemptId);
        if (rows.isEmpty()) return new Snapshot(attemptId, List.of());
        var parts = rows.stream().map(Row::part).toList();
        String candidate = rows.getFirst().role();
        boolean possible = switch (candidate) {
            case "gvcn" -> parts.stream().anyMatch(p -> "gvcn".equals(p.role())) || parts.size() >= 3;
            case "lop_truong" -> parts.size() >= 3;
            case "khoa" -> true;
            default -> throw invalid();
        };
        if (!possible) return new Snapshot(attemptId, List.of());
        if (parts.stream().anyMatch(p -> p.file() == 0 || p.sha256() == null)) throw invalid();
        return new Snapshot(attemptId, parts);
    }

    private record Row(String role, Part part) {}

    private static IllegalArgumentException invalid() {
        return new IllegalArgumentException("Companion PDF integrity conflict");
    }
}
