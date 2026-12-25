# ĐRL · Chuẩn bị DEV

Chạy các lệnh từ gốc repo CTSV bằng PowerShell 7. Bạn có thể [xuất biểu mẫu](#nhập-biểu-mẫu-rl2120-v1) và [chạy kiểm thử ngoại tuyến](#kiểm-thử-ngoại-tuyến) ngay sau khi clone. Để kiểm tra hoặc thay đổi DEV, dùng tài khoản Windows sở hữu môi trường và khởi động launcher trên `DEV2022/ctsv_dev`. Runner dùng bộ kiểm DB của launcher để xác minh owner, marker, checksum và chuỗi migration Flyway. `CheckLauncher` hiển thị phiên bản cuối trong kết quả kiểm DB. HTTPS dùng chứng thư DEV đã tin cậy của máy.

```powershell
.\dev.ps1 status
.\dev.ps1 start -EnableSync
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

## Chuẩn bị nguồn và ba đợt

Chạy Đào tạo trên `sis_dev` trước CTSV, đăng ký nguồn `DEV-SIS-SYNC` theo [runbook SYNC](../../../docs/shared/team-handover-p00-p04/06-sis-ctsv-sync-guide.md). Từ gốc CTSV, kiểm nguồn trước khi cấp quyền và nhập mẫu. Tài khoản quản trị cần quyền `ctsv.sync.manage`.

```powershell
.\tools\dev\drl\Drl.Dev.ps1 -Action CheckSync
```

Nếu thiếu cả 27 checkpoint và chưa có nhóm nào, khi được giao đồng bộ lần đầu mới chạy lệnh sau.

```powershell
.\tools\dev\drl\Drl.Dev.ps1 -Action Sync
```

`ACCEPTED` chỉ xác nhận đã nhận yêu cầu ALL. Theo dõi nhóm ở `/quan-tri/dong-bo`, đối chiếu 27 tài nguyên thành công rồi chạy lại `CheckSync`. Chỉ tiếp tục khi có `READY 27/27`, cùng epoch, không còn lỗi, tài nguyên đang chạy hay chờ cập nhật. Nếu có nhóm gần nhất, nhóm đó phải thành công. Nếu mất phản hồi, kiểm nhóm trước. Runner giữ một khóa theo GUID của DB trong DEV home, không tự gửi lại khi chưa rõ kết quả. Xử lý nhóm lỗi hoặc đồng bộ bổ sung trên màn quản trị.

Người phụ trách tự tạo tài khoản, đặt mật khẩu và chọn người thật theo hồ sơ nguồn. Dùng `Check` để đối chiếu chuyên viên và PTP trước khi cấp grant. Công cụ không tạo tài khoản, đổi mật khẩu, lưu thông tin đăng nhập nghiệp vụ hay tạo đợt. Giữ nguyên các ledger cũ để đối chiếu khi cần.

Bảng dưới ghi lại trình tự dựng dữ liệu DEV cho M1–M3. Từ DRL-119, ĐRL chỉ ký qua CA_DUT thật khi bật `ca-dut.enabled`. Hồ sơ đã ký STUB chỉ dùng để tra cứu. Không ký tiếp trên chuỗi này hoặc tự gửi lệnh ký thật khi dựng dữ liệu.

| Thứ tự | Thao tác trên giao diện | Điểm dừng |
|---|---|---|
| 1 | Tạo `DRL-2510-01` với lịch tương lai. Kiểm chọn, bỏ một phần và khôi phục toàn trường, lưu danh sách, kiểm phân công rồi mở. | Giữ OPEN. Kiểm 2–3 lớp đại diện, gồm lớp thường, lớp ghép và người kiêm nhiệm nếu có. |
| 2 | Tạo `DRL-2520-01` với 3 lớp thuộc 2 Khoa. Tại M3 đã kiểm tự chấm, ký STUB, xác nhận và điều chỉnh. | Để người phụ trách rà trước khi PTP công bố. Sau đó kiểm kết quả học kỳ. |
| 3 | Chỉ sau khi đợt 2 công bố mới tạo `DRL-2520-02`. Kiểm chặn SV đã có kết quả và chọn 1–2 lớp khác phù hợp cho CA thật. | Tại lúc bàn giao sang M4, giữ OPEN với hai PDF gốc chưa ký mỗi lớp. |

Đối chiếu số lượng SV, lớp và Khoa theo [Plan ĐRL](../../../../docs/plan.md#drl-dev-xuyen-chang). Bàn giao trước khi chuyển khung SV sang khung lớp. Đổi lịch theo API có lý do và audit. Không đưa mật khẩu, mã định danh cá nhân hoặc URL tải tệp vào bằng chứng.

## Đo hiệu năng

Chỉ chạy riêng từng kịch bản sau khi được giao, đã dừng SQL IT và có quyền độc quyền trên `DEV2022/ctsv_drl_fresh_test`. Xem [điều kiện đo và phục hồi](../../../../docs/development.md#benchmark). `Drl.Benchmark.ps1` dùng `-Scenario Roster`, `Scoring` hoặc `Results` và `-ConfirmExclusiveTestDatabase`. Mỗi lượt dùng một thư mục đầu ra trống dưới `target/`. Chỉ nhận kết quả sau khi xác minh khôi phục DB.

## Kiểm thử ngoại tuyến

Các bài kiểm thử PowerShell dùng mẫu JSON trong repo và giả lập launcher cùng HTTPS. Bài kiểm thử Java tạo dữ liệu giả lập cho 15 tài nguyên SYNC trong thư mục tạm. Các lệnh dưới đây không cần SQL Server hay dữ liệu riêng của trường.

```powershell
pwsh -NoProfile -NonInteractive -File .\tools\dev\drl\Drl.Dev.Tests.ps1
pwsh -NoProfile -NonInteractive -File .\tools\dev\drl\Drl.Forms.Tests.ps1
pwsh -NoProfile -NonInteractive -File .\tools\dev\drl\Drl.Benchmark.Tests.ps1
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
