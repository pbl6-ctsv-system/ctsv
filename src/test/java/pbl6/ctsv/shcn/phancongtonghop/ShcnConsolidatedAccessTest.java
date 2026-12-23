package pbl6.ctsv.shcn.phancongtonghop;
import org.junit.jupiter.api.Test;
import java.util.*;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.*;
import pbl6.ctsv.shcn.shared.access.ShcnConsolidatedAccess;
import pbl6.ctsv.shcn.phancongtonghop.reference.PhanCongTongHopReferencePort.Quyen;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
class ShcnConsolidatedAccessTest {
 @Test void compactPermissionsPreserveReviewStagesAndSeparateWrites(){
  var port=mock(FoundationAuthzPort.class);var access=new ShcnConsolidatedAccess(port);
  var who=new FoundationAccess.Identity(7,null,new AuthAccess.Principal("ctsv",UUID.randomUUID(),1));
  for(String code:List.of("manage","confirm","sign")){
   var permission="shcn.phanCongTongHop."+code;
   when(port.resolveManagementPermissions(7,SubsystemCode.SHCN)).thenReturn(new EffectivePermissionView(Set.of(permission)));
   when(port.checkManagement(eq(7L),eq(SubsystemCode.SHCN),anyString())).thenAnswer(c->permission.equals(c.getArgument(2))?AuthorizationDecision.allow():AuthorizationDecision.deny(DenialReason.PERMISSION_DENIED));
   var actor=access.require(who,Quyen.READ);
   assertThat(actor.prepare()).isEqualTo(code.equals("manage"));assertThat(actor.submit()).isEqualTo(code.equals("manage"));
   assertThat(actor.canView("NHAP")).isEqualTo(code.equals("manage"));
   assertThat(actor.canView("CHO_PHO_PHONG_XAC_NHAN")).isEqualTo(!code.equals("sign"));
   assertThat(actor.canView("CHO_BGH_KY")).isTrue();
   if(!code.equals("manage"))assertThatThrownBy(()->access.require(who,Quyen.SUBMIT)).hasMessage("PERMISSION_DENIED");
  }
 }
}
