package pbl6.ctsv.hocbong.kkht.dotxet.config;

import java.util.List;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.HocVuHocBongTheoKySource;
import pbl6.ctsv.hocbong.access.HocBongAccess;
import pbl6.ctsv.hocbong.api.*;
import pbl6.ctsv.hocbong.kkht.dotxet.controller.ChuanBiNhomHttp;
import pbl6.ctsv.hocbong.kkht.dotxet.service.*;
import pbl6.ctsv.hocbong.kkht.hocvu.service.DuLieuTheoKyService;
import pbl6.ctsv.hocbong.kkht.phamvi.service.PhamViNhomService;

@Configuration(proxyBeanMethods=false)
@ConditionalOnProperty(name="ctsv.foundation.enabled",havingValue="true")
@Import(DotXetNhomConfiguration.class)
public class ChuanBiNhomConfiguration {
    @Bean public ChuanBiNhomService chuanBiNhomService(DotXetNhomService rounds,QuyTacApDungAccess rules,List<DauVaoDotXetGuard> guards,ObjectMapper json){return new ChuanBiNhomService(rounds,rules,guards,json);}
    @Bean public DuLieuTheoKyService duLieuTheoKyService(NguCanhNhomDotXetAccess context,HocVuHocBongTheoKySource source,QuyTacApDungAccess rules,PhamViNhomService catalogue){return new DuLieuTheoKyService(context,source,rules,catalogue);}
    @Bean public ChuanBiNhomHttp chuanBiNhomHttp(AuthAccess auth,HocBongAccess access,ChuanBiNhomService context,DuLieuTheoKyService facts){return new ChuanBiNhomHttp(auth,access,context,facts);}
}
