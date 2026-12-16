package pbl6.ctsv.shcn.dotsinhhoat;
import java.util.*;
import org.junit.jupiter.api.*;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import pbl6.ctsv.shcn.dotsinhhoat.dto.MauDtos.*;
import pbl6.ctsv.shcn.dotsinhhoat.pdf.MauTemplatePdfGenerator;
import pbl6.ctsv.shcn.dotsinhhoat.validation.TemplateDictionary;
import static org.assertj.core.api.Assertions.*;
class MauTemplatePdfGeneratorTest {
 final MauTemplatePdfGenerator generator=new MauTemplatePdfGenerator();
 MauDTO template(HanhChinh admin,List<Muc> sections){return new MauDTO("1","7","AAAAAAAAAAE=",true,true,"Mẫu biên bản","NHAP",sections,TemplateDictionary.CATALOG,admin);}
 @Test void MAUPDF_01_standardClassBlankContainsEveryOfficialBlockOnOneA4Page()throws Exception{
  try(var pdf=Loader.loadPDF(generator.render(template(HanhChinh.defaults(),TemplateDictionary.defaults()),"2610","2026-2027"))){
   assertThat(pdf.getNumberOfPages()).isEqualTo(1);assertThat(pdf.getPage(0).getMediaBox().getWidth()).isEqualTo(PDRectangle.A4.getWidth());assertThat(pdf.getPage(0).getMediaBox().getHeight()).isEqualTo(PDRectangle.A4.getHeight());
   String text=new PDFTextStripper().getText(pdf).replaceAll("\\s+"," ");
   for(String expected:List.of("BM_CNL_01","TRƯỜNG ĐẠI HỌC BÁCH KHOA","CỘNG HÒA XÃ HỘI CHỦ NGHĨA VIỆT NAM","Độc lập - Tự do - Hạnh phúc","BÁO CÁO TÌNH HÌNH SINH HOẠT LỚP SINH VIÊN","Ban Chủ nhiệm khoa","Phòng Công tác Sinh viên","Họ và tên Chủ nhiệm lớp","Lớp sinh viên","Tổng số sinh viên","Số sinh viên có mặt","Số sinh viên vắng","Thời gian sinh hoạt","Địa điểm sinh hoạt","Kiến nghị, đề xuất của sinh viên","Kiến nghị, đề xuất của Giảng viên","LỚP TRƯỞNG","CHỦ NHIỆM LỚP","2610","2026-2027"))assertThat(text).contains(expected);
   assertThat(text).contains("Tình hình về kết quả học tập, rèn luyện và các hoạt động khác (nếu có)");
   assertThat(pdf.getSignatureDictionaries()).isEmpty();assertThat(text).doesNotContain("38","Giảng viên minh họa","TRƯỞNG KHOA");
  }
 }
 @Test void MAUPDF_02_unsavedAdministrativeValuesAppearInTheRenderedPdf()throws Exception{
  var admin=new HanhChinh("BM_CNL_01","BÁO CÁO KIỂM TRA BẢN NHÁP","Lần 4","Ban Chủ nhiệm khoa; Phòng Công tác Sinh viên.","123/TB-ĐHBK ngày 13/12/2026");
  var sections=TemplateDictionary.defaults().stream().map(s->"KET_QUA_HOC_TAP".equals(s.maMuc())?new Muc(s.maMuc(),"KẾT QUẢ ĐANG CHỈNH",s.thuTuHienThi(),s.loaiMuc(),s.batBuoc(),s.cauHinhTruong(),s.laMucHeThong()):s).toList();
  try(var pdf=Loader.loadPDF(generator.render(template(admin,sections),"Học kỳ 1 năm học 2026-2027","2026-2027"))){String text=new PDFTextStripper().getText(pdf).replaceAll("\\s+"," ");assertThat(text).contains(admin.tieuDe(),admin.lanSinhHoat(),admin.canCuThongBao(),"KẾT QUẢ ĐANG CHỈNH","Học kỳ: 1 Năm học 2026-2027").doesNotContain("Học kỳ: Học kỳ");assertThat(text.split("2026-2027",-1).length-1).isEqualTo(1);}
 }
 @Test void MAUPDF_03_customSectionsAndLongValuesWrapWithoutTruncating()throws Exception{
  var sections=new ArrayList<>(TemplateDictionary.defaults());for(int i=0;i<24;i++)sections.add(new Muc("CUSTOM_"+i,"Chuyên đề thử nghiệm "+i+" có nội dung dài cần xuống dòng khi xem trước biểu mẫu",i+6,"NOI_DUNG",false,List.of(new Truong("NOI_DUNG","Nội dung", "VAN_BAN",false,"NGUOI_NHAP",null)),false));
  var admin=new HanhChinh("BM_CNL_01","BÁO CÁO "+"THỬ NGHIỆM ".repeat(12),"Đợt đầu năm","Kính gửi "+"đơn vị tiếp nhận; ".repeat(15),"Căn cứ "+"văn bản dài có dấu; ".repeat(80));
  try(var pdf=Loader.loadPDF(generator.render(template(admin,sections),"2610","2026-2027"))){assertThat(pdf.getNumberOfPages()).isGreaterThan(1);String text=new PDFTextStripper().getText(pdf).replaceAll("\\s+"," ");assertThat(text).contains("Chuyên đề thử nghiệm 23","LỚP TRƯỞNG","CHỦ NHIỆM LỚP","31.1. Kiến nghị").doesNotContain("TRƯỞNG KHOA");
   // Repeated page headers can appear between the words of a paragraph spanning pages.
   String body=text.replace("BM_CNL_01","").replaceAll("\\s+"," ");assertThat(body.split("văn bản dài có dấu;",-1).length-1).isEqualTo(80);
  }
 }
 @Test void MAUPDF_04_facultySummaryUsesItsOwnLayout()throws Exception{
  var admin=new HanhChinh("BM_CNL_02","TIÊU ĐỀ RIÊNG CỦA LỚP","Lần 4","Ban Chủ nhiệm khoa; Đơn vị riêng.","Số 148/TB-ĐHBK");
  var sections=new ArrayList<>(TemplateDictionary.defaults());sections.add(new Muc("CUSTOM","MỤC RIÊNG CỦA LỚP",6,"NOI_DUNG",false,List.of(new Truong("ND","Nội dung","VAN_BAN",false,"NGUOI_NHAP",null)),false));
  try(var pdf=Loader.loadPDF(generator.render(template(admin,sections),"Học kỳ 1","2026-2027"))){
   assertThat(pdf.getNumberOfPages()).isEqualTo(2);String text=new PDFTextStripper().getText(pdf).replaceAll("\\s+"," ");
   assertThat(text).contains("BÁO CÁO TỔNG HỢP TÌNH HÌNH SINH HOẠT LỚP SINH VIÊN","Kính gửi: Phòng Công tác Sinh viên.","Giảng viên chủ nhiệm","Thời gian sinh hoạt","Tổng số SV","Số SV có mặt","Số SV vắng","Ghi chú","Tổng số lớp","NGƯỜI TỔNG HỢP","TRƯỞNG KHOA","Lần 4","theo thông báo số 148/TB-ĐHBK");
   for(String heading:List.of("1. Tình hình thực hiện nội dung sinh hoạt lớp theo thông báo:","2. Tổng hợp các ý kiến của sinh viên đối với Khoa:","3. Tổng hợp các ý kiến của sinh viên đối với Trường:","4. Tổng hợp các đề xuất, kiến nghị của GVCN đối với Khoa/Trường:","5. Tổng hợp các đề xuất, kiến nghị của Khoa đối với Trường:","6. Kết luận chung:"))assertThat(text).contains(heading);
   assertThat(text).doesNotContain("LỚP TRƯỞNG","TIÊU ĐỀ RIÊNG CỦA LỚP","Ban Chủ nhiệm khoa","MỤC RIÊNG CỦA LỚP","III.","số Số","số số");
   assertThat(text).contains("1 2 3 4 5 6 7 8 9 10 Tổng số lớp");
   var stripper=new PDFTextStripper();for(int page=1;page<=2;page++){stripper.setStartPage(page);stripper.setEndPage(page);assertThat(stripper.getText(pdf)).contains("BM_CNL_02");}
  }
 }
 @Test void MAUPDF_05_classReferencePrefixIsNormalizedWithoutChangingUserText()throws Exception{
  var admin=new HanhChinh("BM_CNL_01",HanhChinh.defaults().tieuDe(),"1",HanhChinh.defaults().kinhGui(),"sỐ 148/TB-ĐHBK ngày 13/01/2026");
  try(var pdf=Loader.loadPDF(generator.render(template(admin,TemplateDictionary.defaults()),"Học kỳ 1","2026-2027"))){assertThat(new PDFTextStripper().getText(pdf).replaceAll("\\s+"," ")).contains("theo thông báo số 148/TB-ĐHBK").doesNotContain("số sỐ");}assertThat(admin.canCuThongBao()).startsWith("sỐ ");
 }
 @Test void MAUPDF_06_longFacultyReferenceKeepsTheTenRowTableTogether()throws Exception{
  var admin=new HanhChinh("BM_CNL_02","Ignored","1","Ignored","căn cứ văn bản dài; ".repeat(65));
  try(var pdf=Loader.loadPDF(generator.render(template(admin,TemplateDictionary.defaults()),"Học kỳ 1","2026-2027"))){
   var reader=new PDFTextStripper();boolean found=false;for(int page=1;page<=pdf.getNumberOfPages();page++){reader.setStartPage(page);reader.setEndPage(page);String text=reader.getText(pdf).replaceAll("\\s+"," ");if(text.contains("I. Thông tin chung")){found=true;assertThat(text).contains("TT Lớp","1 2 3 4 5 6 7 8 9 10 Tổng số lớp");}}assertThat(found).isTrue();
  }
 }
 @Test void MAUPDF_07_totalClassLineHasVisibleSpaceBelowTable()throws Exception{
  try(var pdf=Loader.loadPDF(generator.render(template(HanhChinh.defaults(),TemplateDictionary.defaults()),"Học kỳ 1","2026-2027","BM_CNL_02"))){
   final float[] positions={-1,-1};var reader=new PDFTextStripper(){@Override protected void writeString(String text,List<org.apache.pdfbox.text.TextPosition> glyphs)throws java.io.IOException{if(text.strip().equals("10"))positions[0]=glyphs.getFirst().getYDirAdj();if(text.startsWith("Tổng số lớp:"))positions[1]=glyphs.getFirst().getYDirAdj();super.writeString(text,glyphs);}};reader.setEndPage(1);reader.getText(pdf);
   assertThat(positions[0]).isPositive();assertThat(positions[1]-positions[0]).isBetween(21f,28f);
  }
 }
}
