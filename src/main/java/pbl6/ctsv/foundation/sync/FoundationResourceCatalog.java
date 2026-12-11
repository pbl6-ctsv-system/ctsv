package pbl6.ctsv.foundation.sync;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.util.List;

/**
 * Internal, pinned SQL/JSON/local mapping whitelist for the 25 CT-26 resources.
 * {@code units} uses the dedicated P01 sync engine for a total of 26 resources.
 */
public final class FoundationResourceCatalog {

    private static final int EXPECTED_CT26_RESOURCE_COUNT = 25;

    public record Field(
            String sql,
            String json,
            String target,
            String sqlType,
            String localType,
            boolean nullable,
            String parent,
            String raw,
            String ref) {}

    public record Resource(String resource, String table, String target, List<Field> fields) {}

    private static final List<Resource> RESOURCES = load();

    private FoundationResourceCatalog() {}

    private static List<Resource> load() {
        try (var in = FoundationResourceCatalog.class.getResourceAsStream("/contracts/foundation-resources.json")) {
            var rows = List.of(new ObjectMapper().readValue(in, Resource[].class));
            if (rows.size() != EXPECTED_CT26_RESOURCE_COUNT
                    || rows.stream().map(Resource::resource).distinct().count() != EXPECTED_CT26_RESOURCE_COUNT) {
                throw new IllegalStateException("Invalid CT-26 mapping inventory");
            }
            for (var resource : rows) {
                identifier(resource.table());
                identifier(resource.target());
                for (var field : resource.fields()) {
                    identifier(field.sql());
                    identifier(field.target());
                    if (field.raw() != null) {
                        identifier(field.raw());
                    }
                    if (field.parent() != null) {
                        identifier(field.parent());
                    }
                }
            }
            return rows;
        } catch (IOException e) {
            throw new IllegalStateException("Pinned mapping unavailable", e);
        }
    }

    static void identifier(String value) {
        if (value == null || !value.matches("[A-Za-z_][A-Za-z_0-9]*")) {
            throw new IllegalArgumentException("Invalid mapping identifier");
        }
    }

    public static List<Resource> all() {
        return RESOURCES;
    }

    public static Resource resource(String name) {
        return RESOURCES.stream()
                .filter(resource -> resource.resource().equals(name))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Unknown CT-26 resource: " + name));
    }
}
