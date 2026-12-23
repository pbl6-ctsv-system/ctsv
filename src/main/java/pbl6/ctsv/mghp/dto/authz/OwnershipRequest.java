package pbl6.ctsv.mghp.dto.authz;

import java.util.Map;

public record OwnershipRequest(String handlerKey, Map<?, ?> pathVariables, String roundParameter) {
    public String path(String key) {
        return pathVariables == null ? null : (String) pathVariables.get(key);
    }
}
