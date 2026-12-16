package pbl6.ctsv.shcn.baocaokhoa;

import java.time.*;
import java.util.*;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import pbl6.ctsv.shcn.baocaokhoa.dto.BaoCaoKhoaDtos.Context;
import pbl6.ctsv.shcn.baocaokhoa.dto.BaoCaoKhoaDtos.MucIi;
import pbl6.ctsv.shcn.baocaokhoa.pdf.BaoCaoKhoaPdfGenerator;
import static org.assertj.core.api.Assertions.*;

class BaoCaoKhoaPdfGeneratorTest {
    BaoCaoKhoaPdfGenerator.Spec spec(int count,String longText) {
        var f=new BaoCaoKhoaServiceTest();f.setup();
        var sources=new ArrayList<pbl6.ctsv.shcn.baocaokhoa.service.BaoCaoKhoaSnapshot.Source>();
        for(int i=1;i<=count;i++)sources.add(f.source(i,"HOAN_TAT"));
        return new BaoCaoKhoaPdfGenerator.Spec(f.c,f.snapshot.build("2","số 42/TB-ĐHBK ngày 01/12/2026",sources),
            new MucIi(longText,null,"",null,"   ","Kết luận tổng hợp"),Instant.parse("2026-12-15T18:30:00Z"));
    }
    @Test void BCK02_PDF_01_singleA4DocumentWithEightColumnsSixSectionsAndTwoSignatures() throws Exception {
        byte[] bytes=new BaoCaoKhoaPdfGenerator().render(spec(2,"Đã thực hiện đầy đủ"));
        try(var pdf=Loader.loadPDF(bytes)) {
            java.nio.file.Files.write(java.nio.file.Path.of("target/shcn-bck02-sample.pdf"),bytes);
            javax.imageio.ImageIO.write(new org.apache.pdfbox.rendering.PDFRenderer(pdf).renderImageWithDPI(0,110),"png",new java.io.File("target/shcn-bck02-sample.png"));
            assertThat(pdf.getNumberOfPages()).isEqualTo(1);
            assertThat(pdf.getPage(0).getMediaBox().getWidth()).isEqualTo(PDRectangle.A4.getWidth());
            String text=new PDFTextStripper().getText(pdf).replaceAll("\\s+"," ");
            assertThat(text).contains("BM_CNL_02","BÁO CÁO TỔNG HỢP TÌNH HÌNH","SINH HOẠT LỚP SINH VIÊN",
                "ngày 16 tháng 12 năm 2026","Phòng Công tác Sinh viên.","42/TB-ĐHBK","Tổng số lớp: 2",
                "F101","Trực tuyến / Ms Teams","Thầy đã ký 1","Kết luận tổng hợp","NGƯỜI TỔNG HỢP","TRƯỞNG KHOA");
            assertThat(text).doesNotContain("HS-1","duocChonGuiCtsv","duoc_chon_gui_ctsv");
            assertThat(text.split("Không có\\.",-1)).hasSize(5);
            assertThat(pdf.getSignatureDictionaries()).isEmpty();
        }
    }
    @Test void BCK02_PDF_02_longTableRepeatsHeadersAndLongSectionsPaginate() throws Exception {
        try(var pdf=Loader.loadPDF(new BaoCaoKhoaPdfGenerator().render(spec(95,"Nội dung dài cần ngắt trang. ".repeat(500))))) {
            assertThat(pdf.getNumberOfPages()).isGreaterThan(4);
            var stripper=new PDFTextStripper();int tables=0;
            for(int i=1;i<=pdf.getNumberOfPages();i++) {
                stripper.setStartPage(i);stripper.setEndPage(i);String page=stripper.getText(pdf).replaceAll("\\s+"," ");
                assertThat(page).contains("BM_CNL_02");
                if(page.contains("TT")) { tables++;assertThat(page).contains("Giảng viên","Tổng số","Ghi chú"); }
                if(i==pdf.getNumberOfPages())assertThat(page).contains("NGƯỜI TỔNG HỢP","TRƯỞNG KHOA");
            }
            assertThat(tables).isGreaterThan(1);
        }
    }
    @ParameterizedTest @ValueSource(strings={"", "  ", "5"})
    void BCK_UPDATE_oldSummaryUsesRoundOrdinalAndKeepsConfiguredNumber(String number)throws Exception {
        var base=spec(1,"Đã thực hiện");var summary=base.summary().put("lanSinhHoat",number);
        try(var pdf=Loader.loadPDF(new BaoCaoKhoaPdfGenerator().render(new BaoCaoKhoaPdfGenerator.Spec(base.context(),summary,base.content(),base.createdAt())))){
            assertThat(new PDFTextStripper().getText(pdf).replaceAll("\\s+"," ")).contains("Lần "+(number.isBlank()?"3":"5")+", Học kỳ:");
        }
        assertThat(summary.path("lanSinhHoat").asText()).isEqualTo(number);
    }
    @ParameterizedTest @ValueSource(strings={"Khoa Công nghệ thông tin", "K. Công nghệ thông tin", "KHOA Công nghệ thông tin"})
    void BCK_UPDATE_vietnameseFacultyPrefixAndAcademicYearAppearOnceInHeader(String faculty)throws Exception {
        var base=spec(1,"Đã thực hiện");var c=base.context();
        var context=new Context(c.dotId(),c.trangThaiDot(),c.tenDot(),c.maHocKy(),"Học kỳ 1 năm học 2026-2027",c.namHoc(),c.maKhoa(),faculty,3);
        try(var pdf=Loader.loadPDF(new BaoCaoKhoaPdfGenerator().render(new BaoCaoKhoaPdfGenerator.Spec(context,base.summary(),base.content(),base.createdAt())))){
            String text=new PDFTextStripper().getText(pdf).replaceAll("\\s+"," ");
            assertThat(text).contains("KHOA CÔNG NGHỆ THÔNG TIN","Lần 2, Học kỳ: 1, Năm học 2026-2027");
            assertThat(text.split("2026-2027",-1)).hasSize(2);assertThat(text).doesNotContain("KHOA KHOA","KHOA K.");
        }
    }
    @Test void BCK_UPDATE_missingOrdinalStillPrintsMeetingOne()throws Exception {
        var base=spec(1,"Đã thực hiện");var c=base.context();
        var context=new Context(c.dotId(),c.trangThaiDot(),c.tenDot(),c.maHocKy(),c.tenHocKy(),c.namHoc(),c.maKhoa(),c.tenKhoa(),0);
        var summary=base.summary();summary.remove("lanSinhHoat");
        try(var pdf=Loader.loadPDF(new BaoCaoKhoaPdfGenerator().render(new BaoCaoKhoaPdfGenerator.Spec(context,summary,base.content(),base.createdAt())))){
            assertThat(new PDFTextStripper().getText(pdf).replaceAll("\\s+"," ")).contains("Lần 1, Học kỳ:");
        }
    }
}
