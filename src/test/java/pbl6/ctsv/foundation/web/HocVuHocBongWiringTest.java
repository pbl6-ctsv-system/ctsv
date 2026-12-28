package pbl6.ctsv.foundation.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.HocVuHocBongSource;
import pbl6.ctsv.foundation.repository.HocVuHocBongRepository;
import pbl6.ctsv.hocbong.api.NguCanhChuanBiDotXetAccess;
import pbl6.ctsv.foundation.api.HocVuHocBongTheoKySource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class HocVuHocBongWiringTest {
    private final ApplicationContextRunner context = new ApplicationContextRunner()
        .withUserConfiguration(FoundationConfiguration.class)
        .withBean(AuthAccess.class, () -> mock(AuthAccess.class))
        .withBean(FoundationAuthzPort.class, () -> mock(FoundationAuthzPort.class))
        .withBean(JdbcTemplate.class, () -> mock(JdbcTemplate.class))
        .withBean(EntityManager.class, () -> mock(EntityManager.class))
        .withBean(PlatformTransactionManager.class, () -> mock(PlatformTransactionManager.class))
        .withBean(ObjectMapper.class, ObjectMapper::new)
        .withBean(NguCanhChuanBiDotXetAccess.class, () -> mock(NguCanhChuanBiDotXetAccess.class))
        .withPropertyValues("ctsv.auth.origins[0]=https://ctsv.test");

    @Test void productionConfigurationsPublishProviderAndConsumerTogether() {
        context.withPropertyValues("ctsv.foundation.enabled=true").run(application -> {
            assertThat(application).hasNotFailed().hasSingleBean(HocVuHocBongSource.class)
                .hasSingleBean(HocVuHocBongTheoKySource.class);
            assertThat(application.getBean(HocVuHocBongSource.class)).isInstanceOf(HocVuHocBongRepository.class);
        });
    }

    @Test void disabledFoundationDoesNotPublishAnUnusableConsumer() {
        context.withPropertyValues("ctsv.foundation.enabled=false").run(application ->
            assertThat(application).hasNotFailed().doesNotHaveBean(HocVuHocBongSource.class)
                .doesNotHaveBean(HocVuHocBongTheoKySource.class));
    }
}
