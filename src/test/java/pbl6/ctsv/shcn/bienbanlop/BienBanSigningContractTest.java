package pbl6.ctsv.shcn.bienbanlop;

import com.fasterxml.jackson.databind.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import pbl6.ctsv.shcn.bienbanlop.dto.BienBanSigningDtos.*;
import pbl6.ctsv.shcn.bienbanlop.validation.BienBanSigningRequests;
import pbl6.ctsv.shcn.dotsinhhoat.validation.DotRequests;
import static org.assertj.core.api.Assertions.*;

class BienBanSigningContractTest {
    final ObjectMapper json=new ObjectMapper();
    JsonNode contract()throws Exception{try(var in=getClass().getResourceAsStream("/shcn/bien-ban-signing.openapi.json")){assertThat(in).isNotNull();return json.readTree(in);}}
    @Test void routesMatchTaskAndNoReturnOperationExists()throws Exception{var c=contract();assertThat(c.path("openapi").asText()).isEqualTo("3.1.0");assertThat(c.path("paths").size()).isEqualTo(5);for(String suffix:List.of("xem-truoc-pdf","lop-truong-ky","gvcn-ky","ho-so-ky","doi-soat-ky")){var route=c.path("paths").path("/api/shcn/bien-ban-lop/{id}/"+suffix);String method=suffix.equals("ho-so-ky")?"get":"post";assertThat(route.has(method)).isTrue();assertThat(route.size()).isEqualTo(1);}assertThat(c.toString()).doesNotContain("tra-lai");}
    @Test void dtoFieldsMatchWhitelistedResponseSchemas()throws Exception{var schemas=contract().at("/components/schemas");for(var p:Map.of("HoSoKy",HoSoKy.class,"Tep",Tep.class,"Buoc",Buoc.class,"Box",pbl6.ctsv.shared.ca.CaPdfPreflight.Box.class).entrySet()){var actual=Arrays.stream(p.getValue().getRecordComponents()).map(java.lang.reflect.RecordComponent::getName).toList();var expected=new ArrayList<String>();schemas.path(p.getKey()).path("required").forEach(n->expected.add(n.asText()));assertThat(actual).containsExactlyInAnyOrderElementsOf(expected);assertThat(schemas.path(p.getKey()).path("additionalProperties").asBoolean()).isFalse();}}
    @Test void documentedRequestsAreAcceptedByRealParser()throws Exception{var parser=new BienBanSigningRequests(new DotRequests(json));for(var it=contract().path("paths").fields();it.hasNext();){var route=it.next();var operation=route.getValue().path("post");if(operation.isMissingNode())continue;var example=operation.at("/requestBody/content/application~1json/example");var request=new MockHttpServletRequest("POST",route.getKey());request.setContentType("application/json");request.addHeader("X-CSRF-Protection","1");request.setContent(json.writeValueAsBytes(example));if(example.has("x"))assertThat(parser.sign(request).width()).isPositive();else assertThat(parser.version(request).version()).hasSize(8);}}
}
