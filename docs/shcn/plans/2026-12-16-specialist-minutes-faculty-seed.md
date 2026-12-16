# Chặn Chuyên viên xem biên bản lớp và chuẩn bị cặp thử báo cáo Khoa

Owner 16/12/2026 yêu cầu: Chuyên viên không được xem biên bản cấp lớp; seed Thư ký/Trưởng khoa cùng Khoa để tự test. Quyết định này thay quyền đọc toàn trường của CV trong contract BB01/BB02/LICH01 cũ.

- [x] Tái hiện bằng test quyền CV ở repository, menu probe, service và file; giữ quyền lớp riêng nếu người dùng đồng thời có role LT/GVCN/TK hợp lệ. Loại nhánh đọc biên bản toàn trường. Không sửa Flyway đã áp dụng.
- [x] DEV plan/status: guard đúng DEV2022/ctsv_dev/owner/marker, xác minh tài khoản owned và scope hiện có, kiểm biên bản Khoa B/tiến độ/báo cáo hiện tại. Không reset hay ký thay owner.
- [x] Seed idempotent có ledger/audit: bổ sung phạm vi Trưởng khoa B cho `dev.truongkhoa` hiện có, giữ Khoa A; `dev.thukykhoa` giữ Khoa B và hồ sơ riêng. Dùng lại dữ liệu synthetic đã hoàn tất, không tạo trùng hồ sơ.
- [x] Test tập trung, build và cập nhật bản DEV đã được yêu cầu; backup JAR, source/hash/schema/history guard; không tự áp migration ngoài task. Fetch thực tế origin/main và đối chiếu trước cập nhật.
- [x] Smoke HTTPS và browser desktop thật: CV không menu, direct API/URL/PDF bị chặn; TK có quyền prepare, head thấy đúng ngữ cảnh B và PDF đã ký bước 1; dữ liệu báo cáo cũ nguyên vẹn. Bàn giao tài khoản, URL, đợt và trạng thái thực.

Phạm vi seed được owner cấp cho DEV trong lượt này; không suy ra quyền chạy SQL test/reset DB. Không ký số thay người dùng chỉ để seed. Giữ password/token trong bộ nhớ và dùng credential DPAPI hiện có.

## Dùng để test trên DEV

| Tài khoản | Vai trò | Phạm vi dùng thử |
| --- | --- | --- |
| `dev.thukykhoa` | Thư ký Khoa; giữ vai trò GVCN hiện có | `DEV-SHCN-KHOA-B` |
| `dev.truongkhoa` | Trưởng khoa | Bổ sung `DEV-SHCN-KHOA-B`, giữ `DEV-SHCN-KHOA-A` |
| `dev.chuyenvien` | Chuyên viên | Báo cáo Khoa/kiến nghị; không có quyền biên bản lớp từ vai trò này |

Hai tài khoản cán bộ đăng nhập thành công bằng mật khẩu `dev.admin` local hiện tại của máy này; không đặt lại mật khẩu hay lưu plaintext trong evidence. Mở [báo cáo Khoa B, đợt 68](https://127.0.0.1:5173/shcn/bao-cao-khoa?dotId=68&maKhoa=DEV-SHCN-KHOA-B). Tiến độ **1/1 lớp**, lịch **48**, biên bản **12 HOAN_TAT**, PDF cuối **32**. Báo cáo **8** có **3 kiến nghị**, đã ký bước Thư ký từ trước và đang **CHO_TRUONG_KHOA_KY**. Công cụ giữ trạng thái này để owner tự kiểm bước 2; không tạo báo cáo trùng hoặc đưa về nháp để thử lại bước 1.

Runtime bỏ contribution `shcn.bienBanLop.read` của Chuyên viên/Trưởng khoa trong projection quyền, không dùng nhánh `managerMinutes` ở menu/service/signing. Quyền riêng từ LT/GVCN/TK hợp lệ vẫn áp đúng lớp/Khoa. Contract BB01/BB02/LICH01 và fixture OpenAPI cập nhật **1.1.0** theo quyết định owner; không thay catalog IAM hoặc migration đã áp dụng.

Khi kiểm menu thật, GET danh mục đơn vị ban đầu lỗi 500 vì truy vấn SHCN dùng hai cột đã bị V84 loại bỏ. Đã sửa riêng adapter SHCN dùng `dbo.don_vi.dang_hien_dien_nguon=1`, giữ tiêu chí nguồn SIS/100/199/is_us/không lưu trữ; cập nhật assertion SQL IT tương ứng. Sau build lại, HTTPS GET trả 200 và menu **Tiếp nhận & Phân loại kiến nghị** hiển thị. Không sửa schema/entity Foundation hoặc seed thêm danh mục đơn vị.

## Công cụ và kiểm chứng

Từ root `ctsv`, PowerShell 7:

```powershell
pwsh -NoProfile -File ./tools/dev/shcn/seed-faculty-report-test.ps1 -Action plan
pwsh -NoProfile -File ./tools/dev/shcn/seed-faculty-report-test.ps1 -Action seed
pwsh -NoProfile -File ./tools/dev/shcn/seed-faculty-report-test.ps1 -Action status
pwsh -NoProfile -File ./tools/dev/shcn/seed-faculty-report-test.ps1 -Action smoke
pwsh -NoProfile -File ./tools/dev/shcn/smoke-faculty-report-pair.ps1
```

Seed riêng `ctsv.shcn.dev.faculty-report-pair` **1.0.0**, marker `shcn_dev_faculty_report_pair_v1`, transaction Serializable/applock/audit `SHCN_DEV_REPORT_PAIR_READY`. Chỉ thêm một grant Foundation legacy Khoa B cho head hiện có; grant chuẩn/Auth roles/profile/password/scope A giữ nguyên. Kiểm ownership/marker/DEV2022/compat160/collation và ledger tài khoản trước ghi; grant bị sửa/thu hồi thì dừng, không tự khôi phục. Chạy lần đầu tạo grant; lần thứ hai `InsertedGrant=false`. **16 nhóm** (14 bảng SHCN, Flyway, hash mật khẩu) không thay đổi ở seed/smoke. Evidence local: `target/shcn-faculty-report-pair/{plan,seed,status,smoke}.json`.

Test đỏ trước sửa: **68 ca, 4 failure** trong `target/shcn-specialist-minutes-red.log`. Sau sửa, Java21/Maven3.9.16 offline, `test -Dtest=BienBanLop*Test,BienBanSigning*Test,ShcnBienBanFileReadPolicyTest,XemLich*Test,KienNghi*Test` đạt **291 ca / 21 lớp, 0 failure/error/skip**; log `target/shcn-specialist-minutes-final-tests.log`, XML `target/surefire-reports`. Không chạy SQL integration vì chưa có DB test được cấp riêng; smoke DEV không thay thế SQL IT.

Chrome/Playwright desktop **1280×900**, Auth/HTTPS/SQL/storage thật, không mock API: **4 nhóm PASS**, menu CV không có biên bản lớp và vẫn có kiến nghị; list/detail/dossier/PDF lớp đều **403**, direct URL hiện không có quyền. Thư ký tải PDF thật; head có `choPhepKyTruongKhoa=true`, chọn vùng ký và mở hộp xác nhận bước 2, nút xác nhận bị khóa khi chưa ACK. Đã xem ảnh thực tế; **0 SHCN mutations, 0 CA signing calls**, version/trạng thái báo cáo không đổi. Chưa kiểm việc gửi chữ ký bước 2/hoàn tất báo cáo hoặc toàn bộ thao tác ghi kiến nghị thật trong lượt này. Evidence: `target/shcn-faculty-report-pair/browser/report.json`, ảnh `01-secretary-faculty-b.png`, `02-head-faculty-b-sign-ready.png`, `03-specialist-minutes-denied.png`.

`build-faculty-test-dev.ps1` đã backup JAR, build offline, kiểm source hash trước/sau và cập nhật qua launcher chuẩn. Bản cuối READY, source SHA256 `A2BCC5D96E8992EA5E05545BBAAED96371F944A1627F8934804667B6C02020FB`, JAR SHA256 `A294CDD05784C2AC23DF92CC3889E39188B0DE9B040C25E05D017861B9737AC2`; metadata và đường dẫn backup trong `target/shcn-faculty-report-pair/build.json`. Launcher validate **98 migrations**, không pending trên source checkout này, không chạy migration.

Đã fetch `origin main` thực tế trước cập nhật: remote **0795695**, checkout `shcn/phan-cong` HEAD **7ceb093**. Remote có thêm **V99__drl_retire_redundant_permissions.sql** thuộc DRL; source/DEV SHCN hiện ở V98. Không merge/apply migration DRL ngoài yêu cầu để làm thay đổi môi trường dùng thử này. Các bàn giao KN01/KN02 trước đây là kiểm mock/offline; kết quả DEV thật mới chỉ xác minh các ca đọc/quyền và ngữ cảnh ký nêu trên, chưa phải nghiệm thu toàn luồng ký/ghi KN.
