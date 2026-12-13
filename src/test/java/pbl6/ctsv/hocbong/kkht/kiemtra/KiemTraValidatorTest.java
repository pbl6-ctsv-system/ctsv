package pbl6.ctsv.hocbong.kkht.kiemtra;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.kiemtra.validation.KiemTraValidator;
import static org.assertj.core.api.Assertions.*;

class KiemTraValidatorTest {
    final ObjectMapper json = new ObjectMapper();

    @Test void requestChangesRequiresVisibleReasonAndPreservesVietnamese() throws Exception {
        assertThat(KiemTraValidator.yeuCauSua(json.readTree("{\"reason\":\"  Kiểm tra lại số tiền\nđã cấp  \"}".replace("\n", "\\n"))))
                .isEqualTo("Kiểm tra lại số tiền\nđã cấp");
    }

    static Stream<String> invalidReasons() {
        return Stream.of("{}", "[]", "null", "{\"reason\":null}", "{\"reason\":17}",
                "{\"reason\":\"  \"}", "{\"reason\":\"x\",\"actorId\":\"2\"}",
                "{\"reason\":\"x\\u0000y\"}", "{\"reason\":\"" + "x".repeat(2001) + "\"}");
    }

    @ParameterizedTest @MethodSource("invalidReasons")
    void rejectsInvalidReasonOrMassAssignment(String value) throws Exception {
        var node = json.readTree(value);
        assertThatThrownBy(() -> KiemTraValidator.yeuCauSua(node)).isInstanceOf(HocBongFailure.class);
    }

    @Test void confirmationAcceptsNoBusinessOverrides() throws Exception {
        KiemTraValidator.xacNhan(json.readTree("{}"));
        for (String body : new String[]{"[]", "null", "{\"state\":\"confirmed\"}", "{\"force\":true}"}) {
            var node = json.readTree(body);
            assertThatThrownBy(() -> KiemTraValidator.xacNhan(node)).isInstanceOf(HocBongFailure.class);
        }
    }

    @Test void exactSubmissionReferencesAndStrongDocumentTagAreRequired() throws Exception {
        String body="{\"revisionId\":\"1\",\"documentId\":\"2\",\"documentVersionId\":\"3\",\"documentSha256\":\""+"a".repeat(64)+"\",\"documentEtag\":\"\\\"tag\\\"\"}";
        var command=KiemTraValidator.gui(json.readTree(body));
        assertThat(command.revisionId()).isEqualTo(1);assertThat(command.documentVersionId()).isEqualTo(3);
        for(String invalid:new String[]{body.replace("\"revisionId\":\"1\"","\"revisionId\":1"),body.replace("\\\"tag\\\"","W/\\\"tag\\\""),body.replace("\"documentId\":\"2\"","\"documentId\":\"0\""),body.replace("\"revisionId\":\"1\"","\"reviewerId\":\"4\",\"revisionId\":\"1\"")}) {
            var node=json.readTree(invalid);assertThatThrownBy(() -> KiemTraValidator.gui(node)).isInstanceOf(HocBongFailure.class);
        }
        assertThatThrownBy(() -> KiemTraValidator.yeuCauSua(json.readTree("{\"reason\":\"\\u000btext\"}"))).isInstanceOf(HocBongFailure.class);
    }
}
