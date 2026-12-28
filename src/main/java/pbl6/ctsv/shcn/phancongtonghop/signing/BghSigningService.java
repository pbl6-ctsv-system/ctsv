package pbl6.ctsv.shcn.phancongtonghop.signing;

import java.util.*;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.*;
import org.slf4j.LoggerFactory;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.shared.ca.*;
import pbl6.ctsv.shared.files.*;
import pbl6.ctsv.shcn.phancongtonghop.dto.BghSigningDtos.*;
import pbl6.ctsv.shcn.phancongtonghop.dto.PhanCongTongHopDtos.TepDTO;
import pbl6.ctsv.shcn.phancongtonghop.entity.DanhSachPhanCongTongHop;
import pbl6.ctsv.shcn.phancongtonghop.reference.PhanCongTongHopReferencePort;
import pbl6.ctsv.shcn.phancongtonghop.reference.PhanCongTongHopReferencePort.Actor;
import pbl6.ctsv.shcn.phancongtonghop.repository.PhanCongTongHopRepository;
import pbl6.ctsv.shcn.phancongtonghop.service.PhanCongTongHopService;
import pbl6.ctsv.shcn.phancongtonghop.validation.PhanCongTongHopRequests.*;
import pbl6.ctsv.shcn.shared.signing.*;
import pbl6.ctsv.shcn.shared.signing.PhanCongSigningOptions.ResolvedPlan;
import static pbl6.ctsv.shcn.phancongtonghop.reference.PhanCongTongHopReferencePort.Quyen.*;
import static pbl6.ctsv.shcn.phancongtonghop.exception.PhanCongTongHopFailure.*;
import static pbl6.ctsv.shcn.phancongtonghop.signing.BghSigningRepository.*;

/** Durable user consent and reconciliation. File I/O runs between, never inside, business transactions. */
public final class BghSigningService {
    private final PhanCongTongHopService business;
    private final PhanCongTongHopRepository roots;
    private final BghSigningRepository repo;
    private final PhanCongTongHopReferencePort ref;
    private final PhanCongSigningOptions options;
    private final ManagedFiles files;
    private final LongConsumer trigger;
    private final BooleanSupplier caConfigured;

    public BghSigningService(PhanCongTongHopService business, PhanCongTongHopRepository roots,
            BghSigningRepository repo, PhanCongTongHopReferencePort ref, PhanCongSigningOptions options,
            ManagedFiles files, LongConsumer trigger, BooleanSupplier caConfigured) {
        this.business = business;
        this.roots = roots;
        this.repo = repo;
        this.ref = ref;
        this.options = options;
        this.files = files;
        this.trigger = trigger;
        this.caConfigured = caConfigured;
    }

    public HoSoKyTongHopDTO hoSo(AuthAccess.Principal principal, Supplier<Long> id) {
        var before = business.thucHien(principal, READ, a -> compose(a, business.locked(id.get(), null, null)));
        var hydrated = hydrate(before);
        return business.thucHien(principal, READ, a -> {
            var latest = compose(a, business.locked(Long.parseLong(before.id()), null, null));
            if (!before.version().equals(latest.version()))
                throw conflict("VERSION_CONFLICT");
            return hydrated;
        });
    }

    private record Prepared(long rootId, KySo command, DocVersionRow doc, RequestRow request, StepRow step,
            ResolvedPlan plan) {
    }

    public HoSoKyTongHopDTO kySo(AuthAccess.Principal principal, Supplier<Long> path, Supplier<KySo> input) {
        var pre = business.thucHien(principal, SIGN, a -> {
            long id = path.get();
            var command = input.get();
            var root = business.locked(id, command.expectedVersion(), "CHO_BGH_KY");
            var document = roots.document(root).orElseThrow(() -> conflict("SIGNING_NOT_READY"));
            var req = repo.requestByVersion(document.versionId())
                    .orElseThrow(() -> conflict("SIGNING_NOT_READY"));
            req = repo.lockRequest(req.id());
            var step = repo.singleStep(req.id());
            ready(req, step);
            return new Prepared(id, command, repo.docVersion(document.versionId()), req, step, plan(a, req));
        });
        if (files == null)
            throw unavailable();
        var info = files.describe(pre.doc().inputFileId());
        if (!info.ready())
            throw conflict("FILE_NOT_READY");
        var pdf = files.read(pre.doc().inputFileId());
        if (!Objects.equals(pre.doc().inputHash(), info.sha256())
                || !Objects.equals(info.sha256(), pdf.sha256())
                || !Objects.equals(pdf.sha256(), CaPdfPreflight.sha256(pdf.bytes())))
            throw conflict("VERSION_CONFLICT");
        try {
            CaPdfPreflight.inspect(pdf.bytes(), pre.command().geometry());
        } catch (CaFailure e) {
            throw invalid("geometry");
        }
        var result = business.thucHien(principal, SIGN, a -> {
            long id = pre.rootId();
            var root = business.locked(id, pre.command().expectedVersion(), "CHO_BGH_KY");
            var document = roots.document(root).orElseThrow(() -> conflict("SIGNING_NOT_READY"));
            if (document.versionId() != pre.doc().id()
                    || !Objects.equals(document.fileId(), pre.doc().inputFileId())
                    || !repo.docVersion(document.versionId()).equals(pre.doc()))
                throw conflict("VERSION_CONFLICT");
            var req = repo.lockRequest(pre.request().id());
            var step = repo.singleStep(req.id());
            ready(req, step);
            if (!req.equals(pre.request()) || step.id() != pre.step().id() || !plan(a, req).equals(pre.plan()))
                throw conflict("VERSION_CONFLICT");
            repo.enqueue(id, pre.command().expectedVersion(), req.id(), step.id(), a.userId(), pre.plan(),
                    pre.command().geometry(), principal, pre.doc().inputFileId(), pre.doc().inputHash());
            roots.audit(a.userId(), "SHCN_TONG_HOP_BGH_SIGN_CONFIRM", id, null);
            return compose(a, business.locked(id, null, null));
        });
        // The durable queue remains authoritative if the immediate executor is saturated.
        start(pre.request().id());
        return hydrate(result);
    }

    private ResolvedPlan plan(Actor actor, RequestRow request) {
        if (!caConfigured.getAsBoolean())
            throw new ShcnSigningFailure(503, "SIGNING_CONFIGURATION_REQUIRED");
        var profile = ref.nguoiDung(actor.userId())
                .orElseThrow(() -> new ShcnSigningFailure(503, "SIGNING_CONFIGURATION_REQUIRED"));
        var plan = options.resolve(profile);
        if (!plan.mode().equals(request.mode()) || plan.providerId() != request.providerId()
                || !plan.categoryId().equals(request.categoryId()))
            throw new ShcnSigningFailure(503, "SIGNING_CONFIGURATION_REQUIRED");
        return plan;
    }

    private static void ready(RequestRow request, StepRow step) {
        if (!"prepared".equals(request.state()) || !"waiting".equals(step.state()))
            throw conflict("SIGNING_NOT_READY");
    }

    private record Reconciled(HoSoKyTongHopDTO dossier, Long request) {
    }

    public HoSoKyTongHopDTO doiSoat(AuthAccess.Principal principal, Supplier<Long> path,
            Supplier<DoiSoat> input) {
        var result = business.thucHien(principal, SIGN, a -> {
            long id = path.get();
            var command = input.get();
            var root = business.locked(id, command.expectedVersion(), "CHO_BGH_KY");
            var document = roots.document(root).orElseThrow(() -> conflict("RECONCILIATION_UNAVAILABLE"));
            var req = repo.requestByVersion(document.versionId())
                    .orElseThrow(() -> conflict("RECONCILIATION_UNAVAILABLE"));
            repo.lockRequest(req.id());
            var work = repo.latestWork(req.id()).orElseThrow(() -> conflict("RECONCILIATION_UNAVAILABLE"));
            if (!ownsConsent(a, work, repo.singleStep(req.id()), req.id()))
                throw new pbl6.ctsv.shcn.phancongtonghop.exception.PhanCongTongHopFailure(403,
                        "PERMISSION_DENIED");
            if (!repo.canReconcile(work))
                throw conflict("RECONCILIATION_UNAVAILABLE");
            boolean release = repo.safePreDispatch(work);
            if (release)
                repo.releaseForNewConsent(id, command.expectedVersion(), work);
            else
                repo.resumePostReceipt(id, command.expectedVersion(), work);
            roots.audit(a.userId(), "SHCN_TONG_HOP_BGH_SIGN_RECONCILE", id, command.reason());
            return new Reconciled(compose(a, business.locked(id, null, null)), release ? null : req.id());
        });
        if (result.request() != null)
            start(result.request());
        return hydrate(result.dossier());
    }

    private static boolean ownsConsent(Actor actor, WorkRow work, StepRow step, long request) {
        return work.requestId() == request && work.stepId() == step.id()
                && java.util.Objects.equals(step.userId(), actor.userId()) && work.principal() != null
                && work.principal().accountId().toString().equals(actor.accountId());
    }

    private void start(long request) {
        try {
            trigger.accept(request);
        } catch (RejectedExecutionException e) {
            LoggerFactory.getLogger(BghSigningService.class).warn("BGH request {} remains queued for scheduler",
                    request);
        }
    }

    private HoSoKyTongHopDTO compose(Actor actor, DanhSachPhanCongTongHop root) {
        business.visible(actor, root);
        TepDTO original = null, signed = null;
        YeuCauKyDTO request = null;
        var document = roots.document(root).orElse(null);
        if (document != null) {
            if (document.fileId() != null)
                original = placeholder(document.fileId());
            var req = repo.requestByVersion(document.versionId()).orElse(null);
            if (req != null) {
                var step = repo.singleStep(req.id());
                var output = repo.verifiedOutput(req.id()).orElse(null);
                if (output != null)
                    signed = placeholder(output.fileId());
                var work = repo.latestWork(req.id());
                var box = step.box();
                boolean waiting = "CHO_BGH_KY".equals(root.getTrangThai()) && actor.sign();
                var dto = new BuocKyDTO(step.state(), step.name(), step.email(),
                        output == null ? null : output.signedAtIso(), step.serial(),
                        box == null ? null : box.page(), box == null ? null : box.x(),
                        box == null ? null : box.y(), box == null ? null : box.width(),
                        box == null ? null : box.height());
                request = new YeuCauKyDTO(Long.toString(req.id()), req.state(), req.mode(), req.error(),
                        waiting && original != null && "prepared".equals(req.state())
                                && "waiting".equals(step.state()),
                        waiting && work.filter(w -> ownsConsent(actor, w, step, req.id()))
                                .map(repo::canReconcile).orElse(false),
                        dto);
            }
        }
        return new HoSoKyTongHopDTO(root.getId().toString(),
                Base64.getEncoder().encodeToString(root.getPhienBanGhi()), root.getNamHoc(),
                root.getTrangThai(), original, signed, request, repo.history(root.getId()));
    }

    private static TepDTO placeholder(long id) {
        return new TepDTO(Long.toString(id), null, 0, null, false);
    }

    private TepDTO describe(TepDTO file) {
        if (file == null || files == null)
            return file;
        try {
            var info = files.describe(Long.parseLong(file.id()));
            return new TepDTO(file.id(), info.name(), info.size(), info.sha256(), info.ready());
        } catch (FileProblem e) {
            if (e.status() == 404)
                return file;
            throw e;
        }
    }

    private HoSoKyTongHopDTO hydrate(HoSoKyTongHopDTO result) {
        var original = describe(result.tepGoc());
        var signed = describe(result.tepDaKy());
        var req = result.yeuCauKy();
        if (req != null && req.canSign() && (original == null || !original.ready()))
            req = new YeuCauKyDTO(req.id(), req.status(), req.mode(), req.errorCode(), false,
                    req.canReconcile(), req.step());
        return new HoSoKyTongHopDTO(result.id(), result.version(), result.namHoc(), result.trangThai(),
                original, signed, req, result.lichSu());
    }
}
