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
 /** Search metadata only; do not load each student's courses or condition entities. */
 public record TenSinhVien(long id,String ten,String trangThai,boolean needsReview) {
  public TenSinhVien(long id,String ten,String trangThai){this(id,ten,trangThai,false);}
 }
 public List<TenSinhVien> tenSinhVien(long run,long generation,List<Long> ids){
  if(ids.isEmpty())return List.of();if(ids.size()>200)throw new IllegalArgumentException("Bounded search batch required");
  String placeholders=String.join(",",Collections.nCopies(ids.size(),"?"));var args=new ArrayList<Object>();args.add(run);args.add(generation);args.addAll(ids);
  return jdbc.query("SELECT id,JSON_VALUE(can_cu_json,'$.studentName'),trang_thai,CASE WHEN EXISTS(SELECT 1 FROM OPENJSON(can_cu_json,'$.academic.issues')) THEN 1 ELSE 0 END FROM dbo.kkht_ket_qua_xet WHERE lan_xet_id=? AND generation=? AND id IN ("+placeholders+")",(r,n)->new TenSinhVien(r.getLong(1),r.getString(2),r.getString(3),r.getBoolean(4)),args.toArray());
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
