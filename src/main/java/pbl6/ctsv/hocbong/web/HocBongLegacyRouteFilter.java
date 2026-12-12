package pbl6.ctsv.hocbong.web;

import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import java.util.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.*;
import org.springframework.core.Ordered;
import org.springframework.http.server.*;
import org.springframework.web.filter.OncePerRequestFilter;

/** Routes HB's existing aliases through the same Foundation entry filter. No authorization decision here. */
public final class HocBongLegacyRouteFilter extends OncePerRequestFilter {
 public static final String LEGACY_ATTRIBUTE=HocBongLegacyRouteFilter.class.getName()+".ORIGINAL_URI";
 protected void doFilterInternal(HttpServletRequest request,HttpServletResponse response,FilterChain chain)throws ServletException,IOException{
  var segments=new ArrayList<String>();
  for(var e:RequestPath.parse(request.getRequestURI(),request.getContextPath()).pathWithinApplication().elements())if(e instanceof PathContainer.PathSegment s&&!s.valueToMatch().isEmpty())segments.add(s.valueToMatch());
  if(segments.size()<4||!segments.subList(0,3).equals(List.of("api","ctsv","hoc-bong"))||!Set.of("kkht","hoc-ky","hoc-ky-nguon","tep","toi").contains(segments.get(3))){chain.doFilter(request,response);return;}
  // Existing HB path variables are numeric ids/UUIDs. Do not reinterpret encoded separators.
  if(segments.stream().anyMatch(s->s.contains("/")||s.contains("\\"))){response.sendError(400);return;}
  request.setAttribute(LEGACY_ATTRIBUTE,request.getRequestURI());
  String uri=request.getContextPath()+HocBongHttp.MANAGEMENT_BASE+"/"+String.join("/",segments.subList(3,segments.size()));
  chain.doFilter(new HttpServletRequestWrapper(request){public String getRequestURI(){return uri;}public String getServletPath(){return uri.substring(request.getContextPath().length());}public StringBuffer getRequestURL(){var url=super.getRequestURL();return new StringBuffer(url.substring(0,url.length()-request.getRequestURI().length())).append(uri);}},response);
 }
 @org.springframework.context.annotation.Configuration(proxyBeanMethods=false)
 @ConditionalOnProperty(name="ctsv.foundation.enabled",havingValue="true")
 public static class Configuration {
  @Bean FilterRegistrationBean<HocBongLegacyRouteFilter> hocBongLegacyRoutes(){var r=new FilterRegistrationBean<>(new HocBongLegacyRouteFilter());r.setOrder(Ordered.HIGHEST_PRECEDENCE+5);r.addUrlPatterns("/api/ctsv/hoc-bong/*");return r;}
 }
}
