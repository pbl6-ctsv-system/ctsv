package pbl6.ctsv.hocbong.files;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.validation.HocBongRequestValidator;
import pbl6.ctsv.hocbong.web.HocBongHttp;

@RestController
@RequestMapping({HocBongHttp.BASE+"/tep",HocBongHttp.MANAGEMENT_BASE+"/tep"})
@ConditionalOnProperty(name="ctsv.foundation.enabled",havingValue="true")
public class TepHocBongController {
 private final AuthAccess auth;private final TepHocBongService files;
 public TepHocBongController(AuthAccess auth,TepHocBongService files){this.auth=auth;this.files=files;}
 @PostMapping public ResponseEntity<?> upload(HttpServletRequest request)throws IOException{
  var result=files.taiLen(HocBongHttp.caller(request,auth).principal(),()->{
   if(request.getQueryString()!=null)throw HocBongFailure.invalid("query");
   String type=one(request,HttpHeaders.CONTENT_TYPE),encoding=one(request,HttpHeaders.CONTENT_ENCODING);
   if(encoding!=null&&!encoding.equalsIgnoreCase("identity"))throw new HocBongFailure(415,"UNSUPPORTED_MEDIA_TYPE");
   return new TepHocBongService.LenhTai(HocBongHttp.requestId(request),new HttpServletRequestWrapper(request){@Override public String getContentType(){return type;}});
  });
  return ResponseEntity.status(result.replay()?200:201).cacheControl(CacheControl.noStore()).location(URI.create(HocBongHttp.BASE+"/tep/"+result.file().id())).header("Idempotency-Replayed",Boolean.toString(result.replay())).body(result.file());
 }
 @GetMapping("/lenh-tai/{requestId}") public ResponseEntity<?> lookup(@PathVariable String requestId,HttpServletRequest r){return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(files.lenh(HocBongHttp.caller(r,auth).principal(),()->{HocBongHttp.getQuery(r);return HocBongRequestValidator.requestId(requestId);}));}
 @GetMapping("/{fileId}") public ResponseEntity<?> metadata(@PathVariable String fileId,HttpServletRequest r){return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(files.metadata(HocBongHttp.caller(r,auth).principal(),()->id(r,fileId)));}
 @GetMapping("/{fileId}/noi-dung") public ResponseEntity<byte[]> content(@PathVariable String fileId,HttpServletRequest r){
  var pdf=files.noiDung(HocBongHttp.caller(r,auth).principal(),()->id(r,fileId));byte[] bytes=pdf.bytes();
  return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.APPLICATION_PDF).contentLength(bytes.length).header(HttpHeaders.CONTENT_DISPOSITION,ContentDisposition.attachment().filename(pdf.name(),StandardCharsets.UTF_8).build().toString()).body(bytes);
 }
 private static long id(HttpServletRequest r,String id){HocBongHttp.getQuery(r);return HocBongRequestValidator.id("fileId",id);}
 private static String one(HttpServletRequest r,String name){var values=Collections.list(r.getHeaders(name));if(values.size()>1)throw HocBongFailure.invalid(name);return values.isEmpty()?null:values.getFirst();}
}
