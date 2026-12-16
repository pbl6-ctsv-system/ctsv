package pbl6.ctsv.drl.web;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.servlet.http.HttpServletRequest;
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
import pbl6.ctsv.drl.support.DrlProblem;

import static pbl6.ctsv.drl.support.DrlProblem.invalidField;
import static pbl6.ctsv.drl.web.DrlJsonPayloads.absent;
import static pbl6.ctsv.drl.web.DrlJsonPayloads.enumValue;
import static pbl6.ctsv.drl.web.DrlJsonPayloads.id;
import static pbl6.ctsv.drl.web.DrlJsonPayloads.nullableId;
import static pbl6.ctsv.drl.web.DrlJsonPayloads.optionalId;
import static pbl6.ctsv.drl.web.DrlJsonPayloads.readObject;
import static pbl6.ctsv.drl.web.DrlJsonPayloads.requireAllowedFields;
import static pbl6.ctsv.drl.web.DrlJsonPayloads.requireObject;
import static pbl6.ctsv.drl.web.DrlJsonPayloads.text;

final class DrlRosterPayload {
    private static final int MAX_BYTES = 4 * 1024 * 1024;
    private static final int MAX_IDS = 10_000;
    private static final Set<String> FILTER_FIELDS = Set.of(
            "facultyId", "evaluationClassId", "cohortId", "curriculumType");

    private DrlRosterPayload() {}

    static Selection check(HttpServletRequest request) {
        JsonNode input = readObject(request, MAX_BYTES, DrlProblem::rosterPayloadTooLarge);
        requireAllowedFields(input, "", Set.of("selection"), null);
        return selection(input.get("selection"));
    }

    static Command command(HttpServletRequest request) {
        JsonNode input = readObject(request, MAX_BYTES, DrlProblem::rosterPayloadTooLarge);
        requireAllowedFields(input, "", Set.of("selection", "classAssignments", "facultyAssignments"), null);
        return new Command(selection(input.get("selection")), classes(input.get("classAssignments")),
                faculties(input.get("facultyAssignments")));
    }

    static Filter queryFilter(HttpServletRequest request) {
        return new Filter(optionalId(request.getParameter("facultyId"), "facultyId"),
                optionalId(request.getParameter("evaluationClassId"), "evaluationClassId"),
                optionalId(request.getParameter("cohortId"), "cohortId"),
                curriculum(request.getParameter("curriculumType"), "curriculumType"));
    }

    private static Selection selection(JsonNode node) {
        requireObject(node, "selection", null);
        Mode mode = enumValue(Mode.class, text(node.get("mode")), "selection.mode");
        return switch (mode) {
            case ALL_FILTERED -> {
                requireAllowedFields(node, "selection", Set.of("mode", "filter"), null);
                yield new Selection(mode, filter(node.get("filter")), List.of(), List.of());
            }
            case CLASSES_IN_FILTER -> {
                requireAllowedFields(node, "selection", Set.of("mode", "filter", "evaluationClassIds"), null);
                yield new Selection(mode, filter(node.get("filter")),
                        ids(node.get("evaluationClassIds"), "selection.evaluationClassIds"), List.of());
            }
            case STUDENTS -> {
                requireAllowedFields(node, "selection", Set.of("mode", "studentIds"), null);
                yield new Selection(mode, null, List.of(), ids(node.get("studentIds"), "selection.studentIds"));
            }
        };
    }

    private static Filter filter(JsonNode node) {
        String field = "selection.filter";
        requireAllowedFields(node, field, FILTER_FIELDS, null);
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
        requireObject(node, field, null);
        var assignments = new HashMap<Long, ClassAssignment>();
        node.fields().forEachRemaining(entry -> {
            long classId = id(entry.getKey(), field);
            String path = field + "." + classId;
            JsonNode value = entry.getValue();
            if (!absent(value)) {
                requireAllowedFields(value, path, Set.of("leaderStudentId", "advisorStaffId"), null);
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
        requireObject(node, field, null);
        var assignments = new HashMap<Long, FacultyAssignment>();
        node.fields().forEachRemaining(entry -> {
            long facultyId = id(entry.getKey(), field);
            String path = field + "." + facultyId;
            JsonNode value = entry.getValue();
            if (!absent(value)) {
                requireAllowedFields(value, path, Set.of("representativeStaffId"), null);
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

    private static String nullableText(JsonNode node, String field) {
        if (absent(node)) {
            return null;
        }
        if (!node.isTextual()) {
            throw invalidField(field, "Giá trị phải là chuỗi.");
        }
        return node.textValue();
    }
}
