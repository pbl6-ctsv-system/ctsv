# ĐRL · Chuẩn bị DEV

Chạy từ gốc `ctsv/` bằng PowerShell 7, với tài khoản Windows sở hữu môi trường DEV của checkout. Launcher phải đang chạy bản build hiện tại trên `DEV2022/ctsv_dev`. Runner dùng bộ kiểm DB của launcher để xác minh owner, marker, checksum và chuỗi migration Flyway ĐRL hợp nhất (`V104–V106`). HTTPS dùng chứng thư DEV đã tin cậy của máy.

```powershell
.\dev.ps1 status
.\dev.ps1 start
.\tools\dev\drl\Drl.Dev.ps1 -Action CheckLauncher
.\tools\dev\drl\Drl.Dev.ps1
```

`CheckLauncher` chỉ xác minh tiến trình launcher, bản build hiện tại và kết quả kiểm DB trên `DEV2022/ctsv_dev` mà không đăng nhập hay gọi API. `Check` mặc định kiểm thêm đăng nhập `dev.admin` và gọi bootstrap Foundation thật. Truyền tên đăng nhập DEV đã duyệt để kiểm ứng viên, grant và quyền nghiệp vụ hiệu lực qua AUTHZ. Runner dùng cấu hình `dev.admin` đã mã hóa của launcher. Nếu thiếu grant quản trị, chạy `tools/dev/authz/Bootstrap-AuthzDev.ps1 -Action status` để kiểm bàn giao AUTHZ-08.

```powershell
$specialistLogin = Read-Host 'Tên đăng nhập DEV của chuyên viên CTSV đã duyệt'
$deputyLogin = Read-Host 'Tên đăng nhập DEV của Phó Trưởng phòng đã duyệt'
.\tools\dev\drl\Drl.Dev.ps1 -Specialist $specialistLogin -Deputy $deputyLogin
.\tools\dev\drl\Drl.Dev.ps1 -Action Apply -Specialist $specialistLogin -Deputy $deputyLogin
```

`Apply` cấp tối đa một grant `cv_ctsv/DRL` và một grant `pho_truong_phong/DRL` qua API quản trị. AUTHZ xác nhận danh tính cán bộ đủ điều kiện từ nguồn SYNC. Nếu bộ chọn yêu cầu xác nhận chuyên viên còn công tác, xác minh với người phụ trách rồi dùng `-ConfirmSpecialistEmployment`. Chạy lại cùng lệnh sẽ dùng grant vô thời hạn đang hiệu lực và giữ `DENY`. Grant có lịch hoặc thời hạn còn hiệu lực cần rà thủ công. Sau POST, runner đọc lại grant. Nếu lần cấp thứ hai gặp lỗi, lần chạy sau sẽ dùng lại grant thứ nhất khi có.

Kiểm bootstrap của từng cán bộ bằng credential nhập tại máy. Chế độ này hữu ích khi cần đối chiếu quyền hiệu lực từ API quản trị với quyền người dùng nhận khi đăng nhập.

```powershell
$specialistCredential = Get-Credential -UserName $specialistLogin -Message 'DEV ĐRL · Chuyên viên CTSV'
$deputyCredential = Get-Credential -UserName $deputyLogin -Message 'DEV ĐRL · Phó Trưởng phòng'
.\tools\dev\drl\Drl.Dev.ps1 -Specialist $specialistLogin -Deputy $deputyLogin -PersonaCredential @($specialistCredential, $deputyCredential)
```

## Nhập biểu mẫu RL2120 v1

`Export` chạy ngoại tuyến, kiểm SHA-256 của cả bốn CSV theo [manifest](../../../../docs/database/DuLieuMau_DRL/DRL/manifest.md) rồi đọc chính các byte đã kiểm. Kết quả là một dòng JSON dùng được cho POST tạo mới, không chứa ID nguồn. Các ký tự Unicode được escape để bảo toàn tiếng Việt khi chuyển giữa các tiến trình Windows.

```powershell
$json = .\tools\dev\drl\Drl.Forms.ps1 -Action Export
```

Chỉ chạy `Check` hoặc `Apply` sau khi đã bàn giao launcher và quyền SQL runtime cho DEV. Runner dùng lại `Drl.Dev.ps1 -Action CheckLauncher` để xác minh tiến trình, bản build và DB. Sau đó runner đăng nhập bằng credential chuyên viên đã duyệt ở trên và kiểm quyền hiệu lực `drl.round.manage` của `cv_ctsv/DRL` qua bootstrap. Luồng này không cấp grant và không cần đăng nhập quản trị.

```powershell
.\tools\dev\drl\Drl.Forms.ps1 -Action Check -SpecialistCredential $specialistCredential
.\tools\dev\drl\Drl.Forms.ps1 -Action Apply -SpecialistCredential $specialistCredential
```

`Check` là mặc định. Khi chưa có mã `RL2120`, `Check` trả `MISSING`, còn `Apply` gửi một POST qua API quản lý biểu mẫu. Nếu đã có v1, cả hai chế độ cùng đối chiếu toàn cây, mã cha sau ánh xạ ID, thứ tự, nội dung, trần, ngưỡng và giá trị null. Khi khớp, runner trả `REUSED` kèm ID gốc. Nếu có mã mà thiếu v1 hoặc dữ liệu lệch, runner dừng để đối soát. Khi mất phản hồi POST hoặc lỗi đọc lại, chạy `Check` trước. Lần chạy `Apply` kế tiếp dùng lại khóa của lệnh nhập RL2120 v1 cho cùng người thực hiện.

Đợt, danh sách xét và phân công thuộc các task chức năng. Đầu vào nguồn đi qua launcher CTSV với `-EnableSync` và luồng `ALL` 24 tài nguyên từ `sis_dev`. Xem [runbook SYNC](../../../docs/shared/team-handover-p00-p04/06-sis-ctsv-sync-guide.md).

## Kiểm thử ngoại tuyến

Các lệnh sau chạy hoàn toàn ngoại tuyến bằng API/launcher giả lập (không cần khởi chạy `dev.ps1` hay kết nối `DEV2022/ctsv_dev`). Bộ kiểm biểu mẫu đọc bốn CSV chuẩn và giả lập cả launcher cùng HTTPS.

```powershell
pwsh -NoProfile -NonInteractive -File .\tools\dev\drl\Drl.Dev.Tests.ps1
pwsh -NoProfile -NonInteractive -File .\tools\dev\drl\Drl.Forms.Tests.ps1
```
