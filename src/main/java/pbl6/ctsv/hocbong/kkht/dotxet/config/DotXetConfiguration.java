package pbl6.ctsv.hocbong.kkht.dotxet.config;

import pbl6.ctsv.hocbong.access.HocBongAccess;
import pbl6.ctsv.hocbong.api.DauVaoDotXetGuard;
import pbl6.ctsv.hocbong.api.KetQuaXetHoanTatAccess;
import pbl6.ctsv.hocbong.api.QuyTacApDungAccess;
import pbl6.ctsv.hocbong.kkht.dotxet.repository.DotXetRepository;
import pbl6.ctsv.hocbong.kkht.dotxet.service.DauVaoDotXetService;
import pbl6.ctsv.hocbong.kkht.dotxet.service.TruyVanDotXetService;
import pbl6.ctsv.hocbong.kkht.dotxet.service.ChuanBiDotXetService;
import pbl6.ctsv.hocbong.kkht.hocky.repository.HocKyRepository;
import pbl6.ctsv.hocbong.kkht.hocky.service.HocKyService;
import pbl6.ctsv.hocbong.kkht.phamvi.repository.PhamViRepository;
import pbl6.ctsv.hocbong.kkht.phamvi.service.PhamViService;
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

    @Bean
    public TruyVanDotXetService truyVanDotXetService(DotXetRepository repository,HocKyRepository hocKyRepo,HocKyService hocKy,PhamViService phamVi,
            ObjectMapper json) {
        return new TruyVanDotXetService(repository,hocKyRepo,hocKy,phamVi,json);
    }

    @Bean public PhamViRepository phamViRepository(EntityManager em){return new PhamViRepository(em);}
    @Bean public ChuanBiDotXetService chuanBiDotXetService(DotXetRepository repo,TruyVanDotXetService truyVan,
            PhamViService phamVi,QuyTacApDungAccess quyTac,List<DauVaoDotXetGuard> guards,ObjectMapper json){
        return new ChuanBiDotXetService(repo,truyVan,phamVi,quyTac,guards,json);
    }
    @Bean public PhamViService phamViService(PhamViRepository repo,HocKyService hocKy,ScholarshipScopeSource source,KetQuaXetHoanTatAccess completed,ObjectMapper json){return new PhamViService(repo,hocKy,source,completed,json);}
    @Bean public HocKyRepository hocKyRepository(EntityManager em){return new HocKyRepository(em);}
    @Bean public HocKyService hocKyService(HocKyRepository repository,AcademicSemesterSource source){return new HocKyService(repository,source,Clock.systemUTC());}

    @Bean
    public KetQuaXetHoanTatAccess ketQuaXetHoanTatAccess() {
        // No engine/run table exists yet. T06.2 replaces this with the full-pipeline proof provider.
        return new KetQuaXetHoanTatAccess() {
            public java.util.Optional<Proof> lanHoanTatMoiNhat(long dotXetId) { return java.util.Optional.empty(); }
            public java.util.Set<GroupKey> cacNhomDaXet(long hocKyId) { return java.util.Set.of(); }
            public java.util.Set<NhomKey> cacNhomKhoaNganhDaXetNgoaiDot(long period,Long currentRound) { return java.util.Set.of(); }
            public java.util.Set<GroupKey> cacNhomDaXetHocKyFoundation(long hocKyId) { return java.util.Set.of(); }
            public java.util.Set<GroupKey> cacNhomDaXetHocKyFoundationNgoaiDot(long hocKyId,Long currentRound) { return java.util.Set.of(); }
        };
    }

    @Bean
    public DauVaoDotXetService dauVaoDotXetService(DotXetRepository repository,TruyVanDotXetService truyVanDotXet,HocKyRepository hocKyRepo,HocKyService hocKy,PhamViService phamVi,
            KetQuaXetHoanTatAccess completed,pbl6.ctsv.hocbong.api.QuyTacApDungAccess policy,List<DauVaoDotXetGuard> guards,NhatKyHocBongWriter nhatKy) {
        return new DauVaoDotXetService(repository,truyVanDotXet,hocKyRepo,hocKy,phamVi,completed,policy,guards,nhatKy,Clock.systemUTC());
    }

    @Bean
    public HocBongAccess hocBongAccess(PlatformTransactionManager manager, FoundationAccess identities,
            FoundationRoleAccess roles) {
        return new HocBongAccess(manager, identities, roles);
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
