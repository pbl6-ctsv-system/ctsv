package pbl6.ctsv.hocbong.kkht.xet.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.security.MessageDigest;
import java.util.*;
import pbl6.ctsv.foundation.api.HocVuHocBongTheoKySource;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.hocvu.validation.DuLieuTheoKyValidator;
import pbl6.ctsv.hocbong.kkht.cauhinh.quy.validation.CanCuQuyValidator;

/** Streams at most 200 students' facts at once. Persists references/digests, never another raw input copy. */
public final class DuLieuLanXetReader {
 public record TrangDaDung(long afterStudentId,String sourceRevision,List<Long> studentIds,Long nextAfterStudentId){public TrangDaDung{studentIds=List.copyOf(studentIds);}}
 public record BangKe(String sourceRevision,int total,List<TrangDaDung> pages,List<Long> studentIds,List<CanCuQuyValidator.Dong> financial,List<CanCuQuyValidator.BoQua> excludedStudents){
  public BangKe{pages=List.copyOf(pages);studentIds=List.copyOf(studentIds);financial=List.copyOf(financial);excludedStudents=List.copyOf(excludedStudents);}
 }
 private final HocVuHocBongTheoKySource source;private final ObjectMapper json;private final boolean split;private final boolean signedPaid;private final boolean optionalTuition;private final boolean warnings;
 public DuLieuLanXetReader(HocVuHocBongTheoKySource source,ObjectMapper json){this(source,json,false);}
 public DuLieuLanXetReader(HocVuHocBongTheoKySource source,ObjectMapper json,boolean split){this(source,json,split,false);}
 public DuLieuLanXetReader(HocVuHocBongTheoKySource source,ObjectMapper json,boolean split,boolean signedPaid){this(source,json,split,signedPaid,false);}
 public DuLieuLanXetReader(HocVuHocBongTheoKySource source,ObjectMapper json,boolean split,boolean signedPaid,boolean optionalTuition){this(source,json,split,signedPaid,optionalTuition,false);}
 public DuLieuLanXetReader(HocVuHocBongTheoKySource source,ObjectMapper json,boolean split,boolean signedPaid,boolean optionalTuition,boolean warnings){this.source=source;this.json=json;this.split=split;this.signedPaid=signedPaid;this.optionalTuition=optionalTuition;this.warnings=warnings;}
 public BangKe lap(long term,List<Long> programmes,boolean graduation,boolean courses,String filter){
  var pages=new ArrayList<TrangDaDung>();var ids=new ArrayList<Long>();var fees=new ArrayList<CanCuQuyValidator.Dong>();var skipped=new ArrayList<CanCuQuyValidator.BoQua>();long after=0;
  while(true){var page=doc(term,programmes,after);var d=page.duLieu();
   kiemTra(d,graduation,courses,filter);
   pages.add(new TrangDaDung(after,d.phienDuLieu(),page.sinhVienIds(),page.nextAfterStudentId()));ids.addAll(page.sinhVienIds());
   if(!warnings){var financial=optionalTuition?new CanCuQuyValidator().kiemTraChoLanXet(d,new TreeSet<>(programmes)):new CanCuQuyValidator().kiemTra(d,new TreeSet<>(programmes),signedPaid);
    fees.addAll(financial.rows());skipped.addAll(financial.excludedStudents());}
   if(page.nextAfterStudentId()==null)break;after=page.nextAfterStudentId();
  }
  return new BangKe(revision(term,programmes,pages),ids.size(),pages,ids,fees,skipped);
 }
 /** Each saved fund has its own programme boundary and exclusion reasons. Never union their bases. */
 public CanCuQuyValidator.KetQua lapTaiChinh(long term,List<Long> programmes){
   var fees=new ArrayList<CanCuQuyValidator.Dong>();var skipped=new ArrayList<CanCuQuyValidator.BoQua>();
   var financialReader=new DuLieuLanXetReader(source,json,true,true,true);long cursor=0;
   while(true){var page=financialReader.doc(term,programmes,cursor);var d=page.duLieu();var checked=new CanCuQuyValidator().kiemTraChoQuy(d,new TreeSet<>(programmes));fees.addAll(checked.rows());skipped.addAll(checked.excludedStudents());
    for(var exclusion:checked.excludedStudents()){
     long student=Long.parseLong(exclusion.studentId());var aa=d.hocVu().stream().map(HocVuHocBongTheoKySource.HocVu::hocVu).filter(a->a.sinhVienId()==student&&a.chuongTrinhId()!=null&&programmes.contains(a.chuongTrinhId())).toList();
     for(long p:aa.stream().map(a->a.chuongTrinhId()).distinct().toList())fees.add(new CanCuQuyValidator.Dong(student,aa.getFirst().id(),p,null,java.math.BigDecimal.ZERO));
    }
    if(page.nextAfterStudentId()==null)break;cursor=page.nextAfterStudentId();
   }
   return new CanCuQuyValidator.KetQua(fees,fees.stream().map(CanCuQuyValidator.Dong::amount).reduce(java.math.BigDecimal.ZERO,java.math.BigDecimal::add),skipped);
 }
 public HocVuHocBongTheoKySource.Trang doc(long term,List<Long> programmes,long after){
  final HocVuHocBongTheoKySource.Trang page;
  try{page=warnings?source.docTrangCanhBao(term,programmes,after,200):split?source.docTrangHocPhiTach(term,programmes,after,200):source.docTrang(term,programmes,after,200);}catch(UnsupportedOperationException e){throw new HocBongFailure(503,"ENGINE_VERSION_UNAVAILABLE");}
  if(page==null||page.duLieu()==null||page.duLieu().hocKyId()!=term||!canonical(page.duLieu().phienDuLieu())||page.sinhVienIds().size()>200)throw invalid();
  long previous=after;for(Long id:page.sinhVienIds()){if(id==null||id<=previous)throw invalid();previous=id;}
  var next=page.nextAfterStudentId();if(next!=null&&(page.sinhVienIds().size()!=200||next!=previous))throw invalid();
  var values=new TreeSet<Long>();for(var student:page.duLieu().sinhVien())if(!values.add(student.id()))throw invalid();
  if(!values.equals(new TreeSet<>(page.sinhVienIds())))throw invalid();
  var metadata=new TreeSet<Long>();for(var p:page.duLieu().chuongTrinh())if(!metadata.add(p.id()))throw invalid();
  if(!metadata.equals(new TreeSet<>(programmes)))throw invalid();
  return page;
 }
 public void kiemTra(HocVuHocBongTheoKySource.DuLieu data,boolean graduation,boolean courses,String filter){
  if(warnings){new HocVuXet(data).kiemTra(graduation,courses,filter);return;}
  if(!new DuLieuTheoKyValidator().kiemTra(data,graduation,courses,filter,signedPaid,optionalTuition).hopLe())throw new HocBongFailure(409,"PREPARED_DATA_NOT_READY");
 }
 public String revision(long term,List<Long> programmes,List<TrangDaDung> pages){try{
  return Base64.getUrlEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsBytes(List.of(warnings?"hocbong:run-source:pages-5":optionalTuition?"hocbong:run-source:pages-4":signedPaid?"hocbong:run-source:pages-3":split?"hocbong:run-source:pages-2":"hocbong:run-source:pages-1",term,programmes,pages))));
 }catch(Exception e){throw new IllegalStateException("Cannot fingerprint run pages",e);}}
 private static boolean canonical(String s){try{return s!=null&&s.length()==43&&Base64.getUrlEncoder().withoutPadding().encodeToString(Base64.getUrlDecoder().decode(s)).equals(s);}catch(IllegalArgumentException e){return false;}}
 private static HocBongFailure invalid(){return new HocBongFailure(503,"DEPENDENCY_UNAVAILABLE");}
}
