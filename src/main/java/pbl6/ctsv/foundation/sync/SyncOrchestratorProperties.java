package pbl6.ctsv.foundation.sync;

import java.net.URI;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Opt-in configuration for the neutral 24-resource SYNC orchestrator ({@code ctsv.sync.*}).
 * Manual on-demand execution only; never registers any background scheduler.
 * Operational invariant: {@code readGateLockTimeoutMs} should remain strictly smaller than the
 * primary datasource's {@code socketTimeout} (45s in DEV/local) so Read Path 1 contention surfaces
 * as {@code 409 SYNC_READER_BUSY} before TDS cuts the socket.
 */
@ConfigurationProperties("ctsv.sync")
public record SyncOrchestratorProperties(
        @DefaultValue("false") boolean enabled,
        @DefaultValue("DEV-SIS-SYNC") String authoritativeSourceCode,
        URI baseUrl,
        String serviceKey,
        String expectedDatabase,
        String expectedInstance,
        String jdbcUrl,
        @DefaultValue("30000") int readGateLockTimeoutMs,
        @DefaultValue("2") int maxConcurrentGroups,
        @DefaultValue("120000") int socketTimeoutMs) {


    public SyncOrchestratorProperties {
        if (authoritativeSourceCode == null || authoritativeSourceCode.isBlank()) {
            throw new IllegalArgumentException("ctsv.sync.authoritative-source-code is required");
        }
        if (readGateLockTimeoutMs < 100 || readGateLockTimeoutMs > 300_000) {
            throw new IllegalArgumentException("ctsv.sync.read-gate-lock-timeout-ms must be between 100 and 300000");
        }
        if (maxConcurrentGroups < 1 || maxConcurrentGroups > 4) {
            throw new IllegalArgumentException("ctsv.sync.max-concurrent-groups must be between 1 and 4");
        }
        if (socketTimeoutMs < 120_000) {
            throw new IllegalArgumentException("ctsv.sync.socket-timeout-ms must be >= 120000");
        }
        if (readGateLockTimeoutMs >= socketTimeoutMs) {
            throw new IllegalArgumentException(
                    "ctsv.sync.read-gate-lock-timeout-ms must be smaller than ctsv.sync.socket-timeout-ms");
        }
        if (enabled) {
            CtHttpClient.validateBaseUrl(baseUrl);
            if (serviceKey == null || serviceKey.isBlank()) {
                throw new IllegalArgumentException("ctsv.sync.service-key is required when sync is enabled");
            }
            if (expectedDatabase == null || expectedDatabase.isBlank()
                    || expectedInstance == null || expectedInstance.isBlank()) {
                throw new IllegalArgumentException("ctsv.sync.expected-database and expected-instance are required");
            }
        }
    }

    @Override
    public String toString() {
        return "SyncOrchestratorProperties[enabled=" + enabled
                + ",authoritativeSourceCode=" + authoritativeSourceCode
                + ",expectedDatabase=" + expectedDatabase
                + ",expectedInstance=" + expectedInstance
                + ",readGateLockTimeoutMs=" + readGateLockTimeoutMs
                + ",maxConcurrentGroups=" + maxConcurrentGroups
                + ",socketTimeoutMs=" + socketTimeoutMs
                + ",serviceKey=REDACTED]";
    }
}
