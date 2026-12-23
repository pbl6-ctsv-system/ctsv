package pbl6.ctsv.mghp.dto.round;

import java.util.List;
import pbl6.ctsv.mghp.HandlerException.ConfigFailure;

public record VersionPrecondition(List<String> values) {
    public String value() {
        if (values.size() > 1)
            throw ConfigFailure.invalid("If-Match");
        return values.isEmpty() ? null : values.getFirst();
    }
}
