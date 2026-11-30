package pbl6.ctsv.hocbong.kkht.cauhinh.quytac.config;

import pbl6.ctsv.hocbong.kkht.cauhinh.quytac.repository.QuyTacRepository;
import pbl6.ctsv.hocbong.kkht.cauhinh.quytac.service.QuyTacService;
import pbl6.ctsv.hocbong.nhatky.NhatKyHocBongConfiguration;
import pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import java.time.Clock;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;

@org.springframework.context.annotation.Import(NhatKyHocBongConfiguration.class)
@Configuration(proxyBeanMethods=false)
@ConditionalOnProperty(name="ctsv.foundation.enabled",havingValue="true")
public class QuyTacConfiguration {
    @Bean QuyTacRepository quyTacRepository(EntityManager em,JdbcTemplate jdbc){return new QuyTacRepository(em,jdbc);}
    @Bean QuyTacService quyTacService(QuyTacRepository repository,ObjectMapper json,NhatKyHocBongWriter nhatKy){return new QuyTacService(repository,json,Clock.systemUTC(),nhatKy);}
}
