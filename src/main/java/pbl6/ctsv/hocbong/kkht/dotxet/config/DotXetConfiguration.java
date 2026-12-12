package pbl6.ctsv.hocbong.kkht.dotxet.config;

import pbl6.ctsv.hocbong.access.HocBongAccess;
import pbl6.ctsv.hocbong.api.DauVaoDotXetGuard;
import pbl6.ctsv.hocbong.api.KetQuaXetHoanTatAccess;
import pbl6.ctsv.hocbong.api.QuyTacApDungAccess;
import pbl6.ctsv.hocbong.kkht.dotxet.repository.DotXetRepository;
import pbl6.ctsv.hocbong.kkht.hocky.repository.HocKyRepository;
import pbl6.ctsv.hocbong.kkht.hocky.service.HocKyService;
import pbl6.ctsv.hocbong.kkht.phamvi.repository.PhamViRepository;
import pbl6.ctsv.hocbong.nhatky.NhatKyHocBongConfiguration;
import pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter;
import pbl6.ctsv.hocbong.web.HocBongWebConfiguration;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import java.time.Clock;
import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import pbl6.ctsv.foundation.api.AcademicSemesterSource;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.foundation.api.FoundationRoleAccess;
import pbl6.ctsv.foundation.api.FoundationUsage;
import pbl6.ctsv.foundation.api.ScholarshipScopeSource;

@org.springframework.context.annotation.Import({HocBongWebConfiguration.class,NhatKyHocBongConfiguration.class})
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "ctsv.foundation.enabled", havingValue = "true")
public class DotXetConfiguration {
    @Bean
    public DotXetRepository dotXetRepository(EntityManager em, JdbcTemplate jdbc) {
        return new DotXetRepository(em, jdbc);
    }

    @Bean public PhamViRepository phamViRepository(EntityManager em){return new PhamViRepository(em);}
    @Bean public HocKyRepository hocKyRepository(EntityManager em){return new HocKyRepository(em);}
    @Bean public HocKyService hocKyService(HocKyRepository repository,AcademicSemesterSource source){return new HocKyService(repository,source,Clock.systemUTC());}

    @Bean
    public pbl6.ctsv.hocbong.kkht.xet.service.KetQuaHoanTatService ketQuaXetHoanTatAccess(EntityManager em,JdbcTemplate jdbc,DotXetRepository roots,ObjectMapper json) {
        return new pbl6.ctsv.hocbong.kkht.xet.service.KetQuaHoanTatService(
            new pbl6.ctsv.hocbong.kkht.xet.repository.LanXetRepository(em,jdbc),new pbl6.ctsv.hocbong.kkht.xet.repository.KetQuaRepository(em,jdbc),roots,
            new pbl6.ctsv.hocbong.kkht.cauhinh.quy.repository.QuyRepository(em,jdbc),json);
    }

    @Bean
    public HocBongAccess hocBongAccess(PlatformTransactionManager manager, FoundationAccess identities,
            FoundationRoleAccess roles,pbl6.ctsv.foundation.api.FoundationAuthzPort authz) {
        return new HocBongAccess(manager, identities, roles,authz);
    }

    @Bean
    public FoundationUsage hocBongFoundationUsage(DotXetRepository repository) {
        return new FoundationUsage() {
            @Override
            public boolean semesterUsed(long hocKyNguonId) {
                return repository.semesterUsed(hocKyNguonId);
            }

            @Override
            public boolean processUsed(long processId) {
                return false;
            }
        };
    }

}
