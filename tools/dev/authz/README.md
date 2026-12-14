# Khởi tạo quyền quản trị trên CTSV DEV

Dùng [Bootstrap-AuthzDev.ps1](Bootstrap-AuthzDev.ps1) khi `dev.admin` đã đăng nhập được nhưng chưa có lượt cấp chuẩn `admin_ctsv / CTSV`. Công cụ chỉ chạy trên `DEV2022/ctsv_dev` của máy phát triển. Xem [bàn giao AUTHZ](../../../docs/shared/authz-team-handover.md) và [hướng dẫn Auth](../../../docs/shared/team-handover-p00-p04/05-auth-and-foundation-guide.md) để phân biệt quyền đăng nhập và quyền nghiệp vụ.

## 1. Kiểm tra điều kiện trước khi chạy

| Mốc | Ý nghĩa |
|---|---|
| V79 | Điều kiện tối thiểu của công cụ cấp quyền. Script kiểm tra V60, V61, V66, V79 và lịch sử Flyway không có bản lỗi. |
| V98 | Điều kiện sử dụng Quản lý người dùng B2.1. [Migration V98](../../../src/main/resources/db/migration/V98__authz_m3_users.sql) thêm `ctsv.users.manage` vào trần và mẫu của vai trò Quản trị hệ thống. |

- Launcher phải tạo sẵn `dev.admin`. Tài khoản cần hoạt động ở Auth và CTSV, có `AUTH_ADMIN`, có quyền hiệu lực `ctsv.access` và liên kết đăng nhập đã xác minh.
- Script kiểm tra instance, DB, owner, marker `ctsv_dev_owner=ctsv-local-dev-v1`, mức tương thích 160 và collation `Vietnamese_100_CI_AS_SC`. Dừng khi sai đích hoặc thiếu điều kiện. Không hạ điều kiện kiểm tra để chạy tiếp.
- Nếu thiếu migration, dùng [quy trình vận hành launcher](../../../docs/shared/team-handover-p00-p04/03-daily-operations.md) để nâng DEV theo phạm vi được phép. Bootstrap không chạy Flyway, tạo tài khoản, đổi mật khẩu hay ghi dữ liệu sinh viên, cán bộ và lớp.

## 2. Xem trước, cấp quyền và xác nhận

Chạy PowerShell từ gốc repo `ctsv/`. Nên dừng launcher trước khi cấp quyền. Hai chế độ `plan` và `status` chỉ đọc trạng thái.

**Bước 1. Xem trước**

```powershell
pwsh -NoProfile -File .\tools\dev\authz\Bootstrap-AuthzDev.ps1 -Action plan
```

| Kết quả | Cách xử lý |
|---|---|
| `ConflictingNonEndedGrantCount > 0` | Đối chiếu lượt cấp còn hiệu lực hoặc đã lên lịch. Không ghi đè hoặc tự thu hồi. |
| `HasCanonicalAdminCtsvGrant = true` và không xung đột | Đã có lượt cấp chuẩn vô thời hạn. Chuyển sang kiểm quyền hiệu lực ở mục 3. |
| Chưa có lượt cấp chuẩn và không xung đột | Có thể thực hiện bước 2 khi cần cấp quyền. |

**Bước 2. Cấp quyền cho `dev.admin`**

```powershell
pwsh -NoProfile -File .\tools\dev\authz\Bootstrap-AuthzDev.ps1 -Action bootstrap
```

Khi `Created = true`, script tạo một lượt cấp chuẩn vô thời hạn, ghi nhật ký và tăng `nguoi_dung.authz_version` trong cùng giao dịch. Chạy lại không nhân đôi lượt cấp hoặc nhật ký. Script giữ nguyên mẫu quyền, ngoại lệ cá nhân và công tắc khẩn cấp. Sau khi ghi, script kiểm tra còn ít nhất một quản trị viên CTSV, một quản trị viên Auth hợp lệ và đủ 8 trigger bảo vệ.

**Bước 3. Xác nhận**

```powershell
pwsh -NoProfile -File .\tools\dev\authz\Bootstrap-AuthzDev.ps1 -Action status
.\dev.ps1 status
```

Kết quả mong đợi là `HasCanonicalAdminCtsvGrant = true` và `ConflictingNonEndedGrantCount = 0`. Nếu launcher đang dừng và ứng dụng đã được build, chạy `.\dev.ps1 start`. Mở URL frontend do launcher trả về rồi đăng nhập lại hoặc tải lại quyền.

## 3. Kiểm tra giao diện ở V98

Với mẫu mặc định và đủ quyền hiệu lực, đăng nhập bằng `dev.admin` rồi kiểm ba mục trong nhóm **Quản trị hệ thống** theo [ma trận quyền](../../../docs/shared/authz-team-handover.md).

1. Mở **Quản lý người dùng**. Danh sách hiển thị trước. Chọn `dev.admin` để kiểm nhãn Quản trị Auth gốc rồi đóng ngăn chi tiết.
2. Mở **Phân quyền CTSV** và chọn **Ma trận quyền vai trò**. Cột Quản trị hệ thống có ba quyền quản trị được tích, trong đó Quản lý phân quyền bị khóa.
3. Mở **Đồng bộ dữ liệu** và kiểm trang tổng quan. Không cần chạy đồng bộ để xác nhận quyền truy cập.

Nếu đã có lượt cấp nhưng thiếu mục, kiểm tra `platformPermissions` từ `GET /api/ctsv/nen-tang/toi/quyen-han`, mẫu, ngoại lệ và công tắc của quyền đó. Chạy bootstrap lại không khôi phục quyền đã tắt. Quyền Auth gốc và lượt cấp cũ `la_grant_chuan = 0` không thay thế lượt cấp chuẩn.

Dùng `dev.chuyenvien` để kiểm quyền nghiệp vụ đã cấp. Dùng `dev.sinhvien` chưa có quyền quản trị để kiểm menu ẩn và URL trực tiếp bị từ chối. Mật khẩu mẫu do launcher quản lý qua `.\dev.ps1 credentials`. Không lưu mật khẩu trong repo, ảnh chụp hoặc lịch sử lệnh.

## 4. Chọn đúng kịch bản Chrome

| Kịch bản | Điều kiện và tác động |
|---|---|
| [user-admin-dev.mjs](../../../frontend/e2e/user-admin-dev.mjs) không tham số | Đăng nhập `dev.admin`, kiểm ma trận, tài khoản, hồ sơ chưa có tài khoản và bảo vệ Auth gốc. Cần mẫu ba quyền đang bật, có dữ liệu sinh viên và cán bộ chưa rõ tình trạng. Không tạo tài khoản hay ghi lô. |
| `user-admin-dev.mjs --create-synthetic` | Có ghi. Tạo tài khoản thử độc lập, đặt lại và tự đổi mật khẩu rồi khóa tài khoản thử. Chỉ chạy khi được phép. |
| [authz-live-dev.mjs](../../../frontend/e2e/authz-live-dev.mjs) | Có ghi. Thử cấp, thay đổi và thu hồi quyền trên tài khoản mẫu. Chỉ dùng khi dữ liệu thử và quyền thao tác phù hợp. |

Để kiểm tra B2.1 mà không tạo tài khoản, mở một phiên PowerShell 7.1 trở lên tại gốc `ctsv/` khi launcher đang chạy. Nhập mật khẩu mẫu của `dev.admin` tại lời nhắc. Biến môi trường tạm được xóa khi kịch bản kết thúc.

```powershell
try {
    $env:CTSV_DEV_PASSWORD = Read-Host 'Mật khẩu DEV của dev.admin' -MaskInput
    node .\frontend\e2e\user-admin-dev.mjs
    if ($LASTEXITCODE -ne 0) {
        throw 'Kiểm tra Quản lý người dùng trên DEV chưa đạt.'
    }
} finally {
    Remove-Item Env:CTSV_DEV_PASSWORD -ErrorAction SilentlyContinue
}
```
