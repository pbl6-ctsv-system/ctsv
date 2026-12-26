package pbl6.ctsv.hocbong.sponsorship.application;

import jakarta.servlet.http.*;
import java.io.IOException;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.hocbong.files.TepHocBongService;
import pbl6.ctsv.hocbong.validation.HocBongRequestValidator;
import pbl6.ctsv.hocbong.web.HocBongHttp;

@RestController("hbttSupplementFilesController") @ConditionalOnProperty(name="ctsv.foundation.enabled",havingValue="true")
public class SupplementFilesController {
    private final AuthAccess auth;private final TepHocBongService files;
    public SupplementFilesController(AuthAccess auth,TepHocBongService files){this.auth=auth;this.files=files;}
    @GetMapping(SupplementController.MANAGEMENT+"/ho-so/tep/{id}/noi-dung")
    public ResponseEntity<byte[]> download(@PathVariable String id,HttpServletRequest request)throws IOException{
        var principal=HocBongHttp.principal(request,auth);
        var pdf=files.noiDungHoSoTaiTro(principal,()->{HocBongHttp.getQuery(request);ApplicationController.accept(request,"application/pdf");return HocBongRequestValidator.id("id",id);});
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).varyBy("Authorization","Accept").contentType(MediaType.APPLICATION_PDF).contentLength(pdf.bytes().length).header("X-Content-Type-Options","nosniff").header("Content-Disposition",ContentDisposition.attachment().filename(pdf.name(),java.nio.charset.StandardCharsets.UTF_8).build().toString()).body(pdf.bytes());
    }
}
