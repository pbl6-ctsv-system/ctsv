package pbl6.ctsv.foundation.authz.admin;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.foundation.authz.AuthzTestDatabase;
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
 * Verifies unified single-column ma_dinh_danh_ben_ngoai lookup and activation in AuthzIdentityAdminReadModel
 * and AuthzIdentityAdminService on the opted-in suite's guarded SQL Server database.
 */
class AuthzStaffCoalesceIT {

    private final ObjectMapper mapper = isoProblemMapper();

    @Test
    void unboundStaffPickerAndActivationUseUnifiedExternalIdColumn() throws Exception {
        // AUTHZ runs must never initialize or clean the independent SYNC database.
        DataSource ds = Boolean.getBoolean("authz.test.enabled")
                ? AuthzTestDatabase.migrateFresh()
                : SyncTargetTestDatabase.ensureLatestSchema();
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

            // Seed unbound dbo.can_bo rows: 2 synced rows + 2 excluded rows (NULL and empty string).
            long syncedStaff1 = insertStaff(jdbc, daotaoSourceId, "G4S1-" + suffix, "EXT-SYNC1-" + suffix);
            long syncedStaff2 = insertStaff(jdbc, daotaoSourceId, "G4S2-" + suffix, "EXT-SYNC2-" + suffix);
            insertStaff(jdbc, daotaoSourceId, "G4N-" + suffix, null);
            insertStaff(jdbc, daotaoSourceId, "G4E-" + suffix, "");

            UUID targetAccId = createAuthAccount(jdbc, ctsvUserRoleId, "g4target." + suffix, true, true);
            insertVerifiedProfileLink(jdbc, adminAccId, targetAccId, "DAOTAO", "staff", "EXT-SYNC1-" + suffix);
            insertVerifiedProfileLink(jdbc, adminAccId, targetAccId, "DAOTAO", "staff", "EXT-SYNC2-" + suffix);

            // 1. AuthzIdentityAdminReadModel.queryUnboundProfiles returns exact 2 matching rows (excludes NULL/empty).
            var unbound = ctx.identityService().listUnboundProfiles(actor,
                    targetAccId, "staff", "G4", 0, 20);
            assertThat(unbound.page().totalElements()).isEqualTo(2L);
            assertThat(unbound.items()).extracting(i -> i.profileId() + ":" + i.sourceId())
                    .containsExactlyInAnyOrder(
                            syncedStaff1 + ":EXT-SYNC1-" + suffix,
                            syncedStaff2 + ":EXT-SYNC2-" + suffix);

            // 1b. Negative check: unlinked external ID matches 0 rows and createIdentity rejects with BUSINESS_STATE_CONFLICT.
            UUID mismatchAccId = createAuthAccount(jdbc, ctsvUserRoleId, "g4mis." + suffix, true, true);
            insertVerifiedProfileLink(jdbc, adminAccId, mismatchAccId, "DAOTAO", "staff", "EXT-OTHER-" + suffix);
            var mismatchUnbound = ctx.identityService().listUnboundProfiles(actor,
                    mismatchAccId, "staff", "G4", 0, 20);
            assertThat(mismatchUnbound.page().totalElements()).isZero();
            assertThatThrownBy(() -> ctx.identityService().createIdentity(
                    actor,
                    UUID.randomUUID(),
                    new CreateIdentityCommand(
                            mismatchAccId.toString(),
                            "Can bo khong khop lien ket",
                            "g4mis." + suffix + "@dut.udn.vn",
                            List.of(new ProfileAttachment("staff", syncedStaff2)),
                            "Kiem phu dinh V84")))
                    .isInstanceOfSatisfying(AuthzException.class, ex -> {
                        assertThat(ex.status()).isEqualTo(409);
                        assertThat(ex.errorCode()).isEqualTo("BUSINESS_STATE_CONFLICT");
                    });

            // 2. AuthzIdentityAdminService.lockAndVerifyUnboundStaff activates synced staff via ma_dinh_danh_ben_ngoai.
            var created = ctx.identityService().createIdentity(
                    actor,
                    UUID.randomUUID(),
                    new CreateIdentityCommand(
                            targetAccId.toString(),
                            "Can bo dong bo V84",
                            "g4target." + suffix + "@dut.udn.vn",
                            List.of(new ProfileAttachment("staff", syncedStaff1)),
                            "Kich hoat can bo dong bo V84"));
            assertThat(created.body().staffId()).isEqualTo(Long.toString(syncedStaff1));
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

    private static long insertStaff(JdbcTemplate jdbc, long sourceId, String maCb, String syncedId) {
        return Objects.requireNonNull(jdbc.queryForObject(
                """
                SET NOCOUNT ON;
                INSERT dbo.can_bo(he_thong_nguon_id, ma_cb, ho_ten, ma_dinh_danh_ben_ngoai)
                VALUES (?, ?, N'Can bo V84', ?);
                SELECT CAST(SCOPE_IDENTITY() AS bigint);
                """,
                Long.class,
                sourceId, maCb, syncedId));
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
