package pbl6.ctsv.drl.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import pbl6.ctsv.drl.dto.DrlView;
import pbl6.ctsv.drl.exception.DrlProblemAdvice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class DrlRequestHeadersTest {
    private static final String PATH = "/api/ctsv/drl/quan-ly/header-contract-test";
    private static final String KEY = "acfe8b22-640f-40fe-919b-1d096540c341";
    private static final String CURRENT = "\"round-12-v4\"";

    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new HeaderContractFixture())
            .setControllerAdvice(new DrlProblemAdvice())
            .build();

    @Test
    void rejectsAnAbsentIfMatch() throws Exception {
        mvc.perform(post(PATH).header("Idempotency-Key", KEY))
                .andExpect(status().isPreconditionRequired())
                .andExpect(jsonPath("$.errorCode").value("PRECONDITION_REQUIRED"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "*", "W/\"round-12-v4\"", "round-12-v4",
            "\"bad tag\"", "\"round-12-v4\", \"round-12-v3\""})
    void rejectsMalformedOrMultipleValidators(String value) throws Exception {
        mvc.perform(post(PATH).header(HttpHeaders.IF_MATCH, value).header("Idempotency-Key", KEY))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("INVALID_PRECONDITION_HEADER"));
    }

    @Test
    void rejectsRepeatedValidatorHeaderLines() throws Exception {
        mvc.perform(post(PATH).header(HttpHeaders.IF_MATCH, CURRENT, CURRENT).header("Idempotency-Key", KEY))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("INVALID_PRECONDITION_HEADER"));
    }

    @Test
    void returnsPreconditionFailedOnlyForAValidNonmatchingTag() throws Exception {
        mvc.perform(post(PATH).header(HttpHeaders.IF_MATCH, "\"round-12-v3\"").header("Idempotency-Key", KEY))
                .andExpect(status().isPreconditionFailed())
                .andExpect(jsonPath("$.errorCode").value("ETAG_MISMATCH"));
    }

    @Test
    void passesTheCurrentTagAndValidKeyToTheCommand() throws Exception {
        mvc.perform(post(PATH).header(HttpHeaders.IF_MATCH, " \t" + CURRENT + " ")
                        .header("Idempotency-Key", KEY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.idempotencyKey").value(KEY));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "acfe8b22-640f-40fe-919b-1d096540C341", "acfe8b22-640f-30fe-919b-1d096540c341",
            "acfe8b22-640f-40fe-719b-1d096540c341", "1-1-4-8-1"})
    void rejectsKeysOutsideTheLowercaseUuidV4Contract(String value) throws Exception {
        mvc.perform(post(PATH).header(HttpHeaders.IF_MATCH, CURRENT).header("Idempotency-Key", value))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"));
    }

    @Test
    void validatesTheKeyWhenRequiredByTheCommand() throws Exception {
        mvc.perform(post(PATH).header(HttpHeaders.IF_MATCH, CURRENT))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"));
    }

    @Test
    void rejectsDuplicateKeyHeaders() throws Exception {
        mvc.perform(post(PATH).header(HttpHeaders.IF_MATCH, CURRENT).header("Idempotency-Key", KEY, KEY))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"));
    }

    @Test
    void rendersAndVerifiesAStrongAggregateEtagRoundTrip() throws Exception {
        var mapper = new ObjectMapper();
        var current = DrlView.render(mapper, Map.of("id", "12"), "round", 12L,
                new byte[] {0, 0, 0, 0, 0, 0, 0, 4}, true);
        var updated = DrlView.render(mapper, Map.of("id", "12"), "round", 12L,
                new byte[] {0, 0, 0, 0, 0, 0, 0, 5}, true);
        assertThat(current.etag()).startsWith("\"drl-round-12-v1-").endsWith("\"");
        assertThat(updated.etag()).isNotEqualTo(current.etag());

        var roundTripMvc = MockMvcBuilders.standaloneSetup(new HeaderContractFixture(current.etag()))
                .setControllerAdvice(new DrlProblemAdvice())
                .build();
        roundTripMvc.perform(post(PATH).header(HttpHeaders.IF_MATCH, current.etag()).header("Idempotency-Key", KEY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.idempotencyKey").value(KEY));
        roundTripMvc.perform(post(PATH).header(HttpHeaders.IF_MATCH, updated.etag()).header("Idempotency-Key", KEY))
                .andExpect(status().isPreconditionFailed())
                .andExpect(jsonPath("$.errorCode").value("ETAG_MISMATCH"));
    }

    @TestComponent
    @RestController
    static class HeaderContractFixture {
        private final String expectedTag;

        HeaderContractFixture() {
            this(CURRENT);
        }

        HeaderContractFixture(String expectedTag) {
            this.expectedTag = expectedTag;
        }

        @PostMapping(PATH)
        Accepted command(HttpServletRequest request) {
            var supplied = DrlRequestHeaders.requireIfMatch(request);
            var key = DrlRequestHeaders.requireIdempotencyKey(request);
            DrlView.requireCurrentTag(supplied, expectedTag);
            return new Accepted(key.toString());
        }
    }

    record Accepted(String idempotencyKey) {}
}
