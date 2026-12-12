package pbl6.ctsv.foundation.sync;

import java.net.URI;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.LongConsumer;
import javax.sql.DataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.foundation.units.client.SisUnitsClient;
import pbl6.ctsv.foundation.units.mapper.UnitSourceMapper;
import pbl6.ctsv.foundation.units.repository.UnitSyncRepository;
import pbl6.ctsv.foundation.units.service.UnitSyncGuard;
import pbl6.ctsv.foundation.units.service.UnitSyncService;

/**
 * Neutral 26-resource DAG sync group orchestrator (100% subsystem-agnostic across DRL, HB, SHCN, MGHP).
 *
 * <p>Implements strict Tier 0 -&gt; Tier 1 -&gt; Tier 2 -&gt; Tier 3 locking, 0 ms startup/shutdown windows via
 * {@link SyncLockProtocol.GroupLease}, transitive {@code PARENT_FAILED} skipping, dirty-ancestor retry pull-in,
 * and an atomic {@link DispatchReceiptHook} seam for {@code SYNC-07} idempotency receipts.
 */
public final class SyncGroupOrchestrator implements AutoCloseable {

    private static final Logger LOG = LoggerFactory.getLogger(SyncGroupOrchestrator.class);

    public record DispatchCommand(
            long sourceId,
            SyncResourceRegistry.Scope scope,
            List<String> resources,
            String reason,
            Long actorUserId,
            UUID correlationId,
            String idempotencyKey) {}

    public record RetryCommand(
            long sourceId,
            UUID originalGroupId,
            String reason,
            Long actorUserId,
            UUID correlationId,
            String idempotencyKey) {}

    public record GroupItemView(
            int order,
            String resource,
            SyncResourceRegistry.Domain domain,
            String status,
            UUID runId,
            Long unitRunId,
            long processedRows,
            String errorCode,
            String errorDetail,
            OffsetDateTime startedAt,
            OffsetDateTime finishedAt) {}

    public record GroupSummaryCounts(
            int total,
            int succeeded,
            int failed,
            int skipped,
            int interrupted,
            int pending,
            int running) {}

    public record GroupDetail(
            UUID groupId,
            UUID parentGroupId,
            long sourceId,
            SyncResourceRegistry.Scope scope,
            String status,
            String reason,
            Long triggeredByUserId,
            OffsetDateTime createdAt,
            OffsetDateTime startedAt,
            OffsetDateTime finishedAt,
            GroupSummaryCounts summary,
            boolean retryable,
            String errorCode,
            String errorDetail,
            List<GroupItemView> items) {}

    public record ResourceExecutionResult(UUID ct26RunId, Long unitRunId, long processedRows) {}

    @FunctionalInterface
    public interface ResourceRunner {
        ResourceExecutionResult run(
                long sourceId,
                String resource,
                UUID groupId,
                Consumer<UUID> onCt26RunStarted,
                LongConsumer onUnitsRunStarted);
    }

    /** Seam for SYNC-07 to plug AuthzAdminSupport lookupReceipt / storeCompletedReceipt in the exact Dispatch TX. */
    public interface DispatchReceiptHook<T> {
        Optional<T> lookup(Connection txConn) throws SQLException;

        T storeCompleted(Connection txConn, GroupDetail detail) throws SQLException;
    }

    public record DispatchOutcome<T>(boolean replayed, T payload, GroupDetail createdGroup) {}

    private record PendingHandoff(SyncLockProtocol.GroupLease lease, AtomicBoolean claimed) {}

    private final DataSource primaryDataSource;
    private final PlatformTransactionManager transactionManager;
    private final SyncDedicatedDataSource dedicatedDataSource;
    private final SyncOrchestratorProperties properties;
    private final SyncReconciler reconciler;
    private final SyncReadinessInspector inspector;
    private final ResourceRunner resourceRunner;
    private final SyncGroupStore groupStore = new SyncGroupStore();
    private final Semaphore concurrencySlots;
    private final ExecutorService executor;
    private final ConcurrentHashMap<UUID, PendingHandoff> pendingHandoffs = new ConcurrentHashMap<>();
    private final AtomicBoolean shuttingDown = new AtomicBoolean(false);
    private final AtomicInteger threadSeq = new AtomicInteger();

    public SyncGroupOrchestrator(
            DataSource primaryDataSource,
            PlatformTransactionManager transactionManager,
            SyncDedicatedDataSource dedicatedDataSource,
            SyncOrchestratorProperties properties,
            SyncReconciler reconciler,
            SyncReadinessInspector inspector) {
        this(
                primaryDataSource,
                transactionManager,
                dedicatedDataSource,
                properties,
                reconciler,
                inspector,
                defaultResourceRunner(dedicatedDataSource, properties));
    }

    public SyncGroupOrchestrator(
            DataSource primaryDataSource,
            PlatformTransactionManager transactionManager,
            SyncDedicatedDataSource dedicatedDataSource,
            SyncOrchestratorProperties properties,
            SyncReconciler reconciler,
            SyncReadinessInspector inspector,
            ResourceRunner resourceRunner) {
        this(
                primaryDataSource,
                transactionManager,
                dedicatedDataSource,
                properties,
                reconciler,
                inspector,
                resourceRunner,
                null);
    }

    /** Package-private constructor allowing tests to supply a bounded/single-thread executor deterministically. */
    SyncGroupOrchestrator(
            DataSource primaryDataSource,
            PlatformTransactionManager transactionManager,
            SyncDedicatedDataSource dedicatedDataSource,
            SyncOrchestratorProperties properties,
            SyncReconciler reconciler,
            SyncReadinessInspector inspector,
            ResourceRunner resourceRunner,
            ExecutorService customExecutor) {
        this.primaryDataSource = Objects.requireNonNull(primaryDataSource, "primaryDataSource");
        this.transactionManager = Objects.requireNonNull(transactionManager, "transactionManager");
        this.dedicatedDataSource = Objects.requireNonNull(dedicatedDataSource, "dedicatedDataSource");
        this.properties = Objects.requireNonNull(properties, "properties");
        this.reconciler = Objects.requireNonNull(reconciler, "reconciler");
        this.inspector = Objects.requireNonNull(inspector, "inspector");
        this.resourceRunner = Objects.requireNonNull(resourceRunner, "resourceRunner");
        this.concurrencySlots = new Semaphore(properties.maxConcurrentGroups());
        this.executor = customExecutor != null
                ? customExecutor
                : Executors.newFixedThreadPool(properties.maxConcurrentGroups(), runnable -> {
                    Thread t = new Thread(runnable, "ctsv-sync-worker-" + threadSeq.incrementAndGet());
                    t.setDaemon(true);
                    return t;
                });
    }

    public static ResourceRunner defaultResourceRunner(
            SyncDedicatedDataSource dedicatedDataSource,
            SyncOrchestratorProperties properties) {
        return (sourceId, resource, groupId, onCt26RunStarted, onUnitsRunStarted) -> {
            URI baseUrl = properties.baseUrl();
            String serviceKey = properties.serviceKey();
            if (baseUrl == null || serviceKey == null || serviceKey.isBlank()) {
                throw SyncErrors.sourceNotOpen("Cấu hình kết nối nguồn Đào tạo chưa được bật.");
            }
            SyncResourceRegistry.Entry entry = SyncResourceRegistry.entry(resource);
            if (entry.isUnits()) {
                var guard = new UnitSyncGuard(
                        dedicatedDataSource.dataSource(),
                        properties.expectedDatabase(),
                        properties.expectedInstance(),
                        properties.readGateLockTimeoutMs());
                var repo = new UnitSyncRepository(new UnitSourceMapper());
                try (var client = new SisUnitsClient(baseUrl, serviceKey, properties.unitsPageSize())) {
                    var service = new UnitSyncService(guard, repo, client, sourceId, properties.unitsPageSize());
                    UnitSyncService.Result result = service.syncInGroup(onUnitsRunStarted);
                    return new ResourceExecutionResult(null, result.runId(), result.processed());
                }
            }
            var store = new DurableSyncStore(
                    dedicatedDataSource.dataSource(),
                    properties.expectedDatabase(),
                    properties.expectedInstance(),
                    properties.readGateLockTimeoutMs());
            try (var client = new CtHttpClient(baseUrl, resource, serviceKey, entry.defaultLimit())) {
                var service = new CtSyncService(
                        store, client, new JdbcFoundationTarget(resource),
                        sourceId, entry.defaultLimit(), entry.maxRows());
                DurableSyncStore.Outcome outcome = service.syncInGroup(groupId, onCt26RunStarted);
                return new ResourceExecutionResult(outcome.run(), null, outcome.processed());
            }
        };
    }

    public GroupDetail dispatch(DispatchCommand cmd) {
        return dispatchWithReceipt(cmd, null).createdGroup();
    }

    public <T> DispatchOutcome<T> dispatchWithReceipt(DispatchCommand cmd, DispatchReceiptHook<T> hook) {
        Objects.requireNonNull(cmd, "cmd");
        String reason = validateReason(cmd.reason());
        List<String> orderedResources = SyncResourceRegistry.resolveScope(cmd.scope(), cmd.resources());
        return executeDispatch(
                cmd.sourceId(), cmd.scope(), orderedResources, null,
                reason, cmd.actorUserId(), cmd.correlationId(), cmd.idempotencyKey(), hook);
    }

    public GroupDetail retryGroup(RetryCommand cmd) {
        return retryGroupWithReceipt(cmd, null).createdGroup();
    }

    public <T> DispatchOutcome<T> retryGroupWithReceipt(RetryCommand cmd, DispatchReceiptHook<T> hook) {
        Objects.requireNonNull(cmd, "cmd");
        Objects.requireNonNull(cmd.originalGroupId(), "originalGroupId");
        String reason = validateReason(cmd.reason());
        return executeDispatch(
                cmd.sourceId(), SyncResourceRegistry.Scope.CUSTOM, null, cmd.originalGroupId(),
                reason, cmd.actorUserId(), cmd.correlationId(), cmd.idempotencyKey(), hook);
    }

    public long resolveActiveAuthoritativeSourceId(Connection conn) throws SQLException {
        String sql = "SELECT id, dang_hoat_dong FROM dbo.he_thong_ngoai WHERE ma = ?";
        try (PreparedStatement s = conn.prepareStatement(sql)) {
            s.setNString(1, properties.authoritativeSourceCode());
            try (ResultSet r = s.executeQuery()) {
                if (!r.next() || !Boolean.TRUE.equals(r.getObject(2))) {
                    throw SyncErrors.sourceNotOpen("Nguồn đồng bộ Đào tạo chưa đăng ký hoặc đang tắt.");
                }
                return r.getLong(1);
            }
        }
    }

    public GroupDetail getGroupDetail(UUID groupId) {
        Objects.requireNonNull(groupId, "groupId");
        try (Connection conn = primaryDataSource.getConnection()) {
            return groupStore.readGroupDetail(conn, groupId);
        } catch (SQLException e) {
            throw SyncErrors.providerUnavailable("Không thể đọc chi tiết nhóm đồng bộ.", e);
        }
    }

    public SyncReconciler.ReconcileSummary reconcileStaleRuns(long sourceId, String trigger) {
        try {
            return reconciler.reconcileStandalone(primaryDataSource, sourceId, trigger);
        } catch (SQLException e) {
            throw SyncErrors.providerUnavailable("Không thể đối soát các lượt đồng bộ gián đoạn.", e);
        }
    }

    private <T> DispatchOutcome<T> executeDispatch(
            long sourceId,
            SyncResourceRegistry.Scope scope,
            List<String> preResolvedResources,
            UUID originalGroupId,
            String reason,
            Long actorUserId,
            UUID correlationId,
            String idempotencyKey,
            DispatchReceiptHook<T> hook) {
        if (hook == null && shuttingDown.get()) {
            throw SyncErrors.providerUnavailable(
                    "Bộ điều phối đồng bộ đang tắt; không thể nhận yêu cầu mới.", null);
        }

        UUID groupId = UUID.randomUUID();
        UUID workerOwner = UUID.randomUUID();
        AtomicBoolean slotAcquired = new AtomicBoolean(false);
        AtomicReference<SyncLockProtocol.GroupLease> leaseRef = new AtomicReference<>();
        AtomicReference<List<String>> finalResourcesRef = new AtomicReference<>();
        boolean handoffSucceeded = false;
        try {
            var txTemplate = new TransactionTemplate(transactionManager);
            DispatchOutcome<T> outcome = txTemplate.execute(status -> {
                Connection txConn = DataSourceUtils.getConnection(primaryDataSource);
                try {
                    groupStore.requireActiveSource(txConn, sourceId);
                    // Tier 1: serialize dispatches & duplicate Idempotency-Key lookups BEFORE checking slots,
                    // so concurrent identical requests or retries at maxConcurrentGroups=1 always replay cleanly.
                    SyncLockProtocol.acquireDispatchLock(txConn, sourceId);
                    if (hook != null) {
                        Optional<T> replayed = hook.lookup(txConn);
                        if (replayed.isPresent()) {
                            return new DispatchOutcome<>(true, replayed.get(), null);
                        }
                    }
                    if (shuttingDown.get() || !concurrencySlots.tryAcquire()) {
                        throw SyncErrors.providerUnavailable(
                                "Bộ điều phối đồng bộ đang bận tối đa hoặc đang tắt; thử lại sau.", null);
                    }
                    slotAcquired.set(true);

                    // Tier 0 on separate dedicatedDataSource (brand-new UUID, @LockTimeout=0) BEFORE Dispatch TX commits
                    // -> preserves the 0 ms startup window while never blocking on any existing lock.
                    leaseRef.set(SyncLockProtocol.acquireGroupLease(
                            dedicatedDataSource.dataSource(),
                            properties.expectedDatabase(),
                            properties.expectedInstance(),
                            sourceId,
                            groupId,
                            workerOwner));

                    // Tier 2 BEFORE any Tier 3 write/reconcile lock to eliminate AB-BA deadlock with Read Path 1.
                    SyncLockProtocol.acquireReadGateExclusive(txConn, sourceId, properties.readGateLockTimeoutMs());

                    // Tier 3: reconcile stale rows, validate overlap & external parents, insert group + items + audit.
                    reconciler.reconcileInTransaction(txConn, sourceId, "DISPATCH");
                    List<String> targetResources = originalGroupId == null
                            ? preResolvedResources
                            : resolveRetryResourcesInTx(txConn, sourceId, originalGroupId);

                    if (!SyncLockProtocol.findLiveOverlappingGroups(txConn, sourceId, targetResources).isEmpty()
                            || SyncLockProtocol.hasLiveOverlappingPerResourceLock(txConn, sourceId, targetResources)) {
                        throw SyncErrors.scopeOverlap(
                                "Phạm vi đồng bộ yêu cầu đang chồng lấn với nhóm hoặc lượt đang hoạt động.");
                    }
                    inspector.assertExternalParentsClean(txConn, sourceId, targetResources);

                    groupStore.insertGroupAndItems(
                            txConn, groupId, sourceId, scope, targetResources,
                            workerOwner, actorUserId, originalGroupId, reason);
                    groupStore.appendDispatchAudit(
                            txConn, groupId, sourceId, scope, targetResources,
                            originalGroupId, actorUserId, correlationId, idempotencyKey, reason);

                    GroupDetail created = groupStore.readGroupDetail(txConn, groupId);
                    T hookedPayload = hook == null ? null : hook.storeCompleted(txConn, created);
                    finalResourcesRef.set(targetResources);
                    return new DispatchOutcome<>(false, hookedPayload, created);
                } catch (SQLException e) {
                    throw SyncErrors.providerUnavailable("Lỗi cơ sở dữ liệu khi khởi tạo nhóm đồng bộ.", e);
                } finally {
                    DataSourceUtils.releaseConnection(txConn, primaryDataSource);
                }
            });

            if (outcome == null) {
                throw SyncErrors.providerUnavailable("Dispatch transaction returned null outcome.", null);
            }
            if (outcome.replayed()) {
                return outcome;
            }

            final SyncLockProtocol.GroupLease workerLease = leaseRef.get();
            final List<String> workerResources = finalResourcesRef.get();
            var handoff = new PendingHandoff(workerLease, new AtomicBoolean(false));
            pendingHandoffs.put(workerLease.groupId(), handoff);
            try {
                executor.submit(() -> {
                    if (!handoff.claimed().compareAndSet(false, true)) {
                        return;
                    }
                    pendingHandoffs.remove(workerLease.groupId(), handoff);
                    runGroupWorker(workerLease, workerResources, actorUserId, correlationId);
                });
                handoffSucceeded = true;
            } catch (RejectedExecutionException rejected) {
                if (handoff.claimed().compareAndSet(false, true)) {
                    pendingHandoffs.remove(workerLease.groupId(), handoff);
                    finalizeAbortedStartup(workerLease);
                } else {
                    // close() already claimed this handoff and owns lease + concurrencySlots cleanup.
                    handoffSucceeded = true;
                }
                throw SyncErrors.providerUnavailable("Executor từ chối tiếp nhận nhóm đồng bộ.", rejected);
            }
            return outcome;
        } finally {
            if (!handoffSucceeded) {
                SyncLockProtocol.GroupLease lease = leaseRef.get();
                if (lease != null) {
                    closeQuietly(lease);
                }
                if (slotAcquired.get()) {
                    concurrencySlots.release();
                }
            }
        }
    }

    private List<String> resolveRetryResourcesInTx(Connection txConn, long sourceId, UUID originalGroupId)
            throws SQLException {
        SyncGroupStore.RetryContext ctx = groupStore.lockAndLoadRetryContext(txConn, sourceId, originalGroupId);
        Set<String> origSet = Set.copyOf(ctx.origAllResources());
        Set<String> inGroupAncestors = new LinkedHashSet<>();
        for (String anc : SyncResourceRegistry.transitiveAncestors(ctx.retryableItems())) {
            if (origSet.contains(anc) && !ctx.retryableItems().contains(anc)) {
                inGroupAncestors.add(anc);
            }
        }
        Set<String> combined = new LinkedHashSet<>(ctx.retryableItems());
        if (!inGroupAncestors.isEmpty()) {
            Map<String, SyncReadinessInspector.ResourceSnapshot> ancSnaps =
                    inspector.inspectResources(txConn, sourceId, inGroupAncestors, false);
            Set<UUID> cleanEpochs = new LinkedHashSet<>();
            for (var snap : ancSnaps.values()) {
                if (snap.hasCompletedCheckpoint() && !snap.dirty()) {
                    cleanEpochs.add(snap.sourceEpoch());
                }
            }
            boolean epochDiverged = cleanEpochs.size() > 1;
            for (String anc : inGroupAncestors) {
                var snap = ancSnaps.get(anc);
                if (snap == null || !snap.hasCompletedCheckpoint() || snap.dirty() || epochDiverged) {
                    combined.add(anc);
                }
            }
        }
        return SyncResourceRegistry.sortByDagOrder(combined);
    }

    private void runGroupWorker(
            SyncLockProtocol.GroupLease lease,
            List<String> orderedResources,
            Long actorUserId,
            UUID correlationId) {
        long sourceId = lease.sourceId();
        UUID groupId = lease.groupId();
        Map<String, String> blockedByFailedAncestor = new LinkedHashMap<>();
        String firstErrorCode = null;
        String firstErrorDetail = null;
        boolean interruptedByShutdown = false;

        try {
            for (String resource : orderedResources) {
                if (Thread.currentThread().isInterrupted() || shuttingDown.get()) {
                    interruptedByShutdown = true;
                    break;
                }
                String failedAncestor = blockedByFailedAncestor.get(resource);
                if (failedAncestor != null) {
                    String skipDetail = "Bỏ qua do tài nguyên cha '" + failedAncestor + "' trong cùng nhóm thất bại.";
                    inFencedItemTx(lease, c -> groupStore.updateItemSkipped(c, groupId, resource, "PARENT_FAILED", skipDetail));
                    continue;
                }

                inFencedItemTx(lease, c -> groupStore.updateItemRunning(c, groupId, resource));
                AtomicReference<UUID> startedCt26Run = new AtomicReference<>();
                AtomicLong startedUnitRun = new AtomicLong(-1L);
                try {
                    ResourceExecutionResult execResult = resourceRunner.run(
                            sourceId,
                            resource,
                            groupId,
                            runId -> {
                                startedCt26Run.set(runId);
                                linkCt26RunQuietly(lease, resource, runId);
                            },
                            unitRunId -> {
                                startedUnitRun.set(unitRunId);
                                linkUnitRunQuietly(lease, resource, unitRunId);
                            });
                    UUID finalCtRun = execResult.ct26RunId() != null ? execResult.ct26RunId() : startedCt26Run.get();
                    Long finalUnitRun = execResult.unitRunId() != null
                            ? execResult.unitRunId()
                            : (startedUnitRun.get() > 0 ? startedUnitRun.get() : null);
                    inFencedItemTx(lease, c -> groupStore.updateItemSucceeded(
                            c, groupId, resource, finalCtRun, finalUnitRun, execResult.processedRows()));
                } catch (Throwable ex) {
                    if (ex instanceof Error err) {
                        throw err;
                    }
                    boolean wasInterrupted = shuttingDown.get() || Thread.currentThread().isInterrupted();
                    SyncErrors.Classified classified = wasInterrupted
                            ? SyncErrors.classifyCode("INTERRUPTED", null)
                            : SyncErrors.classify(ex);
                    boolean itemInterrupted = wasInterrupted || "INTERRUPTED".equals(classified.code());
                    if (firstErrorCode == null) {
                        firstErrorCode = classified.code();
                        firstErrorDetail = classified.detail();
                    }
                    cleanupOrphanRunAfterResourceFailure(
                            lease, resource, startedCt26Run.get(), startedUnitRun.get(), classified);
                    Long unitRunIdObj = startedUnitRun.get() > 0 ? startedUnitRun.get() : null;
                    String targetStatus = itemInterrupted ? "INTERRUPTED" : "FAILED";
                    inFencedItemTx(lease, c -> groupStore.updateItemFailedOrInterrupted(
                            c, groupId, resource, targetStatus,
                            startedCt26Run.get(), unitRunIdObj, classified.code(), classified.detail()));

                    if (itemInterrupted) {
                        interruptedByShutdown = true;
                        break;
                    }
                    for (String descendant : SyncResourceRegistry.transitiveDescendantsInGroup(resource, orderedResources)) {
                        blockedByFailedAncestor.putIfAbsent(descendant, resource);
                    }
                }
            }

            if (interruptedByShutdown) {
                inFencedItemTx(lease, c -> groupStore.markUnfinishedItemsInterruptedOnShutdown(c, sourceId, groupId));
            }
            finalizeGroupWhileHoldingLease(
                    lease, interruptedByShutdown, firstErrorCode, firstErrorDetail, actorUserId, correlationId);
        } catch (Throwable fatal) {
            LOG.error("Unexpected failure in sync worker groupId={} ({})", groupId, fatal.getClass().getSimpleName());
            try {
                inFencedItemTx(lease, c -> groupStore.markUnfinishedItemsInterruptedOnShutdown(c, sourceId, groupId));
                finalizeGroupWhileHoldingLease(
                        lease, true, "INTERRUPTED", SyncErrors.defaultDetail("INTERRUPTED"), actorUserId, correlationId);
            } catch (Exception finalizeErr) {
                LOG.warn("Could not finalize sync groupId={} before releasing lease ({})",
                        groupId, finalizeErr.getClass().getSimpleName());
            }
        } finally {
            closeQuietly(lease);
            concurrencySlots.release();
        }
    }

    private void finalizeGroupWhileHoldingLease(
            SyncLockProtocol.GroupLease lease,
            boolean workerInterrupted,
            String firstErrorCode,
            String firstErrorDetail,
            Long actorUserId,
            UUID correlationId) throws SQLException {
        boolean wasInterrupted = Thread.interrupted();
        try {
            inFencedItemTx(lease, c -> {
                GroupSummaryCounts counts = SyncGroupStore.readItemCounts(c, lease.groupId());
                if (counts.running() > 0 || counts.pending() > 0) {
                    groupStore.markUnfinishedItemsInterruptedOnShutdown(c, lease.sourceId(), lease.groupId());
                    counts = SyncGroupStore.readItemCounts(c, lease.groupId());
                }
                String finalStatus;
                String groupErrCode = null;
                String groupErrDetail = null;
                if (workerInterrupted || wasInterrupted || counts.interrupted() > 0) {
                    finalStatus = "INTERRUPTED";
                    groupErrCode = "INTERRUPTED";
                    groupErrDetail = SyncErrors.defaultDetail("INTERRUPTED");
                } else if (counts.failed() == 0 && counts.skipped() == 0) {
                    finalStatus = "SUCCESS";
                } else if (counts.succeeded() == 0) {
                    finalStatus = "FAILED";
                    groupErrCode = firstErrorCode != null ? firstErrorCode : "SYNC_PROVIDER_UNAVAILABLE";
                    groupErrDetail = firstErrorDetail != null ? firstErrorDetail : SyncErrors.defaultDetail(groupErrCode);
                } else {
                    finalStatus = "PARTIAL";
                    groupErrCode = firstErrorCode != null ? firstErrorCode : "SYNC_PROVIDER_UNAVAILABLE";
                    groupErrDetail = firstErrorDetail != null ? firstErrorDetail : SyncErrors.defaultDetail(groupErrCode);
                }
                groupStore.finalizeGroupAndAppendAudit(
                        c, lease, finalStatus, counts, groupErrCode, groupErrDetail, actorUserId, correlationId);
            });
        } finally {
            if (wasInterrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private void finalizeAbortedStartup(SyncLockProtocol.GroupLease lease) {
        try {
            inFencedItemTx(lease, c -> groupStore.markUnfinishedItemsInterruptedOnShutdown(c, lease.sourceId(), lease.groupId()));
            finalizeGroupWhileHoldingLease(
                    lease, true, "INTERRUPTED", SyncErrors.defaultDetail("INTERRUPTED"), null, null);
        } catch (Exception ex) {
            LOG.warn("Aborted startup cleanup failed for groupId={} ({})",
                    lease.groupId(), ex.getClass().getSimpleName());
        }
    }

    private void cleanupOrphanRunAfterResourceFailure(
            SyncLockProtocol.GroupLease lease,
            String resource,
            UUID ct26RunId,
            long unitRunId,
            SyncErrors.Classified classified) {
        try {
            inFencedItemTx(lease, c -> {
                if ("units".equals(resource)) {
                    if (unitRunId > 0
                            && !SyncLockProtocol.isSessionLockAlive(c, SyncLockProtocol.unitsLock(lease.sourceId()))) {
                        String sql = """
                                UPDATE dbo.dot_dong_bo
                                SET trang_thai = N'interrupted',
                                    noi_dung_loi = COALESCE(noi_dung_loi, N'INTERRUPTED'),
                                    thoi_diem_ket_thuc = %s
                                WHERE id = ? AND trang_thai = N'running'
                                """.formatted(SyncGroupStore.NOW_SQL);
                        try (PreparedStatement s = c.prepareStatement(sql)) {
                            s.setLong(1, unitRunId);
                            s.executeUpdate();
                        }
                    }
                    return;
                }
                if (ct26RunId != null
                        && !SyncLockProtocol.isSessionLockAlive(c, SyncLockProtocol.ct26Lock(lease.sourceId(), resource))) {
                    String sql = """
                            UPDATE dbo.dong_bo_luot
                            SET trang_thai = 'INTERRUPTED',
                                ma_loi = COALESCE(ma_loi, N'INTERRUPTED'),
                                chi_tiet_loi = COALESCE(chi_tiet_loi, ?),
                                thoi_diem_ket_thuc = %s
                            WHERE id = ? AND trang_thai = 'RUNNING'
                            """.formatted(SyncGroupStore.NOW_SQL);
                    try (PreparedStatement s = c.prepareStatement(sql)) {
                        s.setNString(1, SyncErrors.defaultDetail("INTERRUPTED"));
                        s.setObject(2, ct26RunId);
                        if (s.executeUpdate() > 0) {
                            DurableSyncStore.recordErrorColumnsInTransaction(
                                    c, lease.sourceId(), resource, lease.groupId(),
                                    "INTERRUPTED", SyncErrors.defaultDetail("INTERRUPTED"));
                        }
                    }
                } else if (ct26RunId == null) {
                    DurableSyncStore.recordErrorColumnsInTransaction(
                            c, lease.sourceId(), resource, lease.groupId(),
                            classified.code(), classified.detail());
                }
            });
        } catch (Exception ex) {
            LOG.warn("Orphan run cleanup skipped for groupId={} resource={} ({})",
                    lease.groupId(), resource, ex.getClass().getSimpleName());
        }
    }

    private void linkCt26RunQuietly(SyncLockProtocol.GroupLease lease, String resource, UUID runId) {
        try {
            inFencedItemTx(lease, c -> groupStore.linkCt26RunToItem(c, lease.groupId(), resource, runId));
        } catch (SQLException ex) {
            LOG.warn("Deferred linking ct26 runId={} for groupId={} resource={} ({})",
                    runId, lease.groupId(), resource, ex.getSQLState());
        }
    }

    private void linkUnitRunQuietly(SyncLockProtocol.GroupLease lease, String resource, long unitRunId) {
        try {
            inFencedItemTx(lease, c -> groupStore.linkUnitRunToItem(c, lease.groupId(), resource, unitRunId));
        } catch (SQLException ex) {
            LOG.warn("Deferred linking unitRunId={} for groupId={} ({})",
                    unitRunId, lease.groupId(), ex.getSQLState());
        }
    }

    @FunctionalInterface
    private interface SqlTxAction {
        void run(Connection c) throws SQLException;
    }

    private void inFencedItemTx(SyncLockProtocol.GroupLease lease, SqlTxAction action) throws SQLException {
        // Temporarily clear interrupt flag so fenced ledger updates succeed cleanly during graceful close().
        boolean wasInterrupted = Thread.interrupted();
        Connection c = lease.connection();
        try {
            c.setAutoCommit(false);
            try {
                lease.fenceInTransaction();
                action.run(c);
                c.commit();
            } catch (SQLException | RuntimeException e) {
                try {
                    if (!c.isClosed()) {
                        c.rollback();
                    }
                } catch (SQLException rbEx) {
                    e.addSuppressed(rbEx);
                }
                throw e;
            } finally {
                if (!c.isClosed()) {
                    c.setAutoCommit(true);
                }
            }
        } finally {
            if (wasInterrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private static String validateReason(String rawReason) {
        if (rawReason == null || rawReason.indexOf('\0') >= 0) {
            throw SyncErrors.validation("Lý do đồng bộ không hợp lệ.");
        }
        String trimmed = rawReason.trim();
        if (trimmed.length() < 5 || trimmed.length() > 500) {
            throw SyncErrors.validation("Lý do đồng bộ phải dài từ 5 đến 500 ký tự sau khi cắt khoảng trắng.");
        }
        return trimmed;
    }

    private static void closeQuietly(SyncLockProtocol.GroupLease lease) {
        try {
            lease.close();
        } catch (Exception ex) {
            LOG.warn("GroupLease close failed for groupId={} ({})",
                    lease.groupId(), ex.getClass().getSimpleName());
        }
    }

    @Override
    public void close() {
        shuttingDown.set(true);
        executor.shutdownNow();
        try {
            executor.awaitTermination(10, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        // Drain any queued task that shutdownNow() dropped before runGroupWorker() began,
        // preventing leaked GroupLease / Session applock / concurrencySlots and stranded RUNNING rows.
        for (var entry : pendingHandoffs.entrySet()) {
            PendingHandoff pending = entry.getValue();
            if (pending.claimed().compareAndSet(false, true)) {
                pendingHandoffs.remove(entry.getKey(), pending);
                try {
                    finalizeAbortedStartup(pending.lease());
                } finally {
                    closeQuietly(pending.lease());
                    concurrencySlots.release();
                }
            }
        }
    }
}
