package pbl6.ctsv.mghp.service.signing;

import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.mghp.HandlerException.IntakeProblem;
import pbl6.ctsv.mghp.config.SigningOptions;
import pbl6.ctsv.mghp.dto.intake.ApplicationDetail;
import pbl6.ctsv.mghp.dto.round.RoundSearch;
import pbl6.ctsv.mghp.entity.signing.SigningDocumentVersion;
import pbl6.ctsv.mghp.entity.signing.SigningRequest;
import pbl6.ctsv.mghp.entity.signing.SigningStep;
import pbl6.ctsv.mghp.repository.signing.SigningRepository;
import pbl6.ctsv.mghp.service.round.IntakeConfiguration;
import pbl6.ctsv.mghp.validator.signing.SigningRules;
import pbl6.ctsv.shared.ca.CaFailure;
import pbl6.ctsv.shared.ca.CaPdfPreflight;
import pbl6.ctsv.shared.files.FileProblem;
import pbl6.ctsv.shared.files.ManagedFiles;

import static pbl6.ctsv.mghp.validator.intake.IntakeRules.*;

@Service
@ConditionalOnProperty(name = "ctsv.mghp.signing.enabled", havingValue = "true")
public class SigningService {

    public record Created(ApplicationDetail detail, boolean created) {
    }

    public final SigningSupportJournal journal;

    public final SigningRepository signingRepository;

    public final SigningAccess access;

    public final SigningDocuments docs;

    public final SigningReads reads;

    public final SigningOptions options;

    public final IntakeConfiguration config;

    public final ManagedFiles files;

    public final TransactionTemplate transactions;

    public SigningService(SigningRepository signingRepository, SigningAccess access, SigningDocuments docs,
            SigningReads reads, SigningOptions options, IntakeConfiguration config, ManagedFiles files,
            PlatformTransactionManager manager, SigningSupportJournal journal) {
        this.journal = journal;
        this.signingRepository = signingRepository;
        this.access = access;
        this.docs = docs;
        this.reads = reads;
        this.options = options;
        this.config = config;
        this.files = files;
        transactions = new TransactionTemplate(manager);
    }

    public Created prepare(AuthAccess.Principal principal, long version, JsonNode body) {
        var actor = access.specialist(principal);
        shape(body, List.of());
        config.lockWrites();
        var link = signingRepository.link(version);
        if (!"current".equals(link.state))
            throw IntakeProblem.conflict("SIGNING_NOT_READY");
        var old = signingRepository.request(version);
        if (old != null)
            return new Created(reads.request(old.id, actor.userId()), false);
        if (!signingRepository.minutesCompleted(link))
            throw IntakeProblem.conflict("MINUTES_NOT_COMPLETED");
        var plan = options.plan(link.minutesId != null);
        for (var signer : plan.signers()) {
            if (!access.canSignStep(signer.user(), signer.role())) {
                // These identities come from server configuration, not from the caller.
                // Stale recipients must not be reported as the preparer's permission loss.
                throw new IntakeProblem(503, "SIGNING_CONFIGURATION_REQUIRED", "request");
            }
        }
        var q = new SigningRequest();
        q.code = UUID.randomUUID();
        q.versionId = version;
        q.providerId = plan.provider();
        q.category = plan.category();
        q.mode = plan.mode();
        q.authority = "send_for_selected_signer";
        q.state = "prepared";
        q.actor = actor.userId();
        q.createdAt = docs.now();
        q.adapter = "ctsv-p11-v1";
        signingRepository.save(q);
        int order = 1;
        for (var s : plan.signers()) {
            var step = new SigningStep();
            step.requestId = q.id;
            step.userId = s.user();
            step.role = s.role();
            step.order = order++;
            step.email = s.email();
            step.state = "waiting";
            step.createdAt = docs.now();
            signingRepository.save(step);
            signingRepository.authorization(step, s.authority(), actor.userId());
        }
        signingRepository.audit(actor.userId(), "SIGNING_PLAN_CREATE", version, "Kế hoạch " + plan.mode());
        long first = plan.signers().getFirst().user();
        if (first != actor.userId())
            signingRepository.notify(q.id, actor.userId(), List.of(first), "Văn bản đang chờ bạn ký",
                    "Vui lòng mở đúng tài liệu và chủ động ký bước của mình.");
        return new Created(reads.request(q.id, actor.userId()), true);
    }

    public ApplicationDetail read(AuthAccess.Principal p, long id) {
        var i = access.actor(p);
        return reads.request(id, i.userId());
    }

    public ApplicationDetail list(AuthAccess.Principal p, String status, boolean mine, int page, int size,
            String view) {
        return list(p, status, mine, page, size, view, RoundSearch.ALL);
    }

    public ApplicationDetail list(AuthAccess.Principal p, String status, boolean mine, int page, int size, String view,
            RoundSearch filter) {
        var i = access.actor(p);
        if (status != null && !Set
            .of("prepared", "queued", "signing", "waiting_next", "failed", "unknown", "needs_support", "refused",
                    "completed", "not_prepared")
            .contains(status))
            throw IntakeProblem.invalid("status");
        return reads.list(i.userId(), status, mine, page, size, view, filter);
    }

    public record Input(long file, String hash, String tag) {
    }

    public ApplicationDetail enqueue(AuthAccess.Principal principal, long id, JsonNode body, String tag) {
        shape(body, List.of("geometry", "confirmReviewed"));
        if (!body.get("confirmReviewed").isBoolean())
            throw IntakeProblem.invalid("confirmReviewed");
        var g = body.get("geometry");
        shape(g, List.of("page", "x", "y", "width", "height"));
        if (!g.get("page").canConvertToInt() || !g.get("page").isIntegralNumber())
            throw IntakeProblem.invalid("geometry.page");
        double[] v = new double[4];
        int n = 0;
        for (String field : List.of("x", "y", "width", "height")) {
            if (!g.get(field).isNumber() || !Double.isFinite(g.get(field).doubleValue()))
                throw IntakeProblem.invalid("geometry." + field);
            v[n++] = g.get(field).doubleValue();
        }
        var box = new CaPdfPreflight.Box(g.get("page").asInt(), v[0], v[1], v[2], v[3]);
        Input input = transactions.execute(s -> {
            var actor = access.actor(principal);
            config.lockWrites();
            var q = signingRepository.lock(id);
            var snapshot = reads.request(id, actor.userId());
            SigningDocuments.tag(tag, snapshot.tag());
            var step = reads.current(q);
            guard(q, step, actor.userId(), body.get("confirmReviewed").asBoolean());
            long file = signingRepository.input(q);
            return new Input(file, files.describe(file).sha256(), snapshot.tag());
        });
        // Download and geometry parsing outside SQL. A second CAS below prevents a stale
        // input/ACK.
        FileProblem readFailure = null;
        try {
            var pdf = files.read(input.file());
            try {
                CaPdfPreflight.inspect(pdf.bytes(), box);
            }
            catch (CaFailure f) {
                throw IntakeProblem.invalid("geometry");
            }
        }
        catch (FileProblem failure) {
            readFailure = failure;
        }
        var technicalFailure = readFailure;
        return transactions.execute(s -> {
            var actor = access.actor(principal);
            config.lockWrites();
            var q = signingRepository.lock(id);
            SigningDocuments.tag(input.tag(), reads.request(id, actor.userId()).tag());
            var step = reads.current(q);
            guard(q, step, actor.userId(), body.get("confirmReviewed").asBoolean());
            if (signingRepository.input(q) != input.file()
                    || !files.describe(input.file()).sha256().equals(input.hash()))
                throw new IntakeProblem(412, "VERSION_CONFLICT", "If-Match");
            step.page = box.page();
            step.x = BigDecimal.valueOf(box.x());
            step.y = BigDecimal.valueOf(box.y());
            step.width = BigDecimal.valueOf(box.width());
            step.height = BigDecimal.valueOf(box.height());
            step.state = "queued";
            step.updatedAt = docs.now();
            q.state = "queued";
            q.startedAt = q.startedAt == null ? docs.now() : q.startedAt;
            if ("pho_phong".equals(step.role))
                signingRepository.acknowledge(signingRepository.find(SigningDocumentVersion.class, q.versionId),
                        actor.userId(), input.hash());
            signingRepository.enqueue(q, step, principal, input.file(), input.hash());
            signingRepository.audit(actor.userId(), "SIGNING_CONFIRM", q.versionId,
                    "Người ký xác nhận đúng PDF và vùng ký");
            signingRepository.refresh(q);
            if (technicalFailure != null) {
                var work = signingRepository.work(id);
                var evidence = journal.capture(work, null, "storage", technicalFailure);
                signingRepository.error(work, null, "failed", evidence.error().code(), false);
                journal.persist(evidence);
            }
            return reads.request(id, actor.userId());
        });
    }

    public void guard(SigningRequest q, SigningStep step, long user, boolean ack) {
        if (step == null)
            throw IntakeProblem.conflict("SIGNING_NOT_READY");
        if (!Objects.equals(step.userId, user))
            throw IntakeProblem.conflict("SIGNING_STEP_NOT_READY");
        access.require(user, step.role);
        SigningRules.canAct(user, step.userId, step.state, step.order, reads.current(q).order,
                signingRepository.minutesCompleted(signingRepository.link(q.versionId)));
        if (!Set.of("prepared", "waiting_next").contains(q.state)
                || !"current".equals(signingRepository.link(q.versionId).state) || !signingRepository.authorized(step))
            throw IntakeProblem.conflict("SIGNING_NOT_READY");
        if ("pho_phong".equals(step.role) != ack)
            throw IntakeProblem.invalid("confirmReviewed");
    }

    public ApplicationDetail reconcile(AuthAccess.Principal principal, long id, JsonNode body, String tag) {
        var actor = access.actor(principal);
        var q = signingRepository.find(SigningRequest.class, id);
        access.requireRead(actor.userId(), q.versionId);
        throw new IntakeProblem(410, "SIGNING_SUPPORT_MANUAL_ONLY", "request");
    }

}
