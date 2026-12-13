package pbl6.ctsv.hocbong.tailieu.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.util.Collections;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.hocbong.access.*;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.tailieu.dto.TaiLieuDtos;
import pbl6.ctsv.hocbong.tailieu.service.TaiLieuService;
import pbl6.ctsv.hocbong.tailieu.validation.TaiLieuValidator;
import pbl6.ctsv.hocbong.validation.HocBongRequestValidator;
import pbl6.ctsv.hocbong.web.HocBongHttp;

@RestController @ConditionalOnProperty(name="ctsv.foundation.enabled",havingValue="true")
@RequestMapping({HocBongHttp.BASE+"/kkht/dot-xet/{roundId}/lan-xet/{runId}/tai-lieu",HocBongHttp.MANAGEMENT_BASE+"/kkht/dot-xet/{roundId}/lan-xet/{runId}/tai-lieu"})
public final class TaiLieuController {
 private final AuthAccess auth;private final HocBongAccess access;private final TaiLieuService service;private final HocBongHttp http;
 public TaiLieuController(AuthAccess auth,HocBongAccess access,TaiLieuService service,ObjectMapper json){this.auth=auth;this.access=access;this.service=service;http=new HocBongHttp(json);}
 @PostMapping public ResponseEntity<?> create(@PathVariable String roundId,@PathVariable String runId,HttpServletRequest request){
  var value=access.execute(HocBongHttp.caller(request,auth),QuyenHocBong.DECISION,a->{accept(request);return service.tao(id("roundId",roundId),id("runId",runId),TaiLieuValidator.create(http.body(request)),HocBongHttp.requestId(request),HocBongHttp.ifMatch(request),a);});
  String base=request.getRequestURI();return response(value.replayed()?200:201).header("ETag",value.view().etag()).header("Idempotency-Replayed",Boolean.toString(value.replayed())).location(URI.create(base+"/"+value.view().body().id())).body(value.view().body());
 }
 @GetMapping public ResponseEntity<?> list(@PathVariable String roundId,@PathVariable String runId,HttpServletRequest request){
  var value=access.execute(HocBongHttp.caller(request,auth),QuyenHocBong.READ,a->{accept(request);var q=HocBongHttp.getQuery(request,"page","size");return service.danhSach(id("roundId",roundId),id("runId",runId),HocBongRequestValidator.page(HocBongHttp.parameter(q,"page"),HocBongHttp.parameter(q,"size")));});return response(200).body(value);
 }
 @GetMapping("/lenh/{requestId}") public ResponseEntity<?> lookup(@PathVariable String roundId,@PathVariable String runId,@PathVariable String requestId,HttpServletRequest request){
  var value=access.execute(HocBongHttp.caller(request,auth),QuyenHocBong.READ,a->{accept(request);HocBongHttp.getQuery(request);return service.lenh(id("roundId",roundId),id("runId",runId),pbl6.ctsv.hocbong.kkht.dotxet.validation.DauVaoDotXetValidator.lookupId(requestId),a);});return response(200).body(value);
 }
 @GetMapping("/{documentId}") public ResponseEntity<?> detail(@PathVariable String roundId,@PathVariable String runId,@PathVariable String documentId,HttpServletRequest request){
  var value=access.execute(HocBongHttp.caller(request,auth),QuyenHocBong.READ,a->{accept(request);HocBongHttp.getQuery(request);return service.doc(id("roundId",roundId),id("runId",runId),id("documentId",documentId));});return response(200).header("ETag",value.etag()).body(value.body());
 }
 @PutMapping("/{documentId}") public ResponseEntity<?> replace(@PathVariable String roundId,@PathVariable String runId,@PathVariable String documentId,HttpServletRequest request){
  var value=access.execute(HocBongHttp.caller(request,auth),QuyenHocBong.DECISION,a->{accept(request);return service.thay(id("roundId",roundId),id("runId",runId),id("documentId",documentId),TaiLieuValidator.replace(http.body(request)),HocBongHttp.ifMatch(request),a);});return response(200).header("ETag",value.etag()).body(value.body());
 }
 @GetMapping("/{documentId}/phien") public ResponseEntity<?> history(@PathVariable String roundId,@PathVariable String runId,@PathVariable String documentId,HttpServletRequest request){
  var value=access.execute(HocBongHttp.caller(request,auth),QuyenHocBong.READ,a->{accept(request);var q=HocBongHttp.getQuery(request,"page","size");return service.lichSu(id("roundId",roundId),id("runId",runId),id("documentId",documentId),HocBongRequestValidator.page(HocBongHttp.parameter(q,"page"),HocBongHttp.parameter(q,"size")));});return response(200).body(value);
 }
 @GetMapping("/{documentId}/phien/{number}") public ResponseEntity<?> version(@PathVariable String roundId,@PathVariable String runId,@PathVariable String documentId,@PathVariable String number,HttpServletRequest request){
  var value=access.execute(HocBongHttp.caller(request,auth),QuyenHocBong.READ,a->{accept(request);HocBongHttp.getQuery(request);long n=id("number",number);if(n>Integer.MAX_VALUE)throw HocBongFailure.invalid("number");return service.phien(id("roundId",roundId),id("runId",runId),id("documentId",documentId),(int)n);});return response(200).body(value);
 }
 private static void accept(HttpServletRequest request){var values=Collections.list(request.getHeaders("Accept"));if(values.size()!=1||!TaiLieuDtos.MEDIA_TYPE.equals(values.getFirst()))throw HocBongFailure.invalid("Accept");}
 private static long id(String field,String value){return HocBongRequestValidator.id(field,value);}
 private static ResponseEntity.BodyBuilder response(int status){return ResponseEntity.status(status).contentType(MediaType.parseMediaType(TaiLieuDtos.MEDIA_TYPE)).cacheControl(CacheControl.noStore()).varyBy("Accept");}
}
