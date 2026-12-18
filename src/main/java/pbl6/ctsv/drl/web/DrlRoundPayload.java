package pbl6.ctsv.drl.web;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.servlet.http.HttpServletRequest;
import java.time.DateTimeException;
import java.time.Instant;
import java.util.Set;
import java.util.regex.Pattern;
import pbl6.ctsv.drl.round.DrlRoundModels.CreateInput;
import pbl6.ctsv.drl.round.DrlRoundModels.DeadlineInput;
import pbl6.ctsv.drl.round.DrlRoundModels.Schedule;
import pbl6.ctsv.drl.round.DrlRoundModels.ScheduleInput;
import pbl6.ctsv.drl.support.DrlProblem;
import pbl6.ctsv.drl.support.DrlWire;

import static pbl6.ctsv.drl.support.DrlProblem.invalidField;
import static pbl6.ctsv.drl.web.DrlJsonPayloads.id;
import static pbl6.ctsv.drl.web.DrlJsonPayloads.readObject;
import static pbl6.ctsv.drl.web.DrlJsonPayloads.requireAllowedFields;
import static pbl6.ctsv.drl.web.DrlJsonPayloads.text;

final class DrlRoundPayload {
    static final int MAX_BYTES = 16_384;
    private static final Set<String> SCHEDULE_FIELDS = Set.of(
            "selfStartAt", "commonSelfDeadline", "classStartAt", "classDeadline");
    private static final Pattern UTC_TIME = Pattern.compile(
            "[0-9]{4}-[0-9]{2}-[0-9]{2}T(?:[01][0-9]|2[0-3]):[0-5][0-9]:[0-5][0-9](?:\\.[0-9]{1,7})?Z");
    private static final Instant FIRST_SQL_TIME = Instant.parse("0001-01-01T00:00:00Z");

    private DrlRoundPayload() {}

    static CreateInput create(HttpServletRequest request) {
        JsonNode body = read(request);
        requireAllowedFields(body, "", Set.of("roundCode", "title", "semesterId", "formVersionId", "schedule"), null);
        return new CreateInput(string(body, "roundCode", 1, 64), string(body, "title", 1, 512),
                id(text(body.get("semesterId")), "semesterId"),
                id(text(body.get("formVersionId")), "formVersionId"),
                schedule(body.get("schedule")));
    }

    static ScheduleInput editSchedule(HttpServletRequest request) {
        JsonNode body = read(request);
        requireAllowedFields(body, "", Set.of("schedule", "reason"), null);
        return new ScheduleInput(schedule(body.get("schedule")), string(body, "reason", 5, 500));
    }

    static DeadlineInput editDeadline(HttpServletRequest request) {
        JsonNode body = read(request);
        requireAllowedFields(body, "", Set.of("extendedSelfDeadline", "reason"), null);
        JsonNode deadline = body.get("extendedSelfDeadline");
        if (deadline == null) {
            throw invalidField("extendedSelfDeadline", "Cần gửi thời hạn riêng hoặc null để hủy.");
        }
        Instant value = deadline.isNull() ? null : date(body, "", "extendedSelfDeadline");
        return new DeadlineInput(value, string(body, "reason", 5, 500));
    }

    static JsonNode read(HttpServletRequest request) {
        return readObject(request, MAX_BYTES, DrlProblem::roundPayloadTooLarge);
    }

    private static Schedule schedule(JsonNode node) {
        requireAllowedFields(node, "schedule", SCHEDULE_FIELDS, "Cần gửi đầy đủ lịch đợt.");
        Instant start = date(node, "schedule.", "selfStartAt");
        Instant deadline = date(node, "schedule.", "commonSelfDeadline");
        Instant classStart = date(node, "schedule.", "classStartAt");
        Instant classEnd = date(node, "schedule.", "classDeadline");
        if (!start.isBefore(deadline)) {
            throw invalidField("schedule.commonSelfDeadline", "Hạn tự đánh giá phải sau giờ bắt đầu.");
        }
        if (deadline.isAfter(classStart)) {
            throw invalidField("schedule.classStartAt", "Giờ bắt đầu chấm lớp phải từ hạn tự đánh giá trở đi.");
        }
        if (!classStart.isBefore(classEnd)) {
            throw invalidField("schedule.classDeadline", "Hạn chấm lớp phải sau giờ bắt đầu.");
        }
        return new Schedule(start, deadline, classStart, classEnd);
    }

    private static Instant date(JsonNode object, String prefix, String field) {
        String value = text(object.get(field));
        if (value != null && UTC_TIME.matcher(value).matches()) {
            try {
                Instant instant = Instant.parse(value);
                if (!instant.isBefore(FIRST_SQL_TIME)) {
                    return instant;
                }
            } catch (DateTimeException ignored) {
                // Report the field uniformly for lexical and calendar errors.
            }
        }
        throw invalidField(prefix + field, "Thời điểm phải dùng UTC với Z và tối đa 7 chữ số phần giây.");
    }

    private static String string(JsonNode object, String field, int min, int max) {
        String value = text(object.get(field));
        if (value != null) {
            value = DrlWire.trimText(value);
            if (value.length() >= min && value.length() <= max) {
                return value;
            }
        }
        throw invalidField(field, "Cần từ " + min + " đến " + max + " ký tự.");
    }
}
