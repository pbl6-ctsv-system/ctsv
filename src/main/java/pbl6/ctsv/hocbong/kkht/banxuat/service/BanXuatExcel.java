package pbl6.ctsv.hocbong.kkht.banxuat.service;

import com.fasterxml.jackson.databind.*;
import java.io.*;
import java.math.BigDecimal;
import pbl6.ctsv.hocbong.kkht.xet.service.TongTienHocBong;
import java.nio.file.*;
import java.util.*;
import java.util.function.Function;
import java.util.function.Supplier;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.banxuat.dto.BanXuatDtos.NguCanh;
import pbl6.ctsv.hocbong.kkht.xet.repository.KetQuaRepository;
import pbl6.ctsv.hocbong.kkht.xet.service.XepHangKetQua;

/** Renderer version is retained for historical downloads. No storage/DB dependencies. */
public final class BanXuatExcel {
 public static final String VERSION="KKHT-PRE-COUNCIL-1";
 public static final String CONTENT_TYPE="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
 private static final ObjectMapper JSON=new ObjectMapper();
 private final Supplier<SXSSFWorkbook> workbooks;
 static final class ProgrammeIndex{
  private final Map<XepHangKetQua.Nhom,Map<String,String>> names=new IdentityHashMap<>();
  String name(XepHangKetQua.Nhom group,long id){
   var map=names.computeIfAbsent(group,g->{
    var values=new HashMap<String,String>();
    for(var p:g.fund().group().programmes())values.putIfAbsent(p.id(),p.name());
    return values;
   });
   if(!map.containsKey(""+id))throw invalid();
   return map.get(""+id);
  }
 }
 public BanXuatExcel(){this(()->new SXSSFWorkbook(100));}
 BanXuatExcel(Supplier<SXSSFWorkbook> workbooks){this.workbooks=workbooks;}
 public static final class TepTam implements AutoCloseable {
  private final Path path;
  TepTam(Path path){this.path=path;}
  public long kichThuoc()throws IOException{return Files.size(path);}
  public void saoChep(OutputStream output)throws IOException{try(var channel=Files.newByteChannel(path,StandardOpenOption.READ,StandardOpenOption.DELETE_ON_CLOSE);var input=java.nio.channels.Channels.newInputStream(channel)){input.transferTo(output);}}
  Path path(){return path;}
  @Override public void close()throws IOException{Files.deleteIfExists(path);}
 }
 public TepTam tao(NguCanh context,Function<List<Long>,List<KetQuaRepository.Dong>> reader)throws IOException{
  if(!VERSION.equals(context.export().templateVersion()))throw invalid();
  var path=Files.createTempFile("ctsv-hb-export-",".xlsx");boolean complete=false;
  try{
   try(var book=workbooks.get()){book.setCompressTempFiles(true);
    try{
   book.setCompressTempFiles(true);
   var header=book.createCellStyle();header.setFillForegroundColor(IndexedColors.DARK_BLUE.getIndex());header.setFillPattern(FillPatternType.SOLID_FOREGROUND);
   var font=book.createFont();font.setBold(true);font.setColor(IndexedColors.WHITE.getIndex());header.setFont(font);
   var decimal=book.createCellStyle();decimal.setDataFormat(book.createDataFormat().getFormat("#,##0.############"));
   var students=book.createSheet("Danh sách");
   headings(students,header,"Thứ tự","MSSV","Họ tên","Khóa","CTĐT","Khoa","ĐTBHB","ĐRL","Kết quả","HB Loại","Giá trị HB");
   int[] widths={10,17,30,12,42,32,12,12,18,12,25};for(int i=0;i<widths.length;i++)students.setColumnWidth(i,widths[i]*256);
   var programmes=new ProgrammeIndex();
   var groups=new HashMap<Long,XepHangKetQua.Nhom>();var ranks=new HashMap<Long,Integer>();
   for(var group:context.manifest().groups()){
    if(group.fund().group()==null)throw invalid();
    for(int i=0;i<group.eligibleResultIds().size();i++){long id=group.eligibleResultIds().get(i);if(groups.put(id,group)!=null)throw invalid();ranks.put(id,i+1);}
   }
   var ids=context.selection().resultIds().stream().map(Long::valueOf).toList();
   var totals=new HashMap<String,BigDecimal>();var unknownGroups=new HashSet<String>();var counts=new HashMap<String,Integer>();int index=1;
   for(int first=0;first<ids.size();first+=200){
     if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException();
    var batch=ids.subList(first,Math.min(first+200,ids.size()));var rows=reader.apply(batch);
    if(!rows.stream().map(KetQuaRepository.Dong::id).toList().equals(batch))throw invalid();
    for(var value:rows){
     var group=groups.get(value.id());if(group==null||!"DAT".equals(value.status())||value.amount()==null&&value.format()<5||value.level()==null||value.cohortId()!=Long.parseLong(group.fund().cohortId())||value.groupId()!=Long.parseLong(group.fund().groupId()))throw invalid();
     var labels=group.fund().group();var programme=programmes.name(group,value.programmeId());
     JsonNode source;try{source=JSON.readTree(value.sourceBasis());}catch(Exception e){throw invalid();}
     if(source==null||!source.isObject())throw invalid();
     var row=students.createRow(index++);Object[] cells={ranks.get(value.id()),text(source,"studentNumber"),text(source,"studentName"),labels.cohortCode(),programme,labels.facultyName(),value.average(),value.conduct(),"Đủ điều kiện",value.level(),value.amount()};
     for(int i=0;i<cells.length;i++)cell(row,i,cells[i],decimal);
     String key=group.fund().cohortId()+":"+group.fund().groupId();counts.merge(key,1,Integer::sum);if(value.amount()==null)unknownGroups.add(key);else totals.merge(key,value.amount(),BigDecimal::add);
    }
   }
   students.setAutoFilter(new CellRangeAddress(0,Math.max(0,index-1),0,10));
   var funds=book.createSheet("Quỹ nhóm");
   headings(funds,header,"Khóa","Khoa","Ngành","CTĐT","Tổng SV","Đủ điều kiện","Không đạt","Không xét","Đã chọn","Tổng học phí đã nộp","Ngân sách nhóm","Tổng tiền đã chọn","Còn lại");
   for(int i=0;i<13;i++)funds.setColumnWidth(i,(i==3?65:i==1||i==2?30:i>=9?27:16)*256);
   int groupRow=1;var seen=new HashSet<String>();BigDecimal total=BigDecimal.ZERO;
   for(var summary:context.selection().groups()){
    String key=summary.cohortId()+":"+summary.groupId();if(!seen.add(key))throw invalid();
    var g=context.manifest().groups().stream().filter(n->n.fund().cohortId().equals(summary.cohortId())&&n.fund().groupId().equals(summary.groupId())).findFirst().orElseThrow(BanXuatExcel::invalid);
    var amount=unknownGroups.contains(key)?null:totals.getOrDefault(key,BigDecimal.ZERO);var budget=new BigDecimal(g.fund().budget());
    if(!Objects.equals(summary.group(),g.fund().group())||!g.fund().versionId().equals(summary.fundVersionId())||summary.selectedCount()!=counts.getOrDefault(key,0)||summary.studentCount()!=g.studentCount()||summary.eligibleCount()!=g.eligibleCount()||summary.failedCount()!=g.failedCount()||summary.notAssessedCount()!=g.notAssessedCount()
      ||!TongTienHocBong.bang(amount,summary.totalAmount())||budget.compareTo(new BigDecimal(summary.budget()))!=0||!TongTienHocBong.bang(TongTienHocBong.conLai(g.fund().budget(),amount),summary.remaining())||new BigDecimal(summary.totalTuition()).compareTo(new BigDecimal(g.fund().totalTuition()))!=0)throw invalid();
    total=total==null||amount==null?null:total.add(amount);var labels=g.fund().group();var row=funds.createRow(groupRow++);
    Object[] values={labels.cohortCode(),labels.facultyName(),labels.groupName(),String.join("; ",labels.programmes().stream().map(p->p.name()).toList()),summary.studentCount(),summary.eligibleCount(),summary.failedCount(),summary.notAssessedCount(),summary.selectedCount(),new BigDecimal(summary.totalTuition()),budget,amount,TongTienHocBong.doc(summary.remaining())};
    for(int i=0;i<values.length;i++)cell(row,i,values[i],decimal);
   }
   if(seen.size()!=context.manifest().groups().size()||!TongTienHocBong.bang(total,context.selection().totalAmount())||ids.size()!=context.selection().selectedCount())throw invalid();
   funds.setAutoFilter(new CellRangeAddress(0,Math.max(0,groupRow-1),0,12));
   try(var output=Files.newOutputStream(path)){book.write(output);}
    }finally{if(!book.dispose())throw new IOException("Cannot remove temporary workbook data");}
   }
   complete=true;return new TepTam(path);
  }finally{if(!complete)Files.deleteIfExists(path);}
 }
 static void headings(Sheet sheet,CellStyle style,String... labels){sheet.createFreezePane(0,1);var row=sheet.createRow(0);for(int i=0;i<labels.length;i++){var cell=row.createCell(i,CellType.STRING);cell.setCellValue(labels[i]);cell.setCellStyle(style);}}
 static String text(JsonNode source,String field){var v=source.get(field);if(v==null||v.isNull())return null;if(!v.isTextual())throw invalid();return v.textValue();}
 static void cell(Row row,int index,Object value,CellStyle decimal){
  var cell=row.createCell(index);if(value==null)return;
  if(value instanceof Integer number){cell.setCellValue(number);return;}
  if(value instanceof BigDecimal number){double candidate=number.doubleValue();if(number.stripTrailingZeros().precision()<=15&&Double.isFinite(candidate)&&BigDecimal.valueOf(candidate).compareTo(number)==0){cell.setCellValue(candidate);cell.setCellStyle(decimal);}else cell.setCellValue(number.stripTrailingZeros().toPlainString());return;}
  // Explicit STRING cells never turn untrusted names/MSSV into formulas or hyperlinks.
  cell.setCellValue(value.toString());
 }
 private static HocBongFailure invalid(){return new HocBongFailure(409,"RESULT_INTEGRITY_FAILED");}
}
