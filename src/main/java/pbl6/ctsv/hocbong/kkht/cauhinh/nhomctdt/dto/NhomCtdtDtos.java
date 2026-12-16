package pbl6.ctsv.hocbong.kkht.cauhinh.nhomctdt.dto;
import java.util.List;
import pbl6.ctsv.hocbong.kkht.phamvi.dto.PhamViNhomDtos.ChuongTrinh;
public final class NhomCtdtDtos {
 public record KhoaHoc(String id,String code,String year){}
 public record Khoa(String id,String code,String name){}
 public record Nganh(String id,String code,String name,String facultyId,String facultyCode,String facultyName,boolean present){}
 public record LuaChon(ChuongTrinh programme,String ownerGroupId,String ownerGroupName,boolean selectable,String unavailableReason){}
 public record Nguon(String catalogRevision,List<KhoaHoc> cohorts,List<Khoa> faculties,List<Nganh> majors,List<LuaChon> programmes){}
 public record SoDu(String semesterId,String semesterCode,String semesterName,String amount){}
 public record ChiTiet(String id,String name,String cohortId,String cohortCode,Integer admissionYear,String facultyId,String facultyCode,String facultyName,String nationalMajorId,String nationalMajorCode,String nationalMajorName,int membershipRevision,boolean deleted,boolean editable,String lockReason,boolean sourceAvailable,List<ChuongTrinh> programmes,SoDu openingBalance){}
 public record View(ChiTiet body,String etag){}
 public record Created(View view,boolean replayed){}
 public record Trang(List<ChiTiet> items,int page,int size,long totalElements){}
 public record Lenh(String requestId,String groupId){}
 private NhomCtdtDtos(){}
}
