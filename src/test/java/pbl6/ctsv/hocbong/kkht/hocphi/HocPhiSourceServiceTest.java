package pbl6.ctsv.hocbong.kkht.hocphi;

import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.hocbong.kkht.hocphi.api.NguonHocPhiAccess;
import pbl6.ctsv.hocbong.kkht.hocphi.dto.HocPhiDtos.*;
import pbl6.ctsv.hocbong.kkht.hocphi.service.HocPhiSourceService;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class HocPhiSourceServiceTest {
    final NguonHocPhiAccess port=mock(NguonHocPhiAccess.class);
    final HocPhiSourceService service=new HocPhiSourceService(port);
    final YeuCau request=new YeuCau(21,List.of(new SinhVien(1,"00123",30)));
    @AfterEach void clear(){TransactionSynchronizationManager.clear();}
    @Test void refusesExternalCallInsideSqlTransaction(){
        TransactionSynchronizationManager.setActualTransactionActive(true);
        assertThatThrownBy(()->service.doc(request)).isInstanceOf(IllegalStateException.class);
        verifyNoInteractions(port);
    }
    @Test void returnsOnlyActualSourceResultWithoutInventingMoney(){
        var data=new LoNguon("SYN-TC","canonical-test-v1",null,null,
            List.of(new DongNguon(2,"00123","KY-TC-A",java.math.BigDecimal.ZERO,"SYN-2")));
        when(port.doc(request)).thenReturn(data);
        assertThat(service.doc(request)).isSameAs(data);verify(port,times(1)).doc(request);
    }
    @Test void unavailableSourceAndNullResultNeverBecomeSuccessfulEmptyBatch(){
        when(port.doc(request)).thenReturn(null);assertThatThrownBy(()->service.doc(request)).isInstanceOf(IllegalStateException.class);
        var failure=new IllegalStateException("SYN source unavailable");when(port.doc(request)).thenThrow(failure);
        assertThatThrownBy(()->service.doc(request)).isSameAs(failure);verify(port,times(2)).doc(request);
    }
    @Test void malformedRequestDoesNotReachExternalSource(){
        assertThatThrownBy(()->service.doc(null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->service.doc(new YeuCau(0,request.sinhVien()))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->service.doc(new YeuCau(21,List.of(new SinhVien(1,"a",30),new SinhVien(1,"b",30)))))
            .isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(port);
    }
}
