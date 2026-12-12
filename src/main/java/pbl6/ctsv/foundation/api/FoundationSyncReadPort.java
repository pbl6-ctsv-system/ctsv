package pbl6.ctsv.foundation.api;

import java.time.OffsetDateTime;
import java.util.Set;
import java.util.UUID;

/** Call as the first database operation of the caller's transaction. Never cache the returned context. */
public interface FoundationSyncReadPort {
    /** asOf is the latest known successful checkpoint time, nullable for pre-migration baselines. */
    record VerifiedSourceContext(long sourceId, UUID sourceEpoch, OffsetDateTime asOf) {}

    /** Public failure boundary so consumers can map the four readiness failures without importing sync internals. */
    final class ReadUnavailable extends RuntimeException {
        private final String errorCode;

        public ReadUnavailable(String errorCode, String detail) {
            super(detail);
            this.errorCode = errorCode;
        }

        public String errorCode() {
            return errorCode;
        }

        public int httpStatus() {
            return 503;
        }
    }

    VerifiedSourceContext acquireVerifiedSnapshotGate(Set<String> requiredResources);
}
