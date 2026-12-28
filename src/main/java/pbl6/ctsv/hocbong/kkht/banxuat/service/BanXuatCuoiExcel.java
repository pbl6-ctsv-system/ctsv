package pbl6.ctsv.hocbong.kkht.banxuat.service;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import com.fasterxml.jackson.databind.ObjectMapper;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import java.util.*;
import java.util.function.Function;
import pbl6.ctsv.hocbong.kkht.xet.service.XepHangKetQua;
import pbl6.ctsv.hocbong.kkht.xet.repository.KetQuaRepository;
import pbl6.ctsv.hocbong.kkht.hoidong.service.HoiDongEngine.Dong;

/** Stateless final workbook; consumes only the accepted confirmed revision. */
public final class BanXuatCuoiExcel {
 public record KeHoach(List<XepHangKetQua.Nhom> groups,List<Long> ids,Map<Long,Dong> decisions){
  public KeHoach{groups=List.copyOf(groups);ids=List.copyOf(ids);decisions=Map.copyOf(decisions);}
 }
 public record ChiTietDong(KetQuaRepository.Dong automatic,String className){}
 public static KeHoach lap(XepHangKetQua.Manifest manifest,List<Dong> rows,Long groupId){
  var universe=new HashMap<Long,Long>();
  for(var group:manifest.groups())for(long id:group.eligibleResultIds())if(universe.put(id,Long.valueOf(group.fund().groupId()))!=null)throw invalid();
  var all=new HashMap<Long,Dong>();
  for(var row:rows){
   if(!Objects.equals(universe.get(row.resultId()),row.groupId())||all.put(row.resultId(),row)!=null||!Set.of("CAP","KHONG_CAP").contains(row.decision())||row.finalAmount()==null||row.finalAmount().signum()<0||row.finalAmount().stripTrailingZeros().scale()>0||row.finalAmount().precision()>38||row.decision().equals("KHONG_CAP")&&row.finalAmount().signum()!=0)throw invalid();
  }
  if(all.size()!=universe.size())throw invalid();
  var groups=manifest.groups().stream().filter(g->groupId==null||g.fund().groupId().equals(""+groupId)).toList();
  if(groupId!=null&&groups.isEmpty())throw HocBongFailure.invalid("groupId");
  var ids=groups.stream().flatMap(g->g.eligibleResultIds().stream()).filter(id->all.get(id).decision().equals("CAP")).toList();
  var selected=new LinkedHashMap<Long,Dong>();ids.forEach(id->selected.put(id,all.get(id)));
  return new KeHoach(groups,ids,selected);
 }
 public BanXuatExcel.TepTam tao(KeHoach plan,Function<List<Long>,List<ChiTietDong>> reader)throws IOException{
  var path=Files.createTempFile("ctsv-hb-final-",".xlsx");boolean complete=false;
  try{
   try(var book=new SXSSFWorkbook(100)){book.setCompressTempFiles(true);var programmes=new BanXuatExcel.ProgrammeIndex();
    try{
     book.setCompressTempFiles(true);
     var header=book.createCellStyle();var font=book.createFont();font.setBold(true);header.setFont(font);
     var decimal=book.createCellStyle();decimal.setDataFormat(book.createDataFormat().getFormat("#,##0.############"));
     var students=book.createSheet("Danh sách");
     BanXuatExcel.headings(students,header,"Thứ tự","MSSV","Họ tên","Lớp","Khóa","CTĐT","Khoa","ĐTBHB","ĐRL","Kết quả","HB Loại","Giá trị HB");
     int[] widths={10,17,30,18,12,42,32,12,12,18,12,25};for(int i=0;i<widths.length;i++)students.setColumnWidth(i,widths[i]*256);
     var groupByResult=new HashMap<Long,XepHangKetQua.Nhom>();var rank=new HashMap<Long,Integer>();
     for(var group:plan.groups())for(int i=0;i<group.eligibleResultIds().size();i++){long id=group.eligibleResultIds().get(i);groupByResult.put(id,group);rank.put(id,i+1);}
     int index=1;var json=new ObjectMapper();
     for(int first=0;first<plan.ids().size();first+=200){
     if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException();
      var ids=plan.ids().subList(first,Math.min(first+200,plan.ids().size()));var rows=reader.apply(ids);
      if(!rows.stream().map(v->v.automatic().id()).toList().equals(ids))throw invalid();
      for(var detail:rows){var value=detail.automatic();var decision=plan.decisions().get(value.id());var g=groupByResult.get(value.id());
       if(g==null||decision==null||value.studentId()!=decision.studentId()||value.term()!=decision.semesterId()||value.groupId()!=decision.groupId()||!"DAT".equals(value.status())||!Objects.equals(value.level(),decision.autoLevel()))throw invalid();
       var labels=g.fund().group();if(labels==null||!g.fund().cohortId().equals(""+value.cohortId()))throw invalid();
       var programme=programmes.name(g,value.programmeId());
       com.fasterxml.jackson.databind.JsonNode source;try{source=json.readTree(value.sourceBasis());}catch(Exception e){throw invalid();}if(source==null||!source.isObject())throw invalid();
       Object[] values={rank.get(value.id()),BanXuatExcel.text(source,"studentNumber"),BanXuatExcel.text(source,"studentName"),detail.className(),labels.cohortCode(),programme,labels.facultyName(),value.average(),value.conduct(),"Cấp",value.level(),decision.finalAmount()};
       var row=students.createRow(index++);for(int i=0;i<values.length;i++)BanXuatExcel.cell(row,i,values[i],decimal);
      }
     }
     students.setAutoFilter(new CellRangeAddress(0,Math.max(0,index-1),0,11));
     var funds=book.createSheet("Quỹ nhóm");BanXuatExcel.headings(funds,header,"Khóa","Nhóm CTĐT","Cấp","Ngân sách (VND)","Tiền cuối (VND)","Còn lại (VND)");
     for(int i=0;i<6;i++)funds.setColumnWidth(i,(i==1?45:27)*256);
     int groupIndex=1;for(var g:plan.groups()){
      var awarded=g.eligibleResultIds().stream().filter(plan.decisions()::containsKey).map(plan.decisions()::get).toList();var total=awarded.stream().map(Dong::finalAmount).reduce(BigDecimal.ZERO,BigDecimal::add);var budget=new BigDecimal(g.fund().budget());
      var row=funds.createRow(groupIndex++);Object[] values={g.fund().group().cohortCode(),g.fund().group().groupName(),awarded.size(),budget,total,budget.subtract(total)};for(int i=0;i<values.length;i++)BanXuatExcel.cell(row,i,values[i],decimal);
     }
     try(var output=Files.newOutputStream(path)){book.write(output);}
    }finally{if(!book.dispose())throw new IOException("Cannot remove temporary workbook data");}
   }
   complete=true;return new BanXuatExcel.TepTam(path);
  }finally{if(!complete)Files.deleteIfExists(path);}
 }
 private static HocBongFailure invalid(){return new HocBongFailure(409,"RESULT_INTEGRITY_FAILED");}
}
