package pbl6.ctsv.foundation.persistence;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.time.OffsetDateTime;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.*;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.foundation.repository.HocVuHocBongRepository;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** HB041 provider mapping/immutability/query count; JDBC transport and roster boundary mocked. */
class HocVuHocBongSourceTest {
    final JdbcTemplate jdbc=mock(JdbcTemplate.class);
    final ScholarshipScopeSource scope=mock(ScholarshipScopeSource.class);
    final HocVuHocBongSource source=new HocVuHocBongRepository(jdbc,scope,new ObjectMapper());
    final List<Map<String,Object>> programmes=new ArrayList<>(),students=new ArrayList<>(),academic=new ArrayList<>(),grades=new ArrayList<>();
    final List<String> queries=new ArrayList<>();
    @BeforeEach @SuppressWarnings("unchecked") void fixture(){
        TransactionSynchronizationManager.setActualTransactionActive(true);
        programmes.add(row("id",30L,"nganh_id",20L,"loai_ctdt","CN"));
        when(scope.programRoster(21,List.of(30L))).thenReturn(new ScholarshipScopeSource.ProgramRoster("A".repeat(43),List.of(new ScholarshipScopeSource.ProgramCount(30,1))));
        students.add(row("id",1L,"mssv","SYN-1","ho_ten","SYN SV","chuong_trinh_id",30L,"nganh_id",20L,"loai_ctdt","CN"));
        academic.add(row("id",11L,"sinh_vien_id",1L,"chuong_trinh_id",30L,"dtbhb",new BigDecimal("9.1234567890"),"drl","90"));
        grades.add(row("id",41L,"sinh_vien_id",1L,"hoc_phan_id",50L,"diem",new BigDecimal("4.5"),"hoc_lai","1"));
        when(jdbc.query(anyString(),any(RowMapper.class),any(Object[].class))).thenAnswer(call->{
            String sql=call.getArgument(0);queries.add(sql);
            var rows=sql.contains("FROM dbo.chuong_trinh_dao_tao")?programmes:sql.contains("FROM dbo.du_lieu_hoc_vu_dong_bo")?academic:sql.contains("FROM dbo.diem_ky_hoc")?grades:students;
            RowMapper<Object> mapper=call.getArgument(1);var result=new ArrayList<>();
            for(var values:rows){var rs=mock(ResultSet.class);
                when(rs.getLong(anyString())).thenAnswer(c->{var v=values.get(c.getArgument(0));return v==null?0L:((Number)v).longValue();});
                when(rs.getObject(anyString())).thenAnswer(c->values.get(c.getArgument(0)));
                when(rs.getString(anyString())).thenAnswer(c->{var v=values.get(c.getArgument(0));return v==null?null:v.toString();});
                when(rs.getBigDecimal(anyString())).thenAnswer(c->values.get(c.getArgument(0)));
                when(rs.getObject(anyString(),eq(OffsetDateTime.class))).thenAnswer(c->values.get(c.getArgument(0)));
                result.add(mapper.mapRow(rs,result.size()));
            }return result;
        });
    }
    @AfterEach void clear(){TransactionSynchronizationManager.clear();}
    Map<String,Object> row(Object...args){var result=new HashMap<String,Object>();for(int i=0;i<args.length;i+=2)result.put((String)args[i],args[i+1]);return result;}
    @Test void readsOnlyBatchQueriesAndKeepsActualDecimalAndRetake(){
        var data=source.doc(21,List.of(30L));assertThat(data.hocKyNguonId()).isEqualTo(21);
        assertThat(data.phienThanhVien()).isEqualTo("A".repeat(43));assertThat(data.phienDuLieu()).matches("[A-Za-z0-9_-]{43}");
        assertThat(data.hocVu().getFirst().diemTrungBinhHocBong()).isEqualByComparingTo("9.1234567890");
        assertThat(data.diemHocPhan().getFirst().hocLaiNguon()).isEqualTo("1");
        assertThat(queries).hasSize(4).allSatisfy(sql->assertThat(sql).contains("HOLDLOCK").doesNotContain("khoa_hoc","diem_mien","tien_do_sinh_vien","kkht_ho_so_ky"));
        verify(scope).programRoster(21,List.of(30L));
    }
    @Test void nullAverageDoesNotDropStudentOrOtherDataAndIsNotZero(){
        academic.getFirst().remove("dtbhb");var data=source.doc(21,List.of(30L));
        assertThat(data.sinhVien()).hasSize(1);assertThat(data.hocVu()).hasSize(1);
        assertThat(data.hocVu().getFirst().diemTrungBinhHocBong()).isNull();
        academic.getFirst().put("dtbhb",BigDecimal.ZERO);assertThat(source.doc(21,List.of(30L)).phienDuLieu()).isNotEqualTo(data.phienDuLieu());
    }
    @Test void keepsMissingAndAmbiguousAcademicRowsDistinctAndNeverCollapsesGrades(){
        academic.clear();assertThat(source.doc(21,List.of(30L)).hocVu()).isEmpty();
        academic.add(row("id",11L,"sinh_vien_id",1L));academic.add(row("id",12L,"sinh_vien_id",1L));
        grades.add(row("id",42L,"sinh_vien_id",1L,"hoc_phan_id",50L,"diem",new BigDecimal("7.5")));
        var data=source.doc(21,List.of(30L));assertThat(data.hocVu()).hasSize(2);assertThat(data.diemHocPhan()).hasSize(2);
    }
    @Test void preservesRawMetadataAndStableImmutableBatch(){
        academic.getFirst().put("drl","chưa có");academic.getFirst().put("nguon_phien","SYN-v1");
        academic.getFirst().put("nguon_cap_nhat",OffsetDateTime.parse("2026-12-01T00:00:00Z"));
        var data=source.doc(21,List.of(30L));assertThat(source.doc(21,List.of(30L))).isEqualTo(data);
        assertThat(data.hocVu().getFirst().diemRenLuyenNguon()).isEqualTo("chưa có");
        assertThat(data.hocVu().getFirst().nguon().phienAnhXa()).isEqualTo("SYN-v1");
        assertThat(data.hocVu().getFirst().nguon().dongBo()).isNull();
        assertThat(data.hocVu().getFirst().nguon().capNhatNguon()).isEqualTo(OffsetDateTime.parse("2026-12-01T00:00:00Z"));
        assertThatThrownBy(()->data.sinhVien().clear()).isInstanceOf(UnsupportedOperationException.class);
        grades.getFirst().put("diem",BigDecimal.TEN);assertThat(source.doc(21,List.of(30L)).phienDuLieu()).isNotEqualTo(data.phienDuLieu());
    }
    @Test void refusesUseOutsideCallerTransaction(){TransactionSynchronizationManager.clear();assertThatThrownBy(()->source.doc(21,List.of(30L))).isInstanceOf(IllegalStateException.class);verifyNoInteractions(jdbc,scope);}
    @Test void validatesProgrammeIdsBeforeQuery(){
        for(var ids:List.of(List.<Long>of(),List.of(0L),java.util.stream.LongStream.rangeClosed(1,2001).boxed().toList()))
            assertThatThrownBy(()->source.doc(21,ids)).isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(jdbc,scope);
    }
    @Test void sortsAndDeduplicatesSelection(){source.doc(21,List.of(30L,30L));verify(scope).programRoster(21,List.of(30L));}
}
