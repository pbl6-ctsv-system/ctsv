package pbl6.ctsv.mghp.authz;

import jakarta.servlet.http.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.*;
import org.springframework.web.servlet.config.annotation.*;

/** Foundation owns entry/CORS/revision headers. MGHP owns endpoint permission and L2 resources. */
@Configuration(proxyBeanMethods=false)
@ConditionalOnProperty(name="ctsv.foundation.enabled",havingValue="true")
public class MghpAuthzConfiguration implements WebMvcConfigurer {
    private final MghpAuthorization authorization;
    private final MghpPersonalResources resources;
    private final MghpContextualRoleContributor lifecycle;
    public MghpAuthzConfiguration(MghpAuthorization authorization,MghpPersonalResources resources,MghpContextualRoleContributor lifecycle){this.authorization=authorization;this.resources=resources;this.lifecycle=lifecycle;}
    @Override public void addInterceptors(InterceptorRegistry registry){
        registry.addInterceptor(new MghpAuthorizationInterceptor(authorization,resources)).addPathPatterns("/api/ctsv/mghp/**","/api/ctsv/nen-tang/quan-tri/ky-so/mghp/**").order(-20);
        registry.addInterceptor(new HandlerInterceptor(){@Override public void afterCompletion(HttpServletRequest r,HttpServletResponse s,Object h,Exception e){if(!java.util.Set.of("GET","HEAD","OPTIONS").contains(r.getMethod())&&s.getStatus()<400)lifecycle.invalidateAfterCommit();}}).addPathPatterns("/api/ctsv/mghp/**");
    }
}
