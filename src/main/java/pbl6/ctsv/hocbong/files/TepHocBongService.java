package pbl6.ctsv.hocbong.files;

import java.io.IOException;
import java.util.Objects;
import java.util.UUID;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.foundation.api.FoundationRoleAccess;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.hocbong.access.QuyenHocBong;
import pbl6.ctsv.hocbong.access.HocBongAccess.Actor;
import pbl6.ctsv.hocbong.api.TepHocBongAccess;
import pbl6.ctsv.hocbong.api.TepHocBongReference;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.shared.files.ManagedFiles;
import pbl6.ctsv.shared.files.FileProblem;

public final class TepHocBongService implements TepHocBongAccess {
 public static jakarta.servlet.http.HttpServletRequest multipartRequest(jakarta.servlet.http.HttpServletRequest request){
  var types=java.util.Collections.list(request.getHeaders("Content-Type"));var encodings=java.util.Collections.list(request.getHeaders("Content-Encoding"));
  if(types.size()>1||encodings.size()>1)throw HocBongFailure.invalid("headers");
  if(!encodings.isEmpty()&&!encodings.getFirst().equalsIgnoreCase("identity"))throw new HocBongFailure(415,"UNSUPPORTED_MEDIA_TYPE");
  String type=types.isEmpty()?null:types.getFirst();
  return new jakarta.servlet.http.HttpServletRequestWrapper(request){@Override public String getContentType(){return type;}};
 }
 public static final String SCOPE="module:hoc_bong";
 public record LenhTai(UUID requestId,jakarta.servlet.http.HttpServletRequest request){}
 public record DaTai(Tep file,boolean replay){}
 public record Lenh(UUID requestId,String state,Tep file){}
 private final AuthAccess auth;private final FoundationAccess identities;private final FoundationRoleAccess roles;
 private final FoundationAuthzPort authz;
 private final ObjectProvider<ManagedFiles> files;private final ObjectProvider<TepHocBongReference> references;private final TransactionTemplate tx;
 public TepHocBongService(AuthAccess auth,FoundationAccess identities,FoundationRoleAccess roles,ObjectProvider<ManagedFiles> files,ObjectProvider<TepHocBongReference> references,PlatformTransactionManager manager,FoundationAuthzPort authz){
  this.auth=auth;this.identities=identities;this.roles=roles;this.files=files;this.references=references;this.tx=new TransactionTemplate(manager);tx.setTimeout(5);
  this.authz=authz;
 }
 private ManagedFiles files(){var f=files.getIfAvailable();if(f==null)throw FileProblem.unavailable();return f;}
 private void permission(long user,String code){var d=authz.checkManagement(user,FoundationAuthzPort.SubsystemCode.HOC_BONG,code);if(!d.allowed())throw HocBongFailure.authorization(d);}
 private Actor actor(AuthAccess.Principal principal){return actor(principal,QuyenHocBong.READ);}
 private Actor actor(AuthAccess.Principal principal,String code){
  var identity=identities.identify(principal,false);
  if(QuyenHocBong.MANAGE.equals(code))writerPermission(identity.userId());else permission(identity.userId(),code);
  var role=QuyenHocBong.READ.equals(code)?java.util.Optional.<FoundationRoleAccess.ActiveRole>empty():roles.findActiveGlobalRole(identity.userId(),"HOC_BONG","cv_ctsv");
  return new Actor(identity.userId(),identity.studentId(),role.map(FoundationRoleAccess.ActiveRole::roleId).orElse(null));
 }
 private Actor authorize(AuthAccess.Principal principal){
  return authorize(principal,QuyenHocBong.READ);
 }
 private Actor authorize(AuthAccess.Principal principal,String code){
  if(TransactionSynchronizationManager.isActualTransactionActive())throw new IllegalStateException("File HTTP use case must own its transaction boundaries");
  auth.requireCtsvAccess(principal,principal.accountId());return tx.execute(s->actor(principal,code));
 }
 private void writerPermission(long user){
  var round=authz.checkManagement(user,FoundationAuthzPort.SubsystemCode.HOC_BONG,QuyenHocBong.MANAGE);
  if(round.allowed())return;
  if(authz.isPermissionActive(QuyenHocBong.DECISION)){
   var decision=authz.checkManagement(user,FoundationAuthzPort.SubsystemCode.HOC_BONG,QuyenHocBong.DECISION);
   if(decision.allowed())return;
  }
  throw HocBongFailure.authorization(round);
 }
 private void sameActor(Actor before,Actor after){if(before.userId()!=after.userId()||!Objects.equals(before.studentId(),after.studentId()))throw new HocBongFailure(403,"FORBIDDEN");}
 public DaTai taiLen(AuthAccess.Principal principal,Supplier<LenhTai> command)throws IOException{
  var before=authorize(principal,QuyenHocBong.MANAGE);permission(before.userId(),QuyenHocBong.UPLOAD);
  var input=command.get();var result=files().upload(SCOPE,input.requestId(),before.userId(),input.request());
  sameActor(before,authorize(principal,QuyenHocBong.MANAGE));permission(before.userId(),QuyenHocBong.UPLOAD);
  var view=tx.execute(s->allowed(result.file().id(),before));return new DaTai(dto(view),result.replay());
 }
 public Lenh lenh(AuthAccess.Principal principal,Supplier<UUID> request){
  var before=authorize(principal);UUID id=request.get();
  return tx.execute(s->{sameActor(before,actor(principal));var operation=files().operation(SCOPE,id,before.userId());return new Lenh(id,operation.state(),operation.file()==null?null:dto(allowed(operation.file().id(),before)));});
 }
 public Tep metadata(AuthAccess.Principal principal,LongSupplier selector){var before=authorize(principal);long id=selector.getAsLong();return tx.execute(s->{sameActor(before,actor(principal));return dto(allowed(id,before));});}
 public ManagedFiles.Pdf noiDung(AuthAccess.Principal principal,LongSupplier selector){
  return noiDung(principal,selector,QuyenHocBong.READ);
 }
 public ManagedFiles.Pdf noiDungHoSoTaiTro(AuthAccess.Principal principal,LongSupplier selector){return noiDung(principal,selector,"hocbong.taitro.record.manage");}
 private ManagedFiles.Pdf noiDung(AuthAccess.Principal principal,LongSupplier selector,String permission){
  var before=authorize(principal,permission);long id=selector.getAsLong();var info=tx.execute(s->{sameActor(before,actor(principal,permission));return allowed(id,before,permission);});
  var pdf=files().read(id);sameActor(before,authorize(principal,permission));var after=tx.execute(s->allowed(id,before,permission));
  if(!info.equals(after)||!Objects.equals(after.sha256(),pdf.sha256()))throw new HocBongFailure(502,"FILE_INTEGRITY_FAILED");return pdf;
 }
 private boolean readable(ManagedFiles.Scoped file,Actor actor){
  if(!SCOPE.equals(file.scope()))return false;
  var bindings=references.orderedStream().map(r->r.canRead(file.file().id(),actor)).filter(java.util.Optional::isPresent).map(java.util.Optional::get).toList();
  if(!bindings.isEmpty())return bindings.stream().allMatch(Boolean.TRUE::equals);
  return !file.bound()&&Objects.equals(file.file().owner(),actor.userId());
 }
 private ManagedFiles.Info allowed(long id,Actor actor){
  var file=files().describeScoped(id);if(!readable(file,actor))throw new HocBongFailure(404,"NOT_FOUND");
  if(!file.file().ready())throw new HocBongFailure(409,"FILE_NOT_READY");return file.file();
 }
 private ManagedFiles.Info allowed(long id,Actor actor,String permission){
  if("hocbong.taitro.record.manage".equals(permission)&&!files().describeScoped(id).bound())throw new HocBongFailure(404,"NOT_FOUND");
  return allowed(id,actor);
 }
 /** Shared endpoint already verified online identity. Only local grant/object reads here. */
 public boolean canRead(long id,FoundationAccess.Identity identity){
  var actor=new Actor(identity.userId(),identity.studentId(),null);var file=files().describeScoped(id);
  if(!SCOPE.equals(file.scope()))return false;
  var bindings=references.orderedStream().map(r->r.canRead(id,actor)).filter(java.util.Optional::isPresent).map(java.util.Optional::get).toList();
  if(!bindings.isEmpty())return bindings.stream().allMatch(Boolean.TRUE::equals);
  if(identity.studentId()!=null&&authz.checkDynamic(pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicRoleCode.SINH_VIEN,FoundationAuthzPort.SubsystemCode.HOC_BONG,"hocbong.taitro.self.read").allowed())return !file.bound()&&Objects.equals(file.file().owner(),identity.userId());
  if(!authz.checkManagement(identity.userId(),FoundationAuthzPort.SubsystemCode.HOC_BONG,QuyenHocBong.READ).allowed())return false;
  return readable(file,actor);
 }
 @Override public Tep requireBindable(Actor actor,long id,String hash){
  return bind(actor,id,hash,QuyenHocBong.MANAGE);
 }
 @Override public Tep requireBindableForDecision(Actor actor,long id,String hash){
  return bind(actor,id,hash,QuyenHocBong.DECISION);
 }
 private Tep bind(Actor actor,long id,String hash,String capability){
  if(!TransactionSynchronizationManager.isActualTransactionActive())throw new IllegalStateException("Binding requires the business transaction");
  permission(actor.userId(),capability);
  return bindFile(actor,id,hash,false);
 }
 @Override public Tep requireBindableForStudent(Actor actor,long id,String hash){
  if(actor.studentId()==null)throw new HocBongFailure(403,"FORBIDDEN");
  var d=authz.checkDynamic(pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicRoleCode.SINH_VIEN,FoundationAuthzPort.SubsystemCode.HOC_BONG,"hocbong.taitro.self.interact");if(!d.allowed())throw HocBongFailure.authorization(d);
  return bindFile(actor,id,hash,true);
 }
 @Override public Tep describeForStudent(Actor actor,long id){
  if(actor.studentId()==null)throw new HocBongFailure(403,"FORBIDDEN");
  var d=authz.checkDynamic(pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicRoleCode.SINH_VIEN,FoundationAuthzPort.SubsystemCode.HOC_BONG,"hocbong.taitro.self.read");if(!d.allowed())throw HocBongFailure.authorization(d);
  return dto(allowed(id,actor));
 }
 private Tep bindFile(Actor actor,long id,String hash,boolean evidence){
  if(!TransactionSynchronizationManager.isActualTransactionActive())throw new IllegalStateException("Binding requires the business transaction");
  var file=evidence?files().forEvidenceBinding(SCOPE,id,actor.userId()):files().forBinding(SCOPE,id);
  if(!Objects.equals(file.file().owner(),actor.userId()))throw new HocBongFailure(404,"NOT_FOUND");
  if(!file.file().ready())throw new HocBongFailure(409,"FILE_NOT_READY");
  if(hash==null||!hash.matches("[a-f0-9]{64}")||!hash.equals(file.file().sha256()))throw new HocBongFailure(409,"FILE_INTEGRITY_FAILED");
  if(file.bound()||references.orderedStream().anyMatch(r->r.canRead(id,actor).isPresent()))throw new HocBongFailure(409,"FILE_ALREADY_BOUND");
  return dto(file.file());
 }
 private static Tep dto(ManagedFiles.Info f){return new Tep(Long.toString(f.id()),f.name(),"application/pdf",Long.toString(f.size()),f.sha256(),"ready");}
 @Override public java.util.Map<Long,Tep> describeEvidence(Actor actor,java.util.Set<Long> ids,boolean management){
  if(ids.isEmpty())return java.util.Map.of();
  if(management)permission(actor.userId(),"hocbong.taitro.record.manage");
  else{
   if(actor.studentId()==null)throw new HocBongFailure(403,"FORBIDDEN");
   var grant=authz.checkDynamic(pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicRoleCode.SINH_VIEN,
    FoundationAuthzPort.SubsystemCode.HOC_BONG,"hocbong.taitro.self.read");
   if(!grant.allowed())throw HocBongFailure.authorization(grant);
  }
  var bound=new java.util.HashSet<Long>();
  for(var consumer:references.orderedStream().toList()){
   var decisions=consumer.canReadBatch(ids,actor);
   if(decisions.values().stream().anyMatch(v->!Boolean.TRUE.equals(v)))throw new HocBongFailure(404,"NOT_FOUND");
   if(consumer instanceof TepHocBongReference.Evidence)bound.addAll(decisions.keySet());
  }
  if(!bound.containsAll(ids))throw new HocBongFailure(404,"NOT_FOUND");
  var metadata=files().describeInScope(SCOPE,ids);
  var result=new java.util.HashMap<Long,Tep>();
  for(var id:ids){
   var file=metadata.get(id);
   if(file==null||file.id()!=id)throw new HocBongFailure(404,"NOT_FOUND");
   if(!file.ready())throw new HocBongFailure(409,"FILE_NOT_READY");
   result.put(id,dto(file));
  }
  return result;
 }
 @Override public Tep describeForSponsoredRecord(Actor actor,long id){
  permission(actor.userId(),"hocbong.taitro.record.manage");return dto(allowed(id,actor,"hocbong.taitro.record.manage"));
 }
}
