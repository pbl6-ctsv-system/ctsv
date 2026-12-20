package pbl6.ctsv.drl.controller;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.servlet.http.HttpServletRequest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import pbl6.ctsv.drl.dto.DrlWire;
import pbl6.ctsv.drl.dto.roster.DrlRosterFilter.AdvisorScope;
import pbl6.ctsv.drl.dto.roster.DrlRosterFilter.ClassType;
import pbl6.ctsv.drl.dto.roster.DrlRosterFilter.Filter;
import pbl6.ctsv.drl.dto.roster.DrlRosterFilter.Role;
import pbl6.ctsv.drl.dto.roster.DrlRosterRequest.ClassAssignment;
import pbl6.ctsv.drl.dto.roster.DrlRosterRequest.Command;
import pbl6.ctsv.drl.dto.roster.DrlRosterRequest.Edit;
import pbl6.ctsv.drl.dto.roster.DrlRosterRequest.FacultyAssignment;
import pbl6.ctsv.drl.dto.roster.DrlRosterRequest.Mode;
import pbl6.ctsv.drl.dto.roster.DrlRosterRequest.Selection;
import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.foundation.api.StudentReferenceSource;

import static pbl6.ctsv.drl.controller.DrlJsonPayloads.absent;
import static pbl6.ctsv.drl.controller.DrlJsonPayloads.enumValue;
import static pbl6.ctsv.drl.controller.DrlJsonPayloads.id;
import static pbl6.ctsv.drl.controller.DrlJsonPayloads.nullableId;
import static pbl6.ctsv.drl.controller.DrlJsonPayloads.optionalId;
import static pbl6.ctsv.drl.controller.DrlJsonPayloads.readObject;
import static pbl6.ctsv.drl.controller.DrlJsonPayloads.requireAllowedFields;
import static pbl6.ctsv.drl.controller.DrlJsonPayloads.requireObject;
import static pbl6.ctsv.drl.controller.DrlJsonPayloads.text;
import static pbl6.ctsv.drl.exception.DrlProblem.invalidField;

final class DrlRosterPayload {
    private static final int MAX_BYTES = 4 * 1024 * 1024;
    private static final int MAX_CLASS_IDS = 10_000;
    private static final int MAX_STUDENT_IDS = 20_000;
    private static final Set<String> FILTER_FIELDS = Set.of(
            "facultyId", "evaluationClassId", "cohortId", "curriculumType", "classType");

    private DrlRosterPayload() {}

    static JsonNode read(HttpServletRequest request) {
        return readObject(request, MAX_BYTES, DrlRosterPayload::tooLarge);
    }

    static Selection check(JsonNode input) {
        requireAllowedFields(input, "", Set.of("selection"), null);
        return selection(input.get("selection"));
    }

    static String changeToken(JsonNode input) {
        var token = input.path("changeToken");
        if (!token.isTextual() || !token.textValue().matches("[0-9a-f]{64}")) {
            throw invalidField("changeToken", "Cần mã xác nhận hợp lệ từ bước kiểm tra danh sách.");
        }
        return token.textValue();
    }

    static Edit edit(JsonNode input, boolean commit) {
        requireAllowedFields(input, "", commit ? Set.of("addStudentIds", "removeBallotIds", "reason", "changeToken")
                : Set.of("addStudentIds", "removeBallotIds", "reason"), null);
        List<Long> added = editIds(input, "addStudentIds");
        List<Long> removed = editIds(input, "removeBallotIds");
        if (added.isEmpty() && removed.isEmpty()) {
            throw DrlProblem.noChange();
        }
        String reason = nullableText(input.get("reason"), "reason");
        if (reason != null) {
            reason = DrlWire.trimText(reason);
            if (reason.length() < 5 || reason.length() > 500) {
                throw invalidField("reason", "Nhập lý do từ 5 đến 500 ký tự.");
            }
        }
        return new Edit(added, removed, reason);
    }

    private static List<Long> editIds(JsonNode input, String field) {
        JsonNode node = input.get(field);
        return node != null && node.isArray() && node.isEmpty()
                ? List.of() : ids(node, field, MAX_STUDENT_IDS);
    }

    static Command command(HttpServletRequest request) {
        JsonNode input = read(request);
        requireAllowedFields(input, "", Set.of("selection", "classAssignments", "facultyAssignments"), null);
        return new Command(selection(input.get("selection")), classes(input.get("classAssignments")),
                faculties(input.get("facultyAssignments")));
    }

    private static DrlProblem tooLarge() {
        return DrlProblem.payloadTooLarge("Yêu cầu danh sách xét không được vượt quá 4 MiB.");
    }

    static Filter queryFilter(HttpServletRequest request) {
        String classType = request.getParameter("classType");
        return new Filter(optionalId(request.getParameter("facultyId"), "facultyId"),
                optionalId(request.getParameter("evaluationClassId"), "evaluationClassId"),
                optionalId(request.getParameter("cohortId"), "cohortId"),
                curriculum(request.getParameter("curriculumType"), "curriculumType"),
                classType == null ? null : enumValue(ClassType.class, classType, "classType"));
    }

    static AdvisorScope advisorScope(HttpServletRequest request, Role role) {
        String value = request.getParameter("advisorScope");
        if (value == null) {
            return AdvisorScope.MANAGING_FACULTY;
        }
        if (role != Role.ADVISOR) {
            throw invalidField("advisorScope", "Chỉ chọn phạm vi tìm kiếm khi phân công giáo viên chủ nhiệm.");
        }
        return enumValue(AdvisorScope.class, value, "advisorScope");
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
                        ids(node.get("evaluationClassIds"), "selection.evaluationClassIds", MAX_CLASS_IDS), List.of());
            }
            case STUDENTS -> {
                requireAllowedFields(node, "selection", Set.of("mode", "studentIds"), null);
                yield new Selection(mode, null, List.of(),
                        ids(node.get("studentIds"), "selection.studentIds", MAX_STUDENT_IDS));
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
                        field + ".curriculumType"),
                absent(node.get("classType")) ? null
                        : enumValue(ClassType.class, text(node.get("classType")), field + ".classType"));
    }

    private static List<Long> ids(JsonNode node, String field, int limit) {
        if (node == null || !node.isArray() || node.isEmpty() || node.size() > limit) {
            throw invalidField(field, "Cần danh sách từ 1 đến " + limit + " ID.");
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
        for (var entry : node.properties()) {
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
        }
        return assignments;
    }

    private static Map<Long, FacultyAssignment> faculties(JsonNode node) {
        if (absent(node)) {
            return Map.of();
        }
        String field = "facultyAssignments";
        requireObject(node, field, null);
        var assignments = new HashMap<Long, FacultyAssignment>();
        for (var entry : node.properties()) {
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
        }
        return assignments;
    }

    private static String curriculum(String value, String field) {
        if (value == null || "CN".equals(value) || "KS".equals(value)
                || StudentReferenceSource.CURRICULUM_UNSPECIFIED.equals(value)) {
            return value;
        }
        throw invalidField(field, "Hệ đào tạo phải là CN, KS hoặc UNSPECIFIED.");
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
