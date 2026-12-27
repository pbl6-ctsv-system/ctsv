package pbl6.ctsv.foundation.api;

import java.util.List;

/** Configuration metadata only. Caller owns the transaction; no student/academic/financial scan. */
public interface NhomCtdtDanhMucSource {
 record KhoaHoc(long id,String code,String year) {}
 record Khoa(long id,String code,String name) {}
 record Nganh(long id,String code,String name,Long facultyId,String facultyCode,String facultyName,boolean present) {}
 record ChuongTrinh(long id,String code,String name,Long nationalMajorId,String year,String type,
  Long startSemesterId,String startSemesterCode,boolean startPresent,
  Long facultyId,String facultyCode,String facultyName,boolean facultyPresent) {
  /** Legacy projections have no faculty evidence; never infer it from their national-major ID. */
  public ChuongTrinh(long id,String code,String name,Long nationalMajorId,String year,String type,
    Long startSemesterId,String startSemesterCode,boolean startPresent) {
   this(id,code,name,nationalMajorId,year,type,startSemesterId,startSemesterCode,startPresent,null,null,null,false);
  }
 }
 record DanhMuc(String revision,List<KhoaHoc> cohorts,List<Khoa> faculties,List<Nganh> majors,List<ChuongTrinh> programmes) {
  public DanhMuc{cohorts=List.copyOf(cohorts);faculties=List.copyOf(faculties);majors=List.copyOf(majors);programmes=List.copyOf(programmes);}
 }
 DanhMuc doc();
 /** Return only labels referenced on a page. Full validation still uses doc(). */
 DanhMuc labels(List<Long> cohorts,List<Long> faculties,List<Long> majors,List<Long> programmes);
 /** Filter-independent source stamp for comparing scope pages and save requests. */
 String scopeStamp();
}
