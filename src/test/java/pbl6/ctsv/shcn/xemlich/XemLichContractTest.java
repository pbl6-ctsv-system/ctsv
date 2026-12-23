package pbl6.ctsv.shcn.xemlich;

import com.fasterxml.jackson.databind.*;
import com.networknt.schema.*;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class XemLichContractTest {
 final ObjectMapper json=new ObjectMapper().findAndRegisterModules();
 JsonNode contract()throws Exception{return json.readTree(getClass().getResourceAsStream("/shcn/xem-lich.openapi.json"));}
 void validate(String name,Object value)throws Exception{var c=contract();var root=json.createObjectNode().put("$ref","#/$defs/"+name);root.set("$defs",json.readTree(c.path("components").path("schemas").toString().replace("#/components/schemas/","#/$defs/")));var schema=JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012).getSchema(root);JsonNode actual=json.valueToTree(value);assertThat(schema.validate(actual)).isEmpty();((com.fasterxml.jackson.databind.node.ObjectNode)actual).put("extra","must fail");assertThat(schema.validate(actual)).isNotEmpty();}
 @Test void LICH01_CONTRACT_01_twoReadOperationsAndElevenColumnCatalog()throws Exception{var c=contract();int count=0;for(var path:c.path("paths")){assertThat(path.has("post")).isFalse();for(var op:path){count++;assertThat(op.path("security")).isNotEmpty();assertThat(op.path("responses").has("401")).isTrue();}}assertThat(count).isEqualTo(2);assertThat(c.path("x-api-catalog")).hasSize(2);for(var row:c.path("x-api-catalog"))assertThat(row.size()).isEqualTo(11);}
 @Test void LICH01_CONTRACT_02_handoverPageAndIsoDateMatchSchema()throws Exception{var f=new XemLichServiceTest();f.setup();f.records(f.stored(1,"L1","B","2610","DA_PHAT_HANH","CHO_GVCN_KY"));var result=f.service.list(f.principal,()->f.query);validate("Page",result);assertThat(json.valueToTree(result).path("items").get(0).path("ngayHop").asText()).isEqualTo("2026-12-20");}
 @Test void LICH01_CONTRACT_03_studentPageAllowsNullableMinutesAndTeacherGroup()throws Exception{var f=new XemLichServiceTest();f.setup();f.student(false);f.records(f.stored(1,"L1","A","2610","DA_PHAT_HANH",null));validate("Page",f.service.list(f.principal,()->f.query));}
 @Test void LICH01_CONTRACT_04_probeAndMissingProfilePageMatchSchema()throws Exception{var f=new XemLichServiceTest();f.setup();validate("Quyen",f.service.permissions(f.principal,()->{}));org.mockito.Mockito.when(f.roles.resolveStaffIdentity(31)).thenReturn(java.util.Optional.empty());validate("Page",f.service.list(f.principal,()->f.query));}
 @Test void partialManagementMenuMatchesTheContract()throws Exception{
  var f=new XemLichServiceTest();f.setup();org.mockito.Mockito.when(f.repo.permissions(f.teacher)).thenThrow(new pbl6.ctsv.shcn.shared.access.ShcnParticipantRolePort.Failure());org.mockito.Mockito.when(f.recommendations.allowed(31)).thenReturn(true);
  var result=f.service.permissions(f.principal,()->{});validate("Quyen",result);assertThat(result.vaiTroDongSanSang()).isFalse();assertThat(result.kienNghi()).isTrue();
 }

}
