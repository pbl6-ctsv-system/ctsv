package pbl6.ctsv.hocbong.kkht.kysobienban;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.hocbong.validation.HocBongRequestValidator;
import pbl6.ctsv.hocbong.web.HocBongHttp;
import pbl6.ctsv.hocbong.exception.HocBongFailure;

@RestController @ConditionalOnProperty(name="ctsv.foundation.enabled",havingValue="true")
@RequestMapping({HocBongHttp.BASE+"/kkht/ky-danh-sach",HocBongHttp.MANAGEMENT_BASE+"/kkht/ky-danh-sach"})
public class KyDanhSachController extends KyBienBanController {
    private final KyDanhSachService lists;private final AuthAccess auth;private final HocBongHttp http;
    public KyDanhSachController(KyDanhSachService lists,AuthAccess auth,ObjectMapper json){super(lists.signing,auth,json,KyDanhSachService.MEDIA,2);this.lists=lists;this.auth=auth;http=new HocBongHttp(json);}
    private static void media(HttpServletRequest r){if(!Collections.list(r.getHeaders("Accept")).equals(List.of(KyDanhSachService.MEDIA)))throw HocBongFailure.invalid("Accept");}
    @GetMapping("/{reviewId}/hoan-tat") public ResponseEntity<?> completion(@PathVariable String reviewId,HttpServletRequest r){
        var v=lists.completion(HocBongHttp.caller(r,auth),()->{media(r);HocBongHttp.getQuery(r);return HocBongRequestValidator.id("reviewId",reviewId);});return result(200).header("ETag",v.etag()).body(v);
    }
    @PostMapping("/{reviewId}/tai-len") public ResponseEntity<?> upload(@PathVariable String reviewId,HttpServletRequest r)throws IOException{
        var v=lists.upload(HocBongHttp.caller(r,auth),()->{media(r);noQuery(r);return new KyDanhSachService.Upload(HocBongRequestValidator.id("reviewId",reviewId),HocBongHttp.requestId(r),HocBongHttp.ifMatch(r),pbl6.ctsv.hocbong.files.TepHocBongService.multipartRequest(r));});return result(200).header("ETag",v.etag()).body(v);
    }
    @PostMapping("/{reviewId}/cong-bo") public ResponseEntity<?> publish(@PathVariable String reviewId,HttpServletRequest r){
        var v=lists.publish(HocBongHttp.caller(r,auth),()->{media(r);noQuery(r);KyBienBanDtos.empty(http.body(r));return new KyDanhSachService.Publish(HocBongRequestValidator.id("reviewId",reviewId),HocBongHttp.requestId(r),HocBongHttp.ifMatch(r));});return result(200).body(v);
    }
    @PostMapping("/{reviewId}/gan-tep-da-tai") public ResponseEntity<?> bindStored(@PathVariable String reviewId,HttpServletRequest r){
        var v=lists.bindStored(HocBongHttp.caller(r,auth),()->{media(r);noQuery(r);KyBienBanDtos.empty(http.body(r));return new KyDanhSachService.Publish(HocBongRequestValidator.id("reviewId",reviewId),HocBongHttp.requestId(r),HocBongHttp.ifMatch(r));});return result(200).header("ETag",v.etag()).body(v);
    }
    private static void noQuery(HttpServletRequest r){if(r.getQueryString()!=null)throw HocBongFailure.invalid("query");}
    private static ResponseEntity.BodyBuilder result(int status){return ResponseEntity.status(status).contentType(MediaType.parseMediaType(KyDanhSachService.MEDIA)).cacheControl(CacheControl.noStore()).varyBy("Accept");}
}
