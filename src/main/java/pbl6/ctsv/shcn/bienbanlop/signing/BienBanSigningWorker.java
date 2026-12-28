package pbl6.ctsv.shcn.bienbanlop.signing;

import java.time.*;
import java.util.*;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.LongConsumer;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.*;
import pbl6.ctsv.auth.*;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.foundation.api.SigningIdentityPort;
import pbl6.ctsv.shared.ca.*;
import pbl6.ctsv.shared.ca.CaProviderDtos.*;
import pbl6.ctsv.shared.files.*;
import pbl6.ctsv.shcn.bienbanlop.dto.BienBanLopDtos.Context;
import pbl6.ctsv.shcn.bienbanlop.entity.BienBanLop;
import pbl6.ctsv.shcn.bienbanlop.exception.BienBanLopFailure;
import pbl6.ctsv.shcn.bienbanlop.repository.BienBanLopRepository;
import pbl6.ctsv.shcn.phathanh.repository.ShcnNotificationWriter;
import pbl6.ctsv.shcn.shared.signing.PhanCongSigningGateway;
import pbl6.ctsv.shcn.xemlich.repository.XemLichRepository;
import static pbl6.ctsv.shcn.bienbanlop.signing.BienBanSigningRepository.*;

/** One consent, one step. All provider/storage I/O is outside SQL TX; uncertain POSTs are never replayed. */
public final class BienBanSigningWorker {
    private static final Set<String> RUNNABLE = Set.of("queued", "uploaded", "download", "storage",
            "upload_intent", "sign_intent", "reconcile");
    private static final Set<String> INTENTS = Set.of("upload_intent", "sign_intent");

    private record Loaded(BienBanLop root, Context context, RequestRow request, StepRow step,
            DocVersionRow doc) {
    }

    private final TransactionTemplate tx;
    private final AuthAccess auth;
    private final FoundationAccess identities;
    private final SigningIdentityPort signingIdentity;
    private final BienBanSigningAccess access;
    private final BienBanLopRepository minutes;
    private final XemLichRepository participants;
    private final BienBanSigningRepository repo;
    private final PhanCongSigningGateway ca;
    private final ManagedFiles files;
    private final ShcnNotificationWriter notifications;
    private final Clock clock;

    public BienBanSigningWorker(PlatformTransactionManager manager, AuthAccess auth,
            FoundationAccess identities, SigningIdentityPort signingIdentity, BienBanSigningAccess access, BienBanLopRepository minutes,
            XemLichRepository participants, BienBanSigningRepository repo, PhanCongSigningGateway ca,
            ManagedFiles files, ShcnNotificationWriter notifications, Clock clock) {
        tx = new TransactionTemplate(manager);
        this.auth = auth;
        this.identities = identities;
        this.signingIdentity = signingIdentity;
        this.access = access;
        this.minutes = minutes;
        this.participants = participants;
        this.repo = repo;
        this.ca = ca;
        this.files = files;
        this.notifications = notifications;
        this.clock = clock;
    }

    private static BienBanLopFailure conflict(String code) {
        return new BienBanLopFailure(409, code);
    }

    private Loaded load(long request) {
        var link = repo.linkByRequest(request).orElseThrow(() -> conflict("SIGNING_NOT_READY"));
        var context = minutes.context(participants.source(), link.schedule(), true);
        var root = minutes.find(link.schedule(), true);
        if (context == null || root == null || !root.getId().equals(link.minutes())
                || !"DA_PHAT_HANH".equals(context.trangThaiDot()))
            throw conflict("SIGNING_NOT_READY");
        var q = repo.lockRequest(request);
        var work = repo.latestWork(request).orElseThrow(() -> conflict("SIGNING_NOT_READY"));
        var step = repo.steps(request).stream().filter(s -> s.id() == work.stepId()).findFirst()
                .orElseThrow(() -> conflict("SIGNING_NOT_READY"));
        if (!(step.order() == 1 ? "CHO_LOP_TRUONG_KY" : "CHO_GVCN_KY").equals(root.getTrangThai()))
            throw conflict("SIGNING_NOT_READY");
        var doc = repo.docVersion(q.versionId());
        if (repo.latestDocument(link.minutes()).map(DocVersionRow::id).orElse(-1L) != doc.id())
            throw conflict("SIGNING_NOT_READY");
        return new Loaded(root, context, q, step, doc);
    }

    private void binding(WorkRow w, Loaded c) {
        long expected = c.step().order() == 1 ? c.doc().inputFileId()
                : repo.output(w.requestId(), 1).orElseThrow(() -> conflict("SIGNING_NOT_READY"));
        if (c.step().id() != w.stepId() || c.step().userId() == null || c.step().box() == null
                || expected != w.inputFileId()
                || c.step().order() == 1 && !Objects.equals(c.doc().inputHash(), w.inputHash()))
            throw conflict("SIGNING_NOT_READY");
        if (c.step().order() == 2
                && BienBanSigningPdf.overlap(repo.step(w.requestId(), 1).box(), c.step().box()))
            throw new CaFailure("CA_GEOMETRY_OVERLAP");
    }

    private void authorize(WorkRow w) {
        auth.requireAcceptedWorkAccess(w.principal(), w.principal().accountId());
        var who = identities.identify(w.principal(), false);
        var c = load(w.requestId());
        var actor = access.actor(who, c.context());
        access.require(actor, c.step().order());
        if (!Objects.equals(c.step().userId(), actor.userId())
                || signingIdentity.lockForSigning(actor.userId(), w.principal().accountId())
                        .map(SigningIdentityPort.SigningIdentity::email)
                        .filter(email -> email.strip().equalsIgnoreCase(c.step().email())).isEmpty())
            throw new BienBanLopFailure(403, "SIGNING_AUTHORIZATION_REVOKED");
        binding(w, c);
    }

    private boolean live(WorkRow w) {
        return w.leaseUntil() != null && w.leaseUntil().toInstant().isAfter(clock.instant());
    }

    private static boolean same(WorkRow a, WorkRow b) {
        return b != null && a.id() == b.id() && a.phase().equals(b.phase());
    }

    public boolean runRequest(long request) {
        if (TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("Worker owns its SQL transactions");
        var pending = tx.execute(s -> repo.latestWork(request).orElse(null));
        if (pending == null || !RUNNABLE.contains(pending.phase()))
            return false;
        UUID lease = UUID.randomUUID();
        boolean claimed;
        try {
            claimed = Boolean.TRUE.equals(tx.execute(s -> {
                if (Set.of("queued", "uploaded").contains(pending.phase())
                        && repo.findReceipt(pending.id()).isEmpty())
                    authorize(pending);
                var c = load(request);
                var latest = repo.latestWork(request).orElse(null);
                if (!same(pending, latest) || live(latest)
                        || !Set.of("queued", "signing").contains(c.request().state()))
                    return false;
                if (!Set.of("queued", "uploaded").contains(latest.phase())
                        && repo.findReceipt(latest.id()).isEmpty() && !"reconcile".equals(latest.phase())) {
                    repo.recordError(latest, latest.lease(), "unknown", "SIGNING_RESULT_UNKNOWN", true);
                    return false;
                }
                if (!repo.claim(latest, lease))
                    return false;
                repo.markSigningActive(request, latest.stepId());
                return true;
            }));
        } catch (AuthFailure | FoundationAccess.Failure | BienBanLopFailure rejected) {
            if (rejected instanceof BienBanLopFailure f && "SIGNING_LEASE_LOST".equals(f.code()))
                return false;
            tx.executeWithoutResult(s -> {
                var link = repo.linkByRequest(request).orElse(null);
                if (link == null)
                    return;
                minutes.context(participants.source(), link.schedule(), true);
                minutes.find(link.schedule(), true);
                var latest = repo.latestWork(request).orElse(null);
                if (same(pending, latest) && !live(latest)
                        && Set.of("queued", "uploaded").contains(latest.phase())
                        && Set.of("queued", "signing").contains(repo.lockRequest(request).state()))
                    repo.recordError(latest, latest.lease(), "failed", "SIGNING_AUTHORIZATION_REVOKED", false);
            });
            return true;
        }
        if (!claimed)
            return false;
        String phase = pending.phase();
        try {
            var c = Objects.requireNonNull(tx.execute(s -> {
                var value = load(request);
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
            if (preflight.existingSignatures() != c.step().order() - 1)
                throw new CaFailure("CA_SOURCE_SIGNATURE_INVALID");
            if (c.step().order() == 2 && !CaPdfSignatureVerifier.verify(input.bytes()).cryptoVerified())
                throw new CaFailure("CA_SOURCE_SIGNATURE_INVALID");
            var receipt = tx.execute(s -> repo.findReceipt(pending.id()).orElse(null));
            if (receipt == null && "reconcile".equals(phase)) {
                if (c.request().externalId() == null)
                    throw new CaFailure("CA_RECONCILIATION_REQUIRED", 0, true);
                var recovered = ca.recover(c.request().externalId());
                if (recovered.signatures().size() != c.step().order()
                        || !Objects.equals(recovered.document(), c.request().externalId())
                        || !List.of(c.doc().inputHash(), pending.inputHash(), recovered.signedHash())
                                .contains(recovered.fileHash()))
                    throw new CaFailure("CA_RECONCILIATION_REQUIRED", 0, true);
                var summary = recovered.signatures().get(c.step().order() - 1);
                if (summary.page() != c.step().box().page() || summary.serial() != null
                        && !summary.serial().isBlank() && !summary.serial().equals(c.step().serial()))
                    throw new CaFailure("CA_RECEIPT_MISMATCH", 200, true);
                receipt = new Receipt(summary.id(), recovered.document(), c.step().certificate(),
                        c.step().serial(), summary.email(), summary.name(), pending.inputHash(),
                        recovered.signedHash(), summary.signedAt(), summary.status());
                validate(receipt, c.request().externalId(), c.step().certificate(), c.step().serial(),
                        c.step().email(), c.step().name(), pending.inputHash());
                var captured = receipt;
                tx.executeWithoutResult(s -> {
                    load(request);
                    repo.recordRecoveredReceipt(pending, lease, c.request().providerId(), captured);
                });
                phase = "download";
            }
            if (receipt == null) {
                tx.executeWithoutResult(s -> {
                    authorize(pending);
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
                if (c.step().order() == 2) {
                    var first = tx.execute(s -> {
                        load(request);
                        return repo.step(request, 1);
                    });
                    var previous = new Certificate(first.certificate(), first.caUser(), first.name(),
                            first.serial(), "active", null, null, true, true);
                    CaSignerBinding.requireDistinct(List.of(
                            new CaSignerBinding.Signer(first.email(), first.name(), previous, null), signer));
                }
                CaSignerBinding.requireConsent(
                        new CaSignerBinding.Consent("SHCN-BB-02:" + pending.operation(), c.step().email(),
                                cert.id(), pending.inputHash(), c.step().order()),
                        signer, pending.inputHash(), c.step().order());
                tx.executeWithoutResult(s -> {
                    authorize(pending);
                    repo.owned(pending.id(), lease, true);
                    repo.recordCertificate(pending.stepId(), cert);
                });
                UUID external = c.request().externalId();
                if (external == null) {
                    if (c.step().order() != 1)
                        throw new CaFailure("CA_DOCUMENT_MISSING");
                    transition(pending, lease, "upload_intent", true);
                    phase = "upload_intent";
                    var upload = ca.upload(preflight, providerTitle(c.doc().title()), c.request().categoryId());
                    if (upload.id() == null || !pending.inputHash().equals(upload.fileHash())
                            || !Objects.equals(upload.category(), c.request().categoryId()))
                        throw new CaFailure("CA_UPLOAD_MISMATCH", 201, true);
                    external = upload.id();
                    UUID captured = external;
                    tx.executeWithoutResult(s -> {
                        load(request);
                        repo.recordUploaded(pending, lease, captured);
                    });
                    phase = "uploaded";
                }
                transition(pending, lease, "sign_intent", true);
                phase = "sign_intent";
                receipt = ca.sign(external, cert.id(), signer.email(), signer.name(), c.step().box());
                validate(receipt, external, cert.id(), cert.serialNumber(), signer.email(), signer.name(),
                        pending.inputHash());
                var captured = receipt;
                tx.executeWithoutResult(s -> {
                    load(request);
                    repo.recordReceipt(pending, lease, c.request().providerId(), captured);
                });
                phase = "download";
            }
            // An existing receipt must be correlated again, but never enters sign/upload dispatch.
            var recorded = Objects.requireNonNull(tx.execute(s -> {
                var value = load(request);
                binding(pending, value);
                return value;
            }));
            validate(receipt, recorded.request().externalId(), recorded.step().certificate(),
                    recorded.step().serial(), recorded.step().email(), recorded.step().name(),
                    pending.inputHash());
            transition(pending, lease, "download", false);
            phase = "download";
            var committed = files.committed(pending.operation(), c.step().userId(), receipt.signedPdfHash());
            byte[] output = committed.isPresent() ? files.read(committed.get().id()).bytes()
                    : ca.download(receipt.document());
            transition(pending, lease, "storage", false);
            phase = "storage";
            BienBanSigningPdf.verify(input.bytes(), output, receipt.signedPdfHash(), c.step().order());
            String signedHash = receipt.signedPdfHash();
            var stored = committed.orElseGet(() -> files.store(pending.operation(), c.step().userId(), output,
                    "bien-ban-lop-" + c.root().getId() + "-buoc-" + c.step().order() + ".pdf"));
            if (!stored.ready() || !Objects.equals(stored.owner(), c.step().userId())
                    || !signedHash.equals(stored.sha256()))
                throw conflict("FILE_NOT_READY");
            tx.executeWithoutResult(s -> {
                var fresh = load(request);
                binding(pending, fresh);
                repo.owned(pending.id(), lease, true);
                repo.completeSigning(pending, lease, fresh.root().getId(), fresh.step().order(), stored.id(),
                        stored.sha256(), fresh.context().maGiaoVien());
                if (fresh.step().order() == 1)
                    notifications.remindTeacher(fresh.root().getId(), fresh.step().userId(),
                            repo.step(request, 2).userId(), fresh.context().maLop(), OffsetDateTime.now(clock));
            });
            return true;
        } catch (RuntimeException failure) {
            String code = code(failure);
            if (!"SIGNING_LEASE_LOST".equals(code)) {
                boolean uncertain = "reconcile".equals(phase)
                        || INTENTS.contains(phase) && (!(failure instanceof CaFailure cf) || cf.uncertain());
                String stopped = Set.of("download", "storage").contains(phase) ? phase : "failed";
                tx.executeWithoutResult(s -> {
                    var link = repo.linkByRequest(request).orElseThrow();
                    minutes.context(participants.source(), link.schedule(), true);
                    minutes.find(link.schedule(), true);
                    repo.lockRequest(request);
                    if (failure instanceof CaFailure cf && cf.document() != null)
                        repo.recordUploaded(pending, lease, cf.document());
                    repo.recordError(pending, lease, stopped, code, uncertain);
                });
            }
            org.slf4j.LoggerFactory.getLogger(getClass()).warn("Class signing request {} stopped at {} ({})",
                    request, phase, code);
            return true;
        }
    }

    private void transition(WorkRow w, UUID lease, String phase, boolean dispatch) {
        tx.executeWithoutResult(s -> {
            if (dispatch)
                authorize(w);
            else
                load(w.requestId());
            repo.updatePhase(w, lease, phase);
        });
    }

    private static String providerTitle(String title) {
        String value = Objects.toString(title, "Biên bản SHCN").replaceAll("[\\p{Cntrl}]", " ").strip();
        if (value.isEmpty())
            value = "Biên bản SHCN";
        if (value.length() > 200) {
            int end = Character.isHighSurrogate(value.charAt(199)) ? 199 : 200;
            value = value.substring(0, end);
        }
        return value;
    }

    private static void validate(Receipt r, UUID external, UUID certificate, String serial, String email,
            String name, String hash) {
        if (r == null || r.id() == null || r.signedAt() == null || !Objects.equals(r.document(), external)
                || !Objects.equals(r.certificate(), certificate)
                || !Objects.equals(r.certificateSerial(), serial) || !Objects.equals(r.signerEmail(), email)
                || !Objects.equals(r.signerName(), name) || !hash.equals(r.documentHash())
                || r.signedPdfHash() == null || !r.signedPdfHash().matches("[0-9a-f]{64}")
                || !"valid".equals(r.status()))
            throw new CaFailure("CA_RECEIPT_MISMATCH", 201, true);
    }

    private static String code(RuntimeException e) {
        if (e instanceof CaFailure f)
            return f.code();
        if (e instanceof BienBanLopFailure f)
            return f.status() == 403 ? "SIGNING_AUTHORIZATION_REVOKED" : f.code();
        if (e instanceof AuthFailure || e instanceof FoundationAccess.Failure)
            return "SIGNING_AUTHORIZATION_REVOKED";
        if (e instanceof FileProblem)
            return "FILE_NOT_READY";
        return "SIGNING_INTERNAL_ERROR";
    }

    public void tick(LongConsumer dispatch) {
        var due = tx.execute(s -> repo.dueRequests());
        if (due == null)
            return;
        for (long request : due)
            try {
                dispatch.accept(request);
            } catch (RejectedExecutionException e) {
                break;
            }
    }
}
