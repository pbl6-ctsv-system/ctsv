package pbl6.ctsv.hocbong.kkht.dotxet;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.hocbong.kkht.dotxet.validation.DauVaoFoundationValidator;
import static org.assertj.core.api.Assertions.*;

class DauVaoFoundationValidatorTest {
    final ObjectMapper json=new ObjectMapper();
    ObjectNode body(){var n=json.createObjectNode().put("semesterId","21").put("catalogRevision",Base64.getUrlEncoder().withoutPadding().encodeToString(new byte[32]))
        .put("ruleVersionId","3").put("applyGraduationEligibility",false).put("programTypeFilter","KHONG_LOC");n.putObject("scope").put("mode","all");return n;}
    @Test void canonicalIdIsExplicitAndOriginalCommandIsNotRewritten(){var raw=body();var before=raw.deepCopy();var command=DauVaoFoundationValidator.tao(raw);assertThat(command.hocKyNguonId()).isEqualTo(21);assertThat(raw).isEqualTo(before);}
    @Test void oldSourceIdDoesNotSilentlySelectAnotherDomain(){var raw=body();raw.remove("semesterId");raw.put("sourceSemesterId","7");assertThatThrownBy(()->DauVaoFoundationValidator.tao(raw)).hasMessage("VALIDATION_ERROR");}
    @Test void mixedDomainsAndUnrecognizedOptionsAreRejected(){assertThatThrownBy(()->DauVaoFoundationValidator.tao(body().put("sourceSemesterId","7"))).hasMessage("VALIDATION_ERROR");assertThatThrownBy(()->DauVaoFoundationValidator.tao(body().put("semesterId",21))).hasMessage("VALIDATION_ERROR");}
}
