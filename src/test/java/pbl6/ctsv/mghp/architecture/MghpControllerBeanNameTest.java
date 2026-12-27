package pbl6.ctsv.mghp.architecture;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.AnnotatedGenericBeanDefinition;
import org.springframework.beans.factory.support.SimpleBeanDefinitionRegistry;
import org.springframework.context.annotation.AnnotationBeanNameGenerator;

class MghpControllerBeanNameTest {

    @Test
    void intakeServiceDoesNotUseTheScholarshipServiceBeanName() {
        var definition = new AnnotatedGenericBeanDefinition(
                pbl6.ctsv.mghp.service.intake.ApplicationService.class);
        var generator = new AnnotationBeanNameGenerator();

        // The scholarship ApplicationConfiguration declares @Bean applicationService(...).
        assertThat(generator.generateBeanName(definition, new SimpleBeanDefinitionRegistry()))
                .isNotEqualTo("applicationService");
    }

    @Test
    void intakeControllerDoesNotCollideWithScholarshipApplicationController() {
        var generator = new AnnotationBeanNameGenerator();
        var registry = new SimpleBeanDefinitionRegistry();
        var intake = new AnnotatedGenericBeanDefinition(
                pbl6.ctsv.mghp.controller.intake.ApplicationController.class);
        var scholarship = new AnnotatedGenericBeanDefinition(
                pbl6.ctsv.hocbong.sponsorship.application.ApplicationController.class);

        assertThat(generator.generateBeanName(intake, registry))
                .isNotEqualTo(generator.generateBeanName(scholarship, registry));
    }
}
