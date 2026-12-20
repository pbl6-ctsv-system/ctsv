package pbl6.ctsv.drl.controller;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.Set;
import pbl6.ctsv.drl.dto.assignment.DrlAssignmentRequest.ClassroomInput;
import pbl6.ctsv.drl.dto.assignment.DrlAssignmentRequest.FacultyInput;

import static pbl6.ctsv.drl.controller.DrlJsonPayloads.id;
import static pbl6.ctsv.drl.controller.DrlJsonPayloads.requireAllowedFields;
import static pbl6.ctsv.drl.controller.DrlRoundPayload.read;
import static pbl6.ctsv.drl.exception.DrlProblem.invalidField;
import static pbl6.ctsv.drl.exception.DrlProblem.invalidRequest;

final class DrlAssignmentPayload {
    private DrlAssignmentPayload() {}

    static ClassroomInput classroom(HttpServletRequest request) {
        JsonNode body = read(request);
        requireAllowedFields(body, "", Set.of("leaderStudentId", "advisorStaffId", "reason"), null);
        return new ClassroomInput(person(body, "leaderStudentId"), person(body, "advisorStaffId"), reason(body));
    }

    static FacultyInput faculty(HttpServletRequest request) {
        JsonNode body = read(request);
        requireAllowedFields(body, "", Set.of("representativeStaffId", "reason"), null);
        return new FacultyInput(person(body, "representativeStaffId"), reason(body));
    }

    static void requireNoBody(HttpServletRequest request) {
        try {
            if (request.getContentLengthLong() > 0 || request.getInputStream().read() != -1) {
                throw invalidRequest("Không gửi nội dung khi mở đợt.");
            }
        } catch (IOException unreadable) {
            throw invalidRequest("Không thể đọc nội dung yêu cầu.");
        }
    }

    private static Long person(JsonNode body, String field) {
        JsonNode value = body.get(field);
        if (value == null) {
            throw invalidField(field, "Cần gửi ID người phụ trách hoặc null.");
        }
        return value.isNull() ? null : id(value.textValue(), field);
    }

    private static String reason(JsonNode body) {
        JsonNode value = body.get("reason");
        if (value == null || value.isNull()) {
            return null;
        }
        if (!value.isTextual()) {
            throw invalidField("reason", "Lý do phải là chuỗi.");
        }
        return value.textValue();
    }
}
