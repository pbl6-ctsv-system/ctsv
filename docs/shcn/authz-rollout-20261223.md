# Bàn giao tài khoản SIS và phân quyền SHCN trên DEV — 23/12/2026

Owner đã chạy migrate, yêu cầu hoàn tất tài khoản/phân quyền và chọn cấp tài khoản cho toàn bộ cán bộ, sinh viên SIS đủ điều kiện. Sau đối chiếu dữ liệu, owner chốt **chỉ làm tài khoản và phân quyền; chưa lập dữ liệu phân công SHCN**. Thư ký khoa tiếp tục hoãn.

## Trạng thái đã thực hiện

Đích `localhost\DEV2022/ctsv_dev`, mã nguồn nền `846bed8` và working tree hiện có. Đã xác minh **127 migration, 0 lỗi**, catalog SHCN ở **V127** đủ 15 permission/trần/template. Catalog từng được chuẩn bị ở V122 trước khi main dùng số này cho module khác. Không sửa SQL migration đã áp dụng hoặc chạy lại migrate trong lượt triển khai này.

Backend/frontend đã build và khởi động lại bằng launcher chuẩn tại **https://127.0.0.1:8443** và **https://127.0.0.1:5173**. Startup đã kiểm Flyway và Hibernate schema. Nguồn `DEV-SIS-SYNC` còn đủ 27 checkpoint sạch, cùng epoch `8d562d07-9e01-433e-819c-f811e843857b` và CT version 3.

| Hồ sơ nguồn | Tổng SIS | Đã tạo tài khoản, xác minh và gắn hồ sơ | Ngoài điều kiện cấp hàng loạt |
|---|---:|---:|---:|
| Cán bộ | 1.646 | **1.243** | 403 |
| Sinh viên | 18.914 | **18.650** | 264 |
| Tổng | 20.560 | **19.893** | 667 |

Đọc lại API native cho thấy **0 hồ sơ đủ điều kiện còn chưa cấp**. Giữ nguyên mật khẩu, username và trạng thái của **17 tài khoản có trước**; tổng Auth hiện **19.910 tài khoản**. Hai hồ sơ local cũ báo xung đột liên kết trong màn quản trị được giữ nguyên; chúng không thuộc hồ sơ SIS mới trong bảng trên.

Mọi tài khoản nguồn mới có liên kết Auth đã xác minh, danh tính Foundation, FK hồ sơ đúng người và `CTSV_USER`. Account, identity và profile dùng các ID riêng. Không gắn các alias `dev.phophong`/`dev.bgh` vào một người tùy chọn; các cán bộ nguồn có tài khoản theo mã cán bộ của chính mình.

## Quyền đã cấp và vai trò động

Owner đã duyệt đích danh danh sách dưới đây; công cụ khóa đúng chín mã/role/phân hệ để dữ liệu nguồn thay đổi sau này không tự mở rộng cấp quyền.

| Vai trò | Username nguồn | Role chuẩn / phạm vi | Số permission mỗi người |
|---|---|---|---:|
| Chuyên viên | `11088`, `11281`, `11303` | `cv_ctsv` / SHCN / TOAN_TRUONG | 6 |
| Phó phòng | **`10355`, `10972`** | `pho_truong_phong` / SHCN / TOAN_TRUONG | 2 |
| BGH | `10130`, `10182`, `10326`, `10661` | `pho_hieu_truong` / SHCN / TOAN_TRUONG | 1 |

Sáu cán bộ CTSV khác chưa xác định trạng thái đang công tác nên chưa được cấp hàng loạt/cấp role. Chức trách Trưởng phòng không được tự quy đổi sang một role SHCN chưa chốt.

`dev.chuyenvien` giữ hồ sơ local hiện có và đã có thêm lượt chuẩn `cv_ctsv/SHCN`, đủ 6 permission đã chốt. Vì vậy tổng lượt quản lý chuẩn SHCN là **10**: 9 cán bộ SIS và 1 tài khoản DEV này. Ba lượt legacy có trước được giữ, không dùng để thay thế các lượt chuẩn. Chạy lại công cụ cấp chín cán bộ trả `REUSED_WITH_EXISTING_DENY`, không tạo trùng hoặc thay ngoại lệ.

- **9 Trưởng khoa** đã có tài khoản nguồn; cả chín đã được kiểm HTTPS thật với 2 permission động và đúng khoa hiện tại. Username Trưởng khoa CNTT là `11333`.
- **Lớp trưởng** suy từ `LT` đúng lớp/kỳ và liên kết tài khoản. Kiểm đại diện `123230213` của lớp 23PFIEV3 kỳ 2520; có quyền biên bản và quyền lịch của SV.
- **SV thường** có quyền lịch cá nhân; `123230108` cùng lớp đã bị chặn biên bản và màn quản lý.
- **GVCN** vẫn phải có phân công SHCN hiệu lực, lịch sử hợp lệ hoặc trách nhiệm ký còn tồn tại. Tài khoản `10125` có GVCN trong SIS nhưng chưa có phân công SHCN hiệu lực nên chưa được mở quyền lớp. Cùng khoa cũng không đủ để có quyền Trưởng khoa.
- Không cấp grant trực tiếp để thay cho vai trò động. Không tạo vai trò, quyền hoặc phân công Thư ký mới.

## Cách đăng nhập và lấy mật khẩu ban đầu

Username cán bộ là **mã cán bộ**; username sinh viên là **MSSV**, theo cơ chế tạo từ hồ sơ của hệ thống. Mỗi tài khoản có mật khẩu ngẫu nhiên riêng, không dùng MSSV/mã cán bộ làm mật khẩu. Các mật khẩu mới được lưu bằng **Windows DPAPI**, bên ngoài Git, tại kho `shcn-sis-accounts-v1` trong DEV home của checkout. Token, cookie và browser storage state không được ghi ra file.

Từ thư mục `ctsv`, xem thông tin kho mà không lộ mật khẩu:

```powershell
pwsh -NoProfile -File .\tools\dev\shcn\Get-SisDevCredential.ps1 -Username 10355
```

Chủ máy cần xem mật khẩu ban đầu của một tài khoản thì thêm `-Reveal` vào lệnh trên. Công cụ không reset mật khẩu. Nếu người dùng/quản trị đã đổi mật khẩu sau đó thì mật khẩu ban đầu trong kho không còn là mật khẩu hiện hành.

## Lỗi tích hợp đã sửa

HTTP thật phát hiện menu SHCN trả 500 và bootstrap báo SHCN degraded cho cán bộ nguồn. `ShcnParticipantPresence` yêu cầu resource `semesters`; Foundation chỉ chấp nhận tên chuẩn **`plans`**. Hai test contract mới dùng trực tiếp inventory `/contracts/foundation-resources.json` đã tái hiện 2 failure trước sửa. Đã sửa đúng tên resource cho cả nhánh cán bộ và SV, không bỏ snapshot gate hay mở quyền mặc định.

Sau build/restart, API menu trả 200 với đúng quyền; cả 9 Trưởng khoa có contextual area đúng khoa và quyền quản lý không bị cấp kèm. Các test mock trước đây chưa phát hiện sai tên resource; kết quả mới có kiểm HTTPS/SQL thật như bên dưới.

## Kiểm chứng đã chạy

| Phạm vi | Kết quả | Giới hạn |
|---|---|---|
| Backend SHCN + PermissionResolver | **1.272 test / 118 suite**, 0 failure/error/skip | Unit, MockMvc và doubles; không phải SQL IT có fixture |
| Frontend build | TypeScript/Vite PASS | Còn cảnh báo chunk hiện hữu; không thay dependency |
| Hồ sơ–tài khoản | **19.893/19.893 hợp lệ**, 17 tài khoản cũ giữ nguyên mật khẩu/trạng thái | SELECT trên SQL Server DEV thật |
| Quản lý | **81 kiểm tra HTTPS thật PASS**, đủ cả 9 cán bộ được duyệt | 6/2/1 quyền; menu/list đúng; chặn quyền lớp/khoa |
| Trưởng khoa | **82 kiểm tra HTTPS thật PASS**, cả 9 người | Đúng một khoa; khoa khác 404/NOT_FOUND theo contract; quản lý bị chặn |
| LT, SV và cán bộ chưa có phân công SHCN | **18 kiểm tra HTTPS thật PASS** | Không giả tạo phân công GVCN để cho phép đọc/ký |
| Thu hồi quyền | **7 kiểm tra thật PASS** | Cùng token chuyển **200 → 403 → 200** khi tạm DENY rồi khôi phục đúng trạng thái đã duyệt bằng ETag của phép thử |
| Chrome desktop | **7 tình huống PASS**, 1440×900, 0 JS error, 0 SHCN business write | Auth/API/SQL thật, không intercept API; GVCN là ca chưa có phân công hiệu lực |

Trong smoke mới, đã sửa các giả định sai của chính script dựa trên contract/DOM hiện có: khoa ngoài phạm vi là 404, tiêu đề Phó phòng là “Xác nhận phân công GVCN”, BGH là “Ký số phân công GVCN”, lookup nhóm lớp cần `maHocKy`. Giữ bằng chứng các lượt đầu và đã kiểm lại ca Phó phòng trên context Chrome đang giữ trước khi chạy lượt cuối. Không thay backend hoặc expected của test cũ để làm xanh.

## Ranh giới nghiệp vụ đã chốt

Cả **14 bảng nghiệp vụ SHCN vẫn trống**. Theo lựa chọn cuối của owner, lượt này không lập phân công, đợt, lịch, biên bản hoặc gửi ký CA. Do đó chưa nghiệm thu runtime cho GVCN đang có phân công/lịch sử, hồ sơ/PDF có thật hoặc thao tác ký; các nhánh đó có kiểm unit/MockMvc hiện có.

Đã xuất [bảng đối chiếu phân công chỉ đọc](../../target/shcn-authz-rollout-20261223/assignment-review-2520.csv): 613 lớp, 432 dòng có thể review từ GVCN SIS kỳ 2520, 143 lớp chưa có GVCN và 38 dòng không đạt điều kiện hiện tại. Khi quay lại nghiệp vụ, cần chốt đủ phân công qua quy trình SHCN để GVCN nhận quyền; không lấy CVHT thay GVCN hoặc tự gán người cho phần thiếu.

## Công cụ và bằng chứng local

Tất cả công cụ mới thuộc `tools/dev/shcn`, version 1.0.0; xác minh instance/DB owner/marker, V127, source epoch và catalog trước thao tác. SQL của công cụ chỉ SELECT; thao tác tài khoản/lượt quyền dùng API native có audit. Cấp tài khoản dùng receipt từng hồ sơ, lưu intent và mật khẩu mã hóa trước khi gửi, đối chiếu receipt khi tiếp tục; mỗi request mang đúng một người với một mật khẩu riêng. Không tự khôi phục tài khoản/quyền đã bị quản trị thu hồi.

```powershell
# Chỉ đọc trạng thái / kiểm liên kết:
pwsh -NoProfile -File .\tools\dev\shcn\Provision-SisAccounts.ps1 -Action status
pwsh -NoProfile -File .\tools\dev\shcn\Verify-SisAccounts.ps1
pwsh -NoProfile -File .\tools\dev\shcn\Complete-AuthzDev.ps1 -Action status -AllEligibleSis

# Kiểm chỉ đọc API/menu:
pwsh -NoProfile -File .\tools\dev\shcn\Test-AuthzDev.ps1 -Group all
pwsh -NoProfile -File .\tools\dev\shcn\Test-AuthzDevBrowser.ps1
```

`Test-AuthzRevocation.ps1` là phép thử có thay đổi DENY tạm thời, có guard khôi phục bằng đúng ETag của chính thao tác thử. Không coi nó là lệnh kiểm chỉ đọc.

- [Trạng thái DB cuối lượt](../../target/shcn-authz-rollout-20261223/final-state.json).
- [Kiểm toàn bộ liên kết và tài khoản cũ](../../target/shcn-authz-rollout-20261223/sis-account-verification.json).
- [Backend test summary](../../target/shcn-authz-rollout-20261223/backend-verification.json).
- [Smoke quản lý](../../target/shcn-authz-rollout-20261223/http-smoke-management.json), [Trưởng khoa](../../target/shcn-authz-rollout-20261223/http-smoke-heads.json), [LT/SV/GV chưa có phân công](../../target/shcn-authz-rollout-20261223/http-smoke-participants.json).
- [Thu hồi và khôi phục có guard](../../target/shcn-authz-rollout-20261223/live-revocation-result.json).
- [Chrome report](../../target/shcn-authz-rollout-20261223/browser/report.json), [DOM discovery](../../target/shcn-authz-rollout-20261223/browser/discovery.json).

Artifacts dưới `target/` là local, không theo Git. Không commit, push, đổi mật khẩu tài khoản cũ, sửa dữ liệu SIS hoặc sửa cơ chế Thư ký trong lượt này.
