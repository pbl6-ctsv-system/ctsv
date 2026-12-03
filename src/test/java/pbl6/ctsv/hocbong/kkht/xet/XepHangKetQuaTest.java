package pbl6.ctsv.hocbong.kkht.xet;
import java.math.BigDecimal;
import java.util.*;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.hocbong.kkht.xet.service.XepHangKetQua;
import static org.assertj.core.api.Assertions.*;
class XepHangKetQuaTest {
 final XepHangKetQua engine=XepHangKetQua.tao();
 XepHangKetQua.Dong row(long id,long student,String level,String average,String conduct){return new XepHangKetQua.Dong(id,student,1,2,"DAT",level,new BigDecimal(average),new BigDecimal(conduct),BigDecimal.TEN,new BigDecimal("100"));}
 XepHangKetQua.QuyDaDung fund(int count,String tuition,String budget){return new XepHangKetQua.QuyDaDung("1","1","1","2","tag",count,tuition,"0",budget,budget,null);}
 @Test void sameGroupOrdersLevelsThenExactPointsAndStableStudentIdWithoutCuttingToBudget(){
  var rows=List.of(row(1,10,"B","9.2","85"),row(2,20,"A","9","90"),row(3,30,"B","9.2","85"),row(4,40,"B","9.2","86"),row(5,50,"C","10","70"));
  var g=engine.lap(rows,List.of(fund(5,"50","-1")),"hash").groups().getFirst();
  assertThat(g.eligibleResultIds()).containsExactly(2L,4L,1L,3L,5L);assertThat(g.resultIds()).hasSize(5);
  assertThat(g.totalAmount()).isEqualTo("500");assertThat(g.remainingIfAllSelected()).isEqualTo("-501");
 }
 @Test void nullAndFailedRemainInFullHistoryAndTuitionWithoutEligibleMoney(){
  var rows=List.of(row(1,1,"A","9","90"),new XepHangKetQua.Dong(2,2,1,2,"KHONG_XET",null,null,null,new BigDecimal("20.123456789"),null),new XepHangKetQua.Dong(3,3,1,2,"KHONG_DAT",null,BigDecimal.TEN,BigDecimal.TEN,BigDecimal.TEN,null));
  var g=engine.lap(rows,List.of(fund(3,"40.123456789","1000")),"hash").groups().getFirst();
  assertThat(g.resultIds()).containsExactly(1L,2L,3L);assertThat(g.eligibleResultIds()).containsExactly(1L);assertThat(g.failedCount()).isEqualTo(1);assertThat(g.notAssessedCount()).isEqualTo(1);assertThat(g.totalAmount()).isEqualTo("100");
 }
 @Test void zeroStudentAndZeroEligibleAreValidAndZeroTuitionEligibleKeepsZeroAmount(){
  assertThat(engine.lap(List.of(),List.of(fund(0,"0","-1")),"hash").groups().getFirst().eligibleCount()).isZero();
  var z=new XepHangKetQua.Dong(1,1,1,2,"DAT","A",BigDecimal.TEN,new BigDecimal("100"),BigDecimal.ZERO,BigDecimal.ZERO);
  assertThat(engine.lap(List.of(z),List.of(fund(1,"0","0")),"hash").groups().getFirst().eligibleCount()).isEqualTo(1);
 }
 @Test void duplicateStudentForeignGroupAndWrongTuitionCannotProduceManifest(){
  var a=row(1,1,"A","9","90");
  for(var rows:List.of(List.of(a,a),List.of(new XepHangKetQua.Dong(2,2,9,9,"DAT","A",BigDecimal.TEN,BigDecimal.TEN,BigDecimal.TEN,BigDecimal.ONE)),List.of(a))){
   assertThatThrownBy(()->engine.lap(rows,List.of(fund(2,"20","0")),"hash")).hasMessage("RESULT_INTEGRITY_FAILED");
  }
 }
 @Test void twoGroupsNeverPoolBudgetsOrShareDisplayOrder(){
  var a=row(1,1,"A","9","90");var b=new XepHangKetQua.Dong(2,2,1,3,"DAT","A",new BigDecimal("9.9"),new BigDecimal("100"),BigDecimal.TEN,new BigDecimal("100"));
  var second=new XepHangKetQua.QuyDaDung("2","2","1","3","tag2",1,"10","0","5","5",null);
  var groups=engine.lap(List.of(b,a),List.of(second,fund(1,"10","100")),"hash").groups();
  assertThat(groups.getFirst().eligibleResultIds()).containsExactly(1L);assertThat(groups.getLast().eligibleResultIds()).containsExactly(2L);assertThat(groups.getFirst().remainingIfAllSelected()).isEqualTo("0");assertThat(groups.getLast().remainingIfAllSelected()).isEqualTo("-95");
 }
}
