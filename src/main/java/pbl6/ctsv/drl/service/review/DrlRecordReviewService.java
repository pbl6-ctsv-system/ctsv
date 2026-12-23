package pbl6.ctsv.drl.service.review;

import java.sql.Connection;
import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.drl.dto.DrlPaging;
import pbl6.ctsv.drl.dto.DrlWire;
import pbl6.ctsv.drl.dto.review.DrlReviewResponse;
import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.shared.audit.AuditWriter;
import pbl6.ctsv.shared.ca.CaPdfPreflight;
import pbl6.ctsv.shared.files.ManagedFiles;

public final class DrlRecordReviewService {
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final ObjectProvider<ManagedFiles> files;
    private final AuditWriter audit = new AuditWriter();

    public DrlRecordReviewService(JdbcTemplate jdbc, PlatformTransactionManager manager, ObjectProvider<ManagedFiles> files) {
        this.jdbc = jdbc;
        this.tx = new TransactionTemplate(manager);
        this.files = files;
    }

    public DrlReviewResponse.Collection list(long roundId, int page, int size) {
        return tx.execute(status -> {
            if (jdbc.queryForObject("SELECT COUNT(*) FROM dbo.RLDot WHERE ID=?", Integer.class, roundId) == 0) {
                throw DrlProblem.notFound();
            }
            long total = jdbc.queryForObject("""
                    SELECT COUNT_BIG(*) FROM dbo.RLLopDot l JOIN dbo.RLKhoaDot k ON k.ID=l.KhoaDotID
                    WHERE k.DotID=? AND l.NgayKhoaKy IS NOT NULL
                    """, Long.class, roundId);
            var rows = jdbc.query("""
                    SELECT l.ID class_round_id, c.ma class_code, c.ten class_name,
                           l.NgayKhoaKy, l.NgayXNCTSV, l.NguoiXNCTSVID
                    FROM dbo.RLLopDot l JOIN dbo.RLKhoaDot k ON k.ID=l.KhoaDotID
                    JOIN dbo.lop_sinh_hoat c ON c.id=l.LopID
                    WHERE k.DotID=? AND l.NgayKhoaKy IS NOT NULL
                    ORDER BY l.ID OFFSET ? ROWS FETCH NEXT ? ROWS ONLY
                    """, (rs, i) -> new DrlReviewResponse.ClassItem(
                            DrlWire.id(roundId), DrlWire.id(rs.getLong("class_round_id")),
                            rs.getString("class_code"), rs.getString("class_name"),
                            wire(rs, "NgayKhoaKy"), wire(rs, "NgayXNCTSV"),
                            (Long) rs.getObject("NguoiXNCTSVID"), actions(rs.getObject("NgayXNCTSV"))),
                    roundId, (long) page * size, size);
            return new DrlReviewResponse.Collection(rows, DrlPaging.of(page, size, total), List.of());
        });
    }

    public DrlReviewResponse.Detail detail(long roundId, long classRoundId) {
        return tx.execute(status -> jdbc.query("""
                SELECT l.ID, c.ma, c.ten, l.NgayKhoaKy, l.NgayXNCTSV, l.NguoiXNCTSVID,
                       (SELECT COUNT(*) FROM dbo.RLVanBanKy v JOIN dbo.yeu_cau_ky r ON r.phien_ban_van_ban_id=v.PhienBanVanBanID
                        JOIN dbo.buoc_ky b ON b.yeu_cau_ky_id=r.id JOIN dbo.RLLenhKy cmd ON cmd.BuocKyID=b.id
                        JOIN dbo.tep_ket_qua_ky o ON o.id=cmd.KetQuaTepID
                        WHERE v.LopDotID=l.ID AND cmd.TrangThai=N'SIGNED' AND o.trang_thai_toan_ven=N'verified') signed_count,
                       (SELECT TOP(1) CONVERT(varchar(30),v.id) FROM dbo.RLVanBanKy x JOIN dbo.phien_ban_van_ban p ON p.id=x.PhienBanVanBanID JOIN dbo.van_ban v ON v.id=p.van_ban_id WHERE x.LopDotID=l.ID AND x.LoaiVanBan=1 ORDER BY x.id) minutes_id,
                       (SELECT TOP(1) CONVERT(varchar(30),v.id) FROM dbo.RLVanBanKy x JOIN dbo.phien_ban_van_ban p ON p.id=x.PhienBanVanBanID JOIN dbo.van_ban v ON v.id=p.van_ban_id WHERE x.LopDotID=l.ID AND x.LoaiVanBan=2 ORDER BY x.id) summary_id
                FROM dbo.RLLopDot l JOIN dbo.RLKhoaDot k ON k.ID=l.KhoaDotID JOIN dbo.lop_sinh_hoat c ON c.id=l.LopID
                WHERE k.DotID=? AND l.ID=? AND l.NgayKhoaKy IS NOT NULL
                """, (rs, i) -> new DrlReviewResponse.Detail(DrlWire.id(roundId), DrlWire.id(rs.getLong("ID")),
                        rs.getString("ma"), rs.getString("ten"), rs.getInt("signed_count"), 5,
                        wire(rs, "NgayKhoaKy"), evidence(roundId, classRoundId, 1), evidence(roundId, classRoundId, 2),
                        wire(rs, "NgayXNCTSV"), (Long) rs.getObject("NguoiXNCTSVID"),
                        actions(rs.getObject("NgayXNCTSV"))), roundId, classRoundId)
                .stream().findFirst().orElseThrow(DrlProblem::notFound));
    }

    public DrlReviewResponse.Confirmation confirm(long roundId, long classRoundId, long actorId) {
        verifyPdfEvidence(classRoundId);
        return tx.execute(status -> {
            jdbc.queryForObject("""
                    SELECT l.ID FROM dbo.RLLopDot l WITH (UPDLOCK, HOLDLOCK) JOIN dbo.RLKhoaDot k ON k.ID=l.KhoaDotID
                    WHERE k.DotID=? AND l.ID=? AND l.NgayKhoaKy IS NOT NULL
                    """, Long.class, roundId, classRoundId);
            var current = jdbc.query("SELECT NgayXNCTSV, NguoiXNCTSVID FROM dbo.RLLopDot WHERE ID=?",
                    (rs, i) -> new Object[] { rs.getObject(1, OffsetDateTime.class), rs.getObject(2) }, classRoundId)
                    .stream().findFirst().orElseThrow(DrlProblem::notFound);
            if (current[0] != null) {
                return new DrlReviewResponse.Confirmation(DrlWire.id(classRoundId),
                        DrlWire.wire(((OffsetDateTime) current[0]).toInstant()), (Long) current[1], true);
            }
            Integer signed = jdbc.queryForObject("""
                    SELECT COUNT(*) FROM dbo.RLVanBanKy v JOIN dbo.yeu_cau_ky r ON r.phien_ban_van_ban_id=v.PhienBanVanBanID
                    JOIN dbo.buoc_ky b ON b.yeu_cau_ky_id=r.id JOIN dbo.RLLenhKy cmd ON cmd.BuocKyID=b.id
                    JOIN dbo.tep_ket_qua_ky o ON o.id=cmd.KetQuaTepID
                    WHERE v.LopDotID=? AND cmd.TrangThai=N'SIGNED' AND o.trang_thai_toan_ven=N'verified'
                    """, Integer.class, classRoundId);
            if (signed == null || signed != 5) throw DrlProblem.conflict("DRL_DOSSIER_STATE_CONFLICT", "Hồ sơ chưa đủ năm chữ ký đã xác minh.");
            Integer documents = jdbc.queryForObject("SELECT COUNT(DISTINCT LoaiVanBan) FROM dbo.RLVanBanKy WHERE LopDotID=? AND LoaiVanBan IN (1,2)", Integer.class, classRoundId);
            if (documents == null || documents != 2) throw DrlProblem.conflict("DRL_DOSSIER_STATE_CONFLICT", "Hồ sơ chưa đủ hai tài liệu bàn giao.");
            Integer open = jdbc.queryForObject("SELECT COUNT(*) FROM dbo.RLLenhKy cmd JOIN dbo.buoc_ky b ON b.id=cmd.BuocKyID JOIN dbo.yeu_cau_ky r ON r.id=b.yeu_cau_ky_id JOIN dbo.RLVanBanKy v ON v.PhienBanVanBanID=r.phien_ban_van_ban_id WHERE v.LopDotID=? AND cmd.TrangThai IN (N'IN_PROGRESS',N'PENDING_RECONCILIATION',N'PENDING_SAVE')", Integer.class, classRoundId);
            if (open != null && open > 0) throw DrlProblem.conflict("DRL_DOSSIER_STATE_CONFLICT", "Hồ sơ còn lượt ký đang treo.");
            int changed = jdbc.update("UPDATE dbo.RLLopDot SET NguoiXNCTSVID=?, NgayXNCTSV=SYSDATETIMEOFFSET() WHERE ID=? AND NgayXNCTSV IS NULL", actorId, classRoundId);
            if (changed != 1) throw DrlProblem.conflict("DRL_DOSSIER_STATE_CONFLICT", "Hồ sơ vừa được xác nhận bởi thao tác khác.");
            jdbc.execute((ConnectionCallback<Void>) c -> { audit.append(c, actorId, null, null, "RL_XAC_NHAN_CTSV", "RLLopDot", Long.toString(classRoundId), "CTSV confirmed class dossier", java.util.Map.of("roundId", Long.toString(roundId))); return null; });
            OffsetDateTime now = jdbc.queryForObject("SELECT NgayXNCTSV FROM dbo.RLLopDot WHERE ID=?", OffsetDateTime.class, classRoundId);
            return new DrlReviewResponse.Confirmation(DrlWire.id(classRoundId), DrlWire.wire(now.toInstant()), actorId, false);
        });
    }

    public ManagedFiles.Pdf readPdf(long roundId, long classRoundId, int type) {
        var row = jdbc.query("SELECT TOP(1) t.id,t.ten_tep,t.sha256,t.kich_thuoc_tep FROM dbo.RLVanBanKy v JOIN dbo.phien_ban_van_ban p ON p.id=v.PhienBanVanBanID JOIN dbo.tep_dinh_kem t ON t.id=p.tep_goc_id JOIN dbo.RLKhoaDot k ON k.ID=(SELECT KhoaDotID FROM dbo.RLLopDot WHERE ID=v.LopDotID) WHERE k.DotID=? AND v.LopDotID=? AND v.LoaiVanBan=? AND (SELECT NgayKhoaKy FROM dbo.RLLopDot WHERE ID=v.LopDotID) IS NOT NULL ORDER BY v.ID", (rs, i) -> new long[] { rs.getLong(1), rs.getLong(4) }).stream().findFirst().orElseThrow(DrlProblem::notFound);
        verifyPdfEvidence(classRoundId);
        var managed = files.getIfAvailable();
        if (managed == null) throw DrlProblem.conflict("DRL_SIGNING_INTEGRITY_CONFLICT", "Kho tệp chưa sẵn sàng.");
        try {
            var pdf = managed.read(row[0]);
            if (pdf.bytes().length != row[1]) throw integrity();
            return pdf;
        } catch (RuntimeException failure) {
            throw integrity();
        }
    }

    private DrlReviewResponse.PdfEvidence evidence(long roundId, long classRoundId, int type) {
        return jdbc.query("SELECT TOP(1) CONVERT(varchar(30),v.id),CONVERT(varchar(30),t.id),t.sha256,t.kich_thuoc_tep,checks.so_trang_pdf FROM dbo.RLVanBanKy v JOIN dbo.phien_ban_van_ban p ON p.id=v.PhienBanVanBanID JOIN dbo.tep_dinh_kem t ON t.id=p.tep_goc_id OUTER APPLY (SELECT TOP(1) k.so_trang_pdf FROM dbo.lan_kiem_tra_tep k WHERE k.tep_dinh_kem_id=t.id AND k.trang_thai_toan_ven=N'verified' AND k.trang_thai_cau_truc_pdf=N'valid' AND k.kieu_noi_dung_thuc_te=N'application/pdf' AND k.sha256_mong_doi=t.sha256 AND k.sha256_thuc_te=t.sha256 ORDER BY k.id DESC) checks WHERE v.LopDotID=? AND v.LoaiVanBan=? ORDER BY v.ID", (rs, i) -> new DrlReviewResponse.PdfEvidence(rs.getString(1), rs.getString(2), rs.getString(3), rs.getLong(4), (Integer) rs.getObject(5), List.of("viewAttachment", "downloadPdf")), classRoundId, type).stream().findFirst().orElse(null);
    }

    private void verifyPdfEvidence(long classRoundId) {
        var managed = files.getIfAvailable();
        if (managed == null) throw integrity();
        var rows = jdbc.query("SELECT DISTINCT p.tep_goc_id,t.sha256,t.kich_thuoc_tep FROM dbo.RLVanBanKy v JOIN dbo.phien_ban_van_ban p ON p.id=v.PhienBanVanBanID JOIN dbo.tep_dinh_kem t ON t.id=p.tep_goc_id WHERE v.LopDotID=? AND v.LoaiVanBan IN (1,2)", (rs, i) -> new Object[] { rs.getLong(1), rs.getString(2), rs.getLong(3) }, classRoundId);
        if (rows.size() != 2) throw DrlProblem.conflict("DRL_DOSSIER_STATE_CONFLICT", "Hồ sơ chưa đủ hai tài liệu bàn giao.");
        try { for (var row : rows) { var pdf = managed.read((Long) row[0]); if (pdf.bytes().length != (Long) row[2] || !CaPdfPreflight.sha256(pdf.bytes()).equalsIgnoreCase((String) row[1])) throw integrity(); } }
        catch (RuntimeException failure) { if (failure instanceof DrlProblem problem) throw problem; throw integrity(); }
    }

    private static DrlProblem integrity() { return DrlProblem.conflict("DRL_SIGNING_INTEGRITY_CONFLICT", "Không xác minh được toàn vẹn PDF."); }

    private static String wire(java.sql.ResultSet rs, String name) throws java.sql.SQLException {
        OffsetDateTime value = rs.getObject(name, OffsetDateTime.class);
        return value == null ? null : DrlWire.wire(value.toInstant());
    }
    private static List<String> actions(Object confirmed) { return confirmed == null ? List.of("review", "confirm") : List.of("review"); }
}
