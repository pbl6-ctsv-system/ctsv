# Quỹ Học bổng: bỏ qua sinh viên thiếu hoặc không nhất quán dữ liệu

Quyết định owner18/12/2026. Chỉ áp dụng tính quỹ/xác nhận/lịch sử, tại CTSV. Không thêm bảng, cột hoặc migration; Đào tạo không đổi.

## Phạm vi được tính

Tập ứng viên do public Foundation period provider xác định từ học vụ tại kỳ xét và CTĐT của nhóm. Bỏ qua từng SV nếu thiếu học phí/thực nộp NULL; trùng hồ sơ/học vụ/học phí tổng hợp của SV trong kỳ; thiếu/absent hồ sơ hoặc học vụ/CTĐT kỳ thiếu/không thuộc phạm vi. Không cộng lại các dòng tổng hợp trùng, chọn dòng mới nhất hoặc suy CTĐT từ hồ sơ hiện tại.

SV được tính phải có một hồ sơ hiện diện, một học vụ đúng CTĐT trong phạm vi và một dòng thực nộp hợp lệ. ĐTBHB/điểm rèn luyện/điều kiện đạt học bổng không lọc tập tính quỹ. Giữ nguyên giá trị thực nộp âm/0/phần lẻ. Quỹ bằng8% tổng thực nộp của tập hợp lệ cộng số dư nguồn; khi tất cả ứng viên bị bỏ qua, tổng thực nộp0 và quỹ bằng số dư. Loại khoản âm có thể làm quỹ tăng: danh sách/lý do luôn cần đối soát.

Mỗi SV bị bỏ qua một lần, có thể nhiều lý do. Thiếu/trùng catalogue CTĐT chung, lỗi transport/định danh/sai kỳ, số tiền vượt miền/precision vẫn chặn; không biến nguồn lỗi thành quỹ0. Nhiều dòng gốc ở hai bảng học phí Đào tạo là dữ liệu chi tiết đã SUM tại SYNC; lỗi trùng ở đây là nhiều dòng **tổng hợp CTSV** cho SV/kỳ.

## API và căn cứ phiên

Endpoint/quyền/ETag/CAS hiện hành giữ nguyên. Preview trả thêm `excludedStudents`; `studentCount` là số SV thực sự góp căn cứ quỹ. Mỗi phần tử có `studentId` dạng chuỗi bigint, `mssv` nullable và `reasons` là danh sách mã ổn định. Sắp theo ID số tăng, không trùng SV/lý do.

Khi xác nhận, `kkht_phien_quy.can_cu_json` vẫn `formatVersion:2` của miền tiền signed hiện có, bổ sung:

```json
{
  "financialPolicy": "VALID_STUDENTS_ONLY_V1",
  "excludedStudents": [
    {"studentId":"1001","mssv":"SYN-001","reasons":["MISSING_TUITION"]},
    {"studentId":"1002","mssv":"SYN-002","reasons":["AMBIGUOUS_ACADEMIC","AMBIGUOUS_TUITION"]}
  ]
}
```

Các field căn cứ nhóm/CTĐT/kỳ/số dư/tỷ lệ còn giữ. Mã khác gồm `MISSING_STUDENT`, `SOURCE_NOT_PRESENT`, `AMBIGUOUS_STUDENT`, `MISSING_ACADEMIC`, `INVALID_PERIOD_PROGRAMME`, `NULL_PAID_TUITION`. Không sao chép học vụ/điểm/các giao dịch nguồn vào quỹ.

Preview không ghi DB. Xác nhận tính lại từ nguồn, ghim raw source revision vào preview token; nguồn thay đổi trả `FUND_SOURCE_CHANGED`. Namespace `fund-source:2` gồm chính sách, danh sách bỏ qua và dòng tài chính được tính. Đổi lý do/danh sách là thay đổi căn cứ dù tổng tiền bằng nhau; cùng căn cứ thì no-op. Phiên/pointer/audit vẫn một transaction và giữ fence/CAS/freeze.

Phiên cũ giữ nguyên JSON/hash/bytes và reader cũ. HPKX owner18/12 bổ sung FULL-4/result5: thiếu dòng học phí/paid NULL không chặn chạy xét; đóng góp0, giữ nguyên căn cứ bỏ qua đã xác nhận. Due thiếu/NULL/≤0 vẫn xét/phân loại/xếp hạng, chỉ tiền HB=NULL. Không tự bỏ SV khỏi kết quả hoặc Không xét vì học phí. Delta [cảnh báo học vụ](hoc-bong-assessment-warnings.md) tiếp theo dùng FULL-5/result6/V110, chuyển các lỗi cá nhân đã chốt thành Không xét/cảnh báo; quỹ vẫn đối chiếu riêng từng nhóm và không suy CTĐT từ hồ sơ hiện tại. Trùng học phí tổng hợp và lỗi global/quyền/fence vẫn kiểm nghiêm. [Quy tắc HPKX](hoc-bong-tuition-assessment.md).

## Hiển thị và rollout

Modal **Xem trước quỹ nhóm** hiển thị số SV được tính và số bị bỏ qua, mở danh sách MSSV/lý do, phân trang20. **Lịch sử quỹ → Xem phiên** hiển thị bản đã lưu, không thay bằng nguồn hiện tại. Phiên cũ không bị gán danh sách rỗng giả. Không tạo trang mới hoặc lưu danh sách trong sessionStorage.

Riêng slice quỹ không yêu cầu migration mới; khi triển khai kèm cảnh báo học vụ, dùng V110 theo tài liệu delta. Owner tự stop/migrate/start DEV qua launcher; migrate đã build backend. Agent không migrate DEV. SQL test dùng target TEST có guard và fixture rollback; kết quả TEST/Node/browser STUB không thay nghiệm thu DEV hoặc dữ liệu nguồn thật.
