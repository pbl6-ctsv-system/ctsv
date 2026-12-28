package pbl6.ctsv.shcn.dotsinhhoat.service;

import java.time.*;
import java.util.*;
import java.util.function.Function;
import org.springframework.transaction.*;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.shcn.shared.access.ShcnDotAccess;
import pbl6.ctsv.shcn.shared.access.ShcnDotAccess.Rights;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.shcn.dotsinhhoat.dto.DotDtos.*;
import pbl6.ctsv.shcn.dotsinhhoat.entity.DotSinhHoat;
import pbl6.ctsv.shcn.dotsinhhoat.exception.DotFailure;
import pbl6.ctsv.shcn.dotsinhhoat.reference.*;
import pbl6.ctsv.shcn.dotsinhhoat.repository.DotRepository;
import pbl6.ctsv.shcn.dotsinhhoat.validation.*;

public final class DotService {
    public record Actor(FoundationAccess.Identity identity, Rights permissions) {
    }

    public record Result<T>(T value, boolean canPrepare) {
    }

    public enum Action {
        READ, PREPARE, SEMESTER
    }

    private final TransactionTemplate tx;
    private final FoundationAccess access;
    private final DotReference reference;
    private final DotRepository repository;
    private final Clock clock;
    private final MauService templates;
    private final ShcnDotAccess rights;

    public DotService(PlatformTransactionManager manager, FoundationAccess access, DotReference reference,
            DotRepository repository, Clock clock, MauService templates, ShcnDotAccess rights) {
        this.rights = rights;
        this.templates = templates;
        tx = new TransactionTemplate(manager);
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_SERIALIZABLE);
        this.access = access;
        this.reference = reference;
        this.repository = repository;
        this.clock = clock;
    }

    public <T> Result<T> execute(AuthAccess.Principal principal, Action action, Function<Actor, T> command) {
        return tx.execute(status -> {
            var identity = access.identify(principal, true);
            var p = switch (action) {
            case READ -> rights.requireRead(identity.userId());
            case PREPARE -> rights.requireManage(identity.userId());
            case SEMESTER -> rights.requireSemester(identity.userId());
            };
            return new Result<>(command.apply(new Actor(identity, p)), p.prepare());
        });
    }

    public NhomLopDTO groups(String code) {
        return reference.groups(code);
    }

    public Page<LopTheoKyDTO> classes(String semester, String type, String selector, Query query) {
        return reference.classes(semester, type, selector, query);
    }

    public Page<SinhVienTheoKyDTO> students(String semester, String classroom, Query query) {
        return reference.students(semester, classroom, query);
    }

    public Page<HocKyDTO> semesters(Query query) {
        return reference.semesters(query);
    }

    public Page<DotView> list(Actor actor, Query q) {
        var scope = actor.permissions();
        if (!scope.prepare() && q.maKhoa() != null)
            throw DotFailure.invalid("maKhoa");
        var page = repository.list(q, scope.states());
        return new Page<>(page.items().stream().map(d -> view(d, scope)).toList(), page.page(), page.size(),
                page.totalElements());
    }

    public DotView detail(Actor actor, long id) {
        return view(repository.find(id, false), actor.permissions());
    }

    private DotView view(DotSinhHoat d, Rights scope) {
        if (!scope.states().contains(d.getTrangThai()))
            throw new DotFailure(404, "NOT_FOUND");
        var full = dto(d, scope);
        if (scope.prepare())
            return full;
        return new DotTomTatDTO(full.id(), full.version(), full.maHocKy(), full.tenHocKy(), full.namHoc(),
                full.tenDot(), full.tuNgayTongQuan(), full.denNgayTongQuan(), full.trangThai(),
                full.tongSoLop(), full.soLopDaXepLich(), full.trangThaiXepLichTongHop(),
                scope.notice() ? full.mauBienBanHopLe() : null, full.tacVu());
    }

    public DoiTuongDTO audiences(long id, Query query) {
        var root = repository.find(id, false);
        var c = configuration(root, repository.audiences(id));
        return AudiencePreviewResolver.resolve(Long.toString(id),
                Base64.getEncoder().encodeToString(root.getPhienBanGhi()), c,
                reference.projection(root.getMaHocKy()), query);
    }

    public DotDTO create(Actor actor, CauHinh input) {
        validate(input);
        var semester = reference.semester(input.maHocKy());
        if (semester.namHoc() == null || semester.namHoc().isBlank())
            throw DotFailure.unavailable();
        long assignment = repository.activeAssignment(semester.namHoc());
        repository.requireNoOpenRound(input.maHocKy());
        var snapshot = reference.requireAudiences(input.maHocKy(), input.doiTuongApDung());
        var selected = AudiencePreviewResolver.selected(input, snapshot);
        var assignments = coverage(assignment, selected);
        var now = OffsetDateTime.now(clock);
        var root = repository.create(input, assignment, actor.identity().principal().accountId().toString(),
                now);
        repository.synchronize(root.getId(), input.doiTuongApDung(), selected, assignments, now);
        var draft = input.mauBienBan() == null
                ? new pbl6.ctsv.shcn.dotsinhhoat.dto.MauDtos.Draft("Biên bản sinh hoạt chủ nhiệm",
                        TemplateDictionary.defaults())
                : input.mauBienBan();
        if (templates == null)
            throw new IllegalStateException("SHCN template service is required");
        templates.saveWithRound(root.getId(), draft, actor);
        repository.audit(actor.identity().userId(), "SHCN_DOT_CREATE", root.getId());
        return dto(repository.find(root.getId(), false), rights.requireSavedRound(actor.identity().userId()));
    }

    public DotDTO update(Actor actor, long id, SuaDot input) {
        var root = repository.find(id, true);
        if (!Arrays.equals(root.getPhienBanGhi(), input.expectedVersion()))
            throw new DotFailure(409, "VERSION_CONFLICT");
        writable(root);
        repository.requireNotScheduling(id);
        var patch = input.cauHinh();
        // Service boundary also rejects caller-supplied immutable fields and template updates.
        if (patch.maHocKy() != null)
            throw DotFailure.invalid("maHocKy");
        if (patch.mauBienBan() != null)
            throw DotFailure.invalid("mauBienBan");
        var c = new CauHinh(root.getMaHocKy(), patch.tenDot() == null ? root.getTenDot() : patch.tenDot(),
                patch.tietUuTienDau() == null ? (int) root.getTietUuTienDau() : patch.tietUuTienDau(),
                patch.tietUuTienCuoi() == null ? (int) root.getTietUuTienCuoi() : patch.tietUuTienCuoi(),
                patch.doiTuongApDung() == null ? repository.audiences(id) : patch.doiTuongApDung());
        validate(c);
        var now = OffsetDateTime.now(clock);
        if (patch.doiTuongApDung() != null) {
            var snapshot = reference.requireAudiences(c.maHocKy(), c.doiTuongApDung());
            var selected = AudiencePreviewResolver.selected(c, snapshot);
            var assignments = coverage(root.getMaDanhSachPhanCongTongHop(), selected);
            repository.update(id, input.expectedVersion(), c, now);
            repository.synchronize(id, c.doiTuongApDung(), selected, assignments, now);
        } else
            repository.update(id, input.expectedVersion(), c, now);
        repository.audit(actor.identity().userId(), "SHCN_DOT_UPDATE", id);
        return dto(repository.find(id, false), rights.requireSavedRound(actor.identity().userId()));
    }

    public void delete(Actor actor, long id, byte[] token) {
        var root = repository.find(id, true);
        if (!Arrays.equals(root.getPhienBanGhi(), token))
            throw new DotFailure(412, "VERSION_CONFLICT");
        if (!"NHAP".equals(root.getTrangThai()))
            throw new DotFailure(409, "SHCN_KHONG_THE_XOA_DOT");
        repository.requireNotScheduling(id);
        repository.hardDeleteDraft(id, token);
        repository.audit(actor.identity().userId(), "SHCN_DOT_DELETE", id);
    }

    private Map<String, PhanCongLop> coverage(long assignment, List<ChonLop> selected) {
        // The effective faculty sources span the year. Only validate classes
        // resolved from the selected groups of this round's semester.
        var inScope = new HashSet<String>();
        selected.forEach(row -> inScope.add(row.maLop()));
        var map = new LinkedHashMap<String, PhanCongLop>();
        for (var a : repository.assignmentClasses(assignment)) {
            if (!inScope.contains(a.maLop()))
                continue;
            if (map.putIfAbsent(a.maLop(), a) != null)
                throw DotFailure.unavailable();
        }
        var missing = selected.stream().filter(s -> {
            var a = map.get(s.maLop());
            return a == null || a.maGiaoVien() == null || a.maGiaoVien().isBlank() || s.maKhoa() == null
                    || !s.maKhoa().equals(a.maKhoa());
        }).map(ChonLop::maLop).toList();
        if (!missing.isEmpty())
            throw DotFailure.missing(missing);
        if (selected.isEmpty())
            throw new DotFailure(409, "SOURCE_MAPPING_INCOMPLETE");
        return map;
    }

    private static void validate(CauHinh c) {
        if (c.tenDot() == null || c.tenDot().isBlank() || c.tenDot().length() > 200
                || !c.tenDot().strip().equals(c.tenDot()))
            throw DotFailure.invalid("tenDot");
        if (c.tietUuTienDau() == null || c.tietUuTienDau() < 1 || c.tietUuTienDau() > 16)
            throw DotFailure.invalid("tietUuTienDau");
        if (c.tietUuTienCuoi() == null || c.tietUuTienCuoi() < c.tietUuTienDau() || c.tietUuTienCuoi() > 16)
            throw DotFailure.invalid("tietUuTienCuoi");
        if (c.doiTuongApDung() == null || c.doiTuongApDung().isEmpty() || c.doiTuongApDung().size() > 1000)
            throw DotFailure.invalid("doiTuongApDung");
        var keys = new HashSet<String>();
        for (var g : c.doiTuongApDung())
            if (!Set.of("KHOA_HOC", "LOP").contains(g.loaiDoiTuong()) || g.maDoiTuong() == null
                    || !keys.add(g.loaiDoiTuong() + ":" + g.maDoiTuong())
                    || !Set.of("OFFLINE", "ONLINE").contains(g.hinhThuc()) || g.tuNgay() == null
                    || g.denNgay() == null || g.denNgay().isBefore(g.tuNgay()))
                throw DotFailure.invalid("doiTuongApDung");
        if (c.mauBienBan() != null)
            new MauRequests().validate(c.mauBienBan());
    }

    public static void writable(DotSinhHoat root) {
        if (!Set.of("NHAP", "BI_TRA_LAI").contains(root.getTrangThai()) || root.getNgayPhatHanh() != null)
            throw new DotFailure(409, "STATE_CONFLICT");
    }

    private static CauHinh configuration(DotSinhHoat r, List<DoiTuong> a) {
        return new CauHinh(r.getMaHocKy(), r.getTenDot(), (int) r.getTietUuTienDau(),
                (int) r.getTietUuTienCuoi(), a);
    }

    private static String time(OffsetDateTime value) {
        return value == null ? null : value.toInstant().toString();
    }

    private DotDTO dto(DotSinhHoat d, Rights scope) {
        var tasks = new TacVu(scope.canSeeSchedule(d.getTrangThai()), scope.schedule(),
                scope.canSeeNotice(d.getTrangThai()), scope.canSeePublication(d.getTrangThai()));
        var a = repository.audiences(d.getId());
        var info = repository.information(d);
        var from = a.stream().map(DoiTuong::tuNgay).min(Comparator.naturalOrder()).orElse(null);
        var until = a.stream().map(DoiTuong::denNgay).max(Comparator.naturalOrder()).orElse(null);
        var state = pbl6.ctsv.shcn.lichhop.dto.LichHopDtos.progress(info.tongSoLop(), info.daXep(), info.loi(),
                info.dangXep());
        return new DotDTO(d.getId().toString(), Base64.getEncoder().encodeToString(d.getPhienBanGhi()),
                d.getMaHocKy(), reference.semesterName(d.getMaHocKy()), info.namHoc(), d.getTenDot(),
                d.getMaDanhSachPhanCongTongHop().toString(), info.phienBan(), d.getTietUuTienDau(),
                d.getTietUuTienCuoi(), from, until, d.getTrangThai(), a.size(), info.tongSoLop(), info.daXep(),
                info.loi(), state, info.mauHopLe(), time(d.getNgayTao()), time(d.getNgayCapNhat()), a, tasks);
    }
}
