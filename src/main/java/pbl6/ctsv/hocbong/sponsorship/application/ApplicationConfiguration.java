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

@Configuration(proxyBeanMethods=false) @ConditionalOnProperty(name="ctsv.foundation.enabled",havingValue="true")
public class ApplicationConfiguration {
    @Bean ApplicationRepository applicationRepository(EntityManager em,JdbcTemplate jdbc,ObjectMapper json){return new ApplicationRepository(em,jdbc,json);}
    @Bean ApplicationService applicationService(ApplicationRepository repo,ObjectMapper json,ThongBaoTaiTroAccess notices,BieuMauAccess forms,TepHocBongAccess files,StudentClassSource profiles,FoundationAuthzPort authz,FoundationRoleAccess roles,NhatKyHocBongWriter audit){return new ApplicationService(repo,json,notices,forms,files,profiles,authz,roles,audit,Clock.systemUTC());}
}
