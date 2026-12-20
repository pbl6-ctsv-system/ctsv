package pbl6.ctsv.drl.service.round;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.dao.DataAccessException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.drl.authz.DrlAccess;
import pbl6.ctsv.drl.dto.round.DrlRoundRequest.CreateInput;
import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.drl.repository.round.DrlRoundRepository;
import pbl6.ctsv.drl.repository.round.DrlRoundWrites;
import pbl6.ctsv.foundation.api.AcademicSemesterSource;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort;
import pbl6.ctsv.foundation.api.StudentReferenceSource;

/** Creates the pinned round and records a durable receipt in the same transaction. */
public final class DrlRoundCreate {
    public record Saved(String roundId, boolean replayed) {}

    private final DrlRoundWrites writes;
    private final DrlRoundRepository repository;
    private final FoundationAuthzPort access;
    private final FoundationSyncReadPort sync;
    private final StudentReferenceSource students;
    private final AcademicSemesterSource semesters;
    private final TransactionTemplate transaction;

    public DrlRoundCreate(DrlRoundWrites writes, DrlRoundRepository repository, PlatformTransactionManager transactions,
                          FoundationAuthzPort access, FoundationSyncReadPort sync, StudentReferenceSource students,
                          AcademicSemesterSource semesters) {
        this.writes = writes;
        this.repository = repository;
        this.access = access;
        this.sync = sync;
        this.students = students;
        this.semesters = semesters;
        this.transaction = new TransactionTemplate(transactions);
        // Release the replay lock before entering a fresh transaction whose first read is the SYNC gate.
        this.transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public Saved create(long actor, UUID key, CreateInput input) {
        DrlAccess.requireManage(access, actor);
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
                var semester = semesters.findById(input.semesterId());
                DrlAccess.requireManage(access, actor);
                var term = semester.orElseThrow(DrlProblem::notFound);
                switch (students.semesterStatus(source, input.semesterId())) {
                    case NOT_FOUND -> throw DrlProblem.notFound();
                    case ABSENT_FROM_SOURCE -> throw DrlProblem.conflict(
                            "DRL_SEMESTER_NOT_PRESENT", "Học kỳ không còn hiện diện ở nguồn đã bàn giao.");
                    case PRESENT -> {
                        if (!DrlRoundPolicy.isMainSemester(term.code())) {
                            throw DrlProblem.conflict("DRL_SEMESTER_NOT_ELIGIBLE",
                                    "Chỉ lập đợt đánh giá cho học kỳ I hoặc học kỳ II.");
                        }
                        requireSealedForm(input.formVersionId());
                    }
                }
                var saved = insertRound(actor, key, input, fingerprint);
                DrlAccess.requireManage(access, actor);
                return saved;
            });
        } catch (FoundationSyncReadPort.ReadUnavailable failure) {
            throw DrlProblem.syncUnavailable(failure);
        } catch (DataAccessException | TransactionException failure) {
            throw rejectedCreate(failure);
        }
    }

    private Optional<Saved> lockAndReplay(long actor, UUID key, byte[] fingerprint) {
        writes.lockCreation(actor, key);
        var original = writes.receipt(actor, key);
        DrlAccess.requireManage(access, actor);
        return original.map(receipt -> {
            if (!MessageDigest.isEqual(fingerprint, receipt.fingerprint())) {
                throw DrlProblem.keyReused();
            }
            return new Saved(receipt.roundId(), true);
        });
    }

    private void requireSealedForm(long formVersionId) {
        if (!writes.isSealedForm(formVersionId)) {
            throw DrlProblem.conflict("DRL_FORM_IMMUTABLE", "Cần chọn phiên bản biểu mẫu đã niêm phong.");
        }
    }

    private Saved insertRound(long actor, UUID key, CreateInput input, byte[] fingerprint) {
        var schedule = input.schedule();
        // Replays are resolved before this time-sensitive check and before allocating the internal code.
        if (!schedule.selfStartAt().isAfter(repository.serverTime())) {
            throw DrlProblem.invalidField("schedule.selfStartAt", "Thời điểm bắt đầu phải sau giờ hiện tại.");
        }
        String code = input.roundCode() == null ? "DRL-" + UUID.randomUUID() : input.roundCode();
        String id = writes.insertRound(actor, key, input, fingerprint, code);
        return new Saved(id, false);
    }

    private static byte[] fingerprint(CreateInput input) {
        var schedule = input.schedule();
        var bytes = new ByteArrayOutputStream();
        try (var canonical = new DataOutputStream(bytes)) {
            // Length-prefixed text and fixed-width numbers keep distinct field boundaries from colliding.
            canonical.writeUTF(input.roundCode() == null ? "" : input.roundCode());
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
    private static DrlProblem rejectedCreate(RuntimeException failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof SQLException sql) {
                for (SQLException error = sql; error != null; error = error.getNextException()) {
                    String message = error.getMessage();
                    if (message == null || !message.contains("'dbo.RLDot'")) {
                        continue;
                    }
                    if (error.getErrorCode() == 2627 && message.contains("'UQ_RLDot_Ma'")) {
                        return DrlProblem.conflict("DRL_ROUND_CODE_EXISTS", "Mã đợt đã tồn tại.");
                    }
                    if (error.getErrorCode() == 2601 && message.contains("'UQ_RLDot_ChuaCongBo'")) {
                        return DrlProblem.conflict(
                                "DRL_UNPUBLISHED_ROUND_EXISTS", "Học kỳ còn đợt ĐRL chưa công bố.");
                    }
                }
            }
        }
        return DrlProblem.rejectedRoundCreate(failure);
    }
}
