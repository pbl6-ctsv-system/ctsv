package pbl6.ctsv.shcn.baocaokhoa;

import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.shcn.baocaokhoa.dto.BaoCaoKhoaDtos.Permissions;
import pbl6.ctsv.shcn.baocaokhoa.signing.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class ShcnBaoCaoKhoaFileReadPolicyTest {
    final BaoCaoKhoaServiceTest f=new BaoCaoKhoaServiceTest();
    final BaoCaoKhoaSigningRepository repo=mock(BaoCaoKhoaSigningRepository.class);
    final ShcnBaoCaoKhoaFileReadPolicy policy=new ShcnBaoCaoKhoaFileReadPolicy(repo,f.repo,f.participants);
    @BeforeEach void setup(){f.setup();when(repo.ownsFile(80)).thenReturn(true);when(repo.fileLinks(80)).thenReturn(List.of(new BaoCaoKhoaSigningRepository.Link(90)));}
    @ParameterizedTest @ValueSource(strings={"DANG_SOAN","CHO_THU_KY_KHOA_KY","CHO_TRUONG_KHOA_KY","HOAN_TAT_DA_GUI_CTSV"})
    void BCK02_FILE_facultyReadsEveryState(String state){f.root=f.root(state);when(repo.facultyReader(f.who,5,"CNTT")).thenReturn(true);assertThat(policy.canRead(80,f.who)).isTrue();}
    @ParameterizedTest @ValueSource(strings={"DANG_SOAN","CHO_THU_KY_KHOA_KY","CHO_TRUONG_KHOA_KY"})
    void BCK02_FILE_specialistBeforeSubmissionIs404EvenForUploader(String state){f.root=f.root(state);when(f.repo.permissions(f.who)).thenReturn(new Permissions(true,false,true));denied();}
    @Test void BCK02_FILE_specialistReadsCompletedReport(){f.root=f.root("HOAN_TAT_DA_GUI_CTSV");when(f.repo.permissions(f.who)).thenReturn(new Permissions(true,false,true));assertThat(policy.canRead(80,f.who)).isTrue();}
    @Test void BCK02_FILE_crossFacultyCannotFallBackToUploader(){denied();}
    @Test void BCK02_FILE_foreignModuleIsIgnored(){assertThat(policy.canRead(81,f.who)).isFalse();verify(repo,never()).fileLinks(81);}
    @ParameterizedTest @ValueSource(strings={"DANG_SOAN","CHO_THU_KY_KHOA_KY"})
    void BCK4_headCannotDownloadAnUnpresentedPdfEvenIfItIsTheUploader(String state){f.reader(false);f.root=f.root(state);when(repo.facultyReader(f.who,5,"CNTT")).thenReturn(true);denied();}
    @ParameterizedTest @ValueSource(strings={"CHO_TRUONG_KHOA_KY","HOAN_TAT_DA_GUI_CTSV"})
    void BCK4_headDownloadsPresentedOrCompletedPdf(String state){f.reader(false);f.root=f.root(state);when(repo.facultyReader(f.who,5,"CNTT")).thenReturn(true);assertThat(policy.canRead(80,f.who)).isTrue();}
    void denied(){assertThatThrownBy(()->policy.canRead(80,f.who)).isInstanceOfSatisfying(FoundationAccess.Failure.class,e->{assertThat(e.status()).isEqualTo(404);assertThat(e.code()).isEqualTo("NOT_FOUND");});}
}
