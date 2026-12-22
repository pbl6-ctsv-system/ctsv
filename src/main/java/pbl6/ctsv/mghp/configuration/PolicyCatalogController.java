package pbl6.ctsv.mghp.configuration;
import jakarta.servlet.http.HttpServletRequest;import org.springframework.web.bind.annotation.*;import org.springframework.http.*;import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
/** CV-only stable management URLs; historical physical version GET remains in MghpController. */
@RestController @RequestMapping("/api/ctsv/mghp/{mghpArea:quan-ly|ca-nhan}/chinh-sach")
@ConditionalOnProperty(name="ctsv.mghp.configuration.enabled",havingValue="true")
class PolicyCatalogController {
 final MghpController http;final PolicyCatalogService service;
 PolicyCatalogController(MghpController http,PolicyCatalogService service){this.http=http;this.service=service;}
 long id(String s){return http.id("idChinhSach",s);}
 int number(String s){long n=http.id("version",s);if(n>Integer.MAX_VALUE)throw ConfigFailure.invalid("version");return (int)n;}
 @PostMapping ResponseEntity<?> create(HttpServletRequest r)throws Exception{var p=http.principal(r);var n=http.body(r,"code,name");var result=http.access.manager(p,true,u->service.createRoot(n,u));return http.response(result,201,true,"/api/ctsv/mghp/quan-ly/chinh-sach/"+((java.util.Map<?,?>)result.body()).get("id"));}
 @GetMapping("/{policy}") ResponseEntity<?> read(@PathVariable String policy,HttpServletRequest r)throws Exception{var p=http.principal(r);http.query(r);return http.response(http.access.manager(p,false,u->service.root(id(policy))),200,true,null);}
 @PutMapping("/{policy}") ResponseEntity<?> update(@PathVariable String policy,HttpServletRequest r)throws Exception{var p=http.principal(r);var n=http.body(r,"code,name");return http.response(http.access.manager(p,true,u->service.updateRoot(id(policy),n,http.tag(r),u)),200,true,null);}
 @DeleteMapping("/{policy}") ResponseEntity<?> delete(@PathVariable String policy,HttpServletRequest r)throws Exception{var p=http.principal(r);http.query(r);http.access.manager(p,true,u->{service.deleteRoot(id(policy),http.tag(r),u);return null;});return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();}
 @PostMapping("/{policy}/ngung-su-dung") ResponseEntity<?> retire(@PathVariable String policy,HttpServletRequest r)throws Exception{var p=http.principal(r);http.query(r);return http.response(http.access.manager(p,true,u->service.retireRoot(id(policy),http.tag(r),u)),200,true,null);}
 @GetMapping("/{policy}/phien-ban/{version}") ResponseEntity<?> version(@PathVariable String policy,@PathVariable String version,HttpServletRequest r)throws Exception{var p=http.principal(r);http.query(r);return http.response(http.access.manager(p,false,u->service.version(id(policy),number(version))),200,true,null);}
 @PutMapping("/{policy}/phien-ban/{version}") ResponseEntity<?> save(@PathVariable String policy,@PathVariable String version,HttpServletRequest r)throws Exception{var p=http.principal(r);var n=http.body(r,PolicyRules.FIELDS);return http.response(http.access.manager(p,true,u->service.updateVersion(id(policy),number(version),n,http.tag(r),u)),200,true,null);}
 @DeleteMapping("/{policy}/phien-ban/{version}") ResponseEntity<?> deleteVersion(@PathVariable String policy,@PathVariable String version,HttpServletRequest r)throws Exception{var p=http.principal(r);http.query(r);http.access.manager(p,true,u->{service.deleteVersion(id(policy),number(version),http.tag(r),u);return null;});return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();}
 @PostMapping("/{policy}/phien-ban/{version}/ngung-su-dung") ResponseEntity<?> retireVersion(@PathVariable String policy,@PathVariable String version,HttpServletRequest r)throws Exception{var p=http.principal(r);http.query(r);return http.response(http.access.manager(p,true,u->service.retireVersion(id(policy),number(version),http.tag(r),u)),200,true,null);}
}
