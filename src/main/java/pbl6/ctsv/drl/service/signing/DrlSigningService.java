package pbl6.ctsv.drl.service.signing;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import pbl6.ctsv.drl.repository.signing.DrlSigningCompanion;
import pbl6.ctsv.drl.repository.signing.DrlSigningFlowRepository;
import pbl6.ctsv.drl.repository.signing.DrlSigningFlowRepository.Step;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.drl.authz.DrlAccessPolicy;
import pbl6.ctsv.drl.dto.DrlWire;
import pbl6.ctsv.drl.dto.DrlWire.RoundStatus;
import pbl6.ctsv.drl.dto.signing.DrlSigningResponse;
import pbl6.ctsv.drl.dto.signing.DrlSigningResponse.ActiveAttempt;
import pbl6.ctsv.drl.dto.signing.DrlSigningResponse.File;
import pbl6.ctsv.drl.dto.signing.DrlSigningResponse.SignResult;
import pbl6.ctsv.drl.dto.signing.DrlSigningResponse.SigningDocument;
import pbl6.ctsv.drl.dto.signing.DrlSigningResponse.Slot;
import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.drl.repository.DrlSqlSupport;
import pbl6.ctsv.drl.repository.classroom.DrlClassRepository;
import pbl6.ctsv.drl.repository.dossier.DrlDossierRepository;
import pbl6.ctsv.drl.repository.signing.DrlSigningLedger;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.AuthorizationDecision;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;
import pbl6.ctsv.foundation.api.SigningIdentityPort;
import pbl6.ctsv.foundation.api.SigningIdentityPort.SigningIdentity;
import pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicRoleCode;
import pbl6.ctsv.shared.ca.CaFailure;
import pbl6.ctsv.shared.ca.CaPdfPreflight;
import pbl6.ctsv.shared.files.FileProblem;
import pbl6.ctsv.shared.documents.ManagedDocuments;
import pbl6.ctsv.shared.files.ManagedFiles;

import static pbl6.ctsv.foundation.api.FoundationAuthzPort.SubsystemCode.DRL;

/** Direct request/response signing. Provider I/O stays outside the SQL transactions. */
public final class DrlSigningService {
    public record View(SigningDocument document, String etag) {}
    public record Outcome(SignResult result, int status, boolean replayed) {}
    private record Target(DrlClassRepository.Classroom classroom, DrlDossierRepository.State dossier,
                          long versionId, String layoutVersion, ManagedDocuments.Document document) {}
    private record Admission(long attemptId, Target target, ManagedDocuments.Slot slot, SigningIdentity identity) {}

    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final DrlClassRepository classes;
    private final DrlDossierRepository dossiers;
    private final DrlSigningLedger ledger;
    private final FoundationAuthzPort authz;
    private final SigningIdentityPort identities;
    private final ManagedDocuments documents;
    private final ManagedFiles files;
    private final DrlSigningPort provider;
    private final ObjectMapper mapper;
    private final Clock clock;
    private final DrlSigningFlowRepository flow;
    private final DrlReconciliationService reconciliation;

    public DrlSigningService(JdbcTemplate jdbc, PlatformTransactionManager manager, DrlClassRepository classes,
                             DrlDossierRepository dossiers, DrlSigningLedger ledger, FoundationAuthzPort authz, SigningIdentityPort identities,
                             ManagedDocuments documents, ManagedFiles files, DrlSigningPort provider,
                             ObjectMapper mapper, Clock clock, DrlReconciliationService reconciliation) {
        this.jdbc = jdbc;
        this.tx = new TransactionTemplate(manager);
        this.classes = classes;
        this.dossiers = dossiers;
        this.ledger = ledger;
        this.authz = authz;
        this.identities = identities;
        this.documents = documents;
        this.files = files;
        this.provider = provider;
        this.mapper = mapper;
        this.clock = clock;
        this.flow = new DrlSigningFlowRepository(jdbc);
        this.reconciliation = reconciliation;
    }

    public View get(UserIdentity actor, UUID accountId, long documentId) {
        return Objects.requireNonNull(tx.execute(status -> {
            Target target = load(actor, documentId, false);
            return view(actor, target, accountId, null);
        }));
    }

    public Outcome sign(UserIdentity actor, UUID accountId, long documentId, long slotId,
                        UUID key, String ifMatch) {
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("Signing I/O requires a non-transactional caller");
        }
        Admission admission;
        try {
            admission = Objects.requireNonNull(tx.execute(status -> admit(actor, accountId, documentId, slotId, key, ifMatch)));
        } catch (Replay replay) {
            return replay.outcome;
        }
        var step = tx.execute(status -> flow.load(admission.attemptId()));
        var downloading = new AtomicReference<Step>();
        boolean checkingCertificate = false;
        try {
            var input = DrlSignedOutput.readInput(files, admission.target().document().fileId());
            DrlSignedOutput.checkPdf(input.bytes(), admission.target().document().sha256(), admission.slot());
            checkingCertificate = true;
            var certificate = provider.certificate(actor, admission.identity().email());
            step = recordCertificate(step, certificate);
            checkingCertificate = false;
            if (step.documentId() == null) {
                String code = switch (admission.target().document().type()) {
                    case "BIEN_BAN" -> "bao_cao";
                    case "BANG_TONG_HOP" -> "bang_diem";
                    default -> throw DrlSignedOutput.integrity();
                };
                var category = provider.category(code);
                step = intent(actor, admission, step, "UPLOAD", certificate, input, category);
                var document = provider.upload(step.request(), input.bytes());
                var sent = step;
                step = tx.execute(status -> flow.uploaded(sent, Objects.requireNonNull(document), false));
                provider.checkpointCommitted(sent.request());
            } else {
                provider.checkCurrent(step.documentId(), input.sha256());
            }
            step = intent(actor, admission, step, "SIGN", certificate, input, null);
            var signed = provider.sign(step.request(), input.bytes(), actor);
            provider.verify(step.request(), signed);
            var sent = step;
            var signedAt = signed.detail().receipt().signedAt().atOffset(java.time.ZoneOffset.UTC);
            step = tx.execute(status -> flow.received(sent, signed, signedAt));
            provider.checkpointCommitted(sent.request());
            downloading.set(step);
            var output = new DrlSignedOutput(files, provider).save(step, input.bytes(),
                    () -> downloading.set(tx.execute(status -> flow.downloadStarted(downloading.get()))));
            var ready = downloading.get();
            var companion = new DrlSigningCompanion(jdbc, files);
            return new DrlSigningFinalization(companion, tx).commit(ready.id(), snapshot -> {
                lockSigner(actor, admission);
                if (snapshot == null) {
                    flow.pending(ready, true);
                    return result(admission, "PENDING_SAVE", 202);
                }
                companion.requireCurrent(ready.id(), snapshot);
                flow.complete(ready, output, clock.instant());
                return result(admission, "SIGNED", 200);
            });
        } catch (RuntimeException failure) {
            var last = downloading.get() == null ? step : downloading.get();
            boolean certificateFailed = checkingCertificate;
            int remoteStatus = failure instanceof CaFailure ca && !ca.tokenFailureBeforePost() ? ca.httpStatus() : 0;
            boolean beforeDispatch = failure instanceof CaFailure local && !local.uncertain() && remoteStatus == 0
                    && (local.tokenFailureBeforePost() || "CA_CHECKPOINT_UNAVAILABLE".equals(local.code()))
                    && !"SAVE".equals(last.phase());
            boolean rejected = failure instanceof CaFailure ca && !ca.uncertain() && (remoteStatus == 400 || remoteStatus == 404)
                    && ("UPLOAD".equals(last.phase()) || "SIGN".equals(last.phase()));
            var recorded = tx.execute(status -> {
                var saved = ledger.find(actor.userId(), key).orElseThrow();
                if (saved.originalStatus() != null) return saved;
                if (!java.util.Arrays.equals(last.fence(), saved.fence())) throw DrlProblem.staleIfMatch();
                if ("CHECK".equals(last.phase()) || beforeDispatch || rejected || (failure instanceof DrlProblem p
                        && "DRL_SIGNING_REJECTED".equals(p.errorCode()) && !"SAVE".equals(last.phase()))) {
                    var problem = rejected ? DrlProblem.publicFailure(409, "DRL_SIGNING_REJECTED") : checkFailure(failure);
                    var failed = certificateFailed ? flow.checkFailed(last, problem.errorCode()) : last;
                    flow.failed(failed, problem.status().value(), problem.errorCode(), remoteStatus);
                } else {
                    flow.pending(last, DrlSignedOutput.isAnomaly(failure), remoteStatus);
                }
                return ledger.find(actor.userId(), key).orElseThrow();
            });
            // Preserve the committed result even when the signer lost access during I/O.
            tx.executeWithoutResult(status -> {
                var current = load(actor, documentId, false);
                requireDecision(DrlSigner.requireAssigned(actor, assignment(current), admission.slot()), "drl.signing.sign");
            });
            if (recorded.originalStatus() >= 400) {
                if (failure instanceof DrlProblem p) throw p.recorded(false);
                throw DrlProblem.publicFailure(recorded.originalStatus(), recorded.originalResult()).recorded(false);
            }
            if (failure instanceof DrlProblem p && (p.status().value() == 403 || p.status().value() == 404)) throw p;
            return result(admission, recorded.originalResult(), recorded.originalStatus());
        }
    }

    // V1's selected-owner trigger scans concurrent inserts. SQL Server rolls back the
    // 1205 victim. Repeat only that fenced SQL transaction, before either CA POST.
    private Step recordCertificate(Step initial, DrlSigningPort.Certificate certificate) {
        try {
            return tx.execute(status -> flow.checked(initial, certificate));
        } catch (org.springframework.dao.DataAccessException failure) {
            if (!(failure.getMostSpecificCause() instanceof java.sql.SQLException sql)
                    || sql.getErrorCode() != 1205) throw failure;
            return tx.execute(status -> flow.checked(initial, certificate));
        }
    }

    private static DrlProblem checkFailure(RuntimeException failure) {
        if (failure instanceof CaFailure ca) {
            if (ca.tokenFailureBeforePost() || "CA_CHECKPOINT_UNAVAILABLE".equals(ca.code()))
                return DrlProblem.publicFailure(503, "DEPENDENCY_UNAVAILABLE");
            if ("CA_REVISION_MISMATCH".equals(ca.code())) return DrlSignedOutput.integrity();
        }
        if (failure instanceof DrlProblem problem) {
            return problem;
        }
        if (failure instanceof FileProblem file) {
            return switch (file.status()) {
                case 503 -> DrlProblem.publicFailure(503, "DEPENDENCY_UNAVAILABLE");
                case 413 -> DrlProblem.publicFailure(413, "PAYLOAD_TOO_LARGE");
                case 415 -> DrlProblem.publicFailure(415, "UNSUPPORTED_MEDIA_TYPE");
                default -> DrlSignedOutput.integrity();
            };
        }
        if (failure instanceof CaFailure ca && ca.code().startsWith("PDF_")) {
            return "PDF_TOO_LARGE".equals(ca.code())
                    ? DrlProblem.publicFailure(413, "PAYLOAD_TOO_LARGE") : DrlSignedOutput.integrity();
        }
        return DrlProblem.publicFailure(502, "DRL_SIGNING_FAILED");
    }

    private Outcome result(Admission admission, String state, int status) {
        return new Outcome(new SignResult(Long.toString(admission.attemptId()),
                Long.toString(admission.target().document().documentId()),
                Long.toString(admission.slot().id()), state), status, false);
    }

    private Step intent(UserIdentity actor, Admission admission, Step step, String phase,
                        DrlSigningPort.Certificate certificate, ManagedFiles.Pdf input, UUID category) {
        var correlation = UUID.randomUUID();
        return tx.execute(status -> {
            lockSigner(actor, admission);
            return flow.intent(step, correlation, phase, certificate, input.id(), input.sha256(), category);
        });
    }

    private void lockSigner(UserIdentity actor, Admission admission) {
        var target = admission.target();
        classes.lockClass(target.classroom(), true, "khoa".equals(admission.slot().role()));
        var classroom = classes.find(target.classroom().classRoundId()).orElseThrow(DrlProblem::notFound);
        var dossier = dossiers.state(classroom.classRoundId());
        requireScope(actor, classroom, dossier);
        var role = DrlSigner.requireAssigned(actor, new DrlAccessPolicy.Assignment(classroom.status(), null,
                classroom.leaderId(), classroom.advisorId(), dossier.representativeId()), admission.slot());
        requireDecision(role, "drl.signing.sign");
        if (classroom.status() != RoundStatus.OPEN || classroom.classLockedAt() == null) {
            throw DrlProblem.forbiddenState("ROUND_READ_ONLY", "Đợt không còn mở ký.");
        }
    }

    private Admission admit(UserIdentity actor, UUID accountId, long documentId, long slotId, UUID key, String ifMatch) {
        DrlSqlSupport.acquireCommandLock(jdbc, DrlSqlSupport.LockProbe.SIGNING,
                "drl:sign:" + actor.userId() + ":" + key, "Could not lock signing command");
        Target target = load(actor, documentId, true);
        ManagedDocuments.Slot slot = target.document().slots().stream().filter(value -> value.id() == slotId)
                .findFirst().orElseThrow(DrlProblem::notFound);
        DynamicRoleCode role = DrlSigner.requireAssigned(actor, assignment(target), slot);
        if (role == DynamicRoleCode.KHOA) {
            if (target.dossier().submittedToFacultyAt() == null) {
                throw DrlProblem.conflict("DRL_SIGNING_NOT_READY", "Lớp chưa gửi hồ sơ đến Khoa.");
            }
            requireDecision(role, "drl.unit.read");
        }
        requireDecision(role, "drl.signing.sign");
        String fingerprint = fingerprint(documentId, slotId, ifMatch);
        var old = ledger.find(actor.userId(), key);
        if (old.isPresent()) {
            if (!fingerprint.equals(old.get().fingerprint())) throw DrlProblem.conflict("IDEMPOTENCY_KEY_REUSED",
                    "Idempotency-Key đã được dùng cho một ý định khác.");
            if (old.get().originalStatus() != null) {
                if (old.get().originalStatus() >= 400) {
                    throw DrlProblem.publicFailure(old.get().originalStatus(), old.get().originalResult()).recorded(true);
                }
                throw new Replay(new Outcome(new SignResult(Long.toString(old.get().id()), Long.toString(documentId),
                        Long.toString(slotId), old.get().originalResult()), old.get().originalStatus(), true));
            }
            throw DrlProblem.commandInProgress();
        }
        if (target.classroom().status() != RoundStatus.OPEN) {
            throw DrlProblem.forbiddenState("ROUND_READ_ONLY", "Đợt không còn mở ký.");
        }
        requireProvider(target);
        SigningIdentity identity = DrlSigner.lockIdentity(identities, actor, accountId);
        var current = view(actor, target, accountId, identity.email());
        if (!Objects.equals(ifMatch, current.etag())) throw DrlProblem.staleIfMatch();
        if (hasOpen(target.document().requestId())) {
            throw DrlProblem.conflict("DRL_SIGNING_BUSY", "Văn bản đang có lượt ký chưa kết thúc.");
        }
        if (!eligible(target, slot, role)) throw DrlProblem.conflict("DRL_SIGNING_NOT_READY", "Vị trí chưa sẵn sàng ký.");
        long attempt = DrlSigner.start(ledger, identity, assignment(target), target.versionId(), target.document().requestId(),
                slot, key, fingerprint);
        return new Admission(attempt, target, slot, identity);
    }

    private static final class Replay extends RuntimeException {
        private final Outcome outcome;
        private Replay(Outcome outcome) { this.outcome = outcome; }
    }

    private Target load(UserIdentity actor, long documentId, boolean mutation) {
        return load(actor, documentId, mutation, false);
    }

    private Target load(UserIdentity actor, long documentId, boolean mutation, boolean submittingFaculty) {
        var original = documents.findByDocument("DRL", documentId).orElseThrow(DrlProblem::notFound);
        record Link(long classId, String layout) {}
        var link = jdbc.query("SELECT LopDotID,LayoutVersion FROM dbo.RLVanBanKy WHERE PhienBanVanBanID=?",
                (rs, i) -> new Link(rs.getLong(1), rs.getString(2)), original.versionId())
                .stream().findFirst().orElseThrow(DrlProblem::notFound);
        var classroom = classes.find(link.classId()).orElseThrow(DrlProblem::notFound);
        classes.lockClass(classroom, mutation, submittingFaculty);
        classroom = classes.find(link.classId()).orElseThrow(DrlProblem::notFound);
        var dossier = dossiers.state(link.classId());
        requireScope(actor, classroom, dossier);
        if (dossier.createdAt() == null) throw DrlProblem.conflict("DRL_DOSSIER_NOT_READY", "Hồ sơ chưa được lập.");
        try {
            var document = dossiers.current(documents, documents.findByDocument("DRL", documentId)
                    .orElseThrow(DrlProblem::notFound));
            if (document.versionId() != original.versionId() || document.requestId() == null) throw DrlProblem.notFound();
            return new Target(classroom, dossier, document.versionId(), link.layout(), document);
        } catch (ManagedDocuments.Problem broken) {
            throw DrlProblem.conflict("DRL_SIGNING_INTEGRITY_CONFLICT", "Không xác minh được chuỗi bản ký.");
        }
    }

    private void requireScope(UserIdentity actor, DrlClassRepository.Classroom classroom,
                              DrlDossierRepository.State dossier) {
        if (actor.studentId() != null && actor.studentId().equals(classroom.leaderId())) {
            requireDecision(DynamicRoleCode.LOP_TRUONG, "drl.class.read");
            return;
        }
        if (actor.staffId() != null && actor.staffId().equals(classroom.advisorId())) {
            requireDecision(DynamicRoleCode.GVCN, "drl.class.read");
            return;
        }
        if (actor.staffId() != null && actor.staffId().equals(dossier.representativeId())) {
            if (dossier.submittedToFacultyAt() == null) throw DrlProblem.notFound();
            requireDecision(DynamicRoleCode.KHOA, "drl.unit.read");
            return;
        }
        throw DrlProblem.notFound();
    }

    private void requireDecision(DynamicRoleCode role, String permission) {
        AuthorizationDecision decision = authz.checkDynamic(role, DRL, permission);
        if (!decision.allowed()) throw DrlProblem.forbidden(decision);
    }

    private DrlAccessPolicy.Assignment assignment(Target target) {
        return new DrlAccessPolicy.Assignment(target.classroom().status(), null,
                target.classroom().leaderId(), target.classroom().advisorId(), target.dossier().representativeId());
    }

    private boolean eligible(Target target, ManagedDocuments.Slot slot, DynamicRoleCode role) {
        if (target.classroom().status() != RoundStatus.OPEN || target.classroom().classLockedAt() == null
                || !"prepared".equals(slot.state()) || !DrlSignedOutput.hasBox(slot)) {
            return false;
        }
        if (role != DynamicRoleCode.KHOA) return true;
        return "BANG_TONG_HOP".equals(target.document().type()) && target.dossier().submittedToFacultyAt() != null
                && target.document().slots().stream().filter(s -> !"khoa".equals(s.role()) && "signed".equals(s.state())).count() == 2;
    }

    private boolean hasOpen(long requestId) {
        return jdbc.queryForObject("SELECT CASE WHEN EXISTS(SELECT 1 FROM dbo.RLLenhKy WHERE YeuCauKyID=? AND KetThuc IS NULL) THEN 1 ELSE 0 END",
                Boolean.class, requestId);
    }

    public Outcome retrySave(UserIdentity actor, long documentId, long attemptId, UUID key, String ifMatch) {
        var retried = reconciliation.retrySave(actor, documentId, attemptId, key, ifMatch,
                () -> authorizeRetry(actor, documentId, attemptId),
                () -> {
                    var target = load(actor, documentId, true);
                    requireProvider(target);
                    var current = view(actor, target, null, null);
                    if (!Objects.equals(current.etag(), ifMatch)) throw DrlProblem.staleIfMatch();
                    if (current.document().signingSlots().stream().noneMatch(s -> s.allowedActions().contains("retrySave"))) {
                        throw DrlProblem.conflict("DRL_SIGNING_NOT_READY", "Lượt ký chưa sẵn sàng thử lưu.");
                    }
                });
        return new Outcome(retried.result(), retried.status(), retried.replayed());
    }

    private void authorizeRetry(UserIdentity actor, long documentId, long attemptId) {
        boolean faculty = Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT CASE WHEN EXISTS (SELECT 1 FROM dbo.RLLenhKy l
                    JOIN dbo.buoc_ky b ON b.id=l.BuocKyID
                    WHERE l.ID=? AND l.NguoiDungID=? AND b.vai_tro_nguoi_ky='khoa') THEN 1 ELSE 0 END
                """, Boolean.class, attemptId, actor.userId()));
        var target = load(actor, documentId, true, faculty);
        var slotId = jdbc.query("""
                SELECT BuocKyID FROM dbo.RLLenhKy WHERE ID=? AND YeuCauKyID=? AND NguoiDungID=?
                """, (rs, i) -> rs.getLong(1), attemptId, target.document().requestId(), actor.userId())
                .stream().findFirst().orElseThrow(DrlProblem::notFound);
        var slot = target.document().slots().stream().filter(s -> s.id() == slotId)
                .findFirst().orElseThrow(DrlProblem::notFound);
        var role = DrlSigner.requireAssigned(actor, assignment(target), slot);
        if (role == DynamicRoleCode.KHOA) {
            requireDecision(role, "drl.unit.read");
            if (target.dossier().submittedToFacultyAt() == null) throw DrlProblem.notFound();
        }
        requireDecision(role, "drl.signing.sign");
        // Replays require current access. Reconciliation checks OPEN under lock for new claims and commits.
    }

    // A historical simulated signature on either document freezes the pair for reading.
    private boolean historical(Target target) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT CASE WHEN EXISTS (
                    SELECT 1 FROM dbo.RLVanBanKy v JOIN dbo.yeu_cau_ky r ON r.phien_ban_van_ban_id=v.PhienBanVanBanID
                    WHERE v.LopDotID=? AND r.che_do_thuc_hien='STUB'
                ) THEN 1 ELSE 0 END
                """, Boolean.class, target.classroom().classRoundId()));
    }

    private void requireProvider(Target target) {
        if (historical(target)) throw DrlProblem.conflict("DRL_SIGNING_NOT_READY", "Hồ sơ lịch sử chỉ được xem.");
        if (!provider.enabled()) throw DrlProblem.publicFailure(503, "DEPENDENCY_UNAVAILABLE");
    }

    private boolean canRetry(ActiveAttempt active, UserIdentity actor) {
        return active != null && "PENDING_SAVE".equals(active.state()) && Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT CASE WHEN EXISTS (
                    SELECT 1 FROM dbo.RLLenhKy l
                    WHERE l.ID=? AND l.NguoiDungID=? AND l.HttpGoc=202 AND l.GiaiDoan='SAVE'
                        AND l.BienNhanKyID IS NOT NULL AND l.KetThuc IS NULL
                        AND NOT EXISTS (SELECT 1 FROM dbo.RLDoiSoatKy d WHERE d.LenhKyID=l.ID AND d.QuyetDinhLuc IS NULL)
                ) THEN 1 ELSE 0 END
                """, Boolean.class, Long.parseLong(active.attemptId()), actor.userId()));
    }

    private View view(UserIdentity actor, Target target, UUID accountId, String lockedEmail) {
        var slots = jdbc.query("""
                SELECT b.id,b.thu_tu_ky,b.vai_tro_nguoi_ky,b.so_trang,b.toa_do_x,b.toa_do_y,b.chieu_rong,b.chieu_cao,b.trang_thai,
                       u.ho_ten user_name,c.ho_ten staff_name,l.TrangThai attempt_state,
                       n.ten_nguoi_ky signed_name,n.thoi_diem_ky signed_at
                FROM dbo.buoc_ky b LEFT JOIN dbo.nguoi_dung u ON u.id=b.nguoi_dung_noi_bo_id
                LEFT JOIN dbo.can_bo c ON c.id=b.can_bo_id
                LEFT JOIN dbo.RLLenhKy l ON l.BuocKyID=b.id AND (l.KetThuc IS NULL OR l.TrangThai=N'SIGNED')
                LEFT JOIN dbo.bien_nhan_ky n ON n.id=l.BienNhanKyID AND l.TrangThai=N'SIGNED' AND n.duoc_chon=1
                WHERE b.yeu_cau_ky_id=? ORDER BY b.thu_tu_ky,b.id
                """, (rs, index) -> new Slot(rs.getString("id"), rs.getString("vai_tro_nguoi_ky"), rs.getObject("so_trang", Integer.class),
                rs.getObject("toa_do_x", Double.class), rs.getObject("toa_do_y", Double.class), rs.getObject("chieu_rong", Double.class),
                rs.getObject("chieu_cao", Double.class), slotState(rs.getString("trang_thai"), rs.getString("attempt_state")),
                List.of(), rs.getString("user_name") != null ? rs.getString("user_name") : rs.getString("staff_name"),
                rs.getString("signed_name"), rs.getObject("signed_at") == null ? null : DrlWire.wire(rs.getObject("signed_at", OffsetDateTime.class).toInstant())), target.document().requestId());
        ActiveAttempt active = jdbc.query("SELECT TOP(1) ID,BuocKyID,GiaiDoan,TrangThai FROM dbo.RLLenhKy WHERE YeuCauKyID=? AND KetThuc IS NULL ORDER BY ID DESC",
                (rs, index) -> new ActiveAttempt(Long.toString(rs.getLong(1)), Long.toString(rs.getLong(2)), rs.getString(3), rs.getString(4)),
                target.document().requestId()).stream().findFirst().orElse(null);
        var file = new File(Long.toString(target.document().fileId()), target.document().fileName(), "application/pdf",
                Long.toString(target.document().size()), target.document().sha256(), target.document().pageCount(), List.of("viewAttachment", "downloadPdf"));
        boolean history = historical(target);
        boolean retry = canRetry(active, actor);
        var visible = history || !provider.enabled() ? slots
                : slots.stream().map(slot -> withAction(actor, target, slot, active, retry)).toList();
        String email = null;
        if (visible.stream().anyMatch(slot -> slot.allowedActions().contains("sign"))) {
            email = lockedEmail != null ? lockedEmail : DrlSigner.previewEmail(identities, actor, accountId);
        }
        var result = new SigningDocument(Long.toString(target.classroom().classRoundId()), Long.toString(target.document().documentId()),
                Long.toString(target.document().versionId()), target.document().type(), target.document().title(), target.layoutVersion(),
                history ? "STUB" : "REAL", file, visible, List.of("viewAttachment", "downloadPdf"), active, email);
        var versions = jdbc.queryForObject("""
                SELECT r.phien_ban_ky_thuat, (SELECT TOP(1) PhienBan FROM dbo.RLLenhKy
                    WHERE YeuCauKyID=r.id ORDER BY ID DESC)
                FROM dbo.yeu_cau_ky r WHERE r.id=?
                """, (rs, i) -> new byte[][]{rs.getBytes(1), rs.getBytes(2)}, target.document().requestId());
        var recipients = target.document().slots().stream()
                .map(slot -> new Long[]{slot.userId(), slot.staffId()}).toList();
        return new View(result, "\"" + hash(List.of(result, versions, recipients, actor.userId())) + "\"");
    }

    private Slot withAction(UserIdentity actor, Target target, Slot slot, ActiveAttempt active, boolean retry) {
        if (active != null && (!retry || !active.slotId().equals(slot.slotId()))) {
            return slot;
        }
        var assigned = target.document().slots().stream()
                .filter(value -> Long.toString(value.id()).equals(slot.slotId())).findFirst().orElseThrow();
        DynamicRoleCode role;
        try {
            role = DrlSigner.requireAssigned(actor, assignment(target), assigned);
        } catch (DrlProblem unassigned) {
            return slot;
        }
        if ((active == null && !eligible(target, assigned, role)) || target.classroom().status() != RoundStatus.OPEN
                || (role == DynamicRoleCode.KHOA && !authz.checkDynamic(role, DRL, "drl.unit.read").allowed())
                || !authz.checkDynamic(role, DRL, "drl.signing.sign").allowed()) return slot;
        return new Slot(slot.slotId(), slot.signerRole(), slot.page(), slot.x(), slot.y(), slot.width(), slot.height(),
                slot.state(), List.of(active == null ? "sign" : "retrySave"), slot.assignedName(), slot.signedBy(), slot.signedAt());
    }

    private static String slotState(String stored, String attempt) {
        if ("signed".equals(stored)) return "SIGNED";
        if ("prepared".equals(stored)) return attempt == null ? "PREPARED" : attempt;
        return null;
    }

    private String fingerprint(long documentId, long slotId, String etag) {
        return hash(List.of("sign", Long.toString(documentId), Long.toString(slotId), etag, Map.of()));
    }

    private String hash(Object value) {
        try {
            return CaPdfPreflight.sha256(mapper.writeValueAsBytes(value));
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException(failure);
        }
    }
}
