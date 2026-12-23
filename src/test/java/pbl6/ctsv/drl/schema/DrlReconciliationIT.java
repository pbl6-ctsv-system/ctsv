package pbl6.ctsv.drl.schema;

import java.time.OffsetDateTime;
import java.util.UUID;
import javax.sql.DataSource;
import org.springframework.dao.OptimisticLockingFailureException;
import pbl6.ctsv.drl.repository.signing.DrlReconciliationLedger;
import pbl6.ctsv.drl.repository.signing.DrlReconciliationLedger.*;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.drl.fixture.DrlTestDatabase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.fail;
import static pbl6.ctsv.drl.fixture.DrlDossierFixture.insert;
import static pbl6.ctsv.drl.fixture.DrlSqlTestSupport.*;
import static pbl6.ctsv.drl.schema.DrlSigningLedgerIT.*;

@Tag("drl-sql")
class DrlReconciliationIT {
    private static DataSource source;

    @BeforeAll
    static void migrate() throws Exception {
        source = DrlTestDatabase.migrateFresh();
    }

    private static Command command(JdbcTemplate jdbc, long attempt, Action action) {
        long actor = insert(jdbc, "INSERT dbo.nguoi_dung(ho_ten) VALUES(N'Operator')");
        byte[] fence = jdbc.queryForObject("SELECT PhienBan FROM dbo.RLLenhKy WHERE ID=?", byte[].class, attempt);
        return new Command(actor, UUID.randomUUID(), new byte[32], attempt, fence, action,
                "Checked with provider", action == Action.retrySave ? null : "REF-42");
    }

    private static long pending(JdbcTemplate jdbc, boolean upload) {
        var data = fixture(jdbc);
        long id = upload ? startUpload(jdbc, data) : startSign(jdbc, data, UUID.randomUUID());
        jdbc.update("""
                UPDATE dbo.RLLenhKy SET TrangThai='PENDING_RECONCILIATION', HttpGoc=202,
                    KetQuaGoc='PENDING_RECONCILIATION' WHERE ID=?
                """, id);
        return id;
    }

    @Test
    void onlyTheCurrentOwnerCanReleaseAndOldFenceCannotBeReused() throws Exception {
        inRollback(source, (c, db) -> {
            var ledger = new DrlReconciliationLedger(db);
            long id = pending(db, false);
            var operator = command(db, id, Action.acceptSigningReceipt);
            var other = command(db, id, Action.confirmNotExecuted);
            var claim = ledger.claim(operator);
            assertThat(claim.fence()).isNotEqualTo(operator.fence());
            assertThat(ledger.find(operator.actor(), operator.key()).orElseThrow().decidedAt()).isNull();
            assertThatThrownBy(() -> ledger.claim(other)).isInstanceOf(OptimisticLockingFailureException.class);
            ledger.release(claim);
            assertThat(ledger.find(operator.actor(), operator.key())).isEmpty();
            assertThatThrownBy(() -> ledger.claim(other)).isInstanceOf(OptimisticLockingFailureException.class);
            ledger.claim(command(db, id, Action.confirmNotExecuted));
            assertThatThrownBy(() -> ledger.release(claim)).isInstanceOf(OptimisticLockingFailureException.class);
        });
    }

    @Test
    void confirmedNonExecutionCommitsOneDecisionWithOperatorAuditAndPreservesOriginal202() throws Exception {
        inRollback(source, (c, db) -> {
            var ledger = new DrlReconciliationLedger(db);
            long id = pending(db, true);
            var cmd = command(db, id, Action.confirmNotExecuted);
            var claim = ledger.claim(cmd);
            ledger.decide(claim, new Evidence("STUB", OffsetDateTime.now(), "contact-1"), () ->
                    db.update("UPDATE dbo.RLLenhKy SET TrangThai='FAILED',KetThuc=CapNhat WHERE ID=?", id));
            var result = ledger.find(cmd.actor(), cmd.key()).orElseThrow();
            assertThat(result.status()).isEqualTo(200);
            assertThat(result.state()).isEqualTo("FAILED");
            assertThat(result.action()).isEqualTo(Action.confirmNotExecuted);
            assertThat(result.fingerprint()).isEqualTo(cmd.fingerprint());
            assertThat(ledger.find(cmd.actor()+1, cmd.key())).isEmpty();
            assertThat(db.queryForObject("""
                    SELECT COUNT(*) FROM dbo.RLDoiSoatKy d JOIN dbo.nhat_ky_thao_tac a ON a.id=d.NhatKyID
                    JOIN dbo.RLLenhKy l ON l.ID=d.LenhKyID
                    WHERE d.ID=? AND a.nguoi_dung_id=? AND a.ly_do=? AND d.NguoiXacNhan='contact-1'
                    AND l.HttpGoc=202 AND l.KetQuaGoc='PENDING_RECONCILIATION'
                    """, Integer.class, claim.id(), cmd.actor(), cmd.reason())).isOne();
            assertThatThrownBy(() -> ledger.decide(claim, null, () -> fail("late callback")))
                    .isInstanceOf(OptimisticLockingFailureException.class);
        });
    }

    @Test
    void receiptThenRepeatedSaveHasIndependentReplayAndNeverReplacesTheReceipt() throws Exception {
        inRollback(source, (c, db) -> {
            var ledger = new DrlReconciliationLedger(db);
            long id = pending(db, false);
            var evidence = new Evidence("STUB", OffsetDateTime.now(), null);
            var accept = command(db, id, Action.acceptSigningReceipt);
            ledger.decide(ledger.claim(accept), evidence, () -> recordReceipt(db, id));
            var retry = command(db, id, Action.retrySave);
            ledger.decide(ledger.claim(retry), evidence, () ->
                    db.update("UPDATE dbo.RLLenhKy SET SoLanTai=SoLanTai+1 WHERE ID=?", id));
            var last = command(db, id, Action.retrySave);
            ledger.decide(ledger.claim(last), evidence, () -> {
                db.update("UPDATE dbo.bien_nhan_ky SET duoc_chon=1 WHERE id=(SELECT BienNhanKyID FROM dbo.RLLenhKy WHERE ID=?)", id);
                long output = insert(db, """
                        INSERT dbo.tep_ket_qua_ky(yeu_cau_ky_id,bien_nhan_ky_id)
                        SELECT YeuCauKyID,BienNhanKyID FROM dbo.RLLenhKy WHERE ID=?
                        """, id);
                db.update("""
                        UPDATE dbo.RLLenhKy SET TrangThai='SIGNED',KetThuc=CapNhat,
                            SoLanTai=SoLanTai+1,ThuTuBanKy=1,KetQuaTepID=? WHERE ID=?
                        """, output, id);
            });
            assertThat(ledger.find(accept.actor(), accept.key()).orElseThrow().status()).isEqualTo(200);
            assertThat(ledger.find(retry.actor(), retry.key()).orElseThrow().status()).isEqualTo(202);
            assertThat(ledger.find(last.actor(), last.key()).orElseThrow().state()).isEqualTo("SIGNED");
            assertThat(db.queryForObject("""
                    SELECT COUNT(*) FROM dbo.RLDoiSoatKy d JOIN dbo.RLLenhKy l ON l.ID=d.LenhKyID
                    AND l.BienNhanKyID=d.BienNhanKyID AND l.HttpGoc=202 WHERE l.ID=?
                    """, Integer.class, id)).isEqualTo(3);
        });
    }

    @Test
    void missingConfirmationRollsBackAuditDecisionAndAttemptTogether() throws Exception {
        inRollback(source, (c, db) -> {
            var ledger = new DrlReconciliationLedger(db);
            long id = pending(db, false);
            var cmd = command(db, id, Action.confirmNotExecuted);
            var claim = ledger.claim(cmd);
            var beforeDecision = c.setSavepoint();
            assertThatThrownBy(() -> ledger.decide(claim, new Evidence("STUB", OffsetDateTime.now(), null),
                    () -> db.update("UPDATE dbo.RLLenhKy SET TrangThai='FAILED',KetThuc=CapNhat WHERE ID=?", id)))
                    .hasStackTraceContaining("CK_RLDoiSoatKy_KetQua");
            c.rollback(beforeDecision);
            assertThat(ledger.find(cmd.actor(), cmd.key()).orElseThrow().decidedAt()).isNull();
            assertThat(db.queryForObject("SELECT COUNT(*) FROM dbo.nhat_ky_thao_tac WHERE ma_lien_ket_yeu_cau=?",
                    Integer.class, cmd.key())).isZero();
            assertThat(db.queryForObject("SELECT TrangThai FROM dbo.RLLenhKy WHERE ID=?", String.class, id))
                    .isEqualTo("PENDING_RECONCILIATION");
            ledger.release(claim);
        });
    }

    @Test
    void concurrentOperatorsOnlyOneCommitsAndReopensAfterCommit() throws Exception {
        try (var a = source.getConnection(); var b = source.getConnection();
             var pool = java.util.concurrent.Executors.newSingleThreadExecutor()) {
            var first = jdbc(a);
            var second = jdbc(b);
            long id = pending(first, true);
            var winner = command(first, id, Action.recordUploadedDocument);
            var loser = command(second, id, Action.confirmNotExecuted);
            int owner = first.queryForObject("SELECT @@SPID", Integer.class);
            int waiter = second.queryForObject("SELECT @@SPID", Integer.class);
            a.setAutoCommit(false);
            b.setAutoCommit(false);
            try {
                var ledger = new DrlReconciliationLedger(first);
                var claim = ledger.claim(winner);
                var competing = pool.submit(() -> {
                    try {
                        assertThatThrownBy(() -> new DrlReconciliationLedger(second).claim(loser))
                                .isInstanceOf(OptimisticLockingFailureException.class);
                    } finally {
                        b.rollback();
                    }
                    return true;
                });
                awaitSqlBlock(source, waiter, owner);
                a.commit();
                assertThat(competing.get(10, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
                ledger.decide(claim, new Evidence("STUB", OffsetDateTime.now(), null), () -> {
                    first.update("""
                            UPDATE dbo.yeu_cau_ky SET van_ban_ben_ngoai_id=NEWID()
                            WHERE id=(SELECT YeuCauKyID FROM dbo.RLLenhKy WHERE ID=?)
                            """, id);
                    first.update("UPDATE dbo.RLLenhKy SET TrangThai='UPLOAD_RESOLVED',KetThuc=CapNhat WHERE ID=?", id);
                });
                a.commit();
                var reopened = new DrlReconciliationLedger(second);
                assertThat(reopened.find(winner.actor(), winner.key()).orElseThrow().state()).isEqualTo("UPLOAD_RESOLVED");
                assertThat(reopened.find(loser.actor(), loser.key())).isEmpty();
            } finally {
                a.rollback();
                b.rollback();
            }
        }
    }

    @Test
    void cannotRewriteOriginalReplayWhenReceiptIsAccepted() throws Exception {
        inRollback(source, (c, db) -> {
            var ledger = new DrlReconciliationLedger(db);
            long id = pending(db, false);
            var claim = ledger.claim(command(db, id, Action.acceptSigningReceipt));
            assertThatThrownBy(() -> ledger.decide(claim, new Evidence("STUB", OffsetDateTime.now(), null), () -> {
                recordReceipt(db, id);
                db.update("UPDATE dbo.RLLenhKy SET KetQuaGoc='PENDING_SAVE' WHERE ID=?", id);
            })).isInstanceOf(OptimisticLockingFailureException.class);
        });
    }

    @Test
    void retryMustKeepTheReceiptThatWasClaimed() throws Exception {
        inRollback(source, (c, db) -> {
            var ledger = new DrlReconciliationLedger(db);
            long id = pending(db, false);
            recordReceipt(db, id);
            var claim = ledger.claim(command(db, id, Action.retrySave));
            assertThatThrownBy(() -> ledger.decide(claim, new Evidence("STUB", OffsetDateTime.now(), null),
                    () -> recordReceipt(db, id))).isInstanceOf(OptimisticLockingFailureException.class);
        });
    }

    @Test
    void journalReferencesTheAttemptProviderCallOperatorReceiptAndAudit() {
        assertThat(new JdbcTemplate(source).queryForList("""
                SELECT OBJECT_NAME(referenced_object_id) FROM sys.foreign_keys
                WHERE parent_object_id=OBJECT_ID('dbo.RLDoiSoatKy') AND is_disabled=0 AND is_not_trusted=0
                """, String.class)).containsExactlyInAnyOrder("RLLenhKy", "lan_goi_dich_vu_ky",
                        "nguoi_dung", "bien_nhan_ky", "nhat_ky_thao_tac");
    }
}
