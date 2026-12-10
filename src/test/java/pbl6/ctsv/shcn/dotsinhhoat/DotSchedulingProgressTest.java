package pbl6.ctsv.shcn.dotsinhhoat;

import org.junit.jupiter.api.Test;
import pbl6.ctsv.shcn.dotsinhhoat.dto.DotDtos.ThongTinDot;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class DotSchedulingProgressTest {
    @Test void mixedDoneAndUnscheduledIsAnIncompleteRoundRequiringAttention(){
        var f=new DotServiceTest();f.setup();when(f.repository.information(any())).thenReturn(new ThongTinDot(null,"2026-2027",1,2,1,0,false,true));
        assertThat(f.service.dto(f.root()).trangThaiXepLichTongHop()).isEqualTo("CO_LOI_XEP_LICH");
    }
}
