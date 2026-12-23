package pbl6.ctsv.mghp.dto.source;

import java.time.LocalDate;

/** Specific staff findings; never overwrite the source observation. Actor/time belong to the evaluation. */
public record TrainingSourceResolution(LocalDate studyStartedOn, LocalDate studyEndedOn, LocalDate studyingFrom,
        LocalDate studyingUntil, String reason, String evidenceDocumentId) {}
