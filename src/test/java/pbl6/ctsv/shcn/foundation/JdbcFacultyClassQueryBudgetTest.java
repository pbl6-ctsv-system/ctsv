package pbl6.ctsv.shcn.foundation;

import java.sql.ResultSet;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.shcn.phancongkhoa.config.PhanCongKhoaSettings;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Query budget and projection contract with JDBC mocks; not SQL Server integration evidence. */
class JdbcFacultyClassQueryBudgetTest {
    final JdbcTemplate jdbc=mock(JdbcTemplate.class);
    final List<String> queries=new ArrayList<>();
    @AfterEach void clear(){TransactionSynchronizationManager.clear();}
    @Test void aFacultyClassSnapshotHasNoProgrammeDependencyAndNoPerClassSqlCalls() throws Exception {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        var source=mock(ResultSet.class);when(source.getLong(1)).thenReturn(2L);
        var row=mock(ResultSet.class);
        when(row.getLong("id")).thenReturn(1L);when(row.getString("ma")).thenReturn("L1");
        when(row.getString("ten")).thenReturn("Lớp 1");when(row.getString("faculty")).thenReturn("A");
        when(row.getLong("code_count")).thenReturn(1L);when(row.getBoolean("code_round_trip")).thenReturn(true);
        when(jdbc.queryForObject(anyString(),eq(Boolean.class),any(Object[].class))).thenReturn(true);
        when(jdbc.query(anyString(),org.mockito.ArgumentMatchers.<RowMapper<Object>>any(),any(Object[].class))).thenAnswer(call->{
            String sql=call.getArgument(0);queries.add(sql);RowMapper<?> mapper=call.getArgument(1);
            if(sql.contains("FROM dbo.he_thong_ngoai"))return List.of(mapper.mapRow(source,0));
            var rows=new ArrayList<>();for(int i=0;i<65;i++)rows.add(mapper.mapRow(row,i));return rows;
        });
        var adapter=new JdbcPhanCongKhoaFoundation(jdbc,new PhanCongKhoaSettings(Set.of(),Set.of(),"SYNTHETIC",true,PhanCongKhoaSettings.StaffCodeColumn.MA_CB),mock(pbl6.ctsv.shcn.shared.access.ShcnFacultyAccess.class));
        var rows=adapter.tatCaLopHoatDong(new PhanCongKhoaFoundationPort.Khoa(7,"A","Khoa A",true,true,true),"2025-2026");
        assertThat(rows).hasSize(65).allSatisfy(item->assertThat(item.coTheChon()).isTrue());
        assertThat(queries).hasSize(2).allSatisfy(sql->assertThat(sql).doesNotContain("chuong_trinh_dao_tao","ten_nganh","s.mssv","s.ho_ten"));
        assertThat(queries.getLast()).contains("h.nam_hoc_nguon=?","MAX(a.hp_dang_ky)>0","e.class_id=l.id");
        verify(jdbc,never()).queryForObject(anyString(),eq(Boolean.class),any(Object[].class));
    }
}
