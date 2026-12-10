# Công cụ Bootstrap Phân quyền DEV (`ctsv/tools/dev/authz/`)

Công cụ dùng chung cho toàn cổng CTSV (`AUTHZ`, `SYNC` và 4 phân hệ) trên môi trường DEV cục bộ (`ctsv_dev`).

## 1. Mục đích & giới hạn an toàn

- **Chỉ làm đúng 1 việc:** bổ sung 1 bản cấp quyền chuẩn vô thời hạn **`admin_ctsv / CTSV`** (`la_grant_chuan = 1`, `hieu_luc_den IS NULL`) cho tài khoản gốc **`dev.admin`** do `.\dev.ps1 setup` tạo sẵn, kèm bản ghi audit nguyên tử vào `dbo.nhat_ky_phan_quyen` và tăng `nguoi_dung.authz_version`. Không sửa `nguoi_dung.ho_ten`, không đổi mật khẩu và luôn kiểm quyền thực `ctsv.access` + đối chiếu nhị phân `COLLATE Latin1_General_100_BIN2` khớp runtime.
- **Dùng chung lâu dài:** sau khi chạy, `dev.admin` mở được `/quan-tri/phan-quyen` (`ctsv.roles.manage`) và `/quan-tri/dong-bo` (`ctsv.sync.manage` cho khối `SYNC`). Mọi thao tác cấp vai trò nghiệp vụ cho `dev.chuyenvien` hoặc kích hoạt người dùng khác thực hiện trực tiếp qua giao diện quản trị.
- **Không làm rác dữ liệu nền:** không tạo tài khoản mới, không đổi mật khẩu `dev.*`, không ghi dữ liệu vào `don_vi`/`hoc_ky`/`lop_sinh_hoat`/`sinh_vien`/`RLDot`, không chạy Flyway migration và không chạm DB test.
- **Idempotent & an toàn:** chạy lại nhiều lần không nhân đôi bản cấp và không ghi trùng audit; luôn kiểm tra guard `DEV2022` + `ctsv_dev` + `ctsv_dev_owner=ctsv-local-dev-v1` + `V60`/`V61`/`V66`/`V79`, khóa `sp_getapplock('ctsv:authz:admin-ctsv-guard')`, và hậu kiểm bất biến `>= 1 admin_ctsv` + `>= 1 AUTH_ADMIN` + 8 trigger guard đang bật.

## 2. Cách chạy (từ gốc repo `ctsv/`)

Điều kiện tiên quyết: đã chạy `.\dev.ps1 setup` (hoặc `.\dev.ps1 migrate`) sao cho `ctsv_dev` đạt tối thiểu `V79`. Nên chạy khi launcher đang dừng (`.\dev.ps1 stop`) hoặc chờ trình duyệt tự tải lại quyền.

```powershell
# Xem trước trạng thái mà không ghi DB
pwsh -NoProfile -File .\tools\dev\authz\Bootstrap-AuthzDev.ps1 -Action plan

# Cấp quyền admin_ctsv / CTSV cho dev.admin (idempotent)
pwsh -NoProfile -File .\tools\dev\authz\Bootstrap-AuthzDev.ps1 -Action bootstrap

# Kiểm tra lại trạng thái hiện hành
pwsh -NoProfile -File .\tools\dev\authz\Bootstrap-AuthzDev.ps1 -Action status
```

## 3. Tài khoản DEV gốc & kiểm chứng Live DEV

Mật khẩu của 3 tài khoản gốc (`dev.admin`, `dev.chuyenvien`, `dev.sinhvien`) quản lý hoàn toàn bởi launcher (`.\dev.ps1 credentials`), không lưu thêm file mật khẩu riêng:

- `dev.admin`: quản trị Auth (`AUTH_ADMIN`) + quản trị phân quyền/đồng bộ (`admin_ctsv / CTSV`) + giữ nguyên legacy `ctsv.roles.manage (la_grant_chuan = 0)`.
- `dev.chuyenvien`: cán bộ mẫu (giữ nguyên legacy `mghp_chuyen_vien`), dùng để thử cấp/gia hạn/thu hồi/kiêm nhiều vai trò qua `/quan-tri/phan-quyen`.
- `dev.sinhvien`: sinh viên mẫu (`0` quyền quản trị), dùng để kiểm chặn URL trực tiếp và `403`.

Sau khi chạy `.\dev.ps1 start`, gán `CTSV_DEV_PASSWORD` từ `.\dev.ps1 credentials` rồi chạy kịch bản kiểm trình duyệt thật trên `ctsv_dev` sạch từ `ctsv/frontend/`:

```powershell
$env:CTSV_DEV_PASSWORD = '<mật khẩu từ .\dev.ps1 credentials>'
node .\e2e\authz-live-dev.mjs
```
