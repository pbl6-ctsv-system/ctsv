package pbl6.ctsv.hocbong.kkht.banxuat.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.*;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.time.OffsetDateTime;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.apache.poi.ss.usermodel.*;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.hocbong.kkht.banxuat.dto.BanXuatDtos.*;
import pbl6.ctsv.hocbong.kkht.phamvi.dto.PhamViNhomDtos;
import pbl6.ctsv.hocbong.kkht.xet.dto.KetQuaDtos;
import pbl6.ctsv.hocbong.kkht.xet.repository.KetQuaRepository;
import pbl6.ctsv.hocbong.kkht.xet.service.XepHangKetQua;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class BanXuatExcelTest {
 static final OffsetDateTime NOW=OffsetDateTime.parse("2026-12-11T00:00:00Z");
 static final String HASH="A".repeat(43);
 static NguCanh context(int count){
  var ids=java.util.stream.LongStream.rangeClosed(1,count).boxed().toList();
  var group=new PhamViNhomDtos.Nhom("4","K24",2024,"5","CNTT","Khoa cũ", "6","QG","Ngành QG","7","Ngành cũ",1,1,false,false,List.of(new PhamViNhomDtos.ChuongTrinh("3","CT01","CTĐT cũ","CN","1","2510")));
  String total=new BigDecimal("123456789012345678").multiply(BigDecimal.valueOf(count)).toPlainString();String budget=new BigDecimal(total).subtract(new BigDecimal("10000")).toPlainString();
  var fund=new XepHangKetQua.QuyDaDung("1","2","4","7","tag",count,"1000000","0",budget,budget,group);
  var manifest=new XepHangKetQua.Manifest(1,HASH,List.of(new XepHangKetQua.Nhom(fund,ids,ids,count,count,0,0,total,"-10000")));
  var summary=new KetQuaDtos.TongHopNhom(group,"4","7","2",count,count,0,0,count,"1000000",budget,total,"-10000");
  var selection=new KetQuaDtos.DaLuu("11","8",1,UUID.randomUUID(),HASH,ids.stream().map(String::valueOf).toList(),List.of(summary),count,total,"9",NOW);
  return new NguCanh(new ChiTiet("12","8","11",BanXuatExcel.VERSION,"9",NOW),selection,manifest,1,7,Set.copyOf(ids));
 }
 static KetQuaRepository.Dong row(long id){return rowWithSource(id,"{\"studentNumber\":\"00123\",\"studentName\":\"=HYPERLINK(\\\"https://invalid\\\",\\\"x\\\")\"}");}
 static KetQuaRepository.Dong rowWithSource(long id,String source){return new KetQuaRepository.Dong(id,id,1,4,7,3,2,new BigDecimal("8.50"),new BigDecimal("90"),new BigDecimal("1000000"),"DAT",null,2,"DAT","A",new BigDecimal("1.5"),"1500000",new BigDecimal("123456789012345678"),source,null,null,List.of());}
 @Test void exactVersionWorkbookKeepsStringsPrecisionOrderAndNegativeFundAndDeletesTemporaryOutput()throws Exception{
  var renderer=new BanXuatExcel();var file=renderer.tao(context(2),ids->ids.stream().map(BanXuatExcelTest::row).toList());var path=file.path();byte[] bytes;
  try(file;var out=new ByteArrayOutputStream()){assertThat(Files.exists(path)).isTrue();file.saoChep(out);bytes=out.toByteArray();assertThat(Files.exists(path)).isFalse();}
  assertThat(Files.exists(path)).isFalse();
  try(var book=WorkbookFactory.create(new ByteArrayInputStream(bytes))){
   assertThat(book.getNumberOfSheets()).isEqualTo(2);var sheet=book.getSheet("Danh sách");assertThat(sheet.getRow(0).getLastCellNum()).isEqualTo((short)11);
   assertThat(sheet.getRow(1).getCell(0).getNumericCellValue()).isEqualTo(1);assertThat(sheet.getRow(2).getCell(0).getNumericCellValue()).isEqualTo(2);
   assertThat(sheet.getRow(1).getCell(1).getStringCellValue()).isEqualTo("00123");assertThat(sheet.getRow(1).getCell(2).getCellType()).isEqualTo(CellType.STRING);
   assertThat(sheet.getRow(1).getCell(2).getStringCellValue()).startsWith("=HYPERLINK");assertThat(sheet.getRow(1).getCell(4).getStringCellValue()).isEqualTo("CTĐT cũ");
   assertThat(sheet.getRow(1).getCell(10).getCellType()).isEqualTo(CellType.STRING);assertThat(sheet.getRow(1).getCell(10).getStringCellValue()).isEqualTo("123456789012345678");
   assertThat(book.getSheet("Quỹ nhóm").getRow(1).getCell(12).getNumericCellValue()).isEqualTo(-10000);
  }
 }
 @Test void readsOnlySavedIdsInBatchesOfAtMostTwoHundred()throws Exception{
  var calls=new AtomicInteger();try(var file=new BanXuatExcel().tao(context(405),ids->{assertThat(ids).hasSizeLessThanOrEqualTo(200);calls.incrementAndGet();return ids.stream().map(BanXuatExcelTest::row).toList();})){assertThat(file.kichThuoc()).isPositive();}assertThat(calls.get()).isEqualTo(3);
 }
 @Test void failureDoesNotProduceSuccessfulWorkbook() {
  assertThatThrownBy(()->new BanXuatExcel().tao(context(1),ids->{throw new IllegalStateException("SYN data read failed");})).hasMessage("SYN data read failed");
 }
 @Test void spoolDisposalFailureCannotReturnSuccessfulFile()throws Exception{
  var book=mock(org.apache.poi.xssf.streaming.SXSSFWorkbook.class,RETURNS_DEEP_STUBS);when(book.dispose()).thenReturn(false);
  assertThatThrownBy(()->new BanXuatExcel(()->book).tao(context(0),ids->List.of())).isInstanceOf(IOException.class).hasMessage("Cannot remove temporary workbook data");verify(book).close();
 }
 @Test void nullHistoricalIdentityRemainsBlankAndIsNotInventedFromCurrentSource()throws Exception{
  try(var file=new BanXuatExcel().tao(context(1),ids->List.of(rowWithSource(1,"{\"studentNumber\":null,\"studentName\":null}")));var out=new ByteArrayOutputStream()){
   file.saoChep(out);try(var book=WorkbookFactory.create(new ByteArrayInputStream(out.toByteArray()))){assertThat(book.getSheet("Danh sách").getRow(1).getCell(1).getCellType()).isEqualTo(CellType.BLANK);assertThat(book.getSheet("Danh sách").getRow(1).getCell(2).getCellType()).isEqualTo(CellType.BLANK);}
  }
 }
 @Test void corruptHistoryAndUnknownRendererDoNotFallBackToCurrentValues(){
  assertThatThrownBy(()->new BanXuatExcel().tao(context(1),ids->List.of(rowWithSource(1,"{\"studentName\":123}")))).hasMessage("RESULT_INTEGRITY_FAILED");
  var c=context(1);var e=c.export();var bad=new NguCanh(new ChiTiet(e.id(),e.runId(),e.selectionId(),"unknown",e.createdBy(),e.createdAt()),c.selection(),c.manifest(),c.generation(),c.roundId(),c.selectedIds());
  assertThatThrownBy(()->new BanXuatExcel().tao(bad,ids->{throw new AssertionError("Unknown renderer must not read data");})).hasMessage("RESULT_INTEGRITY_FAILED");
 }
}
