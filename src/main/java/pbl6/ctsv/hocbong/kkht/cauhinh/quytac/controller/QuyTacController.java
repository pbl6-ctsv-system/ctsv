package pbl6.ctsv.hocbong.kkht.cauhinh.quytac.controller;

import pbl6.ctsv.hocbong.access.HocBongAccess;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.cauhinh.quytac.service.QuyTacService;
import pbl6.ctsv.hocbong.kkht.cauhinh.quytac.validation.QuyTacValidator;
import pbl6.ctsv.hocbong.validation.HocBongRequestValidator;
import pbl6.ctsv.hocbong.web.HocBongHttp;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import pbl6.ctsv.auth.AuthAccess;

@RestController @RequestMapping({QuyTacController.BASE,HocBongHttp.MANAGEMENT_BASE+"/kkht/phien-quy-tac"})
@ConditionalOnProperty(name="ctsv.foundation.enabled",havingValue="true")
public class QuyTacController {
    public static final String BASE="/api/ctsv/hoc-bong/kkht/phien-quy-tac";
    private final AuthAccess auth;
    private final HocBongAccess access;
    private final QuyTacService service;
    private final HocBongHttp http;
    public QuyTacController(AuthAccess auth,HocBongAccess access,QuyTacService service,ObjectMapper json) { this.auth=auth;this.access=access;this.service=service;this.http=new HocBongHttp(json); }
    @GetMapping ResponseEntity<?> list(HttpServletRequest request) {
        var body=access.executeConsistentRead(HocBongHttp.caller(request,auth),actor->{
            var query=HocBongHttp.getQuery(request,"page","size","formatVersion");
            String raw=HocBongHttp.parameter(query,"formatVersion");
            if(raw!=null&&!java.util.Set.of("1","2").contains(raw))throw pbl6.ctsv.hocbong.exception.HocBongFailure.invalid("formatVersion");
            int format=raw==null?2:Integer.parseInt(raw);
            return service.list(format,HocBongRequestValidator.page(HocBongHttp.parameter(query,"page"),HocBongHttp.parameter(query,"size")));
        });
        return response(HttpStatus.OK).body(body);
    }
    @GetMapping("/{id}") ResponseEntity<?> get(@PathVariable("id") String id,HttpServletRequest request) {
        var view=access.executeConsistentRead(HocBongHttp.caller(request,auth),actor->{HocBongHttp.getQuery(request);return service.get(HocBongRequestValidator.id("id",id));});
        return response(HttpStatus.OK).eTag(view.etag()).body(view.body());
    }
    @PostMapping ResponseEntity<?> create(HttpServletRequest request) {
        var view=access.execute(HocBongHttp.caller(request,auth),pbl6.ctsv.hocbong.access.QuyenHocBong.CONFIG,actor->{HocBongHttp.ifMatch(request);return service.tao(QuyTacValidator.command(http.body(request)),actor);});
        return response(HttpStatus.CREATED).location(URI.create(BASE+"/"+view.body().id())).eTag(view.etag()).body(view.body());
    }
    @PutMapping("/{id}") ResponseEntity<?> update(@PathVariable("id") String id,HttpServletRequest request) {
        var view=access.execute(HocBongHttp.caller(request,auth),pbl6.ctsv.hocbong.access.QuyenHocBong.CONFIG,actor->service.capNhat(HocBongRequestValidator.id("id",id),QuyTacValidator.command(http.body(request)),HocBongHttp.ifMatch(request),actor));
        return response(HttpStatus.OK).eTag(view.etag()).body(view.body());
    }
    private static ResponseEntity.BodyBuilder response(HttpStatus status) { return ResponseEntity.status(status).cacheControl(CacheControl.noStore()); }
}
