# ĐRL · Chuẩn bị DEV

Chạy các lệnh từ gốc repo CTSV bằng PowerShell 7. Bạn có thể [xuất biểu mẫu](#nhập-biểu-mẫu-rl2120-v1) và [chạy kiểm thử ngoại tuyến](#kiểm-thử-ngoại-tuyến) ngay sau khi clone. Để kiểm tra hoặc thay đổi DEV, dùng tài khoản Windows sở hữu môi trường và khởi động launcher trên `DEV2022/ctsv_dev`. Runner dùng bộ kiểm DB của launcher để xác minh owner, marker, checksum và chuỗi migration Flyway. `CheckLauncher` hiển thị phiên bản cuối trong kết quả kiểm DB. HTTPS dùng chứng thư DEV đã tin cậy của máy.

```powershell
.\dev.ps1 status
.\dev.ps1 start
.\tools\dev\drl\Drl.Dev.ps1 -Action CheckLauncher
.\tools\dev\drl\Drl.Dev.ps1
```

`CheckLauncher` chỉ kiểm tiến trình, bản build và DB trên `DEV2022/ctsv_dev`, không đăng nhập hay gọi API. `Check` mặc định dùng cấu hình mã hóa của launcher để đăng nhập `dev.admin` và kiểm `ctsv.roles.manage` qua bootstrap Foundation. Nếu thiếu grant quản trị, chạy `tools/dev/authz/Bootstrap-AuthzDev.ps1 -Action status` để kiểm bàn giao AUTHZ-08.

Khi chọn `-Specialist` hoặc `-Deputy`, `dev.admin` cần thêm `auth.accounts.manage` để tra tài khoản Auth và `ctsv.users.manage` để đối chiếu `accountIds` trong bộ chọn người nhận của AUTHZ. Thiếu một trong hai quyền, runner dừng trước khi tra cứu.

```powershell
$specialistLogin = Read-Host 'Tên đăng nhập DEV của chuyên viên CTSV đã duyệt'
$deputyLogin = Read-Host 'Tên đăng nhập DEV của Phó Trưởng phòng đã duyệt'
.\tools\dev\drl\Drl.Dev.ps1 -Specialist $specialistLogin -Deputy $deputyLogin
.\tools\dev\drl\Drl.Dev.ps1 -Action Apply -Specialist $specialistLogin -Deputy $deputyLogin
```

`Apply` cấp tối đa một grant `cv_ctsv/DRL` và một grant `pho_truong_phong/DRL` qua API quản trị. AUTHZ xác nhận danh tính cán bộ đủ điều kiện từ nguồn SYNC. Nếu bộ chọn yêu cầu xác nhận chuyên viên còn công tác, xác minh với người phụ trách rồi dùng `-ConfirmSpecialistEmployment`. Chạy lại cùng lệnh sẽ dùng grant vô thời hạn đang hiệu lực và giữ `DENY`. Grant có lịch hoặc thời hạn còn hiệu lực cần rà thủ công. Sau POST, runner đọc lại grant. Nếu lần cấp thứ hai gặp lỗi, lần chạy sau sẽ dùng lại grant thứ nhất khi có.

`Check` chỉ đọc grant. `MISSING` nghĩa là cán bộ chưa có grant đang hiệu lực cho vai trò ĐRL đã chọn. Trên dòng `REAL AUTHZ`, `user-effective` tổng hợp quyền quản lý ĐRL hiệu lực của cán bộ qua API quản trị, có thể đến từ vai trò khác. Dùng `-PersonaCredential` để đăng nhập từng cán bộ và đối chiếu với bootstrap của chính họ trên dòng `REAL Foundation bootstrap`.

```powershell
$specialistCredential = Get-Credential -UserName $specialistLogin -Message 'DEV ĐRL · Chuyên viên CTSV'
$deputyCredential = Get-Credential -UserName $deputyLogin -Message 'DEV ĐRL · Phó Trưởng phòng'
.\tools\dev\drl\Drl.Dev.ps1 -Specialist $specialistLogin -Deputy $deputyLogin -PersonaCredential @($specialistCredential, $deputyCredential)
```

## Nhập biểu mẫu RL2120 v1

`Export` đọc [mẫu JSON trong repo](templates/RL2120-v1.json), kiểm tra SHA-256 rồi xuất một dòng JSON theo định dạng API tạo biểu mẫu. Mẫu không chứa ID của cơ sở dữ liệu. Backend chỉ tạo biểu mẫu khi người có quyền gửi yêu cầu. Khởi động ứng dụng hay chạy migration đều không tự nạp mẫu.

```powershell
$json = .\tools\dev\drl\Drl.Forms.ps1 -Action Export
```

Chỉ chạy `Check` hoặc `Apply` sau khi đã bàn giao launcher và quyền truy cập DEV trên `DEV2022/ctsv_dev`. Runner dùng lại `Drl.Dev.ps1 -Action CheckLauncher` để xác minh tiến trình, bản build và DB. Sau đó runner đăng nhập bằng credential chuyên viên đã duyệt ở trên và kiểm quyền hiệu lực `drl.round.manage` của `cv_ctsv/DRL` qua bootstrap. Luồng này không cấp grant và không cần đăng nhập quản trị.

```powershell
.\tools\dev\drl\Drl.Forms.ps1 -Action Check -SpecialistCredential $specialistCredential
.\tools\dev\drl\Drl.Forms.ps1 -Action Apply -SpecialistCredential $specialistCredential
```

`Check` là mặc định. Khi chưa có mã `RL2120`, `Check` trả `MISSING`, còn `Apply` gửi một POST qua API quản lý biểu mẫu. Nếu đã có v1, cả hai chế độ cùng đối chiếu toàn cây, mã cha sau ánh xạ ID, thứ tự, nội dung, trần, ngưỡng và giá trị null. Khi khớp, runner trả `REUSED` kèm ID gốc. Nếu có mã mà thiếu v1 hoặc dữ liệu lệch, runner dừng để đối soát. Khi mất phản hồi POST hoặc lỗi đọc lại, chạy `Check` trước. Lần chạy `Apply` kế tiếp dùng lại khóa của lệnh nhập RL2120 v1 cho cùng người thực hiện.

Đợt, danh sách xét và phân công thuộc các task chức năng. Đầu vào nguồn đi qua launcher CTSV với `-EnableSync` và luồng `ALL` 27 tài nguyên từ `sis_dev`. Xem [runbook SYNC](../../../docs/shared/team-handover-p00-p04/06-sis-ctsv-sync-guide.md).

## Chuẩn bị DEV mới sau dựng trắng V120

Khi owner đã cho dựng trắng `ctsv_dev`, dùng `Drl.Bootstrap.ps1` sau setup/launcher và đăng ký nguồn SIS thật. Runner không reset DB hoặc chỉnh dữ liệu nguồn. Ledger mới `drl-v120-bootstrap.dpapi.json` ràng buộc database GUID, khác các ledger smoke cũ; không dùng lại ledger thuộc DB đã xóa.

```powershell
.\tools\dev\drl\Drl.Bootstrap.ps1 -Action Check
.\tools\dev\drl\Drl.Bootstrap.ps1 -Action Sync
.\tools\dev\drl\Drl.Bootstrap.ps1 -Action Prepare
```

`Sync` chạy ALL thật đủ27 tài nguyên. `Prepare` tạo tài khoản cán bộ/SV theo mã nguồn qua API quản lý người dùng, chọn CV/PTP đúng điều kiện nguồn Phòng CTSV120 rồi cấp vai trò DRL qua API AUTHZ; nhập RL2120v1 qua runner hiện có. Tạo đợt toàn trường2510 OPEN (14.287SV/396lớp/9Khoa) và đợt2520 OPEN gồm6SV/3lớp/2Khoa cho M2–M4. Phân công lấy từ lựa chọn hợp lệ của API, không hardcode ID. Tài khoản GVCN/đại diện Khoa/LT của lớp đại diện được chuẩn bị; các lớp/phiếu vẫn chưa chấm/chốt/lập hồ sơ hoặc ký. Lịch chấm đặt tương lai để thao tác tiếp bằng API lịch khi cần. Đây là chuẩn bị dữ liệu, không nghiệm thu các cổng M1–M4.

Mật khẩu chỉ giữ DPAPI tại DEV home; `target/drl-v120-transition/bootstrap-personas.json` liệt kê username mã nguồn, profileId và vai trò, không có tên/email/password/token. `bootstrap.json` ghi phạm vi và mức tích hợp. Lệnh tạo có khóa chống trùng lưu trước gửi; sau timeout phải đối chiếu GET/biên nhận, không đổi khóa để thử lại. Runner dừng nếu DB/ledger hoặc dữ liệu hiện có không khớp.

Để lấy mật khẩu của một tài khoản trong danh sách trên vào clipboard (không in mật khẩu ra terminal), chạy tại `ctsv/` trên đúng tài khoản Windows đã tạo DEV:

```powershell
. ./tools/dev/Dev.Common.ps1
$bootstrapDevHome = Get-DevHome $PWD.Path
$bootstrapData = Get-Content (Join-Path $bootstrapDevHome 'drl-v120-bootstrap.dpapi.json') -Raw | ConvertFrom-Json -AsHashtable
$bootstrapLogin = Read-Host 'MSSV hoặc mã cán bộ'
$bootstrapAccounts = @($bootstrapData['accounts'].Values | Where-Object { $_['username'] -ceq $bootstrapLogin })
if ($bootstrapAccounts.Count -ne 1) { throw 'Không tìm thấy đúng một tài khoản trong bộ dữ liệu mới.' }
Set-Clipboard -Value (Open-DevSecret $bootstrapAccounts[0]['passwordProtected'])
# Sau khi dán vào ô đăng nhập:
Set-Clipboard -Value ''
```

Tài khoản kỹ thuật `dev.admin`/`dev.chuyenvien`/`dev.sinhvien` vẫn thuộc launcher; dùng `dev.ps1 credentials` theo Development. Nếu tác vụ dài làm hết hạn token, đọc GET/ledger trước rồi chạy lại `Prepare` với khóa cũ; không đổi token TTL hoặc tạo đợt/tài khoản thủ công để né lỗi. Bước đăng xuất thất bại có thể đi kèm lỗi token hết hạn; đối chiếu dữ liệu đã commit trước khi kết luận toàn lượt chưa thực hiện.

## Họp lớp và hồ sơ DEV REAL

**Kịch bản lịch sử trước reset V120:** các ID/ledger dưới đây không thuộc bộ dữ liệu vừa dựng. Không chạy `Drl.Personal.Smoke.ps1`, `Drl.Class.Smoke.ps1` hoặc `Drl.Dossier.Smoke.ps1` trên DB mới bằng ledger cũ. Dùng bootstrap phía trên; khi nghiệm thu tiếp phải chọn ID và lập ledger theo fixture hiện hành.

Sau khi nâng bản build/schema qua launcher, dùng fixture năm SV của DRL-109 đã có trên `DEV2022/ctsv_dev`. Không chạy lại `Prepare` hoặc browser DRL-109 để dựng lại fixture đã chốt. Runner dưới chỉ ghi hai lớp đã chốt `10471`/`10472` trong đợt riêng `DRL-2520-M2`, giữ lớp `10473` chưa chốt, lịch/phân công/danh sách và điểm đã khóa nguyên trạng. Đợt toàn trường `DRL-2510-01` tiếp tục `OPEN`.

```powershell
.\tools\dev\drl\Drl.Dossier.Smoke.ps1 -Action Check
.\tools\dev\drl\Drl.Dossier.Smoke.ps1 -Action Browser
```

`Check` xác minh launcher, nguồn SYNC thật 27/27, cấu hình Cloudinary, tài khoản, mốc lớp và các từ chối đọc. `Browser` kiểm lưu họp từng phần, ba trạng thái điểm danh, lập hai PDF với kho tệp thật, mã băm/phiên bản/trang/năm khung, khóa và replay, quyền tệp, PdfViewer và tải lại đúng bytes. Mật khẩu giải DPAPI trong RAM; không dùng route giả lập hoặc bỏ kiểm TLS. Ảnh che danh tính, bảng sinh viên và canvas PDF; bằng chứng đã lọc ở `target/drl-110-dev-real/`.

Marker riêng `drl-dossier-smoke-state.json` nằm trong DEV home. Nếu chạy dở, đọc report và GET trạng thái thật trước, rồi mới dùng `-Action Browser -Resume` để tiếp tục phần chưa xong. Không xóa marker hoặc tạo mới fixture. Resume chỉ công nhận lệnh chưa rõ khi GET chứng minh đã commit đúng; nếu POST lập hồ sơ đang chờ nhưng GET chưa có bộ hồ sơ thì runner dừng để đối soát, không tự POST lại. Sau `FINISHED_PASS`, chỉ dùng `Check` hoặc kiểm đọc riêng; không chạy lại Browser.

## Kiểm thử ngoại tuyến

Các bài kiểm thử PowerShell dùng mẫu JSON trong repo và giả lập launcher cùng HTTPS. Bài kiểm thử Java tạo dữ liệu giả lập cho 15 tài nguyên SYNC trong thư mục tạm. Các lệnh dưới đây không cần SQL Server hay dữ liệu riêng của trường.

```powershell
pwsh -NoProfile -NonInteractive -File .\tools\dev\drl\Drl.Dev.Tests.ps1
pwsh -NoProfile -NonInteractive -File .\tools\dev\drl\Drl.Forms.Tests.ps1
.\mvnw.cmd '-Dtest=DrlTraceFixturesTest' test
```

## Đối chiếu dữ liệu tùy chọn

Khi có bộ CSV gốc của RL2120 v1, truyền thư mục chứa bốn tệp bằng `-SourceCsvDirectory`. Sau khi kiểm tra SHA-256 của cả bốn tệp, runner bỏ chữ số 0 cuối ở trần và ngưỡng (ví dụ `6.00` thành `"6.0"`) rồi so toàn bộ biểu mẫu với JSON trong repo. Dòng hướng dẫn giữ `maxScore` là `null`. Runner không làm tròn điểm và dừng trước khi kết nối DEV nếu thiếu tệp, chữ số hàng phần trăm khác 0 hoặc nội dung không khớp.

```powershell
.\tools\dev\drl\Drl.Forms.Tests.ps1 -SourceCsvDirectory '.\.local\RL2120'
```

## Kiểm thử tích hợp SYNC

`DrlSourceTraceIT` chạy hai backend trên `DEV2022`. Bài kiểm thử xóa dữ liệu trong các bảng nguồn của `sis_sync_test` và dựng lại schema của `ctsv_sync_test`. Chỉ bật `-Dsync.test.enabled=true` khi được phép thực hiện cả hai thao tác.

- Xác minh cổng SQL qua `P00_SQL_PORT`. Tài khoản chạy phải sở hữu cả hai DB test. Cả hai cần marker `sync_test_owner = ctsv-sync-test-v1`, compatibility level `160` và collation `Vietnamese_100_CI_AS_SC`. Riêng `ctsv_sync_test` phải tắt `READ_COMMITTED_SNAPSHOT`.
- Biên dịch repo Đào tạo trước. Nếu hai repo không nằm cạnh nhau, truyền `-Dsync.daotao.classes=<đường dẫn tới target/classes của Đào tạo>`.
- Bài kiểm thử tự tạo 15 CSV trong thư mục tạm với 7.354 sinh viên và 223 cán bộ giả lập.
