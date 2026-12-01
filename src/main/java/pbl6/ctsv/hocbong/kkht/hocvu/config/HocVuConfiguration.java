package pbl6.ctsv.hocbong.kkht.hocvu.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import pbl6.ctsv.foundation.api.HocVuHocBongSource;
import pbl6.ctsv.hocbong.api.NguCanhChuanBiDotXetAccess;
import pbl6.ctsv.hocbong.kkht.hocvu.service.HocVuService;

@Configuration(proxyBeanMethods=false)
@ConditionalOnProperty(name="ctsv.foundation.enabled",havingValue="true")
public class HocVuConfiguration {
    @Bean public HocVuService hocVuService(NguCanhChuanBiDotXetAccess context,HocVuHocBongSource source){return new HocVuService(context,source);}
}
