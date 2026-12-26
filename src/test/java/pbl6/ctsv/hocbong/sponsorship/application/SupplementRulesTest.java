package pbl6.ctsv.hocbong.sponsorship.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class SupplementRulesTest {
    final ObjectMapper json=new ObjectMapper();
    @Test void acceptsContentAndAbsoluteDeadlineWithoutOwnerInput()throws Exception{
        var c=SupplementRules.request(json.readTree("{\"content\":\"  Bổ sung minh chứng  \",\"deadline\":\"2026-12-30T17:00:00+07:00\"}"));
        assertThat(c.content()).isEqualTo("Bổ sung minh chứng");
        assertThat(c.deadline().toInstant().toString()).isEqualTo("2026-12-30T10:00:00Z");
    }
    @Test void rejectsUnknownIdentityBlankOversizeAndLocalTime()throws Exception{
        for(String body:new String[]{"{}","{\"content\":\" \",\"deadline\":\"2026-12-30T10:00:00Z\"}","{\"content\":\"x\",\"deadline\":\"2026-12-30T10:00:00\"}","{\"content\":\"x\",\"deadline\":\"2026-12-30T10:00:00Z\",\"studentId\":\"1\"}"})
            assertThatThrownBy(()->SupplementRules.request(json.readTree(body))).hasMessage("VALIDATION_ERROR");
        assertThatThrownBy(()->SupplementRules.request(json.createObjectNode().put("content","a".repeat(2001)).put("deadline","2026-12-30T10:00:00Z"))).hasMessage("VALIDATION_ERROR");
        for(String date:new String[]{"+10000-01-01T00:00:00Z","0000-01-01T00:00:00Z","9999-12-31T23:59:59-01:00"})
            assertThatThrownBy(()->SupplementRules.request(json.createObjectNode().put("content","Minh chứng").put("deadline",date))).hasMessage("VALIDATION_ERROR");
    }
}
