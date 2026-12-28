package pbl6.ctsv.shcn.thongbaodot.dto;

import java.util.List;

public final class PhoPhongSigningDtos {
    private PhoPhongSigningDtos() {
    }

    public record TepDTO(String id, String name, long size, String sha256, boolean ready) {
    }

    public record HoSoKy(String dotId, String id, String version, String trangThai, int soTrangThongBao,
            boolean choPhepKy, boolean choPhepTraLai, boolean choPhepDoiSoat, TepDTO tepGoc, TepDTO tepDaKy,
            YeuCauKyDTO yeuCauKy, List<LichSuDTO> lichSu) {
        public HoSoKy {
            lichSu = List.copyOf(lichSu);
        }
    }

    public record YeuCauKyDTO(String id, String status, String mode, String errorCode, BuocKyDTO step) {
    }

    public record BuocKyDTO(String status, String signerName, String signerEmail, String signedAt,
            String certificateSerial, Integer page, Double x, Double y, Double width, Double height) {
    }

    public record LichSuDTO(String id, String hanhDong, String lyDo, String thoiDiem) {
    }
}
