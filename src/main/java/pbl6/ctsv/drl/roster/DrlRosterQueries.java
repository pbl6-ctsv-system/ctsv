package pbl6.ctsv.drl.roster;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.BiFunction;
import java.util.stream.Collectors;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.drl.reference.DrlReferenceData;
import pbl6.ctsv.drl.roster.DrlRosterAccess.Round;
import pbl6.ctsv.drl.roster.DrlRosterModels.AdvisorScope;
import pbl6.ctsv.drl.roster.DrlRosterModels.Collection;
import pbl6.ctsv.drl.roster.DrlRosterModels.Filter;
import pbl6.ctsv.drl.roster.DrlRosterModels.FilterKind;
import pbl6.ctsv.drl.roster.DrlRosterModels.Mode;
import pbl6.ctsv.drl.roster.DrlRosterModels.Option;
import pbl6.ctsv.drl.roster.DrlRosterModels.Role;
import pbl6.ctsv.drl.roster.DrlRosterModels.Selection;
import pbl6.ctsv.drl.roster.DrlRosterSelection.Reason;
import pbl6.ctsv.drl.roster.DrlRosterWrites.ExistingScopes;
import pbl6.ctsv.drl.roster.DrlRosterWrites.NewClass;
import pbl6.ctsv.drl.roster.DrlRosterWrites.NewFaculty;
import pbl6.ctsv.drl.support.DrlProblem;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort.VerifiedSourceContext;
import pbl6.ctsv.foundation.api.StaffReferenceSource.Staff;
import pbl6.ctsv.foundation.api.StudentReferenceSource;
import pbl6.ctsv.foundation.api.StudentReferenceSource.CandidateFilter;

import static pbl6.ctsv.drl.roster.DrlRosterModels.collection;
import static pbl6.ctsv.drl.roster.DrlRosterSelection.NO_FILTER;
import static pbl6.ctsv.drl.roster.DrlRosterSelection.byReason;
import static pbl6.ctsv.drl.roster.DrlRosterSelection.candidateFilter;
import static pbl6.ctsv.drl.roster.DrlRosterSelection.reason;
import static pbl6.ctsv.drl.roster.DrlSavedRosterReader.className;
import static pbl6.ctsv.drl.roster.DrlSavedRosterReader.matchesStudent;
import static pbl6.ctsv.drl.roster.DrlSavedRosterReader.unitName;
import static pbl6.ctsv.drl.support.DrlWire.fold;
import static pbl6.ctsv.drl.support.DrlWire.id;

/** Read Path 1 workflows (SYNC-gated) for roster selection and assignment previews. */
public final class DrlRosterQueries {
    private static final List<String> NO_ACTIONS = List.of();
    private static final List<String> CREATE = List.of("create");

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Candidate(String studentId, String studentCode, String studentName, String trainingClassId,
                            String trainingClassName, String evaluationClassId, String evaluationClassName,
                            String facultyId, String facultyName, String cohortId, String curriculumType,
                            String reason, List<String> allowedActions) {}

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record FacultyScope(String facultyId, String name, String facultyRoundId, String representativeStaffId,
                               Option suggestedRepresentative) {}

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record ClassScope(String evaluationClassId, String name, String facultyId, String classRoundId,
                             String leaderStudentId, String advisorStaffId, Option suggestedLeader, Option suggestedAdvisor) {}

    public record Check(long consideredCount, long eligibleCount, long skippedCount, Map<String, Long> skippedByReason,
                        List<FacultyScope> facultyScopes, List<ClassScope> classScopes) {}

    public record Summary(String roundId, List<String> allowedActions, Map<String, Long> countsByReason,
                          List<ClassTotals> classes) {}

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record ClassTotals(String evaluationClassId, String evaluationClassName, String facultyId, String facultyName,
                              List<String> eligibleStudentIds, long alreadyCount) {}

    private static final class ClassCounts {
        private final Long faculty;
        private final List<String> eligible = new ArrayList<>();
        private long already;

        ClassCounts(Long faculty) {
            this.faculty = faculty;
        }

        void count(long student, Reason reason) {
            if (reason == Reason.ELIGIBLE) {
                eligible.add(id(student));
            } else if (reason == Reason.ALREADY_IN_ROUND) {
                already++;
            }
        }
    }

    private final DrlRosterSelection selectionPolicy;
    private final TransactionTemplate reads;
    private final DrlRosterAccess access;
    private final StudentReferenceSource students;
    private final DrlPeopleOptions people;
    private final DrlRosterWrites writes;
    private final DrlReferenceData references;

    DrlRosterQueries(DrlRosterSelection selectionPolicy, PlatformTransactionManager transactions,
                     DrlRosterAccess access, StudentReferenceSource students, DrlPeopleOptions people,
                     DrlRosterWrites writes, DrlReferenceData references) {
        this.selectionPolicy = selectionPolicy;
        this.reads = new TransactionTemplate(transactions);
        this.access = access;
        this.students = students;
        this.people = people;
        this.writes = writes;
        this.references = references;
    }

    private CandidateFilter previewFilter(VerifiedSourceContext source, Round round, Filter filter, String keyword) {
        var marks = selectionPolicy.marks(round);
        var scope = candidateFilter(round, filter, null, null, marks);
        String search = fold(keyword);
        if (search.isEmpty()) {
            return scope;
        }
        // Narrow IDs inside the same verified snapshot so Foundation counts and pages the filtered set.
        var ids = students.select(source, scope).stream().map(StudentReferenceSource.Selection::studentId)
                .collect(Collectors.toCollection(HashSet::new));
        var identities = students.studentIdentities(ids);
        ids.removeIf(studentId -> !matchesStudent(identities.get(studentId), search));
        return candidateFilter(round, filter, null, ids, marks);
    }

    public Collection<Candidate> preview(long actor, long roundId, Filter filter, String keyword, int page, int size) {
        return withSource(actor, roundId, (source, round) -> {
            var scope = previewFilter(source, round, filter, keyword);
            var result = students.preview(source, scope, page, size);
            var counts = new EnumMap<Reason, Long>(Reason.class);
            result.counts().forEach((facts, count) -> counts.merge(reason(facts), count, Long::sum));
            var classIds = new HashSet<Long>();
            var facultyIds = new HashSet<Long>();
            for (var candidate : result.items()) {
                addPresent(classIds, candidate.trainingClassId());
                addPresent(classIds, candidate.selection().evaluationClassId());
                addPresent(facultyIds, candidate.selection().facultyId());
            }
            var classes = students.classIdentities(classIds);
            var faculties = students.unitIdentities(facultyIds);
            var items = result.items().stream().map(row -> {
                var selection = row.selection();
                return new Candidate(id(selection.studentId()), row.mssv(), row.fullName(), id(row.trainingClassId()),
                        className(findIdentity(classes, row.trainingClassId())), id(selection.evaluationClassId()),
                        className(findIdentity(classes, selection.evaluationClassId())), id(selection.facultyId()),
                        unitName(findIdentity(faculties, selection.facultyId())), id(row.cohortId()), row.curriculumType(),
                        reason(selection.classification()).name(), NO_ACTIONS);
            }).toList();
            return collection(roundId, items, page, size, result.totalElements(), CREATE, byReason(counts));
        });
    }

    public DrlRosterIndex compact(long actor, long roundId) {
        return withSource(actor, roundId, (source, round) -> {
            var selection = new Selection(Mode.ALL_FILTERED, NO_FILTER, List.of(), List.of());
            var eligible = selectionPolicy.resolve(source, round, selection).eligible();
            var metadata = selectionPolicy.metadata(source, round.semesterId(), eligible);
            var index = new DrlRosterIndex.Builder();
            for (var row : eligible) {
                var item = metadata.get(row.studentId());
                index.add(row.studentId(), null, row.evaluationClassId(), row.facultyId(), item.combined(),
                        item.cohortId(), item.cohortCode(), item.curriculumType());
            }
            return index.build(roundId, students);
        });
    }

    public Summary summary(long actor, long roundId, Filter filter) {
        return withSource(actor, roundId, (source, round) -> {
            var scope = candidateFilter(round, filter, null, null, selectionPolicy.marks(round));
            var reasons = new EnumMap<Reason, Long>(Reason.class);
            var grouped = new TreeMap<Long, ClassCounts>();
            var facultyIds = new HashSet<Long>();
            for (var row : students.select(source, scope)) {
                var reason = reason(row.classification());
                reasons.merge(reason, 1L, Long::sum);
                if (row.evaluationClassId() != null) {
                    addPresent(facultyIds, row.facultyId());
                    grouped.computeIfAbsent(row.evaluationClassId(), ignored -> new ClassCounts(row.facultyId()))
                            .count(row.studentId(), reason);
                }
            }
            var classes = students.classIdentities(grouped.keySet());
            var faculties = students.unitIdentities(facultyIds);
            var items = new ArrayList<ClassTotals>();
            grouped.forEach((classId, totals) -> items.add(new ClassTotals(id(classId), className(classes.get(classId)),
                    id(totals.faculty), unitName(findIdentity(faculties, totals.faculty)), List.copyOf(totals.eligible),
                    totals.already)));
            return new Summary(id(roundId), CREATE, byReason(reasons), List.copyOf(items));
        });
    }

    public Collection<Option> filters(long actor, long roundId, FilterKind kind, Filter filter, int page, int size) {
        return withSource(actor, roundId, (source, round) -> {
            var rows = students.select(source, candidateFilter(round, filter.without(kind), null, null, selectionPolicy.marks(round)));
            var options = switch (kind) {
                case FACULTY -> facultyOptions(rows);
                case EVALUATION_CLASS -> classOptions(rows);
                case COHORT -> cohortOptions(source, round.semesterId(), rows);
            };
            var result = DrlPeopleOptions.optionPage(options, null, page, size);
            return collection(roundId, result.items(), page, size, result.totalElements(), NO_ACTIONS, null);
        });
    }

    public Check check(long actor, long roundId, Selection selection) {
        return withSource(actor, roundId, (source, round) -> {
            var result = selectionPolicy.resolve(source, round, selection);
            var facultyIds = new HashSet<Long>();
            var classToFaculty = new TreeMap<Long, Long>();
            for (var row : result.eligible()) {
                facultyIds.add(row.facultyId());
                classToFaculty.put(row.evaluationClassId(), row.facultyId());
            }
            var existing = writes.existingScopes(roundId);
            var suggestions = suggestions(source, round, facultyIds, classToFaculty, existing);
            var facultyIdentities = students.unitIdentities(facultyIds);
            var classIdentities = students.classIdentities(classToFaculty.keySet());
            var faculties = facultyIds.stream().sorted().map(facultyId -> {
                var stored = existing.faculties().get(facultyId);
                return new FacultyScope(id(facultyId), unitName(facultyIdentities.get(facultyId)),
                        stored == null ? null : id(stored.facultyRoundId()),
                        stored == null ? null : id(stored.representativeStaffId()),
                        suggestions.representatives().get(facultyId));
            }).toList();
            var classes = classToFaculty.entrySet().stream().map(entry -> {
                long classId = entry.getKey();
                long facultyId = entry.getValue();
                var stored = existing.classes().get(classId);
                if (stored != null) {
                    if (stored.facultyId() != facultyId) {
                        throw DrlProblem.conflict("DRL_ROSTER_SCOPE_CHANGED",
                                "Khoa quản lý lớp đã thay đổi. Hãy kiểm tra lại phạm vi danh sách xét.");
                    }
                    if (stored.locked()) {
                        throw DrlProblem.conflict("DRL_CLASS_RESULT_LOCKED", "Lớp đã chốt điểm hoặc đã lập hồ sơ.");
                    }
                }
                return new ClassScope(id(classId), className(classIdentities.get(classId)), id(facultyId),
                        stored == null ? null : id(stored.classRoundId()), stored == null ? null : id(stored.leaderStudentId()),
                        stored == null ? null : id(stored.advisorStaffId()),
                        suggestions.leaders().get(classId), suggestions.advisors().get(classId));
            }).toList();
            return new Check(result.consideredCount(), result.eligible().size(), result.skippedCount(),
                    result.skippedByReason(), faculties, classes);
        });
    }

    private record Suggestions(Map<Long, Option> representatives, Map<Long, Option> leaders, Map<Long, Option> advisors) {}

    private Suggestions suggestions(VerifiedSourceContext source, Round round, Set<Long> facultyIds,
                                    Map<Long, Long> classToFaculty, ExistingScopes existing) {
        if (round.state() != 1) {
            return new Suggestions(Map.of(), Map.of(), Map.of());
        }
        var faculties = facultyIds.stream().filter(key -> !existing.faculties().containsKey(key))
                .map(key -> new NewFaculty(key, null)).toList();
        var classes = classToFaculty.entrySet().stream().filter(row -> !existing.classes().containsKey(row.getKey()))
                .map(row -> new NewClass(row.getKey(), row.getValue(), null, null)).toList();
        var defaults = DrlRosterDefaults.resolve(references, source, round.semesterId(), faculties, classes);
        var representatives = new HashMap<Long, Option>();
        var advisors = new HashMap<Long, Option>();
        var leaders = new HashMap<Long, Option>();
        for (var faculty : defaults.faculties()) {
            if (faculty.representativeStaffId() != null) {
                var dean = defaults.serving().facultyMembers().get(faculty.representativeStaffId());
                representatives.put(faculty.facultyId(), staffOption(dean, null));
            }
        }
        for (var classroom : defaults.classes()) {
            long classId = classroom.evaluationClassId();
            if (classroom.advisorStaffId() != null) {
                advisors.put(classId, staffOption(defaults.serving().uniqueAdvisor(classId), true));
            }
            if (classroom.leaderStudentId() != null) {
                var leader = defaults.leaders().get(classroom.leaderStudentId());
                leaders.put(classId, new Option(id(leader.studentId()), leader.mssv(), leader.fullName(), NO_ACTIONS));
            }
        }
        return new Suggestions(representatives, leaders, advisors);
    }

    private static Option staffOption(Staff staff, Boolean sourceAssigned) {
        return new Option(id(staff.id()), staff.code(), staff.fullName(), NO_ACTIONS, sourceAssigned);
    }

    public Collection<Option> choices(long actor, long roundId, Role role, long scopeId, AdvisorScope advisorScope,
                                      String keyword, int page, int size) {
        return withSource(actor, roundId, (source, round) -> {
            Filter filter = role == Role.REPRESENTATIVE ? new Filter(scopeId, null, null, null, null)
                    : new Filter(null, scopeId, null, null, null);
            var rows = students.select(source, candidateFilter(round, filter, null, null, selectionPolicy.marks(round)));
            if (rows.stream().noneMatch(row -> reason(row.classification()) == Reason.ELIGIBLE)) {
                throw DrlProblem.notFound();
            }
            var result = people.find(source, roundId, round.semesterId(), role, scopeId, advisorScope, keyword, page, size);
            return collection(roundId, result.items(), page, size, result.totalElements(), NO_ACTIONS, null);
        });
    }

    private <T> T withSource(long actor, long roundId, BiFunction<VerifiedSourceContext, Round, T> query) {
        access.requireManage(actor);
        return reads.execute(transaction -> {
            var source = access.source();
            var round = access.round(roundId, false);
            access.requireManage(actor);
            access.requireOpen(round);
            access.requireSemester(source, round);
            T result = query.apply(source, round);
            access.requireManage(actor);
            return result;
        });
    }

    private List<Option> facultyOptions(List<StudentReferenceSource.Selection> rows) {
        var ids = new HashSet<Long>();
        rows.forEach(row -> addPresent(ids, row.facultyId()));
        return students.unitIdentities(ids).values().stream()
                .map(unit -> new Option(id(unit.id()), unit.code(), unit.name(), NO_ACTIONS)).toList();
    }

    private List<Option> classOptions(List<StudentReferenceSource.Selection> rows) {
        var ids = new HashSet<Long>();
        rows.forEach(row -> addPresent(ids, row.evaluationClassId()));
        return students.classIdentities(ids).values().stream()
                .map(item -> new Option(id(item.id()), item.code(), item.name(), NO_ACTIONS)).toList();
    }

    private List<Option> cohortOptions(VerifiedSourceContext source, long semesterId,
                                       List<StudentReferenceSource.Selection> rows) {
        // The narrow selection contains class and faculty IDs. Cohorts need one profile read for the scoped IDs.
        var profiles = students.findStudents(source, semesterId, rows.stream()
                .map(StudentReferenceSource.Selection::studentId).toList());
        var options = new HashMap<Long, Option>();
        for (var student : profiles.values()) {
            var cohort = student.cohort();
            if (cohort != null && cohort.present()) {
                String label = cohort.admissionYear() == null ? cohort.code() : cohort.admissionYear();
                options.putIfAbsent(cohort.id(), new Option(id(cohort.id()), cohort.code(), label, NO_ACTIONS));
            }
        }
        return List.copyOf(options.values());
    }

    private static void addPresent(Set<Long> values, Long value) {
        if (value != null) {
            values.add(value);
        }
    }

    private static <T> T findIdentity(Map<Long, T> identities, Long id) {
        return id == null ? null : identities.get(id);
    }
}
