package pbl6.ctsv.mghp.application;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.*;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.*;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.FoundationAccess;
import static pbl6.ctsv.mghp.application.IntakeRules.*;
import static pbl6.ctsv.mghp.application.IntakeProblem.invalid;

@RestController @RequestMapping("/api/ctsv/mghp")
@ConditionalOnProperty(name="ctsv.mghp.applications.enabled",havingValue="true")
class EvidenceLifecycleController {
 final AuthAccess auth;final FoundationAccess access;final EvidenceContextService contexts;
 final EvidenceExistingPaperService existingPaper;final EvidenceRequestService requests;final EvidenceResponseWriter responses;final EvidenceVerificationService verification;final EvidenceObligationService obligations;final EvidenceDashboard dashboard;final TransactionTemplate tx;final ObjectMapper json;
 EvidenceLifecycleController(AuthAccess auth,FoundationAccess access,EvidenceContextService contexts,EvidenceRequestService requests,EvidenceResponseWriter responses,EvidenceVerificationService verification,EvidenceObligationService obligations,EvidenceExistingPaperService existingPaper,EvidenceDashboard dashboard,PlatformTransactionManager manager,ObjectMapper json){
  this.existingPaper=existingPaper;this.auth=auth;this.access=access;this.contexts=contexts;this.requests=requests;this.responses=responses;this.verification=verification;this.obligations=obligations;this.dashboard=dashboard;tx=new TransactionTemplate(manager);
  this.json=json.copy().enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION).enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
 }
 @GetMapping("/minh-chung/nghia-vu") ResponseEntity<?> list(HttpServletRequest h){var p=principal(h);query(h,"q","semesterId","policyCode","typeId","state","due","page","size");var params=new HashMap<String,String>();h.getParameterMap().forEach((k,v)->params.put(k,v[0]));return ok(tx.execute(s->{staff(p);return dashboard.list(params);}));}
 @GetMapping("/minh-chung/tuy-chon") ResponseEntity<?> options(HttpServletRequest h){var p=principal(h);query(h,"q","applicationId");return ok(tx.execute(s->{staff(p);return dashboard.options(h.getParameter("q"),h.getParameter("applicationId")==null?null:id(h.getParameter("applicationId"),"applicationId"));}));}
 @GetMapping("/minh-chung/yeu-cau") ResponseEntity<?> requestList(HttpServletRequest h){var p=principal(h);query(h,"q","semesterId","state","page","size");var params=new HashMap<String,String>();h.getParameterMap().forEach((k,v)->params.put(k,v[0]));return ok(tx.execute(s->{staff(p);return dashboard.requests(params);}));}
 @GetMapping("/toi/minh-chung") ResponseEntity<?> own(HttpServletRequest h){var p=principal(h);query(h,"page","size");return ok(tx.execute(s->{var a=student(p);return dashboard.own(a.studentId(),page(h.getParameter("page"),"page",0,0,1000000),page(h.getParameter("size"),"size",20,1,100));}));}
 @PostMapping("/ho-so/{root}/ngu-canh-minh-chung") ResponseEntity<?> create(@PathVariable String root,HttpServletRequest h)throws IOException{var p=principal(h);var n=body(h);return tagged(tx.execute(s->contexts.create(staff(p),id(root,"root"),n,h.getHeader("If-Match"))),201);}
 @GetMapping("/ngu-canh-minh-chung/{context}") ResponseEntity<?> context(@PathVariable String context,HttpServletRequest h){var p=principal(h);query(h);return tagged(tx.execute(s->contexts.get(actor(p),id(context,"context"))),200);}
 @PutMapping("/ngu-canh-minh-chung/{context}/dot-xet") ResponseEntity<?> attach(@PathVariable String context,HttpServletRequest h)throws IOException{var p=principal(h);var n=body(h);return tagged(tx.execute(s->contexts.attach(staff(p),id(context,"context"),n,h.getHeader("If-Match"))),200);}
 @PostMapping("/ngu-canh-minh-chung/{context}/nghia-vu") ResponseEntity<?> addDuty(@PathVariable String context,HttpServletRequest h)throws IOException{var p=principal(h);var n=body(h);return tagged(tx.execute(s->contexts.addDuty(staff(p),id(context,"context"),n,h.getHeader("If-Match"))),201);}
 @GetMapping("/minh-chung/nghia-vu/{duty}") ResponseEntity<?> duty(@PathVariable String duty,HttpServletRequest h){var p=principal(h);query(h);return tagged(tx.execute(s->contexts.duty(actor(p),id(duty,"duty"))),200);}
 @PostMapping("/ngu-canh-minh-chung/{context}/yeu-cau") ResponseEntity<?> issue(@PathVariable String context,HttpServletRequest h)throws IOException{var p=principal(h);var n=body(h);return accepted(tx.execute(s->requests.create(staff(p),id(context,"context"),n,h.getHeader("If-Match"))));}
 @GetMapping("/minh-chung/yeu-cau/{request}") ResponseEntity<?> request(@PathVariable String request,HttpServletRequest h){var p=principal(h);query(h);return tagged(tx.execute(s->requests.get(actor(p),id(request,"request"))),200);}
 @PutMapping("/minh-chung/yeu-cau/{request}/noi-dung") ResponseEntity<?> edit(@PathVariable String request,HttpServletRequest h)throws IOException{var p=principal(h);var n=body(h);return tagged(tx.execute(s->requests.edit(staff(p),id(request,"request"),n,h.getHeader("If-Match"))),200);}
 @PutMapping("/minh-chung/yeu-cau/{request}/han-nop") ResponseEntity<?> extend(@PathVariable String request,HttpServletRequest h)throws IOException{var p=principal(h);var n=body(h);return tagged(tx.execute(s->requests.extend(staff(p),id(request,"request"),n,h.getHeader("If-Match"))),200);}
 @PostMapping("/minh-chung/yeu-cau/{request}/hoan-tat") ResponseEntity<?> complete(@PathVariable String request,HttpServletRequest h)throws IOException{return close(request,h,false);}
 @PostMapping("/minh-chung/yeu-cau/{request}/huy") ResponseEntity<?> cancel(@PathVariable String request,HttpServletRequest h)throws IOException{return close(request,h,true);}
 @PostMapping("/minh-chung/yeu-cau/{request}/phan-hoi") ResponseEntity<?> respond(@PathVariable String request,HttpServletRequest h)throws IOException{var p=principal(h);var n=body(h);return accepted(tx.execute(s->responses.respond(student(p),id(request,"request"),n,h.getHeader("If-Match"))));}
 @PostMapping("/minh-chung/muc/{item}/kiem-tra") ResponseEntity<?> check(@PathVariable String item,HttpServletRequest h)throws IOException{var p=principal(h);var n=body(h);return tagged(tx.execute(s->verification.check(staff(p),id(item,"item"),n,h.getHeader("If-Match"))),201);}
 @PostMapping("/minh-chung/muc/{item}/xac-nhan") ResponseEntity<?> confirm(@PathVariable String item,HttpServletRequest h)throws IOException{var p=principal(h);var n=body(h);return tagged(tx.execute(s->verification.confirm(staff(p),id(item,"item"),n,h.getHeader("If-Match"))),201);}
 @PutMapping("/minh-chung/nghia-vu/{duty}/ghi-chu") ResponseEntity<?> note(@PathVariable String duty,HttpServletRequest h)throws IOException{var p=principal(h);var n=body(h);return tagged(tx.execute(s->obligations.note(staff(p),id(duty,"duty"),n,h.getHeader("If-Match"))),200);}
 @PutMapping("/minh-chung/nghia-vu/{duty}/tai-su-dung") ResponseEntity<?> reuse(@PathVariable String duty,HttpServletRequest h)throws IOException{var p=principal(h);var n=body(h);return tagged(tx.execute(s->obligations.reuse(staff(p),id(duty,"duty"),n,h.getHeader("If-Match"))),200);}
 @PostMapping("/minh-chung/ra-soat") ResponseEntity<?> scan(HttpServletRequest h)throws IOException{var p=principal(h);var n=body(h);return ok(tx.execute(s->obligations.scan(staff(p),n)));}
 ResponseEntity<?> close(String id,HttpServletRequest h,boolean cancel)throws IOException{var p=principal(h);var n=body(h);return tagged(tx.execute(s->requests.close(staff(p),id(id,"request"),n,h.getHeader("If-Match"),cancel)),200);}
 @PostMapping("/minh-chung/nghia-vu/{duty}/xac-nhan-giay-cu") ResponseEntity<?> existing(@PathVariable String duty,HttpServletRequest h)throws IOException{var p=principal(h);var n=body(h);return tagged(tx.execute(s->existingPaper.confirm(staff(p),id(duty,"duty"),n,h.getHeader("If-Match"))),201);}
 FoundationAccess.Identity actor(AuthAccess.Principal p){try{return staff(p);}catch(FoundationAccess.Failure f){if(f.status()!=403)throw f;return student(p);}}
 FoundationAccess.Identity staff(AuthAccess.Principal p){var a=access.authorize(p,true,"mghp_chuyen_vien");return new FoundationAccess.Identity(a.userId(),null,a.principal());}
 FoundationAccess.Identity student(AuthAccess.Principal p){var a=access.authorize(p,true,null);if(a.studentId()==null)throw new IntakeProblem(403,"FORBIDDEN","request");return a;}
 AuthAccess.Principal principal(HttpServletRequest h){var v=Collections.list(h.getHeaders("Authorization"));if(v.size()!=1||!v.getFirst().startsWith("Bearer "))throw new IntakeProblem(401,"UNAUTHENTICATED","request");return auth.verifyAccessToken(v.getFirst().substring(7));}
 void query(HttpServletRequest h,String...keys){var allow=Set.of(keys);for(var p:h.getParameterMap().entrySet())if(!allow.contains(p.getKey())||p.getValue().length!=1)throw invalid("query");if(h.getContentLengthLong()>0||h.getHeader("Transfer-Encoding")!=null)throw invalid("body");}
 JsonNode body(HttpServletRequest h)throws IOException{
  if(h.getQueryString()!=null)throw invalid("query");try{if(h.getContentType()==null||!MediaType.APPLICATION_JSON.includes(MediaType.parseMediaType(h.getContentType())))throw new IntakeProblem(415,"UNSUPPORTED_MEDIA_TYPE","body");}catch(InvalidMediaTypeException e){throw new IntakeProblem(415,"UNSUPPORTED_MEDIA_TYPE","body");}
  if(h.getHeader("Content-Encoding")!=null&&!"identity".equalsIgnoreCase(h.getHeader("Content-Encoding")))throw new IntakeProblem(415,"UNSUPPORTED_MEDIA_TYPE","body");
  byte[] b=h.getInputStream().readNBytes(1_048_577);if(b.length>1_048_576)throw new IntakeProblem(413,"PAYLOAD_TOO_LARGE","body");try{return json.readTree(java.nio.charset.StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(b)).toString());}catch(com.fasterxml.jackson.core.JsonProcessingException|java.nio.charset.CharacterCodingException e){throw invalid("body");}
 }
 ResponseEntity<?> tagged(ApplicationReads.Detail d,int status){return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).eTag(d.tag()).body(d.body());}
 ResponseEntity<?> accepted(EvidenceRequestService.Accepted a){return tagged(a.detail(),a.replay()?200:201);}
 ResponseEntity<?> ok(Object body){return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);}
}
