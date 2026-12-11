package pbl6.ctsv.shcn.phancongtonghop.reference;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.shcn.phancongkhoa.config.PhanCongKhoaSettings;
import pbl6.ctsv.shcn.phancongtonghop.dto.PhanCongTongHopDtos.*;
import static pbl6.ctsv.shcn.phancongtonghop.exception.PhanCongTongHopFailure.*;

/** Read-only Foundation/IAM adapter. School-wide capabilities require both current Auth and Foundation grants. */
public final class JdbcPhanCongTongHopReference implements PhanCongTongHopReferencePort {
    private final JdbcTemplate jdbc;
    private final PhanCongKhoaSettings settings;
    public JdbcPhanCongTongHopReference(JdbcTemplate jdbc,PhanCongKhoaSettings settings){this.jdbc=jdbc;this.settings=settings;}
    private void transaction(){if(!TransactionSynchronizationManager.isActualTransactionActive())throw new IllegalStateException("SHCN reference requires a local transaction");}
    @Override public Optional<pbl6.ctsv.shcn.shared.signing.PhanCongSigningOptions.SignerProfile> nguoiDung(long userId){
        transaction();return jdbc.query("SELECT ho_ten,dia_chi_email FROM dbo.nguoi_dung WITH(HOLDLOCK) WHERE id=? AND dang_hoat_dong=1",
            (r,n)->new pbl6.ctsv.shcn.shared.signing.PhanCongSigningOptions.SignerProfile(r.getString(1),r.getString(2)),userId).stream().findFirst();
    }
    @Override public Actor quyen(FoundationAccess.Identity identity){
        transaction();
        var codes=new HashSet<>(jdbc.query("""
            SELECT DISTINCT c.MaChucNang
            FROM dbo.phan_quyen_nguoi_dung p WITH(UPDLOCK,HOLDLOCK)
            JOIN dbo.vai_tro r WITH(HOLDLOCK) ON r.id=p.vai_tro_id AND r.dang_hoat_dong=1
            JOIN dbo.VaiTro ar WITH(HOLDLOCK) ON ar.MaVaiTro COLLATE Latin1_General_100_BIN2=r.ma COLLATE Latin1_General_100_BIN2 AND ar.TrangThai=1
            JOIN dbo.TaiKhoan_VaiTro av WITH(HOLDLOCK) ON av.VaiTroID=ar.ID AND av.TaiKhoanID=?
            JOIN dbo.VaiTro_ChucNang e WITH(HOLDLOCK) ON e.VaiTroID=ar.ID
            JOIN dbo.ChucNang c WITH(HOLDLOCK) ON c.ID=e.ChucNangID AND c.TrangThai=1
            WHERE p.nguoi_dung_id=? AND p.ma_phan_he COLLATE Latin1_General_100_BIN2=N'SHCN' AND p.don_vi_id IS NULL
              AND (p.hieu_luc_tu IS NULL OR p.hieu_luc_tu<=TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00'))
              AND (p.hieu_luc_den IS NULL OR p.hieu_luc_den>TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00'))
              AND c.MaChucNang COLLATE Latin1_General_100_BIN2 IN
                (N'shcn.phanCongTongHop.read',N'shcn.phanCongTongHop.prepare',N'shcn.phanCongTongHop.submit',N'shcn.phanCongTongHop.confirm',N'shcn.phanCongTongHop.sign')
            """,(r,n)->r.getString(1),identity.principal().accountId().toString(),identity.userId()));
        return new Actor(identity.userId(),identity.principal().accountId().toString(),codes.contains("shcn.phanCongTongHop.read"),codes.contains("shcn.phanCongTongHop.prepare"),
            codes.contains("shcn.phanCongTongHop.submit"),codes.contains("shcn.phanCongTongHop.confirm"),codes.contains("shcn.phanCongTongHop.sign"));
    }
    private long source(){
        transaction();if(settings.sourceCode()==null||settings.sourceCode().isBlank())throw unavailable();
        var ids=jdbc.query("SELECT id FROM dbo.he_thong_ngoai WITH(HOLDLOCK) WHERE ma=? AND dang_hoat_dong=1",(r,n)->r.getLong(1),settings.sourceCode());
        if(ids.size()!=1)throw unavailable();return ids.getFirst();
    }
    @Override public List<String> namHoc(){return jdbc.query("SELECT DISTINCT nam_hoc_nguon FROM dbo.hoc_ky WITH(HOLDLOCK) WHERE he_thong_nguon_id=? AND dang_hien_dien_nguon=1 AND nam_hoc_nguon IS NOT NULL ORDER BY nam_hoc_nguon DESC",(r,n)->r.getString(1),source());}
    @Override public void kiemTraHocKy(String year,String semester){
        if(!namHoc().contains(year))throw invalid("namHoc");
        if(semester!=null&&jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.hoc_ky WITH(HOLDLOCK) WHERE he_thong_nguon_id=? AND dang_hien_dien_nguon=1 AND ma=? AND nam_hoc_nguon=?",Long.class,source(),semester,year)!=1L)throw invalid("maHocKy");
    }
    @Override public List<LopThamChieu> lopHoatDong(){
        long src=source();
        var rows=jdbc.query("""
            SELECT l.ma,l.ten,d.ma faculty,d.ten faculty_name
            FROM dbo.lop_sinh_hoat l WITH(HOLDLOCK)
            LEFT JOIN dbo.don_vi d WITH(HOLDLOCK) ON d.id=l.khoa_quan_ly_id AND d.he_thong_nguon_id=l.he_thong_nguon_id AND d.dang_hien_dien_nguon=1
            WHERE l.he_thong_nguon_id=? AND l.dang_hien_dien_nguon=1 ORDER BY d.ma,l.ma,l.id
            """,(r,n)->new LopThamChieu(r.getString(1),r.getString(2),r.getString(3),r.getString(4)),src);
        var seen=new HashSet<String>();for(var row:rows)if(row.maLop()==null||!seen.add(row.maLop()))throw unavailable();return rows;
    }
    private Map<String,String> names(String table,String code,String label,Collection<String> values,long src){
        var result=new HashMap<String,String>();var seen=new HashSet<String>();var list=new ArrayList<>(new TreeSet<>(values));
        for(int start=0;start<list.size();start+=500){
            var part=list.subList(start,Math.min(start+500,list.size()));var args=new ArrayList<Object>();args.add(src);args.addAll(part);
            jdbc.query("SELECT "+code+","+label+" FROM dbo."+table+" WITH(HOLDLOCK) WHERE he_thong_nguon_id=? AND "+code+" IN ("+String.join(",",Collections.nCopies(part.size(),"?"))+")",r->{
                String key=r.getString(1);if(!seen.add(key))throw unavailable();result.put(key,r.getString(2));
            },args.toArray());
        }
        return result;
    }
    @Override public List<DongTongHopLopDTO> boSungTen(List<DongTongHopLopDTO> rows){
        long src=source();
        var faculties=names("don_vi","ma","ten",rows.stream().map(DongTongHopLopDTO::maKhoa).toList(),src);
        var classes=names("lop_sinh_hoat","ma","ten",rows.stream().map(DongTongHopLopDTO::maLop).toList(),src);
        var staff=names("can_bo","ma_cb","ho_ten",rows.stream().map(DongTongHopLopDTO::maGiaoVien).toList(),src);
        return rows.stream().map(r->new DongTongHopLopDTO(r.id(),r.maKhoa(),faculties.get(r.maKhoa()),r.maLop(),classes.get(r.maLop()),r.maGiaoVien(),staff.get(r.maGiaoVien()),r.ghiChu())).toList();
    }
    @Override public Page<DongTongHopLopDTO> chiTietLop(long id,String faculty,pbl6.ctsv.shcn.phancongtonghop.validation.PhanCongTongHopRequests.PageQuery p){
        long src=source();var args=new ArrayList<Object>(List.of(src,src,src,id));
        String from="""
            FROM shcn.shcn_tong_hop_nguon_khoa n WITH(HOLDLOCK)
            JOIN shcn.shcn_phan_cong_gvcn_khoa d WITH(HOLDLOCK) ON d.ma_danh_sach_khoa=n.ma_danh_sach_khoa
            LEFT JOIN dbo.don_vi f WITH(HOLDLOCK) ON f.ma=n.ma_khoa AND f.he_thong_nguon_id=?
            LEFT JOIN dbo.lop_sinh_hoat l WITH(HOLDLOCK) ON l.ma=d.ma_lop AND l.he_thong_nguon_id=?
            LEFT JOIN dbo.can_bo c WITH(HOLDLOCK) ON c.ma_cb=d.ma_giao_vien AND c.he_thong_nguon_id=?
            WHERE n.ma_danh_sach_tong_hop=?
            """;
        if(faculty!=null){from+=" AND n.ma_khoa=?";args.add(faculty);}
        from+=" AND (?=N'' OR CHARINDEX(?,d.ma_lop)>0 OR CHARINDEX(?,l.ten)>0 OR CHARINDEX(?,d.ma_giao_vien)>0 OR CHARINDEX(?,c.ho_ten)>0)";
        for(int i=0;i<5;i++)args.add(p.q());long count=Objects.requireNonNull(jdbc.queryForObject("SELECT COUNT_BIG(*) "+from,Long.class,args.toArray()));
        args.add(p.offset());args.add(p.size());
        var rows=jdbc.query("SELECT d.id,n.ma_khoa,f.ten,d.ma_lop,l.ten,d.ma_giao_vien,c.ho_ten,d.ghi_chu "+from+" ORDER BY n.ma_khoa,d.ma_lop,d.id OFFSET ? ROWS FETCH NEXT ? ROWS ONLY",(r,n)->new DongTongHopLopDTO(Long.toString(r.getLong(1)),r.getString(2),r.getString(3),r.getString(4),r.getString(5),r.getString(6),r.getString(7),r.getString(8)),args.toArray());
        return new Page<>(rows,p.page(),p.size(),count);
    }
}
