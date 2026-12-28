package pbl6.ctsv.shcn.baocaokhoa.dto;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.OffsetDateTime;
import java.util.List;

public final class BaoCaoKhoaDtos {
    private BaoCaoKhoaDtos() {
    }

    public static final String READ = "shcn.baoCaoKhoa.read", PREPARE = "shcn.baoCaoKhoa.prepare";

    public record Permissions(boolean read, boolean prepare, boolean specialist) {
    }

    public record ReportContext(String dotId, String tenDot, String maKhoa, String tenKhoa) {
    }

    public record Contexts(List<ReportContext> items) {
        public Contexts {
            items = List.copyOf(items);
        }
    }

    public record Context(long dotId, String trangThaiDot, String tenDot, String maHocKy, String tenHocKy,
            String namHoc, String maKhoa, String tenKhoa, int lanSinhHoatMacDinh) {
    }

    public record MucIi(String tinhHinhThucHien, String yKienSvVoiKhoa, String yKienSvVoiTruong,
            String kienNghiGvcn, String kienNghiKhoaVoiTruong, String ketLuanChung) {
        public static MucIi empty() {
            return new MucIi(null, null, null, null, null, null);
        }
    }

    public record Update(byte[] version, MucIi mucIiNoiDung) {
        public Update {
            version = version.clone();
        }

        @Override
        public byte[] version() {
            return version.clone();
        }
    }

    public record Selection(long kienNghiId, boolean duocChonGuiCtsv) {
    }

    public record Select(byte[] version, List<Selection> items) {
        public Select {
            version = version.clone();
            items = List.copyOf(items);
        }

        @Override
        public byte[] version() {
            return version.clone();
        }
    }

    public record Lop(String lichHopId, String bienBanId, String maLop, String tenLop,
            String trangThaiBienBan) {
    }

    public record Progress(String dotId, String maKhoa, int tongSoLop, int soLopHoanTat, String tyLeHoanTat,
            String nhanTienDo, boolean duDieuKienLapBaoCao, List<Lop> danhSachLop) {
        public Progress {
            danhSachLop = List.copyOf(danhSachLop);
        }

        public List<Lop> lopChuaHoanTat() {
            return danhSachLop.stream().filter(l -> !"HOAN_TAT".equals(l.trangThaiBienBan())).toList();
        }
    }

    public record Detail(String id, String dotId, String maKhoa, String tenKhoa, String tenDot, String maHocKy,
            String tenHocKy, String namHoc, String maThuKyKhoa, String maTruongKhoa, ObjectNode mucITongHop,
            MucIi mucIiNoiDung, String trangThai, String version, String maHoSoTaiLieu,
            @com.fasterxml.jackson.annotation.JsonFormat(shape = com.fasterxml.jackson.annotation.JsonFormat.Shape.STRING) OffsetDateTime ngayGuiCtsv,
            boolean duocSua) {
    }

    public record Original(String kienNghiId, String bienBanId, String maLop, String tenLop,
            String loaiNguoiDeXuat, String noiDung, boolean duocChonGuiCtsv) {
    }

    public record Originals(String baoCaoKhoaId, String version, List<Original> items) {
        public Originals {
            items = List.copyOf(items);
        }
    }
}
