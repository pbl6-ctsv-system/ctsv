package pbl6.ctsv.drl.service.dossier;

import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.math.BigDecimal;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import pbl6.ctsv.drl.dto.form.DrlFormResponse;
import pbl6.ctsv.drl.dto.dossier.DrlDossierCommands.Meeting;
import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.drl.repository.classroom.DrlClassRepository.Classroom;
import pbl6.ctsv.drl.repository.dossier.DrlDossierRepository.Ballot;
import pbl6.ctsv.drl.repository.dossier.DrlDossierRepository.State;
import pbl6.ctsv.drl.service.dossier.pdf.DrlDossierPdfRenderer;
import pbl6.ctsv.drl.service.dossier.pdf.DrlDossierPdfRenderer.Input;
import pbl6.ctsv.drl.service.scoring.DrlScoring;
import pbl6.ctsv.foundation.api.StaffReferenceSource;
import pbl6.ctsv.foundation.api.StudentReferenceSource;

/** Materializes only public, printable source facts; private score drafts never enter this type. */
final class DrlDossierSnapshot {
    private static final com.fasterxml.jackson.databind.ObjectMapper JSON = JsonMapper.builder()
            .addModule(new JavaTimeModule()).disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS).build();
    record Recipient(String role, Long userId, Long staffId) {}
    record Data(long classRoundId, long roundId, long semesterId, long formId, Long leaderId, Long advisorId,
                Long representativeId, List<Ballot> ballots, List<DrlFormResponse.Rating> thresholds,
                Input input, List<Recipient> recipients, String layoutVersion, String fonts) {
        String hash() {
            try {
                return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(JSON.writeValueAsBytes(this)));
            } catch (java.io.IOException | java.security.NoSuchAlgorithmException failure) {
                throw DrlProblem.internalError(failure);
            }
        }
    }

    static Data load(Classroom row, State state, Meeting meeting, List<Ballot> ballots, DrlFormResponse.Detail form,
                     StudentReferenceSource students, StaffReferenceSource staff, long actor, String fonts) {
        var studentIds = ballots.stream().map(Ballot::studentId).collect(Collectors.toCollection(HashSet::new));
        if (row.leaderId() != null) {
            studentIds.add(row.leaderId());
        }
        var identities = students.studentIdentities(studentIds);
        var classIds = ballots.stream().map(Ballot::trainingClassId).filter(java.util.Objects::nonNull)
                .collect(Collectors.toCollection(HashSet::new));
        classIds.add(row.classId());
        var classNames = students.classIdentities(classIds);
        var faculty = students.unitIdentities(Set.of(row.facultyId())).get(row.facultyId());
        var semester = students.semesterIdentities(Set.of(row.semesterId())).get(row.semesterId());
        var staffIds = new HashSet<Long>();
        if (row.advisorId() != null) {
            staffIds.add(row.advisorId());
        }
        if (state.representativeId() != null) {
            staffIds.add(state.representativeId());
        }
        var people = staffIds.isEmpty() ? Map.<Long, StaffReferenceSource.Staff>of() : staff.staffIdentities(staffIds);
        var classroom = classNames.get(row.classId());
        var leader = row.leaderId() == null ? null : identities.get(row.leaderId());
        var advisor = row.advisorId() == null ? null : people.get(row.advisorId());
        if (classroom == null || blank(classroom.code()) || blank(classroom.name()) || faculty == null
                || blank(faculty.name()) || semester == null
                || blank(semester.name()) || leader == null || blank(leader.fullName()) || advisor == null
                || blank(advisor.fullName()) || blank(row.roundCode()) || blank(row.roundName())) {
            throw DrlDossierService.conflict("source", "SOURCE_DATA_INCOMPLETE");
        }
        var scoring = new DrlScoring(form);
        var snapshots = new ArrayList<DrlScoring.LockedScore>();
        var printable = new ArrayList<DrlDossierPdfRenderer.Student>();
        for (Ballot ballot : ballots) {
            var identity = identities.get(ballot.studentId());
            var training = ballot.trainingClassId() == null ? null : classNames.get(ballot.trainingClassId());
            if (identity == null || blank(identity.mssv()) || blank(identity.fullName())
                    || training == null || blank(training.name()) || ballot.total() == null || ballot.attendance() == null) {
                throw DrlDossierService.conflict("source", "SOURCE_DATA_INCOMPLETE");
            }
            DrlScoring.LockedScoreSource source;
            try {
                source = DrlScoring.LockedScoreSource.valueOf(ballot.source());
                if ((source == DrlScoring.LockedScoreSource.LT_CHAM && (!ballot.selfConfirmed() || !ballot.classConfirmed()))
                        || (source == DrlScoring.LockedScoreSource.KHONG_TU_DANH_GIA
                        && (ballot.selfConfirmed() || ballot.classConfirmed() || !"0.0".equals(ballot.total())))) {
                    throw new IllegalArgumentException("Invalid stored class source");
                }
                var rating = scoring.result(null, ballot.total(), null).classRating();
                snapshots.add(new DrlScoring.LockedScore(Long.toString(ballot.id()), ballot.total(), source));
                printable.add(new DrlDossierPdfRenderer.Student(Long.toString(ballot.id()), identity.mssv(),
                        identity.fullName(), training.name(), ballot.attendance().name(), ballot.selfConfirmed(),
                        ballot.total(), ballot.source(), rating.label()));
            } catch (IllegalArgumentException | NullPointerException failure) {
                throw DrlDossierService.conflict("source", "SOURCE_DATA_INCOMPLETE");
            }
        }
        printable.sort(Comparator.comparing(DrlDossierPdfRenderer.Student::studentCode)
                .thenComparingLong(student -> Long.parseLong(student.ballotId())));
        var thresholds = form.ratingThresholds().stream()
                .sorted(Comparator.comparing(value -> new BigDecimal(value.minScore()))).toList();
        var ranges = new java.util.HashMap<DrlFormResponse.Rating, String>();
        for (int index = 0; index < thresholds.size(); index++) {
            var threshold = thresholds.get(index);
            String lower = displayScore(threshold.minScore());
            String range;
            if (index + 1 == thresholds.size()) {
                range = "Từ " + lower + " đến " + displayScore(form.maxScore()) + " điểm";
            } else {
                String upper = displayScore(thresholds.get(index + 1).minScore());
                range = new BigDecimal(threshold.minScore()).signum() == 0
                        ? "Dưới " + upper + " điểm" : "Từ " + lower + " đến dưới " + upper + " điểm";
            }
            ranges.put(threshold, range);
        }
        var distribution = scoring.distribution(ballots.stream().map(ballot -> Long.toString(ballot.id())).toList(), snapshots)
                .stream().sorted(Comparator.comparing((DrlScoring.Bucket bucket) ->
                        new BigDecimal(bucket.rating().minScore())).reversed())
                .map(bucket -> new DrlDossierPdfRenderer.Distribution(bucket.rating().label(), ranges.get(bucket.rating()),
                        bucket.count(), bucket.denominator(), bucket.percentage(), bucket.roundingNote())).toList();
        var representative = state.representativeId() == null ? null : people.get(state.representativeId());
        var recipients = List.of(new Recipient("lop_truong", actor, null),
                new Recipient("gvcn", advisor.userId(), row.advisorId()),
                new Recipient("khoa", representative == null ? null : representative.userId(), state.representativeId()));
        var input = new Input(classroom.code(), classroom.name(), faculty.name(), semester.name(), row.roundCode(), row.roundName(),
                meeting.startedAt(), meeting.endedAt(), meeting.location(), meeting.content(), meeting.recommendations(),
                leader.fullName(), advisor.fullName(), List.copyOf(printable), distribution);
        return new Data(row.classRoundId(), row.roundId(), row.semesterId(), row.formVersionId(), row.leaderId(),
                row.advisorId(), state.representativeId(), List.copyOf(ballots),
                thresholds,
                input, recipients, DrlDossierPdfRenderer.VERSION, fonts);
    }

    private static String displayScore(String value) {
        return new BigDecimal(value).stripTrailingZeros().toPlainString().replace('.', ',');
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }
}
