package pbl6.ctsv.shcn.phancongtonghop.reference;

import java.util.List;
import java.util.Optional;
import pbl6.ctsv.shcn.shared.signing.PhanCongSigningOptions.SignerProfile;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.shcn.phancongtonghop.dto.PhanCongTongHopDtos.*;

public interface PhanCongTongHopReferencePort {
    enum Quyen {
        READ, PREPARE, SUBMIT, CONFIRM, SIGN
    }

    record Actor(long userId, String accountId, boolean read, boolean prepare, boolean submit, boolean confirm,
            boolean sign) {
        public boolean co(Quyen q) {
            return switch (q) {
            case READ -> read;
            case PREPARE -> prepare;
            case SUBMIT -> submit;
            case CONFIRM -> confirm;
            case SIGN -> sign;
            };
        }

        public Capabilities capabilities() {
            return new Capabilities(read, prepare, submit, confirm, sign);
        }

        public List<String> visibleStates() {
            if (prepare)
                return List.of("NHAP", "CHO_PHO_PHONG_XAC_NHAN", "BI_TRA_LAI", "CHO_BGH_KY", "CO_HIEU_LUC",
                        "DA_THAY_THE");
            if (confirm)
                return List.of("CHO_PHO_PHONG_XAC_NHAN", "BI_TRA_LAI", "CHO_BGH_KY", "CO_HIEU_LUC",
                        "DA_THAY_THE");
            if (sign)
                return List.of("CHO_BGH_KY", "CO_HIEU_LUC", "DA_THAY_THE");
            return List.of("CHO_PHO_PHONG_XAC_NHAN", "BI_TRA_LAI", "CHO_BGH_KY", "CO_HIEU_LUC", "DA_THAY_THE");
        }

        public boolean canView(String state) {
            return read && visibleStates().contains(state);
        }
    }

    Actor quyen(FoundationAccess.Identity identity);

    default Actor require(FoundationAccess.Identity identity, Quyen operation) {
        var actor = quyen(identity);
        if (!actor.co(operation))
            throw new pbl6.ctsv.shcn.phancongtonghop.exception.PhanCongTongHopFailure(403, "PERMISSION_DENIED");
        return actor;
    }

    Optional<SignerProfile> nguoiDung(long userId);

    List<String> namHoc();

    void kiemTraHocKy(String year, String semester);

    List<LopThamChieu> lopTheoHocKy(String year, String semester);

    List<DongTongHopLopDTO> boSungTen(List<DongTongHopLopDTO> rows);

    Page<DongTongHopLopDTO> chiTietLop(long id, List<LopThamChieu> classes, String faculty,
            pbl6.ctsv.shcn.phancongtonghop.validation.PhanCongTongHopRequests.PageQuery query);
}
