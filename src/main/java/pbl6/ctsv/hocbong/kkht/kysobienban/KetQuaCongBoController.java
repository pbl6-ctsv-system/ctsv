package pbl6.ctsv.hocbong.kkht.kysobienban;

import jakarta.servlet.http.HttpServletRequest;
import java.util.*;
import java.nio.charset.StandardCharsets;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.hocbong.web.HocBongHttp;
import pbl6.ctsv.hocbong.validation.HocBongRequestValidator;
import pbl6.ctsv.hocbong.exception.HocBongFailure;

@RestController @ConditionalOnProperty(name="ctsv.foundation.enabled",havingValue="true")
@RequestMapping({HocBongHttp.BASE+"/ca-nhan/kkht/ket-qua-cong-bo",HocBongHttp.BASE+"/kkht/ket-qua-cong-bo",HocBongHttp.MANAGEMENT_BASE+"/kkht/ket-qua-cong-bo"})
public class KetQuaCongBoController {
    private final KyDanhSachService service;private final AuthAccess auth;
    public KetQuaCongBoController(KyDanhSachService service,AuthAccess auth){this.service=service;this.auth=auth;}
    @GetMapping public ResponseEntity<?> list(HttpServletRequest r){return json().body(service.publishedFilteredList(caller(r),()->{accept(r);var q=HocBongHttp.getQuery(r,"page","size","academicYear","q");var page=HocBongRequestValidator.page(HocBongHttp.parameter(q,"page"),HocBongHttp.parameter(q,"size"));return new KyDanhSachService.PublishedQuery(page[0],page[1],HocBongHttp.parameter(q,"academicYear"),HocBongHttp.parameter(q,"q"));}));}
    @GetMapping("/{id}") public ResponseEntity<?> read(@PathVariable String id,HttpServletRequest r){return json().body(service.publishedOne(caller(r),()->{accept(r);HocBongHttp.getQuery(r);return HocBongRequestValidator.id("id",id);}));}
    @GetMapping("/{id}/noi-dung") public ResponseEntity<byte[]> pdf(@PathVariable String id,HttpServletRequest r){
        var pdf=service.publishedPdf(caller(r),()->{if(!Collections.list(r.getHeaders("Accept")).equals(List.of("application/pdf")))throw HocBongFailure.invalid("Accept");HocBongHttp.getQuery(r);return HocBongRequestValidator.id("id",id);});
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.APPLICATION_PDF).contentLength(pdf.bytes().length).header(HttpHeaders.CONTENT_DISPOSITION,ContentDisposition.attachment().filename(pdf.name(),StandardCharsets.UTF_8).build().toString()).body(pdf.bytes());
    }
    private pbl6.ctsv.hocbong.access.HocBongAccess.Caller caller(HttpServletRequest r){
        if(!r.getRequestURI().startsWith(HocBongHttp.BASE+"/ca-nhan/"))return HocBongHttp.caller(r,auth);
        var principal=HocBongHttp.principal(r,auth);var identity=pbl6.ctsv.foundation.api.FoundationAuthzRequestContext.currentIdentity(r).orElseThrow(()->new HocBongFailure(401,"UNAUTHENTICATED"));
        if(identity.studentId()==null)throw new HocBongFailure(403,"FORBIDDEN");
        return new pbl6.ctsv.hocbong.access.HocBongAccess.Caller(principal,identity);
    }
    private static void accept(HttpServletRequest r){if(!Collections.list(r.getHeaders("Accept")).equals(List.of(KyDanhSachService.MEDIA)))throw HocBongFailure.invalid("Accept");}
    private static ResponseEntity.BodyBuilder json(){return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.parseMediaType(KyDanhSachService.MEDIA)).varyBy("Accept");}
}
