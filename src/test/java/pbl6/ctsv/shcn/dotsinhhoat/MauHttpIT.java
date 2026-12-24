package pbl6.ctsv.shcn.dotsinhhoat;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

/** V122/Hibernate and real HTTP permissions. Does not exercise CA. Not run without an authorized test DB. */
class MauHttpIT extends RoundHttpSupport {
 @Test void defaultsAreDraftAndUpdatesConsumeRootVersion()throws Exception{
  var root=createRound(roundFixture(true));String path=roundPath(root)+"/mau-bien-ban";
  error(callPath("GET",path,pp,null),403,"PERMISSION_DENIED");
  var template=ok(callPath("GET",path,cv,null),200);assertThat(template.path("trangThai").asText()).isEqualTo("NHAP");assertThat(template.path("muc").size()).isEqualTo(5);assertThat(template.path("duocSua").asBoolean()).isTrue();assertThat(template.path("danhMuc").path("nguonHeThong").toString()).doesNotContain("LINK_HOP");
  var input=command(root).put("tenMau","Mẫu đã điều chỉnh");var items=template.path("muc").deepCopy();for(var item:items)((ObjectNode)item).remove("laMucHeThong");input.set("muc",items);
  error(callPath("PUT",path,pp,input),403,"PERMISSION_DENIED");var updated=ok(callPath("PUT",path,cv,input),200);assertThat(updated.path("trangThai").asText()).isEqualTo("NHAP");assertThat(updated.path("dotVersion").asText()).isNotEqualTo(root.path("version").asText());error(callPath("PUT",path,cv,input),409,"VERSION_CONFLICT");
  var invalid=input.deepCopy().put("expectedVersion",updated.path("dotVersion").asText());invalid.withArray("muc").remove(0);for(int i=0;i<invalid.path("muc").size();i++)((ObjectNode)invalid.path("muc").get(i)).put("thuTuHienThi",i+1);error(callPath("PUT",path,cv,invalid),409,"SYSTEM_SECTION_IMMUTABLE");
 }
}
