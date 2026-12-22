package pbl6.ctsv.mghp.application;

import jakarta.persistence.EntityManager;
import java.util.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import static pbl6.ctsv.mghp.application.BackpayEntities.*;

@Repository @ConditionalOnProperty(name="ctsv.mghp.applications.enabled",havingValue="true")
class BackpayRepository {
 @jakarta.persistence.PersistenceContext EntityManager em;
 final JdbcTemplate jdbc;
 BackpayRepository(JdbcTemplate jdbc){this.jdbc=jdbc;}
 List<Map<String,Object>> rows(String sql,Object...args){return jdbc.queryForList(sql,args);}
 Map<String,Object> one(String sql,Object...args){var rows=rows(sql,args);if(rows.isEmpty())throw IntakeProblem.missing();return rows.getFirst();}
 long count(String sql,Object...args){return jdbc.queryForObject(sql,Long.class,args);}
 <T> T save(T row){em.persist(row);em.flush();return row;}
 void flush(){em.flush();}
 void clear(){em.clear();}
 Confirmation findConfirmation(long id){return em.find(Confirmation.class,id);}
 void updateConfirmation(Confirmation c,String note,String sourceHash,String selectionHash,String sourceJson,long actor,java.time.OffsetDateTime at){em.flush();em.refresh(c);int changed=jdbc.update("UPDATE dbo.mghp_truy_linh_xac_nhan SET ghi_chu=?,lan_sua_doi=lan_sua_doi+1,nguon_hash=?,lua_chon_hash=?,nguon_json=?,nguoi_xac_nhan_id=?,thoi_diem_xac_nhan=? WHERE id=? AND phien_ban_ky_thuat=?",note,sourceHash,selectionHash,sourceJson,actor,at,c.id,c.version);if(changed!=1)throw new IntakeProblem(412,"VERSION_CONFLICT","If-Match");em.refresh(c);}
 void beginSqlScope(){jdbc.query("SELECT TOP(0) id FROM dbo.mghp_truy_linh_xac_nhan",(org.springframework.jdbc.core.RowCallbackHandler)row->{});}
 void studentLock(long student){beginSqlScope();int code=jdbc.queryForObject("DECLARE @r int;EXEC @r=sys.sp_getapplock @Resource=?,@LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=5000;SELECT @r",Integer.class,"ctsv.mghp.backpay.student."+student);if(code<0)throw new IntakeProblem(503,"DEPENDENCY_UNAVAILABLE","request");em.clear();}
 void operationLock(UUID op){beginSqlScope();int code=jdbc.queryForObject("DECLARE @r int;EXEC @r=sys.sp_getapplock @Resource=?,@LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=5000;SELECT @r",Integer.class,"ctsv.mghp.backpay.export."+op);if(code<0)throw new IntakeProblem(503,"DEPENDENCY_UNAVAILABLE","request");}
 static String literal(String q){return "%"+Objects.toString(q,"").replace("\\","\\\\").replace("%","\\%").replace("_","\\_").replace("[","\\[")+"%";}
 static final String SOURCE="""
  FROM dbo.mghp_ket_qua_hoc_ky k WITH(HOLDLOCK)
  JOIN dbo.mghp_dong_qd d WITH(HOLDLOCK) ON d.id=k.dong_qd_id
  JOIN dbo.mghp_phien_ban_qd v WITH(HOLDLOCK) ON v.id=d.phien_ban_qd_id
  JOIN dbo.mghp_quyet_dinh q WITH(HOLDLOCK) ON q.id=v.quyet_dinh_id
  JOIN dbo.mghp_cong_bo p WITH(HOLDLOCK) ON p.phien_ban_qd_id=v.id
  JOIN dbo.mghp_phien_ban_chinh_sach pv WITH(HOLDLOCK) ON pv.id=k.phien_ban_chinh_sach_id
  JOIN dbo.mghp_chinh_sach cs WITH(HOLDLOCK) ON cs.id=pv.chinh_sach_id
  WHERE q.dot_xet_id=? AND k.la_ban_hien_hanh=1 AND k.trang_thai=N'published' AND k.ty_le_giam>0
  """;
 Map<String,Object> existingRound(long id){return one("""
  SELECT r.id,r.ma_dot_xet code,r.ten name,r.trang_thai state,h.id semesterId,h.ma semesterCode,h.ten semesterName,
   h.nam_hoc_nguon academicYear,h.ngay_bat_dau startsOn,h.trang_thai_xac_minh_moc milestoneState
  FROM dbo.mghp_dot_xet r WITH(HOLDLOCK) JOIN dbo.hoc_ky h WITH(HOLDLOCK) ON h.id=r.hoc_ky_id WHERE r.id=?
  """,id);}
 Map<String,Object> round(long id){var r=existingRound(id);if(!"completed".equals(r.get("state"))||count("SELECT COUNT_BIG(*) "+SOURCE,id)==0)throw IntakeProblem.conflict("BACKPAY_ROUND_NOT_READY");if(r.get("startsOn")==null||!"verified".equals(r.get("milestoneState")))throw new IntakeProblem(503,"BACKPAY_SOURCE_UNAVAILABLE","roundId");return r;}
 List<Map<String,Object>> source(long round,long student){return rows("""
  SELECT k.id resultId,k.sinh_vien_id studentId,k.qua_trinh_hoc_id processId,k.hoc_ky_id semesterId,k.ma_pham_vi scope,
   k.ty_le_giam rate,k.phien_ban_chinh_sach_id policyVersionId,k.lan_sua_doi resultRevision,d.id lineId,
   d.mssv_luc_chot studentCode,d.ho_ten_luc_chot fullName,d.ma_lop_luc_chot classCode,d.phien_ban_ho_so_nguon_id submissionId,
   cs.ma policyCode,d.ten_chinh_sach_luc_chot policyName,p.id publicationId,p.sha256_tap_du_lieu publicationHash
  """+SOURCE+" AND k.sinh_vien_id=? ORDER BY k.id",round,student);}
 List<Long> sourceIds(long round,String query,int offset,int size){return jdbc.query("SELECT DISTINCT k.sinh_vien_id "+SOURCE+" AND (d.mssv_luc_chot COLLATE Vietnamese_100_CI_AI LIKE ? ESCAPE '\\' OR d.ho_ten_luc_chot COLLATE Vietnamese_100_CI_AI LIKE ? ESCAPE '\\') ORDER BY k.sinh_vien_id OFFSET ? ROWS FETCH NEXT ? ROWS ONLY",(r,n)->r.getLong(1),round,literal(query),literal(query),offset,size);}
 Confirmation confirmation(long round,long student){return em.createQuery("from MghpBackpayConfirmation where roundId=:r and studentId=:s",Confirmation.class).setParameter("r",round).setParameter("s",student).getResultStream().findFirst().orElse(null);}
 List<Period> periods(long parent){return em.createQuery("from MghpBackpayPeriod where confirmationId=:id order by semesterId",Period.class).setParameter("id",parent).getResultList();}
 void replacePeriods(Confirmation c,List<Period> periods){em.flush();jdbc.update("DELETE FROM dbo.mghp_truy_linh_ky WHERE xac_nhan_id=?",c.id);for(var p:periods){p.confirmationId=c.id;p.studentId=c.studentId;save(p);}}
 // MAX is a read-only indicator of any positive published rate, never benefit selection/calculation.
 List<Map<String,Object>> rates(List<Long> students){if(students.isEmpty())return List.of();return rows("SELECT sinh_vien_id studentId,hoc_ky_id semesterId,MAX(ty_le_giam) rate FROM dbo.mghp_ket_qua_hoc_ky WITH(HOLDLOCK) WHERE la_ban_hien_hanh=1 AND trang_thai=N'published' AND sinh_vien_id IN ("+marks(students.size())+") GROUP BY sinh_vien_id,hoc_ky_id ORDER BY sinh_vien_id,hoc_ky_id",students.toArray());}
 List<Map<String,Object>> claims(List<Long> students){if(students.isEmpty())return List.of();return rows("SELECT k.sinh_vien_id studentId,k.hoc_ky_id semesterId,x.dot_xet_id roundId,x.id confirmationId,x.lan_sua_doi revision FROM dbo.mghp_truy_linh_ky k WITH(HOLDLOCK) JOIN dbo.mghp_truy_linh_xac_nhan x WITH(HOLDLOCK) ON x.id=k.xac_nhan_id WHERE k.sinh_vien_id IN ("+marks(students.size())+") ORDER BY k.id",students.toArray());}
 static String marks(int n){return String.join(",",Collections.nCopies(n,"?"));}
 Export export(long id){var e=em.find(Export.class,id);if(e==null)throw IntakeProblem.missing();return e;}
 Export operation(UUID op){return em.createQuery("from MghpBackpayExport where operationId=:op",Export.class).setParameter("op",op).getResultStream().findFirst().orElse(null);}
 List<Export> exports(long round,int page,int size){return em.createQuery("from MghpBackpayExport where roundId=:r order by id desc",Export.class).setParameter("r",round).setFirstResult(Math.multiplyExact(page,size)).setMaxResults(size).getResultList();}
 List<Export> allExports(long round){return em.createQuery("from MghpBackpayExport where roundId=:r order by id desc",Export.class).setParameter("r",round).getResultList();}
 void audit(long actor,String action,String type,long id,int revision,String snapshot){em.flush();jdbc.update("INSERT dbo.nhat_ky_thao_tac(su_kien_id,loai_chu_the_thao_tac,nguoi_dung_id,hanh_dong,loai_doi_tuong,doi_tuong_id,lan_sua_doi_doi_tuong,ly_do,thoi_diem_tao) VALUES(NEWID(),N'user',?,?,?,?,?,?,SYSDATETIMEOFFSET())",actor,action,type,Long.toString(id),revision,snapshot);}
}
