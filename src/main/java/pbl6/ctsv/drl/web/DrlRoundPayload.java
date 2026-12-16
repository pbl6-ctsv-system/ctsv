package pbl6.ctsv.drl.web;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectReader;
import com.fasterxml.jackson.databind.json.JsonMapper;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.DateTimeException;
import java.time.Instant;
import java.util.Set;
import java.util.regex.Pattern;
import pbl6.ctsv.drl.round.DrlRoundModels.CreateInput;
import pbl6.ctsv.drl.round.DrlRoundModels.DeadlineInput;
import pbl6.ctsv.drl.round.DrlRoundModels.Schedule;
import pbl6.ctsv.drl.round.DrlRoundModels.ScheduleInput;

import static pbl6.ctsv.drl.web.DrlProblemAdvice.invalidField;
import static pbl6.ctsv.drl.web.DrlProblemAdvice.invalidRequest;

final class DrlRoundPayload {
    private static final int MAX_BYTES = 16_384;
    private static final Set<String> SCHEDULE_FIELDS = Set.of(
            "selfStartAt", "commonSelfDeadline", "classStartAt", "classDeadline");
    private static final Pattern UTC_TIME = Pattern.compile(
            "[0-9]{4}-[0-9]{2}-[0-9]{2}T(?:[01][0-9]|2[0-3]):[0-5][0-9]:[0-5][0-9](?:\\.[0-9]{1,7})?Z");
    private static final Instant FIRST_SQL_TIME = Instant.parse("0001-01-01T00:00:00Z");
    private static final ObjectReader JSON = JsonMapper.builder().build().reader()
            .with(JsonParser.Feature.STRICT_DUPLICATE_DETECTION).with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);

    private DrlRoundPayload() {}

    static CreateInput create(HttpServletRequest request) {
        JsonNode body = read(request);
        fields(body, "", Set.of("roundCode", "title", "semesterId", "formVersionId", "schedule"));
        return new CreateInput(text(body, "roundCode", 1, 64), text(body, "title", 1, 512),
                id(value(body, "semesterId"), "semesterId"), id(value(body, "formVersionId"), "formVersionId"),
                schedule(body.get("schedule")));
    }

    static ScheduleInput editSchedule(HttpServletRequest request) {
        JsonNode body = read(request);
        fields(body, "", Set.of("schedule", "reason"));
        return new ScheduleInput(schedule(body.get("schedule")), text(body, "reason", 5, 500));
    }

    static DeadlineInput editDeadline(HttpServletRequest request) {
        JsonNode body = read(request);
        fields(body, "", Set.of("extendedSelfDeadline", "reason"));
        JsonNode deadline = body.get("extendedSelfDeadline");
        if (deadline == null) {
            throw invalidField("extendedSelfDeadline", "Cần gửi thời hạn riêng hoặc null để hủy.");
        }
        Instant value = deadline.isNull() ? null : date(body, "", "extendedSelfDeadline");
        return new DeadlineInput(value, text(body, "reason", 5, 500));
    }

    static long id(String value, String field) {
        if (value != null && value.matches("[1-9][0-9]{0,18}")) {
            try {
                return Long.parseLong(value);
            } catch (NumberFormatException ignored) {
                throw invalidField(field, "ID vượt miền cho phép.");
            }
        }
        throw invalidField(field, "ID phải là chuỗi số nguyên dương.");
    }

    private static Schedule schedule(JsonNode node) {
        fields(node, "schedule.", SCHEDULE_FIELDS);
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
        String value = value(object, field);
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

    private static String text(JsonNode object, String field, int min, int max) {
        String value = value(object, field);
        if (value != null) {
            value = value.strip();
            if (value.length() >= min && value.length() <= max) {
                return value;
            }
        }
        throw invalidField(field, "Cần từ " + min + " đến " + max + " đơn vị UTF-16.");
    }

    private static String value(JsonNode object, String field) {
        JsonNode node = object.get(field);
        if (node != null && node.isTextual()) {
            return node.textValue();
        }
        return null;
    }

    private static void fields(JsonNode object, String prefix, Set<String> expected) {
        if (object == null || !object.isObject()) {
            if (!prefix.isEmpty()) {
                throw invalidField("schedule", "Cần gửi đầy đủ lịch đợt.");
            }
            throw invalidRequest("Cần gửi một đối tượng JSON.");
        }
        var names = object.fieldNames();
        while (names.hasNext()) {
            String name = names.next();
            if (!expected.contains(name)) {
                String field = prefix.isEmpty() ? "request" : "schedule";
                if (name.matches("[A-Za-z][A-Za-z0-9_]{0,63}")) {
                    field = prefix + name;
                }
                throw invalidField(field, "Trường không được hỗ trợ.");
            }
        }
    }

    private static JsonNode read(HttpServletRequest request) {
        DrlWebRequests.requireJson(request);
        try {
            byte[] bytes = request.getInputStream().readNBytes(MAX_BYTES + 1);
            if (bytes.length > MAX_BYTES) {
                throw DrlProblemAdvice.roundPayloadTooLarge();
            }
            String json = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
            return JSON.readTree(json);
        } catch (IOException ignored) {
            throw invalidRequest("Dữ liệu yêu cầu phải là JSON UTF-8 hợp lệ và không có trường trùng.");
        }
    }
}
