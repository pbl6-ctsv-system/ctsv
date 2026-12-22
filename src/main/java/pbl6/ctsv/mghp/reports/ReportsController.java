package pbl6.ctsv.mghp.reports;
import java.util.*;import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;import org.springframework.web.bind.annotation.*;
import pbl6.ctsv.auth.AuthAccess;

@RestController @RequestMapping("/api/ctsv/mghp/{mghpArea:quan-ly|ca-nhan}/bao-cao")
@ConditionalOnProperty(name="ctsv.mghp.applications.enabled",havingValue="true")
class ReportsController {
 private final AuthAccess auth;private final ReportsService service;
 ReportsController(AuthAccess auth,ReportsService service){this.auth=auth;this.service=service;}
 @GetMapping(value="/tong-quan",produces=MediaType.APPLICATION_JSON_VALUE) ResponseEntity<?> summary(HttpServletRequest r){var snapshot=read(r,false);return ok(service.summary(snapshot));}
 @GetMapping(value="/ho-so",produces=MediaType.APPLICATION_JSON_VALUE) ResponseEntity<?> detail(HttpServletRequest r){var snapshot=read(r,true);String q=r.getParameter("q"),hash=r.getParameter("expectedDataHash");if(q!=null&&q.length()>128)throw ReportsProblem.invalid("q");if(hash!=null&&!hash.matches("[0-9a-f]{64}"))throw ReportsProblem.invalid("expectedDataHash");return ok(service.detail(snapshot,r.getParameter("stage"),r.getParameter("outcome"),r.getParameter("policyCode"),q,number(r,"page",0,0,Integer.MAX_VALUE),number(r,"size",20,1,100),hash));}
 ReportsService.Snapshot read(HttpServletRequest r,boolean detail){
  var allowed=new HashSet<>(Set.of("view","academicYear","semesterId","roundId","compareRoundIds"));if(detail)allowed.addAll(Set.of("stage","outcome","policyCode","q","page","size","expectedDataHash"));
  for(var e:r.getParameterMap().entrySet())if(!allowed.contains(e.getKey())||e.getValue().length!=1)throw ReportsProblem.invalid("query");
  if(r.getContentLengthLong()>0||r.getHeader("Transfer-Encoding")!=null)throw ReportsProblem.invalid("body");
  var headers=Collections.list(r.getHeaders("Authorization"));if(headers.size()!=1||!headers.getFirst().startsWith("Bearer "))throw new ReportsProblem(401,"UNAUTHENTICATED","request");
  var principal=auth.verifyAccessToken(headers.getFirst().substring(7));String view=r.getParameter("view");if(view==null)throw ReportsProblem.invalid("view");
  var compare=new ArrayList<Long>();String ids=r.getParameter("compareRoundIds");if(ids!=null){for(String id:ids.split(",",-1))compare.add(id(id,"compareRoundIds"));}
  return service.snapshot(principal,new ReportsFilter(view,r.getParameter("academicYear"),id(r.getParameter("semesterId"),"semesterId"),id(r.getParameter("roundId"),"roundId"),compare));
 }
 static Long id(String v,String key){if(v==null)return null;try{if(!v.matches("[1-9][0-9]{0,18}"))throw new NumberFormatException();return Long.valueOf(v);}catch(NumberFormatException ex){throw ReportsProblem.invalid(key);}}
 static int number(HttpServletRequest r,String k,int defaultValue,int min,int max){String v=r.getParameter(k);if(v==null)return defaultValue;try{if(!v.matches("0|[1-9][0-9]*"))throw new NumberFormatException();int n=Integer.parseInt(v);if(n<min||n>max)throw new NumberFormatException();return n;}catch(NumberFormatException ex){throw ReportsProblem.invalid(k);}}
 static ResponseEntity<?> ok(Object value){return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(value);}
}
