package pbl6.ctsv.foundation.sync;

import com.fasterxml.jackson.databind.JsonNode;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Resource-owned mapper resolving local FKs and preserving local columns and history. */
public interface SyncTarget {
    String resource();

    boolean hasMappings(Connection connection, long source) throws SQLException;

    /** The local identity and effective presence actually written by the target. */
    record Applied(long localId, boolean present) {}

    /** Unknown DELETE returns null, creating no false mapping. */
    Applied applyChange(Connection connection, long source, JsonNode change) throws SQLException;

    /**
     * Used by {@link DurableSyncStore} after verifying every direct DAG parent's checkpoint, {@code !dirty},
     * and {@code source_epoch} once per page transaction, avoiding redundant per-row/per-FK epoch queries.
     */
    default Applied applyChangeWithVerifiedParents(Connection connection, long source, JsonNode change)
            throws SQLException {
        return applyChange(connection, source, change);
    }

    /**
     * Applies a page slice in {@code source_id} order after direct DAG parents were verified in the current transaction.
     * Returned list aligns 1:1 with {@code items} (entries may be {@code null} for unknown {@code delete} items).
     */
    default List<Applied> applyBatchWithVerifiedParents(
            Connection connection, long source, List<JsonNode> items) throws SQLException {
        var results = new ArrayList<Applied>(items.size());
        for (JsonNode item : items) {
            results.add(applyChangeWithVerifiedParents(connection, source, item));
        }
        return results;
    }

    /** Callers such as the tuition adapter need the local key only. */
    default Long apply(Connection connection, long source, JsonNode change) throws SQLException {
        var result = applyChange(connection, source, change);
        return result == null ? null : result.localId();
    }

    void markAbsent(Connection connection, long source, long sourceId) throws SQLException;

    /** Resources with mutable unique keys may need all pages before replacing any current key. */
    default boolean needsCompleteExport() {
        return false;
    }

    /** Called in the checkpoint transaction after reconciling missing IDs, before applying staged rows. */
    default void releaseChangedKeys(Connection connection, long source, UUID run) throws SQLException {}
}
