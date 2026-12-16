package pbl6.ctsv.shcn.bienbanlop;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.*;
import java.util.*;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.shcn.bienbanlop.pdf.BienBanLopPdfGenerator;
import pbl6.ctsv.shcn.bienbanlop.dto.BienBanLopDtos.*;
import pbl6.ctsv.shcn.dotsinhhoat.dto.MauDtos.*;
import static org.assertj.core.api.Assertions.*;

class BienBanLopPdfGeneratorTest {
    static final ObjectMapper JSON=new ObjectMapper();
    static BienBanLopPdfGenerator.Spec spec(String text,List<KienNghiDTO> sv) {
        var facts=JSON.createObjectNode().put("tenKhoa","Công nghệ thông tin").put("tenHocKy","Học kỳ 1").put("namHoc","2026-2027")
            .put("tenGiaoVien","Nguyễn Văn Giáo").put("tenLop","22T1").put("maLop","22T1").put("ngayHop","2026-12-10")
            .put("tietDau",11).put("tietCuoi",12).put("hinhThuc","ONLINE").put("phongHienThi","Trực tuyến / Ms Teams");
        var content=JSON.createObjectNode();content.putObject("TRIEN_KHAI").put("NOI_DUNG",text);
        var section=new Muc("TRIEN_KHAI","Tình hình triển khai nội dung sinh hoạt lớp",1,"NOI_DUNG",true,List.of(new Truong("NOI_DUNG","Nội dung","VAN_BAN",true,"NGUOI_DUNG",null)),false);
        return new BienBanLopPdfGenerator.Spec(facts,new Template("1","Mẫu",List.of(section),HanhChinh.defaults()),40,38,2,content,sv,List.of(),Instant.parse("2026-12-14T18:00:00Z"));
    }
    @Test void vietnameseAttendanceDynamicRecommendationsAndExactlyTwoSignatureZones() throws Exception {
        byte[] bytes=new BienBanLopPdfGenerator().render(spec("Đã phổ biến nội dung sinh hoạt.",List.of(new KienNghiDTO("1","Bổ sung học liệu tiếng Việt."))));
        try(var doc=Loader.loadPDF(bytes)) {
            java.nio.file.Files.write(java.nio.file.Path.of("target/bb02-preview.pdf"),bytes);
            javax.imageio.ImageIO.write(new org.apache.pdfbox.rendering.PDFRenderer(doc).renderImageWithDPI(doc.getNumberOfPages()-1,110),"png",new java.io.File("target/bb02-preview.png"));
            String text=new PDFTextStripper().getText(doc);
            assertThat(text).contains("BM_CNL_01","ngày 15 tháng 12 năm 2026","Tổng số sinh viên: 40","Số sinh viên có mặt: 38", "Số sinh viên vắng: 2","Tiết 11 - 12 ngày 10/12/2026","Trực tuyến / Ms Teams","Đã phổ biến", "Bổ sung học liệu", "Không có.","LỚP TRƯỞNG","CHỦ NHIỆM LỚP");
            assertThat(text).doesNotContain("TRƯỞNG KHOA","link video");
            assertThat(text.split("LỚP TRƯỞNG",-1)).hasSize(2);
            assertThat(doc.getPage(0).getMediaBox().getWidth()).isCloseTo(595.276f,within(.1f));
        }
    }
    @Test void longContentWrapsAcrossPagesAndSignaturesStayOnLastPage() throws Exception {
        try(var doc=Loader.loadPDF(new BienBanLopPdfGenerator().render(spec("Nội dung trao đổi học tập. ".repeat(1400),List.of())))) {
            assertThat(doc.getNumberOfPages()).isGreaterThan(2);
            var stripper=new PDFTextStripper();stripper.setStartPage(doc.getNumberOfPages());
            assertThat(stripper.getText(doc)).contains("LỚP TRƯỞNG","CHỦ NHIỆM LỚP");
            for(int i=1;i<=doc.getNumberOfPages();i++){stripper.setStartPage(i);stripper.setEndPage(i);assertThat(stripper.getText(doc)).contains("BM_CNL_01");}
        }
    }
    static BienBanLopPdfGenerator.Spec withAdmin(BienBanLopPdfGenerator.Spec s,HanhChinh admin) {
        return new BienBanLopPdfGenerator.Spec(s.facts(),new Template("1","Mẫu",s.template().muc(),admin),s.total(),s.present(),s.absent(),s.content(),s.students(),s.teachers(),s.createdAt());
    }
    static String text(BienBanLopPdfGenerator.Spec s)throws Exception {
        try(var doc=Loader.loadPDF(new BienBanLopPdfGenerator().render(s))){return new PDFTextStripper().getText(doc);}
    }
    @Test void legacyFacultyCodeCannotChangeClassFormCode()throws Exception {
        var a=HanhChinh.defaults();var legacy=new HanhChinh("BM_CNL_02",a.tieuDe(),a.lanSinhHoat(),a.kinhGui(),a.canCuThongBao());
        assertThat(text(withAdmin(spec("Đã trao đổi",List.of()),legacy))).contains("BM_CNL_01").doesNotContain("BM_CNL_02");
        assertThat(BienBanLopPdfGenerator.VERSION).isEqualTo("bm-cnl-01-filled-v2");
    }
    @Test void blankMeetingNumberUsesContextFallbackButExplicitNumberWins()throws Exception {
        var s=spec("Đã trao đổi",List.of());s.facts().put("lanSinhHoatMacDinh","1");
        assertThat(text(s)).contains("Lần 1").doesNotContain("Lần ...");
        var a=HanhChinh.defaults();assertThat(text(withAdmin(s,new HanhChinh(a.maBieuMau(),a.tieuDe(),"Lần 3",a.kinhGui(),a.canCuThongBao())))).contains("Lần 3").doesNotContain("Lần 1");
    }
    @Test void semesterHeaderContainsTheAcademicYearOnlyOnce()throws Exception {
        var s=spec("Đã trao đổi",List.of());s.facts().put("tenHocKy","Học kỳ 1 năm học 2026-2027");
        String result=text(s);assertThat(result).contains("Học kỳ: 1", "Năm học 2026-2027");assertThat(result.split("2026-2027",-1)).hasSize(2);
    }
    @Test void abbreviatedFacultyPrefixIsRemovedAndVietnameseNameIsUppercase()throws Exception {
        var s=spec("Đã trao đổi",List.of());s.facts().put("tenKhoa","K. Công nghệ Thông tin");
        assertThat(text(s)).contains("KHOA CÔNG NGHỆ THÔNG TIN").doesNotContain("KHOA K.");
    }
    @Test void firstRecipientSharesGreetingBaselineAndUsesItalicType()throws Exception {
        try(var doc=Loader.loadPDF(new BienBanLopPdfGenerator().render(spec("Đã trao đổi",List.of())))) {
            var positions=new ArrayList<org.apache.pdfbox.text.TextPosition>();
            var stripper=new PDFTextStripper(){@Override protected void processTextPosition(org.apache.pdfbox.text.TextPosition p){positions.add(p);super.processTextPosition(p);}};
            stripper.getText(doc);String all=positions.stream().map(org.apache.pdfbox.text.TextPosition::getUnicode).collect(java.util.stream.Collectors.joining());
            int greeting=all.indexOf("Kính gửi:"),recipient=all.indexOf("- Ban Chủ nhiệm khoa");
            assertThat(greeting).isGreaterThanOrEqualTo(0);assertThat(recipient).isGreaterThan(greeting);
            assertThat(positions.get(greeting).getYDirAdj()).isCloseTo(positions.get(recipient).getYDirAdj(),within(.1f));
            assertThat(positions.get(recipient).getFont().getName()).containsIgnoringCase("Italic");
        }
    }
}
