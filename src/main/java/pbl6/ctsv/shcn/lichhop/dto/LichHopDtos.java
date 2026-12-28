package pbl6.ctsv.shcn.lichhop.dto;

import java.time.LocalDate;
import java.util.List;

public final class LichHopDtos {
    private LichHopDtos() {
    }

    public record Permissions(boolean read, boolean schedule) {
        public boolean canRead() {
            return read || schedule;
        }
    }

    public record Query(int page, int size, int offset, String sort, boolean descending, String khoa,
            String mode, String state, Boolean outside, String search) {
    }

    public record Start(String mode) {
    }

    public record Retry(LocalDate from, LocalDate until) {
    }

    public record Manual(byte[] expectedVersion, LocalDate date, int first, int last, String room) {
        public Manual {
            expectedVersion = expectedVersion.clone();
        }

        @Override
        public byte[] expectedVersion() {
            return expectedVersion.clone();
        }
    }

    public record AcceptedRun(String maYeuCauXepLich, String trangThaiXepLichTongHop, int soLopDuaVaoXep) {
    }

    public record MeetingDTO(String id, String maLop, String tenLop, String maKhoa, String tenKhoa,
            String maGiaoVien, String tenGiaoVien, String hinhThuc, LocalDate tuNgayDoiTuong,
            LocalDate denNgayDoiTuong, LocalDate ngayHop, Integer tietDau, Integer tietCuoi, String maPhong,
            String hienThiDiaDiem, String trangThaiXepLich, boolean ngoaiTietUuTien,
            boolean ngoaiKhungNgayDoiTuong, String loiXepLich, String version) {
    }

    public record Statistics(long tongSoLop, long soLopDaXepLich, long soLopLoiXepLich, long soLopChuaXepLich,
            long soLopDangXepLich, long soLopNgoaiTietUuTien, long soLopOffline, long soLopOnline) {
        public String progress() {
            return LichHopDtos.progress(tongSoLop, soLopDaXepLich, soLopLoiXepLich, soLopDangXepLich > 0);
        }
    }

    public record MeetingPage(String dotId, String trangThaiDot, int tietUuTienDau, int tietUuTienCuoi,
            String trangThaiXepLichTongHop, boolean canSchedule, Statistics thongKe, List<MeetingDTO> items,
            int page, int size, long totalElements) {
        public MeetingPage {
            items = List.copyOf(items);
        }
    }

    public record RoomDTO(String maPhong, String maGiangDuong, int nhomUuTien) {
    }

    public record Availability(boolean gvcnRanh, String lyDoGvcnBan, List<RoomDTO> phongTrong) {
        public Availability {
            phongTrong = List.copyOf(phongTrong);
        }
    }

    public record Conflict(LocalDate ngayHop, int tietDau, int tietCuoi, String lichHopId) {
    }

    public static String progress(long total, long done, long errors, boolean running) {
        if (running)
            return "DANG_XEP_LICH";
        if (total > 0 && done == total)
            return "DU_DIEU_KIEN_TRINH_KY";
        return errors > 0 || done > 0 ? "CO_LOI_XEP_LICH" : "CHUA_XEP_LICH";
    }
}
