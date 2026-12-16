# Dữ liệu thử báo cáo Khoa — 15/12/2026

Nguồn: owner yêu cầu chuẩn bị biên bản đã được GVCN ký cho Thư ký Khoa test báo cáo; sau khi xác định lỗi scope, owner xác nhận build/khởi động lại DEV và ký bước 2 TEST. Không mở rộng phạm vi cấp quyền hoặc migration.

## Dữ liệu dùng trên DEV

- FE `https://127.0.0.1:5173/shcn/bao-cao-khoa`, BE `https://127.0.0.1:8443`, SQL `DEV2022/ctsv_dev`.
- Account `dev.thukykhoa`, cán bộ `DEV-SHCN-GV-B`, user 49. Giữ nguyên role Thư ký Khoa và GVCN, scope `DEV-SHCN-KHOA-B`.
- Đợt **68**: **DEV - Chưa ký - Xem giao diện ghép Phụ lục - 12/12/2026**. Tên đợt vẫn giữ nguyên; biên bản đã hoàn tất theo yêu cầu mới.
- Lớp `DEV-SHCN-LOP-B`, lịch 48, biên bản **12**: **HOAN_TAT**, signing **completed**, hai bước **completed**.
- PDF bước 1 **31** giữ nguyên SHA-256 `5ebfaffd4a005b7039e31d516e0e48c98a9b49f92f005c0c334fef621e53519d`.
- PDF cuối **32**, ready, SHA-256 `acd33675635317447bb8ea05b9c0482095272bb97e630abffe2e5d170edaf77f`.
- API tiến độ đọc lại **1/1 lớp**, `duDieuKienLapBaoCao=true`. Công cụ không tạo báo cáo Khoa; owner tự thử nút khởi tạo.

## Sửa lỗi chặn chữ ký

Trước sửa, backend trả `choPhepKyGvcn=false` dù account có capability, scope khoa và đúng user đã chốt ở bước 2. `BienBanSigningAccess` dùng resolver scope chỉ dành cho Thư ký/Trưởng khoa, nên bỏ sót role GVCN có scope khoa.

Nhánh ký GVCN nay kiểm riêng grant `shcn_giang_vien` + `shcn.bienBanLop.signGvcn` trên đúng account/user/issuer, nguồn SIS, khoa, thời hạn và phạm vi con được phép. Vẫn bắt buộc đúng GVCN đã chốt trong lịch. Giữ nguyên scope xem toàn khoa của Thư ký/Trưởng khoa, kiểm user đã chốt, CAS/hash và luồng ký hai bước. Không đổi contract/schema/permission catalog hoặc cấp thêm grant.

## Kiểm chứng

Từ cwd `ctsv`, Maven cache 3.9.16, Java 21:

```text
mvn.cmd -o -Dmaven.repo.local=<existing .m2/repository> test -Dtest=BienBanSigning*Test,BienBanTeacherSigningScopeTest,ShcnBienBanFileReadPolicyTest,BienBanLopServiceTest,XemLichRepositoryTest
```

**116 test PASS, 0 fail/error/skip**, unit/service/MockMvc/PDF, không phải SQL IT. Hai ca mới tái hiện lỗi đỏ trước sửa (tổng 27 ca service, 2 fail), rồi xanh sau sửa. Các ca gồm GVCN có scope ký được, scope Thư ký không thay scope GVCN, sai GVCN/revoked capability bị chặn và không mở quyền xem toàn khoa. Log `target/shcn-gvcn-scope-red.log`, `target/shcn-gvcn-scope-tests.log`; XML trong `target/surefire-reports`.

Đã fetch `origin/main` thực tế tới `cbaa96672da3e7561e47992a898832b4781399a7`; remote có 6 commit mới, không có thay đổi migration. Giữ working tree local, không merge các thay đổi ngoài task. Backup JAR cũ, package bằng Maven cache do wrapper PS5 có lỗi `Target[0]`; biên dịch helper và ghi source hash theo các bước build của launcher. Lần đầu helper dừng sau `stop` vì đọc `$LASTEXITCODE` chưa tồn tại; đã sửa kiểm tra kết quả PowerShell và chạy tiếp thành công. Không có lệnh ký nào ở lần lỗi này.

Launcher `dev.ps1 start` với cấu hình SHCN TEST hiện có trả **READY**; kiểm đúng owner/marker, Flyway **98 migrations validated**, không pending, Hibernate validate đạt. Không chạy migration, seed tài khoản, đổi mật khẩu, cấp quyền hoặc bootstrap Authz.

`tools/dev/shcn/complete-faculty-report-fixture.ps1 -Action complete -RoundId 68` đã gửi đúng một POST ký GVCN qua API nghiệp vụ và đọc lại kết quả. Đây là **HTTPS/SQL/storage thực**, CA DUT qua **mode TEST**, không phải chữ ký chứng thư cá nhân production. Sau đó `-Action status -RoundId 68 -VerifyPdf` chỉ đọc, tải PDF 31/32 qua policy tệp bằng account thật: SHA-256 khớp metadata và toàn bộ byte PDF bước 1 được giữ nguyên làm prefix của PDF cuối. Worker kiểm chữ ký trước khi chốt completed. Không chạy browser smoke mới cho thay đổi dữ liệu này; không báo nghiệm thu toàn bộ luồng ký báo cáo Khoa từ kết quả ký biên bản lớp.

Evidence local (không có token/password): `target/shcn-gvcn-dev-build-evidence.json`, `target/shcn-faculty-report-fixture/minutes-12-teacher-consent.json`, `minutes-12-result.json`, `minutes-12-status.json`, `minutes-12-pdf-verification.json`. Diagnostics trong result được lấy trước POST; status là đọc lại sau ký.
