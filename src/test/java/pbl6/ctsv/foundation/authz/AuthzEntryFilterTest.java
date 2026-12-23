package pbl6.ctsv.foundation.authz;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.filter.CorsFilter;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.auth.AuthIdentityReadPort.AccountAuthState;
import pbl6.ctsv.auth.AuthzAuthTestBridge;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.AuthorizationDecision;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.DenialReason;
import pbl6.ctsv.foundation.api.FoundationAuthzRequestContext;
import pbl6.ctsv.foundation.authz.AuthzEntryFilter.LoadedEntry;
import pbl6.ctsv.foundation.authz.AuthzGrantReader.L1IdentityRecord;
import pbl6.ctsv.foundation.authz.AuthzWebAdvice.AuthzException;
import pbl6.ctsv.foundation.authz.AuthzWebAdvice.AuthzRequestContext;
import pbl6.ctsv.foundation.authz.PermissionCatalogCache.VersionedRead;
import pbl6.ctsv.foundation.authz.PermissionResolver.PermissionCatalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AuthzEntryFilterTest {

    private static final String ORIGIN = "https://ctsv.local";
    private static final UUID ACCOUNT_ID = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final AuthAccess.Principal VALID_PRINCIPAL =
            new AuthAccess.Principal("https://auth.local", ACCOUNT_ID, 3L);

    private final AtomicReference<LoadedEntry> entryRef = new AtomicReference<>();
    private final AtomicLong catalogVersionRef = new AtomicLong(42L);
    private final AtomicBoolean catalogFailureRef = new AtomicBoolean(false);
    private PermissionCatalogCache catalogCache;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        entryRef.set(new LoadedEntry(
                new AccountAuthState(ACCOUNT_ID, "cb.a", true, 3L, true, List.of("ctsv.access")),
                new L1IdentityRecord(101L, true, false, 7L, null, 201L)));
        catalogVersionRef.set(42L);
        catalogFailureRef.set(false);

        var clock = Clock.fixed(Instant.parse("2026-12-09T00:00:00Z"), ZoneOffset.UTC);
        catalogCache = new PermissionCatalogCache(
                loadedAt -> {
                    if (catalogFailureRef.get()) {
                        throw new RuntimeException("DB unavailable");
                    }
                    long v = catalogVersionRef.get();
                    return new VersionedRead(
                            v, v, new PermissionCatalog(v, loadedAt, Map.of(), Map.of(), Map.of(), Map.of()));
                },
                clock);

        AuthAccess authAccess = new AuthAccess() {
            @Override
            public Principal verifyAccessToken(String token) {
                if ("valid-token".equals(token)) {
                    return VALID_PRINCIPAL;
                }
                if ("expired-token".equals(token)) {
                    throw AuthzAuthTestBridge.failure(401, "TOKEN_EXPIRED");
                }
                throw AuthzAuthTestBridge.failure(401, "UNAUTHENTICATED");
            }

            @Override
            public State requireCtsvAccess(Principal principal, UUID mappedAccountId) {
                throw new UnsupportedOperationException("Entry filter must not call requireCtsvAccess");
            }
        };

        var cors = corsFilter();
        var entryFilter = new AuthzEntryFilter(authAccess, p -> entryRef.get(), catalogCache, new ObjectMapper());
        mvc = MockMvcBuilders.standaloneSetup(new TestEndpoints(catalogCache, catalogVersionRef))
                .setControllerAdvice(new AuthzWebAdvice(catalogCache))
                .addFilters(cors, entryFilter)
                .build();
    }

    @Test
    void corsPreflightRunsBeforeEntryFilterAndAllowsPatchAndIdempotencyKey() throws Exception {
        mvc.perform(options("/api/ctsv/nen-tang/quan-tri/phan-quyen/cap-quyen/1")
                        .header(HttpHeaders.ORIGIN, ORIGIN)
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "PATCH")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "Authorization,If-Match,Idempotency-Key"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, ORIGIN))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_METHODS, containsString("PATCH")))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_HEADERS, containsString("Idempotency-Key")));
    }

    @Test
    void skipsSourceProfileAndLegacyRoutesWhileProtectingManifestRoutes() throws Exception {
        // GET /ho-so-nguon and legacy routes must bypass Entry Filter (no Bearer token needed here)
        mvc.perform(get("/api/ctsv/nen-tang/ho-so-nguon"))
                .andExpect(status().isOk())
                .andExpect(header().doesNotExist(AuthzWebAdvice.HEADER_REVISION));

        mvc.perform(get("/api/ctsv/nen-tang/danh-muc"))
                .andExpect(status().isOk())
                .andExpect(header().doesNotExist(AuthzWebAdvice.HEADER_REVISION));

        mvc.perform(get("/api/ctsv/mghp/dot-xet"))
                .andExpect(status().isOk())
                .andExpect(header().doesNotExist(AuthzWebAdvice.HEADER_REVISION));

        // Protected manifest routes require Bearer token
        mvc.perform(get("/api/ctsv/nen-tang/toi/quyen-han"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, containsString(MediaType.APPLICATION_PROBLEM_JSON_VALUE)))
                .andExpect(jsonPath("$.errorCode").value("TOKEN_MISSING"))
                .andExpect(jsonPath("$.authzAction").value("RELOGIN"))
                .andExpect(jsonPath("$.code").doesNotExist());

        mvc.perform(get("/api/ctsv/drl/quan-ly/dot"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("TOKEN_MISSING"));

        mvc.perform(get("/api/ctsv/drl/van-ban/1"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("TOKEN_MISSING"));

        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(
                        "/api/ctsv/drl/van-ban/1/vi-tri/2/ky"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("TOKEN_MISSING"));

        // Crafted percent-encoding (%71 / %63) and matrix/semicolon params (;x=1) must NOT bypass Entry Filter
        for (String bypassAttempt : List.of(
                "/api/ctsv/drl/%71uan-ly/dot",
                "/api/ctsv/drl/quan-ly;x=1/dot",
                "/api/ctsv/nen-tang/toi/%71uyen-han",
                "/api/ctsv/nen-tang/toi/quyen-han;x=1",
                "/api/ctsv/nen-tang/quan-tri;a=1/phan-quyen",
                "/api/%63tsv/nen-tang/quan-tri/phan-quyen")) {
            mvc.perform(get(URI.create(bypassAttempt)))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.errorCode").value("TOKEN_MISSING"));
        }

        // Malformed Authorization header (non-Bearer / duplicate) returns UNAUTHENTICATED
        mvc.perform(get("/api/ctsv/drl/quan-ly/dot")
                        .header(HttpHeaders.AUTHORIZATION, "Basic dXNlcjpwYXNz"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("UNAUTHENTICATED"))
                .andExpect(jsonPath("$.authzAction").value("RELOGIN"));
    }

    @Test
    void enforcesL0TokenExpiredRevokedCtsvAccessAndL1DisabledAccount() throws Exception {
        mvc.perform(get("/api/ctsv/drl/quan-ly/dot")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer expired-token"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("TOKEN_EXPIRED"))
                .andExpect(jsonPath("$.authzAction").value("RELOGIN"));

        // Token version mismatch -> TOKEN_REVOKED
        entryRef.set(new LoadedEntry(
                new AccountAuthState(ACCOUNT_ID, "cb.a", true, 4L, true, List.of("ctsv.access")),
                new L1IdentityRecord(101L, true, false, 7L, null, 201L)));
        mvc.perform(get("/api/ctsv/drl/quan-ly/dot")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("TOKEN_REVOKED"))
                .andExpect(jsonPath("$.authzAction").value("RELOGIN"));

        // Missing ctsv.access -> CTSV_ACCESS_DENIED
        entryRef.set(new LoadedEntry(
                new AccountAuthState(ACCOUNT_ID, "cb.a", true, 3L, false, List.of()),
                new L1IdentityRecord(101L, true, false, 7L, null, 201L)));
        mvc.perform(get("/api/ctsv/drl/quan-ly/dot")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("CTSV_ACCESS_DENIED"))
                .andExpect(jsonPath("$.authzAction").value("NONE"));

        // L1A nguoi_dung.dang_hoat_dong = 0 even with valid JWT -> 403 ACCOUNT_DISABLED + RELOGIN
        entryRef.set(new LoadedEntry(
                new AccountAuthState(ACCOUNT_ID, "cb.a", true, 3L, true, List.of("ctsv.access")),
                new L1IdentityRecord(101L, false, false, 7L, null, 201L)));
        mvc.perform(get("/api/ctsv/drl/quan-ly/dot")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("ACCOUNT_DISABLED"))
                .andExpect(jsonPath("$.authzAction").value("RELOGIN"));
    }

    @Test
    void failsClosedWith503WhenCatalogUnavailableAndEmitsPostCommitRevisionOn2xxAnd4xx() throws Exception {
        catalogFailureRef.set(true);
        mvc.perform(get("/api/ctsv/nen-tang/toi/quyen-han")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.errorCode").value("DEPENDENCY_UNAVAILABLE"))
                .andExpect(jsonPath("$.authzAction").value("NONE"));

        catalogFailureRef.set(false);
        // Cross-origin 2xx read preserves CorsFilter's Vary: Origin alongside Vary: Authorization
        mvc.perform(get("/api/ctsv/nen-tang/toi/quyen-han")
                        .header(HttpHeaders.ORIGIN, ORIGIN)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"))
                .andExpect(status().isOk())
                .andExpect(header().string(AuthzWebAdvice.HEADER_REVISION, "c42-u7"))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, AuthzWebAdvice.CACHE_CONTROL_PRIVATE_NO_STORE))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, ORIGIN))
                .andExpect(header().string(HttpHeaders.VARY, containsString("Origin")))
                .andExpect(header().string(HttpHeaders.VARY, containsString("Authorization")));

        // 2xx write bumping catalog_version & userAuthzVersion reflects POST-COMMIT revision via ResponseBodyAdvice
        mvc.perform(patch("/api/ctsv/nen-tang/quan-tri/phan-quyen/bump")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"))
                .andExpect(status().isOk())
                .andExpect(header().string(AuthzWebAdvice.HEADER_REVISION, "c43-u8"));

        // 4xx AuthzException also emits X-Authz-Revision and RFC 7807 ProblemDetail
        mvc.perform(get("/api/ctsv/drl/quan-ly/denied")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"))
                .andExpect(status().isForbidden())
                .andExpect(header().string(AuthzWebAdvice.HEADER_REVISION, "c43-u7"))
                .andExpect(jsonPath("$.errorCode").value("PERMISSION_REVOKED_OR_CHANGED"))
                .andExpect(jsonPath("$.authzAction").value("RELOAD_CAPABILITIES"));

        // Public request-context accessor handles null/missing safely
        assertThat(FoundationAuthzRequestContext.currentIdentity(null)).isEmpty();
        assertThat(FoundationAuthzRequestContext.currentAccountId(null)).isEmpty();
        assertThatThrownBy(() -> FoundationAuthzRequestContext.requireIdentity(null))
                .isInstanceOf(IllegalStateException.class);
    }

    private static CorsFilter corsFilter() {
        var policy = new CorsConfiguration();
        policy.setAllowedOrigins(List.of(ORIGIN));
        policy.setAllowCredentials(true);
        policy.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        policy.setAllowedHeaders(List.of("Authorization", "Content-Type", "If-Match", "Idempotency-Key"));
        policy.setExposedHeaders(List.of("ETag", "Location", "X-Authz-Revision", "Idempotency-Replayed"));
        var source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", policy);
        return new CorsFilter(source);
    }

    @RestController
    private static final class TestEndpoints {
        private final PermissionCatalogCache cache;
        private final AtomicLong catalogVersionRef;

        TestEndpoints(PermissionCatalogCache cache, AtomicLong catalogVersionRef) {
            this.cache = cache;
            this.catalogVersionRef = catalogVersionRef;
        }

        @GetMapping("/api/ctsv/nen-tang/ho-so-nguon")
        Map<String, String> sourceProfiles(HttpServletRequest request) {
            assertThat(FoundationAuthzRequestContext.currentAccountId(request)).isEmpty();
            if (FoundationAuthzRequestContext.currentIdentity(request).isPresent()) {
                throw new IllegalStateException("Unexpected identity on bypassed route");
            }
            return Map.of("route", "source-profiles");
        }

        @GetMapping("/api/ctsv/nen-tang/danh-muc")
        Map<String, String> legacyLookup() {
            return Map.of("route", "lookup");
        }

        @GetMapping("/api/ctsv/mghp/dot-xet")
        Map<String, String> legacyMghp() {
            return Map.of("route", "legacy-mghp");
        }

        @GetMapping("/api/ctsv/nen-tang/toi/quyen-han")
        Map<String, Object> bootstrap(HttpServletRequest request) {
            var ctx = AuthzRequestContext.from(request);
            var publicIdentity = FoundationAuthzRequestContext.requireIdentity(request);
            assertThat(FoundationAuthzRequestContext.currentAccountId(request)).contains(ACCOUNT_ID);
            if (!publicIdentity.equals(ctx.identity())) {
                throw new IllegalStateException("Public request identity mismatch");
            }
            return Map.of("userId", publicIdentity.userId());
        }

        @PatchMapping("/api/ctsv/nen-tang/quan-tri/phan-quyen/bump")
        Map<String, String> bump(HttpServletRequest request) {
            catalogVersionRef.set(43L);
            cache.reload();
            AuthzRequestContext.from(request).updateUserAuthzVersion(8L);
            return Map.of("ok", "true");
        }

        @GetMapping("/api/ctsv/drl/quan-ly/dot")
        Map<String, String> drlManagement() {
            return Map.of("ok", "true");
        }

        @GetMapping("/api/ctsv/drl/quan-ly/denied")
        Map<String, String> drlDenied() {
            throw AuthzException.fromDecision(
                    AuthorizationDecision.deny(DenialReason.PERMISSION_REVOKED_OR_CHANGED));
        }
    }
}
