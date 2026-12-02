package pbl6.ctsv.hocbong.kkht.hocky.config;

import java.time.Clock;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;
import pbl6.ctsv.foundation.api.AcademicSemesterSource;
import pbl6.ctsv.hocbong.kkht.hocky.service.HocKyHeThongService;
import pbl6.ctsv.hocbong.kkht.hocky.service.DoiChieuHocKyService;
import pbl6.ctsv.hocbong.kkht.hocky.repository.HocKyRepository;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "ctsv.foundation.enabled", havingValue = "true")
public class HocKyHeThongConfiguration {
    @Bean public HocKyHeThongService hocKyHeThongService(AcademicSemesterSource source) {
        return new HocKyHeThongService(source, Clock.systemUTC());
    }
    @Bean public DoiChieuHocKyService doiChieuHocKyService(HocKyRepository repository, AcademicSemesterSource source) {
        return new DoiChieuHocKyService(repository, source);
    }
}
