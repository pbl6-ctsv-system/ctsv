package pbl6.ctsv.mghp.application;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.*;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.net.URI;
import java.util.*;
import org.springframework.http.*;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.FoundationAccess;
import static pbl6.ctsv.mghp.application.IntakeRules.*;
import static pbl6.ctsv.mghp.application.IntakeProblem.invalid;

@RestController @RequestMapping("/api/ctsv/mghp")
@ConditionalOnProperty(name="ctsv.mghp.applications.enabled",havingValue="true")
class ReviewContinuationController {
 final AuthAccess auth;final FoundationAccess access;final ReviewContinuationService continuation;
 final TransactionTemplate tx;final ObjectMapper json;
 ReviewContinuationController(AuthAccess auth,FoundationAccess access,ReviewContinuationService continuation,PlatformTransactionManager manager,ObjectMapper json){
  this.auth=auth;this.access=access;this.continuation=continuation;this.tx=new TransactionTemplate(manager);
  this.json=json.copy().enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION).enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
 }
 FoundationAccess.Identity actor(HttpServletRequest r){
  var h=Collections.list(r.getHeaders("Authorization"));
  if(h.size()!=1||!h.getFirst().startsWith("Bearer "))throw new IntakeProblem(401,"UNAUTHENTICATED","request");
  var identity=access.authorize(auth.verifyAccessToken(h.getFirst().substring(7)),true,"mghp_chuyen_vien");
  return new FoundationAccess.Identity(identity.userId(),null,identity.principal());
 }
 JsonNode body(HttpServletRequest r)throws IOException{
  try{if(r.getContentType()==null||!MediaType.APPLICATION_JSON.includes(MediaType.parseMediaType(r.getContentType())))throw new IntakeProblem(415,"UNSUPPORTED_MEDIA_TYPE","body");}
  catch(InvalidMediaTypeException e){throw new IntakeProblem(415,"UNSUPPORTED_MEDIA_TYPE","body");}
  if(r.getHeader("Content-Encoding")!=null&&!"identity".equalsIgnoreCase(r.getHeader("Content-Encoding")))throw new IntakeProblem(415,"UNSUPPORTED_MEDIA_TYPE","body");
  byte[] bytes=r.getInputStream().readNBytes(1048577);if(bytes.length>1048576)throw new IntakeProblem(413,"PAYLOAD_TOO_LARGE","body");
  try{return json.readTree(java.nio.charset.StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString());}
  catch(com.fasterxml.jackson.core.JsonProcessingException|java.nio.charset.CharacterCodingException e){throw invalid("body");}
 }
 void query(HttpServletRequest r,String...allowed){
  for(var e:r.getParameterMap().entrySet())if(!List.of(allowed).contains(e.getKey())||e.getValue().length!=1)throw invalid("query");
  if("GET".equals(r.getMethod())&&(r.getContentLengthLong()>0||r.getHeader("Transfer-Encoding")!=null))throw invalid("body");
 }
 int page(HttpServletRequest r){return IntakeRules.page(r.getParameter("page"),"page",0,0,Integer.MAX_VALUE);}
 int size(HttpServletRequest r){return IntakeRules.page(r.getParameter("size"),"size",20,1,100);}
 ResponseEntity<?> reply(ApplicationReads.Detail d,int status,boolean location){var b=ResponseEntity.status(status).cacheControl(CacheControl.noStore()).eTag(d.tag());if(location)b.location(URI.create("/api/ctsv/mghp/phien-ban-quyet-dinh/"+d.body().get("id")));return b.body(d.body());}
 @GetMapping("/dot-xet/{round}/ho-so-cho-xet-tiep") ResponseEntity<?> eligible(@PathVariable String round,HttpServletRequest h){query(h,"q","policyCode","page","size");return reply(tx.execute(s->{actor(h);return continuation.eligible(id(round,"round"),textQuery(h,"q",128),textQuery(h,"policyCode",128),page(h),size(h));}),200,false);}
 String textQuery(HttpServletRequest h,String key,int max){var value=h.getParameter(key);if(value!=null&&value.length()>max)throw invalid(key);return value;}
 @PostMapping("/dot-xet/{round}/tiep-nhan-xet-tiep") ResponseEntity<?> receive(@PathVariable String round,HttpServletRequest h)throws IOException{query(h);var body=body(h);var result=tx.execute(s->continuation.receive(actor(h),id(round,"round"),body,h.getHeader("If-Match")));return ResponseEntity.status(result.replay()?200:201).cacheControl(CacheControl.noStore()).body(result.body());}
 @GetMapping("/ho-so/{root}/lich-su-xet-tiep") ResponseEntity<?> history(@PathVariable String root,HttpServletRequest h){query(h);return reply(tx.execute(s->{FoundationAccess.Identity identity;try{identity=actor(h);}catch(FoundationAccess.Failure f){if(f.status()!=403)throw f;var token=Collections.list(h.getHeaders("Authorization"));if(token.size()!=1||!token.getFirst().startsWith("Bearer "))throw new IntakeProblem(401,"UNAUTHENTICATED","request");identity=access.authorize(auth.verifyAccessToken(token.getFirst().substring(7)),true,null);if(identity.studentId()==null)throw new IntakeProblem(403,"FORBIDDEN","request");}return continuation.history(identity,id(root,"root"));}),200,false);}
}
