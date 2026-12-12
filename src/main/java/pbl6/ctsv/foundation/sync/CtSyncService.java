package pbl6.ctsv.foundation.sync;

import com.fasterxml.jackson.databind.JsonNode;
import java.sql.SQLException;
import java.util.UUID;
import java.util.function.Consumer;

/** Resource-independent full bootstrap, incremental, bounded recovery; HTTP never inside a target TX. */
public final class CtSyncService {

    private final DurableSyncStore store;
    private final CtHttpClient client;
    private final SyncTarget target;
    private final long source;
    private final long maxRows;
    private final int pageSize;

    public CtSyncService(
            DurableSyncStore store,
            CtHttpClient client,
            SyncTarget target,
            long source,
            int pageSize,
            long maxRows) {
        this.store = store;
        this.client = client;
        this.target = target;
        this.source = source;
        this.pageSize = pageSize;
        this.maxRows = maxRows;
    }

    public DurableSyncStore.Outcome sync() {
        return syncInternal(false, null, null);
    }

    public DurableSyncStore.Outcome syncInGroup(UUID groupId, Consumer<UUID> onRunStarted) {
        if (groupId == null) {
            throw new IllegalArgumentException("groupId is required for group-owned sync");
        }
        return syncInternal(true, groupId, onRunStarted);
    }

    private DurableSyncStore.Outcome syncInternal(boolean inGroup, UUID groupId, Consumer<UUID> onRunStarted) {
        try (var lease = inGroup
                ? store.acquireInGroup(source, target.resource())
                : store.acquire(source, target.resource())) {
            boolean forceFull = false;
            int expired = 0;
            int recovery = 0;
            for (int attempt = 0; attempt < 3; attempt++) {
                // Always re-read (checkpoint, dirty, bootstrapSourceEpoch) inside every attempt so an
                // EXPORT_EXPIRED retry after committing page 1 of a first bootstrap sees dirty=true + epoch.
                DurableSyncStore.ResourceState state = readState(lease);
                DurableSyncStore.Checkpoint checkpoint = state.checkpoint();
                boolean full = forceFull || checkpoint == null;

                UUID run = null;
                UUID activeExportId = null;
                UUID activeEpoch = null;
                boolean multiPage = false;
                try {
                    lease.beforeHttp();
                    JsonNode page = full ? client.full() : client.incremental(checkpoint);
                    activeExportId = CtHttpClient.parseUuidOrNull(page.path("export_id").textValue());
                    activeEpoch = CtHttpClient.parseUuidOrNull(page.path("source_epoch").textValue());
                    multiPage = !page.path("next_cursor").isNull();

                    if (!page.path("mode").asText().equals(full ? "full" : "incremental")) {
                        throw new IllegalArgumentException("Unexpected sync mode");
                    }
                    if (checkpoint == null && target.hasMappings(lease.connection, source)) {
                        if (!state.dirty() || state.bootstrapSourceEpoch() == null) {
                            throw new IllegalStateException("BASELINE_CONFIRMATION_REQUIRED");
                        }
                        if (activeEpoch == null || !activeEpoch.equals(state.bootstrapSourceEpoch())) {
                            throw new IllegalStateException("SOURCE_EPOCH_CHANGED");
                        }
                    }
                    run = groupId == null
                            ? store.beginRun(lease, page)
                            : store.beginRun(lease, page, groupId);
                    if (onRunStarted != null) {
                        onRunStarted.accept(run);
                    }
                    int pageNo = 0;
                    long count = 0;
                    String usedCursor = null;
                    while (true) {
                        if (page.path("items").size() > pageSize
                                || (page.path("items").isEmpty() && !page.path("next_cursor").isNull())) {
                            throw new IllegalArgumentException("Invalid source page size");
                        }
                        count += page.path("items").size();
                        if (count > maxRows) {
                            throw new IllegalArgumentException("Source row bound exceeded");
                        }
                        var result = store.page(lease, run, ++pageNo, usedCursor, page, target);
                        if (result.complete()) {
                            if (multiPage && activeExportId != null && activeEpoch != null) {
                                // Never call lease.beforeHttp() here: checkpoint is already durably committed.
                                client.completeBestEffort(activeExportId, activeEpoch);
                            }
                            return result;
                        }
                        usedCursor = page.path("next_cursor").textValue();
                        lease.beforeHttp();
                        page = client.next(usedCursor);
                    }
                } catch (Exception e) {
                    boolean exportExpired = e instanceof CtHttpClient.RemoteFailure rf
                            && "EXPORT_EXPIRED".equals(rf.code);
                    boolean willRetryExpired = exportExpired && expired < 1;
                    boolean willRetryFull = e instanceof CtHttpClient.RemoteFailure rf
                            && "FULL_SYNC_REQUIRED".equals(rf.code) && !full && recovery < 1;

                    SyncErrors.Classified classified = SyncErrors.classify(e);
                    if (run != null) {
                        if (groupId != null || lease.connection != null) {
                            store.fail(lease, run, groupId, classified.code(), classified.detail());
                        } else {
                            store.fail(lease, run);
                        }
                    } else if (!willRetryExpired && !willRetryFull && (groupId != null || lease.connection != null)) {
                        store.recordPreRunFailure(lease, groupId, classified.code(), classified.detail());
                    }

                    if (!exportExpired && multiPage && activeExportId != null && activeEpoch != null) {
                        client.completeBestEffort(activeExportId, activeEpoch);
                    }
                    if (willRetryExpired) {
                        expired++;
                        continue;
                    }
                    if (willRetryFull) {
                        recovery++;
                        forceFull = true;
                        continue;
                    }
                    if (e instanceof RuntimeException r) {
                        throw r;
                    }
                    throw new IllegalStateException("CT consumer failed; checkpoint preserved", e);
                }
            }
            throw new IllegalStateException("Bounded recovery exhausted");
        } catch (SQLException e) {
            throw new IllegalStateException("Target database unavailable", e);
        }
    }

    private DurableSyncStore.ResourceState readState(DurableSyncStore.Lease lease) throws SQLException {
        DurableSyncStore.ResourceState state = store.state(lease);
        if (state != null) {
            return state;
        }
        return new DurableSyncStore.ResourceState(store.checkpoint(lease), false, null);
    }
}
