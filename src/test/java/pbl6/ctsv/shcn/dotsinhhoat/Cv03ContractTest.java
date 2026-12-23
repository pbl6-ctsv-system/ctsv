package pbl6.ctsv.shcn.dotsinhhoat;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.shcn.dotsinhhoat.validation.*;
import pbl6.ctsv.shcn.dotsinhhoat.reference.SemesterAudienceResolver;
import static org.assertj.core.api.Assertions.*;
import java.util.List;
import com.networknt.schema.*;
import com.fasterxml.jackson.databind.SerializationFeature;

/** CV03-VAL/R5: expectations from SHCN-CV-03, not from a DEV dataset. */
class Cv03ContractTest {
    final ObjectMapper json=new ObjectMapper();
    @Test void acceptsNewConfigurationWithDefaultPriority() throws Exception {
        var result=new DotRequests(json).create(json.readTree("""
            {"maHocKy":"2610","tenDot":"Sinh hoạt đầu kỳ","doiTuongApDung":[
            {"loaiDoiTuong":"LOP","maDoiTuong":"L1","hinhThuc":"ONLINE","tuNgay":"2026-12-10","denNgay":"2026-12-10"}]}
            """));
        assertThat(result.tietUuTienDau()).isEqualTo(11);
    }
    @Test void patchAcceptsOnlyChangedNameAndVersion() throws Exception {
        assertThatCode(()->new DotRequests(json).update(json.readTree("{\"expectedVersion\":\"AAAAAAAAAAE=\",\"tenDot\":\"Tên mới\"}"))).doesNotThrowAnyException();
    }
    @Test void dictionaryHasNoMeetingLink() {
        assertThat(TemplateDictionary.CATALOG.nguonHeThong()).noneMatch(s->s.ma().equals("LINK_HOP"));
    }
    @Test void delayedRosterNeedsNeitherAcademicEvidenceNorSpecialClassName() {
        var member=new SemesterAudienceResolver.Member(1,"SV1","Sinh viên",10,"L1","Lớp bổ sung",null,null,null,"TRE_TIEN_DO",null,null,null);
        var projection=SemesterAudienceResolver.resolve(List.of(),List.of(member));
        assertThat(projection.members()).singleElement().extracting(SemesterAudienceResolver.Resolved::verification).isEqualTo("DU_CAN_CU_NGUON");
        assertThat(projection.groups().khoaHoc()).isEmpty();
    }
    @Test void openApiCoversSixteenOperationsIncludingTemplatePdfPreviewWithStrictSchemasAndElevenColumnCatalog() throws Exception {
        var contract=json.readTree(getClass().getResourceAsStream("/shcn/dot-nhap.openapi.json"));int count=0;
        for(var path:contract.path("paths"))for(var op:path){count++;assertThat(op.path("x-permission").asText()).isEqualTo("shcn.dot.manage");assertThat(op.path("responses").has("403")).isTrue();}
        assertThat(count).isEqualTo(16);assertThat(contract.path("x-api-catalog").size()).isEqualTo(count);
        for(var row:contract.path("x-api-catalog"))assertThat(row.size()).isEqualTo(11);
        for(String name:List.of("DotDTO","DoiTuong","TaoDotRequest","SuaDotRequest","MauDTO","MauInput"))assertThat(contract.path("components").path("schemas").path(name).path("additionalProperties").asBoolean(true)).isFalse();
    }
    @Test void schedulerReceivesOnlySummaryFields() throws Exception {
        var f=new DotServiceTest();f.setup();f.grant("shcn.lichHop.manage");
        var mapper=new ObjectMapper().findAndRegisterModules().disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        var dto=f.service.execute(f.principal,pbl6.ctsv.shcn.dotsinhhoat.service.DotService.Action.READ,a->f.service.detail(a,7)).value();
        var spec=json.readTree(getClass().getResourceAsStream("/shcn/dot-nhap.openapi.json"));
        var wrapper=json.createObjectNode().put("$ref","#/$defs/DotTomTatDTO");
        wrapper.set("$defs",json.readTree(spec.path("components").path("schemas").toString().replace("#/components/schemas/","#/$defs/")));
        var schema=JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012).getSchema(wrapper);
        var summary=mapper.valueToTree(dto);
        assertThat(schema.validate(summary)).isEmpty();
        assertThat(summary.path("tacVu").path("xepLich").asBoolean()).isTrue();
        assertThat(summary.has("doiTuongApDung")).isFalse();
    }
    @Test void actualRoundDtoMatchesWhitelistedOpenApiRepresentation() throws Exception {
        var f=new DotServiceTest();f.setup();var mapper=new ObjectMapper().findAndRegisterModules().disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        var schemas=json.readTree(getClass().getResourceAsStream("/shcn/dot-nhap.openapi.json")).path("components").path("schemas");
        var wrapper=json.createObjectNode().put("$ref","#/$defs/DotDTO");wrapper.set("$defs",json.readTree(schemas.toString().replace("#/components/schemas/","#/$defs/")));
        var schema=JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012).getSchema(wrapper);
        var actual=mapper.valueToTree(f.detail());assertThat(schema.validate(actual)).isEmpty();
        ((com.fasterxml.jackson.databind.node.ObjectNode)actual).put("hanChotDangKyLich","old");assertThat(schema.validate(actual)).isNotEmpty();
    }
}
