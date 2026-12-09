package pbl6.ctsv.shcn.phancongtonghop;

import jakarta.persistence.EntityManager;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.shcn.phancongtonghop.dto.PhanCongTongHopDtos.BanDangXuLyDTO;
import pbl6.ctsv.shcn.phancongtonghop.repository.PhanCongTongHopRepository;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

/** Executes production repository guards with JDBC/JPA test doubles; no SQL connection or DDL. */
class ConsolidatedRepositoryGuardTest {
    @Test @SuppressWarnings("unchecked") void bothApprovalQueuesBlockVersionAllocationBeforeInsert(){
        for(String state:List.of("CHO_PHO_PHONG_XAC_NHAN","CHO_BGH_KY")){
            var em=mock(EntityManager.class);var jdbc=mock(JdbcTemplate.class);
            when(jdbc.query(anyString(),any(RowMapper.class),eq("2026-2027"))).thenAnswer(call->{
                String sql=call.getArgument(0);return sql.contains("CHO_BGH_KY")?List.of(new BanDangXuLyDTO("8",2,state)):List.of();
            });
            var repo=new PhanCongTongHopRepository(em,jdbc);
            assertThatThrownBy(()->new TransactionTemplate(new PhanCongTongHopWorkflowTest.MemoryTransactions()).execute(status->repo.nextVersion("2026-2027"))).hasMessage("SHCN_DA_CO_BAN_DANG_XU_LY");
            verify(em,never()).persist(any());verify(jdbc,never()).queryForObject(anyString(),eq(Long.class),any(Object.class));
        }
    }
    @Test void hiddenStateFilterReturnsEmptyBeforeDatabasePagination(){
        var em=mock(EntityManager.class);var repo=new PhanCongTongHopRepository(em,mock(JdbcTemplate.class));
        var result=new TransactionTemplate(new PhanCongTongHopWorkflowTest.MemoryTransactions()).execute(status->repo.page("2026-2027","NHAP",0,25,0,List.of("CHO_BGH_KY","CO_HIEU_LUC","DA_THAY_THE")));
        assertThat(result.items()).isEmpty();assertThat(result.totalElements()).isZero();verifyNoInteractions(em);
    }
}
