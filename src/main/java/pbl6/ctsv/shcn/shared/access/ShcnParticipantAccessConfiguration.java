package pbl6.ctsv.shcn.shared.access;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;

@Configuration(proxyBeanMethods=false)
@ConditionalOnProperty(name="ctsv.shcn.persistence.enabled",havingValue="true")
public class ShcnParticipantAccessConfiguration {
    @Bean ShcnParticipantRolePort shcnParticipantRolePort(JdbcTemplate jdbc,ObjectMapper json,Environment env) {
        return new JdbcShcnParticipantRoleAdapter(jdbc,json,
            env.getProperty("ctsv.shcn.phan-cong-khoa.source-code"),env.getProperty("ctsv.auth.issuer"));
    }
}
