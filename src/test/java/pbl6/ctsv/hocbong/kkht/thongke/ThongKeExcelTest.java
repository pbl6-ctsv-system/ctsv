package pbl6.ctsv.hocbong.kkht.thongke;

import java.io.ByteArrayInputStream;
import java.util.*;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;
import static pbl6.ctsv.hocbong.kkht.thongke.ThongKeDtos.*;

class ThongKeExcelTest {
    static Report report(){
        var s=new Semester("21","2510","HKI","2025-2026",1);
        var a=new Group("31","=HYPERLINK(\"bad\")","41","K23","51","Khoa CNTT",List.of(new Programme("61","P1","CTĐT A")));
        var b=new Group("32","Nhóm B","41","K23","51","Khoa CNTT",List.of(new Programme("61","P1","CTĐT A")));
        var counts=new Counts(1,1,1,0,0,1,1,0,1,0,0,"30");
        var rows=new ArrayList<GroupReport>();for(int i=0;i<125;i++)rows.add(new GroupReport(s,"1",i%2==0?a:b,counts,new Funds("-1000.125","9007199254740993","80","-920.125",i==0?"40":"30",i==0?"-960.125":"-950.125")));
        return new Report(new Filters("2025-2026",null,null,null,null,null,"61"),new Progress(1,1,1,0,2,1),counts,null,"WHOLE_GROUP",List.of(),List.of(new RoundReport(new Round("1",s,2,"Đợt 2",true,true,false,List.of(a,b)),counts,null)),rows);
    }
    @Test void workbookHasAllRowsExactSignedMoneySafeTextAndFilterContext()throws Exception{
        try(var book=new XSSFWorkbook(new ByteArrayInputStream(new ThongKeExcel().render(report(),new ThongKeExcel.Order(null,null))))){
            var sheet=book.getSheet("Chi tiết nhóm");assertThat(sheet.getLastRowNum()).isEqualTo(125);assertThat(sheet.getRow(0).getLastCellNum()).isEqualTo((short)13);
            assertThat(sheet.getRow(1).getCell(3).getCellType()).isEqualTo(CellType.STRING);assertThat(sheet.getRow(1).getCell(3).getStringCellValue()).contains("=HYPERLINK");
            assertThat(sheet.getRow(1).getCell(7).getNumericCellValue()).isEqualTo(-1000.125);assertThat(sheet.getRow(1).getCell(8).getStringCellValue()).isEqualTo("9007199254740993");
            assertThat(sheet.getRow(1).getCell(6).getNumericCellValue()).isEqualTo(30);assertThat(sheet.getRow(1).getCell(11).getNumericCellValue()).isEqualTo(40);
            assertThat(book.getSheet("Phạm vi thống kê").getRow(7).getCell(1).getStringCellValue()).isEqualTo("CTĐT A");
            assertThat(sheet.getPaneInformation().isFreezePane()).isTrue();
        }
    }
    @Test void sortIsExactStableAndDoesNotMutateReport()throws Exception{
        var report=report();for(String direction:List.of("asc","desc"))try(var book=new XSSFWorkbook(new ByteArrayInputStream(new ThongKeExcel().render(report,new ThongKeExcel.Order("remaining",direction))))){
            assertThat(book.getSheetAt(0).getRow(1).getCell(12).getNumericCellValue()).isEqualTo(direction.equals("asc")?-960.125:-950.125);
        }
        assertThat(report.groups().getFirst().funds().remaining()).isEqualTo("-960.125");
    }
    @Test void onlyKnownSortAndCompleteDirectionAreAccepted(){
        assertThatThrownBy(()->new ThongKeExcel.Order("studentId","asc")).hasMessage("VALIDATION_ERROR");
        assertThatThrownBy(()->new ThongKeExcel.Order("remaining",null)).hasMessage("VALIDATION_ERROR");
        assertThatThrownBy(()->new ThongKeExcel.Order(null,"desc")).hasMessage("VALIDATION_ERROR");
    }
}
