package pbl6.ctsv.mghp.application;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.*;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import pbl6.ctsv.auth.AuthAccess;

@RestController @RequestMapping("/api/ctsv/mghp/{mghpArea:quan-ly|ca-nhan}/truy-linh")
@ConditionalOnProperty(name="ctsv.mghp.applications.enabled",havingValue="true")
class BackpayController {
 final AuthAccess auth;final BackpayService service;final BackpayExportService exports;final ObjectMapper json;
 BackpayController(AuthAccess auth,BackpayService service,BackpayExportService exports,ObjectMapper json){this.auth=auth;this.service=service;this.exports=exports;this.json=json.copy().enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION).enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);}
 AuthAccess.Principal principal(HttpServletRequest r){var h=Collections.list(r.getHeaders("Authorization"));if(h.size()!=1||!h.getFirst().startsWith("Bearer ")||h.getFirst().length()<8)throw new IntakeProblem(401,"UNAUTHENTICATED","request");return auth.verifyAccessToken(h.getFirst().substring(7));}
 void query(HttpServletRequest r,String...allowed){PublicationController.query(r,allowed);}
 int page(HttpServletRequest r){return IntakeRules.page(r.getParameter("page"),"page",0,0,100000);}
 int size(HttpServletRequest r){return IntakeRules.page(r.getParameter("size"),"size",20,1,100);}
 String search(HttpServletRequest r){String q=r.getParameter("q");if(q!=null&&q.length()>128)throw IntakeProblem.invalid("q");return q;}
 JsonNode body(HttpServletRequest r)throws IOException{
  try{var type=r.getContentType()==null?null:MediaType.parseMediaType(r.getContentType());if(type==null||!MediaType.APPLICATION_JSON.includes(type)||type.getCharset()!=null&&!StandardCharsets.UTF_8.equals(type.getCharset()))throw new IntakeProblem(415,"UNSUPPORTED_MEDIA_TYPE","body");}catch(InvalidMediaTypeException e){throw new IntakeProblem(415,"UNSUPPORTED_MEDIA_TYPE","body");}
  if(r.getHeader("Content-Encoding")!=null&&!r.getHeader("Content-Encoding").equalsIgnoreCase("identity"))throw new IntakeProblem(415,"UNSUPPORTED_MEDIA_TYPE","body");var bytes=r.getInputStream().readNBytes(1048577);if(bytes.length>1048576)throw new IntakeProblem(413,"PAYLOAD_TOO_LARGE","body");try{var node=json.readTree(StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString());if(node==null||!node.isObject())throw IntakeProblem.invalid("body");return node;}catch(com.fasterxml.jackson.core.JsonProcessingException|java.nio.charset.CharacterCodingException e){throw IntakeProblem.invalid("body");}
 }
 ResponseEntity<?> ok(Object body){return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);}
 ResponseEntity<?> detail(BackpayReads.Context c){return ResponseEntity.ok().cacheControl(CacheControl.noStore()).eTag(c.tag()).body(c.body());}
 @GetMapping("/dot-xet") ResponseEntity<?> rounds(HttpServletRequest r){query(r,"q","page","size");return ok(service.rounds(principal(r),search(r),page(r),size(r)));}
 @GetMapping("/dot-xet/{round}/de-xuat") ResponseEntity<?> suggestions(@PathVariable String round,HttpServletRequest r){query(r,"q","page","size");return ok(service.suggestions(principal(r),IntakeRules.id(round,"roundId"),search(r),page(r),size(r)));}
 @GetMapping("/dot-xet/{round}/sinh-vien/{student}") ResponseEntity<?> student(@PathVariable String round,@PathVariable String student,HttpServletRequest r){query(r);return detail(service.detail(principal(r),IntakeRules.id(round,"roundId"),IntakeRules.id(student,"studentId")));}
 @PutMapping("/dot-xet/{round}/sinh-vien/{student}/xac-nhan") ResponseEntity<?> confirm(@PathVariable String round,@PathVariable String student,HttpServletRequest r)throws IOException{query(r);var p=principal(r);if(Collections.list(r.getHeaders("If-Match")).size()>1)throw IntakeProblem.invalid("If-Match");return detail(service.confirm(p,IntakeRules.id(round,"roundId"),IntakeRules.id(student,"studentId"),body(r),r.getHeader("If-Match")));}
 @GetMapping("/dot-xet/{round}/xac-nhan") ResponseEntity<?> confirmations(@PathVariable String round,HttpServletRequest r){query(r,"q","page","size");return ok(service.confirmations(principal(r),IntakeRules.id(round,"roundId"),search(r),page(r),size(r)));}
 @GetMapping("/dot-xet/{round}/lan-xuat") ResponseEntity<?> listExports(@PathVariable String round,HttpServletRequest r){query(r,"page","size");return ok(exports.list(principal(r),IntakeRules.id(round,"roundId"),page(r),size(r)));}
 @PostMapping("/dot-xet/{round}/lan-xuat") ResponseEntity<?> createExport(@PathVariable String round,HttpServletRequest r)throws IOException{query(r);var p=principal(r);var e=exports.create(p,IntakeRules.id(round,"roundId"),body(r));return ResponseEntity.status(e.created()?201:200).cacheControl(CacheControl.noStore()).body(e.body());}
 @GetMapping("/lan-xuat/{id}/tep") ResponseEntity<?> file(@PathVariable String id,HttpServletRequest r){query(r);var file=exports.download(principal(r),IntakeRules.id(id,"exportId"));return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")).header(HttpHeaders.CONTENT_DISPOSITION,ContentDisposition.attachment().filename(file.filename(),StandardCharsets.UTF_8).build().toString()).body(file.bytes());}
}
