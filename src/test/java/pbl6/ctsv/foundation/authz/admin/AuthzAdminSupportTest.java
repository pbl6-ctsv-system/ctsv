package pbl6.ctsv.foundation.authz.admin;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.foundation.authz.AuthzWebAdvice.AuthzException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AuthzAdminSupportTest {

    private AuthzAdminHttp http;

    @BeforeEach
    void setUp() {
        var mapper = new ObjectMapper().registerModule(new JavaTimeModule());
        http = new AuthzAdminHttp(mapper);
    }

    @Test
    void computesDeterministicStrongBase64UrlEtagAndEnforcesIfMatchRules() {
        String etag1 = http.computeStrongEtag("grant:10", Map.of("v", 1, "denied", Set.of("drl.round.manage")));
        String etag2 = http.computeStrongEtag("grant:10", Map.of("v", 1, "denied", Set.of("drl.round.manage")));
        String etagOtherDomain = http.computeStrongEtag("role:10", Map.of("v", 1, "denied", Set.of("drl.round.manage")));

        assertThat(etag1).isEqualTo(etag2);
        assertThat(etag1).isNotEqualTo(etagOtherDomain);
        assertThat(etag1).matches("^\"[A-Za-z0-9_-]{43}\"$");

        // Exact match succeeds
        http.verifyIfMatch(etag1, etag1);

        // Missing -> 428 PRECONDITION_REQUIRED
        assertAuthzError(() -> http.verifyIfMatch(null, etag1), 428, "PRECONDITION_REQUIRED");
        assertAuthzError(() -> http.verifyIfMatch("   ", etag1), 428, "PRECONDITION_REQUIRED");

        // Wildcard or weak ETag -> 400 INVALID_PRECONDITION_HEADER
        assertAuthzError(() -> http.verifyIfMatch("*", etag1), 400, "INVALID_PRECONDITION_HEADER");
        assertAuthzError(() -> http.verifyIfMatch("W/" + etag1, etag1), 400, "INVALID_PRECONDITION_HEADER");
        assertAuthzError(() -> http.verifyIfMatch("unquoted", etag1), 400, "INVALID_PRECONDITION_HEADER");
        assertAuthzError(() -> http.verifyIfMatch("\"a\", \"b\"", etag1), 400, "INVALID_PRECONDITION_HEADER");

        // Mismatch -> 412 ETAG_MISMATCH
        assertAuthzError(() -> http.verifyIfMatch(etagOtherDomain, etag1), 412, "ETAG_MISMATCH");
    }

    @Test
    void validatesReasonTrim5To500AndUuidV4LowercaseIdempotencyKey() {
        assertThat(http.requireReason("  Cap quyen chuyen vien DRL  ")).isEqualTo("Cap quyen chuyen vien DRL");
        assertAuthzError(() -> http.requireReason(null), 400, "VALIDATION_ERROR");
        assertAuthzError(() -> http.requireReason("   abcd   "), 400, "VALIDATION_ERROR");
        assertAuthzError(() -> http.requireReason("a".repeat(501)), 400, "VALIDATION_ERROR");
        assertThat(http.requireReason("a".repeat(500))).hasSize(500);

        String validV4 = "123e4567-e89b-42d3-a456-426614174000";
        assertThat(http.requireIdempotencyKey(validV4)).isEqualTo(UUID.fromString(validV4));

        // Uppercase, non-v4, blank, or malformed -> 400 VALIDATION_ERROR
        assertAuthzError(() -> http.requireIdempotencyKey(null), 400, "VALIDATION_ERROR");
        assertAuthzError(() -> http.requireIdempotencyKey(validV4.toUpperCase()), 400, "VALIDATION_ERROR");
        assertAuthzError(() -> http.requireIdempotencyKey("123e4567-e89b-12d3-a456-426614174000"), 400, "VALIDATION_ERROR");
        assertAuthzError(() -> http.requireIdempotencyKey("not-a-uuid"), 400, "VALIDATION_ERROR");
    }

    @Test
    void fingerprintIncludesPathIdsQueryAndNormalizedBody() {
        String base = http.computeRequestFingerprint(
                "POST", "/cap-quyen", Map.of("id", "1"), Map.of("q", "a"), Map.of("userId", "10"));
        String diffPath = http.computeRequestFingerprint(
                "POST", "/cap-quyen", Map.of("id", "2"), Map.of("q", "a"), Map.of("userId", "10"));
        String diffQuery = http.computeRequestFingerprint(
                "POST", "/cap-quyen", Map.of("id", "1"), Map.of("q", "b"), Map.of("userId", "10"));
        String diffBody = http.computeRequestFingerprint(
                "POST", "/cap-quyen", Map.of("id", "1"), Map.of("q", "a"), Map.of("userId", "11"));

        assertThat(base).matches("^[0-9a-f]{64}$");
        assertThat(base).isNotEqualTo(diffPath);
        assertThat(base).isNotEqualTo(diffQuery);
        assertThat(base).isNotEqualTo(diffBody);
    }

    @Test
    void strictJsonRejectsUnknownFieldsDuplicateKeysAndTrailingTokens() {
        var parsed = http.parseStrictObject("{\"reason\":\"Hop le 123\"}", Set.of("reason"));
        assertThat(parsed.get("reason").asText()).isEqualTo("Hop le 123");

        assertAuthzError(
                () -> http.parseStrictObject("{\"reason\":\"Hop le\",\"extra\":1}", Set.of("reason")),
                400,
                "VALIDATION_ERROR");
        assertAuthzError(
                () -> http.parseStrictObject("{\"reason\":\"A\",\"reason\":\"B\"}", Set.of("reason")),
                400,
                "VALIDATION_ERROR");
        assertAuthzError(
                () -> http.parseStrictObject("{\"reason\":\"A\"} trailing", Set.of("reason")),
                400,
                "VALIDATION_ERROR");
        assertAuthzError(
                () -> http.parseStrictObject("[]", Set.of("reason")),
                400,
                "VALIDATION_ERROR");
    }

    @Test
    void validatesEmailBoundary254EscapesLiteralLikeChecksQueryParamsAndAuditWindow() {
        assertThat(http.requireNormalizedEmail("  User.One@DUT.UDN.VN  ")).isEqualTo("user.one@dut.udn.vn");
        // Exact 254-char RFC 5321 / DB nvarchar(254) boundary
        String email254 = "a".repeat(243) + "@dut.udn.vn";
        String email255 = "a".repeat(244) + "@dut.udn.vn";
        assertThat(email254).hasSize(254);
        assertThat(http.requireNormalizedEmail(email254)).isEqualTo(email254);
        assertAuthzError(() -> http.requireNormalizedEmail(email255), 400, "VALIDATION_ERROR");
        assertAuthzError(() -> http.requireNormalizedEmail("invalid-email"), 400, "VALIDATION_ERROR");
        assertAuthzError(() -> http.requireNormalizedEmail("a@b"), 400, "VALIDATION_ERROR");
        assertAuthzError(() -> http.requireNormalizedEmail("   "), 400, "VALIDATION_ERROR");

        assertThat(http.escapeLikePrefix("sv_100%[a]~")).isEqualTo("sv~_100~%~[a]~~%");
        assertThat(http.escapeLikePrefix("   ")).isNull();

        assertThat(http.parsePage(null)).isEqualTo(0);
        assertThat(http.parseSize(null)).isEqualTo(20);
        assertThat(http.parseSize(100)).isEqualTo(100);
        assertAuthzError(() -> http.parsePage(-1), 400, "VALIDATION_ERROR");
        assertAuthzError(() -> http.parseSize(0), 400, "VALIDATION_ERROR");
        assertAuthzError(() -> http.parseSize(101), 400, "VALIDATION_ERROR");

        assertThat(http.parseOptionalIntParam("5", "page")).isEqualTo(5);
        assertThat(http.parseOptionalIntParam(null, "page")).isNull();
        assertAuthzError(() -> http.parseOptionalIntParam("abc", "page"), 400, "VALIDATION_ERROR");
        assertThat(http.parseOptionalBooleanParam("true", "active")).isTrue();
        assertThat(http.parseOptionalBooleanParam("FALSE", "active")).isFalse();
        assertAuthzError(() -> http.parseOptionalBooleanParam("maybe", "active"), 400, "VALIDATION_ERROR");

        // Mandatory bounded 90-day audit window (including missing from/to)
        var now = Instant.parse("2026-12-09T00:00:00Z");
        var defaultWin = http.resolveAuditWindow(null, null, now);
        assertThat(defaultWin.from()).isEqualTo(now.minusSeconds(90L * 86400L));
        assertThat(defaultWin.to()).isEqualTo(now);

        var toOnly = http.resolveAuditWindow(null, now.minusSeconds(86400L), now);
        assertThat(toOnly.from()).isEqualTo(toOnly.to().minusSeconds(90L * 86400L));

        var fromOnlyValid = http.resolveAuditWindow(now.minusSeconds(10L * 86400L), null, now);
        assertThat(fromOnlyValid.to()).isEqualTo(now);

        // Missing 'to' with 'from' > 90 days ago must be rejected (prevents full-table scan)
        assertAuthzError(() -> http.resolveAuditWindow(now.minusSeconds(91L * 86400L), null, now), 400, "VALIDATION_ERROR");
        assertAuthzError(() -> http.resolveAuditWindow(now.plusSeconds(1), now, now), 400, "VALIDATION_ERROR");
        assertAuthzError(
                () -> http.resolveAuditWindow(now.minusSeconds(90L * 86400L + 1), now, now), 400, "VALIDATION_ERROR");

        // SQL Server datetimeoffset(7) valid bounds (0001..9999) reject out-of-range years with 400 instead of 503
        assertThat(http.parseInstant("0001-01-01T00:00:00Z", "effectiveFrom"))
                .isEqualTo(Instant.parse("0001-01-01T00:00:00Z"));
        assertThat(http.parseInstant("9999-12-31T23:59:59.9999999Z", "effectiveTo"))
                .isEqualTo(Instant.parse("9999-12-31T23:59:59.9999999Z"));
        assertAuthzError(() -> http.parseInstant("+10000-01-01T00:00:00Z", "effectiveTo"), 400, "VALIDATION_ERROR");
        assertAuthzError(() -> http.parseInstant("0000-12-31T23:59:59Z", "effectiveFrom"), 400, "VALIDATION_ERROR");
        assertAuthzError(() -> http.parseInstant("9999-12-31T23:59:59.999999999Z", "effectiveTo"), 400, "VALIDATION_ERROR");
    }

    private static void assertAuthzError(Runnable action, int status, String errorCode) {
        assertThatThrownBy(action::run)
                .isInstanceOf(AuthzException.class)
                .satisfies(ex -> {
                    var ae = (AuthzException) ex;
                    assertThat(ae.status()).isEqualTo(status);
                    assertThat(ae.errorCode()).isEqualTo(errorCode);
                });
    }
}
