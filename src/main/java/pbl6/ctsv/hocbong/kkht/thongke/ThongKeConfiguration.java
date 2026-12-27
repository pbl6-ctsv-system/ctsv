package pbl6.ctsv.hocbong.kkht.thongke;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.hocbong.kkht.hocky.service.HocKyHeThongService;

@Configuration(proxyBeanMethods=false) @ConditionalOnProperty(name="ctsv.foundation.enabled",havingValue="true")
public class ThongKeConfiguration {
    @Bean ThongKeExcel thongKeExcel(){return new ThongKeExcel();}
    @Bean ThongKeRepository thongKeRepository(EntityManager em,JdbcTemplate jdbc,ObjectMapper json){return new ThongKeRepository(em,jdbc,json);}
    @Bean ThongKeService thongKeService(ThongKeRepository repo,HocKyHeThongService semesters,ObjectMapper json){return new ThongKeService(repo,semesters,json);}
}
