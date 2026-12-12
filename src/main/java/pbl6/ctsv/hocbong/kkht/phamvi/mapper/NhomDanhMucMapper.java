package pbl6.ctsv.hocbong.kkht.phamvi.mapper;

import pbl6.ctsv.hocbong.kkht.cauhinh.nhomctdt.dto.NhomCtdtDtos.ChiTiet;
import pbl6.ctsv.hocbong.kkht.phamvi.dto.PhamViNhomDtos.Nhom;

/** Maps an explicitly configured group. Never infers membership from internal majors. */
public final class NhomDanhMucMapper {
 public Nhom map(ChiTiet g,int selected){
  return new Nhom(g.cohortId(),g.cohortCode(),g.admissionYear(),g.facultyId(),g.facultyCode(),g.facultyName(),
   g.nationalMajorId(),g.nationalMajorCode(),g.nationalMajorName(),g.id(),g.name(),selected,g.membershipRevision(),
   selected!=g.membershipRevision()||g.deleted(),g.deleted(),g.programmes());
 }
}
