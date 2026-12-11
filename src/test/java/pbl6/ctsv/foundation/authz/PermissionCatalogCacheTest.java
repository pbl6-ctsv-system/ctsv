package pbl6.ctsv.foundation.authz;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.foundation.authz.AuthzWebAdvice.AuthzException;
import pbl6.ctsv.foundation.authz.PermissionCatalogCache.VersionedRead;
import pbl6.ctsv.foundation.authz.PermissionResolver.PermissionCatalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PermissionCatalogCacheTest {

    @Test
    void lazyLoadsOnceRetriesSeqlockAndFailsClosedOnUnstableRead() {
        var loads = new AtomicInteger();
        var clock = new MutableClock(Instant.parse("2026-12-09T00:00:00Z"));
        Queue<VersionedRead> sequence = new ArrayDeque<>(List.of(
                new VersionedRead(3L, 4L, catalog(4L, clock.instant())),
                new VersionedRead(4L, 4L, catalog(4L, clock.instant()))));

        var cache = new PermissionCatalogCache(
                loadedAt -> {
                    loads.incrementAndGet();
                    var next = sequence.remove();
                    return new VersionedRead(next.versionBefore(), next.versionAfter(), catalog(next.versionAfter(), loadedAt));
                },
                clock);

        // Lazy: constructor did not touch loader
        assertThat(loads.get()).isZero();

        var snap1 = cache.currentSnapshot();
        assertThat(snap1.catalogVersion()).isEqualTo(4L);
        assertThat(loads.get()).isEqualTo(2);

        // Cached within 30s TTL: 0 additional loads
        var snap2 = cache.currentSnapshot();
        assertThat(snap2.catalogVersion()).isEqualTo(4L);
        assertThat(loads.get()).isEqualTo(2);

        // Unstable seqlock across 3 attempts -> fail-closed 503
        var unstable = new PermissionCatalogCache(
                loadedAt -> new VersionedRead(1L, 2L, catalog(2L, loadedAt)), clock);
        assertThatThrownBy(unstable::currentSnapshot)
                .isInstanceOfSatisfying(AuthzException.class, ex -> {
                    assertThat(ex.status()).isEqualTo(503);
                    assertThat(ex.errorCode()).isEqualTo("DEPENDENCY_UNAVAILABLE");
                });
    }

    @Test
    void strictMonotonicSwapNeverRevertsKillSwitchVersion44ToOlderVersion43() {
        var clock = new MutableClock(Instant.parse("2026-12-09T00:00:00Z"));
        var nextVersion = new AtomicReference<>(44L);
        var cache = new PermissionCatalogCache(
                loadedAt -> {
                    long v = nextVersion.get();
                    return new VersionedRead(v, v, catalog(v, loadedAt));
                },
                clock);

        assertThat(cache.currentSnapshot().catalogVersion()).isEqualTo(44L);

        // Simulate out-of-order stale TX1 (v43) attempting reload after TX2 (v44) already loaded
        nextVersion.set(43L);
        var afterStale = cache.reload();
        assertThat(afterStale.catalogVersion()).isEqualTo(44L);
        assertThat(cache.currentSnapshot().catalogVersion()).isEqualTo(44L);

        // Newer version v45 advances cleanly
        nextVersion.set(45L);
        assertThat(cache.reload().catalogVersion()).isEqualTo(45L);
        assertThat(cache.currentSnapshot().catalogVersion()).isEqualTo(45L);
    }

    @Test
    void afterCommitReloadFailureMarksDirtyFailsClosed503ThenRecovers() {
        var clock = new MutableClock(Instant.parse("2026-12-09T00:00:00Z"));
        var fail = new AtomicBoolean(false);
        var version = new AtomicReference<>(10L);
        var cache = new PermissionCatalogCache(
                loadedAt -> {
                    if (fail.get()) {
                        throw new RuntimeException("transient DB error");
                    }
                    long v = version.get();
                    return new VersionedRead(v, v, catalog(v, loadedAt));
                },
                clock);

        assertThat(cache.currentSnapshot().catalogVersion()).isEqualTo(10L);

        // Simulate afterCommit hook inside a Spring transaction synchronization
        fail.set(true);
        version.set(11L);
        TransactionSynchronizationManager.initSynchronization();
        try {
            cache.scheduleReloadAfterCommit();
            // Before commit, cache still serves v10
            assertThat(cache.isDirty()).isFalse();
            for (var sync : TransactionSynchronizationManager.getSynchronizations()) {
                sync.afterCommit();
            }
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }

        // afterCommit reload failed -> marked dirty, next request fails closed 503
        assertThat(cache.isDirty()).isTrue();
        assertThatThrownBy(cache::currentSnapshot)
                .isInstanceOfSatisfying(AuthzException.class, ex -> {
                    assertThat(ex.status()).isEqualTo(503);
                    assertThat(ex.errorCode()).isEqualTo("DEPENDENCY_UNAVAILABLE");
                });

        // Once DB recovers, next currentSnapshot() self-heals to v11 and clears dirty
        fail.set(false);
        var recovered = cache.currentSnapshot();
        assertThat(recovered.catalogVersion()).isEqualTo(11L);
        assertThat(cache.isDirty()).isFalse();
    }

    @Test
    void lazyExpiryRefreshesAfter30SecondsWithoutBackgroundThread() {
        var clock = new MutableClock(Instant.parse("2026-12-09T00:00:00Z"));
        var loads = new AtomicInteger();
        var version = new AtomicReference<>(5L);
        var cache = new PermissionCatalogCache(
                loadedAt -> {
                    loads.incrementAndGet();
                    long v = version.get();
                    return new VersionedRead(v, v, catalog(v, loadedAt));
                },
                clock);

        assertThat(cache.currentSnapshot().catalogVersion()).isEqualTo(5L);
        assertThat(loads.get()).isEqualTo(1);

        // At +29s -> still cached (0 reload)
        clock.advanceSeconds(29);
        version.set(6L);
        assertThat(cache.currentSnapshot().catalogVersion()).isEqualTo(5L);
        assertThat(loads.get()).isEqualTo(1);

        // At +30s -> lazy refresh picks up out-of-band SQL change v6
        clock.advanceSeconds(1);
        assertThat(cache.currentSnapshot().catalogVersion()).isEqualTo(6L);
        assertThat(loads.get()).isEqualTo(2);

        // Same version at next +30s refreshes loadedAt so subsequent request does not loop DB reads
        clock.advanceSeconds(30);
        assertThat(cache.currentSnapshot().catalogVersion()).isEqualTo(6L);
        assertThat(loads.get()).isEqualTo(3);
        assertThat(cache.currentSnapshot().catalogVersion()).isEqualTo(6L);
        assertThat(loads.get()).isEqualTo(3);
    }

    @Test
    void markDirtyDuringInFlightReloadIsNotErased() {
        var clock = new MutableClock(Instant.parse("2026-12-09T00:00:00Z"));
        var version = new AtomicReference<>(10L);
        var cacheRef = new AtomicReference<PermissionCatalogCache>();
        var triggerDirtyOnce = new AtomicBoolean(true);

        var cache = new PermissionCatalogCache(
                loadedAt -> {
                    long v = version.get();
                    if (triggerDirtyOnce.compareAndSet(true, false)) {
                        // Simulate concurrent commit marking dirty while reload is still reading older v10
                        version.set(11L);
                        cacheRef.get().markDirty();
                    }
                    return new VersionedRead(v, v, catalog(v, loadedAt));
                },
                clock);
        cacheRef.set(cache);

        // First load returned v10 while markDirty() bumped dirtyEpoch -> dirty MUST remain true!
        assertThat(cache.currentSnapshot().catalogVersion()).isEqualTo(10L);
        assertThat(cache.isDirty()).isTrue();

        // Next call reloads immediately and picks up v11, clearing dirty cleanly
        assertThat(cache.currentSnapshot().catalogVersion()).isEqualTo(11L);
        assertThat(cache.isDirty()).isFalse();
    }

    private static PermissionCatalog catalog(long version, Instant loadedAt) {
        return new PermissionCatalog(version, loadedAt, Map.of(), Map.of(), Map.of(), Map.of());
    }

    private static final class MutableClock extends Clock {
        private Instant current;

        MutableClock(Instant start) {
            this.current = start;
        }

        void advanceSeconds(long seconds) {
            this.current = this.current.plusSeconds(seconds);
        }

        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return current;
        }
    }
}
