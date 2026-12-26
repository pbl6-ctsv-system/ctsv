package pbl6.ctsv.hocbong.sponsorship.council;

import com.fasterxml.jackson.databind.*;
import jakarta.persistence.EntityManager;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import static pbl6.ctsv.hocbong.sponsorship.council.CouncilDtos.*;

/** SQL protocol over existing immutable shared tables, under the same notice fence as intake/withdrawal. */
public class CouncilRepository {
 final JdbcTemplate jdbc;final EntityManager em;final ObjectMapper json;
 public CouncilRepository(JdbcTemplate j,EntityManager em,ObjectMapper json){jdbc=j;this.em=em;this.json=json;}
 public void fence(String key){fence(key,"Exclusive");}
 public void readFence(long notice){fence("ctsv:hb:tt:notice:"+notice,"Shared");}
 private void fence(String key,String mode){if(!TransactionSynchronizationManager.isActualTransactionActive())throw new IllegalStateException("Council requires caller TX");em.flush();jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.hbtt_thong_bao",Long.class);var r=jdbc.queryForObject("DECLARE @r int;EXEC @r=sys.sp_getapplock @Resource=?,@LockMode=?,@LockOwner='Transaction',@LockTimeout=5000;SELECT @r",Integer.class,key,mode);if(r==null||r<0)throw new HocBongFailure(503,"DEPENDENCY_UNAVAILABLE");em.clear();}
 public Map<String,Object> notice(long id){var rows=jdbc.queryForList("SELECT ten_hb,nam_hoc,rowversion,thoi_diem_khoa_rut FROM dbo.hbtt_thong_bao WHERE id=?",id);if(rows.isEmpty())throw new HocBongFailure(404,"NOT_FOUND");return rows.getFirst();}
 public List<Revision> history(long notice){return jdbc.query("SELECT id,phien_ban,tao_luc,tt_xac_nhan_luc,so_sv,bam_tap_du_lieu FROM dbo.hb_phien_ket_qua_hoi_dong WHERE thong_bao_tt_id=? AND hoan_tat=1 ORDER BY phien_ban DESC",(r,n)->new Revision(r.getString(1),r.getInt(2),r.getObject(3,java.time.OffsetDateTime.class).toInstant().toString(),r.getObject(4)==null?null:r.getObject(4,java.time.OffsetDateTime.class).toInstant().toString(),r.getInt(5),r.getString(6)),notice);}
 private JsonNode tree(String value){try{return json.readTree(value);}catch(Exception e){throw new HocBongFailure(409,"COUNCIL_SOURCE_INVALID");}}
 public List<Row> source(long notice){return jdbc.query("""
 SELECT a.*,s.id submission_id,s.can_cu_json basis,s.anh_chup_lop_khoa profile,s.lan_nop,
 r.id candidate_id,r.ket_qua provisional,r.cho_hoi_dong,r.can_cu_json candidate_basis,
 CASE WHEN r.id IS NOT NULL AND a.so_duyet_lan_nop=s.lan_nop AND d.id=r.doi_chieu_id AND d.lan_nop_can_cu=s.lan_nop AND d.ket_qua IS NOT NULL
 AND TRY_CONVERT(bigint,JSON_VALUE(r.can_cu_json,'$.submissionId'))=s.id
 AND NOT EXISTS(SELECT 1 FROM dbo.hbtt_yeu_cau_bo_sung y WHERE y.ho_so_tt_id=a.id AND y.trang_thai='CHO_BO_SUNG') THEN 1 ELSE 0 END ready
 FROM dbo.hbtt_ho_so a
 OUTER APPLY(SELECT TOP(1) * FROM dbo.hbtt_lan_nop_ho_so x WHERE x.ho_so_tt_id=a.id ORDER BY x.lan_nop DESC)s
 OUTER APPLY(SELECT TOP(1) * FROM dbo.hbtt_ket_qua_du_kien x WHERE x.ho_so_tt_id=a.id ORDER BY x.phien_ban DESC)r
 OUTER APPLY(SELECT TOP(1) * FROM dbo.hbtt_doi_chieu_ban_goc x WHERE x.ho_so_tt_id=a.id ORDER BY x.id DESC)d
 WHERE a.thong_bao_tt_id=? AND a.trang_thai='DA_NOP' ORDER BY a.id
 """,(r,n)->{var p=tree(r.getString("profile"));var b=tree(r.getString("basis"));String o=r.getString("provisional"),decision="TRUNG_TUYEN".equals(o)?"CAP":"KHONG_CAP";String amount=b.path("awardAmount").asText();return new Row(r.getString("id"),r.getString("sinh_vien_id"),r.getString("ma_sv"),p.path("fullName").asText(null),p.path("className").asText(null),p.path("facultyName").asText(null),r.getString("submission_id"),r.getString("candidate_id"),o,r.getBoolean("cho_hoi_dong"),amount,r.getBoolean("ready"),decision,CouncilRules.amount(decision,amount),null);},notice);}
 public List<Row> rows(long revision){var notice=jdbc.queryForObject("SELECT thong_bao_tt_id FROM dbo.hb_phien_ket_qua_hoi_dong WHERE id=?",Long.class,revision);var source=source(notice);var map=new HashMap<String,Row>();source.forEach(r->map.put(r.applicationId(),r));return jdbc.query("SELECT k.*,JSON_VALUE(r.can_cu_json,'$.submissionId') submission_id FROM dbo.hb_ket_qua_cuoi k JOIN dbo.hbtt_ket_qua_du_kien r ON r.id=k.du_kien_tt_id WHERE k.phien_id=? ORDER BY k.ho_so_tt_id",(r,n)->{var v=map.get(r.getString("ho_so_tt_id"));if(v==null||!Objects.equals(v.submissionId(),r.getString("submission_id"))||!Objects.equals(v.candidateId(),r.getString("du_kien_tt_id")))throw new HocBongFailure(409,"COUNCIL_SOURCE_INVALID");return new Row(v.applicationId(),v.studentId(),v.studentCode(),v.fullName(),v.className(),v.facultyName(),v.submissionId(),v.candidateId(),v.provisional(),v.waitingCouncil(),v.frozenAmount(),v.ready(),r.getString("quyet_dinh"),r.getBigDecimal("muc_hb_cuoi").toPlainString(),r.getString("ly_do"));},revision);}
 public String version(long notice){return Base64.getUrlEncoder().withoutPadding().encodeToString((byte[])notice(notice).get("rowversion"))+jdbc.queryForList("SELECT CONVERT(varchar(20),id)+':'+CONVERT(varchar(18),rowversion,1) FROM dbo.hbtt_ho_so WHERE thong_bao_tt_id=? ORDER BY id",String.class,notice)+jdbc.queryForList("SELECT CONVERT(varchar(20),id)+':'+CONVERT(varchar(18),tt_rowversion,1) FROM dbo.hb_phien_ket_qua_hoi_dong WHERE thong_bao_tt_id=? ORDER BY id",String.class,notice);}
 public Receipt receipt(long actor,UUID key){var found=jdbc.queryForList("SELECT du_lieu_sau FROM dbo.hb_nhat_ky WHERE nguoi_dung_id=? AND correlation_id=? AND loai_doi_tuong=N'hbtt_council_command'",String.class,actor,key);if(found.isEmpty())return null;try{return json.readValue(found.getFirst(),Receipt.class);}catch(Exception e){throw new HocBongFailure(409,"COUNCIL_SOURCE_INVALID");}}
 public long insert(long notice,Revision previous,List<Row> rows,long actor,UUID key,String hash){
  String shortHash=hash.substring(0,43);long id=jdbc.queryForObject("""
   DECLARE @ids TABLE(id bigint);INSERT dbo.hb_phien_ket_qua_hoi_dong(thong_bao_tt_id,generation,phien_ban,phien_truoc_id,result_hash,che_do_chon,trang_thai,nguoi_nhap_id,ma_lenh,bam_lenh,tao_luc,so_sv,hoan_tat)
   OUTPUT inserted.id INTO @ids VALUES(?,1,?,?,?,'all','draft',?,?,?,TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00'),?,0);SELECT id FROM @ids
   """,Long.class,notice,previous==null?1:previous.number()+1,previous==null?null:Long.valueOf(previous.id()),shortHash,actor,key,shortHash,rows.size());
  for(var row:rows)jdbc.update("INSERT dbo.hb_ket_qua_cuoi(phien_id,sinh_vien_id,ho_so_tt_id,du_kien_tt_id,quyet_dinh,muc_hb_cuoi,ly_do) VALUES(?,?,?,?,?,?,?)",id,Long.valueOf(row.studentId()),Long.valueOf(row.applicationId()),Long.valueOf(row.candidateId()),row.decision(),new java.math.BigDecimal(row.amount()),row.reason());
  jdbc.update("UPDATE dbo.hb_phien_ket_qua_hoi_dong SET hoan_tat=1,bam_tap_du_lieu=dbo.fn_hbtt_council_dataset(id) WHERE id=?",id);return id;
 }
 public long creator(long revision){return jdbc.queryForObject("SELECT nguoi_nhap_id FROM dbo.hb_phien_ket_qua_hoi_dong WHERE id=?",Long.class,revision);}
 public boolean minutesCompleted(long revision){return jdbc.queryForObject("SELECT COUNT(*) FROM dbo.hb_tai_lieu_nghiep_vu h JOIN dbo.phien_ban_van_ban v ON v.van_ban_id=h.van_ban_id JOIN dbo.yeu_cau_ky q ON q.phien_ban_van_ban_id=v.id WHERE h.phien_ket_qua_id=? AND h.loai_tai_lieu=N'BIEN_BAN_HOI_DONG' AND q.phien_ban_adapter=N'ctsv-hbtt-minutes-v1' AND q.trang_thai='completed' AND(SELECT COUNT(*) FROM dbo.buoc_ky b WHERE b.yeu_cau_ky_id=q.id AND b.trang_thai='completed')=2",Integer.class,revision)==1;}
 public void confirm(long revision,long actor){if(jdbc.update("UPDATE dbo.hb_phien_ket_qua_hoi_dong SET tt_xac_nhan_luc=TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00'),tt_nguoi_xac_nhan_id=? WHERE id=? AND tt_xac_nhan_luc IS NULL",actor,revision)!=1)throw new HocBongFailure(412,"VERSION_CONFLICT");}
}
