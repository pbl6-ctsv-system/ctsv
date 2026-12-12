package pbl6.ctsv.hocbong.kkht.xet.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.util.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.hocbong.access.HocBongAccess;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.dotxet.dto.DotXetNhomDtos;
import pbl6.ctsv.hocbong.kkht.xet.dto.LanXetDtos.Lenh;
import pbl6.ctsv.hocbong.kkht.xet.service.LanXetService;
import pbl6.ctsv.hocbong.validation.HocBongRequestValidator;
import pbl6.ctsv.hocbong.web.HocBongHttp;

@RestController @ConditionalOnProperty(name="ctsv.foundation.enabled",havingValue="true")
@RequestMapping({HocBongHttp.BASE+"/kkht/dot-xet/{idDotXet}",HocBongHttp.MANAGEMENT_BASE+"/kkht/dot-xet/{idDotXet}"})
public final class LanXetController {
 private final AuthAccess auth;private final HocBongAccess access;private final LanXetService service;private final HocBongHttp http;
 public LanXetController(AuthAccess auth,HocBongAccess access,LanXetService service,ObjectMapper json){this.auth=auth;this.access=access;this.service=service;this.http=new HocBongHttp(json);}
 @GetMapping("/ngu-canh-chay-xet") public ResponseEntity<?> context(@PathVariable String idDotXet,HttpServletRequest request){
  var result=access.execute(HocBongHttp.caller(request,auth),pbl6.ctsv.hocbong.access.QuyenHocBong.READ,a->{contract(request);HocBongHttp.getQuery(request);return service.nguCanh(id("idDotXet",idDotXet));});return response(200).body(result);
 }
 @PostMapping("/lan-xet") public ResponseEntity<?> submit(@PathVariable String idDotXet,HttpServletRequest request){
  var principal=HocBongHttp.caller(request,auth);var result=access.execute(principal,true,a->{
   contract(request);var b=http.body(request);var allowed=Set.of("requestId","contextRevision","fundRevision");b.fieldNames().forEachRemaining(f->{if(!allowed.contains(f))throw HocBongFailure.invalid(f);});
   var key=HocBongRequestValidator.requestId(text(b,"requestId"));var command=new Lenh(key,revision(b,"contextRevision"),revision(b,"fundRevision"));
   return service.gui(id("idDotXet",idDotXet),HocBongHttp.ifMatch(request),command,a,principal.principal());
  });return response(result.replayed()?200:202).location(URI.create(result.body().statusUrl())).body(result.body());
 }
 @GetMapping("/yeu-cau-chay-xet/{requestId}") public ResponseEntity<?> lookup(@PathVariable String idDotXet,@PathVariable String requestId,HttpServletRequest request){
  var result=access.execute(HocBongHttp.caller(request,auth),pbl6.ctsv.hocbong.access.QuyenHocBong.READ,a->{contract(request);HocBongHttp.getQuery(request);return service.traCuu(id("idDotXet",idDotXet),HocBongRequestValidator.requestId(requestId),a.userId());});return response(200).location(URI.create(result.statusUrl())).body(result);
 }
 @GetMapping("/lan-xet/{idLanXet}") public ResponseEntity<?> get(@PathVariable String idDotXet,@PathVariable String idLanXet,HttpServletRequest request){
  var result=access.execute(HocBongHttp.caller(request,auth),pbl6.ctsv.hocbong.access.QuyenHocBong.READ,a->{contract(request);HocBongHttp.getQuery(request);return service.doc(id("idDotXet",idDotXet),id("idLanXet",idLanXet));});return response(200).body(result);
 }
 @GetMapping("/lan-xet") public ResponseEntity<?> list(@PathVariable String idDotXet,HttpServletRequest request){
  var result=access.execute(HocBongHttp.caller(request,auth),pbl6.ctsv.hocbong.access.QuyenHocBong.READ,a->{contract(request);var q=HocBongHttp.getQuery(request,"page","size");return service.danhSach(id("idDotXet",idDotXet),HocBongRequestValidator.page(HocBongHttp.parameter(q,"page"),HocBongHttp.parameter(q,"size")));});return response(200).body(result);
 }
 private static String text(com.fasterxml.jackson.databind.JsonNode n,String f){var v=n.get(f);if(v==null||!v.isTextual())throw HocBongFailure.invalid(f);return v.textValue();}
 private static String revision(com.fasterxml.jackson.databind.JsonNode n,String f){var s=text(n,f);try{if(s.length()!=43||!Base64.getUrlEncoder().withoutPadding().encodeToString(Base64.getUrlDecoder().decode(s)).equals(s))throw HocBongFailure.invalid(f);}catch(IllegalArgumentException e){throw HocBongFailure.invalid(f);}return s;}
 private static long id(String field,String v){return HocBongRequestValidator.id(field,v);}
 private static void contract(HttpServletRequest r){var values=Collections.list(r.getHeaders(HttpHeaders.ACCEPT));if(values.size()!=1||!DotXetNhomDtos.MEDIA_TYPE.equals(values.getFirst()))throw HocBongFailure.invalid("Accept");}
 private static ResponseEntity.BodyBuilder response(int status){return ResponseEntity.status(status).contentType(MediaType.parseMediaType(DotXetNhomDtos.MEDIA_TYPE)).cacheControl(CacheControl.noStore()).varyBy(HttpHeaders.ACCEPT);}
}
