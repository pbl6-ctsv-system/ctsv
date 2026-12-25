package pbl6.ctsv.hocbong.sponsorship.notice;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.*;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class NoticeRulesTest {
    final ObjectMapper json=new ObjectMapper();
    final String body="""
        {"title":"Học bổng A","content":"Nội dung","conditions":"Điều kiện",
         "sponsorId":"1","academicYear":"2025-2026","awardAmount":"7000000",
         "annualThreshold":"5000000","formId":"2",
         "opensAt":"2026-12-25T07:00:00+07:00","closesAt":"2026-12-26T07:00:00+07:00"}
        """;
    @Test void validatesMoneyWithoutFloatingPointAndNormalizesOffset()throws Exception{
        var c=NoticeRules.notice(json.readTree(body));
        assertThat(c.awardAmount()).isEqualTo("7000000");
        assertThat(c.opensAt()).isEqualTo(OffsetDateTime.parse("2026-12-25T00:00:00Z"));
    }
    @Test void rejectsMoneyYearUnknownFieldsAndReversedWindow()throws Exception{
        for(String invalid:new String[]{body.replace("7000000","-1"),body.replace("7000000","7e6"),
                body.replace("7000000","7.1"),body.replace("2025-2026","2025-2027"),
                body.replace("\"title\"","\"typo\""),body.replace("2026-12-26T07","2026-12-24T07")})
            assertThatThrownBy(()->NoticeRules.notice(json.readTree(invalid))).hasMessage("VALIDATION_ERROR");
    }
    @Test void acceptingIsHalfOpenAndOnlyVisible(){
        var opens=OffsetDateTime.parse("2026-12-25T00:00Z");var closes=opens.plusDays(1);
        assertThat(NoticeRules.accepting("DANG_HIEN",opens,closes,opens)).isTrue();
        assertThat(NoticeRules.accepting("DANG_HIEN",opens,closes,closes)).isFalse();
        assertThat(NoticeRules.accepting("DA_AN",opens,closes,opens)).isFalse();
        assertThat(NoticeRules.accepting("NHAP",opens,closes,opens)).isFalse();
    }
}
