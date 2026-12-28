package pbl6.ctsv.shcn.phancongtonghop.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.security.MessageDigest;
import java.time.*;
import java.util.*;
import java.util.function.*;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.*;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.shared.files.ManagedFiles;
import pbl6.ctsv.shared.files.FileProblem;
import pbl6.ctsv.shcn.phancongtonghop.dto.PhanCongTongHopDtos.*;
import pbl6.ctsv.shcn.phancongtonghop.entity.DanhSachPhanCongTongHop;
import pbl6.ctsv.shcn.phancongtonghop.exception.PhanCongTongHopFailure;
import pbl6.ctsv.shcn.phancongtonghop.pdf.PhanCongTongHopPdfGenerator;
import pbl6.ctsv.shcn.phancongtonghop.reference.PhanCongTongHopReferencePort;
import pbl6.ctsv.shcn.phancongtonghop.reference.PhanCongTongHopReferencePort.*;
import pbl6.ctsv.shcn.phancongtonghop.repository.PhanCongTongHopRepository;
import pbl6.ctsv.shcn.phancongtonghop.validation.PhanCongTongHopRequests.*;
import static pbl6.ctsv.shcn.phancongtonghop.exception.PhanCongTongHopFailure.*;
import static pbl6.ctsv.shcn.phancongtonghop.repository.PhanCongTongHopRepository.instant;

public final class PhanCongTongHopService {
    private final TransactionTemplate tx;
    private final FoundationAccess identity;
    private final PhanCongTongHopReferencePort reference;
    private final PhanCongTongHopRepository repository;
    private final ManagedFiles files;
    private final PhanCongTongHopPdfGenerator pdf;
    private final Clock clock;
    private final ObjectMapper json;

    public PhanCongTongHopService(PlatformTransactionManager manager, FoundationAccess identity,
            PhanCongTongHopReferencePort reference, PhanCongTongHopRepository repository, ManagedFiles files,
            PhanCongTongHopPdfGenerator pdf, Clock clock, ObjectMapper json) {
        tx = new TransactionTemplate(manager);
        this.identity = identity;
        this.reference = reference;
        this.repository = repository;
        this.files = files;
        this.pdf = pdf;
        this.clock = clock;
        this.json = json;
    }

    /** Auth and scope precede request parsing and object lookup. Called again in phase two. */
    @SuppressWarnings("unchecked") // Only replaces a matched DTO with another instance of that exact record type.
    public <T> T thucHien(AuthAccess.Principal principal, Quyen permission, Function<Actor, T> action) {
        if (TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("SHCN request owns its local transaction");
        T result = tx.execute(s -> {
            var actor = reference.require(identity.identify(principal, true), permission);
            return action.apply(actor);
        });
        // Resolve Shared Files metadata only after business locks are released, including detail responses.
        if (result instanceof TongHopChiTietDTO detail && detail.tepGoc() != null)
            return (T) detail.voiTepGoc(tep(Long.parseLong(detail.tepGoc().id())));
        return result;
    }

    public NamHocDTO namHoc() {
        return new NamHocDTO(reference.namHoc());
    }

    private static String token(DanhSachPhanCongTongHop r) {
        return Base64.getEncoder().encodeToString(r.getPhienBanGhi());
    }

    public TrangTongHopDTO danhSach(Actor actor, String year, String state, PageQuery p) {
        var page = repository.page(year, state, p.page(), p.size(), p.offset(), actor.visibleStates());
        return new TrangTongHopDTO(page.items().stream()
                .map(r -> new TongHopTomTatDTO(r.getId().toString(), token(r), r.getNamHoc(), r.getMaHocKy(),
                        r.getPhienBan(), r.getTrangThai(), instant(r.getNgayCoHieuLuc()), r.getLyDoTraLai(),
                        instant(r.getNgayTao()), instant(r.getNgayCapNhat())))
                .toList(), p.page(), p.size(), page.totalElements(), actor.capabilities());
    }

    public TinhHinhKhoaDTO tinhHinh(String year) {
        return tinhHinh(year, null);
    }

    public TinhHinhKhoaDTO tinhHinh(String year, String semester) {
        reference.kiemTraHocKy(year, semester);
        // Preserve aggregate -> faculty lock order even for intake/eligibility reads.
        var pending = repository.processing(year);
        var effective = repository.effective(year);
        boolean returned = repository.hasReturnedAfterEffective(year);
        var classes = reference.lopTheoHocKy(year, semester);
        var sources = repository.currentSources(year);
        var faculties = classes.stream().map(LopThamChieu::maKhoa).filter(Objects::nonNull)
                .collect(java.util.stream.Collectors.toSet());
        var current = sources.stream().filter(s -> faculties.contains(s.maKhoa())).toList();
        var published = effective.map(repository::sources).orElse(null);
        boolean changed = published == null
                || !new HashSet<>(ids(current)).equals(new HashSet<>(ids(published)));
        return PhanCongTongHopCoverage
                .tinh(year, classes, current, linesInScope(classes, repository.lines(ids(current))), published)
                .voiDieuKien(pending.orElse(null), changed, returned);
    }

    private static List<String> ids(List<NguonKhoaDTO> sources) {
        return sources.stream().map(NguonKhoaDTO::maDanhSachKhoa).toList();
    }

    public Page<DongTongHopLopDTO> chiTietLop(Actor actor, long id, String faculty, PageQuery query) {
        var root = visible(actor, locked(id, null, null));
        var classes = archived(root) ? data(root).classes()
                : reference.lopTheoHocKy(root.getNamHoc(), root.getMaHocKy());
        return reference.chiTietLop(id, classes, faculty, query);
    }

    public DanhSachPhanCongTongHop visible(Actor actor, DanhSachPhanCongTongHop root) {
        if (!actor.canView(root.getTrangThai()))
            throw notFound();
        return root;
    }

    public DanhSachPhanCongTongHop locked(long id, byte[] expected, String state) {
        var r = repository.lock(id).orElseThrow(PhanCongTongHopFailure::notFound);
        if (expected != null && !Arrays.equals(expected, r.getPhienBanGhi()))
            throw conflict("VERSION_CONFLICT");
        if (state != null && !state.equals(r.getTrangThai()))
            throw conflict("SHCN_TRANG_THAI_KHONG_HOP_LE");
        return r;
    }

    public TongHopChiTietDTO tao(Actor actor, TaoNhap input) {
        reference.kiemTraHocKy(input.namHoc(), input.maHocKy());
        int next = repository.nextVersion(input.namHoc());
        boolean returned = false;
        if (input.maDanhSachTruoc() != null) {
            var old = locked(input.maDanhSachTruoc(), null, null);
            if (!input.namHoc().equals(old.getNamHoc())
                    || !Set.of("BI_TRA_LAI", "CO_HIEU_LUC", "DA_THAY_THE").contains(old.getTrangThai()))
                throw conflict("SHCN_NGUON_KE_THUA_KHONG_HOP_LE");
            returned = "BI_TRA_LAI".equals(old.getTrangThai());
        }
        if (!returned && !sourcesChanged(input.namHoc(), input.maHocKy()))
            throw conflict("SHCN_KHONG_CO_THAY_DOI_TU_CAC_KHOA");
        var root = repository.create(DanhSachPhanCongTongHop.nhap(input.namHoc(), input.maHocKy(), next,
                input.maDanhSachTruoc(), actor.accountId(), input.ghiChu(), OffsetDateTime.now(clock)));
        long id = root.getId();
        repository.sync(id, activeSources(input.namHoc(), input.maHocKy()));
        repository.audit(actor.userId(), "SHCN_TONG_HOP_CREATE_DRAFT", id, input.ghiChu());
        return chiTiet(actor, id);
    }

    private List<NguonKhoaDTO> activeSources(String year, String semester) {
        var faculties = reference.lopTheoHocKy(year, semester).stream().map(LopThamChieu::maKhoa)
                .filter(Objects::nonNull).collect(java.util.stream.Collectors.toSet());
        return repository.currentSources(year).stream().filter(s -> faculties.contains(s.maKhoa())).toList();
    }

    private boolean sourcesChanged(String year, String semester) {
        var effective = repository.effective(year);
        if (effective.isEmpty())
            return true;
        var current = new HashSet<>(ids(activeSources(year, semester)));
        var published = new HashSet<>(ids(repository.sources(effective.get())));
        return !current.equals(published);
    }

    private boolean canRepeatAfterReturn(DanhSachPhanCongTongHop root) {
        if (root.getMaDanhSachTruoc() == null)
            return false;
        var previous = repository.lock(root.getMaDanhSachTruoc()).orElse(null);
        return previous != null && root.getNamHoc().equals(previous.getNamHoc())
                && "BI_TRA_LAI".equals(previous.getTrangThai());
    }

    public TongHopChiTietDTO luu(Actor actor, long id, Lenh input) {
        var r = locked(id, input.expectedVersion(), "NHAP");
        reference.kiemTraHocKy(r.getNamHoc(), input.maHocKy());
        boolean changedSemester = !Objects.equals(r.getMaHocKy(), input.maHocKy());
        repository.save(id, input.expectedVersion(), input.maHocKy(), input.ghiChu(),
                OffsetDateTime.now(clock));
        if (changedSemester)
            repository.sync(id, activeSources(r.getNamHoc(), input.maHocKy()));
        repository.audit(actor.userId(), "SHCN_TONG_HOP_UPDATE_DRAFT", id, input.ghiChu());
        return chiTiet(actor, id);
    }

    public TongHopChiTietDTO dongBo(Actor actor, long id, Lenh input) {
        var r = locked(id, input.expectedVersion(), "NHAP");
        repository.sync(id, activeSources(r.getNamHoc(), r.getMaHocKy()));
        repository.audit(actor.userId(), "SHCN_TONG_HOP_SYNC_FACULTIES", id, null);
        return chiTiet(actor, id);
    }

    public void xoa(Actor actor, long id, Lenh input) {
        locked(id, input.expectedVersion(), "NHAP");
        repository.delete(id);
        repository.audit(actor.userId(), "SHCN_TONG_HOP_DELETE_DRAFT", id, null);
    }

    private record Data(List<LopThamChieu> classes, List<NguonKhoaDTO> sources, List<DongTongHopLopDTO> lines,
            TinhHinhKhoaDTO coverage) {
    }

    private static List<DongTongHopLopDTO> linesInScope(List<LopThamChieu> classes,
            List<DongTongHopLopDTO> lines) {
        var faculties = new HashMap<String, String>();
        classes.forEach(c -> faculties.put(c.maLop(), c.maKhoa()));
        return lines.stream().filter(
                l -> faculties.containsKey(l.maLop()) && Objects.equals(faculties.get(l.maLop()), l.maKhoa()))
                .toList();
    }

    private static boolean archived(DanhSachPhanCongTongHop root) {
        return "CO_HIEU_LUC".equals(root.getTrangThai()) || "DA_THAY_THE".equals(root.getTrangThai());
    }

    private Data data(DanhSachPhanCongTongHop root) {
        var current = repository.currentSources(root.getNamHoc());
        var attached = repository.sources(root.getId());
        // Legacy faculty lists may exactly represent the signed semester. Only trust
        // that reconstruction when its dataset matches the locked PDF's fingerprint.
        if (archived(root)) {
            var document = repository.document(root);
            if (document.isPresent()) {
                var original = reference.boSungTen(repository.lines(ids(attached)));
                var saved = original.stream()
                        .map(l -> new LopThamChieu(l.maLop(), l.tenLop(), l.maKhoa(), l.tenKhoa())).distinct()
                        .toList();
                var candidate = assemble(root, saved, current, attached, original);
                if (hash(root, candidate).equals(document.get().datasetHash()))
                    return candidate;
            }
        }
        var classes = reference.lopTheoHocKy(root.getNamHoc(), root.getMaHocKy());
        var lines = reference.boSungTen(linesInScope(classes, repository.lines(ids(attached))));
        return assemble(root, classes, current, attached, lines);
    }

    private Data assemble(DanhSachPhanCongTongHop root, List<LopThamChieu> classes, List<NguonKhoaDTO> current,
            List<NguonKhoaDTO> attached, List<DongTongHopLopDTO> lines) {
        var names = new HashMap<String, String>();
        classes.forEach(c -> {
            if (c.maKhoa() != null)
                names.put(c.maKhoa(), c.tenKhoa());
        });
        var sources = attached
                .stream().filter(
                        s -> names.containsKey(s.maKhoa()))
                .map(s -> new NguonKhoaDTO(s.maDanhSachKhoa(), s.maKhoa(), names.get(s.maKhoa()), s.phienBan(),
                        s.trangThai(), s.ngayGuiChuyenVien(),
                        current.stream().anyMatch(c -> c.maKhoa().equals(s.maKhoa())
                                && !c.maDanhSachKhoa().equals(s.maDanhSachKhoa()))))
                .toList();
        return new Data(classes, sources, lines,
                PhanCongTongHopCoverage.tinh(root.getNamHoc(), classes, sources, lines));
    }

    public TongHopChiTietDTO chiTiet(Actor actor, long id) {
        var r = visible(actor, locked(id, null, null));
        var d = data(r);
        var c = d.coverage();
        boolean draft = "NHAP".equals(r.getTrangThai()),
                waiting = "CHO_PHO_PHONG_XAC_NHAN".equals(r.getTrangThai());
        TepDTO original = repository.document(r)
                .filter(doc -> doc.fileId() != null && (!draft || doc.datasetHash().equals(hash(r, d))))
                .map(doc -> new TepDTO(Long.toString(doc.fileId()), null, 0, null, false)).orElse(null);
        return new TongHopChiTietDTO(r.getId().toString(), token(r), r.getNamHoc(), r.getMaHocKy(),
                r.getPhienBan(), r.getMaDanhSachTruoc() == null ? null : r.getMaDanhSachTruoc().toString(),
                r.getTrangThai(), r.getMaNguoiTongHop(), r.getMaNguoiXacNhan(), instant(r.getNgayXacNhan()),
                r.getLyDoTraLai(), r.getMaHoSoTaiLieu(), instant(r.getNgayCoHieuLuc()), r.getGhiChu(),
                instant(r.getNgayTao()), instant(r.getNgayCapNhat()), d.sources().size(), c.tongSoKhoaCoLop(),
                c.soLopDaPhanCong(), c.tongSoLopToanTruong(), c.duDieuKienTrinh(),
                c.cacKhoa().stream().filter(k -> !k.daGui()).map(KhoaTienDoDTO::maKhoa).toList(),
                c.cacKhoa().stream().flatMap(k -> k.cacLopThieu().stream()).sorted().toList(), d.sources(),
                original, null, draft && actor.prepare(), draft && actor.prepare(),
                draft && actor.submit() && c.duDieuKienTrinh(), waiting && actor.confirm(),
                waiting && actor.confirm(), "CHO_BGH_KY".equals(r.getTrangThai()) && actor.sign());
    }

    private TepDTO tep(long id) {
        if (files == null)
            return new TepDTO(Long.toString(id), null, 0, null, false);
        try {
            var f = files.describe(id);
            return new TepDTO(Long.toString(f.id()), f.name(), f.size(), f.sha256(), f.ready());
        } catch (FileProblem e) {
            if (e.status() == 404)
                return new TepDTO(Long.toString(id), null, 0, null, false);
            throw e;
        }
    }

    private String hash(DanhSachPhanCongTongHop root, Data data) {
        try {
            return HexFormat.of()
                    .formatHex(
                            MessageDigest.getInstance("SHA-256")
                                    .digest(json.writeValueAsBytes(
                                            Arrays.asList(PhanCongTongHopPdfGenerator.TEMPLATE_VERSION,
                                                    root.getNamHoc(), root.getPhienBan(), root.getMaHocKy(),
                                                    root.getGhiChu(),
                                                    data.classes().stream()
                                                            .sorted(Comparator.comparing(LopThamChieu::maLop))
                                                            .toList(),
                                                    data.sources().stream()
                                                            .sorted(Comparator.comparing(NguonKhoaDTO::maKhoa))
                                                            .toList(),
                                                    data.lines().stream()
                                                            .sorted(Comparator
                                                                    .comparing(DongTongHopLopDTO::maKhoa)
                                                                    .thenComparing(DongTongHopLopDTO::maLop))
                                                            .toList()))));
        } catch (Exception e) {
            throw unavailable();
        }
    }

    private Data ready(DanhSachPhanCongTongHop root) {
        if (!canRepeatAfterReturn(root) && !sourcesChanged(root.getNamHoc(), root.getMaHocKy()))
            throw conflict("SHCN_KHONG_CO_THAY_DOI_TU_CAC_KHOA");
        var d = data(root);
        if (d.sources().stream().anyMatch(s -> !"DA_GUI_CHUYEN_VIEN".equals(s.trangThai()) || s.coBanMoiHon()))
            throw conflict("SHCN_NGUON_KHOA_DA_THAY_THE");
        if (!d.coverage().duDieuKienTrinh())
            throw new PhanCongTongHopFailure(409, "SHCN_CHUA_DU_100_PHAN_TRAM_LOP_TOAN_TRUONG", Map.of(
                    "cacKhoaThieu",
                    d.coverage().cacKhoa().stream().filter(k -> !k.daGui()).map(KhoaTienDoDTO::maKhoa).toList(),
                    "cacLopThieu",
                    d.coverage().cacKhoa().stream().flatMap(k -> k.cacLopThieu().stream()).sorted().toList()));
        if (d.lines().stream()
                .anyMatch(l -> l.hoTenGvcn() == null || l.hoTenGvcn().isBlank() || l.tenKhoa() == null))
            throw conflict("SHCN_THAM_CHIEU_KHONG_CON_HOP_LE");
        return d;
    }

    private record Prepared(Lenh command, long owner, String hash, PhanCongTongHopPdfGenerator.Spec spec) {
    }

    public TongHopChiTietDTO xemTruoc(AuthAccess.Principal principal, long id, Supplier<Lenh> input) {
        if (TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("Submission owns two separate local transactions");
        Prepared plan = thucHien(principal, Quyen.SUBMIT, actor -> {
            var cmd = input.get();
            var root = locked(id, cmd.expectedVersion(), "NHAP");
            var d = ready(root);
            return new Prepared(cmd, actor.userId(), hash(root, d), new PhanCongTongHopPdfGenerator.Spec(
                    root.getNamHoc(), root.getPhienBan(), clock.instant(), d.lines(), root.getMaHocKy()));
        });
        if (files == null)
            throw unavailable();
        byte[] bytes = pdf.render(plan.spec());
        var file = files.store(UUID.randomUUID(), plan.owner(), bytes,
                "phan-cong-gvcn-tong-hop-" + id + ".pdf");
        if (!file.ready())
            throw conflict("FILE_NOT_READY");
        return thucHien(principal, Quyen.SUBMIT, actor -> {
            var root = locked(id, plan.command().expectedVersion(), "NHAP");
            var d = ready(root);
            if (!plan.hash().equals(hash(root, d)))
                throw conflict("VERSION_CONFLICT");
            var now = OffsetDateTime.now(clock);
            var document = repository.createDocument(root, actor.userId(), file.id(), plan.hash(), now);
            repository.attachPreview(id, plan.command().expectedVersion(), document, now);
            repository.audit(actor.userId(), "SHCN_TONG_HOP_PREVIEW_PDF", id, null);
            return chiTiet(actor, id);
        });
    }

    private record Submission(Lenh command, String hash, UUID document, long fileId, long versionId) {
    }

    public TongHopChiTietDTO trinh(AuthAccess.Principal principal, long id, Supplier<Lenh> input) {
        if (TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("Submission owns its local transactions");
        Submission plan = thucHien(principal, Quyen.SUBMIT, actor -> {
            var cmd = input.get();
            var root = locked(id, cmd.expectedVersion(), "NHAP");
            var d = ready(root);
            String hash = hash(root, d);
            var document = repository.document(root)
                    .filter(doc -> doc.fileId() != null && hash.equals(doc.datasetHash()))
                    .orElseThrow(() -> conflict("SHCN_CAN_XEM_TRUOC_PDF"));
            return new Submission(cmd, hash, UUID.fromString(root.getMaHoSoTaiLieu()), document.fileId(),
                    document.versionId());
        });
        if (files == null)
            throw unavailable();
        if (!files.describe(plan.fileId()).ready())
            throw conflict("FILE_NOT_READY");
        return thucHien(principal, Quyen.SUBMIT, actor -> {
            var root = locked(id, plan.command().expectedVersion(), "NHAP");
            var d = ready(root);
            var document = repository.document(root).orElseThrow(() -> conflict("SHCN_CAN_XEM_TRUOC_PDF"));
            if (!plan.hash().equals(hash(root, d)) || !plan.hash().equals(document.datasetHash())
                    || !plan.document().toString().equals(root.getMaHoSoTaiLieu())
                    || document.versionId() != plan.versionId()
                    || !Objects.equals(document.fileId(), plan.fileId()))
                throw conflict("VERSION_CONFLICT");
            repository.submit(id, plan.command().expectedVersion(), plan.document(), OffsetDateTime.now(clock));
            repository.audit(actor.userId(), "SHCN_TONG_HOP_SUBMIT_DEPUTY", id, null);
            return chiTiet(actor, id);
        });
    }
}
