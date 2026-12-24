package pbl6.ctsv.drl.service.signing;

import java.time.Instant;
import java.util.Map;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.drl.dto.DrlWire;
import pbl6.ctsv.shared.audit.AuditWriter;

/** Advances the four signing milestones after a verified slot is committed.
 *
 * The caller owns the class/faculty locks and invokes this in the same transaction
 * that marks the slot SIGNED. Each guarded update is idempotent, so a replay can
 * safely call this method without producing duplicate milestones or audit rows.
 */
public final class DrlSigningMilestones {
    private final JdbcTemplate jdbc;
    private final AuditWriter audit = new AuditWriter();

    public DrlSigningMilestones(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void advance(long classRoundId, long actorId, long attemptId, Instant now) {
        String wire = DrlWire.wire(now);
        if (updateAdvisorConfirmed(classRoundId, wire)) {
            audit(classRoundId, actorId, attemptId, "RL_XAC_NHAN_GVCN", wire);
        }
        if (updateSubmittedToFaculty(classRoundId, wire)) {
            audit(classRoundId, actorId, attemptId, "RL_GUI_KHOA", wire);
        }
        if (!updateFacultySigned(classRoundId, wire)) return;
        audit(classRoundId, actorId, attemptId, "RL_KHOA_KY", wire);
        Long facultyRound = jdbc.queryForObject(
                "SELECT KhoaDotID FROM dbo.RLLopDot WHERE ID=?", Long.class, classRoundId);
        if (facultyRound != null && updateFacultySubmitted(facultyRound, wire)) {
            audit(facultyRound, actorId, attemptId, "RL_KHOA_GUI_CTSV", wire);
        }
    }

    private boolean updateAdvisorConfirmed(long classRoundId, String now) {
        return jdbc.update("""
                UPDATE l SET XacNhanGVCN=1, NgayXNGVCN=CONVERT(datetimeoffset(7),?)
                FROM dbo.RLLopDot l
                WHERE l.ID=? AND l.XacNhanGVCN=0 AND l.NgayXNGVCN IS NULL
                  AND 2 = (SELECT COUNT(*)
                           FROM dbo.RLVanBanKy v JOIN dbo.yeu_cau_ky r ON r.phien_ban_van_ban_id=v.PhienBanVanBanID
                           JOIN dbo.buoc_ky b ON b.yeu_cau_ky_id=r.id
                           JOIN dbo.RLLenhKy cmd ON cmd.BuocKyID=b.id AND cmd.TrangThai=N'SIGNED'
                           JOIN dbo.tep_ket_qua_ky o ON o.id=cmd.KetQuaTepID AND o.trang_thai_toan_ven=N'verified'
                           WHERE v.LopDotID=l.ID AND b.vai_tro_nguoi_ky=N'gvcn' AND b.trang_thai=N'signed')
                  AND NOT EXISTS (SELECT 1 FROM dbo.RLLenhKy cmd JOIN dbo.buoc_ky b ON b.id=cmd.BuocKyID
                                  JOIN dbo.yeu_cau_ky r ON r.id=b.yeu_cau_ky_id JOIN dbo.RLVanBanKy v ON v.PhienBanVanBanID=r.phien_ban_van_ban_id
                                  WHERE v.LopDotID=l.ID AND b.vai_tro_nguoi_ky=N'gvcn' AND cmd.TrangThai IN (N'IN_PROGRESS',N'PENDING_RECONCILIATION',N'PENDING_SAVE'))
                """, now, classRoundId) == 1;
    }

    private boolean updateSubmittedToFaculty(long classRoundId, String now) {
        return jdbc.update("""
                UPDATE l SET NgayGuiKhoa=CONVERT(datetimeoffset(7),?)
                FROM dbo.RLLopDot l
                WHERE l.ID=? AND l.NgayGuiKhoa IS NULL AND l.NgayXNGVCN IS NOT NULL
                  AND 4 = (SELECT COUNT(*)
                           FROM dbo.RLVanBanKy v JOIN dbo.yeu_cau_ky r ON r.phien_ban_van_ban_id=v.PhienBanVanBanID
                           JOIN dbo.buoc_ky b ON b.yeu_cau_ky_id=r.id
                           JOIN dbo.RLLenhKy cmd ON cmd.BuocKyID=b.id AND cmd.TrangThai=N'SIGNED'
                           JOIN dbo.tep_ket_qua_ky o ON o.id=cmd.KetQuaTepID AND o.trang_thai_toan_ven=N'verified'
                           WHERE v.LopDotID=l.ID AND b.vai_tro_nguoi_ky IN (N'lop_truong',N'gvcn')
                                 AND b.trang_thai=N'signed')
                  AND NOT EXISTS (SELECT 1 FROM dbo.RLLenhKy cmd JOIN dbo.buoc_ky b ON b.id=cmd.BuocKyID
                                  JOIN dbo.yeu_cau_ky r ON r.id=b.yeu_cau_ky_id JOIN dbo.RLVanBanKy v ON v.PhienBanVanBanID=r.phien_ban_van_ban_id
                                  WHERE v.LopDotID=l.ID AND cmd.TrangThai IN (N'IN_PROGRESS',N'PENDING_RECONCILIATION',N'PENDING_SAVE'))
                """, now, classRoundId) == 1;
    }

    private boolean updateFacultySigned(long classRoundId, String now) {
        return jdbc.update("""
                UPDATE l SET NgayKhoaKy=CONVERT(datetimeoffset(7),?)
                FROM dbo.RLLopDot l
                WHERE l.ID=? AND l.NgayKhoaKy IS NULL AND l.NgayGuiKhoa IS NOT NULL
                  AND 5 = (SELECT COUNT(*)
                           FROM dbo.RLVanBanKy v JOIN dbo.yeu_cau_ky r ON r.phien_ban_van_ban_id=v.PhienBanVanBanID
                           JOIN dbo.buoc_ky b ON b.yeu_cau_ky_id=r.id
                           JOIN dbo.RLLenhKy cmd ON cmd.BuocKyID=b.id AND cmd.TrangThai=N'SIGNED'
                           JOIN dbo.tep_ket_qua_ky o ON o.id=cmd.KetQuaTepID AND o.trang_thai_toan_ven=N'verified'
                           WHERE v.LopDotID=l.ID AND b.trang_thai=N'signed')
                  AND 1 = (SELECT COUNT(*)
                           FROM dbo.RLVanBanKy v JOIN dbo.yeu_cau_ky r ON r.phien_ban_van_ban_id=v.PhienBanVanBanID
                           JOIN dbo.buoc_ky b ON b.yeu_cau_ky_id=r.id
                           JOIN dbo.RLLenhKy cmd ON cmd.BuocKyID=b.id AND cmd.TrangThai=N'SIGNED'
                           JOIN dbo.tep_ket_qua_ky o ON o.id=cmd.KetQuaTepID AND o.trang_thai_toan_ven=N'verified'
                           WHERE v.LopDotID=l.ID AND b.vai_tro_nguoi_ky=N'khoa' AND b.trang_thai=N'signed')
                  AND NOT EXISTS (SELECT 1 FROM dbo.RLLenhKy cmd JOIN dbo.buoc_ky b ON b.id=cmd.BuocKyID
                                  JOIN dbo.yeu_cau_ky r ON r.id=b.yeu_cau_ky_id JOIN dbo.RLVanBanKy v ON v.PhienBanVanBanID=r.phien_ban_van_ban_id
                                  WHERE v.LopDotID=l.ID AND cmd.TrangThai IN (N'IN_PROGRESS',N'PENDING_RECONCILIATION',N'PENDING_SAVE'))
                """, now, classRoundId) == 1;
    }

    private boolean updateFacultySubmitted(long facultyRoundId, String now) {
        return jdbc.update("""
                UPDATE k SET NgayGuiCTSV=CONVERT(datetimeoffset(7),?)
                FROM dbo.RLKhoaDot k
                WHERE k.ID=? AND k.NgayGuiCTSV IS NULL
                  AND EXISTS (SELECT 1 FROM dbo.RLLopDot l WHERE l.KhoaDotID=k.ID AND l.NgayKhoaKy IS NOT NULL)
                  AND NOT EXISTS (SELECT 1 FROM dbo.RLLopDot l WHERE l.KhoaDotID=k.ID AND l.NgayKhoaKy IS NULL)
                """, now, facultyRoundId) == 1;
    }

    private void audit(long objectId, long actorId, long attemptId, String action, String now) {
        jdbc.execute((ConnectionCallback<Long>) connection -> audit.append(connection, actorId, null, null,
                action, "RL_KHOA_GUI_CTSV".equals(action) ? "RLKhoaDot" : "RLLopDot", Long.toString(objectId),
                "DRL signing milestone", Map.of("attemptId", Long.toString(attemptId), "at", now)));
    }
}
