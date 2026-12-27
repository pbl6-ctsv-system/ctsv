# Thư ký khoa giả lập trên DEV và tích hợp Authz

Owner duyệt ngày 27/12/2026 triển khai nguồn nhiệm vụ Thư ký tạm trên DEV, một permission `shcn.baoCaoKhoa.manage`. Owner tự đồng bộ main và chạy migration. Lượt này không migrate, sửa tài khoản/mật khẩu, gán role IAM cũ, cập nhật SIS hoặc ký thay người dùng.

## Phạm vi và thứ tự

1. Xác minh danh tính và khoa từ `ctsv_dev`, lập cấu hình có thời hạn cho chín tài khoản đã duyệt.
2. Bổ sung nguồn nhiệm vụ qua interface riêng, implementation DEV được bật rõ ràng, kiểm profile/DB/owner và hồ sơ cán bộ cùng khoa. Production mặc định không có nguồn nhiệm vụ Thư ký.
3. Viết migration catalog V141 sau V140 của main, thêm quyền ghi/ký vào role động `khoa`, phạm vi `DON_VI`. Không sửa migration đã áp dụng.
4. Dùng cùng policy nhiệm vụ + Authz + khoa cho menu, biên bản/PDF đầu vào, soạn báo cáo, PDF/ký/đối soát và worker. Bỏ truy vấn quyền IAM cũ của nhánh Thư ký.
5. Sửa kiểu gọi lặp Auth sau ghi ở luồng ký báo cáo, giữ kiểm quyền trước mỗi giai đoạn và CAS.
6. Chạy test tập trung rồi hồi quy SHCN/build. Chuẩn bị công cụ plan/apply/status chỉ cấu hình DEV, idempotent và không tự khôi phục mapping bị thu hồi. Bàn giao thao tác migrate/enable/smoke còn lại cho owner.

## Danh sách owner duyệt

Đây là phân công mô phỏng để kiểm thử, không xác nhận chức vụ thực tế. Mỗi người dùng tài khoản/hồ sơ đang có. Các ID bên dưới đã đọc từ DB, công cụ triển khai phải resolve lại bằng mã và kiểm đủ liên kết trước khi ghi cấu hình.

| Khoa | Username/mã cán bộ | Họ tên | User ID | Cán bộ ID | Đơn vị ID |
| --- | --- | --- | --- | --- | --- |
| 101 | 11317 | Nguyễn Thị Bích Ngọc | 10140 | 1736 | 152 |
| 102 | 10222 | Hoàng Thị Hương | 10159 | 1755 | 153 |
| 103 | 10046 | Nguyễn Văn Thiên Ân | 10178 | 1779 | 154 |
| 105 | 11280 | Đỗ Thị Thu Thảo | 10264 | 1874 | 155 |
| 106 | 10106 | Nguyễn Văn Cường | 10268 | 1878 | 156 |
| 107 | 10043 | Nguyễn Phước Quý An | 10456 | 2117 | 157 |
| 110 | 10966 | Hồ Anh Dung | 10418 | 2045 | 158 |
| 118 | 10050 | Hồ Thị Kiều Oanh | 10478 | 2140 | 159 |
| 121 | 10045 | Trương Phan Thiên An | 10512 | 2184 | 160 |

## Acceptance và ca kiểm

| ID | Expected result | Mức kiểm |
| --- | --- | --- |
| SK-01 | Chỉ nhiệm vụ còn hiệu lực và permission đang bật mới mở đúng khoa, không mở khoa con hoặc bước Trưởng khoa | Unit/mock policy |
| SK-02 | Thu hồi/kill-switch chặn đọc/ghi/ký, quyền IAM cũ không phục hồi đường truy cập | Unit/mock policy/repository |
| SK-03 | DEV tắt, production, sai DB/owner, mapping lỗi/trùng/hết hạn hoặc hồ sơ đổi khoa/nghỉ việc không cấp nhiệm vụ | Unit/mock adapter với file tạm, SQL projection giả lập |
| SK-04 | Contributor chỉ báo KHOA khi có nguồn nhiệm vụ hợp lệ, giữ GVCN/LT/SV và lịch sử hiện có | Unit/mock contributor |
| SK-05 | Đọc biên bản đầu vào cùng khoa, lập/ký bước một, visibility Trưởng khoa và chuyên viên giữ nguyên | Unit/mock service/worker/file policy và MockMvc |
| SK-06 | Trả kết quả PDF/ký/đối soát không gọi Auth REQUIRES_NEW khi giao dịch ghi chưa commit | TDD unit/mock signing |
| SK-07 | Menu chỉ theo khả năng backend, tài khoản thiếu quyền không hiện tác vụ, build TypeScript | Frontend tests/build |
| SK-08 | HTTPS/Chrome với chín tài khoản và thử chéo khoa sau migration/enable | Chưa chạy, chờ owner migrate |

Nguồn contract gồm `bao-cao-khoa-api.md`, `bck02-api.md`, `bien-ban-lop-api.md`, OpenAPI tương ứng và quyết định quyền một permission của owner. Khi cập nhật annotation quyền trong contract, giữ nguyên URL/payload/trạng thái và điều kiện đủ 100% biên bản lớp hoàn tất.

## Giới hạn dữ liệu hiện tại

Đợt 10071, kỳ 2520 có 396 lớp, tại thời điểm rà soát mới một biên bản hoàn tất ở khoa 118. Hoàn thiện tài khoản/quyền không làm báo cáo khoa đủ điều kiện lập khi còn thiếu biên bản. Không tự hoàn tất hàng loạt hoặc thay điều kiện 100% để kiểm thử.
