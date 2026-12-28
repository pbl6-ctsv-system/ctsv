import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** D4 only. Login and provision through the deployed API. No direct SQL writes. */
public final class AccountProbe {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String API = "http://ctsv-api:8080/api/";
    private static final String ADMIN = "ctsv/nen-tang/quan-tri/";
    private static final String USERS = ADMIN + "nguoi-dung";
    private static final String ACCOUNTS = USERS + "/tai-khoan";
    private static final String GRANTS = ADMIN + "phan-quyen/cap-quyen";
    private static final String PERMISSIONS = "ctsv/nen-tang/toi/quyen-han";
    private static final String SPECIALIST = "D4CB03";
    private static final List<String> CODES = List.of("D4SV01", "D4SV02", "D4CB01", "D4CB02", SPECIALIST);

    private record Identity(String account, String user, String profile, String tab) {}

    public static void main(String[] args) throws Exception {
        boolean create = args.length == 1 && args[0].equals("provision");
        require(create || (args.length == 1 && args[0].equals("verify")), "choose provision or verify");
        require("https://ctsv.home.arpa".equals(env("CTSV_AUTH_ORIGINS"))
                && "https://issuer.ctsv.home.arpa".equals(env("CTSV_AUTH_ISSUER")), "D3 local settings");
        for (var code : CODES) require(env("D4_PASSWORD_" + code).length() >= 20, "short test password");
        var bindings = new LinkedHashMap<String, Identity>();
        try (var http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5))
                .followRedirects(HttpClient.Redirect.NEVER).version(HttpClient.Version.HTTP_1_1).build()) {
            try (var admin = new Session(http, env("CTSV_AUTH_BOOTSTRAP_USERNAME"), env("CTSV_AUTH_BOOTSTRAP_PASSWORD"))) {
                for (var code : CODES) {
                    String tab = code.startsWith("D4SV") ? "student" : "staff";
                    var row = find(admin.read(USERS + "?tab=" + tab + "&size=100").path("items"), code);
                    var profile = row.path("profileId").asText();
                    require(profile.matches("[1-9][0-9]*") && row.path("sourcePresent").asBoolean(), "missing source");
                    if (tab.equals("student")) {
                        require(!row.path("className").asText("").isBlank() && !row.path("facultyName").asText("").isBlank(),
                                "class or faculty missing");
                    }
                    if (!row.hasNonNull("accountId")) {
                        require(create && row.path("allowedActions").toString().contains("\"create\""), "cannot create " + code);
                        row = admin.create(ACCOUNTS, Map.of("tab", tab, "profileId", profile,
                                "initialPassword", env("D4_PASSWORD_" + code), "reason", "D4 synthetic identity"));
                    }
                    String id = UUID.fromString(row.path("accountId").asText()).toString();
                    var account = admin.read(ACCOUNTS + "/" + id);
                    require(account.path("authActive").asBoolean() && account.path("identityActive").asBoolean()
                            && account.path("ctsvAccess").asBoolean() && code.equalsIgnoreCase(account.path("username").asText())
                            && account.path("profiles").size() == 1, "inactive or ambiguous identity");
                    verifyLink(account.path("profiles").get(0), tab, profile, code);
                    String user = account.path("userId").asText();
                    require(user.matches("[1-9][0-9]*"), "invalid user id");
                    bindings.put(code, new Identity(id, user, profile, tab));
                    System.out.println("D4 verified source link " + code);
                }
                var user = bindings.get(SPECIALIST).user();
                var grants = GRANTS + "?userId=" + user + "&roleCode=cv_ctsv&moduleCode=DRL&status=ACTIVE";
                if (create && admin.read(grants).path("items").isEmpty()) {
                    admin.create(GRANTS, Map.of("userId", user, "roleCode", "cv_ctsv", "moduleCode", "DRL",
                            "effectiveFrom", Instant.now().minusSeconds(5).toString(), "reason", "D4 synthetic specialist"));
                }
                require(admin.read(grants).path("items").size() == 1, "expected one active specialist role");
            }
            for (String code : CODES) {
                var identity = bindings.get(code);
                try (var session = new Session(http, code, env("D4_PASSWORD_" + code))) {
                    require(identity.account().equals(session.id), "wrong account");
                    var permissions = session.read(PERMISSIONS);
                    var actor = permissions.path("identity");
                    require(identity.user().equals(actor.path("userId").asText())
                            && identity.profile().equals(actor.path(identity.tab() + "Id").asText()), "identity mismatch");
                    require(!permissions.path("platformPermissions").toString().contains("ctsv.sync.manage"), "unexpected SYNC permission");
                    require(SPECIALIST.equals(code) == !permissions.path("managementPermissions").path("DRL").isEmpty(),
                            "DRL management mismatch");
                    String other = code.equals("D4SV01") ? "D4SV02" : "D4SV01";
                    session.send(ACCOUNTS + "/" + bindings.get(other).account(), null, 403);
                    System.out.println("D4 " + code + " account, issuer, permissions and cross-account 403 OK");
                }
            }
        }
    }

    private static JsonNode find(JsonNode rows, String code) {
        JsonNode result = null;
        for (var row : rows) {
            if (!code.equals(row.path("code").asText())) continue;
            require(result == null, "duplicate code");
            result = row;
        }
        require(result != null, "profile not found " + code);
        return result;
    }

    static void verifyLink(JsonNode link, String tab, String profile, String code) {
        require(tab.equals(link.path("profileType").asText()) && profile.equals(link.path("profileId").asText())
                && code.equals(link.path("code").asText()) && link.path("identityLinked").asBoolean()
                && link.path("authVerified").asBoolean() && link.path("sourcePresent").asBoolean(), "invalid binding");
    }

    private static String env(String key) {
        var value = System.getenv(key);
        require(value != null && !value.isBlank(), "missing " + key);
        return value;
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }

    private static final class Session implements AutoCloseable {
        private final HttpClient http;
        private final String id;
        private String token;
        private String cookie;

        Session(HttpClient http, String login, String password) throws Exception {
            this.http = http;
            var response = send("xac-thuc/dang-nhap", Map.of("username", login, "password", password), 200);
            id = response.path("accountId").asText();
            token = response.path("accessToken").asText();
            var claims = JSON.readTree(Base64.getUrlDecoder().decode(token.split("\\.")[1]));
            require(env("CTSV_AUTH_ISSUER").equals(claims.path("iss").asText()) && id.equals(claims.path("sub").asText()),
                    "unexpected issuer or subject");
        }

        JsonNode read(String path) throws Exception { return send(path, null, 200); }
        JsonNode create(String path, Map<String, String> fields) throws Exception { return send(path, fields, 201); }

        JsonNode send(String path, Map<String, String> fields, int status) throws Exception {
            var request = HttpRequest.newBuilder(URI.create(API + path)).timeout(Duration.ofSeconds(45));
            if (token != null) request.header("Authorization", "Bearer " + token);
            if (fields != null) {
                request.header("Origin", env("CTSV_AUTH_ORIGINS")).header("X-CSRF-Protection", "1");
                if (fields.isEmpty()) {
                    request.header("Cookie", cookie).POST(HttpRequest.BodyPublishers.noBody());
                } else {
                    if (token != null) request.header("Idempotency-Key", UUID.randomUUID().toString());
                    request.header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofByteArray(JSON.writeValueAsBytes(fields)));
                }
            }
            var response = http.send(request.build(), HttpResponse.BodyHandlers.ofByteArray());
            if (token == null && response.statusCode() == 200)
                cookie = response.headers().firstValue("Set-Cookie").orElseThrow().split(";", 2)[0];
            JsonNode body;
            try {
                body = response.body().length == 0 ? JSON.nullNode() : JSON.readTree(response.body());
            } catch (java.io.IOException e) {
                throw new IllegalStateException("Unexpected account response format, status " + response.statusCode());
            }
            if (response.statusCode() != status) {
                String code = body.path("errorCode").asText(body.path("code").asText());
                String route = path.startsWith(ACCOUNTS) ? ACCOUNTS : path.split("[?]", 2)[0];
                throw new IllegalStateException(request.build().method() + " " + route + " expected " + status + " got "
                        + response.statusCode() + " " + (code.matches("[A-Z0-9_]{1,80}") ? code : ""));
            }
            return body;
        }

        public void close() throws Exception {
            token = null;
            send("xac-thuc/dang-xuat", Map.of(), 204);
        }
    }
}
