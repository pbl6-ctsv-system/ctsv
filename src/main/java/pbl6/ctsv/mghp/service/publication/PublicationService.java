package pbl6.ctsv.mghp.service.publication;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.mghp.HandlerException.IntakeProblem;
import pbl6.ctsv.mghp.entity.decision.DecisionLine;
import pbl6.ctsv.mghp.entity.decision.DecisionRoot;
import pbl6.ctsv.mghp.entity.decision.DecisionVersion;
import pbl6.ctsv.mghp.entity.evaluation.EligibilityBenefit;
import pbl6.ctsv.mghp.entity.evaluation.EligibilityBenefitEvent;
import pbl6.ctsv.mghp.entity.intake.IntakeNotification;
import pbl6.ctsv.mghp.entity.intake.IntakeRecipient;
import pbl6.ctsv.mghp.entity.publication.Publication;
import pbl6.ctsv.mghp.entity.publication.PublicationResult;
import pbl6.ctsv.mghp.repository.decision.DecisionRepository;
import pbl6.ctsv.mghp.repository.evaluation.EvaluationRepository;
import pbl6.ctsv.mghp.repository.publication.PublicationRepository;
import pbl6.ctsv.mghp.service.authz.MghpActors;
import pbl6.ctsv.mghp.service.intake.ApplicationReads;
import pbl6.ctsv.mghp.service.intake.ReviewContinuationService;
import pbl6.ctsv.mghp.service.round.IntakeConfiguration;
import pbl6.ctsv.mghp.validator.publication.PublicationRules;
import pbl6.ctsv.shared.ca.CaPdfSignatureVerifier;
import pbl6.ctsv.shared.files.ManagedFiles;

import static pbl6.ctsv.mghp.validator.intake.IntakeRules.*;

@Service
@ConditionalOnProperty(name = "ctsv.mghp.applications.enabled", havingValue = "true")
public class PublicationService {

    public record Published(Map<String, Object> body, boolean created) {
    }

    public record Prepared(List<PublicationRules.DocumentProof> docs, String tag, Publication replay) {
    }

    public final PublicationRepository publicationRepository;

    public final PublicationReads reads;

    public final DecisionRepository decisions;

    public final EvaluationRepository evaluations;

    public final ReviewContinuationService continuations;

    public final IntakeConfiguration config;

    public final MghpActors access;

    public final ObjectProvider<ManagedFiles> files;

    public final Clock clock;

    public final TransactionTemplate transactions;
    private final pbl6.ctsv.mghp.service.source.MghpTrainingSourceService training;

    public PublicationService(ReviewContinuationService continuations, PublicationRepository publicationRepository,
            PublicationReads reads, DecisionRepository decisions, EvaluationRepository evaluations,
            IntakeConfiguration config, MghpActors access, ObjectProvider<ManagedFiles> files, Clock clock,
            PlatformTransactionManager manager, pbl6.ctsv.mghp.service.source.MghpTrainingSourceService training) {
        this.continuations = continuations;
        this.publicationRepository = publicationRepository;
        this.reads = reads;
        this.decisions = decisions;
        this.evaluations = evaluations;
        this.config = config;
        this.access = access;
        this.files = files;
        this.clock = clock;
        transactions = new TransactionTemplate(manager);
        this.training = training;
    }

    public Published publish(AuthAccess.Principal principal, long version, JsonNode body, String tag) {
        shape(body, List.of("code", "publicNote"));
        String code = text(body.get("code"), "code", 128, true),
                note = text(body.get("publicNote"), "publicNote", 4000, false);
        var prepared = transactions.execute(s -> {
            access.management(principal);
            if (tag == null)
                throw new IntakeProblem(428, "PRECONDITION_REQUIRED", "If-Match");
            var old = publicationRepository.publication(version);
            if (old != null) {
                same(old, code, note);
                return new Prepared(List.of(), null, old);
            }
            var context = reads.context(version);
            ApplicationReads.matchTag(context.tag(), tag);
            if (!Boolean.TRUE.equals(context.body().get("canPublish")))
                throw IntakeProblem.conflict("PUBLICATION_NOT_READY");
            return new Prepared(publicationRepository.proofs(version), context.tag(), null);
        });
        if (prepared.replay != null)
            return new Published(reads.publication(prepared.replay), false);
        // Network happens between short SQL transactions. No signing or CA call occurs
        // here.
        var storage = files.getIfAvailable();
        if (storage == null)
            throw new IntakeProblem(503, "DEPENDENCY_UNAVAILABLE", "file");
        for (var doc : prepared.docs) {
            var first = doc.steps().getFirst();
            var output = doc.steps().getLast();
            var prior = storage.read(first.file());
            var pdf = storage.read(output.file());
            var before = CaPdfSignatureVerifier.verify(prior.bytes());
            var checked = CaPdfSignatureVerifier.verify(pdf.bytes());
            // Two workflow steps do not imply exactly two embedded signatures: the source
            // may already be signed.
            if (!Objects.equals(prior.sha256(), first.outputHash())
                    || !Objects.equals(pdf.sha256(), output.outputHash()) || !before.cryptoVerified()
                    || !checked.cryptoVerified() || checked.signatures().size() != before.signatures().size() + 1
                    || !checked.signatures().subList(0, before.signatures().size()).equals(before.signatures())
                    || pdf.bytes().length <= prior.bytes().length
                    || !Arrays.equals(prior.bytes(), Arrays.copyOf(pdf.bytes(), prior.bytes().length)))
                throw IntakeProblem.conflict("PUBLICATION_PDF_INVALID");
        }
        return transactions.execute(s -> {
            var actor = access.management(principal);
            config.lockWrites();
            var v = decisions.find(DecisionVersion.class, version);
            var root = decisions.find(DecisionRoot.class, v.rootId);
            config.lock(root.roundId);
            decisions.lockRoot(root.id);
            decisions.refresh(v);
            var old = publicationRepository.publication(version);
            if (old != null) {
                same(old, code, note);
                return new Published(reads.publication(old), false);
            }
            var current = reads.context(version);
            ApplicationReads.matchTag(current.tag(), prepared.tag);
            if (!Boolean.TRUE.equals(current.body().get("canPublish"))
                    || !prepared.docs.equals(publicationRepository.proofs(version)))
                throw IntakeProblem.conflict("PUBLICATION_NOT_READY");
            if (!publicationRepository.findCongBoForPublicationPublish(code).isEmpty())
                throw IntakeProblem.conflict("PUBLICATION_CONFLICT");
            var lines = decisions.children(DecisionLine.class, "versionId", version);
            var recognized = new java.util.HashMap<Long, Long>();
            for (var line : lines) {
                Long program = recognizedProgram(line);
                recognized.put(line.studentId, pbl6.ctsv.mghp.validator.decision.DecisionRules.sourceGroupProgram(
                        recognized.get(line.studentId), program, true));
                boolean duplicate = decisions.studentPublished(line.studentId, line.semesterId, line.scope)
                        || publicationRepository.hasCurrentStudentResult(line.studentId, line.semesterId, line.scope);
                if (duplicate)
                    throw IntakeProblem.conflict("PUBLICATION_CONFLICT");
            }
            var now = clock.instant().atOffset(ZoneOffset.UTC);
            var pub = new Publication();
            pub.versionId = version;
            pub.code = code;
            pub.note = note;
            pub.hash = v.hash;
            pub.actor = actor.userId();
            pub.createdAt = now;
            pub.publishedAt = now;
            for (var doc : prepared.docs) {
                var output = doc.steps().getLast();
                if (doc.type().equals("bien_ban")) {
                    pub.minutesFile = output.file();
                    pub.minutesHash = output.outputHash();
                }
                else {
                    pub.decisionFile = output.file();
                    pub.decisionHash = output.outputHash();
                }
            }
            publicationRepository.save(pub);
            for (var line : lines)
                apply(line, pub, actor.userId(), now);
            notify(pub, lines, actor.userId(), now);
            for (var deferred : publicationRepository.findPhienBanHoSoForPublicationPublish(version))
                continuations.notify(((Number) deferred.get("root")).longValue(), actor.userId(),
                        "Hồ sơ chờ xét đợt sau",
                        "Hội đồng đã công bố kết quả chờ xét đợt sau. Xem lý do và theo dõi đợt tiếp nhận trên hồ sơ của bạn.");
            evaluations.audit(actor.userId(), "MGHP_PUBLICATION", "mghp_cong_bo", pub.id,
                    "Công bố đúng bộ đã ký; quyền/kết quả và outbox cùng giao dịch.");
            return new Published(reads.publication(pub), true);
        });
    }

    public void same(Publication old, String code, String note) {
        if (!PublicationRules.sameCommand(old.code, old.note, code, note))
            throw IntakeProblem.conflict("PUBLICATION_CONFLICT");
    }

    public void apply(DecisionLine line, Publication pub, long actor, OffsetDateTime now) {
        var policy = config.policy(line.policyVersionId);
        long policyId = Long.parseLong(policy.get("policyId").toString());
        Long programId = recognizedProgram(line);
        var found = line.processId == null ? publicationRepository.benefitsForStudent(line.studentId, policyId, line.scope)
                : publicationRepository.benefits(line.processId, policyId, line.scope);
        if (line.processId == null && found.size() > 1) throw IntakeProblem.conflict("PUBLICATION_CONFLICT");
        EligibilityBenefit benefit;
        if (found.isEmpty()) {
            benefit = new EligibilityBenefit();
            benefit.code = "MGHP-QH-" + UUID.randomUUID();
            benefit.studentId = line.studentId;
            benefit.processId = line.processId;
            benefit.programId = programId;
            benefit.policyId = policyId;
            benefit.scopeCode = line.scope;
            benefit.submissionId = line.submissionId;
            benefit.createdAt = now;
            benefit.from = line.from;
            benefit.to = line.to;
            benefit.policyVersionId = line.policyVersionId;
            benefit.decisionLineId = line.id;
            benefit.startSemesterId = line.semesterId;
            benefit.endSemesterId = line.semesterId;
            benefit.rate = line.rate;
            benefit.status = "active";
            benefit.cycleStatus = "unverified";
            benefit.reviewReason = "Cần xác minh chu kỳ rà soát trước kỳ tiếp theo.";
            benefit.updatedAt = now;
            publicationRepository.save(benefit);
        }
        else {
            benefit = found.getFirst();
            boolean sameSource = Objects.equals(line.benefitId, benefit.id);
            if (!sameSource && line.processId == null && line.benefitId == null)
                sameSource = publicationRepository.sameBenefitRoot(benefit.id, line.submissionId);
            if (!sameSource || !Objects.equals(benefit.studentId, line.studentId))
                throw IntakeProblem.conflict("PUBLICATION_CONFLICT");
            benefit.updatedAt = now;
        }
        var prior = evaluations.events(benefit.id);
        var ev = new EligibilityBenefitEvent();
        ev.benefitId = benefit.id;
        ev.type = "granted";
        ev.decisionLineId = line.id;
        ev.effectiveOn = line.from;
        ev.reason = "Công bố " + pub.code;
        ev.actor = actor;
        ev.at = now;
        ev.revision = prior.isEmpty() ? 1 : prior.getFirst().revision + 1;
        ev.previousId = prior.isEmpty() ? null : prior.getFirst().id;
        ev.from = line.from;
        ev.to = line.to;
        ev.rate = line.rate;
        ev.state = "active";
        ev.startSemesterId = line.semesterId;
        ev.endSemesterId = line.semesterId;
        publicationRepository.save(ev);
        var result = new PublicationResult();
        result.code = "MGHP-KQ-" + (line.processId == null ? "SV-" + line.studentId : line.processId) + "-" + line.semesterId + "-" + UUID.randomUUID();
        result.revision = 1;
        result.studentId = line.studentId;
        result.processId = line.processId;
        result.programId = programId;
        result.semesterId = line.semesterId;
        result.scope = line.scope;
        result.policyVersionId = line.policyVersionId;
        result.lineId = line.id;
        result.benefitId = benefit.id;
        result.evaluationId = line.evaluationId;
        result.type = "granted";
        result.operation = "apply";
        result.rate = line.rate;
        result.current = true;
        result.state = "published";
        result.effectiveOn = line.from;
        result.from = line.from;
        result.to = line.to;
        result.timeScope = line.timeScope;
        result.accountingState = "pending";
        result.createdAt = now;
        publicationRepository.save(result);
        publicationRepository.insertRecordsForPublicationApply(PublicationWorker.values("he_thong_nguon", "CTSV",
                "su_kien_id", UUID.randomUUID().toString(), "cong_bo_id", pub.id, "loai_doi_tuong", "mghp_result",
                "ma_doi_tuong", result.code, "lan_sua_doi_nguon", result.revision, "sha256_du_lieu_gui", pub.hash,
                "ket_qua_hoc_ky_nguon_id", result.id, "phien_ban_bo_chieu", "ctsv-p12-v1", "trang_thai", "pending",
                "so_lan_thu", 0, "thoi_diem_tiep_nhan", now));
    }

    private Long recognizedProgram(DecisionLine line) {
        var evaluation = evaluations.evaluation(line.evaluationId);
        Long program = training.program(evaluation.programId, evaluation.processId);
        if (program == null) throw IntakeProblem.conflict("BENEFIT_PROGRAM_UNVERIFIED");
        training.requireProgram(line.studentId, program);
        return program;
    }

    public void notify(Publication pub, List<DecisionLine> lines, long actor, OffsetDateTime now) {
        // One notice per affected student; no recipient receives another student's result
        // data.
        for (long student : lines.stream().map(l -> l.studentId).distinct().toList()) {
            var owner = publicationRepository.findSinhVienForPublicationNotify(student).get("id");
            if (owner == null)
                continue;
            var n = new IntakeNotification();
            n.module = "MGHP";
            n.title = "Đã công bố kết quả MGHP";
            n.content = "Kết quả của bạn đã được công bố. Xem mức và khoảng hưởng trên CTSV.";
            n.category = "publication";
            n.objectType = "mghp_cong_bo";
            n.objectId = pub.id.toString();
            n.actionUrl = "/mghp/ket-qua-cua-toi";
            n.status = "published";
            n.createdBy = actor;
            n.publishedAt = now;
            n.createdAt = now;
            publicationRepository.save(n);
            var recipient = new IntakeRecipient();
            recipient.notificationId = n.id;
            recipient.userId = ((Number) owner).longValue();
            recipient.createdAt = now;
            publicationRepository.save(recipient);
        }
    }

}
