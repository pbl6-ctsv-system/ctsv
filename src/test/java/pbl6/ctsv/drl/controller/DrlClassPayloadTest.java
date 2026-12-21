package pbl6.ctsv.drl.controller;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;
import pbl6.ctsv.drl.exception.DrlProblem;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DrlClassPayloadTest {
    @Test
    void retainsTheRawClassValueAndExplicitBlank() {
        var rows = DrlClassPayload.scores(request("{\"scores\":[{\"criterionId\":\"101\",\"classScore\":\"2.35\"},"
                + "{\"criterionId\":\"102\",\"classScore\":null}]}"));
        assertThat(rows).hasSize(2);
        assertThat(rows.getFirst().value()).isEqualTo("2.35");
        assertThat(rows.getLast().value()).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"{\"scores\":[{\"criterionId\":\"101\"}]}",
            "{\"scores\":[{\"criterionId\":101,\"classScore\":\"2\"}]}",
            "{\"scores\":[{\"criterionId\":\"101\",\"classScore\":2}]}",
            "{\"scores\":[],\"selfScore\":1}", "{\"scores\":[],\"scores\":[]}", "{\"scores\":[]}{}"})
    void rejectsMissingOrWrongTypesUnknownFieldsDuplicateKeysAndTrailingJson(String body) {
        assertThatThrownBy(() -> DrlClassPayload.scores(request(body))).isInstanceOf(DrlProblem.class);
    }

    @Test
    void acceptsAnEmptyCloseBodyOrEmptyJsonObjectOnly() {
        DrlClassPayload.close(request(""));
        DrlClassPayload.close(request("{}"));
        assertThatThrownBy(() -> DrlClassPayload.close(request("{\"reason\":\"x\"}"))).isInstanceOf(DrlProblem.class);
    }

    private static MockHttpServletRequest request(String body) {
        var request = new MockHttpServletRequest();
        request.setContentType("application/json");
        request.setContent(body.getBytes(StandardCharsets.UTF_8));
        return request;
    }
}
