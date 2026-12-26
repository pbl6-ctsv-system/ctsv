package pbl6.ctsv.hocbong.kkht.kysobienban;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.validation.HocBongRequestValidator;
import pbl6.ctsv.hocbong.web.HocBongHttp;

@RestController @ConditionalOnProperty(name="ctsv.foundation.enabled",havingValue="true")
@RequestMapping({HocBongHttp.MANAGEMENT_BASE+"/kkht/ky-bien-ban",HocBongHttp.BASE+"/kkht/ky-bien-ban"})
public class KyBienBanController {
    private final KyBienBanService service;
    private final AuthAccess auth;
    private final HocBongHttp http;
    private final String media;
    private final int stepCount;
    @org.springframework.beans.factory.annotation.Autowired
    public KyBienBanController(KyBienBanService service,AuthAccess auth,ObjectMapper json) { this(service,auth,json,KyBienBanDtos.MEDIA,3); }
    protected KyBienBanController(KyBienBanService service,AuthAccess auth,ObjectMapper json,String media,int stepCount) { this.service=service;this.auth=auth;http=new HocBongHttp(json);this.media=media;this.stepCount=stepCount; }
    @GetMapping public ResponseEntity<?> list(HttpServletRequest r) {
        return response(200).body(service.listFiltered(HocBongHttp.caller(r,auth),()->{accept(r);var q=HocBongHttp.getQuery(r,"page","size","academicYear","state");var page=HocBongRequestValidator.page(HocBongHttp.parameter(q,"page"),HocBongHttp.parameter(q,"size"));return new SigningListQuery(page[0],page[1],HocBongHttp.parameter(q,"academicYear"),HocBongHttp.parameter(q,"state"));}));
    }
    @GetMapping("/{reviewId}") public ResponseEntity<?> read(@PathVariable String reviewId,HttpServletRequest r) {
        var v=service.read(HocBongHttp.caller(r,auth),()->{accept(r);HocBongHttp.getQuery(r);return id("reviewId",reviewId);});return detail(200,v);
    }
    @GetMapping("/lenh/{requestId}") public ResponseEntity<?> receipt(@PathVariable String requestId,HttpServletRequest r) {
        return response(200).body(service.receipt(HocBongHttp.caller(r,auth),()->{accept(r);HocBongHttp.getQuery(r);return HocBongRequestValidator.requestId(requestId);}));
    }
    @PostMapping("/{reviewId}/chuan-bi") public ResponseEntity<?> prepare(@PathVariable String reviewId,HttpServletRequest r) {
        var v=service.prepare(HocBongHttp.caller(r,auth),()->{accept(r);KyBienBanDtos.empty(http.body(r));return new KyBienBanService.Prepare(id("reviewId",reviewId),HocBongHttp.requestId(r),HocBongHttp.ifMatch(r));});
        return response(v.replayed()?200:201).header("ETag",v.detail().etag()).header("Idempotency-Replayed",Boolean.toString(v.replayed())).body(v.detail());
    }
    @PostMapping("/{reviewId}/buoc/{order}") public ResponseEntity<?> sign(@PathVariable String reviewId,@PathVariable String order,HttpServletRequest r) {
        var v=service.sign(HocBongHttp.caller(r,auth),()->{accept(r);long n=id("order",order);if(n>stepCount)throw HocBongFailure.invalid("order");return new KyBienBanService.Sign(id("reviewId",reviewId),(int)n,KyBienBanDtos.command(http.body(r)),HocBongHttp.requestId(r),HocBongHttp.ifMatch(r));});
        return response(v.replayed()?200:202).header("ETag",v.detail().etag()).header("Idempotency-Replayed",Boolean.toString(v.replayed())).body(v.detail());
    }
    @PostMapping("/{reviewId}/phuc-hoi") public ResponseEntity<?> recover(@PathVariable String reviewId,HttpServletRequest r) {
        var v=service.recover(HocBongHttp.caller(r,auth),()->{accept(r);KyBienBanDtos.empty(http.body(r));return new KyBienBanService.Recover(id("reviewId",reviewId),HocBongHttp.ifMatch(r));});return detail(202,v);
    }
    @GetMapping("/{reviewId}/tep/{fileId}/noi-dung") public ResponseEntity<byte[]> pdf(@PathVariable String reviewId,@PathVariable String fileId,HttpServletRequest r) {
        var value=service.pdf(HocBongHttp.caller(r,auth),()->{
            if(!Collections.list(r.getHeaders("Accept")).equals(List.of("application/pdf")))throw HocBongFailure.invalid("Accept");
            HocBongHttp.getQuery(r);return new KyBienBanService.Download(id("reviewId",reviewId),id("fileId",fileId));});
        var bytes=value.bytes();return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.APPLICATION_PDF).contentLength(bytes.length)
            .header(HttpHeaders.CONTENT_DISPOSITION,ContentDisposition.attachment().filename(value.name(),StandardCharsets.UTF_8).build().toString()).body(bytes);
    }
    private static long id(String field,String value) { return HocBongRequestValidator.id(field,value); }
    private void accept(HttpServletRequest r) { if(!Collections.list(r.getHeaders("Accept")).equals(List.of(media)))throw HocBongFailure.invalid("Accept"); }
    private ResponseEntity.BodyBuilder response(int status) { return ResponseEntity.status(status).contentType(MediaType.parseMediaType(media)).cacheControl(CacheControl.noStore()).varyBy("Accept"); }
    private ResponseEntity<?> detail(int status,KyBienBanDtos.Detail v) { return response(status).header("ETag",v.etag()).body(v); }
}
