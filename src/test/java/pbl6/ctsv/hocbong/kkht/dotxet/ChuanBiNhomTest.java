package pbl6.ctsv.hocbong.kkht.dotxet;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.hocbong.api.*;
import pbl6.ctsv.hocbong.kkht.dotxet.dto.*;
import pbl6.ctsv.hocbong.kkht.dotxet.service.*;
import pbl6.ctsv.hocbong.kkht.hocvu.DuLieuTheoKyServiceTest;
import pbl6.ctsv.hocbong.kkht.phamvi.dto.PhamViNhomDtos.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class ChuanBiNhomTest {
    final DotXetNhomService rounds=mock(DotXetNhomService.class);final QuyTacApDungAccess policy=mock(QuyTacApDungAccess.class);
    final DauVaoDotXetGuard guard=mock(DauVaoDotXetGuard.class);
    final ChuanBiNhomService service=new ChuanBiNhomService(rounds,policy,List.of(guard),new ObjectMapper());
    final Nhom group=new Nhom("1","K24",2024,"2","F","SYN","3","Q","SYN","4","SYN",1,1,false,false,List.of(new ChuongTrinh("10","A","SYN","CN","21","2410")));
    @BeforeEach void setup(){TransactionSynchronizationManager.setActualTransactionActive(true);when(rounds.doc(7)).thenReturn(new DotXetNhomDtos.View(DuLieuTheoKyServiceTest.context(group).dotXet(),"\"tag\""));}
    @AfterEach void close(){TransactionSynchronizationManager.clear();}
    @Test void contextIsStableSavedMetadataWithASeparateEtag(){var first=service.doc(7);assertThat(service.doc(7)).isEqualTo(first);assertThat(first.etag()).isNotEqualTo(first.body().roundEtag());assertThat(first.body().phamVi().membershipRevision()).isEqualTo("B".repeat(43));assertThat(first.body().phamVi().groups()).containsExactly(group);}
    @Test void roundPreconditionPrecedesDraftGuardsAndPolicy(){assertThatThrownBy(()->service.yeuCauHienHanh(7,"\"old\"")).hasMessage("VERSION_CONFLICT");verifyNoInteractions(guard,policy);}
    @Test void missingPreconditionDoesNotReadAnySource(){assertThatThrownBy(()->service.yeuCauHienHanh(7,null)).hasMessage("PRECONDITION_REQUIRED");verifyNoInteractions(guard,policy);}
    @Test void contextChecksSavedRoundThenGuardsAndPolicy(){service.yeuCauHienHanh(7,"\"tag\"");var order=inOrder(rounds,guard,policy);order.verify(rounds).doc(7);order.verify(guard).yeuCauDuocSua(7);order.verify(policy).kiemTraLuaChon(12,true,"KHONG_LOC");}
}
