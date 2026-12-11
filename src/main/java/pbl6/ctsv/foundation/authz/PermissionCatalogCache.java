package pbl6.ctsv.foundation.authz;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.foundation.authz.AuthzWebAdvice.AuthzException;
import pbl6.ctsv.foundation.authz.PermissionResolver.CeilingEntry;
import pbl6.ctsv.foundation.authz.PermissionResolver.GrantModuleCode;
import pbl6.ctsv.foundation.authz.PermissionResolver.PermissionCatalog;
import pbl6.ctsv.foundation.authz.PermissionResolver.PermissionMeta;
import pbl6.ctsv.foundation.authz.PermissionResolver.RoleMeta;
import pbl6.ctsv.foundation.authz.PermissionResolver.RoleModuleKey;

/**
 * Single-node RAM catalog cache: lazy-loaded, seqlock consistent (<= 3 retries),
 * strict monotonic version swap, afterCommit reload with dirty flag, 30s lazy expiry, fail-closed 503.
 */
public final class PermissionCatalogCache {

    public static final Duration LAZY_TTL = Duration.ofSeconds(30);
    public static final int MAX_SEQLOCK_ATTEMPTS = 3;

    private static final Logger LOG = LoggerFactory.getLogger(PermissionCatalogCache.class);

    @FunctionalInterface
    public interface CatalogLoader {
        VersionedRead loadOnce(Instant loadedAt);
    }

    public record VersionedRead(long versionBefore, long versionAfter, PermissionCatalog catalog) {}

    private final CatalogLoader loader;
    private final Clock clock;
    private final AtomicReference<PermissionCatalog> snapshot = new AtomicReference<>();
    private final AtomicBoolean dirty = new AtomicBoolean(false);
    private final AtomicLong dirtyEpoch = new AtomicLong(0);
    private final Object reloadLock = new Object();

    public PermissionCatalogCache(JdbcTemplate jdbc, Clock clock) {
        this(loadedAt -> loadFromJdbc(jdbc, loadedAt), clock);
    }

    public PermissionCatalogCache(CatalogLoader loader, Clock clock) {
        this.loader = loader;
        this.clock = clock;
    }

    /** Returns the active immutable catalog snapshot; lazily loads/refreshes if missing, dirty, or > 30s old. */
    public PermissionCatalog currentSnapshot() {
        var current = snapshot.get();
        if (current != null && !dirty.get() && !isExpired(current)) {
            return current;
        }
        synchronized (reloadLock) {
            current = snapshot.get();
            if (current != null && !dirty.get() && !isExpired(current)) {
                return current;
            }
            try {
                return reloadLocked();
            } catch (RuntimeException ex) {
                markDirty();
                LOG.warn("AUTHZ catalog reload failed; failing closed with 503: {}", ex.getClass().getSimpleName());
                throw AuthzException.unavailable();
            }
        }
    }

    /** Synchronized reload with seqlock + strict monotonic version swap. */
    public PermissionCatalog reload() {
        synchronized (reloadLock) {
            return reloadLocked();
        }
    }

    /** Registers afterCommit reload when inside a TX, or reloads immediately outside a TX. */
    public void scheduleReloadAfterCommit() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    reloadSafely();
                }
            });
        } else {
            reloadSafely();
        }
    }

    /** Zero-SQL read of the currently cached catalog version for response headers. */
    public long cachedVersionOr(long fallbackVersion) {
        var current = snapshot.get();
        return current != null ? Math.max(current.catalogVersion(), fallbackVersion) : fallbackVersion;
    }

    public boolean isDirty() {
        return dirty.get();
    }

    public void markDirty() {
        dirtyEpoch.incrementAndGet();
        dirty.set(true);
    }

    private void reloadSafely() {
        try {
            reload();
        } catch (RuntimeException ex) {
            markDirty();
            LOG.warn("AUTHZ afterCommit catalog reload failed; marked dirty: {}", ex.getClass().getSimpleName());
        }
    }

    private PermissionCatalog reloadLocked() {
        long epochBefore = dirtyEpoch.get();
        PermissionCatalog loaded = loadConsistentWithSeqlock();
        PermissionCatalog current = snapshot.get();
        if (current == null || loaded.catalogVersion() > current.catalogVersion()) {
            snapshot.set(loaded);
            clearDirtyIfUnchanged(epochBefore);
            return loaded;
        }
        if (loaded.catalogVersion() == current.catalogVersion()) {
            // Same version confirmed in DB; refresh loadedAt so the 30s lazy window advances without rolling back.
            var refreshed = new PermissionCatalog(
                    current.catalogVersion(),
                    loaded.loadedAt(),
                    current.roles(),
                    current.permissions(),
                    current.ceilings(),
                    current.templates());
            snapshot.set(refreshed);
            clearDirtyIfUnchanged(epochBefore);
            return refreshed;
        }
        // Strict monotonic guard: never overwrite a newer snapshot (e.g. v44 kill-switch) with an older read (v43).
        LOG.warn(
                "AUTHZ catalog monotonic guard rejected stale version {} while current version is {}",
                loaded.catalogVersion(),
                current.catalogVersion());
        return current;
    }

    private void clearDirtyIfUnchanged(long epochBefore) {
        if (dirtyEpoch.get() == epochBefore) {
            dirty.set(false);
        }
    }

    private PermissionCatalog loadConsistentWithSeqlock() {
        for (int attempt = 1; attempt <= MAX_SEQLOCK_ATTEMPTS; attempt++) {
            var read = loader.loadOnce(clock.instant());
            if (read != null && read.catalog() != null && read.versionBefore() == read.versionAfter()
                    && read.catalog().catalogVersion() == read.versionAfter()) {
                return read.catalog();
            }
        }
        throw new IllegalStateException("AUTHZ catalog seqlock version changed across " + MAX_SEQLOCK_ATTEMPTS + " attempts");
    }

    private boolean isExpired(PermissionCatalog catalog) {
        if (catalog.loadedAt() == null) {
            return true;
        }
        return !clock.instant().isBefore(catalog.loadedAt().plus(LAZY_TTL));
    }

    private static VersionedRead loadFromJdbc(JdbcTemplate jdbc, Instant loadedAt) {
        Long versionBefore = jdbc.queryForObject(
                "SELECT catalog_version FROM dbo.authz_catalog_meta WHERE id = 1", Long.class);
        if (versionBefore == null) {
            throw new IllegalStateException("Missing dbo.authz_catalog_meta row id=1");
        }

        var roles = new LinkedHashMap<String, RoleMeta>();
        jdbc.query(
                """
                SELECT id, ma, cach_gan, pham_vi_mac_dinh, la_vai_tro_bao_ve, dang_hoat_dong
                FROM dbo.vai_tro
                WHERE cach_gan IN (N'GAN_TRUC_TIEP', N'SUY_DIEN_DONG')
                ORDER BY id
                """,
                rs -> {
                    String code = rs.getString("ma");
                    roles.put(
                            code,
                            new RoleMeta(
                                    rs.getLong("id"),
                                    code,
                                    rs.getString("cach_gan"),
                                    rs.getString("pham_vi_mac_dinh"),
                                    rs.getBoolean("la_vai_tro_bao_ve"),
                                    rs.getBoolean("dang_hoat_dong")));
                });

        var permissions = new LinkedHashMap<String, PermissionMeta>();
        jdbc.query(
                """
                SELECT id, ma, ma_phan_he, chi_doc, la_quyen_bao_ve, dang_hoat_dong
                FROM dbo.quyen
                ORDER BY id
                """,
                rs -> {
                    String code = rs.getString("ma");
                    permissions.put(
                            code,
                            new PermissionMeta(
                                    rs.getLong("id"),
                                    code,
                                    rs.getString("ma_phan_he"),
                                    rs.getBoolean("chi_doc"),
                                    rs.getBoolean("la_quyen_bao_ve"),
                                    rs.getBoolean("dang_hoat_dong")));
                });

        var ceilings = new LinkedHashMap<RoleModuleKey, Map<String, CeilingEntry>>();
        jdbc.query(
                """
                SELECT r.ma AS role_code, q.ma AS perm_code, c.ma_phan_he_ap_dung, c.pham_vi_yeu_cau, c.la_bat_buoc
                FROM dbo.vai_tro_tran_quyen c
                JOIN dbo.vai_tro r ON r.id = c.vai_tro_id
                JOIN dbo.quyen q ON q.id = c.quyen_id
                ORDER BY r.ma, c.ma_phan_he_ap_dung, q.ma
                """,
                rs -> {
                    var module = GrantModuleCode.fromCode(rs.getString("ma_phan_he_ap_dung"));
                    if (module == null) {
                        return;
                    }
                    var key = new RoleModuleKey(rs.getString("role_code"), module);
                    String permCode = rs.getString("perm_code");
                    ceilings.computeIfAbsent(key, ignored -> new LinkedHashMap<>())
                            .put(permCode, new CeilingEntry(permCode, rs.getString("pham_vi_yeu_cau"), rs.getBoolean("la_bat_buoc")));
                });

        var templates = new LinkedHashMap<RoleModuleKey, Set<String>>();
        jdbc.query(
                """
                SELECT r.ma AS role_code, q.ma AS perm_code, t.ma_phan_he_ap_dung
                FROM dbo.vai_tro_quyen t
                JOIN dbo.vai_tro r ON r.id = t.vai_tro_id
                JOIN dbo.quyen q ON q.id = t.quyen_id
                ORDER BY r.ma, t.ma_phan_he_ap_dung, q.ma
                """,
                rs -> {
                    var module = GrantModuleCode.fromCode(rs.getString("ma_phan_he_ap_dung"));
                    if (module == null) {
                        return;
                    }
                    var key = new RoleModuleKey(rs.getString("role_code"), module);
                    templates.computeIfAbsent(key, ignored -> new LinkedHashSet<>()).add(rs.getString("perm_code"));
                });

        Long versionAfter = jdbc.queryForObject(
                "SELECT catalog_version FROM dbo.authz_catalog_meta WHERE id = 1", Long.class);
        if (versionAfter == null) {
            throw new IllegalStateException("Missing dbo.authz_catalog_meta row id=1");
        }

        var catalog = new PermissionCatalog(versionAfter, loadedAt, roles, permissions, ceilings, templates);
        return new VersionedRead(versionBefore, versionAfter, catalog);
    }
}
