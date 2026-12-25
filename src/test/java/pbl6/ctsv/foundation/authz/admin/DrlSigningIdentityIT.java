package pbl6.ctsv.foundation.authz.admin;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.drl.authz.DrlAccessPolicy.Assignment;
import pbl6.ctsv.drl.dto.DrlWire.RoundStatus;
import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.drl.fixture.DrlTestDatabase;
import pbl6.ctsv.drl.repository.signing.DrlSigningLedger;
import pbl6.ctsv.drl.service.signing.DrlSigner;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;
import pbl6.ctsv.foundation.api.SigningIdentityPort.SigningIdentity;
import pbl6.ctsv.foundation.authz.AdminProtectionGuard;
import pbl6.ctsv.foundation.authz.AuthzGrantReader;
import pbl6.ctsv.foundation.authz.AuthzWebAdvice.AuthzException;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.UpdateIdentityCommand;
import pbl6.ctsv.shared.documents.ManagedDocuments.Slot;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static pbl6.ctsv.drl.fixture.DrlDossierFixture.insert;
import static pbl6.ctsv.drl.fixture.DrlSqlTestSupport.awaitSqlBlock;
import static pbl6.ctsv.drl.fixture.DrlSqlTestSupport.closeSigningCheck;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.*;

/** Real Auth + AUTHZ services on the guarded DRL database. No provider or HTTP during identity changes. */
@Tag("drl-sql")
class DrlSigningIdentityIT {
    private static DataSource source;
    private static long role;

    @BeforeAll
    static void setup() throws Exception {
        source = DrlTestDatabase.migrateFresh();
        role = new JdbcTemplate(source).queryForObject(
                "SELECT ID FROM dbo.VaiTro WHERE MaVaiTro=N'CTSV_USER'", Long.class);
    }

    @Test
    void onlyVerifiedActiveAccountsWithTheSameProfileCanSupplyTheSigningIdentity() throws Exception {
        withSavepointRollback(source, isoProblemMapper(), env -> {
            var db = env.jdbc();
            var guard = new AdminProtectionGuard(db, env.auth().readPort(), env.issuer());
            var reader = new SigningIdentityReader(db, env.support(), guard, new AuthzGrantReader(db));
            var person = createVerifiedUser(db, role, env.issuer(), "drlreader", true, true, true);
            var actor = new UserIdentity(person.userId(), null, person.staffId());
            assertThat(DrlSigner.previewEmail(reader, actor, person.accountId())).isEqualTo("drlreader@dut.udn.vn");
            assertThat(reader.findForSigning(person.userId() + 1, person.accountId())).isEmpty();
            var identity = DrlSigner.lockIdentity(reader, actor, person.accountId());
            assertThat(identity.fullName()).isEqualTo("Nguoi dung drlreader");
            assertThat(identity.email()).isEqualTo("drlreader@dut.udn.vn");
            var ledger = new DrlSigningLedger(db);
            assertThat(startWithLateAccount(db, ledger, identity, true)).isPositive();
            assertThat(reader.lockForSigning(person.userId() + 1, person.accountId())).isEmpty();
            db.update("UPDATE dbo.nguoi_dung SET dia_chi_email=NULL WHERE id=?", person.userId());
            assertThat(DrlSigner.previewEmail(reader, actor, person.accountId())).isNull();
            assertThat(assertThrows(DrlProblem.class, () -> DrlSigner.lockIdentity(reader, actor, person.accountId()))
                    .errorCode()).isEqualTo("DRL_SIGNER_IDENTITY_INVALID");
            db.update("UPDATE dbo.dinh_danh_dang_nhap SET thoi_diem_xac_minh=NULL WHERE nguoi_dung_id=?", person.userId());
            assertThat(reader.findForSigning(person.userId(), person.accountId())).isEmpty();
            assertThat(reader.lockForSigning(person.userId(), person.accountId())).isEmpty();
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"ACCOUNT_DISABLED", "NO_CTSV_ACCESS", "USER_INACTIVE", "USER_DELETED"})
    void anInvalidatedIdentityCannotOpenASigningCommand(String reason) throws Exception {
        withSavepointRollback(source, isoProblemMapper(), env -> {
            var db = env.jdbc();
            var guard = new AdminProtectionGuard(db, env.auth().readPort(), env.issuer());
            var reader = new SigningIdentityReader(db, env.support(), guard, new AuthzGrantReader(db));
            var person = createVerifiedUser(db, role, env.issuer(), "drlrevoked", true, true, true);
            var actor = new UserIdentity(person.userId(), null, person.staffId());
            var account = person.accountId().toString();
            assertThat(reader.lockForSigning(person.userId(), person.accountId())).isPresent();
            int rows = switch (reason) {
                case "ACCOUNT_DISABLED" -> db.update(
                        "UPDATE dbo.TaiKhoan SET TrangThai=0,PhienBanToken=PhienBanToken+1 WHERE ID=?", account);
                case "NO_CTSV_ACCESS" -> db.update("DELETE dbo.TaiKhoan_VaiTro WHERE TaiKhoanID=?", account);
                case "USER_INACTIVE" -> db.update("UPDATE dbo.nguoi_dung SET dang_hoat_dong=0 WHERE id=?", person.userId());
                case "USER_DELETED" -> db.update(
                        "UPDATE dbo.nguoi_dung SET thoi_diem_xoa=SYSUTCDATETIME() WHERE id=?", person.userId());
                default -> throw new AssertionError(reason);
            };
            assertThat(rows).isOne();
            assertThat(reader.findForSigning(person.userId(), person.accountId())).isEmpty();
            assertThat(assertThrows(DrlProblem.class, () -> DrlSigner.lockIdentity(reader, actor, person.accountId()))
                    .errorCode()).isEqualTo("DRL_SIGNER_IDENTITY_INVALID");
            assertThat(count(db, "SELECT COUNT(*) FROM dbo.RLLenhKy WHERE NguoiDungID=?", person.userId())).isZero();
        });
    }

    @Test
    void signingRechecksTheLoginBindingAfterWaitingForAnAdminChange() throws Exception {
        var env = createLiveAdminServices(source, isoProblemMapper());
        var db = env.jdbc();
        var reader = new SigningIdentityReader(db, env.support(), env.adminGuard(), env.grantReader());
        var person = createVerifiedUser(db, role, env.auth().issuer(),
                "rev" + UUID.randomUUID().toString().substring(0, 8), true, true, true);
        var actor = new UserIdentity(person.userId(), null, person.staffId());
        var tx = new TransactionTemplate(env.txManager());
        try (var pool = Executors.newSingleThreadExecutor()) {
            var waiting = new CompletableFuture<Integer>();
            var holder = env.txManager().getTransaction(null);
            try {
                assertThat(db.update("UPDATE dbo.dinh_danh_dang_nhap SET thoi_diem_xac_minh=NULL WHERE nguoi_dung_id=?",
                        person.userId())).isOne();
                int owner = db.queryForObject("SELECT @@SPID", Integer.class);
                var attempt = pool.submit(() -> assertThrows(DrlProblem.class, () -> tx.execute(status -> {
                    waiting.complete(db.queryForObject("SELECT @@SPID", Integer.class));
                    return DrlSigner.lockIdentity(reader, actor, person.accountId());
                })));
                awaitSqlBlock(source, waiting.get(5, TimeUnit.SECONDS), owner);
                env.txManager().commit(holder);
                assertThat(attempt.get(10, TimeUnit.SECONDS).errorCode()).isEqualTo("DRL_SIGNER_IDENTITY_INVALID");
                assertThat(count(db, "SELECT COUNT(*) FROM dbo.RLLenhKy WHERE NguoiDungID=?", person.userId())).isZero();
            } finally {
                if (!holder.isCompleted()) {
                    env.txManager().rollback(holder);
                }
            }
        } finally {
            cleanupRaceRows(db, List.of(), List.of(person.userId()), List.of(person.accountId()));
        }
    }

    @Test
    void signingAndAdminChangesSerializeInBothDirectionsAndRetainTheOriginalSnapshot() throws Exception {
        var env = createLiveAdminServices(source, isoProblemMapper());
        var db = env.jdbc();
        var ledger = new DrlSigningLedger(db);
        var reader = new SigningIdentityReader(db, env.support(), env.adminGuard(), env.grantReader());
        var service = new AuthzIdentityAdminService(db, env.auth().readPort(), env.adminGuard(), env.support(), List.of(ledger));
        var tx = new TransactionTemplate(env.txManager());
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        var admin = createVerifiedUser(db, role, env.auth().issuer(), "adm" + suffix, true, false, true);
        var signer = createVerifiedUser(db, role, env.auth().issuer(), "sig" + suffix, true, true, true);
        var actor = new UserIdentity(signer.userId(), null, signer.staffId());
        var session = admin.session(1);
        long user = signer.userId();
        String nextEmail = "new" + suffix + "@example.test";
        var rename = new UpdateIdentityCommand(true, "New name", false, null, false, null, false, null, "Test name change");
        var changeEmail = new UpdateIdentityCommand(false, null, true, nextEmail, false, null, false, null, "Test email change");
        long command = 0;
        try (var pool = Executors.newSingleThreadExecutor()) {
            insertCanonicalGrant(db, admin.userId(), "admin_ctsv", "CTSV");
            String tag = service.getIdentity(session, user).etag();
            String audits = "SELECT COUNT(*) FROM dbo.nhat_ky_phan_quyen WHERE target_type='IDENTITY' AND target_id=?";
            int before = count(db, audits, user);
            var patchSession = new CompletableFuture<Integer>();
            var holder = env.txManager().getTransaction(null);
            try {
                var current = DrlSigner.lockIdentity(reader, actor, signer.accountId());
                command = startWithLateAccount(db, ledger, current, false);
                int owner = db.queryForObject("SELECT @@SPID", Integer.class);
                var patch = pool.submit(() -> assertThrows(AuthzException.class, () -> tx.execute(status -> {
                    patchSession.complete(db.queryForObject("SELECT @@SPID", Integer.class));
                    return service.updateIdentity(session, user, tag, rename);
                })));
                awaitSqlBlock(source, patchSession.get(5, TimeUnit.SECONDS), owner);
                env.txManager().commit(holder);
                var conflict = patch.get(10, TimeUnit.SECONDS);
                assertThat(conflict.status()).isEqualTo(409);
                assertThat(conflict.errorCode()).isEqualTo("BUSINESS_STATE_CONFLICT");
            } finally {
                if (!holder.isCompleted()) {
                    env.txManager().rollback(holder);
                }
            }
            assertThat(assertThrows(AuthzException.class, () -> service.updateIdentity(session, user, tag, changeEmail))
                    .errorCode()).isEqualTo("BUSINESS_STATE_CONFLICT");
            var unchanged = new UpdateIdentityCommand(false, null, true, "sig" + suffix + "@dut.udn.vn",
                    false, null, false, null, "Repeat the current address");
            assertThat(service.updateIdentity(session, user, tag, unchanged).etag()).isEqualTo(tag);
            assertThat(service.getIdentity(session, user).etag()).isEqualTo(tag);
            assertThat(count(db, audits, user)).isEqualTo(before);
            assertThat(closeSigningCheck(db, user, command)).isOne();
            var signingSession = new CompletableFuture<Integer>();
            holder = env.txManager().getTransaction(null);
            try {
                assertThat(service.updateIdentity(session, user, tag, changeEmail).status()).isEqualTo(200);
                int owner = db.queryForObject("SELECT @@SPID", Integer.class);
                var attempt = pool.submit(() -> tx.execute(status -> {
                    signingSession.complete(db.queryForObject("SELECT @@SPID", Integer.class));
                    return DrlSigner.lockIdentity(reader, actor, signer.accountId());
                }));
                awaitSqlBlock(source, signingSession.get(5, TimeUnit.SECONDS), owner);
                env.txManager().commit(holder);
                assertThat(attempt.get(10, TimeUnit.SECONDS).email()).isEqualTo(nextEmail);
            } finally {
                if (!holder.isCompleted()) {
                    env.txManager().rollback(holder);
                }
            }
            assertThat(db.queryForObject("SELECT EmailNguoiKy FROM dbo.RLLenhKy WHERE ID=?", String.class, command))
                    .isEqualTo("sig" + suffix + "@dut.udn.vn");
            assertThat(count(db, audits, user)).isEqualTo(before + 1);
        } finally {
            if (command > 0) {
                closeSigningCheck(db, user, command);
            }
            // The historical slot keeps its staff FK. Detach only this synthetic login before fixture cleanup.
            db.update("UPDATE dbo.can_bo SET nguoi_dung_id=NULL WHERE id=? AND nguoi_dung_id=?", signer.staffId(), user);
            cleanupRaceRows(db, List.of(), List.of(admin.userId(), user), List.of(admin.accountId(), signer.accountId()));
        }
    }

    private static long startWithLateAccount(JdbcTemplate db, DrlSigningLedger ledger,
            SigningIdentity identity, boolean previousFailure) {
        long document = insert(db, "INSERT dbo.van_ban(ma_van_ban,ma_phan_he) VALUES(NEWID(),'DRL')");
        long version = insert(db, "INSERT dbo.phien_ban_van_ban(van_ban_id,so_phien_ban) VALUES(?,1)", document);
        long request = insert(db, """
                INSERT dbo.yeu_cau_ky(ma_yeu_cau,phien_ban_van_ban_id,phien_ban_adapter,trang_thai)
                VALUES(NEWID(),?,'ctsv-drl-b5h-v1','prepared')
                """, version);
        long id = insert(db, """
                INSERT dbo.buoc_ky(yeu_cau_ky_id,thu_tu_ky,vai_tro_nguoi_ky,can_bo_id,trang_thai)
                VALUES(?,1,'gvcn',?,'prepared')
                """, request, identity.user().staffId());
        var slot = new Slot(id, 1, "gvcn", null, identity.user().staffId(), 1, 0d, 0d, 10d, 10d, "prepared");
        var assignment = new Assignment(RoundStatus.OPEN, null, null, identity.user().staffId(), null);
        if (previousFailure) {
            // The previous recipient had a confirmed failure. Reassignment retained the original call.
            long previous = insertL1User(db, "Previous", "previous@example.test", true);
            long failed = ledger.start(version, request, id, previous, UUID.randomUUID(), "a".repeat(64),
                    "previous@example.test", "Previous");
            long check = insert(db, "INSERT dbo.lan_kiem_tra_chung_thu(buoc_ky_id) VALUES (?)", id);
            long call = insert(db, """
                    INSERT dbo.lan_goi_dich_vu_ky(yeu_cau_ky_id,buoc_ky_id,loai_thao_tac,ma_lien_ket_yeu_cau,
                        co_the_da_thay_doi_ben_ngoai)
                    VALUES(?,?,'UPLOAD',NEWID(),0)
                    """, request, id);
            db.update("""
                    UPDATE dbo.RLLenhKy SET TrangThai='FAILED', GiaiDoan='UPLOAD', KetThuc=CapNhat,
                        KiemTraChungThuID=?, LanTaiLenID=?, MaDanhMuc='bao_cao', DanhMucCAID=NEWID(),
                        TieuDeGui='Test', HttpGoc=409, KetQuaGoc='DRL_SIGNING_REJECTED' WHERE ID=?
                    """, check, call, failed);
            db.update("UPDATE dbo.lan_goi_dich_vu_ky SET co_the_da_thay_doi_ben_ngoai=NULL WHERE id=?", call);
            assertThat(assertThrows(DrlProblem.class, () -> DrlSigner.start(ledger, identity, assignment, version,
                    request, slot, UUID.randomUUID(), "a".repeat(64))).errorCode()).isEqualTo("DRL_SIGNING_NOT_READY");
            db.update("UPDATE dbo.lan_goi_dich_vu_ky SET co_the_da_thay_doi_ben_ngoai=0 WHERE id=?", call);
            db.update("UPDATE dbo.buoc_ky SET nguoi_dung_noi_bo_id=? WHERE id=?", previous, id);
            var stale = new Slot(id, 1, "gvcn", identity.user().userId(), identity.user().staffId(),
                    1, 0d, 0d, 10d, 10d, "prepared");
            assertThat(assertThrows(DrlProblem.class, () -> DrlSigner.start(ledger, identity, assignment, version,
                    request, stale, UUID.randomUUID(), "a".repeat(64))).errorCode()).isEqualTo("DRL_SIGNER_IDENTITY_INVALID");
            db.update("UPDATE dbo.buoc_ky SET nguoi_dung_noi_bo_id=NULL WHERE id=?", id);
        }
        long command = DrlSigner.start(ledger, identity, assignment, version, request, slot, UUID.randomUUID(), "a".repeat(64));
        assertThat(db.queryForObject("SELECT nguoi_dung_noi_bo_id FROM dbo.buoc_ky WHERE id=?", Long.class, id))
                .isEqualTo(identity.user().userId());
        return command;
    }
}
