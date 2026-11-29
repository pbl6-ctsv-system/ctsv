package pbl6.ctsv.mghp.application;
import jakarta.persistence.EntityManager;
import java.time.*;import java.util.*;
import org.springframework.stereotype.Repository;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import static pbl6.ctsv.mghp.application.PublicationEntities.*;
import static pbl6.ctsv.mghp.application.PublicationRules.*;

@Repository @ConditionalOnProperty(name="ctsv.mghp.applications.enabled",havingValue="true")
class PublicationRepository {
 @jakarta.persistence.PersistenceContext EntityManager em;
 final IntakeRepository intake;final org.springframework.jdbc.core.JdbcTemplate jdbc;
 PublicationRepository(IntakeRepository intake,org.springframework.jdbc.core.JdbcTemplate jdbc){this.intake=intake;this.jdbc=jdbc;}
 <T extends ApplicationEntities.Row>T save(T row){em.persist(row);em.flush();return row;}
 List<Map<String,Object>> rows(String sql,Object...args){return intake.rows(sql,args);}
 Map<String,Object> row(String sql,Object...args){return intake.row(sql,args);}
 List<EvaluationEntities.Benefit> benefits(long process,long policy,String scope){return em.createQuery("from P08Benefit where processId=:p and policyId=:c and scopeCode=:s",EvaluationEntities.Benefit.class).setParameter("p",process).setParameter("c",policy).setParameter("s",scope).getResultList();}
 int update(String sql,Object...args){em.flush();return jdbc.update(sql,args);}
 long insert(String table,Map<String,Object> values){em.flush();var names=new ArrayList<>(values.keySet());return jdbc.queryForObject("INSERT dbo."+table+" ("+String.join(",",names)+") VALUES ("+String.join(",",Collections.nCopies(names.size(),"?"))+");SELECT CAST(SCOPE_IDENTITY() AS bigint)",Long.class,values.values().toArray());}
 Publication publication(long version){return em.createQuery("from P12Publication where versionId=:v",Publication.class).setParameter("v",version).getResultStream().findFirst().orElse(null);}
 List<Result> results(long publication){return em.createQuery("from P12Result where lineId in(select id from P10Line where versionId=:v) order by id",Result.class).setParameter("v",em.find(Publication.class,publication).versionId).getResultList();}
 List<DocumentProof> proofs(long version){
  var documents=rows("""
   SELECT v.id,v.sha256_tap_du_lieu dataset,l.loai_van_ban type,l.trang_thai linkState,q.trang_thai state,
    f.sha256 originalHash,q.id requestId
   FROM dbo.mghp_lien_ket_phien_ban_van_ban l
   JOIN dbo.phien_ban_van_ban v ON v.id=l.phien_ban_van_ban_dung_chung_id
   JOIN dbo.tep_dinh_kem f ON f.id=v.tep_goc_id
   LEFT JOIN dbo.yeu_cau_ky q ON q.phien_ban_van_ban_id=v.id AND q.phien_ban_adapter=N'ctsv-p11-v1'
   WHERE l.trang_thai=N'current' AND (l.phien_ban_qd_id=? OR l.bien_ban_id IN(SELECT id FROM dbo.mghp_bien_ban WHERE phien_ban_qd_nguon_id=?))
   ORDER BY l.loai_van_ban,l.id
   """,version,version);
  return documents.stream().map(d->{
   var steps=rows("""
    SELECT s.thu_tu_ky n,s.vai_tro_nguoi_ky role,s.nguoi_dung_noi_bo_id actor,s.trang_thai state,
     n.sha256_van_ban inputHash,n.sha256_pdf_da_ky outputHash,n.trang_thai_chu_ky_phia_ca receiptStatus,
     a.tep_dinh_kem_id fileId,a.trang_thai_toan_ven integrity,a.trang_thai_kiem_tra_chu_ky crypto,
     f.sha256 fileHash,f.trang_thai_luu_tru fileState,f.thoi_diem_xoa deleted,f.kieu_phan_phoi delivery,f.loai_tai_nguyen resource
    FROM dbo.buoc_ky s LEFT JOIN dbo.bien_nhan_ky n ON n.buoc_ky_id=s.id AND n.duoc_chon=1
    LEFT JOIN dbo.tep_ket_qua_ky a ON a.bien_nhan_ky_id=n.id AND a.yeu_cau_ky_id=s.yeu_cau_ky_id
    LEFT JOIN dbo.tep_dinh_kem f ON f.id=a.tep_dinh_kem_id
    WHERE s.yeu_cau_ky_id=? ORDER BY s.thu_tu_ky,s.id
    """,d.get("requestId"));
   var proofs=steps.stream().map(s->new StepProof(((Number)s.get("n")).intValue(),(String)s.get("role"),s.get("actor")==null?0:((Number)s.get("actor")).longValue(),s.get("fileId")==null?0:((Number)s.get("fileId")).longValue(),(String)s.get("inputHash"),(String)s.get("outputHash"),(String)s.get("receiptStatus"),"available".equals(s.get("fileState"))&&s.get("deleted")==null&&"authenticated".equals(s.get("delivery"))&&"raw".equals(s.get("resource"))&&Objects.equals(s.get("fileHash"),s.get("outputHash")),"completed".equals(s.get("state"))&&"verified".equals(s.get("integrity"))&&"cryptographic_verified".equals(s.get("crypto")))).toList();
   boolean ack=!"quyet_dinh".equals(d.get("type"))||!steps.isEmpty()&&!rows("SELECT id FROM dbo.ghi_nhan_xem_van_ban WHERE phien_ban_van_ban_id=? AND nguoi_nhan_xet_id=? AND loai_nhan_xet=N'pdf_input' AND ket_qua_nhan_xet=N'reviewed' AND ghi_chu=?",d.get("id"),steps.getFirst().get("actor"),d.get("originalHash")).isEmpty();
   return new DocumentProof(((Number)d.get("id")).longValue(),(String)d.get("type"),(String)d.get("dataset"),"current".equals(d.get("linkState")),(String)d.get("state"),(String)d.get("originalHash"),proofs,ack);
  }).toList();
 }
 String blockReason(long version){return (String)intake.row("SELECT ly_do_chan_cong_bo reason FROM dbo.mghp_phien_ban_qd WHERE id=?",version).get("reason");}
 String portalStatus(Publication pub){
  var jobs=rows("SELECT trang_thai state,sha256_du_lieu_gui hash,ket_qua_hoc_ky_nguon_id resultId FROM dbo.cong_sv_su_kien_cap_nhat WHERE cong_bo_id=? AND loai_doi_tuong=N'mghp_result'",pub.id);
  var results=results(pub.id);var expected=results.stream().map(k->k.id).collect(java.util.stream.Collectors.toSet());if(results.isEmpty()||jobs.size()!=results.size()||!jobs.stream().map(j->((Number)j.get("resultId")).longValue()).collect(java.util.stream.Collectors.toSet()).equals(expected))return "error";
  for(var job:jobs){if(!Objects.equals(pub.hash,job.get("hash"))||"failed".equals(job.get("state")))return "error";if(!"processed".equals(job.get("state")))return "pending";}
  var projected=rows("SELECT ket_qua_hoc_ky_id resultId,lan_sua_doi_ket_qua_huong revision FROM dbo.cong_sv_ket_qua_mghp WHERE cong_bo_id=? AND sha256_du_lieu_nguon=?",pub.id,pub.hash);
  return projected.size()==results.size()&&results.stream().allMatch(k->projected.stream().anyMatch(p->Objects.equals(k.id,((Number)p.get("resultId")).longValue())&&k.revision==((Number)p.get("revision")).intValue()))?"ready":"error";
 }
}
