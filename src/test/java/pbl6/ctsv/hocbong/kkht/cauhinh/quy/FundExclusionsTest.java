package pbl6.ctsv.hocbong.kkht.cauhinh.quy;

import java.math.BigDecimal;
import java.util.*;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.foundation.api.HocVuHocBongSource;
import pbl6.ctsv.foundation.api.HocVuHocBongTheoKySource.*;
import pbl6.ctsv.hocbong.kkht.cauhinh.quy.validation.CanCuQuyValidator;
import static org.assertj.core.api.Assertions.*;

class FundExclusionsTest {
 final CanCuQuyValidator validator=new CanCuQuyValidator();
 final Set<Long> programmes=Set.of(10L);
 HocVu academic(long id,long student,Long programme){return new HocVu(new HocVuHocBongSource.HocVu(id,student,programme,null,null,null,null),null);}
 DuLieu data(List<SinhVien> students,List<HocVu> academics,List<HocPhi> fees){return new DuLieu(21,"A".repeat(43),List.of(),students,List.of(new HocVuHocBongSource.ChuongTrinh(10,null,"CN")),academics,fees,List.of());}
 List<SinhVien> students(){return List.of(new SinhVien(7,"SYN7","A",true,null),new SinhVien(8,"SYN8","B",true,null));}
 @Test void missingOrNullPaidExcludesOnlyThatStudentAndKeepsSignedPaid(){
  for(var fees:List.of(List.of(new HocPhi(40,7,new BigDecimal("-100.125"),null)),List.of(new HocPhi(40,7,new BigDecimal("-100.125"),null),new HocPhi(41,8,null,null)))){
   var result=validator.kiemTraChoQuy(data(students(),List.of(academic(30,7,10L),academic(31,8,10L)),fees),programmes);
   assertThat(result.rows()).extracting(CanCuQuyValidator.Dong::studentId).containsExactly(7L);assertThat(result.total()).isEqualByComparingTo("-100.125");
   assertThat(result.excludedStudents()).singleElement().satisfies(s->{assertThat(s.studentId()).isEqualTo("8");assertThat(s.mssv()).isEqualTo("SYN8");assertThat(s.reasons()).contains(fees.size()==1?"MISSING_TUITION":"NULL_PAID_TUITION");});
  }
 }
 @Test void duplicateAcademicOrFeeDoesNotChooseLatestOrDoubleCount(){
  var fees=List.of(new HocPhi(40,7,BigDecimal.TEN,null),new HocPhi(41,8,new BigDecimal("100"),null),new HocPhi(42,8,new BigDecimal("999"),null));
  var result=validator.kiemTraChoQuy(data(students(),List.of(academic(30,7,10L),academic(31,8,10L),academic(32,8,99L)),fees),programmes);
  assertThat(result.total()).isEqualByComparingTo("10");assertThat(result.excludedStudents()).singleElement().satisfies(s->assertThat(s.reasons()).contains("AMBIGUOUS_ACADEMIC","AMBIGUOUS_TUITION"));
 }
 @Test void HPKX_missingOrNullPaidKeepsZeroContributionRowsAndExactFundDiagnostics(){
  for(var fees:List.of(List.of(new HocPhi(40,7,new BigDecimal("-100.125"),null)),List.of(new HocPhi(40,7,new BigDecimal("-100.125"),null),new HocPhi(41,8,null,null)))){
   var result=validator.kiemTraChoLanXet(data(students(),List.of(academic(30,7,10L),academic(31,8,10L)),fees),programmes);
   assertThat(result.rows()).extracting(CanCuQuyValidator.Dong::studentId).containsExactly(7L,8L);assertThat(result.rows().getLast().amount()).isZero();assertThat(result.total()).isEqualByComparingTo("-100.125");
   assertThat(result.rows().getLast().tuitionId()).isEqualTo(fees.size()==1?null:41L);assertThat(result.excludedStudents()).singleElement().satisfies(s->assertThat(s.reasons()).containsExactly(fees.size()==1?"MISSING_TUITION":"NULL_PAID_TUITION"));
  }
 }
 @Test void absentStudentAndInvalidPeriodProgrammeAreReportedOnce(){
  var result=validator.kiemTraChoQuy(data(List.of(new SinhVien(7,"SYN7","A",false,null)),List.of(academic(30,7,99L)),List.of(new HocPhi(40,7,BigDecimal.TEN,null))),programmes);
  assertThat(result.rows()).isEmpty();assertThat(result.total()).isZero();assertThat(result.excludedStudents()).singleElement().satisfies(s->assertThat(s.reasons()).contains("SOURCE_NOT_PRESENT","INVALID_PERIOD_PROGRAMME"));
 }
 @Test void missingProfileAndMissingAcademicRemainVisibleInExclusions(){
  var result=validator.kiemTraChoQuy(data(List.of(),List.of(academic(30,7,10L)),List.of(new HocPhi(41,8,BigDecimal.TEN,null))),programmes);
  assertThat(result.excludedStudents()).extracting(CanCuQuyValidator.BoQua::studentId).containsExactly("7","8");
  assertThat(result.excludedStudents().get(0).reasons()).contains("MISSING_STUDENT");assertThat(result.excludedStudents().get(1).reasons()).contains("MISSING_ACADEMIC");
 }
 @Test void legacyValidationStillBlocksIncompleteInput(){assertThatThrownBy(()->validator.kiemTra(data(students(),List.of(academic(30,7,10L),academic(31,8,10L)),List.of()),programmes)).hasMessage("FUND_SOURCE_INVALID");}
 @Test void corruptMoneyRemainsAHardErrorEvenOnAnExcludedStudent(){
  for(String amount:List.of("1.00000000001","100000000000000000000000000")){
   var d=data(List.of(new SinhVien(7,"SYN7","A",false,null)),List.of(academic(30,7,10L)),List.of(new HocPhi(40,7,new BigDecimal(amount),null)));
   assertThatThrownBy(()->validator.kiemTraChoQuy(d,programmes)).hasMessage("FUND_SOURCE_INVALID");
  }
 }
 @Test void duplicateProfilesNeverChooseAMssvAndZeroIsStillAContribution(){
  var result=validator.kiemTraChoQuy(data(List.of(students().get(0),new SinhVien(7,"CONFLICT","A",true,null),students().get(1)),List.of(academic(30,7,10L),academic(31,8,10L)),List.of(new HocPhi(40,7,BigDecimal.TEN,null),new HocPhi(41,8,BigDecimal.ZERO,null))),programmes);
  assertThat(result.rows()).extracting(CanCuQuyValidator.Dong::studentId).containsExactly(8L);assertThat(result.total()).isZero();
  assertThat(result.excludedStudents()).singleElement().satisfies(s->{assertThat(s.mssv()).isNull();assertThat(s.reasons()).containsExactly("AMBIGUOUS_STUDENT");});
 }
 @Test void missingGlobalProgrammeMetadataRemainsABlockingError(){
  var d=data(students(),List.of(),List.of());var broken=new DuLieu(d.hocKyId(),d.phienDuLieu(),d.thanhVien(),d.sinhVien(),List.of(),d.hocVu(),d.hocPhi(),d.diemHocPhan());
  assertThatThrownBy(()->validator.kiemTraChoQuy(broken,programmes)).hasMessage("FUND_SOURCE_INVALID");
 }
}
