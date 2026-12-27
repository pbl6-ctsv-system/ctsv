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

- Cập nhật 24/12/2026 theo yêu cầu hiển thị họ tên toàn cổng: bootstrap `GET /api/ctsv/nen-tang/toi/quyen-han` bổ sung `identity.fullName` (`string | null`). Tên ưu tiên `nguoi_dung.ho_ten` của danh tính đã xác minh; khi trống lấy từ hồ sơ SV/cán bộ đã liên kết trong truy vấn L1A hiện có, không thêm quyền hoặc dùng tên để kiểm quyền. Sidebar dùng họ tên này; Auth-only dùng họ tên Auth hợp lệ. Không dùng mã/tên đăng nhập thay họ tên; khi thiếu nguồn tên dùng nhãn trung tính. [Phạm vi, contract và kiểm chứng](../shcn/faculty-ui-loading-20261224.md).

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

## 5. Tích hợp MGHP — V119 (trước đây local V99), owner14/12/2026

- [V119](../../src/main/resources/db/migration/V119__mghp_authz_integration.sql) thêm catalogue MGHP và `ctsv.signing.support`; giữ nguyên SQL/checksum của migration MGHP local V99, không tự chuyển dữ liệu cấp quyền người dùng cũ. Sau khi đồng bộ main ngày 22/12/2026, V99 thuộc `V99__drl_retire_redundant_permissions.sql` và main có migration đến V118.
- Ngày 22/12/2026, owner đã cho backup và đối soát **MGHP local V99 → V119** trên `ctsv_upgrade_v119_test_20261222` rồi `ctsv_dev`. Chỉ đổi `version`/`script`, giữ checksum `-2129615247`, installed rank/time/by; SQL MGHP không chạy lại. Hai DB đủ 119 migration, Flyway validate chuẩn và không còn pending. Không dùng `repair` hoặc sửa SQL của main. [Kết quả nâng và phạm vi kiểm](dev-v119-upgrade-20261222.md).
- Các công cụ one-off V98/V99 trong `tools/dev/mghp/authz-sync-20261214` là evidence lịch sử, không dùng cho đợt nâng V119 hoặc DB khác. Một DB còn MGHP V99 cần backup, đối chiếu riêng và được cấp phép trước khi reconciliation.
- MGHP dùng public `FoundationAuthzPort`, một contributor động, [handler policy](../../src/main/java/pbl6/ctsv/mghp/authz/MghpEndpointPolicy.java) và plugin AuthzStore. API tách `/api/ctsv/mghp/quan-ly/**` / `ca-nhan/**`; giữ sở hữu, phân công, trạng thái và CAS ở L2.
- Owner 27/12/2026: ẩn `ctsv.signing.support` và mục xử lý sự cố khỏi giao diện Admin, kể cả route `/quan-tri/ky-so/**`. Giữ catalogue/grant và backend hỗ trợ sự cố; UI lưu quyền khác phải giữ nguyên giá trị quyền ẩn. Gỡ chức năng/API quản lý chứng thư cùng tác vụ theo dõi nền; giữ dữ liệu cũ và việc kiểm chứng thư trong luồng ký. Không mở hồ sơ/PDF sinh viên hoặc quyền ký thay.
- Đường đọc/upload PDF MGHP dùng scope module và ownership. Không tái gắn PDF legacy của phân hệ khác dựa trên uploader; các liên kết văn bản lịch sử vẫn xác định module sở hữu.
- Owner giữ Sync tắt trong lượt tích hợp này. Quản lý người dùng gắn hồ sơ nguồn có thể báo `SYNC_BASELINE_REQUIRED`; không bỏ guard hoặc giả tạo checkpoint. Phân quyền và tài khoản độc lập vẫn tra cứu được.
