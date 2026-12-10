package pbl6.ctsv.shcn.lichhop.reference;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.shcn.lichhop.dto.LichHopDtos.Permissions;
import pbl6.ctsv.shcn.lichhop.exception.LichHopFailure;

/** Owner-authorized Foundation/Auth read projections; no cross-module entities or writes. */
public final class JdbcLichHopReference implements LichHopReference {
    private final JdbcTemplate jdbc;private final String source;
    public JdbcLichHopReference(JdbcTemplate jdbc,String source){this.jdbc=jdbc;this.source=source;}
    private static void tx(){if(!TransactionSynchronizationManager.isActualTransactionActive())throw new IllegalStateException("Scheduling reference requires transaction");}
    @Override public Permissions permissions(FoundationAccess.Identity identity){
        tx();var codes=jdbc.query("""
            SELECT DISTINCT c.MaChucNang FROM dbo.phan_quyen_nguoi_dung p
            JOIN dbo.vai_tro r ON r.id=p.vai_tro_id AND r.dang_hoat_dong=1
            JOIN dbo.VaiTro ar ON ar.MaVaiTro=r.ma COLLATE Latin1_General_100_BIN2 AND ar.TrangThai=1
            JOIN dbo.TaiKhoan_VaiTro av ON av.VaiTroID=ar.ID AND av.TaiKhoanID=?
            JOIN dbo.VaiTro_ChucNang e ON e.VaiTroID=ar.ID
            JOIN dbo.ChucNang c ON c.ID=e.ChucNangID AND c.TrangThai=1
            WHERE p.nguoi_dung_id=? AND p.ma_phan_he=N'SHCN' AND p.don_vi_id IS NULL
              AND c.MaChucNang IN(N'shcn.lichHop.read',N'shcn.lichHop.schedule')
              AND (p.hieu_luc_tu IS NULL OR p.hieu_luc_tu<=SYSUTCDATETIME())
              AND (p.hieu_luc_den IS NULL OR p.hieu_luc_den>SYSUTCDATETIME())
            """,(r,n)->r.getString(1),identity.principal().accountId().toString(),identity.userId());
        return new Permissions(codes.contains("shcn.lichHop.read"),codes.contains("shcn.lichHop.schedule"));
    }
    @Override public long sourceId(){
        tx();if(source==null||source.isBlank())throw new LichHopFailure(503,"DEPENDENCY_UNAVAILABLE");
        var ids=jdbc.query("SELECT id FROM dbo.he_thong_ngoai WHERE ma=? AND dang_hoat_dong=1",(r,n)->r.getLong(1),source);
        if(ids.size()!=1)throw new LichHopFailure(503,"DEPENDENCY_UNAVAILABLE");return ids.getFirst();
    }
}
