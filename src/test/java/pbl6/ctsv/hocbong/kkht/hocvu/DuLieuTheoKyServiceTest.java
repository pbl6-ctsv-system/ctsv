package pbl6.ctsv.hocbong.kkht.hocvu;

import java.math.BigDecimal;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.hocbong.api.*;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.dotxet.dto.*;
import pbl6.ctsv.hocbong.kkht.hocky.dto.HocKyHeThongDtos;
import pbl6.ctsv.hocbong.kkht.hocvu.service.DuLieuTheoKyService;
import pbl6.ctsv.hocbong.kkht.phamvi.dto.PhamViNhomDtos.*;
import pbl6.ctsv.hocbong.kkht.phamvi.service.PhamViNhomService;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

public class DuLieuTheoKyServiceTest {
    final NguCanhNhomDotXetAccess contexts=mock(NguCanhNhomDotXetAccess.class);final HocVuHocBongTheoKySource source=mock(HocVuHocBongTheoKySource.class);
    final QuyTacApDungAccess policy=mock(QuyTacApDungAccess.class);final PhamViNhomService catalogue=mock(PhamViNhomService.class);
    final DuLieuTheoKyService service=new DuLieuTheoKyService(contexts,source,policy,catalogue);
    final Nhom group=new Nhom("1","K24",2024,"2","F","SYN","3","Q","SYN","4","SYN",1,1,false,false,List.of(new ChuongTrinh("10","A","SYN","CN","21","2410"),new ChuongTrinh("11","B","SYN","KS","21","2410")));
    public static ChuanBiNhomDtos.NguCanh context(Nhom g){var scope=new PhamVi("31",1,"groups","A".repeat(43),"B".repeat(43),List.of(g));
        var round=new DotXetNhomDtos.DotXet("7","GROUPED",new HocKyHeThongDtos.HocKy("21","2510","SYN","2025-2026",1,null,null,true,null),1,"SYN","draft","301","12",true,"KHONG_LOC",1,scope);
        return new ChuanBiNhomDtos.NguCanh(round,"\"tag\"",scope);}
    @BeforeEach void setup(){TransactionSynchronizationManager.setActualTransactionActive(true);when(contexts.yeuCauHienHanh(7,"\"tag\"")).thenReturn(context(group));
        when(catalogue.khaDung(21,7L)).thenReturn(new PhamViNhomService.DanhMuc("A".repeat(43),List.of(new LuaChon(group,true,null))));
        when(policy.chup(12)).thenReturn(new QuyTacApDungAccess.BanChup("{}",Set.of("COURSE_FINAL_GRADE_MIN")));
    }
    @AfterEach void cleanup(){TransactionSynchronizationManager.clear();}
    HocVuHocBongTheoKySource.DuLieu data(boolean fee,BigDecimal average){
        return new HocVuHocBongTheoKySource.DuLieu(21,"A".repeat(43),List.of(),List.of(new HocVuHocBongTheoKySource.SinhVien(100,"SYN100","SYN",true,null)),
            List.of(new HocVuHocBongSource.ChuongTrinh(10,3L,"CN"),new HocVuHocBongSource.ChuongTrinh(11,3L,"KS")),
            List.of(new HocVuHocBongTheoKySource.HocVu(new HocVuHocBongSource.HocVu(50,100,10L,average,null,null,null),null)),
            fee?List.of(new HocVuHocBongTheoKySource.HocPhi(80,100,new BigDecimal("12000000.1234567890"),null)):List.of(),List.of());
    }
    @Test void nullAverageSkipsConditionalFactsAndIncludesFullTuitionWithoutProgressOrInputWrites(){
        when(source.doc(21,List.of(10L,11L))).thenReturn(data(true,null));var value=service.doc(7,"\"tag\"",new int[]{0,20},null);
        assertThat(value.canUseData()).isTrue();assertThat(value.studentCount()).isEqualTo(1);assertThat(value.notAssessedCount()).isEqualTo(1);
        assertThat(value.tuitionTotal()).isEqualTo("12000000.123456789");assertThat(value.students()).singleElement().satisfies(s->{assertThat(s.academicAverage()).isNull();assertThat(s.notAssessedReason()).isEqualTo(DuLieuTheoKyService.KHONG_XET);assertThat(s.groupId()).isEqualTo("4");});
    }
    @Test void missingTuitionDoesNotBlockReadinessAndContributesZeroWithoutInventingARow(){when(source.doc(21,List.of(10L,11L))).thenReturn(data(false,null));
        var value=service.doc(7,"\"tag\"",new int[]{0,20},null);assertThat(value.canUseData()).isTrue();assertThat(value.tuitionTotal()).isEqualTo("0");assertThat(value.errors()).isEmpty();assertThat(value.students()).singleElement().satisfies(s->assertThat(s.tuition()).isNull());}
    @Test void enabledConditionalFactsBlockButDoNotSilentlyRemoveStudentOrTheirTuition(){when(source.doc(21,List.of(10L,11L))).thenReturn(data(true,BigDecimal.TEN));
        var value=service.doc(7,"\"tag\"",new int[]{0,20},null);assertThat(value.canUseData()).isFalse();assertThat(value.errors()).extracting(e->e.field()).contains("graduationEligible","conductScore","courses");assertThat(value.students()).hasSize(1);assertThat(value.tuitionTotal()).isEqualTo("12000000.123456789");}
    @Test void staleContextPrecedesCatalogueAndFacts(){when(contexts.yeuCauHienHanh(7,"\"old\"")).thenThrow(new HocBongFailure(412,"VERSION_CONFLICT"));assertThatThrownBy(()->service.doc(7,"\"old\"",new int[]{0,20},null)).hasMessage("VERSION_CONFLICT");verifyNoInteractions(source,catalogue);}
    @Test void lostGroupMemberIsNotSilentlyAcceptedAsASubset(){when(catalogue.khaDung(21,7L)).thenReturn(new PhamViNhomService.DanhMuc("A".repeat(43),List.of()));assertThatThrownBy(()->service.doc(7,"\"tag\"",new int[]{0,20},null)).hasMessage("SCOPE_SOURCE_CHANGED");verifyNoInteractions(source);}
    @Test void paginationAndNotAssessedFilterDoNotChangeGlobalValidationOrTuition(){when(source.doc(21,List.of(10L,11L))).thenReturn(data(true,null));var value=service.doc(7,"\"tag\"",new int[]{1,1},true);assertThat(value.students()).isEmpty();assertThat(value.totalElements()).isEqualTo(1);assertThat(value.notAssessedCount()).isEqualTo(1);assertThat(value.tuitionTotal()).isEqualTo("12000000.123456789");}
    @Test void callerTransactionIsMandatory(){TransactionSynchronizationManager.setActualTransactionActive(false);assertThatThrownBy(()->service.doc(7,"\"tag\"",new int[]{0,20},null)).isInstanceOf(IllegalStateException.class);verifyNoInteractions(contexts,source);}
    @Test void internalMajorHierarchyDoesNotRequireTheOptionalDirectNationalFkOnProgramme(){
        var d=data(true,null);when(source.doc(21,List.of(10L,11L))).thenReturn(new HocVuHocBongTheoKySource.DuLieu(d.hocKyId(),d.phienDuLieu(),d.thanhVien(),d.sinhVien(),
            List.of(new HocVuHocBongSource.ChuongTrinh(10,null,"CN"),new HocVuHocBongSource.ChuongTrinh(11,999L,"KS")),d.hocVu(),d.hocPhi(),d.diemHocPhan()));
        assertThat(service.doc(7,"\"tag\"",new int[]{0,20},null).canUseData()).isTrue();
    }
}
