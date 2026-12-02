package pbl6.ctsv.hocbong.kkht.phamvi;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.junit.jupiter.api.*;
import pbl6.ctsv.foundation.api.NhomHocBongSource;
import pbl6.ctsv.foundation.api.NhomHocBongSource.*;
import pbl6.ctsv.hocbong.api.KetQuaXetHoanTatAccess;
import pbl6.ctsv.hocbong.kkht.hocky.dto.HocKyHeThongDtos;
import pbl6.ctsv.hocbong.kkht.hocky.service.HocKyHeThongService;
import pbl6.ctsv.hocbong.kkht.phamvi.repository.PhamViRepository;
import pbl6.ctsv.hocbong.kkht.phamvi.service.*;
import pbl6.ctsv.hocbong.kkht.phamvi.validation.PhamViNhomValidator.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class PhamViNhomServiceTest {
    final NhomHocBongSource source=mock(NhomHocBongSource.class);
    final HocKyHeThongService periods=mock(HocKyHeThongService.class);
    final PhamViFoundationService old=mock(PhamViFoundationService.class);
    final KetQuaXetHoanTatAccess completed=mock(KetQuaXetHoanTatAccess.class);
    final PhamViRepository repo=mock(PhamViRepository.class);
    PhamViNhomService service;
    @BeforeEach void setup(){
        var term=mock(HocKyHeThongDtos.HocKy.class);when(term.selectable()).thenReturn(true);when(periods.doc(21)).thenReturn(term);
        when(completed.cacNhomKhoaNganhDaXetNgoaiDot(eq(21L),any())).thenReturn(Set.of());
        when(completed.cacNhomDaXetHocKyFoundationNgoaiDot(eq(21L),any())).thenReturn(Set.of());
        when(source.doc(21)).thenReturn(new DanhMuc("A".repeat(43),"2510",List.of(new KhoaHoc(1,"K24","2024")),
            List.of(new Nganh(20,"I20","SYN",10L,"Q10","SYN",100L,"F100","SYN",true)),
            List.of(new ChuongTrinh(30,20L,"A","SYN","CN","2024",2L,"2410",true),new ChuongTrinh(31,20L,"B","SYN","KS","2024",3L,"2420",true))));
        service=new PhamViNhomService(source,periods,old,completed,new ObjectMapper(),repo);
    }
    @Test void selectedGroupAutomaticallyContainsBothProgrammesAndDoesNotReadOrWriteAStudentRoster(){
        var c=service.khaDung(21,null);var selected=service.xacDinh(21,c.revision(),new Selection(List.of(new Key(1,20))),null);
        assertThat(selected.groups().getFirst().programmes()).extracting(p->p.id()).containsExactly("30","31");verifyNoInteractions(repo);
        verify(old,times(2)).kyLegacy(21);verifyNoMoreInteractions(old);
    }
    @Test void partialLegacyCompletedProgrammeMakesTheWholeNewGroupUnavailable(){
        when(completed.cacNhomDaXetHocKyFoundationNgoaiDot(21L,null)).thenReturn(Set.of(new KetQuaXetHoanTatAccess.GroupKey(10,30)));
        var c=service.khaDung(21,null);assertThat(c.items().getFirst().selectable()).isFalse();assertThat(c.items().getFirst().group().programmes()).hasSize(2);
        assertThatThrownBy(()->service.xacDinh(21,c.revision(),new Selection(List.of(new Key(1,20))),null)).hasMessage("SCOPE_GROUP_UNAVAILABLE");
    }
    @Test void newGroupCompletedProofIsOwnerAwareAndChangesRevision(){
        when(completed.cacNhomKhoaNganhDaXetNgoaiDot(21L,null)).thenReturn(Set.of(new KetQuaXetHoanTatAccess.NhomKey(1,20)));
        var used=service.khaDung(21,null);var own=service.khaDung(21,100L);
        assertThat(used.items().getFirst().selectable()).isFalse();assertThat(own.items().getFirst().selectable()).isTrue();assertThat(used.revision()).isNotEqualTo(own.revision());
    }
    @Test void staleCataloguePrecedesMissingGroupAndCanonicalIdsAreNotNationalIds(){
        assertThatThrownBy(()->service.xacDinh(21,"B".repeat(43),new Selection(List.of(new Key(1,10))),null)).hasMessage("SCOPE_SOURCE_CHANGED");
        var c=service.khaDung(21,null);assertThatThrownBy(()->service.xacDinh(21,c.revision(),new Selection(List.of(new Key(1,10))),null)).hasMessage("SCOPE_GROUP_UNAVAILABLE");
    }
    @Test void facultyCohortAndInternalMajorFiltersKeepTheFullProgrammeList(){
        var c=service.catalog(21,1L,100L,20L,null,new int[]{0,20},null);assertThat(c.items()).hasSize(1);assertThat(c.items().getFirst().group().programmes()).hasSize(2);
        assertThat(service.catalog(21,1L,999L,20L,null,new int[]{0,20},null).items()).isEmpty();
    }
}
