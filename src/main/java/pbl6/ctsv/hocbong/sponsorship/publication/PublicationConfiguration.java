package pbl6.ctsv.hocbong.sponsorship.publication;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.hocbong.access.HocBongAccess;
import pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter;
import pbl6.ctsv.hocbong.sponsorship.application.ApplicationService;
import pbl6.ctsv.hocbong.sponsorship.council.CouncilRepository;
import pbl6.ctsv.shared.files.ManagedFiles;

@Configuration(value="hbttPublicationConfiguration",proxyBeanMethods=false) @ConditionalOnProperty(name="ctsv.foundation.enabled",havingValue="true")
public class PublicationConfiguration {
 @Bean("hbttPublicationRepository") PublicationRepository repository(JdbcTemplate jdbc,CouncilRepository councils,ObjectMapper json){return new PublicationRepository(jdbc,councils,json);}
 @Bean("hbttPublicationService") PublicationService service(PublicationRepository repo,FoundationRoleAccess roles,FoundationAuthzPort authz,ApplicationService applications,NhatKyHocBongWriter audit,ObjectMapper json,HocBongAccess access,AuthAccess auth,ObjectProvider<ManagedFiles> storage){return new PublicationService(repo,roles,authz,applications,audit,json,Clock.systemUTC(),access,auth,storage);}
}
