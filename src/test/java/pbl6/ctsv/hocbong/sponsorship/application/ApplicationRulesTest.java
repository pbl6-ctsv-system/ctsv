package pbl6.ctsv.hocbong.sponsorship.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class ApplicationRulesTest {
    final ObjectMapper json=new ObjectMapper();
    @Test void acceptsExactFileReferencesAndPreservesAnswers()throws Exception{
        var c=ApplicationRules.submit(json.readTree("{\"formId\":\"2\",\"answers\":{\"file\":[\"3\"]},\"files\":[{\"fieldCode\":\"file\",\"fileId\":\"3\",\"sha256\":\""+"a".repeat(64)+"\"}]}"));
        assertThat(c.formId()).isEqualTo(2);assertThat(c.files()).hasSize(1);assertThat(c.answers().path("file").get(0).asText()).isEqualTo("3");
    }
    @Test void rejectsUnknownStudentIdentityAndBadReferences()throws Exception{
        for(String body:new String[]{"{\"formId\":\"2\",\"answers\":{},\"files\":[],\"studentId\":\"4\"}","{\"formId\":2,\"answers\":{},\"files\":[]}","{\"formId\":\"2\",\"answers\":[],\"files\":[]}"})
            assertThatThrownBy(()->ApplicationRules.submit(json.readTree(body))).hasMessage("VALIDATION_ERROR");
    }
    @Test void withdrawalNeedsNonBlankBoundedReason()throws Exception{
        assertThat(ApplicationRules.reason(json.readTree("{\"reason\":\"  Không tham gia  \"}"))).isEqualTo("Không tham gia");
        assertThatThrownBy(()->ApplicationRules.reason(json.readTree("{\"reason\":\" \"}"))).hasMessage("VALIDATION_ERROR");
    }
}
