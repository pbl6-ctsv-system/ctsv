package pbl6.ctsv.shcn.shared.access;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort;

/** A single time-limited synthetic assignment. The permission catalogue still decides access. */
record DemoShcnSecretarySource(JdbcTemplate jdbc, FoundationSyncReadPort gate, Clock clock, Instant until)
        implements ShcnSecretarySource {
    @Override
    public List<Duty> resolve(long userId) {
        if (!clock.instant().isBefore(until)) return List.of();
        if (!TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("Secretary evidence requires a transaction");
        try {
            var source = gate.acquireVerifiedSnapshotGate(Set.of("staff", "units"));
            var duties = jdbc.query("""
                    SELECT c.nguoi_dung_id,c.id,f.id,f.ma
                    FROM dbo.can_bo c WITH(HOLDLOCK)
                    JOIN dbo.he_thong_ngoai h WITH(HOLDLOCK) ON h.id=c.he_thong_nguon_id
                    JOIN dbo.nguoi_dung u WITH(HOLDLOCK) ON u.id=c.nguoi_dung_id
                    JOIN dbo.don_vi f WITH(HOLDLOCK) ON f.id=c.don_vi_nguon_id AND f.he_thong_nguon_id=h.id
                    WHERE DB_NAME()=N'ctsv_demo' AND ORIGINAL_LOGIN()=N'ctsv_runtime'
                      AND EXISTS(SELECT 1 FROM sys.extended_properties WHERE class=0 AND name=N'D2Synthetic'
                                 AND CONVERT(sysname,value)=DB_NAME())
                      AND h.id=? AND h.ma=N'SIMULATED' AND h.loai_he_thong=N'SIS' AND h.dang_hoat_dong=1
                      AND u.id=? AND u.dang_hoat_dong=1 AND u.thoi_diem_xoa IS NULL
                      AND f.ma=N'D4DV02' AND f.ma_bo_phan_nguon=N'199' AND f.dang_hien_dien_nguon=1
                      AND c.ma_cb=N'D4CB02' AND c.ma_chuc_vu_nguon=N'GV' AND c.ma_bo_phan_nguon=N'199'
                      AND c.dang_hien_dien_nguon=1 AND c.huu_tri_nguon=N'0' AND c.het_hieu_luc_nguon=N'0'
                      AND EXISTS(SELECT 1 FROM dbo.dinh_danh_dang_nhap d WITH(HOLDLOCK)
                          JOIN dbo.TaiKhoan a WITH(HOLDLOCK) ON CONVERT(varchar(36),a.ID)=d.ma_chu_the_dang_nhap
                          WHERE d.nguoi_dung_id=u.id AND a.TrangThai=1 AND d.thoi_diem_xac_minh IS NOT NULL
                            AND d.ma_nha_cung_cap=N'https://issuer.ctsv.home.arpa')
                    """, (r,n) -> new Duty(r.getLong(1),r.getLong(2),r.getLong(3),r.getString(4)),
                    source.sourceId(), userId);
            if (duties.size() > 1) throw new ShcnParticipantRolePort.Failure();
            return clock.instant().isBefore(until) ? List.copyOf(duties) : List.of();
        } catch (DataAccessException | FoundationSyncReadPort.ReadUnavailable failure) {
            throw new ShcnParticipantRolePort.Failure();
        }
    }
}
