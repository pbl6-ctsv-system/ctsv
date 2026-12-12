package pbl6.ctsv.hocbong.kkht.cauhinh.nhomctdt.config;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import org.springframework.context.annotation.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.hocbong.kkht.cauhinh.nhomctdt.repository.NhomCtdtRepository;
import pbl6.ctsv.hocbong.kkht.cauhinh.nhomctdt.service.NhomCtdtService;
import pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter;
@Configuration(proxyBeanMethods=false) @ConditionalOnProperty(name="ctsv.foundation.enabled",havingValue="true")
public class NhomCtdtConfiguration {
 @Bean public NhomCtdtRepository nhomCtdtRepository(EntityManager em,JdbcTemplate jdbc){return new NhomCtdtRepository(em,jdbc);}
 @Bean public NhomCtdtService nhomCtdtService(NhomCtdtRepository repo,NhomCtdtDanhMucSource source,AcademicSemesterSource terms,ObjectMapper json,NhatKyHocBongWriter audit){return new NhomCtdtService(repo,source,terms,json,audit,java.time.Clock.systemUTC());}
}
