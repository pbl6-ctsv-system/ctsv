package pbl6.ctsv.hocbong.kkht.xet.repository;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.hocbong.kkht.xet.entity.*;
import pbl6.ctsv.hocbong.kkht.xet.service.DieuKienEngine;
import pbl6.ctsv.hocbong.exception.HocBongFailure;

/** Detached immutable projections only; condition queries are batched per <=200 result IDs. */
public final class KetQuaRepository {
 private final EntityManager em;private final JdbcTemplate jdbc;
 public KetQuaRepository(EntityManager em,JdbcTemplate jdbc){this.em=em;this.jdbc=jdbc;}
 public record Dong(long id,long studentId,long term,long cohortId,long groupId,long programmeId,long fundVersionId,
  BigDecimal average,BigDecimal conduct,BigDecimal tuition,String status,String reason,int format,String gate,String level,BigDecimal multiplier,
  String unrounded,BigDecimal amount,String sourceBasis,String classification,String amountBasis,List<DieuKienEngine.KiemTra> conditions,@com.fasterxml.jackson.annotation.JsonIgnore BigDecimal tuitionDue) {
  public Dong(long id,long studentId,long term,long cohortId,long groupId,long programmeId,long fundVersionId,BigDecimal average,BigDecimal conduct,BigDecimal tuition,String status,String reason,int format,String gate,String level,BigDecimal multiplier,String unrounded,BigDecimal amount,String sourceBasis,String classification,String amountBasis,List<DieuKienEngine.KiemTra> conditions){this(id,studentId,term,cohortId,groupId,programmeId,fundVersionId,average,conduct,tuition,status,reason,format,gate,level,multiplier,unrounded,amount,sourceBasis,classification,amountBasis,conditions,null);}
 }
 public List<Dong> trang(long run,long generation,long after){
  var rows=em.createQuery("from KetQuaXet where lanXetId=:run and generation=:gen and id>:after order by id",KetQuaXet.class).setParameter("run",run).setParameter("gen",generation).setParameter("after",after).setMaxResults(200).getResultList();
  return project(rows);
 }
 public List<Dong> cacDong(long run,long generation,List<Long> ids){
  if(ids.isEmpty())return List.of();if(ids.size()>200)throw new IllegalArgumentException("Bounded result page required");
  var rows=em.createQuery("from KetQuaXet where lanXetId=:run and generation=:gen and id in :ids",KetQuaXet.class).setParameter("run",run).setParameter("gen",generation).setParameter("ids",ids).getResultList();
  var projected=project(rows);var map=new HashMap<Long,Dong>();projected.forEach(r->map.put(r.id(),r));return ids.stream().map(id->{var r=map.get(id);if(r==null)throw new HocBongFailure(409,"RESULT_INTEGRITY_FAILED");return r;}).toList();
 }
 private List<Dong> project(List<KetQuaXet> rows){
  if(rows.isEmpty())return List.of();var ids=rows.stream().map(KetQuaXet::getId).toList();
  var checks=em.createQuery("select c.ketQuaId,c from KiemTraDieuKien c where c.ketQuaId in :ids order by c.ma",Object[].class).setParameter("ids",ids).getResultList();
  var grouped=new HashMap<Long,List<DieuKienEngine.KiemTra>>();checks.forEach(c->grouped.computeIfAbsent((Long)c[0],k->new ArrayList<>()).add(((KiemTraDieuKien)c[1]).giaTri()));
  var projected=rows.stream().map(r->new Dong(r.getId(),r.getSinhVienId(),r.getHocKyId(),r.getKhoaHocId(),r.getNhomCtdtId(),r.getChuongTrinhId(),r.getPhienQuyId(),r.getDiemTrungBinh(),r.getDiemRenLuyen(),r.getHocPhi(),r.getTrangThai(),r.getLyDo(),r.getDinhDangKetQua(),r.getKetQuaDieuKien(),r.getLoaiHocBong(),r.getHeSoHocPhi(),r.getSoTienChuaLamTron(),r.getSoTienTuDong(),r.getCanCuJson(),r.getPhanLoaiJson(),r.getCanCuTienJson(),List.copyOf(grouped.getOrDefault(r.getId(),List.of())),r.getHocPhiPhaiNop())).toList();
  checks.forEach(c->em.detach(c[1]));rows.forEach(em::detach);return projected;
 }
 /** Only the list projection crosses JDBC. Full evidence stays on the detail path. */
 public record Row(long id,long studentId,String number,String name,long programme,long cohort,long group,
   String status,String reason,BigDecimal average,BigDecimal conduct,BigDecimal paid,String level,
   BigDecimal multiplier,BigDecimal amount,String issues){}
 public List<Row> listRows(long run,long generation,List<Long> ids){
  if(ids.isEmpty())return List.of();
  if(ids.size()>200)throw new IllegalArgumentException("Bounded result page required");
  var rows=jdbc.query("""
   SELECT k.id,k.sinh_vien_id,JSON_VALUE(k.can_cu_json,'$.studentNumber'),JSON_VALUE(k.can_cu_json,'$.studentName'),
     k.chuong_trinh_id,k.khoa_hoc_id,k.nhom_ctdt_id,k.trang_thai,k.ly_do,k.diem_tb_hoc_bong,k.diem_ren_luyen,
     k.hoc_phi_da_nop,k.loai_hoc_bong,k.he_so_hoc_phi,k.so_tien_tu_dong,JSON_QUERY(k.can_cu_json,'$.academic.issues')
   FROM OPENJSON(?) p JOIN dbo.kkht_ket_qua_xet k ON k.id=CONVERT(bigint,p.value)
   WHERE k.lan_xet_id=? AND k.generation=? ORDER BY CONVERT(int,p.[key])
   """,(r,n)->new Row(r.getLong(1),r.getLong(2),r.getString(3),r.getString(4),r.getLong(5),r.getLong(6),
     r.getLong(7),r.getString(8),r.getString(9),r.getBigDecimal(10),r.getBigDecimal(11),r.getBigDecimal(12),
     r.getString(13),r.getBigDecimal(14),r.getBigDecimal(15),r.getString(16)),ids.toString(),run,generation);
  if(!rows.stream().map(Row::id).toList().equals(ids))throw new HocBongFailure(409,"RESULT_INTEGRITY_FAILED");
  return rows;
 }
 public static String namePredicate(){
  String name="JSON_VALUE(k.can_cu_json,'$.studentName')";
  for(int c=9;c<=13;c++)name="REPLACE("+name+",NCHAR("+c+"),N' ')";
  // JSON_VALUE returns at most 4000 characters. Twelve passes collapse any run of spaces.
  for(int i=0;i<12;i++)name="REPLACE("+name+",N'  ',N' ')";
  return " AND CHARINDEX(?,REPLACE(REPLACE("+name+",N'Đ',N'D'),N'đ',N'd') COLLATE Latin1_General_100_CI_AI)>0";
 }
 public static boolean coThuTu(JdbcTemplate jdbc,long run,long generation){
  return Boolean.TRUE.equals(jdbc.queryForObject("""
   SELECT CASE WHEN EXISTS (SELECT 1 FROM dbo.kkht_ket_qua_xet
    WHERE lan_xet_id=? AND generation=? AND thu_tu_hien_thi IS NOT NULL) THEN 1 ELSE 0 END
   """,Boolean.class,run,generation));
 }
 public record TrangThuTu(List<Long> ids,Map<Long,Integer> ranks,long total){}
 public TrangThuTu trangThuTu(long run,long generation,int[] page,String status,Long cohort,Long group,boolean review,String term){
  boolean stored=coThuTu(jdbc,run,generation);
  boolean eligible="DAT".equals(status);
  String order=eligible?"thu_hang":"thu_tu_hien_thi";
  String rank="k.thu_hang";
  String filter;
  if(stored){
   filter=" FROM dbo.kkht_ket_qua_xet k WHERE k.lan_xet_id=? AND k.generation=? AND k."+order+" IS NOT NULL";
   order="khoa_hoc_id,nhom_ctdt_id,"+order;
  }else{
   // Preserve both historical arrays. Rank on an unfiltered page comes from the verified manifest.
   String array=eligible?"eligibleResultIds":"resultIds";
   rank=eligible?"CONVERT(int,p.[key])+1":"CAST(NULL AS int)";
   order="CONVERT(int,g.[key]),CONVERT(int,p.[key])";
   filter=" FROM dbo.kkht_lan_xet l CROSS APPLY OPENJSON(l.ket_qua_cong_bo_json,'$.groups') g"+
    " CROSS APPLY OPENJSON(g.value,'$."+array+"') p JOIN dbo.kkht_ket_qua_xet k ON k.id=CONVERT(bigint,p.value)"+
    " AND k.lan_xet_id=l.id AND k.generation=l.published_generation WHERE l.id=? AND l.published_generation=? AND l.generation=l.published_generation";
   if(eligible)filter+=" AND k.trang_thai='DAT'";
  }
  var args=new ArrayList<Object>(List.of(run,generation));
  if(!eligible&&status!=null){filter+=" AND k.trang_thai=?";args.add(status);}
  if(cohort!=null){filter+=" AND k.khoa_hoc_id=? AND k.nhom_ctdt_id=?";args.add(cohort);args.add(group);}
  if(term!=null){filter+=namePredicate();args.add(term);}
  if(review)filter+=" AND EXISTS(SELECT 1 FROM OPENJSON(k.can_cu_json,'$.academic.issues'))";
  long total=jdbc.queryForObject("SELECT COUNT_BIG(*)"+filter,Long.class,args.toArray());
  args.add(Math.multiplyExact(page[0],page[1]));
  args.add(page[1]);
  var ranks=new HashMap<Long,Integer>();
  var ids=jdbc.query("SELECT k.id,"+rank+filter+" ORDER BY "+order+
    " OFFSET ? ROWS FETCH NEXT ? ROWS ONLY",(rs,n)->{
     long id=rs.getLong(1);
     int position=rs.getInt(2);
     if(!rs.wasNull())ranks.put(id,position);
     return id;
    },args.toArray());
  return new TrangThuTu(ids,stored||eligible?ranks:null,total);
 }
 public Map<Long,BigDecimal> selectedAmounts(long run,long generation,List<Long> ids){
  var amounts=new HashMap<Long,BigDecimal>();
  if(ids.isEmpty())return amounts;
  jdbc.query("""
   SELECT k.id,k.so_tien_tu_dong FROM OPENJSON(?) WITH(id bigint '$') s
   JOIN dbo.kkht_ket_qua_xet k ON k.id=s.id
   WHERE k.lan_xet_id=? AND k.generation=? AND k.trang_thai='DAT'
   """,(org.springframework.jdbc.core.RowCallbackHandler)r->{amounts.put(r.getLong(1),r.getBigDecimal(2));},ids.toString(),run,generation);
  if(amounts.size()!=ids.size())throw new HocBongFailure(409,"RESULT_INTEGRITY_FAILED");
  return amounts;
 }
 public int ghiThuTu(long run,long generation,String positions){
  return jdbc.update("""
   UPDATE k SET thu_tu_hien_thi=p.pos,thu_hang=NULLIF(p.rank_no,0)
   FROM dbo.kkht_ket_qua_xet k
   JOIN OPENJSON(?) WITH (result_id bigint '$[0]',pos int '$[1]',rank_no int '$[2]') p ON p.result_id=k.id
   WHERE k.lan_xet_id=? AND k.generation=? AND k.thu_tu_hien_thi IS NULL
   """,positions,run,generation);
 }
 public long dem(long run,long generation){return em.createQuery("select count(k) from KetQuaXet k where lanXetId=:run and generation=:gen",Long.class).setParameter("run",run).setParameter("gen",generation).getSingleResult();}
 /** Called after the round fence, before fund locks. Keep membership stable through selection/export COMMIT. */
 public boolean phamViHienHanh(long scope){
  em.flush();Integer lock=jdbc.queryForObject("DECLARE @r int;EXEC @r=sys.sp_getapplock @Resource=N'hocbong:configured-groups:1',@LockMode='Shared',@LockOwner='Transaction',@LockTimeout=5000;SELECT @r",Integer.class);
  if(lock==null||lock<0)throw new HocBongFailure(503,"DEPENDENCY_UNAVAILABLE");
  return Integer.valueOf(1).equals(jdbc.queryForObject("SELECT CASE WHEN EXISTS(SELECT 1 FROM dbo.kkht_nhom_pham_vi WHERE pham_vi_id=?) AND NOT EXISTS(SELECT 1 FROM dbo.kkht_nhom_pham_vi s LEFT JOIN dbo.hb_nhom_ctdt g WITH(HOLDLOCK) ON g.id=s.nhom_ctdt_id LEFT JOIN dbo.don_vi d WITH(HOLDLOCK) ON d.id=g.don_vi_id WHERE s.pham_vi_id=? AND(g.id IS NULL OR g.da_xoa=1 OR g.phien_thanh_vien<>s.phien_thanh_vien OR g.don_vi_id IS NULL OR g.don_vi_id<>s.don_vi_id OR d.id IS NULL OR d.dang_hien_dien_nguon<>1 OR EXISTS(SELECT 1 FROM dbo.hb_nhom_ctdt_thanh_vien m WITH(HOLDLOCK) LEFT JOIN dbo.chuong_trinh_dao_tao c WITH(HOLDLOCK) ON c.id=m.chuong_trinh_dao_tao_id WHERE m.nhom_ctdt_id=g.id AND(c.id IS NULL OR c.dang_hien_dien_nguon<>1 OR c.khoa_quan_ly_id IS NULL OR c.khoa_quan_ly_id<>g.don_vi_id)))) THEN 1 ELSE 0 END",Integer.class,scope,scope));
 }
 /** SQL Server JSON projection avoids loading all persons' manifests merely to obtain group keys. */
 public Set<pbl6.ctsv.hocbong.api.KetQuaXetHoanTatAccess.NhomKey> nhomDaXet(long term,Long current){return new HashSet<>(jdbc.query("""
  SELECT DISTINCT g.cohortId,g.groupId,CASE WHEN r.result_hash COLLATE Latin1_General_100_BIN2=dbo.fn_hb_json_sha256(r.ket_qua_cong_bo_json) COLLATE Latin1_General_100_BIN2 THEN 1 ELSE 0 END valid
  FROM dbo.kkht_lan_xet r CROSS APPLY OPENJSON(r.can_cu_du_lieu,'$.groups') WITH(cohortId bigint,groupId bigint) g
  WHERE r.hoc_ky_id=? AND r.dot_xet_id<>COALESCE(?,0) AND r.trang_thai='succeeded' AND r.pipeline_version IN('KKHT-GROUPS-FULL-1','KKHT-GROUPS-FULL-2','KKHT-GROUPS-FULL-3','KKHT-GROUPS-FULL-4','KKHT-GROUPS-FULL-5') AND r.published_generation=r.generation
  """,(r,n)->{if(r.getInt(3)!=1||r.getLong(1)<1||r.getLong(2)<1)throw new HocBongFailure(409,"RESULT_INTEGRITY_FAILED");return new pbl6.ctsv.hocbong.api.KetQuaXetHoanTatAccess.NhomKey(r.getLong(1),r.getLong(2));},term,current));}
 public Set<Long> chuongTrinhDaXetIds(long term,Long current){return new HashSet<>(jdbc.query("""
  SELECT DISTINCT p.id,CASE WHEN r.result_hash COLLATE Latin1_General_100_BIN2=dbo.fn_hb_json_sha256(r.ket_qua_cong_bo_json) COLLATE Latin1_General_100_BIN2 THEN 1 ELSE 0 END valid
  FROM dbo.kkht_lan_xet r CROSS APPLY OPENJSON(r.can_cu_du_lieu,'$.scopeGroups') WITH(programmes nvarchar(max) AS JSON) g
  CROSS APPLY OPENJSON(g.programmes) WITH(id bigint) p
  WHERE r.hoc_ky_id=? AND r.dot_xet_id<>COALESCE(?,0) AND r.trang_thai='succeeded' AND r.pipeline_version IN('KKHT-GROUPS-FULL-1','KKHT-GROUPS-FULL-2','KKHT-GROUPS-FULL-3','KKHT-GROUPS-FULL-4','KKHT-GROUPS-FULL-5') AND r.published_generation=r.generation
  """,(r,n)->{if(r.getInt(2)!=1||r.getLong(1)<1)throw new HocBongFailure(409,"RESULT_INTEGRITY_FAILED");return r.getLong(1);},term,current));}
 /** Legacy national-major projection, retained for callers of the original public interface. */
 public Set<pbl6.ctsv.hocbong.api.KetQuaXetHoanTatAccess.GroupKey> chuongTrinhDaXet(long term,Long current){return new HashSet<>(jdbc.query("""
  SELECT DISTINCT g.nationalMajorId,p.id,CASE WHEN r.result_hash COLLATE Latin1_General_100_BIN2=dbo.fn_hb_json_sha256(r.ket_qua_cong_bo_json) COLLATE Latin1_General_100_BIN2 THEN 1 ELSE 0 END valid
  FROM dbo.kkht_lan_xet r CROSS APPLY OPENJSON(r.can_cu_du_lieu,'$.scopeGroups') WITH(nationalMajorId bigint,programmes nvarchar(max) AS JSON) g
  CROSS APPLY OPENJSON(g.programmes) WITH(id bigint) p
  WHERE r.hoc_ky_id=? AND r.dot_xet_id<>COALESCE(?,0) AND r.trang_thai='succeeded' AND r.pipeline_version IN('KKHT-GROUPS-FULL-1','KKHT-GROUPS-FULL-2','KKHT-GROUPS-FULL-3','KKHT-GROUPS-FULL-4','KKHT-GROUPS-FULL-5') AND r.published_generation=r.generation
  """,(r,n)->{if(r.getInt(3)!=1||r.getLong(1)<1||r.getLong(2)<1)throw new HocBongFailure(409,"RESULT_INTEGRITY_FAILED");return new pbl6.ctsv.hocbong.api.KetQuaXetHoanTatAccess.GroupKey(r.getLong(1),r.getLong(2));},term,current));}
}
