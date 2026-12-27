package pbl6.ctsv.foundation.authz;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.PrintWriter;
import java.sql.Connection;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.Logger;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.jdbc.JdbcTemplateAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.auth.AuthIdentityReadPort.AccountAuthState;
import pbl6.ctsv.auth.AuthzAuthTestBridge;
import pbl6.ctsv.drl.authz.DrlContextualRoleContributor;
import pbl6.ctsv.drl.config.DrlConfiguration;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.SubsystemCode;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;
import pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor;
import pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.AccessMode;
import pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicRoleCode;
import pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicRolePresence;
import pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicScope;
import pbl6.ctsv.foundation.authz.AuthzEntryFilter.LoadedEntry;
import pbl6.ctsv.foundation.authz.AuthzGrantReader.L1IdentityRecord;
import pbl6.ctsv.foundation.authz.FoundationAuthzService.DirectGrantSource;
import pbl6.ctsv.foundation.authz.PermissionCatalogCache.VersionedRead;
import pbl6.ctsv.foundation.authz.PermissionResolver.CeilingEntry;
import pbl6.ctsv.foundation.authz.PermissionResolver.DirectGrant;
import pbl6.ctsv.foundation.authz.PermissionResolver.DirectGrantSnapshot;
import pbl6.ctsv.foundation.authz.PermissionResolver.GrantModuleCode;
import pbl6.ctsv.foundation.authz.PermissionResolver.PermissionCatalog;
import pbl6.ctsv.foundation.authz.PermissionResolver.PermissionMeta;
import pbl6.ctsv.foundation.authz.PermissionResolver.RoleMeta;
import pbl6.ctsv.foundation.authz.PermissionResolver.RoleModuleKey;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AuthzBootstrapControllerTest {

    private static final UUID ACCOUNT_ID = UUID.fromString("22222222-2222-4222-8222-222222222222");
    private static final AuthAccess.Principal VALID_PRINCIPAL =
            new AuthAccess.Principal("https://auth.local", ACCOUNT_ID, 5L);

    private final AtomicReference<LoadedEntry> entryRef = new AtomicReference<>();
    private final AtomicReference<List<DirectGrant>> directGrantsRef = new AtomicReference<>(List.of());
    private final AtomicReference<RuntimeException> directGrantErrorRef = new AtomicReference<>();
    private PermissionCatalogCache catalogCache;
    private FoundationAuthzService authzService;

    @BeforeEach
    void setUp() {
        entryRef.set(new LoadedEntry(
                new AccountAuthState(ACCOUNT_ID, "cb.a", true, 5L, true, List.of("ctsv.access")),
                new L1IdentityRecord(101L, true, false, 7L, null, 201L)));
        directGrantsRef.set(List.of());
        directGrantErrorRef.set(null);

        var clock = Clock.fixed(Instant.parse("2026-12-09T00:00:00Z"), ZoneOffset.UTC);
        catalogCache = new PermissionCatalogCache(
                loadedAt -> new VersionedRead(42L, 42L, sampleCatalog(loadedAt)),
                clock);
        authzService = new FoundationAuthzService(
                catalogCache, stubGrantSource(directGrantsRef, directGrantErrorRef), new PermissionResolver());
    }

    @Test
    void separatesPlatformAndManagementPermissionsWithMultiRoleUnionAndStringifiedIds() throws Exception {
        directGrantsRef.set(List.of(
                new DirectGrant(
                        11L,
                        "cv_ctsv",
                        GrantModuleCode.DRL,
                        Set.of("drl.round.manage", "drl.round.read", "drl.signing.reconcile")),
                new DirectGrant(12L, "pho_truong_phong", GrantModuleCode.DRL, Set.of())));

        var mvc = buildMvc(List.of(fixedContributor(SubsystemCode.DRL, List.of())));

        mvc.perform(get(AuthzBootstrapController.BOOTSTRAP_PATH)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"))
                .andExpect(status().isOk())
                .andExpect(header().string(AuthzWebAdvice.HEADER_REVISION, "c42-u7"))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, AuthzWebAdvice.CACHE_CONTROL_PRIVATE_NO_STORE))
                .andExpect(header().string(HttpHeaders.VARY, containsString(HttpHeaders.AUTHORIZATION)))
                .andExpect(jsonPath("$.authzRevision").value("c42-u7"))
                .andExpect(jsonPath("$.identity.userId").value("101"))
                .andExpect(jsonPath("$.identity.studentId").value(nullValue()))
                .andExpect(jsonPath("$.identity.staffId").value("201"))
                .andExpect(jsonPath("$.authFunctions", contains("ctsv.access")))
                .andExpect(jsonPath("$.platformPermissions", hasSize(0)))
                .andExpect(jsonPath("$.managementPermissions.DRL", containsInAnyOrder(
                        "drl.record.review",
                        "drl.record.adjust",
                        "drl.round.read",
                        "drl.round.approve")))
                .andExpect(jsonPath("$.contextualAreas").isEmpty())
                .andExpect(jsonPath("$.degradedModules").doesNotExist());
    }

    @Test
    void platformPermissionsComeStrictlyFromAdminCtsvOnCtsvModuleAndRespectDeny() throws Exception {
        entryRef.set(new LoadedEntry(
                new AccountAuthState(
                        ACCOUNT_ID, "admin.ops", true, 5L, true,
                        List.of("ctsv.access", "auth.accounts.manage", "auth.rbac.read", "shcn.dot.xem")),
                new L1IdentityRecord(9007199254740993L, true, false, 11L, null, null)));
        directGrantsRef.set(List.of(
                new DirectGrant(1L, "admin_ctsv", GrantModuleCode.CTSV, Set.of("ctsv.sync.manage"))));

        var mvc = buildMvc(List.of());

        mvc.perform(get(AuthzBootstrapController.BOOTSTRAP_PATH)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"))
                .andExpect(status().isOk())
                .andExpect(header().string(AuthzWebAdvice.HEADER_REVISION, "c42-u11"))
                .andExpect(jsonPath("$.identity.userId").value("9007199254740993"))
                .andExpect(jsonPath("$.authFunctions", contains("auth.accounts.manage", "auth.rbac.read", "ctsv.access")))
                .andExpect(jsonPath("$.platformPermissions", contains("ctsv.roles.manage")))
                .andExpect(jsonPath("$.managementPermissions").isEmpty())
                .andExpect(jsonPath("$.contextualAreas").isEmpty())
                .andExpect(jsonPath("$.degradedModules").doesNotExist());
    }

    @Test
    void projectsContextualAreasWithPerRoleHistoryOnlyReadOnlyFilteringAcrossMultipleSubsystems() throws Exception {
        entryRef.set(new LoadedEntry(
                new AccountAuthState(ACCOUNT_ID, "sv.gv", true, 5L, true, List.of("ctsv.access")),
                new L1IdentityRecord(106L, true, false, 0L, 1001L, 2001L)));

        var drlContributor = fixedContributor(SubsystemCode.DRL, List.of(
                new DynamicRolePresence(DynamicScope.CA_NHAN, DynamicRoleCode.SINH_VIEN, AccessMode.ACTIVE),
                new DynamicRolePresence(DynamicScope.LOP, DynamicRoleCode.LOP_TRUONG, AccessMode.HISTORY_ONLY),
                new DynamicRolePresence(DynamicScope.LOP, DynamicRoleCode.GVCN, AccessMode.ACTIVE),
                new DynamicRolePresence(DynamicScope.DON_VI, DynamicRoleCode.KHOA, AccessMode.HISTORY_ONLY)));
        // Second subsystem plugs into SPI with zero changes to Foundation core
        var shcnContributor = fixedContributor(SubsystemCode.SHCN, List.of(
                new DynamicRolePresence(DynamicScope.CA_NHAN, DynamicRoleCode.SINH_VIEN, AccessMode.HISTORY_ONLY)));

        var mvc = buildMvc(List.of(drlContributor, shcnContributor));

        mvc.perform(get(AuthzBootstrapController.BOOTSTRAP_PATH)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.identity.studentId").value("1001"))
                .andExpect(jsonPath("$.identity.staffId").value("2001"))
                .andExpect(jsonPath("$.contextualAreas.DRL.CA_NHAN.mode").value("ACTIVE"))
                .andExpect(jsonPath("$.contextualAreas.DRL.CA_NHAN.navPermissions", contains("drl.self.interact", "drl.self.read")))
                // LOP combines ACTIVE gvcn (read + sign) with HISTORY_ONLY lop_truong (read only; drl.class.manage filtered out)
                .andExpect(jsonPath("$.contextualAreas.DRL.LOP.mode").value("ACTIVE"))
                .andExpect(jsonPath("$.contextualAreas.DRL.LOP.roleAccess", hasSize(2)))
                .andExpect(jsonPath("$.contextualAreas.DRL.LOP.navPermissions", contains("drl.class.read", "drl.signing.sign")))
                // DON_VI is HISTORY_ONLY -> only drl.unit.read
                .andExpect(jsonPath("$.contextualAreas.DRL.DON_VI.mode").value("HISTORY_ONLY"))
                .andExpect(jsonPath("$.contextualAreas.DRL.DON_VI.navPermissions", contains("drl.unit.read")))
                // Second subsystem SHCN resolved cleanly without touching Foundation core
                .andExpect(jsonPath("$.contextualAreas.SHCN.CA_NHAN.mode").value("HISTORY_ONLY"))
                .andExpect(jsonPath("$.contextualAreas.SHCN.CA_NHAN.navPermissions", contains("shcn.self.read")))
                .andExpect(jsonPath("$.degradedModules").doesNotExist());
    }

    @Test
    void isolatesSpiTimeoutAndContractViolationsIntoDegradedModulesWhileReturning200() throws Exception {
        directGrantsRef.set(List.of(new DirectGrant(1L, "admin_ctsv", GrantModuleCode.CTSV, Set.of())));
        entryRef.set(new LoadedEntry(
                new AccountAuthState(ACCOUNT_ID, "admin.multi", true, 5L, true, List.of("ctsv.access")),
                new L1IdentityRecord(101L, true, false, 3L, 1001L, 201L)));

        var timedOutDrl = new SubsystemContextualRoleContributor() {
            @Override
            public SubsystemCode subsystem() {
                return SubsystemCode.DRL;
            }

            @Override
            public List<DynamicRolePresence> findDynamicRoles(UserIdentity identity) {
                throw new QueryTimeoutException("SQL timeout after 2s");
            }
        };
        var invalidContractMghp = fixedContributor(SubsystemCode.MGHP, List.of(
                // Invalid: LOP_TRUONG placed in DON_VI scope -> PermissionResolver rejects -> isolated into degradedModules
                new DynamicRolePresence(DynamicScope.DON_VI, DynamicRoleCode.LOP_TRUONG, AccessMode.ACTIVE)));
        var healthyShcn = fixedContributor(SubsystemCode.SHCN, List.of(
                new DynamicRolePresence(DynamicScope.CA_NHAN, DynamicRoleCode.SINH_VIEN, AccessMode.ACTIVE)));

        var mvc = buildMvc(List.of(timedOutDrl, invalidContractMghp, healthyShcn));

        mvc.perform(get(AuthzBootstrapController.BOOTSTRAP_PATH)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"))
                .andExpect(status().isOk())
                .andExpect(header().string(AuthzWebAdvice.HEADER_REVISION, "c42-u3"))
                .andExpect(jsonPath("$.platformPermissions", contains("ctsv.roles.manage", "ctsv.sync.manage")))
                .andExpect(jsonPath("$.contextualAreas.DRL").doesNotExist())
                .andExpect(jsonPath("$.contextualAreas.MGHP").doesNotExist())
                .andExpect(jsonPath("$.contextualAreas.SHCN.CA_NHAN.mode").value("ACTIVE"))
                .andExpect(jsonPath("$.degradedModules", contains("MGHP", "DRL")));
    }

    @Test
    void callsContributorsSequentiallyOutsideTransactionAndHandlesNullReturnAndMissingContext() throws Exception {
        var callLog = new ArrayList<String>();
        long requestThreadId = Thread.currentThread().threadId();

        var mghp = new SubsystemContextualRoleContributor() {
            @Override
            public SubsystemCode subsystem() {
                return SubsystemCode.MGHP;
            }

            @Override
            public List<DynamicRolePresence> findDynamicRoles(UserIdentity identity) {
                assertThat(Thread.currentThread().threadId()).isEqualTo(requestThreadId);
                assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
                callLog.add("MGHP");
                return null; // contract violation -> degradedModules
            }
        };
        var drl = new SubsystemContextualRoleContributor() {
            @Override
            public SubsystemCode subsystem() {
                return SubsystemCode.DRL;
            }

            @Override
            public List<DynamicRolePresence> findDynamicRoles(UserIdentity identity) {
                assertThat(Thread.currentThread().threadId()).isEqualTo(requestThreadId);
                assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
                callLog.add("DRL");
                return List.of();
            }
        };

        // Pass in reverse order; controller must order deterministically by SubsystemCode ordinal
        var mvc = buildMvc(List.of(drl, mghp));
        mvc.perform(get(AuthzBootstrapController.BOOTSTRAP_PATH)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.contextualAreas").isEmpty())
                .andExpect(jsonPath("$.degradedModules", contains("MGHP")));
        assertThat(callLog).containsExactly("MGHP", "DRL");

        // Direct call bypassing EntryFilter (missing AuthzRequestContext) fails closed with 401
        var unfilteredMvc = MockMvcBuilders.standaloneSetup(new AuthzBootstrapController(authzService, List.of()))
                .setControllerAdvice(new AuthzWebAdvice(catalogCache))
                .build();
        unfilteredMvc.perform(get(AuthzBootstrapController.BOOTSTRAP_PATH))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("UNAUTHENTICATED"))
                .andExpect(jsonPath("$.authzAction").value("RELOGIN"));
    }

    @Test
    void omitsContextualAreaAndSubsystemWhenKillSwitchLeavesZeroNavPermissions() throws Exception {
        var clock = Clock.fixed(Instant.parse("2026-12-09T00:00:00Z"), ZoneOffset.UTC);
        var killedCatalogCache = new PermissionCatalogCache(
                loadedAt -> new VersionedRead(43L, 43L, sampleCatalogWithUnitReadDisabled(loadedAt)),
                clock);
        var killedAuthzService = new FoundationAuthzService(
                killedCatalogCache,
                stubGrantSource(new AtomicReference<>(List.of()), new AtomicReference<>()),
                new PermissionResolver());
        var drl = fixedContributor(SubsystemCode.DRL, List.of(
                new DynamicRolePresence(DynamicScope.DON_VI, DynamicRoleCode.KHOA, AccessMode.HISTORY_ONLY)));

        var entryFilter = new AuthzEntryFilter(validOnlyAuthAccess(), p -> entryRef.get(), killedCatalogCache, new ObjectMapper());
        var mvc = MockMvcBuilders.standaloneSetup(new AuthzBootstrapController(killedAuthzService, List.of(drl)))
                .setControllerAdvice(new AuthzWebAdvice(killedCatalogCache))
                .addFilters(entryFilter)
                .build();

        mvc.perform(get(AuthzBootstrapController.BOOTSTRAP_PATH)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"))
                .andExpect(status().isOk())
                .andExpect(header().string(AuthzWebAdvice.HEADER_REVISION, "c43-u7"))
                .andExpect(jsonPath("$.contextualAreas").isEmpty())
                .andExpect(jsonPath("$.degradedModules").doesNotExist());
    }

    @Test
    void returnsProblemDetail503WhenDirectGrantLookupFailsWithDataAccessException() throws Exception {
        directGrantErrorRef.set(new DataAccessResourceFailureException("Simulated SQL pool failure"));
        var mvc = buildMvc(List.of(fixedContributor(SubsystemCode.DRL, List.of())));

        mvc.perform(get(AuthzBootstrapController.BOOTSTRAP_PATH)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, containsString(MediaType.APPLICATION_PROBLEM_JSON_VALUE)))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, AuthzWebAdvice.CACHE_CONTROL_PRIVATE_NO_STORE))
                .andExpect(header().string(HttpHeaders.VARY, containsString(HttpHeaders.AUTHORIZATION)))
                .andExpect(header().string(AuthzWebAdvice.HEADER_REVISION, "c42-u7"))
                .andExpect(jsonPath("$.errorCode").value("DEPENDENCY_UNAVAILABLE"))
                .andExpect(jsonPath("$.authzAction").value("NONE"))
                .andExpect(jsonPath("$.traceId").isNotEmpty())
                .andExpect(jsonPath("$.timestamp").isNotEmpty())
                .andExpect(jsonPath("$.code").doesNotExist());
    }

    @Test
    void springDiWiresAuthzConfigurationBootstrapControllerAndDrlContributorWithSingleJdbcTemplate() {
        new ApplicationContextRunner()
                .withPropertyValues("ctsv.foundation.enabled=true")
                .withConfiguration(AutoConfigurations.of(JdbcTemplateAutoConfiguration.class))
                .withUserConfiguration(AuthzConfiguration.class, AuthzBootstrapController.class, DrlConfiguration.class)
                .withBean(DataSource.class, NoOpDataSource::new)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.getBeansOfType(JdbcTemplate.class)).hasSize(1);
                    assertThat(context).hasSingleBean(FoundationAuthzService.class);
                    assertThat(context).hasSingleBean(AuthzBootstrapController.class);
                    assertThat(context.getBeansOfType(SubsystemContextualRoleContributor.class))
                            .hasSize(1)
                            .values()
                            .first()
                            .isInstanceOf(DrlContextualRoleContributor.class);
                });
    }

    @Test
    void rejectsInvalidOrDuplicateSubsystemContributorsFailFastAndEnforcesEntryFilter() throws Exception {
        assertThatThrownBy(() -> new AuthzBootstrapController(
                authzService,
                List.of(
                        fixedContributor(SubsystemCode.DRL, List.of()),
                        fixedContributor(SubsystemCode.DRL, List.of()))))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new AuthzBootstrapController(
                authzService,
                Collections.singletonList(null)))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new AuthzBootstrapController(
                authzService,
                List.of(fixedContributor(null, List.of()))))
                .isInstanceOf(IllegalStateException.class);

        entryRef.set(new LoadedEntry(
                new AccountAuthState(ACCOUNT_ID, "locked.user", true, 5L, true, List.of("ctsv.access")),
                new L1IdentityRecord(101L, false, false, 7L, null, 201L)));
        var mvc = buildMvc(List.of(fixedContributor(SubsystemCode.DRL, List.of())));

        mvc.perform(get(AuthzBootstrapController.BOOTSTRAP_PATH)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"))
                .andExpect(status().isForbidden())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, containsString(MediaType.APPLICATION_PROBLEM_JSON_VALUE)))
                .andExpect(jsonPath("$.errorCode").value("ACCOUNT_DISABLED"))
                .andExpect(jsonPath("$.authzAction").value("RELOGIN"));
    }

    @Test void bootstrapPublishesTheVerifiedIdentityFullNameForTheSharedSidebar() throws Exception {
        var original=entryRef.get();
        entryRef.set(new LoadedEntry(original.authState(),new L1IdentityRecord(101L,true,false,7L,null,201L,"Họ tên cán bộ")));
        buildMvc(List.of()).perform(get(AuthzBootstrapController.BOOTSTRAP_PATH).header(HttpHeaders.AUTHORIZATION,"Bearer valid-token"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.identity.fullName").value("Họ tên cán bộ"));
    }

    private MockMvc buildMvc(List<SubsystemContextualRoleContributor> contributors) {
        var entryFilter = new AuthzEntryFilter(validOnlyAuthAccess(), p -> entryRef.get(), catalogCache, new ObjectMapper());
        return MockMvcBuilders.standaloneSetup(new AuthzBootstrapController(authzService, contributors))
                .setControllerAdvice(new AuthzWebAdvice(catalogCache))
                .addFilters(entryFilter)
                .build();
    }

    private static AuthAccess validOnlyAuthAccess() {
        return new AuthAccess() {
            @Override
            public Principal verifyAccessToken(String token) {
                if ("valid-token".equals(token)) {
                    return VALID_PRINCIPAL;
                }
                throw AuthzAuthTestBridge.failure(401, "UNAUTHENTICATED");
            }

            @Override
            public State requireCtsvAccess(Principal principal, UUID mappedAccountId) {
                throw new UnsupportedOperationException("Must not call requireCtsvAccess");
            }
        };
    }

    private static PermissionCatalog sampleCatalogWithUnitReadDisabled(Instant loadedAt) {
        var base = sampleCatalog(loadedAt);
        var perms = new LinkedHashMap<>(base.permissions());
        perms.put("drl.unit.read", new PermissionMeta(12, "drl.unit.read", "DRL", true, false, false));
        return new PermissionCatalog(43L, loadedAt, base.roles(), perms, base.ceilings(), base.templates());
    }

    private static SubsystemContextualRoleContributor fixedContributor(
            SubsystemCode subsystem, List<DynamicRolePresence> presences) {
        return new SubsystemContextualRoleContributor() {
            @Override
            public SubsystemCode subsystem() {
                return subsystem;
            }

            @Override
            public List<DynamicRolePresence> findDynamicRoles(UserIdentity identity) {
                return presences;
            }
        };
    }

    private static PermissionCatalog sampleCatalog(Instant loadedAt) {
        var roles = new LinkedHashMap<String, RoleMeta>();
        roles.put("admin_ctsv", new RoleMeta(1, "admin_ctsv", "GAN_TRUC_TIEP", "TOAN_TRUONG", true, true));
        roles.put("cv_ctsv", new RoleMeta(2, "cv_ctsv", "GAN_TRUC_TIEP", "TOAN_TRUONG", false, true));
        roles.put("pho_truong_phong", new RoleMeta(3, "pho_truong_phong", "GAN_TRUC_TIEP", "TOAN_TRUONG", false, true));
        roles.put("khoa", new RoleMeta(4, "khoa", "SUY_DIEN_DONG", "DON_VI", false, true));
        roles.put("gvcn", new RoleMeta(5, "gvcn", "SUY_DIEN_DONG", "LOP", false, true));
        roles.put("lop_truong", new RoleMeta(6, "lop_truong", "SUY_DIEN_DONG", "LOP", false, true));
        roles.put("sinh_vien", new RoleMeta(7, "sinh_vien", "SUY_DIEN_DONG", "CA_NHAN", false, true));

        var perms = new LinkedHashMap<String, PermissionMeta>();
        addPerm(perms, 1, "ctsv.roles.manage", "CTSV", false, true);
        addPerm(perms, 2, "ctsv.sync.manage", "CTSV", false, false);
        addPerm(perms, 3, "ctsv.files.uploadDocument", "CTSV", false, false);
        addPerm(perms, 5, "drl.round.manage", "DRL", false, false);
        addPerm(perms, 6, "drl.round.read", "DRL", true, false);
        addPerm(perms, 7, "drl.record.review", "DRL", false, false);
        addPerm(perms, 8, "drl.record.adjust", "DRL", false, false);
        addPerm(perms, 9, "drl.signing.reconcile", "DRL", false, false);
        addPerm(perms, 11, "drl.round.approve", "DRL", false, false);
        addPerm(perms, 12, "drl.unit.read", "DRL", true, false);
        addPerm(perms, 14, "drl.class.read", "DRL", true, false);
        addPerm(perms, 15, "drl.class.manage", "DRL", false, false);
        addPerm(perms, 16, "drl.signing.sign", "DRL", false, false);
        addPerm(perms, 17, "drl.self.read", "DRL", true, false);
        addPerm(perms, 18, "drl.self.interact", "DRL", false, false);
        addPerm(perms, 19, "shcn.self.read", "SHCN", true, false);
        addPerm(perms, 20, "shcn.self.interact", "SHCN", false, false);

        var ceilings = new LinkedHashMap<RoleModuleKey, Map<String, CeilingEntry>>();
        var templates = new LinkedHashMap<RoleModuleKey, Set<String>>();

        bind(ceilings, templates, "admin_ctsv", GrantModuleCode.CTSV, "TOAN_TRUONG",
                Set.of("ctsv.roles.manage", "ctsv.sync.manage"), Set.of("ctsv.roles.manage"));
        bind(ceilings, templates, "cv_ctsv", GrantModuleCode.DRL, "TOAN_TRUONG",
                Set.of("drl.round.manage", "drl.round.read", "drl.record.review",
                        "drl.record.adjust", "drl.signing.reconcile"),
                Set.of());
        bind(ceilings, templates, "pho_truong_phong", GrantModuleCode.DRL, "TOAN_TRUONG",
                Set.of("drl.round.read", "drl.round.approve"), Set.of());
        bind(ceilings, templates, "khoa", GrantModuleCode.DRL, "DON_VI",
                Set.of("drl.unit.read", "drl.signing.sign"), Set.of());
        bind(ceilings, templates, "gvcn", GrantModuleCode.DRL, "LOP",
                Set.of("drl.class.read", "drl.signing.sign"), Set.of());
        bind(ceilings, templates, "lop_truong", GrantModuleCode.DRL, "LOP",
                Set.of("drl.class.read", "drl.class.manage", "drl.signing.sign"), Set.of());
        bind(ceilings, templates, "sinh_vien", GrantModuleCode.DRL, "CA_NHAN",
                Set.of("drl.self.read", "drl.self.interact"), Set.of());
        bind(ceilings, templates, "sinh_vien", GrantModuleCode.SHCN, "CA_NHAN",
                Set.of("shcn.self.read", "shcn.self.interact"), Set.of());

        return new PermissionCatalog(42L, loadedAt, roles, perms, ceilings, templates);
    }

    private static void addPerm(
            Map<String, PermissionMeta> perms, long id, String code, String owner, boolean readOnly, boolean prot) {
        perms.put(code, new PermissionMeta(id, code, owner, readOnly, prot, true));
    }

    private static void bind(
            Map<RoleModuleKey, Map<String, CeilingEntry>> ceilings,
            Map<RoleModuleKey, Set<String>> templates,
            String role,
            GrantModuleCode module,
            String scope,
            Set<String> perms,
            Set<String> mandatory) {
        var key = new RoleModuleKey(role, module);
        var map = new LinkedHashMap<String, CeilingEntry>();
        for (String perm : perms) {
            map.put(perm, new CeilingEntry(perm, scope, mandatory.contains(perm)));
        }
        ceilings.put(key, map);
        templates.put(key, perms);
    }

    private static DirectGrantSource stubGrantSource(
            AtomicReference<List<DirectGrant>> grantsRef,
            AtomicReference<RuntimeException> errorRef) {
        return new DirectGrantSource() {
            @Override
            public DirectGrantSnapshot readDirectGrants(long userId, GrantModuleCode moduleCode) {
                if (errorRef.get() != null) {
                    throw errorRef.get();
                }
                var filtered = grantsRef.get().stream()
                        .filter(g -> g.moduleCode() == moduleCode)
                        .toList();
                return new DirectGrantSnapshot(filtered, false);
            }

            @Override
            public List<DirectGrant> readAllActiveDirectGrants(long userId) {
                if (errorRef.get() != null) {
                    throw errorRef.get();
                }
                return grantsRef.get();
            }
        };
    }

    private static final class NoOpDataSource implements DataSource {
        @Override public Connection getConnection() { throw new UnsupportedOperationException(); }
        @Override public Connection getConnection(String u, String p) { throw new UnsupportedOperationException(); }
        @Override public PrintWriter getLogWriter() { return null; }
        @Override public void setLogWriter(PrintWriter out) {}
        @Override public void setLoginTimeout(int seconds) {}
        @Override public int getLoginTimeout() { return 0; }
        @Override public Logger getParentLogger() { return Logger.getGlobal(); }
        @Override public <T> T unwrap(Class<T> iface) { throw new UnsupportedOperationException(); }
        @Override public boolean isWrapperFor(Class<?> iface) { return false; }
    }
}
