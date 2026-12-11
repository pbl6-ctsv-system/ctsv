package pbl6.ctsv.foundation.authz.admin;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.foundation.authz.AuthzWebAdvice.AuthzException;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.ActorSession;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.CreateIdentityCommand;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.ProfileAttachment;
import pbl6.ctsv.foundation.sync.SyncTargetTestDatabase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.bindVerifiedLogin;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.createAuthAccount;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.insertCanonicalGrant;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.insertL1User;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.isoProblemMapper;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.withSavepointRollback;

/**
 * Verifies G4 COALESCE(NULLIF(ma_dinh_danh_ben_ngoai, N''), can_bo_ben_ngoai_id) compatibility
 * in AuthzIdentityAdminReadModel and AuthzIdentityAdminService on real SQL Server (ctsv_sync_test V83).
 */
class AuthzStaffCoalesceIT {

    private final ObjectMapper mapper = isoProblemMapper();

    @Test
    void unboundStaffPickerAndActivationWorkForSyncedLegacyBothAndEmptyFallbackRows() throws Exception {
        DataSource ds = SyncTargetTestDatabase.ensureLatestSchema();
        long ctsvUserRoleId = Objects.requireNonNull(new JdbcTemplate(ds).queryForObject(
                "SELECT ID FROM dbo.VaiTro WHERE MaVaiTro = N'CTSV_USER'", Long.class));

        withSavepointRollback(ds, mapper, ctx -> {
            JdbcTemplate jdbc = ctx.jdbc();
            String suffix = UUID.randomUUID().toString().substring(0, 8);
            long daotaoSourceId = ensureExternalSystem(jdbc, "DAOTAO");

            UUID adminAccId = createAuthAccount(jdbc, ctsvUserRoleId, "g4admin." + suffix, true, true);
            long adminUserId = insertL1User(jdbc, "G4 Admin", "g4admin." + suffix + "@dut.udn.vn", true);
            bindVerifiedLogin(jdbc, adminUserId, ctx.issuer(), adminAccId);
            insertCanonicalGrant(jdbc, adminUserId, "admin_ctsv", "CTSV");
            long adminTokenVersion = ctx.auth().readPort()
                    .findAccountStateInCurrentTx(adminAccId, false)
                    .orElseThrow()
                    .tokenVersion();
            var actor = new ActorSession(adminUserId, adminAccId, adminTokenVersion);

            // Seed 5 unbound dbo.can_bo rows covering all G4 permutations (including excluded empty/NULL row).
            long syncedStaffId = insertStaff(jdbc, daotaoSourceId, "G4S-" + suffix, "EXT-SYNC-" + suffix, null);
            long legacyStaffId = insertStaff(jdbc, daotaoSourceId, "G4L-" + suffix, null, "EXT-LEG-" + suffix);
            long bothStaffId = insertStaff(jdbc, daotaoSourceId, "G4B-" + suffix, "EXT-PRI-" + suffix, "EXT-OLD-" + suffix);
            long fallbackStaffId = insertStaff(jdbc, daotaoSourceId, "G4F-" + suffix, "", "EXT-FB-" + suffix);
            insertStaff(jdbc, daotaoSourceId, "G4E-" + suffix, null, "");

            UUID targetAccId = createAuthAccount(jdbc, ctsvUserRoleId, "g4target." + suffix, true, true);
            insertVerifiedProfileLink(jdbc, adminAccId, targetAccId, "DAOTAO", "staff", "EXT-SYNC-" + suffix);
            insertVerifiedProfileLink(jdbc, adminAccId, targetAccId, "DAOTAO", "staff", "EXT-LEG-" + suffix);
            insertVerifiedProfileLink(jdbc, adminAccId, targetAccId, "DAOTAO", "staff", "EXT-PRI-" + suffix);

            UUID fallbackAccId = createAuthAccount(jdbc, ctsvUserRoleId, "g4fb." + suffix, true, true);
            insertVerifiedProfileLink(jdbc, adminAccId, fallbackAccId, "DAOTAO", "staff", "EXT-FB-" + suffix);

            // 1. AuthzIdentityAdminReadModel.queryUnboundProfiles returns matching rows across all G4 permutations
            // (synced-only, legacy-only, both-populated preferring ma_dinh_danh_ben_ngoai, empty-string fallback)
            // and excludes the (NULL, N'') row.
            var unbound = ctx.identityService().listUnboundProfilesInAuthorizedReadTx(
                    targetAccId, "staff", "G4", 0, 20);
            assertThat(unbound.page().totalElements()).isEqualTo(3L);
            assertThat(unbound.items()).extracting(i -> i.profileId() + ":" + i.sourceId())
                    .containsExactlyInAnyOrder(
                            syncedStaffId + ":EXT-SYNC-" + suffix,
                            legacyStaffId + ":EXT-LEG-" + suffix,
                            bothStaffId + ":EXT-PRI-" + suffix);

            var fallbackUnbound = ctx.identityService().listUnboundProfilesInAuthorizedReadTx(
                    fallbackAccId, "staff", "G4", 0, 20);
            assertThat(fallbackUnbound.page().totalElements()).isEqualTo(1L);
            assertThat(fallbackUnbound.items()).extracting(i -> i.profileId() + ":" + i.sourceId())
                    .containsExactly(fallbackStaffId + ":EXT-FB-" + suffix);

            // 1b. Negative precedence check: overridden legacy can_bo_ben_ngoai_id ('EXT-OLD') does NOT match bothStaffId
            // in either read model (listUnboundProfiles) or write service (createIdentity).
            UUID overriddenAccId = createAuthAccount(jdbc, ctsvUserRoleId, "g4old." + suffix, true, true);
            insertVerifiedProfileLink(jdbc, adminAccId, overriddenAccId, "DAOTAO", "staff", "EXT-OLD-" + suffix);
            var overriddenUnbound = ctx.identityService().listUnboundProfilesInAuthorizedReadTx(
                    overriddenAccId, "staff", "G4", 0, 20);
            assertThat(overriddenUnbound.page().totalElements()).isZero();
            assertThatThrownBy(() -> ctx.identityService().createIdentity(
                    actor,
                    UUID.randomUUID(),
                    new CreateIdentityCommand(
                            overriddenAccId.toString(),
                            "Can bo ma cu bi ghi de",
                            "g4old." + suffix + "@dut.udn.vn",
                            List.of(new ProfileAttachment("staff", bothStaffId)),
                            "Kiem phu dinh G4")))
                    .isInstanceOfSatisfying(AuthzException.class, ex -> {
                        assertThat(ex.status()).isEqualTo(409);
                        assertThat(ex.errorCode()).isEqualTo("BUSINESS_STATE_CONFLICT");
                    });

            // 2. AuthzIdentityAdminService.lockAndVerifyUnboundStaff succeeds for a newly synced staff row
            // (ma_dinh_danh_ben_ngoai populated, can_bo_ben_ngoai_id IS NULL).
            var created = ctx.identityService().createIdentity(
                    actor,
                    UUID.randomUUID(),
                    new CreateIdentityCommand(
                            targetAccId.toString(),
                            "Can bo dong bo moi",
                            "g4target." + suffix + "@dut.udn.vn",
                            List.of(new ProfileAttachment("staff", syncedStaffId)),
                            "Kich hoat can bo dong bo G4"));
            assertThat(created.body().staffId()).isEqualTo(Long.toString(syncedStaffId));

            // 3. Also succeeds for legacy row where ma_dinh_danh_ben_ngoai is empty string (fallback to can_bo_ben_ngoai_id).
            var createdFallback = ctx.identityService().createIdentity(
                    actor,
                    UUID.randomUUID(),
                    new CreateIdentityCommand(
                            fallbackAccId.toString(),
                            "Can bo fallback",
                            "g4fb." + suffix + "@dut.udn.vn",
                            List.of(new ProfileAttachment("staff", fallbackStaffId)),
                            "Kich hoat can bo fallback G4"));
            assertThat(createdFallback.body().staffId()).isEqualTo(Long.toString(fallbackStaffId));
        });
    }

    private static long ensureExternalSystem(JdbcTemplate jdbc, String code) {
        var existing = jdbc.queryForList("SELECT id FROM dbo.he_thong_ngoai WHERE ma = ?", Long.class, code);
        if (!existing.isEmpty()) {
            return existing.getFirst();
        }
        return Objects.requireNonNull(jdbc.queryForObject(
                """
                SET NOCOUNT ON;
                INSERT dbo.he_thong_ngoai(ma, ten, dang_hoat_dong) VALUES (?, ?, 1);
                SELECT CAST(SCOPE_IDENTITY() AS bigint);
                """,
                Long.class,
                code, code));
    }

    private static long insertStaff(
            JdbcTemplate jdbc, long sourceId, String maCb, String syncedId, String legacyId) {
        return Objects.requireNonNull(jdbc.queryForObject(
                """
                SET NOCOUNT ON;
                INSERT dbo.can_bo(he_thong_nguon_id, ma_cb, ho_ten, ma_dinh_danh_ben_ngoai, can_bo_ben_ngoai_id)
                VALUES (?, ?, N'Can bo G4', ?, ?);
                SELECT CAST(SCOPE_IDENTITY() AS bigint);
                """,
                Long.class,
                sourceId, maCb, syncedId, legacyId));
    }

    private static void insertVerifiedProfileLink(
            JdbcTemplate jdbc, UUID actorAccId, UUID targetAccId,
            String sourceSystem, String profileType, String sourceId) {
        UUID eventId = UUID.randomUUID();
        jdbc.update(
                """
                DECLARE @now datetimeoffset(7) = TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00');
                INSERT dbo.NhatKyAuth(SuKienID, MaTuongQuan, ThoiDiem, ActorID, TaiKhoanDichID, HanhDong, LyDo)
                VALUES (?, ?, @now, ?, ?, N'ACCOUNT_LINKS_CHANGED', N'Synthetic G4 SYNC-04 IT')
                """,
                eventId.toString(), UUID.randomUUID().toString(), actorAccId.toString(), targetAccId.toString());
        long auditId = Objects.requireNonNull(jdbc.queryForObject(
                "SELECT ID FROM dbo.NhatKyAuth WHERE SuKienID = ?", Long.class, eventId.toString()));
        jdbc.update(
                """
                DECLARE @now datetimeoffset(7) = TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00');
                INSERT dbo.LienKetHoSo(TaiKhoanID, HeThongNguon, LoaiHoSo, DinhDanhNguon, TaoLuc, XacMinhLuc, CanCuXacMinh, NhatKyTaoID)
                VALUES (?, ?, ?, ?, @now, @now, N'Verified synthetic G4 test', ?)
                """,
                targetAccId.toString(), sourceSystem, profileType, sourceId, auditId);
    }
}
