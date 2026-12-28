package pbl6.ctsv.shcn.phancongtonghop.dto;

import java.util.List;
import pbl6.ctsv.shcn.phancongtonghop.dto.PhanCongTongHopDtos.TepDTO;

/** Public signing projections. Provider identifiers, leases and accepted principals stay server-side. */
public final class BghSigningDtos {
    private BghSigningDtos() {
    }

    public record HoSoKyTongHopDTO(String id, String version, String namHoc, String trangThai, TepDTO tepGoc,
            TepDTO tepDaKy, YeuCauKyDTO yeuCauKy, List<LichSuDTO> lichSu) {
        public HoSoKyTongHopDTO {
            lichSu = List.copyOf(lichSu);
        }

        public HoSoKyTongHopDTO voiTep(TepDTO original, TepDTO signed) {
            return new HoSoKyTongHopDTO(id, version, namHoc, trangThai, original, signed, yeuCauKy, lichSu);
        }
    }

    public record YeuCauKyDTO(String id, String status, String mode, String errorCode, boolean canSign,
            boolean canReconcile, BuocKyDTO step) {
    }

    public record BuocKyDTO(String status, String signerName, String signerEmail, String signedAt,
            String certificateSerial, Integer page, Double x, Double y, Double width, Double height) {
    }

    public record LichSuDTO(String id, String hanhDong, String lyDo, String thoiDiem) {
    }
}
