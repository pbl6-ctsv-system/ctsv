package pbl6.ctsv.shcn.phathanh;
import com.fasterxml.jackson.databind.*;
import com.networknt.schema.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class PhatHanhContractTest {
 final ObjectMapper json=new ObjectMapper().findAndRegisterModules();
 JsonNode contract()throws Exception{return json.readTree(getClass().getResourceAsStream("/shcn/phat-hanh.openapi.json"));}
 void validate(String name,Object value)throws Exception{
  var defs=contract().path("components").path("schemas");var schema=json.createObjectNode().put("$ref","#/$defs/"+name);schema.set("$defs",json.readTree(defs.toString().replace("#/components/schemas/","#/$defs/")));
  var validator=JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012).getSchema(schema);JsonNode actual=json.valueToTree(value);assertThat(validator.validate(actual)).isEmpty();
  ((com.fasterxml.jackson.databind.node.ObjectNode)actual).put("unexpected","must reject");assertThat(validator.validate(actual)).isNotEmpty();
 }
 @Test void CV10_CONTRACT_01_threeOperationsAndElevenColumnCatalog()throws Exception{
  var c=contract();int n=0;for(var path:c.path("paths"))for(var op:path){n++;assertThat(op.path("security")).isNotEmpty();assertThat(op.path("x-permission").asText()).startsWith("shcn.dot.");assertThat(op.path("responses").has("403")).isTrue();}
  assertThat(n).isEqualTo(3);assertThat(c.path("x-api-catalog")).hasSize(3);for(var row:c.path("x-api-catalog"))assertThat(row.size()).isEqualTo(11);
 }
 @Test void CV10_CONTRACT_02_actualReadinessAndPublishMatchSchemas()throws Exception{var f=new PhatHanhDotServiceTest();f.setup();validate("KiemTra",f.service.check(f.principal,()->7));validate("PhatHanh",f.service.publish(f.principal,()->7,()->f.version));}
 @Test void CV10_CONTRACT_03_actualProgressMatchesSchema()throws Exception{var f=new PhatHanhDotServiceTest();f.setup();validate("TienDo",f.service.progress(f.principal,()->7,()->null,()->null));}
 @Test void CV10_CONTRACT_04_accountProblemHasStrictClassDetails()throws Exception{validate("LopLoi",new pbl6.ctsv.shcn.phathanh.dto.PhatHanhDtos.LopLoi("L1","Lớp 1","CNTT",true,false,true));}
}
