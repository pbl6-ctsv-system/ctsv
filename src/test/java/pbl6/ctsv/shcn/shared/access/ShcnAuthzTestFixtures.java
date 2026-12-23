package pbl6.ctsv.shcn.shared.access;
import java.util.Set;
import pbl6.ctsv.shcn.xemlich.dto.XemLichDtos.Grants;
import static org.mockito.Mockito.*;
public final class ShcnAuthzTestFixtures {
 private ShcnAuthzTestFixtures(){}
 public static ShcnParticipantAuthorization secretaryOnly(){
  var access=mock(ShcnParticipantAuthorization.class);
  when(access.resolve(any(),anySet())).thenAnswer(c->new Grants(Set.of(),c.getArgument(1),false,false,false,false,false,false));
  return access;
 }
}
