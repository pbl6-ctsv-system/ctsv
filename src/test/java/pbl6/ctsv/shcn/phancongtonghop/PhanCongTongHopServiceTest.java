package pbl6.ctsv.shcn.phancongtonghop;

import java.util.List;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.shcn.phancongtonghop.dto.PhanCongTongHopDtos.*;
import pbl6.ctsv.shcn.phancongtonghop.service.PhanCongTongHopCoverage;
import static org.assertj.core.api.Assertions.*;

/** CV-01 acceptance cases: active classes, including remedial classes, determine coverage. */
class PhanCongTongHopServiceTest {
    final List<LopThamChieu> classes=List.of(new LopThamChieu("L1","Lớp 1","A","Khoa A"),
        new LopThamChieu("RL1","Lớp rèn luyện","A","Khoa A"),new LopThamChieu("L2","Lớp 2","B","Khoa B"));
    NguonKhoaDTO source(String faculty,String state){return new NguonKhoaDTO("1",faculty,"Khoa "+faculty,1,state,null,false);}
    DongTongHopLopDTO line(String faculty,String cls){return new DongTongHopLopDTO("1",faculty,"Khoa "+faculty,cls,cls,"GV1","Giảng viên thử",null);}
    @Test void missingFacultyAndRemedialClassBlockSubmission(){
        var result=PhanCongTongHopCoverage.tinh("2026-2027",classes,List.of(source("A","DA_GUI_CHUYEN_VIEN")),List.of(line("A","L1")));
        assertThat(result.tongSoKhoaCoLop()).isEqualTo(2);assertThat(result.tongSoLopToanTruong()).isEqualTo(3);
        assertThat(result.soLopDaPhanCong()).isEqualTo(1);assertThat(result.duDieuKienTrinh()).isFalse();
        assertThat(result.cacKhoa().getFirst().cacLopThieu()).containsExactly("RL1");
        assertThat(result.cacKhoa().getLast().cacLopThieu()).containsExactly("L2");
    }
    @Test void onlyActiveClassesCountAndZeroClassUnitsAreAbsent(){
        var result=PhanCongTongHopCoverage.tinh("Y",classes,List.of(source("A","DA_GUI_CHUYEN_VIEN"),source("B","DA_GUI_CHUYEN_VIEN")),
            List.of(line("A","L1"),line("A","RL1"),line("B","L2"),line("B","INACTIVE")));
        assertThat(result.soLopDaPhanCong()).isEqualTo(3);assertThat(result.duDieuKienTrinh()).isTrue();
    }
    @Test void replacedSourceNeverCountsAsSubmitted(){
        var result=PhanCongTongHopCoverage.tinh("Y",List.of(classes.getFirst()),List.of(source("A","DA_THAY_THE")),List.of(line("A","L1")));
        assertThat(result.duDieuKienTrinh()).isFalse();assertThat(result.soKhoaDaGui()).isZero();
    }
    @Test void assignmentFromWrongFacultyCannotCoverClass(){
        var result=PhanCongTongHopCoverage.tinh("Y",List.of(classes.getFirst()),List.of(source("A","DA_GUI_CHUYEN_VIEN")),List.of(line("B","L1")));
        assertThat(result.soLopDaPhanCong()).isZero();
    }
    @Test void emptySchoolIsNotReady(){assertThat(PhanCongTongHopCoverage.tinh("Y",List.of(),List.of(),List.of()).duDieuKienTrinh()).isFalse();}
}
