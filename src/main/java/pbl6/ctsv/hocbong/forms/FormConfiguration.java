package pbl6.ctsv.hocbong.forms;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import java.time.Clock;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.FoundationRoleAccess;
import pbl6.ctsv.hocbong.nhatky.*;

@Configuration(proxyBeanMethods=false)
@ConditionalOnProperty(name="ctsv.foundation.enabled",havingValue="true")
@Import(NhatKyHocBongConfiguration.class)
public class FormConfiguration {
    @Bean FormRepository formRepository(EntityManager em,JdbcTemplate jdbc,ObjectMapper json) { return new FormRepository(em,jdbc,json); }
    @Bean FormService formService(FormRepository repo,ObjectMapper json,FoundationAuthzPort authz,FoundationRoleAccess roles,NhatKyHocBongWriter audit) {
        return new FormService(repo,json,authz,roles,audit,Clock.systemUTC());
    }
}
