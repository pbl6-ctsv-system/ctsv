package pbl6.ctsv.mghp.application;
import java.util.*;import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.*;import org.springframework.web.bind.annotation.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.transaction.PlatformTransactionManager;import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.auth.AuthAccess;import pbl6.ctsv.foundation.api.FoundationAccess;

/** Student projection for this module; authority always comes from the authenticated identity. */
@RestController @RequestMapping("/api/cong-sinh-vien/toi") @ConditionalOnProperty(name="ctsv.mghp.applications.enabled",havingValue="true")
class PortalController {
 final AuthAccess auth;final FoundationAccess access;final PortalReads reads;final TransactionTemplate tx;
 PortalController(AuthAccess auth,FoundationAccess access,PortalReads reads,PlatformTransactionManager manager){this.auth=auth;this.access=access;this.reads=reads;this.tx=new TransactionTemplate(manager);}
 long student(HttpServletRequest req){var h=Collections.list(req.getHeaders("Authorization"));if(h.size()!=1||!h.getFirst().startsWith("Bearer "))throw new IntakeProblem(401,"UNAUTHENTICATED","request");var actor=access.authorize(auth.verifyAccessToken(h.getFirst().substring(7)),false,null);if(actor.studentId()==null)throw IntakeProblem.conflict("IDENTITY_MAPPING_REQUIRED");return actor.studentId();}
 @GetMapping("/thong-tin") ResponseEntity<?> profile(HttpServletRequest req){PublicationController.query(req);return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(tx.execute(s->reads.profile(student(req))));}
 @GetMapping("/ket-qua-mghp") ResponseEntity<?> results(HttpServletRequest req){PublicationController.query(req,"semester");String semester=req.getParameter("semester");if(semester!=null&&(semester.isBlank()||semester.length()>128))throw IntakeProblem.invalid("semester");return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(tx.execute(s->reads.results(student(req),semester)));}
}
