package pbl6.ctsv.mghp.mapper.reports;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;

public final class ReportsMetrics {

    public record Case(String applicationId, String applicationCode, String studentId, String studentCode,
            String fullName, String classCode, String roundId, String roundName, String semesterId, String semesterName,
            String academicYear, String policyCode, String facultyId, String facultyName, String stage,
            String paperResult, boolean hadSupplement, boolean published, String applicationUrl,
            String applicationActionLabel, String exportState, BigDecimal policyRate) {
        public Case(String applicationId, String applicationCode, String studentId, String studentCode, String fullName,
                String classCode, String roundId, String roundName, String semesterId, String semesterName,
                String academicYear, String policyCode, String facultyId, String facultyName, String stage,
                String paperResult, boolean hadSupplement, boolean published, String applicationUrl,
                String applicationActionLabel) {
            this(applicationId, applicationCode, studentId, studentCode, fullName, classCode, roundId, roundName,
                    semesterId, semesterName, academicYear, policyCode, facultyId, facultyName, stage, paperResult,
                    hadSupplement, published, applicationUrl, applicationActionLabel, stage, null);
        }

        public Case(String applicationId, String applicationCode, String studentId, String studentCode, String fullName,
                String classCode, String roundId, String roundName, String semesterId, String semesterName,
                String academicYear, String policyCode, String facultyId, String facultyName, String stage,
                String paperResult, boolean hadSupplement) {
            this(applicationId, applicationCode, studentId, studentCode, fullName, classCode, roundId, roundName,
                    semesterId, semesterName, academicYear, policyCode, facultyId, facultyName, stage, paperResult,
                    hadSupplement, false, null, null);
        }

        public Case(String applicationId, String applicationCode, String studentId, String studentCode, String fullName,
                String classCode, String roundId, String roundName, String semesterId, String semesterName,
                String academicYear, String policyCode, String facultyId, String facultyName, String stage) {
            this(applicationId, applicationCode, studentId, studentCode, fullName, classCode, roundId, roundName,
                    semesterId, semesterName, academicYear, policyCode, facultyId, facultyName, stage, null, false);
        }
    }

    public record Totals(long applicationCount, long studentCount, long pendingApplicationCount,
            long grantedStudentCount, long notGrantedStudentCount, long pendingStudentCount, BigDecimal grantRate,
            long completedRoundCount, long selectedStudentCount, long publishedStudentCount, BigDecimal selectedRate,
            BigDecimal publishedRate) {
    }

    public record Group(String key, String label, long applicationCount, long studentCount, long grantedStudentCount,
            long selectedStudentCount, long publishedStudentCount) {
    }

    public record Operations(long supplementedApplicationCount, BigDecimal supplementRate,
            long paperEvaluatedApplicationCount, long paperRejectedApplicationCount, BigDecimal paperRejectionRate) {
    }

    public static BigDecimal ratio(long numerator, long denominator) {
        return denominator == 0 ? null
                : BigDecimal.valueOf(numerator * 100).divide(BigDecimal.valueOf(denominator), 1, RoundingMode.HALF_UP);
    }

    public static Operations operations(List<Case> data) {
        long total = data.stream().map(Case::applicationId).distinct().count(),
                supplemented = data.stream().filter(Case::hadSupplement).map(Case::applicationId).distinct().count(),
                paper = data.stream()
                    .filter(c -> "approved".equals(c.paperResult()) || "rejected".equals(c.paperResult()))
                    .map(Case::applicationId)
                    .distinct()
                    .count(),
                rejected = data.stream()
                    .filter(c -> "rejected".equals(c.paperResult()))
                    .map(Case::applicationId)
                    .distinct()
                    .count();
        return new Operations(supplemented, ratio(supplemented, total), paper, rejected, ratio(rejected, paper));
    }

    public static final Map<String, String> STAGES;
    static {
        var labels = new LinkedHashMap<String, String>();
        labels.put("online_pending", "Chờ xử lý hồ sơ online");
        labels.put("supplementing", "Chờ sinh viên bổ sung");
        labels.put("supplement_responded", "Sinh viên đã bổ sung");
        labels.put("hard_copy_pending", "Chờ đối chiếu bản cứng");
        labels.put("council_pending", "Chờ Hội đồng / công bố");
        labels.put("selected", "Được chọn");
        labels.put("not_selected", "Không được chọn");
        labels.put("rejected", "Từ chối");
        labels.put("withdrawn", "Đã rút");
        labels.put("unspecified", "Chưa đủ dữ liệu trạng thái");
        STAGES = Collections.unmodifiableMap(labels);
    }

    public static boolean pending(Case c) {
        return !Set.of("selected", "not_selected", "rejected", "withdrawn").contains(c.stage());
    }

    public static Map<String, String> outcomes(List<Case> data) {
        var scores = new HashMap<String, Integer>();
        for (var c : data)
            scores.merge(c.studentId(), "selected".equals(c.stage()) ? 3 : pending(c) ? 2 : 1, Math::max);
        var out = new HashMap<String, String>();
        scores.forEach((k, v) -> out.put(k, v == 3 ? "granted" : v == 2 ? "pending" : "not_granted"));
        return out;
    }

    public static String outcome(Case c, List<Case> data) {
        return outcomes(data).get(c.studentId());
    }

    public static Map<String, String> publicationOutcomes(List<Case> data) {
        var out = new HashMap<String, String>();
        var published = new HashSet<String>();
        for (var c : data)
            if (c.published())
                published.add(c.studentId());
        outcomes(data).forEach((student, value) -> out.put(student,
                published.contains(student) ? "granted" : value.equals("granted") ? "pending" : value));
        return out;
    }

    public static Totals totals(List<Case> data, long rounds) {
        var outcomes = outcomes(data);
        long students = outcomes.size(), granted = outcomes.values().stream().filter("granted"::equals).count(),
                pending = outcomes.values().stream().filter("pending"::equals).count();
        return new Totals(data.stream().map(Case::applicationId).distinct().count(), students,
                data.stream().filter(ReportsMetrics::pending).map(Case::applicationId).distinct().count(), granted,
                students - granted - pending, pending, ratio(granted, students), rounds, granted,
                data.stream().filter(Case::published).map(Case::studentId).distinct().count(), ratio(granted, students),
                ratio(data.stream().filter(Case::published).map(Case::studentId).distinct().count(), students));
    }

    public static List<Group> breakdown(List<Case> data, Function<Case, String> key, Function<Case, String> label) {
        var groups = data.stream()
            .collect(Collectors.groupingBy(c -> Objects.requireNonNullElse(key.apply(c), "UNMAPPED"), TreeMap::new,
                    Collectors.toList()));
        return groups.entrySet().stream().map(e -> {
            var t = totals(e.getValue(), 0);
            return new Group(e.getKey(),
                    Objects.requireNonNullElse(label.apply(e.getValue().getFirst()), "Chưa xác định"),
                    t.applicationCount(), t.studentCount(), t.grantedStudentCount(), t.selectedStudentCount(),
                    t.publishedStudentCount());
        }).toList();
    }

    public static String outcomeLabel(String value) {
        return switch (value) {
            case "granted" -> "Được hưởng";
            case "not_granted" -> "Không được hưởng";
            default -> "Chưa có kết quả cuối";
        };
    }

}
