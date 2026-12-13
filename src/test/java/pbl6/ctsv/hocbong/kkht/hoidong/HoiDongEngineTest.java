package pbl6.ctsv.hocbong.kkht.hoidong;
import java.math.BigDecimal;
import java.util.*;
import java.util.stream.*;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.hocbong.kkht.hoidong.service.HoiDongEngine;
import pbl6.ctsv.hocbong.kkht.hoidong.service.HoiDongEngine.*;
import pbl6.ctsv.hocbong.kkht.hoidong.dto.HoiDongDtos.ThayDoi;
import static org.assertj.core.api.Assertions.*;

class HoiDongEngineTest {
 List<Nguoi> people(int size){return LongStream.rangeClosed(1,size).mapToObj(i->new Nguoi(i,i+100,9,7,"A",new BigDecimal("100"))).toList();}
 Set<Long> ids(long first,long last){return LongStream.rangeClosed(first,last).boxed().collect(Collectors.toSet());}
 @Test void fullHundredExportTwentyThenPlusFiveMinusTwoKeepsAllHundred(){
  var c1=HoiDongEngine.lap(people(100),List.of(),ids(1,20),List.of());var selected=new HashSet<>(ids(1,25));selected.removeAll(Set.of(2L,3L));
  var c2=HoiDongEngine.lap(people(100),c1.rows(),selected,List.of());
  assertThat(c1.rows().stream().filter(r->r.decision().equals("CAP"))).hasSize(20);assertThat(c2.rows()).hasSize(100);assertThat(c2.rows().stream().filter(r->r.decision().equals("CAP"))).hasSize(23);assertThat(c2.rows().stream().filter(r->r.decision().equals("KHONG_CAP"))).hasSize(77);
  assertThat(c2.rows().stream().filter(r->r.decision().equals("CAP")).map(Dong::finalAmount).reduce(BigDecimal.ZERO,BigDecimal::add)).isEqualByComparingTo("2300");
 }
 @Test void quickSelectionKeepsManualMoneyAndReasonForPeopleStillGranted(){
  var c1=HoiDongEngine.lap(people(3),List.of(),ids(1,2),List.of(new ThayDoi(1L,new BigDecimal("123"),"Theo biên bản",true)));
  var c2=HoiDongEngine.lap(people(3),c1.rows(),ids(1,3),List.of());
  assertThat(c2.rows().getFirst().finalAmount()).isEqualByComparingTo("123");assertThat(c2.rows().getFirst().reason()).isEqualTo("Theo biên bản");assertThat(c2.rows().getFirst().autoAmount()).isEqualByComparingTo("100");assertThat(c2.rows().getFirst().autoLevel()).isEqualTo("A");
 }
 @Test void removingAnAdjustedGrantIsExplicitlyReportedButHistoryIsIntact(){
  var c1=HoiDongEngine.lap(people(2),List.of(),ids(1,2),List.of(new ThayDoi(1L,new BigDecimal("123"),"Biên bản",true)));
  var c2=HoiDongEngine.lap(people(2),c1.rows(),Set.of(2L),List.of());assertThat(c2.affectedAdjustmentResultIds()).containsExactly(1L);assertThat(c2.rows().getFirst().finalAmount()).isEqualByComparingTo("0");assertThat(c2.rows().getFirst().reason()).isNull();assertThat(c1.rows().getFirst().finalAmount()).isEqualByComparingTo("123");
 }
 @Test void differentFinalMoneyNeedsAReason(){assertThatThrownBy(()->HoiDongEngine.lap(people(1),List.of(),Set.of(1L),List.of(new ThayDoi(1L,new BigDecimal("99"),null,false)))).hasMessage("VALIDATION_ERROR");}
 @Test void grantingZeroAndNoGrantsAreValidDistinctDecisions(){
  var cap=HoiDongEngine.lap(people(1),List.of(),Set.of(1L),List.of(new ThayDoi(1L,BigDecimal.ZERO,"Không chi tiền theo biên bản",true)));assertThat(cap.rows().getFirst().decision()).isEqualTo("CAP");
  assertThat(HoiDongEngine.lap(people(1),List.of(),Set.of(),List.of()).rows().getFirst().decision()).isEqualTo("KHONG_CAP");
 }
 @Test void cannotGrantOrChangeAnyoneOutsideEligibleUniverse(){assertThatThrownBy(()->HoiDongEngine.lap(people(1),List.of(),Set.of(2L),List.of())).hasMessage("VALIDATION_ERROR");assertThatThrownBy(()->HoiDongEngine.lap(people(1),List.of(),Set.of(1L),List.of(new ThayDoi(2L,null,"X",true)))).hasMessage("VALIDATION_ERROR");}
 @Test void cannotSetMoneyOnNonGrantedRow(){assertThatThrownBy(()->HoiDongEngine.lap(people(1),List.of(),Set.of(),List.of(new ThayDoi(1L,new BigDecimal("1"),"X",true)))).hasMessage("VALIDATION_ERROR");}
 @Test void duplicateChangesAndInconsistentBaseAreRejected(){var change=new ThayDoi(1L,null,"X",true);assertThatThrownBy(()->HoiDongEngine.lap(people(1),List.of(),Set.of(1L),List.of(change,change))).hasMessage("VALIDATION_ERROR");var base=HoiDongEngine.lap(people(1),List.of(),Set.of(1L),List.of());assertThatThrownBy(()->HoiDongEngine.lap(people(2),base.rows(),ids(1,2),List.of())).hasMessage("RESULT_INTEGRITY_FAILED");}
 @Test void multipleRevisionsKeepPriorMoneyAndNeverRecalculateClassification(){var c1=HoiDongEngine.lap(people(1),List.of(),Set.of(1L),List.of());var c2=HoiDongEngine.lap(people(1),c1.rows(),Set.of(1L),List.of(new ThayDoi(1L,new BigDecimal("999"),"C2",true)));var c3=HoiDongEngine.lap(people(1),c2.rows(),Set.of(1L),List.of(new ThayDoi(1L,new BigDecimal("5"),"C3",true)));assertThat(c1.rows().getFirst().finalAmount()).isEqualByComparingTo("100");assertThat(c2.rows().getFirst().finalAmount()).isEqualByComparingTo("999");assertThat(c3.rows().getFirst().autoLevel()).isEqualTo("A");}
}
