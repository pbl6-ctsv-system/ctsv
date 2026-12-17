package pbl6.ctsv.foundation.sync;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Unified 27-resource CT-26 catalog, mapping inventory, DAG registry, and 4-domain taxonomy.
 * Contains zero subsystem-specific (DRL/HB/SHCN/MGHP) hardcoding.
 */
public final class SyncResourceRegistry {

    public static final int TOTAL_RESOURCES = 27;
    public static final String TUITION_PAID = "tuition-paid-lines";
    public static final String TUITION_DUE = "tuition-due-lines";
    public static final List<String> TUITION_PAIR = List.of(TUITION_PAID, TUITION_DUE);
    public static boolean isTuition(String resource) { return TUITION_PAIR.contains(resource); }
    // Stored scopes and run history only. Never include retired names in new requests.
    static final String RETIRED_INTERNAL_MAJORS = "internal-majors";
    private static final ObjectMapper JSON = new ObjectMapper();

    public enum Scope {
        ALL,
        CUSTOM
    }

    public enum Domain {
        CATALOG_ORG,
        PROFILES_CLASSES,
        ACADEMIC_RESULTS,
        FACILITIES
    }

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

    public record ResourceSpec(String resource, String table, String target, List<Field> fields, String kind) {
        public ResourceSpec(String resource, String table, String target, List<Field> fields) {
            this(resource, table, target, fields, null);
        }
        public boolean aggregationInput() { return "TUITION_INPUT".equals(kind); }
    }

    public record Entry(
            int dagOrder,
            String resource,
            Domain domain,
            String sourceUrl,
            String targetTable,
            List<String> parents,
            ResourceSpec spec,
            int defaultLimit,
            int maxLimit,
            long maxRows,
            long maxBytes,
            long deadlineSeconds) {

        public List<Field> fields() {
            return spec.fields();
        }
    }

    private record DagSlot(String resource, Domain domain) {}

    private static final List<DagSlot> DAG_LAYOUT = List.of(
            new DagSlot("units", Domain.CATALOG_ORG),
            new DagSlot("ethnicities", Domain.CATALOG_ORG),
            new DagSlot("nationalities", Domain.CATALOG_ORG),
            new DagSlot("localities", Domain.CATALOG_ORG),
            new DagSlot("plans", Domain.CATALOG_ORG),
            new DagSlot("cohorts", Domain.CATALOG_ORG),
            new DagSlot("national-majors", Domain.CATALOG_ORG),
            new DagSlot("reference-values", Domain.CATALOG_ORG),
            new DagSlot("staff", Domain.PROFILES_CLASSES),
            new DagSlot("programs", Domain.PROFILES_CLASSES),
            new DagSlot("classes", Domain.PROFILES_CLASSES),
            new DagSlot("students", Domain.PROFILES_CLASSES),
            new DagSlot("class-advisors", Domain.PROFILES_CLASSES),
            new DagSlot("class-officers", Domain.PROFILES_CLASSES),
            new DagSlot("class-merges", Domain.PROFILES_CLASSES),
            new DagSlot("courses", Domain.ACADEMIC_RESULTS),
            new DagSlot("course-sections", Domain.ACADEMIC_RESULTS),
            new DagSlot("curriculum-items", Domain.ACADEMIC_RESULTS),
            new DagSlot("academic-results", Domain.ACADEMIC_RESULTS),
            new DagSlot("conduct-class-assignments", Domain.ACADEMIC_RESULTS),
            new DagSlot("course-results", Domain.ACADEMIC_RESULTS),
            new DagSlot(TUITION_PAID, Domain.ACADEMIC_RESULTS),
            new DagSlot(TUITION_DUE, Domain.ACADEMIC_RESULTS),
            new DagSlot("rooms", Domain.FACILITIES),
            new DagSlot("room-usage", Domain.FACILITIES),
            new DagSlot("room-locks", Domain.FACILITIES),
            new DagSlot("room-lock-details", Domain.FACILITIES));

    private static final List<Entry> ENTRIES;
    private static final Map<String, Entry> BY_RESOURCE;
    private static final Map<String, ResourceSpec> BY_TARGET;
    private static final List<String> HISTORY_NAMES;
    private static final Map<String, List<String>> DIRECT_CHILDREN;

    static {
        Map<String, JsonNode> profiles = loadProfiles();
        Map<String, ResourceSpec> specsByResource = loadMappingSpecs();
        Map<String, ResourceSpec> byTarget = new LinkedHashMap<>(specsByResource.size());
        for (ResourceSpec spec : specsByResource.values()) {
            if (spec.aggregationInput()) continue;
            if (byTarget.put(spec.target(), spec) != null) {
                throw new IllegalStateException("Duplicate CT-26 target table: " + spec.target());
            }
        }

        Map<String, Integer> orderByResource = new LinkedHashMap<>(DAG_LAYOUT.size());
        for (int i = 0; i < DAG_LAYOUT.size(); i++) {
            orderByResource.put(DAG_LAYOUT.get(i).resource(), i + 1);
        }

        List<Entry> list = new ArrayList<>(DAG_LAYOUT.size());
        for (int i = 0; i < DAG_LAYOUT.size(); i++) {
            DagSlot slot = DAG_LAYOUT.get(i);
            ResourceSpec spec = specsByResource.get(slot.resource());
            if (spec == null) {
                throw new IllegalStateException("Missing foundation-resources.json mapping for " + slot.resource());
            }
            Set<String> parentSet = new LinkedHashSet<>();
            for (Field field : spec.fields()) {
                if (field.parent() != null) {
                    ResourceSpec parentSpec = byTarget.get(field.parent());
                    if (parentSpec == null) {
                        throw new IllegalStateException("Unknown parent table: " + field.parent());
                    }
                    parentSet.add(parentSpec.resource());
                }
            }
            List<String> parents = new ArrayList<>(parentSet);
            parents.sort(Comparator.comparingInt(name -> orderByResource.getOrDefault(name, Integer.MAX_VALUE)));
            list.add(build(i + 1, slot.resource(), slot.domain(), spec, parents, profiles));
        }

        if (list.size() != TOTAL_RESOURCES) {
            throw new IllegalStateException("Sync resource registry must contain exactly " + TOTAL_RESOURCES + " entries");
        }
        Map<String, Entry> byName = new LinkedHashMap<>();
        Map<String, List<String>> children = new LinkedHashMap<>();
        for (Entry entry : list) {
            if (byName.put(entry.resource(), entry) != null) {
                throw new IllegalStateException("Duplicate sync resource: " + entry.resource());
            }
            children.put(entry.resource(), new ArrayList<>());
        }
        for (Entry entry : list) {
            for (String parent : entry.parents()) {
                Entry parentEntry = byName.get(parent);
                if (parentEntry == null || parentEntry.dagOrder() >= entry.dagOrder()) {
                    throw new IllegalStateException("Invalid DAG parent order: " + parent + " -> " + entry.resource());
                }
                children.get(parent).add(entry.resource());
            }
        }
        Map<String, List<String>> frozenChildren = new LinkedHashMap<>();
        children.forEach((k, v) -> frozenChildren.put(k, List.copyOf(v)));

        ENTRIES = List.copyOf(list);
        BY_RESOURCE = Collections.unmodifiableMap(byName);
        BY_TARGET = Collections.unmodifiableMap(byTarget);
        var history = new ArrayList<>(byName.keySet());
        history.add(RETIRED_INTERNAL_MAJORS);
        HISTORY_NAMES = List.copyOf(history);
        DIRECT_CHILDREN = Collections.unmodifiableMap(frozenChildren);
    }

    private SyncResourceRegistry() {}

    public static List<Entry> all() {
        return ENTRIES;
    }

    public static Set<String> allResourceNames() {
        return BY_RESOURCE.keySet();
    }

    public static ResourceSpec spec(String resource) {
        Entry found = resource == null ? null : BY_RESOURCE.get(resource);
        if (found == null) {
            throw new IllegalArgumentException("Unknown CT-26 resource: " + resource);
        }
        return found.spec();
    }

    static ResourceSpec byTargetTable(String targetTable) {
        ResourceSpec found = targetTable == null ? null : BY_TARGET.get(targetTable);
        if (found == null) {
            throw new IllegalArgumentException("Unknown CT-26 target table: " + targetTable);
        }
        return found;
    }

    static void identifier(String value) {
        if (value == null || !value.matches("[A-Za-z_][A-Za-z_0-9]*")) {
            throw new IllegalArgumentException("Invalid mapping identifier");
        }
    }

    record HistoricalResource(int dagOrder, Domain domain) {}

    static HistoricalResource historicalResource(String resource) {
        if (RETIRED_INTERNAL_MAJORS.equals(resource)) {
            return new HistoricalResource(8, Domain.CATALOG_ORG);
        }
        var current = entry(resource);
        return new HistoricalResource(current.dagOrder(), current.domain());
    }

    static List<String> historyNames() {
        return HISTORY_NAMES;
    }

    public static boolean contains(String resource) {
        return resource != null && BY_RESOURCE.containsKey(resource);
    }

    public static Entry entry(String resource) {
        Entry found = resource == null ? null : BY_RESOURCE.get(resource);
        if (found == null) {
            throw SyncErrors.validation("Mã tài nguyên đồng bộ không hợp lệ: " + resource);
        }
        return found;
    }

    public static List<String> resolveScope(Scope scope, List<String> requestedResources) {
        if (scope == null) {
            throw SyncErrors.validation("Chế độ kích hoạt đồng bộ (scope) là bắt buộc.");
        }
        if (scope == Scope.ALL) {
            if (requestedResources != null && !requestedResources.isEmpty()) {
                throw SyncErrors.validation("Chế độ ALL không chấp nhận danh sách tài nguyên riêng.");
            }
            return ENTRIES.stream().map(Entry::resource).toList();
        }
        if (requestedResources == null || requestedResources.isEmpty()) {
            throw SyncErrors.validation("Chế độ CUSTOM yêu cầu chọn ít nhất 1 tài nguyên.");
        }
        if (requestedResources.size() > TOTAL_RESOURCES) {
            throw SyncErrors.validation("Danh sách tài nguyên vượt quá giới hạn " + TOTAL_RESOURCES + " tài nguyên.");
        }
        Set<String> unique = new LinkedHashSet<>();
        for (String resource : requestedResources) {
            if (resource == null || !BY_RESOURCE.containsKey(resource)) {
                throw SyncErrors.validation("Tài nguyên không thuộc danh mục " + TOTAL_RESOURCES + " tài nguyên chuẩn.");
            }
            if (!unique.add(resource)) {
                throw SyncErrors.validation("Danh sách tài nguyên không được trùng lặp: " + resource);
            }
        }
        if (unique.stream().anyMatch(SyncResourceRegistry::isTuition)
                && !unique.containsAll(TUITION_PAIR)) {
            throw SyncErrors.validation("Học phí phải nộp và thực nộp phải đồng bộ cùng nhau; chọn cả hai tài nguyên.");
        }
        return sortByDagOrder(unique);
    }

    public static List<String> sortByDagOrder(Collection<String> resources) {
        if (resources == null || resources.isEmpty()) {
            return List.of();
        }
        Set<String> unique = new LinkedHashSet<>();
        for (String resource : resources) {
            entry(resource);
            unique.add(resource);
        }
        List<String> sorted = new ArrayList<>(unique);
        sorted.sort(Comparator.comparingInt(name -> BY_RESOURCE.get(name).dagOrder()));
        return List.copyOf(sorted);
    }

    /** Returns ALL transitive DAG ancestors of {@code resources} that are NOT themselves in {@code resources}. */
    public static Set<String> transitiveExternalAncestors(Collection<String> resources) {
        Set<String> included = new LinkedHashSet<>(resources);
        Set<String> ancestors = transitiveAncestors(resources);
        ancestors.removeAll(included);
        return Collections.unmodifiableSet(new LinkedHashSet<>(sortByDagOrder(ancestors)));
    }

    /** Returns ALL transitive DAG ancestors of {@code resources} (excluding nodes only present as roots). */
    public static Set<String> transitiveAncestors(Collection<String> resources) {
        Set<String> visited = new LinkedHashSet<>();
        var queue = new ArrayDeque<String>();
        for (String resource : resources) {
            for (String parent : entry(resource).parents()) {
                if (visited.add(parent)) {
                    queue.add(parent);
                }
            }
        }
        while (!queue.isEmpty()) {
            String current = queue.poll();
            for (String parent : entry(current).parents()) {
                if (visited.add(parent)) {
                    queue.add(parent);
                }
            }
        }
        return visited;
    }

    /** Returns all transitive descendants of {@code failedResource} that belong to {@code groupResources}. */
    public static Set<String> transitiveDescendantsInGroup(String failedResource, Collection<String> groupResources) {
        entry(failedResource);
        Set<String> groupSet = Set.copyOf(groupResources);
        Set<String> visited = new LinkedHashSet<>();
        var queue = new ArrayDeque<String>();
        queue.add(failedResource);
        while (!queue.isEmpty()) {
            String current = queue.poll();
            for (String child : DIRECT_CHILDREN.getOrDefault(current, List.of())) {
                if (visited.add(child)) {
                    queue.add(child);
                }
            }
        }
        visited.retainAll(groupSet);
        return Collections.unmodifiableSet(new LinkedHashSet<>(sortByDagOrder(visited)));
    }

    public static String toCanonicalJson(List<String> orderedResources) {
        List<String> canonical = sortByDagOrder(orderedResources);
        try {
            return JSON.writeValueAsString(canonical);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Cannot serialize canonical sync resources", e);
        }
    }

    public static List<String> parseCanonicalJson(String rawJson) {
        if (rawJson == null || rawJson.isBlank()) {
            return List.of();
        }
        try {
            JsonNode tree = JSON.readTree(rawJson);
            if (!tree.isArray()) {
                throw new IllegalStateException("Stored tai_nguyen_yeu_cau_json is not a JSON array");
            }
            List<String> result = new ArrayList<>();
            for (JsonNode node : tree) {
                String value = node.textValue();
                if (value == null || !HISTORY_NAMES.contains(value)) {
                    throw new IllegalStateException("Stored tai_nguyen_yeu_cau_json contains invalid resource");
                }
                result.add(value);
            }
            return List.copyOf(result);
        } catch (IOException e) {
            throw new IllegalStateException("Cannot parse stored tai_nguyen_yeu_cau_json", e);
        }
    }

    private static Entry build(
            int dagOrder,
            String resource,
            Domain domain,
            ResourceSpec spec,
            List<String> parents,
            Map<String, JsonNode> profiles) {
        JsonNode row = profiles.get(resource);
        if (row == null) {
            throw new IllegalStateException("Missing pinned ct26-resources.json profile for " + resource);
        }
        String url = row.path("url").asText();
        JsonNode profile = row.path("profile");
        int defaultLimit = profile.path("defaultLimit").asInt();
        int maxLimit = profile.path("maxLimit").asInt();
        long maxRows = profile.path("maxRows").asLong();
        long maxBytes = profile.path("maxBytes").asLong();
        long deadlineSeconds = profile.path("deadlineSeconds").asLong();
        if (url.isBlank() || defaultLimit < 1 || maxLimit < defaultLimit
                || maxRows < 1 || maxBytes < 1 || deadlineSeconds < 1) {
            throw new IllegalStateException("Invalid pinned ct26-resources.json profile for " + resource);
        }
        return new Entry(dagOrder, resource, domain, url, spec.target(), List.copyOf(parents), spec,
                defaultLimit, maxLimit, maxRows, maxBytes, deadlineSeconds);
    }

    private static Map<String, ResourceSpec> loadMappingSpecs() {
        try (var in = SyncResourceRegistry.class.getResourceAsStream("/contracts/foundation-resources.json")) {
            if (in == null) {
                throw new IllegalStateException("Missing /contracts/foundation-resources.json");
            }
            var rows = List.of(JSON.readValue(in, ResourceSpec[].class));
            if (rows.size() != TOTAL_RESOURCES
                    || rows.stream().map(ResourceSpec::resource).distinct().count() != TOTAL_RESOURCES) {
                throw new IllegalStateException("Invalid CT-26 mapping inventory");
            }
            Map<String, ResourceSpec> map = new LinkedHashMap<>(rows.size());
            for (ResourceSpec spec : rows) {
                identifier(spec.table());
                identifier(spec.target());
                for (Field field : spec.fields()) {
                    identifier(field.sql());
                    identifier(field.target());
                    if (field.raw() != null) {
                        identifier(field.raw());
                    }
                    if (field.parent() != null) {
                        identifier(field.parent());
                    }
                }
                map.put(spec.resource(), spec);
            }
            return map;
        } catch (IOException e) {
            throw new IllegalStateException("Pinned mapping unavailable", e);
        }
    }

    private static Map<String, JsonNode> loadProfiles() {
        try (var in = SyncResourceRegistry.class.getResourceAsStream("/contracts/ct26-resources.json")) {
            if (in == null) {
                throw new IllegalStateException("Missing /contracts/ct26-resources.json");
            }
            Map<String, JsonNode> map = new LinkedHashMap<>();
            for (JsonNode row : JSON.readTree(in)) {
                String resource = row.path("resource").asText();
                if (map.put(resource, row) != null) {
                    throw new IllegalStateException("Duplicate CT-26 profile: " + resource);
                }
            }
            return map;
        } catch (IOException e) {
            throw new IllegalStateException("Pinned ct26-resources.json unavailable", e);
        }
    }
}
