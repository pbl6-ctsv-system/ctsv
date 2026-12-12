package pbl6.ctsv.hocbong.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.util.StringUtils;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.filter.CorsFilter;

@Configuration(proxyBeanMethods=false)
@ConditionalOnProperty(name="ctsv.foundation.enabled",havingValue="true")
public class HocBongWebConfiguration implements org.springframework.web.servlet.config.annotation.WebMvcConfigurer {
    @Override public void extendMessageConverters(List<org.springframework.http.converter.HttpMessageConverter<?>> converters){converters.addFirst(new BanXuatExcelHttpConverter());}
    @Bean
    public FilterRegistrationBean<CorsFilter> hocBongCors(Environment environment) {
        List<String> origins = Binder.get(environment)
                .bind("ctsv.auth.origins", Bindable.listOf(String.class))
                .orElseThrow(() -> new IllegalStateException("Auth origins required"));
        var policy = new CorsConfiguration();
        policy.setAllowedOrigins(origins);
        policy.setAllowCredentials(true);
        policy.setAllowedMethods(List.of("GET", "POST", "PUT", "OPTIONS"));
        policy.setAllowedHeaders(List.of(HttpHeaders.AUTHORIZATION, HttpHeaders.CONTENT_TYPE, HttpHeaders.IF_MATCH,"Idempotency-Key"));
        policy.setExposedHeaders(List.of(HttpHeaders.ETAG, HttpHeaders.LOCATION,"Idempotency-Replayed"));
        var source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration(HocBongHttp.BASE + "/**", policy);
        CorsFilter filter = new CorsFilter(source) {
            @Override
            protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
                    throws IOException, ServletException {
                response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
                if (StringUtils.startsWithIgnoreCase(request.getContentType(), "multipart/")) {
                    request = new HttpServletRequestWrapper(request) {
                        @Override
                        public String getContentType() {
                            // Skip Spring's eager multipart resolution. HocBongHttp uses the original headers.
                            return MediaType.APPLICATION_OCTET_STREAM_VALUE;
                        }
                    };
                }
                super.doFilterInternal(request, response, chain);
            }
        };
        var registration = new FilterRegistrationBean<>(filter);
        registration.addUrlPatterns(HocBongHttp.BASE + "/*");
        return registration;
    }
}
