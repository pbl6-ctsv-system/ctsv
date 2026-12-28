package pbl6.ctsv.hocbong.kkht.thongke;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.hocbong.kkht.hocky.dto.HocKyHeThongDtos.HocKy;
import pbl6.ctsv.hocbong.kkht.hocky.service.HocKyHeThongService;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class ThongKeServiceTest {
    final ThongKeRepository repo=mock(ThongKeRepository.class);final HocKyHeThongService semesters=mock(HocKyHeThongService.class);
    {
        when(semesters.docNhieu(org.mockito.ArgumentMatchers.anyList())).thenAnswer(call->{
            var terms=new java.util.LinkedHashMap<Long,HocKy>();
            for(long id:call.<List<Long>>getArgument(0))terms.put(id,semesters.doc(id));
            return terms;
        });
    }
    final ThongKeService service=new ThongKeService(repo,semesters,new ObjectMapper());
    @Test void pageCannotMixDifferentScopeRevisions(){
        var q=new ThongKeDtos.Filters("2025-2026",null,null,null,null,null,null);
        var order=new ThongKeExcel.Order(null,null);
        var first=service.page(q,0,order,null);
        assertThat(first.total()).isZero();
        assertThat(first.report()).isNotNull();
        assertThat(service.page(q,0,order,first.revision()).report()).isNull();
        assertThatThrownBy(()->service.page(q,1,order,"b".repeat(43))).hasMessage("VERSION_CONFLICT");
    }
    @Test void catalogueFiltersYearBeforeLoadingRoundLimitAndRetainsAbsentHistoricalSource(){
        when(repo.semesterIds()).thenReturn(List.of(1L,2L,3L));
        when(semesters.doc(1)).thenReturn(new HocKy("1","2410","Old",null,null,null,null,false,"SOURCE_NOT_PRESENT"));
        when(semesters.doc(2)).thenReturn(new HocKy("2","2520","New",null,null,null,null,true,null));
        when(semesters.doc(3)).thenReturn(new HocKy("3","2521","Summer",null,null,null,null,false,"SUMMER_MERGED_INTO_SEMESTER_2"));
        when(repo.rounds(anyList())).thenReturn(List.of());when(repo.scopes(anyList())).thenReturn(Map.of());
        var c=service.catalogue(null);assertThat(c.academicYears()).containsExactly("2025-2026","2024-2025");assertThat(c.academicYear()).isEqualTo("2025-2026");verify(repo).rounds(List.of(2L));
        assertThat(service.catalogue("2024-2025").academicYear()).isEqualTo("2024-2025");verify(repo).rounds(List.of(1L));
    }
    @Test void mismatchedYearAndSemesterCannotReturnSilentZero(){
        when(repo.semesterIds()).thenReturn(List.of(1L));when(semesters.doc(1)).thenReturn(new HocKy("1","2410","Old",null,null,null,null,true,null));
        assertThatThrownBy(()->service.report(new ThongKeDtos.Filters("2025-2026","1",null,null,null,null,null))).hasMessage("VALIDATION_ERROR");verify(repo,never()).rounds(any());
    }
    @Test void reportNarrowsSemesterAndRoundBeforeRepositoryRoundLimit(){
        when(repo.semesterIds()).thenReturn(List.of(1L,2L));
        when(semesters.doc(1)).thenReturn(new HocKy("1","2510","I",null,null,null,null,true,null));
        when(semesters.doc(2)).thenReturn(new HocKy("2","2520","II",null,null,null,null,true,null));
        var root=new ThongKeRepository.Root(7,1,1,"Round",77,null,null,null,0,null,null,false,false);
        when(repo.rounds(List.of(1L),7L)).thenReturn(List.of(root));
        var group=new ThongKeDtos.Group("31","SYN","41",null,"51",null,List.of(new ThongKeDtos.Programme("61",null,null)));
        when(repo.scopes(List.of(77L))).thenReturn(Map.of(77L,List.of(group)));
        var result=service.report(new ThongKeDtos.Filters("2025-2026","1","7",null,null,null,null));
        assertThat(result.progress().roundCount()).isEqualTo(1);verify(repo).rounds(List.of(1L),7L);verify(repo,never()).rounds(List.of(1L,2L));
    }
}
