package pbl6.ctsv.mghp.application;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.mghp.HandlerException.IntakeErrors;
import pbl6.ctsv.mghp.controller.evaluation.BenefitController;
import pbl6.ctsv.mghp.service.authz.MghpActors;
import pbl6.ctsv.mghp.service.evaluation.BenefitService;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;


import com.fasterxml.jackson.databind.ObjectMapper;
import pbl6.ctsv.foundation.api.FoundationAccess;
class P1OwnBenefitMvcTest {
 @Test void existingBenefitCommandUrlsRemainMapped() throws Exception {
  var mvc=MockMvcBuilders.standaloneSetup(benefitController(mock(AuthAccess.class),mock(pbl6.ctsv.mghp.service.authz.MghpActors.class),mock(BenefitService.class),mock(PlatformTransactionManager.class))).setControllerAdvice(new IntakeErrors()).build();
  for(String command:java.util.List.of("ghi-nhan-ra-soat","yeu-cau-cap-nhat"))
   mvc.perform(post("/api/ctsv/mghp/quan-ly/quyen-huong/1/"+command).contentType("application/json").content("{}")).andExpect(status().isUnauthorized());
 }
 @Test void ownDirectoryDoesNotAcceptAnAnonymousCaller() throws Exception {
  var controller=benefitController(mock(AuthAccess.class),mock(pbl6.ctsv.mghp.service.authz.MghpActors.class),mock(BenefitService.class),mock(PlatformTransactionManager.class));
  var mvc=MockMvcBuilders.standaloneSetup(controller).setControllerAdvice(new IntakeErrors()).build();
  mvc.perform(get("/api/ctsv/mghp/ca-nhan/toi/quyen-huong")).andExpect(status().isUnauthorized());
 }
 @Test void rejectsCallerSuppliedOwnerBeforeReadingAnyBenefit() throws Exception {
  var auth=mock(AuthAccess.class);var access=mock(pbl6.ctsv.mghp.service.authz.MghpActors.class);var service=mock(BenefitService.class);
  var p=new AuthAccess.Principal("issuer",java.util.UUID.randomUUID(),0);when(auth.verifyAccessToken("test")).thenReturn(p);
  when(access.management(p)).thenThrow(new FoundationAccess.Failure(403,"FORBIDDEN","request"));
  var controller=benefitController(auth,access,service,mock(PlatformTransactionManager.class));
  var mvc=MockMvcBuilders.standaloneSetup(controller).setControllerAdvice(new IntakeErrors()).build();
  mvc.perform(get("/api/ctsv/mghp/ca-nhan/toi/quyen-huong?studentId=123").header("Authorization","Bearer test")).andExpect(status().isBadRequest());
  verifyNoInteractions(service);
 }
 @Test void contextRequiresFreshSpecialistCapability() throws Exception {
  var auth=mock(AuthAccess.class);var access=mock(pbl6.ctsv.mghp.service.authz.MghpActors.class);var service=mock(BenefitService.class);var manager=mock(PlatformTransactionManager.class);
  var p=new AuthAccess.Principal("issuer",java.util.UUID.randomUUID(),0);when(auth.verifyAccessToken("test")).thenReturn(p);
  when(manager.getTransaction(any())).thenReturn(new org.springframework.transaction.support.SimpleTransactionStatus());
  when(access.management(p)).thenThrow(new FoundationAccess.Failure(403,"FORBIDDEN","request"));
  var mvc=MockMvcBuilders.standaloneSetup(benefitController(auth,access,service,manager)).setControllerAdvice(new IntakeErrors()).build();
  mvc.perform(get("/api/ctsv/mghp/quan-ly/quyen-huong/1/ngu-canh-xet-duyet").header("Authorization","Bearer test")).andExpect(status().isForbidden());verifyNoInteractions(service);
 }
private BenefitController benefitController(AuthAccess auth,MghpActors access,BenefitService service,PlatformTransactionManager manager){var json=new ObjectMapper();return new BenefitController(auth, new pbl6.ctsv.mghp.service.evaluation.BenefitUseCases(access, service, manager), json);}
}
