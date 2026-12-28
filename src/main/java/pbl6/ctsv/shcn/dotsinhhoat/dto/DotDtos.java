package pbl6.ctsv.shcn.dotsinhhoat.dto;

import java.time.*;
import java.util.List;

public final class DotDtos {
    private DotDtos() {
    }

    public record KhoangTiet(int tietDau, int tietCuoi) {
    }

    public record CauHinh(String maHocKy, String tenDot, Integer tietUuTienDau, Integer tietUuTienCuoi,
            List<DoiTuong> doiTuongApDung, MauDtos.Draft mauBienBan) {
        public CauHinh {
            doiTuongApDung = doiTuongApDung == null ? null : List.copyOf(doiTuongApDung);
        }

        public CauHinh(String ky, String ten, Integer dau, Integer cuoi, List<DoiTuong> nhom) {
            this(ky, ten, dau, cuoi, nhom, null);
        }
    }

    public record DoiTuong(String loaiDoiTuong, String maDoiTuong, String hinhThuc, LocalDate tuNgay,
            LocalDate denNgay) {
    }

    public record ChonLop(String maLop, String maKhoa, String loaiDoiTuong, String maDoiTuong, String hinhThuc,
            LocalDate tuNgay, LocalDate denNgay) {
    }

    public record PhanCongLop(long id, String maLop, String maGiaoVien, String maKhoa) {
    }

    public record PhanCongHieuLuc(String id, int phienBan, String ngayCoHieuLuc) {
    }

    public record ThongTinDot(String tenHocKy, String namHoc, int phienBan, long tongSoLop, long daXep,
            long loi, boolean dangXep, boolean mauHopLe) {
    }

    public record KhoaHocDTO(String ma, String ten, long soLop) {
    }

    public record LopTreTienDoDTO(String ma, String ten, long soSinhVien) {
    }

    public record CanhBao(String ma, String thongDiep) {
    }

    public record NhomLopDTO(List<KhoaHocDTO> khoaHoc, List<LopTreTienDoDTO> lopTreTienDo, long soLopChuaCoKhoa,
            String trangThaiLopTreTienDo, String trangThaiDuLieuHocVu, String trangThaiPhanNhom,
            List<CanhBao> canhBao) {
        public NhomLopDTO {
            khoaHoc = List.copyOf(khoaHoc);
            lopTreTienDo = List.copyOf(lopTreTienDo);
            canhBao = List.copyOf(canhBao);
        }

        public NhomLopDTO(List<KhoaHocDTO> khoaHoc, List<LopTreTienDoDTO> lopTreTienDo, long missing,
                String status) {
            this(khoaHoc, lopTreTienDo, missing, status, "CHUA_CO_DU_LIEU", "CAN_XAC_MINH", List.of());
        }
    }

    public record BoChonNguon(String loaiDoiTuong, String maDoiTuong) {
    }

    public record TongHopDoiTuong(long soBoChon, long tongSoLop, long soLopThuong, long soLopTreTienDo) {
    }

    public record LopApDungDTO(String maLop, String tenLop, String loaiLop, String tenKhoaHoc, String maKhoa,
            String tenKhoa, String maChuongTrinh, String tenChuongTrinh, LocalDate tuNgay, LocalDate denNgay,
            String hinhThuc, List<BoChonNguon> boChonNguon, long soSinhVien, long soSinhVienCanXacMinh) {
    }

    public record DoiTuongDTO(String dotId, String dotVersion, List<DoiTuong> items, TongHopDoiTuong tongHop,
            Page<LopApDungDTO> lopApDung, String trangThaiPhanNhom, List<CanhBao> canhBao) {
    }

    public record SuaDot(byte[] expectedVersion, CauHinh cauHinh) {
        public SuaDot {
            expectedVersion = expectedVersion.clone();
        }

        @Override
        public byte[] expectedVersion() {
            return expectedVersion.clone();
        }
    }

    public record Query(int page, int size, int offset, boolean descending, String q, String maHocKy,
            String maKhoa, String trangThai) {
    }

    public record Page<T>(List<T> items, int page, int size, long totalElements) {
        public Page {
            items = List.copyOf(items);
        }
    }

    public record HocKyDTO(String ma, String ten, String namHoc, PhanCongHieuLuc phanCongHieuLuc,
            boolean coDotDangMo) {
        public HocKyDTO(String ma, String ten, String namHoc) {
            this(ma, ten, namHoc, null, false);
        }
    }

    public record TacVu(boolean xemLich, boolean xepLich, boolean thongBao, boolean phatHanh) {
    }

    public sealed interface DotView permits DotDTO, DotTomTatDTO {
        String version();

        String maHocKy();
    }

    public record DotTomTatDTO(String id, String version, String maHocKy, String tenHocKy, String namHoc,
            String tenDot, LocalDate tuNgayTongQuan, LocalDate denNgayTongQuan, String trangThai,
            long tongSoLop, long soLopDaXepLich, String trangThaiXepLichTongHop,
            @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL) Boolean mauBienBanHopLe,
            TacVu tacVu) implements DotView {
    }

    public record DotDTO(String id, String version, String maHocKy, String tenHocKy, String namHoc,
            String tenDot, String maDanhSachPhanCongTongHop, int phienBanPhanCongApDung, int tietUuTienDau,
            int tietUuTienCuoi, LocalDate tuNgayTongQuan, LocalDate denNgayTongQuan, String trangThai,
            int soDoiTuong, long tongSoLop, long soLopDaXepLich, long soLopLoiXepLich,
            String trangThaiXepLichTongHop, boolean mauBienBanHopLe, String ngayTao, String ngayCapNhat,
            List<DoiTuong> doiTuongApDung, TacVu tacVu) implements DotView {
        public DotDTO {
            doiTuongApDung = List.copyOf(doiTuongApDung);
        }
    }

    public record LopTheoKyDTO(String ma, String ten, String loaiLop, String maKhoaHoc, String tenKhoaHoc,
            long soSinhVien, long soSinhVienCanXacMinh) {
    }

    public record SinhVienTheoKyDTO(String id, String maSinhVien, String hoTen, String maLop, String tenLop,
            String loaiLop, String canCu, String canCuLop, String trangThaiXacMinh, boolean duCanCuNguon) {
    }
}
