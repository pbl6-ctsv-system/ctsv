package pbl6.ctsv.mghp.mapper.source;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import org.springframework.stereotype.Component;
import pbl6.ctsv.foundation.api.MghpTrainingSource.TrainingFacts;
import pbl6.ctsv.mghp.dto.source.TrainingSourceSnapshot;
import pbl6.ctsv.mghp.validator.source.TrainingFactsValidator;

@Component
public final class TrainingSourceMapper {
    private final ObjectMapper json;

    public TrainingSourceMapper(ObjectMapper json) {
        this.json = json;
    }

    public TrainingSourceSnapshot snapshot(TrainingFacts facts) {
        var issues = new ArrayList<String>();
        if (facts.program() == null) issues.add("PROGRAM_MISSING");
        if (facts.cohort() == null) issues.add("COHORT_MISSING");
        if (facts.trainingClass() == null) issues.add("CLASS_MISSING");
        if (facts.program() != null && facts.classProgramId() != null
                && facts.program().id() != facts.classProgramId()) issues.add("CLASS_PROGRAM_DIFFERS");
        if (TrainingFactsValidator.admissionDate(facts.admissionDate()) == null) issues.add("STUDY_START_REQUIRES_VERIFICATION");
        if (facts.academicFacts().isEmpty()) issues.add("SEMESTER_ACADEMIC_DATA_MISSING");
        if (facts.academicFacts().size() > 1) issues.add("MULTIPLE_SEMESTER_ACADEMIC_RECORDS");
        var academic = facts.academicFacts().stream().map(row -> new TrainingSourceSnapshot.Academic(
                id(row.id()), id(row.programId()), row.sourceRecordId(), row.recordHash(), row.thoiHoc(),
                row.ngungHoc(), row.dungHoc())).toList();
        var snapshot = new TrainingSourceSnapshot(1, id(facts.studentId()), id(facts.semesterId()), id(facts.sourceId()),
                facts.sourceEpoch().toString(), facts.sourceRecordId(), facts.recordHash(),
                facts.observedAt() == null ? null : facts.observedAt().toInstant().toString(), reference(facts),
                ref(facts.program()), ref(facts.cohort()), ref(facts.trainingClass()), facts.studyStatus(),
                id(facts.statusSemesterId()), facts.admissionDate(), id(facts.startSemesterId()),
                id(facts.endSemesterId()), academic, issues);
        if (!TrainingFactsValidator.sourceProvesStudy(snapshot)) issues.add("STUDY_STATUS_REQUIRES_VERIFICATION");
        return new TrainingSourceSnapshot(snapshot.version(), snapshot.studentId(), snapshot.semesterId(), snapshot.sourceId(),
                snapshot.sourceEpoch(), snapshot.sourceRecordId(), snapshot.recordHash(), snapshot.sourceObservedAt(),
                snapshot.sourceReference(), snapshot.program(), snapshot.cohort(), snapshot.trainingClass(), snapshot.studyStatus(),
                snapshot.statusSemesterId(), snapshot.admissionDate(), snapshot.startSemesterId(), snapshot.endSemesterId(),
                snapshot.academicFacts(), issues);
    }

    private String reference(TrainingFacts facts) {
        ObjectNode stable = json.valueToTree(facts);
        stable.remove("observedAt");
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(json.writeValueAsString(stable).getBytes(StandardCharsets.UTF_8)));
        }
        catch (Exception failure) {
            throw new IllegalStateException("Cannot encode training source reference", failure);
        }
    }

    private static TrainingSourceSnapshot.Reference ref(pbl6.ctsv.foundation.api.MghpTrainingSource.Reference value) {
        return value == null ? null : new TrainingSourceSnapshot.Reference(id(value.id()), value.code(), value.name());
    }

    private static String id(Long value) {
        return value == null ? null : value.toString();
    }
}
