package pbl6.ctsv.shcn.phathanh.dto;

import java.time.LocalDate;
import java.util.List;

public final class PhatHanhDtos {
    private PhatHanhDtos() {
    }

    public record Permissions(boolean read, boolean publish) {
        public boolean canRead() {
            return read || publish;
        }
    }

    public record LopLoi(String maLop, String tenLop, String maKhoa, boolean thieuTaiKhoanGvcn,
            boolean thieuTaiKhoanLopTruong, boolean trungLopTruong) {
    }

    public record KiemTra(String dotId, String version, String trangThai, boolean duocPhatHanh,
            List<String> lyDo, int tongSoLop, long soSinhVienChuaCoTaiKhoan, List<LopLoi> lopLoi) {
    }

    public record PhatHanh(String dotId, String trangThai, String ngayPhatHanh, String maThongBaoPhatHanh,
            int soThongBao, long soNguoiNhan, long soSinhVienChuaCoTaiKhoan) {
    }

    public record Counts(long tongSoNguoiNhan, long soDaChuyenThanhCong, long soDaDoc) {
        public Counts plus(Counts b) {
            return new Counts(tongSoNguoiNhan + b.tongSoNguoiNhan, soDaChuyenThanhCong + b.soDaChuyenThanhCong,
                    soDaDoc + b.soDaDoc);
        }

        public static Counts zero() {
            return new Counts(0, 0, 0);
        }
    }

    public record CountsByGroup(String nhom, long tongSoNguoiNhan, long soDaChuyenThanhCong, long soDaDoc) {
        public Counts counts() {
            return new Counts(tongSoNguoiNhan, soDaChuyenThanhCong, soDaDoc);
        }
    }

    public record ClassProgress(String maLop, String tenLop, String maKhoa, Counts tong,
            List<CountsByGroup> theoNhom) {
    }

    public record TienDo(String dotId, String trangThai, Counts tong, List<CountsByGroup> theoNhom,
            List<ClassProgress> theoLop) {
    }

    /** Internal projection, never returned as an API response. Teacher is frozen on this round's schedule. */
    public record ClassRow(long id, long classId, String maLop, String tenLop, String maKhoa, String maGiaoVien,
            String tenGiaoVien, Long teacherUser, String state, LocalDate date, Integer first, Integer last,
            String mode, String room) {
        public boolean scheduled() {
            return "DA_XEP_LICH".equals(state) && date != null && first != null && last != null && first >= 1
                    && last >= first && last <= 16
                    && ("ONLINE".equals(mode) || "OFFLINE".equals(mode) && room != null && !room.isBlank());
        }
    }

    public record Recipient(long userId, String group) {
    }

    public record ProgressRow(String maLop, String tenLop, String maKhoa, String group, long total,
            long delivered, long read) {
    }
}
