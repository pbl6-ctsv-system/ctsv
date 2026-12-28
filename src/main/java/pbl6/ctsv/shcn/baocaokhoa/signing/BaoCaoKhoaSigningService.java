package pbl6.ctsv.shcn.baocaokhoa.signing;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.*;
import org.springframework.transaction.*;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.shared.ca.*;
import pbl6.ctsv.shared.files.*;
import pbl6.ctsv.shcn.baocaokhoa.dto.BaoCaoKhoaDtos.Context;
import pbl6.ctsv.shcn.baocaokhoa.dto.BaoCaoKhoaSigningDtos.*;
import pbl6.ctsv.shcn.baocaokhoa.exception.BaoCaoKhoaFailure;
import pbl6.ctsv.shcn.baocaokhoa.pdf.BaoCaoKhoaPdfGenerator;
import pbl6.ctsv.shcn.baocaokhoa.repository.BaoCaoKhoaRepository;
import pbl6.ctsv.shcn.baocaokhoa.service.BaoCaoKhoaSnapshot;
import pbl6.ctsv.shcn.baocaokhoa.service.BaoCaoKhoaVisibility;
import pbl6.ctsv.shcn.shared.signing.PhanCongSigningOptions;
import pbl6.ctsv.shcn.shared.signing.PhanCongSigningGateway;
import pbl6.ctsv.shcn.xemlich.repository.XemLichRepository;
import static pbl6.ctsv.shcn.baocaokhoa.signing.BaoCaoKhoaSigningRepository.*;

/** Snapshot/CAS transactions surround rendering and storage; dispatch follows durable consent. */
public final class BaoCaoKhoaSigningService {
    private final TransactionTemplate tx;
    private final FoundationAccess identities;
    private final BaoCaoKhoaSigningAccess access;
    private final BaoCaoKhoaRepository reports;
    private final XemLichRepository participants;
    private final BaoCaoKhoaSigningRepository repo;
    private final BaoCaoKhoaPdfGenerator pdf;
    private final ManagedFiles files;
    private final PhanCongSigningGateway ca;
    private final PhanCongSigningOptions options;
    private final LongConsumer dispatch;
    private final ObjectMapper json;
    private final Clock clock;

    public BaoCaoKhoaSigningService(PlatformTransactionManager manager, FoundationAccess identities,
            BaoCaoKhoaSigningAccess access, BaoCaoKhoaRepository reports, XemLichRepository participants,
            BaoCaoKhoaSigningRepository repo, BaoCaoKhoaPdfGenerator pdf, ManagedFiles files,
            PhanCongSigningGateway ca, PhanCongSigningOptions options, LongConsumer dispatch, ObjectMapper json,
            Clock clock) {
        tx = new TransactionTemplate(manager);
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_SERIALIZABLE);
        this.identities = identities;
        this.access = access;
        this.reports = reports;
        this.participants = participants;
        this.repo = repo;
        this.pdf = pdf;
        this.files = files;
        this.ca = ca;
        this.options = options;
        this.dispatch = dispatch;
        this.json = json;
        this.clock = clock;
    }

    private static BaoCaoKhoaFailure conflict(String code) {
        return new BaoCaoKhoaFailure(409, code);
    }

    private record Frame(long id, byte[] version, String state, Context context,
            BaoCaoKhoaSigningAccess.Actor actor, BaoCaoKhoaPdfGenerator.Spec spec, String hash,
            DocVersionRow doc) {
    }

    private Frame load(AuthAccess.Principal principal, long id, byte[] version, int order) {
        var who = identities.identify(principal, true);
        var permissions = reports.permissions(who);
        var row = reports.find(id, true);
        if (row == null)
            throw new BaoCaoKhoaFailure(404, "NOT_FOUND");
        var context = reports.context(participants.source(), row.getMaDot(), row.getMaKhoa());
        if (context == null)
            throw new BaoCaoKhoaFailure(404, "NOT_FOUND");
        var actor = access.actor(who, context);
        boolean prepare = permissions.prepare()
                && reports.secretaryScopes(who, participants.source()).contains(context.maKhoa());
        if (!BaoCaoKhoaVisibility.allowed(row.getTrangThai(),
                repo.facultyReader(who, participants.source(), context.maKhoa()), prepare,
                permissions.specialist()))
            throw new BaoCaoKhoaFailure(404, "NOT_FOUND");
        if (order > 0)
            access.require(actor, order);
        else if (!actor.read() && !actor.first() && !actor.second())
            throw new BaoCaoKhoaFailure(404, "NOT_FOUND");
        if (order <= 0 && !actor.first() && !actor.second()
                && !"HOAN_TAT_DA_GUI_CTSV".equals(row.getTrangThai())) {
            // Readers in the faculty can inspect drafts; global CTSV readers cannot.
            if (!reports.permissions(who).read()
                    || !repo.facultyReader(who, participants.source(), row.getMaKhoa()))
                throw new BaoCaoKhoaFailure(404, "NOT_FOUND");
        }
        if (!"DA_PHAT_HANH".equals(context.trangThaiDot()))
            throw new BaoCaoKhoaFailure(order > 0 ? 409 : 404,
                    order > 0 ? "SHCN_DOT_CHUA_PHAT_HANH" : "NOT_FOUND");
        if (version != null && !Arrays.equals(version, row.getPhienBanGhi()))
            throw conflict("VERSION_CONFLICT");
        var storedSummary = reports.object(row.getMucITongHop());
        var summary = BaoCaoKhoaSnapshot.resolved(storedSummary, context);
        var content = reports.content(row.getMucIiNoiDung());
        var data = json.createObjectNode();
        data.set("mucITongHop", summary);
        data.set("mucIiNoiDung", json.valueToTree(content));
        String hash = dataHash(data, json);
        var document = repo.latestDocument(id).orElse(null);
        if (!"DANG_SOAN".equals(row.getTrangThai()) && document != null) {
            // Accepted legacy consent stays bound to its original data/PDF, including a formerly blank meeting number.
            // A draft must regenerate its PDF with the fallback before its first consent.
            data.set("mucITongHop", storedSummary);
            String storedHash = dataHash(data, json);
            if (storedHash.equals(document.dataHash()))
                hash = storedHash;
        }
        return new Frame(id, row.getPhienBanGhi(), row.getTrangThai(), context, actor,
                new BaoCaoKhoaPdfGenerator.Spec(context, summary, content, clock.instant()), hash, document);
    }

    /** Reuse the frame authorized in this transaction; never enter Auth REQUIRES_NEW after writes. */
    private Frame reloadSaved(Frame frame) {
        var saved = reports.find(frame.id(), true);
        if (saved == null)
            throw new BaoCaoKhoaFailure(404, "NOT_FOUND");
        return new Frame(frame.id(), saved.getPhienBanGhi(), saved.getTrangThai(), frame.context(),
                frame.actor(), frame.spec(), frame.hash(), repo.latestDocument(frame.id()).orElse(null));
    }

    public static String dataHash(JsonNode value, ObjectMapper json) {
        try {
            return CaPdfPreflight.sha256(json.writeValueAsBytes(canonical(value)));
        } catch (java.io.IOException e) {
            throw BaoCaoKhoaFailure.unavailable();
        }
    }

    private static JsonNode canonical(JsonNode value) {
        if (value.isObject()) {
            var out = JsonNodeFactory.instance.objectNode();
            var keys = new TreeSet<String>();
            value.fieldNames().forEachRemaining(keys::add);
            for (String key : keys)
                out.set(key, canonical(value.get(key)));
            return out;
        }
        if (value.isArray()) {
            var out = JsonNodeFactory.instance.arrayNode();
            value.forEach(n -> out.add(canonical(n)));
            return out;
        }
        return value;
    }

    private void drafting(Frame frame) {
        if (!"DANG_SOAN".equals(frame.state()))
            throw conflict("SHCN_BAO_CAO_KHOA_DA_KHOA");
    }

    public HoSoKy preview(AuthAccess.Principal principal, long id, Supplier<Version> input) {
        var before = Objects.requireNonNull(tx.execute(s -> {
            var f = load(principal, id, input.get().version(), 1);
            drafting(f);
            return f;
        }));
        if (files == null)
            throw FileProblem.unavailable();
        byte[] bytes = pdf.render(before.spec());
        var stored = files.store(UUID.randomUUID(), before.actor().userId(), bytes,
                "bao-cao-khoa-" + id + ".pdf");
        if (!stored.ready() || !Objects.equals(stored.owner(), before.actor().userId())
                || !CaPdfPreflight.sha256(bytes).equals(stored.sha256()))
            throw conflict("FILE_NOT_READY");
        var result = tx.execute(s -> {
            var fresh = load(principal, id, before.version(), 1);
            drafting(fresh);
            if (!fresh.hash().equals(before.hash()))
                throw conflict("VERSION_CONFLICT");
            repo.preview(id, fresh.version(), fresh.actor().userId(), stored.id(), fresh.hash(),
                    BaoCaoKhoaPdfGenerator.TITLE);
            repo.audit(fresh.actor().userId(), "XEM_TRUOC_PDF_BAO_CAO_KHOA", id);
            return compose(reloadSaved(fresh));
        });
        return hydrate(result);
    }

    public HoSoKy get(AuthAccess.Principal principal, long id, Runnable validation) {
        return hydrate(tx.execute(s -> {
            validation.run();
            return compose(load(principal, id, null, 0));
        }));
    }

    private record Prepared(Frame frame, Sign command, long file, RequestRow request, StepRow first,
            PhanCongSigningOptions.ResolvedPlan plan) {
    }

    public HoSoKy sign(AuthAccess.Principal principal, long id, int order, Supplier<Sign> input) {
        if (order != 1 && order != 2)
            throw new IllegalArgumentException("step");
        var before = Objects.requireNonNull(tx.execute(s -> {
            var command = input.get();
            var f = load(principal, id, command.version(), order);
            ready(f, order);
            var q = repo.requestByVersion(f.doc().id()).orElse(null);
            checkRequest(f, q, order);
            long file = order == 1 ? f.doc().inputFileId()
                    : repo.output(q.id(), 1).orElseThrow(() -> conflict("SIGNING_NOT_READY"));
            return new Prepared(f, command, file, q, order == 2 ? repo.step(q.id(), 1) : null,
                    options.resolveStep(order, repo.profile(participants.source(), f.actor().userId())));
        }));
        if (files == null)
            throw FileProblem.unavailable();
        var source = files.read(before.file());
        var box = before.command().box(BaoCaoKhoaSigningPdf.pages(source.bytes()));
        try {
            if (CaPdfPreflight.inspect(source.bytes(), box).existingSignatures() != order - 1)
                throw new CaFailure("PDF_INVALID");
        } catch (CaFailure e) {
            throw new BaoCaoKhoaFailure(400,
                    "PDF_GEOMETRY_INVALID".equals(e.code()) ? "CA_GEOMETRY_INVALID" : e.code());
        }
        if (!source.sha256().equals(CaPdfPreflight.sha256(source.bytes()))
                || order == 1 && !source.sha256().equals(before.frame().doc().inputHash()))
            throw conflict("FILE_NOT_READY");
        if (order == 2) {
            if (BaoCaoKhoaSigningPdf.overlap(before.first().box(), box))
                throw new BaoCaoKhoaFailure(400, "CA_GEOMETRY_OVERLAP");
            if (!CaPdfSignatureVerifier.verify(source.bytes()).cryptoVerified())
                throw conflict("CA_SOURCE_SIGNATURE_INVALID");
            try {
                BaoCaoKhoaSigningCertificates.distinct(before.first(), BaoCaoKhoaSigningCertificates.resolve(ca,
                        before.plan().signerEmail(), clock.instant()));
            } catch (CaFailure e) {
                if ("CA_SIGNERS_NOT_DISTINCT".equals(e.code()))
                    throw conflict(e.code());
                throw e;
            }
        }
        var accepted = tx.execute(s -> {
            var f = load(principal, id, before.frame().version(), order);
            ready(f, order);
            if (!f.hash().equals(before.frame().hash()) || f.doc().id() != before.frame().doc().id())
                throw conflict("VERSION_CONFLICT");
            var q = repo.requestByVersion(f.doc().id()).orElse(null);
            checkRequest(f, q, order);
            var plan = options.resolveStep(order, repo.profile(participants.source(), f.actor().userId()));
            if (!plan.equals(before.plan()))
                throw conflict("SIGNING_NOT_READY");
            if (q == null)
                q = repo.lockRequest(repo.prepare(f.doc(), f.actor().userId(), plan));
            var step = repo.step(q.id(), order);
            if (!q.mode().equals(plan.mode()) || q.providerId() != plan.providerId()
                    || !q.categoryId().equals(plan.categoryId()))
                throw conflict("SIGNING_NOT_READY");
            if (order == 2) {
                if (repo.output(q.id(), 1).orElseThrow() != before.file())
                    throw conflict("VERSION_CONFLICT");
                var first = repo.step(q.id(), 1);
                if (BaoCaoKhoaSigningPdf.overlap(first.box(), box))
                    throw new BaoCaoKhoaFailure(400, "CA_GEOMETRY_OVERLAP");
                if (plan.signerEmail().equalsIgnoreCase(first.email()))
                    throw conflict("CA_SIGNERS_NOT_DISTINCT");
            }
            // V80 freezes recommendation selection as soon as first consent leaves DANG_SOAN.
            // Prepare the full set under the report lock, in the same transaction as enqueue.
            if (order == 1)
                reports.forwardAllOriginals(f.context().dotId(), f.context().maKhoa(), f.actor().userId(),
                        OffsetDateTime.now(clock));
            repo.enqueue(id, f.version(), q, step, f.actor().userId(), f.actor().code(), plan, box, principal,
                    source.id(), source.sha256());
            repo.audit(f.actor().userId(),
                    order == 1 ? "THU_KY_XAC_NHAN_KY_BAO_CAO_KHOA" : "TRUONG_KHOA_XAC_NHAN_KY_GUI_CTSV", id);
            return Map.entry(compose(reloadSaved(f)), q.id());
        });
        start(accepted.getValue());
        return hydrate(accepted.getKey());
    }

    private void ready(Frame f, int order) {
        if (!(order == 1 ? "DANG_SOAN" : "CHO_TRUONG_KHOA_KY").equals(f.state()))
            throw conflict("SIGNING_NOT_READY");
        if (f.doc() == null || !f.hash().equals(f.doc().dataHash()))
            throw conflict("SHCN_NOI_DUNG_DA_THAY_DOI_CAN_XEM_LAI_PDF");
    }

    private void checkRequest(Frame f, RequestRow q, int order) {
        if (q == null) {
            if (order == 2)
                throw conflict("SIGNING_NOT_READY");
            return;
        }
        if (!"prepared".equals(q.state()))
            throw conflict("SIGNING_NOT_READY");
        var steps = repo.steps(q.id());
        var target = steps.get(order - 1);
        if (target.userId() != null && !Objects.equals(target.userId(), f.actor().userId())
                || !Set.of("waiting", "pending").contains(target.state())
                || order == 2 && (!"completed".equals(steps.getFirst().state()) || q.externalId() == null))
            throw conflict("SIGNING_NOT_READY");
    }

    public HoSoKy reconcile(AuthAccess.Principal principal, long id, Supplier<Version> input) {
        var accepted = tx.execute(s -> {
            var f = load(principal, id, input.get().version(), 0);
            if (f.doc() == null)
                throw conflict("RECONCILIATION_UNAVAILABLE");
            var q = repo.requestByVersion(f.doc().id())
                    .orElseThrow(() -> conflict("RECONCILIATION_UNAVAILABLE"));
            var work = repo.latestWork(q.id()).orElseThrow(() -> conflict("RECONCILIATION_UNAVAILABLE"));
            var step = repo.steps(q.id()).stream().filter(b -> b.id() == work.stepId()).findFirst()
                    .orElseThrow(() -> conflict("SIGNING_NOT_READY"));
            access.require(f.actor(), step.order());
            if (!Objects.equals(step.userId(), f.actor().userId()))
                throw new BaoCaoKhoaFailure(403, "FORBIDDEN");
            repo.resume(id, f.version(), work);
            repo.audit(f.actor().userId(), "DOI_SOAT_KY_BAO_CAO_KHOA", id);
            return Map.entry(compose(reloadSaved(f)), q.id());
        });
        start(accepted.getValue());
        return hydrate(accepted.getKey());
    }

    private void start(long request) {
        try {
            dispatch.accept(request);
        } catch (RejectedExecutionException e) {
            org.slf4j.LoggerFactory.getLogger(getClass()).warn("Faculty signing request {} remains queued",
                    request);
        }
    }

    private HoSoKy compose(Frame f) {
        var q = f.doc() == null ? null : repo.requestByVersion(f.doc().id()).orElse(null);
        var steps = q == null ? List.<StepRow>of() : repo.steps(q.id());
        var work = q == null ? Optional.<WorkRow>empty() : repo.latestWork(q.id());
        boolean reconcile = work.isPresent() && repo.canReconcile(work.get())
                && steps.stream()
                        .anyMatch(s -> s.id() == work.get().stepId()
                                && Objects.equals(s.userId(), f.actor().userId())
                                && (s.order() == 1 ? f.actor().first() : f.actor().second()));
        boolean prepared = q == null || "prepared".equals(q.state());
        return new HoSoKy(Long.toString(f.id()), Base64.getEncoder().encodeToString(f.version()), f.state(),
                f.doc() == null ? null : f.doc().dataHash(),
                f.doc() == null ? null : placeholder(f.doc().inputFileId()),
                q == null ? null
                        : repo.output(q.id(), 1).map(BaoCaoKhoaSigningService::placeholder).orElse(null),
                q == null ? null
                        : repo.output(q.id(), 2).map(BaoCaoKhoaSigningService::placeholder).orElse(null),
                q == null ? null : Long.toString(q.id()), q == null ? null : q.state(),
                q == null ? null : q.error(),
                f.actor().first() && "DANG_SOAN".equals(f.state()) && f.doc() != null
                        && f.hash().equals(f.doc().dataHash()) && prepared
                        && (q == null || Objects.equals(steps.getFirst().userId(), f.actor().userId())),
                f.actor().second() && "CHO_TRUONG_KHOA_KY".equals(f.state()) && q != null && prepared
                        && (steps.get(1).userId() == null
                                || Objects.equals(steps.get(1).userId(), f.actor().userId())),
                reconcile,
                steps.stream()
                        .map(s -> new Buoc(s.order(), s.state(), s.name(), s.email(), s.serial(), s.box()))
                        .toList());
    }

    private static Tep placeholder(long id) {
        return new Tep(Long.toString(id), null, null, false);
    }

    private Tep describe(Tep f) {
        if (f == null || files == null)
            return f;
        var i = files.describe(Long.parseLong(f.id()));
        return new Tep(f.id(), i.name(), i.sha256(), i.ready());
    }

    private HoSoKy hydrate(HoSoKy d) {
        var original = describe(d.tepGoc());
        var first = describe(d.tepSauBuoc1());
        var last = describe(d.tepHoanTat());
        return new HoSoKy(d.id(), d.version(), d.trangThai(), d.sha256TapDuLieu(), original, first, last,
                d.yeuCauKyId(), d.trangThaiKy(), d.maLoi(),
                d.choPhepKyThuKy() && original != null && original.ready(),
                d.choPhepKyTruongKhoa() && first != null && first.ready(), d.choPhepDoiSoat(), d.buocKy());
    }
}
