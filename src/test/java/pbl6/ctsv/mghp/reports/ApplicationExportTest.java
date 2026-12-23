package pbl6.ctsv.mghp.reports;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.util.*;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.mghp.HandlerException.ReportsProblem;
import pbl6.ctsv.mghp.dto.reports.ApplicationExport;
import pbl6.ctsv.mghp.mapper.reports.ApplicationExportWorkbook;
import pbl6.ctsv.mghp.mapper.reports.ReportsMetrics;
import pbl6.ctsv.mghp.dto.reports.ReportsFilter;
import pbl6.ctsv.mghp.service.reports.ReportsService;
import static org.assertj.core.api.Assertions.*;


class ApplicationExportTest {
 private final ObjectMapper json=new ObjectMapper();
 private ReportsMetrics.Case item(String app,String student,String semester,String round,String policy,String state,boolean published){
  return new ReportsMetrics.Case(app,"HS-"+app,student,"000"+student,"=HYPERLINK(\"bad\")","23T1",round,"Đợt "+round,semester,"Học kỳ "+semester,"2026-2027",policy,"1","Khoa",state,null,false,published,null,null,state,new BigDecimal("0.500000000"));
 }
 private ApplicationExport.Data data(List<ReportsMetrics.Case> rows,ApplicationExport.Filter filter){return pbl6.ctsv.mghp.mapper.reports.ApplicationExportMapper.from(new pbl6.ctsv.mghp.dto.reports.ReportSnapshot("2026-12-02T12:00:00Z",new ReportsFilter("operations",null,null,null,List.of()),"a".repeat(64),List.of(),rows),filter,json);}
 @Test void multiSelectionsAreOrWithinAndAcrossFiltersAndKeepSeparateRounds(){
  var rows=List.of(item("1","1","1","10","M1","selected",true),item("1","1","1","11","M1","selected",false),item("2","1","2","20","M2","approved_v1",false),item("3","2","3","30","M3","selected",true));
  var d=data(rows,ApplicationExport.Filter.parse("2,1","M2,M1","selected,approved_v1"));
  assertThat(d.rows()).hasSize(3);assertThat(d.json(0,1)).containsEntry("totalElements",3).containsEntry("studentCount",1L).containsEntry("roundCount",3L);
  assertThat((List<?>)d.json(0,1).get("items")).hasSize(1);assertThat((List<?>)d.json(1,1).get("previewItems")).hasSize(3);
  assertThat(d.rows()).filteredOn(ApplicationExport.Row::published).hasSize(1);
 }
 @Test void invalidCsvIsRejectedRatherThanIgnored(){
  for(String ids:List.of("", "1,1","0","-1","1,,2","9223372036854775808"))assertThatThrownBy(()->ApplicationExport.Filter.parse(ids,null,null)).isInstanceOf(ReportsProblem.class);
  assertThatThrownBy(()->ApplicationExport.Filter.parse(null,"M1,M1",null)).isInstanceOf(ReportsProblem.class);
  assertThatThrownBy(()->ApplicationExport.Filter.parse(null,null,"waiting")).isInstanceOf(ReportsProblem.class);
  assertThat(ApplicationExport.Filter.parse(null,null,null).semesterIds()).isEmpty();
 }
 @Test void roundSelectionSeparatesTwoRoundsInTheSameSemesterAndKeepsWorkbookScope()throws Exception{
  var rows=List.of(item("1","1","1","10","M1","selected",true),item("2","2","1","11","M1","awaiting_council",false),item("3","3","1","11","M2","awaiting_council",false));
  var one=data(rows,ApplicationExport.Filter.parse(null,"M1",null,"11"));
  assertThat(one.rows()).extracting(ApplicationExport.Row::applicationId).containsExactly("2");
  assertThat(data(rows,ApplicationExport.Filter.parse(null,null,null,"11,10")).rows()).hasSize(3);
  assertThat(one.dataHash()).isNotEqualTo(data(rows,ApplicationExport.Filter.parse(null,"M1",null,"10")).dataHash());
  try(var book=new XSSFWorkbook(new ByteArrayInputStream(ApplicationExportWorkbook.write(one)))){
   assertThat(book.getSheetAt(0).getLastRowNum()).isEqualTo(1);
   assertThat(book.getSheetAt(0).getRow(1).getCell(7).getStringCellValue()).isEqualTo("Đợt 11");
   assertThat(book.getSheetAt(1).getRow(3).getCell(1).getStringCellValue()).isEqualTo("[11]");
  }
 }
 @Test void projectionUsesEvidenceOfEachStepAndNeverChangesRootEnums(){
  assertThat(pbl6.ctsv.mghp.mapper.reports.ApplicationExportMapper.state(Map.of("status","submitted","onlineStatus","pending","hardCopyStatus","not_transferred"),Map.of())).isEqualTo("submitted");
  assertThat(pbl6.ctsv.mghp.mapper.reports.ApplicationExportMapper.state(Map.of("onlineStatus","approved","hardCopyStatus","pending"),Map.of())).isEqualTo("approved_v1");
  assertThat(pbl6.ctsv.mghp.mapper.reports.ApplicationExportMapper.state(Map.of("onlineStatus","approved","hardCopyStatus","in_progress"),Map.of())).isEqualTo("in_progress_v2");
  var approved=Map.<String,Object>of("onlineStatus","approved","hardCopyStatus","approved");
  assertThat(pbl6.ctsv.mghp.mapper.reports.ApplicationExportMapper.state(approved,Map.of())).isEqualTo("approved_v2");
  assertThat(pbl6.ctsv.mghp.mapper.reports.ApplicationExportMapper.state(approved,Map.of("closedAt","2026-12-02"))).isEqualTo("awaiting_council");
  assertThat(pbl6.ctsv.mghp.mapper.reports.ApplicationExportMapper.state(Map.of("councilResult","deferred"),Map.of())).isEqualTo("deferred");
  assertThat(pbl6.ctsv.mghp.mapper.reports.ApplicationExportMapper.state(Map.of(),Map.of())).isEqualTo("unspecified");
 }
 @Test void canonicalFilterOrderKeepsHashStableButChangedSourceDoesNot(){
  var rows=List.of(item("1","1","1","1","M1","selected",false));
  var a=data(rows,ApplicationExport.Filter.parse("2,1","M2,M1","selected,approved_v1"));
  var b=data(rows,ApplicationExport.Filter.parse("1,2","M1,M2","approved_v1,selected"));
  assertThat(a.dataHash()).isEqualTo(b.dataHash());
  assertThat(a.dataHash()).isNotEqualTo(data(List.of(item("1","1","1","1","M1","selected",true)),a.filters()).dataHash());
  assertThatThrownBy(()->a.requireHash("b".repeat(64))).isInstanceOf(ReportsProblem.class);
 }
 @Test void xlsxContainsAllFilteredRowsAndTextNeverBecomesFormula()throws Exception{
  var rows=new ArrayList<ReportsMetrics.Case>();for(int i=1;i<=25;i++)rows.add(item(""+i,""+i,"1","1","M1","selected",false));
  var d=data(rows,ApplicationExport.Filter.parse(null,null,null));
  assertThat((List<?>)d.json(0,10).get("items")).hasSize(10);
  try(var book=new XSSFWorkbook(new ByteArrayInputStream(ApplicationExportWorkbook.write(d)))){
   var sheet=book.getSheetAt(0);assertThat(sheet.getLastRowNum()).isEqualTo(25);
   assertThat(sheet.getRow(1).getCell(2).getCellType()).isEqualTo(CellType.STRING);
   assertThat(sheet.getRow(1).getCell(3).getCellType()).isEqualTo(CellType.STRING);
   assertThat(sheet.getRow(1).getCell(3).getStringCellValue()).startsWith("=HYPERLINK");
   assertThat(sheet.getRow(1).getCell(9).getNumericCellValue()).isEqualTo(.5);
   assertThat(book.getNumberOfSheets()).isEqualTo(2);
  }
 }
 @Test void emptyResultStaysEmptyAndPageOffsetDoesNotOverflow(){
  var d=data(List.of(),ApplicationExport.Filter.parse(null,null,null));
  assertThat((List<?>)d.json(Integer.MAX_VALUE,100).get("items")).isEmpty();
  assertThat(d.json(0,20)).containsEntry("totalElements",0).containsEntry("hasMore",false);
 }
}
