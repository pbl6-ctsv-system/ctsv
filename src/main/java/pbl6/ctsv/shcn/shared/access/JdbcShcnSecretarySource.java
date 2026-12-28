package pbl6.ctsv.shcn.shared.access;

import java.util.List;
import java.util.Set;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort;

/** Read only the local verified snapshot. A new account binding cannot inherit a previous duty. */
record JdbcShcnSecretarySource(JdbcTemplate jdbc, FoundationSyncReadPort gate, String sourceCode, String issuer)
        implements ShcnSecretarySource {
    @Override
    public List<Duty> resolve(long userId) {
        if (!TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("Secretary evidence requires a transaction");
        try {
            var source = gate.acquireVerifiedSnapshotGate(Set.of("staff", "units"));
            var duties = jdbc.query("""
                DECLARE @now datetimeoffset(7) = SYSUTCDATETIME();
                WITH current_duty AS (
                    SELECT id, nguoi_dung_id, can_bo_id, don_vi_id
                    FROM shcn.shcn_phan_cong_thu_ky_khoa WITH (HOLDLOCK)
                    WHERE thu_hoi_luc IS NULL AND hieu_luc_tu <= @now AND @now < hieu_luc_den
                )
                SELECT u.id, c.id, f.id, f.ma
                FROM current_duty p
                JOIN dbo.can_bo c WITH (HOLDLOCK) ON c.id=p.can_bo_id AND c.nguoi_dung_id=p.nguoi_dung_id
                JOIN dbo.he_thong_ngoai h WITH (HOLDLOCK) ON h.id=c.he_thong_nguon_id
                JOIN dbo.nguoi_dung u WITH (HOLDLOCK) ON u.id=p.nguoi_dung_id
                JOIN dbo.don_vi f WITH (HOLDLOCK) ON f.id=p.don_vi_id AND f.id=c.don_vi_nguon_id
                    AND f.he_thong_nguon_id=h.id
                WHERE p.nguoi_dung_id=? AND h.id=? AND h.ma=? AND h.loai_he_thong=N'SIS' AND h.dang_hoat_dong=1
                  AND u.dang_hoat_dong=1 AND u.thoi_diem_xoa IS NULL
                  AND f.dang_hien_dien_nguon=1 AND TRIM(f.ma_bo_phan_nguon)=N'199'
                  AND c.dang_hien_dien_nguon=1 AND COALESCE(TRIM(c.huu_tri_nguon),N'') IN(N'',N'0')
                  AND COALESCE(TRIM(c.het_hieu_luc_nguon),N'') IN(N'',N'0')
                  AND COALESCE(TRIM(c.ma_bo_phan_nguon),N'')<>N'990'
                  AND COALESCE(c.ma_chuc_vu_nguon,N'') NOT LIKE N'%CV1209%'
                  AND EXISTS (SELECT 1 FROM dbo.dinh_danh_dang_nhap d WITH (HOLDLOCK)
                    JOIN dbo.TaiKhoan a WITH (HOLDLOCK) ON CONVERT(varchar(36),a.ID)=d.ma_chu_the_dang_nhap
                    WHERE d.nguoi_dung_id=u.id AND d.ma_nha_cung_cap=? AND d.thoi_diem_xac_minh IS NOT NULL
                      AND a.TrangThai=1)
                  AND NOT EXISTS (SELECT 1 FROM current_duty other WHERE other.id<>p.id
                    AND (other.don_vi_id=p.don_vi_id OR other.can_bo_id=p.can_bo_id
                        OR other.nguoi_dung_id=p.nguoi_dung_id))
                """, (rs, row) -> new Duty(rs.getLong(1), rs.getLong(2), rs.getLong(3), rs.getString(4)),
                    userId, source.sourceId(), sourceCode, issuer);
            if (duties.size() > 1) throw new ShcnParticipantRolePort.Failure();
            return List.copyOf(duties);
        } catch (DataAccessException | FoundationSyncReadPort.ReadUnavailable failure) {
            throw new ShcnParticipantRolePort.Failure();
        }
    }
}
