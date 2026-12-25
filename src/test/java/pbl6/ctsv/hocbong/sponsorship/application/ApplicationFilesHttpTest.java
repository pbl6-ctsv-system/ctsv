package pbl6.ctsv.hocbong.sponsorship.application;

import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.*;
import org.springframework.transaction.support.*;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.hocbong.api.TepHocBongAccess;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.files.TepHocBongService;
import pbl6.ctsv.hocbong.web.HocBongErrors;
import pbl6.ctsv.shared.files.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static pbl6.ctsv.hocbong.sponsorship.application.ApplicationDtos.MEDIA;

class ApplicationFilesHttpTest {
    final AuthAccess auth=mock(AuthAccess.class);final FoundationAccess identity=mock(FoundationAccess.class);
    final ApplicationService service=mock(ApplicationService.class);final TepHocBongAccess binding=mock(TepHocBongAccess.class);final ManagedFiles files=mock(ManagedFiles.class);
    final AuthAccess.Principal principal=new AuthAccess.Principal("test",UUID.randomUUID(),0);final AtomicBoolean allowed=new AtomicBoolean(true);
    final String hash="a".repeat(64);MockMvc mvc;
    @BeforeEach void setup(){
        var manager=new AbstractPlatformTransactionManager(){protected Object doGetTransaction(){return new Object();}protected void doBegin(Object o,TransactionDefinition d){}protected void doCommit(DefaultTransactionStatus s){}protected void doRollback(DefaultTransactionStatus s){}};
        when(auth.verifyAccessToken("sv")).thenReturn(principal);when(identity.identify(principal,false)).thenReturn(new FoundationAccess.Identity(301,501L,principal));
        doAnswer(i->{assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();if(!allowed.get())throw new HocBongFailure(403,"FORBIDDEN");return null;}).when(service).require(any(),anyBoolean());
        when(binding.describeForStudent(any(),eq(9L))).thenReturn(new TepHocBongAccess.Tep("9","proof.pdf","application/pdf","3",hash,"ready"));
        var provider=new StaticListableBeanFactory(Map.of("files",files)).getBeanProvider(ManagedFiles.class);
        mvc=MockMvcBuilders.standaloneSetup(new ApplicationFilesController(auth,identity,service,binding,provider,manager)).setControllerAdvice(new HocBongErrors()).build();
    }
    @Test void uploadUsesEvidenceOwnerScopeAndNoTransactionAcrossNetwork()throws Exception{
        var key=UUID.randomUUID();when(files.uploadEvidence(eq(TepHocBongService.SCOPE),eq(key),eq(301L),any())).thenAnswer(i->{assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();return new ManagedFiles.Uploaded(new ManagedFiles.Info(9,301L,"proof.pdf",3,hash,true),false);});
        mvc.perform(post(ApplicationController.BASE+"/tep").header("Authorization","Bearer sv").accept(MEDIA).contentType("multipart/form-data;boundary=test").header("Idempotency-Key",key).content("synthetic parser delegated")).andExpect(status().isCreated()).andExpect(jsonPath("id").value("9"));verify(service,times(2)).require(any(),eq(true));
    }
    @Test void postUploadRevocationDeniesSuccessAfterStorage()throws Exception{
        when(files.uploadEvidence(anyString(),any(),anyLong(),any())).thenAnswer(i->{allowed.set(false);return new ManagedFiles.Uploaded(new ManagedFiles.Info(9,301L,"proof.pdf",3,hash,true),false);});
        mvc.perform(post(ApplicationController.BASE+"/tep").header("Authorization","Bearer sv").accept(MEDIA).contentType("multipart/form-data;boundary=test").header("Idempotency-Key",UUID.randomUUID()).content("synthetic")).andExpect(status().isForbidden());
    }
    @Test void lookupIsSqlOnlyAndReturnsPendingWithoutProviderRetry()throws Exception{
        var key=UUID.randomUUID();when(files.operation(TepHocBongService.SCOPE,key,301)).thenReturn(new ManagedFiles.Operation(key,"pending",null));
        mvc.perform(get(ApplicationController.BASE+"/tep/lenh-tai/"+key).header("Authorization","Bearer sv").accept(MEDIA)).andExpect(status().isOk()).andExpect(jsonPath("state").value("pending"));verify(files,never()).uploadEvidence(anyString(),any(),anyLong(),any());
    }
    @Test void downloadReauthorizesAfterNetworkBeforeReturningBytes()throws Exception{
        when(files.read(9)).thenAnswer(i->{assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();allowed.set(false);return new ManagedFiles.Pdf(9,"proof.pdf",hash,new byte[]{1,2,3});});
        mvc.perform(get(ApplicationController.BASE+"/tep/9/noi-dung").header("Authorization","Bearer sv").accept("application/pdf")).andExpect(status().isForbidden());verify(auth,times(2)).requireCtsvAccess(principal,principal.accountId());
    }
}
