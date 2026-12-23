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
    @Bean ShcnFacultyHeadSource shcnFacultyHeadSource(JdbcTemplate jdbc,pbl6.ctsv.foundation.api.FoundationSyncReadPort gate,
      pbl6.ctsv.foundation.api.StaffReferenceSource staff,Environment env){
      return new ShcnFacultyHeadSource(jdbc,gate,staff,env.getProperty("ctsv.shcn.phan-cong-khoa.source-code"));
    }
    @Bean ShcnFacultyAccess shcnFacultyAccess(ShcnFacultyHeadSource heads,pbl6.ctsv.foundation.api.FoundationAuthzPort authz){return new ShcnFacultyAccess(heads,authz);}
    @Bean ShcnParticipantPresence shcnParticipantPresence(JdbcTemplate jdbc,ShcnParticipantRolePort roles,Environment env,pbl6.ctsv.foundation.api.FoundationSyncReadPort gate){
      return new ShcnParticipantPresence(jdbc,roles,env.getProperty("ctsv.shcn.phan-cong-khoa.source-code"),gate);
    }
    @Bean ShcnParticipantAuthorization shcnParticipantAuthorization(pbl6.ctsv.foundation.api.FoundationAuthzPort authz,ShcnParticipantPresence presence){
      return new ShcnParticipantAuthorization(authz,presence);
    }
    @Bean ShcnContextualRoleContributor shcnContextualRoleContributor(ShcnParticipantPresence participants,ShcnFacultyHeadSource heads,org.springframework.transaction.PlatformTransactionManager tx){return new ShcnContextualRoleContributor(participants,heads,tx);}
    @Bean ShcnManagementAccess shcnManagementAccess(pbl6.ctsv.foundation.api.FoundationAuthzPort authz){return new ShcnManagementAccess(authz);}
    @Bean ShcnParticipantRolePort shcnParticipantRolePort(JdbcTemplate jdbc,ObjectMapper json,Environment env) {
        return new JdbcShcnParticipantRoleAdapter(jdbc,json,
            env.getProperty("ctsv.shcn.phan-cong-khoa.source-code"),env.getProperty("ctsv.auth.issuer"));
    }
}
