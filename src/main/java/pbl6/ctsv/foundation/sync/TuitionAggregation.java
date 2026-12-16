package pbl6.ctsv.foundation.sync;

import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Pure full-snapshot reduction. Never adds a new export to previously stored totals. */
final class TuitionAggregation {
    static final String MAPPING_VERSION = "tuition-full-sum-21-to-20-1";
    record Row(String studentSourceId, String studentRecordCode, String semesterCode,
               BigDecimal paid, BigDecimal due, long paidLines, long dueLines) {}
    private record Key(String student, String semester) {}
    private final Map<Key, Row> rows = new LinkedHashMap<>();
    private final Map<String, String> studentCodes = new LinkedHashMap<>();
    private final Map<String, String> planCodes = new LinkedHashMap<>();

    static String canonicalSemester(String raw) {
        if (raw == null || !raw.matches("[0-9]{2}(10|20|21)"))
            throw new IllegalArgumentException("Invalid tuition semester code");
        return raw.endsWith("21") ? raw.substring(0, 2) + "20" : raw;
    }

    static BigDecimal money(String value) {
        if (value == null || !value.matches("-?(0|[1-9][0-9]{0,17})(\\.[0-9]{1,10})?"))
            throw new IllegalArgumentException("Invalid tuition decimal(28,10)");
        return checked(new BigDecimal(value));
    }

    private static BigDecimal checked(BigDecimal value) {
        if (value.scale() > 10 || value.precision() - value.scale() > 18)
            throw new IllegalArgumentException("Tuition total outside decimal(28,10)");
        return value;
    }

    void add(JsonNode data, boolean paid) {
        long student = CtSchema.number(data.path("student_source_id"));
        if (student < 1 || CtSchema.number(data.path("plan_source_id")) < 1)
            throw new IllegalArgumentException("Positive source reference required");
        String code = data.path("student_record_code").textValue();
        if (code == null || code.isBlank() || code.length() > 128)
            throw new IllegalArgumentException("Exact student record code required");
        String sourceId = Long.toString(student);
        String previousCode = studentCodes.putIfAbsent(sourceId, code);
        if (previousCode != null && !previousCode.equals(code))
            throw new IllegalArgumentException("Student record identity changed inside export pair");
        String rawSemester = data.path("semester_code").textValue();
        String semester = canonicalSemester(rawSemester);
        String previousPlan = planCodes.putIfAbsent(data.path("plan_source_id").textValue(), rawSemester);
        if (previousPlan != null && !previousPlan.equals(rawSemester))
            throw new IllegalArgumentException("Plan identity changed inside export pair");
        var amountNode = data.path(paid ? "paid_amount" : "due_amount");
        BigDecimal amount = amountNode.isNull() ? BigDecimal.ZERO : money(amountNode.textValue());
        var key = new Key(sourceId, semester);
        Row old = rows.getOrDefault(key, new Row(sourceId, code, semester, null, null, 0, 0));
        BigDecimal newPaid = paid ? (old.paid() == null ? BigDecimal.ZERO : old.paid()).add(amount) : old.paid();
        BigDecimal newDue = paid ? old.due() : (old.due() == null ? BigDecimal.ZERO : old.due()).add(amount);
        rows.put(key, new Row(sourceId, code, semester, newPaid, newDue,
                old.paidLines() + (paid ? 1 : 0), old.dueLines() + (paid ? 0 : 1)));
    }

    List<Row> rows() {
        for(var row:rows.values()) {
            if(row.paid()!=null) checked(row.paid());
            if(row.due()!=null) checked(row.due());
        }
        return List.copyOf(new ArrayList<>(rows.values()));
    }
    Map<String, String> planCodes() { return Map.copyOf(planCodes); }
    List<Row> acceptedRows() {
        return rows().stream().map(r->new Row(r.studentSourceId(),r.studentRecordCode(),r.semesterCode(),
                        r.paid()==null?BigDecimal.ZERO:r.paid(),r.due()==null?BigDecimal.ZERO:r.due(),r.paidLines(),r.dueLines()))
                .toList();
    }
}
