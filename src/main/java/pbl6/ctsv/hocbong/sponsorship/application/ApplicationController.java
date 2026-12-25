package pbl6.ctsv.hocbong.sponsorship.application;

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
import static pbl6.ctsv.hocbong.sponsorship.application.ApplicationDtos.*;

@RestController("hbttApplicationController") @ConditionalOnProperty(name="ctsv.foundation.enabled",havingValue="true")
@RequestMapping(ApplicationController.BASE)
public class ApplicationController {
    public static final String BASE=HocBongHttp.BASE+"/ca-nhan/tai-tro";
    private final AuthAccess auth;private final HocBongAccess access;private final ApplicationService service;private final HocBongHttp http;
    public ApplicationController(AuthAccess auth,HocBongAccess access,ApplicationService service,ObjectMapper json){this.auth=auth;this.access=access;this.service=service;this.http=new HocBongHttp(json);}
    private <T>T run(HttpServletRequest r,boolean write,Function<HocBongAccess.Actor,T> action){
        var p=HocBongHttp.principal(r,auth);var identity=FoundationAuthzRequestContext.currentIdentity(r).orElseThrow(()->new HocBongFailure(401,"UNAUTHENTICATED"));
        if(identity.studentId()==null)throw new HocBongFailure(403,"FORBIDDEN");
        return access.execute(new HocBongAccess.Caller(p,identity),(String)null,a->{service.require(a,write);accept(r,MEDIA);return action.apply(a);});
    }
    static void accept(HttpServletRequest r,String media){if(!Collections.list(r.getHeaders("Accept")).equals(List.of(media)))throw HocBongFailure.invalid("Accept");}
    @GetMapping("/ho-so") public ResponseEntity<?> list(HttpServletRequest r){return response().body(run(r,false,a->{var q=HocBongHttp.getQuery(r,"page","size");var p=HocBongRequestValidator.page(HocBongHttp.parameter(q,"page"),HocBongHttp.parameter(q,"size"));if(p[1]>50)throw HocBongFailure.invalid("size");return service.list(p[0],p[1],a);}));}
    @GetMapping("/ho-so/{id}") public ResponseEntity<?> get(@PathVariable String id,HttpServletRequest r){var d=run(r,false,a->{HocBongHttp.getQuery(r);return service.get(HocBongRequestValidator.id("id",id),a);});return response().eTag(d.etag()).body(d);}
    @GetMapping("/ho-so/theo-thong-bao/{id}") public ResponseEntity<?> byNotice(@PathVariable String id,HttpServletRequest r){var d=run(r,false,a->{HocBongHttp.getQuery(r);return service.byNotice(HocBongRequestValidator.id("id",id),a);});return response().eTag(d.etag()).body(d);}
    @GetMapping("/ho-so/lenh/{key}") public ResponseEntity<?> lookup(@PathVariable String key,HttpServletRequest r){return response().body(run(r,true,a->{HocBongHttp.getQuery(r);return service.lookup(HocBongRequestValidator.requestId(key),a);}));}
    @PostMapping("/thong-bao/{id}/nop-ho-so") public ResponseEntity<?> submit(@PathVariable String id,HttpServletRequest r){return written(run(r,true,a->{if(HocBongHttp.ifMatch(r)!=null)throw HocBongFailure.invalid("If-Match");return service.submit(HocBongRequestValidator.id("id",id),ApplicationRules.submit(http.body(r)),HocBongHttp.requestId(r),a);}),201);}
    @PostMapping("/ho-so/{id}/rut") public ResponseEntity<?> withdraw(@PathVariable String id,HttpServletRequest r){return written(run(r,true,a->service.withdraw(HocBongRequestValidator.id("id",id),ApplicationRules.reason(http.body(r)),HocBongHttp.requestId(r),HocBongHttp.ifMatch(r),a)),200);}
    private ResponseEntity<?> written(Written w,int status){return ResponseEntity.status(status).contentType(MediaType.parseMediaType(MEDIA)).cacheControl(CacheControl.noStore()).varyBy("Accept").location(URI.create(BASE+"/ho-so/"+w.detail().id())).eTag(w.detail().etag()).header("Idempotency-Replayed",Boolean.toString(w.replayed())).body(w.detail());}
    static ResponseEntity.BodyBuilder response(){return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.parseMediaType(MEDIA)).varyBy("Accept");}
}
