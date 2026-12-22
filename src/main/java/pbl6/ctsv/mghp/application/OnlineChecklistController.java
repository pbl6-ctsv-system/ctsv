package pbl6.ctsv.mghp.application;
import pbl6.ctsv.mghp.authz.MghpActors;
import com.fasterxml.jackson.core.JsonParser;import com.fasterxml.jackson.databind.*;import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.*;import org.springframework.transaction.*;import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.*;import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import pbl6.ctsv.auth.AuthAccess;import pbl6.ctsv.foundation.api.FoundationAccess;

@RestController @ConditionalOnProperty(name="ctsv.mghp.applications.enabled",havingValue="true")
class OnlineChecklistController {
 private final AuthAccess auth;private final MghpActors access;private final OnlineChecklistService service;private final TransactionTemplate tx;private final ObjectMapper json;
 OnlineChecklistController(AuthAccess auth,MghpActors access,OnlineChecklistService service,PlatformTransactionManager manager,ObjectMapper json){this.auth=auth;this.access=access;this.service=service;this.tx=new TransactionTemplate(manager);this.json=json.copy().enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION).enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);}
 @PutMapping("/api/ctsv/mghp/quan-ly/ho-so/{idHoSo}/dieu-kien-online") ResponseEntity<?> save(@PathVariable String idHoSo,HttpServletRequest request)throws java.io.IOException{
  String header=request.getHeader("Authorization");if(header==null||!header.startsWith("Bearer ")||header.length()<8)throw new IntakeProblem(401,"UNAUTHORIZED","request");
  var principal=auth.verifyAccessToken(header.substring(7));if(!request.getParameterMap().isEmpty())throw IntakeProblem.invalid("query");
  try{var media=request.getContentType()==null?null:MediaType.parseMediaType(request.getContentType());if(media==null||!MediaType.APPLICATION_JSON.includes(media)||media.getCharset()!=null&&!java.nio.charset.StandardCharsets.UTF_8.equals(media.getCharset()))throw new IntakeProblem(415,"UNSUPPORTED_MEDIA_TYPE","body");}
  catch(IllegalArgumentException e){throw new IntakeProblem(415,"UNSUPPORTED_MEDIA_TYPE","body");}
  String encoding=request.getHeader("Content-Encoding");if(encoding!=null&&!"identity".equalsIgnoreCase(encoding))throw new IntakeProblem(415,"UNSUPPORTED_MEDIA_TYPE","body");
  var bytes=request.getInputStream().readNBytes(65537);if(bytes.length>65536)throw new IntakeProblem(413,"PAYLOAD_TOO_LARGE","body");
  JsonNode body;try{body=json.readTree(java.nio.charset.StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString());}catch(com.fasterxml.jackson.core.JsonProcessingException|java.nio.charset.CharacterCodingException e){throw IntakeProblem.invalid("body");}if(body==null||!body.isObject())throw IntakeProblem.invalid("body");
  var result=tx.execute(s->service.save(access.management(principal),IntakeRules.id(idHoSo,"idHoSo"),body,request.getHeader("If-Match")));
  return ResponseEntity.ok().cacheControl(CacheControl.noStore()).eTag(result.tag()).body(result.body());
 }
}
