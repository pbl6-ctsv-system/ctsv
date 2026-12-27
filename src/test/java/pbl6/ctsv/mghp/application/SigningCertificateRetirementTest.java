package pbl6.ctsv.mghp.application;

import java.nio.file.Path;
import java.time.Clock;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import pbl6.ctsv.mghp.config.SigningSupportConfiguration;
import pbl6.ctsv.mghp.service.signing.SigningResultSpool;
import pbl6.ctsv.mghp.service.signing.SigningSupportJournal;
import pbl6.ctsv.mghp.service.signing.SigningSupportMaintenance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

class SigningCertificateRetirementTest {
    @TempDir Path spool;

    @Test void certificateAdministrationIsNotOnTheRuntimeClasspath() {
        for (String type : new String[] {
                "controller.signing.SigningCertificateController",
                "service.signing.SigningCertificateService",
                "service.signing.SigningCertificateMonitor"}) {
            assertThatThrownBy(() -> Class.forName("pbl6.ctsv.mghp." + type))
                    .isInstanceOf(ClassNotFoundException.class);
        }
    }

    @Test void incidentRecoveryAndResultSpoolRemainWiredWithoutCertificateAdministration() {
        new ApplicationContextRunner()
                .withUserConfiguration(SigningSupportConfiguration.class)
                .withBean(Clock.class, Clock::systemUTC)
                .withBean(SigningSupportJournal.class, () -> mock(SigningSupportJournal.class))
                .withPropertyValues("ctsv.mghp.signing.enabled=true",
                        "ctsv.mghp.signing.result-spool-dir=" + spool.toAbsolutePath())
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasSingleBean(SigningResultSpool.class);
                    assertThat(context).hasSingleBean(SigningSupportMaintenance.class);
                    assertThat(context).doesNotHaveBean("signingCertificateMonitor");
                });
    }
}
