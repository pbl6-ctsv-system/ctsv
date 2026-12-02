package pbl6.ctsv.hocbong.kkht.phamvi;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.junit.jupiter.api.*;
import pbl6.ctsv.foundation.api.ScholarshipScopeSource;
import pbl6.ctsv.hocbong.api.KetQuaXetHoanTatAccess;
import pbl6.ctsv.hocbong.kkht.hocky.dto.HocKyHeThongDtos;
import pbl6.ctsv.hocbong.kkht.hocky.entity.*;
import pbl6.ctsv.hocbong.kkht.hocky.repository.HocKyRepository;
import pbl6.ctsv.hocbong.kkht.hocky.service.*;
import pbl6.ctsv.hocbong.kkht.phamvi.repository.PhamViRepository;
import pbl6.ctsv.hocbong.kkht.phamvi.service.PhamViFoundationService;
import pbl6.ctsv.hocbong.kkht.phamvi.validation.PhamViValidator;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class PhamViFoundationServiceTest {
    final ScholarshipScopeSource source=mock(ScholarshipScopeSource.class);final HocKyHeThongService term=mock(HocKyHeThongService.class);
    final HocKyRepository legacy=mock(HocKyRepository.class);final DoiChieuHocKyService crosswalk=mock(DoiChieuHocKyService.class);final KetQuaXetHoanTatAccess completed=mock(KetQuaXetHoanTatAccess.class);
    PhamViFoundationService service;
    @BeforeEach void setup(){
        service=new PhamViFoundationService(source,term,legacy,crosswalk,completed,new ObjectMapper(),mock(PhamViRepository.class));
        when(term.doc(21)).thenReturn(new HocKyHeThongDtos.HocKy("21","2610","SYN","2026-2027",1,"2026-09-01",null,true,null));
        when(source.programCatalog(21)).thenReturn(new ScholarshipScopeSource.ProgramCatalog("source-revision",List.of(
            new ScholarshipScopeSource.Program(2,"SYN","SYN",10,"A","SYN A","CN",21,"2610"),new ScholarshipScopeSource.Program(2,"SYN","SYN",11,"B","SYN B","KS",21,"2610"))));
    }
    @AfterEach void noStudentScan(){verify(source,never()).programRoster(anyLong(),anyList());verify(source,never()).catalog(anyLong());}
    @Test void draftSelectionNeedsOnlyProgramMetadataAndHasUnknownCounts(){
        var catalogue=service.khaDung(21);var result=service.xacDinh(21,catalogue.revision(),new PhamViValidator.ProgramSelection("all",List.of()));
        assertThat(service.nhom(result)).hasSize(2).allSatisfy(g->assertThat(g.studentCount()).isNull());
    }
    @Test void ownCompletedGroupsRemainEditableButOtherOwnersAreExcluded(){
        var a=new KetQuaXetHoanTatAccess.GroupKey(2,10);var b=new KetQuaXetHoanTatAccess.GroupKey(2,11);
        when(completed.cacNhomDaXetHocKyFoundationNgoaiDot(21,null)).thenReturn(Set.of(a,b));
        when(completed.cacNhomDaXetHocKyFoundationNgoaiDot(21,1001L)).thenReturn(Set.of(b));
        assertThat(service.khaDung(21).programs()).isEmpty();var edit=service.khaDung(21,1001L);
        var selected=service.xacDinh(21,edit.revision(),new PhamViValidator.ProgramSelection("groups",List.of(new PhamViValidator.ProgramKey(2,10))),1001L);
        assertThat(selected.programs()).extracting(ScholarshipScopeSource.Program::programId).containsExactly(10L);
    }
    @Test void missingTrustedAliasCannotHideAnExistingLegacyPeriod(){
        when(legacy.hocKyTheoNienKy("2026-2027",1)).thenReturn(Optional.of(new HocKyHocBong()));
        assertThatThrownBy(()->service.khaDung(21)).hasMessage("SEMESTER_MAPPING_REQUIRED");
    }
    @Test void legacyAssessmentUsesLegacyIdWhileCanonicalAssessmentUsesFoundationId(){
        var alias=new AnhXaHocKyNguon();alias.setHocKyId(7L);when(legacy.anhXaTheoNguon(21)).thenReturn(Optional.of(alias));
        when(crosswalk.doiChieu(7)).thenReturn(new DoiChieuHocKyService.KetQua(7,21L,DoiChieuHocKyService.TrangThai.KHOP,List.of()));
        when(completed.cacNhomDaXet(7)).thenReturn(Set.of(new KetQuaXetHoanTatAccess.GroupKey(2,10)));
        assertThat(service.khaDung(21).programs()).extracting(ScholarshipScopeSource.Program::programId).containsExactly(11L);
        verify(completed).cacNhomDaXetHocKyFoundationNgoaiDot(21,null);verify(completed,never()).cacNhomDaXet(21);
    }
}
