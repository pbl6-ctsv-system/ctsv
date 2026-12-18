package pbl6.ctsv.hocbong.kkht.xet;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import pbl6.ctsv.hocbong.kkht.xet.service.*;
import pbl6.ctsv.hocbong.kkht.hoidong.service.HoiDongEngine;
import pbl6.ctsv.hocbong.kkht.hoidong.dto.HoiDongDtos.ThayDoi;
import static org.assertj.core.api.Assertions.*;
class HpkxMoneyTest {
 @ParameterizedTest @CsvSource({"NULL,NULL","NULL,-1","NULL,0","NULL,10","-2,NULL","-2,-1","-2,0","-2,10","0,NULL","0,-1","0,0","0,10","20,NULL","20,-1","20,0","20,10"})
 void paidNeverChangesClassificationAndOnlyPositiveDueMakesMoney(String paid,String due){
  var input=new DieuKienEngine.DauVao(1,2,new BigDecimal("9"),new BigDecimal("90"),true,"CN",paid.equals("NULL")?BigDecimal.ZERO:new BigDecimal(paid),List.of(),decimal(due),true,true,true);
  var gate=new DieuKienEngine(new ObjectMapper()).danhGia("{\"conditions\":[]}",false,"KHONG_LOC",input);
  var level=new PhanLoaiEngine(new ObjectMapper()).danhGia(PhanLoaiEngineTest.policy(),gate);var amount=TienHocBong.tinh(level);
  assertThat(level.trangThai()).isEqualTo("DAT");assertThat(level.loai()).isEqualTo("A");
  if(due.equals("10")){assertThat(amount.tuDong()).isEqualByComparingTo("15");assertThat(amount.canCu().stage()).isEqualTo("FINAL_AMOUNT");}
  else{assertThat(amount.tuDong()).isNull();assertThat(amount.chuaLamTron()).isNull();assertThat(amount.canCu().stage()).isEqualTo("AMOUNT_UNAVAILABLE");}
 }
 @Test void unknownSumsDoNotBecomeZeroButEmptySelectionDoes(){assertThat(TongTienHocBong.cong(Arrays.asList(BigDecimal.TEN,null))).isNull();assertThat(TongTienHocBong.cong(List.of())).isEqualByComparingTo("0");}
 @Test void missingTuitionKeepsRealMissingReference(){var basis=HocPhiXet.canCu(null);assertThat(basis.rowId()).isNull();assertThat(basis.actualPaid()).isNull();assertThat(basis.issues()).containsExactly("MISSING_TUITION");assertThat(HocPhiXet.thucNop(null)).isZero();}
 @Test void defensiveNullPaidFromPublicPortIsZeroContributionWithRawEvidence(){
  var fee=new pbl6.ctsv.foundation.api.HocVuHocBongTheoKySource.HocPhi(1,2,null,null,BigDecimal.TEN);
  assertThat(HocPhiXet.thucNop(fee)).isZero();assertThat(HocPhiXet.canCu(fee).actualPaid()).isNull();assertThat(HocPhiXet.canCu(fee).tuitionDue()).isEqualTo("10");assertThat(HocPhiXet.canCu(fee).issues()).containsExactly("NULL_PAID_TUITION");
 }
 @Test void missingMoneyKeepsRankAndDecouplesContributorsFromResultCount(){
  var unknown=new XepHangKetQua.Dong(1,1,1,2,"DAT","A",new BigDecimal("9"),new BigDecimal("90"),BigDecimal.ZERO,null);
  var known=new XepHangKetQua.Dong(2,2,1,2,"DAT","B",new BigDecimal("8"),new BigDecimal("80"),new BigDecimal("-2"),BigDecimal.TEN);
  var fund=new XepHangKetQua.QuyDaDung("1","2","1","2","tag",1,"-2","0","-0.16","-0.16",null);
  var manifest=XepHangKetQua.tao(true,true).lap(List.of(known,unknown),List.of(fund),"hash");
  assertThat(manifest.formatVersion()).isEqualTo(2);var group=manifest.groups().getFirst();
  assertThat(group.studentCount()).isEqualTo(2);assertThat(group.eligibleResultIds()).containsExactly(1L,2L);assertThat(group.totalAmount()).isNull();assertThat(group.remainingIfAllSelected()).isNull();
 }
 @Test void nullAutoCouncilNeedsExplicitFinalMoneyAndReason(){
  var people=List.of(new HoiDongEngine.Nguoi(1,2,3,4,"A",null));
  assertThat(HoiDongEngine.lap(people,List.of(),Set.of(),List.of()).rows().getFirst().finalAmount()).isZero();
  assertThatThrownBy(()->HoiDongEngine.lap(people,List.of(),Set.of(1L),List.of())).hasMessage("COUNCIL_AMOUNT_REQUIRED");
  assertThatThrownBy(()->HoiDongEngine.lap(people,List.of(),Set.of(1L),List.of(new ThayDoi(1,BigDecimal.TEN,null,false)))).isInstanceOf(RuntimeException.class);
  var result=HoiDongEngine.lap(people,List.of(),Set.of(1L),List.of(new ThayDoi(1,BigDecimal.TEN,"Theo biên bản",true)));
  assertThat(result.rows().getFirst().autoAmount()).isNull();assertThat(result.rows().getFirst().finalAmount()).isEqualByComparingTo("10");
 }
 private static BigDecimal decimal(String n){return n.equals("NULL")?null:new BigDecimal(n);}
}
