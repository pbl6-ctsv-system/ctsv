package pbl6.ctsv.hocbong.kkht.dotxet.validation;

import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.phamvi.validation.PhamViValidator;
import pbl6.ctsv.hocbong.validation.HocBongRequestValidator;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.*;

/** Programme selection/hash0.5; keep parsers/hashes0.3/0.4 separate for compatibility. */
public final class DauVaoDotXetValidator {

    public record Create(long hocKyNguonId,String catalogRevision,PhamViValidator.Selection phamVi) {}
    public record Update(String catalogRevision,PhamViValidator.Selection phamVi) {}
    public record CreateV3(long hocKyNguonId,String catalogRevision,PhamViValidator.ProgramSelection phamVi,long phienQuyTacId,boolean applyGraduationEligibility,String programTypeFilter) {}
    public record UpdateV3(String catalogRevision,PhamViValidator.ProgramSelection phamVi,long phienQuyTacId,boolean applyGraduationEligibility,String programTypeFilter) {}
    public static CreateV3 tao(JsonNode body){
        commandShape(body,Set.of("sourceSemesterId","catalogRevision","scope","ruleVersionId","applyGraduationEligibility","programTypeFilter"));
        return new CreateV3(textId(body.get("sourceSemesterId"),"sourceSemesterId"),revision(body),PhamViValidator.selectionV3(body.get("scope")),textId(body.get("ruleVersionId"),"ruleVersionId"),graduation(body),programType(body));
    }
    public static UpdateV3 capNhat(JsonNode body){
        commandShape(body,Set.of("catalogRevision","scope","ruleVersionId","applyGraduationEligibility","programTypeFilter"));
        return new UpdateV3(revision(body),PhamViValidator.selectionV3(body.get("scope")),textId(body.get("ruleVersionId"),"ruleVersionId"),graduation(body),programType(body));
    }
    public static boolean hasConfiguration(JsonNode body){return body!=null&&(body.has("ruleVersionId")||body.has("applyGraduationEligibility")||body.has("programTypeFilter"));}
    private static void commandShape(JsonNode body,Set<String> fields){
        if(body==null||!body.isObject())throw HocBongFailure.invalid("body");
        body.fieldNames().forEachRemaining(k->{if(!fields.contains(k))throw HocBongFailure.invalid(k);});
        for(String k:fields)if(!body.has(k))throw HocBongFailure.invalid(k);
    }
    private static boolean graduation(JsonNode n){if(!n.get("applyGraduationEligibility").isBoolean())throw HocBongFailure.invalid("applyGraduationEligibility");return n.get("applyGraduationEligibility").booleanValue();}
    private static String programType(JsonNode n){var v=n.get("programTypeFilter");if(!v.isTextual()||!Set.of("CN","KS","KHONG_LOC").contains(v.textValue()))throw HocBongFailure.invalid("programTypeFilter");return v.textValue();}

    public static Create create(JsonNode body) {
        shape(body,Set.of("sourceSemesterId","catalogRevision","scope"),"body");
        return new Create(textId(body.get("sourceSemesterId"),"sourceSemesterId"),revision(body),PhamViValidator.selection(body.get("scope")));
    }
    public static Update update(JsonNode body) {
        shape(body,Set.of("catalogRevision","scope"),"body");
        return new Update(revision(body),PhamViValidator.selection(body.get("scope")));
    }

    public static UUID lookupId(String key) {
        try { return HocBongRequestValidator.requestId(key); } catch(HocBongFailure e) { throw HocBongFailure.invalid("requestId"); }
    }
    private static String revision(JsonNode body) {
        var value=body.get("catalogRevision");
        if(!value.isTextual() || !value.textValue().matches("[A-Za-z0-9_-]{43}")) throw HocBongFailure.invalid("catalogRevision");
        // A SHA-256 base64url encoding has exactly 256 bits, including canonical pad bits.
        String revision=value.textValue();
        if(!Base64.getUrlEncoder().withoutPadding().encodeToString(Base64.getUrlDecoder().decode(revision)).equals(revision))
            throw HocBongFailure.invalid("catalogRevision");
        return revision;
    }

    private static long textId(JsonNode value,String field) {
        if(value==null || !value.isTextual()) throw HocBongFailure.invalid(field);
        return HocBongRequestValidator.id(field,value.textValue());
    }
    private static void shape(JsonNode value,Set<String> fields,String field) {
        if(value==null || !value.isObject() || value.size()!=fields.size()) throw HocBongFailure.invalid(field);
        for(var key:fields) if(!value.has(key)) throw HocBongFailure.invalid(field);
    }
    public static String name(String year,int order,int number) {
        return year.replace('-','/')+" - Học kỳ "+order+" - Đợt "+number;
    }
    private DauVaoDotXetValidator() {}
}
