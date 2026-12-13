package pbl6.ctsv.foundation.sync;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

/** Active mapping and persisted-history compatibility; no SQL/provider claim. */
class Nctdt07RetirementTest {
 @Test void activeProgramMappingContainsNoRetiredTargetColumn() {
  assertThat(FoundationResourceCatalog.resource("programs").fields())
          .noneMatch(field -> field.target().contains("nganh_noi_bo"));
 }

 @Test void historyKeepsRetiredNameAndOriginalOrderWithoutMakingItRunnable() {
  var historical = SyncResourceRegistry.historicalResource("internal-majors");
  assertThat(historical.dagOrder()).isEqualTo(8);
  assertThat(historical.domain()).isEqualTo(SyncResourceRegistry.Domain.CATALOG_ORG);
  assertThatThrownBy(() -> SyncResourceRegistry.entry("internal-majors"))
          .isInstanceOf(SyncErrors.SyncException.class);
 }

 @Test void upstreamAndTargetRejectRetiredField()throws Exception{
  try(var in=getClass().getResourceAsStream("/contracts/sis-ct26.schema.json")){
   var defs=new ObjectMapper().readTree(in).path("$defs");
   for(String name:List.of("programs_item","programs_ct_data")){
    var schema=defs.path(name);
    assertThat(schema.path("required")).noneMatch(v->"internal_major_source_id".equals(v.asText()));
    assertThat(schema.path("properties").has("internal_major_source_id")).isFalse();
    assertThat(schema.required("additionalProperties").booleanValue()).isFalse();
   }
  }
 }
}
