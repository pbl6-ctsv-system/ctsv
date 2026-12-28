package pbl6.ctsv.hocbong.sponsorship.council;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import java.util.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.hocbong.access.HocBongAccess;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.kysobienban.KyBienBanDtos;
import pbl6.ctsv.hocbong.validation.HocBongRequestValidator;
import pbl6.ctsv.hocbong.web.HocBongHttp;

@RestController("hbttCouncilController") @ConditionalOnProperty(name="ctsv.foundation.enabled",havingValue="true")
@RequestMapping(CouncilController.BASE)
public class CouncilController {
 public static final String BASE=HocBongHttp.MANAGEMENT_BASE+"/tai-tro/hoi-dong";
 final AuthAccess auth;final HocBongAccess access;final CouncilService service;final HocBongHttp http;
 public CouncilController(AuthAccess auth,HocBongAccess access,CouncilService service,ObjectMapper json){this.auth=auth;this.access=access;this.service=service;http=new HocBongHttp(json);}
 private void accept(HttpServletRequest r,String media){if(!Collections.list(r.getHeaders("Accept")).equals(List.of(media)))throw HocBongFailure.invalid("Accept");if(r.getMethod().equals("GET"))HocBongHttp.getQuery(r);else if(r.getQueryString()!=null)throw HocBongFailure.invalid("query");}
 private long id(String value){return HocBongRequestValidator.id("noticeId",value);}
 @GetMapping("/{noticeId}") public ResponseEntity<?> get(@PathVariable String noticeId,HttpServletRequest r){var v=access.execute(HocBongHttp.caller(r,auth),CouncilDtos.MANAGE,a->{accept(r,CouncilDtos.MEDIA);return service.get(id(noticeId),a);});return response(200).eTag(v.etag()).body(v);}
 @GetMapping("/{noticeId}/tong-quan")
 public ResponseEntity<?> summary(@PathVariable String noticeId,HttpServletRequest r){
  var result=access.execute(HocBongHttp.caller(r,auth),CouncilDtos.MANAGE,a->{
   accept(r,CouncilDtos.MEDIA);return service.summary(id(noticeId),a);
  });
  return response(200).body(result);
 }
 @GetMapping("/{noticeId}/trang")
 public ResponseEntity<?> page(@PathVariable String noticeId,HttpServletRequest r){
  var result=access.execute(HocBongHttp.caller(r,auth),CouncilDtos.MANAGE,a->{
   if(!Collections.list(r.getHeaders("Accept")).equals(List.of(CouncilDtos.MEDIA)))throw HocBongFailure.invalid("Accept");
   var q=HocBongHttp.getQuery(r,"page","size","q","decision","provisional","sort","direction","beforeMeeting");
   var page=HocBongRequestValidator.sponsoredPage(HocBongHttp.parameter(q,"page"),HocBongHttp.parameter(q,"size"));
   String before=HocBongHttp.parameter(q,"beforeMeeting");
   if(before!=null&&!Set.of("true","false").contains(before))throw HocBongFailure.invalid("beforeMeeting");
   return service.page(id(noticeId),new CouncilDtos.Filter(page[0],page[1],HocBongHttp.parameter(q,"q"),
      HocBongHttp.parameter(q,"decision"),HocBongHttp.parameter(q,"provisional"),HocBongHttp.parameter(q,"sort"),
      HocBongHttp.parameter(q,"direction"),Boolean.parseBoolean(before)),a);
  });
  return response(200).eTag(result.view().etag()).body(result);
 }
 @GetMapping("/lenh/{key}") public ResponseEntity<?> lookup(@PathVariable String key,HttpServletRequest r){return response(200).body(access.execute(HocBongHttp.caller(r,auth),CouncilDtos.MANAGE,a->{accept(r,CouncilDtos.MEDIA);return service.lookup(HocBongRequestValidator.requestId(key),a);}));}
 @PostMapping("/{noticeId}/{operation:chot-danh-sach|luu|xac-nhan}") public ResponseEntity<?> write(@PathVariable String noticeId,@PathVariable String operation,HttpServletRequest r){var v=access.execute(HocBongHttp.caller(r,auth),CouncilDtos.MANAGE,a->{accept(r,CouncilDtos.MEDIA);var body=http.body(r);var rows=operation.equals("luu")?CouncilRules.decisions(body):List.<CouncilRules.Decision>of();if(!operation.equals("luu"))KyBienBanDtos.empty(body);return service.command(id(noticeId),Map.of("chot-danh-sach","freeze","luu","save","xac-nhan","confirm").get(operation),rows,HocBongHttp.requestId(r),HocBongHttp.ifMatch(r),a);});return response(v.replayed()?200:201).eTag(v.view().etag()).header("Idempotency-Replayed",Boolean.toString(v.replayed())).body(v.view());}
 private record Generated(HocBongAccess.Actor actor,byte[] bytes){}
 private byte[] download(HttpServletRequest r,java.util.function.Function<HocBongAccess.Actor,byte[]> render){
  var generated=access.execute(HocBongHttp.caller(r,auth),CouncilDtos.MANAGE,a->{
   accept(r,"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
   return new Generated(a,render.apply(a));
  });
  return access.execute(HocBongHttp.caller(r,auth),CouncilDtos.MANAGE,a->{
   if(!a.equals(generated.actor()))throw new HocBongFailure(403,"FORBIDDEN");
   return generated.bytes();
  });
 }
 @GetMapping("/{noticeId}/excel") public ResponseEntity<byte[]> excel(@PathVariable String noticeId,HttpServletRequest r){var bytes=download(r,a->service.excel(id(noticeId),a));return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")).header("Content-Disposition","attachment; filename=HBTT_"+id(noticeId)+".xlsx").body(bytes);}
 @GetMapping("/{noticeId}/excel-truoc-hoi-dong") public ResponseEntity<byte[]> excelBeforeMeeting(@PathVariable String noticeId,HttpServletRequest r){var bytes=download(r,a->service.excelBeforeMeeting(id(noticeId),HocBongHttp.ifMatch(r),a));return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")).header("Content-Disposition","attachment; filename=HBTT_"+id(noticeId)+"_TruocHoiDong.xlsx").body(bytes);}
 private ResponseEntity.BodyBuilder response(int status){return ResponseEntity.status(status).contentType(MediaType.parseMediaType(CouncilDtos.MEDIA)).cacheControl(CacheControl.noStore()).varyBy("Accept");}
}
