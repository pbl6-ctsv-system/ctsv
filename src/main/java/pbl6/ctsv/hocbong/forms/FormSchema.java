package pbl6.ctsv.hocbong.forms;

import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.net.URI;
import java.text.Normalizer;
import java.time.LocalDate;
import java.util.*;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import static pbl6.ctsv.hocbong.forms.FormDtos.*;

/** Closed, versioned field definitions. No user-supplied expressions are executed. */
public final class FormSchema {
    public static List<InputField> inputFields(JsonNode input) {
        if (input==null || !input.isArray() || input.isEmpty() || input.size()>50) throw bad("fields");
        var projected=com.fasterxml.jackson.databind.node.JsonNodeFactory.instance.arrayNode();
        var references=new ArrayList<String>();
        for (var node:input) {
            only(node,"fields","code","clientId","label","type","required","help","options","rules");
            if (node.has("code")==node.has("clientId")) throw bad("fields.code");
            var copy=(com.fasterxml.jackson.databind.node.ObjectNode)node.deepCopy();
            String temporary=null;
            if (node.has("clientId")) {
                if (!node.get("clientId").isTextual() || !node.get("clientId").textValue().matches("draft_[0-9a-f]{32}")) throw bad("fields.clientId");
                temporary=node.get("clientId").textValue();copy.remove("clientId");copy.put("code",temporary);
            }
            references.add(temporary);projected.add(copy);
        }
        var normalized=fields(projected);var result=new ArrayList<InputField>();
        for(int i=0;i<normalized.size();i++)result.add(new InputField(references.get(i),normalized.get(i)));
        return List.copyOf(result);
    }
    public static List<Field> fields(JsonNode input) {
        if (input == null || !input.isArray() || input.isEmpty() || input.size() > 50) throw bad("fields");
        var result = new ArrayList<Field>();
        var codes = new HashSet<String>();
        for (var node : input) {
            only(node, "fields", "code", "label", "type", "required", "help", "options", "rules");
            String code = code(node.get("code"), "fields.code");
            if (!codes.add(code)) throw bad("fields.code");
            FieldType type;
            try { type = FieldType.valueOf(text(node.get("type"), "fields.type", 32)); }
            catch (IllegalArgumentException e) { throw bad("fields.type"); }
            if (!node.has("required") || !node.get("required").isBoolean()) throw bad("fields.required");
            String help = node.has("help") ? optionalText(node.get("help"), "fields.help", 500) : "";
            var options = options(node.get("options"), type);
            result.add(new Field(code, text(node.get("label"), "fields.label", 120), type,
                    node.get("required").booleanValue(), help, options, rules(node.get("rules"), type)));
        }
        return List.copyOf(result);
    }
    public static Validation validate(List<Field> fields, JsonNode answers) {
        if (answers == null || !answers.isObject() || answers.size()>50) throw bad("answers");
        answers.fieldNames().forEachRemaining(key -> { if (!key.matches("[a-z][a-z0-9_]{0,63}")) throw bad("answers"); });
        var issues = new ArrayList<Issue>();
        var known = new HashSet<String>();
        fields.forEach(f -> known.add(f.code()));
        answers.fieldNames().forEachRemaining(key -> {
            if (!known.contains(key)) issues.add(new Issue(key, "UNKNOWN_FIELD", "Trường không có trong phiên biểu mẫu này."));
        });
        for (var field : fields) {
            var value = answers.get(field.code());
            boolean scalarText = field.type()!=FieldType.CHECKBOX && field.type()!=FieldType.MULTISELECT && field.type()!=FieldType.FILE;
            boolean arrayType = field.type()==FieldType.MULTISELECT || field.type()==FieldType.FILE;
            boolean empty = value == null || value.isNull() || scalarText && value.isTextual() && value.textValue().isBlank()
                    || arrayType && value.isArray() && value.isEmpty();
            if (empty) {
                if (field.required()) issues.add(new Issue(field.code(), "REQUIRED", "Cần nhập " + field.label() + "."));
                continue;
            }
            String error = valueError(field, value);
            if (error != null) issues.add(new Issue(field.code(), error, message(error, field)));
        }
        return new Validation(issues.isEmpty(), List.copyOf(issues));
    }

    public static Kind kind(String value) {
        try { return Kind.valueOf(value == null ? "" : value); }
        catch (IllegalArgumentException e) { throw bad("kind"); }
    }
    public static String code(JsonNode value, String field) {
        if (value == null || !value.isTextual() || !value.textValue().matches("[a-z][a-z0-9_]{0,63}")) throw bad(field);
        return value.textValue();
    }
    public static String text(JsonNode value, String field, int max) {
        String text = optionalText(value, field, max);
        if (text.isEmpty()) throw bad(field);
        return text;
    }
    private static String optionalText(JsonNode value, String field, int max) {
        if (value == null || !value.isTextual()) throw bad(field);
        String text = Normalizer.normalize(value.textValue().strip(), Normalizer.Form.NFC);
        if (text.length() > max || text.indexOf('\0') >= 0) throw bad(field);
        return text;
    }
    public static void only(JsonNode node, String field, String... allowed) {
        if (node == null || !node.isObject()) throw bad(field);
        var keys = Set.of(allowed);
        node.fieldNames().forEachRemaining(key -> { if (!keys.contains(key)) throw bad(field + "." + key); });
    }
    private static List<Option> options(JsonNode node, FieldType type) {
        boolean choice = type == FieldType.SELECT || type == FieldType.MULTISELECT;
        if (node == null) {
            if (choice) throw bad("fields.options");
            return List.of();
        }
        if (!node.isArray() || node.size() > 100 || choice && node.isEmpty() || !choice && !node.isEmpty()) throw bad("fields.options");
        var result = new ArrayList<Option>();
        var values = new HashSet<String>();
        for (var option : node) {
            only(option, "fields.options", "value", "label");
            String value = text(option.get("value"), "fields.options.value", 64);
            if (!values.add(value)) throw bad("fields.options.value");
            result.add(new Option(value, text(option.get("label"), "fields.options.label", 200)));
        }
        return List.copyOf(result);
    }
    private static Map<String, Object> rules(JsonNode node, FieldType type) {
        if (node == null) node = com.fasterxml.jackson.databind.node.JsonNodeFactory.instance.objectNode();
        var result = new LinkedHashMap<String, Object>();
        switch (type) {
            case TEXT, TEXTAREA -> {
                only(node, "fields.rules", "maxLength");
                result.put("maxLength", integer(node, "maxLength", type == FieldType.TEXT ? 500 : 4000, 1, 4000));
            }
            case NUMBER -> {
                only(node, "fields.rules", "min", "max");
                for (String key : List.of("min", "max")) if (node.has(key)) {
                    BigDecimal number = decimal(node.get(key));
                    if (number == null) throw bad("fields.rules." + key);
                    result.put(key, number.stripTrailingZeros().toPlainString());
                }
                if (result.containsKey("min") && result.containsKey("max") &&
                        new BigDecimal((String) result.get("min")).compareTo(new BigDecimal((String) result.get("max"))) > 0) throw bad("fields.rules");
            }
            case DATE -> {
                only(node, "fields.rules", "minDate", "maxDate");
                for (String key : List.of("minDate", "maxDate")) if (node.has(key)) {
                    LocalDate date = date(node.get(key));
                    if (date == null) throw bad("fields.rules." + key);
                    result.put(key, date.toString());
                }
                if (result.containsKey("minDate") && result.containsKey("maxDate") &&
                        ((String) result.get("minDate")).compareTo((String) result.get("maxDate")) > 0) throw bad("fields.rules");
            }
            case FILE -> {
                only(node, "fields.rules", "maxFiles");
                result.put("maxFiles", integer(node, "maxFiles", 1, 1, 5));
            }
            default -> only(node, "fields.rules");
        }
        return Collections.unmodifiableMap(result);
    }
    private static int integer(JsonNode node, String key, int fallback, int min, int max) {
        if (!node.has(key)) return fallback;
        var value = node.get(key);
        if (!value.isIntegralNumber() || !value.canConvertToInt() || value.intValue() < min || value.intValue() > max) throw bad("fields.rules." + key);
        return value.intValue();
    }
    private static String valueError(Field field, JsonNode value) {
        return switch (field.type()) {
            case TEXT, TEXTAREA -> !value.isTextual() ? "TYPE" : value.textValue().length() > (Integer) field.rules().get("maxLength") || value.textValue().indexOf('\0') >= 0 ? "LENGTH" : null;
            case NUMBER -> {
                var number = decimal(value);
                if (number == null) yield "TYPE";
                var min = field.rules().get("min"); var max = field.rules().get("max");
                yield min != null && number.compareTo(new BigDecimal((String) min)) < 0 || max != null && number.compareTo(new BigDecimal((String) max)) > 0 ? "RANGE" : null;
            }
            case DATE -> {
                var day = date(value);
                if (day == null) yield "TYPE";
                var min = (String) field.rules().get("minDate"); var max = (String) field.rules().get("maxDate");
                yield min != null && day.isBefore(LocalDate.parse(min)) || max != null && day.isAfter(LocalDate.parse(max)) ? "RANGE" : null;
            }
            case URL -> safeUrl(value) ? null : "TYPE";
            case CHECKBOX -> !value.isBoolean() ? "TYPE" : field.required() && !value.booleanValue() ? "REQUIRED" : null;
            case SELECT -> !value.isTextual() ? "TYPE" : field.options().stream().noneMatch(o -> o.value().equals(value.textValue())) ? "OPTION" : null;
            case MULTISELECT -> selections(field, value, false);
            case FILE -> selections(field, value, true);
        };
    }
    private static String selections(Field field, JsonNode value, boolean file) {
        if (!value.isArray()) return "TYPE";
        if (file && value.size() > (Integer) field.rules().get("maxFiles")) return "LENGTH";
        var seen = new HashSet<String>();
        var options = field.options().stream().map(Option::value).collect(java.util.stream.Collectors.toSet());
        for (var item : value) {
            if (!item.isTextual() || !seen.add(item.textValue())) return "TYPE";
            if (file ? !id(item.textValue()) : !options.contains(item.textValue())) return file ? "TYPE" : "OPTION";
        }
        return null;
    }
    private static BigDecimal decimal(JsonNode value) {
        if (value == null || !value.isTextual() || value.textValue().length() > 40 || !value.textValue().matches("-?(0|[1-9][0-9]*)(\\.[0-9]{1,10})?")) return null;
        var number = new BigDecimal(value.textValue());
        return number.precision() <= 28 && number.precision() - number.scale() <= 18 ? number : null;
    }
    private static LocalDate date(JsonNode value) {
        if (value == null || !value.isTextual() || !value.textValue().matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")) return null;
        try { var day = LocalDate.parse(value.textValue()); return day.getYear() >= 1 ? day : null; }
        catch (java.time.DateTimeException e) { return null; }
    }
    private static boolean safeUrl(JsonNode value) {
        if (!value.isTextual() || value.textValue().length() > 2048) return false;
        try {
            var uri = URI.create(value.textValue());
            return ("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme())) && uri.getHost() != null && uri.getRawUserInfo() == null;
        } catch (IllegalArgumentException e) { return false; }
    }
    private static boolean id(String value) {
        if (!value.matches("[1-9][0-9]{0,18}")) return false;
        try { return Long.parseLong(value) > 0; } catch (NumberFormatException e) { return false; }
    }
    private static String message(String code, Field field) {
        return switch (code) {
            case "REQUIRED" -> "Cần xác nhận " + field.label() + ".";
            case "RANGE" -> field.label() + " nằm ngoài giới hạn đã cấu hình.";
            case "OPTION" -> "Cần chọn giá trị có trong " + field.label() + ".";
            case "LENGTH" -> field.label() + " vượt giới hạn độ dài hoặc số tệp.";
            default -> field.label() + " chưa đúng kiểu dữ liệu.";
        };
    }
    private static HocBongFailure bad(String field) { return HocBongFailure.invalid(field); }
    private FormSchema() {}
}
