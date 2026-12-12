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
  assertThat(SyncResourceRegistry.all()).extracting(SyncResourceRegistry.Entry::dagOrder).doesNotContain(8).contains(25);
  assertThat(FoundationResourceCatalog.all()).hasSize(23);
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
 @Test void upstreamMayStillSendDeprecatedFieldButItIsNeverRequiredOrBound()throws Exception{
  try(var in=getClass().getResourceAsStream("/contracts/sis-ct26.schema.json")){
   var defs=new ObjectMapper().readTree(in).path("$defs");
   for(String name:List.of("programs_item","programs_ct_data")){
    var schema=defs.path(name);
    assertThat(schema.path("required")).noneMatch(v->"internal_major_source_id".equals(v.asText()));
    assertThat(schema.path("properties").path("internal_major_source_id").path("deprecated").asBoolean()).isTrue();
   }
  }
 }
}
