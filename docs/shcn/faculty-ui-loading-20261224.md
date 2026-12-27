# Phân công GVCN và họ tên sidebar — 24/12/2026

Nguồn yêu cầu: mục cập nhật ngày 24/12/2026 trong `NGHIEP_VU/TASKS_SHCN_PHA1.md`, được owner giao triển khai. Phạm vi gồm bỏ ngành/CTĐT khỏi phân công cấp khoa, tải tập lớp một lần và chia 25 dòng/trang tại frontend, cache tra cứu GVCN trong phiên chỉnh sửa, và họ tên sidebar toàn hệ thống. Không migration, seed, cấp quyền hoặc lập dữ liệu phân công.

## Điều chỉnh contract được áp dụng cùng consumer

- Gỡ `GET /api/shcn/khoa/chuong-trinh`; không còn consumer sau khi bỏ bộ lọc và component lookup cũ không được dùng.
- `GET /api/shcn/khoa/lop` giữ tra cứu lớp theo khoa, tìm kiếm và phân trang cho consumer tra cứu; bỏ tham số `chuongTrinhId`. `LopDTO` bỏ thuộc tính `chuongTrinh`; gồm `id`, `maLop`, `tenLop`, `maKhoa`, `coTheChon`, `lyDoKhongTheChon`. API chi tiết sử dụng cùng DTO này; giữ các dòng không còn hợp lệ để rà soát.
- API lưu nháp tiếp tục thay thế toàn bộ các dòng theo `expectedVersion`; phân trang chỉ ảnh hưởng phần hiển thị. Giữ kiểm tra Authz, scope, dữ liệu nguồn, trạng thái và đủ lớp khi chốt.
- `GET /api/ctsv/nen-tang/toi/quyen-han` bổ sung `identity.fullName` (`string | null`), ưu tiên `nguoi_dung.ho_ten` của danh tính đã xác minh; khi trống, lấy họ tên từ hồ sơ SV/cán bộ đã liên kết trong chính truy vấn L1A sẵn có. Kiểm tra hồ sơ trùng/không rõ danh tính vẫn giữ nguyên. Đây là bổ sung tương thích; không đổi ID, quyền, revision hoặc dùng tên làm căn cứ phân quyền. Frontend ưu tiên họ tên CTSV; tài khoản chỉ có Auth dùng họ tên hợp lệ của Auth. Thiếu mọi nguồn họ tên thì hiển thị nhãn trung tính, không thay bằng mã hoặc bịa tên. Hai tài khoản DEV cũ có tên danh tính trống được hiển thị tên hồ sơ synthetic hiện có, không ghi lại tên vào DB.

## Kiểm chứng cần thực hiện

- Unit/mock: 65 lớp thành 25/25/15, lọc và trang cuối, giữ đầy đủ payload khi đổi trang, cache đúng phiên và hủy request, không có truy vấn kiểm mã cho từng dòng, giữ kiểm tra trùng/collation/mã hợp lệ.
- Contract/MockMvc: DTO không còn ngành, tham số cũ bị từ chối, endpoint retired, họ tên bootstrap và các ca Authz/scope/thiếu lớp/xung đột hiện hành.
- SQL Server DEV chỉ đọc: đối chiếu tập lớp/mã hợp lệ và số truy vấn trước/sau trên cùng dữ liệu; không tạo fixture hoặc ghi dữ liệu nghiệp vụ.
- HTTPS/browser desktop thật: họ tên nhiều vai trò, truy cập được/không được, mở chi tiết một lần, phân trang/lọc không tải lớp, ô GVCN mở mới tải và cache, giữ thay đổi xuyên trang rồi bỏ thay đổi; không lưu phân công kiểm thử lên DEV.

## Kết quả thực thi

- Đã triển khai cả ba mục và build/start DEV bằng launcher chuẩn; backend và frontend chạy HTTPS trên 8443/5173, DB `DEV2022/ctsv_dev`. Không migration, seed, cấp quyền hoặc ghi phân công thử.
- Backend: **1.281 test / 120 suite**, 0 fail/error/skip, gồm SHCN và bootstrap/filter Authz bị tác động. Sau bổ sung fallback tên hồ sơ, chạy lại hai lớp bootstrap/filter thành công. Đây là unit/JDBC mock/MockMvc, không phải SQL IT ghi dữ liệu.
- Frontend: **351 test PASS**, 0 fail/skip; TypeScript/Vite build PASS. Cảnh báo chunk lớn của Vite vẫn còn.
- SQL Server thật, cùng 65 lớp khoa CNTT: truy vấn snapshot lớp **67 → 2**; trang chọn 25 giảng viên **28 → 3**. Cả 65 lớp vẫn hợp lệ. **9 trường hợp** mã rỗng, khoảng trắng, Unicode và độ dài xác nhận phép kiểm mã cũ/mới tương đương trên SQL Server. Không suy thời gian tải cố định từ một lượt đo.
- HTTPS thật: **51 lượt HTTP**, xác minh họ tên **23 tài khoản**, DTO lớp không còn CTĐT, lookup cũ 404, tham số ngành cũ 400, khoa khác 404 và SV gọi API phân công 403.
- Chrome desktop thật: **10 nhóm kiểm tra / 8 tài khoản PASS**; không mock API. Mở bản nháp 62 chỉ 1 request chi tiết; không gọi `/lop` hoặc `/chuong-trinh` để tải lại lớp. Kiểm 25/25/15, tìm lớp, lớp chưa gán, ứng viên GVCN chỉ tải khi mở và được cache, thay đổi chưa lưu giữ xuyên trang, bỏ thay đổi, họ tên/tooltip, đổi tài khoản cùng tab và URL trái quyền. Không lỗi JavaScript hoặc request ghi nghiệp vụ SHCN.
- Fingerprint **14/14 bảng SHCN giữ nguyên** trước/sau toàn bộ lượt kiểm. Bản nháp hiện có do owner tạo được dùng để đọc và soạn cục bộ, không lưu/gửi/chốt trong smoke.

Lệnh chạy từ `ctsv/`:

```powershell
pwsh -NoProfile -File .\tools\dev\shcn\Test-FacultyLoadingDev.ps1 -Discover
pwsh -NoProfile -File .\tools\dev\shcn\Test-FacultyLoadingDev.ps1
pwsh -NoProfile -File .\dev.ps1 status
```

Từ `ctsv/frontend/` trên PowerShell:

```powershell
$taskFiles = @(Get-ChildItem tests -File -Filter 'shcn*.test.mjs' | ForEach-Object { $_.FullName })
node --experimental-strip-types --test @taskFiles tests/account-display-name.test.mjs tests/authz-store.test.mjs
npm.cmd run build
```

Bằng chứng local tại `ctsv/target/shcn-faculty-ui-20261224/`: `backend-result.json`, `backend-regression.log`, `identity-fallback-tests.log`, `frontend-tests-final.log`, `frontend-build.log`, `sql-budget-before.json`, `sql-budget-after.json`, `real-api-result.json`, `preservation-result.json`, `browser/report.json` và ảnh desktop. Không chứa mật khẩu/token/storage state.

**Giới hạn:** Chưa chạy SQL IT cần fixture/DB test riêng; chưa kiểm thao tác lưu phân công thật rồi tải lại trên DEV để giữ nguyên dữ liệu nghiệp vụ của owner. Payload đầy đủ xuyên trang và service lưu/chốt/xung đột được kiểm bằng unit/MockMvc; Chrome kiểm thay đổi cục bộ rồi bỏ. Bản chỉ đọc 25 dòng/trang đã kiểm SSR và model; chưa có bản đã khóa trong bộ dữ liệu hiện tại để kiểm màn đó qua Chrome thật.

Lượt browser đầu bị lỗi do runner gọi chọn lại năm đang được chọn, làm xóa dữ liệu danh sách trong state nhưng không đổi bộ lọc. Đã giữ context để kiểm DOM, xác nhận lại bằng thao tác đổi năm, lưu bằng chứng lỗi tại `browser/report-initial-year-selection-failure.json`/`retained-dom-inspection.json`, rồi sửa runner chỉ chọn khi năm thực sự khác. Không sửa expected nghiệp vụ hoặc code sản phẩm để vượt lỗi kịch bản; lượt kiểm lại ca Trưởng khoa trước rồi các vai trò còn lại PASS.
