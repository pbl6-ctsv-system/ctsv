package pbl6.ctsv.foundation.persistence;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.ResultSet;
import java.time.LocalDate;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.*;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.foundation.repository.ScholarshipScopeRepository;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** N01/02/04/05/06/08: real mapping/provider; JDBC transport mock, not SQL lock evidence. */
class ScholarshipProgrammeSourceTest {
    final JdbcTemplate jdbc=mock(JdbcTemplate.class);
    final AcademicSemesterSource semesters=mock(AcademicSemesterSource.class);
    final ScholarshipScopeSource source=new ScholarshipScopeRepository(jdbc,semesters,new ObjectMapper());
    final List<Map<Object,Object>> programs=new ArrayList<>(),students=new ArrayList<>();
    final List<String> queries=new ArrayList<>();
    @BeforeEach @SuppressWarnings("unchecked") void fixture() {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        when(semesters.findById(21)).thenReturn(Optional.of(new AcademicSemesterSource.Semester(21,"2510",null,"2025-2026",LocalDate.of(2025,9,1),null,null,true,new byte[]{1})));
        when(jdbc.query(anyString(),any(RowMapper.class))).thenAnswer(call->{
            queries.add(call.getArgument(0));return map(programs,call.getArgument(1));
        });
        when(jdbc.query(anyString(),any(RowMapper.class),any(Object[].class))).thenAnswer(call->{
            queries.add(call.getArgument(0));var selected=Arrays.asList((Object[])call.getRawArguments()[2]);
            return map(students.stream().filter(s->selected.contains(s.get(2))).toList(),call.getArgument(1));
        });
    }
    @AfterEach void clear() {TransactionSynchronizationManager.clear();}
    @Test void catalogUsesProgrammeStartInclusiveAndNeverStudentOrCohort() {
        programs.add(program(30,999,"2420"));programs.add(program(31,1,"2510"));programs.add(program(32,2,"2520"));
        var result=source.programCatalog(21);
        assertThat(result.programs()).extracting(ScholarshipScopeSource.Program::programId).containsExactly(30L,31L);
        assertThat(queries).singleElement().satisfies(sql->assertThat(sql).contains("hoc_ky_bat_dau_id","HOLDLOCK").doesNotContain("sinh_vien","khoa_hoc","hoc_ky_bat_dau_nguon_id"));
        assertThat(result.programs().getFirst().startSemesterId()).isEqualTo(999);
    }
    @Test void invalidOrUnresolvedStartDoesNotInvalidateOtherProgrammes() {
        programs.add(program(30,1,null));programs.add(program(31,2,"unknown"));programs.add(program(32,3,"2510"));
        assertThat(source.programCatalog(21).programs()).extracting(ScholarshipScopeSource.Program::programId).containsExactly(32L);
    }
    @Test void nullableLabelsAndUnknownTypeAreMetadataAndRevisionIncludesProgrammeChanges() {
        var row=program(30,99,"2510");row.put("ten",null);row.put("loai_ctdt_nguon","unknown");programs.add(row);
        var before=source.programCatalog(21);assertThat(before.programs().getFirst().programType()).isNull();assertThat(before.programs().getFirst().programName()).isNull();
        row.put("loai_ctdt_nguon","CN");assertThat(source.programCatalog(21).revision()).isNotEqualTo(before.revision());
    }
    @Test void rosterIsLimitedToSelectedIdsCountsPresentStudentsAndHashesIdentity() {
        students.add(student(1,30,true));students.add(student(2,30,true));students.add(student(3,30,false));students.add(student(4,31,true));
        var first=source.programRoster(21,List.of(30L));
        assertThat(first.counts()).containsExactly(new ScholarshipScopeSource.ProgramCount(30,2));
        students.get(3).put(1,99L);assertThat(source.programRoster(21,List.of(30L)).revision()).isEqualTo(first.revision());
        students.get(0).put(1,100L);assertThat(source.programRoster(21,List.of(30L)).revision()).isNotEqualTo(first.revision());
        assertThat(queries).allSatisfy(sql->assertThat(sql).contains("WHERE s.chuong_trinh_hien_tai_id IN (?)","HOLDLOCK")
            .doesNotContain("khoa_hoc","hoc_ky_bat_dau_nguon_id","nganh_noi_bo"));
    }
    @Test void emptySelectedProgrammeHasARealZeroAndDifferentSelectionRevision() {
        var a=source.programRoster(21,List.of(30L));var b=source.programRoster(21,List.of(31L));
        assertThat(a.counts()).containsExactly(new ScholarshipScopeSource.ProgramCount(30,0));assertThat(a.revision()).isNotEqualTo(b.revision());
    }
    @Test void legacyProviderDefaultsFailClosedAndTransactionIsRequired() {
        ScholarshipScopeSource legacy=id->new ScholarshipScopeSource.Catalog("old",List.of());
        assertThatThrownBy(()->legacy.programCatalog(21)).isInstanceOf(FoundationAccess.Failure.class);
        TransactionSynchronizationManager.clear();assertThatThrownBy(()->source.programCatalog(21)).isInstanceOf(IllegalStateException.class);
    }
    static Map<Object,Object> program(long id,long start,String code) {
        var m=new HashMap<Object,Object>();m.put("id",id);m.put("ma","P"+id);m.put("ten","SYN programme");m.put("nganh_quoc_gia_id",20L);
        m.put("major_code","N");m.put("major_name","SYN major");m.put("loai_ctdt_nguon","CN");m.put("hoc_ky_bat_dau_id",start);m.put("start_code",code);return m;
    }
    static Map<Object,Object> student(long id,long program,boolean present){var m=new HashMap<Object,Object>();m.put(1,id);m.put(2,program);m.put(3,present);return m;}
    static List<Object> map(List<Map<Object,Object>> rows,RowMapper<?> mapper) throws Exception {
        var result=new ArrayList<Object>();int index=0;
        for(var row:rows) {
            var rs=mock(ResultSet.class);
            when(rs.getString(anyString())).thenAnswer(c->{var value=row.get(c.getArgument(0));return value==null?null:value.toString();});
            when(rs.getLong(anyString())).thenAnswer(c->((Number)row.get(c.getArgument(0))).longValue());
            when(rs.getLong(anyInt())).thenAnswer(c->((Number)row.get(c.getArgument(0))).longValue());
            when(rs.getBoolean(anyInt())).thenAnswer(c->Boolean.TRUE.equals(row.get(c.getArgument(0))));
            result.add(mapper.mapRow(rs,index++));
        }
        return result;
    }
}
