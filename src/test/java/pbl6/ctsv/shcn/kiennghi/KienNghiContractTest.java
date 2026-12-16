package pbl6.ctsv.shcn.kiennghi;

import com.fasterxml.jackson.databind.*;
import java.lang.reflect.RecordComponent;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.web.bind.annotation.*;
import pbl6.ctsv.shcn.kiennghi.controller.KienNghiController;
import pbl6.ctsv.shcn.kiennghi.dto.KienNghiDtos.*;
import static org.assertj.core.api.Assertions.*;

class KienNghiContractTest {
    JsonNode contract()throws Exception{
        try(var in=getClass().getResourceAsStream("/shcn/kien-nghi.openapi.json")){assertThat(in).isNotNull();return new ObjectMapper().readTree(in);}
    }
    @Test void KN01_CONTRACT_01_allEightOperationsMatchControllerAndPermissions()throws Exception{
        var spec=contract();assertThat(spec.path("openapi").asText()).isEqualTo("3.1.0");
        var actual=new TreeSet<String>();
        for(var method:KienNghiController.class.getDeclaredMethods()){
            var get=method.getAnnotation(GetMapping.class);if(get!=null)for(String path:get.value())actual.add("get "+path);
            var put=method.getAnnotation(PutMapping.class);if(put!=null)for(String path:put.value())actual.add("put "+path);
            var post=method.getAnnotation(PostMapping.class);if(post!=null)for(String path:post.value())actual.add("post "+path);
            var patch=method.getAnnotation(PatchMapping.class);if(patch!=null)for(String path:patch.value())actual.add("patch "+path);
        }
        var documented=new TreeSet<String>();spec.path("paths").fields().forEachRemaining(path->path.getValue().fields().forEachRemaining(op->{
            documented.add(op.getKey()+" "+path.getKey());
            assertThat(op.getValue().path("x-role").asText()).isEqualTo("shcn_chuyen_vien");assertThat(op.getValue().path("x-scope").asText()).isEqualTo("global");
            assertThat(op.getValue().path("x-permission").asText()).isIn("shcn.kienNghi.read","shcn.kienNghi.manage","shcn.kienNghi.export");
            assertThat(op.getValue().path("responses").has("403")).isTrue();
        }));
        assertThat(actual).hasSize(8).containsExactlyElementsOf(documented);
    }
    @Test void KN01_CONTRACT_02_allDtoPropertiesAreWhitelistedAndRequired()throws Exception{
        var schemas=contract().path("components").path("schemas");
        for(var type:List.of(Unit.class,UnitName.class,Source.class,Item.class,Items.class,Units.class,Page.class,Receipt.class,Progress.class,Assign.class,Merge.class)){
            var schema=schemas.path(type.getSimpleName());assertThat(schema.path("additionalProperties").asBoolean(true)).isFalse();
            var keys=new ArrayList<String>();schema.path("properties").fieldNames().forEachRemaining(keys::add);
            assertThat(keys).containsExactlyInAnyOrderElementsOf(Arrays.stream(type.getRecordComponents()).map(RecordComponent::getName).toList());
        }
    }
}
