package pbl6.ctsv.drl.roster;

import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import pbl6.ctsv.drl.reference.DrlReferenceData;
import pbl6.ctsv.drl.roster.DrlRosterModels.AdvisorScope;
import pbl6.ctsv.drl.roster.DrlRosterModels.Option;
import pbl6.ctsv.drl.roster.DrlRosterModels.Role;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort.VerifiedSourceContext;
import pbl6.ctsv.foundation.api.StaffReferenceSource.Staff;
import pbl6.ctsv.foundation.api.StudentReferenceSource;

import static pbl6.ctsv.drl.support.DrlWire.fold;

/** The caller checks the round and resolves the authorized evaluation class or faculty before lookup. */
public final class DrlPeopleOptions {
    private static final Comparator<Option> OPTION_ORDER = Comparator
            .comparing(Option::code, Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparingLong(option -> Long.parseLong(option.id()));

    public record Page(List<Option> items, long totalElements) {}

    private final DrlReferenceData references;
    private final StudentReferenceSource students;
    private final NamedParameterJdbcTemplate jdbc;

    public DrlPeopleOptions(DrlReferenceData references, StudentReferenceSource students, JdbcTemplate jdbc) {
        this.references = references;
        this.students = students;
        this.jdbc = new NamedParameterJdbcTemplate(jdbc);
    }

    public Page find(VerifiedSourceContext source, long roundId, long semesterId, Role role, long scopeId,
                     AdvisorScope advisorScope, String keyword, int page, int size) {
        return switch (role) {
            case LEADER -> {
                var options = references.findClassRoster(source, semesterId, scopeId).members().stream()
                        .map(student -> new Option(Long.toString(student.studentId()), student.mssv(),
                                student.fullName(), List.of()))
                        .toList();
                yield markRoster(roundId, optionPage(options, keyword, page, size));
            }
            case ADVISOR -> advisors(source, semesterId, scopeId, advisorScope, keyword, page, size);
            case REPRESENTATIVE -> optionPage(references.findFacultyRepresentatives(source, scopeId).stream()
                    .map(person -> staffOption(person, null, switch (person.position()) {
                        case TRUONG_KHOA -> "Trưởng khoa";
                        case PHO_TRUONG_KHOA -> "Phó trưởng khoa";
                        case NONE -> null;
                    })).toList(), keyword, page, size);
        };
    }

    private Page markRoster(long roundId, Page options) {
        if (options.items().isEmpty()) {
            return options;
        }
        var ids = options.items().stream().map(option -> Long.parseLong(option.id())).toList();
        var attached = new HashSet<>(jdbc.queryForList("""
                SELECT p.SinhVienID FROM dbo.RLPhieu p
                JOIN dbo.RLLopDot l ON l.ID = p.LopDotID
                JOIN dbo.RLKhoaDot k ON k.ID = l.KhoaDotID
                WHERE k.DotID = :round AND p.SinhVienID IN (:ids)
                """, Map.of("round", roundId, "ids", ids), Long.class));
        var marked = options.items().stream().map(option -> attached.contains(Long.valueOf(option.id())) ? option
                : new Option(option.id(), option.code(), option.name(), List.of(), null, "Ngoài danh sách xét")).toList();
        return new Page(marked, options.totalElements());
    }

    private Page advisors(VerifiedSourceContext source, long semesterId, long classId, AdvisorScope scope,
                          String keyword, int page, int size) {
        var candidates = scope == AdvisorScope.ALL_FACULTIES ? references.findFacultyStaff(source)
                : references.findHomeroomReplacementCandidates(source, classId, null);
        var options = new HashMap<Long, Option>();
        var employingUnits = new HashMap<String, Long>();
        for (Staff person : candidates) {
            options.put(person.id(), staffOption(person, null, null));
            employingUnits.put(Long.toString(person.id()), person.employingUnitId());
        }
        for (Staff person : references.findAssignedAdvisors(source, semesterId, classId)) {
            options.put(person.id(), staffOption(person, true, null));
            employingUnits.put(Long.toString(person.id()), person.employingUnitId());
        }
        var result = optionPage(List.copyOf(options.values()), keyword, page, size);
        var unitIds = result.items().stream().map(option -> employingUnits.get(option.id()))
                .filter(Objects::nonNull).collect(Collectors.toSet());
        if (unitIds.isEmpty()) {
            return result;
        }
        var units = students.unitIdentities(unitIds);
        var items = result.items().stream().map(option -> {
            Long unitId = employingUnits.get(option.id());
            var unit = unitId == null ? null : units.get(unitId);
            return new Option(option.id(), option.code(), option.name(), List.of(), option.sourceAssigned(),
                    unit == null ? null : unit.name());
        }).toList();
        return new Page(items, result.totalElements());
    }

    private static Option staffOption(Staff person, Boolean sourceAssigned, String description) {
        return new Option(Long.toString(person.id()), person.code(), person.fullName(), List.of(), sourceAssigned,
                description);
    }

    static Page optionPage(List<Option> options, String keyword, int page, int size) {
        String needle = fold(keyword);
        var matches = options.stream()
                .filter(option -> needle.isEmpty() || contains(option.code(), needle) || contains(option.name(), needle))
                .sorted(OPTION_ORDER)
                .toList();
        int start = (int) Math.min((long) page * size, matches.size());
        int end = (int) Math.min((long) start + size, matches.size());
        return new Page(List.copyOf(matches.subList(start, end)), matches.size());
    }

    private static boolean contains(String value, String foldedNeedle) {
        return value != null && fold(value).contains(foldedNeedle);
    }
}
