package pbl6.ctsv.mghp.validator.intake;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import pbl6.ctsv.mghp.HandlerException.IntakeProblem;

public final class IntakeRules {

    public static final String FILE_SCOPE = "module:mghp";

    private IntakeRules() {
    }

    public static final List<String> CLAIMS = List.of("fullName", "citizenId", "birthDate", "birthPlace", "gender",
            "ethnicityId", "classId", "studentCode", "cohortId", "managementUnitId", "permanentAddress", "phoneNumber");

    public static final List<String> PEOPLE = List.of("relation", "fullName", "citizenId", "ethnicityId",
            "permanentAddress", "localityCode", "workplaceUnitId", "workplaceName", "workplaceGroup",
            "employmentStatus", "statusFrom", "statusUntil", "matchingStaffCode");

    public static final List<String> STATEMENTS = List.of("firstDegree", "alreadyBenefitedAtSameLevel",
            "salariedWhileStudying", "declarationConfirmed");

    public static final List<String> DOCUMENT = List.of("requirementId", "fileId", "documentNumber", "issuer",
            "issuedOn", "expiresOn", "relatedPersonIndex");

    public static final Set<String> STATUSES = Set.of("submitted", "processing", "supplementing",
            "supplement_responded", "approved", "rejected", "withdrawn", "UNSPECIFIED", "pending", "in_progress");

    public static JsonNode shape(JsonNode value, Collection<String> keys) {
        if (value == null || !value.isObject() || value.size() != keys.size())
            throw IntakeProblem.invalid("body");
        for (var key : keys)
            if (!value.has(key))
                throw IntakeProblem.invalid(key);
        return value;
    }

    public static String text(JsonNode v, String field, int max, boolean required) {
        if (v == null)
            throw IntakeProblem.invalid(field);
        if (!required && v.isNull())
            return null;
        if (!v.isTextual() || v.textValue().length() > max || (required && v.textValue().isBlank()))
            throw IntakeProblem.invalid(field);
        return v.textValue();
    }

    public static long id(String value, String field) {
        if (value == null || !value.matches("[1-9][0-9]{0,18}"))
            throw IntakeProblem.invalid(field);
        try {
            return Long.parseLong(value);
        }
        catch (NumberFormatException failure) {
            throw IntakeProblem.invalid(field);
        }
    }

    public static long id(JsonNode value, String field) {
        return id(text(value, field, 19, true), field);
    }

    public static Long nullableId(JsonNode n, String key) {
        return n.get(key).isNull() ? null : id(n.get(key), key);
    }

    public static LocalDate date(JsonNode v, String key, boolean required) {
        String value = text(v, key, 10, required);
        if (value == null)
            return null;
        try {
            var parsed = LocalDate.parse(value);
            if (parsed.getYear() < 1 || !parsed.toString().equals(value))
                throw IntakeProblem.invalid(key);
            return parsed;
        }
        catch (DateTimeException e) {
            throw IntakeProblem.invalid(key);
        }
    }

    public static Boolean bool(JsonNode value, String key) {
        if (value.isNull())
            return null;
        if (!value.isBoolean())
            throw IntakeProblem.invalid(key);
        return value.booleanValue();
    }

    public static int page(String value, String field, int fallback, int min, int max) {
        if (value == null)
            return fallback;
        try {
            if (!value.matches("0|[1-9][0-9]{0,9}"))
                throw IntakeProblem.invalid(field);
            int parsed = Integer.parseInt(value);
            if (parsed < min || parsed > max)
                throw IntakeProblem.invalid(field);
            return parsed;
        }
        catch (NumberFormatException e) {
            throw IntakeProblem.invalid(field);
        }
    }

    public static UUID operation(JsonNode v) {
        String value = text(v, "operationId", 36, true);
        try {
            var id = UUID.fromString(value);
            if (!id.toString().equalsIgnoreCase(value))
                throw IntakeProblem.invalid("operationId");
            return id;
        }
        catch (IllegalArgumentException e) {
            throw IntakeProblem.invalid("operationId");
        }
    }

    public static List<JsonNode> array(JsonNode v, String key, boolean required) {
        if (!v.isArray() || required && v.isEmpty())
            throw IntakeProblem.invalid(key);
        List<JsonNode> result = new ArrayList<>();
        v.forEach(result::add);
        return result;
    }

    public static String status(String value) {
        if (value != null && !STATUSES.contains(value))
            throw IntakeProblem.invalid("status");
        return value;
    }

}
