package pbl6.ctsv.hocbong.kkht.dotxet;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import pbl6.ctsv.hocbong.kkht.dotxet.validation.DauVaoNhomValidator;
import pbl6.ctsv.hocbong.kkht.phamvi.validation.PhamViNhomValidator;
import static org.assertj.core.api.Assertions.*;

class DauVaoNhomValidatorTest {
    final ObjectMapper json=new ObjectMapper();
    String body(){return "{\"semesterId\":\"21\",\"catalogRevision\":\""+"A".repeat(43)+"\",\"scope\":{\"mode\":\"groups\",\"groups\":[{\"cohortId\":\"2\",\"internalMajorId\":\"30\"},{\"cohortId\":\"1\",\"internalMajorId\":\"20\"}]},\"ruleVersionId\":\"5\",\"applyGraduationEligibility\":false,\"programTypeFilter\":\"KHONG_LOC\"}";}
    @Test void commandHasExplicitCanonicalTermAndSortedCohortInternalMajorKeys()throws Exception{
        var c=DauVaoNhomValidator.tao(json.readTree(body()));assertThat(c.semesterId()).isEqualTo(21);
        assertThat(c.scope().groups()).containsExactly(new PhamViNhomValidator.Key(1,20),new PhamViNhomValidator.Key(2,30));
    }
    @ParameterizedTest @ValueSource(strings={
        "{\"mode\":\"all\",\"groups\":[]}","{\"mode\":\"groups\",\"groups\":[]}",
        "{\"mode\":\"groups\",\"groups\":[{\"cohortId\":1,\"internalMajorId\":\"20\"}]}",
        "{\"mode\":\"groups\",\"groups\":[{\"cohortId\":\"01\",\"internalMajorId\":\"20\"}]}",
        "{\"mode\":\"groups\",\"groups\":[{\"cohortId\":\"1\",\"nationalMajorId\":\"20\"}]}",
        "{\"mode\":\"groups\",\"groups\":[{\"cohortId\":\"1\",\"internalMajorId\":\"20\",\"programmeIds\":[\"30\"]}]}",
        "{\"mode\":\"groups\",\"groups\":[{\"cohortId\":\"1\",\"internalMajorId\":\"20\"},{\"cohortId\":\"1\",\"internalMajorId\":\"20\"}]}"})
    void subsetOldDomainAllAndDuplicateKeysAreRejected(String scope)throws Exception{
        var node=json.readTree(body());((com.fasterxml.jackson.databind.node.ObjectNode)node).set("scope",json.readTree(scope));
        assertThatThrownBy(()->DauVaoNhomValidator.tao(node)).isInstanceOfSatisfying(pbl6.ctsv.hocbong.exception.HocBongFailure.class,error->{assertThat(error.status()).isEqualTo(400);assertThat(error.code()).isEqualTo("VALIDATION_ERROR");});
    }
    @Test void createRejectsWrongSemesterDomainAndUnsupportedProperties()throws Exception{
        var n=(com.fasterxml.jackson.databind.node.ObjectNode)json.readTree(body());n.put("sourceSemesterId","7");
        assertThatThrownBy(()->DauVaoNhomValidator.tao(n)).isInstanceOfSatisfying(pbl6.ctsv.hocbong.exception.HocBongFailure.class,error->{assertThat(error.status()).isEqualTo(400);assertThat(error.code()).isEqualTo("VALIDATION_ERROR");});
    }
    @Test void updateCannotChangeSemesterAndRequiresRealBooleanAndCanonicalRevision()throws Exception{
        var n=(com.fasterxml.jackson.databind.node.ObjectNode)json.readTree(body());
        assertThatThrownBy(()->DauVaoNhomValidator.sua(n)).isInstanceOfSatisfying(pbl6.ctsv.hocbong.exception.HocBongFailure.class,error->{assertThat(error.status()).isEqualTo(400);assertThat(error.code()).isEqualTo("VALIDATION_ERROR");});n.remove("semesterId");
        assertThat(DauVaoNhomValidator.sua(n).applyGraduationEligibility()).isFalse();
        n.put("applyGraduationEligibility","false");assertThatThrownBy(()->DauVaoNhomValidator.sua(n)).isInstanceOfSatisfying(pbl6.ctsv.hocbong.exception.HocBongFailure.class,error->{assertThat(error.status()).isEqualTo(400);assertThat(error.code()).isEqualTo("VALIDATION_ERROR");});
        n.put("applyGraduationEligibility",true);n.put("catalogRevision","A".repeat(42)+"B");assertThatThrownBy(()->DauVaoNhomValidator.sua(n)).isInstanceOfSatisfying(pbl6.ctsv.hocbong.exception.HocBongFailure.class,error->{assertThat(error.status()).isEqualTo(400);assertThat(error.code()).isEqualTo("VALIDATION_ERROR");});
    }
}
