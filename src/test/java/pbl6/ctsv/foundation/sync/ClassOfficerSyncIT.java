package pbl6.ctsv.foundation.sync;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.sql.SQLException;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static pbl6.ctsv.foundation.sync.SyncTargetTestSupport.applyFull;
import static pbl6.ctsv.foundation.sync.SyncTargetTestSupport.applyIncremental;
import static pbl6.ctsv.foundation.sync.SyncTargetTestSupport.assertTimestampsEqual;
import static pbl6.ctsv.foundation.sync.SyncTargetTestSupport.backdateSyncTimestamps;
import static pbl6.ctsv.foundation.sync.SyncTargetTestSupport.deleteItem;
import static pbl6.ctsv.foundation.sync.SyncTargetTestSupport.emptyData;
import static pbl6.ctsv.foundation.sync.SyncTargetTestSupport.localId;
import static pbl6.ctsv.foundation.sync.SyncTargetTestSupport.readSyncTimestamp;
import static pbl6.ctsv.foundation.sync.SyncTargetTestSupport.upsertItem;

class ClassOfficerSyncIT {
    private static final ObjectMapper JSON = new ObjectMapper();

    @Test
    void fullReplacementAndPagedKeyExchangePreserveIdentityAndRollbackConflicts() throws Exception {
        var ds = SyncTargetTestDatabase.ensureLatestSchema();
        var jdbc = new JdbcTemplate(ds);
        var store = new DurableSyncStore(ds, SyncTargetTestDatabase.DATABASE_NAME, "DEV2022");
        var fixture = SyncReadFixture.create(jdbc, Set.of("classes", "plans", "students"));
        long sourceId = fixture.sourceId();
        UUID epoch = fixture.epoch();
        jdbc.update("INSERT dbo.hoc_ky(he_thong_nguon_id,ma_dinh_danh_ben_ngoai,ma) VALUES (?,N'2001',?)",
                sourceId, "TERM-" + sourceId);
        jdbc.update("INSERT dbo.lop_sinh_hoat(he_thong_nguon_id,ma_dinh_danh_ben_ngoai,ma) VALUES (?,N'2501',?)",
                sourceId, "CLASS-" + sourceId);
        jdbc.update("""
                INSERT dbo.sinh_vien(he_thong_nguon_id,ma_dinh_danh_ben_ngoai,mssv)
                VALUES (?,N'5001',?), (?,N'5002',?)
                """, sourceId, "A-" + sourceId, sourceId, "B-" + sourceId);
        long sv1Local = localId(jdbc, "sinh_vien", sourceId, "5001");
        long sv2Local = localId(jdbc, "sinh_vien", sourceId, "5002");
        var officer = emptyData("class-officers")
                .put("class_source_id", "2501").put("plan_source_id", "2001")
                .put("student_source_id", "5001").put("position_code", "LT");
        var replacement = officer.deepCopy().put("student_source_id", "5002");
        applyFull(store, sourceId, "class-officers", epoch, 15L, upsertItem(5101L, null, replacement));
        long officerLocal = localId(jdbc, "phan_cong_lop", sourceId, "5101");

        // A full recovery can observe a replacement ID before the missing ID is reconciled.
        applyFull(store, sourceId, "class-officers", epoch, 16L,
                upsertItem(5102L, null, replacement), upsertItem(5103L, null, officer));
        assertThat(jdbc.queryForObject("""
                SELECT dang_hien_dien FROM dbo.dong_bo_hien_dien
                WHERE he_thong_nguon_id=? AND tai_nguyen='class-officers' AND source_id=5101
                """, Boolean.class, sourceId)).isFalse();
        long second = localId(jdbc, "phan_cong_lop", sourceId, "5102");
        long third = localId(jdbc, "phan_cong_lop", sourceId, "5103");
        assertOfficerKeyExchangeAcrossPages(store, jdbc, sourceId, epoch, second, third, officer, replacement);
        assertThat(jdbc.queryForObject("SELECT sinh_vien_id FROM dbo.phan_cong_lop WHERE id=?", Long.class, second))
                .isEqualTo(sv1Local);
        assertThat(jdbc.queryForObject("SELECT sinh_vien_id FROM dbo.phan_cong_lop WHERE id=?", Long.class, third))
                .isEqualTo(sv2Local);
        var unchanged = backdateSyncTimestamps(jdbc, "phan_cong_lop", third);
        applyIncremental(store, sourceId, "class-officers", epoch, 17L, 18L,
                deleteItem(5102L, 18L), upsertItem(5103L, 18L, replacement));
        assertTimestampsEqual(jdbc, "phan_cong_lop", third, unchanged);
        assertThat(jdbc.queryForObject("SELECT dang_hien_dien_nguon FROM dbo.phan_cong_lop WHERE id=?", Boolean.class, second))
                .isFalse();
        assertThat(jdbc.queryForObject("SELECT dang_hien_dien_nguon FROM dbo.phan_cong_lop WHERE id=?", Boolean.class, officerLocal))
                .isFalse();
    }

    private static void assertOfficerKeyExchangeAcrossPages(
            DurableSyncStore store, JdbcTemplate jdbc, long source, UUID epoch, long second, long third,
            ObjectNode officer, ObjectNode replacement) throws Exception {
        var target = new JdbcFoundationTarget("class-officers");
        ObjectNode first = JSON.createObjectNode().put("mode", "incremental")
                .put("source_epoch", epoch.toString()).put("export_id", UUID.randomUUID().toString())
                .put("from_version", "16").put("to_version", "17")
                .put("as_of", "2026-11-12T00:00:00Z").put("next_cursor", "p2");
        first.putArray("items").add(upsertItem(5102L, 17L, officer));
        var last = first.deepCopy().putNull("next_cursor");
        last.putArray("items").add(upsertItem(5103L, 17L, replacement));
        var invalid = last.deepCopy();
        invalid.putArray("items").add(upsertItem(5103L, 17L, officer));
        var beforeSecond = readSyncTimestamp(jdbc, "phan_cong_lop", second);
        var beforeThird = readSyncTimestamp(jdbc, "phan_cong_lop", third);
        try (var lease = store.acquire(source, target.resource())) {
            var run = store.beginRun(lease, first);
            assertThat(store.page(lease, run, 1, null, first, target).complete()).isFalse();
            assertThat(store.state(lease).dirty()).isTrue();
            assertThat(readSyncTimestamp(jdbc, "phan_cong_lop", second)).isEqualTo(beforeSecond);
            // Both IDs claiming the same key must roll back the entire attempted exchange.
            assertThatThrownBy(() -> store.page(lease, run, 2, "p2", invalid, target))
                    .isInstanceOfSatisfying(SQLException.class, ex -> {
                        assertThat(ex.getCause()).isInstanceOf(com.microsoft.sqlserver.jdbc.SQLServerException.class);
                        assertThat(ex.getErrorCode()).isIn(2601, 2627);
                        assertThat(SyncErrors.classify(ex).code()).isEqualTo("NORMALIZATION_FAILED");
                    });
            assertThat(readSyncTimestamp(jdbc, "phan_cong_lop", second)).isEqualTo(beforeSecond);
            assertThat(readSyncTimestamp(jdbc, "phan_cong_lop", third)).isEqualTo(beforeThird);
            assertThat(store.checkpoint(lease).version()).isEqualTo(16L);
            assertThat(store.page(lease, run, 2, "p2", last, target).complete()).isTrue();
            assertThat(store.state(lease).dirty()).isFalse();
            assertThat(store.checkpoint(lease).version()).isEqualTo(17L);
        }
    }
}
