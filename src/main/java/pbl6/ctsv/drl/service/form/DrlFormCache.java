package pbl6.ctsv.drl.service.form;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.LongFunction;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.drl.dto.form.DrlFormResponse.Detail;

/** Bounded insertion-order snapshots; only concurrent reads of the same version wait for each other. */
final class DrlFormCache {
    private static final int CAPACITY = 64;
    private final AtomicReference<Map<Long, Detail>> ready = new AtomicReference<>(Map.of());
    private final ConcurrentHashMap<Long, CompletableFuture<Detail>> loading = new ConcurrentHashMap<>();
    private final LongFunction<Detail> load;

    DrlFormCache(LongFunction<Detail> load) {
        this.load = load;
    }

    Detail read(long id) {
        // A writer may see a newly sealed form that can still roll back. Never publish or join that read.
        if (TransactionSynchronizationManager.isActualTransactionActive()
                && !TransactionSynchronizationManager.isCurrentTransactionReadOnly()) {
            return load.apply(id);
        }
        Detail hit = ready.get().get(id);
        if (hit != null) {
            return hit;
        }

        var pending = new CompletableFuture<Detail>();
        var existing = loading.putIfAbsent(id, pending);
        if (existing != null) {
            return await(existing);
        }
        try {
            // Another load may have finished between the first lookup and reserving this ID.
            Detail detail = ready.get().get(id);
            if (detail == null) {
                detail = load.apply(id);
                publish(id, detail);
            }
            pending.complete(detail);
            return detail;
        } catch (RuntimeException | Error failure) {
            pending.completeExceptionally(failure);
            throw failure;
        } finally {
            loading.remove(id, pending);
        }
    }

    private synchronized void publish(long id, Detail detail) {
        var next = new LinkedHashMap<>(ready.get());
        if (next.size() == CAPACITY) {
            next.pollFirstEntry();
        }
        next.put(id, detail);
        ready.set(Collections.unmodifiableMap(next));
    }

    private static Detail await(CompletableFuture<Detail> pending) {
        try {
            return pending.join();
        } catch (CompletionException failure) {
            if (failure.getCause() instanceof RuntimeException cause) {
                throw cause;
            }
            throw failure;
        }
    }
}
