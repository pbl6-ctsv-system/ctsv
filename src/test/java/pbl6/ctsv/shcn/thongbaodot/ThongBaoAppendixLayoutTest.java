package pbl6.ctsv.shcn.thongbaodot;

import java.io.*;
import java.util.*;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.text.*;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.shcn.thongbaodot.dto.ThongBaoDotDtos.*;
import pbl6.ctsv.shcn.thongbaodot.pdf.PhuLucLichPdfGenerator;
import static org.assertj.core.api.Assertions.*;

/** Updated SHCN-CV-08 §6: portrait DUT administrative appendix, contiguous table and publication labels. */
class ThongBaoAppendixLayoutTest {
 static ScheduleRow row(String faculty,String facultyName,String cls,String teacher,String mode,boolean outside){return new ScheduleRow(faculty,facultyName,cls,cls,"GV",teacher,mode,java.time.LocalDate.of(2026,12,14),11,12,"F101","DA_XEP_LICH",outside);}
 @Test void CV08_REV_PDF_01_portraitAdministrativeHeaderMergedFacultyRowsAndPublicLabels()throws Exception{
  var rows=List.of(row("MA_KHOA_B","Khoa Điện tử","L02","Trần Văn Hai","OFFLINE",true),row("MA_KHOA_A","Khoa Công nghệ thông tin","L01","Nguyễn Văn Một","ONLINE",true));
  try(var d=Loader.loadPDF(new PhuLucLichPdfGenerator().render(ThongBaoPdfMergerTest.spec(rows)))){
   assertThat(d.getPage(0).getMediaBox().getWidth()).isEqualTo(PDRectangle.A4.getWidth());assertThat(d.getPage(0).getMediaBox().getHeight()).isEqualTo(PDRectangle.A4.getHeight());
   String text=new PDFTextStripper().getText(d).replaceAll("\\s+"," ");
   assertThat(text).contains("ĐẠI HỌC ĐÀ NẴNG","TRƯỜNG ĐẠI HỌC BÁCH KHOA","CỘNG HÒA XÃ HỘI CHỦ NGHĨA VIỆT NAM","Độc lập - Tự do - Hạnh phúc","LỊCH SINH HOẠT LỚP CHỦ NHIỆM","Kèm theo thông báo số ....../TB-ĐHBK","I. Khoa Công nghệ thông tin","II. Khoa Điện tử","11-12","Ms Teams","Online");
   assertThat(text).doesNotContain("MA_KHOA_A","MA_KHOA_B","Ngoài tiết ưu tiên","Trực tuyến / Ms Teams");
  }
 }
 record Box(float x,float y,float width,float height){float center(){return x+width/2;}}
 static Map<String,Box> boxes(byte[] bytes,String...tokens)throws Exception{
  var result=new HashMap<String,Box>();try(var doc=Loader.loadPDF(bytes)){var s=new PDFTextStripper(){@Override protected void writeString(String text,List<TextPosition> positions)throws IOException{
   var chars=new ArrayList<TextPosition>();var raw=new StringBuilder();for(var p:positions){raw.append(p.getUnicode());for(int i=0;i<p.getUnicode().length();i++)chars.add(p);}
   for(String token:tokens){int start=raw.indexOf(token);if(start>=0){var first=chars.get(start);if(token.equals("1")&&(!result.containsKey("TT")||first.getYDirAdj()<=result.get("TT").y()))continue;var last=chars.get(start+token.length()-1);result.putIfAbsent(token,new Box(first.getXDirAdj(),first.getYDirAdj(),last.getXDirAdj()+last.getWidthDirAdj()-first.getXDirAdj(),first.getHeightDir()));}}
   super.writeString(text,positions);
  }};s.setSortByPosition(true);s.getText(doc);}return result;
 }
 @Test void CV08_REV_PDF_02_centeredNumericRoomAndNoteCellsAndLeftAlignedClassTeacher()throws Exception{
  var rows=List.of(row("A","Khoa A","L01","Nguyễn Văn Một","ONLINE",false),row("A","Khoa A","CLASS_LONG","Trần Hai","OFFLINE",false));
  var bytes=new PhuLucLichPdfGenerator().render(ThongBaoPdfMergerTest.spec(rows));var positions=boxes(bytes,"TT","1","Tiết","11-12","Ngày","14/12/2026","Phòng","Ms Teams","Ghi chú","Online","L01","CLASS_LONG","Nguyễn Văn Một","Trần Hai");
  for(var pair:List.of(List.of("TT","1"),List.of("Tiết","11-12"),List.of("Ngày","14/12/2026"),List.of("Phòng","Ms Teams"),List.of("Ghi chú","Online"))){assertThat(positions).containsKeys(pair.get(0),pair.get(1));assertThat(positions.get(pair.get(0)).center()).isCloseTo(positions.get(pair.get(1)).center(),within(.8f));}
  assertThat(positions.get("L01").x()).isCloseTo(positions.get("CLASS_LONG").x(),within(.1f));assertThat(positions.get("Nguyễn Văn Một").x()).isCloseTo(positions.get("Trần Hai").x(),within(.1f));
 }
 @Test void CV08_REV_PDF_03_headersRepeatButFacultyNumbersDoNotRestartAcrossPages()throws Exception{
  var rows=new ArrayList<ScheduleRow>();for(int i=0;i<140;i++)rows.add(row("A","Khoa A",String.format("L%03d",i),"Giảng viên Nguyễn Văn Thử","ONLINE",false));
  try(var d=Loader.loadPDF(new PhuLucLichPdfGenerator().render(ThongBaoPdfMergerTest.spec(rows)))){assertThat(d.getNumberOfPages()).isGreaterThan(2);for(int p=0;p<d.getNumberOfPages();p++){assertThat(d.getPage(p).getMediaBox().getWidth()).isEqualTo(PDRectangle.A4.getWidth());var text=new PDFTextStripper();text.setStartPage(p+1);text.setEndPage(p+1);assertThat(text.getText(d)).contains("Chủ nhiệm lớp","Ghi chú");}assertThat(new PDFTextStripper().getText(d).split("I\\. Khoa A",-1)).hasSize(2);}
 }
 @Test void CV08_REV_PDF_04_administrativeValuesAndPlaceholderYearComeFromRenderContext()throws Exception{
  var pdf=new PhuLucLichPdfGenerator(java.time.Clock.fixed(java.time.Instant.parse("2026-12-10T00:00:00Z"),java.time.ZoneOffset.UTC));var schedule=ThongBaoPdfMergerTest.spec(List.of(row("A","Khoa A","L1","Giảng viên","ONLINE",false)));
  var defaults=pbl6.ctsv.shcn.dotsinhhoat.dto.MauDtos.HanhChinh.defaults();var configured=new pbl6.ctsv.shcn.dotsinhhoat.dto.MauDtos.HanhChinh(defaults.maBieuMau(),defaults.tieuDe(),"3",defaults.kinhGui(),"123/TB-ĐHBK ngày 10 tháng 12 năm 2026");
  try(var d=Loader.loadPDF(pdf.render(schedule,configured))){String text=new PDFTextStripper().getText(d).replaceAll("\\s+"," ");assertThat(text).contains("LẦN 3 HỌC KỲ 1 NĂM HỌC 2026-2027","(Kèm theo thông báo số 123/TB-ĐHBK ngày 10 tháng 12 năm 2026 của Trường Đại học Bách khoa)").doesNotContain("....../TB-ĐHBK");}
  try(var d=Loader.loadPDF(pdf.render(schedule,defaults))){String text=new PDFTextStripper().getText(d).replaceAll("\\s+"," ");assertThat(text).contains("LỊCH SINH HOẠT LỚP CHỦ NHIỆM HỌC KỲ 1 NĂM HỌC 2026-2027","....../TB-ĐHBK ngày ... tháng ... năm 2026").doesNotContain("LẦN SINH HOẠT CHỦ NHIỆM");}
 }
 @Test void CVUI14_PDF_01_iterationAndReferencePrefixesAreNormalizedWithoutChangingStoredText()throws Exception{
  var defaults=pbl6.ctsv.shcn.dotsinhhoat.dto.MauDtos.HanhChinh.defaults();var admin=new pbl6.ctsv.shcn.dotsinhhoat.dto.MauDtos.HanhChinh(defaults.maBieuMau(),defaults.tieuDe(),"lẦn 2",defaults.kinhGui(),"Số 77/TB-ĐHBK");
  try(var pdf=Loader.loadPDF(new PhuLucLichPdfGenerator().render(ThongBaoPdfMergerTest.spec(List.of(row("A","Khoa A","L1","Giảng viên","ONLINE",false))),admin))){assertThat(new PDFTextStripper().getText(pdf).replaceAll("\\s+"," ")).contains("LẦN 2 HỌC KỲ","thông báo số 77/TB-ĐHBK").doesNotContain("LẦN LẦN","số Số");}assertThat(admin.lanSinhHoat()).isEqualTo("lẦn 2");assertThat(admin.canCuThongBao()).startsWith("Số ");
 }
 @Test void CV08_REV_PDF_05_facultyIsOneFullWidthCellWithoutInternalColumnDividers()throws Exception{
  byte[] bytes=new PhuLucLichPdfGenerator().render(ThongBaoPdfMergerTest.spec(List.of(row("FAC_101","Khoa A","L1","Giảng viên","OFFLINE",true))));var position=boxes(bytes,"I. Khoa A").get("I. Khoa A");
  try(var doc=Loader.loadPDF(bytes)){float baseline=PDRectangle.A4.getHeight()-position.y();var tokens=new org.apache.pdfbox.pdfparser.PDFStreamParser(doc.getPage(0)).parse();var spans=new ArrayList<Float>();
   for(int i=4;i<tokens.size();i++)if(tokens.get(i) instanceof org.apache.pdfbox.contentstream.operator.Operator op&&op.getName().equals("re")){float bottom=((org.apache.pdfbox.cos.COSNumber)tokens.get(i-3)).floatValue(),height=((org.apache.pdfbox.cos.COSNumber)tokens.get(i-1)).floatValue();if(bottom<baseline&&bottom+height>baseline)spans.add(((org.apache.pdfbox.cos.COSNumber)tokens.get(i-2)).floatValue());}
   assertThat(spans).hasSize(1);assertThat(spans.getFirst().floatValue()).isCloseTo(PDRectangle.A4.getWidth()-72,within(.1f));
  }
 }
}
