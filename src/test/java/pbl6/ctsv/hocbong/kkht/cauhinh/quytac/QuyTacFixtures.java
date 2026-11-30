package pbl6.ctsv.hocbong.kkht.cauhinh.quytac;
import pbl6.ctsv.hocbong.kkht.cauhinh.quytac.dto.QuyTacDtos;
import pbl6.ctsv.hocbong.kkht.cauhinh.quytac.validation.QuyTacLichSuValidator;
import pbl6.ctsv.hocbong.kkht.cauhinh.quytac.validation.QuyTacValidator;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

final class QuyTacFixtures {
    static final ObjectMapper JSON = new ObjectMapper().findAndRegisterModules();
    private QuyTacFixtures() {}
    static ObjectNode body() {
        try (var input = QuyTacFixtures.class.getResourceAsStream("/fixtures/hocbong/rules/valid-rule.json")) {
            if (input == null) throw new AssertionError("Missing rule fixture");
            return (ObjectNode) JSON.readTree(input);
        } catch (java.io.IOException e) { throw new AssertionError(e); }
    }
    static QuyTacDtos.Command command() { return QuyTacLichSuValidator.command(body()); }
    static ObjectNode bodyV2() {
        try(var input=QuyTacFixtures.class.getResourceAsStream("/fixtures/hocbong/rules/bootstrap-v2.json")){return (ObjectNode)JSON.readTree(input);}
        catch(java.io.IOException e){throw new AssertionError(e);}
    }
    static QuyTacDtos.CommandV2 commandV2(){return QuyTacValidator.command(bodyV2());}
}
