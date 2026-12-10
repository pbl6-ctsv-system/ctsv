package pbl6.ctsv.shcn.dotsinhhoat;
import jakarta.persistence.EntityManager;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.*;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.shcn.lichhop.entity.LichHopLop;
import pbl6.ctsv.shcn.dotsinhhoat.repository.DotRepository;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Entity reconciliation and repository command ordering with mocked JDBC. NOT SQL/trigger proof. */
class Cv03PersistenceTest {
 final OffsetDateTime now=OffsetDateTime.parse("2026-12-09T00:00:00Z");
 LichHopLop booked(){var l=new LichHopLop(7,14,3,"L1","GV1","102","OFFLINE",now.minusDays(1));ReflectionTestUtils.setField(l,"ngayHop",LocalDate.of(2026,12,15));ReflectionTestUtils.setField(l,"tietDau",(short)11);ReflectionTestUtils.setField(l,"tietCuoi",(short)12);ReflectionTestUtils.setField(l,"maPhong","F101");ReflectionTestUtils.setField(l,"maDatPhong","LOCAL-SHCN-7");ReflectionTestUtils.setField(l,"trangThaiXepLich","DA_XEP_LICH");return l;}
 @Test void validBookingAndReservationSurviveInclusiveDateBoundary(){var l=booked();l.reconcile(4,"OFFLINE",LocalDate.of(2026,12,15),LocalDate.of(2026,12,15),now);assertThat(l.getNgayHop()).isEqualTo(LocalDate.of(2026,12,15));assertThat(l.getTrangThaiXepLich()).isEqualTo("DA_XEP_LICH");assertThat(l.getMaPhong()).isEqualTo("F101");assertThat(l.getMaDatPhong()).isEqualTo("LOCAL-SHCN-7");assertThat(l.getMaDoiTuongApDung()).isEqualTo(4);}
 @Test void modeChangeReleasesBookingAndClearsAllScheduleFields(){var l=booked();l.reconcile(3,"ONLINE",LocalDate.of(2026,12,10),LocalDate.of(2026,12,20),now);assertReset(l);assertThat(l.getHinhThuc()).isEqualTo("ONLINE");}
 @Test void shrinkingDateWindowResetsOnlyInvalidBooking(){var l=booked();l.reconcile(3,"OFFLINE",LocalDate.of(2026,12,16),LocalDate.of(2026,12,20),now);assertReset(l);}
 void assertReset(LichHopLop l){assertThat(l.getTrangThaiXepLich()).isEqualTo("CHUA_XEP_LICH");assertThat(l.getNgayHop()).isNull();assertThat(l.getTietDau()).isNull();assertThat(l.getTietCuoi()).isNull();assertThat(l.getMaPhong()).isNull();assertThat(l.getMaDatPhong()).isNull();assertThat(l.getLoiXepLich()).isNull();assertThat(l.getMaYeuCauXepLich()).isNull();}
 @Test void draftDeletionClearsContextOnChildFailure(){
  var em=mock(EntityManager.class);var jdbc=mock(JdbcTemplate.class);var repo=new DotRepository(em,jdbc,new ObjectMapper());
  doThrow(new IllegalStateException("synthetic child failure")).when(jdbc).update("DELETE FROM shcn.shcn_muc_bien_ban WHERE ma_mau IN(SELECT id FROM shcn.shcn_mau_bien_ban WHERE ma_dot=?)",7L);
  TransactionSynchronizationManager.setActualTransactionActive(true);
  try{assertThatThrownBy(()->repo.hardDeleteDraft(7,new byte[8])).isInstanceOf(IllegalStateException.class);var order=inOrder(jdbc);order.verify(jdbc).update("EXEC sys.sp_set_session_context @key=N'shcn_deleting_draft_round_id', @value=?, @read_only=0",7L);order.verify(jdbc).update("DELETE FROM shcn.shcn_lich_hop_lop WHERE ma_dot=?",7L);order.verify(jdbc).update("DELETE FROM shcn.shcn_muc_bien_ban WHERE ma_mau IN(SELECT id FROM shcn.shcn_mau_bien_ban WHERE ma_dot=?)",7L);order.verify(jdbc).update("EXEC sys.sp_set_session_context @key=N'shcn_deleting_draft_round_id', @value=NULL, @read_only=0");verify(em).clear();}
  finally{TransactionSynchronizationManager.setActualTransactionActive(false);}
 }
}
