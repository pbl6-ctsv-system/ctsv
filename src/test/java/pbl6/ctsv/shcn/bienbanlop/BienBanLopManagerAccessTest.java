package pbl6.ctsv.shcn.bienbanlop;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.ResultSet;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.*;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.shcn.xemlich.repository.XemLichRepository;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class BienBanLopManagerAccessTest {
    @BeforeEach void begin() { TransactionSynchronizationManager.setActualTransactionActive(true); }
    @AfterEach void end() { TransactionSynchronizationManager.clear(); }
    @ParameterizedTest @ValueSource(strings={"shcn_chuyen_vien","shcn_thu_ky_khoa","shcn_truong_khoa","shcn_lop_truong","shcn_giang_vien","AUTH_ADMIN"})
    void OWNER16_specialistAndHeadCannotContributeMinutesRead(String role) throws Exception {
        var jdbc=mock(JdbcTemplate.class);var rs=mock(ResultSet.class);
        when(rs.getString(1)).thenReturn("shcn.bienBanLop.read");when(rs.getString(2)).thenReturn(role);when(rs.getBoolean(3)).thenReturn(false);
        when(jdbc.query(anyString(),org.mockito.ArgumentMatchers.<RowMapper<Object>>any(),any(Object[].class))).thenAnswer(i->{RowMapper<?> mapper=i.getArgument(1);return List.of(mapper.mapRow(rs,0));});
        var identity=new FoundationAccess.Identity(31,null,new AuthAccess.Principal("ctsv",UUID.randomUUID(),1));
        var grants=new XemLichRepository(jdbc,new ObjectMapper(),"SIS",pbl6.ctsv.shcn.shared.access.ShcnAuthzTestFixtures.secretaryOnly()).permissions(identity);
        assertThat(grants.managerMinutes()).isFalse();
        assertThat(grants.has("shcn.bienBanLop.read")).isEqualTo("shcn_thu_ky_khoa".equals(role));
    }
    @ParameterizedTest @ValueSource(strings={"shcn_giang_vien","shcn_thu_ky_khoa"})
    void BCK4_headDoesNotRemoveTheSeparateConcurrentRoleGrant(String otherRole)throws Exception {
        var jdbc=mock(JdbcTemplate.class);var head=mock(ResultSet.class);var other=mock(ResultSet.class);
        when(head.getString(1)).thenReturn("shcn.bienBanLop.read");when(head.getString(2)).thenReturn("shcn_truong_khoa");
        when(other.getString(1)).thenReturn("shcn.bienBanLop.read");when(other.getString(2)).thenReturn(otherRole);
        when(jdbc.query(anyString(),org.mockito.ArgumentMatchers.<RowMapper<Object>>any(),any(Object[].class))).thenAnswer(i->{RowMapper<?> mapper=i.getArgument(1);return List.of(mapper.mapRow(head,0),mapper.mapRow(other,1));});
        var who=new FoundationAccess.Identity(31,null,new AuthAccess.Principal("ctsv",UUID.randomUUID(),1));
        assertThat(new XemLichRepository(jdbc,new ObjectMapper(),"SIS",pbl6.ctsv.shcn.shared.access.ShcnAuthzTestFixtures.secretaryOnly()).permissions(who).faculty().contains("shcn.bienBanLop.read")).isEqualTo("shcn_thu_ky_khoa".equals(otherRole));
    }
}
