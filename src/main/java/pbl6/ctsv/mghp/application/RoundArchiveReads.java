package pbl6.ctsv.mghp.application;

import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import pbl6.ctsv.mghp.configuration.IntakeConfiguration;
import static pbl6.ctsv.mghp.application.IntakeMapping.*;
import static pbl6.ctsv.mghp.application.ApplicationEntities.*;

@Service @ConditionalOnProperty(name="ctsv.mghp.applications.enabled",havingValue="true")
class RoundArchiveReads {
 static final Set<String> STATUSES=Set.of("all","selected","not_selected","deferred","approved_online","approved_hard_copy","rejected_online","rejected_hard_copy","withdrawn","pending","unspecified");
 final IntakeRepository intake;final RoundArchiveRepository r;final ApplicationWorkflow workflow;final ApplicationReads applications;final EvaluationService evaluations;
 final DecisionRepository decisions;final DecisionReads decisionReads;final PublicationRepository publications;final PublicationReads publicationReads;final IntakeConfiguration config;
 RoundArchiveReads(IntakeRepository intake,RoundArchiveRepository r,ApplicationWorkflow workflow,ApplicationReads applications,EvaluationService evaluations,DecisionRepository decisions,DecisionReads decisionReads,PublicationRepository publications,PublicationReads publicationReads,IntakeConfiguration config){
  this.intake=intake;this.r=r;this.workflow=workflow;this.applications=applications;this.evaluations=evaluations;this.decisions=decisions;this.decisionReads=decisionReads;this.publications=publications;this.publicationReads=publicationReads;this.config=config;
 }
 static long number(Object value){return ((Number)value).longValue();}
 Map<String,Object> fact(Map<String,Object> raw){
  var fields=workflow.fields(raw);String online=(String)fields.get("onlineStatus"),paper=(String)fields.get("hardCopyStatus");
  String status=fields.get("councilResult")!=null?fields.get("councilResult").toString():"rejected".equals(online)?"rejected_online":"rejected".equals(paper)?"rejected_hard_copy":"withdrawn".equals(online)?"withdrawn":"approved".equals(paper)?"approved_hard_copy":"approved".equals(online)?"approved_online":"unspecified".equals(online)?"unspecified":"pending";
  var out=new LinkedHashMap<>(raw);out.put("archiveStatus",status);out.put("councilReason",raw.get("councilReason"));out.put("onlineStatus",online);out.put("hardCopyStatus",paper);out.put("rejectionReason",fields.get("rejectionReason"));return out;
 }
 List<Map<String,Object>> cases(long round){return r.cases(round).stream().map(this::fact).toList();}
 Map<String,Object> row(Map<String,Object> v){return select(v,"id","code","studentId","studentCode","fullName","classCode","policyCode","policyName","policyVersionId","sourceSubmissionId","evaluationId","archiveStatus","onlineStatus","hardCopyStatus","rejectionReason","councilReason");}
 static Map<String,Object> select(Map<String,Object> v,String...keys){var m=new LinkedHashMap<String,Object>();for(String k:keys)m.put(k,wire(v.get(k)));return m;}
 Object applications(long round,String status,String policy,String q,int page,int size){
  r.round(round);if(!STATUSES.contains(status))throw IntakeProblem.invalid("status");if(!pbl6.ctsv.mghp.configuration.PolicyDisplayCodes.valid(policy))throw IntakeProblem.invalid("policyCode");if(q!=null&&q.length()>200)throw IntakeProblem.invalid("q");
  String needle=q==null?"":q.strip().toLowerCase(Locale.ROOT);
  var filtered=cases(round).stream().filter(v->status.equals("all")||status.equals(v.get("archiveStatus"))).filter(v->policy==null||policy.equals(v.get("policyCode")))
   .filter(v->needle.isEmpty()||List.of("studentCode","fullName","classCode").stream().anyMatch(k->Objects.toString(v.get(k),"").toLowerCase(Locale.ROOT).contains(needle))).map(this::row).toList();return DecisionReads.page(filtered,page,size);
 }
 Object application(long round,long id){
  var d=r.round(round);var facts=r.cases(round,id).stream().map(this::fact).findFirst().orElseThrow(IntakeProblem::missing);var root=intake.find(Application.class,id);
  var out=row(facts);var source=facts.get("sourceSubmissionId");var bound=source==null?null:intake.find(Submission.class,number(source));
  var versions=intake.versions(id).stream().filter(s->Objects.equals(s.roundId==null?root.roundId:s.roundId,round)||source!=null&&s.id.longValue()==number(source))
   .filter(s->d.get("completedAt")==null||!s.submittedAt.isAfter((java.time.OffsetDateTime)d.get("completedAt")))
   .filter(s->bound==null||s.revision<=bound.revision).toList();
  var ids=versions.stream().map(s->s.id).collect(java.util.stream.Collectors.toSet());
  out.put("onlineChecklistHistory",applications.onlineChecklistHistory(id,ids));
  out.put("submittedVersions",versions.stream().map(s->{var v=select((Map<String,Object>)applications.declaration(root,s.id),"id","revision","submittedAt","submissionType","claims","claimDisplayNames","statements","relatedPeople","requestedSemesters");
   v.put("documents",applications.documents(s.id).stream().map(doc->{var copy=new LinkedHashMap<>(doc);var req=intake.rows("SELECT ten name FROM dbo.mghp_giay_to_bat_buoc WHERE id=?",Long.parseLong(doc.get("requirementId").toString()));copy.put("name",req.isEmpty()?null:req.getFirst().get("name"));return copy;}).toList());
   v.put("comparisons",intake.children(Comparison.class,"versionId",s.id,"id").stream().map(c->map("field",c.field,"declaredValue",c.claimed,"sourceValue",c.source,"status",c.result,"observedAt",c.observedAt)).toList());return v;}).toList());
  out.put("supplementRequests",intake.children(Supplement.class,"applicationId",id,"number desc,id desc").stream().filter(s->Objects.equals(s.receivingRoundId,round)||s.receivingRoundId==null&&ids.contains(s.baseVersionId)).map(s->map("id",s.id,"roundNumber",s.number,"status",s.status,"reason",s.reason,"deadline",s.deadline,"requestedAt",s.requestedAt,"respondedAt",s.respondedAt,"closedAt",s.closedAt,"sourceVersionId",s.baseVersionId,
   "items",intake.children(SupplementItem.class,"supplementId",s.id,"id").stream().map(i->map("id",i.id,"reason",i.reason,"reviewResult",i.result,"reviewedAt",i.reviewedAt,"responseDocumentId",i.responseDocumentId)).toList(),
   "responses",versions.stream().filter(v->Objects.equals(v.supplementId,s.id)).map(v->map("versionId",v.id,"revision",v.revision,"submittedAt",v.submittedAt)).toList())).toList());
  var allVersions=intake.versions(id);
  out.put("history",intake.children(ApplicationEvent.class,"applicationId",id,"createdAt,id").stream().filter(e->e.versionId!=null?ids.contains(e.versionId):e.createdAt!=null&&versions.stream().anyMatch(v->!e.createdAt.isBefore(v.submittedAt)&&allVersions.stream().noneMatch(next->next.revision>v.revision&&!next.submittedAt.isAfter(e.createdAt))))
   .filter(e->d.get("completedAt")==null||e.createdAt==null||!e.createdAt.isAfter((java.time.OffsetDateTime)d.get("completedAt")))
   .map(e->map("id",e.id,"action",e.action,"from",e.previous,"to",e.current,"reason",e.reason,"actorUserId",e.actorId,"at",e.createdAt,"versionId",e.versionId,"oldDeadline",e.oldDeadline,"newDeadline",e.newDeadline)).toList());
  if(facts.get("evaluationId")!=null){var e=evaluations.read(number(facts.get("evaluationId"))).body();var view=select(e,"id","revision","result","reason","assessedByUserId","assessedAt","criteria","evidence","eligiblePeriods");
   var names=IntakeConfiguration.list(config.publicPolicy(Long.parseLong(e.get("policyVersionId").toString())),"criteria");view.put("criteria",IntakeConfiguration.list(e,"criteria").stream().map(c->{var item=new LinkedHashMap<>(c);item.put("name",names.stream().filter(n->Objects.equals(c.get("criterionId"),n.get("id"))).findFirst().map(n->n.get("name")).orElse(null));return item;}).toList());out.put("evaluation",view);}else out.put("evaluation",null);
  out.put("publishedResults",intake.rows(PublicationReads.RESULT_SQL+" WHERE q.dot_xet_id=? AND l.phien_ban_ho_so_nguon_id IN(SELECT id FROM dbo.mghp_phien_ban_ho_so WHERE ho_so_id=?) ORDER BY k.id",round,id).stream().map(publicationReads::result).toList());
  return out;
 }
 Map<String,Object> context(long round){
  var d=r.round(round);var cases=cases(round);var counts=new LinkedHashMap<String,Long>();for(String status:STATUSES.stream().filter(s->!s.equals("all")).sorted().toList())counts.put(status,cases.stream().filter(c->status.equals(c.get("archiveStatus"))).count());
  var decisionVersions=decisionViews(round);var documents=documents(round);
  var results=intake.rows(PublicationReads.RESULT_SQL+" WHERE q.dot_xet_id=? ORDER BY p.thoi_diem_cong_bo,k.id",round).stream().map(publicationReads::result).toList();
  var events=events(d,decisionVersions,documents);
  return map("round",wire(d),"totals",map("applicationCount",cases.size(),"studentCount",Math.toIntExact(cases.stream().map(c->c.get("studentId")).distinct().count()),"selectedStudentCount",Math.toIntExact(cases.stream().filter(c->"selected".equals(c.get("archiveStatus"))).map(c->c.get("studentId")).distinct().count())),
   "statusCounts",counts,"policyVersions",r.policies(round).stream().map(p->{var policy=wire(p);policy.put("detail",config.publicPolicy(number(p.get("policyVersionId"))));return policy;}).toList(),"decisionVersions",decisionVersions,"documents",documents,"results",results,
   "milestones",events.stream().filter(e->!"schedule".equals(e.get("category"))).toList(),"scheduleHistory",r.scheduleHistory(round).stream().map(IntakeMapping::wire).toList());
 }
 List<Map<String,Object>> decisionViews(long round){return intake.rows("SELECT v.id FROM dbo.mghp_phien_ban_qd v JOIN dbo.mghp_quyet_dinh q ON q.id=v.quyet_dinh_id WHERE q.dot_xet_id=? ORDER BY v.lan_sua_doi DESC,v.id DESC",round).stream().map(row->{
  var v=decisions.find(DecisionEntities.Version.class,number(row.get("id")));var view=decisionReads.header(v);view.put("minutes",decisionReads.minutes(v));var pub=publications.publication(v.id);var p=publicationReads.publication(pub);if(p!=null)p.put("publishedByUserId",wire(pub.actor));view.put("publication",p);view.put("portalStatus",pub==null?"not_published":publications.portalStatus(pub));return view;
 }).toList();}
 List<Map<String,Object>> documents(long round){return r.documentVersions(round).stream().map(v->{var m=wire(v);m.remove("fileId");m.remove("requestId");m.put("originalFile",v.get("fileId")==null?null:r.file(number(v.get("fileId"))));
  m.put("steps",v.get("requestId")==null?List.of():r.steps(number(v.get("requestId"))).stream().map(s->{var step=wire(s);step.remove("fileId");step.put("outputFile",s.get("fileId")==null?null:r.file(number(s.get("fileId"))));return step;}).toList());return m;}).toList();}
 Object history(long round,String category,int page,int size){
  if(!Set.of("all","round","review","council","signing","publication").contains(category))throw IntakeProblem.invalid("category");
  var d=r.round(round);var values=events(d,decisionViews(round),documents(round)).stream().filter(v->category.equals("all")||category.equals(v.get("category"))||category.equals("round")&&v.get("category").equals("schedule")).toList();return DecisionReads.page(values,page,size);
 }
 List<Map<String,Object>> events(Map<String,Object> d,List<Map<String,Object>> decisionVersions,List<Map<String,Object>> documents){
  long round=number(d.get("id"));var out=new ArrayList<Map<String,Object>>();
  for(var a:r.audits(round)){String action=Objects.toString(a.get("action"),"");String category=action.startsWith("DECISION_")?"council":action.contains("REVIEW_CLOSE")||action.contains("ONLINE")?"review":action.startsWith("ROUND_TIMELINE_")?"schedule":"round";
   out.add(map("id","audit:"+a.get("id"),"category",category,"action",action,"actualAt",a.get("actualAt"),"actorUserId",a.get("actorUserId"),"reason",a.get("reason"),"sourceKind",a.get("sourceKind"),"sourceId",a.get("sourceId"),"derived",false));}
  add(out,"round-created","round","ROUND_CREATE",d.get("createdAt"),d.get("createdByUserId"),null,false);
  add(out,"online-closed","review","ONLINE_CLOSE",d.get("onlineClosedAt"),d.get("onlineClosedByUserId"),null,false);
  add(out,"review-closed","review","REVIEW_CLOSE",d.get("reviewClosedAt"),d.get("reviewClosedByUserId"),null,false);
  var opened=out.stream().filter(e->"ROUND_OPEN".equals(e.get("action"))).findFirst().orElse(null);
  if(opened!=null&&opened.get("actualAt")!=null&&d.get("opensAt")!=null){String window=wire(d.get("opensAt")).toString();String openedAt=opened.get("actualAt").toString();add(out,"receiving-start","round","RECEIVING_WINDOW_START",java.time.Instant.parse(window).isAfter(java.time.Instant.parse(openedAt))?window:openedAt,null,"Suy từ thời điểm công khai và cửa nhận; không phải thao tác của người dùng.",true);}
  for(var v:decisionVersions){var minutes=v.get("minutes");if(minutes instanceof Map<?,?> m)add(out,"meeting:"+v.get("id"),"council","COUNCIL_MEETING",m.get("meetingAt"),null,Objects.toString(m.get("place"),null),false);
   add(out,"locked:"+v.get("id"),"council","DECISION_LOCK",v.get("lockedAt"),v.get("lockedBy"),null,false);
   if(v.get("publication") instanceof Map<?,?> pub){add(out,"publication:"+pub.get("id"),"publication","PUBLICATION",pub.get("publishedAt"),pub.get("publishedByUserId"),null,false);
    if("ready".equals(v.get("portalStatus"))){var rows=intake.rows("SELECT MAX(thoi_diem_xu_ly) actualAt FROM dbo.cong_sv_su_kien_cap_nhat WHERE cong_bo_id=? AND trang_thai=N'processed'",Long.parseLong(pub.get("id").toString()));if(!rows.isEmpty())add(out,"portal:"+pub.get("id"),"publication","PORTAL_APPLIED",rows.getFirst().get("actualAt"),null,null,false);}}}
  for(var doc:documents){add(out,"upload:"+doc.get("id"),"signing","DOCUMENT_PREPARED",doc.get("createdAt"),doc.get("actorUserId"),Objects.toString(doc.get("title"),null),false);
   if(doc.get("steps") instanceof List<?> steps)for(var value:steps){var s=(Map<?,?>)value;add(out,"signed:"+s.get("id"),"signing","DOCUMENT_SIGNED",s.get("signedAt"),s.get("actorUserId"),Objects.toString(s.get("signerName"),"")+" · "+doc.get("title"),false);}}
  add(out,"completed","publication","ROUND_COMPLETE",d.get("completedAt"),null,null,false);
  out.sort(Comparator.comparing((Map<String,Object> e)->e.get("actualAt")==null?null:java.time.Instant.parse(e.get("actualAt").toString()),Comparator.nullsLast(Comparator.naturalOrder())).thenComparing(e->e.get("id").toString()));return out;
 }
 static void add(List<Map<String,Object>> list,String id,String category,String action,Object at,Object actor,String reason,boolean derived){
  if(at==null||list.stream().anyMatch(e->id.equals(e.get("id"))))return;
  if(Set.of("ROUND_CREATE","ROUND_COMPLETE","ONLINE_CLOSE","REVIEW_CLOSE").contains(action)){
   var recorded=list.stream().filter(e->action.equals(e.get("action"))).findFirst().orElse(null);
   if(recorded!=null){recorded.put("actualAt",wire(at));recorded.put("category",category);return;}
  }
  list.add(map("id",id,"category",category,"action",action,"actualAt",at,"actorUserId",actor,"reason",reason,"sourceKind",derived?"derived":"stored_event","sourceId",id,"derived",derived));
 }
}
