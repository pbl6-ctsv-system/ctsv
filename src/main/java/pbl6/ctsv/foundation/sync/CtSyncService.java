package pbl6.ctsv.foundation.sync;

import com.fasterxml.jackson.databind.JsonNode;
import java.sql.SQLException;
import java.sql.SQLIntegrityConstraintViolationException;
import java.util.LinkedHashMap;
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
    private TuitionFullPairSync tuition;

    static CtSyncService tuition(DurableSyncStore store, java.net.URI base, String key, long source) {
        var service=new CtSyncService(store,null,null,source,0,0);
        service.tuition=new TuitionFullPairSync(store,base,key,source);
        return service;
    }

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
        return syncInternal(null, null, null);
    }

    DurableSyncStore.Outcome sync(BaselineApproval approval) {
        return syncInternal(null, null, java.util.Objects.requireNonNull(approval));
    }

    private static Runnable getGuard(DurableSyncStore.Lease lease) {
        return () -> {
            try {
                lease.beforeHttp();
            } catch (SQLException e) {
                throw new IllegalStateException("Target database unavailable", e);
            }
        };
    }

    BaselineApproval preview() throws SQLException {
        if (!"units".equals(target.resource())) throw new IllegalArgumentException("Expected units resource");
        try (var lease = store.acquire(source, target.resource())) {
            var state = store.state(lease);
            Runnable beforeGet = getGuard(lease);
            JsonNode page = client.firstPage(null, null, beforeGet);
            UUID exportId = CtHttpClient.parseUuidOrNull(page.path("export_id").textValue());
            UUID epoch = CtHttpClient.parseUuidOrNull(page.path("source_epoch").textValue());
            boolean multi = !page.path("next_cursor").isNull();
            try {
                var schema = CtSchema.forResource(target.resource());
                var identities = new LinkedHashMap<String, String>();
                var anchor = DurableSyncStore.anchor(page);
                long last = 0;
                while (true) {
                    schema.validate(page);
                    if (!"full".equals(page.path("mode").asText()) || !anchor.equals(DurableSyncStore.anchor(page))) {
                        throw new IllegalArgumentException("Unexpected baseline export");
                    }
                    DurableSyncStore.checkVersion(state.checkpoint(), epoch, CtSchema.number(page.path("to_version")));
                    checkBounds(page, identities.size());
                    for (var item : page.path("items")) {
                        long id = CtSchema.number(item.path("source_id"));
                        if (id <= last) throw new IllegalArgumentException("Unexpected identity order");
                        last = id;
                        identities.put(Long.toString(id), item.path("data").path("unit_code").textValue());
                    }
                    if (page.path("next_cursor").isNull()) break;
                    page = client.next(page.path("next_cursor").textValue(), beforeGet);
                }
                return new BaselineApproval(source, state, epoch, identities,
                        BaselineApproval.mappings(lease.connection, source), null, null, null);
            } finally {
                if (multi && exportId != null && epoch != null) client.completeBestEffort(exportId, epoch);
            }
        }
    }

    private long checkBounds(JsonNode page, long count) {
        int size = page.path("items").size();
        if (size > pageSize || (size == 0 && !page.path("next_cursor").isNull())) {
            throw new IllegalArgumentException("Invalid source page size");
        }
        if (size + count > maxRows) throw new IllegalArgumentException("Source row bound exceeded");
        return size + count;
    }

    public DurableSyncStore.Outcome syncInGroup(UUID groupId, Consumer<UUID> onRunStarted) {
        if (groupId == null) {
            throw new IllegalArgumentException("groupId is required for group-owned sync");
        }
        return syncInternal(groupId, onRunStarted, null);
    }

    private DurableSyncStore.Outcome syncInternal(
            UUID groupId, Consumer<UUID> onRunStarted, BaselineApproval approval) {
        if(tuition!=null) {
            if(approval!=null) throw new IllegalArgumentException("Units approval cannot authorize tuition reconciliation");
            return tuition.sync(groupId,onRunStarted);
        }
        boolean inGroup = groupId != null;
        try (var lease = inGroup
                ? store.acquireInGroup(source, target.resource(), groupId)
                : store.acquire(source, target.resource())) {
            Runnable beforeGet = getGuard(lease);
            boolean forceFull = approval != null;
            int expired = 0;
            int recovery = 0;
            var firstPageAttempts = new java.util.concurrent.atomic.AtomicInteger();
            for (int attempt = 0; attempt < 3; attempt++) {
                String attemptedMode = "unknown";
                UUID run = null;
                UUID activeExportId = null;
                UUID activeEpoch = null;
                boolean multiPage = false;
                try {
                    // A retry can observe a dirty bootstrap committed on an earlier page.
                    // Until this read succeeds the audit must not claim a particular HTTP mode.
                    var state = store.state(lease);
                    var checkpoint = state.checkpoint();
                    boolean full = forceFull || checkpoint == null;
                    String mode = full ? "full" : "incremental";
                    attemptedMode = mode;
                    JsonNode page = client.firstPage(full ? null : checkpoint, code -> {
                        store.recordPreRunFailure(lease, groupId, SyncErrors.classifyCode(code, null),
                                mode, firstPageAttempts.incrementAndGet(), true);
                    }, beforeGet);
                    activeExportId = CtHttpClient.parseUuidOrNull(page.path("export_id").textValue());
                    activeEpoch = CtHttpClient.parseUuidOrNull(page.path("source_epoch").textValue());
                    multiPage = !page.path("next_cursor").isNull();

                    if (!page.path("mode").asText().equals(mode)) {
                        throw new IllegalArgumentException("Unexpected sync mode");
                    }
                    if (approval == null && state.incompleteEpoch() != null) {
                        throw new IllegalStateException("BASELINE_CONFIRMATION_REQUIRED");
                    }
                    if (approval == null && checkpoint == null
                            && (state.dirty() || target.hasMappings(lease.connection, source))) {
                        if (!state.dirty() || state.bootstrapSourceEpoch() == null) {
                            throw new IllegalStateException("BASELINE_CONFIRMATION_REQUIRED");
                        }
                        if (activeEpoch == null || !activeEpoch.equals(state.bootstrapSourceEpoch())) {
                            throw new IllegalStateException("SOURCE_EPOCH_CHANGED");
                        }
                    }
                    run = approval != null ? store.beginRun(lease, page, null, approval)
                            : groupId == null
                            ? store.beginRun(lease, page)
                            : store.beginRun(lease, page, groupId);
                    if (onRunStarted != null) {
                        onRunStarted.accept(run);
                    }
                    int pageNo = 0;
                    long count = 0;
                    String usedCursor = null;
                    while (true) {
                        count = checkBounds(page, count);
                        var result = store.page(lease, run, ++pageNo, usedCursor, page, target);
                        if (result.complete()) {
                            cleanupBestEffort(lease, run);
                            if (multiPage && activeExportId != null && activeEpoch != null) {
                                // Never call lease.beforeHttp() here: checkpoint is already durably committed.
                                client.completeBestEffort(activeExportId, activeEpoch);
                            }
                            return result;
                        }
                        usedCursor = page.path("next_cursor").textValue();
                        page = client.next(usedCursor, beforeGet);
                    }
                } catch (SyncErrors.AttemptFailure rejected) {
                    throw rejected;
                } catch (Exception e) {
                    boolean exportExpired = e instanceof CtHttpClient.RemoteFailure rf
                            && "EXPORT_EXPIRED".equals(rf.code);
                    boolean willRetryExpired = exportExpired && expired < 1;
                    boolean willRetryFull = e instanceof CtHttpClient.RemoteFailure rf
                            && "FULL_SYNC_REQUIRED".equals(rf.code)
                            && "incremental".equals(attemptedMode) && recovery < 1;

                    SyncErrors.Classified classified = SyncErrors.classify(e);
                    try {
                        if (run != null) {
                            store.fail(lease, run, groupId, classified.code(), classified.detail());
                            cleanupBestEffort(lease, run);
                        } else {
                            store.recordPreRunFailure(lease, groupId, classified, attemptedMode,
                                    firstPageAttempts.incrementAndGet(), willRetryExpired || willRetryFull);
                        }
                    } finally {
                        if (!exportExpired && multiPage && activeExportId != null && activeEpoch != null) {
                            client.completeBestEffort(activeExportId, activeEpoch);
                        }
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
                    if (groupId != null && run == null) {
                        throw new SyncErrors.AttemptFailure(classified.code(), e);
                    }
                    if (e instanceof RuntimeException r) {
                        throw r;
                    }
                    // SQL Server includes the duplicate key in its message. Never pass that cause to a runner.
                    Throwable cause = e instanceof SQLIntegrityConstraintViolationException conflict
                            ? new SQLIntegrityConstraintViolationException(classified.code(),
                                    conflict.getSQLState(), conflict.getErrorCode())
                            : e;
                    throw new IllegalStateException("CT consumer failed; checkpoint preserved", cause);
                }
            }
            throw new IllegalStateException("Bounded recovery exhausted");
        } catch (SQLException e) {
            throw new IllegalStateException("Target database unavailable", e);
        }
    }

    private void cleanupBestEffort(DurableSyncStore.Lease lease, UUID run) {
        try {
            store.cleanupOwned(lease, run);
        } catch (Exception ignored) {
            // Terminal checkpoint/failure is already durable; leftover staging rows are inert.
        }
    }
}
