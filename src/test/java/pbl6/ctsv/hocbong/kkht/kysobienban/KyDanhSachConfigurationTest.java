package pbl6.ctsv.hocbong.kkht.kysobienban;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.hocbong.api.PhienHoiDongAccess;
import pbl6.ctsv.hocbong.files.TepHocBongService;
import pbl6.ctsv.hocbong.tailieu.service.TaiLieuService;
import pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class KyDanhSachConfigurationTest {
    @Test void actualSpringWiringKeepsOneMinutesBeanAndASeparateTwoStepEngine(){
        try(var c=new AnnotationConfigApplicationContext()){
            c.getEnvironment().getPropertySources().addFirst(new MapPropertySource("SYN",Map.of("ctsv.foundation.enabled","true","ctsv.hocbong.signing.worker.enabled","false")));
            c.registerBean(jakarta.persistence.EntityManager.class,()->mock(jakarta.persistence.EntityManager.class));
            c.registerBean(org.springframework.jdbc.core.JdbcTemplate.class,()->mock(org.springframework.jdbc.core.JdbcTemplate.class));
            c.registerBean(org.springframework.transaction.PlatformTransactionManager.class,()->mock(org.springframework.transaction.PlatformTransactionManager.class));
            c.registerBean(pbl6.ctsv.foundation.api.SigningIdentityPort.class,()->mock(pbl6.ctsv.foundation.api.SigningIdentityPort.class));
            c.registerBean(FoundationAccess.class,()->mock(FoundationAccess.class));c.registerBean(FoundationRoleAccess.class,()->mock(FoundationRoleAccess.class));
            c.registerBean(FoundationAuthzPort.class,()->mock(FoundationAuthzPort.class));c.registerBean(AuthAccess.class,()->mock(AuthAccess.class));
            c.registerBean(com.fasterxml.jackson.databind.ObjectMapper.class,()->new com.fasterxml.jackson.databind.ObjectMapper());
            c.registerBean(NhatKyHocBongWriter.class,()->mock(NhatKyHocBongWriter.class));c.registerBean(TaiLieuService.class,()->mock(TaiLieuService.class));
            c.registerBean(TepHocBongService.class,()->mock(TepHocBongService.class));c.registerBean(PhienHoiDongAccess.class,()->mock(PhienHoiDongAccess.class));
            c.registerBean(pbl6.ctsv.hocbong.kkht.hocky.service.HocKyHeThongService.class,()->mock(pbl6.ctsv.hocbong.kkht.hocky.service.HocKyHeThongService.class));
            c.register(KyBienBanConfiguration.class,KyDanhSachConfiguration.class,KyBienBanController.class,KyDanhSachController.class,KetQuaCongBoController.class);c.refresh();
            assertThat(c.getBeansOfType(KyBienBanService.class)).hasSize(1);assertThat(c.getBean(KyBienBanService.class).plan).isEqualTo(KyHoSoPlan.MINUTES);
            assertThat(c.getBean(KyDanhSachService.class).signing.plan).isEqualTo(KyHoSoPlan.AWARDS);assertThat(c.getBean(KyDanhSachService.class).signing.plan.size).isEqualTo(2);
            assertThat(c.getBeansOfType(KyBienBanConfiguration.Scheduler.class)).isEmpty();
        }
    }
}
