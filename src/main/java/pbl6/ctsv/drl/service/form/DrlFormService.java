package pbl6.ctsv.drl.service.form;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.UUID;
import org.springframework.dao.DataAccessException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.drl.authz.DrlAccess;
import pbl6.ctsv.drl.dto.form.DrlFormResponse.Detail;
import pbl6.ctsv.drl.dto.form.DrlFormResponse.Page;
import pbl6.ctsv.drl.dto.form.DrlFormResponse.Receipt;
import pbl6.ctsv.drl.dto.form.DrlFormResponse.WriteResult;
import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.drl.repository.form.DrlFormRepository;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;

/** Authorize each request before accessing the immutable form cache or the database. */
public final class DrlFormService {
    private final FoundationAuthzPort access;
    private final DrlFormRepository forms;
    private final DrlFormCache cache;
    private final TransactionTemplate transaction;

    public DrlFormService(FoundationAuthzPort access, DrlFormRepository forms,
                          PlatformTransactionManager transactions) {
        this.access = access;
        this.forms = forms;
        this.cache = new DrlFormCache(forms::load);
        this.transaction = new TransactionTemplate(transactions);
    }

    public Page list(long actor, int page, int size, String formCode, String keyword) {
        DrlAccess.requireManage(access, actor);
        return forms.list(page, size, formCode, keyword);
    }

    public Detail detail(long actor, long id) {
        DrlAccess.requireManage(access, actor);
        return cache.read(id);
    }

    public WriteResult save(long actor, Long baseId, UUID key, byte[] body) {
        DrlAccess.requireManage(access, actor);
        String payload = DrlFormPayload.normalize(body, baseId != null);
        byte[] fingerprint = fingerprint(baseId, payload);
        var command = new DrlFormRepository.Command(actor, baseId, key);
        try {
            return transaction.execute(status -> {
                forms.lock(command);
                var original = forms.receipt(command);
                // The receipt read can wait even though the command lock itself fails fast.
                DrlAccess.requireManage(access, actor);
                if (original.isPresent()) {
                    var saved = original.get();
                    if (!MessageDigest.isEqual(fingerprint, saved.fingerprint())) {
                        throw DrlProblem.keyReused();
                    }
                    return new WriteResult(saved.receipt(), true);
                }
                forms.validateReferences(payload);
                Receipt receipt = forms.create(baseId, payload);
                // The procedure may have waited for another writer to release the form code.
                DrlAccess.requireManage(access, actor);
                forms.audit(command, receipt);
                forms.record(command, fingerprint, receipt);
                return new WriteResult(receipt, false);
            });
        } catch (DataAccessException | TransactionException failure) {
            throw DrlProblem.rejectedWrite(failure);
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
