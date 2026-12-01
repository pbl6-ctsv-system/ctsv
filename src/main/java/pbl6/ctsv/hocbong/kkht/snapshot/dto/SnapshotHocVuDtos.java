package pbl6.ctsv.hocbong.kkht.snapshot.dto;

import java.util.List;

/** HTTP whitelist; decimal and bigint values are serialized as strings. */
public final class SnapshotHocVuDtos {
    private SnapshotHocVuDtos(){}
    public record Header(String id,String roundId,String semesterId,String sourceSemesterId,String scopeId,
        String ruleVersionId,int inputRevision,String membershipRevision,String sourceRevision,String preparedRevision,
        String status,int studentCount,int courseCount,int notAssessedCount,String createdAt,String roundEtag){}
    public record SinhVien(String studentId,String studentCode,String fullName,String programId,String nationalMajorId,
        String academicAverage,String conductScore,Boolean graduationEligible,String programType,String notAssessedReason){}
    public record HocPhan(String sourceRowId,String courseId,String equivalentCourseId,String courseCode,String courseName,String grade,String retakeSource){}
    public record Page<T>(List<T> items,int page,int size,long totalElements){public Page{items=List.copyOf(items);}}
    public record Created(Header body,boolean replayed){}
}
