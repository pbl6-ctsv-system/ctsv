package pbl6.ctsv.mghp.application;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import pbl6.ctsv.foundation.api.FoundationAccess.Identity;
import static pbl6.ctsv.mghp.application.ApplicationEntities.*;
import static pbl6.ctsv.mghp.application.EvidenceLifecycleEntities.*;
import static pbl6.ctsv.mghp.application.IntakeRules.*;
import static pbl6.ctsv.mghp.application.IntakeProblem.*;

/** One official immutable snapshot. Upload/preparation is performed through the existing file module. */
@Service @ConditionalOnProperty(name="ctsv.mghp.applications.enabled",havingValue="true")
class EvidenceResponseWriter {
 final EvidenceRequestService requests;final EvidenceContextService c;final EvidenceLifecycleRepository r;final IntakeRepository i;
 EvidenceResponseWriter(EvidenceRequestService requests){this.requests=requests;this.c=requests.c;this.r=requests.r;this.i=requests.i;}
 EvidenceRequestService.Accepted respond(Identity actor,long requestId,JsonNode n,String tag){
  if(actor.studentId()==null)throw new IntakeProblem(403,"FORBIDDEN","request");
  shape(n,List.of("operationId","revisionId","items"));var operation=operation(n.get("operationId"));c.config.lockWrites();i.lockOperation(operation);
  var s=requests.scoped(actor,requestId);var context=r.lockContext(s.evidenceContextId);s=i.supplement(s.id);
  var existing=i.replay(operation);String hash=c.codec.hash(n);
  if(existing!=null){if(!Objects.equals(existing.supplementId,s.id)||!hash.equals(existing.hash))throw conflict("SUBMISSION_KEY_CONFLICT");return new EvidenceRequestService.Accepted(requests.view(s),true);}
  ApplicationReads.matchTag(requests.view(s).tag(),tag);c.requireMutable(context);
  if(!EvidenceLifecycleRules.canRespond(s.status,s.deadline.toInstant(),c.clock.instant()))throw conflict("SUPPLEMENT_DEADLINE_PASSED");
  if(!s.contentRevisionId.equals(id(n.get("revisionId"),"revisionId")))throw conflict("SUPPLEMENT_CONTENT_LOCKED");
  var root=i.root(s.applicationId);var entries=array(n.get("items"),"items",true);var items=requests.items(s);
  if(entries.size()!=items.size())throw invalid("items");var byId=new LinkedHashMap<Long,JsonNode>();
  for(var entry:entries){shape(entry,List.of("itemId","mode","fileId","sourceDocumentId","documentNumber","issuer","issuedOn","expiresOn"));if(byId.put(id(entry.get("itemId"),"itemId"),entry)!=null)throw invalid("itemId");}
  if(!byId.keySet().equals(new HashSet<>(items.stream().map(x->x.id).toList())))throw invalid("items");
  var base=i.find(Submission.class,s.baseVersionId);var v=copy(base);
  v.applicationId=root.id;v.revision=i.versions(root.id).getFirst().revision+1;v.operationId=operation;v.hash=hash;
  v.actorId=actor.userId();v.submittedAt=c.now();v.createdAt=c.now();v.type="periodic_update";v.roundId=context.roundId;
  v.supplementId=s.id;v.benefitId=s.benefitId;v.policyVersionId=context.policyVersionId;v.evidenceContextId=context.id;v.contentRevisionId=s.contentRevisionId;i.save(v);
  var people=new HashMap<Long,Long>();
  for(var p:i.children(RelatedPerson.class,"versionId",base.id,"id")){
   var q=new RelatedPerson();q.versionId=v.id;q.relation=p.relation;q.fullName=p.fullName;q.citizenId=p.citizenId;q.ethnicityId=p.ethnicityId;
   q.permanentAddress=p.permanentAddress;q.localityCode=p.localityCode;q.workplaceUnitId=p.workplaceUnitId;q.workplaceName=p.workplaceName;
   q.workplaceGroup=p.workplaceGroup;q.employmentStatus=p.employmentStatus;q.statusFrom=p.statusFrom;q.statusUntil=p.statusUntil;q.matchingStaffCode=p.matchingStaffCode;i.save(q);people.put(p.id,q.id);
  }
  var replacing=new HashSet<Long>();items.forEach(x->replacing.add(x.requirementId));
  for(var old:i.children(Document.class,"versionId",base.id,"id"))if(!replacing.contains(old.requirementId)){
   var d=copyDocument(old);d.versionId=v.id;d.sourceDocumentId=old.id;d.personId=old.personId==null?null:people.get(old.personId);save(d,i.fileId(old),actor,root);
  }
  for(var x:items){var entry=byId.get(x.id);var duty=r.find(Duty.class,x.evidenceDutyId);String mode=SupplementService.choice(entry,"mode",Set.of("provided","reused","missing"));
   x.receiptMode=mode;duty.status="verification";
   if(mode.equals("missing")){
    for(var field:List.of("fileId","sourceDocumentId","documentNumber","issuer","issuedOn","expiresOn"))if(!entry.get(field).isNull())throw invalid(field);
    continue;
   }
   var d=new Document();long file;
   if(mode.equals("reused")){
    if(!entry.get("fileId").isNull())throw invalid("fileId");long source=id(entry.get("sourceDocumentId"),"sourceDocumentId");var old=i.find(Document.class,source);
    if(old==null||!i.find(Submission.class,old.versionId).applicationId.equals(root.id))throw missing();
    if(!old.requirementId.equals(duty.requirementId)&&!r.documentType(old.id,duty.typeId))throw invalid("sourceDocumentId");
    c.requirePeriodicSource(context,duty,old.id);
    d=copyDocument(old);d.sourceDocumentId=source;d.personId=old.personId==null?null:people.get(old.personId);file=i.fileId(old);x.sourceDocumentId=source;
    var confirmation=r.confirmations(root.id,duty.typeId,duty.subject).stream().filter(a->a.documentId.equals(source)&&a.result.equals("satisfied")).findFirst().orElse(null);x.sourceConfirmationId=confirmation==null?null:confirmation.id;
   }else{
    if(!entry.get("sourceDocumentId").isNull())throw invalid("sourceDocumentId");file=id(entry.get("fileId"),"fileId");
    d.documentNumber=text(entry.get("documentNumber"),"documentNumber",128,false);d.issuer=text(entry.get("issuer"),"issuer",512,false);
    d.issuedOn=date(entry.get("issuedOn"),"issuedOn",false);d.expiresOn=date(entry.get("expiresOn"),"expiresOn",false);
    if(d.issuedOn!=null&&d.expiresOn!=null&&d.issuedOn.isAfter(d.expiresOn))throw invalid("expiresOn");
   }
   d.versionId=v.id;d.requirementId=duty.requirementId;d.evidenceTypeId=duty.typeId;d.evidenceSubject=duty.subject;save(d,file,actor,root);x.responseDocumentId=d.id;
  }
  var term=new SemesterRequest();term.versionId=v.id;term.semesterId=context.semesterId;term.policyVersionId=context.policyVersionId;i.save(term);
  // Persist all one-time receipts before the request transition; SQL guards verify the whole set.
  r.flush();s.respondedAt=c.now();s.status="responded";r.touch(s);r.touch(context);
  c.audit(context,s,null,actor,"EL_RESPONSE", "Sinh viên đã gửi một phản hồi chính thức; giấy thiếu được ghi nhận riêng.",null,null,s.contentRevisionId);
  return new EvidenceRequestService.Accepted(requests.view(s),false);
 }
 void save(Document d,long file,Identity actor,Application root){d.hash=i.fileHash(actor.userId(),file,root);d.actorId=actor.userId();d.submittedAt=c.now();d.createdAt=c.now();i.save(d);var l=new EvidenceLink();l.documentId=d.id;l.fileId=file;i.save(l);}
 static Document copyDocument(Document p){var d=new Document();d.requirementId=p.requirementId;d.code=p.code;d.documentNumber=p.documentNumber;d.issuer=p.issuer;d.issuedOn=p.issuedOn;d.expiresOn=p.expiresOn;d.evidenceTypeId=p.evidenceTypeId;d.evidenceSubject=p.evidenceSubject;return d;}
 static Submission copy(Submission p){
  var v=new Submission();v.fullName=p.fullName;v.citizenId=p.citizenId;v.birthDate=p.birthDate;v.birthPlace=p.birthPlace;v.gender=p.gender;
  v.ethnicityId=p.ethnicityId;v.ethnicityName=p.ethnicityName;v.classId=p.classId;v.classCode=p.classCode;v.studentCode=p.studentCode;v.cohortId=p.cohortId;v.cohortCode=p.cohortCode;
  v.managementUnitId=p.managementUnitId;v.managementUnitName=p.managementUnitName;v.permanentAddress=p.permanentAddress;v.phoneNumber=p.phoneNumber;
  v.comparisonStatus=p.comparisonStatus;v.sourceAt=p.sourceAt;v.firstDegree=p.firstDegree;v.alreadyBenefitedAtSameLevel=p.alreadyBenefitedAtSameLevel;v.salariedWhileStudying=p.salariedWhileStudying;v.declarationConfirmed=p.declarationConfirmed;return v;
 }
}
