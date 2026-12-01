package pbl6.ctsv.hocbong.kkht.snapshot;

import java.math.BigDecimal;
import java.util.*;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.foundation.api.HocVuHocBongSource.*;
import pbl6.ctsv.hocbong.api.QuyTacApDungAccess.BanChup;
import pbl6.ctsv.hocbong.kkht.snapshot.validation.HocVuSnapshotValidator;
import static org.assertj.core.api.Assertions.*;

class HocVuSnapshotValidatorTest {
    final HocVuSnapshotValidator validator=new HocVuSnapshotValidator();
    final BanChup rule=new BanChup("{}",Set.of("COURSE_FINAL_GRADE_MIN","GRADUATION_ELIGIBLE","PROGRAM_TYPE"));
    HocVu row(BigDecimal avg,String drl){return new HocVu(10,1,30L,avg,drl,null,null);}
    DiemHocPhan grade(BigDecimal value){return new DiemHocPhan(20,1,40,null,"SYN","SYN",value,"1",null);}
    DuLieu data(List<HocVu> academic,List<DiemHocPhan> grades){return new DuLieu(7,"A".repeat(43),"B".repeat(43),List.of(new ChuongTrinh(30,3L,"CN")),List.of(new SinhVien(1,"SYN","SYN",30,3L,"CN",null)),academic,grades);}
    @Test void nullAverageKeepsPersonAndBypassesRemainingRequirements(){
        var result=validator.kiemTra(data(List.of(row(null,"invalid")),List.of()),rule,true,"CN",Map.of());
        assertThat(result.loi()).isEmpty();assertThat(result.sinhVien()).hasSize(1);
        assertThat(result.sinhVien().getFirst().hocVu().diemTrungBinhHocBong()).isNull();
        assertThat(result.sinhVien().getFirst().lyDo()).isEqualTo(HocVuSnapshotValidator.KHONG_XET);
    }
    @Test void validInputsKeepRetakeAndLowGradeWithoutAssessingEligibility(){
        var result=validator.kiemTra(data(List.of(row(new BigDecimal("9.1234567890"),"90")),List.of(grade(new BigDecimal("4.5")))),rule,true,"KHONG_LOC",Map.of(1L,new HocVuSnapshotValidator.BoSung(false,"SYN",null)));
        assertThat(result.loi()).isEmpty();assertThat(result.sinhVien().getFirst().hocPhan().getFirst().diemNguon()).isEqualByComparingTo("4.5");
        assertThat(result.sinhVien().getFirst().boSung().totNghiep()).isFalse();assertThat(result.sinhVien().getFirst().lyDo()).isNull();
    }
    @Test void missingAndMultipleAcademicRowsAreNotNullAverage(){
        for(var rows:List.of(List.<HocVu>of(),List.of(row(null,null),row(BigDecimal.TEN,"100")))){
            assertThat(validator.kiemTra(data(rows,List.of()),rule,false,"KHONG_LOC",Map.of()).loi()).isNotEmpty();
        }
    }
    @Test void onRequiresGraduationButOffAndRemovedCourseRuleDoNotRequireThoseInputs(){
        var data=data(List.of(row(BigDecimal.TEN,"100")),List.of(grade(BigDecimal.TEN)));
        assertThat(validator.kiemTra(data,rule,true,"KHONG_LOC",Map.of()).loi()).extracting(HocVuSnapshotValidator.Loi::field).contains("graduationEligible");
        assertThat(validator.kiemTra(data,rule,false,"KHONG_LOC",Map.of()).loi()).isEmpty();
        assertThat(validator.kiemTra(data(List.of(row(BigDecimal.TEN,"100")),List.of()),new BanChup("{}",Set.of()),false,"KHONG_LOC",Map.of()).loi()).isEmpty();
    }
    @Test void rejectsRequiredMissingGradesInvalidScoresAndProgrammeMismatch(){
        for(var data:List.of(data(List.of(row(new BigDecimal("10.1"),"100")),List.of()),data(List.of(row(BigDecimal.TEN,"101")),List.of()),
            data(List.of(row(BigDecimal.TEN,"abc")),List.of(grade(BigDecimal.TEN))),data(List.of(row(BigDecimal.TEN,"100")),List.of(grade(null))),
            data(List.of(new HocVu(10,1,31L,BigDecimal.TEN,"100",null,null)),List.of(grade(BigDecimal.TEN))))){
            assertThat(validator.kiemTra(data,rule,false,"KHONG_LOC",Map.of()).loi()).isNotEmpty();
        }
    }
}
