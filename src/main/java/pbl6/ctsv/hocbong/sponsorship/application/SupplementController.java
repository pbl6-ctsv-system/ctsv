package pbl6.ctsv.hocbong.sponsorship.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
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
import static pbl6.ctsv.hocbong.sponsorship.application.SupplementDtos.*;

@RestController("hbttSupplementController") @ConditionalOnProperty(name="ctsv.foundation.enabled",havingValue="true")
public class SupplementController {
    public static final String MANAGEMENT=HocBongHttp.MANAGEMENT_BASE+"/tai-tro",PERSONAL=ApplicationController.BASE;
    private final AuthAccess auth;private final HocBongAccess access;private final SupplementService service;private final HocBongHttp http;
    public SupplementController(AuthAccess auth,HocBongAccess access,SupplementService service,ObjectMapper json){this.auth=auth;this.access=access;this.service=service;http=new HocBongHttp(json);}
    private boolean management(HttpServletRequest r){return r.getRequestURI().startsWith(MANAGEMENT+"/");}
    private <T>T run(HttpServletRequest r,boolean write,Function<HocBongAccess.Actor,T> action){
        boolean m=management(r);HocBongAccess.Caller caller;
        if(m)caller=HocBongHttp.caller(r,auth);
        else{var p=HocBongHttp.principal(r,auth);var identity=FoundationAuthzRequestContext.currentIdentity(r).orElseThrow(()->new HocBongFailure(401,"UNAUTHENTICATED"));if(identity.studentId()==null)throw new HocBongFailure(403,"FORBIDDEN");caller=new HocBongAccess.Caller(p,identity);}
        return access.execute(caller,m?MANAGE:null,a->{service.require(a,m,write);ApplicationController.accept(r,MEDIA);return action.apply(a);});
    }
    @GetMapping(MANAGEMENT+"/ho-so") public ResponseEntity<?> list(HttpServletRequest r){return response().body(run(r,false,a->{var q=HocBongHttp.getQuery(r,"q","noticeId","page","size");var page=HocBongRequestValidator.sponsoredPage(HocBongHttp.parameter(q,"page"),HocBongHttp.parameter(q,"size"));String search=HocBongHttp.parameter(q,"q");if(search!=null&&search.length()>200)throw HocBongFailure.invalid("q");String notice=HocBongHttp.parameter(q,"noticeId");return service.list(search==null?null:search.trim(),notice==null?null:id(notice),page[0],page[1],a);}));}
    @GetMapping(MANAGEMENT+"/ho-so/danh-muc-hoc-bong") public ResponseEntity<?> scholarships(HttpServletRequest r){return response().body(run(r,false,a->{var q=HocBongHttp.getQuery(r,"page","size","academicYear");var page=HocBongRequestValidator.sponsoredPage(HocBongHttp.parameter(q,"page"),HocBongHttp.parameter(q,"size"));return service.scholarships(page[0],page[1],pbl6.ctsv.hocbong.web.HocBongListFilters.year(HocBongHttp.parameter(q,"academicYear")),a);}));}
    @GetMapping({MANAGEMENT+"/ho-so/{id}/bo-sung",PERSONAL+"/ho-so/{id}/bo-sung"}) public ResponseEntity<?> get(@PathVariable String id,HttpServletRequest r){var v=run(r,false,a->{HocBongHttp.getQuery(r);return service.get(id(id),a,management(r));});return response().eTag(v.application().etag()).body(v);}
    @GetMapping({MANAGEMENT+"/ho-so/{id}/doi-chieu",PERSONAL+"/ho-so/{id}/doi-chieu"}) public ResponseEntity<?> context(@PathVariable String id,HttpServletRequest r){return response().body(run(r,false,a->{HocBongHttp.getQuery(r);return service.context(id(id),a,management(r));}));}
    @GetMapping({MANAGEMENT+"/ho-so/{id}/lan-nop/{number}",PERSONAL+"/ho-so/{id}/lan-nop/{number}"}) public ResponseEntity<?> snapshot(@PathVariable String id,@PathVariable String number,HttpServletRequest r){return response().body(run(r,false,a->{HocBongHttp.getQuery(r);long n=HocBongRequestValidator.id("number",number);if(n>Integer.MAX_VALUE)throw HocBongFailure.invalid("number");return service.snapshot(id(id),(int)n,a,management(r));}));}
    @GetMapping({MANAGEMENT+"/ho-so/lenh-bo-sung/{key}",PERSONAL+"/ho-so/lenh-bo-sung/{key}"}) public ResponseEntity<?> lookup(@PathVariable String key,HttpServletRequest r){return response().body(run(r,true,a->{HocBongHttp.getQuery(r);return service.lookup(HocBongRequestValidator.requestId(key),a,management(r));}));}
    @PostMapping(MANAGEMENT+"/ho-so/{id}/yeu-cau-bo-sung") public ResponseEntity<?> request(@PathVariable String id,HttpServletRequest r){return written(run(r,true,a->service.request(id(id),SupplementRules.request(http.body(r)),HocBongHttp.requestId(r),HocBongHttp.ifMatch(r),a)),r);}
    @PostMapping(PERSONAL+"/ho-so/{id}/yeu-cau-bo-sung/{requestId}/nop") public ResponseEntity<?> supplement(@PathVariable String id,@PathVariable String requestId,HttpServletRequest r){return written(run(r,true,a->service.supplement(id(id),id(requestId),ApplicationRules.submit(http.body(r)),HocBongHttp.requestId(r),HocBongHttp.ifMatch(r),a)),r);}
    private ResponseEntity<?> written(Written v,HttpServletRequest r){return ResponseEntity.status(v.replayed()?200:201).contentType(MediaType.parseMediaType(MEDIA)).cacheControl(CacheControl.noStore()).varyBy("Accept").eTag(v.workspace().application().etag()).header("Idempotency-Replayed",Boolean.toString(v.replayed())).body(v.workspace());}
    private static long id(String v){return HocBongRequestValidator.id("id",v);}
    private static ResponseEntity.BodyBuilder response(){return ResponseEntity.ok().contentType(MediaType.parseMediaType(MEDIA)).cacheControl(CacheControl.noStore()).varyBy("Accept");}
}
