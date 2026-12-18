# Cảnh báo dữ liệu khi xét KKHT

Quyết định owner 18/12/2026, thay thế việc chặn cả lần xét vì các lỗi cá nhân dưới đây. Chỉ CTSV; không đổi Đào tạo/SYNC hoặc cách tính quỹ đã chốt.

| Dữ liệu của sinh viên | Kết quả mới |
|---|---|
| Thiếu học vụ; học vụ trùng; ĐTBHB/ĐRL NULL; ĐTBHB ngoài 0–10; ĐRL sai định dạng/ngoài 0–100 | Không xét, cảnh báo vàng, lưu lý do/giá trị nguồn trong căn cứ |
| CTĐT học vụ NULL/không khớp nhóm; thiếu hồ sơ hoặc hồ sơ không còn hiện diện nguồn | Không xét, cảnh báo vàng |
| Có ĐTBHB/ĐRL hợp lệ nhưng không có điểm học phần hoặc có điểm học phần NULL | Vẫn xét các điều kiện biết được, phân loại/xếp hạng/tính tiền theo quy tắc hiện hành; cảnh báo vàng |

Nếu có điểm học phần đã biết dưới ngưỡng thì điều kiện môn vẫn Không đạt. Nếu dữ liệu môn chưa đủ và chưa có điểm biết được dưới ngưỡng, ghi kết quả điều kiện `CANH_BAO`; không giả định điểm 0, điểm đạt hoặc đã kiểm đủ. Điểm môn khác NULL ngoài 0–10 của người còn được đánh giá, học phí tổng hợp trùng và các lỗi hạ tầng/toàn vẹn/phân quyền còn giữ kiểm nghiêm. Tốt nghiệp thiếu khi bật và loại CTĐT không hợp lệ khi lọc vẫn kiểm nghiêm cho người còn cần đánh giá.

Owner chốt bổ sung: thiếu/sai CTĐT học vụ thì dùng CTĐT hiện tại của hồ sơ để xác định nhóm, giữ CTĐT học vụ thật trong căn cứ. Một học vụ duy nhất có CTĐT thuộc phạm vi đợt vẫn ưu tiên làm liên kết kỳ; CTĐT ngoài phạm vi được giữ trong căn cứ như một trường hợp không khớp. Không lấy CTĐT hiện tại để thay giá trị học vụ hoặc chữa lỗi thành Đạt. Không có bất kỳ liên kết nào với CTĐT trong phạm vi thì không tự gán nhóm.

Không xét và Cần xem xét là hai bộ lọc khác nhau. Giữ bộ lọc Đạt/Không đạt hiện có, thêm checkbox chọn nhanh Không xét và nút bật/tắt Cần xem xét. Lọc cảnh báo tại backend trên toàn danh sách, kết hợp tên/nhóm/trạng thái và phân trang. Dòng cảnh báo vàng nhạt, có chữ/biểu tượng và hướng dẫn hover/focus mở Căn cứ; căn cứ liệt kê vấn đề và dòng nguồn liên quan.

Thiết kế triển khai: pipeline mới `KKHT-GROUPS-FULL-5`, kết quả định dạng 6; namespace nguồn riêng. Lưu cảnh báo trong `kkht_ket_qua_xet.can_cu_json`, không thêm bảng. V110 mở lane Không xét mới và kết quả điều kiện CANH_BAO, giữ các lane cũ cùng lịch sử/hash/receipt. Không sửa V1–V109. Quyền, ETag/CAS, idempotency, lease/generation, publish nguyên tử, công thức quỹ và tiền HPKX giữ nguyên. Chỉ kiểm migration trên DB test được phép; DEV do owner tự migrate.
