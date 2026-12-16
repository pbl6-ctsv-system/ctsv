package pbl6.ctsv.hocbong.kkht.hocvu;

import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.foundation.api.HocVuHocBongSource;
import pbl6.ctsv.foundation.api.HocVuHocBongTheoKySource.*;
import pbl6.ctsv.hocbong.kkht.hocvu.validation.DuLieuTheoKyValidator;
import static org.assertj.core.api.Assertions.*;

class DuLieuTheoKyValidatorTest {
    final DuLieuTheoKyValidator validator=new DuLieuTheoKyValidator();
    DuLieu data(BigDecimal average,Boolean graduation,List<ThanhVien> roster,List<HocPhi> fees){
        return new DuLieu(21,"revision",roster,List.of(new SinhVien(7,"SYN-7","SYN",true,null)),
            List.of(new HocVuHocBongSource.ChuongTrinh(10,20L,"CN")),
            List.of(new HocVu(new HocVuHocBongSource.HocVu(30,7,10L,average,"80",null,null),graduation)),fees,List.of());
    }
    List<ThanhVien> roster(){return List.of(new ThanhVien(1,7,10,null));}
    List<HocPhi> fees(String value){return List.of(new HocPhi(1,7,new BigDecimal(value),null));}
    @Test void nullAverageSkipsOtherConditionsAndGraduationButRetainsTuition(){
        var result=validator.kiemTra(data(null,null,roster(),fees("12000000.1234567890")),true,true,"CN");
        assertThat(result.hopLe()).isTrue();assertThat(result.khongXet()).containsExactly(7L);
        assertThat(result.tongHocPhi()).isEqualByComparingTo("12000000.1234567890");
    }
    @Test void signedPaidIsAcceptedOnlyByTheNewValidationLane(){
        var d=data(null,null,roster(),fees("-12.125"));
        assertThat(validator.kiemTra(d,false,false,"CN").hopLe()).isFalse();
        var signed=validator.kiemTra(d,false,false,"CN",true);
        assertThat(signed.hopLe()).isTrue();
        assertThat(signed.tongHocPhi()).isEqualByComparingTo("-12.125");
    }
    @Test void graduationIsRequiredOnlyWhenEnabledAndAverageExists(){
        var data=data(BigDecimal.TEN,null,roster(),fees("0"));
        assertThat(validator.kiemTra(data,true,false,"KHONG_LOC").loi()).contains(new DuLieuTheoKyValidator.Loi(7L,"graduationEligible","MISSING_VALUE"));
        assertThat(validator.kiemTra(data,false,false,"KHONG_LOC").hopLe()).isTrue();
        assertThat(validator.kiemTra(data(BigDecimal.TEN,false,roster(),fees("0")),true,false,"CN").hopLe()).isTrue();
    }
    @Test void aUniqueAcademicRowDefinesMembershipWithoutIndependentProgress(){
        assertThat(validator.kiemTra(data(null,null,List.of(),fees("0")),false,false,"CN").hopLe()).isTrue();
    }
    @Test void legacyProgressSlotCannotAddMembersToAcademicScope(){
        var result=validator.kiemTra(data(null,null,List.of(new ThanhVien(99,999,10,null)),fees("12")),true,true,"CN");
        // Current source already fails closed on orphan references; keep the guard and correct this stale expectation.
        assertThat(result.hopLe()).isFalse();
        assertThat(result.loi()).containsExactly(new DuLieuTheoKyValidator.Loi(999L,"student","MISSING_STUDENT"));
        assertThat(result.khongXet()).containsExactly(7L);
        assertThat(result.tongHocPhi()).isEqualByComparingTo("12");
    }
    @Test void missingOrDuplicateMoneyDoesNotBecomeZeroOrSum(){
        assertThat(validator.kiemTra(data(null,null,roster(),List.of()),false,false,"CN").hopLe()).isFalse();
        var duplicate=List.of(new HocPhi(1,7,BigDecimal.ONE,null),new HocPhi(2,7,BigDecimal.TEN,null));
        var result=validator.kiemTra(data(null,null,roster(),duplicate),false,false,"CN");
        assertThat(result.loi()).contains(new DuLieuTheoKyValidator.Loi(7L,"tuition","AMBIGUOUS_TUITION"));
        assertThat(result.tongHocPhi()).isZero();
    }
    @Test void requiredCourseGradesRemainMandatoryForPeopleWithAnAverage(){
        assertThat(validator.kiemTra(data(BigDecimal.TEN,true,roster(),fees("1")),true,true,"CN").loi())
            .contains(new DuLieuTheoKyValidator.Loi(7L,"courses","MISSING_VALUE"));
    }
    @Test void completeFactsAreAcceptedWithoutAnExtraCoverageAttestation(){
        var result=validator.kiemTra(data(BigDecimal.TEN,false,roster(),fees("1")),true,false,"CN");
        assertThat(result.hopLe()).isTrue();
        assertThat(result.khongXet()).isEmpty();
        assertThat(result.tongHocPhi()).isEqualByComparingTo("1");
    }
}
