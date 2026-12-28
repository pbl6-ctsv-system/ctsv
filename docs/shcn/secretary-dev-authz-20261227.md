# Phân công thư ký Khoa SHCN từ V144

CTSV lưu nhiệm vụ trong `shcn.shcn_phan_cong_thu_ky_khoa`. Tài khoản đăng nhập không tự nhận quyền từ mã cán bộ. Khi đọc, CTSV đối chiếu người dùng, tài khoản đã xác minh theo issuer, cán bộ và Khoa với dữ liệu staff và units đã đồng bộ. Khi nguồn chưa sẵn sàng hoặc phân công chồng lấn, không cấp quyền theo nhiệm vụ.

## Thiết lập DEV

Dùng [SQL có tham số](../../tools/dev/shcn/Assign-Secretaries.sql) trong một batch trên DEV2022. Truyền tham số qua SqlCommand, không ghép dữ liệu người dùng vào câu lệnh.

- `@database`, `@databaseId` là tên và ID đã kiểm của ctsv_dev. Xác nhận owner, marker, V144 và nguồn đã đồng bộ đủ.
- `@pairs` là JSON gồm 9 đối tượng, mỗi đối tượng có faculty và code kiểu chuỗi ứng với mã Khoa và mã cán bộ đã duyệt. Giữ danh sách ngoài Git.
- `@source`, `@epoch`, `@issuer` theo snapshot và binding hiện tại. `@actor` là ID người dùng quản trị CTSV chịu trách nhiệm. Truyền lý do vào `@reason` và hạn kết thúc có múi giờ vào `@until`.

Kiểm added bằng 9 khi thiết lập mới và 0 khi chạy lại cùng dữ liệu. Không sửa đè lịch sử. Khi thu hồi phải ghi đồng thời thời điểm, người và lý do thu hồi. Khoảng hiệu lực bao gồm điểm đầu và loại điểm cuối. Không tự gia hạn.

## Kiểm quyền và phục hồi

Sau đăng nhập, kiểm `/api/shcn/lich-cua-toi/quyen` và phạm vi DON_VI. Quyền `shcn.baoCaoKhoa.manage` cho phép thao tác báo cáo và ký bước một đúng Khoa khi đủ điều kiện. Bước ký Trưởng khoa vẫn cần `shcn.baoCaoKhoa.signTruongKhoa`. Kiểm tài khoản sai Khoa và nhiệm vụ hết hạn trên bản cách ly.

Standalone phục hồi cùng dữ liệu nguồn và checkpoint. Giữ mã nguồn logic, đối chiếu lại issuer và binding trước khi mở truy cập. Không chạy seed hay SYNC lại. Bật ký thật cần cấu hình riêng và chứng thư hợp lệ.
