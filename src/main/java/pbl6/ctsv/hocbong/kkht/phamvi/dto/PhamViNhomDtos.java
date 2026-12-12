package pbl6.ctsv.hocbong.kkht.phamvi.dto;

import java.util.List;

/** Configured group identity; selected revision is separate from current membership. */
public final class PhamViNhomDtos {
 public record ChuongTrinh(String id,String code,String name,String programType,String startSemesterId,String startSemesterCode) {}
 public record Nhom(String cohortId,String cohortCode,Integer admissionYear,String facultyId,String facultyCode,String facultyName,
  String nationalMajorId,String nationalMajorCode,String nationalMajorName,String groupId,String groupName,
  int membershipRevision,int currentMembershipRevision,boolean membershipChanged,boolean deleted,List<ChuongTrinh> programmes) {
  public Nhom {programmes=List.copyOf(programmes);}
 }
 public record LuaChon(Nhom group,boolean selectable,String unavailableReason) {}
 public record Catalog(String catalogRevision,List<LuaChon> items,int page,int size,long totalElements) {public Catalog{items=List.copyOf(items);}}
 public record PhamVi(String id,int revision,String mode,String catalogRevision,String membershipRevision,List<Nhom> groups) {public PhamVi{groups=List.copyOf(groups);}}
 private PhamViNhomDtos() {}
}
