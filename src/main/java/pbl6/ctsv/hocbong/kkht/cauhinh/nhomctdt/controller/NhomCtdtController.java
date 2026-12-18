package pbl6.ctsv.hocbong.kkht.cauhinh.nhomctdt.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.hocbong.access.*;
import pbl6.ctsv.hocbong.kkht.cauhinh.nhomctdt.service.NhomCtdtService;
import pbl6.ctsv.hocbong.kkht.cauhinh.nhomctdt.validation.NhomCtdtValidator;
import pbl6.ctsv.hocbong.validation.HocBongRequestValidator;
import pbl6.ctsv.hocbong.web.HocBongHttp;

@RestController @ConditionalOnProperty(name="ctsv.foundation.enabled",havingValue="true")
@RequestMapping({HocBongHttp.MANAGEMENT_BASE+"/kkht/nhom-ctdt",HocBongHttp.BASE+"/kkht/nhom-ctdt"})
public final class NhomCtdtController {
 private final AuthAccess auth;private final HocBongAccess access;private final NhomCtdtService service;private final HocBongHttp http;
 public NhomCtdtController(AuthAccess auth,HocBongAccess access,NhomCtdtService service,ObjectMapper json){this.auth=auth;this.access=access;this.service=service;this.http=new HocBongHttp(json);}
 @GetMapping public ResponseEntity<?> list(HttpServletRequest request){return response(200).body(access.executeConsistentRead(HocBongHttp.caller(request,auth),a->{var q=HocBongHttp.getQuery(request,"cohortId","facultyId","programmeId","q","page","size");return service.danhSach(id(q,"cohortId"),id(q,"facultyId"),id(q,"programmeId"),HocBongRequestValidator.queryText(HocBongHttp.parameter(q,"q")),HocBongRequestValidator.page(HocBongHttp.parameter(q,"page"),HocBongHttp.parameter(q,"size")));}));}
 @GetMapping("/nguon") public ResponseEntity<?> source(HttpServletRequest request){return response(200).body(access.executeConsistentRead(HocBongHttp.caller(request,auth),a->{var q=HocBongHttp.getQuery(request,"cohortId","facultyId","programmeId","groupId");return service.nguon(id(q,"cohortId"),id(q,"facultyId"),id(q,"programmeId"),id(q,"groupId"));}));}
 @GetMapping("/lenh/{key}") public ResponseEntity<?> receipt(@PathVariable String key,HttpServletRequest request){return response(200).body(access.execute(HocBongHttp.caller(request,auth),QuyenHocBong.READ,a->{HocBongHttp.getQuery(request);return service.lenh(a.userId(),HocBongRequestValidator.requestId(key));}));}
 @GetMapping("/{id}") public ResponseEntity<?> detail(@PathVariable String id,HttpServletRequest request){var v=access.executeConsistentRead(HocBongHttp.caller(request,auth),a->{HocBongHttp.getQuery(request);return service.doc(HocBongRequestValidator.id("groupId",id));});return response(200).eTag(v.etag()).body(v.body());}
 @PostMapping public ResponseEntity<?> create(HttpServletRequest request){var v=access.execute(HocBongHttp.caller(request,auth),QuyenHocBong.CONFIG,a->{var body=http.body(request);var key=HocBongHttp.requestId(request);return body.has("nationalMajorId")?service.replayLegacy(NhomCtdtValidator.legacyTao(body),key,a):service.tao(NhomCtdtValidator.tao(body),key,a);});return response(v.replayed()?200:201).location(URI.create(HocBongHttp.MANAGEMENT_BASE+"/kkht/nhom-ctdt/"+v.view().body().id())).eTag(v.view().etag()).header("Idempotency-Replayed",""+v.replayed()).body(v.view().body());}
 @PutMapping("/{id}/thanh-vien") public ResponseEntity<?> update(@PathVariable String id,HttpServletRequest request){var v=access.execute(HocBongHttp.caller(request,auth),QuyenHocBong.CONFIG,a->{long group=HocBongRequestValidator.id("groupId",id);String tag=HocBongHttp.ifMatch(request);pbl6.ctsv.hocbong.validation.HocBongEtagGuard.match(tag,tag);return service.sua(group,NhomCtdtValidator.sua(http.body(request)),tag,a);});return response(200).eTag(v.etag()).body(v.body());}
 @DeleteMapping("/{id}") public ResponseEntity<?> delete(@PathVariable String id,HttpServletRequest request){var v=access.execute(HocBongHttp.caller(request,auth),QuyenHocBong.CONFIG,a->{HocBongHttp.getQuery(request);long group=HocBongRequestValidator.id("groupId",id);String tag=HocBongHttp.ifMatch(request);pbl6.ctsv.hocbong.validation.HocBongEtagGuard.match(tag,tag);return service.xoa(group,tag,a);});return response(200).eTag(v.etag()).body(v.body());}
 private static Long id(java.util.Map<String,String[]> q,String name){var raw=HocBongHttp.parameter(q,name);return raw==null?null:HocBongRequestValidator.id(name,raw);}
 private static ResponseEntity.BodyBuilder response(int status){return ResponseEntity.status(status).contentType(MediaType.APPLICATION_JSON).cacheControl(CacheControl.noStore()).varyBy(HttpHeaders.ACCEPT);}
}
