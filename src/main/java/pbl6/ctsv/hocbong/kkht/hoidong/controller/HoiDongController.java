package pbl6.ctsv.hocbong.kkht.hoidong.controller;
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
import pbl6.ctsv.hocbong.kkht.hoidong.dto.HoiDongDtos;
import pbl6.ctsv.hocbong.kkht.hoidong.service.HoiDongService;
import pbl6.ctsv.hocbong.kkht.hoidong.validation.HoiDongValidator;
import pbl6.ctsv.hocbong.tailieu.dto.TaiLieuDtos;
import pbl6.ctsv.hocbong.tailieu.service.TaiLieuService;
import pbl6.ctsv.hocbong.tailieu.validation.TaiLieuValidator;
import pbl6.ctsv.hocbong.validation.HocBongRequestValidator;
import pbl6.ctsv.hocbong.web.HocBongHttp;

@RestController @ConditionalOnProperty(name="ctsv.foundation.enabled",havingValue="true")
@RequestMapping({HocBongHttp.BASE+"/kkht/dot-xet/{roundId}/lan-xet/{runId}/hoi-dong",HocBongHttp.MANAGEMENT_BASE+"/kkht/dot-xet/{roundId}/lan-xet/{runId}/hoi-dong"})
public final class HoiDongController {
 private final AuthAccess auth;private final HocBongAccess access;private final HoiDongService service;private final TaiLieuService documents;private final HocBongHttp http;private final ObjectMapper json;
 public HoiDongController(AuthAccess auth,HocBongAccess access,HoiDongService service,TaiLieuService documents,ObjectMapper json){this.auth=auth;this.access=access;this.service=service;this.documents=documents;this.json=json;http=new HocBongHttp(json);}
 @GetMapping public ResponseEntity<?> context(@PathVariable String roundId,@PathVariable String runId,HttpServletRequest r){var value=access.execute(HocBongHttp.caller(r,auth),QuyenHocBong.READ,a->{accept(r,HoiDongDtos.MEDIA_TYPE);HocBongHttp.getQuery(r);return service.nguCanh(id("roundId",roundId),id("runId",runId));});return response(200).header("ETag",value.councilEtag()).body(value);}
 @GetMapping("/ma-ket-qua")
 public ResponseEntity<?> selectionIds(@PathVariable String roundId,@PathVariable String runId,HttpServletRequest r){
  var value=access.execute(HocBongHttp.caller(r,auth),QuyenHocBong.READ,a->{
   accept(r,HoiDongDtos.MEDIA_TYPE);
   var q=HocBongHttp.getQuery(r,"revisionId","throughId");
   var revision=HocBongHttp.parameter(q,"revisionId");
   var through=HocBongHttp.parameter(q,"throughId");
   return service.selectionIds(id("roundId",roundId),id("runId",runId),
     revision==null?null:id("revisionId",revision),through==null?null:id("throughId",through));
  });
  return response(200).body(value);
 }
 @PostMapping("/xem-truoc") public ResponseEntity<?> preview(@PathVariable String roundId,@PathVariable String runId,HttpServletRequest r){var value=access.execute(HocBongHttp.caller(r,auth),QuyenHocBong.DECISION,a->{accept(r,HoiDongDtos.MEDIA_TYPE);return service.xemTruoc(id("roundId",roundId),id("runId",runId),HoiDongValidator.command(http.body(r)),a);});return response(200).body(value);}
 @PostMapping public ResponseEntity<?> save(@PathVariable String roundId,@PathVariable String runId,HttpServletRequest r){var value=access.execute(HocBongHttp.caller(r,auth),QuyenHocBong.DECISION,a->{accept(r,HoiDongDtos.MEDIA_TYPE);return service.luu(id("roundId",roundId),id("runId",runId),HoiDongValidator.command(http.body(r)),HocBongHttp.requestId(r),HocBongHttp.ifMatch(r),a);});return response(value.replayed()||value.unchanged()?200:201).header("ETag",value.view().etag()).header("Idempotency-Replayed",Boolean.toString(value.replayed())).header("Unchanged",Boolean.toString(value.unchanged())).location(URI.create(r.getRequestURI()+"/phien/"+value.view().body().id())).body(value.view().body());}
 @GetMapping("/lenh/{requestId}") public ResponseEntity<?> receipt(@PathVariable String roundId,@PathVariable String runId,@PathVariable String requestId,HttpServletRequest r){var value=access.execute(HocBongHttp.caller(r,auth),QuyenHocBong.READ,a->{accept(r,HoiDongDtos.MEDIA_TYPE);HocBongHttp.getQuery(r);return service.lenh(id("roundId",roundId),id("runId",runId),HocBongRequestValidator.requestId(requestId),a);});return response(200).body(value);}
 @GetMapping("/phien") public ResponseEntity<?> history(@PathVariable String roundId,@PathVariable String runId,HttpServletRequest r){var value=access.execute(HocBongHttp.caller(r,auth),QuyenHocBong.READ,a->{accept(r,HoiDongDtos.MEDIA_TYPE);var q=HocBongHttp.getQuery(r,"page","size");return service.lichSu(id("roundId",roundId),id("runId",runId),HocBongRequestValidator.page(HocBongHttp.parameter(q,"page"),HocBongHttp.parameter(q,"size")));});return response(200).body(value);}
 @GetMapping("/phien/{revisionId}") public ResponseEntity<?> detail(@PathVariable String roundId,@PathVariable String runId,@PathVariable String revisionId,HttpServletRequest r){var value=access.execute(HocBongHttp.caller(r,auth),QuyenHocBong.READ,a->{accept(r,HoiDongDtos.MEDIA_TYPE);HocBongHttp.getQuery(r);return new ChiTiet(service.doc(id("roundId",roundId),id("runId",runId),id("revisionId",revisionId)),service.taiLieu(id("roundId",roundId),id("runId",runId),id("revisionId",revisionId)));});var body=(com.fasterxml.jackson.databind.node.ObjectNode)json.valueToTree(value.view().body());body.set("documentIds",json.valueToTree(value.documentIds()));return response(200).header("ETag",value.view().etag()).body(body);}
 @GetMapping("/phien/{revisionId}/ket-qua") public ResponseEntity<?> rows(@PathVariable String roundId,@PathVariable String runId,@PathVariable String revisionId,HttpServletRequest r){var value=access.execute(HocBongHttp.caller(r,auth),QuyenHocBong.READ,a->{accept(r,HoiDongDtos.MEDIA_TYPE);var q=HocBongHttp.getQuery(r,"page","size","decision","groupId","q");String group=HocBongHttp.parameter(q,"groupId");return service.danhSach(id("roundId",roundId),id("runId",runId),id("revisionId",revisionId),HocBongRequestValidator.page(HocBongHttp.parameter(q,"page"),HocBongHttp.parameter(q,"size")),HoiDongValidator.decision(HocBongHttp.parameter(q,"decision")),group==null?null:id("groupId",group),pbl6.ctsv.hocbong.kkht.xet.validation.KetQuaValidator.tenTimKiem(HocBongHttp.parameter(q,"q")));});return response(200).body(value);}
 @PostMapping("/phien/{revisionId}/tai-lieu") public ResponseEntity<?> document(@PathVariable String roundId,@PathVariable String runId,@PathVariable String revisionId,HttpServletRequest r){var value=access.execute(HocBongHttp.caller(r,auth),QuyenHocBong.DECISION,a->{accept(r,TaiLieuDtos.MEDIA_TYPE);return documents.taoChoHoiDong(id("roundId",roundId),id("runId",runId),id("revisionId",revisionId),TaiLieuValidator.create(http.body(r)),HocBongHttp.requestId(r),HocBongHttp.ifMatch(r),a);});return ResponseEntity.status(value.replayed()?200:201).contentType(MediaType.parseMediaType(TaiLieuDtos.MEDIA_TYPE)).cacheControl(CacheControl.noStore()).varyBy("Accept").header("ETag",value.view().etag()).header("Idempotency-Replayed",Boolean.toString(value.replayed())).location(URI.create(HocBongHttp.MANAGEMENT_BASE+"/kkht/dot-xet/"+roundId+"/lan-xet/"+runId+"/tai-lieu/"+value.view().body().id())).body(value.view().body());}
 private record ChiTiet(HoiDongDtos.View view,java.util.List<String> documentIds){}
 private static void accept(HttpServletRequest r,String type){var values=Collections.list(r.getHeaders("Accept"));if(values.size()!=1||!type.equals(values.getFirst()))throw HocBongFailure.invalid("Accept");}
 private static long id(String field,String value){return HocBongRequestValidator.id(field,value);}
 private static ResponseEntity.BodyBuilder response(int status){return ResponseEntity.status(status).contentType(MediaType.parseMediaType(HoiDongDtos.MEDIA_TYPE)).cacheControl(CacheControl.noStore()).varyBy("Accept");}
}
