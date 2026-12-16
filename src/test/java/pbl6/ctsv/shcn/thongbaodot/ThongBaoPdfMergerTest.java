package pbl6.ctsv.shcn.thongbaodot;

import java.io.*;
import java.time.LocalDate;
import java.util.*;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.encryption.*;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.shcn.thongbaodot.dto.ThongBaoDotDtos.*;
import pbl6.ctsv.shcn.thongbaodot.pdf.*;
import pbl6.ctsv.shcn.thongbaodot.exception.ThongBaoDotFailure;
import static org.assertj.core.api.Assertions.*;

class ThongBaoPdfMergerTest {
 static byte[] pdf(int pages,boolean encrypted){try(var d=new PDDocument();var out=new ByteArrayOutputStream()){for(int i=0;i<pages;i++)d.addPage(new PDPage());if(encrypted)d.protect(new StandardProtectionPolicy("owner","secret",new AccessPermission()));d.save(out);return out.toByteArray();}catch(IOException e){throw new UncheckedIOException(e);}}
 static ScheduleRow row(String faculty,String cls){return new ScheduleRow(faculty,"Khoa Điện tử",cls,cls,"GV1","Nguyễn Văn Thử","ONLINE",LocalDate.of(2026,12,14),11,12,null,"DA_XEP_LICH",false);}
 static Schedule spec(List<ScheduleRow> rows){return new Schedule("Sinh hoạt chủ nhiệm","2610","Học kỳ 1","2026-2027",11,12,rows);}
 @Test void CV08_PDF_01_mergesInOrderAndKeepsVietnameseText()throws Exception{
  byte[] appendix=new PhuLucLichPdfGenerator().render(spec(List.of(row("ĐTVT","L01"))));
  var result=new ThongBaoPdfMerger().merge(pdf(2,false),appendix);
  assertThat(result.noticePages()).isEqualTo(2);assertThat(result.totalPages()).isEqualTo(3);
  try(var d=Loader.loadPDF(result.bytes())){var t=new PDFTextStripper();t.setStartPage(3);String text=t.getText(d).replaceAll("\\s+"," ");assertThat(text).contains("Nguyễn Văn Thử","Ms Teams","Online","Chủ nhiệm lớp","Ghi chú","HỌC KỲ 1","2026-2027");}
 }
 @Test void CV08_PDF_02_repeatsSevenColumnHeaderAcrossPages()throws Exception{
  var rows=new ArrayList<ScheduleRow>();for(int i=0;i<140;i++)rows.add(row("ĐTVT",String.format("L%03d",i)));
  try(var d=Loader.loadPDF(new PhuLucLichPdfGenerator().render(spec(rows)))){assertThat(d.getNumberOfPages()).isGreaterThan(2);for(int p=1;p<=d.getNumberOfPages();p++){var t=new PDFTextStripper();t.setStartPage(p);t.setEndPage(p);assertThat(t.getText(d)).contains("Chủ nhiệm lớp","Ngày");}}
 }
 @Test void CV08_PDF_03_rejectsCorruptEmptyAndEncrypted()throws Exception{
  var m=new ThongBaoPdfMerger();byte[] appendix=pdf(1,false);
  for(byte[] invalid:List.of(new byte[0],"%PDF-broken".getBytes(),pdf(0,false),pdf(1,true))){assertThatThrownBy(()->m.merge(invalid,appendix)).isInstanceOf(ThongBaoDotFailure.class);}
 }
 @Test void CV08_PDF_04_enforcesDecimalTenMegabytes()throws Exception{
  assertThatThrownBy(()->new ThongBaoPdfMerger().merge(new byte[10_000_001],pdf(1,false))).isInstanceOfSatisfying(ThongBaoDotFailure.class,e->{assertThat(e.status()).isEqualTo(413);assertThat(e.code()).isEqualTo("SHCN_PDF_VUOT_DUNG_LUONG");});
 }
 @Test void CV08_PDF_05_rejectsMergedPdfOverLimitEvenWhenEachInputFits()throws Exception{
  byte[] large;try(var d=new PDDocument();var out=new ByteArrayOutputStream()){var page=new PDPage();d.addPage(page);var stream=new org.apache.pdfbox.pdmodel.common.PDStream(d);try(var content=stream.createOutputStream()){byte[] comment=("%"+"x".repeat(1000)+"\n").getBytes();for(int i=0;i<5100;i++)content.write(comment);}page.setContents(stream);d.save(out);large=out.toByteArray();}
  assertThat(large.length).isLessThan(10_000_000);assertThatThrownBy(()->new ThongBaoPdfMerger().merge(large,large)).isInstanceOfSatisfying(ThongBaoDotFailure.class,e->assertThat(e.status()).isEqualTo(413));
 }
 @Test void CV08_PDF_06_mergedFacultyRowDoesNotOverlapTheLastDataRow()throws Exception{
  // Updated §6 uses adjacent merged table rows instead of standalone faculty headings with a gap.
  var bytes=new PhuLucLichPdfGenerator().render(spec(List.of(row("A","LAST_A"),row("B","FIRST_B"))));
  var boxes=ThongBaoAppendixLayoutTest.boxes(bytes,"LAST_A","II. Khoa Điện tử");var last=boxes.get("LAST_A");var next=boxes.get("II. Khoa Điện tử");
  assertThat(next.y()-next.height()).as("Faculty text must clear preceding data glyphs").isGreaterThanOrEqualTo(last.y()+4);
 }
}
