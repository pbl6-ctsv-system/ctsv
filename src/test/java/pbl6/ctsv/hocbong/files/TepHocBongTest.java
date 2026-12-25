package pbl6.ctsv.hocbong.files;

import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.transaction.*;
import org.springframework.transaction.support.*;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.hocbong.api.*;
import pbl6.ctsv.hocbong.web.HocBongErrors;
import pbl6.ctsv.shared.files.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class TepHocBongTest {
 final AuthAccess auth=mock(AuthAccess.class);final FoundationAccess identities=mock(FoundationAccess.class);final FoundationRoleAccess roles=mock(FoundationRoleAccess.class);final ManagedFiles files=mock(ManagedFiles.class);
 final AuthAccess.Principal principal=new AuthAccess.Principal("synthetic",UUID.randomUUID(),1);
 final AtomicBoolean allowed=new AtomicBoolean(true);final String hash="a".repeat(64);
 final TransactionTemplate tx;final TepHocBongService service;final MockMvc mvc;Optional<Boolean> binding=Optional.empty();boolean genericBound;
 final ManagedFiles.Info info=new ManagedFiles.Info(1L,10L,"test.pdf",3L,hash,true);
 TepHocBongTest(){
  var manager=new AbstractPlatformTransactionManager(){protected Object doGetTransaction(){return new Object();}protected void doBegin(Object t,TransactionDefinition d){}protected void doCommit(DefaultTransactionStatus s){}protected void doRollback(DefaultTransactionStatus s){}};tx=new TransactionTemplate(manager);
  var references=new StaticListableBeanFactory(Map.of("testReference",(TepHocBongReference)(id,a)->binding));
  service=new TepHocBongService(auth,identities,roles,new StaticListableBeanFactory(Map.of("files",files)).getBeanProvider(ManagedFiles.class),references.getBeanProvider(TepHocBongReference.class),manager,pbl6.ctsv.hocbong.access.HocBongAuthzFixture.port(user->allowed.get()));
  when(auth.verifyAccessToken("test")).thenReturn(principal);when(identities.identify(principal,false)).thenReturn(new FoundationAccess.Identity(10,null,principal));
  when(roles.findActiveGlobalRole(10,"HOC_BONG","cv_ctsv")).thenAnswer(i->allowed.get()?Optional.of(new FoundationRoleAccess.ActiveRole(20)):Optional.empty());
  when(files.describeScoped(1)).thenAnswer(i->new ManagedFiles.Scoped(info,TepHocBongService.SCOPE,genericBound));when(files.forBinding(TepHocBongService.SCOPE,1)).thenAnswer(i->new ManagedFiles.Scoped(info,TepHocBongService.SCOPE,genericBound));
  mvc=MockMvcBuilders.standaloneSetup(new TepHocBongController(auth,service)).setControllerAdvice(new HocBongErrors()).build();
 }
 @Test void uploaderCanReadUnboundMetadataWithOnlyWhitelistedFields()throws Exception{
  mvc.perform(get("/api/ctsv/hoc-bong/tep/1").header("Authorization","Bearer test")).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store")).andExpect(jsonPath("$.id").value("1")).andExpect(jsonPath("$.size").value("3")).andExpect(jsonPath("$.owner").doesNotExist()).andExpect(jsonPath("$.scope").doesNotExist());
 }
 @Test void deniedCapabilityPrecedesInvalidIdOrMultipartParsing()throws Exception{
  allowed.set(false);mvc.perform(get("/api/ctsv/hoc-bong/tep/bad").header("Authorization","Bearer test")).andExpect(status().isForbidden());mvc.perform(post("/api/ctsv/hoc-bong/tep").header("Authorization","Bearer test").content("invalid")).andExpect(status().isForbidden());verifyNoInteractions(files);
 }
 @Test void sponsoredReaderRequiresBoundEvidenceAndReauthorizesAfterStorage(){
  var actor=new pbl6.ctsv.hocbong.access.HocBongAccess.Actor(10,null,20L);
  assertThatThrownBy(()->tx.execute(s->service.describeForSponsoredRecord(actor,1))).hasMessage("PERMISSION_DENIED");
  var authz=mock(FoundationAuthzPort.class);
  when(authz.checkManagement(eq(10L),any(),eq("hocbong.taitro.record.manage"))).thenAnswer(i->allowed.get()?FoundationAuthzPort.AuthorizationDecision.allow():FoundationAuthzPort.AuthorizationDecision.deny(FoundationAuthzPort.DenialReason.PERMISSION_DENIED));
  var references=new StaticListableBeanFactory(Map.of("reference",(TepHocBongReference)(id,a)->binding));
  var sponsored=new TepHocBongService(auth,identities,roles,new StaticListableBeanFactory(Map.of("files",files)).getBeanProvider(ManagedFiles.class),references.getBeanProvider(TepHocBongReference.class),tx.getTransactionManager(),authz);
  assertThatThrownBy(()->tx.execute(s->sponsored.describeForSponsoredRecord(actor,1))).hasMessage("NOT_FOUND");
  genericBound=true;binding=Optional.of(true);
  assertThat(tx.execute(s->sponsored.describeForSponsoredRecord(actor,1)).id()).isEqualTo("1");
  when(files.read(1)).thenAnswer(i->{assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();allowed.set(false);return new ManagedFiles.Pdf(1,"test.pdf",hash,new byte[]{1,2,3});});
  assertThatThrownBy(()->sponsored.noiDungHoSoTaiTro(principal,()->1)).hasMessage("PERMISSION_DENIED");
  verify(files).read(1);
 }
 @Test void missingOrDuplicateBearerIsUnauthorized()throws Exception{
  mvc.perform(get("/api/ctsv/hoc-bong/tep/1")).andExpect(status().isUnauthorized());mvc.perform(get("/api/ctsv/hoc-bong/tep/1").header("Authorization","Bearer test","Bearer test")).andExpect(status().isBadRequest());verifyNoInteractions(files);
 }
 @Test void wrongOwnerOrScopeCannotReachProvider(){
  when(files.describeScoped(1)).thenReturn(new ManagedFiles.Scoped(new ManagedFiles.Info(1L,99L,"other.pdf",3,hash,true),TepHocBongService.SCOPE,false));assertThatThrownBy(()->service.noiDung(principal,()->1)).hasMessage("NOT_FOUND");
  when(files.describeScoped(1)).thenReturn(new ManagedFiles.Scoped(info,"module:other",false));assertThatThrownBy(()->service.metadata(principal,()->1)).hasMessage("NOT_FOUND");verify(files,never()).read(anyLong());
 }
 @Test void boundDenyAndUnresolvedSharedReferenceNeverFallBackToUploader(){binding=Optional.of(false);assertThatThrownBy(()->service.metadata(principal,()->1)).hasMessage("NOT_FOUND");binding=Optional.empty();genericBound=true;assertThatThrownBy(()->service.metadata(principal,()->1)).hasMessage("NOT_FOUND");}
 @Test void boundGrantUsesObjectAuthorizationRatherThanUploader(){binding=Optional.of(true);when(files.describeScoped(1)).thenReturn(new ManagedFiles.Scoped(new ManagedFiles.Info(1L,99L,"other.pdf",3,hash,true),TepHocBongService.SCOPE,true));assertThat(service.metadata(principal,()->1).id()).isEqualTo("1");}
 @Test void revokedDuringNetworkCannotReturnBytes(){when(files.read(1)).thenAnswer(i->{assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();allowed.set(false);return new ManagedFiles.Pdf(1,"test.pdf",hash,new byte[]{1,2,3});});assertThatThrownBy(()->service.noiDung(principal,()->1)).hasMessage("PERMISSION_DENIED");}
 @Test void changedObjectAuthorizationDuringDownloadIsRechecked(){when(files.read(1)).thenAnswer(i->{binding=Optional.of(false);return new ManagedFiles.Pdf(1,"test.pdf",hash,new byte[]{1,2,3});});assertThatThrownBy(()->service.noiDung(principal,()->1)).hasMessage("NOT_FOUND");}
 @Test void sharedProviderFailureRetainsProblemCode()throws Exception{when(files.read(1)).thenThrow(FileProblem.unavailable());mvc.perform(get("/api/ctsv/hoc-bong/tep/1/noi-dung").header("Authorization","Bearer test")).andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("STORAGE_UNAVAILABLE"));}
 @Test void bindRequiresCallerTransactionAndExpectedHashAndNoReference(){assertThatThrownBy(()->service.requireBindable(new pbl6.ctsv.hocbong.access.HocBongAccess.Actor(10,null,20L),1,hash)).isInstanceOf(IllegalStateException.class);tx.executeWithoutResult(s->{var actor=new pbl6.ctsv.hocbong.access.HocBongAccess.Actor(10,null,20L);assertThat(service.requireBindable(actor,1,hash).id()).isEqualTo("1");assertThatThrownBy(()->service.requireBindable(actor,1,"b".repeat(64))).hasMessage("FILE_INTEGRITY_FAILED");binding=Optional.of(false);assertThatThrownBy(()->service.requireBindable(actor,1,hash)).hasMessage("FILE_ALREADY_BOUND");});}
 @Test void readRejectsInvalidQueryAndBodyAndIdAfterCapability()throws Exception{for(var request:List.of(get("/api/ctsv/hoc-bong/tep/0"),get("/api/ctsv/hoc-bong/tep/1?q=x"),get("/api/ctsv/hoc-bong/tep/1").content("body")))mvc.perform(request.header("Authorization","Bearer test")).andExpect(status().isBadRequest());}
 @Test void uploadValidatesHeadersBeforeCallingStorage()throws Exception{mvc.perform(post("/api/ctsv/hoc-bong/tep").header("Authorization","Bearer test").contentType("multipart/form-data;boundary=x").header("Idempotency-Key","bad")).andExpect(status().isBadRequest());mvc.perform(post("/api/ctsv/hoc-bong/tep?x=1").header("Authorization","Bearer test")).andExpect(status().isBadRequest());verifyNoInteractions(files);}
}
