package pbl6.ctsv.shcn.dotsinhhoat;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.shcn.dotsinhhoat.exception.DotFailure;
import pbl6.ctsv.shcn.dotsinhhoat.repository.DotRepository;
import pbl6.ctsv.shcn.dotsinhhoat.validation.DotRequests;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** SHCN-P2-01: repository protocol with JDBC mocked; SQL behavior lives in TablesIT. */
class DotPhase2RepositoryTest {
    final EntityManager em = mock(EntityManager.class);
    final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    final DotRepository repository = new DotRepository(em, jdbc, new ObjectMapper());

    @BeforeEach void transaction() { TransactionSynchronizationManager.setActualTransactionActive(true); }
    @AfterEach void cleanup() { TransactionSynchronizationManager.setActualTransactionActive(false); }

    @Test void pendingApprovalOccupiesTheSemesterUntilReturnedOrApproved() {
        when(jdbc.query(anyString(), any(RowMapper.class), eq("2610"))).thenAnswer(call ->
            call.getArgument(0, String.class).contains("'CHO_PHO_PHONG_DUYET_KY'") ? List.of(9L) : List.of());
        assertThatThrownBy(() -> repository.requireNoOpenRound("2610"))
            .isInstanceOfSatisfying(DotFailure.class, failure ->
                assertThat(failure.getMessage()).contains("SHCN_DOT_DANG_MO_DA_TON_TAI"));
    }

    @Test void deletesDraftNotificationBeforeDeletingTheRound() {
        when(jdbc.update(contains("DELETE FROM shcn.shcn_dot_sinh_hoat"), eq(7L), any(byte[].class))).thenReturn(1);
        repository.hardDeleteDraft(7, new byte[8]);
        var order = inOrder(jdbc);
        order.verify(jdbc).update("DELETE FROM shcn.shcn_thong_bao_dot WHERE ma_dot=? AND trang_thai='NHAP'", 7L);
        order.verify(jdbc).update(contains("DELETE FROM shcn.shcn_dot_sinh_hoat"), eq(7L), any(byte[].class));
    }

    @Test void nonDraftNotificationBlocksDeletionBeforeAnyMutation() {
        when(jdbc.queryForObject(contains("shcn.shcn_thong_bao_dot"), eq(Boolean.class), eq(7L))).thenReturn(true);
        assertThatThrownBy(() -> repository.hardDeleteDraft(7, new byte[8]))
            .isInstanceOfSatisfying(DotFailure.class, failure -> assertThat(failure.status()).isEqualTo(409));
        verify(jdbc, never()).update(anyString(), any(Object[].class));
    }

    @Test void cancellationIsNoLongerAValidRoundFilter() {
        assertThatThrownBy(() -> DotRequests.query(null, null, null, null, null, null, "DA_HUY"))
            .isInstanceOf(DotFailure.class);
    }
}
