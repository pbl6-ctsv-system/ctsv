# Bàn giao Quản trị hệ thống CTSV

Từ [V98](../../src/main/resources/db/migration/V98__authz_m3_users.sql), Auth quản lý đăng nhập, Foundation quản lý danh tính và quyền CTSV. Mỗi phân hệ kiểm tra phạm vi dữ liệu của người dùng.

## 1. Quyền và menu

| Chức năng | Quyền | Mặc định của `admin_ctsv` |
|---|---|---|
| Quản lý người dùng | `ctsv.users.manage` | Bật, có thể bỏ |
| Phân quyền CTSV | `ctsv.roles.manage` | Bắt buộc |
| Đồng bộ dữ liệu | `ctsv.sync.manage` | Bật, có thể bỏ |

- **Menu** hiển thị theo quyền hiệu lực. Quản lý người dùng tích hợp các thao tác Auth được phép. Người chỉ có quyền Auth dùng menu Auth riêng.
- **Quản trị Auth gốc** (`AUTH_ADMIN`) chỉ được quản lý qua Auth. `auth.accounts.manage` cho phép quản trị đăng nhập, `auth.rbac.read` cho phép tra cứu vai trò.
- **Quản trị viên CTSV ngang quyền** được chỉnh ngoại lệ của mình và của nhau. Hệ thống chặn tự khóa, bảo vệ quản trị viên cuối cùng và ghi nhật ký.

## 2. Quản lý người dùng

| Thao tác | Điểm cần nhớ |
|---|---|
| Tra cứu | Chọn dòng trong danh sách để tải chi tiết. Chọn **Hoàn tất** nếu tài khoản thiếu quyền vào cổng, danh tính hoặc liên kết. |
| Cấp từ hồ sơ | Cần họ tên, MSSV hoặc mã cán bộ và định danh nguồn đã xác minh. Email có thể thiếu, nếu có phải duy nhất. |
| Tạo hàng loạt | Chọn từng người, một trang hoặc toàn bộ kết quả. Xem trước rồi xác nhận hồ sơ đủ điều kiện đang học hoặc đang công tác. Mỗi yêu cầu tối đa 100 người. Mất phản hồi thì đối chiếu trước khi thử lại. |
| Bàn giao mật khẩu | Chọn mã từng người hoặc mật khẩu chung khi tạo lô. Nhà trường thông báo ngoài hệ thống. Người dùng chủ động đổi mật khẩu. |

Đồng bộ hồ sơ không tự tạo tài khoản. Tài khoản CTSV mới có `CTSV_USER` và danh tính liên kết. Cấp vai trò nghiệp vụ tại **Phân quyền CTSV**.

## 3. Tích hợp

- Dựng menu từ `GET /api/ctsv/nen-tang/toi/quyen-han` và [đường dẫn dùng chung](../../frontend/src/shared/authz/adminPaths.mjs). Backend kiểm lại [quyền](../../src/main/java/pbl6/ctsv/foundation/api/FoundationAuthzPort.java) và phạm vi từng bản ghi.
- Phân biệt tài khoản `accountId`, danh tính `userId` và hồ sơ `profileId`. Khi cần `If-Match`, dùng ETag của đúng đối tượng.
- Tra API tại [Auth](../../src/main/java/pbl6/ctsv/auth/AuthController.java), [Foundation](../../src/main/java/pbl6/ctsv/foundation/web/FoundationController.java), [Người dùng](../../src/main/java/pbl6/ctsv/foundation/authz/admin/UserAdminController.java), [Phân quyền](../../src/main/java/pbl6/ctsv/foundation/authz/admin/AuthzAdminController.java) và [Đồng bộ](../../src/main/java/pbl6/ctsv/foundation/sync/SyncAdminController.java).

<a id="dev"></a>

## 4. Kiểm tra trên DEV

Sau khi [cài đặt](team-handover-p00-p04/02-installation-guide.md), xác nhận `DEV2022/ctsv_dev` có V98. Từ `ctsv/`, kiểm tra lượt cấp của `dev.admin`.

```powershell
pwsh -NoProfile -File .\tools\dev\authz\Bootstrap-AuthzDev.ps1 -Action plan
```

Chỉ khi thiếu lượt cấp chuẩn và không có xung đột, thay `plan` bằng `bootstrap`, sau đó dùng `status` để xác nhận. [Khởi động ứng dụng](team-handover-p00-p04/03-daily-operations.md) và kiểm menu theo bảng trên. Dùng `dev.sinhvien` chưa có quyền quản trị để kiểm cả menu ẩn và URL bị chặn.
