package pbl6.ctsv.ca;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import pbl6.ctsv.ca.CaHttpStub.Reply;
import pbl6.ctsv.ca.CaHttpStub.Request;
import pbl6.ctsv.shared.ca.CaDutClient;
import pbl6.ctsv.shared.ca.CaPdfPreflight;

import static org.assertj.core.api.Assertions.assertThat;

/** Synthetic CA over localhost. The PDF bytes come from the multipart request, not a prepared response. */
public final class DrlSigningLoopback implements AutoCloseable {
    public static final String LEADER = "leader@example.test";
    public static final String ADVISOR = "advisor@example.test";
    private record Signer(String email, String name, UUID user, UUID certificate, String serial,
                          CaPdfSignatureVerifierTest.TestSigner signer) {}
    private final ObjectMapper json = new ObjectMapper();
    private final Map<String, Signer> signers;
    private final Map<String, UUID> categories = Map.of("bao_cao", UUID.randomUUID(), "bang_diem", UUID.randomUUID());
    private final Map<UUID, byte[]> revisions = new HashMap<>();
    private final CaHttpStub server;
    private volatile Throwable unexpected;

    public DrlSigningLoopback() throws Exception {
        signers = Map.of(LEADER, new Signer(LEADER, "CA Leader", UUID.randomUUID(), UUID.randomUUID(),
                        "PROVIDER-E", CaPdfSignatureVerifierTest.signer(101)),
                ADVISOR, new Signer(ADVISOR, "CA Advisor", UUID.randomUUID(), UUID.randomUUID(),
                        "PROVIDER-C", CaPdfSignatureVerifierTest.signer(202)));
        server = new CaHttpStub();
        server.handler = this::respond;
    }

    public CaDutClient client() { return server.client(); }

    /** The token crosses the refresh threshold immediately before the write. */
    public static void failRefreshBeforeWrite(boolean upload, int status) throws Exception {
        var clock = new CaTokenTestSupport.MutableClock();
        try (var server = new CaHttpStub();
             var client = CaDutClient.forLoopbackStub(server.origin(), "test", "test", clock, 3000)) {
            var token = CaTokenTestSupport.access(clock.instant().plusSeconds(360), 1);
            server.handler = r -> switch (r.path()) {
                case "/api/v1/auth/token/" -> Reply.json(200,
                        "{\"success\":true,\"data\":{\"access\":\"" + token + "\",\"refresh\":\"test\"}}");
                case "/api/v1/documents/categories/" -> Reply.json(200, "{\"count\":0,\"next\":null,\"results\":[]}");
                default -> Reply.json(status, "{}");
            };
            client.categories();
            clock.advance(java.time.Duration.ofSeconds(61));
            var box = new CaPdfPreflight.Box(1, 10, 10, 150, 60);
            try {
                if (upload) {
                    client.upload(CaPdfPreflight.inspect(CaPdfPreflightTest.pdf(), box), "Test", UUID.randomUUID());
                } else {
                    client.signDetailed(UUID.randomUUID(), UUID.randomUUID(), LEADER, "Leader", box);
                }
            } finally {
                assertThat(server.requests).extracting(Request::path).containsExactly(
                        "/api/v1/auth/token/", "/api/v1/documents/categories/", "/api/v1/auth/token/refresh/");
            }
        }
    }

    private synchronized Reply respond(Request request) {
        try {
            if (request.path().equals("/api/v1/auth/token/")) return CaHttpStub.token();
            if (!("Bearer " + CaHttpStub.ACCESS).equals(request.authorization())) {
                throw new AssertionError("Missing CA client authentication");
            }
            return switch (request.method() + " " + request.path()) {
                case "GET /api/v1/certificates/" -> certificate(request);
                case "GET /api/v1/documents/categories/" -> {
                    var page = page(categories.size());
                    categories.forEach((code, id) -> page.withArray("results").addObject()
                            .put("code", code).put("name", code).put("id", id.toString()));
                    yield Reply.json(200, page.toString());
                }
                case "POST /api/v1/documents/" -> upload(request.body());
                case "POST /api/v1/signatures/sign/" -> sign(request.body());
                default -> {
                    assertThat(request.method()).isEqualTo("GET");
                    assertThat(request.path()).matches("/api/v1/documents/[0-9a-f-]{36}/view-file/");
                    var bytes = revisions.get(UUID.fromString(request.path().split("/")[4]));
                    assertThat(bytes).isNotNull();
                    yield new Reply(200, "application/pdf", bytes);
                }
            };
        } catch (Exception | AssertionError error) {
            if (unexpected == null) unexpected = error;
            return Reply.json(400, "{}");
        }
    }

    private ObjectNode page(int count) {
        var page = json.createObjectNode().put("count", count).putNull("next");
        page.putArray("results");
        return page;
    }

    private Reply certificate(Request request) {
        String query = URLDecoder.decode(request.query(), StandardCharsets.UTF_8);
        String email = Arrays.stream(query.split("&")).filter(p -> p.startsWith("user_email="))
                .findFirst().orElseThrow().substring("user_email=".length());
        var signer = signers.get(email);
        var page = page(1);
        page.withArray("results").addObject()
                .put("id", signer.certificate().toString()).put("user", signer.user().toString())
                .put("user_display", signer.name()).put("serial_number", signer.serial()).put("status", "active")
                .put("valid_from", "2020-01-01T00:00:00Z").put("valid_to", "2099-01-01T00:00:00Z")
                .put("is_valid", true).put("has_private_key", true);
        return Reply.json(200, page.toString());
    }

    private Reply upload(byte[] body) {
        // Latin-1 preserves a 1:1 byte offset into the multipart body, including binary PDF content.
        String multipart = new String(body, StandardCharsets.ISO_8859_1);
        String boundary = multipart.substring(0, multipart.indexOf("\r\n"));
        String categoryField = "name=\"category\"\r\n\r\n";
        int categoryAt = multipart.indexOf(categoryField) + categoryField.length();
        var category = UUID.fromString(multipart.substring(categoryAt, multipart.indexOf("\r\n", categoryAt)));
        assertThat(category).isEqualTo(categories.get(revisions.isEmpty() ? "bao_cao" : "bang_diem"));
        int start = multipart.indexOf("\r\n\r\n", multipart.indexOf("name=\"file\"")) + 4;
        var bytes = Arrays.copyOfRange(body, start, multipart.lastIndexOf("\r\n" + boundary + "--"));
        var document = UUID.randomUUID();
        revisions.put(document, bytes);
        return created(json.createObjectNode().put("id", document.toString()).put("file_hash", CaPdfPreflight.sha256(bytes))
                .put("category", category.toString()).put("current_version", 1).put("status", "draft").put("is_signed", false));
    }

    private Reply sign(byte[] body) throws Exception {
        var request = json.readTree(body);
        assertThat(request.has("user_signature_id") || request.has("signature_image_base64")).isFalse();
        var signer = signers.get(request.path("signer_email").asText());
        assertThat(request.path("certificate_id").asText()).isEqualTo(signer.certificate().toString());
        assertThat(request.path("signer_name").asText()).isEqualTo(signer.name());
        var document = UUID.fromString(request.path("document_id").asText());
        var input = revisions.get(document);
        var output = signer.signer().sign(input);
        revisions.put(document, output);
        var data = json.createObjectNode().put("id", UUID.randomUUID().toString()).put("document", document.toString())
                .put("certificate", signer.certificate().toString()).put("certificate_serial", signer.serial())
                .put("signer_id", signer.user().toString()).put("signer_name", signer.name()).put("signer_email", signer.email())
                .put("document_hash", CaPdfPreflight.sha256(input)).put("signed_pdf_hash", CaPdfPreflight.sha256(output))
                .put("signed_at", Instant.now().toString()).put("source_app", "CTSV").put("status", "valid")
                .put("signed_file_url", "https://unused.invalid/test?token=must-not-persist");
        for (var field : List.of("page_number", "pos_x", "pos_y", "width", "height")) {
            data.set(field, request.required(field));
        }
        return created(data);
    }

    private Reply created(ObjectNode data) {
        var root = json.createObjectNode().put("success", true);
        root.set("data", data);
        return Reply.json(201, root.toString());
    }

    public void checkRequests() {
        if (unexpected != null) throw new AssertionError("Unexpected CA request", unexpected);
        assertThat(server.requests.stream().map(Request::path)
                .map(path -> path.substring("/api/v1/".length()).replaceFirst("documents/[0-9a-f-]{36}/", "")))
                .containsExactly("auth/token/",
                        "certificates/", "documents/categories/", "documents/", "signatures/sign/", "view-file/",
                        "certificates/", "documents/categories/", "documents/", "signatures/sign/", "view-file/",
                        "certificates/", "view-file/", "signatures/sign/", "view-file/",
                        "certificates/", "view-file/", "signatures/sign/", "view-file/",
                        "certificates/", "view-file/", "signatures/sign/", "view-file/");
    }

    @Override public void close() {
        server.close();
        if (unexpected != null) throw new AssertionError("Unexpected CA request", unexpected);
    }
}
