package pbl6.ctsv.hocbong.kkht.cauhinh.nhomctdt;

import java.util.*;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.foundation.api.NhomCtdtDanhMucSource.*;
import pbl6.ctsv.hocbong.kkht.cauhinh.nhomctdt.validation.NhomCtdtValidator;
import static org.assertj.core.api.Assertions.*;

class NhomCtdtValidatorTest {
 DanhMuc data(){return new DanhMuc("A".repeat(43),List.of(new KhoaHoc(1,"K24","2024")),List.of(new Khoa(3,"K","Khoa")),List.of(new Nganh(2,"QG","Ngành",3L,"K","Khoa",true)),
  List.of(new ChuongTrinh(4,"CN","CN",2L,"2024","CN",5L,"2410",true,3L,"K","Khoa",true),new ChuongTrinh(6,"KS","KS",99L,"2024","KS",5L,"2410",true,3L,"K","Khoa",true),new ChuongTrinh(7,"OTHER","OTHER",2L,"2025","CN",8L,"2510",true,3L,"K","Khoa",true)));}
 @Test void subsetUsesDirectFacultyAndCohortYear(){assertThat(NhomCtdtValidator.chon(data(),1,3,List.of(4L))).extracting(ChuongTrinh::id).containsExactly(4L);}
 @Test void sourceStartIsAnIsoDateRatherThanOnlyAFourDigitYear(){
  var p=new ChuongTrinh(4,"P24","CTĐT ngày bắt đầu",null,"2024-08-21","CN",5L,"2410",true,3L,"K","Khoa",true);
  var d=new DanhMuc(data().revision(),data().cohorts(),data().faculties(),List.of(),List.of(p));
  assertThat(NhomCtdtValidator.chon(d,1,3,List.of(4L))).containsExactly(p);
 }
 @Test void invalidStartDatesAndConflictingSemesterYearsAreNotGuessed(){
  for(String raw:Arrays.asList(null,"","2024-02-30","2023-02-29","2024-13-01","2024-8-21","24","2024-08-21junk"))assertThat(NhomCtdtValidator.namBatDau(raw)).isNull();
  assertThat(NhomCtdtValidator.namBatDau("2024-02-29")).isEqualTo(2024);
  assertThat(NhomCtdtValidator.namBatDau("2024")).isEqualTo(2024);
  assertThat(NhomCtdtValidator.hopLe(new ChuongTrinh(4,"P24","Wrong semester",null,"2024-08-21","CN",5L,"2510",true),2024)).isFalse();
 }
 @Test void differentNationalMajorsInTheSameFacultyAreAcceptedInCanonicalOrder(){assertThat(NhomCtdtValidator.chon(data(),1,3,List.of(6L,4L))).extracting(ChuongTrinh::id).containsExactly(4L,6L);
  for(var ids:List.of(List.of(4L,4L),List.of(7L),List.of(99L),List.<Long>of()))assertThatThrownBy(()->NhomCtdtValidator.chon(data(),1,3,ids)).hasMessage("SCOPE_SOURCE_CHANGED");}
 @Test void wrongFacultyIsNotGuessedFromTheNationalMajor(){assertThatThrownBy(()->NhomCtdtValidator.chon(data(),1,99,List.of(4L))).hasMessage("SCOPE_SOURCE_CHANGED");}
 @Test void missingOrAbsentDirectFacultyCannotUseTheNationalMajorAsFallback(){
  for(var p:List.of(new ChuongTrinh(4,"CN","CN",2L,"2024","CN",5L,"2410",true),new ChuongTrinh(4,"CN","CN",2L,"2024","CN",5L,"2410",true,3L,"K","Khoa",false))){
   var source=new DanhMuc(data().revision(),data().cohorts(),data().faculties(),data().majors(),List.of(p));
   assertThatThrownBy(()->NhomCtdtValidator.chon(source,1,3,List.of(4L))).hasMessage("SCOPE_SOURCE_CHANGED");
  }
 }
 @Test void exactOpeningZeroNegativeAndFraction(){for(String value:List.of("0","-100.000000000001","12.123456789012"))assertThat(NhomCtdtValidator.tien(value)).isEqualByComparingTo(value);
  for(String value:List.of("","1e3","1,000","0.0000000000001","10000000000000000000000000"))assertThatThrownBy(()->NhomCtdtValidator.tien(value)).hasMessage("VALIDATION_ERROR");}
}
