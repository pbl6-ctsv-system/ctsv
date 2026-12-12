package pbl6.ctsv.foundation.sync;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.sql.ResultSet;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;

/** Apply synthetic CT pages via the production store and inspect their mapped rows. */
final class SyncTargetTestSupport {
    private static final ObjectMapper JSON = new ObjectMapper();

    private SyncTargetTestSupport() {}

    static void applyFull(
            DurableSyncStore store, long sourceId, String resource, UUID epoch, long version, JsonNode... items)
            throws Exception {
        applyWithTarget(store, sourceId, new JdbcFoundationTarget(resource), epoch, null, version, items);
    }

    static void applyIncremental(
            DurableSyncStore store, long sourceId, String resource, UUID epoch, long fromVersion, long toVersion,
            JsonNode... items) throws Exception {
        applyWithTarget(store, sourceId, new JdbcFoundationTarget(resource), epoch, fromVersion, toVersion, items);
    }

    static void applyIncrementalWithTarget(
            DurableSyncStore store, long sourceId, SyncTarget target, UUID epoch, long fromVersion, long toVersion,
            JsonNode... items) throws Exception {
        applyWithTarget(store, sourceId, target, epoch, fromVersion, toVersion, items);
    }

    private static void applyWithTarget(
            DurableSyncStore store, long sourceId, SyncTarget target, UUID epoch, Long fromVersion, long toVersion,
            JsonNode... items) throws Exception {
        ObjectNode page = JSON.createObjectNode()
                .put("mode", fromVersion == null ? "full" : "incremental")
                .put("source_epoch", epoch.toString())
                .put("export_id", UUID.randomUUID().toString());
        if (fromVersion == null) {
            page.putNull("from_version");
        } else {
            page.put("from_version", Long.toString(fromVersion));
        }
        page.put("to_version", Long.toString(toVersion))
                .put("as_of", "2026-11-12T00:00:00Z")
                .putNull("next_cursor");
        page.set("items", JSON.valueToTree(items));

        try (var lease = store.acquire(sourceId, target.resource())) {
            UUID run = store.beginRun(lease, page);
            var outcome = store.page(lease, run, 1, null, page, target);
            assertThat(outcome.complete()).isTrue();
        }
    }

    static ObjectNode emptyData(String resource) {
        ObjectNode node = JSON.createObjectNode();
        for (var field : FoundationResourceCatalog.resource(resource).fields()) {
            if (!"source_id".equals(field.json())) {
                node.putNull(field.json());
            }
        }
        return node;
    }

    static ObjectNode upsertItem(long sourceId, Long changeVersion, ObjectNode data) {
        ObjectNode item = JSON.createObjectNode()
                .put("source_id", Long.toString(sourceId))
                .put("operation", "upsert");
        if (changeVersion == null) {
            item.putNull("change_version");
        } else {
            item.put("change_version", Long.toString(changeVersion));
        }
        item.set("data", data);
        return item;
    }

    static ObjectNode deleteItem(long sourceId, long changeVersion) {
        return JSON.createObjectNode()
                .put("source_id", Long.toString(sourceId))
                .put("operation", "delete")
                .put("change_version", Long.toString(changeVersion))
                .putNull("data");
    }

    static long localId(JdbcTemplate jdbc, String table, long sourceId, String externalId) {
        return Objects.requireNonNull(jdbc.queryForObject(
                "SELECT id FROM dbo.[" + table + "] WHERE he_thong_nguon_id = ? AND ma_dinh_danh_ben_ngoai = ?",
                Long.class,
                sourceId, externalId));
    }

    static OffsetDateTime backdateSyncTimestamps(JdbcTemplate jdbc, String table, long id) {
        jdbc.update(
                "DECLARE @ts datetimeoffset(7) = DATEADD(day, -1, TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00'));"
                        + " UPDATE dbo.[" + table + "] SET thoi_diem_dong_bo = @ts, thoi_diem_cap_nhat = @ts WHERE id = ?",
                id);
        return readSyncTimestamp(jdbc, table, id);
    }

    static OffsetDateTime readSyncTimestamp(JdbcTemplate jdbc, String table, long id) {
        return jdbc.queryForObject(
                "SELECT thoi_diem_dong_bo FROM dbo.[" + table + "] WHERE id = ?",
                (ResultSet rs, int rowNum) -> rs.getObject(1, OffsetDateTime.class),
                id);
    }

    static void assertTimestampsEqual(
            JdbcTemplate jdbc, String table, long id, OffsetDateTime expected) {
        Map<String, OffsetDateTime> pair = jdbc.queryForObject(
                "SELECT thoi_diem_dong_bo, thoi_diem_cap_nhat FROM dbo.[" + table + "] WHERE id = ?",
                (rs, rowNum) -> Map.of(
                        "sync", rs.getObject(1, OffsetDateTime.class),
                        "updated", rs.getObject(2, OffsetDateTime.class)),
                id);
        assertThat(pair.get("sync").isEqual(expected)).as(table + ".thoi_diem_dong_bo").isTrue();
        assertThat(pair.get("updated").isEqual(expected)).as(table + ".thoi_diem_cap_nhat").isTrue();
    }
}
