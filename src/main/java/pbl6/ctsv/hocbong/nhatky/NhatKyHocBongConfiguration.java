package pbl6.ctsv.hocbong.nhatky;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods=false)
@ConditionalOnProperty(name="ctsv.foundation.enabled",havingValue="true")
public class NhatKyHocBongConfiguration {
    @Bean NhatKyHocBongWriter nhatKyHocBongWriter(EntityManager em,ObjectMapper json){return new NhatKyHocBongWriter(em,json);}
}
