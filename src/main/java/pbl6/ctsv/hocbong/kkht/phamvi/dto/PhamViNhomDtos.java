package pbl6.ctsv.hocbong.kkht.phamvi.dto;

import java.util.List;

/** Scope5 metadata. IDs identify different Foundation domains explicitly. */
public final class PhamViNhomDtos {
    public record ChuongTrinh(String id,String code,String name,String programType,String startSemesterId,String startSemesterCode) {}
    public record Nhom(String cohortId,String cohortCode,Integer admissionYear,String facultyId,String facultyCode,String facultyName,
            String nationalMajorId,String nationalMajorCode,String nationalMajorName,String internalMajorId,String internalMajorCode,String internalMajorName,
            List<ChuongTrinh> programmes) { public Nhom {programmes=List.copyOf(programmes);} }
    public record LuaChon(Nhom group,boolean selectable,String unavailableReason) {}
    public record Catalog(int formatVersion,String catalogRevision,List<LuaChon> items,int page,int size,long totalElements) {
        public Catalog {items=List.copyOf(items);}
    }
    public record PhamVi(int formatVersion,String id,int revision,String mode,String catalogRevision,String membershipRevision,
            List<Nhom> groups,Integer studentCount) {public PhamVi {groups=List.copyOf(groups);} }
    private PhamViNhomDtos() {}
}
