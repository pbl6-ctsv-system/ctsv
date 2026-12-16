# Cập nhật UI Quản lý đợt SHCN — 10/12/2026

Nguồn: `NGHIEP_VU/UPDATE_UI_QUAN_LY_DOT_SHCN.md`. Đã cập nhật frontend CV-04/CV-07 theo nội dung ngày 10/12, giữ REST CV-03/CV-06 và UI Kit/tokens DUT. Không sửa backend, DB, seed, quyền, dependency, migration hoặc dữ liệu nghiệp vụ.

## Rà soát lại theo yêu cầu owner — 13/12/2026

Owner yêu cầu thực hiện lại cùng tài liệu. Đối chiếu từng mục cho thấy phần triển khai hiện tại đã đáp ứng yêu cầu: mặc định/khóa học kỳ, bộ lọc cùng đáy, xóa nháp có CAS và làm mới cờ học kỳ, bảng đối tượng theo nhóm, header không cắt chữ và bảng lịch gọn đủ tám cột ở 1280px. Giữ bản sửa 403 Phó phòng và PDF mẫu từ các lượt sau. Không phát sinh sửa mã ứng dụng trong lượt rà soát này; SHA-256 của diff tracked trước/sau kiểm tra khớp, không thay backend/API/DB hoặc dữ liệu.

Đã chạy mới từ `ctsv/frontend` cùng lệnh Node/build/Chrome nêu bên dưới: **74/74 Node/TSX SSR PASS**, **8/8 ca Chrome synthetic PASS**, **production build PASS** (cảnh báo chunk lớn hiện hữu). Synthetic bao gồm xóa thành công/mở khóa tạo, CAS, mất phản hồi, lỗi đọc lại danh sách/cờ học kỳ, quyền chỉ đọc, 400 lớp và lỗi đọc lịch còn dữ liệu. Toàn bộ API trong lượt synthetic được intercept; không coi đây là xóa SQL thật.

Chrome DEV thật tại `https://127.0.0.1:5173`, viewport **1280×1000**, không intercept: **3 nhóm Chuyên viên + 2 nhóm phân quyền PASS**. Chuyên viên kiểm học kỳ mặc định, All/khóa tạo, căn bộ lọc, bảng theo nhóm và tám cột lịch đợt **68**. `dev.phophong` đọc danh sách/chi tiết/lịch, không có tạo/xóa/sửa/chạy lịch; `dev.shcn.sinhvien` bị chặn cả API và URL trực tiếp. **0 request ghi SHCN**, giữ dữ liệu đợt 68 và hồ sơ đã ký. Credential/token chỉ trong RAM; browser đã đóng. Đã xem ảnh danh sách, lịch Chuyên viên/Phó phòng và fixture 400 lớp.

Evidence mới: `target/shcn-round-ui-review-20261213/{node-baseline.log,build.log,preservation.json}`, `synthetic/report.json`, `desktop-real/report.json`, `roles-real/report.json` cùng ảnh desktop. Harness REAL cục bộ `smoke-real.ps1/.mjs`, `roles-real.ps1/.mjs`; dùng DEV/DPAPI hiện có. Đã kiểm lại các mục UI trong yêu cầu; không thực hiện xóa hoặc ghi lịch trên DB DEV, không thay thế nghiệm thu G8/UAT hay SQL IT của workflow.

## Kết quả

- Danh sách mặc định chọn học kỳ đầu tiên theo thứ tự `id:desc` của API lookup hiện có; vẫn tìm/phân trang và chọn **Tất cả học kỳ** ngay trong picker. Đồng bộ label/chiều cao, bốn field và nút Lọc cùng đáy; bỏ hint/nút phụ rớt hàng. Khoa chưa chọn kỳ hiện **Chọn học kỳ trước**.
- Tạo đợt bị khóa khi `coDotDangMo` hoặc dòng NHAP/BI_TRA_LAI phù hợp cho biết đã có đợt mở; title hướng dẫn mở/xóa nháp. Create picker không cho chọn học kỳ có đợt mở. Không tự tải toàn bộ catalog hay suy quyền từ tên role.
- Mỗi dòng luôn có Mở; Chuyên viên có thêm Xóa ở NHAP, cùng hàng. Dialog cảnh báo tên đợt và hậu quả không hoàn tác, dùng If-Match/version. DELETE không replay tự động. CAS/mạng/readback lỗi giữ dialog và yêu cầu đọc lại; nếu đợt còn thì kiểm bản mới rồi xác nhận lại, nếu đã mất thì đọc lại danh sách và cờ học kỳ. Chỉ đóng/báo thành công sau khi cả hai vùng đã đồng bộ. Phó phòng không thấy nút ghi.
- Chi tiết bỏ dòng context phụ và toàn bộ xóa trong editor, bỏ `SavedAudiencePreview` khỏi tab cấu hình. Giữ một bảng theo nhóm với đối tượng/số lớp/ngày/hình thức và tổng đã lưu. Dùng lookup nhóm hiện có để lấy tên; một nhóm dùng đúng `base.tongSoLop`, lớp đơn là 1; số lớp từng khóa không có trong representation thì để **—**, không lấy số hiện tại của catalog làm số đã lưu. Tổng vẫn hiện ở khối tóm tắt.
- Tab lịch bỏ toolbar **Đọc lại lịch**, banner **Đủ điều kiện trình ký** và checkbox ngoài tiết trùng. Giữ tiến độ/chip; tiết ưu tiên nằm cùng dải metrics. Giữ đối chiếu khi unknown/CAS và thêm nút **Thử lại** ngay trong banner lỗi khi bảng cũ còn dữ liệu, tránh mất đường phục hồi sau khi bỏ toolbar refresh.
- Bảng lịch tối thiểu 820px, chia tỷ lệ tám cột, tên/warning wrap trong ô, nút **Sửa** gọn. Header/status/tab/container giới hạn chiều rộng, không cắt badge hoặc cột phải tại desktop 1280px. Không đổi polling, manual/retry, guard hoặc API ghi lịch.

File chính: `pages/RoundsPage.tsx`, `Rounds.module.css`, `components/RoundEditor.tsx`, `RoundSchedulePanel.tsx`, `RoundSchedule.module.css`; thêm `DeleteRoundDialog.tsx`, `model/round-list.mjs`. `AsyncChoice` chỉ thêm prop CSS class tùy chọn, các consumer khác giữ mặc định.

## Kiểm chứng

| Lớp kiểm | Kết quả | Phần thật / mô phỏng |
|---|---|---|
| Node/model/actual TSX SSR và hồi quy liên quan | **69/69 PASS**, 0 fail/skip | Validation/state/SSR/adapter thật; transport mô phỏng |
| TypeScript + Vite production build | **PASS** | Còn cảnh báo bundle >500 kB hiện có |
| Chrome desktop 1280×1000, HTTP intercept | **8/8 PASS** | React/StrictMode, CSS/layout/focus/browser thật; API synthetic, DB NONE |
| Chrome desktop 1280×1000 trên DEV | **3/3 nhóm REAL PASS** | HTTPS/Auth/backend/SQL thật, dữ liệu synthetic DEV; không intercept, **0 request ghi SHCN** |

Cwd `ctsv/frontend`, Node 22.14.0, TypeScript 5.9.3, Vite 7.1.12, React 19.2.0:

```powershell
node --test tests/shcn-round-list.test.mjs tests/shcn-schedule.test.mjs tests/shcn-round-ui.test.mjs tests/shcn-rounds.test.mjs tests/shcn-round-audiences.test.mjs tests/shcn-round-date-range.test.mjs tests/shcn-minutes-template.test.mjs
npm.cmd run build
$env:SHCN_ROUND_UI_EVIDENCE='../target/shcn-round-ui-update-20261210/browser-final'
node e2e/shcn-round-ui-update-desktop.mjs
```

Tám ca synthetic: học kỳ mặc định/filter alignment/xóa/mở khóa/create picker; BI_TRA_LAI/Tất cả/closed/PP; CAS và version mới; DELETE mất phản hồi; lỗi đọc danh sách sau DELETE; lỗi đọc cờ học kỳ sau DELETE; 400 lớp/tên dài/summary/header/tám cột; auto/manual/progress/chip và phục hồi lỗi đọc với dữ liệu cũ. Không có xóa hoặc thao tác ghi theo fixture cố định trên DEV.

REAL tại **https://127.0.0.1:5173**, account **dev.chuyenvien**: default học kỳ theo API; All/guard và Mở/Xóa; cấu hình chỉ một bảng, không context/preview cũ; tab lịch đủ cột, không ba control đã bỏ. Chỉ GET/đổi lọc/tab/chụp ảnh; không bấm Xóa, tạo đợt, chạy hoặc lưu lịch. Credential/token chỉ trong bộ nhớ, browser đã đóng. Vai trò Phó phòng/luồng xóa được kiểm synthetic trong lượt này, không tuyên bố xóa SQL thật PASS.

Bằng chứng tại `target/shcn-round-ui-update-20261210/`: `node-final.log`, `build-verified.log`, `browser-final/report.json`, `desktop-real/report.json`, ảnh list/detail/schedule đã xem. Harness real local `smoke-real.ps1/.mjs`; không lưu browser session. Snapshot nguồn trước sửa, diff/hash bảo toàn và `verification.json` cùng thư mục.

RED model ban đầu là thiếu file helper; assertion SSR cũ về context/xóa chi tiết đổi theo yêu cầu mới. Browser gặp locator Nháp trùng pane ẩn, đã xem DOM/ảnh rồi định vị theo header và chạy lại đúng ca. Rà ảnh 400 lớp phát hiện catalog nhóm chỉ có 2 lớp trong khi đợt đã lưu 400; đã chuyển sang số đã lưu/fallback hợp lệ và thêm regression. Build bắt biểu thức nullish luôn null khi sửa fallback, đã đơn giản hóa và build lại. Không bỏ assertion quyền/CAS/payload hoặc sửa expected API để xanh.

Không kiểm mobile theo giới hạn owner, không chạy full suite ngoài phạm vi, SQL IT hay Mốc chốt #2 ghi lịch/CA/G8/UAT. Các gate CV-05/06/07 trước đó giữ nguyên; smoke real chỉ đọc lần này không thay bằng chứng worker/manual/delete SQL thật.

Đối chiếu cuối: **71 phần diff có sẵn ngoài phạm vi tích hợp và SHA-256 của 81 file untracked không thuộc lượt sửa giữ nguyên**. Ba file untracked sửa có chủ đích là panel/CSS lịch và test TSX liên quan. Không có thay đổi ngoài phạm vi hoặc lỗi `git diff --check`; helper Vite 5188 và browser kiểm đã đóng, DEV 5173 giữ nguyên. Không commit/push/deploy.
