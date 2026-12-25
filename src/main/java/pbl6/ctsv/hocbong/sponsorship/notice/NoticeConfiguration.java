package pbl6.ctsv.hocbong.sponsorship.notice;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import java.time.Clock;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.hocbong.api.BieuMauAccess;
import pbl6.ctsv.hocbong.nhatky.*;

@Configuration(proxyBeanMethods=false) @ConditionalOnProperty(name="ctsv.foundation.enabled",havingValue="true")
@Import(NhatKyHocBongConfiguration.class)
public class NoticeConfiguration {
    @Bean NoticeRepository noticeRepository(EntityManager em,JdbcTemplate jdbc,ObjectMapper json){return new NoticeRepository(em,jdbc,json);}
    @Bean NoticeService noticeService(NoticeRepository repo,ObjectMapper json,BieuMauAccess forms,FoundationAuthzPort authz,FoundationRoleAccess roles,NhatKyHocBongWriter audit){return new NoticeService(repo,json,forms,authz,roles,audit,Clock.systemUTC());}
}
