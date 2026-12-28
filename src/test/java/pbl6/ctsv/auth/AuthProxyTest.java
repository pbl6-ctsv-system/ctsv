package pbl6.ctsv.auth;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.mock.web.MockHttpServletRequest;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class AuthProxyTest {
    private static final String PROXY = "172.30.0.9";
    private static final String CLIENT = "192.0.2.1";
    private static final String ORIGIN = "https://ctsv.home.arpa";

    @Test void loginUsesSingleClientLiteralOnlyFromConfiguredPeer() {
        check("deploy", PROXY, PROXY, CLIENT, CLIENT);
        check("deploy", PROXY, PROXY, "2001:db8:0:0:0:0:0:1", "2001:db8::1");
        check("deploy", PROXY, CLIENT, CLIENT, "192.0.2.5");
        check("local", PROXY, PROXY, PROXY, CLIENT);
        check("deploy", "", PROXY, PROXY, CLIENT);
    }

    @Test void malformedOrMissingHeadersKeepPeerBucket() {
        check("deploy", PROXY, PROXY, PROXY);
        check("deploy", PROXY, PROXY, PROXY, CLIENT, CLIENT);
        for (var value : new String[]{"bad", "999.0.0.1", "192.0.2.1, 192.0.2.2", "::::"})
            check("deploy", PROXY, PROXY, PROXY, value);
    }

    private void check(String profile, String proxy, String peer, String expected, String... headers) {
        var service = mock(AuthService.class);
        var settings = new AuthSettings("issuer", "aud", "kid", Path.of("test"), Map.of(),
                Set.of(ORIGIN), Set.of(), Map.of(), false);
        new ApplicationContextRunner()
                .withPropertyValues("ctsv.auth.enabled=true", "spring.profiles.active="+profile,
                        "CTSV_DEPLOY_PROXY_IP="+proxy)
                .withBean(ObjectMapper.class, () -> new ObjectMapper())
                .withBean(AuthService.class, () -> service)
                .withBean(AuthAdministration.class, () -> mock(AuthAdministration.class))
                .withBean(AuthSettings.class, () -> settings)
                .withUserConfiguration(AuthController.class).run(context -> {
                    var request = new MockHttpServletRequest();
                    request.setRemoteAddr(peer);
                    request.setContentType("application/json");
                    request.setContent("{\"username\":\"user\",\"password\":\"test\"}".getBytes());
                    request.addHeader("Origin", ORIGIN);
                    request.addHeader("X-CSRF-Protection", "1");
                    request.addHeader("Forwarded", "for=192.0.2.6");
                    request.addHeader("X-Forwarded-For", "192.0.2.6");
                    for (var value : headers) request.addHeader("X-Real-IP", value);
                    when(service.login(anyString(), anyString(), anyString())).thenThrow(IllegalStateException.class);
                    var controller = context.getBean(AuthController.class);
                    assertThrows(IllegalStateException.class, () -> controller.login(request));
                    verify(service).login("user", "test", expected);
                });
    }
}
