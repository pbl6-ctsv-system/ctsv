# P12 — Prototype chờ owner duyệt

Prototype riêng tại **http://127.0.0.1:5184/**. Toàn bộ ảnh, theo thứ tự thao tác: **http://127.0.0.1:5184/review.html**. Bấm ảnh để mở bản đầy đủ.

Trang review có nút **Ảnh trước / Ảnh tiếp theo**, bộ chọn bước, số ảnh hiện tại/tổng và **Phóng to ảnh**. Dùng phím←/→ để xem lần lượt; URL `review.html#anh-01` mở ngay bước đầu. Bấm ảnh nhỏ sẽ mở bước đó trong cùng trang; refresh giữ bước đang xem. Đã kiểm riêng các thao tác này và layout mobile bằng browser, không chạy lại luồng nghiệp vụ prototype hoặc backend.

Khởi động từ root `ctsv`: `node prototypes/p12-publication/server.mjs`. Không cần cài package riêng; PDF.js lấy bản đã cài trong `frontend/node_modules/pdfjs-dist`, màu lấy tokens hiện có; hai PDF giả lập tái dùng từ prototype P11. Không sửa/copy shared viewer vào sản phẩm.

## Xem theo vai trò

- **Chuyên viên:** tab Công bố quyết định → lọc học kỳ/đợt → Xem chi tiết DEMO-126 → Bộ văn bản/Danh sách hưởng/Lịch sử → Công bố kết quả → ghi chú tùy chọn → Xác nhận công bố.
- Sau xác nhận, trạng thái chính thức “Đã công bố” khác “Đang cập nhật Portal”. Đọc lại/refresh không tạo thêm công bố. Nút **Mô phỏng Portal cập nhật xong** nằm ở thanh demo riêng để mô phỏng worker; không phải nút nghiệp vụ trong sản phẩm.
- **Sinh viên:** chọn Góc nhìn demo Sinh viên → kết quả chính mình → chi tiết/lịch sử → đổi học kỳ. Không thấy danh sách người khác, PDF bộ QĐ, giấy/CCCD/audit hoặc số tiền.
- **Admin Auth/PP/PHT:** thử truy cập công bố bị chặn trong mô phỏng; vai trò ký/quản trị không tự có quyền công bố.
- **Tình huống demo:** thiếu chữ ký, P11 cần hỗ trợ, hash/PDF không đạt, bộ biết sai; stale giữ ghi chú; lỗi ghi nhận; mất phản hồi phải đọc lại; Portal chậm/lỗi; kết quả rỗng, lỗi tải, thiếu mapping.
- **Đặt lại demo** chỉ thay dữ liệu localStorage của prototype này (`ctsv.prototype.p12.v1`), không chạm dữ liệu CTSV. Mã/sinh viên/văn bản/ngày và chữ ký trên màn hình đều SYNTHETIC.

## Ranh giới bằng chứng

`verification.json` và `screenshots/` ghi các bước browser mô phỏng và lỗi đã điều tra/sửa. `walkthrough.cjs`/`walkthrough-steps.mjs` chạy tương tác Playwright, giữ context khi fail để sửa đúng ca. Có thể dùng Playwright đã cài bằng biến `PLAYWRIGHT_MODULE` trỏ tới package; không chứa credentials hoặc browser storage state của CTSV.

Đây **không phải E2E React/backend/SQL thật**, không gọi CA/Cloudinary, không nghiệm thu CB01/CB02/PORTAL01/PORTAL02 hoặc quyền server. Prototype không cấp quyền, không ký/công bố thật; file tải xuống là PDF minh họa chưa ký thật. Không cài dependency hoặc sửa frontend chính/BE/migration trong lượt này.

Kế hoạch và trạng thái từng task: [P12 Detailed Plan](../../../nghiepvu/09-trien-khai/p12-implementation-plan.md). Chỉ sau owner duyệt mới thực hiện P12-01→02→03→tích hợp04→99, SQL/HTTP/concurrency/security và Playwright thật trên `ctsv_dev`. G8 **WAIVED BY OWNER**, không PASS.
