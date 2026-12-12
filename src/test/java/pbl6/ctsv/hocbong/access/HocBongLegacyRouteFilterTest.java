package pbl6.ctsv.hocbong.access;
import java.util.concurrent.atomic.AtomicReference;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.*;
import pbl6.ctsv.hocbong.web.HocBongLegacyRouteFilter;
import static org.assertj.core.api.Assertions.*;
class HocBongLegacyRouteFilterTest {
 @Test void aliasesEnterCanonicalPathWithoutChangingMethodBodyQueryOrHeaders()throws Exception{
  var r=new MockHttpServletRequest("POST","/api/ctsv/hoc-bong/kkht/dot-xet");r.setContent("{\"x\":1}".getBytes());r.setQueryString("q=1");r.addHeader("If-Match","\"v1\"");var seen=new AtomicReference<HttpServletRequest>();
  new HocBongLegacyRouteFilter().doFilter(r,new MockHttpServletResponse(),(request,response)->seen.set((HttpServletRequest)request));
  var actual=seen.get();assertThat(actual.getRequestURI()).isEqualTo("/api/ctsv/hoc-bong/quan-ly/kkht/dot-xet");assertThat(actual.getMethod()).isEqualTo("POST");assertThat(actual.getQueryString()).isEqualTo("q=1");assertThat(actual.getHeader("If-Match")).isEqualTo("\"v1\"");assertThat(actual.getInputStream().readAllBytes()).isEqualTo("{\"x\":1}".getBytes());assertThat(r.getRequestURI()).isEqualTo("/api/ctsv/hoc-bong/kkht/dot-xet");
 }
 @Test void canonicalAreasAndOtherModulesAreNotRewritten()throws Exception{
  for(String path:new String[]{"/api/ctsv/hoc-bong/quan-ly/kkht/dot-xet","/api/ctsv/hoc-bong/%71uan-ly/kkht/dot-xet","/api/ctsv/hoc-bong/ca-nhan/x","/api/ctsv/drl/quan-ly/dot"}){
   var r=new MockHttpServletRequest("GET",path);new HocBongLegacyRouteFilter().doFilter(r,new MockHttpServletResponse(),(request,response)->assertThat(request).isSameAs(r));
  }
 }
}
