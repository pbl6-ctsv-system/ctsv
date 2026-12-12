package pbl6.ctsv.hocbong.kkht.snapshot;

import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.transaction.*;
import org.springframework.transaction.support.*;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.hocbong.access.HocBongAccess;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.snapshot.dto.DuLieuChuanBiDtos.*;
import pbl6.ctsv.hocbong.kkht.snapshot.service.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** HSI06 replaces fresh parse/publication with receipt-only compatibility, never a writer enable flag. */
class ChuanBiDuLieuFacadeTest {
    final ChotDuLieuService writer=mock(ChotDuLieuService.class);
    final FoundationAccess identities=mock(FoundationAccess.class);final FoundationRoleAccess roles=mock(FoundationRoleAccess.class);
    final AuthAccess.Principal principal=new AuthAccess.Principal("SYN",UUID.randomUUID(),0);
    final Lenh request=new Lenh(41,new byte[]{1,2,3},"A".repeat(43),new int[]{0,20});ChuanBiDuLieuFacade facade;
    @BeforeEach void setup(){
        var manager=new PlatformTransactionManager(){
            public TransactionStatus getTransaction(TransactionDefinition definition){assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();TransactionSynchronizationManager.setActualTransactionActive(true);return new SimpleTransactionStatus();}
            public void commit(TransactionStatus s){TransactionSynchronizationManager.setActualTransactionActive(false);}
            public void rollback(TransactionStatus s){TransactionSynchronizationManager.setActualTransactionActive(false);}
        };
        when(identities.identify(principal,false)).thenReturn(new FoundationAccess.Identity(301,null,principal));
        when(roles.findActiveGlobalRole(301,"HOC_BONG","cv_ctsv")).thenReturn(Optional.of(new FoundationRoleAccess.ActiveRole(74)));
        facade=new ChuanBiDuLieuFacade(new HocBongAccess(manager,identities,roles,pbl6.ctsv.hocbong.access.HocBongAuthzFixture.port()),writer);
    }
    @AfterEach void cleanup(){TransactionSynchronizationManager.clear();}
    @Test void previewIsRetiredWithoutParsingWorkbook(){
        assertThatThrownBy(()->facade.xem(principal,7,null,null)).isInstanceOfSatisfying(HocBongFailure.class,e->{assertThat(e.status()).isEqualTo(410);assertThat(e.code()).isEqualTo("INPUT_PREPARATION_RETIRED");});
        verifyNoInteractions(writer);assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
    }
    @Test void freshConfirmationIsRetiredAfterReceiptLookup(){
        when(writer.replay(anyLong(),anyString(),any(),any(),any())).thenAnswer(c->{assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();return Optional.empty();});
        assertThatThrownBy(()->facade.xacNhan(principal,7,"\"tag\"",UUID.randomUUID(),request)).isInstanceOfSatisfying(HocBongFailure.class,e->assertThat(e.status()).isEqualTo(410));
        verify(writer,never()).xacNhan(anyLong(),anyString(),any(),any(),any(),any(),any());assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
    }
    @Test void committedReplayDoesNotParseOrReadNewSource(){var made=new Created(new Receipt(null,"\"current\""),true);when(writer.replay(anyLong(),anyString(),any(),any(),any())).thenReturn(Optional.of(made));assertThat(facade.xacNhan(principal,7,"\"tag\"",UUID.randomUUID(),request)).isEqualTo(made);verify(writer,never()).xacNhan(anyLong(),anyString(),any(),any(),any(),any(),any());}
    @Test void rawWorkbookHashAndLegacyProfileRemainPartOfIntent(){
        var one=ChuanBiDuLieuFacade.requestHash(7,"\"tag\"",request,request.file());
        // Golden V58 preimages: namespace/original tag/IDs/raw SHA/profile must remain byte-identical.
        assertThat(HexFormat.of().formatHex(one)).isEqualTo("c735652236b089f4fb284fe182a9f58a357c13c438451cedf6c8d92e39ca7d9d");
        assertThat(HexFormat.of().formatHex(ChuanBiDuLieuFacade.requestHash(7,"\"tag\"",request,null))).isEqualTo("d292f443366557fe6fd2206a667264a0d51017132a7a86010a7cb5d7cd274fee");
        assertThat(one).isNotEqualTo(ChuanBiDuLieuFacade.requestHash(7,"\"tag\"",request,new byte[]{1,2,4}));
        assertThat(one).isNotEqualTo(ChuanBiDuLieuFacade.requestHash(7,"\"other\"",request,request.file()));
        assertThat(one).isNotEqualTo(ChuanBiDuLieuFacade.requestHash(7,"\"tag\"",request,null));
    }
    @Test void refusesOuterTransactionRatherThanRetainingIt(){TransactionSynchronizationManager.setActualTransactionActive(true);assertThatThrownBy(()->facade.xem(principal,7,null,null)).isInstanceOf(IllegalStateException.class);verifyNoInteractions(writer);}
}
