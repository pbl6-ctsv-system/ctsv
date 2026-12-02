package pbl6.ctsv.foundation.sync;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class HocPhiNguonAdapterTest {
    final ObjectMapper json=new ObjectMapper();
    ObjectNode row(String money){return json.createObjectNode().put("ID","101").put("MaHS","202").put("IDCode","2510").put("SoTien",money);}
    @Test void mapsOnlyApprovedColumnsAndKeepsTheSourceStudentKeyRatherThanMssv(){
        var normalized=HocPhiNguonAdapter.chuanHoa(row("12345678.1234567890"));
        assertThat(normalized.path("source_id").asText()).isEqualTo("101");
        assertThat(normalized.path("data").path("student_record_code").asText()).isEqualTo("202");
        assertThat(normalized.path("data").path("semester_code").asText()).isEqualTo("2510");
        assertThat(normalized.path("data").path("paid_tuition").asText()).isEqualTo("12345678.1234567890");
        assertThat(normalized.path("data").size()).isEqualTo(3);
    }
    @Test void zeroIsMoneyButNullBlankDashNegativeAndExcessPrecisionAreNotConverted(){
        assertThat(HocPhiNguonAdapter.chuanHoa(row("0")).path("data").path("paid_tuition").asText()).isEqualTo("0");
        for(String bad:new String[]{"","-","-1","NaN","1e3","0.12345678901","1000000000000000000"})
            assertThatThrownBy(()->HocPhiNguonAdapter.chuanHoa(row(bad))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->HocPhiNguonAdapter.chuanHoa(row("1").putNull("SoTien"))).isInstanceOf(IllegalArgumentException.class);
    }
    @Test void noImplicitSemesterSuffixAndNoAlternativeCollectionAmount(){
        assertThatThrownBy(()->HocPhiNguonAdapter.chuanHoa(row("1").put("IDCode","251"))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->HocPhiNguonAdapter.chuanHoa(row("1").put("Sotienthu","2"))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->HocPhiNguonAdapter.chuanHoa(row("1").put("ID","9223372036854775808"))).isInstanceOf(IllegalArgumentException.class);
    }
    @Test void recordCodeUsesTheExistingTextContractAndKeepsLeadingZeros(){
        for(String code:new String[]{"001","HS-A"})assertThat(HocPhiNguonAdapter.chuanHoa(row("1").put("MaHS",code)).path("data").path("student_record_code").asText()).isEqualTo(code);
        for(String bad:new String[]{""," ","X".repeat(129)})assertThatThrownBy(()->HocPhiNguonAdapter.chuanHoa(row("1").put("MaHS",bad))).isInstanceOf(IllegalArgumentException.class);
    }
    @Test void doesNotModifyRawPayload(){var raw=row("12.30");var copy=raw.deepCopy();HocPhiNguonAdapter.chuanHoa(raw);assertThat(raw).isEqualTo(copy);}
}
