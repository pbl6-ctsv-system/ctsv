# GVCN theo đơn vị cán bộ đồng bộ — 18/12/2026

Owner yêu cầu SHCN bỏ dùng bảng quá trình công tác. Quyết định này thay điều kiện chọn/kiểm GVCN dựa `qua_trinh_cong_tac` trong các tài liệu SHCN trước ngày 18/12/2026.

## Hành vi

- Danh tính GV giữ ánh xạ `HoSoCanBo.MaHS → staff_code → can_bo.ma_cb` đã được xác nhận.
- Khoa của GV dùng `HoSoCanBo.DonViID → can_bo.don_vi_nguon_id → don_vi.id`.
- Tra cứu và kiểm khi lưu/gửi phân công dùng cùng điều kiện: cán bộ thuộc đúng nguồn cấu hình, `don_vi_nguon_id` bằng Khoa được phép, cán bộ và đơn vị còn hiện diện trong cùng nguồn.
- Không chọn cán bộ có cờ nguồn `HuuTri=1` hoặc `HetHL=1`. NULL hoặc giá trị khác 1 không tự suy thành nghỉ hưu/hết hiệu lực.
- Cán bộ thiếu đơn vị không được tự gán vào Khoa. Không dùng đơn vị của grant hay lịch sử công tác làm fallback.
- Quyền thao tác và phạm vi Khoa của người dùng giữ nguyên. Mã cán bộ không duy nhất vẫn bị từ chối; không dùng `KhoaPC` hoặc field `la_giang_vien`.

Chỉ thay bộ đọc GVCN của SHCN. Không sửa bảng/Entity Foundation, sync contract, migration hoặc dữ liệu DB. Các chức năng/module khác vẫn có thể sở hữu và sử dụng `qua_trinh_cong_tac`.

## Cấu hình và tương thích

`PhanCongKhoaSettings` giữ `staff-mapping-verified` và `staff-code-column=MA_CB`. Không còn yêu cầu/đọc `employment-statuses` hoặc `employment-end-inclusive`; cấu hình cũ còn lưu trong môi trường không quyết định danh sách GV nữa.

GET `/api/shcn/khoa/giang-vien` và DTO/request/response không đổi. Cả tìm kiếm theo trang và resolve mã GV khi lưu/gửi đều dùng bộ lọc mới. Một cán bộ có một `don_vi_nguon_id` hiện tại sẽ được chọn theo đơn vị đó; không còn mở rộng sang nhiều Khoa từ các dòng công tác.

Các bộ seed/demo lịch sử có thể còn lưu dữ liệu công tác; không chạy lại hay tự sửa dữ liệu demo để áp thay đổi này. Dữ liệu seed/test mới cho chức năng phân công Khoa phải gắn `can_bo.don_vi_nguon_id`.

## Kiểm chứng

- `SHCN-UNIT-01`: mock adapter không cần cấu hình công tác; tra cứu và kiểm khi lưu cùng source/Khoa; mã trùng vẫn bị chặn. Trước sửa: 3 test báo `DEPENDENCY_UNAVAILABLE`, log `target/shcn-staff-unit-red-20261218.log`.
- Unit/MockMvc liên quan: `JdbcPhanCongKhoaFoundationTest,PhanCongKhoa*Test`; 75 test PASS, 0 fail/error/skip, log `target/shcn-staff-unit-green-20261218.log`.
- Sau cập nhật fixture, chạy lại `JdbcPhanCongKhoaFoundationTest,PhanCongKhoa*Test,PhanCongTongHop*Test`: **146 test PASS**, 0 fail/error/skip; log `target/shcn-staff-unit-final-20261218.log`. Các lớp IT được biên dịch, không được thực thi bởi lệnh này.
- HTTP/SQL fixture phân công Khoa cập nhật sang đơn vị trực tiếp. Thêm ca cán bộ thiếu/chuyển Khoa, mất hiện diện, nghỉ hưu/hết hiệu lực phải vắng trong lookup và không lưu được phân công. Các ca HTTP/SQL có fixture chưa chạy vì chưa được cấp DB test riêng; không chạy trên DEV.
- Predicate được trích trực tiếp từ code và kiểm bằng SELECT/CTE trên SQL Server: **5 ca PASS** cho NULL/cờ 0 hợp lệ, khác Khoa, khác nguồn và đơn vị mất hiện diện; dữ liệu ảo còn có cán bộ mất hiện diện, nghỉ hưu, hết hiệu lực, thiếu đơn vị để kiểm loại bỏ. Chỉ thay tên bảng thành CTE và bỏ table hint trong phép kiểm dữ liệu ảo; không INSERT/UPDATE bảng thật. Đồng thời chạy predicate nguyên bản trên dữ liệu thật: Khoa `102`: 31, `103`: 42, `105`: 37, `121`: 25 cán bộ; mọi kết quả đều đúng source/unit yêu cầu. Log `target/shcn-staff-unit-sql-readonly-20261218.log`.
- Đọc inventory DEV: 225 cán bộ; 195 có đơn vị, 193 còn hiện diện cùng đơn vị trong đúng nguồn; công tác hiện 0 dòng. Đây là inventory, chưa phải số GV đủ mọi điều kiện của một Khoa.

Backend đang chạy cần được khởi động lại theo quy trình DEV hiện có để nạp code mới; thay đổi source không tự chứng minh tiến trình hiện tại đã cập nhật. Không restart, sync, seed hoặc cấp thêm quyền trong bước sửa code này.

Lệnh test từ `ctsv/` bằng PowerShell 7, Java 21:

```powershell
.\mvnw.cmd -o -B -ntp test '-Dtest=JdbcPhanCongKhoaFoundationTest,PhanCongKhoa*Test,PhanCongTongHop*Test'
```

Không có thay đổi frontend hoặc transaction nghiệp vụ nên không chạy lại build/UI/CA. Không tìm thấy skill toàn cục `using-superpowers`, `java-spring-best-practices` trong các vị trí skill đã kiểm; các hướng dẫn repo và kiểm thử hiện có được áp dụng trực tiếp. SQL IT/HTTP với fixture và kiểm API bằng account Trưởng khoa liên kết SIS mới vẫn chưa xác minh trong lượt này.
