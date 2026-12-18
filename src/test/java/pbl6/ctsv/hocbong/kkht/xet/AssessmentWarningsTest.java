package pbl6.ctsv.hocbong.kkht.xet;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.util.*;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.hocbong.kkht.xet.service.*;
import static org.assertj.core.api.Assertions.*;
class AssessmentWarningsTest {
 private final DieuKienEngine engine=new DieuKienEngine(new ObjectMapper());
 private static final String POLICY="{\"conditions\":[{\"type\":\"ACADEMIC_AVERAGE_MIN\",\"minimum\":\"7\"},{\"type\":\"CONDUCT_SCORE_MIN\",\"minimum\":\"65\"},{\"type\":\"COURSE_FINAL_GRADE_MIN\",\"minimum\":\"5\"}]}";
 private DieuKienEngine.DauVao input(String average,List<DieuKienEngine.HocPhan> courses){return new DieuKienEngine.DauVao(1,2,new BigDecimal(average),new BigDecimal("90"),null,"CN",BigDecimal.TEN,courses,BigDecimal.TEN,true,true,true);}
 @Test void missingCoursesStillAssessesKnownConditions(){var r=engine.danhGiaCoCanhBao(POLICY,false,"KHONG_LOC",input("9",List.of()));assertThat(r.trangThai()).isEqualTo("DAT");assertThat(r.dieuKien().getLast().ketQua()).isEqualTo("CANH_BAO");assertThat(r.dieuKien().getLast().thucTe()).isNull();}
 @Test void nullCourseDoesNotBecomeZeroOrHideKnownFailure(){var courses=Arrays.asList(new DieuKienEngine.HocPhan(1,null,"0"),new DieuKienEngine.HocPhan(2,new BigDecimal("4"),"0"));var r=engine.danhGiaCoCanhBao(POLICY,false,"KHONG_LOC",input("9",courses));assertThat(r.trangThai()).isEqualTo("KHONG_DAT");assertThat(r.dieuKien().getLast().thucTe()).isEqualTo("4");}
 @Test void incompletePassingCoursesKeepExplicitWarning(){var courses=Arrays.asList(new DieuKienEngine.HocPhan(1,null,"0"),new DieuKienEngine.HocPhan(2,new BigDecimal("8"),"0"));var r=engine.danhGiaCoCanhBao(POLICY,false,"KHONG_LOC",input("9",courses));assertThat(r.trangThai()).isEqualTo("DAT");assertThat(r.dieuKien().getLast().ketQua()).isEqualTo("CANH_BAO");}
 @Test void knownLowAverageStillFailsWithMissingCourses(){assertThat(engine.danhGiaCoCanhBao(POLICY,false,"KHONG_LOC",input("6",List.of())).trangThai()).isEqualTo("KHONG_DAT");}
 @Test void historicalLaneStillRequiresCourses(){assertThatThrownBy(()->engine.danhGia(POLICY,false,"KHONG_LOC",input("9",List.of()))).hasMessage("PREPARED_DATA_NOT_READY");}
}
