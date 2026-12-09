# SHCN-BGH-02 — giao diện ký số BGH

Ngày 03/12/2026 (Asia/Saigon). Nguồn: `NGHIEP_VU/TASKS_SHCN_PHA1.md`, task BGH-02; OpenAPI tổng hợp 1.1.0 và backend BGH-01. Đã đọc AGENTS CTSV/frontend/SHCN, frontend/SKILL.md, hướng dẫn Shared PDF và áp dụng các skill TDD, systematic debugging, verification và React theo quy định repository.

## Kết quả triển khai

- BGH mặc định vào hàng đợi **Chờ BGH ký**, mở bản tổng hợp vào tab PDF. `BghSigningPanel` dùng UI Kit SHCN và Shared `PdfViewer`: PDF bên trái, hồ sơ/thao tác bên phải; một cột ở <=960px. Không sửa nội dung hành chính, Shared PDF, backend, dependency hoặc schema trong BGH-02.
- Chỉ cho chọn vùng/ký khi hồ sơ được backend cấp `canSign`, bước ký còn prepared/waiting, PDF gốc sẵn sàng và chi tiết cùng phiên bản. Modal chụp bản tổng hợp, token, tệp và geometry; thay phiên bản/tệp/trạng thái/quyền làm vùng chọn cũ mất hiệu lực. Email chưa được backend gán hiển thị đúng là máy chủ xác định khi gửi ký.
- Gọi đúng ba API BGH-01. Khóa double submit, yêu cầu HTTP 202; polling 2200ms sau khi GET trước kết thúc, hủy timer/request khi rời màn hình. Không tự phát lại lệnh ghi. Mất mạng, 409 hoặc lỗi polling buộc đọc lại thủ công; lỗi CA có thông điệp an toàn bằng tiếng Việt.
- TEST có cảnh báo rõ. CV/Phó phòng chỉ xem PDF/tiến trình. Đối soát chỉ có khi backend cho phép, bắt buộc lý do <=4000 ký tự, giữ nội dung khi lỗi và không gọi API ký.
- Khi hoàn tất, đồng bộ detail/list/coverage/draft và thời điểm hiệu lực, mặc định hiển thị PDF đã ký, có đối chiếu PDF gốc, thông tin chứng thư và lịch sử. Metadata thay đổi không tải lại cùng fileId.

## Kiểm chứng đã chạy

Cwd `G:\26-27\PBL6-CTSV\ctsv\frontend`; Node 22.14.0, npm 10.9.2, Playwright 1.56.1 (dependency E2E có sẵn):

```powershell
node --test tests/shcn-bgh-signing.test.mjs tests/shcn-consolidated-assignments.test.mjs tests/shcn-assignment-ui.test.mjs tests/shcn-faculty-access.test.mjs tests/shared-pdf.test.mjs
npm.cmd run build
```

**86 tests PASS, 0 fail, 0 skip**, gồm **25 ca BGH**: policy/payload/key/CA errors, polling không chồng/abort, double submit, mất response/409, manual read, refresh failure, quyền bị thu hồi, adapter và UI SSR. Log `target/shcn-bgh02-focused.log`. Build **PASS**, log `target/shcn-bgh02-build.log`; còn cảnh báo kích thước chunk hiện có. Không chạy toàn suite ngoài phạm vi liên quan.

Browser chạy ứng dụng React/Vite và Shared PDF/PDF.js thật bằng Chrome/Playwright; toàn bộ API được intercept bằng fixture synthetic trong context, đường API không khai báo trả 403. Không SQL, không CA thật, không ghi nghiệp vụ thật. Từ cwd `frontend` với Vite ở cổng 5187:

```powershell
npm.cmd run dev -- --port 5187 --strictPort
$env:SHCN_BGH_UI_ORIGIN='http://127.0.0.1:5187'
$env:SHCN_BGH_UI_EVIDENCE='../target/shcn-bgh02-browser-final-2'
node e2e/shcn-bgh-signing-ui.mjs
```

**11/11 ca PASS**, `target/shcn-bgh02-browser-final-2/report.json` và `target/shcn-bgh02-browser-final-2.log`:

1. Tìm hàng đợi BGH → mở PDF → chọn khung trang 2 → xác nhận → polling → có hiệu lực → xem/tải PDF đã ký → đối chiếu gốc → danh sách đã đồng bộ.
2. CV xem tiến trình, không có chọn vùng/ký/đối soát.
3. Phó phòng xem hồ sơ unknown, không có thao tác ký.
4. Unknown không được gửi lại hoặc tự đối soát khi không có quyền.
5. Lỗi lưu trữ đối soát đúng lượt, không gọi ký.
6. Mất response POST chặn gửi lại, yêu cầu đọc thủ công.
7. 409 xóa vùng ký cũ, đọc lại tệp mới trước khi thao tác.
8. GET lỗi dừng polling, chỉ tiếp tục sau đọc thủ công.
9. Mobile 390px chọn vùng/mở modal, không tràn ngang toàn trang.
10. Rời hồ sơ đang chạy dừng polling.
11. Tài khoản không liên quan bị chặn từ deep link trước khi đọc PDF.

Đã kiểm canvas trang 2 có nội dung, geometry trong CropBox, SHA-256 download khớp fixture đang xem, đếm POST, dừng timer và số lần đọc tệp. Hai GET gốc ban đầu do StrictMode được đo trước thao tác; sau cập nhật metadata vẫn giữ nguyên số GET, không nới assertion chống tải lặp. Một fixture readonly ban đầu tự hoàn tất theo số GET, đã sửa để chỉ hoàn tất sau POST; giữ nguyên assertion readonly. Lỗi harness và các log chẩn đoán cũ không tính là lỗi sản phẩm hoặc bằng chứng REAL.

Đã xem ảnh thực tế `desktop-confirm-1280.png`, `desktop-signed-1280.png`, `mobile-selection-390.png`, `mobile-confirm-390.png` trong cùng thư mục bằng chứng. Chữ ký trong PDF fixture ghi rõ synthetic, không phải biên nhận CA. `git diff --check` và kiểm whitespace ở file BGH-02 mới không có lỗi; cảnh báo LF/CRLF có sẵn vẫn được giữ. Kiểm cổng sau cùng xác nhận DEV 5173/8443 và Vite kiểm thử 5187 đều không còn listener.

## DEV thật — BLOCKED tại launcher

Preflight HTTPS trước cập nhật: FE `https://127.0.0.1:5173`, BE `https://127.0.0.1:8443`, DB DEV của launcher `localhost\DEV2022 / ctsv_dev`. Đăng nhập và đọc danh sách thật bằng `dev.phophong`, `dev.bgh` đều 200, capability đúng. Bản tổng hợp ID 4, phiên bản 2 đang `CHO_BGH_KY`; bản ID 2 đang `CHO_PHO_PHONG_XAC_NHAN`. API hồ sơ ký của process cũ trả **404**. Cấu hình SHCN hiện có enabled=true/mode=TEST, có credential CA/leader cục bộ; đây chỉ là sự hiện diện cấu hình, chưa chứng minh CA hoạt động. Các preflight không gọi CA hoặc ghi nghiệp vụ.

Đã `git fetch origin main` thành công và đối chiếu HEAD/origin/main cùng **1d0827927f13dbc3f334697add1c203a86d1b2ba**, không có khác biệt migration nguồn. Sau đó dừng đúng process do launcher quản lý và `.\dev.ps1 build` **PASS** (không test/migrate). Khởi động qua wrapper SHCN hiện có `target/shcn-start-preview-dev.ps1` vẫn giữ toàn bộ check của `.\dev.ps1 start` nhưng **FAIL** ở Flyway validate.

Chẩn đoán `validateWithResult` chỉ đọc, có guard DEV2022/ctsv_dev/owner, xác định **V73, V74, V75, V76 của Học bổng chưa được áp dụng trong DEV** (`RESOLVED_VERSIONED_MIGRATION_NOT_APPLIED`). Đây là migration đã có trong main, không phải migration BGH-02. Log `target/shcn-bgh02-dev-validation.log`; log launcher `target/shcn-bgh02-dev-start.log`. Lượt chẩn đoán đầu thiếu đường dẫn DLL integrated authentication; lượt sau dùng DLL có sẵn lấy được lỗi Flyway trên, không sửa cấu hình SQL.

**Trạng thái bàn giao: DEV đang dừng** vì launcher từ chối khởi động khi còn pending migrations. Không bypass validation, không migrate/repair/history/seed/reset/provision, không ký hoặc upload CA thật. Không có DB test riêng được cấp phép; không dùng `ctsv_dev` cho SQL IT. Việc nâng DEV cần xử lý riêng theo AGENTS §11: backup, kiểm migration trên DB được cấp phép, rồi mới áp DEV theo quyền owner.

**NOT VERIFIED:** Mốc chốt #1 toàn luồng Khoa → CV → Phó phòng → BGH với CA DUT TEST thật; storage/PDF đã ký/hiệu lực trên backend thật và kiểm độc lập G8. BGH-02 đã có mã nguồn và bằng chứng frontend; chưa đạt đầy đủ DoD task do mốc REAL còn bị chặn. Không đánh dấu checklist nghiệm thu hoàn tất bằng browser synthetic. Sau khi DEV khởi động hợp lệ, phải đọc lại ID/trạng thái trước khi tiếp tục đúng lượt xử lý, không tạo hoặc ký trùng hồ sơ đang có.
