package pbl6.ctsv.hocbong.forms;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.*;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.forms.entity.FormVersion;
import static pbl6.ctsv.hocbong.forms.FormDtos.*;

final class FormCodec {
    private final ObjectMapper json;
    FormCodec(ObjectMapper json) {
        this.json=json.copy().enable(com.fasterxml.jackson.core.JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
                .enable(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    }
    void apply(FormVersion row, List<Field> fields) {
        var definition=json.createObjectNode().put("schemaVersion",1);
        var rules=json.createObjectNode().put("schemaVersion",1);
        var array=definition.putArray("fields"); var allRules=rules.putObject("fields");
        for (var field:fields) {
            ObjectNode node=json.valueToTree(field); allRules.set(field.code(),node.remove("rules")); array.add(node);
        }
        row.setDefinition(definition.toString()); row.setRules(rules.toString());
    }
    List<Field> fields(FormVersion row) {
        try {
            var definition=json.readTree(row.getDefinition()); var rules=json.readTree(row.getRules());
            FormSchema.only(definition,"definition","schemaVersion","fields");
            FormSchema.only(rules,"rules","schemaVersion","fields");
            if (!definition.path("schemaVersion").isInt() || definition.path("schemaVersion").intValue()!=1 ||
                    !rules.path("schemaVersion").isInt() || rules.path("schemaVersion").intValue()!=1 || !rules.path("fields").isObject() || !definition.path("fields").isArray()) throw new IllegalStateException();
            var values=definition.path("fields").deepCopy(); var codes=new HashSet<String>();
            for (var value:values) {
                if (!(value instanceof ObjectNode object) || object.has("rules")) throw new IllegalStateException();
                String code=object.path("code").asText(); codes.add(code);
                if (!rules.path("fields").has(code)) throw new IllegalStateException();
                object.set("rules",rules.path("fields").get(code));
            }
            if (codes.size()!=rules.path("fields").size()) throw new IllegalStateException();
            return FormSchema.fields(values);
        } catch (Exception e) { throw new HocBongFailure(409,"FORM_INTEGRITY_FAILED"); }
    }
    Detail detail(FormVersion row) {
        return new Detail(""+row.getId(),row.getCode(),Kind.valueOf(row.getKind()),row.getName(),row.getNumber(),row.getStatus(),
                row.getParentId()==null?null:""+row.getParentId(),fields(row),row.getCreatedAt().toInstant().toString(),row.getUpdatedAt().toInstant().toString(),
                row.getReleasedAt()==null?null:row.getReleasedAt().toInstant().toString(),tag(row));
    }
    Item item(FormVersion row) {
        return new Item(""+row.getId(),row.getCode(),Kind.valueOf(row.getKind()),row.getName(),row.getNumber(),row.getStatus(),row.getUpdatedAt().toInstant().toString(),tag(row));
    }
    private String tag(FormVersion row) { return "\"hbform_"+Base64.getUrlEncoder().withoutPadding().encodeToString(row.getRowVersion())+"\""; }
}
