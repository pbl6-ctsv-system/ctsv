package pbl6.ctsv.shcn.xemlich;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.*;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.shcn.xemlich.dto.XemLichDtos.*;
import pbl6.ctsv.shcn.xemlich.repository.XemLichRepository;
import pbl6.ctsv.shcn.xemlich.exception.XemLichFailure;
import pbl6.ctsv.shcn.lichhop.repository.LichHopRepository;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Boundary/empty-page behavior only. SQL semantics still require SQL Server integration tests. */
class XemLichRepositoryTest {
 final JdbcTemplate jdbc=mock(JdbcTemplate.class);final XemLichRepository repo=new XemLichRepository(jdbc,new ObjectMapper(),"SIS",pbl6.ctsv.shcn.shared.access.ShcnAuthzTestFixtures.secretaryOnly());
 @AfterEach void reset(){TransactionSynchronizationManager.setActualTransactionActive(false);}
 @Test void LICH01_REPO_01_rejectsCallsOutsideTransaction(){assertThatThrownBy(repo::source).isInstanceOf(IllegalStateException.class);verifyNoInteractions(jdbc);}
 @Test void LICH01_REPO_02_missingSourceConfiguration503(){TransactionSynchronizationManager.setActualTransactionActive(true);assertThatThrownBy(()->new XemLichRepository(jdbc,new ObjectMapper(),null,pbl6.ctsv.shcn.shared.access.ShcnAuthzTestFixtures.secretaryOnly()).source()).isInstanceOfSatisfying(XemLichFailure.class,e->assertThat(e.status()).isEqualTo(503));verifyNoInteractions(jdbc);}
 @Test void LICH01_REPO_03_ambiguousSource503(){TransactionSynchronizationManager.setActualTransactionActive(true);when(jdbc.query(anyString(),any(RowMapper.class),eq("SIS"))).thenReturn(List.of(1L,2L));assertThatThrownBy(repo::source).isInstanceOf(XemLichFailure.class);}
 @Test void LICH01_REPO_04_noStudentClassDoesNotQuerySchedules(){TransactionSynchronizationManager.setActualTransactionActive(true);assertThat(repo.page(1,new Scope(true,null,Set.of(),Map.of(),false),new Query(null,null,Mode.TAT_CA,0,25))).isEqualTo(new DataPage(List.of(),0));verifyNoInteractions(jdbc);}
 @Test void LICH01_REPO_05_pageBeyondTotalKeepsCountWithoutHydration(){TransactionSynchronizationManager.setActualTransactionActive(true);when(jdbc.queryForObject(anyString(),eq(Long.class),any(Object[].class))).thenReturn(2L);assertThat(repo.page(1,new Scope(false,"A",Set.of(),Map.of(),false),new Query(null,null,Mode.TAT_CA,1,25))).isEqualTo(new DataPage(List.of(),2));verify(jdbc,never()).query(anyString(),any(RowMapper.class),any(Object[].class));}
 @Test void LICH01_REPO_06_hydrationIsBoundedAndEmptyPageDoesNotQuery(){TransactionSynchronizationManager.setActualTransactionActive(true);var schedules=new LichHopRepository(mock(jakarta.persistence.EntityManager.class),jdbc,new ObjectMapper());assertThat(schedules.publishedRows(List.of(),1)).isEmpty();assertThatThrownBy(()->schedules.publishedRows(Collections.nCopies(101,1L),1)).isInstanceOf(IllegalArgumentException.class);verifyNoInteractions(jdbc);}
 @Test void BCK4_secretaryMinutesRequireReadAndPrepareOnTheSameActiveRoleAccountAndSource(){
  TransactionSynchronizationManager.setActualTransactionActive(true);
  var who=new pbl6.ctsv.foundation.api.FoundationAccess.Identity(31,null,new pbl6.ctsv.auth.AuthAccess.Principal("ctsv",UUID.randomUUID(),1));
  when(jdbc.query(anyString(),any(RowMapper.class),eq("SIS"))).thenReturn(List.of(5L));
  assertThat(repo.secretaryMinutesScopes(who)).isEmpty();
  verify(jdbc).query(argThat(sql->sql.contains("N'shcn_thu_ky_khoa'")&&sql.contains("N'shcn.baoCaoKhoa.prepare'")&&sql.contains("pc.VaiTroID=ar.ID")&&sql.contains("p.hieu_luc_den")&&sql.contains("s.bao_gom_don_vi_con=1")&&!sql.contains("N'shcn_truong_khoa'")),any(RowMapper.class),eq(who.principal().accountId().toString()),eq("shcn.bienBanLop.read"),eq(31L),eq(5L),eq(5L));
 }
}
