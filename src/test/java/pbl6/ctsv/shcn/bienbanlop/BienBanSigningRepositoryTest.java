package pbl6.ctsv.shcn.bienbanlop;

import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.*;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.shcn.bienbanlop.signing.*;
import pbl6.ctsv.shcn.bienbanlop.signing.BienBanSigningRepository.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

/** SQL command shape/fencing only; engine locks, triggers and rollback require BB02 HTTP IT. */
class BienBanSigningRepositoryTest {
    final JdbcTemplate jdbc=mock(JdbcTemplate.class);final BienBanSigningRepository repo=spy(new BienBanSigningRepository(jdbc));
    final TransactionTemplate tx=new TransactionTemplate(new BienBanLopServiceTest.Tx());
    WorkRow work(){return new WorkRow(50,30,40,UUID.randomUUID(),80,"a".repeat(64),"queued",false,null,null,null,null);}
    @BeforeEach void setup(){when(jdbc.update(anyString(),any(Object[].class))).thenReturn(1);doNothing().when(repo).owned(anyLong(),nullable(UUID.class),anyBoolean());doReturn(Optional.empty()).when(repo).findReceipt(anyLong());doReturn(Optional.of(new Link(90,1))).when(repo).linkByRequest(30);}
    void step(int order){doReturn(List.of(new StepRow(40,order,31L,null,"Synthetic","e@example.test",null,null,null,"queued"))).when(repo).steps(30);}
    List<String> sql(){var cap=ArgumentCaptor.forClass(String.class);verify(jdbc,atLeastOnce()).update(cap.capture(),any(Object[].class));return cap.getAllValues();}
    @Test void callerTransactionRequired(){assertThatThrownBy(()->new BienBanSigningRepository(jdbc).latestWork(30)).isInstanceOf(IllegalStateException.class);verifyNoInteractions(jdbc);}
    @Test void firstSafeFailureRestoresDraft(){step(1);tx.executeWithoutResult(s->repo.recordError(work(),null,"failed","CA_GEOMETRY_INVALID",false));assertThat(sql()).anyMatch(s->s.contains("trang_thai='DANG_SOAN'")&&s.contains("trang_thai='CHO_LOP_TRUONG_KY'"));}
    @Test void secondSafeFailureNeverUnlocksContent(){step(2);tx.executeWithoutResult(s->repo.recordError(work(),null,"failed","CA_GEOMETRY_INVALID",false));assertThat(sql()).noneMatch(s->s.contains("SET trang_thai='DANG_SOAN'"));}
    @Test void unknownFirstDoesNotUnlockDraft(){step(1);tx.executeWithoutResult(s->repo.recordError(work(),null,"failed","CA_TIMEOUT",true));assertThat(sql()).noneMatch(s->s.contains("SET trang_thai='DANG_SOAN'"));verify(jdbc).update(contains("UPDATE dbo.yeu_cau_ky"),eq("unknown"),eq("CA_TIMEOUT"),eq(30L),eq(BienBanSigningRepository.ADAPTER));}
    @ParameterizedTest @ValueSource(strings={"download","storage"}) void postReceiptErrorsKeepRootLocked(String phase){step(1);tx.executeWithoutResult(s->repo.recordError(work(),null,phase,"FILE_NOT_READY",false));assertThat(sql()).noneMatch(s->s.contains("SET trang_thai='DANG_SOAN'"));}
    @Test void releaseRequiresReconciliationEligibility(){doReturn(false).when(repo).canReconcile(any());tx.executeWithoutResult(s->assertThatThrownBy(()->repo.resume(90,new byte[8],work())).hasMessage("RECONCILIATION_UNAVAILABLE"));verify(jdbc,never()).update(anyString(),any(Object[].class));}
    @Test void claimUsesLeaseTokenPhaseAndExpiryCas(){when(jdbc.update(anyString(),any(Object[].class))).thenReturn(0);Boolean claimed=tx.execute(s->repo.claim(work(),UUID.randomUUID()));assertThat(claimed).isFalse();assertThat(sql().getFirst()).contains("lease_den<=SYSDATETIMEOFFSET()","giai_doan_xu_ly=?","phien_ban_adapter=?");}
}
