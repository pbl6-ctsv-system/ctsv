package pbl6.ctsv.foundation.sync;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Internal, pinned SQL/JSON/local mapping whitelist for all 24 CT-26 resources.
 */
public final class FoundationResourceCatalog {

    private static final int EXPECTED_CT26_RESOURCE_COUNT = 24;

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
    private static final Map<String, Resource> BY_RESOURCE = indexByResource(RESOURCES);
    private static final Map<String, Resource> BY_TARGET = indexByTarget(RESOURCES);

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

    private static Map<String, Resource> indexByResource(List<Resource> rows) {
        var map = new LinkedHashMap<String, Resource>(rows.size());
        for (var row : rows) {
            map.put(row.resource(), row);
        }
        return Collections.unmodifiableMap(map);
    }

    private static Map<String, Resource> indexByTarget(List<Resource> rows) {
        var map = new LinkedHashMap<String, Resource>(rows.size());
        for (var row : rows) {
            if (map.put(row.target(), row) != null) {
                throw new IllegalStateException("Duplicate CT-26 target table: " + row.target());
            }
        }
        return Collections.unmodifiableMap(map);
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
        Resource found = name == null ? null : BY_RESOURCE.get(name);
        if (found == null) {
            throw new IllegalArgumentException("Unknown CT-26 resource: " + name);
        }
        return found;
    }

    static Resource byTarget(String targetTable) {
        Resource found = targetTable == null ? null : BY_TARGET.get(targetTable);
        if (found == null) {
            throw new IllegalArgumentException("Unknown CT-26 target table: " + targetTable);
        }
        return found;
    }
}
