package pbl6.ctsv.hocbong.kkht.xet;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import pbl6.ctsv.foundation.api.HocVuHocBongTheoKySource.*;
import pbl6.ctsv.foundation.api.HocVuHocBongSource;
import pbl6.ctsv.hocbong.kkht.xet.service.*;
import static org.assertj.core.api.Assertions.*;
class AcademicEvidenceTest {
 private final ObjectMapper json=new ObjectMapper();
 private DuLieu facts(String average,String conduct,Long programme,int count,boolean profile,boolean present){
  var academic=new ArrayList<HocVu>();for(int n=0;n<count;n++)academic.add(new HocVu(new HocVuHocBongSource.HocVu(10+n,1,programme,decimal(average),conduct,null,null),null));
  return new DuLieu(3,"revision",List.of(new ThanhVien(1,1,2,null)),profile?List.of(new SinhVien(1,"SYN1","Sinh viên",present,new HocVuHocBongSource.NguonBanGhi("sinh_vien",1,null,null,null,null,null,null,null,null))):List.of(),List.of(new HocVuHocBongSource.ChuongTrinh(2,null,"CN")),academic,List.of(new HocPhi(20,1,BigDecimal.TEN,null,BigDecimal.TEN)),List.of());
 }
 private static BigDecimal decimal(String v){return v==null||v.equals("NULL")?null:new BigDecimal(v);}
 private HocVuXet.ChuanBi check(DuLieu d,String issue){var prepared=new HocVuXet(d);prepared.kiemTra(true,true,"CN");var v=prepared.doc(1);var gate=HocVuXet.danhGia(json,"{\"conditions\":[]}",true,"CN",v.input(),v.evidence());assertThat(gate.trangThai()).isEqualTo("KHONG_XET");assertThat(gate.dieuKien()).isEmpty();assertThat(v.evidence().issues()).contains(issue);var classified=new PhanLoaiEngine(json).danhGia(PhanLoaiEngineTest.policy(),gate);assertThat(classified.loai()).isNull();assertThat(TienHocBong.tinh(classified).tuDong()).isNull();return v;}
 @ParameterizedTest @CsvSource({"NULL,90,MISSING_ACADEMIC_AVERAGE","9,NULL,MISSING_CONDUCT_SCORE","-1,90,INVALID_ACADEMIC_AVERAGE","11,90,INVALID_ACADEMIC_AVERAGE","9,-1,INVALID_CONDUCT_SCORE","9,101,INVALID_CONDUCT_SCORE","9,abc,INVALID_CONDUCT_SCORE"})
 void badPrimaryScoresAreNotAssessedInsteadOfFailingTheRun(String average,String conduct,String issue){check(facts(average,conduct.equals("NULL")?null:conduct,2L,1,true,true),issue);}
 @Test void missingAcademicKeepsStudentAndRealMissingReference(){var v=check(facts("9","90",2L,0,true,true),"MISSING_ACADEMIC");assertThat(v.academicId()).isNull();assertThat(v.input().diemTrungBinh()).isNull();assertThat(v.financial().included()).isFalse();assertThat(v.input().hocPhi()).isZero();assertThat(v.fee().hocPhiDaNop()).isEqualByComparingTo("10");}
 @Test void duplicateAcademicNeverChoosesAnArbitraryScore(){var v=check(facts("9","90",2L,2,true,true),"AMBIGUOUS_ACADEMIC");assertThat(v.evidence().academicRows()).hasSize(2);assertThat(v.input().diemTrungBinh()).isNull();assertThat(v.academicId()).isNull();}
 @Test void nullProgrammeDoesNotGetRepairedInAcademicEvidence(){var v=check(facts("9","90",null,1,true,true),"MISSING_PERIOD_PROGRAMME");assertThat(v.input().chuongTrinhId()).isEqualTo(2);assertThat(v.evidence().academicRows().getFirst().programmeId()).isNull();}
 @Test void wrongProgrammeRetainsRawProgramme(){var v=check(facts("9","90",99L,1,true,true),"MISMATCHED_PERIOD_PROGRAMME");assertThat(v.evidence().academicRows().getFirst().programmeId()).isEqualTo("99");}
 @Test void missingProfileIsNotAssessed(){check(facts("9","90",2L,1,false,true),"MISSING_STUDENT");}
 @Test void absentStudentIsNotAssessed(){check(facts("9","90",2L,1,true,false),"SOURCE_NOT_PRESENT");}
 @Test void lowValidScoresRemainFundContributors(){var v=new HocVuXet(facts("1","20",2L,1,true,true)).doc(1);assertThat(v.financial().included()).isTrue();assertThat(v.input().hocPhi()).isEqualByComparingTo("10");assertThat(HocVuXet.khongXet(v.evidence())).isFalse();}
 @Test void evidenceCannotInventMissingPrimaryScores(){var v=new HocVuXet(facts("NULL","90",2L,1,true,true)).doc(1);var bad=new HocVuXet.CanCu(v.evidence().version(),"PRESENT","2",v.evidence().academicRows(),List.of(),List.of());assertThatThrownBy(()->HocVuXet.kiemTraCanCu(v.input(),bad)).hasMessage("PREPARED_DATA_NOT_READY");}
 @ParameterizedTest @CsvSource({"10000000000","-10000000000","999999999999999999.9999999999"})
 void oversizedInvalidAverageStaysInEvidenceWithoutOverflowingResult(String value){var v=check(facts(value,"90",2L,1,true,true),"INVALID_ACADEMIC_AVERAGE");assertThat(v.input().diemTrungBinh()).isNull();assertThat(v.evidence().academicRows().getFirst().academicAverage()).isEqualTo(value);}
}
