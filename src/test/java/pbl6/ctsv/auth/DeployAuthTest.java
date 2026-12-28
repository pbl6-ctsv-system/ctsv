package pbl6.ctsv.auth;

import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.env.MockEnvironment;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DeployAuthTest {
    private final AuthAdministration admin = mock(AuthAdministration.class);
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final AuthDemoBootstrapHook authz = mock(AuthDemoBootstrapHook.class);
    private final MockEnvironment env = new MockEnvironment()
            .withProperty("ctsv.auth.login-rate-limit-enabled","true");

    private DeployAuth runner(boolean bootstrap) {
        var settings = new AuthSettings("https://issuer.invalid","ctsv","demo",Path.of("key"),
                Map.of("demo",Path.of("pub")),Set.of("https://web.invalid"),Set.of("DEMO"),Map.of(),bootstrap);
        return new DeployAuth(admin,settings,jdbc,authz,env);
    }

    @Test void regularStartDoesNotTouchAccounts() {
        runner(false).run(null);
        verifyNoInteractions(jdbc,admin,authz);
    }

    @Test void refusesUnboundedLogin() {
        env.setProperty("ctsv.auth.login-rate-limit-enabled","false");
        assertThrows(IllegalStateException.class, () -> runner(false).run(null));
        verifyNoInteractions(jdbc,admin);
    }

    @Test void refusesCredentialsLeftInRegularService() {
        env.setProperty("CTSV_AUTH_BOOTSTRAP_PASSWORD","unused");
        assertThrows(IllegalStateException.class, () -> runner(false).run(null));
        verifyNoInteractions(jdbc,admin);
    }

    @Test void refusesBootstrapOutsideEmptyDemo() {
        credentials();
        when(authz.isEmptyDemo()).thenReturn(false);
        assertThrows(IllegalStateException.class, () -> runner(true).run(null));
        verifyNoInteractions(admin,jdbc);
    }

    @Test void refusesReplayedBootstrap() {
        credentials();
        when(authz.isEmptyDemo()).thenReturn(true);
        when(jdbc.queryForObject(anyString(),eq(Integer.class))).thenReturn(0);
        when(admin.bootstrap(anyString(),anyString(),any())).thenReturn(false);
        assertThrows(IllegalStateException.class, () -> runner(true).run(null));
        verify(admin).bootstrap(eq("demo.admin"),anyString(),any());
        verify(authz,never()).bindAdministrator(any(),any(),any());
    }

    @Test void bindsNewAccountToConfiguredIssuerAndRequiresEffectiveSyncPermission() {
        credentials();
        var account = java.util.UUID.randomUUID();
        when(authz.isEmptyDemo()).thenReturn(true);
        when(jdbc.queryForObject(anyString(),eq(Integer.class))).thenReturn(0);
        when(admin.bootstrap(anyString(),anyString(),any())).thenAnswer(invocation -> {
            java.util.function.Consumer<java.util.UUID> callback = invocation.getArgument(2);
            callback.accept(account);
            return true;
        });
        doThrow(IllegalStateException.class).doNothing()
                .when(authz).bindAdministrator(eq(account),eq("https://issuer.invalid"),any());
        assertThrows(IllegalStateException.class, () -> runner(true).run(null));
        runner(true).run(null);
        verify(authz,times(2)).bindAdministrator(eq(account),eq("https://issuer.invalid"),any());
    }

    private void credentials() {
        env.setProperty("CTSV_AUTH_BOOTSTRAP_USERNAME","demo.admin");
        env.setProperty("CTSV_AUTH_BOOTSTRAP_PASSWORD",java.util.UUID.randomUUID().toString());
    }
}
