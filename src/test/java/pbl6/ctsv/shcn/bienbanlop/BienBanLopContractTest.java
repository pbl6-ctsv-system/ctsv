package pbl6.ctsv.shcn.bienbanlop;

import com.fasterxml.jackson.databind.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.shcn.bienbanlop.dto.BienBanLopDtos.*;
import pbl6.ctsv.shcn.bienbanlop.validation.BienBanLopValidator;
import pbl6.ctsv.shcn.dotsinhhoat.validation.TemplateDictionary;
import static org.assertj.core.api.Assertions.*;

class BienBanLopContractTest {
    final ObjectMapper json=new ObjectMapper();
    JsonNode contract() throws Exception { try(var in=getClass().getResourceAsStream("/shcn/bien-ban-lop.openapi.json")){assertThat(in).isNotNull();return json.readTree(in);} }
    @Test void BB01_CONTRACT_01_routesAndMethods() throws Exception { var c=contract();assertThat(c.path("info").path("version").asText()).isEqualTo("1.1.0");assertThat(c.path("paths").size()).isEqualTo(2);assertThat(c.at("/paths/~1api~1shcn~1bien-ban-lop/get").isObject()).isTrue();var detail=c.at("/paths/~1api~1shcn~1bien-ban-lop~1theo-lich~1{lichHopId}");assertThat(detail.size()).isEqualTo(2);assertThat(detail.path("get").path("responses").has("200")).isTrue();assertThat(detail.path("put").path("responses").has("409")).isTrue(); }
    @Test void BB01_CONTRACT_02_dtosMatchWhitelistedSchemas() throws Exception { var schemas=contract().at("/components/schemas");for(var pair:Map.of("Detail",Detail.class,"Item",Item.class,"Page",Page.class,"Template",Template.class,"Recommendation",KienNghiDTO.class).entrySet()){var actual=Arrays.stream(pair.getValue().getRecordComponents()).map(java.lang.reflect.RecordComponent::getName).toList();var expected=new ArrayList<String>();schemas.path(pair.getKey()).path("required").forEach(n->expected.add(n.asText()));assertThat(actual).containsExactlyInAnyOrderElementsOf(expected);assertThat(schemas.path(pair.getKey()).path("additionalProperties").asBoolean()).isFalse();} }
    @Test void BB01_CONTRACT_03_documentedPutExamplePassesValidator() throws Exception { var c=contract();var example=c.at("/paths/~1api~1shcn~1bien-ban-lop~1theo-lich~1{lichHopId}/put/requestBody/content/application~1json/example");var validator=new BienBanLopValidator();var input=validator.parse(example);assertThat(validator.validate(input,TemplateDictionary.defaults(),json.createObjectNode(),false).path("TRIEN_KHAI").path("NOI_DUNG").asText()).isNotBlank(); }
    @Test void BB01_CONTRACT_04_noSigningSnapshotOrVideoInWriteSchema() throws Exception { var draft=contract().at("/components/schemas/Draft/properties");assertThat(draft.size()).isEqualTo(7);for(String key:List.of("thongTinChot","hoanThienDeKy","trangThai","linkMinhChung","link_minh_chung"))assertThat(draft.has(key)).isFalse(); }
}
