package pbl6.ctsv.foundation.repository;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.aop.support.AopUtils;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.dao.PersistenceExceptionTranslationAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.foundation.api.StudentClassSource;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Boot's real repository post-processor, with no DataSource or database connection. */
class StudentClassRepositoryWiringTest {
    @Test void bootsRepositoryWithClassBasedExceptionTranslationProxy() {
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(PersistenceExceptionTranslationAutoConfiguration.class))
                .withPropertyValues("ctsv.foundation.enabled=true", "spring.aop.proxy-target-class=true")
                .withBean(JdbcTemplate.class, () -> mock(JdbcTemplate.class))
                .withUserConfiguration(StudentClassRepository.class)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    var source = context.getBean(StudentClassSource.class);
                    assertThat(AopUtils.isCglibProxy(source)).isTrue();
                    assertThatThrownBy(() -> source.labels(List.of(1L)))
                            .isInstanceOf(IllegalStateException.class)
                            .hasMessage("Student class lookup requires caller transaction");
                    var jdbc = context.getBean(JdbcTemplate.class);
                    // Container lifecycle initialization is expected; the failed transaction guard must issue no SQL.
                    verify(jdbc).afterPropertiesSet();
                    verifyNoMoreInteractions(jdbc);
                });
    }
}
