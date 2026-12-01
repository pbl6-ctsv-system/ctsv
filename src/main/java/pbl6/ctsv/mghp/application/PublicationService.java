package pbl6.ctsv.mghp.application;
import com.fasterxml.jackson.databind.JsonNode;
import java.time.*;import java.util.*;
import org.springframework.stereotype.Service;import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.transaction.PlatformTransactionManager;import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.auth.AuthAccess;import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.mghp.configuration.IntakeConfiguration;import pbl6.ctsv.shared.files.ManagedFiles;
import pbl6.ctsv.shared.ca.CaPdfSignatureVerifier;
import static pbl6.ctsv.mghp.application.IntakeRules.*;
import static pbl6.ctsv.mghp.application.PublicationEntities.*;

@Service @ConditionalOnProperty(name="ctsv.mghp.applications.enabled",havingValue="true")
class PublicationService {
 record Published(Map<String,Object> body,boolean created){}
 record Prepared(List<PublicationRules.DocumentProof> docs,String tag,Publication replay){}
 final PublicationRepository r;final PublicationReads reads;final DecisionRepository decisions;final EvaluationRepository evaluations;
 final ReviewContinuationService continuations;final IntakeConfiguration config;final FoundationAccess access;final ObjectProvider<ManagedFiles> files;final Clock clock;final TransactionTemplate tx;
 PublicationService(ReviewContinuationService continuations,PublicationRepository r,PublicationReads reads,DecisionRepository decisions,EvaluationRepository evaluations,IntakeConfiguration config,FoundationAccess access,ObjectProvider<ManagedFiles> files,Clock clock,PlatformTransactionManager manager){this.continuations=continuations;this.r=r;this.reads=reads;this.decisions=decisions;this.evaluations=evaluations;this.config=config;this.access=access;this.files=files;this.clock=clock;tx=new TransactionTemplate(manager);}
 Published publish(AuthAccess.Principal principal,long version,JsonNode body,String tag){
  shape(body,List.of("code","publicNote"));String code=text(body.get("code"),"code",128,true),note=text(body.get("publicNote"),"publicNote",4000,false);
  var prepared=tx.execute(s->{access.authorize(principal,true,"mghp_chuyen_vien");if(tag==null)throw new IntakeProblem(428,"PRECONDITION_REQUIRED","If-Match");var old=r.publication(version);if(old!=null){same(old,code,note);return new Prepared(List.of(),null,old);}var context=reads.context(version);ApplicationReads.matchTag(context.tag(),tag);if(!Boolean.TRUE.equals(context.body().get("canPublish")))throw IntakeProblem.conflict("PUBLICATION_NOT_READY");return new Prepared(r.proofs(version),context.tag(),null);});
  if(prepared.replay!=null)return new Published(reads.publication(prepared.replay),false);
  // Network happens between short SQL transactions. No signing or CA call occurs here.
  var storage=files.getIfAvailable();if(storage==null)throw new IntakeProblem(503,"DEPENDENCY_UNAVAILABLE","file");
  for(var doc:prepared.docs){
   var first=doc.steps().getFirst();var output=doc.steps().getLast();
   var prior=storage.read(first.file());var pdf=storage.read(output.file());
   var before=CaPdfSignatureVerifier.verify(prior.bytes());var checked=CaPdfSignatureVerifier.verify(pdf.bytes());
   // Two workflow steps do not imply exactly two embedded signatures: the source may already be signed.
   if(!Objects.equals(prior.sha256(),first.outputHash())||!Objects.equals(pdf.sha256(),output.outputHash())
    ||!before.cryptoVerified()||!checked.cryptoVerified()||checked.signatures().size()!=before.signatures().size()+1
    ||!checked.signatures().subList(0,before.signatures().size()).equals(before.signatures())
    ||pdf.bytes().length<=prior.bytes().length||!Arrays.equals(prior.bytes(),Arrays.copyOf(pdf.bytes(),prior.bytes().length)))throw IntakeProblem.conflict("PUBLICATION_PDF_INVALID");
  }
  return tx.execute(s->{var actor=access.authorize(principal,true,"mghp_chuyen_vien");config.lockWrites();var v=decisions.find(DecisionEntities.Version.class,version);var root=decisions.find(DecisionEntities.Root.class,v.rootId);config.lock(root.roundId);decisions.lockRoot(root.id);decisions.refresh(v);
   var old=r.publication(version);if(old!=null){same(old,code,note);return new Published(reads.publication(old),false);}
   var current=reads.context(version);ApplicationReads.matchTag(current.tag(),prepared.tag);if(!Boolean.TRUE.equals(current.body().get("canPublish"))||!prepared.docs.equals(r.proofs(version)))throw IntakeProblem.conflict("PUBLICATION_NOT_READY");
   if(!r.rows("SELECT id FROM dbo.mghp_cong_bo WHERE ma_cong_bo=?",code).isEmpty())throw IntakeProblem.conflict("PUBLICATION_CONFLICT");
   var lines=decisions.children(DecisionEntities.Line.class,"versionId",version);for(var line:lines){if(decisions.published(line.processId,line.semesterId,line.scope)||!r.rows("SELECT id FROM dbo.mghp_ket_qua_hoc_ky WITH(UPDLOCK,HOLDLOCK) WHERE qua_trinh_hoc_id=? AND hoc_ky_id=? AND ma_pham_vi=? AND la_ban_hien_hanh=1",line.processId,line.semesterId,line.scope).isEmpty())throw IntakeProblem.conflict("PUBLICATION_CONFLICT");}
   var now=clock.instant().atOffset(ZoneOffset.UTC);var pub=new Publication();pub.versionId=version;pub.code=code;pub.note=note;pub.hash=v.hash;pub.actor=actor.userId();pub.createdAt=now;pub.publishedAt=now;
   for(var doc:prepared.docs){var output=doc.steps().getLast();if(doc.type().equals("bien_ban")){pub.minutesFile=output.file();pub.minutesHash=output.outputHash();}else{pub.decisionFile=output.file();pub.decisionHash=output.outputHash();}}r.save(pub);
   for(var line:lines)apply(line,pub,actor.userId(),now);
   notify(pub,lines,actor.userId(),now);
   for(var deferred:r.rows("SELECT DISTINCT COALESCE(e.ho_so_nguon_id,(SELECT ho_so_id FROM dbo.mghp_phien_ban_ho_so WHERE id=e.phien_ban_cap_nhat_minh_chung_id)) root FROM dbo.mghp_ung_vien_phien_ban_qd c JOIN dbo.mghp_danh_gia_dieu_kien e ON e.id=c.danh_gia_dieu_kien_id WHERE c.phien_ban_qd_id=? AND c.trang_thai_lua_chon=N'deferred' ",version))continuations.notify(((Number)deferred.get("root")).longValue(),actor.userId(),"Hồ sơ chờ xét đợt sau","Hội đồng đã công bố kết quả chờ xét đợt sau. Xem lý do và theo dõi đợt tiếp nhận trên hồ sơ của bạn.");evaluations.audit(actor.userId(),"MGHP_PUBLICATION","mghp_cong_bo",pub.id,"Công bố đúng bộ đã ký; quyền/kết quả và outbox cùng giao dịch.");
   return new Published(reads.publication(pub),true);
  });
 }
 void same(Publication old,String code,String note){if(!PublicationRules.sameCommand(old.code,old.note,code,note))throw IntakeProblem.conflict("PUBLICATION_CONFLICT");}
 void apply(DecisionEntities.Line line,Publication pub,long actor,OffsetDateTime now){
  var policy=config.policy(line.policyVersionId);long policyId=Long.parseLong(policy.get("policyId").toString());
  var found=r.benefits(line.processId,policyId,line.scope);
  EvaluationEntities.Benefit benefit;
  if(found.isEmpty()){benefit=new EvaluationEntities.Benefit();benefit.code="MGHP-QH-"+UUID.randomUUID();benefit.studentId=line.studentId;benefit.processId=line.processId;benefit.policyId=policyId;benefit.scopeCode=line.scope;benefit.submissionId=line.submissionId;benefit.createdAt=now;benefit.from=line.from;benefit.to=line.to;benefit.policyVersionId=line.policyVersionId;benefit.decisionLineId=line.id;benefit.startSemesterId=line.semesterId;benefit.endSemesterId=line.semesterId;benefit.rate=line.rate;benefit.status="active";benefit.cycleStatus="unverified";benefit.reviewReason="Cần xác minh chu kỳ rà soát trước kỳ tiếp theo.";benefit.updatedAt=now;r.save(benefit);}
  else {benefit=found.getFirst();if(!Objects.equals(line.benefitId,benefit.id)||!Objects.equals(benefit.studentId,line.studentId))throw IntakeProblem.conflict("PUBLICATION_CONFLICT");benefit.updatedAt=now;}
  var prior=evaluations.events(benefit.id);var ev=new EvaluationEntities.BenefitEvent();ev.benefitId=benefit.id;ev.type="granted";ev.decisionLineId=line.id;ev.effectiveOn=line.from;ev.reason="Công bố "+pub.code;ev.actor=actor;ev.at=now;ev.revision=prior.isEmpty()?1:prior.getFirst().revision+1;ev.previousId=prior.isEmpty()?null:prior.getFirst().id;ev.from=line.from;ev.to=line.to;ev.rate=line.rate;ev.state="active";ev.startSemesterId=line.semesterId;ev.endSemesterId=line.semesterId;r.save(ev);
  var result=new Result();result.code="MGHP-KQ-"+line.processId+"-"+line.semesterId+"-"+UUID.randomUUID();result.revision=1;result.studentId=line.studentId;result.processId=line.processId;result.semesterId=line.semesterId;result.scope=line.scope;result.policyVersionId=line.policyVersionId;result.lineId=line.id;result.benefitId=benefit.id;result.evaluationId=line.evaluationId;result.type="granted";result.operation="apply";result.rate=line.rate;result.current=true;result.state="published";result.effectiveOn=line.from;result.from=line.from;result.to=line.to;result.timeScope=line.timeScope;result.accountingState="pending";result.createdAt=now;r.save(result);
  r.insert("cong_sv_su_kien_cap_nhat",PublicationWorker.values("he_thong_nguon","CTSV","su_kien_id",UUID.randomUUID().toString(),"cong_bo_id",pub.id,"loai_doi_tuong","mghp_result","ma_doi_tuong",result.code,"lan_sua_doi_nguon",result.revision,"sha256_du_lieu_gui",pub.hash,"ket_qua_hoc_ky_nguon_id",result.id,"phien_ban_bo_chieu","ctsv-p12-v1","trang_thai","pending","so_lan_thu",0,"thoi_diem_tiep_nhan",now));
 }
 void notify(Publication pub,List<DecisionEntities.Line> lines,long actor,OffsetDateTime now){
  // One notice per affected student; no recipient receives another student's result data.
  for(long student:lines.stream().map(l->l.studentId).distinct().toList()){
   var owner=r.row("SELECT nguoi_dung_id id FROM dbo.sinh_vien WHERE id=?",student).get("id");if(owner==null)continue;
   var n=new ApplicationEntities.Notification();n.module="MGHP";n.title="Đã công bố kết quả MGHP";n.content="Kết quả của bạn đã được công bố. Xem mức và khoảng hưởng trên CTSV.";n.category="publication";n.objectType="mghp_cong_bo";n.objectId=pub.id.toString();n.actionUrl="/mghp/ket-qua-cua-toi";n.status="published";n.createdBy=actor;n.publishedAt=now;n.createdAt=now;r.save(n);
   var recipient=new ApplicationEntities.Recipient();recipient.notificationId=n.id;recipient.userId=((Number)owner).longValue();recipient.createdAt=now;r.save(recipient);
  }
 }
}
