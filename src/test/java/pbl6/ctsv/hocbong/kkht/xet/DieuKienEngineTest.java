package pbl6.ctsv.hocbong.kkht.xet;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.util.*;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.hocbong.kkht.xet.service.DieuKienEngine;
import static org.assertj.core.api.Assertions.*;

class DieuKienEngineTest {
    final DieuKienEngine engine=new DieuKienEngine(new ObjectMapper());
    String rule(String grade){return """
        {"conditions":[{"type":"ACADEMIC_AVERAGE_MIN","minimum":"7"},
        {"type":"CONDUCT_SCORE_MIN","minimum":65},{"type":"COURSE_FINAL_GRADE_MIN","minimum":"%s"},
        {"type":"GRADUATION_ELIGIBLE"},{"type":"PROGRAM_TYPE"}]}
        """.formatted(grade);}
    DieuKienEngine.DauVao input(String avg,Boolean graduation,String type,String...grades){
        return new DieuKienEngine.DauVao(1,2,avg==null?null:new BigDecimal(avg),avg==null?null:new BigDecimal("65"),graduation,type,
            new BigDecimal("10000000.1234567890"),java.util.stream.IntStream.range(0,grades.length).mapToObj(i->new DieuKienEngine.HocPhan(i+1,new BigDecimal(grades[i]),i>0?"1":"0")).toList());
    }
    @Test void nullAveragePreservesTuitionAndReasonWithoutConditions(){
        var r=engine.danhGia(rule("5"),true,"CN",input(null,null,null));
        assertThat(r.trangThai()).isEqualTo("KHONG_XET");assertThat(r.lyDo()).isEqualTo("Không xét: chưa có điểm trung bình học bổng");
        assertThat(r.dauVao().diemTrungBinh()).isNull();assertThat(r.dieuKien()).isEmpty();assertThat(r.dauVao().hocPhi()).isEqualByComparingTo("10000000.1234567890");
    }
    @Test void sixChoicesRespectGraduationAndProgramFilter(){
        for(boolean on:List.of(false,true))for(String type:List.of("CN","KS","KHONG_LOC")){
            var r=engine.danhGia(rule("5"),on,type,input("7",false,"CN","5","8"));
            assertThat(r.trangThai()).isEqualTo(!on&&!type.equals("KS")?"DAT":"KHONG_DAT");
            assertThat(r.dieuKien()).hasSize(5);assertThat(r.dieuKien().get(3).ketQua()).isEqualTo(on?"KHONG_DAT":"KHONG_AP_DUNG");
        }
    }
    @Test void includesRetakesAndUsesActualPolicyThreshold(){
        assertThat(engine.danhGia(rule("5"),false,"KHONG_LOC",input("9",null,null,"8","4.99")).trangThai()).isEqualTo("KHONG_DAT");
        assertThat(engine.danhGia(rule("4"),false,"KHONG_LOC",input("9",null,null,"8","4.99")).trangThai()).isEqualTo("DAT");
        var r=engine.danhGia(rule("5"),false,"KHONG_LOC",input("7.0000000001",null,null,"5"));
        assertThat(r.trangThai()).isEqualTo("DAT");assertThat(r.dieuKien().get(2).thucTe()).isEqualTo("5");
    }
    @Test void missingRequiredInputIsTechnicalFailureRatherThanIneligible(){
        assertThatThrownBy(()->engine.danhGia(rule("5"),true,"CN",input("8",null,"CN","6"))).hasMessage("PREPARED_DATA_NOT_READY");
        assertThatThrownBy(()->engine.danhGia(rule("5"),false,"CN",input("8",null,"UNKNOWN","6"))).hasMessage("PREPARED_DATA_NOT_READY");
        assertThatThrownBy(()->engine.danhGia(rule("5"),false,"KHONG_LOC",input("8",null,null))).hasMessage("PREPARED_DATA_NOT_READY");
    }
    @Test void unknownOrDuplicatePolicyConditionNeverPassesSilently(){
        assertThatThrownBy(()->engine.danhGia("{\"conditions\":[{\"type\":\"SCRIPT\"}]}",false,"KHONG_LOC",input("8",null,null))).hasMessage("ENGINE_VERSION_UNAVAILABLE");
        assertThatThrownBy(()->engine.danhGia("{\"conditions\":[{\"type\":\"PROGRAM_TYPE\"},{\"type\":\"PROGRAM_TYPE\"}]}",false,"KHONG_LOC",input("8",null,null))).hasMessage("ENGINE_VERSION_UNAVAILABLE");
    }
    @Test void emptyInheritedGateSetIsValidAndStillRetainsNullException(){
        assertThat(engine.danhGia("{\"conditions\":[]}",false,"KHONG_LOC",input("8",null,null)).trangThai()).isEqualTo("DAT");
        assertThat(engine.danhGia("{\"conditions\":[]}",false,"KHONG_LOC",input(null,null,null)).trangThai()).isEqualTo("KHONG_XET");
    }
}
