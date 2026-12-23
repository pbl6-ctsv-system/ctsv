package pbl6.ctsv.mghp.service.reports;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.security.MessageDigest;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.mghp.HandlerException.ReportsProblem;
import pbl6.ctsv.mghp.dto.reports.ReportSnapshot;
import pbl6.ctsv.mghp.dto.reports.ReportsFilter;
import pbl6.ctsv.mghp.mapper.reports.ReportsMetrics;
import pbl6.ctsv.mghp.repository.reports.ReportsRepository;
import pbl6.ctsv.mghp.service.authz.MghpActors;
import pbl6.ctsv.mghp.service.authz.MghpAuthorization;
import pbl6.ctsv.mghp.validator.policy.PolicyDisplayCodes;

@Service
@ConditionalOnProperty(name = "ctsv.mghp.applications.enabled", havingValue = "true")
public class ReportsService {

    private final MghpActors access;

    private final MghpAuthorization permissions;

    private final ReportsRepository repository;

    private final ObjectMapper json;

    private final TransactionTemplate transactions;

    public ReportsService(MghpActors access, MghpAuthorization permissions, ReportsRepository repository,
            ObjectMapper json, PlatformTransactionManager manager) {
        this.access = access;
        this.permissions = permissions;
        this.repository = repository;
        this.json = json;
        transactions = new TransactionTemplate(manager);
        transactions.setReadOnly(true);
        transactions.setIsolationLevel(TransactionDefinition.ISOLATION_SERIALIZABLE);
    }

    public ReportSnapshot snapshot(AuthAccess.Principal principal, ReportsFilter filter) {
        return snapshot(principal, filter, List.of());
    }

    public ReportSnapshot snapshot(AuthAccess.Principal principal, ReportsFilter filter, List<Long> semesters) {
        return snapshot(principal, filter, semesters, false);
    }

    public ReportSnapshot exportSnapshot(AuthAccess.Principal principal, List<Long> semesters) {
        return snapshot(principal, new ReportsFilter("operations", null, null, null, List.of()), semesters, true);
    }

    private ReportSnapshot snapshot(AuthAccess.Principal principal, ReportsFilter filter, List<Long> semesters,
            boolean export) {
        return transactions.execute(s -> {
            var actor = access.management(principal);
            if (export)
                permissions.requireManagement(actor.userId(), "mghp.report.export");
            else if (!filter.view().equals("results")
                    || !permissions.canManagement(actor.userId(), "mghp.report.summary"))
                permissions.requireManagement(actor.userId(), "mghp.report.read");
            var rounds = repository.rounds(filter, semesters).stream().map(ReportsService::wire).toList();
            var cases = repository.cases(filter, semesters);
            try {
                return new ReportSnapshot(Instant.now().toString(), filter,
                        HexFormat.of()
                            .formatHex(MessageDigest.getInstance("SHA-256")
                                .digest(json.writeValueAsBytes(List.of(filter, rounds, cases)))),
                        rounds, cases);
            }
            catch (Exception ex) {
                throw new IllegalStateException("Report serialization failed", ex);
            }
        });
    }

    public static Map<String, Object> wire(Map<String, Object> row) {
        var out = new LinkedHashMap<String, Object>();
        row.forEach((k, v) -> out.put(k,
                v instanceof OffsetDateTime time ? time.toInstant().toString() : v == null ? null : v.toString()));
        return out;
    }

    public static long completed(List<Map<String, Object>> rounds) {
        return rounds.stream().filter(r -> "completed".equals(r.get("status"))).count();
    }

    public Map<String, Object> summary(ReportSnapshot s) {
        var data = s.cases();
        var out = new LinkedHashMap<String, Object>();
        out.put("asOf", s.asOf());
        out.put("view", s.filters().view());
        out.put("filters", s.filters());
        out.put("dataHash", s.hash());
        out.put("totals", ReportsMetrics.totals(data, completed(s.rounds())));
        out.put("stages",
                s.filters().view().equals("results") ? List.of()
                        : ReportsMetrics.STAGES.entrySet()
                            .stream()
                            .map(e -> Map.of("key", e.getKey(), "label", e.getValue(), "applicationCount",
                                    data.stream()
                                        .filter(c -> c.stage().equals(e.getKey()))
                                        .map(ReportsMetrics.Case::applicationId)
                                        .distinct()
                                        .count()))
                            .toList());
        var outcomes = s.filters().view().equals("operations") ? ReportsMetrics.outcomes(data)
                : ReportsMetrics.publicationOutcomes(data);
        out.put("outcomes", List.of("granted", "not_granted", "pending")
            .stream()
            .map(k -> Map.of("key", k, "label",
                    s.filters().view().equals("operations") ? selectionLabel(k) : ReportsMetrics.outcomeLabel(k),
                    "studentCount", outcomes.values().stream().filter(k::equals).count()))
            .toList());
        out.put("policies",
                ReportsMetrics.breakdown(data, ReportsMetrics.Case::policyCode, ReportsMetrics.Case::policyCode));
        out.put("faculties",
                ReportsMetrics.breakdown(data, ReportsMetrics.Case::facultyId, ReportsMetrics.Case::facultyName));
        out.put("rounds", s.rounds().stream().map(r -> {
            var item = new LinkedHashMap<String, Object>();
            for (String k : List.of("id", "code", "name", "status", "semesterId", "semesterCode", "semesterName",
                    "academicYear", "publishedAt", "completedAt"))
                item.put(k, r.get(k));
            item.put("totals",
                    ReportsMetrics.totals(data.stream().filter(c -> c.roundId().equals(r.get("id"))).toList(),
                            "completed".equals(r.get("status")) ? 1 : 0));
            if (s.filters().view().equals("operations")) {
                item.put("timeline", timeline(r));
                item.put("operations",
                        ReportsMetrics.operations(data.stream().filter(c -> c.roundId().equals(r.get("id"))).toList()));
                item.put("durationDays", days(r.get("openedAt"), r.get("completedAt"), false));
                item.put("publicationDelayDays", days(r.get("publicationEnd"), r.get("publishedAt"), true));
            }
            return item;
        }).toList());
        var terms = new LinkedHashMap<String, Map<String, Object>>();
        for (var r : s.rounds())
            terms.computeIfAbsent((String) r.get("semesterId"), k -> {
                var t = new LinkedHashMap<String, Object>();
                t.put("id", k);
                t.put("name", r.get("semesterName"));
                t.put("code", r.get("semesterCode"));
                t.put("academicYear", r.get("academicYear"));
                t.put("semesterOrder", r.get("semesterOrder"));
                return t;
            });
        out.put("semesters", terms.values().stream().map(t -> {
            var members = data.stream().filter(c -> c.semesterId().equals(t.get("id"))).toList();
            t.put("totals", ReportsMetrics.totals(members, s.rounds()
                .stream()
                .filter(r -> Objects.equals(r.get("semesterId"), t.get("id")) && "completed".equals(r.get("status")))
                .count()));
            t.put("policies", ReportsMetrics.breakdown(members, ReportsMetrics.Case::policyCode,
                    ReportsMetrics.Case::policyCode));
            return t;
        }).toList());
        return out;
    }

    public static BigDecimal days(Object start, Object end, boolean allowNegative) {
        if (start == null || end == null)
            return null;
        try {
            long seconds = Duration
                .between(OffsetDateTime.parse(start.toString()).toInstant(),
                        OffsetDateTime.parse(end.toString()).toInstant())
                .getSeconds();
            if (seconds < 0 && !allowNegative)
                return null;
            return BigDecimal.valueOf(seconds).divide(BigDecimal.valueOf(86400), 1, RoundingMode.HALF_UP);
        }
        catch (DateTimeException ex) {
            return null;
        }
    }

    private List<Map<String, Object>> timeline(Map<String, Object> r) {
        var items = new ArrayList<Map<String, Object>>();
        String[][] fields = { { "Mở đợt công khai", "", "", "openedAt" },
                { "Nhận hồ sơ", "opensAt", "submissionDeadline", "receivingClosedAt" },
                { "Chốt hồ sơ online", "", "", "intakeSealedAt" },
                { "Bổ sung dự kiến", "supplementStart", "supplementEnd", "" },
                { "Đối chiếu bản cứng", "reviewStart", "reviewDeadline", "reviewClosedAt" },
                { "Họp Hội đồng", "meetingDate", "", "meetingAt" },
                { "Ký bộ văn bản", "signingStart", "signingEnd", "signingCompletedAt" },
                { "Công bố kết quả", "publicationStart", "publicationEnd", "publishedAt" },
                { "Hoàn tất đợt", "", "", "completedAt" } };
        for (var f : fields) {
            var item = new LinkedHashMap<String, Object>();
            item.put("label", f[0]);
            item.put("plannedStart", r.get(f[1]));
            item.put("plannedEnd", r.get(f[2]));
            item.put("actual", r.get(f[3]));
            item.put("actualLabel", f[0].equals("Nhận hồ sơ") ? "Đóng nhận" : "Thời điểm thực tế");
            items.add(item);
        }
        return items;
    }

    public Map<String, Object> detail(ReportSnapshot s, String stage, String outcome, String policy, String q, int page,
            int size, String expected) {
        if (expected != null && !expected.equals(s.hash()))
            throw new ReportsProblem(409, "REPORT_DATA_CHANGED", "expectedDataHash");
        if (stage != null && (!s.filters().view().equals("operations")
                || !stage.equals("pending") && !ReportsMetrics.STAGES.containsKey(stage)))
            throw ReportsProblem.invalid("stage");
        if (outcome != null && !Set.of("granted", "not_granted", "pending", "selected", "published").contains(outcome))
            throw ReportsProblem.invalid("outcome");
        if (!PolicyDisplayCodes.valid(policy))
            throw ReportsProblem.invalid("policyCode");
        var selected = ReportsMetrics.outcomes(s.cases());
        var published = ReportsMetrics.publicationOutcomes(s.cases());
        var outcomes = s.filters().view().equals("operations") ? selected : published;
        String search = q == null ? "" : q.trim().toLowerCase(Locale.ROOT);
        var filtered = s.cases()
            .stream()
            .filter(c -> stage == null
                    || (stage.equals("pending") ? ReportsMetrics.pending(c) : c.stage().equals(stage)))
            .filter(c -> outcome == null || switch (outcome) {
                case "selected", "granted" -> "granted".equals(selected.get(c.studentId()));
                case "published" -> "granted".equals(published.get(c.studentId()));
                default -> outcome.equals(outcomes.get(c.studentId()));
            })
            .filter(c -> policy == null || policy.equals(Objects.requireNonNullElse(c.policyCode(), "UNMAPPED")))
            .filter(c -> search.isEmpty() || String
                .join(" ", Objects.toString(c.studentCode(), ""), Objects.toString(c.fullName(), ""),
                        Objects.toString(c.classCode(), ""), c.applicationCode())
                .toLowerCase(Locale.ROOT)
                .contains(search))
            .toList();
        long offset = (long) page * size;
        var rows = offset >= filtered.size() ? List.of()
                : filtered.subList((int) offset, (int) Math.min(filtered.size(), offset + size)).stream().map(c -> {
                    var row = new LinkedHashMap<String, Object>();
                    row.put("applicationId", c.applicationId());
                    row.put("applicationCode", c.applicationCode());
                    row.put("studentId", c.studentId());
                    row.put("studentCode", c.studentCode());
                    row.put("fullName", c.fullName());
                    row.put("classCode", c.classCode());
                    row.put("roundId", c.roundId());
                    row.put("roundName", c.roundName());
                    row.put("semesterId", c.semesterId());
                    row.put("semesterName", c.semesterName());
                    row.put("academicYear", c.academicYear());
                    row.put("policyCode", c.policyCode());
                    row.put("facultyName", c.facultyName());
                    row.put("stage", c.stage());
                    row.put("stageLabel", ReportsMetrics.STAGES.get(c.stage()));
                    row.put("outcome", outcomes.get(c.studentId()));
                    row.put("outcomeLabel",
                            s.filters().view().equals("operations") ? selectionLabel(outcomes.get(c.studentId()))
                                    : ReportsMetrics.outcomeLabel(outcomes.get(c.studentId())));
                    row.put("publicationLabel",
                            "granted".equals(published.get(c.studentId())) ? "Đã công bố hưởng" : "Chưa công bố hưởng");
                    row.put("applicationUrl", c.applicationUrl());
                    row.put("applicationActionLabel", c.applicationActionLabel());
                    return row;
                }).toList();
        return Map.of("asOf", s.asOf(), "dataHash", s.hash(), "items", rows, "page", page, "size", size,
                "totalElements", filtered.size(), "hasMore", offset + rows.size() < filtered.size());
    }

    public static String selectionLabel(String outcome) {
        return switch (outcome) {
            case "granted" -> "Được Hội đồng chọn";
            case "not_granted" -> "Không được chọn";
            default -> "Chờ kết quả Hội đồng";
        };
    }

}
