import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.security.cert.CertificateFactory;
import java.time.Duration;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;

/** D2 synthetic fixtures only. Run on the isolated Docker network, never publish ports. */
public final class D3Probe {
    private static final String SIS = "https://daotao-api:9443/api/dao-tao/";
    private static final String CTSV = "http://ctsv-api:8080";
    private static final String AUTH = CTSV + "/api/xac-thuc/";
    private static final String PERMISSIONS = CTSV + "/api/ctsv/nen-tang/toi/quyen-han";

    public static void main(String[] args) throws Exception {
        try (var client = switch (args[0]) {
            case "sis" -> sisClient();
            case "ctsv", "ready" -> builder().build();
            default -> throw new IllegalArgumentException("sis | ctsv | ready");
        }) {
            switch (args[0]) {
                case "sis" -> sis(client);
                case "ctsv" -> ctsv(client);
                case "ready" -> send(client, request("http://127.0.0.1:8080/internal/ready"), 204);
            }
        }
    }

    private static HttpClient.Builder builder() {
        return HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(5)).followRedirects(HttpClient.Redirect.NEVER);
    }

    private static HttpClient sisClient() throws Exception {
        var trust = KeyStore.getInstance("PKCS12");
        trust.load(null, null);
        try (var in = Files.newInputStream(Path.of("/run/ctsv/daotao-api.crt"))) {
            var leaf = (java.security.cert.X509Certificate) CertificateFactory.getInstance("X.509")
                    .generateCertificate(in);
            leaf.checkValidity();
            trust.setCertificateEntry("sis", leaf);
        }
        var managers = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        managers.init(trust);
        var context = SSLContext.getInstance("TLS");
        context.init(null, managers.getTrustManagers(), null);
        return builder().sslContext(context).build();
    }

    private static void sis(HttpClient client) throws Exception {
        var key = env("SIS_CT26_SERVICEKEYS_CTSV");
        var epoch = UUID.fromString(env("SIS_SOURCE_EPOCH")).toString();
        send(client, request(SIS + "dan-toc"), 401);
        send(client, request(SIS + "don-vi").header("X-Service-Key", key), 403);
        var response = send(client, request(SIS + "dan-toc").header("X-Service-Key", key), 200);
        checkPage(response.body(), epoch);
        var id = UUID.fromString(field(response.body(), "export_id")).toString();
        var completion = request(SIS + "dan-toc/exports/" + id + "/complete?source_epoch=" + epoch)
                .header("X-Service-Key", key).POST(HttpRequest.BodyPublishers.noBody());
        var result = send(client, completion, 200).body();
        // A single-page export releases its slot before the explicit completion request.
        require(id.equals(field(result, "export_id")) && "already_completed".equals(field(result, "status"))
                && Pattern.compile("\"released\"\\s*:\\s*false\\b").matcher(result).find(), "completion");
        System.out.println("D3 SIS TLS, 401/403, D2 sample, epoch and single-page completion OK");
    }

    static void checkPage(String page, String epoch) {
        require(epoch.equals(field(page, "source_epoch")), "epoch");
        require("full".equals(field(page, "mode")), "mode");
        require("D2-SIMULATED-001".equals(field(page, "code")), "D2 fixture");
        require(Pattern.compile("\"next_cursor\"\\s*:\\s*null\\b").matcher(page).find(), "single page");
    }

    private static void ctsv(HttpClient client) throws Exception {
        send(client, request(CTSV + "/internal/ready"), 404);
        var origin = env("CTSV_AUTH_ORIGINS");
        require(origin.startsWith("https://"), "origin");
        var login = request(AUTH + "dang-nhap").header("Content-Type", "application/json")
                .header("Origin", origin);
        send(client, login.POST(HttpRequest.BodyPublishers.ofString("{}")), 403);
        var body = "{\"username\":\"" + escaped("CTSV_AUTH_BOOTSTRAP_USERNAME")
                + "\",\"password\":\"" + escaped("CTSV_AUTH_BOOTSTRAP_PASSWORD") + "\"}";
        var response = send(client, login.header("X-CSRF-Protection", "1")
                .POST(HttpRequest.BodyPublishers.ofString(body)), 200);
        var cookie = response.headers().firstValue("Set-Cookie").orElseThrow();
        try {
            checkCookie(cookie);
            var jwt = field(response.body(), "accessToken");
            var claims = new String(Base64.getUrlDecoder().decode(jwt.split("\\.")[1]), StandardCharsets.UTF_8);
            checkClaims(claims, env("CTSV_AUTH_ISSUER"), field(response.body(), "accountId"));
            var identity = env("CTSV_AUTH_ISSUER") + "|" + field(claims, "sub");
            var digest = java.security.MessageDigest.getInstance("SHA-256").digest(identity.getBytes(StandardCharsets.UTF_8));
            var bearer = "Bearer " + jwt;
            var self = send(client, request(AUTH + "toi").header("Authorization", bearer), 200);
            require(field(response.body(), "accountId").equals(field(self.body(), "accountId")), "account");
            var permissions = send(client, request(PERMISSIONS).header("Authorization", bearer), 200);
            checkPermissions(permissions.body());
            System.out.println("D3 binding SHA256 " + java.util.HexFormat.of().formatHex(digest));
        } finally {
            var logout = request(AUTH + "dang-xuat").header("Origin", origin).header("X-CSRF-Protection", "1")
                    .header("Cookie", cookie.split(";", 2)[0]).POST(HttpRequest.BodyPublishers.noBody());
            send(client, logout, 204);
        }
        System.out.println("D3 CTSV external readiness blocked, CSRF, login, cookie, issuer, audience, "
                + "authenticated self, ctsv.sync.manage and logout OK");
    }

    static void checkClaims(String claims, String issuer, String account) {
        require(issuer.equals(field(claims, "iss")), "issuer");
        require("ctsv".equals(field(claims, "aud")), "audience");
        require(account.equals(field(claims, "sub")), "subject");
    }

    static void checkPermissions(String body) {
        var permissions = Pattern.compile("\"platformPermissions\"\\s*:\\s*\\[([^\\]]*)]").matcher(body);
        require(permissions.find() && permissions.group(1).contains("\"ctsv.sync.manage\""), "ctsv.sync.manage");
    }

    static void checkCookie(String cookie) {
        var parts = Arrays.asList(cookie.split(";\\s*"));
        require(cookie.startsWith("ctsv_refresh=") && parts.containsAll(
                List.of("Path=/api/xac-thuc", "Secure", "HttpOnly", "SameSite=Strict")), "refresh cookie");
    }

    // Only unescaped scalar fields in the known synthetic response formats.
    private static String field(String json, String name) {
        var matcher = Pattern.compile("\"" + name + "\"\\s*:\\s*\"([^\"\\\\]+)\"").matcher(json);
        require(matcher.find(), "missing " + name);
        return matcher.group(1);
    }

    private static String escaped(String name) {
        var value = env(name);
        require(value.chars().noneMatch(Character::isISOControl), name);
        return value.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private static String env(String name) {
        var value = System.getenv(name);
        require(value != null && !value.isBlank(), name);
        return value;
    }

    private static HttpRequest.Builder request(String uri) {
        return HttpRequest.newBuilder(URI.create(uri)).timeout(Duration.ofSeconds(35));
    }

    private static HttpResponse<String> send(HttpClient client, HttpRequest.Builder request, int expected)
            throws Exception {
        var response = client.send(request.build(), HttpResponse.BodyHandlers.ofString());
        require(response.statusCode() == expected, response.uri().getPath() + " expected "
                + expected + " got " + response.statusCode());
        return response;
    }

    private static void require(boolean condition, String label) {
        if (!condition) throw new AssertionError(label);
    }
}
