package pbl6.ctsv.shcn.bienbanlop;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.*;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.shcn.xemlich.repository.XemLichRepository;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Query boundary checks; role/scope SQL execution is reported separately from mock tests. */
class BienBanTeacherSigningScopeTest {
    final JdbcTemplate jdbc=mock(JdbcTemplate.class);
    final XemLichRepository repo=new XemLichRepository(jdbc,new ObjectMapper(),"SIS",pbl6.ctsv.shcn.shared.access.ShcnAuthzTestFixtures.secretaryOnly());
    final FoundationAccess.Identity teacher=new FoundationAccess.Identity(41,null,new AuthAccess.Principal("ctsv",UUID.randomUUID(),1));
    @AfterEach void clear(){TransactionSynchronizationManager.clear();}
    @Test void transactionIsRequired(){
        assertThatThrownBy(()->repo.teacherCanSignInFaculty(teacher,"CNTT")).isInstanceOf(IllegalStateException.class);
        verifyNoInteractions(jdbc);
    }
    @Test void blankFacultyCannotFallBackToGlobalScope(){
        TransactionSynchronizationManager.setActualTransactionActive(true);
        assertThat(repo.teacherCanSignInFaculty(teacher,null)).isFalse();
        assertThat(repo.teacherCanSignInFaculty(teacher," ")).isFalse();verifyNoInteractions(jdbc);
    }
    @Test void emptyScopeDeniesAndQueryBindsTheExactAccountUserIssuerSourceAndFaculty(){
        TransactionSynchronizationManager.setActualTransactionActive(true);
        when(jdbc.query(anyString(),any(RowMapper.class),eq("SIS"))).thenReturn(List.of(5L));
        assertThat(repo.teacherCanSignInFaculty(teacher,"CNTT")).isFalse();
        verify(jdbc).query(argThat(sql->sql.contains("N'shcn_giang_vien'")
                &&sql.contains("N'shcn.bienBanLop.signGvcn'")
                &&sql.contains("a.TrangThai=1")&&sql.contains("d.thoi_diem_xac_minh IS NOT NULL")
                &&sql.contains("p.hieu_luc_tu")&&sql.contains("p.hieu_luc_den")
                &&sql.contains("s.bao_gom_don_vi_con=1")&&sql.contains("CHARINDEX")
                &&!sql.contains("N'shcn_thu_ky_khoa'")&&!sql.contains("N'shcn_truong_khoa'")),
            any(RowMapper.class),eq(teacher.principal().accountId().toString()),eq(41L),eq("ctsv"),eq(5L),eq(5L),eq("CNTT"));
    }
    @Test void matchingEffectiveScopeAllowsSigningScope(){
        TransactionSynchronizationManager.setActualTransactionActive(true);
        when(jdbc.query(anyString(),any(RowMapper.class),eq("SIS"))).thenReturn(List.of(5L));
        when(jdbc.query(anyString(),any(RowMapper.class),eq(teacher.principal().accountId().toString()),eq(41L),eq("ctsv"),eq(5L),eq(5L),eq("CNTT"))).thenReturn(List.of("CNTT"));
        assertThat(repo.teacherCanSignInFaculty(teacher,"CNTT")).isTrue();
    }
}
