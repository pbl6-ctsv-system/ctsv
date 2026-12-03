package pbl6.ctsv.hocbong.kkht.xet;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import pbl6.ctsv.hocbong.kkht.xet.service.*;
import static org.assertj.core.api.Assertions.*;
class PhanLoaiEngineTest {
 final PhanLoaiEngine engine=new PhanLoaiEngine(new ObjectMapper());
 static String policy(){return """
 {"levels":{"A":{"academicAverageMin":"9.00","conductScoreMin":90,"tuitionMultiplier":"1.5000"},
 "B":{"academicAverageMin":"8.00","conductScoreMin":80,"tuitionMultiplier":"1.2000"},
 "C":{"academicAverageMin":"7.00","conductScoreMin":65,"tuitionMultiplier":"1.0000"}}}
 """;}
 static DieuKienEngine.KetQua gate(String average,String conduct,String status,String fee){
  var input=new DieuKienEngine.DauVao(1,2,average==null?null:new BigDecimal(average),conduct==null?null:new BigDecimal(conduct),null,null,new BigDecimal(fee),List.of());
  return new DieuKienEngine.KetQua(input,status,status.equals("KHONG_XET")?"Không xét: chưa có điểm trung bình học bổng":null,List.of());
 }
 @ParameterizedTest @CsvSource(value={"9.2,85,B","9.2,70,C","9,90,A","9,89.9999999999,B","8,80,B","8,79.9999999999,C","7,65,C","6.9999999999,100,NONE","10,64.9999999999,NONE"},nullValues="NONE")
 void highestLevelNeedsBothExactThresholds(String average,String conduct,String expected){var r=engine.danhGia(policy(),gate(average,conduct,"DAT","10"));assertThat(r.loai()).isEqualTo(expected);assertThat(r.trangThai()).isEqualTo(expected==null?"KHONG_DAT":"DAT");}
 @Test void fallbackTraceShowsOnlyLevelsActuallyChecked(){var r=engine.danhGia(policy(),gate("9.2","85","DAT","10"));assertThat(r.doiChieu()).extracting(PhanLoaiEngine.DoiChieu::loai).containsExactly("A","B");assertThat(r.doiChieu().getFirst().dat()).isFalse();assertThat(r.doiChieu().getLast().dat()).isTrue();}
 @Test void nullOrFailedGatesNeverAcquireLevelOrMultiplier(){
  for(var gate:List.of(gate(null,null,"KHONG_XET","10"),gate("10","100","KHONG_DAT","10"))){var r=engine.danhGia(policy(),gate);assertThat(r.trangThai()).isEqualTo(gate.trangThai());assertThat(r.loai()).isNull();assertThat(r.heSo()).isNull();assertThat(r.doiChieu()).isEmpty();assertThat(r.lyDo()).isEqualTo(gate.lyDo());}
 }
 @Test void inheritedThresholdsAndFactorsAreUsedInsteadOf1414(){var p=policy().replace("9.00","9.50").replace("1.2000","1.1234");var r=engine.danhGia(p,gate("9.2","100","DAT","10"));assertThat(r.loai()).isEqualTo("B");assertThat(r.heSo()).isEqualByComparingTo("1.1234");}
 @Test void missingRequiredConductIsTechnicalFailure(){assertThatThrownBy(()->engine.danhGia(policy(),gate("8",null,"DAT","10"))).hasMessage("PREPARED_DATA_NOT_READY");}
 @Test void malformedOrInconsistentLevelsNeverDefaultTo1414(){for(String p:List.of("{}",policy().replace("9.00","6.00"),policy().replace("1.2000","0")))assertThatThrownBy(()->engine.danhGia(p,gate("8","90","DAT","10"))).hasMessage("ENGINE_VERSION_UNAVAILABLE");}
}
