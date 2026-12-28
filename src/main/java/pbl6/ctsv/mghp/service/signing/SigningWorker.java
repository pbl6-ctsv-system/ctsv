package pbl6.ctsv.mghp.service.signing;

import java.time.Clock;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.auth.AuthFailure;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.mghp.HandlerException.AuthorizationFailure;
import pbl6.ctsv.mghp.HandlerException.IntakeProblem;
import pbl6.ctsv.mghp.dto.signing.SigningSpoolModels;
import pbl6.ctsv.mghp.entity.signing.SigningDocumentVersion;
import pbl6.ctsv.mghp.entity.signing.SigningRequest;
import pbl6.ctsv.mghp.entity.signing.SigningStep;
import pbl6.ctsv.mghp.repository.signing.SigningRepository;
import pbl6.ctsv.mghp.repository.signing.SigningRepository.Work;
import pbl6.ctsv.mghp.service.round.IntakeConfiguration;
import pbl6.ctsv.shared.ca.CaFailure;
import pbl6.ctsv.shared.ca.CaPdfPreflight;
import pbl6.ctsv.shared.ca.CaProviderDtos.Receipt;
import pbl6.ctsv.shared.ca.CaProviderDtos.Templates;
import pbl6.ctsv.shared.ca.CaSignerBinding;
import pbl6.ctsv.shared.files.ManagedFiles;

import static pbl6.ctsv.mghp.repository.signing.SigningRepository.Work;

@Service
@ConditionalOnProperty(name = "ctsv.mghp.signing.enabled", havingValue = "true")
public class SigningWorker {

    public final SigningRepository signingRepository;

    public final SigningAccess access;

    public final IntakeConfiguration config;

    public final SigningProvider ca;

    public final SigningSupportJournal journal;

    public final ManagedFiles files;

    public final SigningArtifacts artifacts;

    public final TransactionTemplate transactions;

    public final Clock clock;

    public SigningWorker(SigningRepository signingRepository, SigningAccess access, IntakeConfiguration config,
            SigningProvider ca, ManagedFiles files, SigningArtifacts artifacts, PlatformTransactionManager manager,
            Clock clock, SigningSupportJournal journal) {
        this.journal = journal;
        this.signingRepository = signingRepository;
        this.access = access;
        this.config = config;
        this.ca = ca;
        this.files = files;
        this.artifacts = artifacts;
        this.transactions = new TransactionTemplate(manager);
        this.clock = clock;
    }

    public record Context(SigningRequest request, SigningStep step, SigningDocumentVersion document) {
    }

    public Context context(Work work) {
        return new Context(signingRepository.find(SigningRequest.class, work.request()),
                signingRepository.find(SigningStep.class, work.step()),
                signingRepository.find(SigningDocumentVersion.class,
                        signingRepository.find(SigningRequest.class, work.request()).versionId));
    }

    public void scope(long request) {
        signingRepository.beginSqlScope();
        config.lockWrites();
        signingRepository.lock(request);
    }

    public void dispatchPermission(Work w) {
        var i = access.acceptedActor(w.principal());
        var c = context(w);
        if (i.userId() != c.step.userId)
            throw new IntakeProblem(403, "FORBIDDEN", "request");
        access.require(i.userId(), c.step.role);
        if (c.step.email == null || !c.step.email.equals(signingRepository.signerEmail(i.userId()))
                || !signingRepository.authorized(c.step) || !"current".equals(signingRepository.link(c.document.id).state)
                || !signingRepository.minutesCompleted(signingRepository.link(c.document.id))
                || signingRepository.input(c.request) != w.input()
                || !files.describe(w.input()).sha256().equals(w.hash()))
            throw IntakeProblem.conflict("SIGNING_NOT_READY");
    }

    public boolean runRequest(long request) {
        Work pending = signingRepository.work(request);
        if (pending == null || !Set.of("queued", "uploaded", "download", "storage", "upload_intent", "sign_intent")
            .contains(pending.phase()))
            return false;
        // The local error journal is durable even if the SQL error transaction was
        // unavailable.
        // It is a stop fence, never an instruction to resume network operations.
        if (journal.spool().read(pending.operation()).map(SigningSpoolModels.Entry::hadError).orElse(false))
            return false;
        UUID lease = UUID.randomUUID();
        Boolean claimed;
        boolean[] interrupted = { false };
        try {
            claimed = transactions.execute(s -> {
                // Recovering an already signed receipt persists facts; revocation must
                // not discard that PDF.
                boolean recovery = signingRepository.receipt(pending.id()) != null;
                if (!recovery && !Set.of("upload_intent", "sign_intent").contains(pending.phase()))
                    dispatchPermission(pending);
                scope(request);
                var latest = signingRepository.work(request);
                if (latest == null || latest.id() != pending.id() || !Objects.equals(latest.phase(), pending.phase())
                        || latest.leaseUntil() != null && latest.leaseUntil().toInstant().isAfter(clock.instant()))
                    return false;
                if (Set.of("upload_intent", "sign_intent").contains(latest.phase())) {
                    signingRepository.error(latest, latest.lease(), "unknown", "SIGNING_RESULT_UNKNOWN", true);
                    interrupted[0] = true;
                    return false;
                }
                if (!signingRepository.claim(latest, lease))
                    return false;
                var q = signingRepository.find(SigningRequest.class, request);
                q.state = "signing";
                signingRepository.refresh(q);
                return true;
            });
        }
        catch (AuthorizationFailure | FoundationAccess.Failure | AuthFailure | IntakeProblem rejected) {
            transactions.executeWithoutResult(s -> {
                scope(request);
                var w = signingRepository.work(request);
                if (w != null && w.id() == pending.id() && Set.of("queued", "uploaded").contains(w.phase())
                        && (w.leaseUntil() == null || !w.leaseUntil().toInstant().isAfter(clock.instant())))
                    signingRepository.error(w, null, "failed", "SIGNING_AUTHORIZATION_REVOKED", false);
            });
            journal.report(pending, "queued", new CaFailure("SIGNING_AUTHORIZATION_REVOKED"));
            return true;
        }
        if (!Boolean.TRUE.equals(claimed)) {
            if (interrupted[0])
                journal.report(pending, pending.phase(), new CaFailure("SIGNING_RESULT_UNKNOWN", 0, true));
            return false;
        }
        String phase = pending.phase();
        SigningSpoolModels.Context evidence = null;
        Receipt received = null;
        try {
            Context c = transactions.execute(s -> context(pending));
            var box = new CaPdfPreflight.Box(c.step.page, c.step.x.doubleValue(), c.step.y.doubleValue(),
                    c.step.width.doubleValue(), c.step.height.doubleValue());
            evidence = journal.context(pending);
            journal.spool().start(evidence);
            var input = files.read(pending.input());
            if (!input.sha256().equals(pending.hash()))
                throw new CaFailure("CA_INPUT_HASH_MISMATCH");
            Receipt receipt = signingRepository.receipt(pending.id());
            received = receipt;
            UUID external = c.request.externalId;
            if (receipt == null
                    && journal.spool().read(pending.operation()).map(e -> e.receipt() != null).orElse(false))
                throw new CaFailure("CA_RECEIPT_REQUIRES_MANUAL_LINK", 0, true);
            if (receipt == null) {
                phase = "certificate";
                var certificates = ca.certificates(c.step.email);
                var active = certificates.items()
                    .stream()
                    .filter(cert -> "active".equals(cert.status()) && cert.valid() && cert.hasPrivateKey()
                            && cert.validFrom() != null && cert.validTo() != null
                            && !clock.instant().isBefore(cert.validFrom()) && clock.instant().isBefore(cert.validTo()))
                    .toList();
                if (active.size() != 1)
                    throw new CaFailure("CA_CERTIFICATE_SELECTION_REQUIRED");
                var cert = active.getFirst();
                var signer = CaSignerBinding.bind(c.step.email, cert.user(), cert.id(), null, certificates,
                        new Templates(c.step.email, List.of()), clock.instant());
                CaSignerBinding.requireConsent(
                        new CaSignerBinding.Consent("CTSV confirmed operation " + pending.operation(), c.step.email,
                                cert.id(), pending.hash(), c.step.order),
                        signer, pending.hash(), c.step.order);
                transactions.executeWithoutResult(s -> {
                    dispatchPermission(pending);
                    scope(request);
                    signingRepository.owned(pending.id(), lease, true);
                    for (var other : signingRepository.steps(request))
                        if (!other.id.equals(c.step.id) && other.certificate != null
                                && (other.certificate.equals(cert.id()) || Objects.equals(other.caUser, cert.user())
                                        || Objects.equals(other.serial, cert.serialNumber())))
                            throw new CaFailure("CA_SIGNERS_NOT_DISTINCT");
                    journal.requireCurrentCertificate(c.step.email, cert.id());
                    signingRepository.certificate(signingRepository.find(SigningStep.class, pending.step()), cert);
                });
                boolean upload = external == null;
                if (!upload) {
                    try {
                        if (!CaPdfPreflight.sha256(ca.download(external)).equals(pending.hash()))
                            throw new CaFailure("CA_INPUT_HASH_MISMATCH");
                    }
                    catch (CaFailure e) {
                        if (e.httpStatus() == 404 && c.step.order > 1)
                            upload = true;
                        else
                            throw e;
                    }
                }
                if (upload) {
                    phase = "upload_intent";
                    setPhase(pending, lease, phase, true);
                    var uploaded = ca.upload(CaPdfPreflight.inspect(input.bytes(), box), c.document.title,
                            c.request.category);
                    if (!uploaded.fileHash().equals(pending.hash())
                            || !Objects.equals(uploaded.category(), c.request.category))
                        throw new CaFailure("CA_UPLOAD_MISMATCH", 201, true);
                    external = uploaded.id();
                    UUID id = external;
                    transactions.executeWithoutResult(s -> {
                        scope(request);
                        signingRepository.uploaded(pending, lease, id);
                    });
                }
                phase = "sign_intent";
                setPhase(pending, lease, phase, true);
                receipt = ca.sign(external, cert.id(), signer.email(), signer.name(), box);
                received = receipt;
                if (!Objects.equals(receipt.document(), external) || !Objects.equals(receipt.certificate(), cert.id())
                        || !Objects.equals(receipt.certificateSerial(), cert.serialNumber())
                        || !signer.email().equals(receipt.signerEmail()) || !signer.name().equals(receipt.signerName())
                        || !pending.hash().equals(receipt.documentHash()) || !"valid".equals(receipt.status()))
                    throw new CaFailure("CA_RECEIPT_MISMATCH", 201, true);
                journal.spool().receipt(pending.operation(), receipt);
                Receipt captured = receipt;
                transactions.executeWithoutResult(s -> {
                    scope(request);
                    signingRepository.receipt(pending, lease, captured);
                });
            }
            phase = "download";
            setPhase(pending, lease, phase, false);
            var committed = files.committed(pending.operation(), c.step.userId, receipt.signedPdfHash());
            byte[] output;
            var local = journal.spool().pdf(pending.operation());
            if (local.isPresent())
                output = local.get();
            else
                output = committed.isPresent() ? files.read(committed.get().id()).bytes()
                        : ca.download(receipt.document());
            journal.spool().receipt(pending.operation(), receipt);
            journal.spool().pdf(pending.operation(), output);
            phase = "storage";
            setPhase(pending, lease, phase, false);
            String verifiedHash = receipt.signedPdfHash();
            var file = artifacts.store(pending.operation(), c.step.userId, input.bytes(), output, receipt,
                    c.document.title + " — sau người ký " + c.step.order + ".pdf",
                    () -> journal.spool().verified(pending.operation(), verifiedHash));
            phase = "database";
            transactions.executeWithoutResult(s -> {
                scope(request);
                if (!files.describe(file.id()).ready())
                    throw IntakeProblem.conflict("FILE_NOT_READY");
                signingRepository.completed(pending, lease, file.id(), c.step.userId);
            });
            try {
                journal.spool().completed(pending.operation(), true);
            }
            catch (RuntimeException cleanup) {
                LoggerFactory.getLogger(SigningWorker.class)
                    .warn("Signing local cleanup deferred for {}", pending.operation());
            }
            return true;
        }
        catch (RuntimeException failure) {
            boolean intent = Set.of("upload_intent", "sign_intent").contains(phase);
            boolean uncertain = intent && (!(failure instanceof CaFailure caFailure) || caFailure.uncertain());
            var entry = journal.capture(pending, evidence, phase, failure, received);
            String safe = entry.error().code();
            // A technical failure waits for Admin. A receipt remains success evidence,
            // never a new POST.
            transactions.executeWithoutResult(s -> {
                scope(request);
                signingRepository.error(pending, lease, "failed", safe, uncertain);
                journal.persist(entry);
            });
            journal.reported(entry);
            LoggerFactory.getLogger(SigningWorker.class)
                .warn("Signing operation {} stopped at {} ({})", pending.operation(), phase, safe);
            return true;
        }
    }

    private void setPhase(Work w, UUID lease, String phase, boolean dispatch) {
        transactions.executeWithoutResult(s -> {
            if (dispatch)
                dispatchPermission(w);
            scope(w.request());
            signingRepository.phase(w, lease, phase);
        });
    }

    public void tick() {
        for (long id : signingRepository.due())
            try {
                runRequest(id);
            }
            catch (RuntimeException e) {
                LoggerFactory.getLogger(SigningWorker.class)
                    .warn("Signing job deferred ({})", e.getClass().getSimpleName());
            }
    }

}
