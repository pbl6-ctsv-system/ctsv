package pbl6.ctsv.mghp.source;

import static org.assertj.core.api.Assertions.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.foundation.api.MghpTrainingSource.AcademicFacts;
import pbl6.ctsv.foundation.api.MghpTrainingSource.Reference;
import pbl6.ctsv.foundation.api.MghpTrainingSource.TrainingFacts;
import pbl6.ctsv.mghp.HandlerException.IntakeProblem;
import pbl6.ctsv.mghp.dto.source.TrainingSourceResolution;
import pbl6.ctsv.mghp.mapper.source.TrainingSourceMapper;
import pbl6.ctsv.mghp.validator.source.TrainingFactsValidator;

class SisTrainingSourceTest {
    private final TrainingSourceMapper mapper = new TrainingSourceMapper(new ObjectMapper().findAndRegisterModules());

    private TrainingFacts facts(String programName, OffsetDateTime observedAt) {
        return new TrainingFacts(71, "102220051", 9, UUID.fromString("e083dc67-e036-4b19-9b02-eac299f10d09"),
                "sis-181", "student-digest", observedAt, 2610,
                new Reference(81, "CNTT", programName), new Reference(91, "2022", "Khóa 2022"),
                new Reference(101, "22T1", "Lớp 22T1"), 82L, "1", 2610L, "2022-09-01", 2210L, null,
                List.of(new AcademicFacts(111, null, "hv-111", "academic-digest", null, "0", null)));
    }

    @Test void snapshotUsesStringIdsAndDoesNotReplaceStudentProgramWithClassProgram() {
        var snapshot = mapper.snapshot(facts("Công nghệ thông tin", OffsetDateTime.parse("2026-12-22T10:00:00Z")));
        assertThat(snapshot.studentId()).isEqualTo("71");
        assertThat(snapshot.program().id()).isEqualTo("81");
        assertThat(snapshot.academicFacts().getFirst().programId()).isNull();
        assertThat(snapshot.issues()).contains("CLASS_PROGRAM_DIFFERS", "STUDY_STATUS_REQUIRES_VERIFICATION");
        assertThatThrownBy(() -> snapshot.issues().clear()).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test void unrelatedSyncTimestampDoesNotInvalidateReferenceButRelevantFactsDo() {
        var first = mapper.snapshot(facts("Công nghệ thông tin", OffsetDateTime.parse("2026-12-22T10:00:00Z")));
        var replay = mapper.snapshot(facts("Công nghệ thông tin", OffsetDateTime.parse("2026-12-23T10:00:00Z")));
        var changed = mapper.snapshot(facts("Chương trình đã đổi", OffsetDateTime.parse("2026-12-23T10:00:00Z")));
        assertThat(replay.sourceReference()).isEqualTo(first.sourceReference());
        assertThat(changed.sourceReference()).isNotEqualTo(first.sourceReference());
        assertThat(first.program().name()).isEqualTo("Công nghệ thông tin");
    }

    @Test void rawStatusAndNullFlagsNeverAutomaticallyProveStudyPeriod() {
        var snapshot = mapper.snapshot(facts("Công nghệ thông tin", OffsetDateTime.parse("2026-12-22T10:00:00Z")));
        assertThatThrownBy(() -> TrainingFactsValidator.window(snapshot, null,
                LocalDate.parse("2026-08-10"), LocalDate.parse("2026-12-31")))
                .isInstanceOf(IntakeProblem.class);
    }

    @Test void specificStaffResolutionProvidesAnAuditableStudyWindowWithoutAProcess() {
        var snapshot = mapper.snapshot(facts("Công nghệ thông tin", OffsetDateTime.parse("2026-12-22T10:00:00Z")));
        var resolution = new TrainingSourceResolution(null, null, LocalDate.parse("2026-08-10"),
                LocalDate.parse("2026-12-31"), "Đối chiếu xác nhận Đào tạo cho học kỳ 2610", null);
        var window = TrainingFactsValidator.window(snapshot, resolution,
                LocalDate.parse("2026-08-10"), LocalDate.parse("2026-12-31"));
        assertThat(window.from()).isEqualTo(LocalDate.parse("2026-08-10"));
        assertThat(window.to()).isEqualTo(LocalDate.parse("2026-12-31"));
    }

    @Test void twoConfirmedStudyDatesNeedNoFreeTextAndCannotWidenTheSemester() {
        var snapshot = mapper.snapshot(facts("Công nghệ thông tin", OffsetDateTime.parse("2026-12-22T10:00:00Z")));
        for (String reason : java.util.Arrays.asList(null, "", " ")) {
            var withoutReason = new TrainingSourceResolution(null, null, LocalDate.parse("2026-08-10"),
                    LocalDate.parse("2026-12-31"), reason, null);
            var confirmed = TrainingFactsValidator.window(snapshot, withoutReason,
                    LocalDate.parse("2026-08-10"), LocalDate.parse("2026-12-31"));
            assertThat(confirmed.from()).isEqualTo(LocalDate.parse("2026-08-10"));
            assertThat(confirmed.to()).isEqualTo(LocalDate.parse("2026-12-31"));
        }
        var resolution = new TrainingSourceResolution(null, null, LocalDate.parse("2026-01-01"),
                LocalDate.parse("2027-12-31"), "Căn cứ ghi nhận quá trình học", null);
        var window = TrainingFactsValidator.window(snapshot, resolution,
                LocalDate.parse("2026-08-10"), LocalDate.parse("2026-12-31"));
        assertThat(window.from()).isEqualTo(LocalDate.parse("2026-08-10"));
        assertThat(window.to()).isEqualTo(LocalDate.parse("2026-12-31"));
    }

    @Test void explicitStudyWindowDoesNotRequireAnExtraAdmissionDateOverride() {
        var base = facts("Công nghệ thông tin", OffsetDateTime.parse("2026-12-22T10:00:00Z"));
        for (String admission : java.util.Arrays.asList(null, "2026-11-01")) {
            var changed = new TrainingFacts(base.studentId(), base.studentCode(), base.sourceId(), base.sourceEpoch(),
                    base.sourceRecordId(), base.recordHash(), base.observedAt(), base.semesterId(), base.program(),
                    base.cohort(), base.trainingClass(), base.classProgramId(), base.studyStatus(), base.statusSemesterId(),
                    admission, base.startSemesterId(), base.endSemesterId(), base.academicFacts());
            var resolution = new TrainingSourceResolution(null, null, LocalDate.parse("2026-09-01"),
                    LocalDate.parse("2026-12-31"), null, null);
            var window = TrainingFactsValidator.window(mapper.snapshot(changed), resolution,
                    LocalDate.parse("2026-08-10"), LocalDate.parse("2026-12-31"));
            assertThat(window.from()).isEqualTo(LocalDate.parse("2026-09-01"));
            assertThat(changed.admissionDate()).isEqualTo(admission);
        }
    }

    @Test void legacyExplicitBoundsRemainEffectiveAndInvalidStudyDatesStillFail() {
        var snapshot = mapper.snapshot(facts("Công nghệ thông tin", OffsetDateTime.parse("2026-12-22T10:00:00Z")));
        var legacy = new TrainingSourceResolution(LocalDate.parse("2026-10-01"), LocalDate.parse("2026-11-30"),
                LocalDate.parse("2026-08-10"), LocalDate.parse("2026-12-31"), "Căn cứ cũ", null);
        var window = TrainingFactsValidator.window(snapshot, legacy,
                LocalDate.parse("2026-08-10"), LocalDate.parse("2026-12-31"));
        assertThat(window.from()).isEqualTo(legacy.studyStartedOn());
        assertThat(window.to()).isEqualTo(legacy.studyEndedOn());
        for (var invalid : List.of(
                new TrainingSourceResolution(null, null, LocalDate.parse("2026-12-01"), null, null, null),
                new TrainingSourceResolution(null, null, LocalDate.parse("2026-12-01"), LocalDate.parse("2026-09-01"), null, null))) {
            assertThatThrownBy(() -> TrainingFactsValidator.window(snapshot, invalid,
                    LocalDate.parse("2026-08-10"), LocalDate.parse("2026-12-31")))
                .isInstanceOf(IntakeProblem.class);
        }
    }

    @Test void sisEvaluationStillHonorsPolicyVerificationAndEffectiveDates() {
        var snapshot = mapper.snapshot(facts("Công nghệ thông tin", OffsetDateTime.parse("2026-12-22T10:00:00Z")));
        var resolution = new TrainingSourceResolution(null, null, LocalDate.parse("2026-08-10"),
                LocalDate.parse("2026-12-31"), "Đã đối chiếu tình trạng học trong kỳ", null);
        var policy = new java.util.HashMap<String, Object>();
        policy.put("ruleVerificationStatus", "da_doi_chieu_nguon");
        policy.put("effectiveFrom", "2026-10-01");
        var term = java.util.Map.<String, Object>of("state", "verified", "start", LocalDate.parse("2026-08-10"),
                "finish", LocalDate.parse("2026-12-31"));
        var window = pbl6.ctsv.mghp.validator.evaluation.EvaluationRules.window("M2", policy, term, snapshot, resolution);
        assertThat(window.from()).isEqualTo(LocalDate.parse("2026-10-01"));
        policy.put("ruleVerificationStatus", "chua_xac_minh");
        assertThatThrownBy(() -> pbl6.ctsv.mghp.validator.evaluation.EvaluationRules.window("M2", policy, term, snapshot, resolution))
                .isInstanceOf(IntakeProblem.class);
    }

    private TrainingFacts studying(long statusSemester) {
        var base = facts("Công nghệ thông tin", OffsetDateTime.parse("2026-12-22T10:00:00Z"));
        return new TrainingFacts(base.studentId(), base.studentCode(), base.sourceId(), base.sourceEpoch(),
                base.sourceRecordId(), base.recordHash(), base.observedAt(), base.semesterId(), base.program(),
                base.cohort(), base.trainingClass(), base.program().id(), "DANG_HOC", statusSemester,
                base.admissionDate(), base.startSemesterId(), null, base.academicFacts());
    }

    @Test void approvedStudyingCodeIsEvidenceOnlyForItsOwnSemester() {
        var source = mapper.snapshot(studying(2610));
        var window = TrainingFactsValidator.window(source, null, LocalDate.parse("2026-08-10"), LocalDate.parse("2026-12-31"));
        assertThat(window.from()).isEqualTo(LocalDate.parse("2026-08-10"));
        assertThat(window.to()).isEqualTo(LocalDate.parse("2026-12-31"));
        assertThat(source.issues()).doesNotContain("STUDY_STATUS_REQUIRES_VERIFICATION");
        assertThatThrownBy(() -> TrainingFactsValidator.window(mapper.snapshot(studying(2510)), null,
                LocalDate.parse("2026-08-10"), LocalDate.parse("2026-12-31"))).isInstanceOf(IntakeProblem.class);
    }
}
