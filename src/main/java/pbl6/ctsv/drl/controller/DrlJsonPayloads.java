package pbl6.ctsv.drl.controller;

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
import java.util.regex.Pattern;
import pbl6.ctsv.drl.exception.DrlProblem;

import static pbl6.ctsv.drl.exception.DrlProblem.invalidField;
import static pbl6.ctsv.drl.exception.DrlProblem.invalidRequest;

/** Shared strict UTF-8 JSON body reading and field/ID validation for DRL web payloads. */
public final class DrlJsonPayloads {
    private static final Pattern FIELD_NAME = Pattern.compile("[A-Za-z][A-Za-z0-9_]{0,63}");
    private static final Pattern POSITIVE_ID = Pattern.compile("[1-9][0-9]{0,18}");
    private static final ObjectReader JSON = JsonMapper.builder(JsonFactory.builder()
                    .streamReadConstraints(StreamReadConstraints.builder().maxNestingDepth(8).build()).build())
            .build().reader()
            .with(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
            .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);

    private DrlJsonPayloads() {}

    public static JsonNode readObject(HttpServletRequest request, int maxBytes, Supplier<DrlProblem> tooLarge) {
        return readObject(request, maxBytes, tooLarge, false);
    }

    static JsonNode readOptionalObject(HttpServletRequest request, int maxBytes, Supplier<DrlProblem> tooLarge) {
        return readObject(request, maxBytes, tooLarge, true);
    }

    private static JsonNode readObject(HttpServletRequest request, int maxBytes, Supplier<DrlProblem> tooLarge,
                                       boolean emptyAllowed) {
        if (!emptyAllowed) {
            DrlWebRequests.requireJson(request);
        }
        if (request.getContentLengthLong() > maxBytes) {
            throw tooLarge.get();
        }
        try {
            byte[] bytes = request.getInputStream().readNBytes(maxBytes + 1);
            if (bytes.length > maxBytes) {
                throw tooLarge.get();
            }
            if (emptyAllowed && bytes.length == 0) {
                return null;
            }
            if (emptyAllowed) {
                DrlWebRequests.requireJson(request);
            }
            String json = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
            JsonNode node = JSON.readTree(json);
            requireObject(node, "", null);
            return node;
        } catch (IOException failure) {
            throw invalidRequest("Dữ liệu yêu cầu phải là JSON UTF-8 hợp lệ và không có trường trùng.");
        }
    }

    public static void requireObject(JsonNode node, String field, String nonObjectMessage) {
        if (node == null || !node.isObject()) {
            String detail = nonObjectMessage == null ? "Cần gửi một đối tượng JSON." : nonObjectMessage;
            if (field.isEmpty()) {
                throw invalidRequest(detail);
            }
            throw invalidField(field, detail);
        }
    }

    public static void requireAllowedFields(JsonNode node, String path, Set<String> expected, String nonObjectMessage) {
        requireObject(node, path, nonObjectMessage);
        node.fieldNames().forEachRemaining(field -> {
            if (!expected.contains(field)) {
                String location = path.isEmpty() ? "request" : path;
                if (FIELD_NAME.matcher(field).matches()) {
                    location = path.isEmpty() ? field : path + "." + field;
                }
                throw invalidField(location, "Trường không được hỗ trợ.");
            }
        });
    }

    public static long id(String value, String field) {
        if (value != null && POSITIVE_ID.matcher(value).matches()) {
            try {
                return Long.parseLong(value);
            } catch (NumberFormatException ignored) {
                throw invalidField(field, "ID vượt miền cho phép.");
            }
        }
        throw invalidField(field, "ID phải là chuỗi số nguyên dương.");
    }

    public static Long optionalId(String value, String field) {
        return value == null ? null : id(value, field);
    }

    public static Long nullableId(JsonNode node, String field) {
        return absent(node) ? null : id(text(node), field);
    }

    public static String text(JsonNode node) {
        return node != null && node.isTextual() ? node.textValue() : null;
    }

    public static boolean absent(JsonNode node) {
        return node == null || node.isNull();
    }

    public static <E extends Enum<E>> E enumValue(Class<E> type, String value, String field) {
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
