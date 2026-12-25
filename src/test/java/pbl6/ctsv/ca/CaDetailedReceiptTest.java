package pbl6.ctsv.ca;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.shared.ca.CaFailure;
import pbl6.ctsv.shared.ca.CaSignedPdf;
import pbl6.ctsv.shared.ca.CaPdfPreflight.Box;
import static org.junit.jupiter.api.Assertions.*;

class CaDetailedReceiptTest {
    private static final UUID DOCUMENT = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID CERTIFICATE = UUID.fromString("22222222-2222-4222-8222-222222222222");
    private static final UUID OWNER = UUID.fromString("33333333-3333-4333-8333-333333333333");
    private static final Box BOX = new Box(2, 51.25, 20, 150, 60);
    private static final String EMAIL = "e@example.test";
    private static final String NAME = "Actual E";
    private static final String INPUT = "0".repeat(64);
    private static final String BODY = """
            {"success":true,"data":{
                "id":"44444444-4444-4444-8444-444444444444",
                "document":"%s","certificate":"%s","certificate_serial":"TEST-E",
                "signer_email":"e@example.test","signer_name":"Actual E","signer_id":"%s",
                "source_app":"CTSV","page_number":2,"pos_x":51.25,"pos_y":20,"width":150,"height":60,
                "document_hash":"%s","signed_pdf_hash":"%s","signed_at":"2026-11-23T00:00:00Z","status":"valid",
                "signed_file_url":"https://example.invalid/private","signed_pdf_path":"private",
                "user":"55555555-5555-4555-8555-555555555555","user_display":"API client"
            }}
            """.formatted(DOCUMENT, CERTIFICATE, OWNER, INPUT, "1".repeat(64));

    @Test void wrongOwnerOrCoordinatesCannotValidateAnOtherwiseMatchingReceipt() throws Exception {
        try (var server = new CaHttpStub(); var client = server.client()) {
            for (var invalid : new String[] {BODY.replace(OWNER.toString(), UUID.randomUUID().toString()),
                    BODY.replace("51.25", "51.26"), BODY.replace("TEST-E", "OTHER"),
                    BODY.replace(NAME, "Different"), BODY.replace(EMAIL, "other@example.test"),
                    BODY.replace(INPUT, "2".repeat(64)), BODY.replace("valid", "expired"),
                    BODY.replace(DOCUMENT.toString(), OWNER.toString()), BODY.replace(CERTIFICATE.toString(), OWNER.toString())}) {
                server.handler = r -> r.path().endsWith("token/") ? CaHttpStub.token() : CaHttpStub.Reply.json(201, invalid);
                var detail = client.signDetailed(DOCUMENT, CERTIFICATE, EMAIL, NAME, BOX);
                var failure = assertThrows(CaFailure.class, () ->
                        CaSignedPdf.verifyReceipt(detail, DOCUMENT, CERTIFICATE, OWNER, "TEST-E", EMAIL, NAME, BOX, INPUT));
                assertEquals("CA_RECEIPT_MISMATCH", failure.code());
                assertTrue(failure.uncertain());
            }
        }
    }


    @Test void preservesSignerAndBoxButNeverIncludesStorageOrClientFields() throws Exception {
        try (var server = new CaHttpStub(); var client = server.client()) {
            server.handler = r -> r.path().endsWith("token/") ? CaHttpStub.token() : CaHttpStub.Reply.json(201, BODY);
            var detail = client.signDetailed(DOCUMENT, CERTIFICATE, EMAIL, NAME, BOX);
            CaSignedPdf.verifyReceipt(detail, DOCUMENT, CERTIFICATE, OWNER, "TEST-E", EMAIL, NAME, BOX, INPUT);
            var fields = new ObjectMapper().findAndRegisterModules().valueToTree(detail);
            assertEquals(OWNER.toString(), fields.path("signerId").asText());
            assertEquals("CTSV", fields.path("sourceApp").asText());
            assertEquals(51.25, fields.path("box").path("x").asDouble());
            assertFalse(fields.toString().contains("private"));
            assertFalse(fields.toString().contains("API client"));
        }
    }

    @Test void onlyDocumentGetsCountIncludingUnauthorizedRetry() throws Exception {
        try (var server = new CaHttpStub(); var client = server.client()) {
            var gets = new AtomicInteger();
            var attempts = new AtomicInteger();
            var pdf = "%PDF".getBytes(StandardCharsets.US_ASCII);
            server.handler = r -> {
                if (r.path().endsWith("token/")) return CaHttpStub.token();
                if (r.path().endsWith("refresh/")) return CaHttpStub.Reply.json(200,
                        "{\"access\":\"" + CaHttpStub.ACCESS_2 + "\",\"refresh\":\"refresh-2\"}");
                return gets.incrementAndGet() == 1 ? CaHttpStub.Reply.json(401, "{}")
                        : new CaHttpStub.Reply(200, "application/pdf", pdf);
            };
            assertArrayEquals(pdf, client.download(DOCUMENT, attempts::incrementAndGet));
            assertEquals(2, gets.get());
            assertEquals(2, attempts.get());
        }
    }
}
