package pbl6.ctsv.drl.service.signing;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.drl.dto.DrlWire;
import pbl6.ctsv.drl.dto.signing.DrlReconciliationResponse.*;
import pbl6.ctsv.drl.dto.signing.DrlSigningResponse.SignResult;
import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.drl.repository.DrlSqlSupport;
import pbl6.ctsv.drl.repository.classroom.DrlClassRepository;
import pbl6.ctsv.drl.repository.dossier.DrlDossierRepository;
import pbl6.ctsv.drl.repository.signing.DrlReconciliationLedger.*;
import pbl6.ctsv.drl.repository.signing.DrlReconciliationLedger;
import pbl6.ctsv.drl.repository.signing.DrlReconciliationQueue.Directory;
import pbl6.ctsv.drl.repository.signing.DrlReconciliationQueue.Row;
import pbl6.ctsv.drl.repository.signing.DrlReconciliationQueue.Scope;
import pbl6.ctsv.drl.repository.signing.DrlReconciliationQueue;
import pbl6.ctsv.drl.repository.signing.DrlSigningCompanion;
import pbl6.ctsv.drl.repository.signing.DrlSigningFlowRepository.Step;
import pbl6.ctsv.drl.repository.signing.DrlSigningFlowRepository;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.StudentReferenceSource;
import pbl6.ctsv.shared.ca.CaFailure;
import pbl6.ctsv.shared.ca.CaPdfPreflight;
import pbl6.ctsv.shared.files.FileProblem;
import pbl6.ctsv.shared.files.ManagedFiles;

import static pbl6.ctsv.foundation.api.FoundationAuthzPort.SubsystemCode.DRL;

public final class DrlReconciliationService {
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final DrlClassRepository classes;
    private final DrlDossierRepository dossiers;
    private final FoundationAuthzPort authz;
    private final ManagedFiles files;
    private final DrlSigningPort provider;
    private final ObjectMapper mapper;
    private final DrlReconciliationQueue queue;
    private final DrlReconciliationLedger ledger;
    private final DrlSigningFlowRepository flow;
    private final Clock clock;
    private final StudentReferenceSource source;

    public DrlReconciliationService(JdbcTemplate jdbc, PlatformTransactionManager manager, DrlClassRepository classes,
            DrlDossierRepository dossiers, FoundationAuthzPort authz, ManagedFiles files, DrlSigningPort provider,
            ObjectMapper mapper, Clock clock, StudentReferenceSource source) {
        this.source = source;
        this.jdbc = jdbc;
        this.tx = new TransactionTemplate(manager);
        this.classes = classes;
        this.dossiers = dossiers;
        this.authz = authz;
        this.files = files;
        this.provider = provider;
        this.mapper = mapper;
        this.clock = clock;
        this.queue = new DrlReconciliationQueue(jdbc);
        this.ledger = new DrlReconciliationLedger(jdbc);
        this.flow = new DrlSigningFlowRepository(jdbc);
    }

    public int interruptedCount() {
        return queue.interruptedCount();
    }

    /** Offline takeover only, after verifying the previous instance has stopped. Never sends a POST. */
    public void resumeAfterConfirmedStop(long attemptId) {
        tx.executeWithoutResult(status -> {
            var step = flow.load(attemptId);
            var claim = ledger.unfinished(attemptId);
            if (claim.isPresent()) {
                ledger.release(claim.get());
            } else if ("IN_PROGRESS".equals(step.state())) {
                if ("CHECK".equals(step.phase())) flow.failed(step, 503, "DEPENDENCY_UNAVAILABLE");
                else flow.pending(step, false);
            } else if ("PENDING_SAVE".equals(step.state())) {
                flow.exposeInterruptedSave(step);
            }
        });
    }

    private void authorize(UserIdentity actor) {
        var permission = authz.checkManagement(actor.userId(), DRL, "drl.signing.reconcile");
        if (!permission.allowed()) throw DrlProblem.forbidden(permission);
    }

    public Queue list(UserIdentity actor, int page, int size, Filter filter) {
        authorize(actor);
        return tx.execute(status -> {
            var scopes = queue.scopes();
            return queue.list(page, size, filter, scopes, directory(scopes));
        });
    }

    private Directory directory(List<Scope> scopes) {
        return new Directory(source.classIdentities(scopes.stream().map(Scope::classId).collect(Collectors.toSet())),
                source.unitIdentities(scopes.stream().map(Scope::unitId).collect(Collectors.toSet())));
    }

    public View get(UserIdentity actor, long attemptId) {
        authorize(actor);
        var row = queue.find(attemptId).filter(Row::available).orElseThrow(DrlProblem::notFound);
        var observed = inspect(attemptId, row);
        return tx.execute(status -> view(actor, row, observed));
    }

    private record Observation(String reference, String history, boolean notExecuted) {}

    private Observation inspect(long attemptId, Row row) {
        if (!provider.enabled() || "SAVE".equals(row.row().phase())) return null;
        requireOutsideTransaction();
        var step = flow.load(attemptId);
        if (!Arrays.equals(step.fence(), row.fence())) throw DrlProblem.staleIfMatch();
        var proof = provider.evidence(step.request());
        if (proof != null) return new Observation(proof.reference(), null, proof.confirmedBy() != null);
        String history = "SIGN".equals(step.phase()) ? provider.recoveryStatus(step.request()) : null;
        return new Observation(null, history, false);
    }

    private View view(UserIdentity actor, Row row, Observation observed) {
        var r = row.row();
        String reference = observed == null ? null : observed.reference();
        String history = observed == null ? null : observed.history();
        List<String> actions = List.of();
        if (provider.enabled()) {
            if ("SAVE".equals(r.phase())) {
                actions = List.of("retrySave");
            } else if (reference != null) {
                String action = observed.notExecuted() ? "confirmNotExecuted" : switch (r.phase()) {
                    case "UPLOAD" -> "recordUploadedDocument";
                    case "SIGN" -> "acceptSigningReceipt";
                    default -> throw DrlSignedOutput.integrity();
                };
                actions = List.of(action);
            }
        }
        var detail = new AttemptDetail(r.attemptId(), r.phase(), r.state(), r.startedAt(), r.updatedAt(), r.anomaly(),
                actions, Base64.getUrlEncoder().withoutPadding().encodeToString(row.fence()), reference, history,
                directory(List.of(row.scope())).context(row.scope(), row.documentType(), row.role()));
        return new View(detail, "\"" + hash(List.of(actor.userId(), detail, row.callId())) + "\"");
    }

    private String hash(Object value) {
        try {
            return CaPdfPreflight.sha256(mapper.writeValueAsBytes(value));
        } catch (JsonProcessingException invalid) {
            throw DrlProblem.internalError(invalid);
        }
    }

    private record Admission(Claim claim, Step step, Outcome replay) {}
    private record Checked(Evidence evidence, DrlSigningPort.Evidence proof, ManagedFiles.Info output, boolean anomaly) {}
    public record SignerRetry(SignResult result, int status, boolean replayed) {}

    private static void requireOutsideTransaction() {
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("Reconciliation requires a non-transactional caller");
        }
    }

    /** Same fence and command ledger as the operator, with a distinct ACL and idempotency fingerprint. */
    public SignerRetry retrySave(UserIdentity actor, long documentId, long attemptId, UUID key, String ifMatch,
                                Runnable authorize, Runnable requireCurrentTag) {
        requireOutsideTransaction();
        var fingerprint = HexFormat.of().parseHex(hash(List.of("signerRetrySave", documentId, attemptId, ifMatch)));
        Runnable check = () -> {
            authorize.run();
            queue.signerSlot(documentId, attemptId, actor.userId()).orElseThrow(DrlProblem::notFound);
        };
        var outcome = execute(actor, attemptId, Action.retrySave, key, ifMatch, null,
                "Người ký thử lưu lại bản ký của mình", null, fingerprint, check, requireCurrentTag);
        var slot = queue.signerSlot(documentId, attemptId, actor.userId()).orElseThrow(DrlProblem::notFound);
        return new SignerRetry(new SignResult(Long.toString(attemptId), Long.toString(documentId),
                Long.toString(slot), outcome.result().state()), outcome.status(), outcome.replayed());
    }

    public Outcome decide(UserIdentity actor, long id, Action action, UUID key, String ifMatch, String fence,
                          String reason, String evidenceRef) {
        requireOutsideTransaction();
        authorize(actor);
        byte[] fingerprint = HexFormat.of().parseHex(hash(Arrays.asList(action.name(), Long.toString(id),
                ifMatch, fence, reason, evidenceRef)));
        return execute(actor, id, action, key, ifMatch, fence, reason, evidenceRef, fingerprint,
                () -> authorize(actor), null);
    }

    private Outcome execute(UserIdentity actor, long id, Action action, UUID key, String ifMatch, String fence,
                            String reason, String evidenceRef, byte[] fingerprint, Runnable checkAccess,
                            Runnable requireDocumentTag) {
        // Use server evidence for the ETag. Never read a checkpoint under the command lock or for a replay.
        Observation observed = requireDocumentTag == null && ledger.find(actor.userId(), key).isEmpty()
                ? queue.find(id).filter(Row::available).map(row -> inspect(id, row)).orElse(null) : null;
        Admission admission;
        try {
            admission = tx.execute(status -> admit(actor, id, action, key, ifMatch, fence, reason, evidenceRef,
                    fingerprint, checkAccess, requireDocumentTag, observed));
        } catch (OptimisticLockingFailureException stale) {
            throw DrlProblem.staleIfMatch();
        }
        if (admission.replay() != null) return admission.replay();
        var current = new AtomicReference<>(admission.step());
        try {
            var checked = check(admission.step(), action, evidenceRef, () -> current.set(tx.execute(status ->
                    flow.downloadStarted(current.get()))));
            var claim = withFence(admission.claim(), current.get());
            if (checked.output() == null) {
                var result = tx.execute(status -> commit(actor, key, claim, action, checked, null, checkAccess,
                        requireDocumentTag != null));
                if (action == Action.recordUploadedDocument || action == Action.acceptSigningReceipt) {
                    provider.checkpointCommitted(admission.step().request());
                }
                return result;
            }
            var companion = new DrlSigningCompanion(jdbc, files);
            return new DrlSigningFinalization(companion, tx).commit(id, snapshot -> {
                var verified = snapshot == null ? new Checked(checked.evidence(), null, null, true) : checked;
                return commit(actor, key, claim, action, verified, snapshot, checkAccess, requireDocumentTag != null);
            });
        } catch (RuntimeException failure) {
            var committed = tx.execute(status -> {
                var entry = ledger.find(actor.userId(), key).orElse(null);
                if (entry == null || entry.claim().id() != admission.claim().id()) return null;
                if (entry.decidedAt() != null) {
                    checkAccess.run();
                    return outcome(entry, true);
                }
                try {
                    ledger.release(withFence(admission.claim(), current.get()));
                } catch (OptimisticLockingFailureException stale) {
                    throw DrlProblem.staleIfMatch();
                }
                return null;
            });
            if (committed != null) return committed;
            if (failure instanceof OptimisticLockingFailureException) throw DrlProblem.staleIfMatch();
            throw failure;
        }
    }

    private static Claim withFence(Claim claim, Step step) {
        return new Claim(claim.id(), claim.attempt(), claim.call(), step.fence());
    }

    private Outcome commit(UserIdentity actor, UUID key, Claim claim, Action action, Checked checked,
                           DrlSigningCompanion.Snapshot snapshot, Runnable checkAccess, boolean bySigner) {
        locked(claim.attempt());
        checkAccess.run();
        if (snapshot != null) new DrlSigningCompanion(jdbc, files).requireCurrent(claim.attempt(), snapshot);
        ledger.decide(claim, checked.evidence(), () -> apply(flow.load(claim.attempt()), action, checked), bySigner);
        return outcome(ledger.find(actor.userId(), key).orElseThrow(), false);
    }

    private Admission admit(UserIdentity actor, long id, Action action, UUID key, String tag, String fence,
                            String reason, String ref, byte[] fingerprint, Runnable checkAccess, Runnable requireDocumentTag,
                            Observation observed) {
        DrlSqlSupport.acquireCommandLock(jdbc, DrlSqlSupport.LockProbe.SIGNING,
                "drl:reconcile:" + actor.userId() + ":" + key, "Could not lock reconciliation");
        checkAccess.run();
        var prior = ledger.find(actor.userId(), key);
        if (prior.isPresent()) {
            var entry = prior.get();
            if (!Arrays.equals(fingerprint, entry.fingerprint())) throw DrlProblem.keyReused();
            if (entry.decidedAt() == null) throw DrlProblem.commandInProgress();
            return new Admission(null, null, outcome(entry, true));
        }
        var row = locked(id);
        checkAccess.run();
        if (!provider.enabled()) throw DrlProblem.publicFailure(503, "DEPENDENCY_UNAVAILABLE");
        if (!row.available()) throw DrlProblem.staleIfMatch();
        var current = view(actor, row, observed);
        if (requireDocumentTag != null) {
            requireDocumentTag.run();
        } else if (!current.etag().equals(tag) || !current.detail().fence().equals(fence)) {
            throw DrlProblem.staleIfMatch();
        }
        if (!current.detail().allowedActions().contains(action.name())) {
            // Missing coordinates invalidate the checkpoint binding before a claim can be made.
            if (action == Action.recordUploadedDocument && "UPLOAD".equals(row.row().phase())
                    && !DrlSignedOutput.hasBox(flow.load(id).request().slot())) throw DrlSignedOutput.integrity();
            if (ref != null && current.detail().evidenceRef() != null) throw invalidEvidence();
            throw DrlProblem.conflict("DRL_SIGNING_NOT_READY", "Thao tác không phù hợp với lượt ký.");
        }
        var claim = ledger.claim(new Command(actor.userId(), key, fingerprint, id, row.fence(), action, reason, ref));
        return new Admission(claim, flow.load(id), null);
    }

    private Row locked(long id) {
        var original = queue.find(id).orElseThrow(DrlProblem::notFound);
        var classroom = classes.find(original.classId()).orElseThrow(DrlProblem::notFound);
        classes.lockClass(classroom, true, "khoa".equals(original.role()));
        var row = queue.find(id).orElseThrow(DrlProblem::notFound);
        if (row.classId() != original.classId()) throw DrlSignedOutput.integrity();
        if (!"OPEN".equals(row.roundStatus())) {
            throw DrlProblem.forbiddenState("ROUND_READ_ONLY", "Đợt không còn mở ký.");
        }
        if (!row.available() && !row.row().state().startsWith("PENDING_")) throw DrlProblem.staleIfMatch();
        var current = classes.find(row.classId()).orElseThrow(DrlProblem::notFound);
        var dossier = dossiers.state(row.classId());
        if (current.classLockedAt() == null || dossier.createdAt() == null
                // A prepared slot may not have its late-bound account yet. The signer
                // identity is already immutable on RLLenhKy for the interrupted attempt.
                || (row.userId() != null && row.signerId() != row.userId()) || !switch (row.role()) {
                    case "lop_truong" -> row.staffId() == null && current.leaderId() != null;
                    case "gvcn" -> row.staffId() != null && row.staffId().equals(current.advisorId());
                    case "khoa" -> dossier.submittedToFacultyAt() != null && row.staffId() != null
                            && row.staffId().equals(dossier.representativeId());
                    default -> false;
                }) throw DrlSignedOutput.integrity();
        return row;
    }

    private Checked check(Step step, Action action, String ref, Runnable beforeGet) {
        if (action == Action.retrySave) {
            var evidence = new Evidence("CA_DUT_RECEIPT", OffsetDateTime.now(clock), null);
            try {
                var input = DrlSignedOutput.readInput(files, step.fileId());
                var output = new DrlSignedOutput(files, provider).save(step, input.bytes(), beforeGet);
                return new Checked(evidence, null, output, false);
            } catch (RuntimeException failure) {
                return new Checked(evidence, null, null, DrlSignedOutput.isAnomaly(failure));
            }
        }
        if (action == Action.recordUploadedDocument && !DrlSignedOutput.hasBox(step.request().slot())) {
            throw DrlSignedOutput.integrity();
        }
        DrlSigningPort.Evidence proof;
        try {
            proof = provider.evidence(step.request(), ref);
        } catch (IllegalArgumentException | CaFailure invalid) {
            throw invalidEvidence();
        } catch (IllegalStateException unavailable) {
            throw DrlProblem.publicFailure(503, "DEPENDENCY_UNAVAILABLE");
        }
        if (proof == null) throw invalidEvidence();
        switch (action) {
            case recordUploadedDocument -> {
                if (proof.documentId() == null) throw invalidEvidence();
                try {
                    var pdf = DrlSignedOutput.readInput(files, step.fileId());
                    DrlSignedOutput.checkPdf(pdf.bytes(), step.request().inputSha256(), step.request().slot());
                } catch (FileProblem failure) {
                    if (failure.status() == 503) throw DrlProblem.publicFailure(503, "DEPENDENCY_UNAVAILABLE");
                    throw DrlSignedOutput.integrity();
                } catch (CaFailure invalidPdf) {
                    throw DrlSignedOutput.integrity();
                }
            }
            case acceptSigningReceipt -> {
                if (proof.receipt() == null) throw invalidEvidence();
                try {
                    provider.verify(step.request(), proof.receipt());
                } catch (IllegalArgumentException | CaFailure mismatch) {
                    throw invalidEvidence();
                }
            }
            case confirmNotExecuted -> {
                if (proof.confirmedBy() == null) throw invalidEvidence();
            }
            default -> throw invalidEvidence();
        }
        return new Checked(new Evidence(proof.confirmedBy() != null ? "EXTERNAL" : "CA_DUT_CHECKPOINT",
                proof.at(), proof.confirmedBy()), proof, null, false);
    }

    private void apply(Step step, Action action, Checked checked) {
        switch (action) {
            case recordUploadedDocument -> flow.uploaded(step, checked.proof().documentId(), true);
            case acceptSigningReceipt -> flow.received(step, checked.proof().receipt(), checked.proof().at());
            case confirmNotExecuted -> flow.failed(step, 409, "DRL_SIGNING_REJECTED");
            case retrySave -> {
                if (checked.output() == null) flow.pending(step, checked.anomaly());
                else flow.complete(step, checked.output(), clock.instant());
            }
        }
    }

    private static Outcome outcome(Entry entry, boolean replay) {
        var result = new DecisionResult(Long.toString(entry.claim().attempt()), entry.action().name(),
                entry.state(), DrlWire.wire(entry.decidedAt().toInstant()));
        return new Outcome(result, entry.status(), replay);
    }

    private static DrlProblem invalidEvidence() {
        return DrlProblem.conflict("DRL_RECONCILIATION_EVIDENCE_INVALID", "Chưa đủ căn cứ cho quyết định này.");
    }
}
