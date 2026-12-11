package pbl6.ctsv.foundation.authz;

import java.time.Instant;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.DenialReason;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.SubsystemCode;
import pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.AccessMode;
import pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicRoleCode;
import pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicRolePresence;
import pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicScope;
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

class PermissionResolverTest {

    private final PermissionResolver resolver = new PermissionResolver();

    @Test
    void unionsMultipleConcurrentDirectGrantsOnSameSubsystemAfterPerGrantDeny() {
        var catalog = sampleCatalog();
        var cvGrant = new DirectGrant(
                10L,
                "cv_ctsv",
                GrantModuleCode.DRL,
                Set.of("drl.round.manage", "drl.round.read", "ctsv.files.uploadDocument", "drl.signing.reconcile"));
        var ptpGrant = new DirectGrant(11L, "pho_truong_phong", GrantModuleCode.DRL, Set.of());
        var snapshot = new DirectGrantSnapshot(List.of(cvGrant, ptpGrant), false);

        var view = resolver.resolveDirectPermissions(catalog, GrantModuleCode.DRL, snapshot.activeGrants());
        assertThat(view.permissions()).containsExactlyInAnyOrder(
                "drl.config.manage",
                "drl.record.review",
                "drl.record.adjust",
                "drl.round.read",
                "drl.approval.read",
                "drl.round.approve");

        // Denied on cv_ctsv, still granted via pho_truong_phong -> ALLOWED
        var readDecision = resolver.checkDirect(catalog, GrantModuleCode.DRL, snapshot, "drl.round.read");
        assertThat(readDecision.allowed()).isTrue();

        // Denied on cv_ctsv and outside ceiling of pho_truong_phong -> PERMISSION_REVOKED_OR_CHANGED
        var manageDecision = resolver.checkDirect(catalog, GrantModuleCode.DRL, snapshot, "drl.round.manage");
        assertThat(manageDecision.allowed()).isFalse();
        assertThat(manageDecision.reason()).isEqualTo(DenialReason.PERMISSION_REVOKED_OR_CHANGED);
        assertThat(manageDecision.authzAction()).isEqualTo("RELOAD_CAPABILITIES");
    }

    @Test
    void enforcesSubsystemIsolationAndWorksGenericallyForSecondSubsystemWithoutHardcoding() {
        var catalog = sampleCatalogWithSecondSubsystem();
        var drlGrant = new DirectGrant(1L, "cv_ctsv", GrantModuleCode.DRL, Set.of());
        var mghpGrant = new DirectGrant(2L, "cv_ctsv", GrantModuleCode.MGHP, Set.of());

        var drlOnly = resolver.resolveDirectPermissions(catalog, GrantModuleCode.DRL, List.of(drlGrant, mghpGrant));
        assertThat(drlOnly.permissions()).contains("drl.round.read", "ctsv.files.uploadDocument")
                .doesNotContain("mghp.round.read");

        var mghpOnly = resolver.resolveDirectPermissions(catalog, GrantModuleCode.MGHP, List.of(drlGrant, mghpGrant));
        assertThat(mghpOnly.permissions()).containsExactly("mghp.round.read");

        // Unseeded subsystem fails closed with empty permissions
        var shcnOnly = resolver.resolveDirectPermissions(
                catalog, GrantModuleCode.SHCN, List.of(new DirectGrant(3L, "cv_ctsv", GrantModuleCode.SHCN, Set.of())));
        assertThat(shcnOnly.isEmpty()).isTrue();

        // Wildcard "*" is never allowed
        var wildcard = resolver.checkDirect(
                catalog, GrantModuleCode.DRL, new DirectGrantSnapshot(List.of(drlGrant), false), "*");
        assertThat(wildcard.allowed()).isFalse();
        assertThat(wildcard.reason()).isEqualTo(DenialReason.PERMISSION_DENIED);
    }

    @Test
    void projectsPlatformPermissionsOnlyFromAdminCtsvOnCtsvModuleAndAllowsSyncDeny() {
        var catalog = sampleCatalog();
        var adminGrant = new DirectGrant(
                100L, "admin_ctsv", GrantModuleCode.CTSV, Set.of("ctsv.sync.manage", "ctsv.roles.manage"));
        var cvDrlGrant = new DirectGrant(101L, "cv_ctsv", GrantModuleCode.DRL, Set.of());

        var platform = resolver.resolvePlatformPermissions(catalog, List.of(adminGrant, cvDrlGrant));
        // Protected ctsv.roles.manage stays effective even if a corrupted DENY tried to block it;
        // ctsv.sync.manage is not protected so DENY removes it; cv_ctsv/DRL contributes nothing here.
        assertThat(platform.permissions()).containsExactly("ctsv.roles.manage");

        // Non-admin direct grant on DRL contributes 0 platform permissions
        assertThat(resolver.resolvePlatformPermissions(catalog, List.of(cvDrlGrant)).isEmpty()).isTrue();
    }

    @Test
    void distinguishesKillSwitchRevokedGrantAndNeverAuthorizedUser() {
        var killedPermCatalog = sampleCatalogWith(Map.of(), Map.of("drl.round.manage", false), Map.of());
        var activeGrant = new DirectGrant(1L, "cv_ctsv", GrantModuleCode.DRL, Set.of());
        var activeSnapshot = new DirectGrantSnapshot(List.of(activeGrant), false);

        var killedPerm = resolver.checkDirect(killedPermCatalog, GrantModuleCode.DRL, activeSnapshot, "drl.round.manage");
        assertThat(killedPerm.allowed()).isFalse();
        assertThat(killedPerm.reason()).isEqualTo(DenialReason.FEATURE_DISABLED_BY_KILLSWITCH);
        assertThat(killedPerm.authzAction()).isEqualTo("RELOAD_CAPABILITIES");

        var killedRoleCatalog = sampleCatalogWith(Map.of("cv_ctsv", false), Map.of(), Map.of());
        var killedRole = resolver.checkDirect(killedRoleCatalog, GrantModuleCode.DRL, activeSnapshot, "drl.round.manage");
        assertThat(killedRole.allowed()).isFalse();
        assertThat(killedRole.reason()).isEqualTo(DenialReason.FEATURE_DISABLED_BY_KILLSWITCH);

        var catalog = sampleCatalog();
        var revokedSnapshot = new DirectGrantSnapshot(List.of(), true);
        var revoked = resolver.checkDirect(catalog, GrantModuleCode.DRL, revokedSnapshot, "drl.round.manage");
        assertThat(revoked.allowed()).isFalse();
        assertThat(revoked.reason()).isEqualTo(DenialReason.PERMISSION_REVOKED_OR_CHANGED);

        var neverGranted = resolver.checkDirect(
                catalog, GrantModuleCode.DRL, new DirectGrantSnapshot(List.of(), false), "drl.round.manage");
        assertThat(neverGranted.allowed()).isFalse();
        assertThat(neverGranted.reason()).isEqualTo(DenialReason.PERMISSION_DENIED);
        assertThat(neverGranted.authzAction()).isEqualTo("NONE");

        var ptpOnly = new DirectGrantSnapshot(List.of(new DirectGrant(2L, "pho_truong_phong", GrantModuleCode.DRL, Set.of())), false);
        var outsideCeiling = resolver.checkDirect(catalog, GrantModuleCode.DRL, ptpOnly, "drl.round.manage");
        assertThat(outsideCeiling.allowed()).isFalse();
        assertThat(outsideCeiling.reason()).isEqualTo(DenialReason.PERMISSION_DENIED);

        // Killed pho_truong_phong requesting permission OUTSIDE its ceiling must return PERMISSION_DENIED, not KILLSWITCH
        var killedPtpCatalog = sampleCatalogWith(Map.of("pho_truong_phong", false), Map.of(), Map.of());
        var killedPtpOutside = resolver.checkDirect(killedPtpCatalog, GrantModuleCode.DRL, ptpOnly, "drl.round.manage");
        assertThat(killedPtpOutside.allowed()).isFalse();
        assertThat(killedPtpOutside.reason()).isEqualTo(DenialReason.PERMISSION_DENIED);
        var killedPtpInside = resolver.checkDirect(killedPtpCatalog, GrantModuleCode.DRL, ptpOnly, "drl.round.approve");
        assertThat(killedPtpInside.allowed()).isFalse();
        assertThat(killedPtpInside.reason()).isEqualTo(DenialReason.FEATURE_DISABLED_BY_KILLSWITCH);
    }

    @Test
    void preservesDeterministicSortedOrderOnResolvedPermissionViews() {
        var catalog = sampleCatalog();
        var view = resolver.resolveDirectPermissions(
                catalog,
                GrantModuleCode.DRL,
                List.of(new DirectGrant(1L, "pho_truong_phong", GrantModuleCode.DRL, Set.of())));
        assertThat(view.permissions()).containsExactly("drl.approval.read", "drl.round.approve", "drl.round.read");
    }

    @Test
    void filtersReadOnlyPerDynamicRoleBeforeUnioningContextualAreas() {
        var catalog = sampleCatalog();
        var presences = List.of(
                new DynamicRolePresence(DynamicScope.DON_VI, DynamicRoleCode.KHOA, AccessMode.HISTORY_ONLY),
                new DynamicRolePresence(DynamicScope.LOP, DynamicRoleCode.GVCN, AccessMode.ACTIVE),
                new DynamicRolePresence(DynamicScope.LOP, DynamicRoleCode.LOP_TRUONG, AccessMode.HISTORY_ONLY));

        var areas = resolver.resolveContextualAreas(catalog, SubsystemCode.DRL, presences);
        assertThat(areas).containsOnlyKeys(DynamicScope.DON_VI, DynamicScope.LOP);

        var unitArea = areas.get(DynamicScope.DON_VI);
        assertThat(unitArea.mode()).isEqualTo(AccessMode.HISTORY_ONLY);
        assertThat(unitArea.navPermissions()).containsExactly("drl.unit.read");

        // LOP merges ACTIVE gvcn (drl.class.read, drl.signing.sign) + HISTORY_ONLY lop_truong (only readOnly drl.class.read).
        // Write permission drl.class.manage of HISTORY_ONLY lop_truong must NOT leak into LOP navPermissions!
        var classArea = areas.get(DynamicScope.LOP);
        assertThat(classArea.mode()).isEqualTo(AccessMode.ACTIVE);
        assertThat(classArea.navPermissions()).containsExactlyInAnyOrder("drl.class.read", "drl.signing.sign");
    }

    @Test
    void omitsContextualAreaWhenAllPermissionsKilledOrTemplateEmptyAndRejectsScopeMismatch() {
        var killedKhoa = sampleCatalogWith(Map.of("khoa", false), Map.of(), Map.of());
        var areas = resolver.resolveContextualAreas(
                killedKhoa,
                SubsystemCode.DRL,
                List.of(new DynamicRolePresence(DynamicScope.DON_VI, DynamicRoleCode.KHOA, AccessMode.ACTIVE)));
        assertThat(areas).isEmpty();

        // Scope mismatch (e.g. LOP_TRUONG claiming DON_VI) must be rejected fail-closed
        var catalog = sampleCatalog();
        assertThatThrownBy(() -> resolver.resolveContextualAreas(
                catalog,
                SubsystemCode.DRL,
                List.of(new DynamicRolePresence(DynamicScope.DON_VI, DynamicRoleCode.LOP_TRUONG, AccessMode.ACTIVE))))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void checkDynamicDistinguishesTemplateRemovalFromKillSwitchAndCeilingViolation() {
        var templateRemoved = sampleCatalogWith(
                Map.of(),
                Map.of(),
                Map.of(new RoleModuleKey("khoa", GrantModuleCode.DRL), Set.of("drl.unit.read")));

        var removed = resolver.checkDynamic(templateRemoved, DynamicRoleCode.KHOA, SubsystemCode.DRL, "drl.unit.manage");
        assertThat(removed.allowed()).isFalse();
        assertThat(removed.reason()).isEqualTo(DenialReason.PERMISSION_REVOKED_OR_CHANGED);

        var outside = resolver.checkDynamic(templateRemoved, DynamicRoleCode.KHOA, SubsystemCode.DRL, "drl.round.manage");
        assertThat(outside.allowed()).isFalse();
        assertThat(outside.reason()).isEqualTo(DenialReason.PERMISSION_DENIED);

        var killedRole = sampleCatalogWith(Map.of("khoa", false), Map.of(), Map.of());
        var killed = resolver.checkDynamic(killedRole, DynamicRoleCode.KHOA, SubsystemCode.DRL, "drl.unit.read");
        assertThat(killed.allowed()).isFalse();
        assertThat(killed.reason()).isEqualTo(DenialReason.FEATURE_DISABLED_BY_KILLSWITCH);
    }

    private static PermissionCatalog sampleCatalog() {
        return sampleCatalogWith(Map.of(), Map.of(), Map.of());
    }

    private static PermissionCatalog sampleCatalogWithSecondSubsystem() {
        var base = sampleCatalog();
        var perms = new LinkedHashMap<>(base.permissions());
        perms.put("mghp.round.read", new PermissionMeta(99L, "mghp.round.read", "MGHP", true, false, true));

        var ceilings = new LinkedHashMap<>(base.ceilings());
        ceilings.put(
                new RoleModuleKey("cv_ctsv", GrantModuleCode.MGHP),
                Map.of("mghp.round.read", new CeilingEntry("mghp.round.read", "TOAN_TRUONG", false)));

        var templates = new LinkedHashMap<>(base.templates());
        templates.put(new RoleModuleKey("cv_ctsv", GrantModuleCode.MGHP), Set.of("mghp.round.read"));

        return new PermissionCatalog(base.catalogVersion(), base.loadedAt(), base.roles(), perms, ceilings, templates);
    }

    private static PermissionCatalog sampleCatalogWith(
            Map<String, Boolean> roleActiveOverrides,
            Map<String, Boolean> permActiveOverrides,
            Map<RoleModuleKey, Set<String>> templateOverrides) {
        var roles = new LinkedHashMap<String, RoleMeta>();
        addRole(roles, 1L, "admin_ctsv", "GAN_TRUC_TIEP", "TOAN_TRUONG", true, roleActiveOverrides);
        addRole(roles, 2L, "pho_hieu_truong", "GAN_TRUC_TIEP", "TOAN_TRUONG", false, roleActiveOverrides);
        addRole(roles, 3L, "pho_truong_phong", "GAN_TRUC_TIEP", "TOAN_TRUONG", false, roleActiveOverrides);
        addRole(roles, 4L, "cv_ctsv", "GAN_TRUC_TIEP", "TOAN_TRUONG", false, roleActiveOverrides);
        addRole(roles, 5L, "khoa", "SUY_DIEN_DONG", "DON_VI", false, roleActiveOverrides);
        addRole(roles, 6L, "gvcn", "SUY_DIEN_DONG", "LOP", false, roleActiveOverrides);
        addRole(roles, 7L, "lop_truong", "SUY_DIEN_DONG", "LOP", false, roleActiveOverrides);
        addRole(roles, 8L, "sinh_vien", "SUY_DIEN_DONG", "CA_NHAN", false, roleActiveOverrides);

        var perms = new LinkedHashMap<String, PermissionMeta>();
        addPerm(perms, 1L, "ctsv.roles.manage", "CTSV", false, true, permActiveOverrides);
        addPerm(perms, 2L, "ctsv.sync.manage", "CTSV", false, false, permActiveOverrides);
        addPerm(perms, 3L, "ctsv.files.uploadDocument", "CTSV", false, false, permActiveOverrides);
        addPerm(perms, 4L, "drl.config.manage", "DRL", false, false, permActiveOverrides);
        addPerm(perms, 5L, "drl.round.manage", "DRL", false, false, permActiveOverrides);
        addPerm(perms, 6L, "drl.round.read", "DRL", true, false, permActiveOverrides);
        addPerm(perms, 7L, "drl.record.review", "DRL", false, false, permActiveOverrides);
        addPerm(perms, 8L, "drl.record.adjust", "DRL", false, false, permActiveOverrides);
        addPerm(perms, 9L, "drl.signing.reconcile", "DRL", false, false, permActiveOverrides);
        addPerm(perms, 10L, "drl.approval.read", "DRL", true, false, permActiveOverrides);
        addPerm(perms, 11L, "drl.round.approve", "DRL", false, false, permActiveOverrides);
        addPerm(perms, 12L, "drl.unit.read", "DRL", true, false, permActiveOverrides);
        addPerm(perms, 13L, "drl.unit.manage", "DRL", false, false, permActiveOverrides);
        addPerm(perms, 14L, "drl.class.read", "DRL", true, false, permActiveOverrides);
        addPerm(perms, 15L, "drl.class.manage", "DRL", false, false, permActiveOverrides);
        addPerm(perms, 16L, "drl.signing.sign", "DRL", false, false, permActiveOverrides);
        addPerm(perms, 17L, "drl.self.read", "DRL", true, false, permActiveOverrides);
        addPerm(perms, 18L, "drl.self.interact", "DRL", false, false, permActiveOverrides);

        var ceilings = new HashMap<RoleModuleKey, Map<String, CeilingEntry>>();
        ceilings.put(
                new RoleModuleKey("admin_ctsv", GrantModuleCode.CTSV),
                Map.of(
                        "ctsv.roles.manage", new CeilingEntry("ctsv.roles.manage", "TOAN_TRUONG", true),
                        "ctsv.sync.manage", new CeilingEntry("ctsv.sync.manage", "TOAN_TRUONG", false)));
        ceilings.put(
                new RoleModuleKey("cv_ctsv", GrantModuleCode.DRL),
                ceilingMap(
                        "TOAN_TRUONG",
                        "drl.config.manage",
                        "drl.round.manage",
                        "drl.round.read",
                        "drl.record.review",
                        "drl.record.adjust",
                        "drl.signing.reconcile",
                        "ctsv.files.uploadDocument"));
        ceilings.put(
                new RoleModuleKey("pho_truong_phong", GrantModuleCode.DRL),
                ceilingMap("TOAN_TRUONG", "drl.round.read", "drl.approval.read", "drl.round.approve"));
        ceilings.put(
                new RoleModuleKey("khoa", GrantModuleCode.DRL),
                ceilingMap("DON_VI", "drl.unit.read", "drl.unit.manage", "drl.signing.sign"));
        ceilings.put(
                new RoleModuleKey("gvcn", GrantModuleCode.DRL),
                ceilingMap("LOP", "drl.class.read", "drl.signing.sign"));
        ceilings.put(
                new RoleModuleKey("lop_truong", GrantModuleCode.DRL),
                ceilingMap("LOP", "drl.class.read", "drl.class.manage", "drl.signing.sign"));
        ceilings.put(
                new RoleModuleKey("sinh_vien", GrantModuleCode.DRL),
                ceilingMap("CA_NHAN", "drl.self.read", "drl.self.interact"));

        var templates = new HashMap<RoleModuleKey, Set<String>>();
        ceilings.forEach((k, v) -> templates.put(k, Set.copyOf(v.keySet())));
        templates.putAll(templateOverrides);

        return new PermissionCatalog(3L, Instant.parse("2026-12-09T00:00:00Z"), roles, perms, ceilings, templates);
    }

    private static void addRole(
            Map<String, RoleMeta> map,
            long id,
            String code,
            String assignmentType,
            String defaultScope,
            boolean protectedRole,
            Map<String, Boolean> overrides) {
        map.put(code, new RoleMeta(id, code, assignmentType, defaultScope, protectedRole, overrides.getOrDefault(code, true)));
    }

    private static void addPerm(
            Map<String, PermissionMeta> map,
            long id,
            String code,
            String ownerModule,
            boolean readOnly,
            boolean protectedPerm,
            Map<String, Boolean> overrides) {
        map.put(code, new PermissionMeta(id, code, ownerModule, readOnly, protectedPerm, overrides.getOrDefault(code, true)));
    }

    private static Map<String, CeilingEntry> ceilingMap(String scope, String... codes) {
        var map = new LinkedHashMap<String, CeilingEntry>();
        for (var code : codes) {
            map.put(code, new CeilingEntry(code, scope, false));
        }
        return Map.copyOf(map);
    }
}
