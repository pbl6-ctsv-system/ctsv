package pbl6.ctsv.shcn.phancongtonghop;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.shcn.phancongtonghop.validation.PhanCongTongHopRequests;
import static org.assertj.core.api.Assertions.*;

class BghSigningRequestsTest {
    final ObjectMapper json = new ObjectMapper();
    final PhanCongTongHopRequests requests = new PhanCongTongHopRequests(json);
    final String valid = "{\"expectedVersion\":\"AAAAAAAAAAA=\",\"geometry\":{\"page\":1,\"x\":10,\"y\":20,\"width\":200,\"height\":60}}";

    @Test void signUsesCanonicalVersionAndGeometry() throws Exception {
        var input = requests.kySo(json.readTree(valid));
        assertThat(input.expectedVersion()).hasSize(8);
        assertThat(input.geometry().page()).isEqualTo(1);
        assertThat(input.geometry().width()).isEqualTo(200);
        input.expectedVersion()[0] = 7;
        assertThat(input.expectedVersion()[0]).isZero();
    }
    @Test void rejectsGeometryCoercionAndUnknownFields() throws Exception {
        for (String bad : new String[]{valid.replace("\"page\":1", "\"page\":1.5"), valid.replace("\"x\":10", "\"x\":\"10\""),
                valid.replace("\"width\":200", "\"width\":0"), valid.replace("\"y\":20", "\"y\":-1"),
                valid.replace("\"height\":60", "\"height\":60,\"role\":\"admin\""), valid.replace("\"x\":10", "\"x\":1e999"),
                valid.replace("\"page\":1", "\"page\":2147483648"), valid.replace("\"geometry\":", "\"signerEmail\":\"x@example.test\",\"geometry\":"),
                valid.replace("AAAAAAAAAAA=", "AAAAAAAAAA")}) {
            var body = json.readTree(bad);
            assertThatThrownBy(() -> requests.kySo(body)).hasMessage("VALIDATION_ERROR");
        }
    }
    @Test void reconcileRequiresNonblankBoundedReason() throws Exception {
        var body = json.readTree("{\"expectedVersion\":\"AAAAAAAAAAA=\",\"reason\":\"Kiểm tra sau lỗi lưu\"}");
        assertThat(requests.doiSoat(body).reason()).isEqualTo("Kiểm tra sau lỗi lưu");
        for (String reason : new String[]{"", " \u00a0", "a".repeat(4001)}) {
            var bad = body.deepCopy(); ((com.fasterxml.jackson.databind.node.ObjectNode) bad).put("reason", reason);
            assertThatThrownBy(() -> requests.doiSoat(bad)).hasMessage("VALIDATION_ERROR");
        }
    }
}
