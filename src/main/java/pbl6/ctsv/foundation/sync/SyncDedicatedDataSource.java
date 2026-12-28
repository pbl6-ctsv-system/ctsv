package pbl6.ctsv.foundation.sync;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.util.Objects;
import java.util.regex.Pattern;
import javax.sql.DataSource;

/**
 * Typed holder for the dedicated SYNC JDBC pool, intentionally NOT exposed as a raw Spring {@code @Bean DataSource}
 * so the primary web/JPA HikariCP pool remains completely isolated and unambiguous.
 */
public final class SyncDedicatedDataSource implements AutoCloseable {

    private static final Pattern CONNECT_RETRY_PARAM =
            Pattern.compile("(?i)(^|;)connectRetryCount=[^;]*");
    private static final Pattern SOCKET_TIMEOUT_PARAM =
            Pattern.compile("(?i)(^|;)socketTimeout=[^;]*");

    private final DataSource dataSource;
    private final boolean ownedPool;

    private SyncDedicatedDataSource(DataSource dataSource, boolean ownedPool) {
        this.dataSource = Objects.requireNonNull(dataSource, "dataSource");
        this.ownedPool = ownedPool;
    }

    public static SyncDedicatedDataSource createOwnedPool(
            String baseJdbcUrl,
            String username,
            String password,
            int maxConcurrentGroups,
            int socketTimeoutMs) {
        return createOwnedPool(baseJdbcUrl, username, password, maxConcurrentGroups, socketTimeoutMs, null);
    }

    static SyncDedicatedDataSource createOwnedPool(
            String baseJdbcUrl, String username, String password, int maxConcurrentGroups,
            int socketTimeoutMs, String trustStorePassword) {
        String normalizedUrl = normalizeJdbcUrl(baseJdbcUrl, socketTimeoutMs);
        var config = new HikariConfig();
        config.setPoolName("ctsv-sync-dedicated");
        config.setJdbcUrl(normalizedUrl);
        if (trustStorePassword != null) {
            config.addDataSourceProperty("trustStorePassword", trustStorePassword);
            config.addDataSourceProperty("loginTimeout", "5");
        }
        if (username != null && !username.isBlank()) {
            config.setUsername(username);
            config.setPassword(password);
        }
        config.setAutoCommit(true);
        config.setMaximumPoolSize(recommendedPoolSize(maxConcurrentGroups));
        config.setMinimumIdle(0);
        config.setInitializationFailTimeout(-1L);
        config.setConnectionTimeout(15_000L);
        config.setIdleTimeout(60_000L);
        return new SyncDedicatedDataSource(new HikariDataSource(config), true);
    }

    public static SyncDedicatedDataSource wrapExternal(DataSource externalDataSource) {
        return new SyncDedicatedDataSource(externalDataSource, false);
    }

    /**
     * Each active group can hold up to 3 connections concurrently (GroupLease + per-resource Lease/Handle
     * + DurableSyncStore.outcome(run)). Guarantee headroom to prevent pool self-starvation.
     */
    public static int recommendedPoolSize(int maxConcurrentGroups) {
        return Math.max(8, Math.max(1, maxConcurrentGroups) * 3 + 2);
    }

    /** Embeds {@code connectRetryCount=0} and {@code socketTimeout >= 120000} directly into the JDBC URL. */
    public static String normalizeJdbcUrl(String rawJdbcUrl, int socketTimeoutMs) {
        if (rawJdbcUrl == null || rawJdbcUrl.isBlank()) {
            throw new IllegalArgumentException("Dedicated sync JDBC URL is required");
        }
        int effectiveTimeout = Math.max(120_000, socketTimeoutMs);
        String cleaned = CONNECT_RETRY_PARAM.matcher(rawJdbcUrl.trim()).replaceAll("$1");
        cleaned = SOCKET_TIMEOUT_PARAM.matcher(cleaned).replaceAll("$1");
        while (cleaned.contains(";;")) {
            cleaned = cleaned.replace(";;", ";");
        }
        if (!cleaned.endsWith(";")) {
            cleaned = cleaned + ";";
        }
        return cleaned + "connectRetryCount=0;socketTimeout=" + effectiveTimeout + ";";
    }

    public DataSource dataSource() {
        return dataSource;
    }

    @Override
    public void close() {
        if (ownedPool && dataSource instanceof HikariDataSource hikari) {
            hikari.close();
        }
    }
}
