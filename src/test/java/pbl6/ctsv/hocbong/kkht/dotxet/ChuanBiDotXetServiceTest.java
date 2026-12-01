package pbl6.ctsv.hocbong.kkht.dotxet;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.hocbong.api.*;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.dotxet.dto.*;
import pbl6.ctsv.hocbong.kkht.dotxet.entity.DotXet;
import pbl6.ctsv.hocbong.kkht.dotxet.repository.DotXetRepository;
import pbl6.ctsv.hocbong.kkht.dotxet.service.*;
import pbl6.ctsv.hocbong.kkht.hocky.dto.HocKyDtos;
import pbl6.ctsv.hocbong.kkht.phamvi.dto.PhamViDtos;
import pbl6.ctsv.hocbong.kkht.phamvi.service.PhamViService;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** HB037-01/02/03/05..10: local logic with dependency mocks; not SQL evidence. */
class ChuanBiDotXetServiceTest {
    final DotXetRepository repo=mock(DotXetRepository.class);
    final TruyVanDotXetService truyVan=mock(TruyVanDotXetService.class);
    final PhamViService phamVi=mock(PhamViService.class);
    final QuyTacApDungAccess quyTac=mock(QuyTacApDungAccess.class);
    final DauVaoDotXetGuard guard=mock(DauVaoDotXetGuard.class);
    final ObjectMapper json=new ObjectMapper();
    final ChuanBiDotXetService service=new ChuanBiDotXetService(repo,truyVan,phamVi,quyTac,List.of(guard),json);
    final String tag="\"roundTag\"";
    final DotXet root=new DotXet();
    final List<PhamViDtos.ProgramGroup> groups=new ArrayList<>();
    DotXetDtos.ChiTietDotXet detail;

    @BeforeEach void fixture() {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        root.setInputRevision(1);root.setPhamViHienTaiId(17L);
        detail=detail("draft",false,"KHONG_LOC");
        when(truyVan.detail(7)).thenAnswer(call->new DotXetDtos.View(detail,tag));
        when(repo.dotXet(7)).thenReturn(root);
        groups.add(new PhamViDtos.ProgramGroup("20","N","Ngành","30","P","CTĐT",null,"21","2510",0));
        when(phamVi.version(17L)).thenReturn(scope(groups));
    }
    @AfterEach void cleanup(){TransactionSynchronizationManager.clear();}
    DotXetDtos.ChiTietDotXet detail(String state,Boolean graduation,String type){
        return new DotXetDtos.ChiTietDotXet("7","21",1,"Đợt 1",state,"301",
            new HocKyDtos.HocKyDto("10","2025-2026",1,"2025-09-01",null,"draft"),
            null,null,null,"12",graduation,type,1);
    }
    PhamViDtos.ProgramVersion scope(List<PhamViDtos.ProgramGroup> items){
        return new PhamViDtos.ProgramVersion(3,"17",1,"groups","A".repeat(43),"B".repeat(43),items,"2026-11-30T00:00Z","301");
    }
    @ParameterizedTest @ValueSource(strings={"false:CN","false:KS","false:KHONG_LOC","true:CN","true:KS","true:KHONG_LOC"})
    void readsSavedContextWithoutRequiringFundsOrAcademicInputs(String choice) throws Exception {
        var parts=choice.split(":");detail=detail("draft",Boolean.parseBoolean(parts[0]),parts[1]);
        var first=service.doc(7);var again=service.doc(7);
        assertThat(first).isEqualTo(again);
        assertThat(first.etag()).matches("\"[A-Za-z0-9_-]{43}\"").isNotEqualTo(tag);
        assertThat(first.body().dotXet()).isEqualTo(detail);assertThat(first.body().etagDotXet()).isEqualTo(tag);
        assertThat(first.body().phamVi().groups()).hasSize(1);
        assertThat(json.readTree(json.writeValueAsBytes(first.body())).properties()).extracting(Map.Entry::getKey)
            .containsExactly("round","roundEtag","scope");
        groups.clear();assertThat(first.body().phamVi().groups()).hasSize(1);
        assertThatThrownBy(()->first.body().phamVi().groups().clear()).isInstanceOf(UnsupportedOperationException.class);
        verify(repo,never()).persist(any());verify(repo,never()).changeInputs(anyLong(),any(),anyLong(),anyLong(),anyBoolean(),anyString(),anyInt());
        verify(phamVi,times(2)).version(17L);verifyNoMoreInteractions(phamVi);
    }
    @Test void revalidationKeepsFenceOrderAndUsesRoundTag(){
        var result=service.yeuCauHienHanh(7,tag);assertThat(result.dotXet()).isEqualTo(detail);
        var order=inOrder(quyTac,repo,truyVan,guard,phamVi);
        order.verify(quyTac).khoaGhi();order.verify(repo).khoaGhi();order.verify(truyVan).detail(7);
        order.verify(guard).yeuCauDuocSua(7);order.verify(repo).dotXet(7);order.verify(phamVi).version(17L);
        order.verify(quyTac).kiemTraLuaChon(12,false,"KHONG_LOC");
    }
    @ParameterizedTest @ValueSource(strings={"running","completed","closed"})
    void rejectsNonDraftWithoutChangingData(String state){detail=detail(state,false,"CN");failure(()->service.doc(7),409,"ROUND_NOT_EDITABLE");verifyNoInteractions(guard,phamVi);}
    @Test void honorsRealLifecycleGuard(){doThrow(new HocBongFailure(409,"ROUND_NOT_EDITABLE")).when(guard).yeuCauDuocSua(7);failure(()->service.doc(7),409,"ROUND_NOT_EDITABLE");verifyNoInteractions(phamVi);}
    @Test void staleTagWinsOverStateAndGuard(){detail=detail("closed",false,"CN");failure(()->service.yeuCauHienHanh(7,"\"old\""),412,"VERSION_CONFLICT");verifyNoInteractions(guard,phamVi);}
    @Test void requiresExpectedTag(){failure(()->service.yeuCauHienHanh(7,null),428,"PRECONDITION_REQUIRED");}
    @ParameterizedTest @ValueSource(strings={"*","W/\"tag\"","","\"a\",\"b\""})
    void rejectsMalformedExpectedTag(String supplied){failure(()->service.yeuCauHienHanh(7,supplied),400,"VALIDATION_ERROR");}
    @Test void rejectsMissingInputRevision(){root.setInputRevision(0);failure(()->service.doc(7),409,"LEGACY_ROUND_RECONCILIATION_REQUIRED");}
    @Test void rejectsMissingScope(){root.setPhamViHienTaiId(null);failure(()->service.doc(7),409,"LEGACY_ROUND_RECONCILIATION_REQUIRED");}
    @Test void rejectsEmptyScope(){groups.clear();failure(()->service.doc(7),409,"LEGACY_ROUND_RECONCILIATION_REQUIRED");}
    @ParameterizedTest @ValueSource(ints={1,2})
    void retainsLegacyReadButRejectsLegacyPreparation(int format){when(phamVi.version(17L)).thenReturn(new PhamViDtos.Version(format,"17",1,"all","A".repeat(43),List.of(),"now","301"));failure(()->service.doc(7),409,"LEGACY_ROUND_RECONCILIATION_REQUIRED");}
    @Test void rejectsMissingOptions(){detail=detail("draft",null,null);failure(()->service.doc(7),409,"LEGACY_ROUND_RECONCILIATION_REQUIRED");}
    @ParameterizedTest @ValueSource(strings={"RULE_OPTIONS_INVALID","LEGACY_RULE_REVIEW_REQUIRED"})
    void propagatesPolicyValidation(String code){doThrow(new HocBongFailure(409,code)).when(quyTac).kiemTraLuaChon(12,false,"KHONG_LOC");failure(()->service.doc(7),409,code);}
    @Test void preservesNotFound(){when(truyVan.detail(7)).thenThrow(new HocBongFailure(404,"NOT_FOUND"));failure(()->service.doc(7),404,"NOT_FOUND");}
    @Test void refusesCallsOutsideCallerTransaction(){TransactionSynchronizationManager.clear();assertThatThrownBy(()->service.doc(7)).isInstanceOf(IllegalStateException.class);verifyNoInteractions(repo,truyVan,quyTac,phamVi,guard);}
    void failure(Runnable work,int status,String code){assertThatThrownBy(work::run).isInstanceOfSatisfying(HocBongFailure.class,e->{assertThat(e.status()).isEqualTo(status);assertThat(e.code()).isEqualTo(code);});}
}
