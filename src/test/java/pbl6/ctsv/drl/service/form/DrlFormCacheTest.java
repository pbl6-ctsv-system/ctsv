package pbl6.ctsv.drl.service.form;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.drl.dto.form.DrlFormResponse.Criterion;
import pbl6.ctsv.drl.dto.form.DrlFormResponse.Detail;
import pbl6.ctsv.drl.dto.form.DrlFormResponse.Group;
import pbl6.ctsv.drl.dto.form.DrlFormResponse.Rating;
import pbl6.ctsv.drl.exception.DrlProblem;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DrlFormCacheTest {
    @Test
    void retainsAtMost64ImmutableVersions() {
        var cache = new DrlFormCache(DrlFormCacheTest::version);
        var first = cache.read(1);
        for (long id = 2; id <= 64; id++) {
            assertThat(cache.read(id).formVersionId()).isEqualTo(Long.toString(id));
        }
        assertThat(cache.read(1)).isSameAs(first);
        cache.read(65);
        assertThat(cache.read(1)).isNotSameAs(first);
    }

    @Test
    void aMissingOrFailedLoadDoesNotPoisonTheNextRead() {
        var calls = new AtomicInteger();
        var cache = new DrlFormCache(id -> switch (calls.incrementAndGet()) {
            case 1 -> throw DrlProblem.notFound();
            case 2 -> throw new IllegalStateException("load failed");
            default -> version(id);
        });
        assertThatThrownBy(() -> cache.read(8)).isInstanceOf(DrlProblem.class);
        assertThatThrownBy(() -> cache.read(8)).isInstanceOf(IllegalStateException.class);
        assertThat(cache.read(8)).isEqualTo(version(8));
        assertThat(cache.read(8)).isEqualTo(version(8));
        assertThat(calls).hasValue(3);
    }

    @Test
    void aWriteTransactionCannotShareItsUncommittedVersion() {
        var cache = new DrlFormCache(DrlFormCacheTest::version);
        Detail pending;
        TransactionSynchronizationManager.setActualTransactionActive(true);
        try {
            pending = cache.read(5);
        } finally {
            TransactionSynchronizationManager.setActualTransactionActive(false);
        }
        var committed = cache.read(5);
        assertThat(committed).isNotSameAs(pending);
        assertThat(cache.read(5)).isSameAs(committed);
    }

    @Test
    @Timeout(10)
    void simultaneousRequestsShareOneLoadWithoutBlockingOtherVersions() throws Exception {
        var firstStarted = new CountDownLatch(1);
        var release = new CompletableFuture<Detail>();
        var loads = new AtomicInteger();
        var cache = new DrlFormCache(id -> {
            if (id == 1) {
                loads.incrementAndGet();
                firstStarted.countDown();
                return release.join();
            }
            return version(id);
        });
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var first = executor.submit(() -> cache.read(1));
            var secondStarted = new CountDownLatch(1);
            try {
                assertThat(firstStarted.await(2, TimeUnit.SECONDS)).isTrue();
                var second = executor.submit(() -> {
                    secondStarted.countDown();
                    return cache.read(1);
                });
                assertThat(secondStarted.await(2, TimeUnit.SECONDS)).isTrue();
                assertThat(executor.submit(() -> cache.read(2)).get(2, TimeUnit.SECONDS)).isEqualTo(version(2));
                assertThat(second.isDone()).isFalse();
                release.complete(version(1));
                assertThat(second.get(2, TimeUnit.SECONDS)).isSameAs(first.get(2, TimeUnit.SECONDS));
                assertThat(loads).hasValue(1);
            } finally {
                release.completeExceptionally(new IllegalStateException("test ended"));
            }
        }
    }

    @Test
    void callersCannotMutateCachedGroupsCriteriaOrThresholds() {
        var criteria = new ArrayList<>(List.of(new Criterion("7", "A", "SCORING", 3, "A", null, "0.0", null)));
        var groups = new ArrayList<>(List.of(new Group("6", 1, "Group", "0.0", criteria)));
        var ratings = new ArrayList<>(List.of(new Rating("0.0", "Zero")));
        var detail = new Detail("1", "F", 1, null, null, "Form", "0.0", null, groups, ratings);
        criteria.clear();
        groups.clear();
        ratings.clear();

        assertThat(detail.groups()).hasSize(1);
        assertThat(detail.groups().getFirst().criteria()).hasSize(1);
        assertThat(detail.ratingThresholds()).hasSize(1);
        assertThatThrownBy(detail.groups()::clear).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(detail.groups().getFirst().criteria()::clear).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(detail.ratingThresholds()::clear).isInstanceOf(UnsupportedOperationException.class);
    }

    private static Detail version(long id) {
        return new Detail(Long.toString(id), "F", 1, null, null, "Form", "10.0", null, List.of(), List.of());
    }
}
