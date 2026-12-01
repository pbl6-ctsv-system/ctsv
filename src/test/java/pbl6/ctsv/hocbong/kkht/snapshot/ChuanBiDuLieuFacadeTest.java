package pbl6.ctsv.hocbong.kkht.snapshot;

import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.transaction.*;
import org.springframework.transaction.support.*;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.hocbong.access.HocBongAccess;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.hocphi.dto.HocPhiChuanBiDtos.*;
import pbl6.ctsv.hocbong.kkht.hocphi.nhapfile.*;
import pbl6.ctsv.hocbong.kkht.hocphi.service.HocPhiPreviewService;
import pbl6.ctsv.hocbong.kkht.snapshot.dto.DuLieuChuanBiDtos.*;
import pbl6.ctsv.hocbong.kkht.snapshot.service.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Real transaction-boundary orchestration with source/parser/persistence doubles, not SQL evidence. */
class ChuanBiDuLieuFacadeTest {
    final NguCanhHocPhiService contexts=mock(NguCanhHocPhiService.class);final HocPhiExcelParser parser=mock(HocPhiExcelParser.class);
    final HocPhiPreviewService preview=mock(HocPhiPreviewService.class);final ChotDuLieuService writer=mock(ChotDuLieuService.class);
    final FoundationAccess identities=mock(FoundationAccess.class);final FoundationRoleAccess roles=mock(FoundationRoleAccess.class);
    final AuthAccess.Principal principal=new AuthAccess.Principal("SYN",UUID.randomUUID(),0);
    final Preview body=new Preview("7","\"tag\"","41","A".repeat(43),null,null,"UNCONFIGURED",0,0,0,0,true,List.of(),0,20,0,List.of(),0);
    final Lenh request=new Lenh(41,new byte[]{1,2,3},"A".repeat(43),new int[]{0,20});ChuanBiDuLieuFacade facade;
    @BeforeEach void setup(){
        var manager=new PlatformTransactionManager(){
            public TransactionStatus getTransaction(TransactionDefinition definition){assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();TransactionSynchronizationManager.setActualTransactionActive(true);return new SimpleTransactionStatus();}
            public void commit(TransactionStatus s){TransactionSynchronizationManager.setActualTransactionActive(false);}
            public void rollback(TransactionStatus s){TransactionSynchronizationManager.setActualTransactionActive(false);}
        };
        when(identities.identify(principal,true)).thenReturn(new FoundationAccess.Identity(301,null,principal));
        when(roles.findActiveGlobalRole(301,"HOC_BONG","hoc_bong_chuyen_vien")).thenReturn(Optional.of(new FoundationRoleAccess.ActiveRole(74)));
        when(contexts.doc(7,"\"tag\"",41)).thenAnswer(c->{assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();return null;});
        when(parser.doc(any())).thenAnswer(c->{assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();return new HocPhiExcelDtos.KetQua("Sheet1",HocPhiExcelParser.PROFILE,"a".repeat(64),List.of());});
        when(preview.xem(any(),any(),any())).thenAnswer(c->{assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();return new KeHoach(body,"B".repeat(43),List.of());});
        facade=new ChuanBiDuLieuFacade(new HocBongAccess(manager,identities,roles),contexts,parser,preview,writer);
    }
    @AfterEach void cleanup(){TransactionSynchronizationManager.clear();}
    @Test void previewLeavesLocalTransactionBeforeParsingFile(){assertThat(facade.xem(principal,7,"\"tag\"",request)).isEqualTo(body);assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();}
    @Test void confirmationRechecksAuthorizationAndContextAfterOutsideParsing(){
        when(writer.replay(anyLong(),anyString(),any(),any(),any())).thenAnswer(c->{assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();return Optional.empty();});
        var made=new Created(new Receipt(null,"\"next\""),false);
        when(writer.xacNhan(anyLong(),anyString(),any(),any(),any(),any(),any())).thenAnswer(c->{assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();return made;});
        assertThat(facade.xacNhan(principal,7,"\"tag\"",UUID.randomUUID(),request)).isEqualTo(made);
        var order=inOrder(writer,contexts,parser);order.verify(writer).replay(anyLong(),anyString(),any(),any(),any());order.verify(contexts).doc(7,"\"tag\"",41);order.verify(parser).doc(any());order.verify(writer).xacNhan(anyLong(),anyString(),any(),any(),any(),any(),any());
        verify(identities,times(2)).identify(principal,true);assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
    }
    @Test void committedReplayDoesNotParseOrReadNewSource(){var made=new Created(new Receipt(null,"\"current\""),true);when(writer.replay(anyLong(),anyString(),any(),any(),any())).thenReturn(Optional.of(made));assertThat(facade.xacNhan(principal,7,"\"tag\"",UUID.randomUUID(),request)).isEqualTo(made);verifyNoInteractions(parser,contexts);}
    @Test void invalidFileStopsBeforeFinalWriteAndDoesNotKeepTransactionOpen(){when(parser.doc(any())).thenThrow(new HocPhiExcelDtos.FileFailure("XLSX_FILE_LIMIT"));assertThatThrownBy(()->facade.xem(principal,7,"\"tag\"",request)).isInstanceOfSatisfying(HocBongFailure.class,e->assertThat(e.status()).isEqualTo(413));verifyNoInteractions(writer);assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();}
    @Test void refusesOuterTransactionRatherThanRetainingItAcrossFileWork(){TransactionSynchronizationManager.setActualTransactionActive(true);assertThatThrownBy(()->facade.xem(principal,7,"\"tag\"",request)).isInstanceOf(IllegalStateException.class);verifyNoInteractions(contexts,parser);}
}
