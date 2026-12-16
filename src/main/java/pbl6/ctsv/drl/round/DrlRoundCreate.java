package pbl6.ctsv.drl.round;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.SQLException;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.drl.round.DrlRoundModels.CreateInput;
import pbl6.ctsv.drl.web.DrlProblemAdvice;
import pbl6.ctsv.foundation.api.AcademicSemesterSource;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort;
import pbl6.ctsv.foundation.api.StudentReferenceSource;
import pbl6.ctsv.shared.audit.AuditWriter;

/** Creates the pinned round and records a durable receipt in the same transaction. */
public final class DrlRoundCreate {
    public record Saved(String roundId, boolean replayed) {}

    private record Receipt(String roundId, byte[] fingerprint) {}

    private final JdbcTemplate jdbc;
    private final FoundationAuthzPort access;
    private final FoundationSyncReadPort sync;
    private final StudentReferenceSource students;
    private final AcademicSemesterSource semesters;
    private final TransactionTemplate transaction;
    private final AuditWriter audit = new AuditWriter();

    public DrlRoundCreate(JdbcTemplate jdbc, PlatformTransactionManager transactions, FoundationAuthzPort access,
                          FoundationSyncReadPort sync, StudentReferenceSource students, AcademicSemesterSource semesters) {
        this.jdbc = jdbc;
        this.access = access;
        this.sync = sync;
        this.students = students;
        this.semesters = semesters;
        this.transaction = new TransactionTemplate(transactions);
        // Release the replay lock before entering a fresh transaction whose first read is the SYNC gate.
        this.transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public Saved create(long actor, UUID key, CreateInput input) {
        DrlRoundAccess.requireManage(access, actor);
        byte[] fingerprint = fingerprint(input);
        try {
            var original = transaction.execute(status -> lockAndReplay(actor, key, fingerprint));
            if (original.isPresent()) {
                return original.get();
            }
            return transaction.execute(status -> {
                var source = sync.acquireVerifiedSnapshotGate(Set.of("plans"));
                var replay = lockAndReplay(actor, key, fingerprint);
                if (replay.isPresent()) {
                    return replay.get();
                }
                // The semester lock serializes attempts with different keys for the same semester.
                semesters.findById(input.semesterId()).orElseThrow(DrlProblemAdvice::notFound);
                DrlRoundAccess.requireManage(access, actor);
                switch (students.semesterStatus(source, input.semesterId())) {
                    case NOT_FOUND -> throw DrlProblemAdvice.notFound();
                    case ABSENT_FROM_SOURCE -> throw DrlProblemAdvice.roundConflict(
                            "DRL_SEMESTER_NOT_PRESENT", "Học kỳ không còn hiện diện ở nguồn đã bàn giao.");
                    case PRESENT -> requireSealedForm(input.formVersionId());
                }
                return insertRound(actor, key, input, fingerprint);
            });
        } catch (FoundationSyncReadPort.ReadUnavailable failure) {
            throw DrlProblemAdvice.syncUnavailable(failure);
        } catch (DataAccessException | TransactionException failure) {
            throw rejectedCreate(failure);
        }
    }

    private Optional<Saved> lockAndReplay(long actor, UUID key, byte[] fingerprint) {
        int result = jdbc.queryForObject("""
                DECLARE @result int;
                IF @@TRANCOUNT = 0 SELECT @result = COUNT(*) FROM dbo.RLDotBienNhan WHERE NguoiDungID = 0;
                EXEC @result = sys.sp_getapplock @Resource=?, @LockMode='Exclusive',
                     @LockOwner='Transaction', @LockTimeout=0;
                SELECT @result;
                """, Integer.class, "drl:round:create:" + actor + ":" + key);
        if (result == -1) {
            throw DrlProblemAdvice.commandInProgress();
        }
        if (result < 0) {
            throw new DataAccessResourceFailureException("Could not acquire the create round command lock");
        }
        DrlRoundAccess.requireManage(access, actor);
        return jdbc.query("""
                SELECT DotID, MaBamYeuCau FROM dbo.RLDotBienNhan
                WHERE NguoiDungID = ? AND MaChongTrung = CONVERT(uniqueidentifier, ?)
                """, (row, index) -> new Receipt(row.getString(1), row.getBytes(2)), actor, key.toString())
                .stream().findFirst().map(receipt -> {
                    if (!MessageDigest.isEqual(fingerprint, receipt.fingerprint())) {
                        throw DrlProblemAdvice.keyReused();
                    }
                    return new Saved(receipt.roundId(), true);
                });
    }

    private void requireSealedForm(long formVersionId) {
        boolean sealed = jdbc.query("""
                SELECT DaNiemPhong FROM dbo.RLBieuMau WITH (HOLDLOCK) WHERE ID = ?
                """, (row, index) -> row.getBoolean(1), formVersionId)
                .stream().findFirst().orElseThrow(DrlProblemAdvice::notFound);
        if (!sealed) {
            throw DrlProblemAdvice.roundConflict("DRL_FORM_IMMUTABLE", "Cần chọn phiên bản biểu mẫu đã niêm phong.");
        }
    }

    private Saved insertRound(long actor, UUID key, CreateInput input, byte[] fingerprint) {
        var schedule = input.schedule();
        long roundId = jdbc.queryForObject("""
                INSERT dbo.RLDot (MaDot, TenDot, HocKyID, BieuMauID, BatDauSV, KetThucSV, BatDauLop, KetThucLop)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?);
                SELECT CONVERT(bigint, SCOPE_IDENTITY());
                """, Long.class, input.roundCode(), input.title(), input.semesterId(), input.formVersionId(),
                schedule.selfStartAt().atOffset(ZoneOffset.UTC), schedule.commonSelfDeadline().atOffset(ZoneOffset.UTC),
                schedule.classStartAt().atOffset(ZoneOffset.UTC), schedule.classDeadline().atOffset(ZoneOffset.UTC));
        jdbc.update("INSERT dbo.RLDotPhienBanKetQua (DotID, PhienBanKetQua) VALUES (?, 0)", roundId);
        String id = Long.toString(roundId);
        var details = Map.of(
                "MaDot", input.roundCode(), "TenDot", input.title(),
                "HocKyID", Long.toString(input.semesterId()), "BieuMauID", Long.toString(input.formVersionId()),
                "BatDauSV", schedule.selfStartAt().toString(), "KetThucSV", schedule.commonSelfDeadline().toString(),
                "BatDauLop", schedule.classStartAt().toString(), "KetThucLop", schedule.classDeadline().toString());
        jdbc.execute((ConnectionCallback<Long>) connection -> audit.append(
                connection, actor, null, key, "RL_TAO_DOT", "RLDot", id, null, details));
        jdbc.update("""
                INSERT dbo.RLDotBienNhan (NguoiDungID, MaChongTrung, MaBamYeuCau, DotID)
                VALUES (?, CONVERT(uniqueidentifier, ?), ?, ?)
                """, actor, key.toString(), fingerprint, roundId);
        return new Saved(id, false);
    }

    private static byte[] fingerprint(CreateInput input) {
        var schedule = input.schedule();
        var bytes = new ByteArrayOutputStream();
        try (var canonical = new DataOutputStream(bytes)) {
            // Length-prefixed text and fixed-width numbers keep distinct field boundaries from colliding.
            canonical.writeUTF(input.roundCode());
            canonical.writeUTF(input.title());
            canonical.writeLong(input.semesterId());
            canonical.writeLong(input.formVersionId());
            for (Instant date : List.of(schedule.selfStartAt(), schedule.commonSelfDeadline(),
                    schedule.classStartAt(), schedule.classDeadline())) {
                canonical.writeLong(date.getEpochSecond());
                canonical.writeInt(date.getNano());
            }
            return MessageDigest.getInstance("SHA-256").digest(bytes.toByteArray());
        } catch (IOException | NoSuchAlgorithmException failure) {
            throw new IllegalStateException("Could not encode the round creation fingerprint", failure);
        }
    }

    /** SQL Server exposes trigger metadata, but reports violated unique keys by name in the error. */
    private static DrlProblemAdvice.Problem rejectedCreate(RuntimeException failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof SQLException sql) {
                for (SQLException error = sql; error != null; error = error.getNextException()) {
                    String message = error.getMessage();
                    if (message == null || !message.contains("'dbo.RLDot'")) {
                        continue;
                    }
                    if (error.getErrorCode() == 2627 && message.contains("'UQ_RLDot_Ma'")) {
                        return DrlProblemAdvice.roundConflict("DRL_ROUND_CODE_EXISTS", "Mã đợt đã tồn tại.");
                    }
                    if (error.getErrorCode() == 2601 && message.contains("'UQ_RLDot_ChuaCongBo'")) {
                        return DrlProblemAdvice.roundConflict(
                                "DRL_UNPUBLISHED_ROUND_EXISTS", "Học kỳ còn đợt ĐRL chưa công bố.");
                    }
                }
            }
        }
        return DrlProblemAdvice.rejectedWrite(failure);
    }
}
