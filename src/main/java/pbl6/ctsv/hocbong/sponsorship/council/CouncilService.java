package pbl6.ctsv.hocbong.sponsorship.council;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import pbl6.ctsv.foundation.api.FoundationRoleAccess;
import pbl6.ctsv.hocbong.access.HocBongAccess.Actor;
import pbl6.ctsv.hocbong.api.ThongBaoTaiTroAccess;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter;
import pbl6.ctsv.hocbong.validation.HocBongEtagGuard;
import static pbl6.ctsv.hocbong.sponsorship.council.CouncilDtos.*;

public class CouncilService {
 final CouncilRepository repo;final ThongBaoTaiTroAccess notices;final FoundationRoleAccess roles;final NhatKyHocBongWriter audit;final ObjectMapper json;
 public CouncilService(CouncilRepository r,ThongBaoTaiTroAccess n,FoundationRoleAccess roles,NhatKyHocBongWriter audit,ObjectMapper json){repo=r;notices=n;this.roles=roles;this.audit=audit;this.json=json;}
 long role(Actor a){return roles.findActiveGlobalRole(a.userId(),"HOC_BONG","cv_ctsv").orElseThrow(()->new HocBongFailure(403,"FORBIDDEN")).roleId();}
 public View get(long notice,Actor a){role(a);repo.readFence(notice);var n=repo.notice(notice);var h=repo.history(notice);var current=h.isEmpty()?null:h.getFirst();var rows=current==null?repo.source(notice):repo.rows(Long.parseLong(current.id()));boolean locked=n.get("thoi_diem_khoa_rut")!=null,confirmed=current!=null&&current.confirmedAt()!=null,owner=current==null||repo.creator(Long.parseLong(current.id()))==a.userId();return new View(""+notice,(String)n.get("ten_hb"),(String)n.get("nam_hoc"),"\"hbtt-council-"+hash(repo.version(notice))+"\"",locked,current==null&&!rows.isEmpty()&&rows.stream().allMatch(Row::ready),current!=null&&!confirmed&&owner,current!=null&&!confirmed&&owner,confirmed&&repo.minutesCompleted(Long.parseLong(current.id())),current,h,rows);}
 public Summary summary(long notice,Actor actor){
  role(actor);repo.readFence(notice);
  var n=repo.notice(notice);var history=repo.history(notice,true);
  var current=history.isEmpty()?null:history.getFirst();
  return new Summary(""+notice,(String)n.get("ten_hb"),(String)n.get("nam_hoc"),current,
   current!=null&&current.confirmedAt()!=null&&repo.minutesCompleted(Long.parseLong(current.id())));
 }
 public Page page(long notice,Filter filter,Actor actor){
  role(actor);repo.readFence(notice);
  var n=repo.notice(notice);var history=repo.history(notice);
  var current=history.isEmpty()?null:history.getFirst();
  var slice=repo.page(notice,current,filter);
  boolean confirmed=current!=null&&current.confirmedAt()!=null;
  boolean editable=current!=null&&!confirmed&&repo.creator(Long.parseLong(current.id()))==actor.userId();
  var view=new View(""+notice,(String)n.get("ten_hb"),(String)n.get("nam_hoc"),"\"hbtt-council-"+hash(repo.version(notice))+"\"",
   n.get("thoi_diem_khoa_rut")!=null,current==null&&slice.total()>0&&slice.ready()==slice.total(),editable,editable,
   confirmed&&repo.minutesCompleted(Long.parseLong(current.id())),current,history,slice.rows());
  return new Page(view,filter.page(),filter.size(),slice.total(),slice.matched(),slice.granted(),slice.amount());
 }
 public Receipt lookup(UUID key,Actor a){role(a);var r=repo.receipt(a.userId(),key);if(r==null)throw new HocBongFailure(404,"NOT_FOUND");repo.readFence(Long.parseLong(r.noticeId()));repo.notice(Long.parseLong(r.noticeId()));return r;}
 public Written command(long notice,String operation,List<CouncilRules.Decision> decisions,UUID key,String etag,Actor a){long role=role(a);repo.fence("ctsv:hb:tt:council-command:"+a.userId()+":"+key);String digest=hash(List.of(notice,operation,etag==null?"":etag,decisions));var old=repo.receipt(a.userId(),key);if(old!=null){if(!old.hash().equals(digest))throw new HocBongFailure(409,"KEY_REUSED");return new Written(get(notice,a),true);}
  repo.fence("ctsv:hb:tt:notice:"+notice);var view=get(notice,a);HocBongEtagGuard.match(view.etag(),etag);long id;
  if(operation.equals("freeze")){if(!view.canFreeze())throw new HocBongFailure(409,"COUNCIL_REVIEW_REQUIRED");notices.khoaRut(notice,a);id=repo.insert(notice,null,view.rows(),a.userId(),key,digest);}
  else{if(!view.canSave())throw new HocBongFailure(409,"COUNCIL_LOCKED");if(operation.equals("save")){var rows=decide(view.rows(),decisions);id=rows.equals(view.rows())?Long.parseLong(view.current().id()):repo.insert(notice,view.current(),rows,a.userId(),key,digest);}else if(operation.equals("confirm")){decide(view.rows(),view.rows().stream().map(r->new CouncilRules.Decision(r.applicationId(),r.decision(),r.reason())).toList());id=Long.parseLong(view.current().id());repo.confirm(id,a.userId());}else throw HocBongFailure.invalid("operation");}
  var receipt=new Receipt(operation,""+notice,""+id,digest);audit.ghi(new NhatKyHocBongWriter.SuKien(a.userId(),role,"hbtt_council_command",id,"HOC_BONG","tt-council."+operation,null,receipt,java.time.OffsetDateTime.now(java.time.ZoneOffset.UTC),key));return new Written(get(notice,a),false);
 }
 static List<Row> decide(List<Row> source,List<CouncilRules.Decision> decisions){if(source.size()!=decisions.size())throw HocBongFailure.invalid("rows");var map=new HashMap<String,CouncilRules.Decision>();for(var d:decisions)if(map.put(d.applicationId(),d)!=null)throw HocBongFailure.invalid("rows");return source.stream().map(r->{var d=map.remove(r.applicationId());if(d==null||!r.ready())throw HocBongFailure.invalid("rows");CouncilRules.reason(d,r.provisional(),r.waitingCouncil());return new Row(r.applicationId(),r.studentId(),r.studentCode(),r.fullName(),r.className(),r.facultyName(),r.submissionId(),r.candidateId(),r.provisional(),r.waitingCouncil(),r.frozenAmount(),true,d.decision(),CouncilRules.amount(d.decision(),r.frozenAmount()),d.reason());}).toList();}
 String hash(Object value){try{return Base64.getUrlEncoder().withoutPadding().encodeToString(java.security.MessageDigest.getInstance("SHA-256").digest(json.writeValueAsBytes(value)));}catch(Exception e){throw new IllegalStateException(e);}}
 /** Read-only export of the frozen provisional basis, including non-recipients and cases awaiting Council. */
 record Export(String title,String etag,boolean withdrawalLocked,boolean canExport,Revision current,Iterable<Row> rows){}
 Export export(long notice,Actor actor){
  var summary=summary(notice,actor);var n=repo.notice(notice);
  var revision=summary.current();
  String tag="\"hbtt-council-"+hash(repo.version(notice))+"\"";
  return new Export((String)n.get("ten_hb"),tag,n.get("thoi_diem_khoa_rut")!=null,summary.canExport(),revision,
   ()->new java.util.Iterator<Row>(){
    int count;long after;
    java.util.Iterator<Row> batch=List.<Row>of().iterator();
    public boolean hasNext(){
     if(!batch.hasNext()&&count<revision.count()){
      if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException();
      var next=repo.exportRows(notice,Long.parseLong(revision.id()),after);
      if(next.isEmpty()||count+next.size()>revision.count())throw new HocBongFailure(409,"COUNCIL_SOURCE_INVALID");
      batch=next.iterator();
     }
     return batch.hasNext();
    }
    public Row next(){
     if(!hasNext())throw new java.util.NoSuchElementException();
     var row=batch.next();long id=Long.parseLong(row.applicationId());
     if(id<=after)throw new HocBongFailure(409,"COUNCIL_SOURCE_INVALID");
     after=id;count++;return row;
    }
   });
 }
 public byte[] excelBeforeMeeting(long notice,String etag,Actor actor){
  var v=export(notice,actor);HocBongEtagGuard.match(v.etag(),etag);
  if(v.current()==null||!v.withdrawalLocked())throw new HocBongFailure(409,"COUNCIL_REVIEW_REQUIRED");
  try(var book=new org.apache.poi.xssf.streaming.SXSSFWorkbook(100);var bytes=new java.io.ByteArrayOutputStream()){
   book.setCompressTempFiles(true);var sheet=book.createSheet("Danh sach trinh Hoi dong");
   String[] heads={"STT","MSSV","Họ tên","Lớp","Khoa","Học bổng","Kết quả dự kiến","Giá trị HB theo thông báo (VND)"};
   var header=sheet.createRow(0);for(int j=0;j<heads.length;j++)header.createCell(j).setCellValue(heads[j]);
   int i=1;for(var row:v.rows()){
    String proposed=row.waitingCouncil()||"CHO_HOI_DONG".equals(row.provisional())?"Chờ Hội đồng":"TRUNG_TUYEN".equals(row.provisional())?"Trúng tuyển":"Không trúng tuyển";
    var line=sheet.createRow(i);line.createCell(0).setCellValue(i++);
    String[] values={row.studentCode(),row.fullName(),row.className(),row.facultyName(),v.title(),proposed,row.frozenAmount()};
    for(int j=0;j<values.length;j++)line.createCell(j+1).setCellValue(values[j]==null?"":values[j]);
   }
   sheet.createFreezePane(0,1);for(int j=0;j<heads.length;j++)sheet.setColumnWidth(j,j==0?2200:j==1||j==3?5000:9500);
   book.write(bytes);return bytes.toByteArray();
  }catch(java.io.IOException e){throw new IllegalStateException(e);}
 }
 public byte[] excel(long notice,Actor actor){
  var v=export(notice,actor);
  if(v.current()==null||v.current().confirmedAt()==null||!v.canExport())throw new HocBongFailure(409,"COUNCIL_CONFIRMATION_REQUIRED");
  try(var book=new org.apache.poi.xssf.streaming.SXSSFWorkbook(100);var bytes=new java.io.ByteArrayOutputStream()){
   book.setCompressTempFiles(true);
   var sheet=book.createSheet("Danh sach nhan HB");
   String[] heads={"STT","MSSV","Họ tên","Lớp","Khoa","Học bổng","Số tiền (VND)"};
   var header=sheet.createRow(0);
   for(int j=0;j<heads.length;j++)header.createCell(j).setCellValue(heads[j]);
   int i=1;
   for(var row:v.rows())if("CAP".equals(row.decision())){
    var line=sheet.createRow(i);line.createCell(0).setCellValue(i++);
    String[] values={row.studentCode(),row.fullName(),row.className(),row.facultyName(),v.title(),row.amount()};
    for(int j=0;j<values.length;j++)line.createCell(j+1).setCellValue(values[j]==null?"":values[j]);
   }
   sheet.createFreezePane(0,1);
   for(int j=0;j<heads.length;j++)sheet.setColumnWidth(j,j==2||j==4||j==5?9000:5000);
   book.write(bytes);return bytes.toByteArray();
  }catch(java.io.IOException e){throw new IllegalStateException(e);}
 }
}
