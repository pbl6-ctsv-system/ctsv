package pbl6.ctsv.hocbong.sponsorship.notice;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.util.*;
import java.util.function.Function;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.FoundationAuthzRequestContext;
import pbl6.ctsv.hocbong.access.HocBongAccess;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.validation.HocBongRequestValidator;
import pbl6.ctsv.hocbong.web.HocBongHttp;
import static pbl6.ctsv.hocbong.sponsorship.notice.NoticeDtos.*;

@RestController @ConditionalOnProperty(name="ctsv.foundation.enabled",havingValue="true")
@RequestMapping(NoticeController.BASE)
public class NoticeController {
    public static final String BASE=HocBongHttp.MANAGEMENT_BASE+"/tai-tro";
    private final AuthAccess auth;private final HocBongAccess access;private final NoticeService service;private final HocBongHttp http;
    public NoticeController(AuthAccess auth,HocBongAccess access,NoticeService service,ObjectMapper json){this.auth=auth;this.access=access;this.service=service;http=new HocBongHttp(json);}
    private <T>T run(HttpServletRequest r,Function<HocBongAccess.Actor,T> action){return access.execute(HocBongHttp.caller(r,auth),MANAGE,a->{accept(r);return action.apply(a);});}
    static void accept(HttpServletRequest r){if(!Collections.list(r.getHeaders("Accept")).equals(List.of(MEDIA)))throw HocBongFailure.invalid("Accept");}
    static int[] page(Map<String,String[]> q){var p=HocBongRequestValidator.page(HocBongHttp.parameter(q,"page"),HocBongHttp.parameter(q,"size"));if(p[1]>50)throw HocBongFailure.invalid("size");return p;}
    static String query(Map<String,String[]> q){String v=HocBongHttp.parameter(q,"q");if(v!=null&&v.length()>200)throw HocBongFailure.invalid("q");return v==null?null:v.trim();}
    private UUID key(HttpServletRequest r){return HocBongHttp.requestId(r);}
    private long id(String v){return HocBongRequestValidator.id("id",v);}
    private String createTag(HttpServletRequest r){if(HocBongHttp.ifMatch(r)!=null)throw HocBongFailure.invalid("If-Match");return null;}
    @GetMapping("/nha-tai-tro") public ResponseEntity<?> sponsors(HttpServletRequest r){return response().body(run(r,a->{var p=page(HocBongHttp.getQuery(r,"page","size"));return service.sponsors(p[0],p[1],a);}));}
    @GetMapping("/nha-tai-tro/{id}") public ResponseEntity<?> sponsor(@PathVariable String id,HttpServletRequest r){var d=run(r,a->{HocBongHttp.getQuery(r);return service.sponsor(id(id),a);});return response().eTag(d.etag()).body(d);}
    @PostMapping("/nha-tai-tro") public ResponseEntity<?> createSponsor(HttpServletRequest r){return written(run(r,a->service.saveSponsor(null,NoticeRules.sponsor(http.body(r)),key(r),createTag(r),a)),true);}
    @PutMapping("/nha-tai-tro/{id}") public ResponseEntity<?> updateSponsor(@PathVariable String id,HttpServletRequest r){return written(run(r,a->service.saveSponsor(id(id),NoticeRules.sponsor(http.body(r)),key(r),HocBongHttp.ifMatch(r),a)),false);}
    @GetMapping("/thong-bao") public ResponseEntity<?> notices(HttpServletRequest r){return response().body(run(r,a->{var q=HocBongHttp.getQuery(r,"status","q","page","size");var p=page(q);return service.notices(NoticeRules.status(HocBongHttp.parameter(q,"status")),query(q),p[0],p[1],a);}));}
    @GetMapping("/thong-bao/{id}") public ResponseEntity<?> notice(@PathVariable String id,HttpServletRequest r){var d=run(r,a->{HocBongHttp.getQuery(r);return service.notice(id(id),a);});return response().eTag(d.etag()).body(d);}
    @PostMapping("/thong-bao") public ResponseEntity<?> createNotice(HttpServletRequest r){return written(run(r,a->service.saveNotice(null,NoticeRules.notice(http.body(r)),key(r),createTag(r),a)),true);}
    @PutMapping("/thong-bao/{id}") public ResponseEntity<?> updateNotice(@PathVariable String id,HttpServletRequest r){return written(run(r,a->service.saveNotice(id(id),NoticeRules.notice(http.body(r)),key(r),HocBongHttp.ifMatch(r),a)),false);}
    @PostMapping("/thong-bao/{id}/dang") public ResponseEntity<?> publish(@PathVariable String id,HttpServletRequest r){return visibility(id,true,r);}
    @PostMapping("/thong-bao/{id}/an") public ResponseEntity<?> hide(@PathVariable String id,HttpServletRequest r){return visibility(id,false,r);}
    private ResponseEntity<?> visibility(String id,boolean show,HttpServletRequest r){return written(run(r,a->{service.require(a,PUBLISH);NoticeRules.only(http.body(r));return service.visibility(id(id),show,key(r),HocBongHttp.ifMatch(r),a);}),false);}
    @GetMapping("/lenh/{key}") public ResponseEntity<?> lookup(@PathVariable String key,HttpServletRequest r){return response().body(run(r,a->{HocBongHttp.getQuery(r);return service.lookup(HocBongRequestValidator.requestId(key),a);}));}
    private ResponseEntity<?> written(Written w,boolean create){var r=w.receipt();String tag=r.sponsor()==null?r.notice().etag():r.sponsor().etag();String id=r.sponsor()==null?r.notice().id():r.sponsor().id();return ResponseEntity.status(create?201:200).contentType(MediaType.parseMediaType(MEDIA)).cacheControl(CacheControl.noStore()).varyBy("Accept").location(URI.create(BASE+(r.sponsor()==null?"/thong-bao/":"/nha-tai-tro/")+id)).eTag(tag).header("Idempotency-Replayed",String.valueOf(w.replayed())).body(r);}
    static ResponseEntity.BodyBuilder response(){return ResponseEntity.ok().contentType(MediaType.parseMediaType(MEDIA)).cacheControl(CacheControl.noStore()).varyBy("Accept").header("X-Content-Type-Options","nosniff");}

    @RestController @ConditionalOnProperty(name="ctsv.foundation.enabled",havingValue="true")
    @RequestMapping(HocBongHttp.BASE+"/ca-nhan/tai-tro/thong-bao")
    public static class Student {
        private final AuthAccess auth;private final HocBongAccess access;private final NoticeService service;
        public Student(AuthAccess auth,HocBongAccess access,NoticeService service){this.auth=auth;this.access=access;this.service=service;}
        private <T>T run(HttpServletRequest r,Function<HocBongAccess.Actor,T> action){
            var p=HocBongHttp.principal(r,auth);var identity=FoundationAuthzRequestContext.currentIdentity(r).orElseThrow(()->new HocBongFailure(401,"UNAUTHENTICATED"));
            if(identity.studentId()==null)throw new HocBongFailure(403,"FORBIDDEN");
            return access.execute(new HocBongAccess.Caller(p,identity),(String)null,a->{service.requireStudent(a);accept(r);return action.apply(a);});
        }
        @GetMapping public ResponseEntity<?> list(HttpServletRequest r){return response().body(run(r,a->{var q=HocBongHttp.getQuery(r,"q","page","size");var p=page(q);return service.publicList(query(q),p[0],p[1],a);}));}
        @GetMapping("/{id}") public ResponseEntity<?> one(@PathVariable String id,HttpServletRequest r){return response().body(run(r,a->{HocBongHttp.getQuery(r);return service.publicOne(HocBongRequestValidator.id("id",id),a);}));}
    }
}
