# Tiếp nhận online và checklist V1

Chuyên viên kiểm PDF rồi xác nhận điều kiện của **hồ sơ/bản nộp**, không của từng giấy. `StaffDossierReview` giữ viewer khi metadata đổi, fence mutation đến khi root ETag/context mới khớp. `OnlineChecklist` nằm ngoài section PDF; khóa input khi đang lưu, giữ draft khi lỗi và báo parent dirty để không duyệt dữ liệu chưa lưu. Đọc lại hồ sơ nạp snapshot server; không reload để che stale state.

Catalog M1–M9 do backend cấp trong `onlineChecklist.items`; frontend không hardcode luật/label/actor/time hoặc tự pass. Source key gồm application/submission/policy/definition; không gồm fileId. Bản bổ sung mới là source mới. `OnlineChecklistHistory` chỉ dùng ở CV/archive có quyền, không thêm field nội bộ vào SV root/ETag. Archive gọi `ChecklistHistoryList` với source đã bound theo đợt.

V2 application trong `review/HardCopyAssessment` dùng approved V1 snapshot; không render generic criterion editor. Ngày chứng minh tạo common evidence `criterionId:null`, không tự kết luận criteria. Luồng benefit trong `ReviewWorkspace` vẫn dùng editor criteria cũ. Confirmed view nhận snapshot pin từ record, không từ content whitelist của form.

Tái sử dụng shared PDF.js; không sửa viewer/iframe hoặc tạo calendar/task engine. [Contract](../../../../../../nghiepvu/01-thiet-ke/ctsv/api-contracts/mghp-application-api.md), [evidence](../../../../../docs/mghp/mghp-v1-checklist-v2-simplification-report.md). Test model không thay browser/SQL acceptance.
