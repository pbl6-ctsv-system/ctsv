package pbl6.ctsv.hocbong.sponsorship.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import java.time.Clock;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.hocbong.api.*;
import pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter;

@Configuration(value="hbttApplicationConfiguration",proxyBeanMethods=false) @ConditionalOnProperty(name="ctsv.foundation.enabled",havingValue="true")
@Import(pbl6.ctsv.hocbong.sponsorship.review.ReviewConfiguration.class)
public class ApplicationConfiguration {
    @Bean SponsoredAcademicReader sponsoredAcademicReader(StudentAcademicSource source){return new SponsoredAcademicReader(source);}
    @Bean("hbttApplicationRepository") ApplicationRepository applicationRepository(EntityManager em,JdbcTemplate jdbc,ObjectMapper json){return new ApplicationRepository(em,jdbc,json);}
    @Bean("hbttSupplementRepository") SupplementRepository supplementRepository(EntityManager em,JdbcTemplate jdbc,ObjectMapper json){return new SupplementRepository(em,jdbc,json);}
    @Bean("hbttSupplementService") SupplementService supplementService(SupplementRepository repo,ApplicationRepository applications,ApplicationService views,ObjectMapper json,ThongBaoTaiTroAccess notices,BieuMauAccess forms,TepHocBongAccess files,StudentClassSource profiles,FoundationAuthzPort authz,FoundationRoleAccess roles,NhatKyHocBongWriter audit,SponsoredAcademicReader reader){return new SupplementService(repo,applications,views,json,notices,forms,files,profiles,authz,roles,audit,Clock.systemUTC(),reader);}
    @Bean("hbttApplicationService") ApplicationService applicationService(ApplicationRepository repo,ObjectMapper json,ThongBaoTaiTroAccess notices,BieuMauAccess forms,TepHocBongAccess files,StudentClassSource profiles,FoundationAuthzPort authz,FoundationRoleAccess roles,NhatKyHocBongWriter audit){return new ApplicationService(repo,json,notices,forms,files,profiles,authz,roles,audit,Clock.systemUTC());}
}
