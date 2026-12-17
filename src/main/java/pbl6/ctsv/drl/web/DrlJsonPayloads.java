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
import java.util.Set;
import java.util.function.Supplier;
import pbl6.ctsv.drl.support.DrlProblem;

import static pbl6.ctsv.drl.support.DrlProblem.invalidField;
import static pbl6.ctsv.drl.support.DrlProblem.invalidRequest;

/** Shared strict UTF-8 JSON body reading and field/ID validation for DRL web payloads. */
final class DrlJsonPayloads {
    private static final ObjectReader JSON = JsonMapper.builder(JsonFactory.builder()
                    .streamReadConstraints(StreamReadConstraints.builder().maxNestingDepth(8).build()).build())
            .build().reader()
            .with(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
            .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);

    private DrlJsonPayloads() {}

    static JsonNode readObject(HttpServletRequest request, int maxBytes, Supplier<DrlProblem> tooLarge) {
        DrlWebRequests.requireJson(request);
        if (request.getContentLengthLong() > maxBytes) {
            throw tooLarge.get();
        }
        try {
            byte[] bytes = request.getInputStream().readNBytes(maxBytes + 1);
            if (bytes.length > maxBytes) {
                throw tooLarge.get();
            }
            String json = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
            JsonNode node = JSON.readTree(json);
            requireObject(node, "", null);
            return node;
        } catch (IOException ignored) {
            throw invalidRequest("Dữ liệu yêu cầu phải là JSON UTF-8 hợp lệ và không có trường trùng.");
        }
    }

    static void requireObject(JsonNode node, String field, String nonObjectMessage) {
        if (node == null || !node.isObject()) {
            String detail = nonObjectMessage == null ? "Cần gửi một đối tượng JSON." : nonObjectMessage;
            if (field.isEmpty()) {
                throw invalidRequest(detail);
            }
            throw invalidField(field, detail);
        }
    }

    static void requireAllowedFields(JsonNode node, String path, Set<String> expected, String nonObjectMessage) {
        requireObject(node, path, nonObjectMessage);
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

    static Long optionalId(String value, String field) {
        return value == null ? null : id(value, field);
    }

    static Long nullableId(JsonNode node, String field) {
        return absent(node) ? null : id(text(node), field);
    }

    static String text(JsonNode node) {
        return node != null && node.isTextual() ? node.textValue() : null;
    }

    static boolean absent(JsonNode node) {
        return node == null || node.isNull();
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
}
