package pbl6.ctsv.hocbong.sponsorship.review;
import com.fasterxml.jackson.databind.*;import java.time.*;import java.util.*;import java.security.MessageDigest;
import pbl6.ctsv.hocbong.access.HocBongAccess.Actor;import pbl6.ctsv.hocbong.api.ThongBaoTaiTroAccess;import pbl6.ctsv.foundation.api.FoundationRoleAccess;
import pbl6.ctsv.hocbong.exception.HocBongFailure;import pbl6.ctsv.hocbong.validation.HocBongEtagGuard;import pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter;
import pbl6.ctsv.hocbong.sponsorship.application.*;import pbl6.ctsv.hocbong.sponsorship.application.entity.*;import static pbl6.ctsv.hocbong.sponsorship.review.ReviewDtos.*;
public class ReviewService {
 private final SponsoredAcademicReader academicReader;
 private final pbl6.ctsv.hocbong.sponsorship.award.AwardLedgerRepository ledger;
 private final ReviewRepository repo;private final ApplicationRepository apps;private final SupplementRepository roots;private final ApplicationService views;private final SupplementService supplements;private final ThongBaoTaiTroAccess notices;private final FoundationRoleAccess roles;private final NhatKyHocBongWriter audit;private final ObjectMapper json;private final Clock clock;
 public ReviewService(ReviewRepository r,ApplicationRepository a,SupplementRepository root,ApplicationService v,SupplementService s,ThongBaoTaiTroAccess n,FoundationRoleAccess roles,NhatKyHocBongWriter audit,ObjectMapper j,Clock c,pbl6.ctsv.hocbong.sponsorship.award.AwardLedgerRepository ledger,SponsoredAcademicReader reader){this.academicReader=reader;this.ledger=ledger;repo=r;apps=a;roots=root;views=v;supplements=s;notices=n;this.roles=roles;this.audit=audit;json=j;clock=c;}
 public void require(Actor a,boolean management){if(management)supplements.require(a,true,false);else views.require(a,false);}
 static String tag(SponsoredApplication a){return "\"hbttapp_"+Base64.getUrlEncoder().withoutPadding().encodeToString(a.getRowVersion())+"\"";}
 private OffsetDateTime now(){var t=OffsetDateTime.now(clock).withOffsetSameInstant(ZoneOffset.UTC);return t.withNano(t.getNano()/100*100);}
 public Page list(String q,Long notice,int page,int size,Actor a){return list(q,notice,null,page,size,a);}
 public Page list(String q,Long notice,String stage,int page,int size,Actor a){
  return list(q,notice,stage,null,null,page,size,a);
 }
 public Page list(String q,Long notice,String stage,String sortBy,String sortDirection,int page,int size,Actor a){
  require(a,true);ReviewRules.stage(stage);
  if(sortBy!=null&&!Set.of("average","conduct").contains(sortBy)||sortDirection!=null&&!Set.of("asc","desc").contains(sortDirection)||((sortBy==null)!=(sortDirection==null)))throw HocBongFailure.invalid("sortBy");
  pbl6.ctsv.hocbong.sponsorship.application.SupplementDtos.Page p;
  Map<String,ApplicationContextDtos.Academic> academic;
  var counts=repo.stageCounts(q,notice);
  long total=counts.get(stage==null?"ALL":stage);
  if(sortBy!=null){
   var candidates=repo.academicCandidates(q,notice,stage);var ordered=academicReader.page(candidates,sortBy,sortDirection,page,size);
   var selected=repo.academicPage(ordered.stream().map(pbl6.ctsv.foundation.api.StudentAcademicSource.Scores::reference).toList());
   p=supplements.describeManagementRows(selected,page,size,candidates.size(),a);academic=new HashMap<>();ordered.forEach(s->academic.put(Long.toString(s.reference()),SponsoredAcademicReader.map(s)));
  }else{
   if(stage==null)p=supplements.managementPage(q,notice,page,size,total,a);
   else{var selected=repo.select(q,notice,stage,page,size);p=supplements.describeManagementRows(selected,page,size,total,a);}
   academic=academicReader.readRequests(p.items().stream().map(r->SponsoredAcademicReader.request(Long.parseLong(r.application().id()),Long.parseLong(r.profile().studentId()),OffsetDateTime.parse(r.application().submittedAt()))).toList());
  }
  var progress=repo.progress(p.items().stream().map(r->r.application().id()).toList());return new Page(p.items().stream().map(r->new ManagedItem(r.application(),r.profile(),progress.get(r.application().id()),academic.get(r.application().id()))).toList(),p.page(),p.size(),p.totalElements(),counts);
 }
 public Overview overview(Long notice,String year,Actor actor){require(actor,true);return repo.overview(notice,pbl6.ctsv.hocbong.web.HocBongListFilters.year(year));}
 public View get(long id,Actor a){require(a,true);return view(roots.root(id,false));}
 public pbl6.ctsv.hocbong.sponsorship.award.AwardLedgerDtos.BookPage ledgerBook(String search,String year,int page,int size,Actor a){return ledgerBook(search,year,null,page,size,a);}
 public pbl6.ctsv.hocbong.sponsorship.award.AwardLedgerDtos.BookPage ledgerBook(String search,String year,String entryType,int page,int size,Actor a){require(a,true);return ledger.book(pbl6.ctsv.hocbong.web.HocBongListFilters.search(search),pbl6.ctsv.hocbong.sponsorship.award.AwardRules.yearFilter(year),pbl6.ctsv.hocbong.web.HocBongListFilters.entryType(entryType),page,size,now());}
 public pbl6.ctsv.hocbong.sponsorship.award.AwardLedgerDtos.Current currentLedger(long id,Actor a){
  require(a,true);var row=roots.root(id,true);var submission=apps.latest(id);var source=noticeBasis(submission);
  var captured=ledger.capture(row.getStudentCode(),source.path("academicYear").asText(),id,clock);String threshold=source.path("annualThreshold").asText();
  return new pbl6.ctsv.hocbong.sponsorship.award.AwardLedgerDtos.Current(Long.toString(id),tag(row),submission.getNumber(),captured.studentCode(),captured.academicYear(),captured.asOf(),captured.total(),threshold,new java.math.BigDecimal(captured.total()).compareTo(new java.math.BigDecimal(threshold))>=0,captured.entries());
 }
 private JsonNode noticeBasis(ApplicationSubmission submission){try{JsonNode source=json.readTree(submission.getBasis());validateNoticeBasis(source);return source;}catch(HocBongFailure e){throw e;}catch(Exception e){throw new HocBongFailure(409,"APPLICATION_INTEGRITY_FAILED");}}
 public StudentView student(long id,Actor a){require(a,false);var root=apps.own(id,a.studentId(),false);var p=repo.progress(List.of(Long.toString(id))).get(Long.toString(id));return new StudentView(Long.toString(id),p.submissionNumber(),p.stage(),repo.appointments(id).stream().map(x->new StudentAppointment(x.id(),x.submissionNumber(),x.scheduledAt(),x.location(),x.confirmedAt()!=null)).toList());}
 private View view(SponsoredApplication row){long id=row.getId();var p=repo.progress(List.of(Long.toString(id))).get(Long.toString(id));var pre=repo.precheck(id);var checks=repo.appointments(id);var results=repo.candidates(id);boolean pending=repo.pending(id),active=row.getStatus().equals("DA_NOP")&&!notices.daKhoaRut(row.getNoticeId());boolean complete=pre!=null&&pre.submissionNumber()==p.submissionNumber()&&!pending;var check=checks.isEmpty()?null:checks.getFirst();boolean currentCheck=check!=null&&check.submissionNumber()==p.submissionNumber();boolean currentResult=!results.isEmpty()&&currentCheck&&results.getFirst().comparisonId().equals(check.id())&&results.getFirst().basis().path("submissionNumber").asInt()==p.submissionNumber()&&complete;
  return new View(Long.toString(id),tag(row),p.submissionNumber(),p.stage(),pre,checks,results,currentResult,new Capabilities(active&&!pending&&!complete,active&&complete,active&&complete&&currentCheck&&check.confirmedAt()==null,active&&complete&&currentCheck&&check.confirmedAt()!=null),true);
 }
 public Receipt lookup(UUID key,Actor a){require(a,true);var r=repo.receipt(a.userId(),key);if(r==null)throw new HocBongFailure(404,"NOT_FOUND");roots.root(Long.parseLong(r.receipt().targetId()),true);return r.receipt();}
 private SponsoredApplication lock(long id,String etag,int number,Actor a){var before=roots.root(id,false);notices.kiemTraDuocRut(before.getNoticeId());var row=roots.root(id,true);HocBongEtagGuard.match(tag(row),etag);if(!row.getStatus().equals("DA_NOP"))throw new HocBongFailure(409,"APPLICATION_STATE_CONFLICT");if(apps.latest(id).getNumber()!=number)throw new HocBongFailure(409,"REVIEW_SUBMISSION_CHANGED");if(repo.pending(id))throw new HocBongFailure(409,"REVIEW_SUPPLEMENT_REQUIRED");return row;}
 private void completeRequired(long id,int number){var p=repo.precheck(id);if(p==null||p.submissionNumber()!=number)throw new HocBongFailure(409,"REVIEW_COMPLETENESS_REQUIRED");}
 private String hash(String op,long id,String etag,Object body){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsBytes(List.of(op,Long.toString(id),etag==null?"":etag,body))));}catch(Exception e){throw new IllegalStateException(e);}}
 private Written replay(String hash,UUID key,Actor a){var r=repo.receipt(a.userId(),key);if(r==null)return null;if(!hash.equals(r.requestHash()))throw new HocBongFailure(409,"KEY_REUSED");return new Written(r.receipt().view(),true);}
 private Written record(String op,long id,String hash,UUID key,Actor a){var result=view(roots.root(id,false));long role=roles.findActiveGlobalRole(a.userId(),"HOC_BONG","cv_ctsv").orElseThrow(()->new HocBongFailure(503,"DEPENDENCY_UNAVAILABLE")).roleId();audit.ghi(new NhatKyHocBongWriter.SuKien(a.userId(),role,"hbtt_review_command",id,"HOC_BONG",op,null,new ReviewRepository.CommandRecord(hash,new Receipt(op,Long.toString(id),result)),now(),key));return new Written(result,false);}
 public Written complete(long id,ReviewRules.Complete c,UUID key,String etag,Actor a){require(a,true);repo.commandLock(a.userId(),key);String hash=hash("complete",id,etag,c);var replay=replay(hash,key,a);if(replay!=null)return replay;lock(id,etag,c.submissionNumber(),a);repo.complete(id,c.submissionNumber(),c.note(),a.userId(),now());return record("complete",id,hash,key,a);}
 public Written schedule(long id,ReviewRules.Schedule c,UUID key,String etag,Actor a){require(a,true);repo.commandLock(a.userId(),key);String hash=hash("schedule",id,etag,c);var replay=replay(hash,key,a);if(replay!=null)return replay;lock(id,etag,c.submissionNumber(),a);completeRequired(id,c.submissionNumber());var now=now();if(!c.scheduledAt().isAfter(now))throw HocBongFailure.invalid("scheduledAt");repo.schedule(id,c,a.userId(),now);repo.touch(id);return record("schedule",id,hash,key,a);}
 public Written compare(long id,long appointment,ReviewRules.Compare c,UUID key,String etag,Actor a){require(a,true);repo.commandLock(a.userId(),key);String hash=hash("compare",id,etag,List.of(Long.toString(appointment),c));var replay=replay(hash,key,a);if(replay!=null)return replay;lock(id,etag,c.submissionNumber(),a);completeRequired(id,c.submissionNumber());var all=repo.appointments(id);if(all.isEmpty()||!all.getFirst().id().equals(Long.toString(appointment))||all.getFirst().submissionNumber()!=c.submissionNumber())throw new HocBongFailure(409,"REVIEW_APPOINTMENT_CHANGED");if(all.getFirst().confirmedAt()!=null)throw new HocBongFailure(409,"REVIEW_ALREADY_RECORDED");repo.compare(appointment,c,a.userId(),now());repo.touch(id);return record("compare",id,hash,key,a);}
 public Written propose(long id,ReviewRules.Propose c,UUID key,String etag,Actor a){require(a,true);repo.commandLock(a.userId(),key);String hash=hash("propose",id,etag,c);var replay=replay(hash,key,a);if(replay!=null)return replay;var row=lock(id,etag,c.submissionNumber(),a);completeRequired(id,c.submissionNumber());var all=repo.appointments(id);if(all.isEmpty()||!all.getFirst().id().equals(Long.toString(c.comparisonId()))||all.getFirst().submissionNumber()!=c.submissionNumber()||all.getFirst().confirmedAt()==null)throw new HocBongFailure(409,"REVIEW_COMPARISON_REQUIRED");if(c.outcome().equals("TRUNG_TUYEN")&&!all.getFirst().result().equals("KHOP"))throw new HocBongFailure(409,"REVIEW_ORIGINAL_MISMATCH");
  var submission=apps.latest(id);var source=noticeBasis(submission);
  var captured=ledger.capture(row.getStudentCode(),source.path("academicYear").asText(),id,clock);var when=OffsetDateTime.parse(captured.asOf());
  var basis=json.createObjectNode().put("submissionNumber",c.submissionNumber()).put("submissionId",submission.getId().toString()).put("formId",Long.toString(submission.getFormId())).put("comparisonId",Long.toString(c.comparisonId()));
  var scope=json.createObjectNode().put("studentCode",row.getStudentCode()).put("academicYear",captured.academicYear()).put("capturedAt",captured.asOf()).put("source","hbtt_hoc_bong_da_nhan").put("operatingHistory","STARTED_EMPTY").put("excludedApplicationId",Long.toString(id)).put("status","ASSESSED");
  var capturedBasis=json.valueToTree(captured);((com.fasterxml.jackson.databind.node.ObjectNode)capturedBasis).put("status","ASSESSED").put("schemaVersion",1);
  boolean waiting=pbl6.ctsv.hocbong.sponsorship.award.AwardRules.waitingCouncil(c.outcome(),captured.total(),source.path("annualThreshold").asText());
  var versions=repo.candidates(id);int version=versions.isEmpty()?1:Math.incrementExact(versions.getFirst().version());
  repo.propose(id,version,c,source.path("awardAmount").asText(),source.path("annualThreshold").asText(),captured.total(),waiting,scope.toString(),capturedBasis.toString(),basis.toString(),a.userId(),when);repo.touch(id);return record("propose",id,hash,key,a);
 }
 private static void validateNoticeBasis(JsonNode source){
  if(source==null||!source.isObject()||!source.path("awardAmount").isTextual()||!source.path("awardAmount").asText().matches("[0-9]{1,19}")||!source.path("annualThreshold").isTextual()||!source.path("annualThreshold").asText().matches("[0-9]{1,19}")||new java.math.BigDecimal(source.path("annualThreshold").asText()).signum()<=0||!source.path("academicYear").asText().matches("[0-9]{4}-[0-9]{4}"))throw new HocBongFailure(409,"APPLICATION_INTEGRITY_FAILED");
 }
}
