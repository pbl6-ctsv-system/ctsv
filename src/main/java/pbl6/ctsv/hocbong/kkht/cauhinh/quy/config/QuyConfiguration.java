package pbl6.ctsv.hocbong.kkht.cauhinh.quy.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import java.time.Clock;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.foundation.api.HocVuHocBongTheoKySource;
import pbl6.ctsv.hocbong.api.NguCanhNhomDotXetAccess;
import pbl6.ctsv.hocbong.api.DauVaoDotXetGuard;
import pbl6.ctsv.hocbong.kkht.cauhinh.quy.repository.QuyRepository;
import pbl6.ctsv.hocbong.kkht.cauhinh.quy.service.QuyService;
import pbl6.ctsv.hocbong.kkht.dotxet.config.ChuanBiNhomConfiguration;
import pbl6.ctsv.hocbong.kkht.dotxet.service.DotXetNhomService;
import pbl6.ctsv.hocbong.kkht.phamvi.service.PhamViNhomService;
import pbl6.ctsv.hocbong.nhatky.*;

@Configuration(proxyBeanMethods=false)
@ConditionalOnProperty(name="ctsv.foundation.enabled",havingValue="true")
@Import({ChuanBiNhomConfiguration.class,NhatKyHocBongConfiguration.class})
public class QuyConfiguration {
    @Bean public pbl6.ctsv.hocbong.kkht.cauhinh.quy.repository.SoDuDauKyRepository soDuDauKyRepository(EntityManager em,JdbcTemplate jdbc){return new pbl6.ctsv.hocbong.kkht.cauhinh.quy.repository.SoDuDauKyRepository(em,jdbc);}
    @Bean public pbl6.ctsv.hocbong.kkht.cauhinh.quy.service.SoDuDauKyService soDuDauKyService(
        pbl6.ctsv.hocbong.kkht.cauhinh.nhomctdt.repository.NhomCtdtRepository groups,QuyRepository funds,
        pbl6.ctsv.hocbong.kkht.cauhinh.quy.repository.SoDuDauKyRepository repo,pbl6.ctsv.hocbong.api.QuyTacApDungAccess rules,
        pbl6.ctsv.hocbong.kkht.dotxet.repository.DotXetRepository rounds,pbl6.ctsv.foundation.api.AcademicSemesterSource terms,
        java.util.List<DauVaoDotXetGuard> guards,ObjectMapper json,NhatKyHocBongWriter audit){
        return new pbl6.ctsv.hocbong.kkht.cauhinh.quy.service.SoDuDauKyService(groups,funds,repo,rules,rounds,terms,guards,json,audit,Clock.systemUTC());
    }
    @Bean public QuyRepository quyRepository(EntityManager em,JdbcTemplate jdbc){return new QuyRepository(em,jdbc);}
    @Bean public QuyService quyService(QuyRepository repo,DotXetNhomService rounds,NguCanhNhomDotXetAccess contexts,PhamViNhomService catalogue,
            HocVuHocBongTheoKySource facts,ObjectMapper json,NhatKyHocBongWriter audit,java.util.List<DauVaoDotXetGuard> guards){return new QuyService(repo,rounds,contexts,catalogue,facts,json,audit,Clock.systemUTC(),guards);}
}
