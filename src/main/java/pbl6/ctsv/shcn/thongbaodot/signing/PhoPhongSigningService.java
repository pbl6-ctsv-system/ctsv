package pbl6.ctsv.shcn.thongbaodot.signing;

import java.util.*;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.*;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.*;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.shcn.shared.access.ShcnNoticeAccess;
import pbl6.ctsv.shared.ca.*;
import pbl6.ctsv.shared.files.*;
import pbl6.ctsv.shcn.dotsinhhoat.repository.DotRepository;
import pbl6.ctsv.shcn.shared.signing.*;
import pbl6.ctsv.shcn.shared.signing.PhanCongSigningOptions.ResolvedPlan;
import pbl6.ctsv.shcn.thongbaodot.dto.PhoPhongSigningDtos.*;
import pbl6.ctsv.shcn.thongbaodot.reference.ThongBaoDotReferencePort;
import pbl6.ctsv.shcn.thongbaodot.reference.ThongBaoDotReferencePort.Actor;
import pbl6.ctsv.shcn.thongbaodot.validation.PhoPhongSigningRequests.*;
import pbl6.ctsv.shcn.thongbaodot.exception.ThongBaoDotFailure;
import static pbl6.ctsv.shcn.thongbaodot.exception.ThongBaoDotFailure.conflict;
import static pbl6.ctsv.shcn.thongbaodot.signing.PhoPhongSigningRepository.*;

/** Local consent and CAS; every file/CA call is outside the two authorization transactions. */
public final class PhoPhongSigningService {
    private final TransactionTemplate tx;
    private final FoundationAccess identities;
    private final ShcnNoticeAccess access;
    private final DotRepository dots;
    private final PhoPhongSigningRepository repo;
    private final ManagedFiles files;
    private final PhanCongSigningOptions options;
    private final LongConsumer trigger;
    private final BooleanSupplier configured;

    public PhoPhongSigningService(PlatformTransactionManager manager, FoundationAccess identities,
            ShcnNoticeAccess access, DotRepository dots, PhoPhongSigningRepository repo, ManagedFiles files,
            PhanCongSigningOptions options, LongConsumer trigger, BooleanSupplier configured) {
        this.tx = new TransactionTemplate(manager);
        this.identities = identities;
        this.access = access;
        this.dots = dots;
        this.repo = repo;
        this.files = files;
        this.options = options;
        this.trigger = trigger;
        this.configured = configured;
    }

    public <T> T execute(AuthAccess.Principal principal, boolean write, Function<Actor, T> action) {
        if (TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("Signing service owns its transactions");
        return tx.execute(s -> {
            var actor = access.require(identities.identify(principal, true),
                    write ? ShcnNoticeAccess.Action.APPROVE : ShcnNoticeAccess.Action.READ);
            return action.apply(actor);
        });
    }

    private NoticeRow lock(long dot, long id, byte[] version, boolean waiting) {
        var root = dots.find(dot, true);
        var notice = repo.lockNotice(dot, id);
        if (version != null && !Arrays.equals(version, notice.version()))
            throw conflict("VERSION_CONFLICT");
        if (waiting && (!"CHO_PHO_PHONG_DUYET_KY".equals(root.getTrangThai())
                || !"CHO_PHO_PHONG_DUYET_KY".equals(notice.state()) || root.getNgayPhatHanh() != null))
            throw conflict("DA_DUYET_KY".equals(notice.state()) ? "SHCN_DA_KY_SO" : "STATE_CONFLICT");
        return notice;
    }

    private RequestRow request(NoticeRow n) {
        return repo.lockRequest(repo.requestByVersion(n.documentVersion())
                .orElseThrow(() -> conflict("SIGNING_NOT_READY")).id());
    }

    private void ready(RequestRow q) {
        if ("completed".equals(q.state()))
            throw conflict("SHCN_DA_KY_SO");
        if (Set.of("queued", "signing").contains(q.state()))
            throw conflict("SHCN_DANG_KY_SO");
        if ("unknown".equals(q.state())
                || repo.latestWork(q.id()).map(WorkRow::externalMayHaveChanged).orElse(false))
            throw conflict("SHCN_CAN_DOI_SOAT_KY");
        if (!"prepared".equals(q.state()) || !"waiting".equals(repo.singleStep(q.id()).state()))
            throw conflict("SIGNING_NOT_READY");
    }

    public HoSoKy hoSo(AuthAccess.Principal p, long dot, long id) {
        var before = execute(p, false, a -> compose(a, lock(dot, id, null, false)));
        var hydrated = hydrate(before);
        return execute(p, false, a -> {
            var current = compose(a, lock(dot, id, null, false));
            if (!current.version().equals(before.version()))
                throw conflict("VERSION_CONFLICT");
            return new HoSoKy(current.dotId(), current.id(), current.version(), current.trangThai(),
                    current.soTrangThongBao(),
                    current.choPhepKy() && hydrated.tepGoc() != null && hydrated.tepGoc().ready(),
                    current.choPhepTraLai(), current.choPhepDoiSoat(), hydrated.tepGoc(), hydrated.tepDaKy(),
                    current.yeuCauKy(), current.lichSu());
        });
    }

    private record Preparation(NoticeRow notice, RequestRow request, StepRow step, DocVersionRow doc,
            ResolvedPlan plan, Sign command) {
    }

    private ResolvedPlan plan(Actor actor, RequestRow request) {
        if (!configured.getAsBoolean())
            throw new ShcnSigningFailure(503, "SIGNING_CONFIGURATION_REQUIRED");
        var plan = options.resolve(repo.profile(actor.userId()));
        if (!plan.mode().equals(request.mode()) || plan.providerId() != request.providerId()
                || !plan.categoryId().equals(request.categoryId()))
            throw new ShcnSigningFailure(503, "SIGNING_CONFIGURATION_REQUIRED");
        return plan;
    }

    public HoSoKy duyetKy(AuthAccess.Principal p, long dot, long id, Supplier<Sign> input) {
        var before = execute(p, true, a -> {
            var c = input.get();
            var n = lock(dot, id, c.version(), true);
            var q = request(n);
            ready(q);
            c.box(n.noticePages());
            return new Preparation(n, q, repo.singleStep(q.id()), repo.docVersion(n.documentVersion()),
                    plan(a, q), c);
        });
        if (files == null)
            throw new ThongBaoDotFailure(503, "DEPENDENCY_UNAVAILABLE");
        var info = files.describe(before.doc().inputFileId());
        if (!info.ready())
            throw conflict("FILE_NOT_READY");
        var pdf = files.read(before.doc().inputFileId());
        if (!Objects.equals(before.doc().inputHash(), info.sha256())
                || !Objects.equals(info.sha256(), pdf.sha256())
                || !Objects.equals(pdf.sha256(), CaPdfPreflight.sha256(pdf.bytes())))
            throw conflict("VERSION_CONFLICT");
        var box = before.command().box(before.notice().noticePages());
        try {
            PhoPhongSigningPdf.inspect(pdf.bytes(), box);
        } catch (CaFailure e) {
            throw new ThongBaoDotFailure(400, "VALIDATION_ERROR");
        }
        var result = execute(p, true, a -> {
            var n = lock(dot, id, before.command().version(), true);
            var q = request(n);
            ready(q);
            if (n.documentVersion() != before.notice().documentVersion() || n.file() != before.notice().file()
                    || n.noticePages() != before.notice().noticePages() || !q.equals(before.request())
                    || !repo.singleStep(q.id()).equals(before.step())
                    || !repo.docVersion(n.documentVersion()).equals(before.doc())
                    || !plan(a, q).equals(before.plan()))
                throw conflict("VERSION_CONFLICT");
            repo.enqueue(n.id(), n.version(), q.id(), before.step().id(), a.userId(), before.plan(), box, p,
                    n.file(), before.doc().inputHash());
            repo.audit(a.userId(), "PHO_PHONG_XAC_NHAN_KY_THONG_BAO", id, null);
            return compose(a, lock(dot, id, null, false));
        });
        start(before.request().id());
        return hydrate(result);
    }

    public HoSoKy traLai(AuthAccess.Principal p, long dot, long id, Supplier<Reason> input) {
        return hydrate(execute(p, true, a -> {
            var c = input.get();
            var n = lock(dot, id, c.version(), true);
            var q = request(n);
            ready(q);
            repo.returnNotice(n, q.id(), a.userId(), a.accountId(), c.lyDo());
            return compose(a, lock(dot, id, null, false));
        }));
    }

    public HoSoKy doiSoat(AuthAccess.Principal p, long dot, long id, Supplier<Reason> input) {
        var result = execute(p, true, a -> {
            var c = input.get();
            var n = lock(dot, id, c.version(), true);
            var q = request(n);
            var w = repo.latestWork(q.id()).orElseThrow(() -> conflict("RECONCILIATION_UNAVAILABLE"));
            var step = repo.singleStep(q.id());
            if (!ownsConsent(a, w, step, q.id()))
                throw new ThongBaoDotFailure(403, "PERMISSION_DENIED");
            if (!repo.canReconcile(w))
                throw conflict("RECONCILIATION_UNAVAILABLE");
            if (repo.findReceipt(w.id()).isPresent())
                repo.resumePostReceipt(id, n.version(), w);
            else if (w.externalMayHaveChanged())
                repo.resumeUnknown(id, n.version(), w);
            else
                repo.releaseForNewConsent(id, n.version(), w);
            repo.audit(a.userId(), "PHO_PHONG_DOI_SOAT_KY_THONG_BAO", id, c.lyDo());
            return new AbstractMap.SimpleImmutableEntry<>(compose(a, lock(dot, id, null, false)), q.id());
        });
        start(result.getValue());
        return hydrate(result.getKey());
    }

    private static boolean ownsConsent(Actor actor, WorkRow work, StepRow step, long request) {
        return work.requestId() == request && Objects.equals(step.userId(), actor.userId())
                && step.id() == work.stepId() && work.principal() != null
                && work.principal().accountId().toString().equals(actor.accountId());
    }

    private void start(long request) {
        try {
            trigger.accept(request);
        } catch (RejectedExecutionException e) {
            LoggerFactory.getLogger(getClass()).warn("PP signing request {} remains durably queued", request);
        }
    }

    private HoSoKy compose(Actor actor, NoticeRow n) {
        access.requireVisible(actor, dots.find(n.dot(), true).getTrangThai(), n.state());
        var q = repo.requestByVersion(n.documentVersion()).orElse(null);
        TepDTO signed = null;
        YeuCauKyDTO request = null;
        boolean sign = false, reconcile = false, returned = false;
        if (q != null) {
            var s = repo.singleStep(q.id());
            var out = repo.verifiedOutput(q.id()).orElse(null);
            if (out != null)
                signed = placeholder(out.fileId());
            var box = s.box();
            request = new YeuCauKyDTO(Long.toString(q.id()), q.state(), q.mode(), q.error(),
                    new BuocKyDTO(s.state(), s.name(), s.email(), out == null ? null : out.signedAtIso(),
                            s.serial(), box == null ? n.noticePages() : box.page(),
                            box == null ? null : box.x(), box == null ? null : box.y(),
                            box == null ? null : box.width(), box == null ? null : box.height()));
            boolean waiting = actor.approveSign() && "CHO_PHO_PHONG_DUYET_KY".equals(n.state());
            var work = repo.latestWork(q.id());
            boolean unknown = work.map(WorkRow::externalMayHaveChanged).orElse(false);
            sign = waiting && "prepared".equals(q.state()) && "waiting".equals(s.state()) && !unknown;
            returned = sign;
            reconcile = waiting
                    && work.filter(w -> ownsConsent(actor, w, s, q.id())).map(repo::canReconcile).orElse(false);
        }
        return new HoSoKy(Long.toString(n.dot()), Long.toString(n.id()),
                Base64.getEncoder().encodeToString(n.version()), n.state(), n.noticePages(), sign, returned,
                reconcile, placeholder(n.file()), signed, request, repo.history(n.id()));
    }

    private static TepDTO placeholder(long id) {
        return new TepDTO(Long.toString(id), null, 0, null, false);
    }

    private TepDTO describe(TepDTO t) {
        if (t == null || files == null)
            return t;
        try {
            var i = files.describe(Long.parseLong(t.id()));
            return new TepDTO(t.id(), i.name(), i.size(), i.sha256(), i.ready());
        } catch (FileProblem e) {
            if (e.status() == 404)
                return t;
            throw e;
        }
    }

    private HoSoKy hydrate(HoSoKy d) {
        var original = describe(d.tepGoc());
        return new HoSoKy(d.dotId(), d.id(), d.version(), d.trangThai(), d.soTrangThongBao(),
                d.choPhepKy() && original != null && original.ready(), d.choPhepTraLai(), d.choPhepDoiSoat(),
                original, describe(d.tepDaKy()), d.yeuCauKy(), d.lichSu());
    }
}
