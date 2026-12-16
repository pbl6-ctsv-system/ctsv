package pbl6.ctsv.shcn.kiennghi;

import java.io.ByteArrayInputStream;
import java.util.List;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.shcn.kiennghi.dto.KienNghiDtos.*;
import pbl6.ctsv.shcn.kiennghi.excel.KienNghiExcelExporter;
import static org.assertj.core.api.Assertions.*;

class KienNghiExcelExporterTest {
    @Test void KN01_XLSX_01_twoSheetsOneMultiUnitRowAndVerbatimProvenance() throws Exception {
        var sources=List.of(new Source("1","CNTT","Công nghệ thông tin","L1","Lớp 1","SINH_VIEN","=Nguyên văn\nDòng 2"),new Source("2","DIEN","Điện","L2","Lớp 2","GVCN","Gốc số 2"));
        var summary=new Item("9","7","TONG_HOP","Đề nghị tổng hợp","DA_GAN_DON_VI",null,List.of("115","105"),
            List.of(new UnitName("115","P. Đào tạo và BĐCL"),new UnitName("105","K. Điện")),sources);
        try(var workbook=new XSSFWorkbook(new ByteArrayInputStream(new KienNghiExcelExporter().export(List.of(summary))))) {
            assertThat(workbook.getNumberOfSheets()).isEqualTo(2);var main=workbook.getSheet("Tong hop kien nghi");
            assertThat(main.getLastRowNum()).isOne();assertThat(main.getRow(0).getLastCellNum()).isEqualTo((short)7);
            assertThat(main.getRow(1).getCell(5).getStringCellValue()).isEqualTo("P. Đào tạo và BĐCL, K. Điện");
            assertThat(main.getRow(1).getCell(1).getStringCellValue()).contains("Công nghệ thông tin","Điện");
            var originals=workbook.getSheet("Chi tiet kien nghi goc");assertThat(originals.getLastRowNum()).isEqualTo(2);
            assertThat(originals.getRow(1).getCell(3).getStringCellValue()).isEqualTo("=Nguyên văn\nDòng 2");
            assertThat(originals.getRow(1).getCell(3).getCellType()).isEqualTo(CellType.STRING);
            assertThat(main.getRow(1).getCell(4).getCellStyle().getWrapText()).isTrue();assertThat(main.getPaneInformation().isFreezePane()).isTrue();
        }
    }
    @Test void KN01_XLSX_02_emptyWorkbookStillHasBothHeaders() throws Exception {
        try(var w=new XSSFWorkbook(new ByteArrayInputStream(new KienNghiExcelExporter().export(List.of())))) {
            assertThat(w.getNumberOfSheets()).isEqualTo(2);assertThat(w.getSheetAt(0).getLastRowNum()).isZero();assertThat(w.getSheetAt(1).getLastRowNum()).isZero();
        }
    }
    @Test void KN01_XLSX_03_standaloneOriginalIsNotRepeatedOnTraceSheet() throws Exception {
        var original=new Item("1","7","GOC","@Nội dung gốc","CHUA_PHAN_LOAI",null,List.of(),List.of(),
            List.of(new Source("1","CNTT","CNTT","L1","Lớp 1","GVCN","@Nội dung gốc")));
        try(var w=new XSSFWorkbook(new ByteArrayInputStream(new KienNghiExcelExporter().export(List.of(original))))){
            assertThat(w.getSheetAt(0).getLastRowNum()).isOne();assertThat(w.getSheetAt(1).getLastRowNum()).isZero();
            assertThat(w.getSheetAt(0).getRow(1).getCell(4).getCellType()).isEqualTo(CellType.STRING);
        }
    }
    @Test void KN01_XLSX_04_overlongContentFailsExplicitlyInsteadOfTruncatingOriginal() {
        var original=new Item("1","7","GOC","x".repeat(32768),"CHUA_PHAN_LOAI",null,List.of(),List.of(),List.of());
        assertThatThrownBy(()->new KienNghiExcelExporter().export(List.of(original)))
            .isInstanceOfSatisfying(pbl6.ctsv.shcn.kiennghi.exception.KienNghiFailure.class,e->assertThat(e.code()).isEqualTo("SHCN_EXCEL_VUOT_GIOI_HAN"));
    }
}
