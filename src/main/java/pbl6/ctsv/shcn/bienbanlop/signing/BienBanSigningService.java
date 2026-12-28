package pbl6.ctsv.shcn.bienbanlop.signing;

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
import pbl6.ctsv.shcn.bienbanlop.dto.BienBanLopDtos.*;
import pbl6.ctsv.shcn.bienbanlop.dto.BienBanSigningDtos.*;
import pbl6.ctsv.shcn.bienbanlop.exception.BienBanLopFailure;
import pbl6.ctsv.shcn.bienbanlop.pdf.BienBanLopPdfGenerator;
import pbl6.ctsv.shcn.bienbanlop.repository.BienBanLopRepository;
import pbl6.ctsv.shcn.bienbanlop.validation.BienBanLopValidator;
import pbl6.ctsv.shcn.dotsinhhoat.repository.MauRepository;
import pbl6.ctsv.shcn.dotsinhhoat.dto.MauDtos.HanhChinh;
import pbl6.ctsv.shcn.shared.signing.PhanCongSigningOptions;
import pbl6.ctsv.shcn.xemlich.repository.XemLichRepository;
import static pbl6.ctsv.shcn.bienbanlop.signing.BienBanSigningRepository.*;

/** Two-phase commands: authorize/snapshot, render or inspect outside TX, authorize/CAS/commit, then dispatch. */
public final class BienBanSigningService {
    private final TransactionTemplate tx;
    private final FoundationAccess identities;
    private final BienBanSigningAccess access;
    private final BienBanLopRepository minutes;
    private final XemLichRepository participants;
    private final MauRepository templates;
    private final BienBanSigningRepository repo;
    private final BienBanLopValidator validator;
    private final BienBanLopPdfGenerator pdf;
    private final ManagedFiles files;
    private final PhanCongSigningOptions options;
    private final LongConsumer dispatch;
    private final ObjectMapper json;
    private final Clock clock;

    public BienBanSigningService(PlatformTransactionManager manager, FoundationAccess identities,
            BienBanSigningAccess access, BienBanLopRepository minutes, XemLichRepository participants,
            MauRepository templates, BienBanSigningRepository repo, BienBanLopValidator validator,
            BienBanLopPdfGenerator pdf, ManagedFiles files, PhanCongSigningOptions options,
            LongConsumer dispatch, ObjectMapper json, Clock clock) {
        tx = new TransactionTemplate(manager);
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_SERIALIZABLE);
        this.identities = identities;
        this.access = access;
        this.minutes = minutes;
        this.participants = participants;
        this.templates = templates;
        this.repo = repo;
        this.validator = validator;
        this.pdf = pdf;
        this.files = files;
        this.options = options;
        this.dispatch = dispatch;
        this.json = json;
        this.clock = clock;
    }

    private static BienBanLopFailure conflict(String code) {
        return new BienBanLopFailure(409, code);
    }

    private record Frame(long id, byte[] version, String state, Context context,
            BienBanSigningAccess.Actor actor, BienBanLopPdfGenerator.Spec spec, String hash,
            DocVersionRow doc) {
    }

    private Frame load(AuthAccess.Principal p, long id, byte[] version, int step, boolean complete) {
        var who = identities.identify(p, true);
        if (!participants.permissions(who).has(pbl6.ctsv.shcn.bienbanlop.dto.BienBanLopDtos.READ))
            throw new BienBanLopFailure(403, "FORBIDDEN");
        var link = repo.link(id).orElseThrow(() -> new BienBanLopFailure(404, "NOT_FOUND"));
        var c = minutes.context(participants.source(), link.schedule(), true);
        if (c == null)
            throw new BienBanLopFailure(404, "NOT_FOUND");
        var b = minutes.find(link.schedule(), true);
        if (b == null || b.getId() != id)
            throw new BienBanLopFailure(404, "NOT_FOUND");
        var a = access.actor(who, c);
        if (step > 0)
            access.require(a, step);
        else if (step == 0 && !a.read())
            throw new BienBanLopFailure(404, "NOT_FOUND");
        else if (step < 0 && !a.first() && !a.second())
            throw new BienBanLopFailure(403, "FORBIDDEN");
        if (!"DA_PHAT_HANH".equals(c.trangThaiDot()))
            throw step > 0 ? conflict("SHCN_DOT_CHUA_PHAT_HANH") : new BienBanLopFailure(404, "NOT_FOUND");
        if (version != null && !Arrays.equals(version, b.getPhienBanGhi()))
            throw conflict("VERSION_CONFLICT");
        var template = templates.find(c.dotId());
        if (template == null || !"DA_KHOA".equals(template.state()) || !template.id().equals(b.getMaMau()))
            throw BienBanLopFailure.unavailable();
        var admin = templates.administrative(template);
        if (admin == null)
            admin = HanhChinh.defaults();
        if (admin.lanSinhHoat() == null || admin.lanSinhHoat().isBlank()) {
            admin = new HanhChinh(admin.maBieuMau(), admin.tieuDe(),
                    c.facts().path("lanSinhHoatMacDinh").asText(""), admin.kinhGui(), admin.canCuThongBao());
        }
        var t = new Template(template.id().toString(), template.name(), templates.sections(template.id()),
                admin.forClassTemplate());
        var sv = new ArrayList<KienNghiDTO>();
        var gv = new ArrayList<KienNghiDTO>();
        var svi = new ArrayList<KienNghiInput>();
        var gvi = new ArrayList<KienNghiInput>();
        for (var k : minutes.originals(id)) {
            boolean student = "SINH_VIEN".equals(k.getLoaiNguoiDeXuat());
            (student ? sv : gv).add(new KienNghiDTO(k.getId().toString(), k.getNoiDung()));
            (student ? svi : gvi).add(new KienNghiInput(k.getId(), k.getNoiDung()));
        }
        var facts = minutes.object(b.getThongTinChot());
        var input = new Input(b.getPhienBanGhi(), b.getTongSoSv(), b.getSoSvCoMat(), b.getSoSvVangMat(),
                minutes.object(b.getNoiDung()), svi, gvi);
        var content = validator.validate(input, t.muc(), facts, complete);
        if (complete)
            for (var section : t.muc())
                if (section.batBuoc() && !section.laMucHeThong()) {
                    var values = content.path(section.maMuc());
                    boolean filled = false;
                    for (var value : values)
                        if (!value.isNull() && (!value.isTextual() || !value.asText().strip().isEmpty())) {
                            filled = true;
                            break;
                        }
                    if (!filled)
                        throw BienBanLopFailure.invalid("noiDung." + section.maMuc());
                }
        var spec = new BienBanLopPdfGenerator.Spec(facts, t, Objects.requireNonNullElse(b.getTongSoSv(), 0),
                Objects.requireNonNullElse(b.getSoSvCoMat(), 0),
                Objects.requireNonNullElse(b.getSoSvVangMat(), 0), content, sv, gv, clock.instant());
        var data = json.createObjectNode().put("renderer", BienBanLopPdfGenerator.VERSION);
        data.set("snapshot", facts);
        data.set("template", json.valueToTree(t));
        data.set("content", content);
        data.set("total", json.valueToTree(b.getTongSoSv()));
        data.set("present", json.valueToTree(b.getSoSvCoMat()));
        data.set("absent", json.valueToTree(b.getSoSvVangMat()));
        data.set("students", json.valueToTree(sv));
        data.set("teachers", json.valueToTree(gv));
        return new Frame(id, b.getPhienBanGhi(), b.getTrangThai(), c, a, spec, dataHash(data, json),
                repo.latestDocument(id).orElse(null));
    }

    /**
     * The caller already authorized and locked this frame in its current transaction.
     * Auth uses REQUIRES_NEW. Reload only SHCN state after writing so that its
     * independent transaction does not wait on locks held by this transaction.
     */
    private Frame reloadSaved(Frame frame) {
        var saved = minutes.find(frame.context().lichHopId(), true);
        if (saved == null || saved.getId() != frame.id())
            throw new BienBanLopFailure(404, "NOT_FOUND");
        return new Frame(frame.id(), saved.getPhienBanGhi(), saved.getTrangThai(), frame.context(),
                frame.actor(), frame.spec(), frame.hash(), repo.latestDocument(frame.id()).orElse(null));
    }

    public static String dataHash(JsonNode value, ObjectMapper json) {
        try {
            return CaPdfPreflight.sha256(json.writeValueAsBytes(canonical(value)));
        } catch (java.io.IOException e) {
            throw BienBanLopFailure.unavailable();
        }
    }

    private static JsonNode canonical(JsonNode n) {
        if (n.isObject()) {
            var out = JsonNodeFactory.instance.objectNode();
            var keys = new TreeSet<String>();
            n.fieldNames().forEachRemaining(keys::add);
            for (String k : keys)
                out.set(k, canonical(n.get(k)));
            return out;
        }
        if (n.isArray()) {
            var out = JsonNodeFactory.instance.arrayNode();
            n.forEach(v -> out.add(canonical(v)));
            return out;
        }
        return n;
    }

    private void drafting(Frame f) {
        if (!"DANG_SOAN".equals(f.state()))
            throw conflict("SHCN_BIEN_BAN_DA_KHOA");
    }

    public HoSoKy preview(AuthAccess.Principal p, long id, Supplier<Version> input) {
        var before = Objects.requireNonNull(tx.execute(s -> {
            var f = load(p, id, input.get().version(), 1, true);
            drafting(f);
            return f;
        }));
        if (files == null)
            throw FileProblem.unavailable();
        byte[] bytes = pdf.render(before.spec());
        var stored = files.store(UUID.randomUUID(), before.actor().userId(), bytes,
                "bien-ban-lop-" + id + ".pdf");
        if (!stored.ready() || !Objects.equals(stored.owner(), before.actor().userId())
                || !CaPdfPreflight.sha256(bytes).equals(stored.sha256()))
            throw conflict("FILE_NOT_READY");
        var result = tx.execute(s -> {
            var fresh = load(p, id, before.version(), 1, true);
            drafting(fresh);
            if (!fresh.hash().equals(before.hash()))
                throw conflict("VERSION_CONFLICT");
            repo.preview(id, fresh.version(), fresh.actor().userId(), stored.id(), fresh.hash(),
                    fresh.spec().template().cauHinhHanhChinh().tieuDe());
            repo.audit(fresh.actor().userId(), "XEM_TRUOC_PDF_BIEN_BAN", id);
            return compose(reloadSaved(fresh));
        });
        return hydrate(result);
    }

    public HoSoKy get(AuthAccess.Principal p, long id, Runnable validation) {
        var result = tx.execute(s -> {
            validation.run();
            return compose(load(p, id, null, 0, false));
        });
        return hydrate(result);
    }

    private record Prepared(Frame frame, Sign command, long file, RequestRow request) {
    }

    public HoSoKy sign(AuthAccess.Principal p, long id, int order, Supplier<Sign> input) {
        if (order != 1 && order != 2)
            throw new IllegalArgumentException("step");
        var before = Objects.requireNonNull(tx.execute(s -> {
            var command = input.get();
            var f = load(p, id, command.version(), order, true);
            ready(f, order);
            var q = f.doc() == null ? null : repo.requestByVersion(f.doc().id()).orElse(null);
            checkRequest(f, q, order);
            long file = order == 1 ? f.doc().inputFileId()
                    : repo.output(q.id(), 1).orElseThrow(() -> conflict("SIGNING_NOT_READY"));
            return new Prepared(f, command, file, q);
        }));
        if (files == null)
            throw FileProblem.unavailable();
        var source = files.read(before.file());
        int pages = BienBanSigningPdf.pages(source.bytes());
        var box = before.command().box(pages);
        try {
            var inspected = CaPdfPreflight.inspect(source.bytes(), box);
            if (inspected.existingSignatures() != order - 1)
                throw new CaFailure("PDF_INVALID");
        } catch (CaFailure e) {
            throw new BienBanLopFailure(400,
                    "PDF_GEOMETRY_INVALID".equals(e.code()) ? "CA_GEOMETRY_INVALID" : e.code());
        }
        if (!source.sha256().equals(CaPdfPreflight.sha256(source.bytes()))
                || order == 1 && !source.sha256().equals(before.frame().doc().inputHash()))
            throw conflict("FILE_NOT_READY");
        var accepted = tx.execute(s -> {
            var f = load(p, id, before.frame().version(), order, true);
            ready(f, order);
            if (!f.hash().equals(before.frame().hash()) || f.doc().id() != before.frame().doc().id())
                throw conflict("VERSION_CONFLICT");
            RequestRow q = repo.requestByVersion(f.doc().id()).orElse(null);
            checkRequest(f, q, order);
            var plan = options.resolveStep(order, repo.profile(f.actor().userId()));
            if (q == null) {
                var teacher = repo.teacher(participants.source(), f.context().maGiaoVien());
                var plans = options.resolveSteps(repo.profile(f.actor().userId()), teacher.profile());
                long request = repo.prepare(f.doc(), f.actor().userId(), plans.get(0), plans.get(1), teacher);
                q = repo.lockRequest(request);
            }
            var step = repo.step(q.id(), order);
            if (!Objects.equals(step.userId(), f.actor().userId()) || !step.email().equals(plan.signerEmail())
                    || !q.mode().equals(plan.mode()) || q.providerId() != plan.providerId()
                    || !q.categoryId().equals(plan.categoryId()))
                throw conflict("SIGNING_NOT_READY");
            if (order == 2) {
                if (repo.output(q.id(), 1).orElseThrow() != before.file())
                    throw conflict("VERSION_CONFLICT");
                if (BienBanSigningPdf.overlap(repo.step(q.id(), 1).box(), box))
                    throw new BienBanLopFailure(400, "CA_GEOMETRY_OVERLAP");
            }
            repo.enqueue(id, f.version(), q, step, f.actor().userId(), f.actor().mssv(), plan, box, p,
                    source.id(), source.sha256());
            repo.audit(f.actor().userId(),
                    order == 1 ? "LOP_TRUONG_XAC_NHAN_KY_BIEN_BAN" : "GVCN_XAC_NHAN_KY_BIEN_BAN", id);
            return Map.entry(compose(reloadSaved(f)), q.id());
        });
        start(accepted.getValue());
        return hydrate(accepted.getKey());
    }

    private void ready(Frame f, int order) {
        if (!(order == 1 ? "DANG_SOAN" : "CHO_GVCN_KY").equals(f.state()))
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
        if (!Objects.equals(target.userId(), f.actor().userId())
                || !Set.of("waiting", "pending").contains(target.state())
                || order == 2 && (!"completed".equals(steps.getFirst().state()) || q.externalId() == null))
            throw conflict("SIGNING_NOT_READY");
    }

    public HoSoKy reconcile(AuthAccess.Principal p, long id, Supplier<Version> input) {
        var accepted = tx.execute(s -> {
            var f = load(p, id, input.get().version(), -1, false);
            if (f.doc() == null)
                throw conflict("RECONCILIATION_UNAVAILABLE");
            var q = repo.requestByVersion(f.doc().id())
                    .orElseThrow(() -> conflict("RECONCILIATION_UNAVAILABLE"));
            var work = repo.latestWork(q.id()).orElseThrow(() -> conflict("RECONCILIATION_UNAVAILABLE"));
            var step = repo.steps(q.id()).stream().filter(b -> b.id() == work.stepId()).findFirst()
                    .orElseThrow(() -> conflict("SIGNING_NOT_READY"));
            access.require(f.actor(), step.order());
            if (!Objects.equals(step.userId(), f.actor().userId()))
                throw new BienBanLopFailure(403, "FORBIDDEN");
            repo.resume(id, f.version(), work);
            repo.audit(f.actor().userId(), "DOI_SOAT_KY_BIEN_BAN", id);
            return Map.entry(compose(reloadSaved(f)), q.id());
        });
        start(accepted.getValue());
        return hydrate(accepted.getKey());
    }

    private void start(long request) {
        try {
            dispatch.accept(request);
        } catch (RejectedExecutionException e) {
            org.slf4j.LoggerFactory.getLogger(getClass())
                    .warn("Class signing request {} remains durably queued", request);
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
                q == null ? null : repo.output(q.id(), 1).map(BienBanSigningService::placeholder).orElse(null),
                q == null ? null : repo.output(q.id(), 2).map(BienBanSigningService::placeholder).orElse(null),
                q == null ? null : Long.toString(q.id()), q == null ? null : q.state(),
                q == null ? null : q.error(),
                f.actor().first() && "DANG_SOAN".equals(f.state()) && f.doc() != null
                        && f.hash().equals(f.doc().dataHash()) && prepared
                        && (q == null || Objects.equals(steps.getFirst().userId(), f.actor().userId())),
                f.actor().second() && "CHO_GVCN_KY".equals(f.state()) && q != null && prepared
                        && Objects.equals(steps.get(1).userId(), f.actor().userId()),
                reconcile,
                steps.stream()
                        .map(s -> new Buoc(s.order(), s.state(), s.name(), s.email(), s.serial(), s.box()))
                        .toList());
    }

    private static Tep placeholder(long file) {
        return new Tep(Long.toString(file), null, null, false);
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
                d.choPhepKyLopTruong() && original != null && original.ready(),
                d.choPhepKyGvcn() && first != null && first.ready(), d.choPhepDoiSoat(), d.buocKy());
    }
}
