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
 public List<Revision> history(long notice){return history(notice,false);}
 public List<Revision> history(long notice,boolean latestOnly){return jdbc.query("SELECT "+(latestOnly?"TOP(1) ":"")+"id,phien_ban,tao_luc,tt_xac_nhan_luc,so_sv,bam_tap_du_lieu FROM dbo.hb_phien_ket_qua_hoi_dong WHERE thong_bao_tt_id=? AND hoan_tat=1 ORDER BY phien_ban DESC",(r,n)->new Revision(r.getString(1),r.getInt(2),r.getObject(3,java.time.OffsetDateTime.class).toInstant().toString(),r.getObject(4)==null?null:r.getObject(4,java.time.OffsetDateTime.class).toInstant().toString(),r.getInt(5),r.getString(6)),notice);}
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
 private static final org.springframework.jdbc.core.RowMapper<Row> ROW=(r,n)->new Row(r.getString("id"),r.getString("sinh_vien_id"),r.getString("ma_sv"),r.getString("full_name"),r.getString("class_name"),
    r.getString("faculty"),r.getString("submission_id"),r.getString("candidate_id"),r.getString("provisional"),r.getBoolean("cho_hoi_dong"),
    r.getString("frozen"),r.getBoolean("ready"),r.getString("decision"),r.getBigDecimal("amount").toPlainString(),r.getString("reason"));
 List<Row> exportRows(long notice,long revision,long after){
  String frozen=FROZEN+"""
    AND a.id>? AND a.trang_thai='DA_NOP'
    AND s.id=(SELECT TOP(1) x.id FROM dbo.hbtt_lan_nop_ho_so x WHERE x.ho_so_tt_id=a.id ORDER BY x.lan_nop DESC)
    AND r.id=(SELECT TOP(1) x.id FROM dbo.hbtt_ket_qua_du_kien x WHERE x.ho_so_tt_id=a.id ORDER BY x.phien_ban DESC)
    """;
  String sql=BASE.formatted("1 ready,k.quyet_dinh decision,k.muc_hb_cuoi amount,k.ly_do reason",frozen,"");
  return jdbc.query(sql+"SELECT TOP(200) * FROM scoped ORDER BY id",ROW,notice,revision,after);
 }
 record Slice(List<Row> rows,long total,long matched,long granted,long ready,String amount){}
 // After freeze, read the exact submission and candidate referenced by the immutable revision.
 private static final String LIVE="""
   FROM dbo.hbtt_ho_so a
   OUTER APPLY(SELECT TOP(1) x.id,x.lan_nop,x.anh_chup_lop_khoa,x.can_cu_json FROM dbo.hbtt_lan_nop_ho_so x WHERE x.ho_so_tt_id=a.id ORDER BY x.lan_nop DESC)s
   OUTER APPLY(SELECT TOP(1) x.id,x.ket_qua,x.cho_hoi_dong,x.doi_chieu_id,x.can_cu_json FROM dbo.hbtt_ket_qua_du_kien x WHERE x.ho_so_tt_id=a.id ORDER BY x.phien_ban DESC)r
   OUTER APPLY(SELECT TOP(1) x.id,x.lan_nop_can_cu,x.ket_qua FROM dbo.hbtt_doi_chieu_ban_goc x WHERE x.ho_so_tt_id=a.id ORDER BY x.id DESC)d
   WHERE a.thong_bao_tt_id=? AND a.trang_thai='DA_NOP'
   """;
 private static final String FROZEN="""
   FROM dbo.hb_ket_qua_cuoi k
   JOIN dbo.hbtt_ho_so a ON a.id=k.ho_so_tt_id AND a.sinh_vien_id=k.sinh_vien_id
   JOIN dbo.hbtt_ket_qua_du_kien r ON r.id=k.du_kien_tt_id AND r.ho_so_tt_id=a.id
   JOIN dbo.hbtt_lan_nop_ho_so s ON s.ho_so_tt_id=a.id AND s.id=TRY_CONVERT(bigint,JSON_VALUE(r.can_cu_json,'$.submissionId'))
   WHERE a.thong_bao_tt_id=? AND k.phien_id=?
   """;
 private static final String BASE="""
   WITH basis AS (
    SELECT a.id,a.sinh_vien_id,a.ma_sv,s.id submission_id,r.id candidate_id,r.ket_qua provisional,r.cho_hoi_dong,
     JSON_VALUE(s.anh_chup_lop_khoa,'$.fullName') full_name,JSON_VALUE(s.anh_chup_lop_khoa,'$.className') class_name,
     JSON_VALUE(s.anh_chup_lop_khoa,'$.facultyName') faculty,JSON_VALUE(s.can_cu_json,'$.awardAmount') frozen,
     %s
    %s
   ), classified AS (
    SELECT *,CASE WHEN ready=0 THEN 'NOT_READY' WHEN cho_hoi_dong=1 THEN 'WAITING'
     WHEN provisional='TRUNG_TUYEN' THEN 'SELECTED' WHEN provisional='KHONG_TRUNG_TUYEN' THEN 'REJECTED' ELSE 'WAITING' END stage
    FROM basis
   ), scoped AS (SELECT *,CASE WHEN 1=1 %s THEN 1 ELSE 0 END matched FROM classified)
   """;
 private static final String PROPOSED="""
   CASE WHEN r.id IS NOT NULL AND a.so_duyet_lan_nop=s.lan_nop AND d.id=r.doi_chieu_id AND d.lan_nop_can_cu=s.lan_nop AND d.ket_qua IS NOT NULL
    AND TRY_CONVERT(bigint,JSON_VALUE(r.can_cu_json,'$.submissionId'))=s.id
    AND NOT EXISTS(SELECT 1 FROM dbo.hbtt_yeu_cau_bo_sung y WHERE y.ho_so_tt_id=a.id AND y.trang_thai='CHO_BO_SUNG') THEN 1 ELSE 0 END ready,
   CASE WHEN r.ket_qua='TRUNG_TUYEN' THEN 'CAP' ELSE 'KHONG_CAP' END decision,
   CASE WHEN r.ket_qua='TRUNG_TUYEN' THEN CONVERT(decimal(19,0),JSON_VALUE(s.can_cu_json,'$.awardAmount')) ELSE 0 END amount,
   CAST(NULL AS nvarchar(2000)) reason
   """;
 Slice page(long notice,Revision revision,Filter f){
  var args=new ArrayList<Object>();args.add(notice);
  boolean live=revision==null;
  if(!live)args.add(Long.valueOf(revision.id()));
  String predicate="";
  if(f.q()!=null&&!f.q().isBlank()){
   predicate+=" AND (CHARINDEX(?,ma_sv)>0 OR CHARINDEX(?,REPLACE(REPLACE(full_name,N'Đ',N'D'),N'đ',N'd') COLLATE Latin1_General_100_CI_AI)>0 OR CHARINDEX(?,class_name)>0)";
   String term=f.q().strip();
   args.add(term);args.add(term.replace('Đ','D').replace('đ','d'));args.add(term);
  }
  if(f.decision()!=null){predicate+=" AND decision=?";args.add(f.decision());}
  if(f.provisional()!=null){predicate+=" AND stage=?";args.add(f.provisional());}
  String sql=BASE.formatted(live?PROPOSED:"1 ready,k.quyet_dinh decision,k.muc_hb_cuoi amount,k.ly_do reason",live?LIVE:FROZEN,predicate);
  var totals=jdbc.queryForObject(sql+"""
   SELECT COUNT_BIG(*),SUM(matched),SUM(CASE WHEN decision='CAP' THEN 1 ELSE 0 END),SUM(ready),COALESCE(SUM(amount),0) FROM scoped
   """,(r,n)->new Slice(List.of(),r.getLong(1),r.getLong(2),r.getLong(3),r.getLong(4),r.getBigDecimal(5).toPlainString()),args.toArray());
  if(!live&&revision.count()!=totals.total())throw new HocBongFailure(409,"COUNCIL_SOURCE_INVALID");
  int offset=Math.multiplyExact(f.page(),f.size());
  if(offset>=totals.matched())return totals;
  String order="id";
  if(f.sort()!=null){
   String column=switch(f.sort()){
    case "decision"->"CASE WHEN decision='CAP' THEN 0 ELSE 1 END";
    case "amount"->f.beforeMeeting()?"CONVERT(decimal(19,0),frozen)":"amount";
    case "provisional"->"CASE stage WHEN 'NOT_READY' THEN 0 WHEN 'WAITING' THEN 1 WHEN 'SELECTED' THEN 2 ELSE 3 END";
    default->throw HocBongFailure.invalid("sort");
   };
   order=column+("desc".equals(f.direction())?" DESC,":" ASC,")+"id";
  }
  args.add(offset);args.add(f.size());
  var rows=jdbc.query(sql+"SELECT * FROM scoped WHERE matched=1 ORDER BY "+order+" OFFSET ? ROWS FETCH NEXT ? ROWS ONLY",
   ROW,args.toArray());
  return new Slice(rows,totals.total(),totals.matched(),totals.granted(),totals.ready(),totals.amount());
 }
 public String version(long notice){
  // Fixed-size revision stamp. Include withdrawals, resubmissions and all council revisions.
  return jdbc.queryForObject("""
   SELECT CONVERT(varchar(18),n.rowversion,1)+':'+
    CONVERT(varchar(64),HASHBYTES('SHA2_256',ISNULL((
     SELECT STRING_AGG(CONVERT(varchar(max),a.id)+':'+CONVERT(varchar(18),a.rowversion,1),',') WITHIN GROUP (ORDER BY a.id)
     FROM dbo.hbtt_ho_so a WHERE a.thong_bao_tt_id=n.id),'')),2)+':'+
    CONVERT(varchar(64),HASHBYTES('SHA2_256',ISNULL((
     SELECT STRING_AGG(CONVERT(varchar(max),h.id)+':'+CONVERT(varchar(18),h.tt_rowversion,1),',') WITHIN GROUP (ORDER BY h.id)
     FROM dbo.hb_phien_ket_qua_hoi_dong h WHERE h.thong_bao_tt_id=n.id),'')),2)
   FROM dbo.hbtt_thong_bao n WHERE n.id=?
   """,String.class,notice);
 }
 public Receipt receipt(long actor,UUID key){var found=jdbc.queryForList("SELECT du_lieu_sau FROM dbo.hb_nhat_ky WHERE nguoi_dung_id=? AND correlation_id=? AND loai_doi_tuong=N'hbtt_council_command'",String.class,actor,key);if(found.isEmpty())return null;try{return json.readValue(found.getFirst(),Receipt.class);}catch(Exception e){throw new HocBongFailure(409,"COUNCIL_SOURCE_INVALID");}}
 public long insert(long notice,Revision previous,List<Row> rows,long actor,UUID key,String hash){
  String shortHash=hash.substring(0,43);long id=jdbc.queryForObject("""
   DECLARE @ids TABLE(id bigint);INSERT dbo.hb_phien_ket_qua_hoi_dong(thong_bao_tt_id,generation,phien_ban,phien_truoc_id,result_hash,che_do_chon,trang_thai,nguoi_nhap_id,ma_lenh,bam_lenh,tao_luc,so_sv,hoan_tat)
   OUTPUT inserted.id INTO @ids VALUES(?,1,?,?,?,'all','draft',?,?,?,TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00'),?,0);SELECT id FROM @ids
   """,Long.class,notice,previous==null?1:previous.number()+1,previous==null?null:Long.valueOf(previous.id()),shortHash,actor,key,shortHash,rows.size());
  // Bind only server-validated columns. The statement and the completeness check share the existing transaction.
  String payload;
  var records=json.createArrayNode();
  for(var row:rows)records.addObject().put("student",row.studentId()).put("application",row.applicationId())
   .put("candidate",row.candidateId()).put("decision",row.decision()).put("amount",row.amount()).put("reason",row.reason());
  try{payload=json.writeValueAsString(records);}
  catch(com.fasterxml.jackson.core.JsonProcessingException e){throw new IllegalStateException(e);}
  jdbc.update("""
   INSERT dbo.hb_ket_qua_cuoi(phien_id,sinh_vien_id,ho_so_tt_id,du_kien_tt_id,quyet_dinh,muc_hb_cuoi,ly_do)
   SELECT ?,student,application,candidate,decision,amount,reason FROM OPENJSON(?)
   WITH(student bigint '$.student',application bigint '$.application',candidate bigint '$.candidate',
        decision varchar(16) '$.decision',amount decimal(19,0) '$.amount',reason nvarchar(max) '$.reason')
   """,id,payload);
  jdbc.update("UPDATE dbo.hb_phien_ket_qua_hoi_dong SET hoan_tat=1,bam_tap_du_lieu=dbo.fn_hbtt_council_dataset(id) WHERE id=?",id);return id;
 }
 public long creator(long revision){return jdbc.queryForObject("SELECT nguoi_nhap_id FROM dbo.hb_phien_ket_qua_hoi_dong WHERE id=?",Long.class,revision);}
 public boolean minutesCompleted(long revision){return jdbc.queryForObject("SELECT COUNT(*) FROM dbo.hb_tai_lieu_nghiep_vu h JOIN dbo.phien_ban_van_ban v ON v.van_ban_id=h.van_ban_id JOIN dbo.yeu_cau_ky q ON q.phien_ban_van_ban_id=v.id WHERE h.phien_ket_qua_id=? AND h.loai_tai_lieu=N'BIEN_BAN_HOI_DONG' AND q.phien_ban_adapter=N'ctsv-hbtt-minutes-v1' AND q.trang_thai='completed' AND(SELECT COUNT(*) FROM dbo.buoc_ky b WHERE b.yeu_cau_ky_id=q.id AND b.trang_thai='completed')=2",Integer.class,revision)==1;}
 public void confirm(long revision,long actor){if(jdbc.update("UPDATE dbo.hb_phien_ket_qua_hoi_dong SET tt_xac_nhan_luc=TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00'),tt_nguoi_xac_nhan_id=? WHERE id=? AND tt_xac_nhan_luc IS NULL",actor,revision)!=1)throw new HocBongFailure(412,"VERSION_CONFLICT");}
}
