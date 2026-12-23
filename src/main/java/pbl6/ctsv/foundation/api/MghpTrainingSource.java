package pbl6.ctsv.foundation.api;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort.VerifiedSourceContext;

/** Training facts only. Raw status codes do not assert MGHP eligibility. */
public interface MghpTrainingSource {
    record Reference(long id, String code, String name) {}

    record AcademicFacts(long id, Long programId, String sourceRecordId, String recordHash,
            String thoiHoc, String ngungHoc, String dungHoc) {}

    record TrainingFacts(long studentId, String studentCode, long sourceId, UUID sourceEpoch,
            String sourceRecordId, String recordHash, OffsetDateTime observedAt, long semesterId,
            Reference program, Reference cohort, Reference trainingClass, Long classProgramId,
            String studyStatus, Long statusSemesterId, String admissionDate, Long startSemesterId,
            Long endSemesterId, List<AcademicFacts> academicFacts) {
        public TrainingFacts {
            academicFacts = List.copyOf(academicFacts);
        }
    }

    Optional<TrainingFacts> read(VerifiedSourceContext context, long studentId, long semesterId);
}
