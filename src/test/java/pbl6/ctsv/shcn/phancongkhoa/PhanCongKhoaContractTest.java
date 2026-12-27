package pbl6.ctsv.shcn.phancongkhoa;

import com.fasterxml.jackson.databind.*;
import com.networknt.schema.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.shcn.phancongkhoa.dto.PhanCongKhoaDtos.*;
import static org.assertj.core.api.Assertions.*;

/** Offline OpenAPI checks, no HTTP server or database. */
class PhanCongKhoaContractTest {
    final ObjectMapper json=new ObjectMapper();
    JsonNode contract()throws Exception {
        try(var input=getClass().getResourceAsStream("/shcn/phan-cong-khoa.openapi.json")){return json.readTree(input);}
    }
    @Test void everyWriteExampleMatchesItsPublishedSchema()throws Exception {
        var contract=contract();int checked=0;
        var definitions=json.readTree(contract.path("components").path("schemas").toString().replace("#/components/schemas/","#/$defs/"));
        for(var path:contract.path("paths"))for(var operation:path){
            var content=operation.path("requestBody").path("content").path("application/json");
            if(content.isMissingNode())continue;
            var wrapper=json.createObjectNode().put("$schema","https://json-schema.org/draft/2020-12/schema")
                .put("$ref",content.path("schema").path("$ref").asText().replace("#/components/schemas/","#/$defs/"));
            wrapper.set("$defs",definitions);
            assertThat(content.has("example")).isTrue();
            assertThat(JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012).getSchema(wrapper).validate(content.path("example")))
                .as(operation.path("operationId").asText()).isEmpty();checked++;
        }
        assertThat(checked).isEqualTo(4);
    }
    @Test void publicDtoFieldsMatchTheContractAndNoFacultySigningStateRemains()throws Exception {
        var schemas=contract().path("components").path("schemas");
        var mapping=Map.of(NamHocDTO.class,"NamHocDTO",KhoaDTO.class,"KhoaDTO",DanhSachDTO.class,"DanhSachDTO",TrangDanhSachDTO.class,"PageDanhSachTomTatDTO",LopDTO.class,"LopDTO");
        for(var entry:mapping.entrySet()){
            var actual=Arrays.stream(entry.getKey().getRecordComponents()).map(java.lang.reflect.RecordComponent::getName).toList();
            var expected=new ArrayList<String>();schemas.path(entry.getValue()).path("properties").fieldNames().forEachRemaining(expected::add);
            assertThat(actual).as(entry.getValue()).containsExactlyInAnyOrderElementsOf(expected);
        }
        var states=new ArrayList<String>();schemas.path("TrangThai").path("enum").forEach(s->states.add(s.asText()));
        assertThat(states).containsExactly("NHAP","DA_GUI_CHUYEN_VIEN","DA_THAY_THE");
    }
}
