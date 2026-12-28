package pbl6.ctsv.hocbong.sponsorship.publication;

import com.fasterxml.jackson.databind.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.kysobienban.KyBienBanDtos.File;
import pbl6.ctsv.hocbong.sponsorship.council.CouncilRepository;
import static pbl6.ctsv.hocbong.sponsorship.publication.PublicationDtos.*;

/** All mutations require the caller transaction and the common notice/ledger fences. */
public class PublicationRepository {
 final JdbcTemplate jdbc;final CouncilRepository councils;final ObjectMapper json;
 public PublicationRepository(JdbcTemplate jdbc,CouncilRepository councils,ObjectMapper json){this.jdbc=jdbc;this.councils=councils;this.json=json;}
 public record Award(long application,long student,String code,String decision,BigDecimal amount,String title,String year,String frozenAmount,String status){}
 public record Source(long notice,Long revision,long creator,String title,String year,boolean confirmed,boolean minutes,boolean signed,Long request,File file,String version,List<Award> awards){}
 // hb_cong_bo has one actor/key namespace for KKHT and TT; serialize cross-source attempts too.
 public void commandFence(long actor,UUID key){councils.fence("hocbong:minutes-command:"+actor+":"+key);}
 public void noticeFence(long notice){councils.fence("ctsv:hb:tt:notice:"+notice);}
 public void readFence(long notice){councils.readFence(notice);}
 public void ledgerFences(List<Award> awards){awards.stream().filter(a->a.decision().equals("CAP")).map(a->"ctsv:hb:tt:ledger:"+a.code()+":"+a.year()).distinct().sorted().forEach(councils::fence);}
 private JsonNode tree(String value){try{return json.readTree(value);}catch(Exception e){throw new HocBongFailure(409,"COUNCIL_SOURCE_INVALID");}}
 public Source source(long notice){
  var n=councils.notice(notice);var history=councils.history(notice);
  if(history.isEmpty())return new Source(notice,null,0,(String)n.get("ten_hb"),(String)n.get("nam_hoc"),false,false,false,null,null,Base64.getEncoder().encodeToString((byte[])n.get("rowversion")),List.of());
  var revision=history.getFirst();long id=Long.parseLong(revision.id());
  var rows=jdbc.query("""
   SELECT k.ho_so_tt_id,k.sinh_vien_id,a.ma_sv,a.trang_thai,k.quyet_dinh,k.muc_hb_cuoi,s.can_cu_json
   FROM dbo.hb_ket_qua_cuoi k JOIN dbo.hbtt_ho_so a ON a.id=k.ho_so_tt_id
   JOIN dbo.hbtt_ket_qua_du_kien d ON d.id=k.du_kien_tt_id
   JOIN dbo.hbtt_lan_nop_ho_so s ON s.id=TRY_CONVERT(bigint,JSON_VALUE(d.can_cu_json,'$.submissionId')) AND s.ho_so_tt_id=a.id
   WHERE k.phien_id=? ORDER BY k.ho_so_tt_id
   """,(r,i)->{var b=tree(r.getString(7));return new Award(r.getLong(1),r.getLong(2),r.getString(3),r.getString(5),r.getBigDecimal(6),b.path("title").asText(),b.path("academicYear").asText(),b.path("awardAmount").asText(),r.getString(4));},id);
  if(rows.size()!=revision.count()||rows.isEmpty())throw new HocBongFailure(409,"COUNCIL_SOURCE_INVALID");
  var first=rows.getFirst();for(var a:rows){
   if(!a.year().equals(first.year())||!a.year().matches("[0-9]{4}-[0-9]{4}")||a.title().isBlank()||!a.status().equals("DA_NOP")||!a.frozenAmount().matches("[0-9]{1,19}")||!Set.of("CAP","KHONG_CAP").contains(a.decision())||a.amount().compareTo(a.decision().equals("CAP")?new BigDecimal(a.frozenAmount()):BigDecimal.ZERO)!=0)throw new HocBongFailure(409,"COUNCIL_SOURCE_INVALID");
  }
  var signed=jdbc.queryForList("""
   SELECT q.id request_id,f.id file_id,f.ten_tep,f.sha256 FROM dbo.hb_tai_lieu_nghiep_vu h
   JOIN dbo.phien_ban_van_ban v ON v.van_ban_id=h.van_ban_id AND v.thoi_diem_chot IS NOT NULL
   JOIN dbo.yeu_cau_ky q ON q.phien_ban_van_ban_id=v.id AND q.phien_ban_adapter=N'ctsv-hbtt-awards-v1' AND q.trang_thai=N'completed'
   JOIN dbo.buoc_ky b ON b.yeu_cau_ky_id=q.id AND b.thu_tu_ky=2 AND b.trang_thai=N'completed'
   JOIN dbo.lan_goi_dich_vu_ky a ON a.buoc_ky_id=b.id AND a.giai_doan_xu_ly=N'completed'
   JOIN dbo.bien_nhan_ky receipt ON receipt.lan_goi_id=a.id AND receipt.duoc_chon=1 AND receipt.trang_thai_chu_ky_phia_ca=N'valid'
   JOIN dbo.tep_ket_qua_ky artifact ON artifact.bien_nhan_ky_id=receipt.id AND artifact.tep_dinh_kem_id=a.tep_dau_ra_id AND artifact.trang_thai_toan_ven=N'verified'
   JOIN dbo.tep_dinh_kem f ON f.id=artifact.tep_dinh_kem_id AND f.sha256=receipt.sha256_pdf_da_ky AND f.trang_thai_luu_tru=N'available' AND f.pham_vi_hien_thi=N'module:hoc_bong'
   WHERE h.phien_ket_qua_id=? AND h.thong_bao_tt_id=? AND h.loai_tai_lieu=N'DANH_SACH_KET_QUA' AND h.trang_thai=N'locked'
   AND(SELECT COUNT(*) FROM dbo.buoc_ky x WHERE x.yeu_cau_ky_id=q.id AND x.trang_thai=N'completed')=2
   """,id,notice);
  if(signed.size()>1)throw new HocBongFailure(409,"COUNCIL_SOURCE_INVALID");
  var output=signed.isEmpty()?null:signed.getFirst();var file=output==null?null:new File(output.get("file_id").toString(),(String)output.get("ten_tep"),(String)output.get("sha256"));
  return new Source(notice,id,councils.creator(id),first.title(),first.year(),revision.confirmedAt()!=null&&n.get("thoi_diem_khoa_rut")!=null,councils.minutesCompleted(id),file!=null,output==null?null:((Number)output.get("request_id")).longValue(),file,councils.version(notice),rows);
 }
 private static final String SELECT="""
  SELECT p.id,p.thong_bao_tt_id,p.phien_tt_id,p.tieu_de_tt,p.nam_hoc_tt,p.cong_bo_luc,f.id file_id,f.ten_tep,f.sha256,
  (SELECT COUNT(*) FROM dbo.hb_ket_qua_cuoi k WHERE k.phien_id=p.phien_tt_id AND k.quyet_dinh=N'CAP') recipients,
  COALESCE((SELECT SUM(CONVERT(decimal(38,0),l.so_tien_da_nhan)) FROM dbo.hbtt_hoc_bong_da_nhan l
   JOIN dbo.hb_ket_qua_cuoi k ON k.ho_so_tt_id=TRY_CONVERT(bigint,l.khoa_nguon) AND k.phien_id=p.phien_tt_id AND k.quyet_dinh=N'CAP'
   WHERE l.nguon='HBTT_MODULE' AND l.ban_ghi_dieu_chinh_cho_id IS NULL AND l.thong_bao_tt_id=p.thong_bao_tt_id),0) total
  FROM dbo.hb_cong_bo p WITH(HOLDLOCK) JOIN dbo.tep_dinh_kem f ON f.id=p.tep_danh_sach_id
  """;
 private static Publication publication(java.sql.ResultSet r)throws java.sql.SQLException{return new Publication(r.getString("id"),r.getString("thong_bao_tt_id"),r.getString("phien_tt_id"),r.getString("tieu_de_tt"),r.getString("nam_hoc_tt"),r.getObject("cong_bo_luc",OffsetDateTime.class).toInstant().toString(),r.getInt("recipients"),r.getBigDecimal("total").toPlainString(),new File(r.getString("file_id"),r.getString("ten_tep"),r.getString("sha256")));}
 private List<Publication> select(String where,Object...args){return jdbc.query(SELECT+where,(r,n)->publication(r),args);}
 public Publication byNotice(long notice){var rows=select(" WHERE p.thong_bao_tt_id=?",notice);return rows.isEmpty()?null:rows.getFirst();}
 public Publication get(long id){return select(" WHERE p.id=? AND p.thong_bao_tt_id IS NOT NULL",id).stream().findFirst().orElseThrow(()->new HocBongFailure(404,"NOT_FOUND"));}
 public record Receipt(long notice,String hash){}
 public Receipt receipt(long actor,UUID key){return jdbc.query("SELECT thong_bao_tt_id,bam_lenh_tt FROM dbo.hb_cong_bo WHERE nguoi_cong_bo_id=? AND ma_lenh=?",(r,n)->new Receipt(r.getObject(1)==null?0:r.getLong(1),r.getString(2)),actor,key).stream().findFirst().orElse(null);}
 public Publication insert(Source s,long actor,UUID key,String hash,OffsetDateTime now){
  jdbc.update("INSERT dbo.hb_cong_bo(thong_bao_tt_id,phien_tt_id,tieu_de_tt,nam_hoc_tt,bam_lenh_tt,yeu_cau_ky_danh_sach_id,tep_danh_sach_id,nguoi_cong_bo_id,ma_lenh,cong_bo_luc) VALUES(?,?,?,?,?,?,?,?,?,?)",s.notice(),s.revision(),s.title(),s.year(),hash,s.request(),Long.valueOf(s.file().id()),actor,key,now);
  String ledgerSql="""
   INSERT dbo.hbtt_hoc_bong_da_nhan(ma_sv,nam_hoc,thong_bao_tt_id,ten_hb,so_tien_da_nhan,ngay_nhan,nguon,khoa_nguon,can_cu_tep_id,nguoi_xac_nhan_id,xac_nhan_luc,ghi_nhan_luc)
   VALUES(?,?,?,?,?,?,'HBTT_MODULE',?,?,?,?,?)
   """;
  var day=now.atZoneSameInstant(ZoneId.of("Asia/Ho_Chi_Minh")).toLocalDate();
  var fileId=Long.valueOf(s.file().id());
  var batch=new ArrayList<Object[]>(200);
  for(var award:s.awards()){
   if(!award.decision().equals("CAP"))continue;
   batch.add(new Object[]{award.code(),award.year(),s.notice(),s.title(),award.amount(),day,
     Long.toString(award.application()),fileId,actor,now,now});
   if(batch.size()==200){
    jdbc.batchUpdate(ledgerSql,batch);
    batch.clear();
   }
  }
  if(!batch.isEmpty())jdbc.batchUpdate(ledgerSql,batch);
  return byNotice(s.notice());
 }
 public Report report(String year,Long notice,int page,int size){return report(year,notice,null,page,size);}
 public Report report(String year,Long notice,String query,int page,int size){
  var args=new ArrayList<Object>();String where=" WHERE p.thong_bao_tt_id IS NOT NULL";
  if(year!=null){where+=" AND p.nam_hoc_tt=?";args.add(year);}if(notice!=null){where+=" AND p.thong_bao_tt_id=?";args.add(notice);}
  if(query!=null){where+=" AND CHARINDEX(?,p.tieu_de_tt COLLATE Vietnamese_100_CI_AI_SC)>0";args.add(query);}
  var all=jdbc.queryForMap("SELECT COUNT_BIG(*) publications,COALESCE(SUM(CONVERT(bigint,x.recipients)),0) recipients,COALESCE(SUM(x.total),0) total FROM ("+SELECT+where+") x",args.toArray());
  // The outer SELECT uses the projected publication columns, so no mutable notice joins enter reports.
  long count=((Number)all.get("publications")).longValue();var paged=new ArrayList<>(args);paged.add(Math.multiplyExact(page,size));paged.add(size);
  return new Report(select(where+" ORDER BY p.id DESC OFFSET ? ROWS FETCH NEXT ? ROWS ONLY",paged.toArray()),page,size,count,new Summary(count,((Number)all.get("recipients")).longValue(),((BigDecimal)all.get("total")).toPlainString()));
 }
 public OwnPage own(long student,int page,int size){
  String from="""
   FROM dbo.hb_cong_bo p JOIN dbo.hb_ket_qua_cuoi k ON k.phien_id=p.phien_tt_id
   JOIN dbo.hbtt_ho_so a ON a.id=k.ho_so_tt_id AND a.sinh_vien_id=k.sinh_vien_id AND a.thong_bao_tt_id=p.thong_bao_tt_id
   WHERE p.thong_bao_tt_id IS NOT NULL AND k.sinh_vien_id=?
   """;
  long count=jdbc.queryForObject("SELECT COUNT_BIG(*) "+from,Long.class,student);
  String sql="""
   DECLARE @asOf datetimeoffset(7)=SYSDATETIMEOFFSET();
   WITH mine AS (
    SELECT p.id,p.nam_hoc_tt,k.ho_so_tt_id,k.quyet_dinh,k.muc_hb_cuoi,a.ma_sv
    %s
    ORDER BY p.id DESC OFFSET ? ROWS FETCH NEXT ? ROWS ONLY
   ), years AS (
    SELECT DISTINCT ma_sv COLLATE Latin1_General_100_BIN2 code,nam_hoc_tt FROM mine
   ), annual AS (
    SELECT y.code,y.nam_hoc_tt,SUM(CONVERT(decimal(38,0),l.so_tien_da_nhan)) received
    FROM years y JOIN dbo.hbtt_hoc_bong_da_nhan l ON l.ma_sv=y.code AND l.nam_hoc=y.nam_hoc_tt
    WHERE l.trang_thai_xac_nhan='DA_XAC_NHAN' AND l.ghi_nhan_luc<=@asOf AND l.xac_nhan_luc<=@asOf
    GROUP BY y.code,y.nam_hoc_tt
   ), published AS (%s)
   SELECT pub.*,m.ho_so_tt_id,m.quyet_dinh,m.muc_hb_cuoi,COALESCE(t.received,0) annual_total
   FROM mine m JOIN published pub ON pub.id=m.id
   LEFT JOIN annual t ON t.code=m.ma_sv COLLATE Latin1_General_100_BIN2 AND t.nam_hoc_tt=m.nam_hoc_tt
   ORDER BY m.id DESC
   """.formatted(from,SELECT);
  var items=jdbc.query(sql,(r,n)->new OwnResult(r.getString("ho_so_tt_id"),r.getString("quyet_dinh"),
   r.getBigDecimal("muc_hb_cuoi").toPlainString(),r.getBigDecimal("annual_total").toPlainString(),publication(r)),
   student,Math.multiplyExact(page,size),size);
  return new OwnPage(items,page,size,count);
 }
 public Publication ownPublication(long id,long student){if(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.hb_cong_bo p JOIN dbo.hb_ket_qua_cuoi k ON k.phien_id=p.phien_tt_id JOIN dbo.hbtt_ho_so a ON a.id=k.ho_so_tt_id AND a.sinh_vien_id=k.sinh_vien_id AND a.thong_bao_tt_id=p.thong_bao_tt_id WHERE p.id=? AND k.sinh_vien_id=?",Integer.class,id,student)!=1)throw new HocBongFailure(404,"NOT_FOUND");return get(id);}
}
