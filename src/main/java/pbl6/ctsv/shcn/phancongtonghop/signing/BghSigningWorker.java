package pbl6.ctsv.shcn.phancongtonghop.signing;

import java.time.*;
import java.util.*;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.LongConsumer;
import org.slf4j.*;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.*;
import pbl6.ctsv.auth.*;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.foundation.api.SigningIdentityPort;
import pbl6.ctsv.shared.ca.*;
import pbl6.ctsv.shared.ca.CaProviderDtos.*;
import pbl6.ctsv.shared.files.*;
import pbl6.ctsv.shcn.phancongtonghop.entity.DanhSachPhanCongTongHop;
import pbl6.ctsv.shcn.phancongtonghop.exception.PhanCongTongHopFailure;
import pbl6.ctsv.shcn.phancongtonghop.reference.PhanCongTongHopReferencePort;
import pbl6.ctsv.shcn.phancongtonghop.repository.PhanCongTongHopRepository;
import pbl6.ctsv.shcn.shared.signing.PhanCongSigningGateway;
import static pbl6.ctsv.shcn.phancongtonghop.exception.PhanCongTongHopFailure.*;
import static pbl6.ctsv.shcn.phancongtonghop.signing.BghSigningRepository.*;

/** Single-signer, durable BGH worker. No CA or private-storage network call runs under a SQL lock. */
public final class BghSigningWorker {
    private static final Logger LOG = LoggerFactory.getLogger(BghSigningWorker.class);
    private static final Set<String> RUNNABLE = Set.of("queued", "uploaded", "download", "storage",
            "upload_intent", "sign_intent");
    private static final Set<String> INTENTS = Set.of("upload_intent", "sign_intent");

    private record Context(DanhSachPhanCongTongHop root, RequestRow request, StepRow step, DocVersionRow doc) {
    }

    private final TransactionTemplate tx;
    private final AuthAccess auth;
    private final FoundationAccess identities;
    private final SigningIdentityPort signingIdentity;
    private final PhanCongTongHopReferencePort reference;
    private final PhanCongTongHopRepository roots;
    private final BghSigningRepository repo;
    private final PhanCongSigningGateway ca;
    private final ManagedFiles files;
    private final Clock clock;

    public BghSigningWorker(PlatformTransactionManager manager, AuthAccess auth, FoundationAccess identities, SigningIdentityPort signingIdentity,
            PhanCongTongHopReferencePort reference, PhanCongTongHopRepository roots, BghSigningRepository repo,
            PhanCongSigningGateway ca, ManagedFiles files, Clock clock) {
        this.tx = new TransactionTemplate(manager);
        this.auth = auth;
        this.identities = identities;
        this.signingIdentity = signingIdentity;
        this.reference = reference;
        this.roots = roots;
        this.repo = repo;
        this.ca = ca;
        this.files = files;
        this.clock = clock;
    }

    private Context loadContext(long request) {
        long id = repo.danhSachIdByRequest(request).orElseThrow(() -> conflict("SIGNING_NOT_READY"));
        var root = roots.lock(id).orElseThrow(() -> conflict("SIGNING_NOT_READY"));
        var req = repo.lockRequest(request);
        var step = repo.singleStep(request);
        var doc = repo.docVersion(req.versionId());
        var linked = roots.document(root).orElseThrow(() -> conflict("SIGNING_NOT_READY"));
        if (!"CHO_BGH_KY".equals(root.getTrangThai()) || linked.versionId() != doc.id()
                || !Objects.equals(linked.fileId(), doc.inputFileId()))
            throw conflict("SIGNING_NOT_READY");
        return new Context(root, req, step, doc);
    }

    private void verifyDispatchAuthorization(WorkRow work) {
        auth.requireAcceptedWorkAccess(work.principal(), work.principal().accountId());
        var actor = reference.quyen(identities.identify(work.principal(), false));
        var c = loadContext(work.requestId());
        if (!actor.sign() || !Objects.equals(c.step().userId(), actor.userId())
                || signingIdentity.lockForSigning(actor.userId(), work.principal().accountId())
                        .map(SigningIdentityPort.SigningIdentity::email)
                        .filter(email -> email.strip().equalsIgnoreCase(c.step().email())).isEmpty())
            throw new PhanCongTongHopFailure(403, "SIGNING_AUTHORIZATION_REVOKED");
        binding(work, c);
    }

    private static void binding(WorkRow work, Context c) {
        if (c.step().id() != work.stepId() || c.step().userId() == null || c.step().box() == null
                || c.doc().inputFileId() != work.inputFileId()
                || !Objects.equals(c.doc().inputHash(), work.inputHash()))
            throw conflict("SIGNING_NOT_READY");
    }

    private boolean live(WorkRow work) {
        return work.leaseUntil() != null && work.leaseUntil().toInstant().isAfter(clock.instant());
    }

    private static boolean same(WorkRow a, WorkRow b) {
        return b != null && a.id() == b.id() && Objects.equals(a.phase(), b.phase());
    }

    public boolean runRequest(long request) {
        if (TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("BGH worker owns its transactions");
        var pending = tx.execute(s -> repo.latestWork(request).orElse(null));
        if (pending == null || !RUNNABLE.contains(pending.phase()))
            return false;
        UUID lease = UUID.randomUUID();
        boolean claimed;
        try {
            claimed = Boolean.TRUE.equals(tx.execute(s -> {
                // HTTP commands lock Foundation authority before the business root. Keep the same order here.
                if (Set.of("queued", "uploaded").contains(pending.phase())
                        && repo.findReceipt(pending.id()).isEmpty())
                    verifyDispatchAuthorization(pending);
                var c = loadContext(request);
                var latest = repo.latestWork(request).orElse(null);
                if (!same(pending, latest) || live(latest)
                        || !Set.of("queued", "signing").contains(c.request().state()))
                    return false;
                boolean hasReceipt = repo.findReceipt(latest.id()).isPresent();
                if (!Set.of("queued", "uploaded").contains(latest.phase()) && !hasReceipt) {
                    repo.recordError(latest, latest.lease(), "unknown", "SIGNING_RESULT_UNKNOWN", true);
                    return false;
                }
                if (!repo.claim(latest, lease))
                    return false;
                repo.markSigningActive(request, latest.stepId());
                return true;
            }));
        } catch (AuthFailure | FoundationAccess.Failure | PhanCongTongHopFailure rejected) {
            if (rejected instanceof PhanCongTongHopFailure e && "SIGNING_LEASE_LOST".equals(e.code()))
                return false;
            tx.executeWithoutResult(s -> {
                var c = loadContext(request);
                var latest = repo.latestWork(request).orElse(null);
                if (same(pending, latest) && !live(latest)
                        && Set.of("queued", "uploaded").contains(latest.phase())
                        && Set.of("queued", "signing").contains(c.request().state()))
                    repo.recordError(latest, latest.lease(), "failed", "SIGNING_AUTHORIZATION_REVOKED", false);
            });
            return true;
        }
        if (!claimed)
            return false;
        String phase = pending.phase();
        try {
            var c = Objects.requireNonNull(tx.execute(s -> {
                var value = loadContext(request);
                repo.owned(pending.id(), lease, true);
                binding(pending, value);
                return value;
            }));
            if (files == null)
                throw FileProblem.unavailable();
            var input = files.read(pending.inputFileId());
            if (!pending.inputHash().equals(input.sha256())
                    || !pending.inputHash().equals(CaPdfPreflight.sha256(input.bytes())))
                throw new CaFailure("CA_INPUT_HASH_MISMATCH");
            var preflight = CaPdfPreflight.inspect(input.bytes(), c.step().box());
            Receipt receipt = tx.execute(s -> repo.findReceipt(pending.id()).orElse(null));
            if (receipt == null) {
                // The original download can be slow; recheck accepted authority immediately before CA06 as well.
                tx.executeWithoutResult(s -> {
                    verifyDispatchAuthorization(pending);
                    repo.owned(pending.id(), lease, true);
                });
                var certificates = ca.certificates(c.step().email());
                var active = certificates.items().stream()
                        .filter(cert -> "active".equals(cert.status()) && cert.valid() && cert.hasPrivateKey()
                                && cert.validFrom() != null && cert.validTo() != null
                                && !clock.instant().isBefore(cert.validFrom())
                                && clock.instant().isBefore(cert.validTo()))
                        .toList();
                if (active.size() != 1)
                    throw new CaFailure("CA_CERTIFICATE_SELECTION_REQUIRED");
                var cert = active.getFirst();
                var signer = CaSignerBinding.bind(c.step().email(), cert.user(), cert.id(), null, certificates,
                        new Templates(c.step().email(), List.of()), clock.instant());
                CaSignerBinding.requireConsent(new CaSignerBinding.Consent("SHCN-BGH-01:" + pending.operation(),
                        c.step().email(), cert.id(), pending.inputHash(), 1), signer, pending.inputHash(), 1);
                tx.executeWithoutResult(s -> {
                    verifyDispatchAuthorization(pending);
                    repo.owned(pending.id(), lease, true);
                    repo.recordCertificate(pending.stepId(), cert);
                });
                UUID external = c.request().externalId();
                if (external == null) {
                    transition(pending, lease, "upload_intent", true);
                    phase = "upload_intent";
                    var uploaded = ca.upload(preflight, c.doc().title(), c.request().categoryId());
                    if (uploaded.id() == null || !pending.inputHash().equals(uploaded.fileHash())
                            || !Objects.equals(uploaded.category(), c.request().categoryId()))
                        throw new CaFailure("CA_UPLOAD_MISMATCH", 201, true);
                    external = uploaded.id();
                    UUID captured = external;
                    tx.executeWithoutResult(s -> {
                        repo.lockRequest(request);
                        repo.recordUploaded(pending, lease, captured);
                    });
                    phase = "uploaded";
                }
                transition(pending, lease, "sign_intent", true);
                phase = "sign_intent";
                receipt = ca.sign(external, cert.id(), signer.email(), signer.name(), c.step().box());
                validateReceipt(receipt, external, signer, pending.inputHash());
                Receipt captured = receipt;
                tx.executeWithoutResult(s -> {
                    repo.lockRequest(request);
                    repo.recordReceipt(pending, lease, c.request().providerId(), captured);
                });
                phase = "download";
            }
            // A durable receipt can only enter download/storage. It never re-enters CA upload/sign.
            transition(pending, lease, "download", false);
            phase = "download";
            var committed = files.committed(pending.operation(), c.step().userId(), receipt.signedPdfHash());
            byte[] output = committed.isPresent() ? files.read(committed.get().id()).bytes()
                    : ca.download(receipt.document());
            transition(pending, lease, "storage", false);
            phase = "storage";
            verifyArtifact(input.bytes(), output, receipt);
            var stored = committed.orElseGet(() -> files.store(pending.operation(), c.step().userId(), output,
                    "phan-cong-tong-hop-" + c.root().getId() + "-da-ky.pdf"));
            if (!stored.ready() || !Objects.equals(stored.owner(), c.step().userId())
                    || !Objects.equals(stored.sha256(), receipt.signedPdfHash()))
                throw conflict("FILE_NOT_READY");
            tx.executeWithoutResult(s -> {
                repo.lockYear(c.root().getNamHoc());
                var fresh = loadContext(request);
                binding(pending, fresh);
                repo.owned(pending.id(), lease, true);
                repo.completeSigning(pending, lease, fresh.root().getId(), fresh.root().getNamHoc(),
                        stored.id(), stored.sha256());
                roots.audit(fresh.step().userId(), "SHCN_TONG_HOP_BGH_SIGN_COMPLETED", fresh.root().getId(),
                        null);
            });
            return true;
        } catch (RuntimeException failure) {
            String code = code(failure);
            if (!"SIGNING_LEASE_LOST".equals(code)) {
                boolean uncertain = INTENTS.contains(phase)
                        && (!(failure instanceof CaFailure cf) || cf.uncertain());
                String stopped = Set.of("download", "storage").contains(phase) ? phase : "failed";
                tx.executeWithoutResult(s -> {
                    repo.lockRequest(request);
                    repo.recordError(pending, lease, stopped, code, uncertain);
                });
            }
            LOG.warn("BGH signing request {} stopped at {} ({})", request, phase, code);
            return true;
        }
    }

    private static String code(RuntimeException e) {
        if (e instanceof CaFailure c)
            return c.code();
        if (e instanceof FileProblem)
            return e.getMessage();
        if (e instanceof AuthFailure || e instanceof FoundationAccess.Failure)
            return "SIGNING_AUTHORIZATION_REVOKED";
        if (e instanceof PhanCongTongHopFailure p)
            return p.status() == 403 ? "SIGNING_AUTHORIZATION_REVOKED" : p.code();
        return "SIGNING_INTERNAL_ERROR";
    }

    private void transition(WorkRow w, UUID lease, String phase, boolean dispatch) {
        tx.executeWithoutResult(s -> {
            if (dispatch)
                verifyDispatchAuthorization(w);
            repo.lockRequest(w.requestId());
            repo.updatePhase(w, lease, phase);
        });
    }

    private static void validateReceipt(Receipt receipt, UUID external, CaSignerBinding.Signer signer,
            String hash) {
        if (receipt == null || receipt.id() == null || receipt.signedAt() == null
                || receipt.signedPdfHash() == null || !receipt.signedPdfHash().matches("[0-9a-f]{64}")
                || !Objects.equals(receipt.document(), external)
                || !Objects.equals(receipt.certificate(), signer.certificate().id())
                || !Objects.equals(receipt.certificateSerial(), signer.certificate().serialNumber())
                || !signer.email().equals(receipt.signerEmail()) || !signer.name().equals(receipt.signerName())
                || !hash.equals(receipt.documentHash()) || !"valid".equals(receipt.status()))
            throw new CaFailure("CA_RECEIPT_MISMATCH", 201, true);
    }

    private static void verifyArtifact(byte[] input, byte[] output, Receipt receipt) {
        if (output == null || !CaPdfPreflight.sha256(input).equals(receipt.documentHash())
                || !CaPdfPreflight.sha256(output).equals(receipt.signedPdfHash()))
            throw new CaFailure("CA_SIGNED_HASH_MISMATCH");
        if (output.length > CaPdfPreflight.MAX_BYTES)
            throw new CaFailure("PDF_TOO_LARGE");
        if (output.length <= input.length || !Arrays.equals(input, Arrays.copyOf(output, input.length)))
            throw new CaFailure("CA_REVISION_MISMATCH");
        var before = CaPdfSignatureVerifier.verify(input);
        var after = CaPdfSignatureVerifier.verify(output);
        if (!before.signatures().isEmpty() && !before.cryptoVerified() || !after.cryptoVerified()
                || after.signatures().size() != before.signatures().size() + 1
                || !after.signatures().subList(0, before.signatures().size()).equals(before.signatures()))
            throw new CaFailure("CA_CRYPTO_NOT_VERIFIED");
    }

    public void tick(LongConsumer dispatch) {
        var due = tx.execute(s -> repo.dueRequests());
        if (due == null)
            return;
        for (long request : due)
            try {
                dispatch.accept(request);
            } catch (RejectedExecutionException full) {
                LOG.warn("BGH signing queue full; durable requests remain due");
                break;
            }
    }
}
