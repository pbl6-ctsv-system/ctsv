package pbl6.ctsv.shcn.bienbanlop;

import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.shcn.bienbanlop.signing.*;
import pbl6.ctsv.shcn.xemlich.dto.XemLichDtos.Grants;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class ShcnBienBanFileReadPolicyTest {
    final BienBanLopServiceTest f=new BienBanLopServiceTest();final BienBanSigningRepository repo=mock(BienBanSigningRepository.class);
    ShcnBienBanFileReadPolicy policy;
    @BeforeEach void setup(){f.setup();policy=new ShcnBienBanFileReadPolicy(repo,f.repo,f.participants,new BienBanSigningAccess(f.roles,f.participants));when(repo.ownsFile(anyLong())).thenReturn(true);when(repo.fileLinks(anyLong())).thenReturn(List.of(new BienBanSigningRepository.Link(90,1)));}
    @ParameterizedTest @ValueSource(longs={80,81,82}) void presidentReadsOriginalStepAndFinal(long file){assertThat(policy.canRead(file,f.student)).isTrue();}
    @Test void ownFilesDenyWith404InsteadOfFallingBackToUploader(){f.c=f.context("DA_PHAT_HANH","OTHER","CNTT","A");assertThatThrownBy(()->policy.canRead(80,f.student)).isInstanceOfSatisfying(FoundationAccess.Failure.class,e->assertThat(e.status()).isEqualTo(404));}
    @Test void handoverAndOldTeachersCanRead(){f.teacher("B",Set.of("L1"));assertThat(policy.canRead(81,f.staff)).isTrue();f.teacher("A",Set.of());assertThat(policy.canRead(82,f.staff)).isTrue();}
    @Test void otherTeacherCannotRead(){f.teacher("B",Set.of("L2"));assertThatThrownBy(()->policy.canRead(80,f.staff)).isInstanceOf(FoundationAccess.Failure.class);}
    @Test void sameFacultySecretaryCanReadButDifferentFacultyCannot(){when(f.participants.permissions(f.staff)).thenReturn(new Grants(Set.of(),Set.of("shcn.bienBanLop.read"),false,false));when(f.participants.secretaryMinutesScopes(f.staff)).thenReturn(Set.of("CNTT"));assertThat(policy.canRead(80,f.staff)).isTrue();when(f.participants.secretaryMinutesScopes(f.staff)).thenReturn(Set.of("OTHER"));assertThatThrownBy(()->policy.canRead(80,f.staff)).isInstanceOf(FoundationAccess.Failure.class);}
    @Test void unrelatedFileIsLeftToItsOwningPolicy(){when(repo.ownsFile(99)).thenReturn(false);assertThat(policy.canRead(99,f.student)).isFalse();}
    @Test void unlinkedOwnedFileDoesNotFallBack(){when(repo.fileLinks(80)).thenReturn(List.of());assertThatThrownBy(()->policy.canRead(80,f.student)).isInstanceOf(FoundationAccess.Failure.class);}
    @Test void BCK4_pureHeadCannotReadClassPdfEvenIfItWasUploadedByTheSameAccount(){
        when(f.participants.permissions(f.staff)).thenReturn(new Grants(Set.of(),Set.of(),false,false));
        when(f.roles.resolveFacultyRoleScopes(31,"shcn.bienBanLop.read")).thenReturn(Set.of("CNTT"));
        assertThatThrownBy(()->policy.canRead(80,f.staff)).isInstanceOfSatisfying(FoundationAccess.Failure.class,e->{assertThat(e.status()).isEqualTo(403);assertThat(e.code()).isEqualTo("FORBIDDEN");});
    }
    @Test void OWNER16_legacySpecialistSchoolFlagDoesNotExposeAnyClassPdf(){
        when(f.participants.permissions(f.staff)).thenReturn(new Grants(Set.of("shcn.bienBanLop.read"),Set.of(),false,true));
        assertThatThrownBy(()->policy.canRead(80,f.staff)).isInstanceOfSatisfying(FoundationAccess.Failure.class,e->assertThat(e.status()).isEqualTo(404));
    }
}
