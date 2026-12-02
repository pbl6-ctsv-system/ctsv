package pbl6.ctsv.hocbong.kkht.phamvi;

import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import pbl6.ctsv.foundation.api.NhomHocBongSource.*;
import pbl6.ctsv.hocbong.kkht.phamvi.mapper.NhomDanhMucMapper;
import static org.assertj.core.api.Assertions.*;

class NhomDanhMucMapperTest {
    final NhomDanhMucMapper mapper=new NhomDanhMucMapper();
    Nganh major(long id,boolean path){return new Nganh(id,"I"+id,"SYN internal",10L,"Q10","SYN national",100L,"K100","SYN faculty",path);}
    ChuongTrinh program(long id,long major,String year,String start){return new ChuongTrinh(id,major,"P"+id,"SYN programme","CN",year,21L,start,true);}
    DanhMuc data(List<KhoaHoc> cohorts,List<Nganh> majors,List<ChuongTrinh> programs){return new DanhMuc("A".repeat(43),"2510",cohorts,majors,programs);}
    @Test void groupUsesInternalMajorAndFullProgramSetMatchingTheCohortYear(){
        var result=mapper.map(data(List.of(new KhoaHoc(1,"K24","2024"),new KhoaHoc(2,"K25","2025")),List.of(major(20,true)),
            List.of(program(31,20,"2024","2410"),program(30,20,"2024","2420"),program(32,20,"2025","2510"))));
        assertThat(result).hasSize(2);assertThat(result).allMatch(i->i.selectable());
        var g=result.getFirst().group();assertThat(g.cohortId()).isEqualTo("1");assertThat(g.internalMajorId()).isEqualTo("20");
        assertThat(g.nationalMajorId()).isEqualTo("10");assertThat(g.facultyId()).isEqualTo("100");
        assertThat(g.programmes()).extracting(p->p.id()).containsExactly("30","31");
        assertThat(result.getLast().group().programmes()).extracting(p->p.id()).containsExactly("32");
    }
    @Test void programmeAfterExamPeriodIsExcludedBeforeItsInvalidYearCanDisableOtherGroups(){
        var result=mapper.map(data(List.of(new KhoaHoc(1,"K24","2024")),List.of(major(20,true)),
            List.of(program(30,20,"2024","2410"),program(31,20,null,"2520"))));
        assertThat(result).singleElement().satisfies(i->{assertThat(i.selectable()).isTrue();assertThat(i.group().programmes()).hasSize(1);});
    }
    @ParameterizedTest @NullAndEmptySource @ValueSource(strings={"24","2024.0","+2024","2024/2025"})
    void invalidCohortYearIsUnavailableRatherThanGuessed(String year){
        var result=mapper.map(data(List.of(new KhoaHoc(1,"K24",year)),List.of(major(20,true)),List.of(program(30,20,"2024","2410"))));
        assertThat(result).singleElement().satisfies(i->{assertThat(i.selectable()).isFalse();assertThat(i.unavailableReason()).isEqualTo("SCOPE_SOURCE_UNAVAILABLE");});
    }
    @Test void duplicateAdmissionYearDoesNotAssignTheSameProgrammesToTwoSelectableGroups(){
        var result=mapper.map(data(List.of(new KhoaHoc(1,"A","2024"),new KhoaHoc(2,"B","2024")),List.of(major(20,true)),List.of(program(30,20,"2024","2410"))));
        assertThat(result).hasSize(2).allMatch(i->!i.selectable());
    }
    @Test void missingYearDisablesAffectedMajorWithoutSilentlySelectingOnlyItsValidProgrammes(){
        var result=mapper.map(data(List.of(new KhoaHoc(1,"K24","2024")),List.of(major(20,true),major(21,true)),
            List.of(program(30,20,"2024","2410"),program(31,20,null,"2410"),program(32,21,"2024","2410"))));
        assertThat(result.getFirst().selectable()).isFalse();assertThat(result.getLast().selectable()).isTrue();
    }
    @Test void missingFacultyPathDoesNotDisableAnIndependentValidMajor(){
        var result=mapper.map(data(List.of(new KhoaHoc(1,"K24","2024")),List.of(major(20,false),major(21,true)),List.of(program(30,20,"2024","2410"),program(31,21,"2024","2410"))));
        assertThat(result.getFirst().selectable()).isFalse();assertThat(result.getLast().selectable()).isTrue();
    }
    @Test void whitespaceYearNormalizationDoesNotChangeIdsOrTreatCodesAsYears(){
        var result=mapper.map(data(List.of(new KhoaHoc(987,"K-MISMATCH"," 2024 ")),List.of(major(20,true)),List.of(program(30,20,"2024","2410"))));
        assertThat(result.getFirst().group().cohortId()).isEqualTo("987");assertThat(result.getFirst().group().admissionYear()).isEqualTo(2024);assertThat(result.getFirst().selectable()).isTrue();
    }
}
