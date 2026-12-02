package pbl6.ctsv.foundation.repository;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.foundation.api.HocVuHocBongTheoKySource;
import pbl6.ctsv.foundation.api.HocVuHocBongSource;
import static pbl6.ctsv.foundation.repository.HocVuHocBongRepository.*;

/** Period facts only. Current CTDT, cohorts and HB input tables do not participate. */
public class HocVuHocBongTheoKyRepository implements HocVuHocBongTheoKySource {
    private final JdbcTemplate jdbc;private final ObjectMapper json;
    public HocVuHocBongTheoKyRepository(JdbcTemplate jdbc,ObjectMapper json){this.jdbc=jdbc;this.json=json.copy().findAndRegisterModules();}
    @Override public DuLieu doc(long hocKyId,List<Long> chuongTrinhIds){return read(hocKyId,chuongTrinhIds,null,0).duLieu();}
    @Override public Trang docTrang(long hocKyId,List<Long> chuongTrinhIds,long afterStudentId,int limit){
        if(afterStudentId<0||limit<1||limit>200)throw new IllegalArgumentException("Invalid period page cursor/limit");
        return read(hocKyId,chuongTrinhIds,afterStudentId,limit);
    }
    private Trang read(long hocKyId,List<Long> chuongTrinhIds,Long after,int limit){
        if(!TransactionSynchronizationManager.isActualTransactionActive())throw new IllegalStateException("Period source requires caller transaction");
        if(hocKyId<1||chuongTrinhIds==null||chuongTrinhIds.isEmpty()||chuongTrinhIds.size()>2000
                ||chuongTrinhIds.stream().anyMatch(id->id==null||id<1))throw new IllegalArgumentException("Invalid period source selection");
        var ids=chuongTrinhIds.stream().distinct().sorted().toList();
        String marks=String.join(",",Collections.nCopies(ids.size(),"?"));
        // Union exposes missing academic rows and missing independent roster rows. Neither is silently discarded.
        String cte="WITH programmes AS (SELECT CONVERT(bigint,[value]) AS id FROM OPENJSON(?)), selected AS (SELECT p.sinh_vien_id FROM dbo.tien_do_sinh_vien p WITH(HOLDLOCK) WHERE p.hoc_ky_id=? AND p.dang_hien_dien_nguon=1 AND NOT EXISTS(SELECT 1 FROM dbo.du_lieu_hoc_vu_dong_bo a WITH(HOLDLOCK) WHERE a.hoc_ky_id=p.hoc_ky_id AND a.sinh_vien_id=p.sinh_vien_id AND a.dang_hien_dien_nguon=1 AND a.chuong_trinh_dao_tao_id IS NOT NULL) AND p.chuong_trinh_dao_tao_id IN (SELECT id FROM programmes) UNION SELECT sinh_vien_id FROM dbo.du_lieu_hoc_vu_dong_bo WITH(HOLDLOCK) WHERE hoc_ky_id=? AND dang_hien_dien_nguon=1 AND chuong_trinh_dao_tao_id IN (SELECT id FROM programmes)) ";
        var orphanArgs=new ArrayList<Object>();orphanArgs.add(hocKyId);orphanArgs.addAll(ids);
        Long orphanCount=jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.du_lieu_hoc_vu_dong_bo WITH(HOLDLOCK) WHERE hoc_ky_id=? AND dang_hien_dien_nguon=1 AND sinh_vien_id IS NULL AND chuong_trinh_dao_tao_id IN ("+marks+")",Long.class,orphanArgs.toArray());
        if(orphanCount!=null&&orphanCount>0)throw new pbl6.ctsv.foundation.api.FoundationAccess.Failure(503,"SCOPE_SOURCE_UNAVAILABLE","semesterId");
        var selected=new ArrayList<Object>();selected.add(json.valueToTree(ids).toString());selected.add(hocKyId);selected.add(hocKyId);
        if(after!=null){
            cte=cte.replace(", selected AS (",", selected_source AS (").stripTrailing()+", selected AS (SELECT TOP(?) sinh_vien_id FROM selected_source WHERE sinh_vien_id>? ORDER BY sinh_vien_id) ";
            selected.add(limit);selected.add(after);
        }
        var pageIds=after==null?List.<Long>of():jdbc.queryForList(cte+"SELECT sinh_vien_id FROM selected ORDER BY sinh_vien_id",Long.class,selected.toArray());
        var args=new ArrayList<Object>(selected);args.add(hocKyId);
        var students=jdbc.query(cte+"SELECT s.id,s.mssv,s.ho_ten,s.dang_hien_dien_nguon"+metadataColumns("s")+" FROM dbo.sinh_vien s WITH(HOLDLOCK) JOIN selected x ON x.sinh_vien_id=s.id ORDER BY s.id",
            (r,n)->new SinhVien(r.getLong("id"),r.getString("mssv"),r.getString("ho_ten"),r.getBoolean("dang_hien_dien_nguon"),metadata(r,"sinh_vien")),selected.toArray());
        var roster=jdbc.query(cte+"SELECT p.id,p.sinh_vien_id,p.chuong_trinh_dao_tao_id"+metadataColumns("p")+" FROM dbo.tien_do_sinh_vien p WITH(HOLDLOCK) JOIN selected x ON x.sinh_vien_id=p.sinh_vien_id WHERE p.hoc_ky_id=? AND p.dang_hien_dien_nguon=1 ORDER BY p.id",
            (r,n)->new ThanhVien(r.getLong("id"),r.getLong("sinh_vien_id"),r.getLong("chuong_trinh_dao_tao_id"),metadata(r,"tien_do_sinh_vien")),args.toArray());
        var academic=jdbc.query(cte+"SELECT h.id,h.sinh_vien_id,h.chuong_trinh_dao_tao_id,h.diem_tb_hoc_bong,h.diem_ren_luyen_nguon,h.dot_dong_bo_id,h.du_dieu_kien_tot_nghiep"+metadataColumns("h")+" FROM dbo.du_lieu_hoc_vu_dong_bo h WITH(HOLDLOCK) JOIN selected x ON x.sinh_vien_id=h.sinh_vien_id WHERE h.hoc_ky_id=? AND h.dang_hien_dien_nguon=1 ORDER BY h.id",
            (r,n)->new HocVu(new HocVuHocBongSource.HocVu(r.getLong("id"),r.getLong("sinh_vien_id"),(Long)r.getObject("chuong_trinh_dao_tao_id"),r.getBigDecimal("diem_tb_hoc_bong"),r.getString("diem_ren_luyen_nguon"),(Long)r.getObject("dot_dong_bo_id"),metadata(r,"du_lieu_hoc_vu_dong_bo")),(Boolean)r.getObject("du_dieu_kien_tot_nghiep")),args.toArray());
        var tuition=jdbc.query(cte+"SELECT f.id,f.sinh_vien_id,f.hoc_phi_da_nop"+metadataColumns("f")+" FROM dbo.hoc_phi_sinh_vien_ky f WITH(HOLDLOCK) JOIN selected x ON x.sinh_vien_id=f.sinh_vien_id WHERE f.hoc_ky_id=? AND f.dang_hien_dien_nguon=1 ORDER BY f.id",
            (r,n)->new HocPhi(r.getLong("id"),r.getLong("sinh_vien_id"),r.getBigDecimal("hoc_phi_da_nop"),metadata(r,"hoc_phi_sinh_vien_ky")),args.toArray());
        var grades=jdbc.query(cte+"SELECT d.id,d.sinh_vien_id,d.hoc_phan_id,d.hoc_phan_tuong_duong_id,c.ma_hoc_phan_nguon,c.ten_hoc_phan_nguon,d.diem_nguon,d.co_hoc_lai_nguon"+metadataColumns("d")+" FROM dbo.diem_ky_hoc d WITH(HOLDLOCK) JOIN selected x ON x.sinh_vien_id=d.sinh_vien_id LEFT JOIN dbo.hoc_phan c WITH(HOLDLOCK) ON c.id=d.hoc_phan_id WHERE d.hoc_ky_id=? AND d.dang_hien_dien_nguon=1 ORDER BY d.id",
            (r,n)->new HocVuHocBongSource.DiemHocPhan(r.getLong("id"),r.getLong("sinh_vien_id"),r.getLong("hoc_phan_id"),(Long)r.getObject("hoc_phan_tuong_duong_id"),r.getString("ma_hoc_phan_nguon"),r.getString("ten_hoc_phan_nguon"),r.getBigDecimal("diem_nguon"),r.getString("co_hoc_lai_nguon"),metadata(r,"diem_ky_hoc")),args.toArray());
        var programs=jdbc.query("SELECT id,nganh_quoc_gia_id,loai_ctdt_nguon FROM dbo.chuong_trinh_dao_tao WITH(HOLDLOCK) WHERE id IN ("+marks+") ORDER BY id",
            (r,n)->new HocVuHocBongSource.ChuongTrinh(r.getLong("id"),(Long)r.getObject("nganh_quoc_gia_id"),r.getString("loai_ctdt_nguon")),ids.toArray());
        try{var digest=MessageDigest.getInstance("SHA-256");digest.update((after==null?"foundation:hb:historical:v1|":"foundation:hb:historical:page:1|").getBytes(StandardCharsets.UTF_8));
            String revision=Base64.getUrlEncoder().withoutPadding().encodeToString(digest.digest(json.writeValueAsBytes(List.of(hocKyId,ids,roster,students,programs,academic,tuition,grades))));
            return new Trang(new DuLieu(hocKyId,revision,roster,students,programs,academic,tuition,grades),pageIds,after==null||pageIds.size()<limit?null:pageIds.getLast());
        }catch(Exception e){throw new IllegalStateException("Cannot fingerprint period source",e);}
    }
}
