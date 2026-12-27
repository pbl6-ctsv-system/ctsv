package pbl6.ctsv.mghp.validator.source;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import pbl6.ctsv.mghp.HandlerException.IntakeProblem;
import pbl6.ctsv.mghp.dto.source.TrainingSourceResolution;
import pbl6.ctsv.mghp.dto.source.TrainingSourceSnapshot;
import pbl6.ctsv.mghp.validator.evaluation.EvaluationRules.Interval;

public final class TrainingFactsValidator {
    private TrainingFactsValidator() {}

    public static LocalDate admissionDate(String value) {
        if (value == null || value.isBlank()) return null;
        try {
            return LocalDate.parse(value.trim());
        }
        catch (DateTimeParseException invalidSourceValue) {
            return null;
        }
    }

    public static Interval window(TrainingSourceSnapshot source, TrainingSourceResolution resolution,
            LocalDate semesterFrom, LocalDate semesterUntil) {
        if (resolution == null && sourceProvesStudy(source)) {
            LocalDate from = admissionDate(source.admissionDate());
            if (semesterFrom == null || semesterUntil == null || semesterFrom.isAfter(semesterUntil))
                throw IntakeProblem.conflict("EVALUATION_NOT_READY");
            if (from.isBefore(semesterFrom)) from = semesterFrom;
            if (from.isAfter(semesterUntil)) throw IntakeProblem.conflict("EVALUATION_NOT_READY");
            return new Interval(from, semesterUntil);
        }
        if (source == null || source.program() == null || resolution == null
                || resolution.reason() != null && resolution.reason().length() > 16000
                || semesterFrom == null || semesterUntil == null || semesterFrom.isAfter(semesterUntil)
                || resolution.studyingFrom() == null || resolution.studyingUntil() == null
                || resolution.studyingFrom().isAfter(resolution.studyingUntil())) {
            throw IntakeProblem.conflict("EVALUATION_NOT_READY");
        }
        // A staff-entered study window resolves the missing/conflicting source dates
        // for this assessment only. Do not force another admission-date override.
        // Explicit bounds in legacy snapshots still apply until a new revision edits them.
        LocalDate startedOn = resolution.studyStartedOn();
        if (startedOn != null && resolution.studyEndedOn() != null && startedOn.isAfter(resolution.studyEndedOn())) {
            throw IntakeProblem.conflict("EVALUATION_NOT_READY");
        }
        LocalDate from = semesterFrom;
        if (startedOn != null && startedOn.isAfter(from)) from = startedOn;
        if (resolution.studyingFrom().isAfter(from)) from = resolution.studyingFrom();
        LocalDate until = semesterUntil;
        if (resolution.studyEndedOn() != null && resolution.studyEndedOn().isBefore(until)) until = resolution.studyEndedOn();
        if (resolution.studyingUntil().isBefore(until)) until = resolution.studyingUntil();
        if (from.isAfter(until)) throw IntakeProblem.conflict("EVALUATION_NOT_READY");
        return new Interval(from, until);
    }

    /** Owner-approved code mapping: current status is evidence only for its explicitly attached semester. */
    public static boolean sourceProvesStudy(TrainingSourceSnapshot source) {
        if (source == null || source.program() == null || !"DANG_HOC".equals(source.studyStatus())
                || !source.semesterId().equals(source.statusSemesterId())
                || admissionDate(source.admissionDate()) == null || source.endSemesterId() != null
                || source.issues().contains("CLASS_PROGRAM_DIFFERS") || source.academicFacts().size() > 1) return false;
        for (var academic : source.academicFacts()) {
            if (academic.programId() != null && !source.program().id().equals(academic.programId())
                    || unresolvedFlag(academic.thoiHoc()) || unresolvedFlag(academic.ngungHoc()) || unresolvedFlag(academic.dungHoc()))
                return false;
        }
        return true;
    }

    private static boolean unresolvedFlag(String value) {
        // No unapproved SIS flag semantics: an unexplained nonzero value requires a staff resolution.
        return value != null && !value.isBlank() && !"0".equals(value.trim());
    }
}
