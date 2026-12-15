package pbl6.ctsv.foundation.authz.admin;

import java.util.List;
import java.util.Set;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.foundation.authz.AuthzWebAdvice.AuthzException;
import pbl6.ctsv.foundation.authz.AuthzWebAdvice.FieldError;
import pbl6.ctsv.foundation.authz.PermissionResolver.GrantModuleCode;

/** Conditions for receiving a standard business role, shared by the picker and the grant command. */
enum GrantRecipientRule {
    SPECIALIST,
    DEPUTY;

    static final Set<String> SOURCE_RESOURCES = Set.of("units", "staff");

    private static final String ELIGIBLE_IDENTITIES = """
             FROM dbo.nguoi_dung u
             JOIN dbo.can_bo cb ON cb.nguoi_dung_id = u.id
             JOIN dbo.don_vi dv ON dv.id = cb.don_vi_nguon_id AND dv.he_thong_nguon_id = cb.he_thong_nguon_id
             WHERE u.thoi_diem_xoa IS NULL AND u.dang_hoat_dong = 1
             AND cb.he_thong_nguon_id = ? AND cb.dang_hien_dien_nguon = 1 AND dv.dang_hien_dien_nguon = 1
             AND dv.ma COLLATE Latin1_General_100_BIN2 = N'120' AND DATALENGTH(dv.ma) = DATALENGTH(N'120')
             AND COALESCE(TRIM(cb.huu_tri_nguon), N'') IN (N'', N'0')
             AND COALESCE(TRIM(cb.het_hieu_luc_nguon), N'') IN (N'', N'0')
             AND COALESCE(TRIM(cb.ma_bo_phan_nguon), N'') <> N'990'
            """;

    private static final String DEPUTY_TITLE = """
             AND cb.ma_chuc_vu_nguon COLLATE Latin1_General_100_BIN2 = N'CV1204'
             AND DATALENGTH(cb.ma_chuc_vu_nguon) = DATALENGTH(N'CV1204')
            """;

    static GrantRecipientRule forGrant(String roleCode, GrantModuleCode moduleCode) {
        if (moduleCode != GrantModuleCode.DRL && moduleCode != GrantModuleCode.HOC_BONG) {
            return null;
        }
        return switch (roleCode) {
            case "cv_ctsv" -> SPECIALIST;
            case "pho_truong_phong" -> DEPUTY;
            case null, default -> null;
        };
    }

    record PickerScope(GrantRecipientRule rule, long sourceId, Long userId) {}

    String eligibleIdentitiesFrom() {
        return this == DEPUTY ? ELIGIBLE_IDENTITIES + DEPUTY_TITLE : ELIGIBLE_IDENTITIES;
    }

    String confirmationRequiredColumn() {
        return this == SPECIALIST
                ? "CAST(CASE WHEN NULLIF(TRIM(cb.huu_tri_nguon), N'') IS NULL THEN 1 ELSE 0 END AS bit)"
                : "CAST(0 AS bit)";
    }

    boolean verifyRecipient(JdbcTemplate jdbc, long sourceId, long userId, boolean confirmEmployment) {
        var candidate = jdbc.queryForList(
                "SELECT " + confirmationRequiredColumn() + eligibleIdentitiesFrom() + " AND u.id = ?",
                Boolean.class, sourceId, userId);
        if (candidate.isEmpty()) {
            String message = this == DEPUTY
                    ? "Người nhận phải có hồ sơ cán bộ còn đủ điều kiện tại Phòng CTSV với chức vụ Phó Trưởng phòng."
                    : "Người nhận phải có hồ sơ cán bộ còn đủ điều kiện tại Phòng CTSV.";
            throw AuthzException.unprocessable(
                    "GRANT_RECIPIENT_INELIGIBLE", "Người nhận không đủ điều kiện", message,
                    List.of(new FieldError("userId", message, "GRANT_RECIPIENT_INELIGIBLE")));
        }
        boolean required = candidate.getFirst();
        if (required && !confirmEmployment) {
            String message = "Cần xác nhận cán bộ còn công tác tại Phòng CTSV trước khi cấp vai trò.";
            throw AuthzException.unprocessable(
                    "EMPLOYMENT_CONFIRMATION_REQUIRED", "Cần xác nhận còn công tác", message,
                    List.of(new FieldError("confirmEmployment", message, "EMPLOYMENT_CONFIRMATION_REQUIRED")));
        }
        return required;
    }
}
