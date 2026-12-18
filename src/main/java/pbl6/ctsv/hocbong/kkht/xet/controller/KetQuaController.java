package pbl6.ctsv.hocbong.kkht.xet.controller;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import java.util.*;
import java.net.URI;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.hocbong.access.HocBongAccess;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.dotxet.dto.DotXetNhomDtos;
import pbl6.ctsv.hocbong.kkht.xet.service.KetQuaService;
import pbl6.ctsv.hocbong.kkht.xet.validation.KetQuaValidator;
import pbl6.ctsv.hocbong.validation.HocBongRequestValidator;
import pbl6.ctsv.hocbong.web.HocBongHttp;
@RestController @ConditionalOnProperty(name="ctsv.foundation.enabled",havingValue="true")
@RequestMapping({HocBongHttp.BASE+"/kkht/dot-xet/{idDotXet}/lan-xet/{idLanXet}",HocBongHttp.MANAGEMENT_BASE+"/kkht/dot-xet/{idDotXet}/lan-xet/{idLanXet}"})
public final class KetQuaController {
 private final AuthAccess auth;private final HocBongAccess access;private final KetQuaService service;private final HocBongHttp http;
 public KetQuaController(AuthAccess auth,HocBongAccess access,KetQuaService service,ObjectMapper json){this.auth=auth;this.access=access;this.service=service;http=new HocBongHttp(json);}
 @GetMapping("/ket-qua") public ResponseEntity<?> list(@PathVariable String idDotXet,@PathVariable String idLanXet,HttpServletRequest request){
  var result=access.execute(HocBongHttp.caller(request,auth),pbl6.ctsv.hocbong.access.QuyenHocBong.READ,a->{contract(request);var q=HocBongHttp.getQuery(request,"page","size","status","cohortId","groupId","q","needsReview");String name=KetQuaValidator.tenTimKiem(HocBongHttp.parameter(q,"q")),status=HocBongHttp.parameter(q,"status"),cohort=HocBongHttp.parameter(q,"cohortId"),major=HocBongHttp.parameter(q,"groupId"),review=HocBongHttp.parameter(q,"needsReview");
   if(status!=null&&!Set.of("DAT","KHONG_DAT","KHONG_XET").contains(status))throw HocBongFailure.invalid("status");if((cohort==null)!=(major==null))throw HocBongFailure.invalid("cohortId");
   if(review!=null&&!Set.of("true","false").contains(review))throw HocBongFailure.invalid("needsReview");
   return service.danhSach(id("idDotXet",idDotXet),id("idLanXet",idLanXet),KetQuaValidator.page(HocBongHttp.parameter(q,"page"),HocBongHttp.parameter(q,"size")),status,cohort==null?null:id("cohortId",cohort),major==null?null:id("groupId",major),name,"true".equals(review));});
  return response(200,request).eTag("\""+result.resultHash()+"\"").body(result);
 }
 @GetMapping("/ket-qua/{idKetQua}") public ResponseEntity<?> get(@PathVariable String idDotXet,@PathVariable String idLanXet,@PathVariable String idKetQua,HttpServletRequest request){
  var result=access.execute(HocBongHttp.caller(request,auth),pbl6.ctsv.hocbong.access.QuyenHocBong.READ,a->{contract(request);HocBongHttp.getQuery(request);return service.doc(id("idDotXet",idDotXet),id("idLanXet",idLanXet),id("idKetQua",idKetQua));});return response(200,request).eTag("\""+result.resultHash()+"\"").body(result);
 }
 @PostMapping("/lua-chon-xuat/xem-truoc") public ResponseEntity<?> preview(@PathVariable String idDotXet,@PathVariable String idLanXet,HttpServletRequest request){
  var result=access.execute(HocBongHttp.caller(request,auth),true,a->{contract(request);return service.xemTruoc(id("idDotXet",idDotXet),id("idLanXet",idLanXet),KetQuaValidator.luaChon(http.body(request),false));});return response(200,request).eTag("\""+result.resultHash()+"\"").body(result);
 }
 @PostMapping("/lua-chon-xuat") public ResponseEntity<?> save(@PathVariable String idDotXet,@PathVariable String idLanXet,HttpServletRequest request){
  var result=access.execute(HocBongHttp.caller(request,auth),true,a->{contract(request);var n=http.body(request);var command=KetQuaValidator.luaChon(n,true);String tag=HocBongHttp.ifMatch(request);pbl6.ctsv.hocbong.validation.HocBongEtagGuard.match(tag,tag);return service.luu(id("idDotXet",idDotXet),id("idLanXet",idLanXet),command,HocBongRequestValidator.requestId(KetQuaValidator.text(n,"requestId")),tag,a);});
  return response(result.replayed()?200:201,request).location(URI.create(HocBongHttp.BASE+"/kkht/dot-xet/"+idDotXet+"/lan-xet/"+idLanXet+"/lua-chon-xuat/"+result.body().id())).body(result.body());
 }
 @GetMapping("/lua-chon-xuat") public ResponseEntity<?> history(@PathVariable String idDotXet,@PathVariable String idLanXet,HttpServletRequest request){
  var result=access.execute(HocBongHttp.caller(request,auth),pbl6.ctsv.hocbong.access.QuyenHocBong.READ,a->{contract(request);var q=HocBongHttp.getQuery(request,"page","size");return service.lichSu(id("idDotXet",idDotXet),id("idLanXet",idLanXet),KetQuaValidator.page(HocBongHttp.parameter(q,"page"),HocBongHttp.parameter(q,"size")));});return response(200,request).body(result);
 }
 @GetMapping("/lua-chon-xuat/{idLuaChon}") public ResponseEntity<?> selection(@PathVariable String idDotXet,@PathVariable String idLanXet,@PathVariable String idLuaChon,HttpServletRequest request){
  var result=access.execute(HocBongHttp.caller(request,auth),pbl6.ctsv.hocbong.access.QuyenHocBong.READ,a->{contract(request);HocBongHttp.getQuery(request);return service.luaChon(id("idDotXet",idDotXet),id("idLanXet",idLanXet),id("idLuaChon",idLuaChon));});return response(200,request).body(result);
 }
 private static void contract(HttpServletRequest r){pbl6.ctsv.hocbong.web.ConfiguredGroupMedia.require(r);}
 private static long id(String f,String v){return HocBongRequestValidator.id(f,v);}
 private static ResponseEntity.BodyBuilder response(int status,HttpServletRequest request){return ResponseEntity.status(status).contentType(pbl6.ctsv.hocbong.web.ConfiguredGroupMedia.responseType(request)).cacheControl(CacheControl.noStore()).varyBy(HttpHeaders.ACCEPT);}
}
