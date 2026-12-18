package pbl6.ctsv.hocbong.kkht.xet.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.util.*;
import java.util.function.ToLongFunction;
import pbl6.ctsv.foundation.api.HocVuHocBongTheoKySource;
import pbl6.ctsv.foundation.api.HocVuHocBongSource;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.cauhinh.quy.validation.CanCuQuyValidator;

/** FULL-5: individual academic anomalies are immutable result evidence, not a failed batch. */
public final class HocVuXet {
 public static final String VERSION="ACADEMIC_WARNINGS_1";
 public record HocVu(String id,String programmeId,String academicAverage,String conductRaw,Boolean graduationEligible) {}
 public record MonCanXem(String id,String code,String name) {}
 public record CanCu(String version,String profileStatus,String assignedProgrammeId,List<HocVu> academicRows,List<String> issues,List<MonCanXem> missingCourseRows){
  public CanCu{academicRows=List.copyOf(academicRows);issues=List.copyOf(issues);missingCourseRows=List.copyOf(missingCourseRows);}
 }
 public record TaiChinh(boolean included,String contribution,List<String> reasons){public TaiChinh{reasons=List.copyOf(reasons);}}
 public record ChuanBi(DieuKienEngine.DauVao input,CanCu evidence,Long academicId,HocVuHocBongTheoKySource.HocPhi fee,String studentNumber,String studentName,TaiChinh financial) {}
 private final Map<Long,ChuanBi> values=new TreeMap<>();
 public HocVuXet(HocVuHocBongTheoKySource.DuLieu data){
  var programmes=new TreeMap<Long,HocVuHocBongSource.ChuongTrinh>();data.chuongTrinh().forEach(p->{if(programmes.put(p.id(),p)!=null)throw invalid();});
  var students=group(data.sinhVien(),HocVuHocBongTheoKySource.SinhVien::id);
  var academics=group(data.hocVu(),h->h.hocVu().sinhVienId());var fees=group(data.hocPhi(),HocVuHocBongTheoKySource.HocPhi::sinhVienId);
  var members=group(data.thanhVien(),HocVuHocBongTheoKySource.ThanhVien::sinhVienId);
  var grades=group(data.diemHocPhan(),HocVuHocBongSource.DiemHocPhan::sinhVienId);
  var financial=new CanCuQuyValidator().kiemTraChoQuy(data,programmes.keySet());var included=new HashMap<Long,CanCuQuyValidator.Dong>();financial.rows().forEach(r->included.put(r.studentId(),r));
  var skipped=new HashMap<Long,List<String>>();financial.excludedStudents().forEach(r->skipped.put(Long.parseLong(r.studentId()),r.reasons()));
  var ids=new TreeSet<Long>();ids.addAll(students.keySet());ids.addAll(academics.keySet());ids.addAll(members.keySet());ids.addAll(fees.keySet());ids.addAll(grades.keySet());
  for(long id:ids){
   var ss=students.getOrDefault(id,List.of());var aa=academics.getOrDefault(id,List.of());var ff=fees.getOrDefault(id,List.of());if(id<1||ff.size()>1)throw invalid();
   // The provider supplies one explicit routing membership; raw academic programmes stay separate.
   var routes=members.getOrDefault(id,List.of()).stream().map(HocVuHocBongTheoKySource.ThanhVien::chuongTrinhId).filter(programmes::containsKey).distinct().toList();
   if(routes.size()!=1)throw invalid();long programme=routes.getFirst();
   var a=aa.size()==1?aa.getFirst():null;var raw=a==null?null:a.hocVu();var p=programmes.get(programme);var fee=ff.isEmpty()?null:ff.getFirst();
   var hp=grades.getOrDefault(id,List.of()).stream().sorted(Comparator.comparingLong(HocVuHocBongSource.DiemHocPhan::id)).toList();
   var courses=hp.stream().map(c->new DieuKienEngine.HocPhan(c.id(),c.diemNguon(),c.hocLaiNguon())).toList();
   String profile=ss.isEmpty()?"MISSING":ss.size()>1?"AMBIGUOUS":ss.getFirst().hienDien()?"PRESENT":"NOT_PRESENT";
   var rows=aa.stream().map(HocVuHocBongTheoKySource.HocVu::hocVu).sorted(Comparator.comparingLong(HocVuHocBongSource.HocVu::id)).map(h->new HocVu(""+h.id(),h.chuongTrinhId()==null?null:""+h.chuongTrinhId(),TienHocBong.canonical(h.diemTrungBinhHocBong()),h.diemRenLuyenNguon(),aa.stream().filter(x->x.hocVu().id()==h.id()).findFirst().orElseThrow().duDieuKienTotNghiep())).toList();
   var issues=issues(profile,""+programme,rows,courses);
   var evidence=new CanCu(VERSION,profile,""+programme,rows,issues,hp.stream().filter(c->c.diemNguon()==null).map(c->new MonCanXem(""+c.id(),c.maHocPhan(),c.tenHocPhan())).toList());
   var fund=included.get(id);var money=new TaiChinh(fund!=null,TienHocBong.canonical(fund==null?BigDecimal.ZERO:fund.amount()),skipped.getOrDefault(id,List.of()));
   var input=new DieuKienEngine.DauVao(id,programme,raw==null?null:storedScore(raw.diemTrungBinhHocBong()),raw==null?null:conduct(raw.diemRenLuyenNguon()),a==null?null:a.duDieuKienTotNghiep(),p.loaiChuongTrinh(),new BigDecimal(money.contribution()),courses,fee==null?null:fee.hocPhi(),true,true,true);
   values.put(id,new ChuanBi(input,evidence,raw==null?null:raw.id(),fee,ss.size()==1?ss.getFirst().mssv():null,ss.size()==1?ss.getFirst().hoTen():null,money));
  }
 }
 public Set<Long> studentIds(){return Collections.unmodifiableSet(values.keySet());}
 public ChuanBi doc(long id){var value=values.get(id);if(value==null)throw invalid();return value;}
 public static Map<String,Object> canCu(ChuanBi v,String revision){
  var b=new LinkedHashMap<String,Object>();b.put("sourceRevision",revision);b.put("academicId",v.academicId()==null?null:""+v.academicId());b.put("tuitionId",v.fee()==null?null:""+v.fee().id());
  b.put("tuition",HocPhiXet.canCu(v.fee()));b.put("graduationEligible",v.input().duDieuKienTotNghiep());b.put("programType",v.input().loaiChuongTrinh());b.put("courses",v.input().hocPhan());
  b.put("studentNumber",v.studentNumber());b.put("studentName",v.studentName());b.put("academic",v.evidence());b.put("fundContribution",v.financial());return b;
 }
 public void kiemTra(boolean graduation,boolean courses,String filter){
  for(var v:values.values())if(!khongXet(v.evidence())){
   var i=v.input();if(graduation&&i.duDieuKienTotNghiep()==null||!"KHONG_LOC".equals(filter)&&!Set.of("CN","KS").contains(Objects.toString(i.loaiChuongTrinh(),"")))throw invalid();
   if(courses&&i.hocPhan().stream().anyMatch(c->c.diem()!=null&&!range(c.diem(),10)))throw invalid();
  }
 }
 public static DieuKienEngine.KetQua danhGia(ObjectMapper json,String policy,boolean graduation,String filter,DieuKienEngine.DauVao input,CanCu evidence){
  kiemTraCanCu(input,evidence);
  if(khongXet(evidence))return new DieuKienEngine.KetQua(input,"KHONG_XET","Không xét: "+lyDo(evidence.issues().stream().filter(HocVuXet::loaiTru).findFirst().orElseThrow()),List.of());
  return new DieuKienEngine(json).danhGiaCoCanhBao(policy,graduation,filter,input);
 }
 public static boolean khongXet(CanCu c){return c.issues().stream().anyMatch(HocVuXet::loaiTru);}
 private static boolean loaiTru(String s){return !Set.of("MISSING_COURSE_GRADES","NULL_COURSE_GRADE").contains(s);}
 public static void kiemTraCanCu(DieuKienEngine.DauVao input,CanCu c){
  if(c==null||!VERSION.equals(c.version())||!Set.of("PRESENT","NOT_PRESENT","MISSING","AMBIGUOUS").contains(c.profileStatus())||!Long.toString(input.chuongTrinhId()).equals(c.assignedProgrammeId())||!c.issues().equals(issues(c.profileStatus(),c.assignedProgrammeId(),c.academicRows(),input.hocPhan())))throw invalid();
  var a=c.academicRows().size()==1?c.academicRows().getFirst():null;
  if(!decimal(input.diemTrungBinh(),a==null?null:storedScore(decimal(a.academicAverage())))||!decimal(input.diemRenLuyen(),a==null?null:conduct(a.conductRaw()))||!Objects.equals(input.duDieuKienTotNghiep(),a==null?null:a.graduationEligible()))throw invalid();
  var nullIds=input.hocPhan().stream().filter(p->p.diem()==null).map(p->""+p.id()).toList();
  if(!nullIds.equals(c.missingCourseRows().stream().map(MonCanXem::id).toList()))throw invalid();
 }
 private static List<String> issues(String profile,String programme,List<HocVu> rows,List<DieuKienEngine.HocPhan> courses){
  var issues=new ArrayList<String>();
  if(!"PRESENT".equals(profile))issues.add(switch(profile){case "MISSING"->"MISSING_STUDENT";case "AMBIGUOUS"->"AMBIGUOUS_STUDENT";default->"SOURCE_NOT_PRESENT";});
  if(rows.isEmpty())issues.add("MISSING_ACADEMIC");else if(rows.size()>1)issues.add("AMBIGUOUS_ACADEMIC");else{
   var a=rows.getFirst();if(a.programmeId()==null)issues.add("MISSING_PERIOD_PROGRAMME");else if(!a.programmeId().equals(programme))issues.add("MISMATCHED_PERIOD_PROGRAMME");
   if(a.academicAverage()==null)issues.add("MISSING_ACADEMIC_AVERAGE");else if(!range(decimal(a.academicAverage()),10))issues.add("INVALID_ACADEMIC_AVERAGE");
   if(a.conductRaw()==null)issues.add("MISSING_CONDUCT_SCORE");else if(!a.conductRaw().matches("[0-9]{1,3}(\\.[0-9]{1,10})?")||conduct(a.conductRaw())==null||!range(conduct(a.conductRaw()),100))issues.add("INVALID_CONDUCT_SCORE");
  }
  if(courses.isEmpty())issues.add("MISSING_COURSE_GRADES");else if(courses.stream().anyMatch(c->c.diem()==null))issues.add("NULL_COURSE_GRADE");
  return List.copyOf(issues);
 }
 public static String lyDo(String issue){return switch(issue){
  case "MISSING_STUDENT"->"thiếu hồ sơ sinh viên";case "AMBIGUOUS_STUDENT"->"trùng hồ sơ sinh viên";case "SOURCE_NOT_PRESENT"->"sinh viên không còn hiện diện nguồn";
  case "MISSING_ACADEMIC"->"thiếu bản ghi học vụ trong kỳ";case "AMBIGUOUS_ACADEMIC"->"trùng bản ghi học vụ trong kỳ";
  case "MISSING_PERIOD_PROGRAMME"->"chưa xác định CTĐT học vụ trong kỳ";case "MISMATCHED_PERIOD_PROGRAMME"->"CTĐT học vụ không khớp phạm vi";
  case "MISSING_ACADEMIC_AVERAGE"->"chưa có điểm trung bình học bổng";case "INVALID_ACADEMIC_AVERAGE"->"điểm trung bình học bổng ngoài khoảng 0–10";
  case "MISSING_CONDUCT_SCORE"->"chưa có điểm rèn luyện";case "INVALID_CONDUCT_SCORE"->"điểm rèn luyện không hợp lệ hoặc ngoài khoảng 0–100";
  case "MISSING_COURSE_GRADES"->"chưa có bản ghi điểm học phần trong kỳ";case "NULL_COURSE_GRADE"->"có điểm học phần chưa có giá trị";default->throw invalid();};}
 private static BigDecimal storedScore(BigDecimal n){try{return n!=null&&n.setScale(10).precision()<=20?n:null;}catch(ArithmeticException e){return null;}}
 private static BigDecimal conduct(String raw){if(raw==null||!raw.matches("-?[0-9]+(\\.[0-9]{1,10})?"))return null;return storedScore(new BigDecimal(raw));}
 private static BigDecimal decimal(String n){return n==null?null:new BigDecimal(n);}
 private static boolean decimal(BigDecimal a,BigDecimal b){return a==null?b==null:b!=null&&a.compareTo(b)==0;}
 private static boolean range(BigDecimal v,int max){return v!=null&&v.signum()>=0&&v.compareTo(BigDecimal.valueOf(max))<=0;}
 private static <T> Map<Long,List<T>> group(List<T> rows,ToLongFunction<T> id){var r=new HashMap<Long,List<T>>();for(var row:rows)r.computeIfAbsent(id.applyAsLong(row),k->new ArrayList<>()).add(row);return r;}
 private static HocBongFailure invalid(){return new HocBongFailure(409,"PREPARED_DATA_NOT_READY");}
}
