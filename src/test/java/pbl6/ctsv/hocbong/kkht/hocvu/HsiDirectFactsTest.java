package pbl6.ctsv.hocbong.kkht.hocvu;

import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.hocbong.kkht.hocvu.validation.DuLieuTheoKyValidator;
import static org.assertj.core.api.Assertions.*;

class HsiDirectFactsTest {
    @Test void aUniqueHistoricalAcademicProgrammeDoesNotRequireAnIndependentProgressRow(){
        var fixture=new DuLieuTheoKyValidatorTest();
        var result=new DuLieuTheoKyValidator().kiemTra(fixture.data(BigDecimal.TEN,false,List.of(),fixture.fees("12000000.1234567890")),true,false,"CN");
        assertThat(result.hopLe()).isTrue();assertThat(result.tongHocPhi()).isEqualByComparingTo("12000000.1234567890");
    }
}
