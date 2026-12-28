package pbl6.ctsv.shcn.phancongtonghop.service;

import java.util.*;
import pbl6.ctsv.shcn.phancongtonghop.dto.PhanCongTongHopDtos.*;

/** Pure coverage policy shared by the dashboard, detail and both phases of submission. */
public final class PhanCongTongHopCoverage {
    private PhanCongTongHopCoverage() {
    }

    public static TinhHinhKhoaDTO tinh(String year, List<LopThamChieu> classes, List<NguonKhoaDTO> sources,
            List<DongTongHopLopDTO> lines) {
        return tinh(year, classes, sources, lines, null);
    }

    /** A null snapshot means this academic year has no effective version yet. */
    public static TinhHinhKhoaDTO tinh(String year, List<LopThamChieu> classes, List<NguonKhoaDTO> sources,
            List<DongTongHopLopDTO> lines, List<NguonKhoaDTO> effectiveSources) {
        var grouped = new TreeMap<String, List<LopThamChieu>>();
        for (var cls : classes)
            grouped.computeIfAbsent(Objects.toString(cls.maKhoa(), ""), k -> new ArrayList<>()).add(cls);
        var faculties = new ArrayList<KhoaTienDoDTO>();
        for (var entry : grouped.entrySet()) {
            var source = sources.stream().filter(s -> s.maKhoa().equals(entry.getKey())).findFirst()
                    .orElse(null);
            boolean sent = source != null && "DA_GUI_CHUYEN_VIEN".equals(source.trangThai());
            boolean updated = sent && effectiveSources != null
                    && effectiveSources.stream().filter(previous -> previous.maKhoa().equals(entry.getKey()))
                            .noneMatch(previous -> previous.phienBan() >= source.phienBan());
            var assigned = new HashSet<String>();
            if (sent)
                lines.stream().filter(l -> l.maKhoa().equals(entry.getKey()))
                        .forEach(l -> assigned.add(l.maLop()));
            var missing = entry.getValue().stream().map(LopThamChieu::maLop).filter(c -> !assigned.contains(c))
                    .sorted().toList();
            faculties.add(new KhoaTienDoDTO(entry.getKey(), entry.getValue().getFirst().tenKhoa(),
                    entry.getValue().size(), sent, source == null ? null : source.maDanhSachKhoa(),
                    source == null ? null : source.phienBan(),
                    source == null ? null : source.ngayGuiChuyenVien(), updated,
                    entry.getValue().size() - missing.size(), missing));
        }
        int total = classes.size(),
                assigned = faculties.stream().mapToInt(KhoaTienDoDTO::soLopDaPhanCong).sum();
        int sent = (int) faculties.stream().filter(KhoaTienDoDTO::daGui).count();
        boolean current = sources.stream()
                .allMatch(s -> "DA_GUI_CHUYEN_VIEN".equals(s.trangThai()) && !s.coBanMoiHon());
        return new TinhHinhKhoaDTO(year, faculties.size(), sent, total, assigned,
                total > 0 && assigned == total && sent == faculties.size() && current, List.copyOf(faculties));
    }
}
