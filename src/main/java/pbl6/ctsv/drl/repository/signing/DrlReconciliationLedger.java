package pbl6.ctsv.drl.repository.signing;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.dao.OptimisticLockingFailureException;
import pbl6.ctsv.shared.audit.AuditWriter;

/** B5R. Callers authorize the operator and own each short transaction. */
public final class DrlReconciliationLedger {
    public enum Action { recordUploadedDocument, acceptSigningReceipt, confirmNotExecuted, retrySave }
    public record Command(long actor, UUID key, byte[] fingerprint, long attempt, byte[] fence,
                          Action action, String reason, String evidenceRef) {}
    public record Claim(long id, long attempt, long call, byte[] fence) {}
    public record Evidence(String source, OffsetDateTime at, String confirmedBy) {}
    public record Entry(Claim claim, byte[] fingerprint, Action action, String state, OffsetDateTime decidedAt) {
        public int status() {
            if (decidedAt == null) throw new IllegalStateException("Decision pending");
            return action == Action.retrySave && "PENDING_SAVE".equals(state) ? 202 : 200;
        }
    }

    private final JdbcTemplate jdbc;

    public DrlReconciliationLedger(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<Entry> find(long actor, UUID key) {
        return jdbc.query("""
                SELECT ID,LenhKyID,LanGoiID,PhienBanGiu,VanTay,HanhDong,KetQua,QuyetDinhLuc
                FROM dbo.RLDoiSoatKy WHERE NguoiXuLyID=? AND MaChongTrung=?
                """, (r, i) -> new Entry(new Claim(r.getLong(1), r.getLong(2), r.getLong(3), r.getBytes(4)),
                r.getBytes(5), Action.valueOf(r.getString(6)), r.getString(7), r.getObject(8, OffsetDateTime.class)),
                actor, key).stream().findFirst();
    }

    public Claim claim(Command command) {
        requireTransaction();
        if (command.fingerprint().length != 32 || command.fence().length != 8) {
            throw new IllegalArgumentException("Invalid fingerprint or fence");
        }
        int changed = jdbc.update("""
                UPDATE l SET CapNhat=TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00')
                FROM dbo.RLLenhKy l
                WHERE l.ID=? AND l.PhienBan=? AND l.HttpGoc=202 AND l.KetThuc IS NULL
                  AND l.TrangThai IN ('PENDING_RECONCILIATION','PENDING_SAVE')
                  AND NOT EXISTS (SELECT 1 FROM dbo.RLDoiSoatKy d WHERE d.LenhKyID=l.ID AND d.QuyetDinhLuc IS NULL)
                """, command.attempt(), command.fence());
        if (changed != 1) throw stale();
        return jdbc.query("""
                INSERT dbo.RLDoiSoatKy(LenhKyID,LanGoiID,NguoiXuLyID,MaChongTrung,VanTay,
                       PhienBanNhan,PhienBanGiu,GiaiDoan,HanhDong,LyDo,MaCanCu)
                OUTPUT inserted.ID,inserted.LanGoiID,inserted.PhienBanGiu
                SELECT l.ID,a.id,?,?,?,?,l.PhienBan,l.GiaiDoan,?,?,?
                FROM dbo.RLLenhKy l
                JOIN dbo.yeu_cau_ky r ON r.id=l.YeuCauKyID AND r.phien_ban_adapter='ctsv-drl-b5h-v1'
                JOIN dbo.phien_ban_van_ban p ON p.id=r.phien_ban_van_ban_id
                JOIN dbo.van_ban v ON v.id=p.van_ban_id AND v.ma_phan_he='DRL'
                JOIN dbo.buoc_ky b ON b.id=l.BuocKyID AND b.yeu_cau_ky_id=r.id
                JOIN dbo.lan_goi_dich_vu_ky a ON a.yeu_cau_ky_id=r.id AND a.buoc_ky_id=b.id
                  AND a.id=CASE WHEN l.GiaiDoan='UPLOAD' THEN l.LanTaiLenID ELSE l.LanKyID END
                  AND a.loai_thao_tac=CASE WHEN l.GiaiDoan='UPLOAD' THEN 'UPLOAD' ELSE 'SIGN' END
                WHERE l.ID=? AND (l.GiaiDoan<>'SAVE' OR EXISTS (
                    SELECT 1 FROM dbo.bien_nhan_ky n WHERE n.id=l.BienNhanKyID AND n.lan_goi_id=a.id
                    AND n.yeu_cau_ky_id=r.id AND n.buoc_ky_id=b.id AND n.duoc_chon=0))
                """, (r, i) -> new Claim(r.getLong(1), command.attempt(), r.getLong(2), r.getBytes(3)),
                command.actor(), command.key(), command.fingerprint(), command.fence(), command.action().name(),
                command.reason(), command.evidenceRef(), command.attempt()).stream().findFirst().orElseThrow(
                () -> new IllegalStateException("Signing evidence does not belong to the attempt"));
    }

    public Optional<Claim> unfinished(long attemptId) {
        return jdbc.query("""
                SELECT ID,LanGoiID,PhienBanGiu FROM dbo.RLDoiSoatKy
                WHERE LenhKyID=? AND QuyetDinhLuc IS NULL
                """, (r, i) -> new Claim(r.getLong(1), attemptId, r.getLong(2), r.getBytes(3)),
                attemptId).stream().findFirst();
    }

    public void release(Claim claim) {
        takeForUpdate(claim);
        if (jdbc.update("DELETE dbo.RLDoiSoatKy WHERE ID=? AND QuyetDinhLuc IS NULL", claim.id()) != 1) {
            throw stale();
        }
    }

    /** Only SQL work in persistOutcome. The caller must roll back on any failure. */
    public void decide(Claim claim, Evidence evidence, Runnable persistOutcome) {
        decide(claim, evidence, persistOutcome, false);
    }

    public void decide(Claim claim, Evidence evidence, Runnable persistOutcome, boolean bySigner) {
        var before = takeForUpdate(claim);
        persistOutcome.run();
        var outcome = jdbc.query("""
                SELECT d.NguoiXuLyID,d.MaChongTrung,d.LyDo,d.HanhDong,l.TrangThai,l.BienNhanKyID
                FROM dbo.RLDoiSoatKy d JOIN dbo.RLLenhKy l ON l.ID=d.LenhKyID
                WHERE d.ID=? AND d.QuyetDinhLuc IS NULL AND l.HttpGoc=202 AND l.KetQuaGoc=?
                  AND (d.GiaiDoan<>'SAVE' OR l.BienNhanKyID=?)
                  AND l.YeuCauKyID=? AND l.BuocKyID=? AND l.NguoiDungID=?
                  AND d.LanGoiID=CASE WHEN d.GiaiDoan='UPLOAD' THEN l.LanTaiLenID ELSE l.LanKyID END
                  AND (l.BienNhanKyID IS NULL OR EXISTS (
                      SELECT 1 FROM dbo.bien_nhan_ky n WHERE n.id=l.BienNhanKyID AND n.lan_goi_id=d.LanGoiID
                      AND n.yeu_cau_ky_id=l.YeuCauKyID AND n.buoc_ky_id=l.BuocKyID
                      AND n.duoc_chon=CASE WHEN l.TrangThai='SIGNED' THEN 1 ELSE 0 END))
                """, (r, i) -> new Outcome(r.getLong(1), UUID.fromString(r.getString(2)), r.getString(3),
                r.getString(4), r.getString(5), r.getObject(6, Long.class)), claim.id(), before.original(), before.receipt(),
                before.request(), before.slot(), before.signer()).stream().findFirst().orElseThrow(DrlReconciliationLedger::stale);
        long audit = jdbc.execute((ConnectionCallback<Long>) connection -> new AuditWriter().append(connection,
                outcome.actor(), null, outcome.key(), "RL_DOI_SOAT_KY", "RLLenhKy", Long.toString(claim.attempt()),
                outcome.reason(), Map.of("action", outcome.action(), "state", outcome.state(),
                        "callId", Long.toString(claim.call()), "initiator", bySigner ? "SIGNER" : "OPERATOR")));
        int updated = jdbc.update("""
                UPDATE dbo.RLDoiSoatKy SET NguonCanCu=?,ThoiDiemCanCu=?,NguoiXacNhan=?,BienNhanKyID=?,
                    KetQua=?,NhatKyID=?,QuyetDinhLuc=TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00')
                WHERE ID=? AND QuyetDinhLuc IS NULL
                """, evidence.source(), evidence.at(), evidence.confirmedBy(), outcome.receipt(),
                outcome.state(), audit, claim.id());
        if (updated != 1) throw stale();
    }

    private record Outcome(long actor, UUID key, String reason, String action, String state, Long receipt) {}

    private record Before(String original, Long receipt, long request, long slot, long signer) {}

    private Before takeForUpdate(Claim claim) {
        requireTransaction();
        return jdbc.query("""
                UPDATE l SET CapNhat=TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00')
                OUTPUT inserted.KetQuaGoc,inserted.BienNhanKyID,inserted.YeuCauKyID,inserted.BuocKyID,inserted.NguoiDungID
                FROM dbo.RLLenhKy l JOIN dbo.RLDoiSoatKy d ON d.LenhKyID=l.ID
                WHERE d.ID=? AND l.ID=? AND d.LanGoiID=? AND l.PhienBan=?
                  AND l.PhienBan=d.PhienBanGiu AND l.GiaiDoan=d.GiaiDoan AND d.QuyetDinhLuc IS NULL
                  AND l.KetThuc IS NULL AND l.TrangThai IN ('PENDING_SAVE','PENDING_RECONCILIATION')
                """, (r, i) -> new Before(r.getString(1), r.getObject(2, Long.class), r.getLong(3),
                r.getLong(4), r.getLong(5)), claim.id(), claim.attempt(), claim.call(), claim.fence())
                .stream().findFirst().orElseThrow(DrlReconciliationLedger::stale);
    }

    private void requireTransaction() {
        jdbc.execute((ConnectionCallback<Void>) c -> {
            if (c.getAutoCommit()) throw new IllegalStateException("Reconciliation requires a transaction");
            return null;
        });
    }

    private static OptimisticLockingFailureException stale() {
        return new OptimisticLockingFailureException("Signing attempt has changed");
    }
}
