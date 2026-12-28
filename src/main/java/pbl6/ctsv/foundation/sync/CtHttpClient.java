package pbl6.ctsv.foundation.sync;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.util.function.Consumer;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Flow.Subscription;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Bounded response subscriber and a whole-request deadline; no credentials in errors/logs. */
public class CtHttpClient implements AutoCloseable {

    private static final Logger LOG = LoggerFactory.getLogger(CtHttpClient.class);
    private static final Duration COMPLETE_READ_TIMEOUT = Duration.ofSeconds(5);
    private static final Duration COMPLETE_TOTAL_BUDGET = Duration.ofSeconds(10);

    public static final class RemoteFailure extends RuntimeException {
        public final int status;
        public final String code;

        RemoteFailure(int status, String code) {
            super(code == null ? "Remote HTTP " + status : code);
            this.status = status;
            this.code = code;
        }
    }

    private final HttpClient client;
    private final ObjectMapper json = new ObjectMapper()
            .enable(com.fasterxml.jackson.core.JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
            .enable(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    private final CtSchema schema;
    private final URI base;
    private final String resource;
    private final String path;
    private final String key;
    private final int limit;
    private final long maxBytes;
    private final Duration timeout;

    static void validateBaseUrl(URI uri) {
        if (uri == null || uri.getHost() == null || uri.getUserInfo() != null
                || uri.getQuery() != null || uri.getFragment() != null) {
            throw new IllegalArgumentException("Valid ctsv.sync.base-url without userInfo/query/fragment is required");
        }
        boolean isHttps = "https".equalsIgnoreCase(uri.getScheme());
        boolean isLoopbackHttp = "http".equalsIgnoreCase(uri.getScheme())
                && Set.of("localhost", "127.0.0.1", "::1", "[::1]").contains(uri.getHost().toLowerCase(java.util.Locale.ROOT));
        if (!isHttps && !isLoopbackHttp) {
            throw new IllegalArgumentException("Service credential requires HTTPS outside loopback");
        }
    }

    public CtHttpClient(URI base, String resource, String key, int limit) {
        if (key == null || key.isBlank()) {
            throw new IllegalArgumentException("Service credential required");
        }
        validateBaseUrl(base);
        this.base = base;
        this.resource = resource;
        this.key = key;
        if (!SyncResourceRegistry.contains(resource)) {
            throw new IllegalArgumentException("Invalid approved resource/limit");
        }
        var entry = SyncResourceRegistry.entry(resource);
        if (limit < 1 || limit > entry.maxLimit()) {
            throw new IllegalArgumentException("Invalid approved resource/limit");
        }
        path = entry.sourceUrl();
        maxBytes = entry.maxBytes();
        timeout = Duration.ofSeconds(entry.deadlineSeconds() + 10);
        this.limit = limit;
        schema = CtSchema.forResource(resource);
        var builder = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5));
        if (URI.create("https://daotao-api:9443").equals(base)) {
            builder.sslContext(integrationTls());
        }
        client = builder.build();
    }

    private static javax.net.ssl.SSLContext integrationTls() {
        try {
            var trust = java.security.KeyStore.getInstance(new java.io.File("/run/ctsv/sis-trust.p12"),
                    System.getenv("CTSV_SYNC_TRUSTPASSWORD").toCharArray());
            var managers = javax.net.ssl.TrustManagerFactory.getInstance(
                    javax.net.ssl.TrustManagerFactory.getDefaultAlgorithm());
            managers.init(trust);
            var context = javax.net.ssl.SSLContext.getInstance("TLS");
            context.init(null, managers.getTrustManagers(), null);
            return context;
        } catch (java.security.GeneralSecurityException | java.io.IOException ex) {
            throw new IllegalStateException("Cannot load SIS truststore", ex);
        }
    }

    public JsonNode full() {
        return firstPage(null, null, null);
    }

    JsonNode firstPage(DurableSyncStore.Checkpoint cp, Consumer<String> beforeRetry, Runnable beforeGet) {
        String prefix = cp == null ? "?" : "?since_version=" + cp.version() + "&source_epoch=" + cp.epoch() + "&";
        return fetch(prefix + "limit=" + limit, beforeRetry, beforeGet);
    }

    public JsonNode next(String cursor) {
        return next(cursor, null);
    }

    JsonNode next(String cursor, Runnable beforeGet) {
        return fetch("?cursor=" + URLEncoder.encode(cursor, StandardCharsets.UTF_8), null, beforeGet);
    }

    /**
     * Best-effort completion callback bounded by an independent short deadline (connect 5s, read 5s,
     * max 1 retry, total <= 10s). Never throws and never logs service credentials.
     */
    public void completeBestEffort(UUID exportId, UUID sourceEpoch) {
        if (exportId == null || sourceEpoch == null) {
            return;
        }
        URI targetUri = base.resolve(path + "/exports/" + exportId + "/complete?source_epoch=" + sourceEpoch);
        long readTimeoutMs = Math.max(1L, completeTimeout().toMillis());
        long deadlineNanos = System.nanoTime() + Math.max(readTimeoutMs, completeTotalBudget().toNanos() / 1_000_000L) * 1_000_000L;

        for (int attempt = 0; attempt < 2; attempt++) {
            if (Thread.currentThread().isInterrupted()) {
                LOG.warn("Best-effort export completion skipped due to interrupt for resource={} exportId={}",
                        resource, exportId);
                return;
            }
            long remainingMs = TimeUnit.NANOSECONDS.toMillis(deadlineNanos - System.nanoTime());
            if (remainingMs <= 0L) {
                LOG.warn("Best-effort export completion budget exhausted for resource={} exportId={}",
                        resource, exportId);
                return;
            }
            long attemptTimeoutMs = Math.min(readTimeoutMs, remainingMs);
            CompletableFuture<HttpResponse<byte[]>> future = null;
            try {
                var request = HttpRequest.newBuilder(targetUri)
                        .POST(HttpRequest.BodyPublishers.noBody())
                        .timeout(Duration.ofMillis(attemptTimeoutMs))
                        .header("X-Service-Key", key)
                        .build();
                future = client.sendAsync(request, info -> new BoundedBody(65536));
                var response = future.get(attemptTimeoutMs, TimeUnit.MILLISECONDS);
                int status = response.statusCode();
                if (status == 200) {
                    return;
                }
                boolean retryable = status == 502 || status == 503 || status == 504;
                if (retryable && attempt == 0) {
                    pauseComplete(attempt);
                    continue;
                }
                LOG.warn("Best-effort export completion returned status={} for resource={} exportId={}",
                        status, resource, exportId);
                return;
            } catch (InterruptedException e) {
                if (future != null) {
                    future.cancel(true);
                }
                Thread.currentThread().interrupt();
                LOG.warn("Best-effort export completion interrupted for resource={} exportId={}", resource, exportId);
                return;
            } catch (TimeoutException | ExecutionException | RuntimeException e) {
                if (future != null) {
                    future.cancel(true);
                }
                if (attempt == 0) {
                    pauseComplete(attempt);
                    continue;
                }
                LOG.warn("Best-effort export completion failed ({}) for resource={} exportId={}",
                        e.getClass().getSimpleName(), resource, exportId);
                return;
            }
        }
    }

    protected Duration completeTimeout() {
        return COMPLETE_READ_TIMEOUT;
    }

    protected Duration completeTotalBudget() {
        return COMPLETE_TOTAL_BUDGET;
    }

    protected void pauseComplete(int attempt) {
        try {
            Thread.sleep(250L);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    protected void pause(int attempt) {
        try {
            Thread.sleep((attempt == 0 ? 1000 : 2000) + ThreadLocalRandom.current().nextInt(101));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Sync interrupted", e);
        }
    }

    private JsonNode fetch(String query, Consumer<String> beforeRetry, Runnable beforeGet) {
        for (int attempt = 0; attempt < 3; attempt++) {
            CompletableFuture<HttpResponse<byte[]>> future = null;
            try {
                var request = HttpRequest.newBuilder(base.resolve(path + query))
                        .GET()
                        .timeout(timeout)
                        .header("X-Service-Key", key)
                        .build();
                // The lease can expire during backoff, even after the failure was audited.
                if (beforeGet != null) {
                    beforeGet.run();
                }
                future = client.sendAsync(request, info -> new BoundedBody(info.statusCode() == 200 ? maxBytes : 65536));
                var response = future.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
                if (response.statusCode() != 200) {
                    if (response.statusCode() == 502 || response.statusCode() == 504) {
                        if (attempt < 2) {
                            if (beforeRetry != null) beforeRetry.accept("SOURCE_UNAVAILABLE");
                            pause(attempt);
                            continue;
                        }
                        throw new RemoteFailure(response.statusCode(), null);
                    }
                    JsonNode problem;
                    try {
                        problem = json.readTree(response.body());
                    } catch (IOException e) {
                        throw new IllegalArgumentException("Invalid source ProblemDetail");
                    }
                    for (String field : List.of("type", "title", "detail", "instance", "code", "traceId")) {
                        if (!problem.path(field).isTextual()) {
                            throw new IllegalArgumentException("Invalid source ProblemDetail");
                        }
                    }
                    String code = problem.path("code").textValue();
                    Map<String, Integer> codes = Map.ofEntries(
                            Map.entry("INVALID_REQUEST", 400),
                            Map.entry("INVALID_SERVICE_KEY", 401),
                            Map.entry("SERVICE_FORBIDDEN", 403),
                            Map.entry("EXPORT_EXPIRED", 409),
                            Map.entry("FULL_SYNC_REQUIRED", 409),
                            Map.entry("SOURCE_EPOCH_CHANGED", 409),
                            Map.entry("SOURCE_LINEAGE_INVALID", 409),
                            Map.entry("SYNC_NOT_READY", 503),
                            Map.entry("SOURCE_UNAVAILABLE", 503),
                            Map.entry("EXPORT_LIMIT_EXCEEDED", 503),
                            Map.entry("EXPORT_CAPACITY_EXCEEDED", 503));
                    if (!response.headers().firstValue("Content-Type").orElse("").startsWith("application/problem+json")
                            || !problem.path("status").isInt()
                            || problem.path("status").asInt() != response.statusCode()
                            || !Objects.equals(codes.get(code), response.statusCode())) {
                        throw new IllegalArgumentException("Invalid source error status/code");
                    }
                    UUID.fromString(problem.path("traceId").asText());
                    boolean retry = response.statusCode() == 503
                            && Set.of("SOURCE_UNAVAILABLE", "EXPORT_CAPACITY_EXCEEDED").contains(code);
                    if (retry && attempt < 2) {
                        if (beforeRetry != null) beforeRetry.accept(code);
                        pause(attempt);
                        continue;
                    }
                    throw new RemoteFailure(response.statusCode(), code);
                }
                if (!response.headers().firstValue("Content-Type").orElse("").startsWith("application/json")
                        || !response.headers().firstValue("Cache-Control").orElse("").contains("no-store")) {
                    throw new IllegalArgumentException("Invalid source response headers");
                }
                JsonNode page;
                try {
                    page = json.readTree(response.body());
                } catch (IOException e) {
                    throw new IllegalArgumentException("Invalid source JSON");
                }
                try {
                    schema.validate(page);
                } catch (IllegalArgumentException invalidSchema) {
                    releaseMultiPageExportOnSchemaError(page);
                    throw invalidSchema;
                }
                return page;
            } catch (RemoteFailure | IllegalArgumentException e) {
                throw e;
            } catch (ExecutionException e) {
                if (e.getCause() instanceof IllegalArgumentException) {
                    throw new IllegalArgumentException("Source response exceeds approved byte bound");
                }
                if (attempt == 2) {
                    throw new IllegalStateException("Source connection failed after three calls");
                }
                if (beforeRetry != null) beforeRetry.accept("SOURCE_UNAVAILABLE");
                pause(attempt);
            } catch (TimeoutException e) {
                if (future != null) {
                    future.cancel(true);
                }
                if (attempt == 2) {
                    throw new IllegalStateException("Source deadline exceeded after three calls");
                }
                if (beforeRetry != null) beforeRetry.accept("SOURCE_UNAVAILABLE");
                pause(attempt);
            } catch (InterruptedException e) {
                if (future != null) {
                    future.cancel(true);
                }
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Sync interrupted");
            }
        }
        throw new IllegalStateException("Source retries exhausted");
    }

    private void releaseMultiPageExportOnSchemaError(JsonNode page) {
        if (page == null || !page.isObject() || page.path("next_cursor").isNull() || page.path("next_cursor").isMissingNode()) {
            return;
        }
        UUID exportId = parseUuidOrNull(page.path("export_id").textValue());
        UUID epoch = parseUuidOrNull(page.path("source_epoch").textValue());
        if (exportId != null && epoch != null) {
            completeBestEffort(exportId, epoch);
        }
    }

    static UUID parseUuidOrNull(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static final class BoundedBody implements HttpResponse.BodySubscriber<byte[]> {
        private final long max;
        private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        private final CompletableFuture<byte[]> result = new CompletableFuture<>();
        private Subscription subscription;

        BoundedBody(long max) {
            this.max = max;
        }

        @Override
        public CompletionStage<byte[]> getBody() {
            return result;
        }

        @Override
        public void onSubscribe(Subscription s) {
            subscription = s;
            s.request(1);
        }

        @Override
        public void onNext(List<ByteBuffer> buffers) {
            try {
                for (var buffer : buffers) {
                    if (buffer.remaining() > max - bytes.size()) {
                        subscription.cancel();
                        result.completeExceptionally(new IllegalArgumentException("Bounded body exceeded"));
                        return;
                    }
                    byte[] part = new byte[buffer.remaining()];
                    buffer.get(part);
                    bytes.write(part);
                }
                subscription.request(1);
            } catch (IOException e) {
                subscription.cancel();
                result.completeExceptionally(e);
            }
        }

        @Override
        public void onError(Throwable e) {
            result.completeExceptionally(e);
        }

        @Override
        public void onComplete() {
            result.complete(bytes.toByteArray());
        }
    }

    @Override
    public void close() {
        client.close();
    }
}
