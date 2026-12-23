package pbl6.ctsv.shcn.baocaokhoa;

import pbl6.ctsv.shcn.shared.access.ShcnRecommendationAccess;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.*;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.shcn.baocaokhoa.signing.*;
import pbl6.ctsv.shcn.baocaokhoa.signing.BaoCaoKhoaSigningRepository.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

/** SQL command shape/fencing only; engine locks, triggers and rollback require BCK02 HTTP IT. */
class BaoCaoKhoaSigningRepositoryTest {
    final ShcnRecommendationAccess recommendations=mock(ShcnRecommendationAccess.class);
    final JdbcTemplate jdbc=mock(JdbcTemplate.class);final BaoCaoKhoaSigningRepository repo=spy(new BaoCaoKhoaSigningRepository(jdbc,recommendations,mock(pbl6.ctsv.shcn.shared.access.ShcnFacultyAccess.class)));
    final TransactionTemplate tx=new TransactionTemplate(new BaoCaoKhoaServiceTest.Tx());
    WorkRow work(){return new WorkRow(50,30,40,UUID.randomUUID(),80,"a".repeat(64),"queued",false,null,null,null,null);}
    @BeforeEach void setup(){when(jdbc.update(anyString(),any(Object[].class))).thenReturn(1);doNothing().when(repo).owned(anyLong(),nullable(UUID.class),anyBoolean());doReturn(Optional.empty()).when(repo).findReceipt(anyLong());doReturn(Optional.of(new Link(90))).when(repo).linkByRequest(30);}
    void step(int order){doReturn(List.of(new StepRow(40,order,31L,null,"Synthetic","e@example.test",null,null,null,"queued"))).when(repo).steps(30);}
    List<String> sql(){var cap=ArgumentCaptor.forClass(String.class);verify(jdbc,atLeastOnce()).update(cap.capture(),any(Object[].class));return cap.getAllValues();}
    @Test void callerTransactionRequired(){assertThatThrownBy(()->new BaoCaoKhoaSigningRepository(jdbc,recommendations,mock(pbl6.ctsv.shcn.shared.access.ShcnFacultyAccess.class)).latestWork(30)).isInstanceOf(IllegalStateException.class);verifyNoInteractions(jdbc);}
    @Test void firstSafeFailureRestoresDraft(){step(1);tx.executeWithoutResult(s->repo.recordError(work(),null,"failed","CA_GEOMETRY_INVALID",false));assertThat(sql()).anyMatch(s->s.contains("trang_thai='DANG_SOAN'")&&s.contains("trang_thai='CHO_THU_KY_KHOA_KY'"));}
    @Test void secondSafeFailureNeverUnlocksContent(){step(2);tx.executeWithoutResult(s->repo.recordError(work(),null,"failed","CA_GEOMETRY_INVALID",false));assertThat(sql()).noneMatch(s->s.contains("SET trang_thai='DANG_SOAN'"));}
    @Test void unknownFirstDoesNotUnlockDraft(){step(1);tx.executeWithoutResult(s->repo.recordError(work(),null,"failed","CA_TIMEOUT",true));assertThat(sql()).noneMatch(s->s.contains("SET trang_thai='DANG_SOAN'"));verify(jdbc).update(contains("UPDATE dbo.yeu_cau_ky"),eq("unknown"),eq("CA_TIMEOUT"),eq(30L),eq(BaoCaoKhoaSigningRepository.ADAPTER));}
    @ParameterizedTest @ValueSource(strings={"download","storage"}) void postReceiptErrorsKeepRootLocked(String phase){step(1);tx.executeWithoutResult(s->repo.recordError(work(),null,phase,"FILE_NOT_READY",false));assertThat(sql()).noneMatch(s->s.contains("SET trang_thai='DANG_SOAN'"));}
    @Test void releaseRequiresReconciliationEligibility(){doReturn(false).when(repo).canReconcile(any());tx.executeWithoutResult(s->assertThatThrownBy(()->repo.resume(90,new byte[8],work())).hasMessage("RECONCILIATION_UNAVAILABLE"));verify(jdbc,never()).update(anyString(),any(Object[].class));}
    @Test void claimUsesLeaseTokenPhaseAndExpiryCas(){when(jdbc.update(anyString(),any(Object[].class))).thenReturn(0);Boolean claimed=tx.execute(s->repo.claim(work(),UUID.randomUUID()));assertThat(claimed).isFalse();assertThat(sql().getFirst()).contains("lease_den<=SYSDATETIMEOFFSET()","giai_doan_xu_ly=?","phien_ban_adapter=?");}
    @Test void BCK02_REPO_finalArtifactAndSubmissionFieldsAreWrittenTogether(){
        doReturn(new StepRow(40,2,41L,null,"Head","c@example.test",null,null,null,"signing")).when(repo).step(30,2);
        doReturn(Optional.of(81L)).when(repo).output(30,1);
        when(jdbc.queryForObject(contains("SELECT id FROM dbo.bien_nhan_ky"),eq(Long.class),any(Object[].class))).thenReturn(61L);
        when(jdbc.query(contains("SELECT TOP(1) c.id"),any(RowMapper.class),any(Object[].class))).thenReturn(List.of(7L));
        tx.executeWithoutResult(s->repo.completeSigning(work(),UUID.randomUUID(),90,2,82,"b".repeat(64),"CB41"));
        verify(jdbc).update(contains("SET trang_thai=?,ma_truong_khoa=CASE WHEN ?=2 THEN ? ELSE NULL END,ngay_gui_ctsv=CASE WHEN ?=2 THEN SYSDATETIMEOFFSET() ELSE NULL END"),eq("HOAN_TAT_DA_GUI_CTSV"),eq(2),eq("CB41"),eq(2),eq(90L),eq("CHO_TRUONG_KHOA_KY"));
        verify(jdbc).update(contains("INSERT dbo.tep_ket_qua_ky"),eq(30L),eq(61L),eq(82L),eq("final_signed_pdf"),eq(7L));
        assertThat(sql()).noneMatch(q->q.contains("UPDATE dbo.tep_ket_qua_ky")||q.contains("UPDATE shcn.shcn_kien_nghi"));
    }
    @Test void specialistNotificationsExcludeRevokedAndDeniedRecipients(){
        when(jdbc.queryForList(contains("p.la_grant_chuan=1"),eq(Long.class),eq("ctsv"))).thenReturn(List.of(31L,32L));
        when(recommendations.allowed(32L)).thenReturn(true);
        var recipients=tx.execute(s->repo.recipients(5,"CNTT",false,"ctsv"));
        assertThat(recipients).containsExactly(32L);
        verify(recommendations).allowed(31L);
    }
    @Test void BCK02_REPO_recipientsBindIssuerRoleCapabilityAndExactFaculty(){
        when(jdbc.query(anyString(),any(RowMapper.class),any(Object[].class))).thenReturn(List.of());
        tx.executeWithoutResult(s->repo.recipients(5,"CNTT",true,"ctsv"));
        var query=ArgumentCaptor.forClass(String.class);
        verify(jdbc).query(query.capture(),any(RowMapper.class),eq(5L),eq(5L),eq("ctsv"),eq("CNTT"));
        assertThat(query.getValue()).contains("a.TrangThai=1","cb.don_vi_nguon_id","cb.dang_hien_dien_nguon=1","f.ma=?");
    }
}
