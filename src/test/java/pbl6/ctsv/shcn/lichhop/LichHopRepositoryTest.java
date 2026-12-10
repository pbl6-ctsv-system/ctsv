package pbl6.ctsv.shcn.lichhop;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.shcn.lichhop.repository.LichHopRepository;
import pbl6.ctsv.shcn.lichhop.dto.LichHopDtos.Manual;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

/** Emitted SQL/CAS boundary only. Does not execute SQL Server statements or locks. */
class LichHopRepositoryTest {
    final EntityManager em=mock(EntityManager.class);final JdbcTemplate jdbc=mock(JdbcTemplate.class);
    final LichHopRepository repo=new LichHopRepository(em,jdbc,new ObjectMapper());
    @BeforeEach void tx(){TransactionSynchronizationManager.setActualTransactionActive(true);}
    @AfterEach void clear(){TransactionSynchronizationManager.clear();}
    @Test void negativeApplicationLockResultBlocksInsteadOfContinuing(){when(jdbc.queryForObject(anyString(),eq(Integer.class),eq(10000))).thenReturn(-1);assertThatThrownBy(()->repo.globalLock(10000)).hasMessage("SHCN_DANG_XEP_LICH");verify(em).flush();}
    @Test void zeroRowCasNeverReportsSuccessfulManualWrite(){var command=new Manual(new byte[8],LocalDate.of(2026,12,14),11,12,null);assertThatThrownBy(()->repo.manual(7,42,command,null,OffsetDateTime.now(ZoneOffset.UTC))).hasMessage("VERSION_CONFLICT");verify(em,never()).clear();}
    @Test void bulkStartUsesJsonInsteadOfPerClassParameters()throws Exception{
        when(jdbc.update(anyString(),any(Object[].class))).thenReturn(2500);
        var ids=java.util.stream.LongStream.rangeClosed(1,2500).boxed().toList();repo.begin(7,ids,"request",OffsetDateTime.now(ZoneOffset.UTC));
        var args=org.mockito.ArgumentCaptor.forClass(Object[].class);verify(jdbc).update(contains("OPENJSON(?)"),args.capture());
        assertThat(args.getValue()).hasSize(4);assertThat(new ObjectMapper().readTree((String)args.getValue()[3])).hasSize(2500);verify(em).clear();
    }
    @Test void repositoryFailsClosedOutsideTransaction(){TransactionSynchronizationManager.setActualTransactionActive(false);assertThatThrownBy(()->repo.globalLock(0)).isInstanceOf(IllegalStateException.class);verifyNoInteractions(jdbc,em);}
}
