package pbl6.ctsv.hocbong.kkht.dotxet.validation;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Set;
import pbl6.ctsv.hocbong.kkht.phamvi.validation.PhamViNhomValidator;

public final class DauVaoNhomValidator {
    public record Tao(long semesterId,String catalogRevision,PhamViNhomValidator.Selection scope,long ruleVersionId,boolean applyGraduationEligibility,String programTypeFilter) {}
    public record Sua(String catalogRevision,PhamViNhomValidator.Selection scope,long ruleVersionId,boolean applyGraduationEligibility,String programTypeFilter) {}
    public static Tao tao(JsonNode body) {
        DauVaoDotXetValidator.commandShape(body,Set.of("semesterId","catalogRevision","scope","ruleVersionId","applyGraduationEligibility","programTypeFilter"));
        return new Tao(DauVaoDotXetValidator.textId(body.get("semesterId"),"semesterId"),DauVaoDotXetValidator.revision(body),PhamViNhomValidator.doc(body.get("scope")),
            DauVaoDotXetValidator.textId(body.get("ruleVersionId"),"ruleVersionId"),DauVaoDotXetValidator.graduation(body),DauVaoDotXetValidator.programType(body));
    }
    public static Sua sua(JsonNode body) {
        DauVaoDotXetValidator.commandShape(body,Set.of("catalogRevision","scope","ruleVersionId","applyGraduationEligibility","programTypeFilter"));
        return new Sua(DauVaoDotXetValidator.revision(body),PhamViNhomValidator.doc(body.get("scope")),DauVaoDotXetValidator.textId(body.get("ruleVersionId"),"ruleVersionId"),
            DauVaoDotXetValidator.graduation(body),DauVaoDotXetValidator.programType(body));
    }
    private DauVaoNhomValidator() {}
}
