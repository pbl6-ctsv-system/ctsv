# Prototype — Lịch linh hoạt khi tạo đợt MGHP

Ngày: 03/12/2026. Bản V2: lịch tiếp nhận cố định. Chỉ desktop, dữ liệu mock.

## Mở prototype

Mở trực tiếp `index.html`, hoặc chạy từ thư mục repository CTSV:

```powershell
node .\prototypes\mghp-flexible-round-schedule-20261203\serve.cjs
```

Truy cập **http://127.0.0.1:5211/**. Xem 12 ảnh theo trình tự tại `gallery.html`.

## Thử các thao tác

1. Form **Tạo đợt xét** có một mục **Lịch của đợt**, gộp lịch tiếp nhận và lịch dự kiến. Luôn có một khung **Tiếp nhận hồ sơ** cố định; bốn công việc còn lại là ví dụ, đều sửa/xóa được.
2. Bấm **Thêm khung thời gian** → tự đặt tên → chọn **Khoảng thời gian** hoặc **Một thời điểm** → nhập ngày, giờ → **Thêm vào lịch**. Không cố định số khung hoặc tên khung.
3. Khung **Tiếp nhận hồ sơ** không có nút Xóa. Bấm **Sửa thời gian** để chỉnh **Mở nhận từ** và **Hạn nộp hồ sơ**. Không cho đổi tên hoặc chuyển sang loại một thời điểm.
4. Các công việc tự thêm có nút **Sửa** để đổi tên, ngày giờ và loại thời gian. Đã bỏ hoàn toàn checkbox **Dùng khung này để nhận hồ sơ**; không cần chọn lại hoặc chuyển khung nhận hồ sơ.
5. Với khung tự thêm, bấm **Xóa** → **Giữ lại** hoặc **Xóa khung**. Xóa nhầm có thể **Hoàn tác**. Các thao tác này luôn giữ nguyên lịch tiếp nhận cố định.
6. Bấm **Xếp theo thời gian** để sắp các dòng. **Xem trước** hiển thị lịch theo trình tự, kèm thời gian nhận hồ sơ. **Tiếp tục chỉnh sửa** quay lại form.
7. Bấm **Lưu nháp** để thấy đợt trong danh sách mô phỏng; **Chỉnh sửa** để mở lại. Refresh giữ dữ liệu trên chính trình duyệt này.
8. **Khôi phục ví dụ ban đầu** đưa riêng dữ liệu prototype về năm khung mẫu. Có thể xóa hết công việc tùy ý; khung tiếp nhận vẫn còn và tiếp tục thêm công việc mới được.

## Phạm vi và các lựa chọn UX

- HTML/CSS/JavaScript độc lập; không dùng component/route của React chính.
- Tên khung và thời gian được sửa trực tiếp qua cùng một hộp thoại. Dùng hộp thoại để giữ danh sách gọn, tránh cả trang dài chứa nhiều ô nhập.
- Bản nháp được lưu vào localStorage với key riêng `ctsv-prototype-flexible-schedule-20261203-v2`; không đọc cookie/token/storage của CTSV. Bản V2 dùng dữ liệu ví dụ mới, không tự chuyển lựa chọn khung nhận của bản V1.
- Kiểm tra đơn giản: tên không trống, đủ ngày giờ; kết thúc không trước bắt đầu. Không tự áp ràng buộc thứ tự hoặc cấm chồng lấn giữa các công việc.
- Dữ liệu học kỳ, diện xét, tên đợt và mọi thao tác đều là mock. Phần diện xét chỉ minh họa ngữ cảnh, không phải thiết kế lại chính sách.
- Chưa có API hoặc chức năng mở nhận thật. Khung tiếp nhận cố định chỉ mô phỏng UX đã chốt; backend hiện tại vẫn dùng cơ chế lịch cũ.
- Chưa sửa backend, frontend production, database, migration, API contract hoặc tài liệu nghiệp vụ. Không commit/push.

## Kiểm tra đã thực hiện

```powershell
node .\prototypes\mghp-flexible-round-schedule-20261203\check.cjs
```

Server tĩnh phải đang chạy. Harness tái sử dụng Playwright đã có tại `frontend/e2e/node_modules/@playwright/test`; không cài dependency mới.

- **23 kiểm tra PASS**, 0 FAIL trong lượt cuối; chi tiết tại `verification.json`.
- Desktop 1440×1080 và 1280×900. Đã mở browser, chụp ảnh và xem lại bố cục.
- Kiểm thêm/sửa/xóa công việc tùy ý, hủy/hoàn tác, khung tiếp nhận không xóa/đổi tên, sửa thời gian nhận, dữ liệu lỗi, trường hợp chỉ còn khung cố định, xem trước, lưu nháp, refresh, mở HTML trực tiếp và không gọi dịch vụ ngoài.
- Không chạy backend/test DB; không kết nối CTSV, SQL Server, Auth, Cloudinary hoặc CA DUT. Các kết quả trên chỉ chứng minh prototype mock.

## Tệp

`index.html`, `styles.css`, `app.js`: prototype; `dut-logo.png`: logo sao chép từ prototype CTSV tham khảo; `serve.cjs`: server tĩnh; `check.cjs`: kiểm tương tác; `verification.json`: kết quả; `gallery.html` và `screenshots/`: 12 ảnh hướng dẫn.

Chờ owner review cách tạo/sửa lịch trước khi triển khai vào ứng dụng chính.
