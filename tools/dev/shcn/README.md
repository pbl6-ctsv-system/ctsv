# SHCN DEV seed — v1.5.0 (Pha 2, V81)

## Tài khoản SIS và Authz hiện tại — 23/12/2026

DEV đã có V127, 19.893 tài khoản SIS mới và quyền SHCN chuẩn theo danh sách owner duyệt. Dùng [runbook tài khoản và phân quyền hiện tại](../../../docs/shcn/authz-rollout-20261223.md) cho `Provision-SisAccounts.ps1`, `Complete-AuthzDev.ps1`, các lệnh kiểm HTTPS/Chrome và `Get-SisDevCredential.ps1`. Owner chốt chưa lập dữ liệu phân công SHCN. Các mục seed/demo bên dưới ghi bộ dữ liệu synthetic và trạng thái lịch sử trước khi làm mới nguồn SIS.

## Seed DEMO tổng hợp kiến nghị — owner 16/12/2026

`seed-kien-nghi-demo.ps1` v1.0.0 đã tạo đợt **10069** riêng cho `dev.chuyenvien`: 36 GOC/3 lớp/2 Khoa, 4 đơn vị xử lý DEMO, 8 dòng đã gán và 2 nhóm đã gộp (38 dòng inbox). Dùng `plan|seed|status|smoke`; browser `smoke-kien-nghi-demo.ps1`. Guard/ledger/audit/transaction, READY chạy lại no-op, không reset thay đổi người dùng. Bảo vệ 23 nhóm cũ, không đổi báo cáo8 hoặc hồ sơ CA. Trạng thái đã nộp là mô phỏng cho phân loại; không tạo PDF/chữ ký giả. [URL, lệnh, ca thử và bằng chứng](../../../docs/shcn/kien-nghi-demo-20261216.md).

## Sửa phạm vi Trưởng khoa về một Khoa — owner 16/12/2026

`seed-faculty-report-test.ps1` **1.1.0** thay cấu hình A+B của 1.0.0: action `single-faculty` hết hạn đúng scope A owned, giữ duy nhất B cho `dev.truongkhoa`, bảo toàn lịch sử/password/báo cáo/PDF. Đã chạy thật và lặp no-op, audit `SHCN_DEV_HEAD_SINGLE_FACULTY`, ledger lưu grant bị hết hạn. Các action `plan/status/smoke/seed` không tự thêm lại A hoặc nâng ledger cũ.

```powershell
pwsh -NoProfile -File ./tools/dev/shcn/seed-faculty-report-test.ps1 -Action single-faculty
pwsh -NoProfile -File ./tools/dev/shcn/seed-faculty-report-test.ps1 -Action smoke
pwsh -NoProfile -File ./tools/dev/shcn/smoke-faculty-report-pair.ps1 -Scenario head-recovery
```

Owner yêu cầu **giữ trigger V80 và sửa code**: [đề xuất V100 đã rút](pending-migrations/README.md), file SQL bị loại bỏ. Code chuẩn bị toàn bộ kiến nghị khi còn nháp trước enqueue ký Thư ký; hoàn tất/đối soát giữ lựa chọn đã khóa. Phiên 10035 có biên nhận/PDF bước 2 và ba cờ GOC false, không tự thêm chúng sau ký hoặc tự phục hồi dữ liệu. Smoke `head-recovery` chỉ đọc, không bấm đối soát/ký; smoke `pair` cũ đòi trạng thái sẵn sàng ký bước 2 và không phù hợp phiên lỗi hiện tại. [Chi tiết, kiểm thử và giới hạn](../../../docs/shcn/head-signing-recovery-20261216.md). Phần giữ A+B dưới đây là lịch sử đã được owner sửa.

## Thư ký và Trưởng khoa cùng Khoa B — owner 16/12/2026

`seed-faculty-report-test.ps1` v1.0.0 dùng lại tài khoản owned `dev.thukykhoa` và `dev.truongkhoa`, bổ sung scope Khoa B cho Trưởng khoa, giữ scope A và toàn bộ mật khẩu/dữ liệu báo cáo. Guard DEV2022/ctsv_dev/owner/marker/ledger; transaction/applock/audit và ledger riêng chặn takeover hoặc cấp lại quyền đã thu hồi. Lặp seed no-op; 16 nhóm SHCN/Flyway/mật khẩu không đổi.

```powershell
pwsh -NoProfile -File ./tools/dev/shcn/seed-faculty-report-test.ps1 -Action plan
pwsh -NoProfile -File ./tools/dev/shcn/seed-faculty-report-test.ps1 -Action seed
pwsh -NoProfile -File ./tools/dev/shcn/seed-faculty-report-test.ps1 -Action status
pwsh -NoProfile -File ./tools/dev/shcn/seed-faculty-report-test.ps1 -Action smoke
pwsh -NoProfile -File ./tools/dev/shcn/smoke-faculty-report-pair.ps1
```

DEV thật đã kiểm đăng nhập bằng credential local hiện có, tiến độ **1/1**, báo cáo **8 / đợt 68 / DEV-SHCN-KHOA-B** đang **CHO_TRUONG_KHOA_KY**, 3 kiến nghị. Chrome desktop thật xác nhận head có thể chọn vùng/mở xác nhận ký bước 2; không gửi lệnh ký. Chuyên viên không có menu biên bản lớp, direct URL/API/hồ sơ/PDF bị chặn. [URL, tài khoản, bằng chứng và giới hạn](../../../docs/shcn/plans/2026-12-16-specialist-minutes-faculty-seed.md). Mô tả scope head chỉ có A ở bảng Pha 1 dưới đây là lịch sử trước bổ sung này.

## Đủ tài khoản phát hành đợt 68 — owner 14/12/2026

`seed-publish-accounts.ps1` v1.0.0 bổ sung đúng 7 tài khoản cho hồ sơ synthetic S03–S09 còn thiếu trong đợt xem trước đã duyệt ký; S08 làm Lớp trưởng A2, S05 làm Lớp trưởng B. Giữ Lớp trưởng A1 hiện có. Tài khoản cán bộ B `dev.thukykhoa` nhận thêm vai trò GVCN đúng Khoa B, giữ vai trò Thư ký khoa. Không lấy hồ sơ SV thôi học S10 hoặc thay đổi lớp nguồn.

```powershell
pwsh -NoProfile -File ./tools/dev/shcn/seed-publish-accounts.ps1 -Action plan
pwsh -NoProfile -File ./tools/dev/shcn/seed-publish-accounts.ps1 -Action seed
pwsh -NoProfile -File ./tools/dev/shcn/seed-publish-accounts.ps1 -Action smoke
# Chỉ xem tại máy owner, không đưa output mật khẩu vào log/Git:
pwsh -NoProfile -File ./tools/dev/shcn/seed-publish-accounts.ps1 -Action credentials
```

Guard đúng DEV2022/ctsv_dev, owner/marker/V81, ledger nguồn/đợt, lớp theo học kỳ và ownership từng tài khoản. Auth dùng API có ETag; Foundation legacy link/grant dùng transaction/applock/audit như gói Pha 2 hiện có. Ledger theo tài khoản chặn nhận nhầm tài khoản có sẵn, reset mật khẩu hoặc cấp lại quyền đã thu hồi. Credential sinh ngẫu nhiên, lưu DPAPI ngoài Git. Không tự phát hành/trình/ký/migrate.

Đã kiểm HTTPS thật và Chrome desktop: 3/3 lớp đủ điều kiện, 0 SV thiếu tài khoản. [Bàn giao tài khoản, bản sửa lỗi đọc lịch và bằng chứng](../../../docs/shcn/publish-accounts-seed-20261214.md).

## P2-02 — tài khoản người tham gia và ký hai bước

Gói bổ sung `Phase2.Package.ps1`, ba danh tính synthetic và hai email CA TEST chính thức. Migration V81 chỉ đăng ký catalog; không tạo tài khoản. Giữ toàn bộ ledger Pha 1 và quyền đã thu hồi.

Owner ngày 10/12/2026 chọn giữ nguyên `dev.sinhvien` của DEV dùng chung, dùng **`dev.shcn.sinhvien`** cho SHCN. `dev.loptruong` dùng role `shcn_lop_truong`, scope global nhưng lớp được đối chiếu theo hồ sơ SV/học kỳ. `dev.thukykhoa` dùng `shcn_thu_ky_khoa`, scope Khoa B và hồ sơ cán bộ owned còn trống. Bộ năm tài khoản Pha 1 giữ nguyên, tổng tám danh tính SHCN; tài khoản SV dùng chung nằm ngoài bộ này.

Đối với DEV đã có ledger lịch sử và dữ liệu kỳ 2610, dùng lệnh riêng dưới đây. Các lệnh này chỉ kết nối `ctsv_dev`, không seed lại SIS, không nâng/ghi đè ledger nền, không chạy migration hoặc khôi phục grant đã thu hồi:

```powershell
pwsh -NoProfile -File ./tools/dev/shcn/Shcn.Tools.Tests.ps1
pwsh -NoProfile -File ./tools/dev/shcn/dev-shcn.ps1 -Action phase2-plan
# Sau khi owner đã cho áp V81, launcher chạy và kế hoạch không có xung đột:
pwsh -NoProfile -File ./tools/dev/shcn/dev-shcn.ps1 -Action phase2-accounts
```

Lặp `phase2-accounts` kiểm lại username, profile link, issuer, trạng thái và grant; không thêm bản ghi hoặc tự cấp lại quyền. Kết quả tạo tài khoản không rõ sau timeout sẽ dừng để đối chiếu, không nhận tài khoản có sẵn. Source profile đã thuộc IAM khác cũng bị chặn trước thao tác ghi. Chỉ cập nhật `nguoi_dung_id` trên đúng hồ sơ synthetic chưa liên kết; không sửa dữ liệu học vụ/lớp nguồn, mật khẩu hay hồ sơ người dùng hiện có. Chứng cứ chỉ chứa ID/ledger, không token/mật khẩu.

Trên bộ fixture mới đủ Pha 1, lệnh `accounts` cũng gọi phần Pha 2 để hỗ trợ đủ tám danh tính. Các lệnh `seed/upgrade/start` của gói nền vẫn kiểm version/hash chặt; không dùng chúng để sửa ledger cũ của DEV đang có dữ liệu mới. Quy trình launcher DEV hằng ngày vẫn là `./dev.ps1 start`.

Ký một bước giữ API `resolve`/`resolvePreparation` và `test-signer-email`. Ký hai bước dùng `resolveSteps(first, second)` để kiểm cả cặp trước tạo yêu cầu; `resolveStep(1|2, actor)` dùng email CA TEST tương ứng hoặc email thật khi PRODUCTION. Hai email phải khác sau chuẩn hóa. Không STUB runtime, không gọi CA trong task cấu hình này. [Bàn giao và kiểm chứng](../../../docs/shcn/p2-02-20261210.md).

## Seed xếp lịch/xếp phòng kỳ 2610 — owner yêu cầu ngày 10/12/2026

Standalone `seed-scheduling.ps1` **v1.0.0** cung cấp `plan|seed|status`, fixture thuần `Scheduling.Fixture.ps1` và kiểm ngoại tuyến `Scheduling.Fixture.Tests.ps1`. Bổ sung đúng 2 GVCN của bản ký 4/v2, 2 LHP, 14 phòng, 241 lịch nguồn, 3 phiếu/3 chi tiết khóa; guard owner/marker/V78/nguồn/ledger, backup+verify, transaction/applock/audit/hash bảo toàn. Không đổi gói nền, quyền, migration hoặc lịch/đợt của người dùng. Seed lại no-op; dữ liệu/tool đã chỉnh thì dừng, cần version/upgrade riêng.

```powershell
pwsh -NoProfile -File ./tools/dev/shcn/Scheduling.Fixture.Tests.ps1
pwsh -NoProfile -File ./tools/dev/shcn/seed-scheduling.ps1 -Action plan
pwsh -NoProfile -File ./tools/dev/shcn/seed-scheduling.ps1 -Action seed
pwsh -NoProfile -File ./tools/dev/shcn/seed-scheduling.ps1 -Action status
```

Đã seed/đọc lại SQL thật, kiểm 7 nhóm API/Chrome desktop thật với dữ liệu synthetic; chưa gửi lệnh xếp/lưu lịch trong smoke. [Bộ dữ liệu, cách dùng, backup và bằng chứng](../../../docs/shcn/scheduling-seed-20261210.md).

## Seed đối tượng tạo đợt kỳ 2610 — owner yêu cầu ngày 09/12/2026

`seed-round-audiences.ps1` **v1.0.0** chạy riêng ngoài launcher/gói seed cũ. Chuẩn hóa ba lớp owned đã có trong phân công BGH, mười hồ sơ synthetic và hai phân lớp trễ tiến độ đúng kỳ. Guard owner/marker/nguồn/ledger/V78, backup + verify, transaction/audit và hash dữ liệu bảo toàn; không thay bản ký, học vụ, quyền, migration hoặc trigger. Chạy lại dữ liệu không đổi trả `AlreadyApplied`; dữ liệu đã chỉnh thì dừng, không ghi đè. Không chạy `dev-shcn.ps1 upgrade/repair-access` để chữa lỗi nhóm lớp này.

```powershell
pwsh -File ./tools/dev/shcn/seed-round-audiences.ps1 -Action plan
pwsh -File ./tools/dev/shcn/seed-round-audiences.ps1 -Action seed
pwsh -File ./tools/dev/shcn/seed-round-audiences.ps1 -Action status
```

Đã seed và kiểm **HTTPS/Auth/SQL/Chrome desktop thật**: hai khóa, một lớp trễ, chín SV phù hợp, tạo nháp có thể nhập đủ ba đối tượng. [Bộ dữ liệu và bằng chứng](../../../docs/shcn/round-audience-seed-20261209.md). Dữ liệu phòng/TKB/LHP cho CV-05/06/07 chưa thuộc lượt seed đối tượng này.

## Xóa đợt cũ trước V78 — owner cho phép ngày 09/12/2026

`remove-legacy-round.ps1` v1.0.0 là công cụ standalone cho đúng đợt NHAP ID 1 “SHCN ĐỢT 1”, bốn đối tượng và mẫu năm mục đã được owner yêu cầu xóa. Không thuộc seed/start. Plan/status chỉ đọc; apply kiểm target/owner/marker/version/rowversion, backup COPY_ONLY/CHECKSUM + verify, khóa transaction, xóa đúng dữ liệu và audit. Trigger mục biên bản V27 được tạm disable dưới khóa bảng độc quyền và enable lại trong cùng transaction; definition/trạng thái cuối, phân công ID 4, nguồn Khoa và Flyway history phải không đổi. Chạy lại đã áp thì không ghi thêm; dữ liệu khác phải dừng, không đổi guard để xóa tiếp.

```powershell
pwsh -File ./tools/dev/shcn/remove-legacy-round.ps1 -Action plan
pwsh -File ./tools/dev/shcn/remove-legacy-round.ps1 -Action status
# Chỉ khi owner đã giao xóa đúng dữ liệu được plan:
pwsh -File ./tools/dev/shcn/remove-legacy-round.ps1 -Action apply
```

Đã áp theo yêu cầu owner, đọc lại tất cả cấu hình cũ bằng 0; bản phân công ID 4 còn CO_HIEU_LUC. Không chạy migration, seed/reset, cấp quyền hoặc gọi CA. [Backup, audit và phạm vi thực thi](../../../docs/shcn/v78-legacy-cleanup-20261209.md).

## Bảo trì dữ liệu trùng V77 — quyết định giữ ID 4 ngày 09/12/2026

`reconcile-consolidated-keep4.ps1` là công cụ bảo trì riêng cho quyết định owner trên checkout này, không thuộc seed/start tự động. Nó giữ ID 4 chờ BGH, trả lại đúng ID 2/5 có review/audit `dev_maintenance`; kiểm ownership/fixture/rowversion/quyền hiện có và backup COPY_ONLY/CHECKSUM + verify trước ghi. Không xóa lịch sử, cấp quyền, sửa Flyway hoặc chạy migration. Các ID/năm/trạng thái khác phải được xem xét riêng, không đổi guard để chạy trên dữ liệu khác.

```powershell
pwsh -File .\tools\dev\shcn\reconcile-consolidated-keep4.ps1 plan
pwsh -File .\tools\dev\shcn\reconcile-consolidated-keep4.ps1 status
# apply chỉ khi owner đã giao xử lý đúng bộ 2/4/5; lượt này đã áp dụng thành công.
```

[Kết quả, backup và bằng chứng](../../../docs/shcn/dev-v77-keep4-20261209.md). Chạy lại ở cùng trạng thái không ghi thêm; dữ liệu đã chuyển bước khiến guard dừng, không tự khôi phục trạng thái cũ.

Gói này nằm trong repo **CTSV**, không cần thư mục PBL6 của người viết. Dùng để tái tạo dữ liệu SYNTHETIC DEV cho đủ 5 vai trò SHCN Pha 1. Schema đi qua Flyway; seed DEV chạy riêng và có version/checksum, không phải migration production. `SHCN-P0-02` dùng **`V70__shcn_phase1_rbac_catalog.sql`**, `SHCN-TK-01` dùng **`V71__shcn_faculty_assignment_v2.sql`** theo yêu cầu owner; không tạo placeholder V69.

## Chuẩn bị máy thành viên

- Windows, PowerShell 7, Java 21, SQL Server DEV2022 theo runbook chung.
- Checkout CTSV có backend SHCN; chạy setup CTSV và SIS theo [runbook](../../../docs/shared/team-handover-p00-p04/README.md). `ctsv_dev` phải được owner áp riêng V68, V70 RBAC và V71, `sis_dev` có schema Đào tạo. Tool không migrate; không gọi setup lặp để reset dữ liệu đã làm.
- DEV Auth hoạt động, tài khoản `dev.admin` và cấu hình mật khẩu local được setup tạo; alias profile nguồn `SIS_MOCK` đã có. Không chép credentials/keys hoặc UUID/ID từ máy người khác.
- Nguồn SIS đang hoạt động có mã `DEV-SIS-SYNC`, được tạo bởi workflow SIS DEV chung. Tool không tự tạo nguồn thay thế hay đoán ID.
- Hai DB thuộc user SQL hiện tại, compat160/collation Vietnamese_100_CI_AS_SC. Tool từ chối DB sai đích; không dùng trên production.

## Chạy từ root repo CTSV

```powershell
pwsh -File .\tools\dev\shcn\dev-shcn.ps1 check-package
pwsh -File .\tools\dev\shcn\Shcn.Tools.Tests.ps1
pwsh -File .\tools\dev\shcn\dev-shcn.ps1 seed

# Khi cần build/start backend với setting SHCN:
.\dev.ps1 stop
.\dev.ps1 build
pwsh -File .\tools\dev\shcn\dev-shcn.ps1 start

pwsh -File .\tools\dev\shcn\dev-shcn.ps1 accounts
pwsh -File .\tools\dev\shcn\dev-shcn.ps1 smoke

# Chỉ dùng khi tài khoản DEV vẫn tồn tại nhưng quyền/phạm vi SHCN bị mất hoặc bị reset.
# Không migrate, không seed; khôi phục role nghiệp vụ và phạm vi khoa đã sở hữu.
pwsh -File .\tools\dev\shcn\dev-shcn.ps1 repair-access
pwsh -File .\tools\dev\shcn\dev-shcn.ps1 status
```

Script tự tìm root từ vị trí trong repo; nếu chạy bản được sao chép ra ngoài có thể truyền `-ProjectRoot <đường-dẫn-checkout-ctsv>`. Không yêu cầu ổ G hoặc username của người viết. Các bước seed/accounts/smoke không tự build/start; start không tự seed/migrate. Backend đang chạy bản/cấu hình khác cần stop/build/start như trên.

## Kết quả mẫu và quyền

### Seed trực tiếp tài khoản Phó phòng / Phó Hiệu trưởng — owner 03/12/2026

Owner yêu cầu rõ tạo hai tài khoản trực tiếp DB và bàn giao mật khẩu. Gói riêng `seed-leader-accounts.ps1` v1.0.0 chỉ dùng đúng `DEV2022/ctsv_dev` thuộc owner, marker `ctsv_dev_owner`, migration Auth V6/SHCN V70/V71 đã có; không migrate hoặc sửa catalog quyền. Đây là ngoại lệ trực tiếp theo yêu cầu owner, không đổi cách provisioning của gói seed nền.

```powershell
pwsh -File .\tools\dev\shcn\seed-leader-accounts.ps1 -Action plan
pwsh -File .\tools\dev\shcn\seed-leader-accounts.ps1 -Action seed
pwsh -File .\tools\dev\shcn\seed-leader-accounts.ps1 -Action status
pwsh -File .\tools\dev\shcn\seed-leader-accounts.ps1 -Action smoke
# Bàn giao tại máy owner; không chuyển output sau đây vào log hoặc Git:
pwsh -File .\tools\dev\shcn\seed-leader-accounts.ps1 -Action credentials
```

Tạo `dev.phophong` (`shcn_pho_phong`) và `dev.bgh` (`shcn_pho_hieu_truong`), mỗi account có `CTSV_USER`, Foundation identity đã xác minh và scope SHCN toàn trường (`don_vi_id IS NULL`). Không tạo dữ liệu SIS/profile cán bộ nguồn giả hoặc gán quyền Admin/Chuyên viên. Mật khẩu riêng được sinh ngẫu nhiên, hash bằng chính `AuthCredentials` Argon2id hiện có qua helper DEV `tools/dev/java/pbl6/ctsv/auth/ShcnLeaderPassword.java`; plaintext chỉ trong bộ nhớ và lần bàn giao owner yêu cầu. Credential store DPAPI `<dev-home>/shcn-leader-accounts.dpapi.json` không nằm trong Git. SQL transaction/app lock, audit Auth + Shared Audit và extended property `shcn_dev_leader_accounts_v1` giữ account/user/scope IDs để kiểm ownership. Chạy seed lại không đổi mật khẩu hoặc tự cấp lại quyền bị thu hồi; có tài khoản trùng ngoài ledger thì dừng, không takeover/reset.

Lượt local 03/12: trước seed cả hai tên chưa tồn tại. Tạo user local 7/8, scope 7/8, chạy seed lại giữ nguyên IDs. Smoke HTTPS thật: hai login `200`, đọc tổng hợp `200`; Phó phòng `read/confirm=true`, Phó Hiệu trưởng `read/sign=true`, cả hai `prepare/submit=false`, Phó phòng `sign=false`, BGH `confirm=false`. Không gửi/duyệt/trả lại/ký bản tổng hợp. Đây là kiểm truy cập account, không thay smoke UI toàn trình BGH-02.

### Mô phỏng các Khoa đã gửi phân công để xem CV-02

Owner đã yêu cầu dữ liệu mô phỏng cho màn hình tổng hợp. Gói độc lập `seed-consolidated-coverage.ps1` kiểm đúng `ctsv_dev`/`DEV2022`, owner, compat/collation, nguồn `DEV-SIS-SYNC`, V68/V70/V71 và ledger catalog SHCN trước khi ghi. Nó chỉ tạo bản phân công còn thiếu cho các Khoa thuộc ledger hiện có, dùng cán bộ synthetic đúng Khoa, gắn nguồn còn thiếu vào tổng hợp `NHAP`, ghi audit và marker `shcn_dev_full_coverage_<năm_học>_v1`. Không migrate, sửa schema/quyền hoặc thay thế bản khoa đã gửi. Nếu cần sửa một nháp/bản gửi đang có để đạt độ phủ, công cụ dừng.

```powershell
pwsh -File .\tools\dev\shcn\seed-consolidated-coverage.ps1 -Action plan
pwsh -File .\tools\dev\shcn\seed-consolidated-coverage.ps1 -Action seed
pwsh -File .\tools\dev\shcn\seed-consolidated-coverage.ps1 -Action status
```

Lượt 03/12/2026 tạo nguồn Khoa B phiên bản 1 (ID local 16), gắn vào tổng hợp năm `2026-2027` (ID local 1). Nguồn Khoa A ID 14 và nháp Khoa A ID 15 được giữ nguyên. Chạy seed lần hai: 0 bản mới, 0 liên kết mới. Đây là fixture, không phải bằng chứng Trưởng khoa thực sự thao tác gửi qua API.

Theo lựa chọn tiếp theo của owner, UI chỉ hiện lớp có Khoa quản lý: 2/2 Khoa, 3/3 lớp. Năm lớp `DEV-CV03-*` chưa có Khoa được giữ nguyên, không sửa Foundation hoặc nhận quyền sở hữu ngoài ledger. Backend vẫn kiểm toàn bộ nguồn 8 lớp; không biến số liệu hiển thị 3/3 thành quyền trình khi backend còn chặn. `status` báo riêng tổng lớp, số lớp có/chưa có Khoa và đối chiếu học kỳ bản tổng hợp với `dbo.hoc_ky`.

**Quyết định mới ngày 03/12/2026:** owner yêu cầu xóa đúng năm lớp chưa có Khoa khỏi DB DEV. Công cụ bảo trì riêng `remove-orphan-classes.ps1` v1.0.0 có `-Action plan` (mặc định) và `-Action delete`; kiểm đúng checkout/DB/instance/owner/source, ID và mã synthetic đã review. Đây là ngoại lệ được owner giao trực tiếp, không thay đổi phạm vi của gói seed nền. Công cụ dành riêng fixture local đã đối chiếu, không đoán lại ID trên máy khác. Không migrate hoặc tắt FK/trigger; sai dữ liệu thì dừng. Trước khi xóa, lưu CLIXML trong `target`, chạy transaction và ghi audit. Chạy lại sau khi đã xóa trả `Already absent`.

Đã xóa `DEV-CV03-L2020`, `DEV-CV03-L2023`, `DEV-CV03-L2024`, `DEV-CV03-L2025`, `DEV-CV03-RL01` (ID local 2–6). Giữ đủ 10 sinh viên synthetic; gỡ 10 liên kết lớp hiện tại, 10 mã lớp trong projection cổng SV và xóa 2 phân lớp rèn luyện synthetic phụ thuộc. Fixture phân nhóm CV-03 cũ vì vậy không còn nguyên trạng; không tự seed phục hồi các lớp đã được owner yêu cầu xóa. SQL đọc lại: không còn lớp thiếu Khoa của nguồn, hai Khoa có 3/3 lớp được phân công, nháp Khoa A ID 15 vẫn tồn tại. Bản tổng hợp hiện có ID 2 (phiên bản 1, NHAP, hai nguồn); ID 1 không còn tồn tại.

Kiểm tra browser sau xóa chưa hoàn tất: lượt đầu gặp HTTP 404 ở ID 1; đã đối chiếu SQL xác định ID 2, nhưng lệnh chạy lại Chrome bị từ chối cấp quyền. Không kết luận nút trình/cảnh báo trên browser đã được xác minh. Harness `frontend/e2e/shcn-consolidated-preview-dev.mjs` hiện kiểm dữ liệu sau xóa và nhận `SHCN_CONSOLIDATED_ID` (máy này là `2`); các report PASS trước xóa vẫn là bằng chứng lịch sử riêng.

| Account | Role nghiệp vụ | Scope | Quyền của slice hiện tại |
| --- | --- | --- | --- |
| dev.giangvien | shcn_giang_vien | DEV-SHCN-KHOA-A | Vào CTSV, không lập phân công khoa. |
| dev.truongkhoa | shcn_truong_khoa | DEV-SHCN-KHOA-A | Read/prepare/submit phân công khoa A; không còn quyền ký cấp Khoa, không truy cập Khoa B. |
| dev.chuyenvien | shcn_chuyen_vien | Toàn trường (`don_vi_id IS NULL`) | Chuẩn bị/trình tổng hợp, quản lý đợt và xếp lịch; không confirm/sign. |
| dev.phophong | shcn_pho_phong | Toàn trường (`don_vi_id IS NULL`) | Read/confirm tổng hợp; chỉ đọc đợt/lịch, không prepare đợt. |
| dev.bgh | shcn_pho_hieu_truong | Toàn trường (`don_vi_id IS NULL`) | Read/sign tổng hợp; không prepare/confirm/schedule. |

Account mới dùng mật khẩu **dev.admin local trên máy đang setup**; không có password cố định trong gói này. Account đã có không bị reset. Seed giữ 2 Khoa/2 chương trình/3 lớp/3 cán bộ cũ; Pha 1 thêm 3 cán bộ cho account toàn trường, 1 khóa học, học kỳ synthetic `9901` năm `2098-2099`, 2 lớp rèn luyện và 4 SV. Các lớp thường/rèn luyện đều có `khoa_quan_ly_id` và `khoa_hoc_id`. Hai SV thường có học vụ đúng kỳ; hai SV trễ tiến độ chỉ có `phan_lop_ren_luyen` đúng kỳ, độc lập học vụ theo R5. Chỉ bổ sung liên kết thiếu của lớp thuộc ledger SHCN; nếu dữ liệu đã bị sửa thì dừng. Không đụng lớp `DEV-CV03-*` hoặc dữ liệu ngoài ledger. Nháp minh họa vẫn tạo qua API; ID/UUID sinh riêng trên từng máy.

Ba account toàn trường có ledger từng account: lưu intent trước Auth POST, kiểm profile/UUID, scope và lần thử grant. Kết quả HTTP không rõ hoặc quyền bị thu hồi thì dừng, không tự cấp lại. Username có sẵn ngoài ledger bị từ chối, kể cả `dev.chuyenvien` đã tạo bởi bộ provisioning khác; cần owner đối chiếu/reconcile riêng, không tự nhận quyền sở hữu. `accounts` không gọi `repair-access`; thao tác repair cũ chỉ áp dụng hai account cấp Khoa khi owner chủ động chạy. Bảng quyền trên là catalog Pha 1; API tổng hợp/ký BGH/xếp lịch được triển khai ở các task sau, không suy rằng provisioning đã tạo các API đó.

Auth business role `shcn_truong_khoa` / `shcn_giang_vien` được gán qua API Auth có audit và thu hồi token cũ. Role Foundation cùng mã lưu scope khoa. Hai role catalogue có PK độc lập, nối bằng mã canonical chính xác. Tài khoản mới có thêm CTSV_USER để vào hệ thống. Sau lần nâng cấp/gán role đầu tiên phải đăng nhập lại.

`HoSoCanBo.MaHS → staff_code → can_bo.ma_cb` đã chốt. Staff API/P15 vẫn chưa hoạt động: fixture mapping rõ ràng không phải bằng chứng pipeline tự đồng bộ cán bộ đã triển khai. UI SHCN chưa nằm trong gói này; kiểm bằng backend API.

## Role–permission từ DB

- Auth có `dbo.VaiTro`, `dbo.ChucNang`, `dbo.VaiTro_ChucNang`, `dbo.TaiKhoan_VaiTro`; có ánh xạ role→permission và được Auth sử dụng.
- Foundation có `dbo.vai_tro` và `dbo.phan_quyen_nguoi_dung`: gán business role theo user/khoa/phân hệ/hiệu lực. `vai_tro` có dấu gạch dưới là bảng khác với Auth `VaiTro`.
- **SHCN đọc read/prepare từ VaiTro_ChucNang → ChucNang**, đồng thời kiểm role Auth được gán cho đúng tài khoản và Foundation scope mang đúng mã role ấy. Không ghép permission của role A với scope role B.
- V15 seed hai permission chính thức, mặc định Trưởng khoa có cả hai; giảng viên không có quyền phân công khoa. V15 không chứa account/password hoặc scope DEV, không tạo bảng/cột mới.
- `prepare` bao gồm read. Bỏ permission/đổi trạng thái permission/role trong DB có hiệu lực ở request tiếp theo, không cần sửa cấu hình/restart. Cấp/thu hồi role qua Auth API thu hồi token cũ theo cơ chế chung.
- `shcn.policy.json` chỉ còn setting nguồn/mapping/công tác DEV, không cấp quyền. Các role-list cũ bị loại khỏi nguồn quyết định permission. UI quản trị permission SHCN chưa được xây trong gói này.

Chạy [RBAC_INSPECT.sql](RBAC_INSPECT.sql) để xem các bảng quyền và metadata version trên DB local, chỉ đọc.

## Version, checksum và cách chia sẻ

`seed-manifest.json` có package ID `ctsv.shcn.dev`, version `1.2.0`, mã fixture và SHA-256 các file seed/chính sách/import. Hash chuẩn hóa LF/CRLF để clone Git trên Windows không làm sai checksum. Tool kiểm checksum trước khi đọc cấu hình DEV hoặc kết nối SQL. Mẫu `shcn.settings.json` có `ctsv.shcn.signing.mode=TEST`, `enabled=false`; chỉ hỗ trợ CA DUT thật TEST/PRODUCTION, không có STUB và không bật ký tự động.

Sau seed thành công, **cả sis_dev và ctsv_dev** có extended property `shcn_dev_seed_package_v1`, ghi package ID/version/manifest hash/source code. Không thêm bảng hoặc sửa Flyway history cho seed. Các ledger `shcn_dev_catalog_v1`, `shcn_dev_identities_v1`, `shcn_dev_draft_v1` giữ ID được tạo trên đúng máy. Có thể nhận fixture legacy v1 chưa có package metadata sau khi kiểm ownership. Seed lại không nhân bản hay khôi phục quyền/nháp mà người dùng đã thay đổi.

File source/manifest/README này cần được nhóm review và **commit vào repo CTSV** qua quy trình của nhóm. Không commit dev-home, password/token/key, JSON kết quả local hoặc DB dump. Gói được chuẩn bị trong working tree; công cụ không tự commit/push thay người dùng. Thành viên khác chỉ nhận được sau khi nhóm chia sẻ branch/commit.

Kết quả local nằm tại `<dev-home>/shcn/evidence/`, setting không secret tại `<dev-home>/shcn.settings.json`. `status` trả version/checksum và ID local; kết quả smoke không chứa token/password.

## Nâng cấp bộ 1.0.0 hiện có

Chỉ nhận 1.0.0 có manifest hash `3F86E56BDCE0F0A398C5E5A3A4FFE7F6B5208F707DC9C3A1488B63F38A584649` hoặc 1.1.0 có hash `58B0CE0E8584A73E35123A7FAC40D2BDEB0D923F71CA59B48EB0B50AF528F623`. Không dùng seed thường để nâng cấp ngầm. `upgrade` chuẩn bị thêm fixture Pha 1 và ghi version 1.2.0; chạy `accounts` riêng để tạo ba account toàn trường. Các lệnh migrate dưới đây chỉ dùng khi owner cho phép nâng DB; không thuộc lượt tạo file migration.

```powershell
.\dev.ps1 stop
.\dev.ps1 build
.\dev.ps1 migrate
pwsh -File .\tools\dev\shcn\dev-shcn.ps1 start -UpgradeBootstrap
pwsh -File .\tools\dev\shcn\dev-shcn.ps1 upgrade
pwsh -File .\tools\dev\shcn\dev-shcn.ps1 smoke
pwsh -File .\tools\dev\shcn\dev-shcn.ps1 status
```

`-UpgradeBootstrap` chỉ cho khởi động với metadata parent đã được chấp nhận và V70 đã áp dụng; chưa nâng version/gán role. `upgrade` kiểm ownership/profile/scope hai account cũ, chuẩn bị fixture Pha 1 rồi ghi version 1.2.0 trên cả DB. Không đổi password, ID, scope hoặc nháp. Nếu bị dừng giữa hai DB, chạy lại upgrade hỗ trợ resume trạng thái parent/current hợp lệ. Quyền/role đã bị quản trị cố ý thu hồi sau provisioning không bị seed thường khôi phục. Sau upgrade chạy `accounts` riêng để bổ sung ba vai trò toàn trường.

## Import lớp học phần — SHCN-P0-02

`Import-ShcnLopHocPhan.ps1` chạy riêng, không nối vào `start`/`seed` và không tự migrate. CSV không có header; parser `TextFieldParser` đọc UTF-8, dấu phẩy/xuống dòng trong ngoặc kép, giữ bản có ID nguồn lớn nhất và tách mã kỳ từ vị trí 8–11 của mã lớp học phần. Mã lớp quá 128 ký tự, MaGV quá 32 ký tự, tên quá 300 ký tự hoặc dữ liệu sai định dạng được cảnh báo/bỏ qua. MaGV rỗng mặc định dừng để chờ owner quyết định; chỉ dùng `-EmptyTeacherPolicy Skip` hoặc `AllowNull` khi đã chốt chính sách.

```powershell
# Chỉ đọc fixture synthetic, không kết nối DB:
pwsh -File .\tools\dev\shcn\Import-ShcnLopHocPhan.ps1 -CsvPath <fixture.csv> -Semesters 2610,2620 -Preview
pwsh -File .\tools\dev\shcn\Shcn.Tools.Tests.ps1

# Chỉ khi owner đã chuẩn bị và cho phép dùng DB test riêng:
pwsh -File .\tools\dev\shcn\Import-ShcnLopHocPhan.Tests.ps1 -SqlIntegration -DatabaseName <ctsv_shcn_rbac_test_suffix> -SqlPort <port>
```

Import kiểm đúng DEV2022/owner/compat 160/collation, `ctsv_dev_owner=ctsv-local-dev-v1` cho DEV hoặc `shcn_phase1_owner=SHCN-P0-02` cho DB test, và bảng V68 phải tồn tại. Bulk copy vào staging tạm, `MERGE` dưới khóa transaction; dữ liệu không đổi thì không UPDATE/ngày cập nhật không bị xoay. Không xóa dữ liệu đích. Bộ SQL import test chỉ chấp nhận DB test, kiểm insert → no-op → update và dọn đúng mã synthetic vừa tạo.

`ShcnPhase1RbacIT` dùng hai biến `SHCN_PHASE1_RBAC_FRESH_DATABASE`/`SHCN_PHASE1_RBAC_UPGRADE_DATABASE`, đều phải là `ctsv_shcn_rbac_test_<suffix>` có marker `shcn_phase1_owner=SHCN-P0-02`, owner Windows hiện hành, DEV2022, compat 160 và collation trên. Fresh trống; upgrade trống hoặc đúng V68. Khi được phép chạy migration test, dùng Failsafe `test-compile failsafe:integration-test failsafe:verify "-Dit.test=ShcnPhase1RbacIT" "-Dshcn.test.enabled=true"` cùng `P00_SQL_PORT`. Test kiểm fresh V1→V70/upgrade V68→V70, ma trận role–permission, audit, chạy lặp, không đổi schema/tài khoản/Standby AuthZ; không tạo/clean/reset DB.

Theo yêu cầu owner của lượt này, chỉ tạo file V70; **không chạy migration, provisioning Auth/seed DEV hoặc nạp file thật `tmLopHP.csv`**. Kiểm PowerShell ngoại tuyến không thay được kiểm SQL/Auth/DEV thật.

Kiểm chứng 02/12/2026: PowerShell 7.7.0 `Shcn.Tools.Tests.ps1` đạt 42 kiểm package/ledger và 19 kiểm CSV synthetic, không gọi SQL/Auth; Java 21.0.8/Maven 3.9.16, cwd CTSV, `mvn.cmd -o test "-Dtest=pbl6.ctsv.shcn.**.*Test"` đạt 230 test, 0 fail/error/skip. `ShcnPhase1RbacIT` biên dịch thành công; V70 và SQL nhúng qua `TSql160Parser` với 0 lỗi cú pháp. Log unit tại `target/shcn-p0-02-unit.log`, XML tại `target/surefire-reports`. SQL integration RBAC/import, Auth provisioning và DEV smoke: **NOT VERIFIED**, không đánh dấu DoD kiểm DB đã đạt.

## SHCN-TK-01 — công cụ tương thích V71, package 1.3.0

Backend cấp Khoa v2 nhận create `{maKhoa, namHoc, maDanhSachTruoc, lyDoDieuChinh}`, save `{expectedVersion, lyDoDieuChinh, cacPhanCong}` và submit `{expectedVersion}`. Server cấp phiên bản/ngày hiệu lực. `dev-shcn.ps1` đã dùng năm học synthetic có trong `phase1.academicYear` thay chuỗi tự nhập và bỏ các field cũ. Không tự gửi/chốt bản nháp của người dùng. Frontend đổi theo task `SHCN-TK-02` riêng.

Gói nền 1.3.0 yêu cầu V71 đã áp dụng; checksum mới kèm parent 1.2.0 chính xác. Lệnh thường dừng nếu metadata DB còn version cũ. Chỉ lệnh `upgrade` tường minh đã có mới chấp nhận parent; giữ dữ liệu, quyền đã thu hồi, scope và password. Các mô tả 1.2.0/V70 ở trên là lịch sử SHCN-P0-02. Standalone inheritance fixture nâng 1.1.0, tạo nguồn gửi với ngày bắt đầu bằng ngày gửi và khoảng mở; ledger 1.0.0 cũ sẽ bị từ chối để owner rà soát, không tự sửa dữ liệu.

Lượt TK-01 chỉ sửa công cụ và chạy test offline; không gọi SQL/Auth/DEV seed/upgrade/smoke, không chạy migration. Kiểm `Shcn.Tools.Tests.ps1`: 44 kiểm package/ledger và 19 kiểm import synthetic PASS (SQL integration tắt). V71 qua `TSql160Parser` không lỗi; kiểm SQL Server/Flyway/Hibernate/HTTPS thật còn **NOT VERIFIED**.

## SHCN-TK-01 — bỏ phụ thuộc cờ giảng viên, package 1.4.0

Theo xác nhận owner, giữ cột `dbo.can_bo.la_giang_vien` trong DB. Runtime SHCN xác định giảng viên bằng mã `ma_cb`, nguồn và quá trình công tác có hiệu lực; seed `dev-shcn.ps1`, `Phase1.Package.ps1` và fixture HTTP không đọc hoặc ghi cột này. Không thêm/sửa/chạy migration cho thay đổi này.

Gói 1.4.0 cập nhật checksum cho hai seed và nhận parent 1.3.0 theo manifest hash chính xác qua `upgrade` tường minh. Lệnh thông thường tiếp tục từ chối metadata cũ; không tự thay đổi dữ liệu/cấp lại quyền. Các mục 1.2.0/1.3.0 phía trên là lịch sử. Chưa chạy seed/upgrade/SQL hoặc HTTPS thật trong lượt sửa này.

Kiểm chứng offline, cwd CTSV: `mvn.cmd -o test "-Dtest=JdbcPhanCongKhoaFoundationTest,PhanCongKhoaServiceTest"` đạt 19 ca, 0 fail/error/skip; toàn bộ test source và fixture HTTP biên dịch được. Adapter test dùng mock JDBC/ResultSet chỉ có các cột projection đã duyệt, kiểm giảng viên có công tác hiệu lực chọn được và mã không duy nhất vẫn bị chặn. Log `target/shcn-no-lecturer-flag.log`, XML trong `target/surefire-reports`. `pwsh -NoProfile -File tools/dev/shcn/Shcn.Tools.Tests.ps1` đạt 48 kiểm package/upgrade/seed và 19 kiểm CSV synthetic; SQL integration tắt. Rà source không còn phụ thuộc thực thi vào cột này trong runtime, hai seed và fixture SHCN; chỉ còn tên cột trong tài liệu và assertion chống tái sử dụng.

## Khi có thay đổi seed tiếp theo (quy trình)

Không sửa nội dung phiên bản đã chia sẻ rồi giữ nguyên version. Tạo version mới, changelog, checksum và lệnh upgrade có guard/no-overwrite rõ ràng. Tool **dừng khi metadata DB khác version/hash**, ngoại trừ action upgrade tường minh cho parent đã liệt kê; không clean/reset. Không chạy DELETE/reset để né lỗi version.

Bằng chứng DEV của các phiên bản trước chỉ là lịch sử. Bản 1.2.0 hiện có kiểm ngoại tuyến như trên; setup/chạy trên DEV hoặc máy thành viên phải ghi kết quả riêng, không suy PASS từ package checks.

## Mẫu kế thừa phân công năm trước — 21/11/2026

Chạy riêng sau khi catalog/tài khoản DEV đã có, không chạy lại setup hoặc migration:

```powershell
pwsh -File .\tools\dev\shcn\seed-inheritance.ps1 plan
pwsh -File .\tools\dev\shcn\seed-inheritance.ps1 seed
pwsh -File .\tools\dev\shcn\seed-inheritance.ps1 status
```

Gói fixture bổ sung `ctsv.shcn.dev.inheritance` v1.1.0 tạo nguồn năm **2025-2026**, khoa **DEV-SHCN-KHOA-A**, 2 lớp A1/A2 cùng GV mẫu đã có. Trạng thái **Đã gửi chuyên viên** là mô phỏng, không có ký số thật; lý do/ghi chú và audit chỉ rõ DEV seed. Không sửa nháp sẵn có, không sửa schema/Foundation/SIS/Auth, không seed khi start. Ledger `shcn_dev_inheritance_v1` lưu ID local; chạy lại không nhân đôi hoặc khôi phục dữ liệu người dùng đã đổi.

Sau khi frontend `SHCN-TK-02` đã đồng bộ contract, đăng nhập `dev.truongkhoa`, chọn năm học chuẩn có trong `GET /api/shcn/khoa/nam-hoc`, tìm lịch sử **2025-2026** rồi chọn bản nguồn có 2 lớp. Lý do là tùy chọn; server cấp ngày hiệu lực và phiên bản. Bản mới là NHAP và sao chép hai dòng; bản nguồn giữ chỉ đọc. Mẫu Pha 1 còn có lớp rèn luyện nên phải phân công thêm lớp đó trước khi chốt gửi.

Công cụ standalone kiểm checksum gói nền 1.4.0 trước khi dùng và kiểm đúng database `ctsv_dev`, instance `DEV2022`, owner, compat/collation và V14/V15/V71 đã áp dụng. Nó không thay manifest của gói nền. Chia sẻ file `seed-inheritance.ps1` cùng README qua Git theo quy trình nhóm; không chia sẻ dev-home/credentials. Chưa tự commit/push.


## Chuyên viên quản lý đợt — DEV package v1

Owner đã giao cấp quyền cho account `dev.chuyenvien`. Công cụ riêng `seed-specialist-access.ps1` sử dụng role và permission chính thức từ V18; không sửa gói seed khoa hoặc chạy migration.

```powershell
pwsh -File .\tools\dev\shcn\seed-specialist-access.ps1 status
pwsh -File .\tools\dev\shcn\seed-specialist-access.ps1 grant
pwsh -File .\tools\dev\shcn\seed-specialist-access.ps1 smoke
```

Chạy `grant` khi owner giao provisioning; chạy lại không nhân đôi quyền. Không tự khôi phục scope/role đã bị admin thu hồi sau provisioning. Role Auth được gán qua API có If-Match/audit/token revocation, scope SHCN toàn cục được ghi có audit và guard đúng DEV. Không gán quyền MGHP thay SHCN, không tạo account/password hoặc nới quyền backend. Credential giữ DPAPI cục bộ, không nằm trong source/evidence.

Sau cấp quyền, đăng xuất/đăng nhập lại; vào **Sinh hoạt chủ nhiệm → Quản lý đợt SHCN**. `smoke` đăng nhập một lần để kiểm API thật, không tạo đợt. Không lặp nhiều lần login: backend giới hạn5lần/15phút theo account/IP. Chi tiết dữ liệu/hạn chế và bằng chứng ở `docs/shcn/dev-readiness.md`; học kỳ rỗng phải được báo là thiếu reference, không coi tạo đợt đã nghiệm thu đầy đủ.
## Đợt chưa ký để thử ghép Phụ lục — 12/12/2026

`seed-notice-preview.ps1 -Action plan|seed|status` là công cụ riêng, không chạy cùng launcher/start và không thuộc provisioning tài khoản. Mặc định chỉ lập kế hoạch. Chỉ dùng `seed` khi owner yêu cầu; kiểm đúng DEV, backup/verify, tạo nháp và xếp lịch qua API, ghi ledger/audit; không thay dữ liệu ký cũ, upload/trình/ký hoặc cấp quyền. Chạy lại giữ ID cũ và không reset dữ liệu đã được sử dụng. [Dữ liệu đã tạo và PDF để thử](../../../docs/shcn/notice-preview-seed-20261212.md).

## GVCN đã ký để thử báo cáo Khoa — 15/12/2026

`complete-faculty-report-fixture.ps1` v1.0.0 hoàn tất đúng bước GVCN của biên bản synthetic lớp B trong đợt đã có. Mặc định `plan` chỉ đọc. `complete` dùng API ký hiện hành, chỉ nhận hồ sơ TEST đã có chữ ký Lớp trưởng; không cập nhật trạng thái bằng SQL, cấp quyền, chạy migration hoặc tạo báo cáo Khoa. Guard đúng checkout/DEV2022/ctsv_dev, owner/marker, lớp/khoa/GVCN đã chốt; ghi intent trước POST để ngăn phát lại sau timeout. Khi đã hoàn tất, chạy lại chỉ đọc trạng thái. Đối soát dùng consent đã có, không gửi lệnh ký mới.

```powershell
pwsh -File .\tools\dev\shcn\complete-faculty-report-fixture.ps1 -Action plan -RoundId 68
pwsh -File .\tools\dev\shcn\complete-faculty-report-fixture.ps1 -Action complete -RoundId 68
pwsh -File .\tools\dev\shcn\complete-faculty-report-fixture.ps1 -Action status -RoundId 68 -VerifyPdf
```

Đã chạy theo yêu cầu owner: biên bản **12**, lịch **48**, đợt **68**, `DEV-SHCN-LOP-B` / `DEV-SHCN-KHOA-B` hiện **HOAN_TAT**, cả hai bước ký **completed**, PDF cuối **32** ready; tiến độ **1/1**, đủ điều kiện lập báo cáo. Account `dev.thukykhoa` giữ các role/scope hiện có. Vào `/shcn/bao-cao-khoa`, chọn **DEV - Chưa ký - Xem giao diện ghép Phụ lục - 12/12/2026**, rồi tự khởi tạo báo cáo. [Bằng chứng và giới hạn](../../../docs/shcn/faculty-report-fixture-20261215.md).
