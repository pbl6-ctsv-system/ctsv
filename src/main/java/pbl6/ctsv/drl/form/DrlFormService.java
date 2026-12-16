package pbl6.ctsv.drl.form;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.UUID;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.drl.web.DrlProblemAdvice;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;

import static pbl6.ctsv.foundation.api.FoundationAuthzPort.SubsystemCode.DRL;

/** School-wide form management. Consumers of pinned versions apply their own scope before using the reader. */
public final class DrlFormService {
    public record Receipt(String formVersionId, String formCode, int formVersion, String baseFormVersionId) {}
    public record WriteResult(Receipt receipt, boolean replayed) {}

    private final FoundationAuthzPort access;
    private final DrlFormReader reader;
    private final DrlFormCommands commands;
    private final TransactionTemplate transaction;

    public DrlFormService(FoundationAuthzPort access, JdbcTemplate jdbc, PlatformTransactionManager transactions,
                          DrlFormReader reader) {
        this.access = access;
        this.reader = reader;
        this.commands = new DrlFormCommands(jdbc);
        this.transaction = new TransactionTemplate(transactions);
    }

    public DrlFormReader.Page list(long actor, int page, int size, String formCode) {
        requireManagement(actor);
        return reader.list(page, size, formCode);
    }

    public DrlFormReader.Detail detail(long actor, long id) {
        requireManagement(actor);
        return reader.read(id);
    }

    public WriteResult save(long actor, Long baseId, UUID key, byte[] body) {
        requireManagement(actor);
        String payload = DrlFormPayload.normalize(body, baseId != null);
        byte[] fingerprint = fingerprint(baseId, payload);
        var command = new DrlFormCommands.Command(actor, baseId, key);
        try {
            return transaction.execute(status -> {
                requireManagement(actor);
                commands.lock(command);
                var original = commands.receipt(command);
                if (original.isPresent()) {
                    var saved = original.get();
                    if (!MessageDigest.isEqual(fingerprint, saved.fingerprint())) {
                        throw DrlProblemAdvice.keyReused();
                    }
                    return new WriteResult(saved.receipt(), true);
                }
                commands.validateReferences(payload);
                Receipt receipt = commands.create(baseId, payload);
                commands.audit(command, receipt);
                commands.record(command, fingerprint, receipt);
                return new WriteResult(receipt, false);
            });
        } catch (DataAccessException | TransactionException failure) {
            throw DrlProblemAdvice.rejectedWrite(failure);
        }
    }

    private void requireManagement(long actor) {
        var decision = access.checkManagement(actor, DRL, "drl.round.manage");
        if (!decision.allowed()) {
            throw DrlProblemAdvice.forbidden(decision);
        }
    }

    private static byte[] fingerprint(Long baseId, String payload) {
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            String target = baseId == null ? "create\n" : "derive/" + baseId + "\n";
            digest.update(target.getBytes(StandardCharsets.UTF_8));
            return digest.digest(payload.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException("SHA-256 is required", unavailable);
        }
    }
}
