package pbl6.ctsv.hocbong.kkht.banxuat.service;

import java.io.*;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.apache.poi.ss.usermodel.*;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.hocbong.kkht.hoidong.service.HoiDongEngine.Dong;
import static org.assertj.core.api.Assertions.*;

class BanXuatCuoiExcelTest {
 static List<Dong> decisions(int count){return java.util.stream.LongStream.rangeClosed(1,count).mapToObj(id->new Dong(id,id,1,7,"A",new BigDecimal("100"),id%2==1?"CAP":"KHONG_CAP",id%2==1?new BigDecimal("123456789012345678"):BigDecimal.ZERO,null)).toList();}
 static pbl6.ctsv.hocbong.kkht.xet.repository.KetQuaRepository.Dong automatic(long id){
  var r=BanXuatExcelTest.row(id);return new pbl6.ctsv.hocbong.kkht.xet.repository.KetQuaRepository.Dong(r.id(),r.studentId(),r.term(),r.cohortId(),r.groupId(),r.programmeId(),r.fundVersionId(),r.average(),r.conduct(),r.tuition(),r.status(),r.reason(),r.format(),r.gate(),r.level(),r.multiplier(),r.unrounded(),new BigDecimal("100"),r.sourceBasis(),r.classification(),r.amountBasis(),r.conditions());
 }
 static BanXuatCuoiExcel.KeHoach plan(int count){return BanXuatCuoiExcel.lap(BanXuatExcelTest.context(count).manifest(),decisions(count),null);}
 @Test void selectsOnlyFinalGrantedDecisionsInManifestOrder(){
  assertThat(plan(4).ids()).containsExactly(1L,3L);
  assertThat(BanXuatCuoiExcel.lap(BanXuatExcelTest.context(4).manifest(),decisions(4),7L).ids()).containsExactly(1L,3L);
 }
 @Test void selectedGroupIsAppliedBeforeRowsAndSummaryWhileAllKeepsBothGroups(){
  var m=BanXuatExcelTest.context(1).manifest();var g=m.groups().getFirst();var f=g.fund();
  var secondFund=new pbl6.ctsv.hocbong.kkht.xet.service.XepHangKetQua.QuyDaDung(f.rootId(),f.versionId(),f.cohortId(),"8",f.etag(),f.studentCount(),f.totalTuition(),f.openingBalance(),f.generatedFund(),f.budget(),f.group());
  var second=new pbl6.ctsv.hocbong.kkht.xet.service.XepHangKetQua.Nhom(secondFund,List.of(2L),List.of(2L),1,1,0,0,"100","0");
  var manifest=new pbl6.ctsv.hocbong.kkht.xet.service.XepHangKetQua.Manifest(m.formatVersion(),m.dataHash(),List.of(g,second));
  var rows=List.of(decisions(1).getFirst(),new Dong(2,2,1,8,"A",BigDecimal.TEN,"CAP",new BigDecimal("777"),"SYN adjustment"));
  assertThat(BanXuatCuoiExcel.lap(manifest,rows,null).ids()).containsExactly(1L,2L);
  var selected=BanXuatCuoiExcel.lap(manifest,rows,8L);assertThat(selected.ids()).containsExactly(2L);assertThat(selected.groups()).containsExactly(second);assertThat(selected.decisions().get(2L).finalAmount()).isEqualByComparingTo("777");
 }
 @Test void rejectsForeignGroupAndIncompleteOrDuplicateCouncilUniverse(){
  assertThatThrownBy(()->BanXuatCuoiExcel.lap(BanXuatExcelTest.context(1).manifest(),decisions(1),99L)).hasMessage("VALIDATION_ERROR");
  assertThatThrownBy(()->BanXuatCuoiExcel.lap(BanXuatExcelTest.context(2).manifest(),decisions(1),null)).hasMessage("RESULT_INTEGRITY_FAILED");
  assertThatThrownBy(()->BanXuatCuoiExcel.lap(BanXuatExcelTest.context(2).manifest(),List.of(decisions(1).getFirst(),decisions(1).getFirst()),null)).hasMessage("RESULT_INTEGRITY_FAILED");
 }
 @Test void finalMoneyCurrentClassAndExactStringsAreWrittenAndTemporaryFileRemoved()throws Exception{
  var file=new BanXuatCuoiExcel().tao(plan(2),ids->ids.stream().map(id->new BanXuatCuoiExcel.ChiTietDong(automatic(id),"=23T_DT1")).toList());var path=file.path();
  try(file;var out=new ByteArrayOutputStream()){
   file.saoChep(out);assertThat(Files.exists(path)).isFalse();
   try(var book=WorkbookFactory.create(new ByteArrayInputStream(out.toByteArray()))){
    var sheet=book.getSheet("Danh sách");assertThat(sheet.getLastRowNum()).isEqualTo(1);assertThat(sheet.getRow(0).getLastCellNum()).isEqualTo((short)12);
    assertThat(sheet.getRow(0).getCell(3).getStringCellValue()).isEqualTo("Lớp");
    var row=sheet.getRow(1);assertThat(row.getCell(1).getStringCellValue()).isEqualTo("00123");assertThat(row.getCell(2).getCellType()).isEqualTo(CellType.STRING);assertThat(row.getCell(3).getStringCellValue()).isEqualTo("=23T_DT1");assertThat(row.getCell(3).getCellType()).isEqualTo(CellType.STRING);assertThat(row.getCell(9).getStringCellValue()).isEqualTo("Cấp");assertThat(row.getCell(11).getStringCellValue()).isEqualTo("123456789012345678");
    assertThat(book.getSheet("Quỹ nhóm").getRow(1).getCell(4).getStringCellValue()).isEqualTo("123456789012345678");
   }
  }
 }
 @Test void batchesAtTwoHundredAndDoesNotReturnPartialWorkbook()throws Exception{
  var calls=new AtomicInteger();try(var f=new BanXuatCuoiExcel().tao(plan(805),ids->{assertThat(ids.size()).isLessThanOrEqualTo(200);calls.incrementAndGet();return ids.stream().map(id->new BanXuatCuoiExcel.ChiTietDong(BanXuatExcelTest.row(id),null)).toList();})){assertThat(f.kichThuoc()).isPositive();}assertThat(calls).hasValue(3);
  assertThatThrownBy(()->new BanXuatCuoiExcel().tao(plan(1),ids->List.of())).hasMessage("RESULT_INTEGRITY_FAILED");
 }
 @Test void noGrantedStudentsStillHasHeadersAndGroupSummary()throws Exception{
  var m=BanXuatExcelTest.context(1).manifest();var rows=List.of(new Dong(1,1,1,7,"A",BigDecimal.TEN,"KHONG_CAP",BigDecimal.ZERO,null));
  try(var f=new BanXuatCuoiExcel().tao(BanXuatCuoiExcel.lap(m,rows,null),ids->{throw new AssertionError("Empty workbook must not read students");});var out=new ByteArrayOutputStream()){
   f.saoChep(out);try(var book=WorkbookFactory.create(new ByteArrayInputStream(out.toByteArray()))){assertThat(book.getSheet("Danh sách").getLastRowNum()).isZero();assertThat(book.getSheet("Quỹ nhóm").getRow(1).getCell(4).getNumericCellValue()).isZero();}
  }
 }
}
