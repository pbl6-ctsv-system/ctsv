package pbl6.ctsv.hocbong.kkht.cauhinh.quy.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.hocbong.access.*;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.cauhinh.nhomctdt.validation.NhomCtdtValidator;
import pbl6.ctsv.hocbong.kkht.cauhinh.quy.service.SoDuDauKyService;
import pbl6.ctsv.hocbong.validation.*;
import pbl6.ctsv.hocbong.web.HocBongHttp;

@RestController @ConditionalOnProperty(name="ctsv.foundation.enabled",havingValue="true")
@RequestMapping({HocBongHttp.MANAGEMENT_BASE+"/kkht/nhom-ctdt/{groupId}/so-du",HocBongHttp.BASE+"/kkht/nhom-ctdt/{groupId}/so-du"})
public final class SoDuDauKyController {
 private final AuthAccess auth;private final HocBongAccess access;private final SoDuDauKyService service;private final HocBongHttp http;
 public SoDuDauKyController(AuthAccess auth,HocBongAccess access,SoDuDauKyService service,ObjectMapper json){this.auth=auth;this.access=access;this.service=service;this.http=new HocBongHttp(json);}
 @GetMapping public ResponseEntity<?> list(@PathVariable String groupId,HttpServletRequest r){return response().body(access.executeConsistentRead(HocBongHttp.caller(r,auth),a->{HocBongHttp.getQuery(r);return service.danhSach(id("groupId",groupId));}));}
 @GetMapping("/{semesterId}") public ResponseEntity<?> read(@PathVariable String groupId,@PathVariable String semesterId,HttpServletRequest r){var v=access.executeConsistentRead(HocBongHttp.caller(r,auth),a->{HocBongHttp.getQuery(r);return service.doc(id("groupId",groupId),id("semesterId",semesterId));});return response().eTag(v.etag()).body(v.body());}
 @PutMapping("/{semesterId}") public ResponseEntity<?> save(@PathVariable String groupId,@PathVariable String semesterId,HttpServletRequest r){
  var v=access.execute(HocBongHttp.caller(r,auth),QuyenHocBong.CONFIG,a->{
   long group=id("groupId",groupId),term=id("semesterId",semesterId);String tag=HocBongHttp.ifMatch(r);HocBongEtagGuard.match(tag,tag);
   var body=http.body(r);if(!body.isObject()||body.size()!=1||!body.path("amount").isTextual())throw HocBongFailure.invalid("amount");
   java.math.BigDecimal amount;try{amount=NhomCtdtValidator.tien(body.path("amount").textValue());}catch(HocBongFailure e){throw HocBongFailure.invalid("amount");}
   return service.sua(group,term,amount,tag,a);
  });return response().eTag(v.etag()).body(v.body());
 }
 private static long id(String field,String raw){return HocBongRequestValidator.id(field,raw);}
 private static ResponseEntity.BodyBuilder response(){return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).cacheControl(CacheControl.noStore()).varyBy(HttpHeaders.ACCEPT);}
}
