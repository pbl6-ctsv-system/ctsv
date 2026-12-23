package pbl6.ctsv.mghp.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayInputStream;
import org.apache.poi.ss.usermodel.*;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.mghp.mapper.backpay.BackpayWorkbook;
import static org.assertj.core.api.Assertions.*;


class BackpayExportTest {
 @Test void workbookKeepsTextNumericMoneyAndZeroRate()throws Exception{
  var snapshot=new ObjectMapper().readTree("""
   {"code":"TL-TEST","round":{"academicYear":"2025–2026","semesterName":"HK2","name":"Đợt 1"},"exportedAt":"2026-12-02T08:00:00Z","actorName":"chuyen.vien",
    "records":[{"studentId":"7","revision":1,"note":"Ghi chú riêng","actorName":"cv","confirmedAt":"2026-12-02T07:00:00Z",
     "source":{"student":{"code":"001234","name":"formula sample","className":"23CNTT"},"recognizedPolicies":[{"policyCode":"M2","rate":"1"}]},
     "periods":[{"academicYear":"2024–2025","semesterName":"HK1","paidTuition":"7800000.0000000000","mghpRate":"0"}]}]}
   """);
  ((com.fasterxml.jackson.databind.node.ObjectNode)snapshot.path("records").get(0).path("source").path("student")).put("name","=HYPERLINK("+(char)34+"evil"+(char)34+")");
  try(var book=WorkbookFactory.create(new ByteArrayInputStream(BackpayWorkbook.write(snapshot)))){
   assertThat(book.getNumberOfSheets()).isEqualTo(2);var row=book.getSheetAt(0).getRow(1);
   assertThat(row.getCell(1).getStringCellValue()).isEqualTo("001234");
   assertThat(row.getCell(2).getCellType()).isEqualTo(CellType.STRING);
   assertThat(row.getCell(6).getNumericCellValue()).isEqualTo(7800000d);
   assertThat(row.getCell(7).getNumericCellValue()).isZero();
   assertThat(row.getCell(12).getStringCellValue()).isEqualTo("Ghi chú riêng");
   assertThat(book.getSheetAt(1).getRow(2).getCell(1).getStringCellValue()).contains("Đợt 1");
  }
 }
}
