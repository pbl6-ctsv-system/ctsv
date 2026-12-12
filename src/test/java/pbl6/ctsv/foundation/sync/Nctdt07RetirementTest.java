package pbl6.ctsv.foundation.sync;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

/** Active mapping and persisted-history compatibility; no SQL/provider claim. */
class Nctdt07RetirementTest {
 @Test void activeCatalogueUsesDirectNationalMajorAndRejectsRetiredResource(){
  assertThat(SyncResourceRegistry.all()).hasSize(24);
  assertThat(SyncResourceRegistry.entry("programs").parents()).containsExactly("plans","national-majors");
  assertThat(SyncResourceRegistry.all()).extracting(SyncResourceRegistry.Entry::dagOrder)
    .containsExactlyElementsOf(java.util.stream.IntStream.rangeClosed(1,24).boxed().toList());
  assertThat(FoundationResourceCatalog.all()).hasSize(24).extracting(FoundationResourceCatalog.Resource::resource).contains("units");
  assertThat(FoundationResourceCatalog.resource("programs").fields()).noneMatch(f->f.target().contains("nganh_noi_bo"));
  assertThatThrownBy(()->SyncResourceRegistry.resolveScope(SyncResourceRegistry.Scope.CUSTOM,List.of("internal-majors"))).hasMessageContaining("24");
 }
 @Test void historyKeepsRetiredNameAndOriginalOrderWithoutMakingItRunnable(){
  assertThat(SyncResourceRegistry.parseCanonicalJson("[\"internal-majors\",\"programs\"]")).containsExactly("internal-majors","programs");
  assertThat(SyncResourceRegistry.historicalResource("internal-majors").dagOrder()).isEqualTo(8);
  assertThat(SyncResourceRegistry.historicalResource("internal-majors").domain()).isEqualTo(SyncResourceRegistry.Domain.CATALOG_ORG);
  assertThatThrownBy(()->SyncResourceRegistry.entry("internal-majors")).isInstanceOf(RuntimeException.class);
  assertThatThrownBy(()->SyncResourceRegistry.parseCanonicalJson("[\"unknown\"]")).isInstanceOf(IllegalStateException.class);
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
