package pbl6.ctsv.mghp.controller;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.mghp.HandlerException.ConfigFailure;
import pbl6.ctsv.mghp.HandlerException.ConfigurationErrors;
import pbl6.ctsv.mghp.controller.intake.ConfigurationHttp;
import pbl6.ctsv.mghp.controller.policy.PolicyCatalogController;
import pbl6.ctsv.mghp.service.policy.ConfigurationAccess;
import pbl6.ctsv.mghp.service.policy.PolicyCatalogService;
import pbl6.ctsv.mghp.service.policy.PolicyCatalogUseCases;

/** Focused regression for the extracted HTTP boundary; Auth/SQL are mocks. */
class ConfigurationHttpContractTest {

    final ConfigurationHttp http = new ConfigurationHttp(mock(AuthAccess.class), new ObjectMapper());

    private MockHttpServletRequest request(String json) {
        var request = new MockHttpServletRequest("POST", "/api/ctsv/mghp/quan-ly/chinh-sach");
        request.setContentType("application/json");
        request.setContent(json.getBytes(StandardCharsets.UTF_8));
        return request;
    }

    @ParameterizedTest
    @ValueSource(strings = { "{\"code\":\"M1\",\"code\":\"M2\",\"name\":\"Tên chính sách\"}",
            "{\"code\":\"M1\",\"name\":\"Tên chính sách\"} {}",
            "{\"code\":\"M1\",\"name\":\"Tên chính sách\",\"unknown\":true}" })
    void duplicateKeysTrailingTokensAndUnknownFieldsRemainRejected(String input) {
        assertThatThrownBy(() -> http.body(request(input), "code,name")).isInstanceOfSatisfying(ConfigFailure.class,
                failure -> {
                    assertThat(failure.status).isEqualTo(400);
                    assertThat(failure.code).isEqualTo("VALIDATION_ERROR");
                });
    }

    @Test
    void validJsonAndNoStoreEtagBehaviorRemainAvailable() throws Exception {
        var body = http.body(request("{\"code\":\"M1\",\"name\":null}"), "code,name");
        assertThat(body.path("code").asText()).isEqualTo("M1");
        assertThat(body.has("name")).isTrue();
        assertThat(body.get("name").isNull()).isTrue();
        var result = http.response(new pbl6.ctsv.mghp.dto.policy.ConfigurationView(body, "\"revision\""), 200, true,
                null);
        assertThat(result.getHeaders().getETag()).isEqualTo("\"revision\"");
        assertThat(result.getHeaders().getCacheControl()).isEqualTo("no-store");
    }

    @Test
    void duplicatePreconditionIsValidatedWhenTheServiceUsesIt() {
        var request = new MockHttpServletRequest();
        request.addHeader("If-Match", "\"one\"");
        request.addHeader("If-Match", "\"two\"");
        var condition = http.condition(request);
        assertThatThrownBy(condition::value).isInstanceOfSatisfying(ConfigFailure.class,
                failure -> assertThat(failure.field).isEqualTo("If-Match"));
    }

    @Test
    void policyPermissionIsCheckedBeforeParsingTheResourceId() throws Exception {
        var principal = new AuthAccess.Principal("refactor", UUID.randomUUID(), 1);
        var auth = mock(AuthAccess.class);
        when(auth.verifyAccessToken("valid")).thenReturn(principal);
        var gate = mock(ConfigurationAccess.class);
        var catalog = mock(PolicyCatalogService.class);
        doThrow(new FoundationAccess.Failure(403, "FORBIDDEN", "request")).when(gate)
            .manager(eq(principal), eq(false), any());
        var controller = new PolicyCatalogController(new ConfigurationHttp(auth, new ObjectMapper()),
                new PolicyCatalogUseCases(gate, catalog));
        var mvc = MockMvcBuilders.standaloneSetup(controller).setControllerAdvice(new ConfigurationErrors()).build();
        mvc.perform(get("/api/ctsv/mghp/quan-ly/chinh-sach/not-an-id").header("Authorization", "Bearer valid"))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.errorCode").value("FORBIDDEN"));
        verifyNoInteractions(catalog);
    }

}
