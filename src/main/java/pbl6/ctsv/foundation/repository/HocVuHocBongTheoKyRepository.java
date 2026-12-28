package pbl6.ctsv.foundation.repository;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.foundation.api.HocVuHocBongTheoKySource;
import pbl6.ctsv.foundation.api.HocVuHocBongSource;
import static pbl6.ctsv.foundation.repository.HocVuHocBongRepository.*;

/** Period/fund reads retain historical membership; opt-in assessment page3 also routes current-programme fallbacks. */
public class HocVuHocBongTheoKyRepository implements HocVuHocBongTheoKySource {
    private final JdbcTemplate jdbc;private final ObjectMapper json;
    public HocVuHocBongTheoKyRepository(JdbcTemplate jdbc,ObjectMapper json){this.jdbc=jdbc;this.json=json.copy().findAndRegisterModules();}
    @Override public DuLieu doc(long hocKyId,List<Long> chuongTrinhIds){return read(hocKyId,chuongTrinhIds,null,0,false).duLieu();}
    @Override public Trang docTrang(long hocKyId,List<Long> chuongTrinhIds,long afterStudentId,int limit){
        if(afterStudentId<0||limit<1||limit>200)throw new IllegalArgumentException("Invalid period page cursor/limit");
        return read(hocKyId,chuongTrinhIds,afterStudentId,limit,false);
    }
    @Override public Trang docTrangHocPhiTach(long term,List<Long> programmes,long after,int limit){
        if(after<0||limit<1||limit>200)throw new IllegalArgumentException("Invalid period page cursor/limit");
        return read(term,programmes,after,limit,true);
    }
    @Override public Trang docTrangCanhBao(long term,List<Long> programmes,long after,int limit){
        if(after<0||limit<1||limit>200)throw new IllegalArgumentException("Invalid assessment cursor/limit");
        return read(term,programmes,after,limit,true,true);
    }
    private Trang read(long hocKyId,List<Long> chuongTrinhIds,Long after,int limit,boolean split){
        return read(hocKyId,chuongTrinhIds,after,limit,split,false);
    }
    private Trang read(long hocKyId,List<Long> chuongTrinhIds,Long after,int limit,boolean split,boolean warnings){
        if(!TransactionSynchronizationManager.isActualTransactionActive())throw new IllegalStateException("Period source requires caller transaction");
        if(hocKyId<1||chuongTrinhIds==null||chuongTrinhIds.isEmpty()||chuongTrinhIds.size()>2000
                ||chuongTrinhIds.stream().anyMatch(id->id==null||id<1))throw new IllegalArgumentException("Invalid period source selection");
        var ids=chuongTrinhIds.stream().distinct().sorted().toList();
        String marks=String.join(",",Collections.nCopies(ids.size(),"?"));
        // A period membership exists only when a present academic row identifies the programme.
        // Select each student once for paging, then retain all their rows for anomaly detection.
        String cte="""
            WITH programmes AS (SELECT CONVERT(bigint,[value]) AS id FROM OPENJSON(?)),
            selected_source AS (
                SELECT DISTINCT sinh_vien_id FROM dbo.du_lieu_hoc_vu_dong_bo WITH(HOLDLOCK)
                WHERE hoc_ky_id=? AND dang_hien_dien_nguon=1
                    AND chuong_trinh_dao_tao_id IN (SELECT id FROM programmes)
            """ + (warnings?" UNION SELECT id AS sinh_vien_id FROM dbo.sinh_vien WITH(HOLDLOCK) WHERE chuong_trinh_hien_tai_id IN (SELECT id FROM programmes) ":"") + " ), selected AS ( " + (after == null ? "SELECT sinh_vien_id FROM selected_source) "
                : "SELECT TOP(?) sinh_vien_id FROM selected_source WHERE sinh_vien_id>? ORDER BY sinh_vien_id) ");
        var orphanArgs = new ArrayList<Object>();
        orphanArgs.add(hocKyId);
        orphanArgs.addAll(ids);
        Long orphanCount = jdbc.queryForObject("""
                SELECT COUNT_BIG(*) FROM dbo.du_lieu_hoc_vu_dong_bo WITH(HOLDLOCK)
                WHERE hoc_ky_id=? AND dang_hien_dien_nguon=1 AND sinh_vien_id IS NULL
                    AND chuong_trinh_dao_tao_id IN (%s)
                """.formatted(marks), Long.class, orphanArgs.toArray());
        if (orphanCount != null && orphanCount > 0) {
            throw new FoundationAccess.Failure(503, "SCOPE_SOURCE_UNAVAILABLE", "semesterId");
        }
        var selected = new ArrayList<Object>();
        selected.add(json.valueToTree(ids).toString());
        selected.add(hocKyId);
        if (after != null) {
            selected.add(limit);
            selected.add(after);
        }
        var pageIds = after == null ? List.<Long>of() : jdbc.queryForList(
                cte + "SELECT sinh_vien_id FROM selected ORDER BY sinh_vien_id", Long.class, selected.toArray());
        var args = new ArrayList<Object>(selected);
        args.add(hocKyId);
        var currentProgrammes=new HashMap<Long,Long>();
        String currentColumn = warnings ? ",s.chuong_trinh_hien_tai_id" : "";
        var students=jdbc.query(cte+"SELECT x.sinh_vien_id AS candidate_id"+currentColumn+",s.id,s.mssv,s.ho_ten,s.dang_hien_dien_nguon"+metadataColumns("s")+" FROM selected x LEFT JOIN dbo.sinh_vien s WITH(HOLDLOCK) ON x.sinh_vien_id=s.id ORDER BY x.sinh_vien_id",
            (r,n)->{
                long candidate = r.getLong("candidate_id");
                if (warnings) currentProgrammes.put(candidate, (Long) r.getObject("chuong_trinh_hien_tai_id"));
                return new SinhVien(candidate,r.getString("mssv"),r.getString("ho_ten"),r.getBoolean("dang_hien_dien_nguon"),r.getObject("id")==null?null:metadata(r,"sinh_vien"));
            },selected.toArray());
        var academic=jdbc.query(cte+"SELECT h.id,h.sinh_vien_id,h.chuong_trinh_dao_tao_id,h.diem_tb_hoc_bong,h.diem_ren_luyen_nguon,h.dot_dong_bo_id,h.du_dieu_kien_tot_nghiep"+metadataColumns("h")+" FROM dbo.du_lieu_hoc_vu_dong_bo h WITH(HOLDLOCK) JOIN selected x ON x.sinh_vien_id=h.sinh_vien_id WHERE h.hoc_ky_id=? AND h.dang_hien_dien_nguon=1 ORDER BY h.id",
            (r,n)->new HocVu(new HocVuHocBongSource.HocVu(r.getLong("id"),r.getLong("sinh_vien_id"),(Long)r.getObject("chuong_trinh_dao_tao_id"),r.getBigDecimal("diem_tb_hoc_bong"),r.getString("diem_ren_luyen_nguon"),(Long)r.getObject("dot_dong_bo_id"),metadata(r,"du_lieu_hoc_vu_dong_bo")),(Boolean)r.getObject("du_dieu_kien_tot_nghiep")),args.toArray());
        List<ThanhVien> roster = academic.stream()
                .map(HocVu::hocVu)
                .filter(row -> row.chuongTrinhId() != null)
                .map(row -> new ThanhVien(row.id(), row.sinhVienId(), row.chuongTrinhId(), row.nguon()))
                .toList();
        if(warnings){
            var routed=new ArrayList<ThanhVien>();
            for(var student:students){
                var aa=academic.stream().map(HocVu::hocVu).filter(h->h.sinhVienId()==student.id()).toList();
                Long period=aa.size()==1&&ids.contains(aa.getFirst().chuongTrinhId())?aa.getFirst().chuongTrinhId():null;
                Long current=currentProgrammes.get(student.id());
                Long route=period!=null?period:ids.contains(current)?current:aa.stream().map(HocVuHocBongSource.HocVu::chuongTrinhId).filter(ids::contains).min(Long::compareTo).orElseThrow();
                routed.add(new ThanhVien(student.id(),student.id(),route,student.nguon()));
            }
            roster=List.copyOf(routed);
        }
        var tuition=jdbc.query(cte+"SELECT f.id,f.sinh_vien_id,f.hoc_phi_da_nop,f.hoc_phi"+metadataColumns("f")+" FROM dbo.hoc_phi_sinh_vien_ky f WITH(HOLDLOCK) JOIN selected x ON x.sinh_vien_id=f.sinh_vien_id WHERE f.hoc_ky_id=? AND f.dang_hien_dien_nguon=1 ORDER BY f.id",
            (r,n)->new HocPhi(r.getLong("id"),r.getLong("sinh_vien_id"),r.getBigDecimal("hoc_phi_da_nop"),metadata(r,"hoc_phi_sinh_vien_ky"),split?r.getBigDecimal("hoc_phi"):null),args.toArray());
        var grades=jdbc.query(cte+"SELECT d.id,d.sinh_vien_id,d.hoc_phan_id,d.hoc_phan_tuong_duong_id,c.ma_hoc_phan_nguon,c.ten_hoc_phan_nguon,d.diem_nguon,d.co_hoc_lai_nguon"+metadataColumns("d")+" FROM dbo.diem_ky_hoc d WITH(HOLDLOCK) JOIN selected x ON x.sinh_vien_id=d.sinh_vien_id LEFT JOIN dbo.hoc_phan c WITH(HOLDLOCK) ON c.id=d.hoc_phan_id WHERE d.hoc_ky_id=? AND d.dang_hien_dien_nguon=1 ORDER BY d.id",
            (r,n)->new HocVuHocBongSource.DiemHocPhan(r.getLong("id"),r.getLong("sinh_vien_id"),r.getLong("hoc_phan_id"),(Long)r.getObject("hoc_phan_tuong_duong_id"),r.getString("ma_hoc_phan_nguon"),r.getString("ten_hoc_phan_nguon"),r.getBigDecimal("diem_nguon"),r.getString("co_hoc_lai_nguon"),metadata(r,"diem_ky_hoc")),args.toArray());
        var programs=jdbc.query("SELECT id,nganh_quoc_gia_id,loai_ctdt_nguon FROM dbo.chuong_trinh_dao_tao WITH(HOLDLOCK) WHERE id IN ("+marks+") ORDER BY id",
            (r,n)->new HocVuHocBongSource.ChuongTrinh(r.getLong("id"),(Long)r.getObject("nganh_quoc_gia_id"),r.getString("loai_ctdt_nguon")),ids.toArray());
        try{var digest=MessageDigest.getInstance("SHA-256");digest.update((warnings?"foundation:hb:assessment:page:3|":split?"foundation:hb:historical:page:2|":after==null?"foundation:hb:historical:v1|":"foundation:hb:historical:page:1|").getBytes(StandardCharsets.UTF_8));
            Object feeValues=split?tuition.stream().map(f->Arrays.asList(f.id(),f.sinhVienId(),f.hocPhiDaNop(),f.nguon(),f.hocPhi())).toList():tuition;
            String revision=Base64.getUrlEncoder().withoutPadding().encodeToString(digest.digest(json.writeValueAsBytes(List.of(hocKyId,ids,roster,students,programs,academic,feeValues,grades))));
            return new Trang(new DuLieu(hocKyId,revision,roster,students,programs,academic,tuition,grades),pageIds,after==null||pageIds.size()<limit?null:pageIds.getLast());
        }catch(Exception e){throw new IllegalStateException("Cannot fingerprint period source",e);}
    }
}
