package pbl6.ctsv.hocbong.kkht.dotxet.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.util.List;
import org.springframework.context.annotation.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.NhomHocBongSource;
import pbl6.ctsv.hocbong.access.HocBongAccess;
import pbl6.ctsv.hocbong.api.*;
import pbl6.ctsv.hocbong.kkht.dotxet.controller.DotXetNhomHttp;
import pbl6.ctsv.hocbong.kkht.dotxet.repository.DotXetRepository;
import pbl6.ctsv.hocbong.kkht.dotxet.service.*;
import pbl6.ctsv.hocbong.kkht.hocky.service.HocKyHeThongService;
import pbl6.ctsv.hocbong.kkht.phamvi.repository.PhamViRepository;
import pbl6.ctsv.hocbong.kkht.phamvi.service.*;
import pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter;

@Configuration(proxyBeanMethods=false)
@ConditionalOnProperty(name="ctsv.foundation.enabled",havingValue="true")
@Import(DotXetFoundationConfiguration.class)
public class DotXetNhomConfiguration {
    @Bean public PhamViNhomService phamViNhomService(NhomHocBongSource source,HocKyHeThongService hocKy,PhamViFoundationService old,
            KetQuaXetHoanTatAccess completed,ObjectMapper json,PhamViRepository repo){return new PhamViNhomService(source,hocKy,old,completed,json,repo);}
    @Bean public DotXetNhomService dotXetNhomService(DotXetRepository repo,PhamViRepository scopes,DotXetFoundationService canonical,HocKyHeThongService hocKy,
            PhamViNhomService scope,QuyTacApDungAccess policy,List<DauVaoDotXetGuard> guards,NhatKyHocBongWriter audit,ObjectMapper json){
        return new DotXetNhomService(repo,scopes,canonical,hocKy,scope,policy,guards,audit,json,Clock.systemUTC());
    }
    @Bean public DotXetNhomHttp dotXetNhomHttp(AuthAccess auth,HocBongAccess access,DotXetNhomService service,PhamViNhomService scope,ObjectMapper json){return new DotXetNhomHttp(auth,access,service,scope,json);}
}
