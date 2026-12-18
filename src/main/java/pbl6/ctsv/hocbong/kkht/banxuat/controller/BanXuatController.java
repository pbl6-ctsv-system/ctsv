package pbl6.ctsv.hocbong.kkht.banxuat.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.*;
import java.io.IOException;
import java.net.URI;
import java.util.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.hocbong.access.HocBongAccess;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.banxuat.service.*;
import pbl6.ctsv.hocbong.kkht.banxuat.validation.BanXuatValidator;
import pbl6.ctsv.hocbong.kkht.dotxet.dto.DotXetNhomDtos;
import pbl6.ctsv.hocbong.kkht.xet.validation.KetQuaValidator;
import pbl6.ctsv.hocbong.validation.*;
import pbl6.ctsv.hocbong.web.HocBongHttp;

@RestController @ConditionalOnProperty(name="ctsv.foundation.enabled",havingValue="true")
@RequestMapping({HocBongHttp.BASE+"/kkht/dot-xet/{idDotXet}/lan-xet/{idLanXet}/ban-xuat",HocBongHttp.MANAGEMENT_BASE+"/kkht/dot-xet/{idDotXet}/lan-xet/{idLanXet}/ban-xuat"})
public final class BanXuatController {
 private final AuthAccess auth;private final HocBongAccess access;private final BanXuatService service;private final BanXuatExcel excel;private final HocBongHttp http;
 public BanXuatController(AuthAccess auth,HocBongAccess access,BanXuatService service,BanXuatExcel excel,ObjectMapper json){this.auth=auth;this.access=access;this.service=service;this.excel=excel;http=new HocBongHttp(json);}
 @PostMapping public ResponseEntity<?> confirm(@PathVariable String idDotXet,@PathVariable String idLanXet,HttpServletRequest request){
  var result=access.execute(HocBongHttp.caller(request,auth),true,a->{accept(request,DotXetNhomDtos.MEDIA_TYPE);var command=BanXuatValidator.command(http.body(request));String tag=HocBongHttp.ifMatch(request);HocBongEtagGuard.match(tag,tag);return service.xacNhan(id("idDotXet",idDotXet),id("idLanXet",idLanXet),command,tag,a);});
  return response(result.replayed()?200:201,request).location(URI.create(HocBongHttp.BASE+"/kkht/dot-xet/"+idDotXet+"/lan-xet/"+idLanXet+"/ban-xuat/"+result.body().id())).body(result.body());
 }
 @GetMapping public ResponseEntity<?> history(@PathVariable String idDotXet,@PathVariable String idLanXet,HttpServletRequest request){
  var value=access.execute(HocBongHttp.caller(request,auth),pbl6.ctsv.hocbong.access.QuyenHocBong.READ,a->{accept(request,DotXetNhomDtos.MEDIA_TYPE);var q=HocBongHttp.getQuery(request,"page","size");return service.lichSu(id("idDotXet",idDotXet),id("idLanXet",idLanXet),KetQuaValidator.page(HocBongHttp.parameter(q,"page"),HocBongHttp.parameter(q,"size")));});return response(200,request).body(value);
 }
 @GetMapping("/{idBanXuat}") public ResponseEntity<?> detail(@PathVariable String idDotXet,@PathVariable String idLanXet,@PathVariable String idBanXuat,HttpServletRequest request){
  var value=access.execute(HocBongHttp.caller(request,auth),pbl6.ctsv.hocbong.access.QuyenHocBong.READ,a->{accept(request,DotXetNhomDtos.MEDIA_TYPE);HocBongHttp.getQuery(request);return service.doc(id("idDotXet",idDotXet),id("idLanXet",idLanXet),id("idBanXuat",idBanXuat));});return response(200,request).body(value);
 }
 @GetMapping("/lenh/{requestId}") public ResponseEntity<?> lookup(@PathVariable String idDotXet,@PathVariable String idLanXet,@PathVariable String requestId,HttpServletRequest request){
  var value=access.execute(HocBongHttp.caller(request,auth),pbl6.ctsv.hocbong.access.QuyenHocBong.READ,a->{accept(request,DotXetNhomDtos.MEDIA_TYPE);HocBongHttp.getQuery(request);return service.lenh(id("idDotXet",idDotXet),id("idLanXet",idLanXet),HocBongRequestValidator.requestId(requestId),a);});return response(200,request).body(value);
 }
 private record Doc(HocBongAccess.Actor actor,pbl6.ctsv.hocbong.kkht.banxuat.dto.BanXuatDtos.NguCanh context){}
 @GetMapping("/{idBanXuat}/noi-dung") public ResponseEntity<BanXuatExcel.TepTam> download(@PathVariable String idDotXet,@PathVariable String idLanXet,@PathVariable String idBanXuat,HttpServletRequest request)throws IOException{
  var caller=HocBongHttp.caller(request,auth);
  var before=access.execute(caller,pbl6.ctsv.hocbong.access.QuyenHocBong.READ,a->{accept(request,BanXuatExcel.CONTENT_TYPE);HocBongHttp.getQuery(request);return new Doc(a,service.chuanBi(id("idDotXet",idDotXet),id("idLanXet",idLanXet),id("idBanXuat",idBanXuat)));});
  var context=before.context();
  final BanXuatExcel.TepTam file;
  try{file=excel.tao(context,ids->access.execute(caller,pbl6.ctsv.hocbong.access.QuyenHocBong.READ,a->service.trang(id("idDotXet",idDotXet),id("idLanXet",idLanXet),context,ids)));}
  catch(IOException failure){throw new HocBongFailure(503,"DEPENDENCY_UNAVAILABLE");}
  try{
   access.reauthorizeRead(auth,caller,before.actor(),()->service.doc(id("idDotXet",idDotXet),id("idLanXet",idLanXet),id("idBanXuat",idBanXuat)));
   long length=file.kichThuoc();
   var response=ResponseEntity.ok().contentType(MediaType.parseMediaType(BanXuatExcel.CONTENT_TYPE)).cacheControl(CacheControl.noStore()).varyBy(HttpHeaders.ACCEPT)
    .header("X-Content-Type-Options","nosniff").header(HttpHeaders.CONTENT_DISPOSITION,ContentDisposition.attachment().filename("hoc-bong-kkht-dot-"+idDotXet+"-ban-"+context.export().id()+".xlsx").build().toString()).contentLength(length).body(file);
   pbl6.ctsv.hocbong.web.BanXuatExcelHttpConverter.onCompletion(file);return response;
  }catch(RuntimeException|IOException failure){file.close();if(failure instanceof IOException)throw new HocBongFailure(503,"DEPENDENCY_UNAVAILABLE");throw failure;}
 }
 private static void accept(HttpServletRequest request,String expected){if(DotXetNhomDtos.MEDIA_TYPE.equals(expected)){pbl6.ctsv.hocbong.web.ConfiguredGroupMedia.require(request);return;}var headers=Collections.list(request.getHeaders(HttpHeaders.ACCEPT));if(headers.size()!=1||!expected.equals(headers.getFirst()))throw HocBongFailure.invalid("Accept");}
 private static long id(String name,String value){return HocBongRequestValidator.id(name,value);}
 private static ResponseEntity.BodyBuilder response(int status,HttpServletRequest request){return ResponseEntity.status(status).contentType(pbl6.ctsv.hocbong.web.ConfiguredGroupMedia.responseType(request)).cacheControl(CacheControl.noStore()).varyBy(HttpHeaders.ACCEPT);}
}
