package pbl6.ctsv.hocbong.forms;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import static org.assertj.core.api.Assertions.*;

class FormSchemaTest {
    private final ObjectMapper json = new ObjectMapper();
    private List<FormDtos.Field> fields(String text) throws Exception { return FormSchema.fields(json.readTree(text)); }
    private FormDtos.Validation check(String schema, String answers) throws Exception {
        return FormSchema.validate(fields(schema), json.readTree(answers));
    }
    @Test void keepsFieldOrderAndNormalizesDefaults() throws Exception {
        var fields = fields("""
            [{"code":"full_name","label":" Họ tên ","type":"TEXT","required":true},
             {"code":"note","label":"Ghi chú","type":"TEXTAREA","required":false}]
            """);
        assertThat(fields).extracting(FormDtos.Field::code).containsExactly("full_name", "note");
        assertThat(fields.getFirst().label()).isEqualTo("Họ tên");
        assertThat(fields.getFirst().rules()).containsEntry("maxLength", 500);
        assertThat(fields.get(1).rules()).containsEntry("maxLength", 4000);
        assertThat(fields.getFirst().help()).isEmpty();
    }
    @ParameterizedTest @ValueSource(strings={
        "[]", "{}", "[{\"code\":\"a\",\"label\":\"A\",\"type\":\"SCRIPT\",\"required\":false}]",
        "[{\"code\":\"a\",\"label\":\"A\",\"type\":\"TEXT\",\"required\":false,\"expression\":\"true\"}]",
        "[{\"code\":\"a\",\"label\":\"A\",\"type\":\"TEXT\",\"required\":false,\"rules\":{\"min\":\"0\"}}]",
        "[{\"code\":\"a\",\"label\":\"A\",\"type\":\"NUMBER\",\"required\":false,\"rules\":{\"min\":\"10\",\"max\":\"1\"}}]",
        "[{\"code\":\"a\",\"label\":\"A\",\"type\":\"SELECT\",\"required\":false}]",
        "[{\"code\":\"a\",\"label\":\"A\",\"type\":\"DATE\",\"required\":false,\"rules\":{\"minDate\":\"2026-02-30\"}}]"
    })
    void rejectsUnknownAndMalformedDefinitions(String value) {
        assertThatThrownBy(() -> fields(value)).isInstanceOf(HocBongFailure.class);
    }
    @Test void rejectsDuplicateFieldAndOptionCodesAndOversizedDefinitions() throws Exception {
        String one = "{\"code\":\"a\",\"label\":\"A\",\"type\":\"TEXT\",\"required\":false}";
        assertThatThrownBy(() -> fields("["+one+","+one+"]")).isInstanceOf(HocBongFailure.class);
        var many=json.createArrayNode();
        for(int i=0;i<51;i++)many.add(json.readTree(one).deepCopy().withObject("").put("code","f"+i));
        assertThatThrownBy(() -> FormSchema.fields(many)).isInstanceOf(HocBongFailure.class);
        assertThatThrownBy(() -> fields("""
            [{"code":"a","label":"A","type":"SELECT","required":false,
              "options":[{"value":"x","label":"X"},{"value":"x","label":"XX"}]}]
            """)).isInstanceOf(HocBongFailure.class);
    }
    @Test void reportsRequiredUnknownAndWrongTypeWithoutInventingAnswers() throws Exception {
        var result=check("""
            [{"code":"name","label":"Tên","type":"TEXT","required":true},
             {"code":"agree","label":"Đồng ý","type":"CHECKBOX","required":true}]
            """, "{\"name\":12,\"agree\":false,\"injected\":true}");
        assertThat(result.valid()).isFalse();
        assertThat(result.issues()).extracting(FormDtos.Issue::field).contains("name","agree","injected");
    }
    @Test void numbersRemainExactDecimalStrings() throws Exception {
        String schema="""
            [{"code":"amount","label":"Số","type":"NUMBER","required":true,
              "rules":{"min":"-9007199254740994","max":"9007199254740994"}}]
            """;
        assertThat(check(schema,"{\"amount\":\"9007199254740993\"}").valid()).isTrue();
        assertThat(check(schema,"{\"amount\":\"-1.2500000000\"}").valid()).isTrue();
        assertThat(check(schema,"{\"amount\":9007199254740993}").valid()).isFalse();
        assertThat(check(schema,"{\"amount\":\"9007199254740995\"}").valid()).isFalse();
        assertThat(check(schema,"{\"amount\":\"1e2\"}").valid()).isFalse();
    }
    @Test void validatesRealDatesAndSafeHttpUrls() throws Exception {
        String schema="""
            [{"code":"date","label":"Ngày","type":"DATE","required":true,"rules":{"minDate":"2026-01-01"}},
             {"code":"url","label":"URL","type":"URL","required":true}]
            """;
        assertThat(check(schema,"{\"date\":\"2026-12-25\",\"url\":\"https://dut.udn.vn/a?q=1\"}").valid()).isTrue();
        assertThat(check(schema,"{\"date\":\"2026-12-25\",\"url\":\"HTTPS://DUT.UDN.VN/a\"}").valid()).isTrue();
        assertThat(check(schema,"{\"date\":\"2026-02-30\",\"url\":\"javascript:alert(1)\"}").issues()).hasSize(2);
    }
    @Test void selectAndMultiSelectMustUseDeclaredUniqueOptions() throws Exception {
        String schema="""
            [{"code":"pick","label":"Chọn","type":"MULTISELECT","required":true,
              "options":[{"value":"a","label":"A"},{"value":"b","label":"B"}]}]
            """;
        assertThat(check(schema,"{\"pick\":[\"b\",\"a\"]}").valid()).isTrue();
        assertThat(check(schema,"{\"pick\":[\"a\",\"a\"]}").valid()).isFalse();
        assertThat(check(schema,"{\"pick\":[\"other\"]}").valid()).isFalse();
        assertThat(check(schema,"{\"pick\":[]}").valid()).isFalse();
    }
    @Test void fileValidationChecksOnlyCanonicalReferencesAndCardinality() throws Exception {
        String schema="""
            [{"code":"proof","label":"Minh chứng","type":"FILE","required":true,"rules":{"maxFiles":2}}]
            """;
        assertThat(check(schema,"{\"proof\":[\"9007199254740993\"]}").valid()).isTrue();
        assertThat(check(schema,"{\"proof\":[\"01\"]}").valid()).isFalse();
        assertThat(check(schema,"{\"proof\":[\"1\",\"1\"]}").valid()).isFalse();
        assertThat(check(schema,"{\"proof\":[\"1\",\"2\",\"3\"]}").valid()).isFalse();
    }
    @Test void emptyOptionalValuesAreAllowedButUnknownFieldsNeverAre() throws Exception {
        String schema="[{\"code\":\"n\",\"label\":\"N\",\"type\":\"NUMBER\",\"required\":false}]";
        assertThat(check(schema,"{}").valid()).isTrue();
        assertThat(check(schema,"{\"n\":null}").valid()).isTrue();
        assertThat(check(schema,"{\"n\":\"\"}").valid()).isTrue();
        assertThat(check(schema,"{\"other\":null}").valid()).isFalse();
        assertThatThrownBy(()->check(schema,"{\"\":true}")).isInstanceOf(HocBongFailure.class);
    }
    @Test void emptyValuesOfTheWrongTypeCannotBypassValidation() throws Exception {
        String schema="""
            [{"code":"text","label":"Tên","type":"TEXT","required":false},
             {"code":"agree","label":"Đồng ý","type":"CHECKBOX","required":false},
             {"code":"files","label":"PDF","type":"FILE","required":false}]
            """;
        var result=check(schema,"{\"text\":[],\"agree\":\"\",\"files\":\"\"}");
        assertThat(result.valid()).isFalse();
        assertThat(result.issues()).extracting(FormDtos.Issue::code).containsExactly("TYPE","TYPE","TYPE");
    }
    @Test void inputFieldsDistinguishSavedCodesAndTransientNewReferences() throws Exception {
        var input=json.readTree("""
            [{"code":"existing","label":"Tên","type":"TEXT","required":true},
             {"clientId":"draft_00000000000000000000000000000001","label":"Mới","type":"TEXT","required":false}]
            """);
        var values=FormSchema.inputFields(input);
        assertThat(values.getFirst().clientId()).isNull();assertThat(values.getFirst().field().code()).isEqualTo("existing");
        assertThat(values.get(1).clientId()).isEqualTo("draft_00000000000000000000000000000001");
        ((com.fasterxml.jackson.databind.node.ObjectNode)input.get(1)).put("code","also_present");
        assertThatThrownBy(()->FormSchema.inputFields(input)).isInstanceOf(HocBongFailure.class);
    }
}
