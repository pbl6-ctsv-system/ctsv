package pbl6.ctsv.drl.roster;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import pbl6.ctsv.drl.reference.DrlReferenceData;
import pbl6.ctsv.drl.roster.DrlRosterModels.Role;
import pbl6.ctsv.drl.roster.DrlRosterQueries.Option;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort.VerifiedSourceContext;
import pbl6.ctsv.foundation.api.StaffReferenceSource.Staff;

/** The caller checks the round and resolves the authorized evaluation class or faculty before lookup. */
public final class DrlPeopleOptions {
    private static final Comparator<Option> OPTION_ORDER = Comparator
            .comparing(Option::code, Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparingLong(option -> Long.parseLong(option.id()));

    public record Page(List<Option> items, long totalElements) {}

    private final DrlReferenceData references;

    public DrlPeopleOptions(DrlReferenceData references) {
        this.references = references;
    }

    public Page find(VerifiedSourceContext source, long semesterId, Role role, long scopeId, String keyword,
                     int page, int size) {
        var options = switch (role) {
            case LEADER -> references.findClassRoster(source, semesterId, scopeId).members().stream()
                    .map(student -> new Option(Long.toString(student.studentId()), student.mssv(),
                            student.fullName(), List.of()))
                    .toList();
            case ADVISOR -> staffOptions(references.findHomeroomReplacementCandidates(source, scopeId, keyword));
            case REPRESENTATIVE -> staffOptions(references.findFacultyRepresentatives(source, scopeId));
        };
        // The advisor port already applies the literal name/code search using the source collation.
        return optionPage(options, role == Role.ADVISOR ? null : keyword, page, size);
    }

    private static List<Option> staffOptions(List<Staff> staff) {
        return staff.stream().map(person -> new Option(Long.toString(person.id()), person.code(),
                person.fullName(), List.of())).toList();
    }

    static Page optionPage(List<Option> options, String keyword, int page, int size) {
        String needle = keyword == null ? "" : keyword.toLowerCase(Locale.ROOT);
        var matches = options.stream()
                .filter(option -> needle.isEmpty() || contains(option.code(), needle) || contains(option.name(), needle))
                .sorted(OPTION_ORDER)
                .toList();
        int start = (int) Math.min((long) page * size, matches.size());
        int end = (int) Math.min((long) start + size, matches.size());
        return new Page(List.copyOf(matches.subList(start, end)), matches.size());
    }

    private static boolean contains(String value, String lowerCasePart) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(lowerCasePart);
    }
}
