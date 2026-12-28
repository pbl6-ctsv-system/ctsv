package pbl6.ctsv.shcn.phancongtonghop.dto;

import java.util.List;

/** Whitelisted API projections; technical identifiers are canonical strings. */
public final class PhanCongTongHopDtos {
    private PhanCongTongHopDtos() {
    }

    public record Page<T>(List<T> items, int page, int size, long totalElements) {
    }

    public record NamHocDTO(List<String> items) {
    }

    public record Capabilities(boolean canRead, boolean canPrepare, boolean canSubmit, boolean canConfirm,
            boolean canSign) {
    }

    public record TrangTongHopDTO(List<TongHopTomTatDTO> items, int page, int size, long totalElements,
            Capabilities capabilities) {
    }

    public record TongHopTomTatDTO(String id, String version, String namHoc, String maHocKy, int phienBan,
            String trangThai, String ngayCoHieuLuc, String lyDoTraLai, String ngayTao, String ngayCapNhat) {
    }

    public record TepDTO(String id, String tenTep, long kichThuoc, String sha256, boolean ready) {
    }

    public record NguonKhoaDTO(String maDanhSachKhoa, String maKhoa, String tenKhoa, int phienBan,
            String trangThai, String ngayGuiChuyenVien, boolean coBanMoiHon) {
    }

    public record DongTongHopLopDTO(String id, String maKhoa, String tenKhoa, String maLop, String tenLop,
            String maGiaoVien, String hoTenGvcn, String ghiChu) {
    }

    public record KhoaTienDoDTO(String maKhoa, String tenKhoa, int soLopHoatDong, boolean daGui,
            String maDanhSachKhoaHienHanh, Integer phienBanHienHanh, String ngayGuiChuyenVien,
            boolean coBanCapNhatMoi, int soLopDaPhanCong, List<String> cacLopThieu) {
    }

    public record BanDangXuLyDTO(String id, int phienBan, String trangThai) {
    }

    public record TinhHinhKhoaDTO(String namHoc, int tongSoKhoaCoLop, int soKhoaDaGui, int tongSoLopToanTruong,
            int soLopDaPhanCong, boolean duDieuKienTrinh, List<KhoaTienDoDTO> cacKhoa,
            BanDangXuLyDTO banDangXuLy, boolean coThayDoiSoVoiBanHieuLuc, boolean duDieuKienTaoMoi,
            String lyDoChanTaoMoi) {
        public TinhHinhKhoaDTO(String year, int faculties, int submitted, int classes, int covered,
                boolean ready, List<KhoaTienDoDTO> rows) {
            this(year, faculties, submitted, classes, covered, ready, rows, null, false, false, null);
        }

        public TinhHinhKhoaDTO voiDieuKien(BanDangXuLyDTO pending, boolean changed, boolean returned) {
            String reason = pending != null ? "SHCN_DA_CO_BAN_DANG_XU_LY"
                    : !changed && !returned ? "SHCN_KHONG_CO_THAY_DOI_TU_CAC_KHOA" : null;
            return new TinhHinhKhoaDTO(namHoc, tongSoKhoaCoLop, soKhoaDaGui, tongSoLopToanTruong,
                    soLopDaPhanCong, duDieuKienTrinh, cacKhoa, pending, changed, reason == null, reason);
        }
    }

    public record TongHopChiTietDTO(String id, String version, String namHoc, String maHocKy, int phienBan,
            String maDanhSachTruoc, String trangThai, String maNguoiTongHop, String maNguoiXacNhan,
            String ngayXacNhan, String lyDoTraLai, String maHoSoTaiLieu, String ngayCoHieuLuc, String ghiChu,
            String ngayTao, String ngayCapNhat, int soKhoaDaGom, int tongSoKhoaCoLop, int soLopDaPhanCong,
            int tongSoLopToanTruong, boolean duDieuKienTrinh, List<String> cacKhoaThieu,
            List<String> cacLopThieu, List<NguonKhoaDTO> nguonKhoa, TepDTO tepGoc, TepDTO tepDaKy,
            boolean canEdit, boolean canDelete, boolean canSubmit, boolean canConfirm, boolean canReturn,
            boolean canSign) {
        public TongHopChiTietDTO voiTepGoc(TepDTO file) {
            return new TongHopChiTietDTO(id, version, namHoc, maHocKy, phienBan, maDanhSachTruoc, trangThai,
                    maNguoiTongHop, maNguoiXacNhan, ngayXacNhan, lyDoTraLai, maHoSoTaiLieu, ngayCoHieuLuc,
                    ghiChu, ngayTao, ngayCapNhat, soKhoaDaGom, tongSoKhoaCoLop, soLopDaPhanCong,
                    tongSoLopToanTruong, duDieuKienTrinh, cacKhoaThieu, cacLopThieu, nguonKhoa, file, tepDaKy,
                    canEdit, canDelete, canSubmit, canConfirm, canReturn, canSign);
        }
    }

    /** Internal projections of read-only Foundation data, never Entities across module boundaries. */
    public record LopThamChieu(String maLop, String tenLop, String maKhoa, String tenKhoa) {
    }
}
