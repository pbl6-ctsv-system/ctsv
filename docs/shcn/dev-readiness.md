# SHCN Pha 1 — bàn giao backend và frontend

## SHCN-P2-02 — catalog và người tham gia Pha 2, 10/12/2026

Đã triển khai và áp V81 catalog thuần, Port/Adapter năm hàm, cấu hình ký hai bước tương thích Pha 1, gói DEV 1.5.0. **76 ca backend + 20 SQL IT thật + 83 kiểm tra PowerShell + 14 smoke HTTPS/SQL profile thật PASS**. Backup/verify, Flyway 81 và Hibernate validate PASS; 14 bảng SHCN và tám snapshot account/profile/ledger cũ giữ nguyên. Provision ba danh tính mới có ledger và lặp không tạo trùng/grant lại: `dev.shcn.sinhvien` (owner chọn giữ SV chung), `dev.loptruong`, `dev.thukykhoa`; năm account Pha 1 giữ nguyên. DEV đang chạy. Chưa kiểm fresh V1→V81, CA hai bước thật hoặc review độc lập; không coi full DoD đã nghiệm thu. [Bàn giao, dữ liệu, lệnh và bằng chứng](p2-02-20261210.md).

## SHCN-P2-01 — nền tảng DB Pha 2, 10/12/2026

Đã bổ sung V80, bốn Entity/bảng Pha 2, JSON hành chính và trigger khóa mẫu/đợt, bỏ hủy đợt, sửa xóa nháp và chặn kỳ đang chờ Phó phòng; đồng bộ cờ học kỳ/bộ lọc và OpenAPI 2.1.0. **307 ca unit/MockMvc/contract/metadata + 39 SQL IT trên SQL Server thật + 28 Node/SSR PASS, 0 fail/error/skip; build frontend PASS**. Theo yêu cầu owner, đã backup/verify rồi nâng `DEV2022/ctsv_dev` V78→V79→V80 bằng launcher; Flyway validate và Hibernate validate toàn CTSV PASS. Mười bảng SHCN cũ giữ nguyên hash/count; bốn bảng mới rỗng sau rollback fixture. Chưa kiểm fresh V1→V80 trên DB rỗng và review độc lập; không coi full DoD đã nghiệm thu. [Bàn giao, lệnh và bằng chứng](p2-01-20261210.md).

## Cập nhật UI quản lý đợt — 10/12/2026

Đã áp dụng `UPDATE_UI_QUAN_LY_DOT_SHCN.md`: học kỳ mới nhất mặc định/khóa tạo khi có đợt mở, filter cùng hàng, Xóa nháp tại danh sách có CAS/đối chiếu/refresh cờ; bỏ context và preview lớp phẳng trong chi tiết; thu gọn tab lịch và đủ tám cột tại 1280px. **69 Node/TSX SSR + 8 ca Chrome synthetic + 3 nhóm Chrome DEV REAL chỉ đọc PASS; build PASS**. Không API/backend/DB/seed/quyền/migration/deploy; 0 request ghi SHCN trong real smoke. [Chi tiết, phạm vi thật–mô phỏng và bằng chứng](round-ui-update-20261210.md).

## Seed dữ liệu CV-06/CV-07 — owner yêu cầu ngày 10/12/2026

Đã seed synthetic kỳ **2610** trên **DEV2022/ctsv_dev**: **2 LHP theo 2 GVCN của bản ký BGH ID 4/v2, 14 phòng, 241 lịch nguồn và 3 phiếu/3 chi tiết khóa**. Backup/verify, 28 hash bảo toàn khớp; seed lại no-op. **30 kiểm ngoại tuyến + 7 nhóm HTTPS/API/Chrome desktop REAL PASS**, không intercept, không ghi lịch. Manual đọc GVCN/phòng và bật Lưu đúng; giữ nguyên đợt ID 2/đối tượng/**0/3**. Không migration/reset/quyền/DEV deploy/CA. Engine ghi thật, SQL IT, Mốc chốt #2 đầy đủ/G8/UAT còn **NOT VERIFIED**. [Dữ liệu, hướng dẫn và bằng chứng](scheduling-seed-20261210.md).

## SHCN-CV-07 — Giao diện xếp lịch/xếp phòng desktop, 09/12/2026

Đã thêm tab lịch, tiến độ/polling, thống kê/lọc/phân trang server, chạy hai chế độ/retry giữ lịch thành công, manual tra phòng/GVCN với CAS và phục hồi mất phản hồi không replay; khóa cấu hình/mẫu khi chạy, Phó phòng chỉ đọc. **61 Node/TSX SSR + 9 ca Chrome desktop synthetic PASS; build PASS**. Không migration/SQL/seed/reset/DEV/CA. **Tìm mã phòng chưa được contract CV-06 hỗ trợ; REAL DEV Mốc chốt #2, SQL/CA/G8/UAT và full DoD còn NOT VERIFIED.** [Bàn giao, bằng chứng và giới hạn](cv07-20261209.md).

## SHCN-CV-06 — Engine xếp lịch hai vòng, worker và API, 09/12/2026

Đã thêm engine deterministic, chạy nền sau commit/khóa liên đợt, retry giữ lịch thành công và nới ngày tạm, manual CAS, tra phòng, watchdog 5 phút và contract 5 API; sửa tiến độ đợt hỗn hợp. **79 ca tập trung và 501 ca hồi quy backend PASS, 0 fail/error/skip**; 8 SQL/HTTPS IT biên dịch nhưng chưa chạy. Không migration/SQL/seed/reset/DEV/CA hoặc sửa UI. **SQL/concurrency/HTTP thật và full DoD còn NOT VERIFIED**, chưa có DB test riêng được cấp phép. [Chi tiết và bằng chứng](cv06-20261209.md); [contract cho CV-07](lich-hop-api.md).

## SHCN-CV-05 — Port/Adapter TKB và phòng học, 09/12/2026

Đã thêm Port Java thuần, JDBC adapter đọc TKB/ngày lễ/phòng/khóa phòng/occupancy SHCN chưa hủy, OPENJSON hàng loạt, snapshot phòng theo ngày và cấu hình scheduling có thể thay provider. Adapter chỉ đọc; mã giữ chỗ cục bộ do CV-06 lưu/nhả cùng lịch trong transaction có khóa. **25 ca CV-05 + 21 ca hồi quy PASS (46/46, 0 fail/error/skip)**; main/test compile PASS gồm 6 ca `LichHopAdaptersIT` chưa thực thi. Không migration/SQL/seed/reset/DEV/CA, không sửa UI. **SQL Server IT và full DoD còn NOT VERIFIED** vì chưa có DB test riêng được cấp phép. [Chi tiết, hợp đồng CV-06 và bằng chứng](cv05-20261209.md).

## Seed đối tượng CV-03/CV-04 — owner yêu cầu ngày 09/12/2026

Đã nối dữ liệu synthetic đúng kỳ **2610**: **2 khóa thường, 1 lớp trễ tiến độ, 10 hồ sơ/9 SV phù hợp**; giữ nguyên phân công BGH **ID 4/v2/CO_HIEU_LUC** và nguồn Khoa. Script riêng `seed-round-audiences.ps1` v1.0.0 có guard, backup/verify, transaction/audit/ledger; chạy lần hai không ghi trùng. **API và Chrome desktop REAL PASS**: hết lỗi ánh xạ, hiển thị ba đối tượng, nhập ngày/hình thức, tổng ba lớp và Lưu nháp khả dụng. Chưa lưu đợt mới, chưa kiểm SQL IT/CA hoặc dữ liệu xếp lịch CV-05/06/07. Không chạy migration/cấp quyền. [Dữ liệu, lệnh và bằng chứng](round-audience-seed-20261209.md).

## Bảo trì đợt cũ trước V78 — owner cho phép xóa, 09/12/2026

Sau lỗi migrate của owner, đã backup/verify và xóa đúng đợt NHAP ID **1**, **4** đối tượng, **1** mẫu/**5** mục cũ; chưa có lịch. SQL đọc lại xác nhận tất cả bằng 0 và một audit bảo trì. Giữ nguyên toàn bộ phân công/nguồn Khoa, gồm ID **4** hiện **CO_HIEU_LUC**, Flyway history và trạng thái/definition của các trigger. **Chưa chạy lại migration**; V77 thành công, V78 vẫn chưa áp. [Bằng chứng và công cụ](v78-legacy-cleanup-20261209.md). Đây là SQL maintenance được owner giao riêng, không thay kết quả kiểm mô phỏng CV-03/CV-04 phía dưới.

## SHCN-CV-03 / SHCN-CV-04 — 09/12/2026

Đã refactor Đợt/Đối tượng/Mẫu biên bản, gắn cố định phân công BGH, đồng bộ lớp và giữ lịch hợp lệ, xóa nháp có If-Match, R5 nguồn độc lập; cập nhật giao diện DUT desktop và contract 2.0.0/13 operation. **212 backend unit/MockMvc/contract/metadata + 63 Node PASS; build PASS; 3 luồng Chrome desktop synthetic PASS**, ca CV kiểm bổ sung preview Online PASS. V78 **chỉ lưu file**, giữ V1–V77; có guard đợt cũ cần reconciliation. Không SQL/migration/seed/reset/CA hoặc nâng DEV trong lượt này. SQL IT chỉ biên dịch; SQL thật/G8/UAT **NOT VERIFIED**, chưa đủ full DoD. [Chi tiết và lệnh kiểm](cv03-cv04-20261209.md).

## Điều chỉnh task lần tiếp theo — 09/12/2026, sau bản 14:16

Đã thêm dấu hiệu Khoa có bản cập nhật mới so với bản hiệu lực; bỏ banner bản đang xử lý thừa; bỏ cảnh báo TEST/email chứng thư ở UI BGH; ẩn hoàn toàn cột ký với Chuyên viên/Phó phòng để PDF rộng 100%, giữ chuyển bản ký/gốc và phục hồi lỗi đọc. **122 backend + 72 Node + 16 browser desktop synthetic PASS; build PASS** trong lượt này. Không chạy migration/SQL/DEV/CA thật, không cần SQL mới; V77 giữ nguyên. SQL/CA thật chưa được kiểm. [Chi tiết, lệnh và bằng chứng](assignment-update-20261209.md#điều-chỉnh-tiếp-theo--bản-task-cập-nhật-lúc-1416-ngày-09122026).

## Bảo trì sau lỗi V77 — owner chọn giữ ID 4, 09/12/2026

Đã sao lưu/verify và xử lý dữ liệu trùng trên `DEV2022/ctsv_dev`: giữ nguyên ID **4** chờ BGH; ID **2/5** chuyển `BI_TRA_LAI` với review/audit bảo trì, giữ lịch sử/PDF/nguồn. Đọc lại xác nhận chỉ ID 4 còn trong luồng năm 2026–2027 và không còn nhóm năm trùng. **Chưa chạy lại migration**; V73–V76 đã thành công từ lệnh owner chạy, V77/index vẫn chưa áp. [Bằng chứng, backup và phạm vi bảo trì](dev-v77-keep4-20261209.md).

## Cập nhật task TK-01 đến BGH-02 — 09/12/2026

Đã đồng bộ code/contract theo nội dung task mới: chặn tổng hợp trùng/không đổi nguồn Khoa, visibility theo trạng thái cho PP/BGH, giao diện theo vai trò, hai tab Chuyên viên và nhập liệu Trưởng khoa. **193 ca backend + 90 ca Node + 14 ca browser desktop synthetic PASS; build frontend PASS**. V77 chỉ lưu file, **không chạy migration/nâng DEV hoặc kết nối SQL** theo giới hạn trực tiếp của owner. SQL/CA thật và full DoD còn NOT VERIFIED. Xem [bàn giao ngày 09/12](assignment-update-20261209.md); các mục bên dưới là lịch sử tại thời điểm thực hiện, không thay bằng chứng mới.

## Cập nhật SHCN-BGH-02 — 03/12/2026

Đã triển khai UI BGH xem PDF, chọn vùng/ký/đối soát, polling và đồng bộ hiệu lực theo contract BGH-01. **86 test tập trung, build và 11 ca browser synthetic PASS**, có ảnh 1280px/390px. Xem [bàn giao frontend BGH-02](bgh-frontend-20261203.md).

**DEV hiện đang dừng:** đã fetch/đối chiếu main, build JAR mới không migrate; launcher từ chối start vì DEV thiếu **V73–V76 (Học bổng)**. Không bypass hoặc áp migration; chưa gọi CA hay ghi nghiệp vụ thật trong lượt BGH-02. Mốc smoke toàn luồng TEST CA vẫn **BLOCKED/NOT VERIFIED**, chưa đủ DoD; các kết quả DEV cũ bên dưới không thay thế kết quả này.

## Cập nhật SHCN-BGH-01 — 03/12/2026

Đã bổ sung backend hồ sơ ký BGH, consent/worker/lease/đối soát, xác minh PDF và transaction kích hoạt hiệu lực/thay thế cùng năm. Contract tổng hợp hiện có 16 operation. Chủ dự án xác nhận chưa có DB test riêng; SQL/HTTPS IT chỉ được chuẩn bị, chưa chạy. Xem [bàn giao BGH-01, cấu hình, kết quả và giới hạn kiểm chứng](bgh-signing-20261203.md). Các mục CV/PP và bằng chứng DEV bên dưới giữ nguyên theo từng lượt thực thi, không chứng minh luồng ký BGH mới đã chạy trên DEV.

Ngày 03/12/2026. Phạm vi do owner xác nhận trong phiên: triển khai đầy đủ backend CV-01 trước PP-01 trên workspace hiện tại. Owner xác nhận **chưa có DB test riêng**; không kết nối SQL, chạy migration, nâng DEV hoặc provision tài khoản trong lượt này.

## Mã nguồn và contract

- `phancongtonghop/controller/PhanCongTongHopController`: 12 endpoint thuộc `/api/shcn/phan-cong-tong-hop`, gồm năm học, tình hình khoa, danh sách/chi tiết, tìm kiếm lớp có phân trang SQL, tạo/kế thừa/sửa/xóa nháp, đồng bộ khoa, trình Phó phòng, xác nhận và trả lại.
- Root và nguồn khoa dùng Entity hiện có, JPA kết hợp SQL Server khóa/CAS; flush trước SQL native, clear sau trigger. Adapter Foundation/IAM chỉ đọc, kiểm quyền trong cả Auth và Foundation, grant SHCN còn hiệu lực với `don_vi_id IS NULL`.
- Trình gồm hai transaction riêng: khóa root/kiểm độ phủ/chốt hash dữ liệu → render PDFBox và `ManagedFiles.store` ngoài transaction → kiểm lại token, nguồn khoa, lớp hoạt động và hash → tạo hồ sơ, khóa nội dung, đổi trạng thái và audit nguyên tử. Mọi `ManagedFiles.describe`, kể cả metadata trả về từ GET, đều chạy sau transaction nghiệp vụ.
- Phó phòng xác nhận: kiểm PDF sẵn sàng ngoài transaction, sau đó kiểm lại root/document và quyền; review, yêu cầu ký `prepared`, bước BGH `waiting`, root `CHO_BGH_KY` và audit nằm cùng transaction. `sp_getapplock` cùng `NOT EXISTS` chống trùng yêu cầu trong adapter `ctsv-shcn-bgh-pc-v1`. Bước ký chưa gắn người ký; không gọi CA. Trả lại ghi lý do và lịch sử, giữ bản `BI_TRA_LAI` khóa cứng.
- `ShcnTongHopFileReadPolicy` kiểm liên kết hồ sơ và quyền hiện hành; chặn tải qua quyền sở hữu upload khi quyền SHCN đã bị thu hồi. Tệp ngoài SHCN tiếp tục do policy của module sở hữu xử lý.
- Contract OpenAPI 3.1 và catalog 11 cột: `src/test/resources/shcn/phan-cong-tong-hop.openapi.json`. Dùng `loai_van_ban = phan_cong_gvcn_tong_hop` theo bảng chi tiết CV-01; mục D.2 của task ghi một nhãn uppercase khác. Schema `dbo.van_ban` thực tế không có cột `trang_thai`, nên không ghi cột này. Không đổi DDL `dbo.*` hoặc migration hiện có.

Nguồn SIS dùng chung cấu hình hiện có `ctsv.shcn.phan-cong-khoa.source-code`. Chuẩn bị yêu cầu ký cần `ctsv.shcn.signing.enabled=true`, `mode=TEST|PRODUCTION`, `provider-id` dương có trong danh mục hệ thống đang hoạt động và `category-id` UUID. Chứng thư/email BGH chỉ giải quyết ở task ký thực tế; không dùng email của Phó phòng để chuẩn bị bước BGH.

## Bằng chứng kiểm chứng

Cwd `G:\26-27\PBL6-CTSV\ctsv`, Java 21.0.8, Maven 3.9.16 từ cache wrapper. Đã chạy test tập trung qua `mvn.cmd -o -Dmaven.repo.local=<cache người dùng> test "-Dtest=PhanCongTongHop*Test,PhanCongSigningOptionsTest,PhanCongPdfGeneratorTest"`.

Kết quả: **59 ca, 0 failure/error/skip**, 8 suite. Log: `target/shcn-tong-hop-unit.log`; XML: `target/surefire-reports/TEST-pbl6.ctsv.shcn.*.xml` của các suite đã chọn. Toàn bộ main/test source, gồm hai SQL IT, đã biên dịch. Không chạy full suite các module khác.

| Lớp kiểm | Ca | Phần thật / giả |
|---|---:|---|
| `PhanCongTongHopServiceTest` | 5 | Coverage thuần: lớp thường/rèn luyện, thiếu khoa/lớp, nguồn thay thế, sai khoa, trường rỗng |
| `PhanCongTongHopWorkflowTest` | 19 | Transaction demarcation Spring thật; repository/identity/storage mock; kiểm thay đổi dữ liệu/quyền giữa hai pha, lỗi upload, CAS, lịch sử, ranh giới tệp và quyền tải |
| `PhanCongTongHopRequestsTest` | 10 | JSON/Unicode/Base64/độ dài UTF-16/query thật, không DB |
| `PhanCongTongHopControllerTest` | 10 | MockMvc, request validator và service thật; Auth/SQL/storage mock; so response với JSON Schema OpenAPI |
| `PhanCongTongHopContractTest` | 1 | 12 operation, quyền và catalog 11 cột |
| `PhanCongTongHopPdfGeneratorTest` | 2 | PDFBox/font Unicode thật, trích xuất tiếng Việt/nhóm khoa/chữ ký và phân trang ghi chú dài |
| `PhanCongPdfGeneratorTest` | 3 | Hồi quy renderer cũ sau tái sử dụng bộ font |
| `PhanCongSigningOptionsTest` | 9 | Cấu hình hai mode thật, chuẩn bị bước chưa gắn BGH, lỗi mode/provider/category; không gọi CA |

Lượt đầu kiểm độ phủ thất bại biên dịch vì chưa có DTO/policy, sau triển khai đã xanh. Lượt mở rộng phát hiện mock boxed `Long` mặc định là 0 ở predecessor; đã sửa fixture thành `null` đúng schema và giữ nguyên assertion contract, chạy lại MockMvc rồi chạy cả tập trên. Không sửa expected để bỏ qua lỗi.

## Gate chưa đạt và cách chạy tiếp

**NOT VERIFIED:** SQL Server/Flyway validation, Hibernate `ddl-auto=validate`, SQL CAS/trigger/rollback, HTTPS với Auth/RBAC/DB thật, private storage thật, launcher DEV và kiểm độc lập G8. Hai task chưa đạt DoD đầy đủ. Không đánh dấu SQL IT PASS bằng kết quả mock. UI thuộc CV-02/PP-02, không triển khai trong lượt backend này.

Đã chuẩn bị `PhanCongTongHopHttpIT` và `PhanCongTongHopApprovalIT`. Chúng dùng Boot HTTPS, Auth/Foundation/JPA/SQL thật; chỉ private storage là test double trong bộ nhớ. Bao phủ nhận bản khoa thiếu → chốt TK-01 tự cập nhật tổng hợp → trình PDF, xóa nháp, duplicate draft, phân quyền, quyền đọc tệp/thu hồi quyền người upload, trả lại và kế thừa v2, xác nhận tạo đúng một request/step/review, replay và rollback tất cả khi audit lỗi. Không tự skip, migrate/create/clean/reset hoặc fallback DEV.

Owner cần chuẩn bị/cấp phép riêng DB với:

- Tên `ctsv_shcn_tonghop_test_<suffix>`; biến `SHCN_TONG_HOP_TEST_DATABASE` đúng tên này.
- Instance `DEV2022`, biến `P00_SQL_PORT` là cổng vừa xác minh; Windows integrated authentication và DLL tương ứng driver đã cấu hình theo runbook hiện có.
- Owner DB trùng Windows login hiện hành, compatibility 160, collation `Vietnamese_100_CI_AS_SC`.
- Database extended property `shcn_tong_hop_owner = SHCN-CV-01,SHCN-PP-01`.
- Migration hiện có được owner áp riêng đến V71; các IT chỉ validate history rồi ghi fixture synthetic của chính lần chạy.

Sau khi có DB được phép, từ `ctsv` chạy Maven với `test-compile failsafe:integration-test failsafe:verify "-Dshcn.test.enabled=true" "-Dit.test=PhanCongTongHopHttpIT,PhanCongTongHopApprovalIT"`. Đây là lệnh **chưa chạy**. Thu báo cáo `target/failsafe-reports`, kiểm đúng số ca và tiếp tục private storage/DEV cùng kiểm độc lập trước nghiệm thu.

## SHCN-CV-02 — giao diện Chuyên viên tổng hợp phân công

Đã triển khai route `/shcn/phan-cong-tong-hop`, deep link `?tongHopId=...`, tích hợp trong nhóm menu Phân công và `ShcnWorkspace`. App probe `GET /api/shcn/phan-cong-tong-hop?page=0&size=1`; menu/route chỉ mở khi backend trả capability đọc. Truy cập trực tiếp khi thiếu quyền dùng `StateView forbidden`; lỗi probe có đường thử lại.

Màn hình danh sách hiển thị tiến độ khoa/lớp với số liệu cụ thể, ba metric lọc khoa, các lớp thiếu và danh sách phiên bản có bộ lọc/phân trang. Bản nháp được kiểm bằng truy vấn `NHAP` riêng để vẫn chặn tạo trùng khi nháp nằm ngoài trang hoặc bộ lọc đang xem. Modal hỗ trợ tạo mới/kế thừa cùng năm học, chọn nguồn đã khóa, học kỳ tùy chọn và ghi chú; xóa nháp có xác nhận tác động.

Chi tiết có ba tab nguồn khoa, lớp–GVCN và PDF. Các dòng lớp–GVCN chỉ đọc, tìm kiếm/phân trang phía server; danh sách Khoa bên trái theo mẫu prototype, reflow một cột tại 760px. Nguồn mới hơn có cảnh báo và nút đồng bộ; trình Phó phòng kiểm capability, độ phủ và nguồn hiện hành, xác nhận phạm vi, khóa thao tác lặp khi đang sinh PDF. PDF dùng đúng `shared/ui/pdf/PdfViewer`, không remount theo rowversion. Có slot `actionPanel` để các task PP-02/BGH-02 tích hợp sau, chưa tạo nút xác nhận/trả lại/ký trong CV-02.

Mỗi lệnh ghi có latch chặn gửi lặp và đợi đọc đủ chi tiết, danh sách cha, bản nháp và độ phủ trước khi thông báo thành công. Kết quả đọc cũ bị hủy/bỏ qua; lỗi 409, lỗi mạng hoặc kết quả chưa rõ khóa ghi đến khi đọc lại. Thay đổi chưa lưu được giữ khi lỗi và có xác nhận trước khi bỏ để đọc bản mới/quay lại. Không dùng reload trang, token storage hoặc transport/Auth riêng.

Owner đã xác nhận trong phiên cho phép tái sử dụng `/api/shcn/tra-cuu/hoc-ky`. Bộ chọn chỉ cho chọn học kỳ cùng năm học, hỗ trợ tìm/phân trang theo contract sẵn có, không tự tạo mã hay thêm endpoint backend. Nếu lookup chưa có quyền/sẵn sàng, hiển thị rõ và vẫn cho tạo bản không gắn học kỳ. Không thêm dependency hoặc đổi AppShell/theme, backend/migration trong lượt CV-02.

Hai giới hạn dữ liệu được giữ rõ trên UI: DTO chưa có tên hiển thị người tổng hợp/xác nhận nên không in UUID thay tên; số lớp tại thanh Khoa được ghi rõ là lớp **đang hoạt động**, còn tổng kết quả của bảng lớp–GVCN lấy từ đúng tập nguồn đã gắn và phản hồi phân trang server. Không suy số lớp lịch sử từ một trang kết quả.

### Kiểm chứng CV-02 — 03/12/2026

Cwd `ctsv/frontend`, Node 22.14.0, npm 10.9.2, TypeScript 5.9.3, Vite 7.1.12, React 19.2.0 theo lockfile hiện có.

- `node --test tests/shcn-consolidated-assignments.test.mjs`: **20/20 PASS**, 0 fail/skip. Kiểm sáu trạng thái/tone, điều kiện trình, quyền, bản nháp ngoài bộ lọc, payload/Unicode, lookup học kỳ được phép, probe backend, API không retry ghi, đồng bộ snapshot và SSR từ các component thật.
- `node --test tests/shcn-consolidated-assignments.test.mjs tests/shcn-assignment-ui.test.mjs tests/shcn-faculty-access.test.mjs tests/shared-pdf.test.mjs`: **44/44 PASS**, 0 fail/skip. Log `target/shcn-cv02-focused.log`; log riêng task `target/shcn-cv02-node.log`.
- `npm.cmd run build`: **PASS**, TypeScript không lỗi; Vite còn cảnh báo chunk ứng dụng lớn hơn 500 kB, không đổi cấu hình để ẩn cảnh báo. Log `target/shcn-cv02-build.log`.
- Bộ trên thêm `tests/module-navigation.test.mjs`: **56 ca, 52 PASS, 4 FAIL**, log `target/shcn-cv02-regression.log`. Bốn ca navigation cũ loại mục `mghp-inbox` khỏi expected trong khi source đã có fallback `ctsvIdentity`. Export đúng module/navigation test/Auth helper của **HEAD `198ee01`** ra `target/shcn-cv02-baseline` rồi chạy lại: **12 ca, 8 PASS, đúng 4 FAIL cùng tên**, log `target/shcn-cv02-baseline-navigation.log`. Giữ nguyên behavior/expected các ca lỗi nền; chỉ thêm entry SHCN mới vào manifest navigation test. Không tuyên bố toàn bộ regression PASS.
- `git diff --check` và kiểm whitespace các file CV-02 sạch. Bộ SSR ban đầu lỗi do TypeScript giữ cú pháp ESM khi nạp `.mjs`; đã sửa loader kiểm thử dùng tên `.ts` ảo để biên dịch đúng CommonJS, giữ nguyên assertion UI. Build ban đầu phát hiện kiểu trả về DELETE 204 và JSDoc source nullable; đã sửa adapter/model, không nới TypeScript.

Phần thật trong kiểm chứng: model, adapter với transport giả có assertions, TSX render SSR, JSON payload, router model, shared PDF helper và TypeScript/Vite build. **Chưa kiểm browser/ảnh desktop-mobile, tài khoản DEV, HTTP/SQL/storage thật hoặc thao tác người dùng thực**. Theo CV-02 §8, không mở Playwright ở task trung gian; smoke toàn luồng và review ảnh gộp tại **SHCN-BGH-02**. Gate backend SQL của CV-01/PP-01 vẫn chưa đạt như phần bàn giao trước; không dùng kết quả frontend để thay nghiệm thu đó.

## Bổ sung theo yêu cầu xem dữ liệu mô phỏng — 03/12/2026

Đã kiểm trực tiếp SQL `ctsv_dev`/`DEV2022`, đúng owner, compat160 và collation. `sys.columns` xác nhận `shcn.shcn_danh_sach_phan_cong_tong_hop.ma_hoc_ky` là `varchar(32) NULL`. Bản tổng hợp ID 1 lưu `2610`, JOIN đúng nguồn `DEV-SIS-SYNC` vào `dbo.hoc_ky` ra “Học kỳ 1 năm học 2026-2027”; `2620` là học kỳ 2. Backend kiểm mã học kỳ/năm học/nguồn trong `kiemTraHocKy` trước khi tạo/lưu. Đã đổi tất cả nhãn UI “Học kỳ ngữ cảnh” thành “Học kỳ”, giữ giá trị DB.

Đã chạy tool có guard/audit/ledger `tools/dev/shcn/seed-consolidated-coverage.ps1`: tạo nguồn synthetic Khoa B ID 16, phiên bản 1, 1 dòng lớp và thêm 1 liên kết vào tổng hợp NHAP ID 1. Khoa A có nguồn ID 14 sẵn đủ 2 lớp; nháp Khoa A ID 15 được fingerprint trước/sau và giữ nguyên. Seed lần hai tạo 0 bản/0 liên kết. Không sửa học kỳ, ghi chú, quyền hoặc schema; không chạy migration.

Kiểm API thật sau seed phát hiện còn 5 lớp mẫu `DEV-CV03-*` có `khoa_quan_ly_id=NULL`. Thống kê SQL ban đầu theo các Khoa có lớp chỉ đếm 3 lớp, trong khi backend kiểm toàn nguồn là 8. Owner đã chọn **“chỉ view các lớp đã có khoa quản lí thôi”** thay vì sửa 5 lớp này. `managedFacultyView` vì vậy chỉ lọc phần hiển thị, tính lại số liệu và danh sách thiếu theo các Khoa hợp lệ, giữ nguyên dữ liệu gốc cùng `canSubmit`/`duDieuKienTrinh` do backend trả. UI hiện 2/2 Khoa và 3/3 lớp có Khoa quản lý; backend vẫn chặn trình ở mức 3/8 lớp và UI có giải thích phạm vi. Không bỏ kiểm tra lớp chưa có Khoa hoặc giả lập quyền trình.

Kiểm chứng mới:

- `node --test tests/shcn-consolidated-assignments.test.mjs`: **23/23 PASS**, gồm 3 ca bổ sung về lọc lớp có Khoa, giữ điều kiện trình và ẩn mã lớp ngoài phạm vi; log `target/shcn-managed-faculties-node.log`.
- `npm.cmd run build`: **PASS**, log `target/shcn-managed-faculties-build.log`; cảnh báo chunk >500 kB còn nguyên.
- Chrome headless qua `frontend/e2e/shcn-consolidated-preview-dev.mjs`: **4 nhóm kiểm PASS** trên DEV thật `https://127.0.0.1:5173`, đăng nhập account synthetic `dev.chuyenvien`, đọc API/SQL thật. Kiểm menu, năm học, 2/2 Khoa gửi đủ, 3 dòng lớp–GVCN, học kỳ `2610`, nhãn mới, ẩn nhóm lớp chưa có Khoa và giữ chặn trình. Mobile 390px không tràn ngang toàn trang. Đây là lượt preview được owner yêu cầu riêng; không gửi lệnh lưu/trình/upload/ký qua UI.
- Đã xem ảnh desktop tổng quan/chi tiết và mobile. Bằng chứng: `target/shcn-full-coverage-preview/report.json`, `all-faculties-overview.png`, `all-faculties-detail.png`, `all-faculties-classes.png`, `all-faculties-mobile.png`. Mật khẩu chỉ truyền qua bộ nhớ process, không ghi token/browser storage state.

Lượt preview này xác minh phần đọc/UI trên DEV; không thay các gate SQL IT riêng, rollback phê duyệt, PDF upload/ký thật và kiểm độc lập còn thiếu ở các task trước. Bốn lỗi baseline navigation đã ghi ở trên không thuộc thay đổi nhãn/phạm vi này.
# Bảo trì dữ liệu theo yêu cầu owner — 03/12/2026

## Tài khoản lãnh đạo SHCN — seed DB theo yêu cầu trực tiếp owner 03/12/2026

Sau lượt PP-02 thiếu credential, owner yêu cầu seed trực tiếp DB cả Phó phòng và Phó Hiệu trưởng rồi bàn giao username/password. SQL read-only xác nhận **hai account chưa tồn tại**, không phải mật khẩu sai của account đang có. Đã thêm gói `tools/dev/shcn/seed-leader-accounts.ps1` v1.0.0 và helper hash Java DEV, kiểm đúng checkout/DEV2022/ctsv_dev/owner marker/compat/collation/Auth V6/SHCN V70–71, tạo trong một transaction có app lock:

- `dev.phophong`: account `6b376ce1-51d3-4f4f-aaa5-70470ff1a21f`, user 7, global scope 7, role `CTSV_USER` + `shcn_pho_phong`.
- `dev.bgh`: account `fa060a5a-83b7-4648-806a-92c635966276`, user 8, global scope 8, role `CTSV_USER` + `shcn_pho_hieu_truong`.

Hash mật khẩu dùng `AuthCredentials` Argon2id của ứng dụng; mật khẩu ngẫu nhiên riêng, lưu DPAPI ngoài repo để bàn giao theo yêu cầu, không ghi plaintext/hash/token vào tài liệu. Có Auth audit `ACCOUNT_CREATED`/`ACCOUNT_ROLE_GRANTED`, Shared audit `SHCN_DEV_LEADER_ACCOUNT_SEEDED` và ledger `shcn_dev_leader_accounts_v1`. Không sửa tài khoản/quyền cũ, không sửa catalog/schema/Flyway/SIS, không tự tái cấp quyền bị thu hồi. Chạy `seed` lần hai giữ nguyên account/user/scope IDs và không reset mật khẩu.

**HTTPS REAL PASS:** login cả hai `200`, `GET /api/shcn/phan-cong-tong-hop?page=0&size=1` cả hai `200`. Phó phòng: canRead/canConfirm=true, canPrepare/canSubmit/canSign=false. Phó Hiệu trưởng: canRead/canSign=true, canPrepare/canSubmit/canConfirm=false. Tiền điều kiện login 401 của PP-02 ở mục lịch sử bên dưới đã được giải quyết. Chưa thao tác xác nhận/trả lại/ký hoặc chạy Playwright, không dùng kiểm account này để kết luận full DoD UI/BGH.

## SHCN-PP-02 — Frontend Phó phòng xác nhận / trả lại — 03/12/2026

Đã triển khai trong `features/shcn/` theo task PP-02 và UI Kit hiện có. Không thay backend, API contract, DB, quyền, Shared PDF hoặc account. Adapter bổ sung `confirm(id, expectedVersion, ghiChu)` và `returnToSpecialist(id, expectedVersion, lyDoTraLai)` đúng hai API PP-01. Payload chỉ có CAS token và nội dung ghi chú/lý do, không sửa nguồn Khoa hoặc GVCN.

Danh sách mặc định lọc **Chờ tôi xác nhận** khi scope probe trả `canConfirm=true`; chỉ áp mặc định một lần, không ghi đè lựa chọn lọc sau mỗi lần đọc lại. Chip `aria-pressed` cho phép bật/tắt bộ lọc. Trang giao quyền bằng giao của capability mới nhất từ scope probe và cờ trên chi tiết; Phó phòng không thấy tạo/lưu/đồng bộ/xóa/trình hoặc ký số. Banner mời mở/xóa nháp chỉ dành cho tài khoản có `canPrepare`.

Chi tiết bản chờ Phó phòng tự mở tab PDF; `DeputyApprovalActions` nằm ở cột phải theo grid `minmax(0,1.65fr) minmax(320px,1fr)`, về một cột ở <=960px. Card có năm học, phiên bản, số Khoa/lớp, người trình. Contract hiện chỉ có mã tài khoản `maNguoiTongHop`, nên hiển thị đúng giá trị nhận được, không tự tạo tên người hoặc API tra cứu ngoài scope.

Xác nhận có ghi chú tùy chọn; trả lại bắt buộc lý do non-blank và tối đa 4000 UTF-16 code units theo validator backend, hiển thị bộ đếm và lỗi inline. Modal dùng primitive `Modal`, `ReasonField`/`Textarea`, `Button` chuẩn. Giữ nội dung/modal khi lỗi; khóa khi busy/blocked/409 hoặc khi version, ID bản tổng hợp hay tệp đã khác snapshot mở hộp thoại. Không tự nhận dữ liệu mới vào lệnh cũ. Lỗi `503 SIGNING_CONFIGURATION_REQUIRED` có Banner danger, giải thích cấu hình ký và trạng thái vẫn chờ. Không tự retry. Trong khi hộp thoại đang mở, chặn rời trang và bỏ qua tự refresh khi đổi tab trình duyệt để không mất lý do đang soạn. Sau ghi, đọc lại cả chi tiết/token, list, coverage và nháp; chi tiết kết quả vẫn hiện dù bản vừa rời khỏi hàng đợi chờ xác nhận.

Kiểm thử từ cwd `ctsv/frontend`, Node runner/TSX SSR và HTTP adapter doubles: `node --test tests/shcn-consolidated-assignments.test.mjs tests/shcn-assignment-ui.test.mjs` **44/44 PASS, 0 fail/skip** (37 ca tổng hợp + 7 UI Kit), log `ctsv/target/shcn-pp02-tests.log`. Có 5 ca mới đỏ trước khi triển khai (24 cũ PASS), log `shcn-pp02-red.log`. `npm.cmd run build` PASS TypeScript/Vite, log `shcn-pp02-build.log`; chỉ cảnh báo chunk >500 kB có từ trước. `git diff --check` PASS. Đây là unit/SSR/adapter, không phải browser hay SQL/HTTP thật cho thao tác duyệt.

Thử đọc capability trên DEV bằng tài khoản `dev.phophong` với preset được package DEV hiện hữu sử dụng trả **401 ngay tại login**; chưa gọi được API danh sách/chi tiết với tài khoản này. Không kết luận account không tồn tại hoặc tự reset mật khẩu/cấp quyền. Report nguyên trạng FAIL tiền điều kiện đăng nhập tại `target/shcn-pp02-read-access-report.json`; chưa xác minh Phó phòng và ca âm tính Chuyên viên bằng tài khoản thật trong lượt này. Không ghi dữ liệu nghiệp vụ. Không chạy Playwright riêng theo yêu cầu task; smoke hai hành trình, desktop/mobile và ảnh thực tế dành cho mốc BGH-02 khi có credential hợp lệ. Chưa đánh dấu đầy đủ DoD hành trình chạy thật.

## Bổ sung CV-01/CV-02: xem PDF trước khi gửi — 03/12/2026

Nguồn: yêu cầu trực tiếp owner và thể thức PDF mới trong `NGHIEP_VU/phan-tich-nghiep-vu-shcn.md`, task `SHCN-CV-01`. Đã đồng bộ hai tài liệu với luồng mới và OpenAPI/catalog 13 operation. `POST /api/shcn/phan-cong-tong-hop/{id}/xem-truoc-pdf` dùng permission submit, strict `Lenh { expectedVersion }`; kiểm Auth/scope trước parse/lookup, kiểm CAS/NHAP/nguồn/100% lớp, render và `ManagedFiles.store` ngoài SQL TX, kiểm lại snapshot rồi gắn hồ sơ bằng CAS/audit nhưng giữ NHAP. Không thay DDL/migration/quyền/Entity Foundation. `tepGoc` ở nháp chỉ được trả nếu hash còn khớp phiên bản mẫu, dữ liệu nguồn và tên tham chiếu. Trình Phó phòng bắt buộc có preview hợp lệ (`SHCN_CAN_XEM_TRUOC_PDF` nếu thiếu/cũ), kiểm readiness tệp ngoài TX và kiểm lại quyền/CAS/hash/hồ sơ trước chuyển trạng thái; dùng nguyên tệp xem trước, không sinh/upload lần hai.

PDF dùng font serif tiếng Việt, hai cột đầu trang và gạch chân, ngày Đà Nẵng in nghiêng, tiêu đề/năm học/học kỳ tùy chọn, Kính gửi BGH và lời dẫn. Từng Khoa đánh số La Mã, bảng `STT | Họ tên GVCN | Lớp`, không mã cán bộ/ghi chú, lặp header khi sang trang, tổng mỗi Khoa/toàn trường in nghiêng. Góc phải cuối trang có `KT. HIỆU TRƯỞNG / PHÓ HIỆU TRƯỞNG / (Ký và ghi rõ họ tên)` và 90pt trống, không họ tên cá nhân in cứng. Đã kiểm text/toạ độ/phân trang và mở ảnh từ PDF sinh thật.

FE tái sử dụng `PdfViewer` và UI Kit hiện có; không sửa Shared PDF. Nút đầu tiên **Xem trước PDF để trình**, tạo xong tự mở tab PDF. Chuyên viên xác nhận đã xem nội dung trước khi nút trình được bật. Thay đổi version/file/dirty/blocked xóa xác nhận đã xem; modal gửi gắn với đúng version và ID tệp đã xem. Sau ghi đọc lại đầy đủ snapshot; xung đột/lỗi không retry mù.

Kiểm chứng từ cwd `ctsv`: Java 21.0.8/Maven 3.9.16 cache offline, `test -Dtest=PhanCongTongHop*Test,PhanCongSigningOptionsTest,PhanCongPdfGeneratorTest`: **68 test, 0 failure/error/skip**, log `target/shcn-preview-backend.log`; gồm HTTP MockMvc, persistence/storage mock và render PDFBox thật, không phải SQL IT. Frontend Node **24/24 PASS** (`target/shcn-preview-frontend-tests.log`) và `npm.cmd run build` PASS (`target/shcn-preview-frontend-build.log`, chỉ cảnh báo kích thước chunk có từ trước). Đã tái hiện lỗi mẫu cũ bằng assertion mới trước khi sửa (`target/shcn-pdf-update-red.log`).

DEV thực tế: build lại bằng `dev.ps1 build` không migrate/seed. `dev-shcn.ps1 start` bị lỗi guard vốn có: manifest yêu cầu version 71 nhưng script kiểm cùng tên file V70. Không sửa package/manifest/history để né lỗi. Dùng launcher chung qua wrapper local `target/shcn-start-preview-dev.ps1` có kiểm đúng database/owner/source và chính xác V68/V70/V71, tải cấu hình SHCN hiện hữu rồi `dev.ps1 start`; launcher vẫn validate toàn bộ Flyway/pending migrations và Hibernate `ddl-auto=validate`, trả READY ở FE5173/BE8443. Đây là fallback chạy DEV; lỗi tooling gói seed vẫn cần xử lý riêng.

Bản ID 2 hiện đã `CHO_PHO_PHONG_XAC_NHAN`; không đổi lại nháp hoặc sửa PDF của bản này. Để owner xem mẫu mới, tạo nháp synthetic ID **3**, phiên bản **2**, năm `2026-2027`, học kỳ `2610`, gom nguồn A14/B16; tạo tệp PDF **13** (85.881 bytes), giữ **NHAP**. Kiểm HTTPS thật bằng `dev.chuyenvien`, download qua business file policy, SHA-256 `40cd4b0b9a1d1876e90ee451ffadce70375cad1083ffabadb29abc12a23aa5e6` khớp metadata, read-back cùng tệp/trạng thái. Report `target/shcn-preview-dev-report.json` PASS; PDF/ảnh `target/shcn-preview-dev-real.pdf` và `.png` đã kiểm. Lượt đầu script thiếu CSRF bị chặn login, lượt sau không tìm thấy nháp vì ID2 đã gửi; không ghi dữ liệu ở hai lượt đó. Lượt cuối tạo nháp/preview thành công một lần, không gửi/duyệt/ký.

Chưa chạy Playwright riêng theo mốc quota của task; chưa chạy SQL IT vì chưa có DB test riêng. Không kết luận full DoD hoặc toàn luồng Phó phòng/BGH PASS từ kiểm preview HTTPS/storage thật này. Các mục/bằng chứng cũ bên dưới là lịch sử và không thay thế kết quả mới.

Owner tiếp tục yêu cầu xóa năm lớp chưa có Khoa. Đã chạy `tools/dev/shcn/remove-orphan-classes.ps1 -Action plan`, sau đó `-Action delete` trên `DEV2022/ctsv_dev`: xóa đúng ID 2–6, giữ 10 SV mẫu, gỡ 10 liên kết lớp hiện tại và 10 mã lớp projection cổng SV, xóa 2 phân lớp rèn luyện phụ thuộc. Có transaction, audit `SHCN_DEV_ORPHAN_CLASSES_REMOVED` và bản sao trước ghi tại `target/shcn-orphan-removal-backup-20261203T0034056306212.clixml`. Không thay schema/quyền/Flyway hoặc bản phân công Khoa. Ngoại lệ owner này thay thế quyết định trước đó chỉ ẩn các lớp trên UI; gói seed nền vẫn không được tự sửa các lớp ngoài ledger.

SQL đọc lại thành công: `OrphanClasses=[]`, Khoa A 2/2 và Khoa B 1/1, nháp Khoa A ID 15 còn nguyên. Tổng hợp hiện tại ID 2, phiên bản 1, NHAP, học kỳ 2610, hai nguồn. Browser sau xóa **chưa xác minh**: lượt đầu HTTP 404 vì harness dùng ID 1 đã không còn tồn tại; đã sửa harness nhận ID theo môi trường, nhưng lệnh chạy lại với ID 2 bị từ chối cấp quyền. Không báo PASS điều kiện trình qua HTTP/browser. Báo cáo browser PASS trước xóa không áp dụng cho trạng thái sau bảo trì này.

