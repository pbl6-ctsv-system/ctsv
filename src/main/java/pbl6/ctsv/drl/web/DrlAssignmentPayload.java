package pbl6.ctsv.drl.web;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.Set;

import static pbl6.ctsv.drl.support.DrlProblem.invalidField;
import static pbl6.ctsv.drl.support.DrlProblem.invalidRequest;
import static pbl6.ctsv.drl.web.DrlJsonPayloads.id;
import static pbl6.ctsv.drl.web.DrlJsonPayloads.requireAllowedFields;
import static pbl6.ctsv.drl.web.DrlRoundPayload.read;

final class DrlAssignmentPayload {
    record Classroom(Long leaderStudentId, Long advisorStaffId, String reason) {}
    record Faculty(Long representativeStaffId, String reason) {}

    private DrlAssignmentPayload() {}

    static Classroom classroom(HttpServletRequest request) {
        JsonNode body = read(request);
        requireAllowedFields(body, "", Set.of("leaderStudentId", "advisorStaffId", "reason"), null);
        return new Classroom(person(body, "leaderStudentId"), person(body, "advisorStaffId"), reason(body));
    }

    static Faculty faculty(HttpServletRequest request) {
        JsonNode body = read(request);
        requireAllowedFields(body, "", Set.of("representativeStaffId", "reason"), null);
        return new Faculty(person(body, "representativeStaffId"), reason(body));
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
