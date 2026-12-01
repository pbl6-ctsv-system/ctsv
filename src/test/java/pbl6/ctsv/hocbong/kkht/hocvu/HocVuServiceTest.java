package pbl6.ctsv.hocbong.kkht.hocvu;

import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.foundation.api.HocVuHocBongSource;
import pbl6.ctsv.hocbong.api.NguCanhChuanBiDotXetAccess;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.dotxet.dto.*;
import pbl6.ctsv.hocbong.kkht.hocky.dto.HocKyDtos;
import pbl6.ctsv.hocbong.kkht.phamvi.dto.PhamViDtos;
import pbl6.ctsv.hocbong.kkht.hocvu.service.HocVuService;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** HB041 consumer contract with actual DTOs and public boundary mocks; not SQL/engine evidence. */
class HocVuServiceTest {
    final NguCanhChuanBiDotXetAccess context=mock(NguCanhChuanBiDotXetAccess.class);
    final HocVuHocBongSource source=mock(HocVuHocBongSource.class);
    final HocVuService service=new HocVuService(context,source);
    final String revision="A".repeat(43),tag="\"tag\"";
    final List<HocVuHocBongSource.SinhVien> students=new ArrayList<>();
    @BeforeEach void fixture(){
        TransactionSynchronizationManager.setActualTransactionActive(true);
        students.add(new HocVuHocBongSource.SinhVien(1,"SYN","SV",30,20L,null,null));
        when(context.yeuCauHienHanh(7,tag)).thenReturn(saved(false,"KHONG_LOC"));
        when(source.doc(21,List.of(30L))).thenAnswer(c->data(21,revision,students,List.of()));
    }
    @AfterEach void clear(){TransactionSynchronizationManager.clear();}
    ChuanBiDotXetDtos.NguCanh saved(boolean graduation,String type){
        var root=new DotXetDtos.ChiTietDotXet("7","21",1,"SYN","draft","301",new HocKyDtos.HocKyDto("10","2025-2026",1,"2025-09-01",null,"draft"),null,null,null,"12",graduation,type,1);
        var scope=new PhamViDtos.ProgramVersion(3,"17",1,"groups",revision,revision,List.of(new PhamViDtos.ProgramGroup("20","N","Ngành","30","P","CTĐT",null,"21","2510",1)),"2026-12-01T00:00Z","301");
        return new ChuanBiDotXetDtos.NguCanh(root,tag,scope);
    }
    HocVuHocBongSource.DuLieu data(long semester,String member,List<HocVuHocBongSource.SinhVien> sv,List<HocVuHocBongSource.HocVu> academic){
        return new HocVuHocBongSource.DuLieu(semester,member,revision,List.of(new HocVuHocBongSource.ChuongTrinh(30,20L,"CN")),sv,academic,List.of());
    }
    @ParameterizedTest @ValueSource(strings={"false:CN","false:KS","false:KHONG_LOC","true:CN","true:KS","true:KHONG_LOC"})
    void readsAcademicSourceWithoutFutureGraduationTableOrConditionEvaluation(String choice){
        var fields=choice.split(":");when(context.yeuCauHienHanh(7,tag)).thenReturn(saved(Boolean.parseBoolean(fields[0]),fields[1]));
        var result=service.doc(7,tag);assertThat(result.duLieu().sinhVien()).hasSize(1);assertThat(result.duLieu().hocVu()).isEmpty();
        var order=inOrder(context,source);order.verify(context).yeuCauHienHanh(7,tag);order.verify(source).doc(21,List.of(30L));
    }
    @Test void missingAverageDoesNotRemoveStudentOrInventEligibility(){
        when(source.doc(21,List.of(30L))).thenReturn(data(21,revision,students,List.of(new HocVuHocBongSource.HocVu(11,1,30L,null,null,null,null))));
        var result=service.doc(7,tag);assertThat(result.duLieu().sinhVien()).hasSize(1);assertThat(result.duLieu().hocVu().getFirst().diemTrungBinhHocBong()).isNull();
    }
    @Test void propagatesOldContextFailureBeforeReadingSource(){when(context.yeuCauHienHanh(7,tag)).thenThrow(new HocBongFailure(412,"VERSION_CONFLICT"));failure(412,"VERSION_CONFLICT");verifyNoInteractions(source);}
    @Test void refusesChangedMembership(){when(source.doc(21,List.of(30L))).thenReturn(data(21,"B".repeat(43),students,List.of()));failure(409,"SCOPE_SOURCE_CHANGED");}
    @Test void refusesChangedMajor(){students.set(0,new HocVuHocBongSource.SinhVien(1,"SYN","SV",30,99L,null,null));failure(409,"SCOPE_SOURCE_CHANGED");}
    @Test void refusesMajorChangeForSelectedProgrammeWithoutStudents(){
        var original=saved(false,"KHONG_LOC");var a=original.phamVi();var groups=new ArrayList<>(a.groups());
        groups.add(new PhamViDtos.ProgramGroup("20","N","Ngành","31","B","CTĐT rỗng",null,"21","2510",0));
        when(context.yeuCauHienHanh(7,tag)).thenReturn(new ChuanBiDotXetDtos.NguCanh(original.dotXet(),tag,
            new PhamViDtos.ProgramVersion(3,a.id(),a.revision(),a.mode(),a.catalogRevision(),a.membershipRevision(),groups,a.createdAt(),a.createdBy())));
        when(source.doc(21,List.of(30L,31L))).thenReturn(new HocVuHocBongSource.DuLieu(21,revision,revision,
            List.of(new HocVuHocBongSource.ChuongTrinh(30,20L,"CN"),new HocVuHocBongSource.ChuongTrinh(31,99L,"KS")),students,List.of(),List.of()));
        failure(409,"SCOPE_SOURCE_CHANGED");
    }
    @Test void refusesStudentOutsideSelectedProgrammes(){students.add(new HocVuHocBongSource.SinhVien(2,"SYN2","SV2",31,20L,null,null));failure(503,"DEPENDENCY_UNAVAILABLE");}
    @Test void refusesDuplicateStudent(){students.add(students.getFirst());failure(503,"DEPENDENCY_UNAVAILABLE");}
    @Test void refusesSilentRosterOmission(){students.clear();failure(503,"DEPENDENCY_UNAVAILABLE");}
    @Test void refusesAcademicRecordOutsideRoster(){when(source.doc(21,List.of(30L))).thenReturn(data(21,revision,students,List.of(new HocVuHocBongSource.HocVu(11,2,30L,null,null,null,null))));failure(503,"DEPENDENCY_UNAVAILABLE");}
    @Test void refusesWrongSemester(){when(source.doc(21,List.of(30L))).thenReturn(data(22,revision,students,List.of()));failure(503,"DEPENDENCY_UNAVAILABLE");}
    @Test void refusesAbsentProviderResult(){when(source.doc(21,List.of(30L))).thenReturn(null);failure(503,"DEPENDENCY_UNAVAILABLE");}
    @Test void requiresCallerTransaction(){TransactionSynchronizationManager.clear();assertThatThrownBy(()->service.doc(7,tag)).isInstanceOf(IllegalStateException.class);verifyNoInteractions(context,source);}
    void failure(int status,String code){assertThatThrownBy(()->service.doc(7,tag)).isInstanceOfSatisfying(HocBongFailure.class,e->{assertThat(e.status()).isEqualTo(status);assertThat(e.code()).isEqualTo(code);});}
}
