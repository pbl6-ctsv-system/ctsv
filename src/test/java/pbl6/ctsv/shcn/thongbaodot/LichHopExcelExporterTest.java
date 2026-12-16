package pbl6.ctsv.shcn.thongbaodot;
import java.io.*;
import java.util.List;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.shcn.thongbaodot.pdf.LichHopExcelExporter;
import static org.assertj.core.api.Assertions.*;
class LichHopExcelExporterTest {
 @Test void CV08_XLSX_01_hasSevenColumnsFacultyGroupsAndOnlineRoom()throws Exception{
  var spec=ThongBaoPdfMergerTest.spec(List.of(ThongBaoPdfMergerTest.row("B","L2"),ThongBaoPdfMergerTest.row("A","L1")));
  try(var wb=new XSSFWorkbook(new ByteArrayInputStream(new LichHopExcelExporter().export(spec)))){var s=wb.getSheetAt(0);assertThat(s.getRow(0).getLastCellNum()).isEqualTo((short)7);assertThat(s.getRow(0).getCell(2).getStringCellValue()).isEqualTo("Chủ nhiệm lớp");assertThat(s.getRow(2).getCell(1).getStringCellValue()).isEqualTo("L1");assertThat(s.getRow(2).getCell(5).getStringCellValue()).isEqualTo("Ms Teams");assertThat(s.getRow(2).getCell(6).getStringCellValue()).isEqualTo("Online");assertThat(s.getRow(4).getCell(1).getStringCellValue()).isEqualTo("L2");assertThat(s.getNumMergedRegions()).isEqualTo(2);}
 }
 @Test void CV08_REV_XLSX_02_internalWarningRemainsForOnlineAndOfflineReview()throws Exception{
  var spec=ThongBaoPdfMergerTest.spec(List.of(ThongBaoAppendixLayoutTest.row("A","Khoa A","L1","Giảng viên","ONLINE",true),ThongBaoAppendixLayoutTest.row("A","Khoa A","L2","Giảng viên","OFFLINE",true)));
  try(var wb=new XSSFWorkbook(new ByteArrayInputStream(new LichHopExcelExporter().export(spec)))){var s=wb.getSheetAt(0);assertThat(s.getRow(2).getCell(6).getStringCellValue()).isEqualTo("Online; Ngoài tiết ưu tiên");assertThat(s.getRow(3).getCell(6).getStringCellValue()).isEqualTo("Ngoài tiết ưu tiên");assertThat(s.getRow(2).getCell(3).getStringCellValue()).isEqualTo("11-12");}
 }
}
