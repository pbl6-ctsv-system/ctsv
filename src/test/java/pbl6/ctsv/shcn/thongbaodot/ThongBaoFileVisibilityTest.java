package pbl6.ctsv.shcn.thongbaodot;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.shcn.thongbaodot.repository.ThongBaoDotRepository;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Query boundaries only. SQL Server execution is a separate integration gate. */
class ThongBaoFileVisibilityTest {
 @Test void originalAndSignedFileQueriesApplyRoundScopeForApprovalOnlyReaders(){
  var jdbc=mock(JdbcTemplate.class);
  TransactionSynchronizationManager.setActualTransactionActive(true);
  try{
   var repo=new ThongBaoDotRepository(mock(EntityManager.class),jdbc);
   assertThat(repo.visibleFile(30,false)).isFalse();
   var statements=mockingDetails(jdbc).getInvocations().stream().map(call->(String)call.getArgument(0)).toList();
   assertThat(statements).hasSize(2).allSatisfy(sql->assertThat(sql)
     .contains("shcn.shcn_dot_sinh_hoat","CHO_PHO_PHONG_DUYET_KY","BI_TRA_LAI","DA_DUYET_KY","DA_PHAT_HANH"));
  }finally{TransactionSynchronizationManager.clear();}
 }
}
