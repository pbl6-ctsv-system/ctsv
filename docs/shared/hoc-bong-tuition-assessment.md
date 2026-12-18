# Học phí và xét học bổng KKHT — HPKX owner18/12/2026

Repo CTSV, nhánh hocbong/feature. Đào tạo/SYNC/seed không đổi trong task này. Quyết định “Không xét do một khoản học phí NULL/≤0”16/12 đã được thay thế.

| Khoản học phí | Xử lý |
|---|---|
| Thực nộp | Cộng nguyên giá trị có dấu vào căn cứ quỹ, gồm âm/dương/0. NULL đóng góp0; thiếu dòng không đóng góp. Quỹ=8% tổng + số dư, giữ phần lẻ và quỹ âm. |
| Phải nộp dương | Nếu đạt học vụ/phân loại, nhân hệ số A/B/C và HALF_UP tới đồng. |
| Phải nộp thiếu dòng/NULL/âm/0 | Vẫn xét học vụ, giữ A/B/C và thứ hạng; tiền học bổng NULL. Không giả0 hoặc chặn toàn lần chạy. |

Phần học phí trong tài liệu này giữ nguyên. Quyết định học vụ tiếp theo18/12 được áp dụng theo [cảnh báo dữ liệu xét](hoc-bong-assessment-warnings.md): các lỗi cá nhân đã liệt kê chuyển Không xét/cảnh báo, thiếu điểm môn vẫn xét; không chặn cả run vì các trường hợp ấy. Trùng học phí tổng hợp, quyền và fence vẫn kiểm nghiêm.

HPKX tạiV109 dùng FULL-4/result5/manifest2; chỉ bổ sung constraint/trigger và hàm kiểm tiền chính xác, không thêm bảng/cột hoặc sửa V1..108. Delta cảnh báo sau đó dùng FULL-5/result6/V110, kế thừa tiền HPKX. Các lane cũ và bản xuất/Council/receipt giữ nguyên dữ liệu/hash/ý nghĩa.

Kết quả lưu thực nộp đóng góp đã chuẩn hóa0, còn can_cu_json.tuition giữ rowId thật hoặc NULL, actualPaid/tuitionDue nullable và issues. Không tạo tuitionId giả. Người Đạt chưa tính được tiền có can_cu_tien_json.stage=AMOUNT_UNAVAILABLE và tiền NULL, giữ loại/hệ số. Phiên quỹ vẫn ghi lý do thiếu/null paid trong can_cu_json hiện có. Số người góp quỹ có thể khác số người có kết quả.

Danh sách và lựa chọn xuất giữ người đủ điều kiện dù tiền NULL. Tổng tiền/remaining NULL nếu tập có khoản chưa tính; chọn tập rỗng tổng0. Excel để ô chưa xác định trống. UI Xem căn cứ ở Kết quả tự động/Hội đồng/PP thể hiện giá trị nguồn và lý do; tổng chưa biết không hiển thị0 hoặc khẳng định không vượt quỹ.

Hội đồng vẫn cần tiền cuối cụ thể không âm. Không cấp=0; nếu chọn Cấp khi tiền tự động NULL, phải nhập tiền cuối và lý do. Auto A/B/C/tiền ban đầu, lịch sử và hiệu lực/khóa nhóm giữ nguyên.

Chỉ kiểm/migrate DB TEST trong task. DEV do owner tự migrate V109, rebuild/restart sau khi review. Không có quyền reset/repair/delete history hoặc tự chạy seed. Kết quả kiểm và giới hạn được bàn giao riêng; tài liệu này không phải bằng chứng runtime.
