package pbl6.ctsv.mghp.application;
import pbl6.ctsv.mghp.authz.MghpActors;
import jakarta.servlet.http.HttpServletRequest;import java.util.*;
import org.springframework.web.bind.annotation.*;import org.springframework.http.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.transaction.PlatformTransactionManager;import org.springframework.transaction.TransactionDefinition;import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.auth.AuthAccess;import pbl6.ctsv.foundation.api.FoundationAccess;
import static pbl6.ctsv.mghp.application.IntakeRules.*;

@RestController @RequestMapping("/api/ctsv/mghp/{mghpArea:quan-ly|ca-nhan}/dot-xet/{round}/luu-tru")
@ConditionalOnProperty(name="ctsv.mghp.applications.enabled",havingValue="true")
class RoundArchiveController {
 final AuthAccess auth;final MghpActors access;final RoundArchiveReads reads;final TransactionTemplate tx;
 RoundArchiveController(AuthAccess auth,MghpActors access,RoundArchiveReads reads,PlatformTransactionManager manager){this.auth=auth;this.access=access;this.reads=reads;tx=new TransactionTemplate(manager);tx.setReadOnly(true);tx.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);tx.setTimeout(20);}
 ResponseEntity<?> read(HttpServletRequest r,java.util.function.Supplier<Object> work){
  var h=Collections.list(r.getHeaders("Authorization"));if(h.size()!=1||!h.getFirst().startsWith("Bearer "))throw new IntakeProblem(401,"UNAUTHENTICATED","request");var principal=auth.verifyAccessToken(h.getFirst().substring(7));
  return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(tx.execute(s->{access.management(principal);return work.get();}));
 }
 @GetMapping Object context(@PathVariable String round,HttpServletRequest r){PublicationController.query(r);return read(r,()->reads.context(id(round,"roundId")));}
 @GetMapping("/ho-so") Object applications(@PathVariable String round,HttpServletRequest r){PublicationController.query(r,"status","policyCode","q","page","size");return read(r,()->reads.applications(id(round,"roundId"),Objects.toString(r.getParameter("status"),"all"),r.getParameter("policyCode"),r.getParameter("q"),page(r.getParameter("page"),"page",0,0,Integer.MAX_VALUE),page(r.getParameter("size"),"size",20,1,100)));}
 @GetMapping("/ho-so/{application}") Object application(@PathVariable String round,@PathVariable String application,HttpServletRequest r){PublicationController.query(r);return read(r,()->reads.application(id(round,"roundId"),id(application,"applicationId")));}
 @GetMapping("/lich-su") Object history(@PathVariable String round,HttpServletRequest r){PublicationController.query(r,"category","page","size");return read(r,()->reads.history(id(round,"roundId"),Objects.toString(r.getParameter("category"),"all"),page(r.getParameter("page"),"page",0,0,Integer.MAX_VALUE),page(r.getParameter("size"),"size",20,1,100)));}
}
