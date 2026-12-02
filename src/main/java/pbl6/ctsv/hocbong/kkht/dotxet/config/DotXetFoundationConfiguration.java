package pbl6.ctsv.hocbong.kkht.dotxet.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.util.List;
import org.springframework.context.annotation.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.ScholarshipScopeSource;
import pbl6.ctsv.hocbong.access.HocBongAccess;
import pbl6.ctsv.hocbong.api.*;
import pbl6.ctsv.hocbong.kkht.dotxet.controller.DotXetFoundationHttp;
import pbl6.ctsv.hocbong.kkht.dotxet.repository.DotXetRepository;
import pbl6.ctsv.hocbong.kkht.dotxet.service.*;
import pbl6.ctsv.hocbong.kkht.hocky.config.HocKyHeThongConfiguration;
import pbl6.ctsv.hocbong.kkht.hocky.repository.HocKyRepository;
import pbl6.ctsv.hocbong.kkht.hocky.service.*;
import pbl6.ctsv.hocbong.kkht.phamvi.repository.PhamViRepository;
import pbl6.ctsv.hocbong.kkht.phamvi.service.*;
import pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter;

@Configuration(proxyBeanMethods=false)
@ConditionalOnProperty(name="ctsv.foundation.enabled",havingValue="true")
@Import(HocKyHeThongConfiguration.class)
public class DotXetFoundationConfiguration {
    @Bean public PhamViFoundationService phamViFoundationService(ScholarshipScopeSource source,HocKyHeThongService hocKy,HocKyRepository legacy,DoiChieuHocKyService crosswalk,KetQuaXetHoanTatAccess completed,ObjectMapper json,PhamViRepository repo){return new PhamViFoundationService(source,hocKy,legacy,crosswalk,completed,json,repo);}
    @Bean public DotXetFoundationService dotXetFoundationService(DotXetRepository repo,TruyVanDotXetService legacy,PhamViService legacyScope,DoiChieuHocKyService crosswalk,HocKyHeThongService hocKy,PhamViFoundationService scope,QuyTacApDungAccess policy,KetQuaXetHoanTatAccess completed,List<DauVaoDotXetGuard> guards,NhatKyHocBongWriter audit,ObjectMapper json){return new DotXetFoundationService(repo,legacy,legacyScope,crosswalk,hocKy,scope,policy,completed,guards,audit,json,Clock.systemUTC());}
    @Bean public DotXetFoundationHttp dotXetFoundationHttp(AuthAccess auth,HocBongAccess access,DotXetFoundationService service,PhamViFoundationService scope,ObjectMapper json){return new DotXetFoundationHttp(auth,access,service,scope,json);}
}
