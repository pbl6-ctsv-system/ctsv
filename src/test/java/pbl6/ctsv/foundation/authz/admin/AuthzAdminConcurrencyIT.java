package pbl6.ctsv.foundation.authz.admin;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.sql.DataSource;
import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.auth.AuthFailure;
import pbl6.ctsv.auth.AuthzAuthTestBridge;
import pbl6.ctsv.foundation.authz.AuthzTestDatabase;
import pbl6.ctsv.foundation.authz.AuthzWebAdvice.AuthzException;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.CreateGrantCommand;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.RoleCeilingPermissionResponse;

import static org.assertj.core.api.Assertions.assertThat;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.RACE_REASON_PREFIX;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.assertCleanBaseline;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.cleanupRaceRows;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.count;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.createLiveAdminServices;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.createVerifiedUser;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.dbUtcNow;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.fixtureCtsvEmployment;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.fixtureGrantUnit;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.fixtureSource;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.fixtureStaff;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.insertCanonicalGrant;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.insertVerifiedProfileLink;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.isoProblemMapper;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.runConcurrent;

/**
 * Real two-connection SQL Server V79 concurrency races for Group 3A/3B/3C AUTHZ admin operations:
 * overlap guard, multi-role concurrent creation, Idempotency-Key TOCTOU, stale DENY/template CAS,
 * mutual admin revocation (actor loses permission under lock), and last-admin protection.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AuthzAdminConcurrencyIT {

    private DataSource source;
    private ObjectMapper mapper;
    private long ctsvUserRoleId;

    @BeforeAll
    void setUp() throws Exception {
        source = AuthzTestDatabase.migrateFresh();
        mapper = isoProblemMapper();
        var jdbc = new JdbcTemplate(source);
        ctsvUserRoleId = jdbc.queryForObject(
                "SELECT ID FROM dbo.VaiTro WHERE MaVaiTro = N'CTSV_USER'", Long.class);
    }

    @Test
    void concurrentTwoConnectionRacesPreventOverlapStaleDenyAndSameKeyToctouWithoutDeadlocks() throws Exception {
        var env = createLiveAdminServices(source, mapper);
        var jdbc = env.jdbc();
        var grantService = env.grantService();

        long catalogVersionBefore = jdbc.queryForObject(
                "SELECT catalog_version FROM dbo.authz_catalog_meta WHERE id = 1", Long.class);
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        var createdUsers = new ArrayList<Long>();
        var createdAccounts = new ArrayList<UUID>();
        var raceKeys = new ArrayList<UUID>();
        long ctsvUnit = fixtureGrantUnit(jdbc, fixtureSource(jdbc), "120");

        try {
            var admin = createVerifiedUser(jdbc, ctsvUserRoleId, env.auth().issuer(), "race-admin-" + suffix, true, false, true);
            createdUsers.add(admin.userId());
            createdAccounts.add(admin.accountId());
            insertCanonicalGrant(jdbc, admin.userId(), "admin_ctsv", "CTSV");

            var target = createVerifiedUser(jdbc, ctsvUserRoleId, env.auth().issuer(), "race-staff-" + suffix, true, true, true);
            createdUsers.add(target.userId());
            createdAccounts.add(target.accountId());
            fixtureCtsvEmployment(jdbc, target, ctsvUnit, "CV1204");

            Instant now = dbUtcNow(jdbc);
            Instant from = now.minus(1, ChronoUnit.HOURS).truncatedTo(ChronoUnit.SECONDS);
            var adminSession = admin.session(1L);

            // Race 1a: 2 concurrent overlapping POST /cap-quyen same (user, cv_ctsv, DRL) -> 1 wins 201, 1 fails 409 GRANT_TIME_OVERLAP
            UUID k1 = UUID.randomUUID();
            UUID k2 = UUID.randomUUID();
            raceKeys.add(k1);
            raceKeys.add(k2);
            var race1 = runConcurrent(
                    () -> grantService.createGrant(adminSession, k1, new CreateGrantCommand(
                            target.userId(), "cv_ctsv", "DRL", from, from.plus(5, ChronoUnit.DAYS),
                            List.of(), RACE_REASON_PREFIX + "overlap-1")),
                    () -> grantService.createGrant(adminSession, k2, new CreateGrantCommand(
                            target.userId(), "cv_ctsv", "DRL", from.plus(1, ChronoUnit.DAYS), from.plus(7, ChronoUnit.DAYS),
                            List.of(), RACE_REASON_PREFIX + "overlap-2")));

            assertThat(race1.successCount()).isEqualTo(1);
            assertThat(race1.failureErrorCodes()).containsExactly("GRANT_TIME_OVERLAP");
            assertThat(race1.deadlockCount()).isZero();
            long winningGrantId = Long.parseLong(race1.successResults().getFirst().body().grantId());
            String initialEtag = race1.successResults().getFirst().etag();

            // Race 1b: 2 concurrent POST /cap-quyen SAME user+module DIFFERENT roles -> BOTH succeed 201!
            UUID k3 = UUID.randomUUID();
            UUID k4 = UUID.randomUUID();
            // Both roles have DRL templates. Keep this interval separate from the overlap races.
            Instant multiFrom = from.plus(10, ChronoUnit.DAYS);
            raceKeys.add(k3);
            raceKeys.add(k4);
            var raceMulti = runConcurrent(
                    () -> grantService.createGrant(adminSession, k3, new CreateGrantCommand(
                            target.userId(), "pho_truong_phong", "DRL", multiFrom, null,
                            List.of(), RACE_REASON_PREFIX + "multi-role-1")),
                    () -> grantService.createGrant(adminSession, k4, new CreateGrantCommand(
                            target.userId(), "cv_ctsv", "DRL", multiFrom, null,
                            List.of(), RACE_REASON_PREFIX + "multi-role-2")));

            assertThat(raceMulti.successCount()).isEqualTo(2);
            assertThat(raceMulti.failureErrorCodes()).isEmpty();
            assertThat(raceMulti.deadlockCount()).isZero();

            // Race 1c: 2 concurrent POST /cap-quyen with SAME Idempotency-Key & different payload -> 1 wins 201, 1 gets 409 IDEMPOTENCY_KEY_REUSED
            UUID sharedKey = UUID.randomUUID();
            raceKeys.add(sharedKey);
            var raceSameKeyMismatch = runConcurrent(
                    () -> grantService.createGrant(adminSession, sharedKey, new CreateGrantCommand(
                            target.userId(), "pho_truong_phong", "DRL", from, from.plus(5, ChronoUnit.DAYS),
                            List.of(), RACE_REASON_PREFIX + "samekey-A")),
                    () -> grantService.createGrant(adminSession, sharedKey, new CreateGrantCommand(
                            target.userId(), "pho_truong_phong", "DRL", from.plus(1, ChronoUnit.DAYS), from.plus(6, ChronoUnit.DAYS),
                            List.of(), RACE_REASON_PREFIX + "samekey-B")));

            assertThat(raceSameKeyMismatch.successCount()).isEqualTo(1);
            assertThat(raceSameKeyMismatch.failureErrorCodes()).containsExactly("IDEMPOTENCY_KEY_REUSED");
            assertThat(raceSameKeyMismatch.deadlockCount()).isZero();

            // Race 2: 2 concurrent PUT /ngoai-le-chan with SAME ETag -> 1 wins 200, 1 fails 412 ETAG_MISMATCH
            var raceDeny = runConcurrent(
                    () -> grantService.updateDeniedPermissions(
                            adminSession, winningGrantId, initialEtag, List.of("drl.round.manage"),
                            RACE_REASON_PREFIX + "deny-1"),
                    () -> grantService.updateDeniedPermissions(
                            adminSession, winningGrantId, initialEtag, List.of("drl.round.read"),
                            RACE_REASON_PREFIX + "deny-2"));

            assertThat(raceDeny.successCount()).isEqualTo(1);
            assertThat(raceDeny.failureErrorCodes()).containsExactly("ETAG_MISMATCH");
            assertThat(raceDeny.deadlockCount()).isZero();
        } finally {
            cleanupRaceRows(jdbc, raceKeys, createdUsers, createdAccounts);
            jdbc.update("DELETE FROM dbo.don_vi WHERE id=?", ctsvUnit);
        }

        assertCleanBaseline(jdbc, catalogVersionBefore);
    }

    @Test
    void concurrentTwoConnectionTemplateCasAndAdminRevocationRacesWithoutDeadlocks() throws Exception {
        var env = createLiveAdminServices(source, mapper);
        var jdbc = env.jdbc();
        var grantService = env.grantService();
        var catalogService = env.catalogService();
        var tx = new TransactionTemplate(env.txManager());

        long catalogVersionBefore = jdbc.queryForObject(
                "SELECT catalog_version FROM dbo.authz_catalog_meta WHERE id = 1", Long.class);
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        var createdUsers = new ArrayList<Long>();
        var createdAccounts = new ArrayList<UUID>();
        List<String> originalCvDrlPermissions = List.of();
        boolean templateMutated = false;

        try {
            var adminA = createVerifiedUser(jdbc, ctsvUserRoleId, env.auth().issuer(), "race3b-a-" + suffix, true, false, true);
            var adminB = createVerifiedUser(jdbc, ctsvUserRoleId, env.auth().issuer(), "race3b-b-" + suffix, true, false, true);
            createdUsers.add(adminA.userId());
            createdUsers.add(adminB.userId());
            createdAccounts.add(adminA.accountId());
            createdAccounts.add(adminB.accountId());

            long grantA = insertCanonicalGrant(jdbc, adminA.userId(), "admin_ctsv", "CTSV");
            long grantB = insertCanonicalGrant(jdbc, adminB.userId(), "admin_ctsv", "CTSV");
            var sessionA = adminA.session(1L);
            var sessionB = adminB.session(1L);

            // Race 1 (3B Template CAS): 2 concurrent PUT /vai-tro/cv_ctsv/phan-he/DRL/quyen with SAME composite ETag
            var initialTemplate = catalogService.getRoleTemplate(sessionA, "cv_ctsv", "DRL");
            String templateEtag = initialTemplate.etag();
            originalCvDrlPermissions = initialTemplate.body().permissions().stream()
                    .filter(RoleCeilingPermissionResponse::granted)
                    .map(RoleCeilingPermissionResponse::permissionCode)
                    .toList();

            templateMutated = true;
            var raceTemplate = runConcurrent(
                    () -> catalogService.updateRoleTemplate(
                            sessionA, "cv_ctsv", "DRL", templateEtag,
                            List.of("drl.round.read"), RACE_REASON_PREFIX + "tpl-cas-1"),
                    () -> catalogService.updateRoleTemplate(
                            sessionB, "cv_ctsv", "DRL", templateEtag,
                            List.of("drl.round.read", "drl.record.review"), RACE_REASON_PREFIX + "tpl-cas-2"));

            assertThat(raceTemplate.successCount()).isEqualTo(1);
            assertThat(raceTemplate.failureErrorCodes()).containsExactly("ETAG_MISMATCH");
            assertThat(raceTemplate.deadlockCount()).isZero();
            assertThat(jdbc.queryForObject(
                    "SELECT catalog_version FROM dbo.authz_catalog_meta WHERE id = 1", Long.class))
                    .isEqualTo(catalogVersionBefore + 1L);

            // Race 2a (3A Mutual Admin Revocation — actor loses ctsv.roles.manage while waiting on applock):
            // Admin A & B race to revoke each other; the loser MUST fail with PERMISSION_REVOKED_OR_CHANGED.
            String etagA = grantService.getGrant(sessionB, grantA).etag();
            String etagB = grantService.getGrant(sessionA, grantB).etag();

            var raceMutualRevoke = runConcurrent(
                    () -> grantService.revokeGrant(sessionA, grantB, etagB, RACE_REASON_PREFIX + "mutual-revoke-B"),
                    () -> grantService.revokeGrant(sessionB, grantA, etagA, RACE_REASON_PREFIX + "mutual-revoke-A"));

            assertThat(raceMutualRevoke.successCount()).isEqualTo(1);
            assertThat(raceMutualRevoke.failureErrorCodes()).containsExactly("PERMISSION_REVOKED_OR_CHANGED");
            assertThat(raceMutualRevoke.deadlockCount()).isZero();

            var survivorIds = tx.execute(s -> env.adminGuard().findValidIndefiniteAdminCtsvUserIds());
            assertThat(survivorIds).hasSize(1);
            long survivorGrantId = survivorIds.contains(adminA.userId()) ? grantA : grantB;

            // Race 2b (3A Last-Admin Protection via 2 independent finite-term admin_ctsv actors):
            // Add a 2nd indefinite admin C and 2 finite-term actors who retain ctsv.roles.manage throughout the race.
            // Revoking the last 2 indefinite admins concurrently MUST let 1 win and reject the other with LAST_ADMIN_PROTECTED.
            var adminC = createVerifiedUser(jdbc, ctsvUserRoleId, env.auth().issuer(), "race3b-c-" + suffix, true, false, true);
            var finOp1 = createVerifiedUser(jdbc, ctsvUserRoleId, env.auth().issuer(), "race3b-op1-" + suffix, true, false, true);
            var finOp2 = createVerifiedUser(jdbc, ctsvUserRoleId, env.auth().issuer(), "race3b-op2-" + suffix, true, false, true);
            createdUsers.addAll(List.of(adminC.userId(), finOp1.userId(), finOp2.userId()));
            createdAccounts.addAll(List.of(adminC.accountId(), finOp1.accountId(), finOp2.accountId()));

            long grantC = insertCanonicalGrant(jdbc, adminC.userId(), "admin_ctsv", "CTSV");
            Instant finiteEnd = dbUtcNow(jdbc).plus(1, ChronoUnit.HOURS);
            insertCanonicalGrant(jdbc, finOp1.userId(), "admin_ctsv", "CTSV", finiteEnd);
            insertCanonicalGrant(jdbc, finOp2.userId(), "admin_ctsv", "CTSV", finiteEnd);

            var op1Session = finOp1.session(1L);
            var op2Session = finOp2.session(1L);
            String survivorEtag = grantService.getGrant(op1Session, survivorGrantId).etag();
            String grantCEtag = grantService.getGrant(op2Session, grantC).etag();

            var raceLastAdmin = runConcurrent(
                    () -> grantService.revokeGrant(op1Session, survivorGrantId, survivorEtag, RACE_REASON_PREFIX + "last-admin-1"),
                    () -> grantService.revokeGrant(op2Session, grantC, grantCEtag, RACE_REASON_PREFIX + "last-admin-2"));

            assertThat(raceLastAdmin.successCount()).isEqualTo(1);
            assertThat(raceLastAdmin.failureErrorCodes()).containsExactly("LAST_ADMIN_PROTECTED");
            assertThat(raceLastAdmin.deadlockCount()).isZero();
            int remainingAfterLastRace = tx.execute(s -> env.adminGuard().findValidIndefiniteAdminCtsvUserIds().size());
            assertThat(remainingAfterLastRace).isEqualTo(1);
        } finally {
            if (templateMutated && !originalCvDrlPermissions.isEmpty()) {
                List<String> restorePerms = originalCvDrlPermissions;
                tx.executeWithoutResult(status -> {
                    Long cvRoleId = jdbc.queryForObject("SELECT id FROM dbo.vai_tro WHERE ma = N'cv_ctsv'", Long.class);
                    jdbc.update(
                            "DELETE FROM dbo.vai_tro_quyen WHERE vai_tro_id = ? AND ma_phan_he_ap_dung = N'DRL'",
                            cvRoleId);
                    for (String permCode : restorePerms) {
                        jdbc.update("""
                                INSERT dbo.vai_tro_quyen(vai_tro_id, quyen_id, ma_phan_he_ap_dung, pham_vi_yeu_cau)
                                SELECT c.vai_tro_id, c.quyen_id, c.ma_phan_he_ap_dung, c.pham_vi_yeu_cau
                                FROM dbo.vai_tro_tran_quyen c
                                JOIN dbo.quyen p ON p.id = c.quyen_id
                                WHERE c.vai_tro_id = ? AND c.ma_phan_he_ap_dung = N'DRL' AND p.ma = ?
                                """, cvRoleId, permCode);
                    }
                    jdbc.update("UPDATE dbo.authz_catalog_meta SET catalog_version = ? WHERE id = 1", catalogVersionBefore);
                });
            }
            cleanupRaceRows(jdbc, List.of(), createdUsers, createdAccounts);
        }

        assertCleanBaseline(jdbc, catalogVersionBefore);
    }

    @Test void attachingTheSameSourceProfileIsAtomicAndConcurrentRootPromotionBlocksStaleEdits() throws Exception {
        var env = createLiveAdminServices(source,mapper);
        var db = env.jdbc();
        var accounts = new ArrayList<UUID>();
        var users = new ArrayList<Long>();
        String tag = UUID.randomUUID().toString().substring(0,8);
        boolean hadSource = count(db, "SELECT COUNT(*) FROM dbo.he_thong_ngoai WHERE ma='DAOTAO'") > 0;
        long sis = fixtureSource(db);
        long staff = fixtureStaff(db, sis, "c" + tag, "0", null, null);
        try {
            var a = createVerifiedUser(db,ctsvUserRoleId,env.auth().issuer(),"a"+tag,true,false,true);
            accounts.add(a.accountId());
            users.add(a.userId());
            var b = createVerifiedUser(db,ctsvUserRoleId,env.auth().issuer(),"b"+tag,true,false,true);
            accounts.add(b.accountId());
            users.add(b.userId());
            var t = createVerifiedUser(db,ctsvUserRoleId,env.auth().issuer(),"t"+tag,true,false,true);
            accounts.add(t.accountId());
            users.add(t.userId());
            insertCanonicalGrant(db,a.userId(),"admin_ctsv","CTSV");
            insertCanonicalGrant(db,b.userId(),"admin_ctsv","CTSV");
            insertVerifiedProfileLink(db, a.accountId(), t.accountId(), "DAOTAO", "staff", "ext-c" + tag);
            var service = env.identityService();
            var etag = service.getIdentity(a.session(1),t.userId()).etag();
            var attach = new AuthzAdminDtos.UpdateIdentityCommand(false,null,false,null,false,null,true,
                    List.of(new AuthzAdminDtos.ProfileAttachment("staff",staff)), RACE_REASON_PREFIX+"attach");
            var outcome = runConcurrent(() -> service.updateIdentity(a.session(1),t.userId(),etag,attach),
                    () -> service.updateIdentity(b.session(1),t.userId(),etag,attach));
            assertThat(outcome.successCount()).isOne();
            assertThat(outcome.failureErrorCodes()).containsExactly("ETAG_MISMATCH");
            assertThat(outcome.deadlockCount()).isZero();
            assertThat(db.queryForObject("SELECT nguoi_dung_id FROM dbo.can_bo WHERE id=?",Long.class,staff)).isEqualTo(t.userId());
            var after = outcome.successResults().getFirst().etag();
            try (var blocker = source.getConnection(); var pool = Executors.newSingleThreadExecutor()) {
                blocker.setAutoCommit(false);
                var holder = new JdbcTemplate(new SingleConnectionDataSource(blocker,true));
                holder.queryForObject("SELECT ID FROM dbo.TaiKhoan WITH (UPDLOCK,HOLDLOCK) WHERE ID=?",
                        String.class,t.accountId().toString());
                var edit = pool.submit(() -> {
                    try {
                        service.updateIdentity(a.session(1),t.userId(),after,new AuthzAdminDtos.UpdateIdentityCommand(
                                true,"Changed after promotion",false,null,false,null,false,null,RACE_REASON_PREFIX+"promotion"));
                        return "unexpected write";
                    } catch (AuthzException ex) {
                        return ex.errorCode();
                    }
                });
                try {
                    long deadline = System.nanoTime()+TimeUnit.SECONDS.toNanos(10);
                    while (count(holder, "SELECT COUNT(*) FROM sys.dm_exec_requests WHERE blocking_session_id=@@SPID") == 0) {
                        assertThat(edit.isDone()).isFalse();
                        assertThat(System.nanoTime()).isLessThan(deadline);
                        Thread.sleep(25);
                    }
                    holder.update("INSERT dbo.TaiKhoan_VaiTro SELECT ?,ID FROM dbo.VaiTro WHERE MaVaiTro='AUTH_ADMIN'",
                            t.accountId().toString());
                    holder.update("UPDATE dbo.TaiKhoan SET PhienBanToken=PhienBanToken+1 WHERE ID=?",t.accountId().toString());
                    blocker.commit();
                } finally {
                    blocker.rollback();
                }
                assertThat(edit.get(10,TimeUnit.SECONDS)).isEqualTo("PERMISSION_DENIED");
                assertThat(db.queryForObject("SELECT ho_ten FROM dbo.nguoi_dung WHERE id=?",String.class,t.userId()))
                        .isEqualTo("Nguoi dung t"+tag);
            }
        } finally {
            cleanupRaceRows(db,List.of(),users,accounts);
            db.update("DELETE dbo.can_bo WHERE id=? AND nguoi_dung_id IS NULL",staff);
            if (!hadSource) {
                db.update("DELETE dbo.he_thong_ngoai WHERE id=?",sis);
            }
        }
        assertCleanBaseline(db,null);
    }

    @Test void selfPasswordChangeLosesToACommittedChangeAfterTheInitialRead() throws Exception {
        var env = createLiveAdminServices(source,mapper);
        String name = "pw."+UUID.randomUUID();
        var target = AuthzAdminItSupport.createAuthAccount(env.jdbc(),ctsvUserRoleId,name,true,false);
        try {
            var first = env.auth();
            first.installLegacySecret(target,"before");
            var actor = first.login(name,"before");
            var observed = new AtomicBoolean();
            var jdbc = new JdbcTemplate(source) {
                @Override public <T> List<T> query(String sql, RowMapper<T> row, Object... args) {
                    var found = super.query(sql,row,args);
                    if (sql.contains("FROM dbo.TaiKhoan WHERE ID=?") && observed.compareAndSet(false,true)) {
                        first.changePassword(actor,"before","committed");
                    }
                    return found;
                }
            };
            var competing = AuthzAuthTestBridge.create(jdbc,env.txManager(),() -> null);
            Assertions.assertThatThrownBy(() -> competing.changePassword(actor,"before","competing"))
                    .isInstanceOfSatisfying(AuthFailure.class, failure -> {
                        assertThat(failure.code()).isEqualTo("VERSION_CONFLICT");
                        assertThat(failure.status()).isEqualTo(409);
                    });
            assertThat(observed.get()).isTrue();
            assertThat(first.login(name,"committed").tokenVersion()).isEqualTo(actor.tokenVersion()+1);
            assertThat(count(env.jdbc(),
                    "SELECT COUNT(*) FROM dbo.NhatKyAuth WHERE TaiKhoanDichID=? AND HanhDong='PASSWORD_RESET'",
                    target.toString())).isOne();
        } finally {
            cleanupRaceRows(env.jdbc(),List.of(),List.of(),List.of(target));
        }
        assertCleanBaseline(env.jdbc(), null);
    }

    @Test
    void nonAdminGrantWriteDoesNotDeadlockWithConcurrentAuthRoleMutationUnderRcsiOff() throws Exception {
        var env = createLiveAdminServices(source, mapper);
        var db = env.jdbc();
        var grantService = env.grantService();
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        var users = new ArrayList<Long>();
        var accounts = new ArrayList<UUID>();
        var keys = new ArrayList<UUID>();
        long ctsvUnit = fixtureGrantUnit(db, fixtureSource(db), "120");

        try {
            var admin = createVerifiedUser(db, ctsvUserRoleId, env.auth().issuer(), "dl-admin-" + suffix, true, false, true);
            users.add(admin.userId());
            accounts.add(admin.accountId());
            insertCanonicalGrant(db, admin.userId(), "admin_ctsv", "CTSV");

            var target = createVerifiedUser(db, ctsvUserRoleId, env.auth().issuer(), "dl-staff-" + suffix, true, true, true);
            users.add(target.userId());
            accounts.add(target.accountId());
            fixtureCtsvEmployment(db, target, ctsvUnit, null);

            var otherAccount = AuthzAdminItSupport.createAuthAccount(db, ctsvUserRoleId, "dl-other-" + suffix, true, false);
            accounts.add(otherAccount);

            Instant from = dbUtcNow(db).minus(1, ChronoUnit.HOURS).truncatedTo(ChronoUnit.SECONDS);
            UUID key = UUID.randomUUID();
            keys.add(key);

            try (var blocker = source.getConnection(); var pool = Executors.newSingleThreadExecutor()) {
                blocker.setAutoCommit(false);
                var holder = new JdbcTemplate(new SingleConnectionDataSource(blocker, true));
                // Hold an X-lock on dbo.TaiKhoan_VaiTro as AuthAdministration.role does before L1 admin checks.
                holder.update(
                        "INSERT dbo.TaiKhoan_VaiTro(TaiKhoanID, VaiTroID) SELECT ?, ID FROM dbo.VaiTro WHERE MaVaiTro = N'AUTH_ADMIN'",
                        otherAccount.toString());

                var create = pool.submit(() -> grantService.createGrant(
                        admin.session(1L),
                        key,
                        new CreateGrantCommand(
                                target.userId(),
                                "cv_ctsv",
                                "DRL",
                                from,
                                from.plus(5, ChronoUnit.DAYS),
                                List.of(),
                                RACE_REASON_PREFIX + "no-deadlock")));

                try {
                    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
                    while (count(holder,
                            "SELECT COUNT(*) FROM sys.dm_exec_requests WHERE blocking_session_id = @@SPID") == 0) {
                        assertThat(create.isDone()).isFalse();
                        assertThat(System.nanoTime()).isLessThan(deadline);
                        Thread.sleep(25);
                    }
                    // Read target's nguoi_dung row under RCSI=0; deadlocks (1205) if createGrant already holds X-lock on nguoi_dung.
                    assertThat(holder.queryForObject(
                            "SELECT id FROM dbo.nguoi_dung WHERE id = ?", Long.class, target.userId()))
                            .isEqualTo(target.userId());
                    blocker.rollback();
                } finally {
                    if (!blocker.isClosed()) {
                        blocker.rollback();
                    }
                }

                var result = create.get(10, TimeUnit.SECONDS);
                assertThat(result.status()).isEqualTo(201);
            }
        } finally {
            cleanupRaceRows(db, keys, users, accounts);
            db.update("DELETE FROM dbo.don_vi WHERE id=?", ctsvUnit);
        }
        assertCleanBaseline(db, null);
    }
}
