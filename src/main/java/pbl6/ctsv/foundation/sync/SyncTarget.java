package pbl6.ctsv.foundation.sync;

import com.fasterxml.jackson.databind.JsonNode;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.UUID;

/** Resource-owned mapper resolving local FKs and preserving local columns and history. */
public interface SyncTarget {
    String resource();

    boolean hasMappings(Connection connection, long source) throws SQLException;

    /** Return independent local PK. Unknown DELETE returns null, creating no false mapping. */
    Long apply(Connection connection, long source, JsonNode change) throws SQLException;

    void markAbsent(Connection connection, long source, long sourceId) throws SQLException;

    /** Resources with mutable unique keys may need all pages before replacing any current key. */
    default boolean needsCompleteExport() {
        return false;
    }

    /** Called in the checkpoint transaction after reconciling missing IDs, before applying staged rows. */
    default void releaseChangedKeys(Connection connection, long source, UUID run) throws SQLException {}
}
