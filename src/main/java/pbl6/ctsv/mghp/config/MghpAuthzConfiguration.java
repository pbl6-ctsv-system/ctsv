package pbl6.ctsv.mghp.config;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Set;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import pbl6.ctsv.mghp.controller.authz.MghpAuthorizationInterceptor;
import pbl6.ctsv.mghp.controller.authz.MghpPersonalResources;
import pbl6.ctsv.mghp.service.authz.MghpAuthorization;
import pbl6.ctsv.mghp.service.authz.MghpContextualRoleContributor;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "ctsv.foundation.enabled", havingValue = "true")
public class MghpAuthzConfiguration implements WebMvcConfigurer {

    private final MghpAuthorization authorization;

    private final MghpPersonalResources resources;

    private final MghpContextualRoleContributor lifecycle;

    public MghpAuthzConfiguration(MghpAuthorization authorization, MghpPersonalResources resources,
            MghpContextualRoleContributor lifecycle) {
        this.authorization = authorization;
        this.resources = resources;
        this.lifecycle = lifecycle;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new MghpAuthorizationInterceptor(authorization, resources))
            .addPathPatterns("/api/ctsv/mghp/**", "/api/ctsv/nen-tang/quan-tri/ky-so/mghp/**")
            .order(-20);
        registry.addInterceptor(new HandlerInterceptor() {
            @Override
            public void afterCompletion(HttpServletRequest r, HttpServletResponse s, Object h, Exception e) {
                if (!Set.of("GET", "HEAD", "OPTIONS").contains(r.getMethod()) && s.getStatus() < 400)
                    lifecycle.invalidateAfterCommit();
            }
        }).addPathPatterns("/api/ctsv/mghp/**");
    }

}
