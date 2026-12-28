package pbl6.ctsv.shcn.phancongkhoa.dto;

import java.util.List;

/** SHCN-owned wire projections. No Entity, credentials or faculty signing documents. */
public final class PhanCongKhoaDtos {
    public record Page<T>(List<T> items, int page, int size, long totalElements) {
        public Page {
            items = List.copyOf(items);
        }
    }

    public record NamHocDTO(List<String> items) {
        public NamHocDTO {
            items = List.copyOf(items);
        }
    }

    public record TrangDanhSachDTO(List<DanhSachTomTatDTO> items, int page, int size, long totalElements,
            int phienBanLonNhat, boolean coBanNhap, Integer soLopHoatDong) {
        public TrangDanhSachDTO {
            items = List.copyOf(items);
        }
    }

    public record KhoaDTO(String id, String maKhoa, String tenKhoa, boolean duocDoc, boolean duocLapNhap,
            boolean duocGuiChuyenVien, Integer soLopHoatDong, boolean coTheChon, String lyDoKhongTheChon) {
        public KhoaDTO(String id, String maKhoa, String tenKhoa, boolean duocDoc, boolean duocLapNhap,
                boolean coTheChon, String lyDoKhongTheChon) {
            this(id, maKhoa, tenKhoa, duocDoc, duocLapNhap, false, null, coTheChon, lyDoKhongTheChon);
        }
    }

    public record PhamViDTO(List<KhoaDTO> khoa) {
        public PhamViDTO {
            khoa = List.copyOf(khoa);
        }
    }

    public record LopDTO(String id, String maLop, String tenLop, String maKhoa, boolean coTheChon,
            String lyDoKhongTheChon) {
    }

    public record GiangVienDTO(String idCanBo, String maGiaoVien, String hoTen, String maKhoaCongTac,
            boolean coTheChon, String lyDoKhongTheChon) {
    }

    public record DanhSachTomTatDTO(String id, String maKhoa, String namHoc, int phienBan, String trangThai,
            String hieuLucTu, String hieuLucDen, int soLop, String ngayTao, String ngayCapNhat,
            String ngayGuiChuyenVien) {
    }

    public record DongPhanCongDTO(String id, String maLop, String maGiaoVien, String ghiChu, LopDTO lopHienTai,
            GiangVienDTO giangVienHienTai) {
    }

    public record DanhSachDTO(String id, String maKhoa, String namHoc, int phienBan, String trangThai,
            String hieuLucTu, String hieuLucDen, int soLop, String ngayTao, String ngayCapNhat,
            String maDanhSachTruoc, String maNguoiLap, String lyDoDieuChinh, String version,
            List<DongPhanCongDTO> cacPhanCong, List<LopDTO> lopChuaPhanCong, String ngayGuiChuyenVien) {
        public DanhSachDTO {
            cacPhanCong = List.copyOf(cacPhanCong);
            lopChuaPhanCong = List.copyOf(lopChuaPhanCong);
        }
    }

    private PhanCongKhoaDtos() {
    }
}
