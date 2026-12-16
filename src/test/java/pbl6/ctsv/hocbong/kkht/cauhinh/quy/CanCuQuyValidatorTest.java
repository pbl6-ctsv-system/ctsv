package pbl6.ctsv.hocbong.kkht.cauhinh.quy;

import java.math.BigDecimal;
import java.util.*;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.foundation.api.HocVuHocBongSource;
import pbl6.ctsv.foundation.api.HocVuHocBongTheoKySource.*;
import pbl6.ctsv.hocbong.kkht.cauhinh.quy.validation.CanCuQuyValidator;
import pbl6.ctsv.hocbong.kkht.cauhinh.quy.service.TinhTienQuy;
import static org.assertj.core.api.Assertions.*;

class CanCuQuyValidatorTest {
    final CanCuQuyValidator validator=new CanCuQuyValidator();
    DuLieu data(List<HocPhi> fees){return new DuLieu(21,"A".repeat(43),List.of(),List.of(new SinhVien(7,"SYN-A","A",true,null),new SinhVien(8,"SYN-B","B",true,null)),
        List.of(new HocVuHocBongSource.ChuongTrinh(10,20L,"CN"),new HocVuHocBongSource.ChuongTrinh(11,20L,"KS")),
        List.of(new HocVu(new HocVuHocBongSource.HocVu(30,7,10L,new BigDecimal("4.5"),null,null,null),null),new HocVu(new HocVuHocBongSource.HocVu(31,8,11L,null,null,null,null),null)),fees,List.of());}
    List<HocPhi> fees(){return List.of(new HocPhi(40,7,new BigDecimal("10000000.1234567890"),null),new HocPhi(41,8,new BigDecimal("20000000"),null));}
    @Test void fullGroupTuitionIncludesNullAverageAndBelowThresholdWithoutConductCoursesOrGraduation(){
        var result=validator.kiemTra(data(fees()),Set.of(10L,11L));assertThat(result.rows()).hasSize(2);assertThat(result.total()).isEqualByComparingTo("30000000.1234567890");
    }
    @Test void orphanMembershipProjectionCannotInventAStudentWithoutAcademicData(){
        var d=data(fees());
        var withProgress=new DuLieu(d.hocKyId(),d.phienDuLieu(),List.of(new ThanhVien(99,999,10,null)),d.sinhVien(),d.chuongTrinh(),d.hocVu(),d.hocPhi(),d.diemHocPhan());
        // Main's period-source contract now projects academic membership, not legacy progress rows.
        assertThatThrownBy(()->validator.kiemTra(withProgress,Set.of(10L,11L))).hasMessage("FUND_SOURCE_INVALID");
    }
    @Test void missingDuplicateOrNegativeTuitionIsNeverZeroSummedOrChosenLatest(){
        for(var f:List.of(List.of(fees().getFirst()),List.of(fees().getFirst(),fees().getFirst(),fees().getLast()),List.of(new HocPhi(40,7,new BigDecimal("-1"),null),fees().getLast())))
            assertThatThrownBy(()->validator.kiemTra(data(f),Set.of(10L,11L),false)).hasMessage("FUND_SOURCE_INVALID");
    }
    @Test void signedPaidContributesExactlyToTheNewFundWithoutFilteringStudents(){
        var checked=validator.kiemTra(data(List.of(new HocPhi(40,7,new BigDecimal("-100.125"),null),
                new HocPhi(41,8,new BigDecimal("50"),null))),Set.of(10L,11L));
        assertThat(checked.rows()).hasSize(2);
        assertThat(checked.total()).isEqualByComparingTo("-50.125");
        var fund=TinhTienQuy.tinh(checked.total(),BigDecimal.ZERO);
        assertThat(fund.generated()).isEqualByComparingTo("-4.010");
        assertThat(fund.budget()).isEqualByComparingTo("-4.010");
    }
    @Test void zeroTuitionIsRealData(){var result=validator.kiemTra(data(List.of(new HocPhi(40,7,BigDecimal.ZERO,null),fees().getLast())),Set.of(10L,11L));assertThat(result.total()).isEqualByComparingTo("20000000");}
    @Test void historicalProgrammeMustBelongToTheWholeSelectedGroup(){assertThatThrownBy(()->validator.kiemTra(data(fees()),Set.of(10L))).hasMessage("FUND_SOURCE_INVALID");}
    @Test void missingStudentOrAcademicIdentityBlocksTheFinancialBasis(){var d=data(fees());
        var missingAcademic=new DuLieu(21,d.phienDuLieu(),d.thanhVien(),d.sinhVien(),d.chuongTrinh(),List.of(d.hocVu().getFirst()),d.hocPhi(),List.of());
        assertThatThrownBy(()->validator.kiemTra(missingAcademic,Set.of(10L,11L))).hasMessage("FUND_SOURCE_INVALID");
        var missingStudent=new DuLieu(21,d.phienDuLieu(),d.thanhVien(),List.of(d.sinhVien().getFirst()),d.chuongTrinh(),d.hocVu(),d.hocPhi(),List.of());
        assertThatThrownBy(()->validator.kiemTra(missingStudent,Set.of(10L,11L))).hasMessage("FUND_SOURCE_INVALID");
    }
    @Test void emptyGroupFactsAreValidAndDoNotInventStudents(){var d=new DuLieu(21,"A".repeat(43),List.of(),List.of(),List.of(new HocVuHocBongSource.ChuongTrinh(10,20L,"CN")),List.of(),List.of(),List.of());assertThat(validator.kiemTra(d,Set.of(10L)).total()).isZero();}
    @Test void tuitionScaleBeyondSourceContractIsRejectedWithoutRounding(){assertThatThrownBy(()->validator.kiemTra(data(List.of(new HocPhi(40,7,new BigDecimal("1.00000000001"),null),fees().getLast())),Set.of(10L,11L))).hasMessage("FUND_SOURCE_INVALID");}
    @Test void progressDoesNotOverrideTheHistoricalProgrammeAlreadyEstablishedByAcademicData(){
        var d=data(fees());var withProgress=new DuLieu(21,d.phienDuLieu(),List.of(new ThanhVien(99,7,11L,null)),d.sinhVien(),d.chuongTrinh(),d.hocVu(),d.hocPhi(),d.diemHocPhan());
        assertThat(validator.kiemTra(withProgress,Set.of(10L,11L)).total()).isEqualByComparingTo("30000000.1234567890");
    }
    @Test void exactEightPercentKeepsTheTwelfthDecimalAndNegativeOpeningBalance(){
        var result=TinhTienQuy.tinh(new BigDecimal("30000000.1234567890"),new BigDecimal("-100000.000000000001"));
        assertThat(result.generated()).isEqualByComparingTo("2400000.009876543120");assertThat(result.budget()).isEqualByComparingTo("2300000.009876543119");
    }
    @Test void negativeBudgetDoesNotCreateABusinessBlock(){assertThat(TinhTienQuy.tinh(BigDecimal.ZERO,new BigDecimal("-100")).budget()).isEqualByComparingTo("-100");}
    @Test void missingOpeningBalanceIsNotDefaultedToZero(){assertThatThrownBy(()->TinhTienQuy.tinh(BigDecimal.TEN,null)).hasMessage("FUND_BALANCE_MISSING");}
    @Test void storageOverflowIsRejectedBeforePersistence(){assertThatThrownBy(()->TinhTienQuy.tinh(BigDecimal.TEN.pow(25),BigDecimal.ZERO)).hasMessage("FUND_AMOUNT_OUT_OF_RANGE");}
}
