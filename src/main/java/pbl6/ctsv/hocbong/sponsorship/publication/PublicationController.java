package pbl6.ctsv.hocbong.sponsorship.publication;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.Function;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.FoundationAuthzRequestContext;
import pbl6.ctsv.hocbong.access.HocBongAccess;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.sponsorship.application.ApplicationRules;
import pbl6.ctsv.hocbong.validation.HocBongRequestValidator;
import pbl6.ctsv.hocbong.web.HocBongHttp;
import static pbl6.ctsv.hocbong.sponsorship.publication.PublicationDtos.*;

@RestController("hbttPublicationController") @ConditionalOnProperty(name="ctsv.foundation.enabled",havingValue="true")
public class PublicationController {
 public static final String BASE=HocBongHttp.MANAGEMENT_BASE+"/tai-tro/cong-bo",SELF=HocBongHttp.BASE+"/ca-nhan/tai-tro/ket-qua";
 private final PublicationService service;private final HocBongAccess access;private final AuthAccess auth;private final HocBongHttp http;
 public PublicationController(PublicationService service,HocBongAccess access,AuthAccess auth,ObjectMapper json){this.service=service;this.access=access;this.auth=auth;http=new HocBongHttp(json);}
 private HocBongAccess.Caller caller(HttpServletRequest r,boolean management){if(management)return HocBongHttp.caller(r,auth);var principal=HocBongHttp.principal(r,auth);var i=FoundationAuthzRequestContext.currentIdentity(r).orElseThrow(()->new HocBongFailure(401,"UNAUTHENTICATED"));if(i.studentId()==null)throw new HocBongFailure(403,"FORBIDDEN");return new HocBongAccess.Caller(principal,i);}
 private <T>T run(HttpServletRequest r,String permission,Function<HocBongAccess.Actor,T> action){boolean management=!r.getRequestURI().startsWith(SELF);return access.execute(caller(r,management),permission,a->{if(management)service.requireManagement(a);else service.requireStudent(a);accept(r,MEDIA);return action.apply(a);});}
 @GetMapping(BASE+"/{noticeId}") public ResponseEntity<?> status(@PathVariable String noticeId,HttpServletRequest r){var s=run(r,READ,a->{HocBongHttp.getQuery(r);return service.status(id(noticeId),a);});return response(200).eTag(s.etag()).body(s);}
 @PostMapping(BASE+"/{noticeId}") public ResponseEntity<?> publish(@PathVariable String noticeId,HttpServletRequest r){var result=run(r,PUBLISH,a->{ApplicationRules.only(http.body(r));return service.publish(id(noticeId),HocBongHttp.requestId(r),HocBongHttp.ifMatch(r),a);});return response(result.replayed()?200:201).header("Idempotency-Replayed",Boolean.toString(result.replayed())).body(result.publication());}
 @GetMapping(BASE+"/lenh/{key}") public ResponseEntity<?> lookup(@PathVariable String key,HttpServletRequest r){return response(200).body(run(r,PUBLISH,a->{HocBongHttp.getQuery(r);return service.lookup(HocBongRequestValidator.requestId(key),a);}));}
 @GetMapping(BASE+"/bao-cao") public ResponseEntity<?> report(HttpServletRequest r){return response(200).body(run(r,READ,a->{var q=HocBongHttp.getQuery(r,"academicYear","noticeId","q","page","size");var p=page(q);String notice=HocBongHttp.parameter(q,"noticeId");return service.report(HocBongHttp.parameter(q,"academicYear"),notice==null?null:id(notice),HocBongHttp.parameter(q,"q"),p[0],p[1],a);}));}
 @GetMapping(SELF) public ResponseEntity<?> own(HttpServletRequest r){return response(200).body(run(r,null,a->{var q=HocBongHttp.getQuery(r,"page","size");var p=page(q);return service.own(p[0],p[1],a);}));}
 @GetMapping({BASE+"/da-cong-bo/{id}/noi-dung",SELF+"/{id}/noi-dung"}) public ResponseEntity<byte[]> pdf(@PathVariable String id,HttpServletRequest r){boolean management=!r.getRequestURI().startsWith(SELF);var pdf=service.pdf(caller(r,management),()->{accept(r,"application/pdf");HocBongHttp.getQuery(r);return id(id);},management);return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.APPLICATION_PDF).header("X-Content-Type-Options","nosniff").header(HttpHeaders.CONTENT_DISPOSITION,ContentDisposition.attachment().filename(pdf.name(),StandardCharsets.UTF_8).build().toString()).contentLength(pdf.bytes().length).body(pdf.bytes());}
 private static int[] page(Map<String,String[]> q){var p=HocBongRequestValidator.page(HocBongHttp.parameter(q,"page"),HocBongHttp.parameter(q,"size"));if(p[1]>50)throw HocBongFailure.invalid("size");return p;}
 static long id(String value){return HocBongRequestValidator.id("id",value);}
 static void accept(HttpServletRequest r,String media){if(!Collections.list(r.getHeaders("Accept")).equals(List.of(media)))throw HocBongFailure.invalid("Accept");}
 static ResponseEntity.BodyBuilder response(int status){return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).varyBy("Accept").header("X-Content-Type-Options","nosniff").contentType(MediaType.parseMediaType(MEDIA));}
}
