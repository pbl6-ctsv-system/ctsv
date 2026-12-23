package pbl6.ctsv.mghp.validator.policy;

import java.util.Collection;
import pbl6.ctsv.mghp.HandlerException.ConfigFailure;

public final class PolicyCatalogRules {

    public static boolean editable(Collection<String> states) {
        return states != null && states.stream().allMatch("completed"::equals);
    }

    public static String rootCode(String value) {
        if (value == null || value.isBlank() || value.trim().length() > 128)
            throw ConfigFailure.invalid("code");
        return value.trim();
    }

    public static String rootName(String value) {
        if (value == null || value.isBlank() || value.trim().length() > 512)
            throw ConfigFailure.invalid("name");
        return value.trim();
    }

    private PolicyCatalogRules() {
    }

}
