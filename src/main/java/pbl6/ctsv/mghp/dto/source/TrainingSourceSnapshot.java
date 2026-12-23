package pbl6.ctsv.mghp.dto.source;

import java.util.List;

/** Immutable source observation, separate from the student's declaration and staff resolution. */
public record TrainingSourceSnapshot(int version, String studentId, String semesterId, String sourceId,
        String sourceEpoch, String sourceRecordId, String recordHash, String sourceObservedAt, String sourceReference,
        Reference program, Reference cohort, Reference trainingClass, String studyStatus, String statusSemesterId,
        String admissionDate, String startSemesterId, String endSemesterId, List<Academic> academicFacts,
        List<String> issues) {
    public record Reference(String id, String code, String name) {}
    public record Academic(String id, String programId, String sourceRecordId, String recordHash,
            String thoiHoc, String ngungHoc, String dungHoc) {}

    public TrainingSourceSnapshot {
        academicFacts = List.copyOf(academicFacts);
        issues = List.copyOf(issues);
    }
}
