# Đồng bộ Nhóm 1 đến SHCN-BGH-02 — 09/12/2026

Nguồn: yêu cầu owner đọc lại và sửa theo nội dung mới của `NGHIEP_VU/TASKS_SHCN_PHA1.md` (TK-01/02, CV-01/02, PP-01/02, BGH-01/02). Giới hạn trực tiếp của owner: **không chạy migration, chỉ lưu file migration**. Yêu cầu này thay thế việc nâng DEV đang dang dở từ lượt trước. Không sửa các task Nhóm 3–4, Shared/Auth/Foundation, dependency hoặc staging có sẵn.

## Mã nguồn đã cập nhật

| Phạm vi | Kết quả |
|---|---|
| TK-01/02 | Giữ backend chốt gửi một bước, đủ 100% lớp, thay bản cùng năm và tự đồng bộ tổng hợp nháp. UI tự chọn năm mới nhất, ẩn bộ lọc Khoa khi chỉ có một Khoa, bỏ lọc phiên bản. Bản nháp đầu không bày lý do điều chỉnh; tải tối đa 100 lớp/trang để nhập liền 40–50 lớp, bộ đếm chưa gán, ghi chú một dòng, header bảng sticky và footer chỉ ghim khi dirty. Bản đã khóa có đường kế thừa khi được quyền và chưa có nháp. |
| CV-01 | Repository khóa/kiểm cả NHAP, chờ PP, chờ BGH trước cấp phiên bản; trả `SHCN_DA_CO_BAN_DANG_XU_LY`. Tập ID bản Khoa hiện hành được so với nguồn của bản hiệu lực; không đổi trả `SHCN_KHONG_CO_THAY_DOI_TU_CAC_KHOA`. Áp tại tạo và cả hai pha preview/gửi; kế thừa bản bị trả lại được xử lý riêng. Nguồn tự lưu khi tạo/đồng bộ, không có API sửa GVCN. Giữ thứ tự khóa tổng hợp trước Khoa, render/storage ngoài TX, dùng nguyên tệp đã xem khi trình. |
| Eligibility | `TinhHinhKhoaDTO` thêm `banDangXuLy`, `coThayDoiSoVoiBanHieuLuc`, `duDieuKienTaoMoi`, `lyDoChanTaoMoi`. UI khóa tạo theo thông tin server dù bản đang xử lý nằm ngoài bộ lọc/trang; link mở đúng bản đó. Modal kiểm lại năm học và điều kiện; không tạo từ bộ Khoa không đổi nếu chưa chọn nguồn trả lại hợp lệ. |
| CV-02 | Hai tab danh sách: phiên bản và tiến độ tiếp nhận Khoa. Tự chọn năm mới nhất; bốn cột tiếp nhận, ba chip Tất cả/Đã gửi/Chưa gửi và tìm Khoa. Không bày độ phủ lớp trong bảng thường, giữ cảnh báo cập nhật nếu phát sinh lớp mới. Gộp năm/học kỳ, bảng vừa desktop 1280px. Chi tiết giữ ba tab: metadata chỉ đọc, modal chỉnh sửa ghi chú/học kỳ, nguồn lưu tự động và thông điệp liên kết sang lớp/PDF; CTA tạo & xem PDF rồi trình sau checkbox xác nhận đã xem. |
| PP-01 | Prepare xem mọi trạng thái; confirm không prepare không xem NHAP; sign không prepare/confirm chỉ xem chờ BGH/hiệu lực/thay thế. Lọc DB **trước** phân trang/count; chi tiết, lớp, hồ sơ ký và FileReadPolicy dùng cùng điều kiện, trả 404 cho đối tượng bị ẩn. Không thay role catalog hoặc quyền Auth. |
| PP-02 | Tiêu đề Xác nhận phân công GVCN; ba chip công việc + năm học, không lặp dropdown sáu trạng thái. Mở bản vào PDF và panel xác nhận/trả lại, không render tab hoặc banner tiếp nhận CV. Giữ lý do, CAS, chống double submit và đọc lại sau lỗi/ghi. |
| BGH-01/02 | Tiêu đề Ký số phân công GVCN, hai chip chờ ký/hiệu lực–thay thế. Mở thẳng PDF + hồ sơ ký, grid 1.75fr/1fr. Giữ Shared PDF, vùng ký/version, TEST banner, 202/polling/abort, đối soát không phát lại POST, CMS/receipt/worker/hiệu lực nguyên tử. CV/PP chỉ đọc tiến trình. |

Contract tổng hợp hiện **1.2.0**, vẫn **16 operation**, catalog **11 cột**. Bộ lọc `trangThai` hỗ trợ một hoặc nhiều trạng thái chuẩn phân cách dấu phẩy cho chip nhóm, từ chối mã lạ/trùng/rỗng, giao với quyền trước phân trang. Cập nhật OpenAPI, DTO frontend/backend, adapter và test cùng lượt; không thêm endpoint hoặc schema `dbo.*`.

## Migration chỉ lưu file

File mới: `src/main/resources/db/migration/V77__shcn_consolidated_in_progress_guard.sql`.

Tạo filtered unique index `uq_shcn_pc_tong_hop_dang_xu_ly` trên `nam_hoc` cho NHAP/chờ PP/chờ BGH. Có guard lỗi `SHCN_MULTIPLE_IN_PROGRESS` nếu DB cũ đang có nhiều bản trong luồng cùng năm; không tự chọn bản giữ lại, xóa dữ liệu hoặc sửa history. Giữ V68–V76 bất biến. Chưa áp file này vào bất kỳ DB nào; vì vậy chưa có bằng chứng ràng buộc unique trên SQL Server thật. Guard của IT yêu cầu owner áp V77 trên DB test riêng được cấp phép trước khi chạy, không tự migrate hay fallback DEV.

Không thực hiện `dev.ps1 migrate/setup/build/start`, Flyway migrate/repair/clean, provisioning, seed, kết nối SQL, upload storage hoặc gọi CA thật trong lượt ngày 09/12 này. Vite kiểm thử chạy HTTP 5187, toàn bộ `/api/` được intercept; endpoint không khai báo trả 403, không chuyển tiếp tới DEV. Không suy trạng thái DEV ngày 09/12 từ báo cáo lỗi DEV ngày 03/12.

## Kiểm chứng đã thực thi

Node 22.14.0/npm 10.9.2, Java 21/Maven 3.9.16 cached, Chrome qua Playwright E2E có sẵn. Source checkout `G:\26-27\PBL6-CTSV\ctsv`, branch `shcn/phan-cong`; có sẵn nhiều thay đổi staged/untracked được giữ nguyên. Không commit/push.

| Kiểm | Kết quả | Bằng chứng / phạm vi |
|---|---|---|
| Backend tập trung | **193 ca, 0 failure/error/skip** | `target/shcn-update-1209-backend-final.log`; `PhanCongTongHop*Test,ConsolidatedRepositoryGuardTest,BghSigning*Test,PhanCongKhoa*Test`. Unit/MockMvc/Contract/PDF và CA loopback synthetic; SQL/IAM/storage là test double. Không SQL IT. |
| Biên dịch IT | **PASS, không thực thi IT** | `target/shcn-update-1209-test-compile.log`; Maven offline `-DskipTests test-compile` sau cập nhật guard V77. |
| Frontend tập trung | **90 ca, 0 fail/skip** | `target/shcn-update-1209-node-final.log`; 5 file test liệt kê dưới. Bao gồm eligibility ngoài bộ lọc, role-specific queries/SSR, state/geometry/POST recovery, năm học, policy và UI Kit. |
| Build frontend | **PASS** | `target/shcn-update-1209-build-final.log`; TypeScript + Vite. Còn cảnh báo chunk >500KB, không thêm/nâng dependency. |
| Browser CV/PP/BGH | **13/13 PASS** | `target/shcn-update-1209-browser/report.json`, log cùng tên. React/PDF.js/Chrome thật, HTTP/PDF fixture synthetic, không SQL/CA/ghi nghiệp vụ thật. CV hai tab/latest year/metadata modal/preview–checkbox–trình; PP confirm/return; BGH ký/đối soát, readonly, lost response, 409, polling lỗi, unmount, denied deep link. |
| Browser Trưởng khoa | **1/1 PASS** | `target/shcn-update-1209-faculty-browser-final/report.json`; 50 lớp tải bằng size100, không buộc chọn ngành, ẩn filter dư/lý do bản đầu, gán GVCN/ghi chú, save/readback một lần, dirty footer sticky rồi trở lại static, không tràn ngang. |
| Review | **PASS phạm vi đã kiểm** | Đã xem ảnh desktop phiên bản CV, tiếp nhận Khoa, PDF Phó phòng, BGH đã ký và Trưởng khoa dirty. `git diff --check` sạch; OpenAPI parse 1.2.0/16 operation/catalog11; không có ký tự Unicode replacement trong source kiểm. |

Lệnh thực tế từ `ctsv` (Maven offline ngoài sandbox do sandbox không đọc được JAR cache):

```powershell
$shcnMvn = Join-Path $env:USERPROFILE '.m2/wrapper/dists/apache-maven-3.9.16/0daed3be3ebd1c706f0e69e8b07c6b73f5cc4ea3dfce72a8d0ec2e849ca2ddb0/bin/mvn.cmd'
& $shcnMvn -o "-Dmaven.repo.local=$env:USERPROFILE/.m2/repository" '-Dtest=PhanCongTongHop*Test,ConsolidatedRepositoryGuardTest,BghSigning*Test,PhanCongKhoa*Test' test
```

Từ `ctsv/frontend`:

```powershell
node --test tests/shcn-consolidated-assignments.test.mjs tests/shcn-bgh-signing.test.mjs tests/shcn-assignment-ui.test.mjs tests/shcn.test.mjs tests/shcn-faculty-access.test.mjs
npm.cmd run build
npm.cmd run dev -- --port 5187 --strictPort
$env:SHCN_BGH_UI_DESKTOP_ONLY='1'
$env:SHCN_BGH_UI_EVIDENCE='../target/shcn-update-1209-browser'
node e2e/shcn-bgh-signing-ui.mjs
# Ca Trưởng khoa thêm sau lượt 13 ca, chạy riêng đúng ca này:
$env:SHCN_BGH_UI_CASE='December faculty'
$env:SHCN_BGH_UI_EVIDENCE='../target/shcn-update-1209-faculty-browser-final'
node e2e/shcn-bgh-signing-ui.mjs
```

Mọi ảnh/lượt browser mới chỉ desktop theo AGENTS root §2; giữ responsive có sẵn, không chạy/chụp mobile. Script vẫn hỗ trợ ca mobile cũ khi có yêu cầu riêng.

TDD: ba ca backend mới tái hiện lỗi đọc draft/queue BGH và eligibility đã FAIL trước sửa (`shcn-update-1209-backend-red.log`: 27 chạy/3 fail); ba ca frontend gate/readonly readback/trạng thái tiếp nhận cũng FAIL trước sửa. Lỗi Maven sandbox trước đó là lỗi đọc cache, không tính là kết quả nghiệp vụ. Các assertion cũ về bảng độ phủ lớp, form metadata inline và BGH ưu tiên khi có cả confirm đã được cập nhật theo yêu cầu 09/12 và ưu tiên prepare → confirm → sign. Một fixture browser Trưởng khoa ban đầu thiếu capability `functions.active` nên App chặn route đúng; đã giữ context/DOM, sửa fixture rồi chạy lại đúng ca, không nới kiểm quyền sản phẩm.

## Chưa kiểm và bước tiếp theo

**NOT VERIFIED:** V77/Flyway/Hibernate trên SQL Server thật, cạnh tranh/range lock/CAS/rollback của thay đổi mới trên DB, HTTPS Auth/RBAC/file policy thật, CA DUT/storage thật và mốc smoke REAL TK → CV → PP → BGH. Các SQL IT đã cập nhật expectation/quyền/guard nhưng chưa chạy vì không có DB test riêng được cấp phép; owner yêu cầu không migration trong lượt này. Kiểm độc lập G8/UAT chưa thực hiện. Không dùng 193 ca mock/90 ca Node/14 ca browser synthetic để đánh dấu full DoD SQL/CA đạt.

Khi owner cho phép áp V77 sau này: backup và kiểm dữ liệu trùng năm trong ba trạng thái trước; giải quyết lịch sử DEV trùng theo quyết định owner, kiểm trên DB riêng rồi mới áp DEV. Không đổi checksum migration cũ hoặc bỏ kiểm Flyway để khởi động.

## Điều chỉnh tiếp theo — bản task cập nhật lúc 14:16 ngày 09/12/2026

Đã đọc lại Nhóm 1 đến BGH-02. Các yêu cầu TK/PP và luồng ký hiện hành vẫn được giữ; phần lệch mới được sửa như sau:

- API tình hình Khoa thêm `cacKhoa[].coBanCapNhatMoi`, đối chiếu phiên bản đã gửi với nguồn của bản **có hiệu lực cùng năm học**. Chưa có bản hiệu lực, chưa gửi hoặc cùng phiên bản thì trả `false`; Khoa mới phát sinh và gửi sau bản hiệu lực được đánh dấu có dữ liệu mới. Không tính bản nháp Khoa. Contract tổng hợp lên `1.2.1`; giao diện giữ badge **Đã gửi** và thêm dòng **Có bản cập nhật mới** cho đúng Khoa.
- Danh sách Chuyên viên bỏ banner/link bản đang xử lý phía trên bảng. Nút tạo vẫn khóa bằng eligibility từ backend, có tooltip lý do; mở phiên bản qua hàng trong bảng.
- BGH bỏ banner chế độ TEST và email chứng thư ở cả panel lẫn modal. Panel chỉ giữ trạng thái, chức danh, vùng ký và thao tác; modal vẫn xác nhận năm học/phiên bản/trang. Thông tin CA/audit phía backend không đổi.
- Chuyên viên/Phó phòng xem hồ sơ chờ BGH, có hiệu lực hoặc đã thay thế với PDF rộng 100% khung; không render cột hồ sơ ký, chọn vùng hay đối soát. Khi có bản ký vẫn chuyển được sang PDF gốc. Quyết định hiện panel dùng capability ký cấp trường từ backend, độc lập với cờ hành động vốn tắt sau khi ký hoàn tất. Lỗi đọc/poll vẫn có nút đọc lại ở vùng tài liệu.

Kiểm chứng **riêng lượt điều chỉnh này**, không cộng vào số liệu lượt trước:

| Kiểm | Kết quả | Bằng chứng trong `target/` |
|---|---|---|
| Backend Unit/MockMvc/contract/PDF/ký mô phỏng | **122 PASS**, 0 fail/error/skip | `shcn-update-1209-r2-backend.log` |
| Node/TSX SSR cho tổng hợp và BGH | **72 PASS**, 0 fail/skip | `shcn-update-1209-r2-node.log` |
| TypeScript/Vite build | **PASS**, exit 0; còn cảnh báo bundle >500 kB hiện hữu | `shcn-update-1209-r2-build.log` |
| Chrome + React + PDF.js desktop 1280px | **16 PASS**, 0 fail; API hoàn toàn intercepted synthetic | `shcn-update-1209-r2-browser/report.json` và 12 ảnh |

Lệnh từ `ctsv`: Maven offline với `-Dtest=PhanCongTongHop*Test,ConsolidatedRepositoryGuardTest,BghSigning*Test` và `test`. Lệnh từ `ctsv/frontend`: `node --test tests/shcn-bgh-signing.test.mjs tests/shcn-consolidated-assignments.test.mjs`, `npm.cmd run build`; browser dùng script hiện có với `SHCN_BGH_UI_DESKTOP_ONLY=1`, `SHCN_BGH_UI_HOLD_ON_FAILURE=1`, `SHCN_BGH_UI_EVIDENCE=../target/shcn-update-1209-r2-browser`. Vite tạm tại port 5187. Đã xem ảnh danh sách/tiếp nhận CV, BGH và PDF rộng của Phó phòng; kiểm hành vi PDF/đối chiếu, chặn ký lặp, 409, mất kết nối, polling lỗi và đối soát đều PASS.

TDD tái hiện trước sửa: backend **36 ca/2 fail**, Node **72 ca/6 fail** do thiếu cờ Khoa mới và UI còn theo yêu cầu cũ; sau sửa các bộ tương ứng PASS. Đổi expectation về banner TEST/panel chỉ đọc có căn cứ từ nội dung task mới, không nới guard hay quyền.

**Không kết nối/ghi SQL, không chạy migration, không seed hoặc gọi CA thật trong lượt này.** Không cần migration bổ sung; file V77 đã có được giữ nguyên. SQL IT/HTTPS và mốc smoke CA DUT thật vẫn **NOT VERIFIED**, chưa có DB test riêng được cấp phép; không đánh dấu toàn bộ DoD hoàn tất. Lượt bảo trì ID 4 trước đó là phạm vi riêng, xem [báo cáo bảo trì](dev-v77-keep4-20261209.md).
