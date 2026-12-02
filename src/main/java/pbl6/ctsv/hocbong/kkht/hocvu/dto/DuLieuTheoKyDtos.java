package pbl6.ctsv.hocbong.kkht.hocvu.dto;

import java.util.List;
import pbl6.ctsv.hocbong.kkht.dotxet.dto.ChuanBiNhomDtos;

public final class DuLieuTheoKyDtos {
    public record Loi(String studentId,String field,String code) {}
    public record SinhVien(String studentId,String mssv,String fullName,String programmeId,String cohortId,String internalMajorId,
        String academicAverage,String conductScore,Boolean graduationEligible,String tuition,int courseCount,String notAssessedReason) {}
    public record KetQua(ChuanBiNhomDtos.NguCanh context,String sourceRevision,boolean canUseData,int studentCount,int notAssessedCount,
        int courseCount,String tuitionTotal,int errorCount,List<Loi> errors,List<SinhVien> students,int page,int size,long totalElements){
        public KetQua{errors=List.copyOf(errors);students=List.copyOf(students);}
    }
    private DuLieuTheoKyDtos() {}
}
