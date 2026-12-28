package pbl6.ctsv.shcn.thongbaodot.dto;

import java.time.LocalDate;
import java.util.*;

public final class ThongBaoDotDtos {
    private ThongBaoDotDtos() {
    }

    public record ScheduleRow(String maKhoa, String tenKhoa, String maLop, String tenLop, String maGiaoVien,
            String hoTenGvcn, String hinhThuc, LocalDate ngayHop, Integer tietDau, Integer tietCuoi,
            String maPhong, String trangThai, boolean ngoaiTietUuTien) {
        public String room() {
            return "ONLINE".equals(hinhThuc) ? "Ms Teams" : Objects.toString(maPhong, "");
        }

        private List<String> cells(int index, String notes) {
            return List.of(Integer.toString(index), maLop, Objects.toString(hoTenGvcn, ""),
                    tietDau == null || tietCuoi == null ? "" : tietDau + "-" + tietCuoi,
                    ngayHop == null ? ""
                            : ngayHop.format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy")),
                    room(), notes);
        }

        public List<String> pdfCells(int index) {
            return cells(index, "ONLINE".equals(hinhThuc) ? "Online" : "");
        }

        public List<String> excelCells(int index) {
            String notes = "ONLINE".equals(hinhThuc) ? "Online" : "";
            if (ngoaiTietUuTien)
                notes += (notes.isEmpty() ? "" : "; ") + "Ngoài tiết ưu tiên";
            return cells(index, notes);
        }
    }

    public record Schedule(String tenDot, String maHocKy, String tenHocKy, String namHoc, int tietUuTienDau,
            int tietUuTienCuoi, List<ScheduleRow> rows) {
        public Schedule {
            rows = rows.stream()
                    .sorted(Comparator.comparing(ScheduleRow::maKhoa).thenComparing(ScheduleRow::maLop))
                    .toList();
        }
    }

    public record Notice(String id, int phienBan, String trangThai, String maHoSoTaiLieu, String tepPdfId,
            int soTrangThongBao, Integer tongSoTrang, boolean duLieuLichDaThayDoi, String lyDoTraLai,
            String version, int phienBanVanBan) {
        public Notice pages(int total) {
            return new Notice(id, phienBan, trangThai, maHoSoTaiLieu, tepPdfId, soTrangThongBao, total,
                    duLieuLichDaThayDoi, lyDoTraLai, version, phienBanVanBan);
        }
    }

    public record Listing(Notice hienHanh, List<Notice> items, boolean canPrepare, boolean canSubmit,
            boolean canApproveSign) {
        public Listing {
            items = List.copyOf(items);
        }

        public Listing(Notice current, List<Notice> items) {
            this(current, items, false, false, false);
        }
    }
}
