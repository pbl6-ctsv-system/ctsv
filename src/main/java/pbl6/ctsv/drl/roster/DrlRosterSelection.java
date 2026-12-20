package pbl6.ctsv.drl.roster;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.drl.reference.DrlReferenceData;
import pbl6.ctsv.drl.roster.DrlRosterAccess.Round;
import pbl6.ctsv.drl.roster.DrlRosterModels.ClassType;
import pbl6.ctsv.drl.roster.DrlRosterModels.Filter;
import pbl6.ctsv.drl.roster.DrlRosterModels.Mode;
import pbl6.ctsv.drl.roster.DrlRosterModels.Selection;
import pbl6.ctsv.drl.roster.DrlRosterWrites.Enrollment;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort.VerifiedSourceContext;
import pbl6.ctsv.foundation.api.StudentReferenceSource;
import pbl6.ctsv.foundation.api.StudentReferenceSource.AcademicLoadStatus;
import pbl6.ctsv.foundation.api.StudentReferenceSource.CandidateFilter;
import pbl6.ctsv.foundation.api.StudentReferenceSource.ClassCriteria;
import pbl6.ctsv.foundation.api.StudentReferenceSource.ClassStatus;
import pbl6.ctsv.foundation.api.StudentReferenceSource.Classification;

import static pbl6.ctsv.drl.roster.DrlSavedRosterReader.BALLOT_SCOPE;

/** Source-selection policy shared by roster reads and writes inside the caller's verified transaction. */
final class DrlRosterSelection {
    static final Filter NO_FILTER = new Filter(null, null, null, null, null);

    record Metadata(Boolean combined, Long cohortId, String cohortCode, String curriculumType, Long trainingClassId) {}

    enum Reason { ALREADY_IN_ROUND, ELIGIBLE, UNAVAILABLE_FOR_ROUND }

    record Resolved(List<Long> resolvedStudentIds, List<Enrollment> eligible, Map<String, Long> skippedByReason) {
        long skippedCount() {
            return skippedByReason.values().stream().mapToLong(Long::longValue).sum();
        }

        long consideredCount() {
            return eligible.size() + skippedCount();
        }
    }

    record Marks(Set<Long> attached, Set<Long> published) {}

    private final JdbcTemplate jdbc;
    private final StudentReferenceSource students;

    DrlRosterSelection(JdbcTemplate jdbc, StudentReferenceSource students) {
        this.jdbc = jdbc;
        this.students = students;
    }

    /** Read once per batch within the same verified snapshot as the eligibility decision. */
    Map<Long, Metadata> metadata(VerifiedSourceContext source, long semesterId, List<Enrollment> rows) {
        if (rows.isEmpty()) {
            return Map.of();
        }
        var ids = rows.stream().map(Enrollment::studentId).toList();
        var profiles = students.findStudents(source, semesterId, ids);
        var combined = new HashMap<Long, Boolean>();
        // An effective combined placement can even point to the student's training class.
        for (var facts : students.findClassFacts(source, semesterId, ids)) {
            combined.put(facts.studentId(), !facts.effectiveCombinedClasses().isEmpty());
        }
        var metadata = new HashMap<Long, Metadata>();
        for (long studentId : ids) {
            var profile = profiles.get(studentId);
            var cohort = profile == null ? null : profile.cohort();
            var program = profile == null ? null : profile.program();
            var trainingClass = profile == null ? null : profile.trainingClass();
            metadata.put(studentId, new Metadata(combined.get(studentId),
                    cohort == null ? null : cohort.id(), cohort == null ? null : cohort.code(),
                    DrlRosterIndex.curriculum(program == null ? null : program.curriculumType()),
                    trainingClass == null ? null : trainingClass.id()));
        }
        return metadata;
    }

    /** Call with the verified source and the already locked round during a write. */
    Resolved resolve(VerifiedSourceContext source, Round round, Selection selection) {
        var marks = marks(round);
        var filter = selection.mode() == Mode.STUDENTS ? NO_FILTER : selection.filter();
        var classes = selection.mode() == Mode.CLASSES_IN_FILTER ? new HashSet<>(selection.evaluationClassIds()) : null;
        var explicit = selection.mode() == Mode.STUDENTS ? Set.copyOf(selection.studentIds()) : null;
        var rows = selectForResolution(source, round, filter, classes, explicit, marks);
        var resolvedIds = new HashSet<Long>();
        var eligible = new ArrayList<Enrollment>();
        var skipped = new EnumMap<Reason, Long>(Reason.class);
        for (var row : rows) {
            if (!resolvedIds.add(row.studentId())) {
                continue;
            }
            var reason = reason(row.classification());
            if (reason == Reason.ELIGIBLE) {
                eligible.add(new Enrollment(row.studentId(), row.evaluationClassId(), row.facultyId()));
            } else {
                skipped.merge(reason, 1L, Long::sum);
            }
        }
        if (explicit != null) {
            for (long studentId : explicit) {
                if (resolvedIds.contains(studentId)) {
                    continue;
                }
                if (marks.attached().contains(studentId)) {
                    resolvedIds.add(studentId);
                    skipped.merge(Reason.ALREADY_IN_ROUND, 1L, Long::sum);
                } else {
                    skipped.merge(Reason.UNAVAILABLE_FOR_ROUND, 1L, Long::sum);
                }
            }
        }
        return new Resolved(resolvedIds.stream().sorted().toList(), List.copyOf(eligible), byReason(skipped));
    }

    private List<StudentReferenceSource.Selection> selectForResolution(VerifiedSourceContext source, Round round,
                                                                       Filter filter, Set<Long> classes,
                                                                       Set<Long> explicit, Marks marks) {
        if (explicit == null) {
            return students.select(source, candidateFilter(round, filter, classes, null, marks));
        }
        // An explicit set has no filter to re-evaluate for already attached or published students.
        // Classify those IDs locally and only ask Foundation to resolve the remaining students.
        var lookup = new HashSet<>(explicit);
        lookup.removeAll(marks.attached());
        lookup.removeAll(marks.published());
        if (lookup.isEmpty()) {
            return List.of();
        }
        return students.select(source, candidateFilter(round, filter, classes, lookup, new Marks(Set.of(), Set.of())));
    }

    static Reason reason(Classification facts) {
        if (facts.marked()) {
            return Reason.ALREADY_IN_ROUND;
        }
        if (facts.academic() == AcademicLoadStatus.POSITIVE
                && facts.placement() == ClassStatus.RESOLVED
                && !facts.missingTrainingClass()
                && !facts.missingFaculty()) {
            return Reason.ELIGIBLE;
        }
        return Reason.UNAVAILABLE_FOR_ROUND;
    }

    Marks marks(Round round) {
        var attached = new HashSet<Long>();
        var published = new HashSet<Long>();
        jdbc.query("SELECT p.SinhVienID, d.ID " + BALLOT_SCOPE + """
                JOIN dbo.RLDot AS d ON d.ID = k.DotID
                WHERE d.HocKyID = ? AND (d.ID = ? OR d.TrangThai = 2)
                """, row -> {
            var scope = row.getLong(2) == round.id() ? attached : published;
            scope.add(row.getLong(1));
        }, round.semesterId(), round.id());
        published.removeAll(attached);
        return new Marks(attached, published);
    }

    static CandidateFilter candidateFilter(Round round, Filter filter, Set<Long> classes, Set<Long> explicit,
                                            Marks marks) {
        Set<Long> classScope = classes;
        if (filter.evaluationClassId() != null) {
            long fromFilter = filter.evaluationClassId();
            classScope = classes == null || classes.contains(fromFilter) ? Set.of(fromFilter) : Set.of();
        }
        Boolean combined = filter.classType() == null ? null : filter.classType() == ClassType.COMBINED;
        return new CandidateFilter(round.semesterId(), filter.cohortId(), filter.curriculumType(), filter.facultyId(),
                classScope, explicit, marks.attached(), marks.published(),
                new ClassCriteria("HT1", DrlReferenceData.FACULTY_GROUP, combined, true));
    }

    static Map<String, Long> byReason(EnumMap<Reason, Long> counts) {
        var wire = new LinkedHashMap<String, Long>();
        counts.forEach((reason, count) -> wire.put(reason.name(), count));
        return Collections.unmodifiableMap(wire);
    }
}
