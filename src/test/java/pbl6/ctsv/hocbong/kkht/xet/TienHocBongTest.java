package pbl6.ctsv.hocbong.kkht.xet;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import pbl6.ctsv.hocbong.kkht.xet.service.*;
import static org.assertj.core.api.Assertions.*;
class TienHocBongTest {
 final PhanLoaiEngine levels=new PhanLoaiEngine(new ObjectMapper());
 @ParameterizedTest @CsvSource({"9,90,10000000.1234567890,15000000.1851851835,15000000","9.2,85,10000000.1234567890,12000000.1481481468,12000000","9.2,70,10000000.1234567890,10000000.1234567890,10000000","9,90,0,0,0","9,90,0.3333333333,0.49999999995,0","9,90,0.3333333334,0.5000000001,1"})
 void exactProductThenRoundOnce(String average,String conduct,String fee,String raw,String rounded){var r=TienHocBong.tinh(levels.danhGia(PhanLoaiEngineTest.policy(),PhanLoaiEngineTest.gate(average,conduct,"DAT",fee)));assertThat(r.chuaLamTron()).isEqualByComparingTo(raw);assertThat(r.tuDong()).isEqualByComparingTo(rounded);assertThat(r.tuDong().scale()).isZero();}
 @Test void noMoneyForNullOrFailedOrBelowLevel(){for(var gate:java.util.List.of(PhanLoaiEngineTest.gate(null,null,"KHONG_XET","10"),PhanLoaiEngineTest.gate("10","100","KHONG_DAT","10"),PhanLoaiEngineTest.gate("6","100","DAT","10"))){var r=TienHocBong.tinh(levels.danhGia(PhanLoaiEngineTest.policy(),gate));assertThat(r.chuaLamTron()).isNull();assertThat(r.tuDong()).isNull();}}
 @Test void veryLargeProductKeepsMoreThan38DigitsBeforeRounding(){var policy=PhanLoaiEngineTest.policy().replace("1.5000","999999999999999.9999");var r=TienHocBong.tinh(levels.danhGia(policy,PhanLoaiEngineTest.gate("10","100","DAT","999999999999999999.9999999999")));assertThat(r.chuaLamTron().precision()).isGreaterThan(38);assertThat(r.chuaLamTron().toPlainString()).isEqualTo("999999999999999999899999999900000.00000000000001");assertThat(r.tuDong()).isEqualByComparingTo("999999999999999999899999999900000");}
 @Test void invalidTuitionDoesNotBecomeZero(){assertThatThrownBy(()->TienHocBong.tinh(levels.danhGia(PhanLoaiEngineTest.policy(),PhanLoaiEngineTest.gate("9","90","DAT","-1")))).hasMessage("PREPARED_DATA_NOT_READY");}
}
