# Gọn giao diện mẫu biên bản — 13/12/2026

**Yêu cầu mới 14/12/2026:** [Chuyên viên quản lý đợt](specialist-ui-20261214.md) thay việc đặt lần ở Cấu hình/căn cứ ở Thông báo bằng một modal chỉnh mẫu đầy đủ và bỏ ô căn cứ; bỏ nút dựng PDF, thêm xem Thông báo liên tục. Đợt 68 hiện đã duyệt ký. Các mô tả giao diện/trạng thái dưới đây là lịch sử của lượt 13/12.

**Cập nhật tiếp theo cho người chỉ đọc:** [Giao diện Phó phòng SHCN](deputy-ui-20261213.md) thêm thông tin mẫu dạng `<dl>` bên trái, giữ hai PDF bên phải và thu gọn các tab/thao tác theo capability. Dữ liệu DEV đợt 68 hiện đã chuyển sang Chờ duyệt; trạng thái Nháp ghi ở bàn giao này là tại lượt kiểm trước.

Nguồn: owner yêu cầu nhận xét về nút PDF trùng, nút sửa không hoạt động, vị trí Tổng số lớp và trách nhiệm nhập thông tin; sau đó giao **“update lại code theo nhận xét của bạn”**. Quyết định này thay phần giao diện bốn trường hành chính trong [bàn giao hai biểu mẫu](two-forms-20261213.md). Không đổi contract, phân quyền, schema hoặc dữ liệu đã ký.

## Kết quả và cách dùng

- Tab **Mẫu biên bản** có một vùng PDF rộng, chuyển **BM_CNL_01 / BM_CNL_02**, một nút **Xem trước PDF**, tải PDF và phóng to bản đang xem. Bỏ nút/cửa sổ xem mẫu đã lưu riêng, form hành chính và các đoạn hướng dẫn dài trên tab này.
- Chuyên viên chọn **BM_CNL_01 → Chỉnh các mục biên bản lớp** để sửa các mục, xem PDF chứa thay đổi chưa lưu rồi lưu hoặc hủy. BM_CNL_02 có cấu trúc cố định nên không hiện nút chỉnh mục lớp. Modal chỉnh mục chỉ xem mẫu lớp.
- **Lần sinh hoạt** ở **Cấu hình & Đối tượng**; **Căn cứ thông báo (số & ngày)** ở **Thông báo & Trình ký**. Hai giá trị vẫn dùng chung cho cả hai biểu mẫu. Chỉ hiện Lưu/Bỏ thay đổi khi có thay đổi; trường chưa lưu chặn điều hướng và các lệnh xung đột với phản hồi rõ ràng.
- Bỏ ô nhập tiêu đề/nơi nhận khỏi giao diện chuyên viên. Giữ dữ liệu cũ và bộ năm key trong API; ghi lần sinh hoạt giữ nguyên tiêu đề/nơi nhận/căn cứ/các mục, ghi căn cứ dùng PATCH whitelist hiện có. Không âm thầm đặt lại thông tin đã lưu.
- Thông tin khoa/lớp/GVCN, điểm danh, thời gian/địa điểm thực tế, nội dung và kiến nghị theo từng biên bản vẫn để trống trên PDF mẫu. Không chuyển trách nhiệm lập biên bản sang chuyên viên. Luồng lập/ký biên bản Pha 2 vẫn theo các task riêng; không triển khai thêm trong lần sửa này.
- BM_CNL_02 tăng khoảng trống dưới bảng trước **Tổng số lớp** 10pt; mẫu Khoa thông thường vẫn hai trang.

Nút sửa cũ phát sự kiện `shcn-leave`; form hành chính dirty ngăn sự kiện nhưng không đưa ra phản hồi tại nút, khiến nút có vẻ không hoạt động. Form đó đã rời tab mẫu; hành động chỉnh mục mở trực tiếp với cùng điều kiện quyền/trạng thái/version. Khi đổi tab có dữ liệu chưa lưu ở cấu hình/thông báo, UI hiện yêu cầu lưu hoặc bỏ thay đổi. 409/mất phản hồi cần đọc lại dữ liệu, không tự gửi lại lệnh lưu.

## Kiểm chứng mới

| Phạm vi | Kết quả | Bằng chứng |
|---|---|---|
| Node/TSX SSR và model frontend | **99 PASS**, 0 fail/skip | `target/shcn-template-cleanup-20261213/frontend-final.log` |
| Backend renderer PDF | **7 PASS**, 0 fail/error/skip | `pdf.log`; MAUPDF_07 đo khoảng cách theo tọa độ, bản cũ RED 13pt, bản mới GREEN 23pt |
| TypeScript/Vite build | **PASS** | `build-final.log`; giữ dependency/lockfile và cảnh báo chunk hiện hữu |
| Chrome 1280×1000, API mô phỏng, không DB/CA | **6/6 PASS** | `synthetic-final/report.json`: sửa/lưu mục lớp, lưu lần/căn cứ, chặn điều hướng/upload, 409/mất phản hồi không replay, PP chỉ đọc |
| Chrome 1440×1100, DEV Auth/HTTPS/SQL/PDFBox thật | **7 nhóm PASS** | `real/browser-report.json`: thao tác CV, PDF hai mẫu, xem nháp/hủy, phóng to, PP chỉ đọc, SV bị chặn API/route, dữ liệu không đổi |
| Nội dung/ảnh PDF | **5 tệp PASS** | `pdf-verification.log`: hai PDF cục bộ + ba response Chrome; đúng vai trò ký, lớp một trang/Khoa hai trang, mục chưa lưu có trong PDF lớp |
| Bảo toàn DEV/JAR | **PASS** | `preservation.json`: 25/25 nhóm dữ liệu và 81 migration không đổi; `source-jar.json`: bytecode PDF và migration trong JAR khớp source đã build |

Đã xem ảnh desktop thật `real/{01-class,02-faculty,03-zoom,04-reference}.png` và ảnh render PDF. Evidence cùng thư mục `target/shcn-template-cleanup-20261213/`. Không lưu mật khẩu/token/browser storage state. Hai harness hiện hành: `frontend/e2e/shcn-template-cleanup.mjs` (mô phỏng) và `frontend/e2e/shcn-template-cleanup-real.mjs` (DEV thật).

Lệnh từ `ctsv/frontend`, Node 22.14:

```powershell
node --test tests/shcn-template-metadata.test.mjs tests/shcn-template-pdf-preview.test.mjs tests/shcn-round-notice.test.mjs tests/shcn-round-ui.test.mjs tests/shcn-rounds.test.mjs tests/shcn-minutes-template.test.mjs tests/shcn-schedule.test.mjs tests/shcn-round-list.test.mjs
npm.cmd run build
```

Lệnh từ `ctsv`, Java 21.0.8/Maven 3.9.16 cache offline:

```powershell
mvn -o "-Dmaven.repo.local=C:/Users/Miu Miu/.m2/repository" "-Dtest=MauTemplatePdfGeneratorTest" test
```

Các lỗi trung gian đã xử lý: RED khi chưa có model/giãn cách PDF; JSX thiếu dấu đóng; chạy test từ sai cwd; assertion nút chưa xét span; fixture Chrome mô phỏng 0/2 lịch làm upload bị khóa đúng nghiệp vụ. Đã sửa nguyên nhân và chạy lại đúng ca trước hồi quy, không nới điều kiện upload/CAS. Đọc cache Maven để kiểm PDF ban đầu gặp sandbox AccessDenied; chạy lại với quyền đọc cache thành công. Không coi các lượt lỗi là PASS.

## DEV và giới hạn

Đã cập nhật DEV qua launcher stop/build/start, không migration/seed. FE **https://127.0.0.1:5173**, BE **https://127.0.0.1:8443**, SQL **localhost:52661 / DEV2022/ctsv_dev**, marker `ctsv-local-dev-v1`, compatibility 160, collation `Vietnamese_100_CI_AS_SC`. Launcher báo hai process RUNNING. Source/JAR/Flyway V1–V81 khớp.

Dùng tài khoản **dev.chuyenvien** mở **đợt 68 / 2610 / Nháp**, đủ **3/3 lịch**, tại `/shcn/dot-sinh-hoat?dotId=68`. **dev.phophong** xem hai mẫu và thông tin chung ở chế độ chỉ đọc. Hồ sơ đã ký đợt 3/thông báo 38/request 30/file 23 được giữ nguyên, một attempt/receipt và chưa phát hành.

Lượt DEV thật có **0 request ghi nghiệp vụ SHCN**; POST chỉ dựng PDF tạm. Không thử lưu/upload/trình/ký thật vào dữ liệu owner; các ca lưu và lỗi ghi được kiểm bằng API mô phỏng. Không gọi storage/CA, không reset dữ liệu. Chưa chạy SQL IT riêng, G8/UAT hoặc luồng lập/ký Pha 2; không kiểm mobile theo phạm vi owner. Đây là kiểm chứng thay đổi giao diện/PDF, chưa phải nghiệm thu các luồng đó.
