package pbl6.ctsv.shcn.bienbanlop;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.*;
import java.time.OffsetDateTime;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.shcn.bienbanlop.dto.BienBanLopDtos.*;
import pbl6.ctsv.shcn.bienbanlop.exception.BienBanLopFailure;
import pbl6.ctsv.shcn.bienbanlop.repository.BienBanLopRepository;
import pbl6.ctsv.shcn.kiennghi.entity.KienNghi;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** JPA/JDBC mocks: original identity/proposer isolation and CAS semantics, no SQL engine claims. */
class BienBanLopRepositoryTest {
    final ObjectMapper json=new ObjectMapper();final EntityManager em=mock(EntityManager.class);final JdbcTemplate jdbc=mock(JdbcTemplate.class);
    final BienBanLopRepository repo=new BienBanLopRepository(em,jdbc,json);final OffsetDateTime now=OffsetDateTime.parse("2026-12-14T00:00:00Z");
    final Context c=new Context(1,7,"DA_PHAT_HANH","2610","L1","CNTT","A",json.createObjectNode());
    @BeforeEach void begin() { TransactionSynchronizationManager.setActualTransactionActive(true); }
    @AfterEach void end() { TransactionSynchronizationManager.clear(); }
    Input command(List<KienNghiInput> sv,List<KienNghiInput> gv) { return new Input(new byte[8],null,null,null,json.createObjectNode(),sv,gv); }
    KienNghi original(long id,String type,String text) { var k=KienNghi.original(7,90,"CNTT",type,text,"31",now);ReflectionTestUtils.setField(k,"id",id);return k; }
    @SuppressWarnings("unchecked") void rows(KienNghi... rows) { TypedQuery<KienNghi> q=mock(TypedQuery.class);when(em.createQuery(anyString(),eq(KienNghi.class))).thenReturn(q);when(q.setParameter("id",90L)).thenReturn(q);when(q.getResultList()).thenReturn(List.of(rows)); }
    @Test void BB01_REPO_01_syncKeepsIdentityEditsAndDeletesRemovedRows() { var sv=original(1,"SINH_VIEN","old");var gv=original(2,"GVCN","remove");rows(sv,gv);repo.syncOriginals(c,90,command(List.of(new KienNghiInput(1L,"edited")),List.of()),"31",now.plusHours(1));assertThat(sv.getNoiDung()).isEqualTo("edited");assertThat(sv.getId()).isEqualTo(1);verify(em).remove(gv);verify(em,never()).remove(sv); }
    @Test void BB01_REPO_02_newOriginalsHaveServerOwnedClassification() { rows();repo.syncOriginals(c,90,command(List.of(new KienNghiInput(null,"sv")),List.of(new KienNghiInput(null,"gv"))),"31",now);var capture=org.mockito.ArgumentCaptor.forClass(KienNghi.class);verify(em,times(2)).persist(capture.capture());assertThat(capture.getAllValues()).extracting(KienNghi::getLoaiNguoiDeXuat).containsExactly("SINH_VIEN","GVCN");for(var k:capture.getAllValues()){assertThat(k.getMaBienBan()).isEqualTo(90);assertThat(k.getLoaiBanGhi()).isEqualTo("GOC");assertThat(k.getDuocChonGuiCtsv()).isFalse();assertThat(k.getTrangThaiPhanLoai()).isEqualTo("CHUA_PHAN_LOAI");assertThat(k.getMaKienNghiTongHop()).isNull();} }
    @Test void BB01_REPO_03_cannotUseAnotherMinutesOrProposerId() { rows(original(1,"SINH_VIEN","old"));for(var cmd:List.of(command(List.of(new KienNghiInput(999L,"foreign")),List.of()),command(List.of(),List.of(new KienNghiInput(1L,"moved")))))assertThatThrownBy(()->repo.syncOriginals(c,90,cmd,"31",now)).isInstanceOf(BienBanLopFailure.class);verify(em,never()).remove(any()); }
    @Test void BB01_REPO_04_duplicateOriginalIdRejected() { rows(original(1,"SINH_VIEN","x"));assertThatThrownBy(()->repo.syncOriginals(c,90,command(List.of(new KienNghiInput(1L,"a"),new KienNghiInput(1L,"b")),List.of()),"31",now)).isInstanceOf(BienBanLopFailure.class); }
    @Test void BB01_REPO_05_casZeroRowsIsVersionConflict() { assertThatThrownBy(()->repo.update(90,command(List.of(),List.of()),json.createObjectNode(),now)).isInstanceOfSatisfying(BienBanLopFailure.class,e->assertThat(e.code()).isEqualTo("VERSION_CONFLICT")); }
    @Test void BB01_REPO_06_requiresLocalTransaction() { TransactionSynchronizationManager.setActualTransactionActive(false);assertThatThrownBy(()->repo.audit(31,90)).isInstanceOf(IllegalStateException.class);verifyNoInteractions(jdbc); }
}
