package pbl6.ctsv.foundation.sync;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static pbl6.ctsv.foundation.sync.SyncOrchestrationSchemaAndLifecycleIT.ctIncrementalPage;
import static pbl6.ctsv.foundation.sync.SyncOrchestrationSchemaAndLifecycleIT.ctPage;
import static pbl6.ctsv.foundation.sync.SyncTargetTestSupport.applyFull;
import static pbl6.ctsv.foundation.sync.SyncTargetTestSupport.emptyData;
import static pbl6.ctsv.foundation.sync.SyncTargetTestSupport.upsertItem;

class SyncPageIsolationIT {

    @ParameterizedTest(name = "While {0} applies a page the other transaction must wait")
    @ValueSource(strings = {"programs", "national-majors"})
    void parentAndChildCannotCrossInsideAPage(String first) throws Exception {
        var ds = SyncTargetTestDatabase.ensureLatestSchema();
        var fixture = SyncReadFixture.create(new JdbcTemplate(ds), Set.of("plans"));
        long source = fixture.sourceId();
        var epoch = fixture.epoch();
        var json = new ObjectMapper();
        var store = new DurableSyncStore(ds, SyncTargetTestDatabase.DATABASE_NAME, "DEV2022", 5000);
        applyFull(store, source, "national-majors", epoch, 10L,
                upsertItem(101, null, emptyData("national-majors").put("code", "QG-" + source)));

        // The parent delta does not touch the referenced row. Only the checkpoint should serialize the pages.
        var parentPage = json.readTree(ctIncrementalPage(epoch, 10, 11, null));
        var childPage = json.readTree(ctPage(epoch, 11, null,
                upsertItem(201, null, emptyData("programs").put("code", "CT-" + source)
                        .put("national_major_source_id", "101"))));
        boolean childFirst = first.equals("programs");
        var second = childFirst ? "national-majors" : "programs";
        var firstPage = childFirst ? childPage : parentPage;
        var secondPage = childFirst ? parentPage : childPage;
        var secondTarget = new JdbcFoundationTarget(second);
        try (var owner = store.acquire(source, first);
             var contender = store.acquire(source, second)) {
            var firstRun = store.beginRun(owner, firstPage);
            var secondRun = store.beginRun(contender, secondPage);
            var previous = store.checkpoint(contender);
            var sqlError = new AtomicInteger();
            try (var cmd = contender.connection.createStatement()) {
                cmd.execute("SET LOCK_TIMEOUT 500");
            }
            var overlapping = new DurableSyncStore(ds, SyncTargetTestDatabase.DATABASE_NAME, "DEV2022", 5000) {
                @Override
                protected void fault(String point, Connection connection) throws Exception {
                    if (!"page.afterApply".equals(point)) {
                        return;
                    }
                    try {
                        store.page(contender, secondRun, 1, null, secondPage, secondTarget);
                    } catch (SQLException conflict) {
                        if (conflict.getErrorCode() != 1222) {
                            throw conflict;
                        }
                        sqlError.set(conflict.getErrorCode());
                    }
                }
            };
            assertThat(overlapping.page(owner, firstRun, 1, null, firstPage, new JdbcFoundationTarget(first))
                    .complete()).isTrue();
            assertThat(sqlError.get()).as("SQL Server lock timeout inside the first page").isEqualTo(1222);
            assertThat(store.checkpoint(contender)).isEqualTo(previous);
            assertThat(store.page(contender, secondRun, 1, null, secondPage, secondTarget).complete()).isTrue();
            var expected = new DurableSyncStore.Checkpoint(epoch, 11);
            assertThat(store.checkpoint(owner)).isEqualTo(expected);
            assertThat(store.checkpoint(contender)).isEqualTo(expected);
        }
    }
}
