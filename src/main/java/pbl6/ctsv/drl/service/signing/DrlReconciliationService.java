package pbl6.ctsv.drl.service.signing;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import pbl6.ctsv.drl.repository.signing.DrlSigningCompanion;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.drl.dto.DrlWire;
import pbl6.ctsv.drl.dto.signing.DrlReconciliationResponse.*;
import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.drl.repository.DrlSqlSupport;
import pbl6.ctsv.drl.repository.classroom.DrlClassRepository;
import pbl6.ctsv.drl.repository.dossier.DrlDossierRepository;
import pbl6.ctsv.drl.repository.signing.DrlReconciliationLedger;
import pbl6.ctsv.drl.repository.signing.DrlReconciliationLedger.*;
import pbl6.ctsv.drl.repository.signing.DrlReconciliationQueue;
import pbl6.ctsv.drl.repository.signing.DrlReconciliationQueue.Row;
import pbl6.ctsv.drl.repository.signing.DrlSigningFlowRepository;
import pbl6.ctsv.drl.repository.signing.DrlSigningFlowRepository.Step;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;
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

    public DrlReconciliationService(JdbcTemplate jdbc, PlatformTransactionManager manager, DrlClassRepository classes,
            DrlDossierRepository dossiers, FoundationAuthzPort authz, ManagedFiles files, DrlSigningPort provider,
            ObjectMapper mapper, Clock clock) {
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

    public Queue list(UserIdentity actor, int page, int size, String phase) {
        authorize(actor);
        return queue.list(page, size, phase);
    }

    public View get(UserIdentity actor, long attemptId) {
        authorize(actor);
        var row = queue.find(attemptId).filter(Row::available).orElseThrow(DrlProblem::notFound);
        return view(actor, row);
    }

    private View view(UserIdentity actor, Row row) {
        var r = row.row();
        var actions = switch (r.phase()) {
            case "UPLOAD" -> List.of("recordUploadedDocument", "confirmNotExecuted");
            case "SIGN" -> List.of("acceptSigningReceipt", "confirmNotExecuted");
            case "SAVE" -> List.of("retrySave");
            default -> throw DrlSignedOutput.integrity();
        };
        var detail = new AttemptDetail(r.attemptId(), r.phase(), r.state(), r.startedAt(), r.updatedAt(), r.anomaly(),
                actions, Base64.getUrlEncoder().withoutPadding().encodeToString(row.fence()));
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

    public Outcome decide(UserIdentity actor, long id, Action action, UUID key, String ifMatch, String fence,
                          String reason, String evidenceRef) {
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("Reconciliation requires a non-transactional caller");
        }
        authorize(actor);
        byte[] fingerprint = HexFormat.of().parseHex(hash(Arrays.asList(action.name(), Long.toString(id),
                ifMatch, fence, reason, evidenceRef)));
        Admission admission;
        try {
            admission = tx.execute(status -> admit(actor, id, action, key, ifMatch, fence, reason, evidenceRef, fingerprint));
        } catch (OptimisticLockingFailureException stale) {
            throw DrlProblem.staleIfMatch();
        }
        if (admission.replay() != null) return admission.replay();
        try {
            var checked = check(admission.step(), action, evidenceRef);
            if (checked.output() == null) {
                return tx.execute(status -> commit(actor, key, admission.claim(), action, checked, null));
            }
            var companion = new DrlSigningCompanion(jdbc, files);
            return new DrlSigningFinalization(companion, tx).commit(id, snapshot -> {
                var verified = snapshot == null ? new Checked(checked.evidence(), null, null, true) : checked;
                return commit(actor, key, admission.claim(), action, verified, snapshot);
            });
        } catch (RuntimeException failure) {
            var committed = tx.execute(status -> {
                var entry = ledger.find(actor.userId(), key).orElse(null);
                if (entry == null || entry.claim().id() != admission.claim().id()) return null;
                if (entry.decidedAt() != null) {
                    authorize(actor);
                    return outcome(entry, true);
                }
                try {
                    ledger.release(admission.claim());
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

    private Outcome commit(UserIdentity actor, UUID key, Claim claim, Action action, Checked checked,
                           DrlSigningCompanion.Snapshot snapshot) {
        locked(claim.attempt());
        authorize(actor);
        if (snapshot != null) new DrlSigningCompanion(jdbc, files).requireCurrent(claim.attempt(), snapshot);
        ledger.decide(claim, checked.evidence(), () -> apply(flow.load(claim.attempt()), action, checked));
        return outcome(ledger.find(actor.userId(), key).orElseThrow(), false);
    }

    private Admission admit(UserIdentity actor, long id, Action action, UUID key, String tag, String fence,
                            String reason, String ref, byte[] fingerprint) {
        DrlSqlSupport.acquireCommandLock(jdbc, DrlSqlSupport.LockProbe.SIGNING,
                "drl:reconcile:" + actor.userId() + ":" + key, "Could not lock reconciliation");
        authorize(actor);
        var prior = ledger.find(actor.userId(), key);
        if (prior.isPresent()) {
            var entry = prior.get();
            if (!Arrays.equals(fingerprint, entry.fingerprint())) throw DrlProblem.keyReused();
            if (entry.decidedAt() == null) throw DrlProblem.commandInProgress();
            return new Admission(null, null, outcome(entry, true));
        }
        var row = locked(id);
        authorize(actor);
        if (!row.available()) throw DrlProblem.staleIfMatch();
        var current = view(actor, row);
        if (!current.etag().equals(tag) || !current.detail().fence().equals(fence)) throw DrlProblem.staleIfMatch();
        if (!current.detail().allowedActions().contains(action.name())) {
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

    private Checked check(Step step, Action action, String ref) {
        if (action == Action.retrySave) {
            var evidence = new Evidence("STUB", OffsetDateTime.now(clock), null);
            try {
                var input = DrlSignedOutput.readInput(files, step.fileId());
                var output = new DrlSignedOutput(files, provider).save(step, input.bytes());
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
        } catch (IllegalArgumentException invalid) {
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
                } catch (IllegalArgumentException mismatch) {
                    throw invalidEvidence();
                }
            }
            case confirmNotExecuted -> {
                if (proof.confirmedBy() == null) throw invalidEvidence();
            }
            default -> throw invalidEvidence();
        }
        return new Checked(new Evidence("STUB", proof.at(), proof.confirmedBy()), proof, null, false);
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
