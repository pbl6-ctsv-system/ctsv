package pbl6.ctsv.shcn.dotsinhhoat;
import com.fasterxml.jackson.databind.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import pbl6.ctsv.shcn.dotsinhhoat.dto.DotDtos.*;
import pbl6.ctsv.shcn.dotsinhhoat.exception.DotFailure;
import pbl6.ctsv.shcn.dotsinhhoat.validation.DotRequests;
import pbl6.ctsv.shcn.dotsinhhoat.service.DotService.Action;
class DotAudienceWritePolicyTest {
 final DotServiceTest f=new DotServiceTest();final ObjectMapper json=new ObjectMapper();final DotRequests parser=new DotRequests(json);
 final DoiTuong group=new DoiTuong("KHOA_HOC","2023","OFFLINE",LocalDate.of(2026,12,1),LocalDate.of(2026,12,7));
 @BeforeEach void setup(){f.setup();when(f.repository.create(any(),anyLong(),any(),any())).thenReturn(f.root());}
 @Test void createRequiresAtLeastOneAudienceBeforeAnyWrite(){
  assertThrows(DotFailure.class,()->f.service.execute(f.principal,Action.PREPARE,a->f.service.create(a,new CauHinh(null,f.input.tenDot(),11,12,null))));
  verify(f.repository,never()).create(any(),anyLong(),any(),any());
 }
 @Test void createRejectsInvalidAudienceDateOrder(){
  var c=new CauHinh("0010","Synthetic",11,12,List.of(new DoiTuong("KHOA_HOC","2023","OFFLINE",LocalDate.of(2026,12,8),LocalDate.of(2026,12,7))));
  assertThrows(DotFailure.class,()->f.service.execute(f.principal,Action.PREPARE,a->f.service.create(a,c)));
  verify(f.repository,never()).create(any(),anyLong(),any(),any());
 }
 @Test void omittedPatchArrayPreservesPinnedRosterWithoutRequeryingSource(){
  when(f.repository.find(7,true)).thenReturn(f.root());when(f.repository.audiences(7)).thenReturn(List.of(group));
  when(f.repository.update(eq(7L),any(),any(),any())).thenReturn(f.root());
  f.service.execute(f.principal,Action.PREPARE,a->f.service.update(a,7,new SuaDot(f.token,new CauHinh(null,f.input.tenDot(),11,12,null))));
  verify(f.reference,never()).requireAudiences(any(),any());
 }
 @Test void emptyEffectivePatchCannotEraseAudienceConfiguration(){
  when(f.repository.find(7,true)).thenReturn(f.root());when(f.repository.audiences(7)).thenReturn(List.of());
  assertThrows(DotFailure.class,()->f.service.execute(f.principal,Action.PREPARE,a->f.service.update(a,7,new SuaDot(f.token,new CauHinh(null,f.input.tenDot(),11,12,null)))));
  verify(f.repository,never()).update(anyLong(),any(),any(),any());
 }
 @Test void parserRejectsMissingEmptyOrInheritedDatesForNewAudience()throws Exception{
  var root=json.readTree("{\"maHocKy\":\"0010\",\"tenDot\":\"Synthetic\",\"tietUuTienDau\":11,\"tietUuTienCuoi\":12}");
  assertThrows(DotFailure.class,()->parser.create(root));
  ((com.fasterxml.jackson.databind.node.ObjectNode)root).putArray("doiTuongApDung");assertThrows(DotFailure.class,()->parser.create(root));
  var g=json.createObjectNode().put("loaiDoiTuong","KHOA_HOC").put("maDoiTuong","2023").put("hinhThuc","OFFLINE");g.putNull("tuNgay");g.putNull("denNgay");
  ((com.fasterxml.jackson.databind.node.ArrayNode)root.get("doiTuongApDung")).add(g);assertThrows(DotFailure.class,()->parser.create(root));
 }
}
