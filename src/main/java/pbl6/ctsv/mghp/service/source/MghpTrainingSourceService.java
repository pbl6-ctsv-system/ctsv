package pbl6.ctsv.mghp.service.source;

import static pbl6.ctsv.mghp.validator.intake.IntakeRules.*;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Set;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort.VerifiedSourceContext;
import pbl6.ctsv.foundation.api.MghpTrainingSource;
import pbl6.ctsv.mghp.HandlerException.IntakeProblem;
import pbl6.ctsv.mghp.dto.source.TrainingSourceResolution;
import pbl6.ctsv.mghp.dto.source.TrainingSourceSnapshot;
import pbl6.ctsv.mghp.mapper.source.TrainingSourceMapper;
import pbl6.ctsv.mghp.repository.source.MghpTrainingIdentityRepository;

@Service
@ConditionalOnProperty(name = "ctsv.mghp.applications.enabled", havingValue = "true")
public class MghpTrainingSourceService {
    private static final Set<String> RESOURCES = Set.of("students", "programs", "cohorts", "classes", "academic-results");
    private final ObjectProvider<FoundationSyncReadPort> gates;
    private final ObjectProvider<MghpTrainingSource> sources;
    private final TrainingSourceMapper mapper;
    private final ObjectMapper json;
    private final MghpTrainingIdentityRepository identities;

    public MghpTrainingSourceService(ObjectProvider<FoundationSyncReadPort> gates,
            ObjectProvider<MghpTrainingSource> sources, TrainingSourceMapper mapper, ObjectMapper json,
            MghpTrainingIdentityRepository identities) {
        this.gates = gates;
        this.sources = sources;
        this.mapper = mapper;
        this.json = json;
        this.identities = identities;
    }

    public void requireProgram(long studentId, long programId) {
        identities.lockStudent(studentId);
        for (Long recognized : identities.recognizedPrograms(studentId)) {
            if (recognized == null) throw new IntakeProblem(409, "BENEFIT_PROGRAM_UNVERIFIED", "programId");
            if (recognized.longValue() != programId) throw new IntakeProblem(409, "BENEFIT_PROGRAM_CONFLICT", "programId");
        }
    }

    public Long program(Long programId, Long legacyProcessId) {
        return programId != null ? programId : legacyProcessId == null ? null : identities.legacyProgram(legacyProcessId);
    }

    /** Invoke first inside the use-case transaction, before identity lookups or business locks. */
    public void openRead() {
        if (context() != null) return;
        var gate = gates.getIfAvailable();
        if (gate == null || sources.getIfAvailable() == null) {
            throw new IntakeProblem(503, "DEPENDENCY_UNAVAILABLE", "trainingSource");
        }
        var verified = gate.acquireVerifiedSnapshotGate(RESOURCES);
        TransactionSynchronizationManager.registerSynchronization(new SourceRead(verified));
    }

    public TrainingSourceSnapshot capture(long studentId, long semesterId) {
        var verified = context();
        if (verified == null) throw new IllegalStateException("Open the training source gate before database work");
        return mapper.snapshot(sources.getObject().read(verified, studentId, semesterId)
                .orElseThrow(() -> new IntakeProblem(409, "SIS_SOURCE_INCOMPLETE", "studentId")));
    }

    public void requireReference(TrainingSourceSnapshot source, JsonNode value) {
        String reference = text(value, "sourceReference", 64, true);
        if (!source.sourceReference().equals(reference)) {
            throw new IntakeProblem(409, "SIS_SOURCE_CHANGED", "sourceReference");
        }
        if (source.program() == null) {
            throw new IntakeProblem(409, "SIS_SOURCE_INCOMPLETE", "programId");
        }
    }

    public TrainingSourceSnapshot snapshot(String value) {
        return decode(value, TrainingSourceSnapshot.class);
    }

    public TrainingSourceResolution resolution(String value) {
        return decode(value, TrainingSourceResolution.class);
    }

    public TrainingSourceResolution resolution(JsonNode value) {
        if (value == null || value.isNull()) return null;
        shape(value, List.of("studyStartedOn", "studyEndedOn", "studyingFrom", "studyingUntil", "reason", "evidenceDocumentId"));
        return new TrainingSourceResolution(date(value.get("studyStartedOn"), "studyStartedOn", false),
                date(value.get("studyEndedOn"), "studyEndedOn", false),
                date(value.get("studyingFrom"), "studyingFrom", false),
                date(value.get("studyingUntil"), "studyingUntil", false),
                text(value.get("reason"), "reason", 16000, false),
                value.hasNonNull("evidenceDocumentId") ? Long.toString(id(value.get("evidenceDocumentId"), "evidenceDocumentId")) : null);
    }

    public String encode(Object value) {
        if (value == null) return null;
        try {
            return json.writeValueAsString(value);
        }
        catch (JsonProcessingException failure) {
            throw new IllegalStateException("Cannot encode immutable training source", failure);
        }
    }

    private <T> T decode(String value, Class<T> type) {
        if (value == null) return null;
        try {
            return json.readValue(value, type);
        }
        catch (JsonProcessingException failure) {
            throw new IllegalStateException("Invalid stored training source", failure);
        }
    }

    private VerifiedSourceContext context() {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) return null;
        for (var synchronization : TransactionSynchronizationManager.getSynchronizations()) {
            if (synchronization instanceof SourceRead read) return read.context;
        }
        return null;
    }

    private static final class SourceRead implements TransactionSynchronization {
        private final VerifiedSourceContext context;

        private SourceRead(VerifiedSourceContext context) {
            this.context = context;
        }
    }
}
