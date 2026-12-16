package pbl6.ctsv.shcn.baocaokhoa;

import com.fasterxml.jackson.databind.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import pbl6.ctsv.shcn.baocaokhoa.dto.BaoCaoKhoaSigningDtos.*;
import pbl6.ctsv.shcn.baocaokhoa.validation.BaoCaoKhoaSigningRequests;
import pbl6.ctsv.shcn.dotsinhhoat.validation.DotRequests;
import static org.assertj.core.api.Assertions.*;

class BaoCaoKhoaSigningContractTest {
    final ObjectMapper json=new ObjectMapper();
    JsonNode contract()throws Exception{try(var in=getClass().getResourceAsStream("/shcn/bao-cao-khoa-signing.openapi.json")){assertThat(in).isNotNull();return json.readTree(in);}}
    @Test void BCK02_CONTRACT_catalogAndSerializedDossiersMatchSchemas()throws Exception {
        var c=contract();assertThat(c.path("x-api-catalog")).hasSize(5);for(var row:c.path("x-api-catalog"))assertThat(row.size()).isEqualTo(11);
        BaoCaoKhoaSigningServiceTest.pdfs();var f=new BaoCaoKhoaSigningServiceTest();f.setup();
        var root=json.createObjectNode().put("$ref","#/$defs/HoSoKy");root.set("$defs",json.readTree(c.at("/components/schemas").toString().replace("#/components/schemas/","#/$defs/")));
        var schema=com.networknt.schema.JsonSchemaFactory.getInstance(com.networknt.schema.SpecVersion.VersionFlag.V202012).getSchema(root);
        assertThat(schema.validate(json.valueToTree(f.preview()))).isEmpty();
        f.waiting();assertThat(schema.validate(json.valueToTree(f.service.get(f.f.principal,90,()->{})))).isEmpty();
    }
    @Test void routesMatchTaskAndNoReturnOperationExists()throws Exception{var c=contract();assertThat(c.path("openapi").asText()).isEqualTo("3.1.0");assertThat(c.path("paths").size()).isEqualTo(5);for(String suffix:List.of("xem-truoc-pdf","thu-ky-ky","truong-khoa-ky","ho-so-ky","doi-soat-ky")){var route=c.path("paths").path("/api/shcn/bao-cao-khoa/{id}/"+suffix);String method=suffix.equals("ho-so-ky")?"get":"post";assertThat(route.has(method)).isTrue();assertThat(route.size()).isEqualTo(1);}assertThat(c.toString()).doesNotContain("tra-lai");}
    @Test void dtoFieldsMatchWhitelistedResponseSchemas()throws Exception{var schemas=contract().at("/components/schemas");for(var p:Map.of("HoSoKy",HoSoKy.class,"Tep",Tep.class,"Buoc",Buoc.class,"Box",pbl6.ctsv.shared.ca.CaPdfPreflight.Box.class).entrySet()){var actual=Arrays.stream(p.getValue().getRecordComponents()).map(java.lang.reflect.RecordComponent::getName).toList();var expected=new ArrayList<String>();schemas.path(p.getKey()).path("required").forEach(n->expected.add(n.asText()));assertThat(actual).containsExactlyInAnyOrderElementsOf(expected);assertThat(schemas.path(p.getKey()).path("additionalProperties").asBoolean()).isFalse();}}
    @Test void documentedRequestsAreAcceptedByRealParser()throws Exception{var parser=new BaoCaoKhoaSigningRequests(new DotRequests(json));for(var it=contract().path("paths").fields();it.hasNext();){var route=it.next();var operation=route.getValue().path("post");if(operation.isMissingNode())continue;var example=operation.at("/requestBody/content/application~1json/example");var request=new MockHttpServletRequest("POST",route.getKey());request.setContentType("application/json");request.addHeader("X-CSRF-Protection","1");request.setContent(json.writeValueAsBytes(example));if(example.has("x"))assertThat(parser.sign(request).width()).isPositive();else assertThat(parser.version(request).version()).hasSize(8);}}
}
