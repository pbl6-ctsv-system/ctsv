# Sửa frontend quyền Thư ký khoa — 27/12/2026

## Thay đổi

Owner yêu cầu sửa FE theo quyền gộp `shcn.baoCaoKhoa.manage` đã triển khai ở backend/V141.

`facultyReportsApi.access` bỏ đọc `/api/xac-thuc/toi` và bỏ kiểm hai IAM function cũ `shcn.baoCaoKhoa.prepare`/`shcn.baoCaoKhoa.signThuKy`. FE dùng bootstrap Authz hiện hành `GET /api/ctsv/nen-tang/toi/quyen-han`: SHCN, khu vực `DON_VI`, chế độ `ACTIVE`, có quyền gộp; kết hợp quyền đọc và trạng thái khám phá vai trò của `GET /api/shcn/lich-cua-toi/quyen`. Thiếu quyền, chỉ có lịch sử, sai khu vực hoặc SHCN suy giảm thì không mở thao tác Thư ký. Không cấp thêm quyền hoặc suy từ tên role/IAM.

Role động KHOA dùng chung cho Trưởng khoa/Thư ký, vì vậy permission trên bootstrap chưa tự chứng minh chức trách của khoa đang mở. Workspace kiểm thêm dữ liệu backend cho đúng khoa/đợt:

- Khi chưa có báo cáo, phải đọc được tiến độ hợp lệ; backend chỉ cho người lập đọc tiến độ ở ngữ cảnh chưa có báo cáo trình ký. Quy tắc đủ 100% biên bản vẫn quyết định nút khởi tạo.
- Với nháp đã có, backend phải trả `duocSua=true` mới mở soạn. Trạng thái đang chờ chữ ký Thư ký giữ giao diện theo dõi; các thao tác ký tiếp tục bị ràng buộc bởi hồ sơ ký.
- Tiến độ trả 404 thì không dùng permission KHOA chung để tự mở soạn. Các lỗi 401/403/503 không bị bỏ qua.
- Trưởng khoa/Chuyên viên và báo cáo đã tới bước trình/hoàn tất giữ chế độ đọc PDF trực tiếp. Không mở tab nội dung cho Chuyên viên.
- `choPhepKyThuKy`/`choPhepKyTruongKhoa`, trạng thái hồ sơ, tệp PDF sẵn sàng và vùng ký vẫn kiểm tra trước khi hiện/cho bấm ký. Backend kiểm lại mọi yêu cầu theo chức trách/khoa/đối tượng.

Không thay backend, contract, schema, migration, phân công, tài khoản hoặc dữ liệu báo cáo.

## Kiểm chứng

| Kiểm tra | Kết quả | Bằng chứng |
| --- | --- | --- |
| TDD bộ báo cáo khoa, trước sửa | 38 ca: 35 PASS, 3 FAIL đúng lỗi | `target/secretary-fe-authz-red.log` |
| Bộ báo cáo khoa sau sửa | **38 PASS**, 0 fail/skip | `target/secretary-fe-authz-focused.log` |
| Toàn bộ frontend SHCN `node --test tests/shcn*.test.mjs` | **364 PASS**, 0 fail/skip | `target/secretary-fe-authz-regression.log` |
| `npm.cmd run build` | **PASS**, TypeScript/Vite; còn cảnh báo kích thước bundle | `target/secretary-fe-authz-build.log` |
| `git diff --check` | PASS | Lượt kiểm sau sửa |

Chạy kiểm thử tại `ctsv/frontend`. Ca mới bao gồm quyền gộp không cần IAM cũ, thu hồi quyền, khu vực sai, `HISTORY_ONLY`, module suy giảm và bằng chứng báo cáo theo khoa; bộ cũ vẫn kiểm trạng thái ký, lỗi/đối soát, PDF-only của Trưởng khoa/Chuyên viên và chặn gọi ký khi điều kiện chưa đạt.

## Chrome desktop

Frontend thật `https://127.0.0.1:5173`, backend DEV hiện có, `ctsv_dev` được xác minh qua công cụ DEV; viewport **1500×1050**. Mật khẩu/token chỉ ở bộ nhớ.

| Tài khoản | Phần kiểm | Kết quả |
| --- | --- | --- |
| Thư ký Cơ khí `11317` | Đăng nhập, đi từ menu, đọc Authz thật có `shcn.baoCaoKhoa.manage`, ngữ cảnh khoa 101, báo cáo thật đã hoàn tất | PASS, PDF-only do báo cáo khóa/chưa có PDF mô phỏng |
| Thư ký `11317` | Cùng Authz thật, mô phỏng API báo cáo chưa tồn tại/nháp trên browser; tiến độ thật 54/54; click tạo, nhập Mục II, lưu và đọc lại, hiện nút chuẩn bị PDF | **PASS — MOCK UI**, một POST tạo và một PUT lưu chỉ được đáp ứng trong RAM, không gửi backend |
| Trưởng khoa `11333` | Báo cáo thật khoa 102 chỉ đọc PDF; thêm fixture chưa có báo cáo/tiến độ không thuộc quyền lập | PASS, không mở nút tạo hoặc soạn dù role động KHOA có permission chung |
| Chuyên viên `11088` | Đi từ menu, chọn khoa, mở báo cáo đã gửi | PASS, chỉ PDF, không form/tab nội dung/nút chuẩn bị PDF |
| Sinh viên `101210008` | Menu và URL trực tiếp | PASS, không có menu báo cáo, URL bị từ chối |

Bằng chứng `target/secretary-fe-authz-20261227/browser.json`, các ảnh `11317-real-read.png`, `11333-real-read.png`, `11088-real-read.png`, `secretary-fixture-create.png`, `secretary-fixture-editor.png`. Đã xem ảnh kết quả. Hai lỗi ban đầu của script browser (tên nút chính xác và nhánh bắt POST fixture) đã được sửa, chạy lại đúng ca Thư ký thành công rồi mới chạy các tài khoản còn lại.

Mọi yêu cầu ghi SHCN thật và kết nối ngoài đều bị chặn; **không ghi DB, không gọi CA**. Vì cả chín báo cáo DEV hiện đã hoàn tất nên thao tác tạo/lưu nháp được kiểm bằng fixture browser và unit; chưa xác minh tạo/lưu báo cáo mới trên DB thật hoặc ký CA end-to-end. Không dùng kết quả này để khẳng định đã tạo PDF/ký CA thật.

## Sử dụng

Tải lại trang sau đăng nhập Thư ký. Khi khoa có đợt đã phát hành, đủ biên bản và chưa có báo cáo, nút khởi tạo mở theo quyền hiện hành; nháp hợp lệ mở Mục II và phần PDF/ký. Chín báo cáo mô phỏng đã hoàn tất vẫn giữ khóa; bản sửa không biến chúng về nháp.
