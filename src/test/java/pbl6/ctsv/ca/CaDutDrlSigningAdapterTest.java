package pbl6.ctsv.ca;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import pbl6.ctsv.drl.service.signing.CaDutDrlSigningAdapter;
import pbl6.ctsv.drl.service.signing.DrlSigningPort;
import pbl6.ctsv.drl.service.signing.DrlSigningPort.Request;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;
import pbl6.ctsv.shared.ca.CaDutClient;
import pbl6.ctsv.shared.ca.CaFailure;
import pbl6.ctsv.shared.ca.CaPdfPreflight;
import pbl6.ctsv.shared.documents.ManagedDocuments.Slot;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CaDutDrlSigningAdapterTest {
    private static final UserIdentity ACTOR = new UserIdentity(41, null, 51L);
    private static final String EMAIL = "ctsv@example.test";
    private static final UUID OWNER = UUID.randomUUID();
    private static final UUID CERTIFICATE = UUID.randomUUID();
    private static final UUID DOCUMENT = UUID.randomUUID();
    private static final UUID CATEGORY = UUID.randomUUID();
    private static final UUID SIGNATURE = UUID.randomUUID();
    private static final Slot SLOT = new Slot(7, 1, "gvcn", null, 51L, 1, 20d, 20d, 150d, 60d, "prepared");
    @TempDir Path directory;

    private DrlSigningPort adapter(CaDutClient client) {
        return new CaDutDrlSigningAdapter(client, directory, Clock.fixed(
                java.time.Instant.parse("2026-12-25T00:00:04Z"), java.time.ZoneOffset.UTC));
    }

    private Request request(String phase, byte[] input) {
        var cert = new DrlSigningPort.Certificate(CERTIFICATE, OWNER, "abcd", "Faculty Member", EMAIL,
                java.time.Instant.parse("2020-01-01T00:00:00Z"), java.time.Instant.parse("2099-01-01T00:00:00Z"));
        return new Request(15, UUID.randomUUID(), phase, "SIGN".equals(phase) ? DOCUMENT : null,
                ACTOR.userId(), EMAIL, cert, SLOT, CaPdfPreflight.sha256(input),
                OffsetDateTime.parse("2026-12-25T00:00:00Z"), CATEGORY, "Minutes [VB:15]");
    }

    @Test
    void checkpointCannotDefaultToTheWorkingTreeOrUseARelativePath() {
        var cwd = Path.of("").toAbsolutePath();
        for (var unsafe : new Path[]{Path.of(""), Path.of("receipts"), Path.of("."), cwd, cwd.getRoot()}) {
            assertThatThrownBy(() -> new CaDutDrlSigningAdapter(null, unsafe, Clock.systemUTC()))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void loadsTheCertificateOfTheCtsvEmailFromCa() throws Exception {
        try (var ca = new CaHttpStub(); var client = ca.client()) {
            ca.handler = request -> request.path().endsWith("/token/") ? CaHttpStub.token() :
                    CaHttpStub.Reply.json(200, """
                    {"count":1,"next":null,"results":[{"id":"%s","user":"%s","user_display":"Faculty Member",
                    "serial_number":"abcd","status":"active","is_valid":true,"has_private_key":true,
                    "valid_from":"2020-01-01T00:00:00Z","valid_to":"2099-01-01T00:00:00Z"}]}
                    """.formatted(CERTIFICATE, OWNER));
            DrlSigningPort adapter = adapter(client);
            var selected = adapter.certificate(ACTOR, EMAIL);
            assertThat(selected.id()).isEqualTo(CERTIFICATE);
            assertThat(selected.owner()).isEqualTo(OWNER);
            assertThat(selected.email()).isEqualTo(EMAIL);
            assertThat(selected.name()).isEqualTo("Faculty Member");
            assertThat(ca.requests.getLast().query()).contains("user_email=ctsv%40example.test");
        }
    }

    @Test
    void categoryLookupUsesExactCodeWithoutCachingOrAcceptingDuplicates() throws Exception {
        try (var ca = new CaHttpStub(); var client = ca.client()) {
            var provider = adapter(client);
            String item = "{\"id\":\"" + CATEGORY + "\",\"code\":\"bao_cao\",\"name\":\"Report\"}";
            ca.handler = r -> r.path().endsWith("/token/") ? CaHttpStub.token() : CaHttpStub.Reply.json(200,
                    "{\"count\":1,\"next\":null,\"results\":[" + item + "]}");
            assertThat(provider.category("bao_cao")).isEqualTo(CATEGORY);
            assertThatThrownBy(() -> provider.category("bang_diem")).isInstanceOf(CaFailure.class);
            ca.handler = r -> CaHttpStub.Reply.json(200, "{\"count\":2,\"next\":null,\"results\":[" + item + "," + item + "]}");
            assertThatThrownBy(() -> provider.category("bao_cao")).isInstanceOf(CaFailure.class);
        }
    }

    @Test
    void rejectsRemoteRevisionDriftWithoutPosting() throws Exception {
        try (var ca = new CaHttpStub(); var client = ca.client()) {
            var provider = adapter(client);
            byte[] input = CaPdfPreflightTest.pdf();
            ca.handler = r -> r.path().endsWith("/token/") ? CaHttpStub.token() : new CaHttpStub.Reply(200, "application/pdf", input);
            provider.checkCurrent(DOCUMENT, CaPdfPreflight.sha256(input));
            assertThatThrownBy(() -> provider.checkCurrent(DOCUMENT, "a".repeat(64))).isInstanceOf(CaFailure.class);
            assertThat(ca.requests.stream().filter(r -> !r.path().endsWith("/token/"))).hasSize(2)
                    .allMatch(r -> r.method().equals("GET") && r.path().endsWith("/" + DOCUMENT + "/view-file/"));
        }
    }

    @Test
    void uploadCheckpointSurvivesRestartAndIsBoundToTheExactAttempt() throws Exception {
        try (var ca = new CaHttpStub(); var client = ca.client()) {
            byte[] input = CaPdfPreflightTest.pdf();
            var request = request("UPLOAD", input);
            ca.handler = r -> r.path().endsWith("/token/") ? CaHttpStub.token() : CaHttpStub.Reply.json(201, """
                    {"success":true,"data":{"id":"%s","file_hash":"%s","category":"%s",
                    "current_version":1,"status":"draft","is_signed":false,"signed_file_url":"https://secret.invalid"}}
                    """.formatted(DOCUMENT, request.inputSha256(), CATEGORY));
            assertThat(adapter(client).upload(request, input)).isEqualTo(DOCUMENT);
            var restarted = adapter(client);
            String ref = restarted.evidence(request).reference();
            assertThat(ref).isNotBlank();
            assertThat(restarted.evidence(request, ref).documentId()).isEqualTo(DOCUMENT);
            assertThat(restarted.evidence(request, "arbitrary")).isNull();
            var other = new Request(55, request.correlation(), "UPLOAD", null, ACTOR.userId(), EMAIL,
                    request.certificate(), SLOT, request.inputSha256(), request.startedAt(), CATEGORY, request.title());
            assertThat(restarted.evidence(other)).isNull();
            assertThatThrownBy(() -> restarted.upload(request, input)).isInstanceOf(CaFailure.class);
            assertThat(ca.requests.stream().filter(r -> r.path().equals("/api/v1/documents/"))).hasSize(1);
            restarted.checkpointCommitted(request);
            assertThat(restarted.evidence(request)).isNull();
        }
    }

    @Test
    void signatureCheckpointsContainOnlyAllowedFieldsAndCannotBecomeEvidenceAfterCorruption() throws Exception {
        try (var ca = new CaHttpStub(); var client = ca.client()) {
            byte[] input = CaPdfPreflightTest.pdf();
            var request = request("SIGN", input);
            byte[] output = CaPdfSignatureVerifierTest.signed(input, 101);
            var provider = adapter(client);
            var downloads = new AtomicInteger();
            ca.handler = r -> {
                if (r.path().endsWith("/token/")) return CaHttpStub.token();
                if (r.path().endsWith("/view-file/")) return new CaHttpStub.Reply(200, "application/pdf", output);
                return signReply(request, output, OWNER);
            };
            var signed = provider.sign(request, input, ACTOR);
            assertThat(signed.detail().receipt().id()).isEqualTo(SIGNATURE);
            var restarted = adapter(client);
            var evidence = restarted.evidence(request);
            assertThat(evidence.at()).isEqualTo("2026-12-25T00:00:01Z");
            assertThat(evidence.receipt().detail()).isEqualTo(signed.detail());
            byte[] actual = restarted.download(request, evidence.receipt(), input, downloads::incrementAndGet);
            restarted.verifyOutput(request, evidence.receipt(), input, actual);
            assertThat(actual).isEqualTo(output);
            assertThat(downloads).hasValue(1);
            assertThat(ca.requests.stream().filter(r -> !r.path().endsWith("/token/")))
                    .extracting(CaHttpStub.Request::path).containsExactly("/api/v1/signatures/sign/",
                            "/api/v1/documents/" + DOCUMENT + "/view-file/");
            try (var paths = Files.walk(directory)) {
                var files = paths.filter(Files::isRegularFile).toList();
                assertThat(files).hasSize(1);
                var path = files.getFirst();
                var text = Files.readString(path);
                assertThat(text).doesNotContain("signed_file_url", "https://", "secret", "%PDF", "Authorization");
                Files.writeString(path, text.replace(SIGNATURE.toString(), UUID.randomUUID().toString()));
                assertThat(restarted.evidence(request)).isNull();
            }
        }
    }

    @Test
    void mismatchedOwnerOnHttp201CannotAuthoriseRecoveryOrDownload() throws Exception {
        try (var ca = new CaHttpStub(); var client = ca.client()) {
            byte[] input = CaPdfPreflightTest.pdf();
            var request = request("SIGN", input);
            var provider = adapter(client);
            ca.handler = r -> r.path().endsWith("/token/") ? CaHttpStub.token() : signReply(request, input, UUID.randomUUID());
            assertThatThrownBy(() -> provider.sign(request, input, ACTOR)).isInstanceOfSatisfying(CaFailure.class, failure -> {
                assertThat(failure.httpStatus()).isEqualTo(201);
                assertThat(failure.uncertain()).isTrue();
            });
            assertThat(provider.evidence(request)).isNull();
            assertThat(ca.requests).hasSize(2);
        }
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({
            "2026-12-24T23:54:59Z,false", "2026-12-24T23:55:00Z,true",
            "2026-12-25T00:05:04Z,true", "2026-12-25T00:05:05Z,false"
    })
    void receiptTimeAllowsFiveMinutesAroundDispatchAndResponse(String at, boolean valid) throws Exception {
        try (var ca = new CaHttpStub(); var client = ca.client()) {
            byte[] input = CaPdfPreflightTest.pdf();
            var request = request("SIGN", input);
            var adapter = adapter(client);
            ca.handler = r -> r.path().endsWith("/token/") ? CaHttpStub.token() : signReply(request, input, OWNER, at);
            if (valid) {
                adapter.sign(request, input, ACTOR);
                var restarted = adapter(client);
                assertThat(restarted.evidence(request).at()).isEqualTo(at);
            } else {
                assertThatThrownBy(() -> adapter.sign(request, input, ACTOR))
                        .isInstanceOfSatisfying(CaFailure.class, failure -> {
                            assertThat(failure.code()).isEqualTo("CA_RECEIPT_MISMATCH");
                            assertThat(failure.uncertain()).isTrue();
                        });
                assertThat(adapter.evidence(request)).isNull();
            }
        }
    }

    private static CaHttpStub.Reply signReply(Request request, byte[] output, UUID owner) {
        return signReply(request, output, owner, "2026-12-25T00:00:01Z");
    }

    private static CaHttpStub.Reply signReply(Request request, byte[] output, UUID owner, String at) {
        return CaHttpStub.Reply.json(201, """
                {"success":true,"data":{"id":"%s","document":"%s","certificate":"%s","certificate_serial":"abcd",
                "signer_id":"%s","signer_email":"ctsv@example.test","signer_name":"Faculty Member",
                "document_hash":"%s","signed_pdf_hash":"%s","signed_at":"%s",
                "page_number":1,"pos_x":20,"pos_y":20,"width":150,"height":60,"status":"valid",
                "source_app":"ctsv","signed_file_url":"https://secret.invalid","Authorization":"secret"}}
                """.formatted(SIGNATURE, DOCUMENT, CERTIFICATE, owner, request.inputSha256(), CaPdfPreflight.sha256(output), at));
    }
}
