package pbl6.ctsv.drl.web;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.StreamReadConstraints;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectReader;
import com.fasterxml.jackson.databind.json.JsonMapper;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import pbl6.ctsv.drl.roster.DrlRosterModels.ClassAssignment;
import pbl6.ctsv.drl.roster.DrlRosterModels.Command;
import pbl6.ctsv.drl.roster.DrlRosterModels.FacultyAssignment;
import pbl6.ctsv.drl.roster.DrlRosterModels.Filter;
import pbl6.ctsv.drl.roster.DrlRosterModels.Mode;
import pbl6.ctsv.drl.roster.DrlRosterModels.Selection;

import static pbl6.ctsv.drl.web.DrlProblemAdvice.invalidField;
import static pbl6.ctsv.drl.web.DrlProblemAdvice.invalidRequest;
import static pbl6.ctsv.drl.web.DrlRoundPayload.id;

final class DrlRosterPayload {
    private static final int MAX_BYTES = 4 * 1024 * 1024;
    private static final int MAX_IDS = 10_000;
    private static final Set<String> FILTER_FIELDS = Set.of(
            "facultyId", "evaluationClassId", "cohortId", "curriculumType");
    private static final ObjectReader JSON = JsonMapper.builder(JsonFactory.builder()
                    .streamReadConstraints(StreamReadConstraints.builder().maxNestingDepth(8).build()).build())
            .build().reader().with(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
            .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);

    private DrlRosterPayload() {}

    static Selection check(HttpServletRequest request) {
        JsonNode input = read(request);
        fields(input, "", Set.of("selection"));
        return selection(input.get("selection"));
    }

    static Command command(HttpServletRequest request) {
        JsonNode input = read(request);
        fields(input, "", Set.of("selection", "classAssignments", "facultyAssignments"));
        return new Command(selection(input.get("selection")), classes(input.get("classAssignments")),
                faculties(input.get("facultyAssignments")));
    }

    static Filter queryFilter(HttpServletRequest request) {
        return new Filter(optionalId(request.getParameter("facultyId"), "facultyId"),
                optionalId(request.getParameter("evaluationClassId"), "evaluationClassId"),
                optionalId(request.getParameter("cohortId"), "cohortId"),
                curriculum(request.getParameter("curriculumType"), "curriculumType"));
    }

    static <E extends Enum<E>> E enumValue(Class<E> type, String value, String field) {
        if (value != null) {
            try {
                return Enum.valueOf(type, value);
            } catch (IllegalArgumentException ignored) {
                // Report unsupported values without including input in the response.
            }
        }
        throw invalidField(field, "Giá trị lựa chọn không hợp lệ.");
    }

    private static Selection selection(JsonNode node) {
        requireObject(node, "selection");
        Mode mode = enumValue(Mode.class, text(node.get("mode")), "selection.mode");
        return switch (mode) {
            case ALL_FILTERED -> {
                fields(node, "selection", Set.of("mode", "filter"));
                yield new Selection(mode, filter(node.get("filter")), List.of(), List.of());
            }
            case CLASSES_IN_FILTER -> {
                fields(node, "selection", Set.of("mode", "filter", "evaluationClassIds"));
                yield new Selection(mode, filter(node.get("filter")),
                        ids(node.get("evaluationClassIds"), "selection.evaluationClassIds"), List.of());
            }
            case STUDENTS -> {
                fields(node, "selection", Set.of("mode", "studentIds"));
                yield new Selection(mode, null, List.of(), ids(node.get("studentIds"), "selection.studentIds"));
            }
        };
    }

    private static Filter filter(JsonNode node) {
        String field = "selection.filter";
        fields(node, field, FILTER_FIELDS);
        return new Filter(nullableId(node.get("facultyId"), field + ".facultyId"),
                nullableId(node.get("evaluationClassId"), field + ".evaluationClassId"),
                nullableId(node.get("cohortId"), field + ".cohortId"),
                curriculum(nullableText(node.get("curriculumType"), field + ".curriculumType"),
                        field + ".curriculumType"));
    }

    private static List<Long> ids(JsonNode node, String field) {
        if (node == null || !node.isArray() || node.isEmpty() || node.size() > MAX_IDS) {
            throw invalidField(field, "Cần danh sách từ 1 đến 10.000 ID.");
        }
        var result = new ArrayList<Long>(node.size());
        for (int index = 0; index < node.size(); index++) {
            result.add(id(text(node.get(index)), field + "[" + index + "]"));
        }
        return result;
    }

    private static Map<Long, ClassAssignment> classes(JsonNode node) {
        if (absent(node)) {
            return Map.of();
        }
        String field = "classAssignments";
        requireObject(node, field);
        var assignments = new HashMap<Long, ClassAssignment>();
        node.fields().forEachRemaining(entry -> {
            long classId = id(entry.getKey(), field);
            String path = field + "." + classId;
            JsonNode value = entry.getValue();
            if (!absent(value)) {
                fields(value, path, Set.of("leaderStudentId", "advisorStaffId"));
                Long leader = nullableId(value.get("leaderStudentId"), path + ".leaderStudentId");
                Long advisor = nullableId(value.get("advisorStaffId"), path + ".advisorStaffId");
                if (leader != null || advisor != null) {
                    assignments.put(classId, new ClassAssignment(leader, advisor));
                }
            }
        });
        return assignments;
    }

    private static Map<Long, FacultyAssignment> faculties(JsonNode node) {
        if (absent(node)) {
            return Map.of();
        }
        String field = "facultyAssignments";
        requireObject(node, field);
        var assignments = new HashMap<Long, FacultyAssignment>();
        node.fields().forEachRemaining(entry -> {
            long facultyId = id(entry.getKey(), field);
            String path = field + "." + facultyId;
            JsonNode value = entry.getValue();
            if (!absent(value)) {
                fields(value, path, Set.of("representativeStaffId"));
                Long representative = nullableId(value.get("representativeStaffId"), path + ".representativeStaffId");
                if (representative != null) {
                    assignments.put(facultyId, new FacultyAssignment(representative));
                }
            }
        });
        return assignments;
    }

    private static String curriculum(String value, String field) {
        if (value == null || "CN".equals(value) || "KS".equals(value)) {
            return value;
        }
        throw invalidField(field, "Hệ đào tạo phải là CN hoặc KS.");
    }

    private static Long optionalId(String value, String field) {
        return value == null ? null : id(value, field);
    }

    private static Long nullableId(JsonNode node, String field) {
        return absent(node) ? null : id(text(node), field);
    }

    private static String nullableText(JsonNode node, String field) {
        if (absent(node)) {
            return null;
        }
        if (!node.isTextual()) {
            throw invalidField(field, "Giá trị phải là chuỗi.");
        }
        return node.textValue();
    }

    private static String text(JsonNode node) {
        return node != null && node.isTextual() ? node.textValue() : null;
    }

    private static boolean absent(JsonNode node) {
        return node == null || node.isNull();
    }

    private static void requireObject(JsonNode node, String field) {
        if (node == null || !node.isObject()) {
            if (field.isEmpty()) {
                throw invalidRequest("Cần gửi một đối tượng JSON.");
            }
            throw invalidField(field, "Cần gửi một đối tượng JSON.");
        }
    }

    private static void fields(JsonNode node, String path, Set<String> expected) {
        requireObject(node, path);
        node.fieldNames().forEachRemaining(field -> {
            if (!expected.contains(field)) {
                String location = path.isEmpty() ? "request" : path;
                if (field.matches("[A-Za-z][A-Za-z0-9_]{0,63}")) {
                    location = path.isEmpty() ? field : path + "." + field;
                }
                throw invalidField(location, "Trường không được hỗ trợ.");
            }
        });
    }

    private static JsonNode read(HttpServletRequest request) {
        DrlWebRequests.requireJson(request);
        try {
            byte[] bytes = request.getInputStream().readNBytes(MAX_BYTES + 1);
            if (bytes.length > MAX_BYTES) {
                throw DrlProblemAdvice.rosterPayloadTooLarge();
            }
            String json = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
            return JSON.readTree(json);
        } catch (IOException ignored) {
            throw invalidRequest("Dữ liệu yêu cầu phải là JSON UTF-8 hợp lệ và không có trường trùng.");
        }
    }
}
