package pbl6.ctsv.foundation.sync;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.OffsetPage;
import pbl6.ctsv.foundation.sync.SyncErrors.ResourceStatus;
import pbl6.ctsv.foundation.sync.SyncGroupOrchestrator.GroupDetail;
import pbl6.ctsv.foundation.sync.SyncGroupOrchestrator.GroupItemView;
import pbl6.ctsv.foundation.sync.SyncGroupOrchestrator.GroupSummaryCounts;
import pbl6.ctsv.foundation.sync.SyncResourceRegistry.Domain;
import pbl6.ctsv.foundation.sync.SyncResourceRegistry.Scope;

/** HTTP representations. Keep SQL bigint identifiers lossless and worker/lease internals private. */
final class SyncAdminDtos {
    private SyncAdminDtos() {}

    record Source(boolean configured, String sourceId, String sourceCode, String sourceName, boolean active) {}

    record Readiness(int totalCount, long readyCount, long dirtyCount, long missingCount, long runningCount,
                     long errorCount, boolean epochConsistent, UUID sourceEpoch) {}

    record Checkpoint(UUID sourceEpoch, Long ctVersion, Instant lastSuccessAt) {}

    record LastError(String errorCode, String errorDetail, Instant occurredAt, UUID groupId) {}

    record Resource(String resource, Domain domain, int dagOrder, List<String> parents, boolean sourceOpened,
                    ResourceStatus status, boolean readEligible, String readIneligibleReason, boolean dirty,
                    Checkpoint checkpoint, String lastMode, long presentCount, long absentCount,
                    LastError lastError, UUID activeGroupId) {}

    record GroupSummary(UUID groupId, UUID parentGroupId, Scope scope, String status, Instant createdAt,
                        Instant startedAt, Instant finishedAt, GroupSummaryCounts summary) {}

    record Overview(Source source, Readiness readiness, List<GroupSummary> activeGroups, GroupSummary latestGroup,
                    List<Resource> resources) {}

    record Item(int dagOrder, String resource, Domain domain, String status, UUID runId,
                long processedRows, String errorCode, String errorDetail, Instant startedAt, Instant finishedAt) {
        static Item from(GroupItemView item) {
            String code = SyncErrors.publicCode(item.errorCode());
            return new Item(item.order(), item.resource(), item.domain(), item.status(), item.runId(),
                    item.processedRows(), code, detail(code, item.errorDetail()),
                    utc(item.startedAt()), utc(item.finishedAt()));
        }

        private static String detail(String code, String message) {
            if (code == null) {
                return null;
            }
            if ("PARENT_FAILED".equals(code) && message != null) {
                // Preserve the canonical parent slug, never arbitrary text stored in the ledger.
                for (String parent : SyncResourceRegistry.historyNames()) {
                    if (message.contains("'" + parent + "'")) {
                        return "Bỏ qua do tài nguyên cha '" + parent + "' trong cùng nhóm thất bại.";
                    }
                }
            }
            return SyncErrors.defaultDetail(code);
        }
    }

    record Accepted(UUID groupId, Scope scope, String status, List<Item> items) {
        static Accepted from(GroupDetail group) {
            return new Accepted(group.groupId(), group.scope(), group.status(),
                    group.items().stream().map(Item::from).toList());
        }
    }

    record Detail(UUID groupId, UUID parentGroupId, Scope scope, String status, String reason,
                  String triggeredByUserId, String triggeredByName, Instant createdAt, Instant startedAt,
                  Instant finishedAt, GroupSummaryCounts summary, boolean retryable, List<Item> items) {
        static Detail from(GroupDetail group, String operator) {
            return new Detail(group.groupId(), group.parentGroupId(), group.scope(), group.status(), group.reason(),
                    id(group.triggeredByUserId()), operator, utc(group.createdAt()), utc(group.startedAt()),
                    utc(group.finishedAt()), group.summary(), group.retryable(),
                    group.items().stream().map(Item::from).toList());
        }
    }

    record Run(UUID runId, UUID groupId, String resource, String mode, String status,
               long processedRows, Instant startedAt, Instant finishedAt, String errorCode, String errorDetail,
               List<String> allowedActions, com.fasterxml.jackson.databind.JsonNode reconciliation) {}

    record History(List<Run> items, OffsetPage page, List<String> allowedActions, Map<String, String> meta) {}

    static Instant utc(OffsetDateTime time) {
        return time == null ? null : time.toInstant();
    }

    private static String id(Long id) {
        return id == null ? null : id.toString();
    }
}
