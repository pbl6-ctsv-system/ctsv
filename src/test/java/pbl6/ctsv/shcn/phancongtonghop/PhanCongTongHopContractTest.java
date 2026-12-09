package pbl6.ctsv.shcn.phancongtonghop;

import com.fasterxml.jackson.databind.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class PhanCongTongHopContractTest {
    @Test void taskEndpointsHaveStrictSchemasAndElevenColumnCatalog()throws Exception{
        JsonNode root;try(var input=getClass().getResourceAsStream("/shcn/phan-cong-tong-hop.openapi.json")){root=new ObjectMapper().readTree(input);}
        assertThat(root.path("openapi").asText()).isEqualTo("3.1.0");int count=0;
        for(var path:root.path("paths")){for(var op:path){count++;assertThat(op.path("x-permission").asText()).startsWith("shcn.phanCongTongHop.");assertThat(op.path("responses").has("403")).isTrue();}}
        assertThat(count).isEqualTo(16);assertThat(root.path("x-api-catalog").size()).isEqualTo(16);
        for(var row:root.path("x-api-catalog"))assertThat(row.size()).isEqualTo(11);
        for(String name:List.of("TaoNhap","LuuNhap","Lenh","XacNhan","TraLai","BghKySo","BghDoiSoat","BghGeometry"))assertThat(root.path("components").path("schemas").path(name).path("additionalProperties").asBoolean(true)).isFalse();
    }
}

