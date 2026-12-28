package pbl6.ctsv.hocbong.sponsorship.council;
import java.util.*;import java.io.ByteArrayInputStream;import org.junit.jupiter.api.Test;import org.apache.poi.ss.usermodel.*;import pbl6.ctsv.hocbong.access.HocBongAccess.Actor;import static org.assertj.core.api.Assertions.*;import static org.mockito.Mockito.*;
class CouncilExcelTest {
 CouncilService.Export export(CouncilDtos.View v){return new CouncilService.Export(v.title(),v.etag(),v.withdrawalLocked(),v.canExport(),v.current(),v.rows());}
 CouncilDtos.Row row(String id,String decision){return new CouncilDtos.Row(id,id,"SYN"+id,"=1+1","SYN class","SYN faculty",id,id,"TRUNG_TUYEN",false,"9007199254740993",true,decision,decision.equals("CAP")?"9007199254740993":"0",null);}
 CouncilDtos.View view(boolean signed){var revision=new CouncilDtos.Revision("8",1,"2026-12-26T00:00:00Z","2026-12-26T01:00:00Z",2,"a".repeat(64));return new CouncilDtos.View("2","SYN HB","2026-2027","\"tag\"",true,false,false,false,signed,revision,List.of(revision),List.of(row("1","CAP"),row("2","KHONG_CAP")));}
 @Test void exportsOnlyRecipientsWithClassExactMoneyAndUntrustedNamesAsText()throws Exception{var service=spy(new CouncilService(null,null,null,null,new com.fasterxml.jackson.databind.ObjectMapper()));var a=new Actor(11,null,111L);doReturn(export(view(true))).when(service).export(2,a);byte[] bytes=service.excel(2,a);try(var book=WorkbookFactory.create(new ByteArrayInputStream(bytes))){var sheet=book.getSheetAt(0);assertThat(sheet.getLastRowNum()).isEqualTo(1);assertThat(sheet.getRow(0).getCell(3).getStringCellValue()).isEqualTo("Lớp");assertThat(sheet.getRow(1).getCell(3).getStringCellValue()).isEqualTo("SYN class");assertThat(sheet.getRow(1).getCell(2).getCellType()).isEqualTo(CellType.STRING);assertThat(sheet.getRow(1).getCell(2).getStringCellValue()).isEqualTo("=1+1");assertThat(sheet.getRow(1).getCell(6).getStringCellValue()).isEqualTo("9007199254740993");}}
 @Test void confirmedCouncilAloneCannotExportBeforeSignedMinutes(){var service=spy(new CouncilService(null,null,null,null,new com.fasterxml.jackson.databind.ObjectMapper()));var a=new Actor(11,null,111L);doReturn(export(view(false))).when(service).export(2,a);assertThatThrownBy(()->service.excel(2,a)).hasMessage("COUNCIL_CONFIRMATION_REQUIRED");}
 @Test void batchesPinRevisionAndAbortOnMissingRows()throws Exception{
  var repo=mock(CouncilRepository.class);var actor=new Actor(11,null,111L);
  var service=spy(new CouncilService(repo,null,null,null,new com.fasterxml.jackson.databind.ObjectMapper()));
  var revision=new CouncilDtos.Revision("8",1,"2026-12-26T00:00:00Z","2026-12-26T01:00:00Z",401,"a".repeat(64));
  doReturn(new CouncilDtos.Summary("2","HB","2026-2027",revision,true)).when(service).summary(2,actor);
  when(repo.notice(2)).thenReturn(Map.of("ten_hb","HB"));when(repo.version(2)).thenReturn("version");
  when(repo.exportRows(eq(2L),eq(8L),anyLong())).thenAnswer(call->{
   long after=call.getArgument(2);
   return java.util.stream.LongStream.rangeClosed(after+1,Math.min(401,after+200)).mapToObj(i->row(""+i,"CAP")).toList();
  });
  long started=System.nanoTime();byte[] bytes=service.excel(2,actor);
  System.out.println("HBTT Excel rows=401 batches=3 bytes="+bytes.length+" elapsedMs="+((System.nanoTime()-started)/1000000));
  try(var book=WorkbookFactory.create(new ByteArrayInputStream(bytes))){
   var sheet=book.getSheetAt(0);assertThat(sheet.getLastRowNum()).isEqualTo(401);
   for(int i=1;i<=401;i++)assertThat(sheet.getRow(i).getCell(1).getStringCellValue()).isEqualTo("SYN"+i);
  }
  verify(repo,times(3)).exportRows(eq(2L),eq(8L),anyLong());
  Thread.currentThread().interrupt();
  try{assertThatThrownBy(()->service.excel(2,actor)).isInstanceOf(java.util.concurrent.CancellationException.class);}
  finally{Thread.interrupted();}
  doReturn(List.of()).when(repo).exportRows(2,8,200);
  assertThatThrownBy(()->service.excel(2,actor)).hasMessage("COUNCIL_SOURCE_INVALID");
 }
 @Test void meetingExportIncludesAllFrozenProposalsAndIgnoresLaterCouncilDecisions()throws Exception{
  var service=spy(new CouncilService(null,null,null,null,new com.fasterxml.jackson.databind.ObjectMapper()));var actor=new Actor(11,null,111L);var v=view(false);
  var rows=List.of(row("1","KHONG_CAP"),new CouncilDtos.Row("2","2","SYN2","SYN","SYN class","SYN faculty","2","2","KHONG_TRUNG_TUYEN",false,"9007199254740993",true,"CAP","9007199254740993", "Changed after meeting"),new CouncilDtos.Row("3","3","SYN3","SYN","SYN class","SYN faculty","3","3","TRUNG_TUYEN",true,"9007199254740993",true,"KHONG_CAP","0",null));
  doReturn(export(new CouncilDtos.View(v.noticeId(),v.title(),v.academicYear(),v.etag(),true,false,true,true,false,v.current(),v.history(),rows))).when(service).export(2,actor);
  try(var book=WorkbookFactory.create(new ByteArrayInputStream(service.excelBeforeMeeting(2,"\"tag\"",actor)))){var sheet=book.getSheetAt(0);assertThat(sheet.getLastRowNum()).isEqualTo(3);assertThat(sheet.getRow(1).getCell(6).getStringCellValue()).isEqualTo("Trúng tuyển");assertThat(sheet.getRow(2).getCell(6).getStringCellValue()).isEqualTo("Không trúng tuyển");assertThat(sheet.getRow(3).getCell(6).getStringCellValue()).isEqualTo("Chờ Hội đồng");assertThat(sheet.getRow(1).getCell(7).getStringCellValue()).isEqualTo("9007199254740993");assertThat(sheet.getRow(1).getCell(2).getCellType()).isEqualTo(CellType.STRING);assertThat(sheet.getRow(1).getCell(3).getStringCellValue()).isEqualTo("SYN class");}
 }
 @Test void meetingExportRequiresFrozenRosterAndCurrentEtag(){var service=spy(new CouncilService(null,null,null,null,new com.fasterxml.jackson.databind.ObjectMapper()));var actor=new Actor(11,null,111L);var v=view(false);doReturn(export(v)).when(service).export(2,actor);assertThatThrownBy(()->service.excelBeforeMeeting(2,"\"stale\"",actor)).hasMessage("VERSION_CONFLICT");doReturn(export(new CouncilDtos.View(v.noticeId(),v.title(),v.academicYear(),v.etag(),false,true,false,false,false,null,List.of(),v.rows()))).when(service).export(2,actor);assertThatThrownBy(()->service.excelBeforeMeeting(2,"\"tag\"",actor)).hasMessage("COUNCIL_REVIEW_REQUIRED");}
}
