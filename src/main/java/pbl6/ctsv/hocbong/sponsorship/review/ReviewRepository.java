package pbl6.ctsv.hocbong.sponsorship.review;
import pbl6.ctsv.hocbong.sponsorship.application.SponsoredAcademicReader;
import com.fasterxml.jackson.databind.*;import jakarta.persistence.EntityManager;import java.util.*;import java.time.OffsetDateTime;import java.sql.*;
import pbl6.ctsv.hocbong.sponsorship.application.entity.SponsoredApplication;
import org.springframework.jdbc.core.JdbcTemplate;import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.hocbong.exception.HocBongFailure;import static pbl6.ctsv.hocbong.sponsorship.review.ReviewDtos.*;
public class ReviewRepository {
 public record CommandRecord(String requestHash,Receipt receipt){}
 private final EntityManager em;private final JdbcTemplate jdbc;private final ObjectMapper json;
 public ReviewRepository(EntityManager em,JdbcTemplate jdbc,ObjectMapper json){this.em=em;this.jdbc=jdbc;this.json=json;}
 private void tx(){if(!TransactionSynchronizationManager.isActualTransactionActive())throw new IllegalStateException("Review requires caller TX");}
 public void commandLock(long actor,UUID key){tx();em.flush();jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.hb_nhat_ky WITH(UPDLOCK,HOLDLOCK) WHERE nguoi_dung_id=? AND correlation_id=? AND loai_doi_tuong=N'hbtt_review_command'",Long.class,actor,key);Integer v=jdbc.queryForObject("DECLARE @r int; EXEC @r=sys.sp_getapplock @Resource=?,@LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=5000; SELECT @r",Integer.class,"ctsv:hb:tt:review:"+actor+":"+key);if(v==null||v<0)throw new HocBongFailure(503,"DEPENDENCY_UNAVAILABLE");}
 public CommandRecord receipt(long actor,UUID key){tx();var rows=jdbc.queryForList("SELECT du_lieu_sau FROM dbo.hb_nhat_ky WHERE nguoi_dung_id=? AND correlation_id=? AND loai_doi_tuong=N'hbtt_review_command'",String.class,actor,key);if(rows.isEmpty())return null;if(rows.size()!=1)throw new HocBongFailure(409,"REVIEW_INTEGRITY_FAILED");try{return json.readValue(rows.getFirst(),CommandRecord.class);}catch(Exception e){throw new HocBongFailure(409,"REVIEW_INTEGRITY_FAILED");}}
 static String time(ResultSet r,String col)throws SQLException{var t=r.getObject(col,OffsetDateTime.class);return t==null?null:t.toInstant().toString();}
 private JsonNode tree(String s){try{return json.readTree(s);}catch(Exception e){throw new HocBongFailure(409,"REVIEW_INTEGRITY_FAILED");}}
 public Precheck precheck(long id){tx();return jdbc.query("SELECT so_duyet_lan_nop,so_duyet_noi_dung,nguoi_so_duyet_id,so_duyet_luc FROM dbo.hbtt_ho_so WHERE id=? AND so_duyet_lan_nop IS NOT NULL",(r,n)->new Precheck(r.getInt(1),r.getString(2),r.getString(3),time(r,"so_duyet_luc")),id).stream().findFirst().orElse(null);}
 public List<Appointment> appointments(long id){tx();return jdbc.query("SELECT * FROM dbo.hbtt_doi_chieu_ban_goc WHERE ho_so_tt_id=? ORDER BY id DESC",(r,n)->new Appointment(r.getString("id"),r.getInt("lan_nop_can_cu"),time(r,"hen_luc"),r.getString("dia_diem"),time(r,"tao_luc"),r.getString("nguoi_hen_id"),r.getString("ket_qua"),r.getString("noi_dung_doi_chieu"),r.getString("nguoi_doi_chieu_id"),time(r,"xac_nhan_luc")),id);}
 public List<Candidate> candidates(long id){tx();return jdbc.query("SELECT * FROM dbo.hbtt_ket_qua_du_kien WHERE ho_so_tt_id=? ORDER BY phien_ban DESC",(r,n)->new Candidate(r.getString("id"),r.getInt("phien_ban"),r.getString("doi_chieu_id"),r.getString("ket_qua"),r.getBigDecimal("gia_tri_de_xuat").toPlainString(),r.getBigDecimal("tong_da_nhan_nam_hoc")==null?null:r.getBigDecimal("tong_da_nhan_nam_hoc").toPlainString(),r.getBigDecimal("nguong_da_dung").toPlainString(),r.getBoolean("cho_hoi_dong"),tree(r.getString("can_cu_tong_da_nhan_json")).path("status").asText(),r.getString("ly_do"),r.getString("nguoi_nhap_id"),time(r,"nhap_luc"),tree(r.getString("can_cu_json")),tree(r.getString("pham_vi_tong_da_nhan_json")),tree(r.getString("can_cu_tong_da_nhan_json"))),id);}
 public boolean pending(long id){tx();return jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.hbtt_yeu_cau_bo_sung WHERE ho_so_tt_id=? AND trang_thai='CHO_BO_SUNG'",Long.class,id)>0;}
 public void complete(long id,int number,String note,long actor,OffsetDateTime now){tx();em.flush();jdbc.update("UPDATE dbo.hbtt_ho_so SET so_duyet_lan_nop=?,so_duyet_noi_dung=?,nguoi_so_duyet_id=?,so_duyet_luc=?,phien_bo_sung=phien_bo_sung+1 WHERE id=?",number,note,actor,now,id);em.clear();}
 public void touch(long id){tx();em.flush();jdbc.update("UPDATE dbo.hbtt_ho_so SET phien_bo_sung=phien_bo_sung+1 WHERE id=?",id);em.clear();}
 public long schedule(long id,ReviewRules.Schedule c,long actor,OffsetDateTime now){tx();em.flush();return jdbc.queryForObject("DECLARE @ids TABLE(id bigint); INSERT dbo.hbtt_doi_chieu_ban_goc(ho_so_tt_id,lan_nop_can_cu,hen_luc,dia_diem,nguoi_hen_id,tao_luc) OUTPUT inserted.id INTO @ids VALUES(?,?,?,?,?,?); SELECT id FROM @ids",Long.class,id,c.submissionNumber(),c.scheduledAt(),c.location(),actor,now);}
 public void compare(long appointment,ReviewRules.Compare c,long actor,OffsetDateTime now){tx();em.flush();if(jdbc.update("UPDATE dbo.hbtt_doi_chieu_ban_goc SET ket_qua=?,noi_dung_doi_chieu=?,nguoi_doi_chieu_id=?,xac_nhan_luc=? WHERE id=? AND ket_qua IS NULL",c.matchesOriginal()?"KHOP":"KHONG_KHOP",c.note(),actor,now,appointment)!=1)throw new HocBongFailure(409,"REVIEW_ALREADY_RECORDED");}
 public void propose(long id,int version,ReviewRules.Propose c,String amount,String threshold,String total,boolean waiting,String scope,String ledger,String basis,long actor,OffsetDateTime now){tx();em.flush();jdbc.update("INSERT dbo.hbtt_ket_qua_du_kien(ho_so_tt_id,phien_ban,doi_chieu_id,ket_qua,gia_tri_de_xuat,tong_da_nhan_nam_hoc,nguong_da_dung,cho_hoi_dong,pham_vi_tong_da_nhan_json,can_cu_tong_da_nhan_json,can_cu_json,ly_do,nguoi_nhap_id,nhap_luc) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?)",id,version,c.comparisonId(),c.outcome(),new java.math.BigDecimal(amount),new java.math.BigDecimal(total),new java.math.BigDecimal(threshold),waiting,scope,ledger,basis,c.note(),actor,now);}

 /** Only identifiers and the initial submission date cross the Foundation read boundary. */
 public List<pbl6.ctsv.foundation.api.StudentAcademicSource.AtDate> academicCandidates(String search,Long notice,String stage){
  tx();ReviewRules.stage(stage);var args=new ArrayList<Object>();
  String where=reviewScope(search,notice,args);
  if(stage!=null){where+=" AND "+STAGE_SQL+"=?";args.add(stage);}
  return jdbc.query("SELECT a.id,a.sinh_vien_id,a.nop_luc "+(stage==null?"FROM dbo.hbtt_ho_so a":PROGRESS_FROM)+where,(r,n)->SponsoredAcademicReader.request(r.getLong(1),r.getLong(2),r.getObject(3,OffsetDateTime.class)),args.toArray());
 }
 public List<SponsoredApplication> academicPage(List<Long> ids){
  tx();if(ids.isEmpty())return List.of();if(ids.size()>50)throw new IllegalArgumentException("Page too large");
  var rows=em.createQuery("SELECT a FROM SponsoredApplication a WHERE a.id IN :ids",SponsoredApplication.class).setParameter("ids",ids).getResultList();
  var indexed=new HashMap<Long,SponsoredApplication>();rows.forEach(a->indexed.put(a.getId(),a));
  return ids.stream().map(id->{var row=indexed.get(id);if(row==null)throw new HocBongFailure(409,"APPLICATION_INTEGRITY_FAILED");return row;}).toList();
 }
 // The active tab narrows the page, never the counters for its sibling tabs.
 private static String reviewScope(String search,Long notice,List<Object> args){
  String where=" WHERE 1=1";
  if(notice!=null){where+=" AND a.thong_bao_tt_id=?";args.add(notice);}
  if(search!=null&&!search.isBlank()){where+=" AND(CHARINDEX(?,a.ma_sv)>0 OR CHARINDEX(?,a.ten_hb)>0)";args.add(search);args.add(search);}
  return where;
 }
 public Map<String,Long> stageCounts(String search,Long notice){
  tx();em.flush();var args=new ArrayList<Object>();
  String where=reviewScope(search,notice,args);
  var counts=emptyCounts();
  jdbc.query("SELECT stage,COUNT_BIG(*) AS total FROM(SELECT "+STAGE_SQL+" AS stage "+PROGRESS_FROM+where+") classified GROUP BY stage",(org.springframework.jdbc.core.RowCallbackHandler)r->{long total=r.getLong(2);counts.put(r.getString(1),total);counts.compute("ALL",(key,old)->Math.addExact(old,total));},args.toArray());
  return counts;
 }
 public Overview overview(Long notice,String year){
  tx();em.flush();var args=new ArrayList<Object>();String where=" WHERE 1=1";
  if(notice!=null){where+=" AND a.thong_bao_tt_id=?";args.add(notice);}
  if(year!=null){where+=" AND EXISTS(SELECT 1 FROM dbo.hbtt_thong_bao n WHERE n.id=a.thong_bao_tt_id AND n.nam_hoc=?)";args.add(year);}
  var total=emptyCounts();var byNotice=new LinkedHashMap<String,Map<String,Long>>();
  var labels=new HashMap<String,String[]>();
  jdbc.query("SELECT notice_id,stage,amount,n.ten_hb,n.nam_hoc FROM (SELECT notice_id,stage,COUNT_BIG(*) amount FROM(SELECT a.thong_bao_tt_id AS notice_id,"+STAGE_SQL+" AS stage "+PROGRESS_FROM+where+") classified GROUP BY notice_id,stage) totals JOIN dbo.hbtt_thong_bao n ON n.id=notice_id ORDER BY notice_id DESC,stage",(org.springframework.jdbc.core.RowCallbackHandler)row->{
   String id=row.getString(1),stage=row.getString(2);long n=row.getLong(3);
   labels.putIfAbsent(id,new String[]{row.getString(4),row.getString(5)});
   var counts=byNotice.computeIfAbsent(id,key->emptyCounts());counts.put(stage,n);counts.compute("ALL",(key,old)->Math.addExact(old,n));
   total.compute(stage,(key,old)->Math.addExact(old,n));total.compute("ALL",(key,old)->Math.addExact(old,n));
  },args.toArray());
  return new Overview(notice==null?null:notice.toString(),year,Collections.unmodifiableMap(total),byNotice.entrySet().stream().map(e->new NoticeCounts(e.getKey(),labels.get(e.getKey())[0],labels.get(e.getKey())[1],Collections.unmodifiableMap(e.getValue()))).toList());
 }
 private static LinkedHashMap<String,Long> emptyCounts(){var counts=new LinkedHashMap<String,Long>();counts.put("ALL",0L);ReviewRules.STAGES.stream().sorted().forEach(stage->counts.put(stage,0L));return counts;}
 private static final String STAGE_SQL="""
 CASE WHEN a.trang_thai='DA_RUT' THEN 'DA_RUT'
 WHEN EXISTS(SELECT 1 FROM dbo.hbtt_yeu_cau_bo_sung y WHERE y.ho_so_tt_id=a.id AND y.trang_thai='CHO_BO_SUNG') THEN 'CAN_BO_SUNG'
 WHEN s.lan_nop>1 AND(a.so_duyet_lan_nop IS NULL OR a.so_duyet_lan_nop<>s.lan_nop) THEN 'CAN_SO_DUYET_LAI'
 WHEN a.so_duyet_lan_nop IS NULL THEN 'CHUA_SO_DUYET' WHEN a.so_duyet_lan_nop<>s.lan_nop THEN 'CAN_SO_DUYET_LAI'
 WHEN r.doi_chieu_id=d.id AND d.lan_nop_can_cu=s.lan_nop AND TRY_CONVERT(int,JSON_VALUE(r.can_cu_json,'$.submissionNumber'))=s.lan_nop THEN 'CO_KET_QUA_DU_KIEN'
 WHEN d.lan_nop_can_cu=s.lan_nop AND d.ket_qua IS NOT NULL THEN 'DA_DOI_CHIEU'
 WHEN d.lan_nop_can_cu=s.lan_nop THEN 'DA_HEN' ELSE 'DU_HO_SO' END
 """;
 private static final String PROGRESS_FROM="""
 FROM dbo.hbtt_ho_so a
 OUTER APPLY(SELECT MAX(x.lan_nop) AS lan_nop FROM dbo.hbtt_lan_nop_ho_so x WHERE x.ho_so_tt_id=a.id)s
 OUTER APPLY(SELECT TOP(1) * FROM dbo.hbtt_doi_chieu_ban_goc x WHERE x.ho_so_tt_id=a.id ORDER BY x.id DESC)d
 OUTER APPLY(SELECT TOP(1) * FROM dbo.hbtt_ket_qua_du_kien x WHERE x.ho_so_tt_id=a.id ORDER BY x.phien_ban DESC)r
 """;
 /** Same predicate drives count and page; progress is evaluated before pagination. */
 public List<SponsoredApplication> select(String search,Long notice,String stage,int page,int size){
  tx();em.flush();ReviewRules.stage(stage);boolean hasSearch=search!=null&&!search.isBlank();
  String where=" WHERE "+STAGE_SQL+"=:stage"+(notice==null?"":" AND a.thong_bao_tt_id=:notice")+(hasSearch?" AND(CHARINDEX(:search,a.ma_sv)>0 OR CHARINDEX(:search,a.ten_hb)>0)":"");
  var rows=em.createNativeQuery("SELECT a.* "+PROGRESS_FROM+where+" ORDER BY a.id DESC",SponsoredApplication.class);
  rows.setParameter("stage",stage);
  if(notice!=null)rows.setParameter("notice",notice);
  if(hasSearch)rows.setParameter("search",search);
  var result=new ArrayList<SponsoredApplication>();for(Object row:rows.setFirstResult(Math.multiplyExact(page,size)).setMaxResults(size).getResultList())result.add(SponsoredApplication.class.cast(row));
  return result;
 }
 public Map<String,Progress> progress(List<String> ids){
  tx();if(ids.isEmpty())return Map.of();String marks=String.join(",",Collections.nCopies(ids.size(),"?"));
  var rows=jdbc.query("SELECT a.id,s.lan_nop,"+STAGE_SQL+" AS tien_do "+PROGRESS_FROM+" WHERE a.id IN("+marks+")",(r,n)->new Progress(r.getString(1),r.getInt(2),r.getString(3)),ids.stream().map(Long::valueOf).toArray());
  var out=new LinkedHashMap<String,Progress>();rows.forEach(r->out.put(r.applicationId(),r));return out;
 }
}
