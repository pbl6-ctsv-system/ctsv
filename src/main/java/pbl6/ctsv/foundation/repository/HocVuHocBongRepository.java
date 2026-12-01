package pbl6.ctsv.foundation.repository;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.foundation.api.HocVuHocBongSource;
import pbl6.ctsv.foundation.api.ScholarshipScopeSource;

/** Specialized source projection/fencing, not CRUD or a replacement for the sync engine. */
public class HocVuHocBongRepository implements HocVuHocBongSource {
    private final JdbcTemplate jdbc;
    private final ScholarshipScopeSource scope;
    private final ObjectMapper json;
    public HocVuHocBongRepository(JdbcTemplate jdbc,ScholarshipScopeSource scope,ObjectMapper json) {
        this.jdbc=jdbc;this.scope=scope;this.json=json.copy().findAndRegisterModules();
    }
    @Override public DuLieu doc(long hocKyNguonId,List<Long> chuongTrinhIds) {
        if(!TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("Academic source requires the caller transaction");
        if(hocKyNguonId<1||chuongTrinhIds==null||chuongTrinhIds.isEmpty()
                ||chuongTrinhIds.stream().anyMatch(id->id==null||id<1))
            throw new IllegalArgumentException("Invalid academic source selection");
        var ids=chuongTrinhIds.stream().distinct().sorted().toList();
        if(ids.size()>2000)throw new IllegalArgumentException("Too many selected programmes");
        var roster=scope.programRoster(hocKyNguonId,ids);
        String placeholders=String.join(",",Collections.nCopies(ids.size(),"?"));
        var programmes=jdbc.query("SELECT p.id,p.nganh_quoc_gia_id AS nganh_id,p.loai_ctdt_nguon AS loai_ctdt FROM dbo.chuong_trinh_dao_tao p WITH(HOLDLOCK) WHERE p.id IN ("+placeholders+") ORDER BY p.id",
            (r,n)->new ChuongTrinh(r.getLong("id"),(Long)r.getObject("nganh_id"),r.getString("loai_ctdt")),ids.toArray());
        var programmeIndex=new HashMap<Long,ChuongTrinh>();programmes.forEach(p->programmeIndex.put(p.id(),p));
        String predicate=" s.chuong_trinh_hien_tai_id IN ("+String.join(",",Collections.nCopies(ids.size(),"?"))+") AND s.dang_hien_dien_nguon=1";
        var students=jdbc.query("""
            SELECT s.id,s.mssv,s.ho_ten,s.chuong_trinh_hien_tai_id AS chuong_trinh_id
            """+metadataColumns("s")+"""
            FROM dbo.sinh_vien s WITH(HOLDLOCK)
            WHERE """+predicate+" ORDER BY s.id",
            (r,n)->{
                var programme=programmeIndex.get(r.getLong("chuong_trinh_id"));
                if(programme==null)throw new pbl6.ctsv.foundation.api.FoundationAccess.Failure(503,"DEPENDENCY_UNAVAILABLE","scope");
                return new SinhVien(r.getLong("id"),r.getString("mssv"),r.getString("ho_ten"),programme.id(),
                    programme.nganhQuocGiaId(),programme.loaiChuongTrinh(),metadata(r,"sinh_vien"));
            },ids.toArray());
        var args=new ArrayList<Object>();args.add(hocKyNguonId);args.addAll(ids);
        var academic=jdbc.query("""
            SELECT h.id,h.sinh_vien_id,h.chuong_trinh_dao_tao_id AS chuong_trinh_id,
                   h.diem_tb_hoc_bong AS dtbhb,h.diem_ren_luyen_nguon AS drl,h.dot_dong_bo_id
            """+metadataColumns("h")+"""
            FROM dbo.du_lieu_hoc_vu_dong_bo h WITH(HOLDLOCK)
            JOIN dbo.sinh_vien s WITH(HOLDLOCK) ON s.id=h.sinh_vien_id
            WHERE h.hoc_ky_id=? AND h.dang_hien_dien_nguon=1 AND """+predicate+" ORDER BY h.id",
            (r,n)->new HocVu(r.getLong("id"),r.getLong("sinh_vien_id"),(Long)r.getObject("chuong_trinh_id"),
                r.getBigDecimal("dtbhb"),r.getString("drl"),(Long)r.getObject("dot_dong_bo_id"),metadata(r,"du_lieu_hoc_vu_dong_bo")),args.toArray());
        var grades=jdbc.query("""
            SELECT d.id,d.sinh_vien_id,d.hoc_phan_id,d.hoc_phan_tuong_duong_id,
                   c.ma_hoc_phan_nguon AS ma_hp,c.ten_hoc_phan_nguon AS ten_hp,
                   d.diem_nguon AS diem,d.co_hoc_lai_nguon AS hoc_lai
            """+metadataColumns("d")+"""
            FROM dbo.diem_ky_hoc d WITH(HOLDLOCK)
            JOIN dbo.sinh_vien s WITH(HOLDLOCK) ON s.id=d.sinh_vien_id
            LEFT JOIN dbo.hoc_phan c WITH(HOLDLOCK) ON c.id=d.hoc_phan_id
            WHERE d.hoc_ky_id=? AND d.dang_hien_dien_nguon=1 AND """+predicate+" ORDER BY d.id",
            (r,n)->new DiemHocPhan(r.getLong("id"),r.getLong("sinh_vien_id"),r.getLong("hoc_phan_id"),
                (Long)r.getObject("hoc_phan_tuong_duong_id"),r.getString("ma_hp"),r.getString("ten_hp"),r.getBigDecimal("diem"),r.getString("hoc_lai"),metadata(r,"diem_ky_hoc")),args.toArray());
        try {
            var digest=MessageDigest.getInstance("SHA-256");
            digest.update("foundation:hocvu-hocbong:v1|".getBytes(StandardCharsets.UTF_8));
            String revision=Base64.getUrlEncoder().withoutPadding().encodeToString(digest.digest(
                json.writeValueAsBytes(List.of(hocKyNguonId,roster.revision(),programmes,students,academic,grades))));
            return new DuLieu(hocKyNguonId,roster.revision(),revision,programmes,students,academic,grades);
        }catch(Exception e){throw new IllegalStateException("Cannot fingerprint scholarship academic source",e);}
    }
    private static String metadataColumns(String alias){
        // Aliases are compile-time constants, never identifiers supplied by a caller.
        return ","+alias+".he_thong_nguon_id AS nguon_he_thong,"+alias+".ma_dinh_danh_ben_ngoai AS nguon_khoa,"
            +alias+".sha256_ban_ghi_nguon AS nguon_hash,"+alias+".phien_ban_anh_xa AS nguon_phien,"
            +alias+".thoi_diem_cap_nhat_nguon AS nguon_cap_nhat,"+alias+".thoi_diem_dong_bo AS nguon_dong_bo,"
            +alias+".trang_thai_chuan_hoa AS nguon_trang_thai,"+alias+".loi_chuan_hoa AS nguon_loi ";
    }
    private static NguonBanGhi metadata(ResultSet r,String table) throws SQLException {
        return new NguonBanGhi(table,r.getLong("id"),(Long)r.getObject("nguon_he_thong"),r.getString("nguon_khoa"),
            r.getString("nguon_hash"),r.getString("nguon_phien"),r.getObject("nguon_cap_nhat",OffsetDateTime.class),
            r.getObject("nguon_dong_bo",OffsetDateTime.class),r.getString("nguon_trang_thai"),r.getString("nguon_loi"));
    }
}
