package pbl6.ctsv.hocbong.kkht.kiemtra;

import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.transaction.*;
import org.springframework.transaction.support.*;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.hocbong.access.*;
import pbl6.ctsv.hocbong.kkht.kiemtra.service.*;
import pbl6.ctsv.shared.files.ManagedFiles;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** External bytes are STUB; real transaction boundaries and late permission checks are observed. */
class KiemTraPdfServiceTest {
    static class Manager extends AbstractPlatformTransactionManager {
        protected Object doGetTransaction(){return new Object();}
        protected void doBegin(Object tx,TransactionDefinition definition){}
        protected void doCommit(DefaultTransactionStatus status){}
        protected void doRollback(DefaultTransactionStatus status){}
    }
    final AuthAccess auth=mock(AuthAccess.class);
    final FoundationAccess identity=mock(FoundationAccess.class);
    final FoundationRoleAccess roles=mock(FoundationRoleAccess.class);
    final FoundationAuthzPort authz=mock(FoundationAuthzPort.class);
    final KiemTraService reviews=mock(KiemTraService.class);
    final ManagedFiles files=mock(ManagedFiles.class);
    final AtomicBoolean permitted=new AtomicBoolean(true);
    final AuthAccess.Principal principal=new AuthAccess.Principal("SYN-PP",UUID.randomUUID(),0);
    final HocBongAccess.Caller caller=new HocBongAccess.Caller(principal,null);
    KiemTraPdfService service;
    @BeforeEach void setup() {
        when(identity.identify(principal,false)).thenReturn(new FoundationAccess.Identity(11,null,principal));
        when(roles.findActiveGlobalRole(11,"HOC_BONG","pho_truong_phong")).thenReturn(Optional.of(new FoundationRoleAccess.ActiveRole(12)));
        when(authz.checkManagement(anyLong(),any(),anyString())).thenAnswer(i -> permitted.get()&&QuyenHocBong.CONFIRM.equals(i.getArgument(2))?FoundationAuthzPort.AuthorizationDecision.allow():FoundationAuthzPort.AuthorizationDecision.deny(FoundationAuthzPort.DenialReason.PERMISSION_DENIED));
        when(reviews.bienBan(eq(8L),any())).thenAnswer(i -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();
            return new KiemTraService.CanCuPdf(9,"a".repeat(64),10);
        });
        var beans=new StaticListableBeanFactory(Map.of("files",files));
        service=new KiemTraPdfService(new HocBongAccess(new Manager(),identity,roles,authz),reviews,auth,beans.getBeanProvider(ManagedFiles.class));
    }
    @Test void readsExactPdfOutsideTransactionAndRechecksBeforeReturningBytes() {
        when(files.read(9)).thenAnswer(i -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            return new ManagedFiles.Pdf(9,"SYN.pdf","a".repeat(64),new byte[]{1,2,3});
        });
        assertThat(service.doc(caller,() -> 8).bytes()).containsExactly(1,2,3);
        verify(reviews,times(2)).bienBan(eq(8L),any());verify(auth,times(2)).requireCtsvAccess(principal,principal.accountId());
    }
    @Test void hotRevokeDuringDownloadNeverReturnsBytes() {
        when(files.read(9)).thenAnswer(i -> { permitted.set(false);return new ManagedFiles.Pdf(9,"SYN.pdf","a".repeat(64),new byte[]{1}); });
        assertThatThrownBy(() -> service.doc(caller,() -> 8)).hasMessage("PERMISSION_DENIED");
    }
    @Test void mismatchedReturnedFileOrHashNeverLeavesBoundary() {
        when(files.read(9)).thenReturn(new ManagedFiles.Pdf(99,"wrong.pdf","a".repeat(64),new byte[]{1}));
        assertThatThrownBy(() -> service.doc(caller,() -> 8)).hasMessage("FILE_INTEGRITY_FAILED");
        when(files.read(9)).thenReturn(new ManagedFiles.Pdf(9,"wrong.pdf","b".repeat(64),new byte[]{1}));
        assertThatThrownBy(() -> service.doc(caller,() -> 8)).hasMessage("FILE_INTEGRITY_FAILED");
    }
    @Test void deniedPermissionPrecedesSelectorAndProvider() {
        permitted.set(false);
        assertThatThrownBy(() -> service.doc(caller,() -> {throw new AssertionError("must not parse selector");})).hasMessage("PERMISSION_DENIED");
        verifyNoInteractions(files,reviews);
    }
}
