package pbl6.ctsv.hocbong.sponsorship.application;

import java.io.IOException;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.context.annotation.*;
import org.springframework.core.type.classreading.MetadataReader;
import org.springframework.core.type.filter.AssignableTypeFilter;
import org.springframework.mock.env.MockEnvironment;
import pbl6.ctsv.CtsvApplication;
import static org.assertj.core.api.Assertions.*;

/** Production component/bean registration only: never refreshes a context or opens a datasource. */
class SponsoredApplicationBeanRegistrationTest {
    private final MockEnvironment environment=new MockEnvironment().withProperty("ctsv.foundation.enabled","true").withProperty("ctsv.files.enabled","true").withProperty("ctsv.mghp.applications.enabled","true");
    @Test void productionComponentScanHasNoNameCollisions(){
        var registry=new DefaultListableBeanFactory();registry.setAllowBeanDefinitionOverriding(false);
        String productionRoot=CtsvApplication.class.getProtectionDomain().getCodeSource().getLocation().toExternalForm();
        var scanner=new ClassPathBeanDefinitionScanner(registry){
            @Override protected boolean isCandidateComponent(MetadataReader reader)throws IOException{
                return reader.getResource().getURL().toExternalForm().startsWith(productionRoot)&&super.isCandidateComponent(reader);
            }
        };
        scanner.setEnvironment(environment);
        // The test exercises scan/registration, without boot auto-configuration or test @Configurations.
        scanner.addExcludeFilter(new AssignableTypeFilter(CtsvApplication.class));
        assertThatCode(()->scanner.scan("pbl6.ctsv")).doesNotThrowAnyException();
        assertThat(registry.getBeanDefinition("mghpApplicationController").getBeanClassName()).isEqualTo("pbl6.ctsv.mghp.controller.intake.ApplicationController");
        assertThat(registry.getBeanDefinition("hbttApplicationController").getBeanClassName()).isEqualTo(ApplicationController.class.getName());
        assertThat(registry.getBeanDefinition("hbttReviewController").getBeanClassName()).isEqualTo(pbl6.ctsv.hocbong.sponsorship.review.ReviewController.class.getName());
    }
    @Test void sponsoredFactoryBeansCoexistWithMghpServicesWithoutOverriding(){
        try(var context=new AnnotationConfigApplicationContext()){
            context.setAllowBeanDefinitionOverriding(false);context.setEnvironment(environment);
            context.register(ApplicationConfiguration.class,pbl6.ctsv.mghp.service.intake.ApplicationService.class,pbl6.ctsv.mghp.service.intake.SupplementService.class);
            var parser=new ConfigurationClassPostProcessor();parser.setEnvironment(environment);
            assertThatCode(()->parser.postProcessBeanDefinitionRegistry(context)).doesNotThrowAnyException();
            for(String name:List.of("hbttApplicationRepository","hbttApplicationService","hbttSupplementRepository","hbttSupplementService","hbttReviewRepository","hbttReviewService"))assertThat(context.containsBeanDefinition(name)).as(name).isTrue();
            assertThat(context.getBeanDefinition("mghpApplicationService").getBeanClassName()).isEqualTo("pbl6.ctsv.mghp.service.intake.ApplicationService");
            assertThat(context.getBeanDefinition("supplementService").getBeanClassName()).isEqualTo("pbl6.ctsv.mghp.service.intake.SupplementService");
            assertThat(context.isActive()).isFalse();
        }
    }
}
