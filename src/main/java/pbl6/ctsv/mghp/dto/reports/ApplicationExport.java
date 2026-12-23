package pbl6.ctsv.mghp.dto.reports;

import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import pbl6.ctsv.mghp.HandlerException.ReportsProblem;
import pbl6.ctsv.mghp.validator.policy.PolicyDisplayCodes;
import pbl6.ctsv.mghp.validator.reports.ReportsParameters;

public final class ApplicationExport {

    private ApplicationExport() {
    }

    public static final Map<String, String> STATES;
    static {
        var labels = new LinkedHashMap<String, String>();
        String[][] values = { { "submitted", "Đã nộp" }, { "processing", "Đang xử lý online" },
                { "supplementing", "Cần bổ sung" }, { "supplement_responded", "Sinh viên đã bổ sung" },
                { "approved_v1", "Đã duyệt V1" }, { "in_progress_v2", "Đang đối chiếu bản cứng" },
                { "approved_v2", "Đã duyệt V2" }, { "awaiting_council", "Chờ Hội đồng" }, { "selected", "Được chọn" },
                { "not_selected", "Không được chọn" }, { "deferred", "Chờ xét đợt sau" }, { "rejected", "Từ chối" },
                { "withdrawn", "Đã rút" }, { "unspecified", "Chưa đủ dữ liệu trạng thái" } };
        for (var v : values)
            labels.put(v[0], v[1]);
        STATES = Collections.unmodifiableMap(labels);
    }

    public record Filter(List<Long> semesterIds, List<String> policyCodes, List<String> states, List<Long> roundIds) {
        public static Filter parse(String semesters, String policies, String states) {
            return parse(semesters, policies, states, null);
        }

        public static Filter parse(String semesters, String policies, String states, String rounds) {
            var ids = csv(semesters, "semesterIds").stream()
                .map(v -> ReportsParameters.id(v, "semesterIds"))
                .sorted()
                .toList();
            var codes = csv(policies, "policyCodes");
            if (codes.stream().anyMatch(v -> !PolicyDisplayCodes.valid(v)))
                throw ReportsProblem.invalid("policyCodes");
            var stages = csv(states, "states");
            if (!STATES.keySet().containsAll(stages))
                throw ReportsProblem.invalid("states");
            var roundIds = csv(rounds, "roundIds").stream()
                .map(v -> ReportsParameters.id(v, "roundIds"))
                .sorted()
                .toList();
            return new Filter(ids, codes.stream().sorted().toList(), stages.stream().sorted().toList(), roundIds);
        }

        private static List<String> csv(String value, String field) {
            if (value == null)
                return List.of();
            if (value.length() > 8000)
                throw ReportsProblem.invalid(field);
            var list = List.of(value.split(",", -1));
            if (list.size() > 200 || list.stream().anyMatch(String::isBlank)
                    || new HashSet<>(list).size() != list.size())
                throw ReportsProblem.invalid(field);
            return list;
        }
    }

    public record Row(String applicationId, String applicationCode, String studentId, String studentCode,
            String fullName, String classCode, String semesterId, String semesterName, String academicYear,
            String roundId, String roundName, String policyCode, String rate, String state, String stateLabel,
            boolean published) {
    }

    public record Data(String asOf, String dataHash, Filter filters, List<Row> rows) {
        public void requireHash(String expected) {
            if (expected == null || !expected.matches("[0-9a-f]{64}"))
                throw ReportsProblem.invalid("expectedDataHash");
            if (!dataHash.equals(expected))
                throw new ReportsProblem(409, "REPORT_DATA_CHANGED", "expectedDataHash");
        }

        public Map<String, Object> json(int page, int size) {
            long start = (long) page * size;
            var items = start >= rows.size() ? List.of()
                    : rows.subList((int) start, (int) Math.min(rows.size(), start + size));
            var out = new LinkedHashMap<String, Object>();
            out.put("asOf", asOf);
            out.put("dataHash", dataHash);
            out.put("filters", filters);
            out.put("totalElements", rows.size());
            out.put("studentCount", rows.stream().map(Row::studentId).distinct().count());
            out.put("roundCount", rows.stream().map(Row::roundId).distinct().count());
            out.put("page", page);
            out.put("size", size);
            out.put("hasMore", start + items.size() < rows.size());
            out.put("items", items);
            out.put("previewItems", rows.subList(0, Math.min(4, rows.size())));
            return out;
        }
    }

}
