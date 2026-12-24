package pbl6.ctsv.hocbong.kkht.banxuat.controller;

import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.hocbong.access.*;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.banxuat.service.*;
import pbl6.ctsv.hocbong.validation.HocBongRequestValidator;
import pbl6.ctsv.hocbong.web.*;

@RestController @ConditionalOnProperty(name="ctsv.foundation.enabled",havingValue="true")
@RequestMapping({HocBongHttp.BASE+"/kkht/dot-xet/{round}/lan-xet/{run}/hoi-dong/{revision}",HocBongHttp.MANAGEMENT_BASE+"/kkht/dot-xet/{round}/lan-xet/{run}/hoi-dong/{revision}"})
public final class BanXuatCuoiController {
 private final AuthAccess auth;private final HocBongAccess access;private final BanXuatCuoiService service;private final BanXuatCuoiExcel excel;
 public BanXuatCuoiController(AuthAccess auth,HocBongAccess access,BanXuatCuoiService service,BanXuatCuoiExcel excel){this.auth=auth;this.access=access;this.service=service;this.excel=excel;}
 private record Doc(HocBongAccess.Actor actor,BanXuatCuoiService.NguCanh context){}
 @GetMapping("/danh-sach-nhan-hoc-bong")
 public ResponseEntity<BanXuatCuoiService.TrangThai> status(@PathVariable String round,@PathVariable String run,@PathVariable String revision,HttpServletRequest request){
  var value=access.execute(HocBongHttp.caller(request,auth),QuyenHocBong.READ,a->{ConfiguredGroupMedia.require(request);HocBongHttp.getQuery(request);return service.trangThai(id("round",round),id("run",run),id("revision",revision));});
  return ResponseEntity.ok().contentType(ConfiguredGroupMedia.responseType(request)).cacheControl(CacheControl.noStore()).varyBy(HttpHeaders.ACCEPT).body(value);
 }
 @GetMapping("/danh-sach-nhan-hoc-bong.xlsx")
 public ResponseEntity<BanXuatExcel.TepTam> download(@PathVariable String round,@PathVariable String run,@PathVariable String revision,HttpServletRequest request)throws IOException{
  var caller=HocBongHttp.caller(request,auth);
  var before=access.execute(caller,QuyenHocBong.READ,a->{
   var accepts=Collections.list(request.getHeaders(HttpHeaders.ACCEPT));if(accepts.size()!=1||!BanXuatExcel.CONTENT_TYPE.equals(accepts.getFirst()))throw HocBongFailure.invalid("Accept");
   var q=HocBongHttp.getQuery(request,"groupId");String group=HocBongHttp.parameter(q,"groupId");
   return new Doc(a,service.chuanBi(id("round",round),id("run",run),id("revision",revision),group==null?null:id("groupId",group)));
  });
  final BanXuatExcel.TepTam file;
  try{file=excel.tao(before.context().plan(),ids->access.execute(caller,QuyenHocBong.READ,a->service.trang(before.context(),ids)));}
  catch(IOException e){throw new HocBongFailure(503,"DEPENDENCY_UNAVAILABLE");}
  try{
   access.reauthorizeRead(auth,caller,before.actor(),()->{service.kiemTra(id("round",round),id("run",run),id("revision",revision));return true;});
   var response=ResponseEntity.ok().contentType(MediaType.parseMediaType(BanXuatExcel.CONTENT_TYPE)).cacheControl(CacheControl.noStore()).varyBy(HttpHeaders.ACCEPT)
    .header("X-Content-Type-Options","nosniff").header(HttpHeaders.CONTENT_DISPOSITION,ContentDisposition.attachment().filename(before.context().filename(),StandardCharsets.UTF_8).build().toString()).contentLength(file.kichThuoc()).body(file);
   BanXuatExcelHttpConverter.onCompletion(file);return response;
  }catch(RuntimeException|IOException e){file.close();if(e instanceof IOException)throw new HocBongFailure(503,"DEPENDENCY_UNAVAILABLE");throw e;}
 }
 private static long id(String field,String value){return HocBongRequestValidator.id(field,value);}
}
