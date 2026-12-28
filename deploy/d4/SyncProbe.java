import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;

/** D4 and S3 isolated rehearsals. No redirects, credentials in arguments, response dumps or direct ledger writes. */
public final class SyncProbe {
    static final List<String> DAG = List.of(
            "units", "ethnicities", "nationalities", "localities", "plans", "cohorts", "national-majors",
            "reference-values", "staff", "programs", "classes", "students", "class-advisors", "class-officers",
            "class-merges", "courses", "course-sections", "curriculum-items", "academic-results",
            "conduct-class-assignments", "course-results", "tuition-paid-lines", "tuition-due-lines",
            "rooms", "room-usage", "room-locks", "room-lock-details");
    private static final String BASE = "http://ctsv-api:8080/api/";
    private static final String SYNC = "ctsv/nen-tang/quan-tri/dong-bo/";
    private static final String RESOURCE = "nationalities";
    private static final ObjectMapper JSON = new ObjectMapper();
    private final HttpClient client;
    private String token;
    private String cookie;
    private final String epoch = UUID.fromString(env("SIS_SOURCE_EPOCH")).toString();
    private final String source = env("SOURCE_CODE");

    private SyncProbe(HttpClient client, String token, String cookie) {
        this.client = client;
        this.token = token;
        this.cookie = cookie;
    }

    private static void check(boolean condition, String name) {
        if (!condition) throw new AssertionError(name);
    }

    private static String env(String name) {
        String value = System.getenv(name);
        check(value != null && !value.isBlank(), name);
        return value;
    }

    private static HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create(BASE + path)).timeout(Duration.ofSeconds(60))
                .header("Origin", env("CTSV_AUTH_ORIGINS")).header("X-CSRF-Protection", "1")
                .header("Content-Type", "application/json");
    }

    private static JsonNode read(HttpResponse<byte[]> response, int expected) {
        JsonNode json;
        try {
            json = JSON.readTree(response.body());
        } catch (IOException invalid) {
            throw new AssertionError("Unexpected JSON, HTTP " + response.statusCode());
        }
        check(response.statusCode() == expected, "HTTP " + response.statusCode() + " " + json.path("errorCode").asText());
        return json;
    }

    public static void main(String[] args) throws Exception {
        if (args.length == 1 && "expired".equals(args[0])) {
            checkRetention();
            System.out.println("D4 expired HTTP 409 FULL_SYNC_REQUIRED");
            return;
        }
        check(args.length == 1 && "SIMULATED".equals(env("SOURCE_CODE"))
                && "https://ctsv.home.arpa".equals(env("CTSV_AUTH_ORIGINS")), "D4 target");
        try (var client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
                .followRedirects(HttpClient.Redirect.NEVER).connectTimeout(Duration.ofSeconds(5)).build()) {
            var body = JSON.writeValueAsBytes(Map.of("username",env("CTSV_AUTH_BOOTSTRAP_USERNAME"),
                    "password",env("CTSV_AUTH_BOOTSTRAP_PASSWORD")));
            var login = request("xac-thuc/dang-nhap").POST(HttpRequest.BodyPublishers.ofByteArray(body)).build();
            var response = client.send(login, HttpResponse.BodyHandlers.ofByteArray());
            var jwt = read(response, 200).path("accessToken").asText();
            String cookie = response.headers().firstValue("Set-Cookie").orElseThrow().split(";", 2)[0];
            var probe = new SyncProbe(client, jwt, cookie);
            try {
                check(!jwt.isBlank(), "missing token");
                probe.run(args[0]);
            } finally {
                var logout = request("xac-thuc/dang-xuat").header("Cookie", probe.cookie)
                        .POST(HttpRequest.BodyPublishers.noBody()).build();
                check(client.send(logout, HttpResponse.BodyHandlers.discarding()).statusCode() == 204, "logout");
            }
        }
        System.out.println((args[0].startsWith("s3-") ? "S3 " : "D4 ") + args[0] + " OK");
    }

    // An old read request never changes the SQL retention setting or any CTSV checkpoint.
    private static void checkRetention() throws Exception {
        var path = System.getenv().getOrDefault("D4_CT_PATH","quoc-tich");
        check(path.matches("[a-z0-9-]+"), "SIS resource path");
        var epoch = UUID.fromString(env("SIS_SOURCE_EPOCH")).toString();
        var uri = URI.create("https://daotao-api:9443/api/dao-tao/" + path + "?since_version=0&source_epoch=" + epoch);
        var trust = KeyStore.getInstance("PKCS12");
        trust.load(null, null);
        try (var stream = Files.newInputStream(Path.of("/run/ctsv/daotao-api.crt"))) {
            var leaf = (X509Certificate) CertificateFactory.getInstance("X.509").generateCertificate(stream);
            leaf.checkValidity();
            trust.setCertificateEntry("sis", leaf);
        }
        var managers = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        managers.init(trust);
        var context = SSLContext.getInstance("TLS");
        context.init(null, managers.getTrustManagers(), null);
        try (var direct = HttpClient.newBuilder().sslContext(context).followRedirects(HttpClient.Redirect.NEVER)
                .connectTimeout(Duration.ofSeconds(5)).build()) {
            var get = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(60))
                    .header("X-Service-Key",env("SIS_CT26_SERVICEKEYS_CTSV")).GET().build();
            var response = direct.send(get,HttpResponse.BodyHandlers.ofByteArray());
            expired(response.statusCode(), read(response,response.statusCode()));
        }
    }

    static void expired(int status, JsonNode page) {
        if (status == 200 && "incremental".equals(page.path("mode").asText())) {
            throw new AssertionError("since_version=0 remains valid. Expiry not observed.");
        }
        check(status == 409 && "FULL_SYNC_REQUIRED".equals(page.path("code").asText()),
                "CT retention response HTTP " + status);
    }

    private HttpRequest.Builder api(String path) {
        return request(SYNC + path).header("Authorization", "Bearer " + token);
    }

    private JsonNode get(String path) throws Exception {
        return read(client.send(api(path).GET().build(), HttpResponse.BodyHandlers.ofByteArray()), 200);
    }

    private HttpRequest command(boolean all, String task) throws IOException {
        var reason = task.startsWith("s3-") ? "S3 demo " + task : "D4 demo " + task;
        var body = JSON.createObjectNode().put("scope", all ? "ALL" : "CUSTOM").put("reason",reason);
        if (!all) body.putArray("resources").add(RESOURCE);
        return api("goi").header("Idempotency-Key", UUID.randomUUID().toString())
                .POST(HttpRequest.BodyPublishers.ofByteArray(JSON.writeValueAsBytes(body))).build();
    }

    private static void inventory(JsonNode overview, String source, boolean configured) {
        JsonNode info = overview.path("source");
        check(info.path("active").asBoolean() && info.path("configured").isBoolean()
                && info.path("configured").asBoolean() == configured
                && source.equals(info.path("sourceCode").asText()), "source identity or mode");
        check(overview.path("activeGroups").isArray() && overview.path("activeGroups").isEmpty(), "active groups");
        ordered(overview.path("resources"), DAG);
    }

    private static void ordered(JsonNode rows, List<String> expected) {
        check(rows.isArray() && rows.size() == expected.size(), "resource count");
        for (int i = 0; i < expected.size(); ++i) {
            String resource = expected.get(i);
            check(resource.equals(rows.get(i).path("resource").asText())
                    && rows.get(i).path("dagOrder").asInt() == DAG.indexOf(resource) + 1, "DAG " + resource);
        }
    }

    static void verify(JsonNode overview, String source, String epoch, boolean configured, boolean clean) {
        inventory(overview, source, configured);
        var readiness = overview.path("readiness");
        check(readiness.path("readyCount").asInt() == DAG.size()
                && readiness.path("epochConsistent").asBoolean() && epoch.equals(readiness.path("sourceEpoch").asText()),
                "readiness or epoch");
        for (String key : List.of("dirtyCount","missingCount","runningCount","errorCount")) {
            if (clean || !"errorCount".equals(key)) check(readiness.path(key).asInt(-1) == 0, key);
        }
        for (var row : overview.path("resources")) {
            var cp = row.path("checkpoint");
            check(row.path("readEligible").asBoolean() && !row.path("dirty").asBoolean(true)
                    && epoch.equals(cp.path("sourceEpoch").asText()) && cp.path("ctVersion").asLong(-1) >= 0,
                    row.path("resource").asText() + " checkpoint");
        }
        check(version(overview,"tuition-paid-lines") == version(overview,"tuition-due-lines"), "tuition cut");
    }

    private static long version(JsonNode overview, String resource) {
        return overview.path("resources").path(DAG.indexOf(resource)).path("checkpoint").path("ctVersion").asLong(-1);
    }

    private JsonNode waitFor(String group, boolean s3) throws Exception {
        var limit = System.nanoTime() + Duration.ofMinutes(s3 ? 45 : 6).toNanos();
        var renew = System.nanoTime() + Duration.ofMinutes(10).toNanos();
        while (System.nanoTime() < limit) {
            if (s3 && System.nanoTime() >= renew) {
                var refresh = request("xac-thuc/lam-moi-token").header("Cookie", cookie)
                        .POST(HttpRequest.BodyPublishers.noBody()).build();
                var response = client.send(refresh, HttpResponse.BodyHandlers.ofByteArray());
                token = read(response,200).path("accessToken").asText();
                cookie = response.headers().firstValue("Set-Cookie").orElseThrow().split(";",2)[0];
                check(!token.isBlank(), "missing refresh token");
                renew = System.nanoTime() + Duration.ofMinutes(10).toNanos();
            }
            var detail = get("goi/" + group);
            check(group.equals(detail.path("groupId").asText()), "group id");
            if (!"RUNNING".equals(detail.path("status").asText())) {
                for (var item : detail.path("items")) {
                    System.out.printf("%s %s rows=%d %s%n", item.path("resource").asText(), item.path("status").asText(),
                            item.path("processedRows").asLong(), item.path("errorCode").asText(""));
                }
                return detail;
            }
            Thread.sleep(s3 ? 3000 : 750);
        }
        throw new AssertionError("group did not settle");
    }

    private static void rejected(HttpResponse<byte[]> response, String code) {
        check(code.equals(read(response,409).path("errorCode").asText()), code);
    }

    static void interrupted(JsonNode detail) {
        check("INTERRUPTED".equals(detail.path("status").asText())
                && "D4 demo interrupt".equals(detail.path("reason").asText()), "interrupted command");
        boolean unfinished = false;
        for (var row : detail.path("items")) {
            var status = row.path("status").asText();
            check(Set.of("SUCCESS", "INTERRUPTED", "SKIPPED").contains(status), "undrained item");
            unfinished |= !"SUCCESS".equals(status);
        }
        check(unfinished, "expected work interrupted");
    }

    static void verifyS3Terms(JsonNode page) {
        var rows = page.path("items");
        check(page.path("totalElements").asInt() == 3 && rows.isArray() && rows.size() == 3,
                "S3 semester count");
        check(rows.findValuesAsText("code").equals(List.of("2510","2520","2610")), "S3 semester codes");
    }

    private void run(String operation) throws Exception {
        var task = switch (operation) {
            case "s3-initial" -> "full";
            case "s3-repeat" -> "resume";
            case "s3-delta" -> "delta";
            case "s3-offline" -> "verify";
            default -> operation;
        };
        boolean enabled = !"disabled".equals(task);
        JsonNode before = get("tong-quan");
        inventory(before, source, enabled);
        if ("interrupted".equals(task)) {
            var group = UUID.fromString(before.path("latestGroup").path("groupId").asText()).toString();
            var detail = get("goi/" + group);
            ordered(detail.path("items"), DAG);
            interrupted(detail);
            System.out.println("interrupted group=" + group);
            return;
        }
        if ("verify".equals(task)) {
            verify(before, source, epoch, true, true);
            if ("s3-offline".equals(operation)) {
                var lookup = request("ctsv/nen-tang/danh-muc?kind=semesters")
                        .header("Authorization", "Bearer " + token).GET().build();
                verifyS3Terms(read(client.send(lookup,HttpResponse.BodyHandlers.ofByteArray()),200));
                System.out.println("Read 3 semesters from Foundation without SIS");
            }
            return;
        }
        if ("s3-repeat".equals(operation)) verify(before, source, epoch, true, true);
        boolean all = Set.of("full", "resume", "concurrent", "interrupt").contains(task);
        var expectedError = switch (task) {
            case "offline", "tls" -> Set.of("SOURCE_UNAVAILABLE","SYNC_PROVIDER_UNAVAILABLE");
            case "epoch" -> Set.of("SOURCE_EPOCH_CHANGED");
            case "forbidden" -> Set.of("SERVICE_FORBIDDEN");
            case "full", "resume", "delta", "disabled", "concurrent", "recover", "interrupt" -> Set.<String>of();
            default -> throw new IllegalArgumentException("unsupported task");
        };
        if ("full".equals(task)) {
            check(before.path("readiness").path("missingCount").asInt() == DAG.size(), "already bootstrapped");
        } else if (!"resume".equals(task)) {
            verify(before, source, epoch, enabled, "disabled".equals(task) || "concurrent".equals(task));
        }
        var request = command(all, operation);
        var handler = HttpResponse.BodyHandlers.ofByteArray();
        if (!enabled) {
            rejected(client.send(request, handler), "SYNC_SOURCE_NOT_OPEN");
            var after = get("tong-quan");
            verify(after, source, epoch, false, true);
            check(after.path("latestGroup").equals(before.path("latestGroup")), "unexpected dispatch");
            return;
        }
        var pending = client.sendAsync(request,handler);
        if ("concurrent".equals(task)) {
            var second = command(true, task);
            var other = client.sendAsync(second, handler);
            if (pending.get().statusCode() == 409) {
                rejected(pending.get(), "SYNC_SCOPE_OVERLAP");
                pending = other;
                request = second;
            } else {
                rejected(other.get(), "SYNC_SCOPE_OVERLAP");
            }
        }
        var response = pending.get();
        var accepted = read(response,202);
        var group = UUID.fromString(accepted.path("groupId").asText()).toString();
        check(response.headers().firstValue("Idempotency-Replayed").orElseThrow().equals("false"), "new command");
        // The caller stops CTSV only after this probe has logged out and exited successfully.
        System.out.println("group=" + group);
        if ("interrupt".equals(task)) return;
        var replay = client.send(request, handler);
        check(replay.headers().firstValue("Idempotency-Replayed").orElseThrow().equals("true")
                && read(replay,202).equals(accepted), "idempotent replay");
        var result = waitFor(group, operation.startsWith("s3-"));
        var items = result.path("items");
        ordered(items, all ? DAG : List.of(RESOURCE));
        var after = get("tong-quan");
        if (!expectedError.isEmpty()) {
            check("FAILED".equals(result.path("status").asText()) && "FAILED".equals(items.get(0).path("status").asText())
                    && expectedError.contains(items.get(0).path("errorCode").asText()), "expected provider failure");
            verify(after, source, epoch, true, false);
            for (String key : DAG) check(version(before,key) == version(after,key), "checkpoint moved " + key);
            return;
        }
        check("SUCCESS".equals(result.path("status").asText()), "group failure");
        for (var item : items) check("SUCCESS".equals(item.path("status").asText()), "item failure");
        verify(after, source, epoch, true, true);
        if ("full".equals(task)) {
            for (var row : after.path("resources")) check("full".equals(row.path("lastMode").asText()), "initial full");
        }
        if ("delta".equals(task)) {
            var row = after.path("resources").get(DAG.indexOf(RESOURCE));
            check(version(after,RESOURCE) > version(before,RESOURCE) && "incremental".equals(row.path("lastMode").asText())
                    && items.get(0).path("processedRows").asLong(-1) == 1, "incremental delta");
        }
    }
}
