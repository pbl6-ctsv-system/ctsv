package pbl6.ctsv.hocbong.kkht.snapshot.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import java.time.Clock;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.hocbong.api.QuyTacApDungAccess;
import pbl6.ctsv.hocbong.kkht.dotxet.repository.DotXetRepository;
import pbl6.ctsv.hocbong.kkht.dotxet.service.TruyVanDotXetService;
import pbl6.ctsv.hocbong.kkht.hocvu.service.HocVuService;
import pbl6.ctsv.hocbong.kkht.snapshot.repository.SnapshotHocVuRepository;
import pbl6.ctsv.hocbong.kkht.snapshot.service.SnapshotHocVuService;
import pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter;

@Configuration(proxyBeanMethods=false)
@ConditionalOnProperty(name="ctsv.foundation.enabled",havingValue="true")
public class SnapshotConfiguration {
    @Bean public SnapshotHocVuRepository snapshotHocVuRepository(EntityManager em,JdbcTemplate jdbc){return new SnapshotHocVuRepository(em,jdbc);}
    @Bean public SnapshotHocVuService snapshotHocVuService(SnapshotHocVuRepository repo,DotXetRepository rounds,
            TruyVanDotXetService query,HocVuService source,QuyTacApDungAccess policy,NhatKyHocBongWriter audit,ObjectMapper json){
        return new SnapshotHocVuService(repo,rounds,query,source,policy,audit,json,Clock.systemUTC());
    }
}
