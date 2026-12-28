package pbl6.ctsv.shcn.bienbanlop.dto;

import java.util.List;
import pbl6.ctsv.shared.ca.CaPdfPreflight.Box;

public final class BienBanSigningDtos {
    private BienBanSigningDtos() {
    }

    public static final String FIRST = "shcn.bienBanLop.signLopTruong", SECOND = "shcn.bienBanLop.signGvcn";

    public record Tep(String id, String tenTep, String sha256, boolean ready) {
    }

    public record Buoc(int thuTu, String trangThai, String tenNguoiKy, String emailNguoiKy,
            String soSeriChungThu, Box vungKy) {
    }

    public record HoSoKy(String id, String version, String trangThai, String sha256TapDuLieu, Tep tepGoc,
            Tep tepSauBuoc1, Tep tepHoanTat, String yeuCauKyId, String trangThaiKy, String maLoi,
            boolean choPhepKyLopTruong, boolean choPhepKyGvcn, boolean choPhepDoiSoat, List<Buoc> buocKy) {
        public HoSoKy {
            buocKy = List.copyOf(buocKy);
        }
    }

    public record Version(byte[] version) {
        public Version {
            version = version.clone();
        }

        @Override
        public byte[] version() {
            return version.clone();
        }
    }

    public record Sign(byte[] version, Integer soTrang, double x, double y, double width, double height) {
        public Sign {
            version = version.clone();
        }

        @Override
        public byte[] version() {
            return version.clone();
        }

        public Box box(int pages) {
            return new Box(soTrang == null ? pages : soTrang, x, y, width, height);
        }
    }
}
