package pbl6.ctsv.hocbong.kkht.dotxet.validation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.validation.HocBongRequestValidator;

public final class DauVaoFoundationValidator {
    public static DauVaoDotXetValidator.CreateV3 tao(JsonNode body){
        if(body==null||!body.isObject()||body.has("sourceSemesterId")||!body.path("semesterId").isTextual())throw HocBongFailure.invalid("semesterId");
        long id=HocBongRequestValidator.id("semesterId",body.get("semesterId").textValue());
        ObjectNode copy=body.deepCopy();copy.remove("semesterId");copy.put("sourceSemesterId",Long.toString(id));
        return DauVaoDotXetValidator.tao(copy);
    }
    public static DauVaoDotXetValidator.UpdateV3 capNhat(JsonNode body){return DauVaoDotXetValidator.capNhat(body);}
    private DauVaoFoundationValidator(){}
}
