package pbl6.ctsv.shcn.lichhop;

import com.fasterxml.jackson.databind.*;
import com.networknt.schema.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.shcn.lichhop.dto.LichHopDtos.*;
import static org.assertj.core.api.Assertions.*;

class LichHopContractTest {
    final ObjectMapper json=new ObjectMapper().findAndRegisterModules().disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
    JsonNode contract()throws Exception{return json.readTree(getClass().getResourceAsStream("/shcn/lich-hop.openapi.json"));}
    @Test void hasExactlyFiveOperationsAndElevenCatalogColumns()throws Exception{
        int operations=0;for(var path:contract().path("paths"))for(var operation:path){operations++;assertThat(operation.path("x-permission").asText()).isEqualTo("shcn.lichHop.manage");assertThat(operation.path("responses").has("403")).isTrue();}
        assertThat(operations).isEqualTo(5);assertThat(contract().path("x-api-catalog")).hasSize(5);for(var row:contract().path("x-api-catalog"))assertThat(row.size()).isEqualTo(11);
    }
    void validates(String name,Object actual)throws Exception{
        var schemas=contract().path("components").path("schemas");var wrapper=json.createObjectNode().put("$ref","#/$defs/"+name);wrapper.set("$defs",json.readTree(schemas.toString().replace("#/components/schemas/","#/$defs/")));
        var schema=JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012).getSchema(wrapper);
        assertThat(schema.validate(json.valueToTree(actual))).isEmpty();
    }
    @Test void actualWhitelistedDtosValidateIncludingNullableDatesAndVersions()throws Exception{
        var f=new LichHopServiceTest();f.setup();var meeting=f.row(1,"CHUA_XEP_LICH","ONLINE").dto(11,12);
        validates("Meeting",meeting);validates("MeetingPage",new MeetingPage("7","NHAP",11,12,"CHUA_XEP_LICH",true,new Statistics(1,0,0,1,0,0,0,1),List.of(meeting),0,50,1));
        validates("AcceptedRun",new AcceptedRun("01234567-0000-0000-0000-000000000001","DANG_XEP_LICH",1));validates("Availability",new Availability(true,null,List.of(new RoomDTO("F101","F",1))));
    }
    @Test void progressNeverTreatsMixedDonePendingAsReady(){assertThat(new Statistics(2,1,0,1,0,0,1,1).progress()).isEqualTo("CO_LOI_XEP_LICH");assertThat(new Statistics(1,1,0,0,0,0,1,0).progress()).isEqualTo("DU_DIEU_KIEN_TRINH_KY");}
}
