package pbl6.ctsv.shcn.baocaokhoa;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.networknt.schema.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import pbl6.ctsv.shcn.baocaokhoa.dto.BaoCaoKhoaDtos.*;
import pbl6.ctsv.shcn.baocaokhoa.validation.BaoCaoKhoaRequests;
import pbl6.ctsv.shcn.dotsinhhoat.validation.DotRequests;
import static org.assertj.core.api.Assertions.*;

class BaoCaoKhoaContractTest {
    final ObjectMapper json=new ObjectMapper().findAndRegisterModules();
    JsonNode contract() throws Exception {
        try(var in=getClass().getResourceAsStream("/shcn/bao-cao-khoa.openapi.json")) { assertThat(in).isNotNull();return json.readTree(in); }
    }
    void validate(String name,Object value) throws Exception {
        var root=json.createObjectNode().put("$ref","#/$defs/"+name);
        root.set("$defs",json.readTree(contract().at("/components/schemas").toString().replace("#/components/schemas/","#/$defs/")));
        var schema=JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012).getSchema(root);
        ObjectNode actual=json.valueToTree(value);assertThat(schema.validate(actual)).isEmpty();
        actual.put("unexpected","must fail");assertThat(schema.validate(actual)).isNotEmpty();
    }
    @Test void BCK4_CONTRACT_eightOperationsIncludingReportContextsWithSecurityAndElevenColumnCatalog() throws Exception {
        var c=contract();int count=0;
        for(var path:c.path("paths")) for(var op:path) { count++;assertThat(op.path("security")).isNotEmpty();assertThat(op.path("responses").has("401")).isTrue(); }
        assertThat(count).isEqualTo(8);assertThat(c.path("x-api-catalog")).hasSize(8);for(var row:c.path("x-api-catalog")) assertThat(row.size()).isEqualTo(11);
    }
    @Test void BCK01_CONTRACT_02_actualResponsesMatchSchemas() throws Exception {
        var f=new BaoCaoKhoaServiceTest();f.setup();
        ReflectionTestUtils.setField(f.root,"mucITongHop",f.snapshot.build("2","Thông báo",List.of(f.source(1,"HOAN_TAT"),f.source(2,"HOAN_TAT"))).toString());
        validate("Detail",f.service.get(f.principal,()->7L,()->"CNTT"));
        validate("Progress",f.service.progress(f.principal,()->7L,()->"CNTT"));
        validate("Originals",f.service.originals(f.principal,()->90L,()->{}));
    }
    @Test void BCK4_contextResponseContainsOnlyRoundAndFacultyLabels()throws Exception {
        var value=new Contexts(List.of(new ReportContext("7","Đợt 1","CNTT","Công nghệ thông tin")));
        validate("Contexts",value);
        assertThat(contract().at("/components/schemas/ReportContext/required")).hasSize(4);
    }
    @Test void BCK01_CONTRACT_03_sixSectionsAndDtoWhitelistsMatch() throws Exception {
        var schemas=contract().at("/components/schemas");
        for(var pair:Map.of("Detail",Detail.class,"Progress",Progress.class,"Lop",Lop.class,"Original",Original.class,"Originals",Originals.class,"MucIi",MucIi.class).entrySet()) {
            var actual=Arrays.stream(pair.getValue().getRecordComponents()).map(java.lang.reflect.RecordComponent::getName).toList();
            var required=new ArrayList<String>();schemas.path(pair.getKey()).path("required").forEach(n->required.add(n.asText()));
            assertThat(actual).containsExactlyInAnyOrderElementsOf(required);
        }
        assertThat(schemas.path("MucIi").path("properties").size()).isEqualTo(6);
    }
    @Test void BCK01_CONTRACT_04_examplesAndWriteSchemasStayWithinTask() throws Exception {
        var c=contract();var requests=new BaoCaoKhoaRequests(new DotRequests(json));
        var example=c.at("/paths/~1api~1shcn~1bao-cao-khoa~1{id}/put/requestBody/content/application~1json/example");
        assertThat(requests.content(example.path("mucIiNoiDung"))).isEqualTo(MucIi.empty());
        var write=c.at("/components/schemas/Update/properties");assertThat(write.size()).isEqualTo(2);assertThat(write.has("mucITongHop")).isFalse();
        assertThat(c.at("/components/schemas/Selection/properties").size()).isEqualTo(2);
        validate("Update",example);validate("Select",c.at("/paths/~1api~1shcn~1bao-cao-khoa~1{id}~1kien-nghi/patch/requestBody/content/application~1json/example"));
    }
    @Test void BCK01_CONTRACT_05_completedReportTimestampIsIsoString() throws Exception {
        var f=new BaoCaoKhoaServiceTest();f.setup();
        ReflectionTestUtils.setField(f.root,"mucITongHop",f.snapshot.build("2","Thông báo",List.of(f.source(1,"HOAN_TAT"))).toString());
        ReflectionTestUtils.setField(f.root,"ngayGuiCtsv",f.now);ReflectionTestUtils.setField(f.root,"maTruongKhoa","CB32");
        ReflectionTestUtils.setField(f.root,"trangThai","HOAN_TAT_DA_GUI_CTSV");ReflectionTestUtils.setField(f.root,"maHoSoTaiLieu","HS-90");
        var result=f.service.get(f.principal,()->7L,()->"CNTT");validate("Detail",result);
        assertThat(json.valueToTree(result).path("ngayGuiCtsv").asText()).isEqualTo("2026-12-15T00:00:00Z");
    }
}
