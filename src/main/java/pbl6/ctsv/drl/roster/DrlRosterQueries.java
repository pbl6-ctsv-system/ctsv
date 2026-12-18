package pbl6.ctsv.drl.roster;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.BiFunction;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.drl.reference.DrlReferenceData;
import pbl6.ctsv.drl.roster.DrlRosterAccess.Round;
import pbl6.ctsv.drl.roster.DrlRosterModels.Filter;
import pbl6.ctsv.drl.roster.DrlRosterModels.FilterKind;
import pbl6.ctsv.drl.roster.DrlRosterModels.Mode;
import pbl6.ctsv.drl.roster.DrlRosterModels.Role;
import pbl6.ctsv.drl.roster.DrlRosterModels.Selection;
import pbl6.ctsv.drl.roster.DrlRosterWrites.Enrollment;
import pbl6.ctsv.drl.support.DrlPaging;
import pbl6.ctsv.drl.support.DrlProblem;

import static pbl6.ctsv.drl.support.DrlWire.id;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort.VerifiedSourceContext;
import pbl6.ctsv.foundation.api.StudentReferenceSource;
import pbl6.ctsv.foundation.api.StudentReferenceSource.CandidateFilter;
import pbl6.ctsv.foundation.api.StudentReferenceSource.Classification;
import pbl6.ctsv.foundation.api.StudentReferenceSource.ManagingUnit;
import pbl6.ctsv.foundation.api.StudentReferenceSource.StudentIdentity;
import pbl6.ctsv.foundation.api.StudentReferenceSource.TrainingClass;

/** Read workflows and the common source-selection policy used by the roster write. */
public final class DrlRosterQueries {
    private static final List<String> NO_ACTIONS = List.of();
    private static final List<String> CREATE = List.of("create");
    private static final String BALLOT_SCOPE = """
            FROM dbo.RLPhieu AS p
            JOIN dbo.RLLopDot AS l ON l.ID = p.LopDotID
            JOIN dbo.RLKhoaDot AS k ON k.ID = l.KhoaDotID
            """;
    private static final Filter NO_FILTER = new Filter(null, null, null, null);
    private static final Pattern COMBINING_MARKS = Pattern.compile("\\p{M}+");

    public record Collection<T>(List<T> items, DrlPaging page, List<String> allowedActions, Meta meta) {}

    public record Meta(String moduleCode, String scope, String roundId,
                       @JsonInclude(JsonInclude.Include.NON_NULL) Map<String, Long> countsByReason) {}

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Ballot(String ballotId, String studentId, String studentCode, String studentName,
                         String classRoundId, String evaluationClassId, String evaluationClassName,
                         String facultyId, String facultyName, List<String> allowedActions) {}

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Candidate(String studentId, String studentCode, String studentName, String trainingClassId,
                            String trainingClassName, String evaluationClassId, String evaluationClassName,
                            String facultyId, String facultyName, String cohortId, String curriculumType,
                            String reason, List<String> allowedActions) {}

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Option(String id, String code, String name, List<String> allowedActions) {}

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record FacultyScope(String facultyId, String name, String facultyRoundId, String representativeStaffId) {}

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record ClassScope(String evaluationClassId, String name, String facultyId, String classRoundId,
                             String leaderStudentId, String advisorStaffId) {}

    public record Check(long consideredCount, long eligibleCount, long skippedCount, Map<String, Long> skippedByReason,
                        List<FacultyScope> facultyScopes, List<ClassScope> classScopes) {}

    public record Summary(String roundId, List<String> allowedActions, Map<String, Long> countsByReason,
                          List<ClassTotals> classes) {}

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record ClassTotals(String evaluationClassId, String evaluationClassName, String facultyId, String facultyName,
                              List<String> eligibleStudentIds, long alreadyCount, long reviewCount) {}

    private static final class ClassCounts {
        private final Long faculty;
        private final List<String> eligible = new ArrayList<>();
        private long already;
        private long review;

        ClassCounts(Long faculty) {
            this.faculty = faculty;
        }

        void count(long student, Reason reason) {
            switch (reason) {
                case ELIGIBLE -> eligible.add(id(student));
                case ALREADY_IN_ROUND -> already++;
                default -> review++;
            }
        }
    }

    enum Reason {
        ALREADY_IN_ROUND, ACADEMIC_NEEDS_VERIFICATION, ACADEMIC_DATA_MISSING, NO_REGISTERED_COURSES,
        MULTIPLE_COMBINED_CLASSES, EVALUATION_CLASS_MISSING, MANAGING_FACULTY_MISSING, ELIGIBLE, UNAVAILABLE_FOR_ROUND
    }

    record Resolved(List<Long> resolvedStudentIds, List<Enrollment> eligible, Map<String, Long> skippedByReason) {
        long skippedCount() {
            return skippedByReason.values().stream().mapToLong(Long::longValue).sum();
        }

        long consideredCount() {
            return eligible.size() + skippedCount();
        }
    }

    private record BallotRow(long ballotId, long studentId, long classRoundId, long classId, long facultyId) {}
    private record Marks(Set<Long> attached, Set<Long> published) {}

    private final JdbcTemplate jdbc;
    private final TransactionTemplate reads;
    private final DrlRosterAccess access;
    private final StudentReferenceSource students;
    private final DrlPeopleOptions people;
    private final DrlRosterWrites writes;

    public DrlRosterQueries(JdbcTemplate jdbc, PlatformTransactionManager transactions, DrlRosterAccess access,
                            StudentReferenceSource students, DrlReferenceData reference, DrlRosterWrites writes) {
        this.jdbc = jdbc;
        this.reads = new TransactionTemplate(transactions);
        this.access = access;
        this.students = students;
        this.people = new DrlPeopleOptions(reference);
        this.writes = writes;
    }

    public Collection<Ballot> list(long actor, long roundId, Filter filter, String keyword, int page, int size) {
        access.requireManage(actor);
        return reads.execute(transaction -> {
            // Appends hold the same round lock, so page membership and count cannot straddle an append.
            access.round(roundId, true);
            access.requireManage(actor);
            String scope = BALLOT_SCOPE + " WHERE k.DotID = ?";
            var parameters = new ArrayList<Object>();
            parameters.add(roundId);
            if (filter.facultyId() != null) {
                scope += " AND k.KhoaID = ?";
                parameters.add(filter.facultyId());
            }
            if (filter.evaluationClassId() != null) {
                scope += " AND l.LopID = ?";
                parameters.add(filter.evaluationClassId());
            }
            String search = fold(keyword);
            long offset = (long) page * size;
            String query = "SELECT p.ID, p.SinhVienID, l.ID, l.LopID, k.KhoaID " + scope + " ORDER BY p.ID";
            long total = 0;
            if (search.isEmpty()) {
                total = jdbc.queryForObject("SELECT COUNT_BIG(*) " + scope, Long.class, parameters.toArray());
                query += " OFFSET ? ROWS FETCH NEXT ? ROWS ONLY";
                parameters.add(offset);
                parameters.add(size);
            }
            var rows = jdbc.query(query, (row, index) -> new BallotRow(row.getLong(1), row.getLong(2),
                    row.getLong(3), row.getLong(4), row.getLong(5)), parameters.toArray());
            var identities = students.studentIdentities(rows.stream().map(BallotRow::studentId)
                    .collect(Collectors.toSet()));
            var classes = students.classIdentities(rows.stream().map(BallotRow::classId).collect(Collectors.toSet()));
            // Historical labels come from Foundation by attached IDs. Search before slicing the result.
            if (!search.isEmpty()) {
                var matches = rows.stream().filter(row -> matchesStudent(identities.get(row.studentId()), search)
                        || fold(className(classes.get(row.classId()))).contains(search)).toList();
                total = matches.size();
                rows = matches.stream().skip(offset).limit(size).toList();
            }
            return collection(roundId, ballots(rows, identities, classes), page, size, total, NO_ACTIONS, null);
        });
    }

    private List<Ballot> ballots(List<BallotRow> rows, Map<Long, StudentIdentity> identities,
                                 Map<Long, TrainingClass> classes) {
        var faculties = students.unitIdentities(rows.stream().map(BallotRow::facultyId).collect(Collectors.toSet()));
        return rows.stream().map(row -> {
            var student = identities.get(row.studentId());
            return new Ballot(id(row.ballotId()), id(row.studentId()), student == null ? null : student.mssv(),
                    student == null ? null : student.fullName(), id(row.classRoundId()), id(row.classId()),
                    className(classes.get(row.classId())), id(row.facultyId()), unitName(faculties.get(row.facultyId())),
                    NO_ACTIONS);
        }).toList();
    }

    private static String fold(String text) {
        if (text == null) {
            return "";
        }
        String decomposed = Normalizer.normalize(text.toLowerCase(Locale.ROOT), Normalizer.Form.NFD);
        return COMBINING_MARKS.matcher(decomposed).replaceAll("").replace('đ', 'd');
    }

    private static boolean matchesStudent(StudentIdentity student, String search) {
        return student != null && (fold(student.mssv()).contains(search) || fold(student.fullName()).contains(search));
    }

    private CandidateFilter previewFilter(VerifiedSourceContext source, Round round, Filter filter, String keyword) {
        var marks = marks(round);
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

    public Summary summary(long actor, long roundId, Filter filter) {
        return withSource(actor, roundId, (source, round) -> {
            var scope = candidateFilter(round, filter, null, null, marks(round));
            var reasons = new EnumMap<Reason, Long>(Reason.class);
            var grouped = new TreeMap<Long, ClassCounts>();
            var facultyIds = new HashSet<Long>();
            for (var row : students.select(source, scope)) {
                var reason = reason(row.classification());
                reasons.merge(reason, 1L, Long::sum);
                // Rows without a resolved class contribute to the school totals only.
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
                    totals.already, totals.review)));
            return new Summary(id(roundId), CREATE, byReason(reasons), List.copyOf(items));
        });
    }

    public Collection<Option> filters(long actor, long roundId, FilterKind kind, Filter filter, int page, int size) {
        return withSource(actor, roundId, (source, round) -> {
            var remaining = switch (kind) {
                case FACULTY -> new Filter(null, filter.evaluationClassId(), filter.cohortId(), filter.curriculumType());
                case EVALUATION_CLASS -> new Filter(filter.facultyId(), null, filter.cohortId(), filter.curriculumType());
                case COHORT -> new Filter(filter.facultyId(), filter.evaluationClassId(), null, filter.curriculumType());
            };
            var rows = students.select(source, candidateFilter(round, remaining, null, null, marks(round)));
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
            var result = resolve(source, round, selection);
            var facultyIds = new HashSet<Long>();
            var classToFaculty = new TreeMap<Long, Long>();
            for (var row : result.eligible()) {
                facultyIds.add(row.facultyId());
                classToFaculty.put(row.evaluationClassId(), row.facultyId());
            }
            var existing = writes.existingScopes(roundId);
            var facultyIdentities = students.unitIdentities(facultyIds);
            var classIdentities = students.classIdentities(classToFaculty.keySet());
            var faculties = facultyIds.stream().sorted().map(facultyId -> {
                var stored = existing.faculties().get(facultyId);
                return new FacultyScope(id(facultyId), unitName(facultyIdentities.get(facultyId)),
                        stored == null ? null : id(stored.facultyRoundId()),
                        stored == null ? null : id(stored.representativeStaffId()));
            }).toList();
            var classes = classToFaculty.entrySet().stream().map(entry -> {
                long classId = entry.getKey();
                long facultyId = entry.getValue();
                var stored = existing.classes().get(classId);
                if (stored != null && stored.facultyId() != facultyId) {
                    throw DrlProblem.roundConflict("DRL_ROSTER_SCOPE_CHANGED",
                            "Khoa quản lý lớp đã thay đổi. Hãy kiểm tra lại phạm vi danh sách xét.");
                }
                return new ClassScope(id(classId), className(classIdentities.get(classId)), id(facultyId),
                        stored == null ? null : id(stored.classRoundId()), stored == null ? null : id(stored.leaderStudentId()),
                        stored == null ? null : id(stored.advisorStaffId()));
            }).toList();
            return new Check(result.consideredCount(), result.eligible().size(), result.skippedCount(),
                    result.skippedByReason(), faculties, classes);
        });
    }

    public Collection<Option> choices(long actor, long roundId, Role role, long scopeId, String keyword,
                                      int page, int size) {
        return withSource(actor, roundId, (source, round) -> {
            Filter filter = role == Role.REPRESENTATIVE ? new Filter(scopeId, null, null, null)
                    : new Filter(null, scopeId, null, null);
            var rows = students.select(source, candidateFilter(round, filter, null, null, marks(round)));
            if (rows.stream().noneMatch(row -> reason(row.classification()) == Reason.ELIGIBLE)) {
                throw DrlProblem.notFound();
            }
            var result = people.find(source, round.semesterId(), role, scopeId, keyword, page, size);
            return collection(roundId, result.items(), page, size, result.totalElements(), NO_ACTIONS, null);
        });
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
        return switch (facts.academic()) {
            case NEGATIVE, MULTIPLE -> Reason.ACADEMIC_NEEDS_VERIFICATION;
            case MISSING, NULL -> Reason.ACADEMIC_DATA_MISSING;
            case ZERO -> Reason.NO_REGISTERED_COURSES;
            case POSITIVE -> switch (facts.placement()) {
                case MULTIPLE_COMBINED -> Reason.MULTIPLE_COMBINED_CLASSES;
                case NO_TRAINING_CLASS -> Reason.EVALUATION_CLASS_MISSING;
                case RESOLVED -> {
                    if (facts.missingTrainingClass()) {
                        yield Reason.EVALUATION_CLASS_MISSING;
                    }
                    yield facts.missingFaculty() ? Reason.MANAGING_FACULTY_MISSING : Reason.ELIGIBLE;
                }
            };
        };
    }

    private <T> T withSource(long actor, long roundId, BiFunction<VerifiedSourceContext, Round, T> query) {
        access.requireManage(actor);
        return reads.execute(transaction -> {
            var source = access.source();
            var round = access.round(roundId, false);
            access.requireManage(actor);
            access.requireOpen(round);
            access.requireSemester(source, round);
            return query.apply(source, round);
        });
    }

    private Marks marks(Round round) {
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

    private static CandidateFilter candidateFilter(Round round, Filter filter, Set<Long> classes, Set<Long> explicit,
                                                    Marks marks) {
        Set<Long> classScope = classes;
        if (filter.evaluationClassId() != null) {
            long fromFilter = filter.evaluationClassId();
            classScope = classes == null || classes.contains(fromFilter) ? Set.of(fromFilter) : Set.of();
        }
        return new CandidateFilter(round.semesterId(), filter.cohortId(), filter.curriculumType(), filter.facultyId(),
                classScope, explicit, marks.attached(), marks.published(),
                new StudentReferenceSource.ClassCriteria("HT1", DrlReferenceData.FACULTY_GROUP, null));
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

    private static <T> Collection<T> collection(long roundId, List<T> items, int page, int size, long total,
                                                 List<String> actions, Map<String, Long> counts) {
        return new Collection<>(items, DrlPaging.of(page, size, total),
                actions, new Meta("DRL", "QUAN_LY", id(roundId), counts));
    }

    private static Map<String, Long> byReason(EnumMap<Reason, Long> counts) {
        var wire = new LinkedHashMap<String, Long>();
        counts.forEach((reason, count) -> wire.put(reason.name(), count));
        return Collections.unmodifiableMap(wire);
    }

    private static void addPresent(Set<Long> values, Long value) {
        if (value != null) {
            values.add(value);
        }
    }

    private static <T> T findIdentity(Map<Long, T> identities, Long id) {
        return id == null ? null : identities.get(id);
    }

    private static String className(TrainingClass value) {
        return value == null ? null : value.name();
    }

    private static String unitName(ManagingUnit value) {
        return value == null ? null : value.name();
    }
}
