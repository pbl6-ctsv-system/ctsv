package pbl6.ctsv.drl.config;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.mock.env.MockEnvironment;
import pbl6.ctsv.shared.ca.CaDutClient;

import static org.assertj.core.api.Assertions.assertThat;

class DrlSigningConfigurationTest {
    @Test
    void disabledCaDoesNotDependOnWriteOnlyCheckpointSettings() {
        var clients = new DefaultListableBeanFactory().getBeanProvider(CaDutClient.class);
        var environment = new MockEnvironment().withProperty("ctsv.drl.signing.checkpoint-directory", "");
        assertThat(new DrlSigningConfiguration().drlSigningPort(clients, environment).enabled()).isFalse();
    }
}
