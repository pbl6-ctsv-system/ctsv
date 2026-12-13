package pbl6.ctsv.hocbong.files;

import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.transaction.*;
import org.springframework.transaction.support.*;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.hocbong.access.*;
import pbl6.ctsv.hocbong.api.*;
import pbl6.ctsv.shared.files.ManagedFiles;
import static org.mockito.Mockito.*;
import static org.assertj.core.api.Assertions.*;

class TepQuyenQuyetDinhTest {
 @Test void decisionWriterCanUploadAndBindWithoutRoundManageButRevocationStillDenies()throws Exception{
  var auth=mock(AuthAccess.class);var identities=mock(FoundationAccess.class);var roles=mock(FoundationRoleAccess.class);var authz=mock(FoundationAuthzPort.class);var files=mock(ManagedFiles.class);
  var allowed=new AtomicBoolean(true);var principal=new AuthAccess.Principal("SYN-DOC",UUID.randomUUID(),0);var actor=new HocBongAccess.Actor(1,null,2L);String hash="a".repeat(64);
  var manager=new AbstractPlatformTransactionManager(){protected Object doGetTransaction(){return new Object();}protected void doBegin(Object t,TransactionDefinition d){}protected void doCommit(DefaultTransactionStatus s){}protected void doRollback(DefaultTransactionStatus s){}};
  var beans=new StaticListableBeanFactory(Map.of("files",files));var service=new TepHocBongService(auth,identities,roles,beans.getBeanProvider(ManagedFiles.class),beans.getBeanProvider(TepHocBongReference.class),manager,authz);
  when(identities.identify(principal,false)).thenReturn(new FoundationAccess.Identity(1,null,principal));when(roles.findActiveGlobalRole(1,"HOC_BONG","cv_ctsv")).thenReturn(Optional.of(new FoundationRoleAccess.ActiveRole(2)));
  when(authz.isPermissionActive(QuyenHocBong.DECISION)).thenReturn(true);
  when(authz.checkManagement(eq(1L),any(),anyString())).thenAnswer(i->allowed.get()&&!QuyenHocBong.MANAGE.equals(i.getArgument(2))?FoundationAuthzPort.AuthorizationDecision.allow():FoundationAuthzPort.AuthorizationDecision.deny(FoundationAuthzPort.DenialReason.PERMISSION_DENIED));
  var info=new ManagedFiles.Info(3,1L,"SYN.pdf",10,hash,true);when(files.describeScoped(3)).thenReturn(new ManagedFiles.Scoped(info,TepHocBongService.SCOPE,false));when(files.forBinding(TepHocBongService.SCOPE,3)).thenReturn(new ManagedFiles.Scoped(info,TepHocBongService.SCOPE,false));
  when(files.upload(eq(TepHocBongService.SCOPE),any(),eq(1L),any())).thenAnswer(i->{assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();return new ManagedFiles.Uploaded(info,false);});
  service.taiLen(principal,()->new TepHocBongService.LenhTai(UUID.randomUUID(),new org.springframework.mock.web.MockHttpServletRequest()));
  var tx=new TransactionTemplate(manager);tx.executeWithoutResult(s->{assertThat(service.requireBindableForDecision(actor,3,hash).id()).isEqualTo("3");assertThatThrownBy(()->service.requireBindable(actor,3,hash)).hasMessage("PERMISSION_DENIED");});
  allowed.set(false);assertThatThrownBy(()->service.taiLen(principal,()->{throw new AssertionError("Cannot parse before permission");})).hasMessage("PERMISSION_DENIED");
 }
}
