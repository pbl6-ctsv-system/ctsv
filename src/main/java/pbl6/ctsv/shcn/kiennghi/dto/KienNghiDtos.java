package pbl6.ctsv.shcn.kiennghi.dto;

import java.time.OffsetDateTime;
import java.util.List;

public final class KienNghiDtos {
    private KienNghiDtos() {
    }

    public record PublishedRound(String id, String tenDot) {
    }

    public record PublishedRounds(List<PublishedRound> items) {
    }

    public record Unit(String ma, String ten, String nhom) {
    }

    public record Units(List<Unit> items) {
    }

    public record UnitName(String ma, String ten) {
    }

    public record Source(String kienNghiId, String maKhoa, String tenKhoa, String maLop, String tenLop,
            String loaiNguoiDeXuat, String noiDung) {
    }

    public record Item(String id, String dotId, String loaiBanGhi, String noiDung, String trangThaiPhanLoai,
            String maKienNghiTongHop, List<String> dsMaDonVi, List<UnitName> dsDonViLienQuan,
            List<Source> nguon) {
    }

    public record Items(List<Item> items) {
    }

    public record Page(List<Item> items, int page, int size, String totalElements, long totalPages) {
    }

    public record Receipt(String maKhoa, String tenKhoa, String trangThai, OffsetDateTime ngayGuiCtsv,
            long soKienNghiGuiCtsv, String tepPdfDaKyId) {
    }

    public record Progress(String dotId, int tongSoKhoa, int soKhoaDaGui, String nhanTienDo,
            List<Receipt> items) {
    }

    public record Query(int page, int size, String trangThaiPhanLoai, String maKhoa, String maDonVi,
            String loaiBanGhi, String q) {
        public static Query all(String unit) {
            return new Query(0, 25, null, null, unit, null, null);
        }
    }

    public record Assign(List<Long> kienNghiIds, List<String> dsMaDonVi) {
    }

    public record Merge(List<Long> kienNghiGocIds, String noiDungTongHop, List<String> dsMaDonVi) {
    }
}
