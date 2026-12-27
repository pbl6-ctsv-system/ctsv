package pbl6.ctsv.mghp.application;

import jakarta.persistence.EntityManagerFactory;
import java.time.Clock;
import org.junit.jupiter.api.Test;
import org.springframework.boot.LazyInitializationBeanFactoryPostProcessor;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.mghp.controller.intake.ApplicationController;
import pbl6.ctsv.mghp.repository.evaluation.EvaluationRepository;
import pbl6.ctsv.mghp.repository.intake.IntakeRepository;
import pbl6.ctsv.mghp.service.intake.ApplicationService;
import pbl6.ctsv.mghp.service.intake.InboxService;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;


class ApplicationModuleActivationTest {
    @TestConfiguration(proxyBeanMethods=false)
    @Import({EvaluationRepository.class,IntakeRepository.class,InboxService.class})
    static class Module {}

    @TestConfiguration(proxyBeanMethods = false)
    @ComponentScan(basePackageClasses = {ApplicationController.class, ApplicationService.class,
        pbl6.ctsv.hocbong.sponsorship.application.ApplicationController.class})
    static class ApplicationModules {}

    private final ApplicationContextRunner context=new ApplicationContextRunner().withUserConfiguration(Module.class);

    @Test
    void mghpAndScholarshipRegisterTheirApplicationBeansTogether() {
        new ApplicationContextRunner()
            .withUserConfiguration(ApplicationModules.class)
            .withPropertyValues("ctsv.mghp.applications.enabled=true", "ctsv.foundation.enabled=true")
            .withAllowBeanDefinitionOverriding(false)
            // Check registration without instantiating the modules' persistence dependencies.
            .withInitializer(c -> c.addBeanFactoryPostProcessor(new LazyInitializationBeanFactoryPostProcessor()))
            .run(c -> assertThat(c).hasNotFailed()
                .hasSingleBean(ApplicationController.class)
                .hasSingleBean(ApplicationService.class)
                .hasSingleBean(pbl6.ctsv.hocbong.sponsorship.application.ApplicationController.class)
                .hasSingleBean(pbl6.ctsv.hocbong.sponsorship.application.ApplicationService.class));
    }

    @Test void defaultOffDoesNotRequirePersistenceOrClock() {
        context.run(c->{
            assertThat(c).hasNotFailed().doesNotHaveBean(EvaluationRepository.class)
                .doesNotHaveBean(IntakeRepository.class).doesNotHaveBean(InboxService.class);
        });
    }
    @Test void explicitOffDoesNotRequirePersistence() {
        context.withPropertyValues("ctsv.mghp.applications.enabled=false").run(c->{
            assertThat(c).hasNotFailed().doesNotHaveBean(EvaluationRepository.class)
                .doesNotHaveBean(IntakeRepository.class).doesNotHaveBean(InboxService.class);
        });
    }
    @Test void enabledCreatesAllThreeBeansWithPersistenceDependencies() {
        context.withPropertyValues("ctsv.mghp.applications.enabled=true")
            .withBean(JdbcTemplate.class,()->mock(JdbcTemplate.class))
            .withBean(EntityManagerFactory.class,()->mock(EntityManagerFactory.class))
            .withBean(Clock.class,Clock::systemUTC)
            .run(c->assertThat(c).hasNotFailed().hasSingleBean(EvaluationRepository.class)
                .hasSingleBean(IntakeRepository.class).hasSingleBean(InboxService.class));
    }
    @Test void enabledWithoutPersistenceFailsFast() {
        context.withPropertyValues("ctsv.mghp.applications.enabled=true").run(c->assertThat(c).hasFailed());
    }
}
