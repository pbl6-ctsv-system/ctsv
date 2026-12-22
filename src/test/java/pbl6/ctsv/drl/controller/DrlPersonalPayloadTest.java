package pbl6.ctsv.drl.controller;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;
import pbl6.ctsv.drl.exception.DrlProblem;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DrlPersonalPayloadTest {
    @Test
    void preservesRawDecimalAndExplicitNullForTheScoringEngine() {
        var inputs = DrlScorePayload.personalScores(request("""
                {"scores":[{"criterionId":"101","selfScore":"0002.35"},{"criterionId":"102","selfScore":null}]}
                """));
        assertThat(inputs).hasSize(2);
        assertThat(inputs.getFirst().value()).isEqualTo("0002.35");
        assertThat(inputs.get(1).value()).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{}", "{\"scores\":null}", "{\"scores\":{}}",
            "{\"scores\":[{\"criterionId\":\"101\"}]}",
            "{\"scores\":[{\"criterionId\":101,\"selfScore\":null}]}",
            "{\"scores\":[{\"criterionId\":\"01\",\"selfScore\":null}]}",
            "{\"scores\":[{\"criterionId\":\"101\",\"selfScore\":2.3}]}",
            "{\"scores\":[{\"criterionId\":\"101\",\"selfScore\":false}]}",
            "{\"scores\":[{\"criterionId\":\"101\",\"selfScore\":null,\"classScore\":\"1\"}]}",
            "{\"scores\":[],\"actorId\":\"1\"}", "{\"scores\":[],\"scores\":[]}", "{\"scores\":[]} {}"
    })
    void rejectsMissingWrongTypedDuplicateOrUnknownFields(String json) {
        assertThatThrownBy(() -> DrlScorePayload.personalScores(request(json)))
                .isInstanceOfSatisfying(DrlProblem.class,
                        error -> assertThat(error.errorCode()).isEqualTo("VALIDATION_ERROR"));
    }

    @Test
    void requiresUtf8JsonAndEnforcesTheOneMiBLimit() {
        var unsupported = request("{}");
        unsupported.setContentType("text/plain");
        assertThatThrownBy(() -> DrlScorePayload.personalScores(unsupported))
                .isInstanceOfSatisfying(DrlProblem.class,
                        error -> assertThat(error.status().value()).isEqualTo(415));
        assertThatThrownBy(() -> DrlScorePayload.personalScores(request(" ".repeat(1024 * 1024 + 1))))
                .isInstanceOfSatisfying(DrlProblem.class,
                        error -> assertThat(error.status().value()).isEqualTo(413));
    }

    static MockHttpServletRequest request(String body) {
        var request = new MockHttpServletRequest();
        request.setContentType("application/json;charset=UTF-8");
        request.setContent(body.getBytes(StandardCharsets.UTF_8));
        return request;
    }
}
