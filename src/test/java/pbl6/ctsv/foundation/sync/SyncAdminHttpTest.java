package pbl6.ctsv.foundation.sync;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import pbl6.ctsv.foundation.authz.AuthzWebAdvice.AuthzException;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminHttp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SyncAdminHttpTest {
    private final AuthzAdminHttp http = new AuthzAdminHttp(new ObjectMapper());

    @Test
    void rejectsNulEvenBeforeOrAfterTheTrimmedReason() {
        invalid(() -> SyncAdminHttp.retryReason(http, "{\"reason\":\"\\u0000reason\"}"));
        invalid(() -> SyncAdminHttp.dispatch(http, "{\"scope\":\"ALL\",\"reason\":\"reason\\u0000\"}"));
    }

    @Test
    void canonicalizesSelectionsAndReasonsBeforeComputingReceipt() {
        var input = SyncAdminHttp.dispatch(http, """
                {"scope":"CUSTOM","resources":["students","classes","units"],"reason":"  Lấy dữ liệu  "}
                """);
        assertThat(input.resources()).containsExactly("units", "classes", "students");
        assertThat(input.reason()).isEqualTo("Lấy dữ liệu");
        assertThat(SyncAdminHttp.dispatch(http, """
                {"scope":"ALL","resources":null,"reason":"12345"}
                """)).isEqualTo(SyncAdminHttp.dispatch(http, """
                {"reason":"12345","resources":[],"scope":"ALL"}
                """));
        assertThat(SyncAdminHttp.retryReason(http, "{\"reason\":\"" + "g".repeat(500) + "\"}")).hasSize(500);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{}", "[]", "null", "{\"scope\":\"ALL\",\"reason\":12345}",
            "{\"scope\":\"ALL\",\"reason\":\"12345\",\"actor\":1}",
            "{\"scope\":\"ALL\",\"reason\":\"12345\",\"scope\":\"ALL\"}",
            "{\"scope\":\"ALL\",\"reason\":\"12345\"} {}",
            "{\"scope\":\"all\",\"reason\":\"12345\"}",
            "{\"scope\":\"ALL\",\"reason\":\"12345\",\"resources\":[\"units\"]}",
            "{\"scope\":\"CUSTOM\",\"reason\":\"12345\",\"resources\":[]}",
            "{\"scope\":\"CUSTOM\",\"reason\":\"12345\",\"resources\":[\"units\",\"units\"]}",
            "{\"scope\":\"CUSTOM\",\"reason\":\"12345\",\"resources\":[\" units \"]}",
            "{\"scope\":\"CUSTOM\",\"reason\":\"12345\",\"resources\":[\"student-progress\"]}",
            "{\"scope\":\"CUSTOM\",\"reason\":\"12345\",\"resources\":[\"internal-majors\"]}",
            "{\"scope\":\"CUSTOM\",\"reason\":\"12345\",\"resources\":[null]}",
            "{\"scope\":\"CUSTOM\",\"reason\":\"12345\",\"resources\":\"units\"}",
            "{\"scope\":\"CUSTOM\",\"reason\":\"12345\",\"resources\":[7]}",
            "{\"scope\":\"ALL\",\"reason\":\" 1234 \"}", "{\"scope\":\"ALL\",\"reason\":\"abc\\u0000de\"}"})
    void rejectsMalformedOrAmbiguousDispatch(String body) {
        invalid(() -> SyncAdminHttp.dispatch(http, body));
    }

    @Test
    void retryAcceptsOnlyAReasonAndCanonicalGroupIds() {
        invalid(() -> SyncAdminHttp.retryReason(http, "{\"reason\":\"12345\",\"scope\":\"ALL\"}"));
        invalid(() -> SyncAdminHttp.retryReason(http, "{\"reason\":\"" + "a".repeat(501) + "\"}"));
        invalid(() -> SyncAdminHttp.groupId("1-1-1-1-1"));
        UUID id = UUID.randomUUID();
        assertThat(SyncAdminHttp.groupId(id.toString())).isEqualTo(id);
    }

    @Test
    void historyRejectsAmbiguousFiltersAndUsesBoundedPaging() {
        var defaults = SyncAdminHttp.runs(Map.of());
        assertThat(defaults.page()).isZero();
        assertThat(defaults.size()).isEqualTo(20);
        assertThat(SyncAdminHttp.runs(Map.of("size", values("100"))).size()).isEqualTo(100);
        for (String value : new String[]{"-1","0","101","2147483648","1.0","", "+2"}) {
            invalid(() -> SyncAdminHttp.runs(Map.of("size", values(value))));
        }
        invalid(() -> SyncAdminHttp.runs(Map.of("page", values("-1"))));
        invalid(() -> SyncAdminHttp.runs(Map.of("page", values("0", "1"))));
        invalid(() -> SyncAdminHttp.runs(Map.of("status", values("PARTIAL"))));
        invalid(() -> SyncAdminHttp.runs(Map.of("groupId", values("not-an-id"))));
        invalid(() -> SyncAdminHttp.runs(Map.of("sourceId", values("12"))));
        invalid(() -> SyncAdminHttp.runs(Map.of("resource", values("recognized-course-results"))));
    }

    private static String[] values(String... values) {
        return values;
    }

    private static void invalid(Runnable action) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(AuthzException.class, ex -> {
            assertThat(ex.status()).isEqualTo(400);
            assertThat(ex.errorCode()).isEqualTo("VALIDATION_ERROR");
            assertThat(ex.errors()).isNotEmpty();
        });
    }
}
