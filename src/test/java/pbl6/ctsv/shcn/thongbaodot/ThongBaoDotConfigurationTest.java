package pbl6.ctsv.shcn.thongbaodot;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.shcn.dotsinhhoat.repository.*;
import pbl6.ctsv.shcn.dotsinhhoat.validation.MauRequests;
import pbl6.ctsv.shcn.shared.access.ShcnNoticeAccess;
import pbl6.ctsv.shcn.shared.signing.PhanCongSigningGateway;
import pbl6.ctsv.shcn.thongbaodot.config.*;
import pbl6.ctsv.shcn.thongbaodot.service.ThongBaoDotService;
import pbl6.ctsv.shcn.thongbaodot.signing.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class ThongBaoDotConfigurationTest {
 @Test void wiresHttpFilesAndWorkerToCanonicalAuthorityWithoutDatabaseAccess(){
  var source=mock(DataSource.class);
  new ApplicationContextRunner().withUserConfiguration(ThongBaoDotConfiguration.class,PhoPhongSigningConfiguration.class)
   .withPropertyValues("ctsv.shcn.persistence.enabled=true")
   .withBean(JdbcTemplate.class,()->new JdbcTemplate(source)).withBean(ObjectMapper.class,ObjectMapper::new)
   .withBean(EntityManager.class,()->mock(EntityManager.class))
   .withBean(PlatformTransactionManager.class,ThongBaoDotServiceTest.Tx::new)
   .withBean(AuthAccess.class,()->mock(AuthAccess.class))
   .withBean(pbl6.ctsv.foundation.api.SigningIdentityPort.class,()->mock(pbl6.ctsv.foundation.api.SigningIdentityPort.class))
   .withBean(FoundationAccess.class,()->mock(FoundationAccess.class))
   .withBean(FoundationAuthzPort.class,()->mock(FoundationAuthzPort.class))
   .withBean(PhanCongSigningGateway.class,()->mock(PhanCongSigningGateway.class))
   .withBean(DotRepository.class,()->mock(DotRepository.class)).withBean(MauRepository.class,()->mock(MauRepository.class))
   .withBean(MauRequests.class,MauRequests::new)
   .run(context->assertThat(context).hasNotFailed().hasSingleBean(ShcnNoticeAccess.class)
    .hasSingleBean(ThongBaoDotService.class).hasSingleBean(PhoPhongSigningService.class)
    .hasSingleBean(PhoPhongSigningWorker.class).hasSingleBean(ShcnThongBaoFileReadPolicy.class));
  verifyNoInteractions(source);
 }
}
