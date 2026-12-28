package pbl6.ctsv.shcn.phancongkhoa.service;

import java.time.*;
import java.util.*;
import java.util.function.Function;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.shcn.foundation.PhanCongKhoaFoundationPort;
import pbl6.ctsv.shcn.foundation.PhanCongKhoaFoundationPort.*;
import pbl6.ctsv.shcn.phancongkhoa.dto.PhanCongKhoaDtos.*;
import pbl6.ctsv.shcn.phancongkhoa.entity.*;
import pbl6.ctsv.shcn.phancongkhoa.repository.*;
import pbl6.ctsv.shcn.phancongkhoa.validation.PhanCongKhoaRequests.*;
import pbl6.ctsv.shcn.phancongkhoa.exception.PhanCongKhoaFailure;
import static pbl6.ctsv.shcn.phancongkhoa.exception.PhanCongKhoaFailure.*;

public final class PhanCongKhoaService {
    private final TransactionTemplate tx;
    private final FoundationAccess identities;
    private final PhanCongKhoaFoundationPort reference;
    private final PhanCongKhoaRepository repository;
    private final PhanCongKhoaAudit audit;
    private final Clock clock;

    public PhanCongKhoaService(PlatformTransactionManager manager, FoundationAccess identities,
            PhanCongKhoaFoundationPort reference, PhanCongKhoaRepository repository, PhanCongKhoaAudit audit,
            Clock clock) {
        this.tx = new TransactionTemplate(manager);
        this.identities = identities;
        this.reference = reference;
        this.repository = repository;
        this.audit = audit;
        this.clock = clock;
    }

    /** Parse request content inside action, after trusted identity and capability checks. */
    public <T> T thucHien(AuthAccess.Principal principal, boolean write, Function<Actor, T> action) {
        return tx.execute(status -> {
            var actor = reference.quyen(identities.identify(principal, true));
            if (write ? !actor.lap() : !actor.doc())
                throw new PhanCongKhoaFailure(403, "FORBIDDEN");
            return action.apply(actor);
        });
    }

    public <T> T thucHienGui(AuthAccess.Principal principal, Function<Actor, T> action) {
        return tx.execute(status -> {
            var actor = reference.quyen(identities.identify(principal, true));
            if (!actor.guiChuyenVien())
                throw new PhanCongKhoaFailure(403, "FORBIDDEN");
            return action.apply(actor);
        });
    }

    public PhamViDTO phamVi(Actor actor) {
        return reference.phamVi(actor);
    }

    public NamHocDTO namHoc(Actor actor) {
        return new NamHocDTO(reference.namHoc());
    }

    public Khoa khoa(Actor actor, String code, boolean write) {
        var matches = actor.khoa().stream().filter(k -> k.ma().equals(code) && (write ? k.lap() : k.doc()))
                .toList();
        if (matches.isEmpty())
            throw notFound();
        if (matches.size() != 1)
            throw unavailable();
        return matches.getFirst();
    }

    public Page<LopDTO> lop(Actor actor, String code, String year, PageQuery page) {
        return reference.lop(khoa(actor, code, false), year, page);
    }

    public Page<GiangVienDTO> giangVien(Actor actor, String code, PageQuery page) {
        return reference.giangVien(khoa(actor, code, false), page);
    }

    public TrangDanhSachDTO danhSach(Actor actor, String code, String year, Integer version, PageQuery page) {
        var faculty = khoa(actor, code, false);
        var rows = repository.trangDanhSach(code, year, version, page.offset(), page.size());
        var counts = repository.demCacPhanCong(rows.items().stream().map(DanhSachPhanCongKhoa::getId).toList());
        return new TrangDanhSachDTO(
                rows.items().stream().map(r -> tomTat(r, counts.getOrDefault(r.getId(), 0))).toList(),
                page.page(), page.size(), rows.total(), repository.phienBanLonNhat(code, year),
                repository.coBanNhap(code, year),
                year == null ? null : reference.tatCaLopHoatDong(faculty, year).size());
    }

    public DanhSachDTO tao(Actor actor, TaoNhap input) {
        var faculty = khoa(actor, input.maKhoa(), true);
        if (!reference.namHoc().contains(input.namHoc()))
            throw invalid("namHoc");
        if (!faculty.dangHoatDong() || !reference.maLuuDuoc(faculty.ma()))
            throw conflict("SHCN_THAM_CHIEU_KHONG_CON_HOP_LE");
        // Serialize version allocation before taking a predecessor root lock; all creates follow this order.
        int next = repository.phienBanTiepTheo(input.maKhoa(), input.namHoc());
        List<PhanCongGvcnKhoa> inherited = List.of();
        if (input.maDanhSachTruoc() != null) {
            var old = repository.nguonKeThua(input.maDanhSachTruoc())
                    .orElseThrow(PhanCongKhoaFailure::notFound);
            khoa(actor, old.getMaKhoa(), false);
            if (!old.getMaKhoa().equals(input.maKhoa())
                    || !Set.of("DA_GUI_CHUYEN_VIEN", "DA_THAY_THE").contains(old.getTrangThai()))
                throw conflict("SHCN_NGUON_KE_THUA_KHONG_HOP_LE");
            var allowed = activeCodes(reference.tatCaLopHoatDong(faculty, input.namHoc()));
            inherited = repository.cacPhanCong(old.getId()).stream().filter(r -> allowed.contains(r.getMaLop()))
                    .toList();
            if (inherited.size() > 2000)
                throw conflict("SHCN_CAN_REVIEW_GIOI_HAN");
        }
        var now = OffsetDateTime.now(clock);
        var row = repository.taoDanhSach(DanhSachPhanCongKhoa.nhap(input.maKhoa(), input.namHoc(), next,
                input.maDanhSachTruoc(), now, null, actor.accountId(), input.lyDoDieuChinh(), now));
        long id = row.getId();
        if (!inherited.isEmpty())
            repository.saoChepCacDong(id, inherited, now);
        audit.ghi(actor.userId(), "SHCN_KHOA_CREATE_DRAFT", id, input.lyDoDieuChinh());
        return chiTiet(actor, id);
    }

    private static Set<String> activeCodes(List<LopDTO> classes) {
        return classes.stream().filter(LopDTO::coTheChon).map(LopDTO::maLop)
                .collect(java.util.stream.Collectors.toSet());
    }

    public DanhSachDTO chiTiet(Actor actor, long id) {
        var root = locked(actor, id, false);
        var faculty = khoa(actor, root.getMaKhoa(), false);
        var rows = repository.cacPhanCong(id);
        boolean draft = "NHAP".equals(root.getTrangThai());
        List<LopDTO> active = draft ? reference.tatCaLopHoatDong(faculty, root.getNamHoc()) : List.of();
        var allowed = activeCodes(active);
        var classes = reference.lopTheoMa(faculty, rows.stream().map(PhanCongGvcnKhoa::getMaLop).toList());
        var teachers = reference.giangVienTheoMa(faculty,
                rows.stream().map(PhanCongGvcnKhoa::getMaGiaoVien).toList());
        var lines = rows.stream()
                .map(r -> new DongPhanCongDTO(r.getId().toString(), r.getMaLop(), r.getMaGiaoVien(),
                        r.getGhiChu(),
                        draft && !allowed.contains(r.getMaLop()) ? null : classes.get(r.getMaLop()),
                        teachers.get(r.getMaGiaoVien())))
                .toList();
        var assigned = new HashSet<>(rows.stream().map(PhanCongGvcnKhoa::getMaLop).toList());
        var unassigned = active.stream().filter(lop -> !assigned.contains(lop.maLop())).toList();
        return new DanhSachDTO(root.getId().toString(), root.getMaKhoa(), root.getNamHoc(), root.getPhienBan(),
                root.getTrangThai(), instant(root.getHieuLucTu()), instant(root.getHieuLucDen()), rows.size(),
                instant(root.getNgayTao()), instant(root.getNgayCapNhat()),
                root.getMaDanhSachTruoc() == null ? null : root.getMaDanhSachTruoc().toString(),
                root.getMaNguoiLap(), root.getLyDoDieuChinh(),
                Base64.getEncoder().encodeToString(root.getPhienBanGhi()), lines, unassigned,
                instant(root.getNgayGuiChuyenVien()));
    }

    public DanhSachDTO luu(Actor actor, long id, LuuNhap input) {
        var old = locked(actor, id, true);
        var faculty = khoa(actor, old.getMaKhoa(), true);
        if (!Arrays.equals(input.expectedVersion(), old.getPhienBanGhi()))
            throw conflict("VERSION_CONFLICT");
        if (!"NHAP".equals(old.getTrangThai()))
            throw conflict("SHCN_KHONG_CON_LA_NHAP");
        if (!faculty.dangHoatDong() || !reference.maLuuDuoc(faculty.ma()))
            throw conflict("SHCN_THAM_CHIEU_KHONG_CON_HOP_LE");
        if (reference.trungMaLopTheoCollation(
                input.cacPhanCong().stream().map(PhanCongKhoaRepository.DongNhap::maLop).toList()))
            throw invalid("cacPhanCong");
        var allowed = activeCodes(reference.tatCaLopHoatDong(faculty, old.getNamHoc()));
        if (input.cacPhanCong().stream().anyMatch(r -> !allowed.contains(r.maLop())))
            throw conflict("SHCN_THAM_CHIEU_KHONG_CON_HOP_LE");
        var classes = reference.lopTheoMa(faculty,
                input.cacPhanCong().stream().map(PhanCongKhoaRepository.DongNhap::maLop).toList());
        var teachers = reference.giangVienTheoMa(faculty,
                input.cacPhanCong().stream().map(PhanCongKhoaRepository.DongNhap::maGiaoVien).toList());
        for (var row : input.cacPhanCong()) {
            var cls = classes.get(row.maLop());
            var teacher = teachers.get(row.maGiaoVien());
            if (cls == null || teacher == null || !cls.coTheChon() || !teacher.coTheChon())
                throw conflict("SHCN_THAM_CHIEU_KHONG_CON_HOP_LE");
        }
        repository.luuNhap(id, input.expectedVersion(), input.lyDoDieuChinh(), input.cacPhanCong());
        audit.ghi(actor.userId(), "SHCN_KHOA_SAVE_DRAFT", id, input.lyDoDieuChinh());
        return chiTiet(actor, id);
    }

    public void xoa(Actor actor, long id, byte[] expected) {
        var root = locked(actor, id, true);
        if (!Arrays.equals(expected, root.getPhienBanGhi()))
            throw conflict("VERSION_CONFLICT");
        if (!"NHAP".equals(root.getTrangThai()))
            throw conflict("SHCN_KHONG_CON_LA_NHAP");
        repository.xoaNhap(id, expected);
        audit.ghi(actor.userId(), "SHCN_KHOA_DELETE_DRAFT", id, "Xóa bản nháp");
    }

    public DanhSachDTO guiChuyenVien(Actor actor, long id, byte[] expected) {
        // Read immutable identity first, then acquire SHCN write locks in the shared aggregate -> faculty order.
        var hint = repository.timDanhSach(id).orElseThrow(PhanCongKhoaFailure::notFound);
        var scope = actor.khoa().stream().filter(k -> k.ma().equals(hint.getMaKhoa()) && k.guiChuyenVien())
                .toList();
        if (scope.isEmpty())
            throw notFound();
        if (scope.size() != 1)
            throw unavailable();
        var aggregate = repository.khoaTongHopNhap(hint.getNamHoc());
        repository.khoaChuoi(hint.getMaKhoa(), hint.getNamHoc());
        var root = repository.khoaDanhSach(id).orElseThrow(PhanCongKhoaFailure::notFound);
        if (!Arrays.equals(expected, root.getPhienBanGhi()))
            throw conflict("VERSION_CONFLICT");
        if (!"NHAP".equals(root.getTrangThai()))
            throw conflict("SHCN_KHONG_CON_LA_NHAP");
        var faculty = scope.getFirst();
        if (!faculty.dangHoatDong() || !reference.maLuuDuoc(faculty.ma()))
            throw conflict("SHCN_THAM_CHIEU_KHONG_CON_HOP_LE");
        var active = reference.tatCaLopHoatDong(faculty, root.getNamHoc());
        if (active.isEmpty())
            throw conflict("SHCN_DANH_SACH_LOP_KHOA_TRONG");
        if (active.stream().anyMatch(lop -> !lop.coTheChon()))
            throw conflict("SHCN_THAM_CHIEU_KHONG_CON_HOP_LE");
        var rows = repository.cacPhanCong(id);
        var selected = new HashSet<>(rows.stream().map(PhanCongGvcnKhoa::getMaLop).toList());
        var classes = reference.lopTheoMa(faculty, selected);
        var teachers = reference.giangVienTheoMa(faculty,
                rows.stream().map(PhanCongGvcnKhoa::getMaGiaoVien).toList());
        for (var row : rows) {
            var cls = classes.get(row.getMaLop());
            var teacher = teachers.get(row.getMaGiaoVien());
            if (cls == null || !cls.coTheChon() || teacher == null || !teacher.coTheChon())
                throw conflict("SHCN_THAM_CHIEU_KHONG_CON_HOP_LE");
        }
        var missing = active.stream().map(LopDTO::maLop).filter(code -> !selected.contains(code)).toList();
        if (!missing.isEmpty())
            throw PhanCongKhoaFailure.thieuLop(missing);
        if (selected.size() != active.size())
            throw conflict("SHCN_THAM_CHIEU_KHONG_CON_HOP_LE");
        repository.chotGui(id, expected, OffsetDateTime.now(clock).withOffsetSameInstant(ZoneOffset.UTC),
                aggregate.orElse(null));
        audit.ghi(actor.userId(), "SHCN_KHOA_SUBMIT_SPECIALIST", id, null);
        return chiTiet(actor, id);
    }

    private DanhSachPhanCongKhoa locked(Actor actor, long id, boolean write) {
        var root = repository.khoaDanhSach(id).orElseThrow(PhanCongKhoaFailure::notFound);
        khoa(actor, root.getMaKhoa(), write);
        return root;
    }

    private static DanhSachTomTatDTO tomTat(DanhSachPhanCongKhoa r, int count) {
        return new DanhSachTomTatDTO(r.getId().toString(), r.getMaKhoa(), r.getNamHoc(), r.getPhienBan(),
                r.getTrangThai(), instant(r.getHieuLucTu()), instant(r.getHieuLucDen()), count,
                instant(r.getNgayTao()), instant(r.getNgayCapNhat()), instant(r.getNgayGuiChuyenVien()));
    }

    private static String instant(OffsetDateTime value) {
        return value == null ? null : value.toInstant().toString();
    }
}
