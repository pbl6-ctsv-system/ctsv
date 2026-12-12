package pbl6.ctsv.hocbong.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.*;
import java.util.regex.Pattern;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.MethodParameter;
import org.springframework.http.*;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.server.*;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.hocbong.access.HocBongActionPolicy;
import pbl6.ctsv.hocbong.kkht.dotxet.repository.DotXetRepository;
import pbl6.ctsv.hocbong.kkht.xet.repository.LanXetRepository;

/** Canonical HTTP sidecar: never changes persisted receipts, hashes, DTOs or ETags. */
@RestControllerAdvice(basePackages="pbl6.ctsv.hocbong")
@ConditionalOnProperty(name="ctsv.foundation.enabled",havingValue="true")
public final class HocBongAllowedActions implements ResponseBodyAdvice<Object> {
 private static final Pattern ROUND=Pattern.compile("/kkht/dot-xet/([1-9][0-9]*)(?:/lan-xet/([1-9][0-9]*))?(?:/|$)");
 private final ObjectMapper json;private final FoundationAuthzPort authz;private final ObjectProvider<DotXetRepository> roots;
 private final ObjectProvider<LanXetRepository> runs;private final TransactionTemplate read;private final ObjectProvider<pbl6.ctsv.hocbong.api.KetQuaXetHoanTatAccess> proofs;
 public HocBongAllowedActions(ObjectMapper json,FoundationAuthzPort authz,ObjectProvider<DotXetRepository> roots,ObjectProvider<LanXetRepository> runs,PlatformTransactionManager manager,ObjectProvider<pbl6.ctsv.hocbong.api.KetQuaXetHoanTatAccess> proofs){
  this.proofs=proofs;this.json=json;this.authz=authz;this.roots=roots;this.runs=runs;this.read=new TransactionTemplate(manager);read.setReadOnly(true);read.setTimeout(2);
 }
 public boolean supports(MethodParameter parameter,Class<? extends HttpMessageConverter<?>> converter){return true;}
 public Object beforeBodyWrite(Object body,MethodParameter parameter,MediaType type,Class<? extends HttpMessageConverter<?>> converter,ServerHttpRequest request,ServerHttpResponse response){
  String path=request.getURI().getPath();
  if(body==null||body instanceof ProblemDetail||!(request instanceof ServletServerHttpRequest servlet)||!path.startsWith(HocBongHttp.MANAGEMENT_BASE+"/")||!type.getSubtype().contains("json"))return body;
  if(servlet.getServletRequest().getAttribute(HocBongLegacyRouteFilter.LEGACY_ATTRIBUTE)!=null)return body;
  var identity=FoundationAuthzRequestContext.requireIdentity(servlet.getServletRequest());
  var node=json.valueToTree(body);if(!(node instanceof ObjectNode object))return body;
  var permissions=authz.resolveManagementPermissions(identity.userId(),FoundationAuthzPort.SubsystemCode.HOC_BONG).permissions();
  var state=state(path);decorate(object,permissions,path,state);
  // Only top-level collection entries are representations; never touch stored source/amount/receipt JSON.
  if(object.path("items").isArray())for(var item:object.path("items"))if(item instanceof ObjectNode row)decorate(row,permissions,path,state);
  return object;
 }
 private void decorate(ObjectNode node,Set<String> permissions,String path,HocBongActionPolicy.State state){node.set("allowedActions",json.valueToTree(HocBongActionPolicy.actions(permissions,path,node,state)));}
 private HocBongActionPolicy.State state(String path){
  var match=ROUND.matcher(path);if(!match.find())return HocBongActionPolicy.State.NONE;
  var rootRepo=roots.getIfAvailable();var runRepo=runs.getIfAvailable();if(rootRepo==null||runRepo==null)return HocBongActionPolicy.State.NONE;
  long round=Long.parseLong(match.group(1));Long run=match.group(2)==null?null:Long.valueOf(match.group(2));
  return read.execute(status->{
   var proof=proofs.getIfAvailable();boolean current=run!=null&&proof!=null&&proof.lanHoanTatMoiNhat(round).filter(p->p.runId()==run).isPresent();
   var root=rootRepo.dotXet(round);boolean mutable="draft".equals(root.getStatus())&&!runRepo.dangChay(round);
   return new HocBongActionPolicy.State(mutable,current);
  });
 }
}
