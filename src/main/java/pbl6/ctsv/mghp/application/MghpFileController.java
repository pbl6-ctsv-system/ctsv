package pbl6.ctsv.mghp.application;

import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.*;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.mghp.authz.*;
import pbl6.ctsv.shared.files.ManagedFiles;

@RestController @RequestMapping("/api/ctsv/mghp/{mghpArea:quan-ly|ca-nhan}/tep")
@ConditionalOnProperty(name="ctsv.files.enabled",havingValue="true")
class MghpFileController {
 final AuthAccess auth;final FoundationAccess identity;final MghpActors actors;final MghpAuthorization permissions;final MghpFiles policy;final ManagedFiles files;final TransactionTemplate tx;final MghpContextualRoleContributor lifecycle;
 MghpFileController(AuthAccess auth,FoundationAccess identity,MghpActors actors,MghpAuthorization permissions,MghpFiles policy,ManagedFiles files,PlatformTransactionManager manager,MghpContextualRoleContributor lifecycle){this.auth=auth;this.identity=identity;this.actors=actors;this.permissions=permissions;this.policy=policy;this.files=files;tx=new TransactionTemplate(manager);this.lifecycle=lifecycle;}
 AuthAccess.Principal principal(HttpServletRequest r){var h=Collections.list(r.getHeaders("Authorization"));if(h.size()!=1||!h.getFirst().startsWith("Bearer "))throw new MghpAuthorization.Failure(401,"UNAUTHENTICATED","RELOGIN");return auth.verifyAccessToken(h.getFirst().substring(7));}
 void uploadPermission(FoundationAccess.Identity actor,boolean evidence,HttpServletRequest r){
  if(evidence){var i=FoundationAuthzRequestContext.requireIdentity(r);permissions.requirePersonalPermission(i,"ctsv.files.uploadEvidence");permissions.requirePersonalPermission(i,"mghp.self.interact");if(lifecycle.findDynamicRoles(i).stream().noneMatch(p->p.mode()==SubsystemContextualRoleContributor.AccessMode.ACTIVE))throw new MghpAuthorization.Failure(403,"ROUND_READ_ONLY","NONE");}
  else {permissions.requireManagement(actor.userId(),"ctsv.files.uploadDocument");if(!permissions.canManagement(actor.userId(),"mghp.config.manage")&&!permissions.canManagement(actor.userId(),"mghp.round.manage"))permissions.requireManagement(actor.userId(),"mghp.signing.prepare");}
 }
 @PostMapping("/minh-chung") ResponseEntity<?> evidence(HttpServletRequest r)throws IOException{return upload(r,true);}
 @PostMapping("/van-ban") ResponseEntity<?> document(HttpServletRequest r)throws IOException{return upload(r,false);}
 ResponseEntity<?> upload(HttpServletRequest r,boolean evidence)throws IOException{
  var p=principal(r);var actor=evidence?actors.personal(p):actors.management(p);uploadPermission(actor,evidence,r);
  if(r.getQueryString()!=null)throw IntakeProblem.invalid("query");var ids=Collections.list(r.getHeaders("Idempotency-Key"));if(ids.size()!=1)throw IntakeProblem.invalid("Idempotency-Key");UUID operation=uuid(ids.getFirst());
  // The shared parser owns the stream, ledger and spool. No SQL transaction across storage calls.
  var result=evidence?files.uploadEvidence(MghpFiles.SCOPE,operation,actor.userId(),r):files.upload(MghpFiles.SCOPE,operation,actor.userId(),r);
  tx.executeWithoutResult(s->{var now=identity.identify(p,true);if(now.userId()!=actor.userId())throw new MghpAuthorization.Failure(403,"PERMISSION_DENIED","NONE");uploadPermission(actor,evidence,r);});
  return ResponseEntity.status(result.replay()?200:201).cacheControl(CacheControl.noStore()).header("Idempotency-Replayed",String.valueOf(result.replay())).location(URI.create("/api/ctsv/mghp/"+(evidence?"ca-nhan":"quan-ly")+"/tep/"+result.file().id()+"/noi-dung")).body(dto(result.file()));
 }
 @GetMapping("/luot-tai/{operation}") ResponseEntity<?> operation(@PathVariable String operation,HttpServletRequest r){var p=principal(r);var a=actors.actor(p);get(r);return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(tx.execute(s->{var op=files.operation(MghpFiles.SCOPE,uuid(operation),a.userId());return IntakeMapping.map("requestId",op.requestId(),"state",op.state(),"file",op.file()==null?null:dto(op.file()));}));}
 @GetMapping("/{idTep}/noi-dung") ResponseEntity<?> download(@PathVariable String idTep,HttpServletRequest r){var p=principal(r);var a=actors.actor(p);get(r);long id=IntakeRules.id(idTep,"idTep");tx.executeWithoutResult(s->{if(!policy.canRead(id,a))throw missing();});var pdf=files.read(id);tx.executeWithoutResult(s->{var now=identity.identify(p,true);if(now.userId()!=a.userId()||!policy.canRead(id,a))throw missing();});byte[] bytes=pdf.bytes();return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.APPLICATION_PDF).contentLength(bytes.length).header(HttpHeaders.CONTENT_DISPOSITION,ContentDisposition.attachment().filename(pdf.name(),StandardCharsets.UTF_8).build().toString()).body(bytes);}
 static UUID uuid(String value){if(value==null||!value.matches("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}"))throw IntakeProblem.invalid("Idempotency-Key");return UUID.fromString(value);}
 static void get(HttpServletRequest r){if(r.getQueryString()!=null||r.getContentLengthLong()>0||r.getHeader("Transfer-Encoding")!=null)throw IntakeProblem.invalid("request");}
 static Map<String,Object> dto(ManagedFiles.Info f){return IntakeMapping.map("id",f.id(),"fileName",f.name(),"contentType","application/pdf","size",Long.toString(f.size()),"sha256",f.sha256(),"state",f.ready()?"ready":"pending");}
 static MghpAuthorization.Failure missing(){return new MghpAuthorization.Failure(404,"RESOURCE_NOT_FOUND","NONE");}
}
