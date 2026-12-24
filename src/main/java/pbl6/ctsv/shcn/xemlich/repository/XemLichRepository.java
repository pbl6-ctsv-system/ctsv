package pbl6.ctsv.shcn.xemlich.repository;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.shcn.xemlich.dto.XemLichDtos.*;
import pbl6.ctsv.shcn.xemlich.exception.XemLichFailure;
import static pbl6.ctsv.shcn.xemlich.dto.XemLichDtos.*;

/** SHCN-owned, read-only projection. Ownership and published state precede SQL count and paging. */
public class XemLichRepository {
 private final pbl6.ctsv.shcn.shared.access.ShcnParticipantAuthorization authority;
 private final JdbcTemplate jdbc;private final ObjectMapper json;private final String sourceCode;
 public XemLichRepository(JdbcTemplate jdbc,ObjectMapper json,String sourceCode,pbl6.ctsv.shcn.shared.access.ShcnParticipantAuthorization authority){this.authority=authority;this.jdbc=jdbc;this.json=json;this.sourceCode=sourceCode;}
 private static void tx(){if(!TransactionSynchronizationManager.isActualTransactionActive())throw new IllegalStateException("SHCN schedules require a transaction");}
 public long source(){tx();if(sourceCode==null||sourceCode.isBlank())throw XemLichFailure.unavailable();var ids=jdbc.query("SELECT id FROM dbo.he_thong_ngoai WITH(HOLDLOCK) WHERE ma=? AND loai_he_thong=N'SIS' AND dang_hoat_dong=1",(r,n)->r.getLong(1),sourceCode);if(ids.size()!=1)throw XemLichFailure.unavailable();return ids.getFirst();}
 public Grants permissions(FoundationAccess.Identity identity){
  tx();var canonical=authority.resolve(identity,Set.of());record Grant(String code,String role,boolean global){}
  var rows=jdbc.query("""
   SELECT c.MaChucNang,r.ma,CASE WHEN p.don_vi_id IS NULL THEN 1 ELSE 0 END global_scope
   FROM dbo.phan_quyen_nguoi_dung p WITH(HOLDLOCK)
   JOIN dbo.vai_tro r WITH(HOLDLOCK) ON r.id=p.vai_tro_id AND r.dang_hoat_dong=1
   JOIN dbo.VaiTro ar WITH(HOLDLOCK) ON ar.MaVaiTro=r.ma COLLATE Latin1_General_100_BIN2 AND ar.TrangThai=1
   JOIN dbo.TaiKhoan_VaiTro av WITH(HOLDLOCK) ON av.VaiTroID=ar.ID AND av.TaiKhoanID=?
   LEFT JOIN dbo.VaiTro_ChucNang vc WITH(HOLDLOCK) ON vc.VaiTroID=ar.ID
   LEFT JOIN dbo.ChucNang c WITH(HOLDLOCK) ON c.ID=vc.ChucNangID AND c.TrangThai=1
   WHERE r.ma=N'shcn_thu_ky_khoa' AND p.nguoi_dung_id=? AND p.ma_phan_he=N'SHCN'
    AND (p.hieu_luc_tu IS NULL OR p.hieu_luc_tu<=TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00'))
    AND (p.hieu_luc_den IS NULL OR p.hieu_luc_den>TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00'))
    AND (p.don_vi_id IS NULL OR EXISTS(SELECT 1 FROM dbo.don_vi u WITH(HOLDLOCK)
      JOIN dbo.he_thong_ngoai h WITH(HOLDLOCK) ON h.id=u.he_thong_nguon_id AND h.ma=? AND h.loai_he_thong=N'SIS' AND h.dang_hoat_dong=1
      WHERE u.id=p.don_vi_id AND u.dang_hien_dien_nguon=1))
   """,(r,n)->new Grant(r.getString(1),r.getString(2),r.getBoolean(3)),identity.principal().accountId().toString(),identity.userId(),sourceCode);
  var global=new HashSet<String>();var faculty=new HashSet<String>();boolean president=false;
  // Owner 16/12: specialist/head grants never contribute class-minutes read, even with legacy IAM catalog entries.
  for(var row:rows)if(!row.global()&&"shcn_thu_ky_khoa".equals(row.role())&&row.code()!=null)faculty.add(row.code());
  return new Grants(canonical.global(),Set.copyOf(faculty),canonical.president(),canonical.managerMinutes(),canonical.lecturerRead(),canonical.lecturerSign(),canonical.presidentManage(),canonical.studentRead());
 }
 /** Faculty-wide minutes are secretary work; a lecturer/head grant cannot supply this scope. */
 public Set<String> secretaryMinutesScopes(FoundationAccess.Identity identity){
  tx();long src=source();return Set.copyOf(jdbc.query("""
   WITH roots AS (
    SELECT DISTINCT p.don_vi_id,p.bao_gom_don_vi_con
    FROM dbo.phan_quyen_nguoi_dung p WITH(HOLDLOCK)
    JOIN dbo.nguoi_dung u WITH(HOLDLOCK) ON u.id=p.nguoi_dung_id AND u.dang_hoat_dong=1 AND u.thoi_diem_xoa IS NULL
    JOIN dbo.vai_tro r WITH(HOLDLOCK) ON r.id=p.vai_tro_id AND r.dang_hoat_dong=1
    JOIN dbo.VaiTro ar WITH(HOLDLOCK) ON ar.MaVaiTro=r.ma COLLATE Latin1_General_100_BIN2 AND ar.TrangThai=1
    JOIN dbo.TaiKhoan_VaiTro av WITH(HOLDLOCK) ON av.VaiTroID=ar.ID AND av.TaiKhoanID=?
    JOIN dbo.VaiTro_ChucNang vc WITH(HOLDLOCK) ON vc.VaiTroID=ar.ID
    JOIN dbo.ChucNang c WITH(HOLDLOCK) ON c.ID=vc.ChucNangID AND c.TrangThai=1 AND c.MaChucNang=? COLLATE Latin1_General_100_BIN2
    WHERE p.nguoi_dung_id=? AND p.ma_phan_he=N'SHCN' AND p.don_vi_id IS NOT NULL
      AND r.ma=N'shcn_thu_ky_khoa' COLLATE Latin1_General_100_BIN2
      AND EXISTS(SELECT 1 FROM dbo.VaiTro_ChucNang pc WITH(HOLDLOCK)
        JOIN dbo.ChucNang prep WITH(HOLDLOCK) ON prep.ID=pc.ChucNangID AND prep.TrangThai=1
        WHERE pc.VaiTroID=ar.ID AND prep.MaChucNang=N'shcn.baoCaoKhoa.prepare' COLLATE Latin1_General_100_BIN2)
      AND (p.hieu_luc_tu IS NULL OR p.hieu_luc_tu<=TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00'))
      AND (p.hieu_luc_den IS NULL OR p.hieu_luc_den>TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00'))
   ), scope_tree AS (
    SELECT dv.id,dv.ma,roots.bao_gom_don_vi_con,CAST('/'+CONVERT(varchar(20),dv.id)+'/' AS varchar(max)) visited
    FROM roots JOIN dbo.don_vi dv WITH(HOLDLOCK) ON dv.id=roots.don_vi_id
    WHERE dv.he_thong_nguon_id=? AND dv.dang_hien_dien_nguon=1
    UNION ALL
    SELECT dv.id,dv.ma,s.bao_gom_don_vi_con,CAST(s.visited+CONVERT(varchar(20),dv.id)+'/' AS varchar(max))
    FROM scope_tree s JOIN dbo.don_vi dv WITH(HOLDLOCK) ON dv.don_vi_cha_id=s.id
    WHERE s.bao_gom_don_vi_con=1 AND dv.he_thong_nguon_id=? AND dv.dang_hien_dien_nguon=1
      AND CHARINDEX('/'+CONVERT(varchar(20),dv.id)+'/',s.visited)=0
   ) SELECT DISTINCT ma FROM scope_tree OPTION(MAXRECURSION 0)
   """,(r,n)->r.getString(1),identity.principal().accountId().toString(),MINUTES,identity.userId(),src,src));
 }
 /** Lecturer signing scope is distinct from secretary/head faculty-wide read scope. */
 public boolean teacherCanSignInFaculty(FoundationAccess.Identity identity,String faculty){
  tx();if(faculty==null||faculty.isBlank())return false;long src=source();
  return !jdbc.query("""
   WITH roots AS (
    SELECT DISTINCT p.don_vi_id,p.bao_gom_don_vi_con
    FROM dbo.nguoi_dung u WITH(HOLDLOCK)
    JOIN dbo.phan_quyen_nguoi_dung p WITH(HOLDLOCK) ON p.nguoi_dung_id=u.id
    JOIN dbo.vai_tro r WITH(HOLDLOCK) ON r.id=p.vai_tro_id AND r.dang_hoat_dong=1
    JOIN dbo.VaiTro ar WITH(HOLDLOCK) ON ar.MaVaiTro=r.ma COLLATE Latin1_General_100_BIN2 AND ar.TrangThai=1
    JOIN dbo.TaiKhoan_VaiTro av WITH(HOLDLOCK) ON av.VaiTroID=ar.ID AND av.TaiKhoanID=?
    JOIN dbo.TaiKhoan a WITH(HOLDLOCK) ON a.ID=av.TaiKhoanID AND a.TrangThai=1
    JOIN dbo.dinh_danh_dang_nhap d WITH(HOLDLOCK) ON d.nguoi_dung_id=u.id
      AND d.ma_chu_the_dang_nhap=CONVERT(varchar(36),a.ID) AND d.thoi_diem_xac_minh IS NOT NULL
    JOIN dbo.VaiTro_ChucNang vc WITH(HOLDLOCK) ON vc.VaiTroID=ar.ID
    JOIN dbo.ChucNang c WITH(HOLDLOCK) ON c.ID=vc.ChucNangID AND c.TrangThai=1
    WHERE u.id=? AND u.dang_hoat_dong=1 AND u.thoi_diem_xoa IS NULL
      AND r.ma COLLATE Latin1_General_100_BIN2=N'shcn_giang_vien'
      AND c.MaChucNang COLLATE Latin1_General_100_BIN2=N'shcn.bienBanLop.signGvcn'
      AND p.ma_phan_he=N'SHCN' AND p.don_vi_id IS NOT NULL AND d.ma_nha_cung_cap=?
      AND (p.hieu_luc_tu IS NULL OR p.hieu_luc_tu<=TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00'))
      AND (p.hieu_luc_den IS NULL OR p.hieu_luc_den>TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00'))
   ), scope_tree AS (
    SELECT dv.id,dv.ma,roots.bao_gom_don_vi_con,
      CAST('/'+CONVERT(varchar(20),dv.id)+'/' AS varchar(max)) visited
    FROM roots JOIN dbo.don_vi dv WITH(HOLDLOCK) ON dv.id=roots.don_vi_id
    WHERE dv.he_thong_nguon_id=? AND dv.dang_hien_dien_nguon=1
    UNION ALL
    SELECT dv.id,dv.ma,s.bao_gom_don_vi_con,
      CAST(s.visited+CONVERT(varchar(20),dv.id)+'/' AS varchar(max))
    FROM scope_tree s JOIN dbo.don_vi dv WITH(HOLDLOCK) ON dv.don_vi_cha_id=s.id
    WHERE s.bao_gom_don_vi_con=1 AND dv.he_thong_nguon_id=? AND dv.dang_hien_dien_nguon=1
      AND CHARINDEX('/'+CONVERT(varchar(20),dv.id)+'/',s.visited)=0
   )
   SELECT DISTINCT ma FROM scope_tree WHERE ma=? COLLATE Latin1_General_100_BIN2 OPTION(MAXRECURSION 0)
   """,(r,n)->r.getString(1),identity.principal().accountId().toString(),identity.userId(),identity.principal().issuer(),src,src,faculty).isEmpty();
 }
 private static String filtered(Query query,List<Object> args){String sql="";
  if(query.maHocKy()!=null){sql+=" AND d.ma_hoc_ky=?";args.add(query.maHocKy());}
  if(query.dotId()!=null){sql+=" AND d.id=?";args.add(query.dotId());}return sql;
 }
 public List<String> semesters(long source,Query query){
  tx();var args=new ArrayList<Object>();args.add(source);String filter=filtered(query,args);
  return jdbc.query("SELECT DISTINCT d.ma_hoc_ky FROM shcn.shcn_dot_sinh_hoat d WITH(HOLDLOCK) JOIN dbo.hoc_ky h WITH(HOLDLOCK) ON h.ma=d.ma_hoc_ky AND h.he_thong_nguon_id=? AND h.dang_hien_dien_nguon=1 WHERE d.trang_thai='DA_PHAT_HANH'"+filter+" ORDER BY d.ma_hoc_ky",(r,n)->r.getString(1),args.toArray());
 }
 private String encode(Object value){try{return json.writeValueAsString(value);}catch(java.io.IOException e){throw XemLichFailure.unavailable();}}
 public DataPage page(long source,Scope scope,Query query){
  tx();var args=new ArrayList<Object>();args.add(source);
  String from="""
    FROM shcn.shcn_lich_hop_lop l WITH(HOLDLOCK)
    JOIN shcn.shcn_dot_sinh_hoat d WITH(HOLDLOCK) ON d.id=l.ma_dot AND d.trang_thai='DA_PHAT_HANH'
    JOIN dbo.hoc_ky h WITH(HOLDLOCK) ON h.ma=d.ma_hoc_ky AND h.he_thong_nguon_id=? AND h.dang_hien_dien_nguon=1
    JOIN shcn.shcn_mau_bien_ban m WITH(HOLDLOCK) ON m.ma_dot=d.id AND m.trang_thai='DA_KHOA'
    LEFT JOIN shcn.shcn_bien_ban_lop b WITH(HOLDLOCK) ON b.ma_lich_hop=l.id AND b.ma_dot=d.id
    WHERE 1=1
   """;
  if(scope.student()){
   if(query.cheDo()!=Mode.TAT_CA||scope.students().isEmpty())return new DataPage(List.of(),0);
   var classes=scope.students().entrySet().stream().map(e->Map.of("semester",e.getKey(),"classroom",e.getValue().maLop())).toList();
   from+=" AND EXISTS(SELECT 1 FROM OPENJSON(?) WITH(semester varchar(32),classroom varchar(32)) own_class WHERE own_class.semester=d.ma_hoc_ky COLLATE Latin1_General_100_BIN2 AND own_class.classroom=l.ma_lop COLLATE Latin1_General_100_BIN2)";args.add(encode(classes));
  }else{
   String active="EXISTS(SELECT 1 FROM OPENJSON(?) current_class WHERE current_class.[value]=l.ma_lop COLLATE Latin1_General_100_BIN2)";
   String pinned="l.ma_giao_vien=? COLLATE Latin1_General_100_BIN2";
   switch(query.cheDo()){
    case TAT_CA->{from+=" AND ("+pinned+" OR "+active+")";args.add(scope.teacher());args.add(encode(scope.activeClasses()));}
    case DANG_PHU_TRACH->{from+=" AND "+pinned+" AND "+active;args.add(scope.teacher());args.add(encode(scope.activeClasses()));}
    case LICH_SU_DA_PHU_TRACH->{from+=" AND "+pinned+" AND NOT "+active;args.add(scope.teacher());args.add(encode(scope.activeClasses()));}
    case HO_SO_BAN_GIAO->{from+=" AND l.ma_giao_vien<>? COLLATE Latin1_General_100_BIN2 AND "+active;args.add(scope.teacher());args.add(encode(scope.activeClasses()));}
   }
  }
  from+=filtered(query,args);Long count=jdbc.queryForObject("SELECT COUNT_BIG(*)"+from,Long.class,args.toArray());if(count==null)throw XemLichFailure.unavailable();
  if(count==0||query.offset()>=count)return new DataPage(List.of(),count);args.add(query.offset());args.add(query.size());
  var rows=jdbc.query("SELECT l.id,d.id dot_id,d.trang_thai,d.ten_dot,d.ma_hoc_ky,h.ten,h.nam_hoc_nguon,m.ten_mau,b.id minutes_id,b.trang_thai minutes_state,b.ma_giao_vien_ky,l.ma_lop,l.ma_giao_vien "+from+" ORDER BY d.id DESC,l.ngay_hop ASC,l.id ASC OFFSET ? ROWS FETCH NEXT ? ROWS ONLY",
   (r,n)->new Stored(r.getLong(1),r.getLong(2),r.getString(3),r.getString(4),r.getString(5),r.getString(6),r.getString(7),r.getString(8),r.getObject(9,Long.class),r.getString(10),r.getString(11),r.getString(12),r.getString(13)),args.toArray());return new DataPage(rows,count);
 }
}
