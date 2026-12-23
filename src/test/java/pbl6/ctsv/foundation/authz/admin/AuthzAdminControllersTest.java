package pbl6.ctsv.foundation.authz.admin;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.PrintWriter;
import java.sql.Connection;
import java.sql.ResultSet;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.Logger;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.jdbc.JdbcTemplateAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.mock.http.MockHttpInputMessage;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.context.request.async.AsyncRequestNotUsableException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.auth.AuthIdentityReadPort;
import pbl6.ctsv.auth.AuthIdentityReadPort.AccountActivationSummary;
import pbl6.ctsv.auth.AuthIdentityReadPort.AccountAuthState;
import pbl6.ctsv.auth.AuthIdentityReadPort.VerifiedProfileLink;
import pbl6.ctsv.auth.AuthUserManagementPort;
import pbl6.ctsv.auth.AuthzAuthTestBridge;
import pbl6.ctsv.drl.authz.DrlContextualRoleContributor;
import pbl6.ctsv.drl.config.DrlConfiguration;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.AuthorizationDecision;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.DenialReason;
import pbl6.ctsv.foundation.api.SigningIdentityPort;
import pbl6.ctsv.foundation.api.SigningIdentityMutationGuard;
import pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor;
import pbl6.ctsv.foundation.authz.AdminProtectionGuard;
import pbl6.ctsv.foundation.authz.AuthzBootstrapController;
import pbl6.ctsv.foundation.authz.AuthzConfiguration;
import pbl6.ctsv.foundation.authz.AuthzEntryFilter;
import pbl6.ctsv.foundation.authz.AuthzEntryFilter.LoadedEntry;
import pbl6.ctsv.foundation.authz.AuthzGrantReader;
import pbl6.ctsv.foundation.authz.AuthzGrantReader.L1IdentityRecord;
import pbl6.ctsv.foundation.authz.AuthzInternalErrorAdvice;
import pbl6.ctsv.foundation.authz.AuthzWebAdvice;
import pbl6.ctsv.foundation.authz.AuthzWebAdvice.AuthzException;
import pbl6.ctsv.foundation.authz.FoundationAuthzService;
import pbl6.ctsv.foundation.authz.PermissionCatalogCache;
import pbl6.ctsv.foundation.authz.PermissionCatalogCache.VersionedRead;
import pbl6.ctsv.foundation.authz.PermissionResolver.CeilingEntry;
import pbl6.ctsv.foundation.authz.PermissionResolver.GrantModuleCode;
import pbl6.ctsv.foundation.authz.PermissionResolver.PermissionCatalog;
import pbl6.ctsv.foundation.authz.PermissionResolver.PermissionMeta;
import pbl6.ctsv.foundation.authz.PermissionResolver.RoleMeta;
import pbl6.ctsv.foundation.authz.PermissionResolver.RoleModuleKey;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.ActorSession;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Unit/MockMvc and Spring DI tests for all 20 AUTHZ admin endpoints (3A/3B/3C + L1A §5.4):
 * Entry Filter + 3-layer live guard (all 20 routes deny non-admin with 403 even on malformed payload/headers),
 * strict JSON parsing, Idempotency-Key & If-Match validation, query-param ProblemDetail, and DI wiring.
 */
class AuthzAdminControllersTest {

    private static final String BASE = AuthzAdminHttp.BASE_PATH;
    private static final UUID ACCOUNT_ID = UUID.fromString("33333333-3333-4333-8333-333333333333");
    private static final AuthAccess.Principal PRINCIPAL =
            new AuthAccess.Principal("https://auth.ctsv.test", ACCOUNT_ID, 3L);
    private static final String VALID_IDEM_KEY = "11111111-1111-4111-8111-111111111111";

    private final AtomicReference<LoadedEntry> entryRef = new AtomicReference<>();
    private final AtomicReference<Boolean> hasRolesManageRef = new AtomicReference<>(Boolean.TRUE);
    private final AtomicReference<Boolean> hasSyncManageRef = new AtomicReference<>(Boolean.TRUE);
    private final AtomicReference<RuntimeException> unexpectedErrorRef = new AtomicReference<>();
    private final AtomicInteger readOnlyTxCount = new AtomicInteger();
    private final AtomicInteger writeTxCount = new AtomicInteger();
    private final AtomicInteger l0ReadCount = new AtomicInteger();
    private final AtomicInteger l1StatusReadCount = new AtomicInteger();
    private final AtomicInteger platformCheckCount = new AtomicInteger();
    private PermissionCatalogCache catalogCache;
    private AuthzAdminSupport support;
    private AuthzCatalogAdminService catalogService;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        entryRef.set(new LoadedEntry(
                new AccountAuthState(
                        ACCOUNT_ID, "admin.ctsv", true, 3L, true, List.of("ctsv.access", "auth.accounts.manage")),
                new L1IdentityRecord(100L, true, false, 7L, null, 200L)));
        hasRolesManageRef.set(Boolean.TRUE);
        hasSyncManageRef.set(Boolean.TRUE);
        unexpectedErrorRef.set(null);
        resetCounters();

        var clock = Clock.fixed(Instant.parse("2026-12-09T00:00:00Z"), ZoneOffset.UTC);
        catalogCache = new PermissionCatalogCache(
                loadedAt -> new VersionedRead(42L, 42L, sampleCatalog(loadedAt)), clock);
        var authzService = mock(FoundationAuthzService.class);
        when(authzService.checkPlatformPermission(anyLong(), anyString())).thenAnswer(inv -> {
            platformCheckCount.incrementAndGet();
            String perm = inv.getArgument(1, String.class);
            if (Boolean.TRUE.equals(hasRolesManageRef.get()) && Set.of("ctsv.roles.manage", "ctsv.users.manage").contains(perm)) {
                return AuthorizationDecision.allow();
            }
            if (Boolean.TRUE.equals(hasSyncManageRef.get()) && AuthzAdminSupport.SYNC_MANAGE_PERMISSION.equals(perm)) {
                return AuthorizationDecision.allow();
            }
            return AuthorizationDecision.deny(DenialReason.PERMISSION_DENIED);
        });

        var mapper = new ObjectMapper();
        var stubJdbc = new L1StatusStubJdbcTemplate(entryRef, unexpectedErrorRef, l1StatusReadCount);
        var noopTx = new NoOpTransactionManager(readOnlyTxCount, writeTxCount);
        var stubAuthPort = new EntryRefAuthIdentityReadPort(entryRef, l0ReadCount);
        var grantReader = new AuthzGrantReader(stubJdbc);
        var adminGuard = new AdminProtectionGuard(stubJdbc, stubAuthPort, "https://auth.ctsv.test");
        var http = new AuthzAdminHttp(mapper);
        support = new AuthzAdminSupport(
                stubJdbc, stubAuthPort, authzService, http, noopTx, "https://auth.ctsv.test");

        var grantService = new AuthzGrantAdminService(
                stubJdbc, catalogCache, grantReader, authzService, adminGuard, support);
        catalogService = new AuthzCatalogAdminService(stubJdbc, catalogCache, support);
        var identityService = new AuthzIdentityAdminService(stubJdbc, stubAuthPort, adminGuard, support, List.of());

        var entryFilter = new AuthzEntryFilter(validOnlyAuthAccess(), p -> entryRef.get(), catalogCache, mapper);
        mvc = MockMvcBuilders.standaloneSetup(
                        new AuthzAdminController(grantService, catalogService, support),
                        new AuthzIdentityAdminController(identityService, support))
                .setControllerAdvice(new AuthzWebAdvice(catalogCache), new AuthzInternalErrorAdvice(catalogCache))
                .addFilters(entryFilter)
                .build();
    }

    @Test
    void enforcesEntryFilterAndDeniesNonAdminOnAll20RoutesEvenWithMalformedInput() throws Exception {
        // Unauthenticated -> 401 TOKEN_MISSING with RFC 7807 ProblemDetail & no-store headers
        mvc.perform(get(BASE + "/cap-quyen"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, containsString(MediaType.APPLICATION_PROBLEM_JSON_VALUE)))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, AuthzWebAdvice.CACHE_CONTROL_PRIVATE_NO_STORE))
                .andExpect(header().string(HttpHeaders.VARY, containsString(HttpHeaders.AUTHORIZATION)))
                .andExpect(jsonPath("$.errorCode").value("TOKEN_MISSING"))
                .andExpect(jsonPath("$.authzAction").value("RELOGIN"));

        // L1 disabled -> 403 ACCOUNT_DISABLED
        entryRef.set(new LoadedEntry(
                new AccountAuthState(ACCOUNT_ID, "locked", true, 3L, true, List.of("ctsv.access")),
                new L1IdentityRecord(100L, false, false, 7L, null, 200L)));
        mvc.perform(get(BASE + "/nguoi-dung").header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("ACCOUNT_DISABLED"))
                .andExpect(jsonPath("$.authzAction").value("RELOGIN"));

        // Active user with Auth AUTH_ADMIN functions + cv_ctsv/DRL but WITHOUT admin_ctsv/CTSV ctsv.roles.manage -> 403
        entryRef.set(new LoadedEntry(
                new AccountAuthState(
                        ACCOUNT_ID, "auth.admin.only", true, 3L, true,
                        List.of("ctsv.access", "auth.accounts.manage", "auth.rbac.read")),
                new L1IdentityRecord(100L, true, false, 7L, null, 200L)));
        hasRolesManageRef.set(Boolean.FALSE);

        // All 11 GET endpoints -> 403 (even with bad query params!)
        for (String getPath : List.of(
                "/cap-quyen?page=bad",
                "/cap-quyen/10",
                "/nguoi-dung/100/hieu-luc",
                "/vai-tro",
                "/vai-tro/cv_ctsv/phan-he/DRL/quyen",
                "/quyen?active=invalid",
                "/nhat-ky?page=bad",
                "/nguoi-dung?page=bad",
                "/nguoi-dung/100",
                "/tai-khoan-chua-kich-hoat?size=bad",
                "/ho-so-chua-gan?accountId=not-a-uuid")) {
            mvc.perform(get(BASE + getPath).header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"))
                    .andExpect(status().isForbidden())
                    .andExpect(header().string(AuthzWebAdvice.HEADER_REVISION, "c42-u7"))
                    .andExpect(header().string(HttpHeaders.CACHE_CONTROL, AuthzWebAdvice.CACHE_CONTROL_PRIVATE_NO_STORE))
                    .andExpect(jsonPath("$.errorCode").value("PERMISSION_DENIED"))
                    .andExpect(jsonPath("$.code").doesNotExist());
        }

        // All 9 write endpoints -> 403 BEFORE 400/428 even with missing headers & broken JSON
        mvc.perform(post(BASE + "/cap-quyen").header(HttpHeaders.AUTHORIZATION, "Bearer valid-token").content("{bad"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.errorCode").value("PERMISSION_DENIED"));
        mvc.perform(patch(BASE + "/cap-quyen/10").header(HttpHeaders.AUTHORIZATION, "Bearer valid-token").content("{}"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.errorCode").value("PERMISSION_DENIED"));
        mvc.perform(post(BASE + "/cap-quyen/10/thu-hoi").header(HttpHeaders.AUTHORIZATION, "Bearer valid-token").content("{}"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.errorCode").value("PERMISSION_DENIED"));
        mvc.perform(put(BASE + "/cap-quyen/10/ngoai-le-chan").header(HttpHeaders.AUTHORIZATION, "Bearer valid-token").content("{}"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.errorCode").value("PERMISSION_DENIED"));
        mvc.perform(put(BASE + "/vai-tro/cv_ctsv/phan-he/DRL/quyen").header(HttpHeaders.AUTHORIZATION, "Bearer valid-token").content("{}"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.errorCode").value("PERMISSION_DENIED"));
        mvc.perform(patch(BASE + "/vai-tro/cv_ctsv/trang-thai").header(HttpHeaders.AUTHORIZATION, "Bearer valid-token").content("{}"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.errorCode").value("PERMISSION_DENIED"));
        mvc.perform(patch(BASE + "/quyen/ctsv.sync.manage/trang-thai").header(HttpHeaders.AUTHORIZATION, "Bearer valid-token").content("{}"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.errorCode").value("PERMISSION_DENIED"));
        mvc.perform(post(BASE + "/nguoi-dung").header(HttpHeaders.AUTHORIZATION, "Bearer valid-token").content("{bad"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.errorCode").value("PERMISSION_DENIED"));
        mvc.perform(patch(BASE + "/nguoi-dung/100").header(HttpHeaders.AUTHORIZATION, "Bearer valid-token").content("{}"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.errorCode").value("PERMISSION_DENIED"));
    }

    @Test
    void rejectsStrictJsonMalformedQueryParamsInvalidHeadersAndSilentPatchFallbacks() throws Exception {
        // Malformed query params -> RFC 7807 ProblemDetail 400 VALIDATION_ERROR (never raw Spring 400)
        for (String badQuery : List.of(
                "/cap-quyen?page=abc",
                "/cap-quyen?size=xyz",
                "/quyen?active=maybe",
                "/nguoi-dung?active=notbool",
                "/nhat-ky?page=abc",
                "/tai-khoan-chua-kich-hoat?size=abc")) {
            mvc.perform(get(BASE + badQuery).header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"))
                    .andExpect(status().isBadRequest())
                    .andExpect(header().string(HttpHeaders.CONTENT_TYPE, containsString(MediaType.APPLICATION_PROBLEM_JSON_VALUE)))
                    .andExpect(header().string(AuthzWebAdvice.HEADER_REVISION, "c42-u7"))
                    .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"))
                    .andExpect(jsonPath("$.authzAction").value("NONE"))
                    .andExpect(jsonPath("$.errors[0].field").isNotEmpty());
        }

        // Unknown field -> 400 VALIDATION_ERROR
        mvc.perform(post(BASE + "/cap-quyen")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                        .header("Idempotency-Key", VALID_IDEM_KEY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "userId": "101",
                                  "roleCode": "cv_ctsv",
                                  "moduleCode": "DRL",
                                  "effectiveFrom": "2026-12-09T00:00:00Z",
                                  "reason": "Cap quyen hop le",
                                  "unexpected": true
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, containsString(MediaType.APPLICATION_PROBLEM_JSON_VALUE)))
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[0].field").value("unexpected"));

        // Duplicate JSON key -> 400 VALIDATION_ERROR
        mvc.perform(put(BASE + "/vai-tro/cv_ctsv/phan-he/DRL/quyen")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                        .header(HttpHeaders.IF_MATCH, "\"abc\"")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"permissionCodes\":[],\"reason\":\"first reason\",\"reason\":\"second reason\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"));

        // Invalid Idempotency-Key -> 400 VALIDATION_ERROR
        mvc.perform(post(BASE + "/nguoi-dung")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                        .header("Idempotency-Key", "11111111-1111-4111-8111-11111111111A")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"));

        // Missing If-Match -> 428 PRECONDITION_REQUIRED (checked BEFORE body validation, even on empty '{}')
        mvc.perform(patch(BASE + "/cap-quyen/10")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isPreconditionRequired())
                .andExpect(jsonPath("$.errorCode").value("PRECONDITION_REQUIRED"));

        mvc.perform(patch(BASE + "/nguoi-dung/100")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isPreconditionRequired())
                .andExpect(jsonPath("$.errorCode").value("PRECONDITION_REQUIRED"));

        // Wildcard '*' and weak ETag -> 400 INVALID_PRECONDITION_HEADER (checked BEFORE body validation)
        mvc.perform(patch(BASE + "/vai-tro/cv_ctsv/trang-thai")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                        .header(HttpHeaders.IF_MATCH, "*")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("INVALID_PRECONDITION_HEADER"));

        mvc.perform(patch(BASE + "/quyen/ctsv.sync.manage/trang-thai")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                        .header(HttpHeaders.IF_MATCH, "W/\"weak\"")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("INVALID_PRECONDITION_HEADER"));

        // PATCH /cap-quyen/{id}: null effectiveFrom, null effectiveTo without clearEffectiveTo, empty PATCH, conflicting clearEffectiveTo -> 400
        mvc.perform(patch(BASE + "/cap-quyen/10")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                        .header(HttpHeaders.IF_MATCH, "\"abc\"")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"effectiveFrom\":null,\"reason\":\"Thu xoa moc bat dau\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"));

        mvc.perform(patch(BASE + "/cap-quyen/10")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                        .header(HttpHeaders.IF_MATCH, "\"abc\"")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"effectiveTo\":null,\"reason\":\"Gui effectiveTo null khong clearEffectiveTo\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"));

        mvc.perform(patch(BASE + "/cap-quyen/10")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                        .header(HttpHeaders.IF_MATCH, "\"abc\"")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"PATCH rong khong doi truong nao\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"));

        mvc.perform(patch(BASE + "/cap-quyen/10")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                        .header(HttpHeaders.IF_MATCH, "\"abc\"")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "effectiveTo": "2027-01-01T00:00:00Z",
                                  "clearEffectiveTo": true,
                                  "reason": "Xung dot tham so thoi han"
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"));

        // PATCH /nguoi-dung/{id} with no mutable field or unknown nested profile field -> 400
        mvc.perform(patch(BASE + "/nguoi-dung/100")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                        .header(HttpHeaders.IF_MATCH, "\"abc\"")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Chi gui ly do khong sua truong nao\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"));

        mvc.perform(patch(BASE + "/nguoi-dung/100")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                        .header(HttpHeaders.IF_MATCH, "\"abc\"")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "profiles": [{"profileType": "staff", "profileId": "1", "extra": 1}],
                                  "reason": "Gan ho so du truong la"
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"));

        // Paging size > 100 -> 400
        mvc.perform(get(BASE + "/cap-quyen?size=101")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"));
    }

    @Test
    void unexpectedRuntimeExceptionReturnsScopedProblemDetail500WithoutStackTraceLeak() throws Exception {
        unexpectedErrorRef.set(new IllegalStateException("SELECT secret_token FROM dbo.TaiKhoan WHERE id = 1"));

        MvcResult result = mvc.perform(get(BASE + "/vai-tro")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"))
                .andExpect(status().isInternalServerError())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, containsString(MediaType.APPLICATION_PROBLEM_JSON_VALUE)))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, AuthzWebAdvice.CACHE_CONTROL_PRIVATE_NO_STORE))
                .andExpect(header().string(HttpHeaders.VARY, containsString(HttpHeaders.AUTHORIZATION)))
                .andExpect(header().string(AuthzWebAdvice.HEADER_REVISION, "c42-u7"))
                .andExpect(jsonPath("$.status").value(500))
                .andExpect(jsonPath("$.errorCode").value("INTERNAL_ERROR"))
                .andExpect(jsonPath("$.authzAction").value("NONE"))
                .andExpect(jsonPath("$.traceId").isNotEmpty())
                .andExpect(jsonPath("$.timestamp").isNotEmpty())
                .andExpect(jsonPath("$.code").doesNotExist())
                .andReturn();

        String body = result.getResponse().getContentAsString();
        assertThat(body).doesNotContain("IllegalStateException");
        assertThat(body).doesNotContain("secret_token");
        assertThat(body).doesNotContain("TaiKhoan");
        assertThat(body).doesNotContain("at pbl6.");
    }

    @Test
    void internalErrorAdvicePreservesSpring4xxAndRethrowsClientDisconnect() throws Exception {
        // 406 Not Acceptable on incompatible Accept header (never masked as 500)
        mvc.perform(get(BASE + "/vai-tro")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                        .accept(MediaType.APPLICATION_XML))
                .andExpect(status().isNotAcceptable());

        // 405 Method Not Allowed on unsupported HTTP verb (never masked as 500)
        mvc.perform(delete(BASE + "/vai-tro")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"))
                .andExpect(status().isMethodNotAllowed());

        // 400 VALIDATION_ERROR on HttpMessageNotReadableException
        unexpectedErrorRef.set(new HttpMessageNotReadableException(
                "Malformed charset", new MockHttpInputMessage(new byte[0])));
        mvc.perform(get(BASE + "/vai-tro")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"))
                .andExpect(status().isBadRequest())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, containsString(MediaType.APPLICATION_PROBLEM_JSON_VALUE)))
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.authzAction").value("NONE"));
        unexpectedErrorRef.set(null);

        // 415 UNSUPPORTED_MEDIA_TYPE & AsyncRequestNotUsableException direct boundary verification
        var advice = new AuthzInternalErrorAdvice(catalogCache);
        var req = new MockHttpServletRequest("POST", BASE + "/cap-quyen");
        var res = new MockHttpServletResponse();

        var unsupportedRes = advice.handleUnexpectedException(
                new HttpMediaTypeNotSupportedException("application/xml not supported"), req, res);
        assertThat(unsupportedRes.getStatusCode().value()).isEqualTo(415);
        assertThat(unsupportedRes.getBody()).isNotNull();
        assertThat(unsupportedRes.getBody().getProperties()).containsEntry("errorCode", "UNSUPPORTED_MEDIA_TYPE");

        var disconnect = new AsyncRequestNotUsableException("Client closed connection");
        assertThatThrownBy(() -> advice.handleUnexpectedException(disconnect, req, new MockHttpServletResponse()))
                .isSameAs(disconnect);
    }

    @Test
    void parameterizedLivePlatformPermissionCheckSupportsSyncManageIndependently() {
        var actor = new ActorSession(100L, ACCOUNT_ID, 3L);

        hasRolesManageRef.set(Boolean.FALSE);
        hasSyncManageRef.set(Boolean.TRUE);
        support.precheckLivePlatformPermission(actor, AuthzAdminSupport.SYNC_MANAGE_PERMISSION);
        assertThatThrownBy(() -> support.precheckLiveRolesManage(actor))
                .isInstanceOfSatisfying(AuthzException.class, ex -> {
                    assertThat(ex.status()).isEqualTo(403);
                    assertThat(ex.errorCode()).isEqualTo("PERMISSION_DENIED");
                });

        hasRolesManageRef.set(Boolean.TRUE);
        hasSyncManageRef.set(Boolean.FALSE);
        support.precheckLiveRolesManage(actor);
        assertThatThrownBy(() -> support.precheckLivePlatformPermission(actor, AuthzAdminSupport.SYNC_MANAGE_PERMISSION))
                .isInstanceOfSatisfying(AuthzException.class, ex -> {
                    assertThat(ex.status()).isEqualTo(403);
                    assertThat(ex.errorCode()).isEqualTo("PERMISSION_DENIED");
                });
    }

    @Test
    void adminGetRoutesUseSingleReadTxWithoutRedundantL0L1QueriesWhileDirectServiceKeepsFull3LayerGuard()
            throws Exception {
        for (String path : List.of("/vai-tro", "/quyen", "/vai-tro/cv_ctsv/phan-he/DRL/quyen")) {
            resetCounters();
            mvc.perform(get(BASE + path).header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"));
            assertThat(readOnlyTxCount.get()).as("readOnlyTx for GET " + path).isEqualTo(1);
            assertThat(writeTxCount.get()).as("writeTx for GET " + path).isZero();
            assertThat(l0ReadCount.get()).as("redundant L0 read after EntryFilter for GET " + path).isZero();
            assertThat(l1StatusReadCount.get()).as("redundant L1A read after EntryFilter for GET " + path).isZero();
            assertThat(platformCheckCount.get()).as("single L1B check for GET " + path).isEqualTo(1);
        }

        // Direct Java/IT service invocation (entryVerified == false) must still verify full 3 layers in readTx
        resetCounters();
        catalogService.listRoles(new ActorSession(100L, ACCOUNT_ID, 3L));
        assertThat(readOnlyTxCount.get()).isEqualTo(1);
        assertThat(writeTxCount.get()).isZero();
        assertThat(l0ReadCount.get()).isEqualTo(1);
        assertThat(l1StatusReadCount.get()).isEqualTo(1);
        assertThat(platformCheckCount.get()).isEqualTo(1);
    }

    private void resetCounters() {
        readOnlyTxCount.set(0);
        writeTxCount.set(0);
        l0ReadCount.set(0);
        l1StatusReadCount.set(0);
        platformCheckCount.set(0);
    }

    @Test
    void springDiWiresAllAuthzAdminBeansAndDrlContributorWithSingleJdbcTemplate() {
        new ApplicationContextRunner()
                .withPropertyValues(
                        "ctsv.foundation.enabled=true",
                        "ctsv.auth.enabled=true",
                        "ctsv.auth.issuer=https://auth.ctsv.test")
                .withConfiguration(AutoConfigurations.of(JdbcTemplateAutoConfiguration.class))
                .withUserConfiguration(
                        AuthzConfiguration.class,
                        AuthzWebAdvice.class,
                        AuthzInternalErrorAdvice.class,
                        AuthzAdminController.class,
                        AuthzIdentityAdminController.class,
                        UserAdminController.class,
                        AuthzBootstrapController.class,
                        DrlConfiguration.class)
                .withBean(DataSource.class, NoOpDataSource::new)
                .withBean(PlatformTransactionManager.class, () -> new NoOpTransactionManager(new AtomicInteger(), new AtomicInteger()))
                .withBean(AuthAccess.class, AuthzAdminControllersTest::validOnlyAuthAccess)
                .withBean(AuthIdentityReadPort.class, () -> new EntryRefAuthIdentityReadPort(entryRef, new AtomicInteger()))
                .withBean(AuthUserManagementPort.class, () -> mock(AuthUserManagementPort.class))
                .withBean(ObjectMapper.class, ObjectMapper::new)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.getBeansOfType(JdbcTemplate.class)).hasSize(1);
                    assertThat(context).hasSingleBean(FoundationAuthzPort.class);
                    assertThat(context).hasSingleBean(SigningIdentityPort.class);
                    assertThat(context).hasSingleBean(SigningIdentityMutationGuard.class);
                    var identities = context.getBean(SigningIdentityPort.class);
                    assertThatThrownBy(() -> identities.lockForSigning(100L, ACCOUNT_ID))
                            .isInstanceOf(IllegalStateException.class);
                    assertThat(context).hasSingleBean(AuthzWebAdvice.class);
                    assertThat(context).hasSingleBean(AuthzInternalErrorAdvice.class);
                    assertThat(context).hasSingleBean(AuthzAdminHttp.class);
                    assertThat(context).hasSingleBean(AuthzAdminSupport.class);
                    assertThat(context).hasSingleBean(AuthzGrantAdminService.class);
                    assertThat(context).hasSingleBean(AuthzCatalogAdminService.class);
                    assertThat(context).hasSingleBean(AuthzIdentityAdminService.class);
                    assertThat(context).hasSingleBean(UserAdminService.class);
                    assertThat(context).hasSingleBean(UserAdminController.class);
                    assertThat(context).hasSingleBean(AuthzAdminController.class);
                    assertThat(context).hasSingleBean(AuthzIdentityAdminController.class);
                    assertThat(context.getBeansOfType(SubsystemContextualRoleContributor.class))
                            .hasSize(1)
                            .values()
                            .first()
                            .isInstanceOf(DrlContextualRoleContributor.class);
                });
    }

    private static AuthAccess validOnlyAuthAccess() {
        return new AuthAccess() {
            @Override
            public Principal verifyAccessToken(String token) {
                if ("valid-token".equals(token)) {
                    return PRINCIPAL;
                }
                throw AuthzAuthTestBridge.failure(401, "UNAUTHENTICATED");
            }

            @Override
            public State requireCtsvAccess(Principal principal, UUID mappedAccountId) {
                throw new AssertionError("Must not call requireCtsvAccess");
            }
        };
    }

    private static PermissionCatalog sampleCatalog(Instant loadedAt) {
        var roles = new LinkedHashMap<String, RoleMeta>();
        roles.put("admin_ctsv", new RoleMeta(1, "admin_ctsv", "GAN_TRUC_TIEP", "TOAN_TRUONG", true, true));
        roles.put("cv_ctsv", new RoleMeta(2, "cv_ctsv", "GAN_TRUC_TIEP", "TOAN_TRUONG", false, true));

        var perms = new LinkedHashMap<String, PermissionMeta>();
        perms.put("ctsv.roles.manage", new PermissionMeta(1, "ctsv.roles.manage", "CTSV", false, true, true));
        perms.put("ctsv.sync.manage", new PermissionMeta(2, "ctsv.sync.manage", "CTSV", false, false, true));
        perms.put("drl.round.read", new PermissionMeta(3, "drl.round.read", "DRL", true, false, true));

        var ceilings = new LinkedHashMap<RoleModuleKey, Map<String, CeilingEntry>>();
        ceilings.put(
                new RoleModuleKey("admin_ctsv", GrantModuleCode.CTSV),
                Map.of(
                        "ctsv.roles.manage", new CeilingEntry("ctsv.roles.manage", "TOAN_TRUONG", true),
                        "ctsv.sync.manage", new CeilingEntry("ctsv.sync.manage", "TOAN_TRUONG", false)));
        ceilings.put(
                new RoleModuleKey("cv_ctsv", GrantModuleCode.DRL),
                Map.of("drl.round.read", new CeilingEntry("drl.round.read", "TOAN_TRUONG", false)));

        var templates = new LinkedHashMap<RoleModuleKey, Set<String>>();
        templates.put(new RoleModuleKey("admin_ctsv", GrantModuleCode.CTSV), Set.of("ctsv.roles.manage", "ctsv.sync.manage"));
        templates.put(new RoleModuleKey("cv_ctsv", GrantModuleCode.DRL), Set.of("drl.round.read"));

        return new PermissionCatalog(42L, loadedAt, roles, perms, ceilings, templates);
    }

    private static final class L1StatusStubJdbcTemplate extends JdbcTemplate {
        private final AtomicReference<LoadedEntry> entryRef;
        private final AtomicReference<RuntimeException> unexpectedErrorRef;
        private final AtomicInteger l1StatusReadCount;

        L1StatusStubJdbcTemplate(
                AtomicReference<LoadedEntry> entryRef,
                AtomicReference<RuntimeException> unexpectedErrorRef,
                AtomicInteger l1StatusReadCount) {
            super(new NoOpDataSource());
            this.entryRef = entryRef;
            this.unexpectedErrorRef = unexpectedErrorRef;
            this.l1StatusReadCount = l1StatusReadCount;
        }

        @Override
        public <T> List<T> query(String sql, RowMapper<T> rowMapper) {
            return query(sql, rowMapper, new Object[0]);
        }

        @Override
        public <T> List<T> query(String sql, RowMapper<T> rowMapper, Object... args) {
            if (sql.contains("FROM dbo.nguoi_dung WHERE id = ?")) {
                l1StatusReadCount.incrementAndGet();
                var l1 = entryRef.get().l1Identity();
                try {
                    ResultSet rs = mock(ResultSet.class);
                    when(rs.getBoolean(1)).thenReturn(l1.active());
                    when(rs.getObject(2)).thenReturn(l1.deleted() ? Instant.now() : null);
                    return List.of(rowMapper.mapRow(rs, 0));
                } catch (Exception ex) {
                    throw new IllegalStateException(ex);
                }
            }
            if (unexpectedErrorRef.get() != null) {
                throw unexpectedErrorRef.get();
            }
            return List.of();
        }
    }

    private static final class EntryRefAuthIdentityReadPort implements AuthIdentityReadPort {
        @Override
        public Set<UUID> rootAccountsInCurrentTx() {
            return Set.of();
        }

        private final AtomicReference<LoadedEntry> entryRef;
        private final AtomicInteger l0ReadCount;

        EntryRefAuthIdentityReadPort(AtomicReference<LoadedEntry> entryRef, AtomicInteger l0ReadCount) {
            this.entryRef = entryRef;
            this.l0ReadCount = l0ReadCount;
        }

        @Override
        public Optional<AccountAuthState> findAccountStateInCurrentTx(UUID accountId, boolean lock) {
            l0ReadCount.incrementAndGet();
            var entry = entryRef.get();
            if (entry != null && entry.authState() != null && entry.authState().accountId().equals(accountId)) {
                return Optional.of(entry.authState());
            }
            return Optional.empty();
        }

        @Override public Map<UUID, AccountAuthState> lockAndReadAccountsInCurrentTx(Collection<UUID> accountIds) { return Map.of(); }
        @Override public List<VerifiedProfileLink> findVerifiedProfileLinksInCurrentTx(UUID accountId) { return List.of(); }
        @Override public List<AccountActivationSummary> searchAccountsForActivationInCurrentTx(String keywordPrefix, int offset, int limit) { return List.of(); }
    }

    private static final class NoOpDataSource implements DataSource {
        @Override public Connection getConnection() { throw new IllegalStateException("NoOpDataSource"); }
        @Override public Connection getConnection(String u, String p) { throw new IllegalStateException("NoOpDataSource"); }
        @Override public PrintWriter getLogWriter() { return null; }
        @Override public void setLogWriter(PrintWriter out) {}
        @Override public void setLoginTimeout(int seconds) {}
        @Override public int getLoginTimeout() { return 0; }
        @Override public Logger getParentLogger() { return Logger.getGlobal(); }
        @Override public <T> T unwrap(Class<T> iface) { throw new IllegalStateException("NoOpDataSource"); }
        @Override public boolean isWrapperFor(Class<?> iface) { return false; }
    }

    private static final class NoOpTransactionManager implements PlatformTransactionManager {
        private final AtomicInteger readOnlyTxCount;
        private final AtomicInteger writeTxCount;

        NoOpTransactionManager(AtomicInteger readOnlyTxCount, AtomicInteger writeTxCount) {
            this.readOnlyTxCount = readOnlyTxCount;
            this.writeTxCount = writeTxCount;
        }

        @Override
        public TransactionStatus getTransaction(TransactionDefinition definition) {
            if (definition != null && definition.isReadOnly()) {
                readOnlyTxCount.incrementAndGet();
            } else {
                writeTxCount.incrementAndGet();
            }
            return new SimpleTransactionStatus();
        }

        @Override public void commit(TransactionStatus status) {}
        @Override public void rollback(TransactionStatus status) {}
    }
}
