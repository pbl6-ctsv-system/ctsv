# Xem thử checklist V1 và bản cứng V2

Prototype độc lập theo yêu cầu owner28/11/2026. Chưa tích hợp vào React chính; không gọi API hoặc DB.

- `index.html`, `style.css`, `app.js`: hai màn hình và tương tác mô phỏng. Dropdown ở thanh trên chỉ đổi hồ sơ mẫu M1–M9; hồ sơ thật sẽ lấy M từ nguồn đã nộp.
- `review.html`, `shots/`:23 ảnh theo trình tự, có nút Trước/Tiếp và chọn ảnh.
- `prototype-evidence.json`:8 nhóm kiểm Chrome/Playwright PASS,0 lỗi JS/API requests; giữ lịch sử lỗi script đã resolved và fix CSS hover.
- [Plan và ảnh hưởng backend](../../../nghiepvu/09-trien-khai/mghp-v1-checklist-v2-simplification-plan.md).

## Thử thao tác

1. Chọn M2, tích một điều kiện; chuyển qua cả ba giấy rồi quay lại để kiểm checkbox vẫn giữ.
2. Đồng ý từng PDF, hoàn tất các điều kiện và duyệt online. Thiếu một phần thì nút duyệt chưa bật; lý do chỉ khi từ chối.
3. Bấm tab Đối chiếu bản cứng. Tình huống này mô phỏng đợt đã chốt online, không thêm nút chốt vào chi tiết hồ sơ thật.
4. Chọn từng giấy, kiểm bản cứng, ghi thời gian/căn cứ hưởng và duyệt hoặc từ chối. Không có khối nhập lại điều kiện V1.
5. Đổi M để xem đúng bộ điều kiện khác; Làm lại hồ sơ mẫu chỉ xóa state của mẫu đó trên trình duyệt này.

Khi mở V2 trước V1 có dialog giải thích và lựa chọn dùng mẫu đã duyệt, chỉ phục vụ review. Không đưa thao tác tạo mẫu/tích tự động này vào sản phẩm.

## Giới hạn

Giấy HTML, lưu localStorage, mốc thời gian và người kiểm đều mô phỏng; không là bằng chứng PDF.js/SQL/API chạy thật. Ảnh bổ sung cho assertions, không dùng ảnh riêng lẻ làm PASS. Chờ owner duyệt trước thay backend/contract/React/DB; hướng dọn dữ liệu cũ đã ghi plan nhưng chưa xóa.
