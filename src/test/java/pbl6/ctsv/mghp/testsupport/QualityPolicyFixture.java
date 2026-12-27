package pbl6.ctsv.mghp.testsupport;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.List;
import pbl6.ctsv.mghp.validator.intake.OnlineChecklistDefinition;

/** Synthetic policy content; never reads DEV or assumes database primary keys. */
public final class QualityPolicyFixture {
    private static final ObjectMapper JSON = new ObjectMapper();
    private QualityPolicyFixture() {}

    public static ObjectNode policy(String profile) {
        var policy = JSON.createObjectNode();
        for (String field : List.of("name", "rate", "scopeCode", "effectiveFrom", "effectiveUntil", "legalBasis",
                "ruleVersion", "benefitDuration", "tiePriority", "documentNumber", "article", "sourceUrl",
                "evidenceUpdateMode", "evidenceUpdateGuidance", "minimumAge", "maximumAge", "ageReferenceRule",
                "firstDegreeRequired")) {
            policy.putNull(field);
        }
        policy.put("name", "Chính sách kiểm thử " + profile);
        policy.put("rate", switch (profile) {
            case "M6" -> "0.7";
            case "M7", "M8" -> "0.5";
            case "M9" -> "0.25";
            default -> "1";
        });
        policy.put("scopeCode", "hoc_phi_chuong_trinh_chinh");
        policy.put("effectiveFrom", "2026-01-01");
        policy.put("legalBasis", "Dữ liệu kiểm thử tổng hợp; không phải xác nhận pháp lý");
        policy.put("ruleVersion", "QUALITY-1");
        policy.put("evidenceUpdateMode", switch (profile) {
            case "M4" -> "moi_hoc_ky";
            case "M8" -> "theo_don_vi_cong_tac";
            default -> "mot_lan_cap_nhat_khi_thay_doi";
        });
        policy.put("evidenceUpdateGuidance", "Theo cấu hình nghiệp vụ hiện hành của " + profile);
        if (profile.equals("M3")) {
            policy.put("minimumAge", 16).put("maximumAge", 22).put("firstDegreeRequired", true)
                    .put("ageReferenceRule", "chuyen_vien_xac_nhan_khoang_ngay");
        }
        var criteria = policy.putArray("criteria");
        int order = 0;
        for (var item : OnlineChecklistDefinition.items(profile)) {
            criteria.addObject().put("code", item.key()).put("name", item.label())
                    .putNull("assessmentGuidance").put("required", true).put("conditional", false)
                    .putNull("applicabilityGuidance").put("order", ++order);
        }
        policy.putArray("documentGroups");
        addPaper(policy, "DON", "Đơn đề nghị miễn, giảm học phí", "don_de_nghi", "sinh_vien", false);
        switch (profile) {
            case "M1" -> {
                addPaper(policy, "NCC", "Giấy xác nhận người có công hoặc thân nhân", "xac_nhan_nguoi_co_cong", "theo_yeu_cau_chinh_sach", true);
                birth(policy);
            }
            case "M2" -> addPaper(policy, "KT", "Xác nhận khuyết tật hoặc quyết định trợ cấp xã hội", "xac_nhan_khuyet_tat", "sinh_vien", true);
            case "M3" -> {
                addPaper(policy, "MC", "Xác nhận mồ côi hoặc quyết định trợ cấp xã hội", "xac_nhan_mo_coi", "sinh_vien", true);
                birth(policy);
            }
            case "M4" -> {
                addPaper(policy, "HN", "Giấy xác nhận hộ nghèo hoặc cận nghèo", "xac_nhan_ho_ngheo", "theo_yeu_cau_chinh_sach", true);
                birth(policy);
            }
            case "M5", "M6" -> {
                addPaper(policy, "CTSV", "Xác nhận cư trú sinh viên", "xac_nhan_cu_tru", "sinh_vien", true);
                if (profile.equals("M6")) {
                    addPaper(policy, "CTCM", "Xác nhận cư trú cha hoặc mẹ", "xac_nhan_cu_tru", "cha_hoac_me", true);
                }
                addPaper(policy, "VUNG", "Xác nhận địa bàn thuộc diện hưởng", "xac_nhan_vung", "sinh_vien", true);
                birth(policy);
            }
            case "M7" -> {
                addPaper(policy, "TC", "Quyết định trợ cấp hằng tháng của cha hoặc mẹ", "quyet_dinh_tro_cap_tnld_bnn", "cha_hoac_me", true);
                birth(policy);
            }
            case "M8" -> addPaper(policy, "DC", "Đơn có xác nhận cha hoặc mẹ đang công tác", "don_xac_nhan_duong_chuc", "cha_hoac_me", false);
            case "M9" -> addPaper(policy, "HT", "Đơn có xác nhận cha hoặc mẹ nghỉ hưu", "don_xac_nhan_huu_tri", "cha_hoac_me", false);
            default -> throw new IllegalArgumentException("Unknown profile");
        }
        return policy;
    }

    private static void birth(ObjectNode policy) {
        addPaper(policy, "KS", "Bản sao chứng thực giấy khai sinh", "giay_khai_sinh", "sinh_vien", true);
    }

    private static void addPaper(ObjectNode policy, String code, String name, String type, String subject, boolean certified) {
        var group = policy.withArray("documentGroups").addObject().put("code", code).put("name", name)
                .put("minimumRequired", 1).put("order", policy.path("documentGroups").size());
        group.putArray("documents").addObject().put("code", code).put("name", name).put("type", type)
                .put("hardCopyRequired", true).putNull("maxAgeDays").put("order", 1)
                .put("certifiedCopyRequired", certified).put("stampRequired", certified)
                .putNull("confirmationContent").putNull("confirmingAuthority").putNull("reviewGuidance")
                .put("evidenceSubject", subject);
    }
}
