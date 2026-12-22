package pbl6.ctsv.drl.controller;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.servlet.http.HttpServletRequest;
import java.text.Normalizer;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import pbl6.ctsv.drl.dto.DrlWire;
import pbl6.ctsv.drl.dto.dossier.DrlDossierCommands.AttendanceChange;
import pbl6.ctsv.drl.dto.dossier.DrlDossierCommands.AttendanceStatus;
import pbl6.ctsv.drl.dto.dossier.DrlDossierCommands.Field;
import pbl6.ctsv.drl.dto.dossier.DrlDossierCommands.MeetingPatch;
import pbl6.ctsv.drl.exception.DrlProblem;

final class DrlDossierPayload {
    private static final Instant MIN_SQL_TIME = Instant.parse("0001-01-01T00:00:00Z");
    private static final Instant MAX_SQL_TIME = Instant.parse("9999-12-31T23:59:59.9999999Z");
    private DrlDossierPayload() {}
    static MeetingPatch meeting(HttpServletRequest request) {
        var root = read(request);
        DrlJsonPayloads.requireAllowedFields(root, "", Set.of("startedAt", "endedAt", "location", "content", "recommendations"), null);
        if (root.isEmpty()) {
            throw DrlProblem.invalidRequest("Cần gửi ít nhất một trường muốn lưu.");
        }
        return new MeetingPatch(time(root, "startedAt"), time(root, "endedAt"), text(root, "location", 512),
                text(root, "content", Integer.MAX_VALUE), text(root, "recommendations", Integer.MAX_VALUE));
    }

    static List<AttendanceChange> attendance(HttpServletRequest request) {
        var root = read(request);
        DrlJsonPayloads.requireAllowedFields(root, "", Set.of("items"), null);
        var items = root.get("items");
        if (items == null || !items.isArray() || items.isEmpty()) {
            throw DrlProblem.invalidField("items", "Cần gửi các phiếu muốn đổi điểm danh.");
        }
        var result = new ArrayList<AttendanceChange>();
        var seen = new HashSet<Long>();
        for (int index = 0; index < items.size(); index++) {
            var item = items.get(index);
            String path = "items[" + index + "]";
            DrlJsonPayloads.requireAllowedFields(item, path, Set.of("ballotId", "attendanceStatus"), null);
            long id = DrlJsonPayloads.id(DrlJsonPayloads.text(item.get("ballotId")), path + ".ballotId");
            if (!seen.add(id)) {
                throw DrlProblem.invalidField(path + ".ballotId", "Một phiếu chỉ được gửi một lần.");
            }
            var value = item.get("attendanceStatus");
            if (value == null) {
                throw DrlProblem.invalidField(path + ".attendanceStatus", "Trạng thái phải hiện diện.");
            }
            result.add(new AttendanceChange(id, value.isNull() ? null : DrlJsonPayloads.enumValue(
                    AttendanceStatus.class, DrlJsonPayloads.text(value), path + ".attendanceStatus")));
        }
        return List.copyOf(result);
    }

    static void generate(HttpServletRequest request) {
        var root = DrlJsonPayloads.readOptionalObject(request, 1024 * 1024,
                () -> DrlProblem.payloadTooLarge("Dữ liệu không được vượt quá 1 MiB."));
        if (root != null) {
            DrlJsonPayloads.requireAllowedFields(root, "", Set.of(), null);
        }
    }

    private static JsonNode read(HttpServletRequest request) {
        return DrlJsonPayloads.readObject(request, 1024 * 1024,
                () -> DrlProblem.payloadTooLarge("Dữ liệu không được vượt quá 1 MiB."));
    }

    private static Field<String> text(JsonNode root, String field, int limit) {
        var node = root.get(field);
        if (node == null) {
            return new Field<>(false, null);
        }
        if (!node.isNull() && !node.isTextual()) {
            throw DrlProblem.invalidField(field, "Cần gửi văn bản hoặc null.");
        }
        String value = node.isNull() ? null : Normalizer.normalize(DrlWire.trimText(
                node.textValue().replace("\r\n", "\n").replace('\r', '\n')), Normalizer.Form.NFC);
        if (value != null && value.length() > limit) {
            throw DrlProblem.invalidField(field, "Văn bản vượt độ dài cho phép.");
        }
        return new Field<>(true, value == null || value.isEmpty() ? null : value);
    }

    private static Field<Instant> time(JsonNode root, String field) {
        var node = root.get(field);
        if (node == null || node.isNull()) {
            return new Field<>(node != null, null);
        }
        String value = DrlJsonPayloads.text(node);
        try {
            if (value == null || !value.endsWith("Z")) {
                throw new DateTimeParseException("Expected UTC", "", 0);
            }
            Instant instant = Instant.parse(value);
            if (instant.isBefore(MIN_SQL_TIME) || instant.isAfter(MAX_SQL_TIME)) {
                throw DrlProblem.invalidField(field, "Thời điểm nằm ngoài miền ngày giờ lưu trữ.");
            }
            return new Field<>(true, instant);
        } catch (DateTimeParseException failure) {
            throw DrlProblem.invalidField(field, "Cần gửi thời điểm ISO-8601 UTC hoặc null.");
        }
    }
}
