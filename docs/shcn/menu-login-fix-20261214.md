# Khôi phục menu SHCN sau đăng nhập — 14/12/2026

Đã sửa lỗi Tổng quan/sidebar không hiện SHCN cho `dev.phophong`. Chrome DEV thật xác minh đăng nhập → thấy **Sinh hoạt chủ nhiệm** → bấm **Quản lý đợt SHCN** → tải đúng **2 đợt**; menu còn sau refresh tại trang SHCN. Sinh viên thiếu quyền tiếp tục không thấy menu quản lý và bị chặn ở API/URL trực tiếp.

## Nguyên nhân và thay đổi

Khung AUTHZ mới dựng menu từ bootstrap `/api/ctsv/nen-tang/toi/quyen-han` và registry chỉ có DRL/Học bổng. SHCN vẫn dùng các API/business grant cũ, chưa có mục trong registry mới. Tái hiện bằng account thật: bootstrap 200 với managementPermissions/contextualAreas rỗng, nhưng GET danh sách đợt SHCN vẫn 200, tổng 2. Lượt trước mới chẩn đoán và đưa URL trực tiếp; chưa nối menu nên ảnh Tổng quan của owner không đổi.

Thêm entry công khai `features/shcn/navigation.ts` và model tương ứng để shell xác minh menu bằng **các phép đọc hiện có**: đợt, phạm vi Khoa và tổng hợp phân công. Chỉ gọi phép đọc phù hợp với function IAM active; menu chỉ được thêm khi backend xác nhận quyền/scope. Không suy quyền từ username hoặc chỉ từ mã IAM, không tạo managementPermissions giả trong AuthzStore. Một lookup 403 không xóa mục khác đã xác minh; 503 hiện lỗi có retry; 401 xóa kết quả. Request có timeout/abort, tách theo account và revision; focus/visibility refresh được throttle 30 giây.

`App.tsx` thêm nhóm SHCN đã xác minh vào navigation hiện có; bootstrap AUTHZ, các nhóm mới và guard của route cũ giữ nguyên. `HomePage` dùng trạng thái chờ tải khu vực bổ sung thay vì báo chưa có quyền trong khi đang kiểm. Người không có function quản lý SHCN không phát sinh probe SHCN khi đăng nhập. Bridge sẽ tự tắt khi SHCN được đăng ký đầy đủ vào subsystemModules trong tương lai. Đây là khôi phục truy cập giao diện SHCN đang có, chưa phải chuyển toàn bộ phân quyền SHCN sang AUTHZ mới.

Không đổi backend, schema/migration, account/grant hoặc dữ liệu SHCN. FE chạy Vite đã nhận source mới; không cần restart/migrate backend. Owner tải lại trang (Ctrl+F5), đăng nhập `dev.phophong`, chọn SHCN từ sidebar hoặc Truy cập nhanh.

## Bằng chứng

| Kiểm | Kết quả |
|---|---|
| 9 ca mới SHCN-SHELL-01..09 | RED trước sửa: 7 fail; GREEN sau sửa: 9 pass |
| Tập cuối model SHCN + Authz navigation/store + faculty scope | **24 pass, 0 fail/skip** |
| TypeScript/Vite `npm.cmd run build` | **PASS, exit 0**; cảnh báo chunk >500 kB hiện có |
| Chrome desktop 1280×1000, DEV thật | **3 nhóm PASS**: menu PP trên Home/sidebar; click tải 2 đợt/không có tạo đợt/refresh giữ menu; SV ẩn menu và API/URL vẫn bị chặn |

Lệnh từ `ctsv/frontend`:

```powershell
node --experimental-strip-types --test tests/shcn-shell-navigation.test.mjs tests/authz-navigation.test.mjs tests/authz-store.test.mjs tests/shcn-faculty-access.test.mjs
npm.cmd run build
```

Lệnh browser từ `ctsv`: `pwsh.exe -NoProfile -File target/shcn-shell-menu-browser.ps1`; wrapper cục bộ đọc DPAPI DEV hiện có vào RAM rồi chạy `frontend/e2e/shcn-shell-menu-real.mjs`. Credential/token/browser storage state không lưu vào evidence. Hai vai trò đăng nhập một lần mỗi role; refresh Auth bình thường. Không intercept API, không tắt TLS/security, **0 lệnh ghi SHCN**. Chỉ kiểm desktop.

Evidence:

- `target/shcn-shell-menu-20261214/real/report.json`, `01-deputy-home.png`, `02-deputy-rounds.png`, `03-student-denied.png`; đã xem ảnh Home và danh sách đợt sau sửa.
- `target/shcn-shell-menu-{red,unit,unit-final,build}.log`.
- Tái hiện trước sửa: `target/shcn-menu-20261214/report.json` và ảnh; API 200 nhưng Home không có SHCN.

**Lượt mở rộng đầu có lỗi được tách rõ:** Node 22.14 cần `--experimental-strip-types` cho hai test TS của AUTHZ; đã chạy lại đúng cờ, cả hai suite pass. `module-navigation.test.mjs` có **4 assertion fail từ baseline HEAD**: SHCN và Học bổng kỳ vọng thiếu mục `mghp-inbox`/route cũ. File test và `modules.mjs` đều không bị sửa trong task; blob working tree khớp HEAD lần lượt `80bcc9455802e28770016947fe60d69edf97daca` và `d1cf38d918536081ee04dad98b9f69b885c8b38f` (đã kiểm bằng git hash-object/rev-parse). Không đổi expected/logic của phần khác để làm xanh. Không gọi toàn bộ frontend suite PASS; chỉ kết luận 24 ca tập trung, build và ba nhóm Chrome thật đã chạy.
