package pbl6.ctsv.drl.form;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonParseException;
import com.fasterxml.jackson.core.JsonStreamContext;
import com.fasterxml.jackson.core.StreamReadConstraints;
import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.cfg.JsonNodeFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Pattern;
import pbl6.ctsv.drl.web.DrlProblemAdvice;

import static pbl6.ctsv.drl.web.DrlProblemAdvice.invalidField;
import static pbl6.ctsv.drl.web.DrlProblemAdvice.invalidParent;
import static pbl6.ctsv.drl.web.DrlProblemAdvice.invalidRequest;

/** One validated representation for both the command fingerprint and RL_TaoBieuMau. */
public final class DrlFormPayload {
    private static final Set<String> FORM = Set.of("formCode", "title", "maxScore", "generalInstructions",
            "groups", "ratingThresholds");
    private static final Set<String> GROUP = Set.of("displayOrder", "name", "maxScore", "criteria");
    private static final Set<String> CRITERION = Set.of("criterionCode", "kind", "displayOrder", "content",
            "outlineLabel", "maxScore", "parentCriterionCode");
    private static final Set<String> RATING = Set.of("minScore", "label");
    private static final Pattern FIELD_NAME = Pattern.compile("[A-Za-z][A-Za-z0-9_]{0,63}");
    private static final Pattern SCORE = Pattern.compile("0*([0-9]{1,3}(?:\\.[0-9]{1,2})?)");
    private static final JsonMapper JSON = JsonMapper.builder(JsonFactory.builder()
                    .streamReadConstraints(StreamReadConstraints.builder().maxNestingDepth(8).build())
                    .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
                    .build())
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .enable(JsonNodeFeature.WRITE_PROPERTIES_SORTED)
            .disable(JsonNodeFeature.WRITE_NULL_PROPERTIES)
            .build();

    private DrlFormPayload() {}

    public static String normalize(byte[] utf8, boolean derived) {
        if (utf8.length > 1_048_576) {
            throw DrlProblemAdvice.payloadTooLarge();
        }
        try {
            String input = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(utf8)).toString();
            ObjectNode form = object(JSON.readTree(input), "", FORM);
            if (derived) {
                if (form.has("formCode")) {
                    throw invalidField("formCode", "Mã biểu mẫu được lấy từ phiên bản gốc.");
                }
            } else {
                code(form, "formCode", "");
            }
            text(form, "title", "", 512, true);
            text(form, "generalInstructions", "", Integer.MAX_VALUE, false);
            BigDecimal maximum = score(form, "maxScore", "");
            groups(array(form, "groups", ""), maximum);
            ratings(array(form, "ratingThresholds", ""), maximum);
            return JSON.writeValueAsString(form);
        } catch (JsonParseException invalid) {
            throw malformedJson(invalid.getProcessor().getParsingContext());
        } catch (IOException invalid) {
            throw invalidRequest("Cần gửi đúng một biểu mẫu JSON mã hóa UTF-8.");
        }
    }

    private static void groups(ArrayNode groups, BigDecimal maximum) {
        var orders = new HashSet<Integer>();
        BigDecimal sum = BigDecimal.ZERO;
        for (int i = 0; i < groups.size(); i++) {
            String path = "groups[" + i + "]";
            var group = object(groups.get(i), path, GROUP);
            order(group, path, orders);
            text(group, "name", path, 512, true);
            BigDecimal limit = score(group, "maxScore", path);
            sum = sum.add(limit);
            criteria(array(group, "criteria", path), path + ".criteria", limit);
        }
        if (sum.compareTo(maximum) != 0) {
            throw invalidField("maxScore", "Tổng trần các nhóm phải bằng trần biểu mẫu.");
        }
    }

    private static void criteria(ArrayNode criteria, String arrayPath, BigDecimal limit) {
        var orders = new HashSet<Integer>();
        boolean hasScoring = false;
        for (int i = 0; i < criteria.size(); i++) {
            String path = arrayPath + "[" + i + "]";
            var row = object(criteria.get(i), path, CRITERION);
            order(row, path, orders);
            code(row, "criterionCode", path);
            text(row, "content", path, Integer.MAX_VALUE, true);
            text(row, "outlineLabel", path, 32, false);
            switch (text(row, "kind", path, 8, true)) {
                case "SCORING" -> {
                    hasScoring = true;
                    if (row.hasNonNull("parentCriterionCode")) {
                        throw invalidField(path + ".parentCriterionCode", "Dòng chấm không có tiêu chí cha.");
                    }
                    if (score(row, "maxScore", path).compareTo(limit) > 0) {
                        throw invalidField(path + ".maxScore", "Trần tiêu chí không được vượt trần nhóm.");
                    }
                }
                case "GUIDANCE" -> {
                    if (row.hasNonNull("maxScore")) {
                        throw invalidField(path + ".maxScore", "Dòng hướng dẫn không có trần điểm.");
                    }
                    code(row, "parentCriterionCode", path);
                }
                default -> throw invalidField(path + ".kind", "Loại dòng không hợp lệ.");
            }
        }
        if (!hasScoring) {
            throw invalidField(arrayPath, "Mỗi nhóm phải có ít nhất một dòng chấm.");
        }
    }

    private static void ratings(ArrayNode ratings, BigDecimal maximum) {
        var thresholds = new HashSet<BigDecimal>();
        for (int i = 0; i < ratings.size(); i++) {
            String path = "ratingThresholds[" + i + "]";
            var rating = object(ratings.get(i), path, RATING);
            text(rating, "label", path, 64, true);
            var threshold = score(rating, "minScore", path);
            if (threshold.compareTo(maximum) > 0 || !thresholds.add(threshold)) {
                throw invalidField(path + ".minScore", "Ngưỡng xếp loại bị trùng hoặc vượt trần biểu mẫu.");
            }
        }
        if (!thresholds.contains(BigDecimal.ZERO)) {
            throw invalidField("ratingThresholds", "Phải có ngưỡng xếp loại 0.");
        }
    }

    private static ObjectNode object(JsonNode node, String path, Set<String> fields) {
        if (!(node instanceof ObjectNode object)) {
            if (path.isEmpty()) {
                throw invalidRequest("Biểu mẫu phải là một đối tượng JSON.");
            }
            throw invalidField(path, "Phải là một đối tượng JSON.");
        }
        for (var entry : object.properties()) {
            String name = entry.getKey();
            if (!fields.contains(name)) {
                if (!FIELD_NAME.matcher(name).matches()) {
                    throw invalidRequest("Tên trường không hợp lệ.");
                }
                throw invalidField(field(path, name), "Không cho phép gửi trường này.");
            }
        }
        return object;
    }

    private static ArrayNode array(ObjectNode object, String name, String path) {
        if (object.get(name) instanceof ArrayNode values && !values.isEmpty()) {
            return values;
        }
        throw invalidField(field(path, name), "Phải là một danh sách có ít nhất một phần tử.");
    }

    private static void order(ObjectNode object, String path, Set<Integer> orders) {
        var value = object.path("displayOrder");
        if (!value.isIntegralNumber() || !value.canConvertToInt() || value.intValue() <= 0 || !orders.add(value.intValue())) {
            throw invalidField(path + ".displayOrder", "Thứ tự phải là số nguyên dương và không trùng lặp.");
        }
    }

    private static BigDecimal score(ObjectNode object, String name, String path) {
        var value = object.path(name);
        var match = SCORE.matcher(value.isTextual() ? value.textValue() : "");
        if (!match.matches()) {
            throw invalidField(field(path, name), "Điểm phải là chuỗi từ 0 đến 999.99 với tối đa hai chữ số lẻ.");
        }
        var number = new BigDecimal(match.group(1)).stripTrailingZeros();
        object.put(name, number.toPlainString());
        return number;
    }

    private static String text(ObjectNode object, String name, String path, int maxLength, boolean required) {
        var value = object.path(name);
        if (!required && (value.isMissingNode() || value.isNull())) {
            return null;
        }
        String content = value.textValue();
        if (content == null || content.length() > maxLength || (required && trimCode(content).isEmpty())
                || content.codePoints().anyMatch(c -> c >= Character.MIN_SURROGATE && c <= Character.MAX_SURROGATE)) {
            throw invalidField(field(path, name), "Nội dung không hợp lệ hoặc vượt quá độ dài cho phép.");
        }
        return content;
    }

    private static void code(ObjectNode object, String name, String path) {
        String value = text(object, name, path, Integer.MAX_VALUE, false);
        String trimmed = value == null ? "" : trimCode(value);
        if (trimmed.isEmpty() && name.equals("parentCriterionCode")) {
            throw invalidParent(field(path, name));
        }
        if (trimmed.isEmpty() || trimmed.length() > 64) {
            throw invalidField(field(path, name), "Mã phải có từ 1 đến 64 đơn vị UTF-16 sau khi bỏ khoảng trắng hai đầu.");
        }
        object.put(name, trimmed);
    }

    public static String trimCode(String value) {
        int start = 0;
        int end = value.length();
        while (start < end && whitespace(value.charAt(start))) {
            start++;
        }
        while (end > start && whitespace(value.charAt(end - 1))) {
            end--;
        }
        return value.substring(start, end);
    }

    // Unicode White_Space, matching the trim set in RL_TaoBieuMau.
    private static boolean whitespace(char c) {
        return Character.isSpaceChar(c) || c == '\u0085' || (c >= '\t' && c <= '\r');
    }

    private static String field(String path, String name) {
        return path.isEmpty() ? name : path + "." + name;
    }

    private static DrlProblemAdvice.Problem malformedJson(JsonStreamContext context) {
        String path = "";
        for (var current = context; !current.inRoot(); current = current.getParent()) {
            if (current.inArray()) {
                path = "[" + current.getCurrentIndex() + "]" + path;
            } else {
                String name = current.getCurrentName();
                if (name == null || !FIELD_NAME.matcher(name).matches()) {
                    return invalidRequest("JSON không hợp lệ.");
                }
                path = name + (path.isEmpty() || path.startsWith("[") ? "" : ".") + path;
            }
        }
        return path.isEmpty() ? invalidRequest("JSON không hợp lệ.") : invalidField(path, "JSON không hợp lệ hoặc trùng khóa.");
    }
}
