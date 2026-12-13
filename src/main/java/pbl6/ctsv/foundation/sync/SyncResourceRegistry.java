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
 * Neutral 24-resource DAG registry and 4-domain taxonomy for SYNC-01/SYNC-05..08A.
 * Contains zero subsystem-specific (DRL/HB/SHCN/MGHP) hardcoding.
 */
public final class SyncResourceRegistry {

    public static final int TOTAL_RESOURCES = 24;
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

    public record Entry(
            int dagOrder,
            String resource,
            Domain domain,
            String sourceUrl,
            String targetTable,
            List<String> parents,
            int defaultLimit,
            int maxLimit,
            long maxRows,
            long maxBytes,
            long deadlineSeconds) {}

    private static final List<Entry> ENTRIES;
    private static final Map<String, Entry> BY_RESOURCE;
    private static final List<String> HISTORY_NAMES;
    private static final Map<String, List<String>> DIRECT_CHILDREN;

    static {
        Map<String, JsonNode> profiles = loadProfiles();
        List<Entry> list = List.of(
                build(1, "units", Domain.CATALOG_ORG, "don_vi", List.of(), profiles),
                build(2, "ethnicities", Domain.CATALOG_ORG, "dan_toc", List.of(), profiles),
                build(3, "nationalities", Domain.CATALOG_ORG, "quoc_tich", List.of(), profiles),
                build(4, "localities", Domain.CATALOG_ORG, "dia_phuong", List.of(), profiles),
                build(5, "plans", Domain.CATALOG_ORG, "hoc_ky", List.of(), profiles),
                build(6, "cohorts", Domain.CATALOG_ORG, "khoa_hoc", List.of(), profiles),
                build(7, "national-majors", Domain.CATALOG_ORG, "nganh_quoc_gia", List.of(), profiles),
                build(8, "reference-values", Domain.CATALOG_ORG, "tieu_thuc", List.of(), profiles),
                build(9, "staff", Domain.PROFILES_CLASSES, "can_bo", List.of("units"), profiles),
                build(10, "programs", Domain.PROFILES_CLASSES, "chuong_trinh_dao_tao",
                        List.of("plans", "national-majors"), profiles),
                build(11, "classes", Domain.PROFILES_CLASSES, "lop_sinh_hoat",
                        List.of("units", "cohorts", "programs"), profiles),
                build(12, "students", Domain.PROFILES_CLASSES, "sinh_vien",
                        List.of("units", "ethnicities", "nationalities", "localities",
                                "plans", "cohorts", "programs", "classes"), profiles),
                build(13, "class-advisors", Domain.PROFILES_CLASSES, "phan_cong_co_van_lop",
                        List.of("classes", "plans", "staff"), profiles),
                build(14, "class-officers", Domain.PROFILES_CLASSES, "phan_cong_lop",
                        List.of("classes", "plans", "students"), profiles),
                build(15, "class-merges", Domain.PROFILES_CLASSES, "ghep_lop_sinh_hoat",
                        List.of("plans", "classes"), profiles),
                build(16, "courses", Domain.ACADEMIC_RESULTS, "hoc_phan", List.of(), profiles),
                build(17, "curriculum-items", Domain.ACADEMIC_RESULTS, "khung_chuong_trinh",
                        List.of("courses"), profiles),
                build(18, "academic-results", Domain.ACADEMIC_RESULTS, "du_lieu_hoc_vu_dong_bo",
                        List.of("programs", "plans", "students"), profiles),
                build(19, "conduct-class-assignments", Domain.ACADEMIC_RESULTS, "phan_lop_ren_luyen",
                        List.of("plans", "classes", "students"), profiles),
                build(20, "course-results", Domain.ACADEMIC_RESULTS, "diem_ky_hoc",
                        List.of("plans", "courses", "students"), profiles),
                build(21, "rooms", Domain.FACILITIES, "phong_hoc", List.of(), profiles),
                build(22, "room-usage", Domain.FACILITIES, "lich_su_dung_phong", List.of(), profiles),
                build(23, "room-locks", Domain.FACILITIES, "khoa_phong", List.of(), profiles),
                build(24, "room-lock-details", Domain.FACILITIES, "chi_tiet_khoa_phong", List.of(), profiles));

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
            String targetTable,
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
        return new Entry(dagOrder, resource, domain, url, targetTable, List.copyOf(parents),
                defaultLimit, maxLimit, maxRows, maxBytes, deadlineSeconds);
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
