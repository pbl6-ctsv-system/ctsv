package pbl6.ctsv.shcn.phancongtonghop;

import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.*;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.shcn.phancongkhoa.config.PhanCongKhoaSettings;
import pbl6.ctsv.shcn.phancongtonghop.dto.PhanCongTongHopDtos.LopThamChieu;
import pbl6.ctsv.shcn.phancongtonghop.exception.PhanCongTongHopFailure;
import pbl6.ctsv.shcn.phancongtonghop.reference.JdbcPhanCongTongHopReference;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

/** SQL/parameter adapter tests with mocked JDBC; live SQL is checked separately through DEV HTTP. */
class ConsolidatedSemesterReferenceTest {
    final JdbcTemplate jdbc=mock(JdbcTemplate.class);
    final JdbcPhanCongTongHopReference reference=new JdbcPhanCongTongHopReference(jdbc,new PhanCongKhoaSettings(Set.of(),Set.of(),"DEV-SIS-SYNC",true,null),mock(FoundationAuthzPort.class));
    List<LopThamChieu> classes=List.of(new LopThamChieu("L1","Lớp 1","A","Khoa A"));
    final List<String> classQueries=new ArrayList<>();
    final List<List<Object>> classParameters=new ArrayList<>();
    @BeforeEach @SuppressWarnings({"unchecked","rawtypes"}) void setup(){
        TransactionSynchronizationManager.setActualTransactionActive(true);
        doAnswer(call->{
            String sql=call.getArgument(0);
            if(sql.contains("FROM dbo.he_thong_ngoai"))return List.of(1L);
            if(sql.contains("SELECT DISTINCT nam_hoc_nguon"))return List.of("2025-2026","2026-2027");
            classQueries.add(sql);classParameters.add(Arrays.asList((Object[])call.getRawArguments()[2]));return classes;
        }).when(jdbc).query(anyString(),any(RowMapper.class),any(Object[].class));
        when(jdbc.queryForObject(anyString(),eq(Long.class),any(Object[].class))).thenReturn(1L);
        when(jdbc.queryForObject(anyString(),eq(Boolean.class),any(Object[].class))).thenReturn(false);
    }
    @AfterEach void cleanup(){TransactionSynchronizationManager.clear();}
    @Test void selectedSemesterIsBoundToAnIndependentSourceClassScope(){
        assertThat(reference.lopTheoHocKy("2025-2026","2520")).hasSize(1);
        assertThat(classParameters).containsExactly(Arrays.asList(1L,"2025-2026","2520","2520"));
        assertThat(classQueries.getFirst()).contains("dbo.du_lieu_hoc_vu_dong_bo","MAX(a.hp_dang_ky)>0","h.nam_hoc_nguon=?","h.ma=?")
            .doesNotContain("phan_cong_co_van_lop","can_bo_chu_nhiem_id","shcn_phan_cong_gvcn_khoa");
    }
    @Test void yearViewRemainsLimitedToItsSourceAcademicYear(){
        reference.lopTheoHocKy("2025-2026",null);
        assertThat(classParameters).containsExactly(Arrays.asList(1L,"2025-2026",null,null));
        assertThat(classQueries).hasSize(1);
    }
    @Test void emptySemesterDoesNotTriggerAnUnfilteredCatalogRead(){
        classes=List.of();assertThat(reference.lopTheoHocKy("2025-2026","2520")).isEmpty();assertThat(classQueries).hasSize(1);
    }
    @Test void semesterOutsideSelectedYearIsRejectedBeforeClassLookup(){
        when(jdbc.queryForObject(anyString(),eq(Long.class),any(Object[].class))).thenReturn(0L);
        assertThatThrownBy(()->reference.lopTheoHocKy("2025-2026","2610")).isInstanceOf(PhanCongTongHopFailure.class);
        assertThat(classQueries).isEmpty();
    }
    @Test void unresolvedSourceClassCannotMasqueradeAsAnEmptyScope(){
        when(jdbc.queryForObject(anyString(),eq(Boolean.class),any(Object[].class))).thenReturn(true);
        assertThatThrownBy(()->reference.lopTheoHocKy("2025-2026","2520")).isInstanceOf(PhanCongTongHopFailure.class);
        assertThat(classQueries).isEmpty();
    }
    @Test void ambiguousSourceCodesAreRejected(){
        classes=List.of(classes.getFirst(),classes.getFirst());
        assertThatThrownBy(()->reference.lopTheoHocKy("2025-2026","2520")).isInstanceOf(PhanCongTongHopFailure.class);
    }
}
