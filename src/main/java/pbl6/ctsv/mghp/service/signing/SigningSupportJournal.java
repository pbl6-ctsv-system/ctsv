package pbl6.ctsv.mghp.service.signing;

import java.time.Clock;
import java.util.Objects;
import java.util.UUID;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.mghp.dto.signing.SigningSpoolModels;
import pbl6.ctsv.mghp.entity.signing.SigningDocumentVersion;
import pbl6.ctsv.mghp.entity.signing.SigningRequest;
import pbl6.ctsv.mghp.entity.signing.SigningStep;
import pbl6.ctsv.mghp.repository.signing.SigningRepository;
import pbl6.ctsv.mghp.repository.signing.SigningRepository.Work;
import pbl6.ctsv.mghp.repository.signing.SigningSupportRepository;
import pbl6.ctsv.mghp.validator.signing.SigningFailurePolicy;
import pbl6.ctsv.shared.ca.CaFailure;
import pbl6.ctsv.shared.ca.CaProviderDtos;

import static pbl6.ctsv.mghp.repository.signing.SigningRepository.Work;

@Component
@ConditionalOnProperty(name = "ctsv.mghp.signing.enabled", havingValue = "true")
public class SigningSupportJournal {

    public final SigningResultSpool spool;

    public final SigningRepository signing;

    public final SigningSupportRepository support;

    public final AuthAccess auth;

    public final Clock clock;

    public final TransactionTemplate transactions;

    public SigningSupportJournal(SigningResultSpool spool, SigningRepository signing, SigningSupportRepository support,
            AuthAccess auth, Clock clock, PlatformTransactionManager manager) {
        this.spool = spool;
        this.signing = signing;
        this.support = support;
        this.auth = auth;
        this.clock = clock;
        transactions = new TransactionTemplate(manager);
    }

    public SigningResultSpool spool() {
        return spool;
    }

    public void requireCurrentCertificate(String email, UUID certificate) {
        if (support.replacementNotReady(email, certificate))
            throw new CaFailure("CA_CERTIFICATE_NOT_READY");
    }

    public SigningSpoolModels.Context context(Work w) {
        var previous = spool.read(w.operation());
        if (previous.isPresent())
            return previous.get().context();
        String name;
        try {
            name = auth.accountLabel(w.principal());
        }
        catch (RuntimeException e) {
            name = w.principal().accountId().toString();
        }
        String account = name;
        return transactions.execute(s -> {
            var q = signing.find(SigningRequest.class, w.request());
            var v = signing.find(SigningDocumentVersion.class, q.versionId);
            var step = signing.find(SigningStep.class, w.step());
            var link = signing.link(q.versionId);
            var b = signing.context(q.versionId);
            return new SigningSpoolModels.Context(w.operation(), w.id(), w.request(), w.step(), step.userId, step.role,
                    account, v.title, Objects.toString(b.get("roundName"), ""), v.revision, w.hash(), link.type,
                    Objects.toString(b.get("semesterName"), ""), w.principal().accountId().toString());
        });
    }

    public SigningSpoolModels.Entry capture(Work w, SigningSpoolModels.Context context, String phase,
            RuntimeException failure) {
        return capture(w, context, phase, failure, null);
    }

    public SigningSpoolModels.Entry capture(Work w, SigningSpoolModels.Context context, String phase,
            RuntimeException failure, CaProviderDtos.Receipt receipt) {
        var error = SigningFailurePolicy.classify(phase, failure);
        if (context == null)
            try {
                context = context(w);
            }
            catch (RuntimeException ignored) {
                context = new SigningSpoolModels.Context(w.operation(), w.id(), w.request(), w.step(), 0, "unknown",
                        w.principal().accountId().toString(), "Tài liệu của yêu cầu #" + w.request(), "", 0, w.hash());
            }
        try {
            spool.start(context);
            if (receipt != null)
                spool.receipt(w.operation(), receipt);
            return spool.failure(w.operation(), error);
        }
        catch (RuntimeException disk) {
            // SQL can still record the failure even when the local volume itself is
            // unavailable.
            return new SigningSpoolModels.Entry(context, receipt, w.operation() + ".pdf", 0, null, true, error,
                    UUID.randomUUID(), clock.instant(), null, clock.instant(), false, false, false);
        }
    }

    public void persist(SigningSpoolModels.Entry entry) {
        support.record(entry);
    }

    public void reported(SigningSpoolModels.Entry entry) {
        try {
            spool.reported(entry.context().operation(), entry.errorEvent());
        }
        catch (RuntimeException e) {
            warn("SIGNING_LOCAL_REPORT_MARK_PENDING");
        }
    }

    public void report(Work w, String phase, RuntimeException failure) {
        var e = capture(w, null, phase, failure);
        transactions.executeWithoutResult(s -> persist(e));
        reported(e);
    }

    public void replay() {
        for (var e : spool.list())
            try {
                if (e.hadError() && !e.reported()) {
                    transactions.executeWithoutResult(s -> {
                        signing.beginSqlScope();
                        signing.lock(e.context().request());
                        var w = signing.work(e.context().request());
                        if (w != null && w.id() == e.context().attempt() && !"completed".equals(w.phase()))
                            signing.error(w, null, "failed", e.error().code(), e.error().uncertain());
                        persist(e);
                    });
                    reported(e);
                }
                else if (!e.hadError()) {
                    boolean complete = Boolean.TRUE
                        .equals(transactions.execute(s -> support.completedAttempt(e.context().attempt())));
                    if (complete)
                        spool.completed(e.context().operation(), true);
                }
            }
            catch (RuntimeException failure) {
                warn("SIGNING_SUPPORT_REPLAY_PENDING");
            }
    }

    private static void warn(String code) {
        LoggerFactory.getLogger(SigningSupportJournal.class).warn("Signing support deferred ({})", code);
    }

}
