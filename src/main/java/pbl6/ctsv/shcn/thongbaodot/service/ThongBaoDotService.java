package pbl6.ctsv.shcn.thongbaodot.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.*;
import java.util.*;
import java.util.function.*;
import org.springframework.transaction.*;
import org.springframework.transaction.support.*;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.shcn.shared.access.ShcnNoticeAccess;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.shared.ca.CaPdfPreflight;
import pbl6.ctsv.shared.files.ManagedFiles;
import pbl6.ctsv.shcn.dotsinhhoat.entity.DotSinhHoat;
import pbl6.ctsv.shcn.dotsinhhoat.repository.*;
import pbl6.ctsv.shcn.dotsinhhoat.validation.MauRequests;
import pbl6.ctsv.shcn.shared.signing.PhanCongSigningOptions;
import pbl6.ctsv.shcn.thongbaodot.dto.ThongBaoDotDtos.*;
import pbl6.ctsv.shcn.thongbaodot.pdf.*;
import pbl6.ctsv.shcn.thongbaodot.reference.ThongBaoDotReferencePort;
import pbl6.ctsv.shcn.thongbaodot.reference.ThongBaoDotReferencePort.Actor;
import pbl6.ctsv.shcn.thongbaodot.repository.ThongBaoDotRepository;
import pbl6.ctsv.shcn.thongbaodot.repository.ThongBaoDotRepository.Stored;
import pbl6.ctsv.shcn.thongbaodot.exception.ThongBaoDotFailure;
import static pbl6.ctsv.shcn.thongbaodot.exception.ThongBaoDotFailure.conflict;

public final class ThongBaoDotService {
    public enum Action {
        READ, PREPARE, SUBMIT, EXPORT
    }

    public record Submit(byte[] version, boolean daXemTruocPdf) {
        public Submit {
            version = version.clone();
        }

        @Override
        public byte[] version() {
            return version.clone();
        }
    }

    private record Snapshot(String hash, byte[] version, Schedule schedule, long owner, String account,
            pbl6.ctsv.shcn.dotsinhhoat.dto.MauDtos.HanhChinh administrative) {
        public Snapshot {
            version = version.clone();
        }
    }

    private final ShcnNoticeAccess access;
    private final TransactionTemplate tx;
    private final FoundationAccess identity;
    private final ThongBaoDotReferencePort reference;
    private final ThongBaoDotRepository repository;
    private final DotRepository dots;
    private final MauRepository templates;
    private final MauRequests validator;
    private final ManagedFiles files;
    private final PhuLucLichPdfGenerator pdf;
    private final ThongBaoPdfMerger merger;
    private final LichHopExcelExporter excel;
    private final PhanCongSigningOptions options;
    private final ObjectMapper json;
    private final Clock clock;

    public ThongBaoDotService(PlatformTransactionManager manager, FoundationAccess identity,
            ThongBaoDotReferencePort reference, ThongBaoDotRepository repository, DotRepository dots,
            MauRepository templates, MauRequests validator, ManagedFiles files, PhuLucLichPdfGenerator pdf,
            ThongBaoPdfMerger merger, LichHopExcelExporter excel, PhanCongSigningOptions options,
            ObjectMapper json, Clock clock, ShcnNoticeAccess access) {
        this.access = access;
        tx = new TransactionTemplate(manager);
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_SERIALIZABLE);
        this.identity = identity;
        this.reference = reference;
        this.repository = repository;
        this.dots = dots;
        this.templates = templates;
        this.validator = validator;
        this.files = files;
        this.pdf = pdf;
        this.merger = merger;
        this.excel = excel;
        this.options = options;
        this.json = json;
        this.clock = clock;
    }

    public <T> T execute(AuthAccess.Principal principal, Action permission, Function<Actor, T> command) {
        ThongBaoPdfMerger.outsideTransaction();
        return tx.execute(s -> {
            var actor = access.require(identity.identify(principal, true),
                    permission == Action.READ ? ShcnNoticeAccess.Action.READ : ShcnNoticeAccess.Action.MANAGE);
            return command.apply(actor);
        });
    }

    public String hash(Schedule schedule) {
        try {
            return CaPdfPreflight.sha256(json.writeValueAsBytes(schedule));
        } catch (java.io.IOException e) {
            throw new IllegalStateException("Cannot hash SHCN schedule", e);
        }
    }

    private DotSinhHoat writable(long dot) {
        var root = dots.find(dot, true);
        if (!Set.of("NHAP", "BI_TRA_LAI").contains(root.getTrangThai()) || root.getNgayPhatHanh() != null)
            throw conflict("STATE_CONFLICT");
        return root;
    }

    private Schedule ready(long dot) {
        if (dots.audienceChanged(dot, reference.sourceId()))
            throw conflict("SHCN_PHAM_VI_LOP_DA_THAY_DOI");
        var template = templates.find(dot);
        if (template == null || "DA_KHOA".equals(template.state()))
            throw conflict("SHCN_CHUA_CO_MAU_BIEN_BAN");
        validator.validateConfiguration(templates.sections(template.id()));
        var schedule = reference.schedule(dot);
        if (schedule.rows().isEmpty() || schedule.rows().stream()
                .anyMatch(r -> !"DA_XEP_LICH".equals(r.trangThai()) || r.ngayHop() == null
                        || r.tietDau() == null || r.tietCuoi() == null || r.tietDau() < 1
                        || r.tietCuoi() < r.tietDau() || !Set.of("ONLINE", "OFFLINE").contains(r.hinhThuc())
                        || "OFFLINE".equals(r.hinhThuc()) && (r.maPhong() == null || r.maPhong().isBlank())))
            throw conflict("SHCN_CHUA_DU_LICH_HOP");
        if (schedule.rows().stream()
                .anyMatch(r -> r.tenKhoa() == null || r.tenLop() == null || r.hoTenGvcn() == null))
            throw new ThongBaoDotFailure(503, "DEPENDENCY_UNAVAILABLE");
        return schedule;
    }

    public Notice upload(AuthAccess.Principal principal, long dot, Supplier<byte[]> source) {
        execute(principal, Action.PREPARE, a -> a);
        byte[] notice = source.get();
        merger.inspect(notice);
        var before = execute(principal, Action.PREPARE, a -> {
            var root = writable(dot);
            var schedule = ready(dot);
            return new Snapshot(hash(schedule), root.getPhienBanGhi(), schedule, a.userId(), a.accountId(),
                    templates.administrative(templates.find(dot)));
        });
        byte[] appendix = pdf.render(before.schedule(), before.administrative());
        var merged = merger.merge(notice, appendix);
        if (files == null)
            throw new ThongBaoDotFailure(503, "DEPENDENCY_UNAVAILABLE");
        execute(principal, Action.PREPARE, a -> a);
        var file = files.store(UUID.randomUUID(), before.owner(), merged.bytes(),
                "thong-bao-shcn-dot-" + dot + ".pdf");
        if (!file.ready())
            throw conflict("FILE_NOT_READY");
        return execute(principal, Action.PREPARE, a -> {
            var root = writable(dot);
            var current = ready(dot);
            if (!before.hash().equals(hash(current)))
                throw conflict("SHCN_LICH_HOP_VUA_THAY_DOI");
            if (!Arrays.equals(before.version(), root.getPhienBanGhi()) || before.owner() != a.userId()
                    || !before.account().equals(a.accountId()))
                throw conflict("VERSION_CONFLICT");
            var saved = repository.save(dot, before.schedule().tenDot(), a.accountId(), a.userId(), file.id(),
                    before.hash(), merged.noticePages(), OffsetDateTime.now(clock));
            repository.audit(a.userId(), "SHCN_THONG_BAO_UPLOAD", saved.root().getId());
            return saved.dto(before.hash()).pages(merged.totalPages());
        });
    }

    public Listing list(AuthAccess.Principal principal, long dot) {
        var visible = execute(principal, Action.READ, a -> {
            var root = dots.find(dot, true);
            access.requireVisible(a, root.getTrangThai(), null);
            String hash = hash(reference.schedule(dot));
            var items = repository.list(dot).stream()
                    .filter(s -> a.prepare() || !"NHAP".equals(s.root().getTrangThai())).map(s -> s.dto(hash))
                    .toList();
            return new Listing(null, items, a.prepare(), a.submit(), a.approveSign());
        });
        var hydrated = visible.items().stream().map(this::pages).toList();
        return execute(principal, Action.READ, a -> {
            var current = dots.find(dot, true);
            access.requireVisible(a, current.getTrangThai(), null);
            var currentHash = hash(reference.schedule(dot));
            var safe = repository.list(dot).stream()
                    .filter(n -> a.prepare() || !"NHAP".equals(n.root().getTrangThai())).map(stored -> {
                        var fresh = stored.dto(currentHash);
                        var previous = hydrated.stream()
                                .filter(n -> n.id().equals(fresh.id()) && n.version().equals(fresh.version())
                                        && n.tepPdfId().equals(fresh.tepPdfId())
                                        && n.phienBanVanBan() == fresh.phienBanVanBan())
                                .findFirst().orElseThrow(() -> conflict("VERSION_CONFLICT"));
                        return fresh.pages(previous.tongSoTrang());
                    }).toList();
            return new Listing(safe.isEmpty() ? null : safe.getFirst(), safe, a.prepare(), a.submit(),
                    a.approveSign());
        });
    }

    private Notice pages(Notice notice) {
        if (files == null)
            throw new ThongBaoDotFailure(503, "DEPENDENCY_UNAVAILABLE");
        return notice.pages(merger.inspect(files.read(Long.parseLong(notice.tepPdfId())).bytes()));
    }

    public byte[] export(AuthAccess.Principal principal, long dot, Runnable validate) {
        var schedule = execute(principal, Action.EXPORT, a -> {
            validate.run();
            dots.find(dot, true);
            return reference.schedule(dot);
        });
        var bytes = excel.export(schedule);
        return execute(principal, Action.EXPORT, a -> bytes);
    }

    private Stored submission(long dot, long id, Submit command) {
        writable(dot);
        var schedule = ready(dot);
        var stored = repository.find(dot, id);
        if (!Arrays.equals(command.version(), stored.root().getPhienBanGhi()))
            throw conflict("VERSION_CONFLICT");
        if (!"NHAP".equals(stored.root().getTrangThai()))
            throw conflict("STATE_CONFLICT");
        if (!command.daXemTruocPdf())
            throw conflict("SHCN_CAN_XEM_TRUOC_PDF");
        if (!stored.hash().equals(hash(schedule)))
            throw conflict("SHCN_LICH_DA_THAY_DOI_CAN_GHEP_LAI");
        return stored;
    }

    private record Submission(Submit command, Stored stored) {
    }

    public Notice submit(AuthAccess.Principal principal, long dot, long id, Supplier<Submit> source) {
        var before = execute(principal, Action.SUBMIT, a -> {
            var command = source.get();
            return new Submission(command, submission(dot, id, command));
        });
        if (files == null)
            throw new ThongBaoDotFailure(503, "DEPENDENCY_UNAVAILABLE");
        if (!files.describe(before.stored().file()).ready())
            throw conflict("FILE_NOT_READY");
        var plan = options.resolvePreparation();
        var result = execute(principal, Action.SUBMIT, a -> {
            var current = submission(dot, id, before.command());
            if (current.documentVersion() != before.stored().documentVersion()
                    || current.file() != before.stored().file())
                throw conflict("VERSION_CONFLICT");
            repository.submit(dot, current, before.command().version(), a.userId(), plan,
                    OffsetDateTime.now(clock));
            repository.audit(a.userId(), "SHCN_THONG_BAO_SUBMIT", id);
            return repository.find(dot, id).dto(current.hash());
        });
        return pages(result);
    }

    public void delete(AuthAccess.Principal principal, long dot, long id, Supplier<byte[]> version) {
        execute(principal, Action.PREPARE, a -> {
            byte[] token = version.get();
            writable(dot);
            var current = repository.find(dot, id);
            if (!"NHAP".equals(current.root().getTrangThai()))
                throw conflict("STATE_CONFLICT");
            if (!Arrays.equals(token, current.root().getPhienBanGhi()))
                throw new ThongBaoDotFailure(412, "VERSION_CONFLICT");
            repository.delete(current, token);
            repository.audit(a.userId(), "SHCN_THONG_BAO_DELETE_DRAFT", id);
            return null;
        });
    }
}
