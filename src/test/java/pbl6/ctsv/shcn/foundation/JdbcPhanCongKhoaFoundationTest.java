package pbl6.ctsv.shcn.foundation;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.shcn.phancongkhoa.config.PhanCongKhoaSettings;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Adapter projection checks with JDBC/ResultSet mocks; no SQL Server connection or seed. */
class JdbcPhanCongKhoaFoundationTest {
    final JdbcTemplate jdbc=mock(JdbcTemplate.class);
    final List<String> queries=new ArrayList<>();
    ResultSet staff;
    JdbcPhanCongKhoaFoundation reference;
    final PhanCongKhoaFoundationPort.Khoa faculty=new PhanCongKhoaFoundationPort.Khoa(7,"A","A",true,true,true);

    @BeforeEach void setup() throws Exception {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        var settings=new PhanCongKhoaSettings(Set.of(),Set.of(),"SYNTHETIC",true,
            PhanCongKhoaSettings.StaffCodeColumn.MA_CB);
        reference=new JdbcPhanCongKhoaFoundation(jdbc,settings,org.mockito.Mockito.mock(pbl6.ctsv.shcn.shared.access.ShcnFacultyAccess.class));
        var source=mock(ResultSet.class);when(source.getLong(1)).thenReturn(2L);
        // Only approved projection columns exist. Any attempt to read another staff field fails.
        staff=mock(ResultSet.class,invocation->{
            var args=invocation.getArguments();
            if(args.length>0 && args[0] instanceof String column
                    && !Set.of("id","teacher_code","ho_ten","code_count","code_round_trip").contains(column))
                throw new SQLException("Unexpected staff column: "+column);
            return RETURNS_DEFAULTS.answer(invocation);
        });
        when(staff.getLong("id")).thenReturn(30L);when(staff.getString("teacher_code")).thenReturn("GV01");
        when(staff.getString("ho_ten")).thenReturn("Giảng viên giả lập");when(staff.getLong("code_count")).thenReturn(1L);
        when(staff.getBoolean("code_round_trip")).thenReturn(true);
        when(jdbc.query(anyString(),org.mockito.ArgumentMatchers.<RowMapper<Object>>any(),any(Object[].class)))
            .thenAnswer(invocation->{
                String sql=invocation.getArgument(0);queries.add(sql);
                RowMapper<?> mapper=invocation.getArgument(1);
                return List.of(mapper.mapRow(sql.contains("FROM dbo.he_thong_ngoai")?source:staff,0));
            });
        when(jdbc.queryForObject(anyString(),eq(Boolean.class),any(Object[].class))).thenReturn(true);
        when(jdbc.queryForObject(anyString(),eq(Long.class),any(Object[].class))).thenReturn(1L);
    }
    @AfterEach void clearTransaction(){TransactionSynchronizationManager.clear();}

    @Test void syncedUnitStaffIsSelectableWithoutEmploymentConfiguration() {
        var page=reference.giangVien(faculty,new pbl6.ctsv.shcn.phancongkhoa.validation.PhanCongKhoaRequests.PageQuery(0,25,0,""));
        assertThat(page.items()).singleElement().satisfies(row->{
            assertThat(row.maGiaoVien()).isEqualTo("GV01");assertThat(row.coTheChon()).isTrue();
            assertThat(row.lyDoKhongTheChon()).isNull();
        });
        assertThat(queries).allSatisfy(sql->assertThat(sql).doesNotContain("la_giang_vien"));
    }
    @Test void listAndAssignmentValidationUseTheSameSourceAndFaculty() {
        reference.giangVien(faculty,new pbl6.ctsv.shcn.phancongkhoa.validation.PhanCongKhoaRequests.PageQuery(0,25,0,""));
        reference.giangVienTheoMa(faculty,List.of("GV01"));
        var staffQueries=queries.stream().filter(sql->sql.contains("FROM dbo.can_bo c")).toList();
        assertThat(staffQueries).hasSize(2).allSatisfy(sql->{
            assertThat(sql).doesNotContain("qua_trinh_cong_tac");
            assertThat(sql).contains("c.don_vi_nguon_id=?","c.dang_hien_dien_nguon=1");
        });
        verify(jdbc).query(contains("FROM dbo.can_bo c"),any(RowMapper.class),
            eq(new Object[]{2L,7L,"","","",0,25}));
        verify(jdbc).query(contains("FROM dbo.can_bo c"),any(RowMapper.class),
            eq(new Object[]{2L,7L,"GV01"}));
    }
    @Test void assignmentLookupStillRejectsAmbiguousStaffCodes() throws Exception {
        when(staff.getLong("code_count")).thenReturn(2L);
        var row=reference.giangVienTheoMa(faculty,List.of("GV01")).get("GV01");
        assertThat(row.coTheChon()).isFalse();assertThat(row.lyDoKhongTheChon()).isEqualTo("CHUA_XAC_MINH_ANH_XA");
        assertThat(queries).allSatisfy(sql->assertThat(sql).doesNotContain("la_giang_vien"));
    }
    @Test void unrepresentableOrInvalidStaffCodeIsStillRejectedWithoutPerRowQuery() throws Exception {
        when(staff.getBoolean("code_round_trip")).thenReturn(false);
        assertThat(reference.giangVienTheoMa(faculty,List.of("GV01")).get("GV01").lyDoKhongTheChon()).isEqualTo("MA_KHONG_PHU_HOP_SHCN");
        when(staff.getBoolean("code_round_trip")).thenReturn(true);when(staff.getString("teacher_code")).thenReturn(" GV01");
        assertThat(reference.giangVienTheoMa(faculty,List.of(" GV01")).get(" GV01").coTheChon()).isFalse();
        verify(jdbc,never()).queryForObject(anyString(),eq(Boolean.class),any(Object[].class));
    }
}
