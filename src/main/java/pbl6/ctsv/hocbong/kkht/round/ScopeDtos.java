package pbl6.ctsv.hocbong.kkht.round;

import java.util.List;

final class ScopeDtos {
    sealed interface SnapshotGroup permits Group,GroupV2,ProgramGroup {
        int studentCount();
    }
    record Group(String cohortId,String cohortCode,String majorId,String majorCode,String majorName,int studentCount) implements SnapshotGroup {}
    record GroupV2(String cohortId,String cohortCode,String nationalMajorId,String nationalMajorCode,String nationalMajorName,
            String programId,String programCode,String programName,String programType,int studentCount) implements SnapshotGroup {}
    record Programme(String nationalMajorId,String nationalMajorCode,String nationalMajorName,String programId,String programCode,
            String programName,String programType,String startSemesterId,String startSemesterCode) {}
    record ProgramGroup(String nationalMajorId,String nationalMajorCode,String nationalMajorName,String programId,String programCode,
            String programName,String programType,String startSemesterId,String startSemesterCode,int studentCount) implements SnapshotGroup {}
    record Catalog(int formatVersion,String catalogRevision,List<Programme> items,int page,int size,long totalElements) {}
    sealed interface SavedScope permits Version,ProgramVersion {
        int formatVersion();String id();int revision();String mode();String catalogRevision();
        List<? extends SnapshotGroup> groups();String createdAt();String createdBy();
    }
    record Version(int formatVersion,String id,int revision,String mode,String catalogRevision,List<? extends SnapshotGroup> groups,String createdAt,String createdBy) implements SavedScope {}
    record ProgramVersion(int formatVersion,String id,int revision,String mode,String catalogRevision,String membershipRevision,
            List<ProgramGroup> groups,String createdAt,String createdBy) implements SavedScope {}
    record View(String roundId,String roundEtag,SavedScope scope) {}
    record Created(RoundDtos.View view,boolean replayed) {}
    record CreationLookup(String requestId,String roundId) {}
    private ScopeDtos() {}
}
