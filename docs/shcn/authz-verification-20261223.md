# Bàn giao chuyển phân quyền SHCN sang Authz ngày 23/12/2026

> Kết quả DEV mới hơn: đã triển khai V127 do owner migrate, tài khoản SIS, lượt chuẩn và kiểm HTTPS/Chrome thật. [Bàn giao triển khai hiện tại](authz-rollout-20261223.md). Phần “chưa triển khai” và số V122 bên dưới thuộc thời điểm kiểm source trước khi main đổi số migration.

> Cập nhật tiếp ngày 23/12/2026. Đã sửa dựng menu khi nguồn SIS lỗi và mở discovery từ quyền SHCN chuẩn. Kết quả mới gồm 1.270 backend test, 326 frontend SHCN test, 16 Authz test và 17 tình huống vai trò Chrome fixture PASS. Có 4 assertion điều hướng MGHP legacy FAIL ngoài phạm vi, đã ghi riêng. Không chạy migration hoặc cập nhật DEV. Xem [bàn giao sửa menu](authz-menu-source-isolation-20261223.md). Các kết quả cũ bên dưới giữ theo thời điểm.


Mã nguồn đã chuyển các vai trò trong bộ 15 permission. Phần Thư ký khoa được giữ nguyên theo quyết định owner. Đối chiếu chi tiết 92 thao tác trong 13 controller tại [bảng API](authz-api-mapping-20261223.md). Bản này chưa được triển khai lên DEV và chưa chạy migration.

## Kết quả thực thi

Cwd `G:\26-27\PBL6-CTSV\ctsv`, source nền HEAD `19f9093` cùng working tree hiện tại. Java 21.0.8, Maven 3.9.16 cache offline, Node 22.14.0. Không thay phiên bản thư viện.

| Phạm vi | Kết quả | Giới hạn |
|---|---|---|
| Backend SHCN và PermissionResolver | **1.256 test / 117 suite, 0 failure/error/skip** | Unit, MockMvc, persistence doubles và các bài kiểm PDF hiện có. Chỉ đếm report mới của lượt cuối; không cộng report IT cũ |
| Frontend SHCN | **318 test, 0 fail/skip** | Node, model, adapter và render fixture |
| TypeScript / Vite build | **PASS** | Có cảnh báo chunk hiện hữu |
| Chrome desktop | **14 tình huống vai trò PASS** trong 3 script | Frontend build và Chrome thật; mọi HTTP API, Auth, Foundation, SQL, storage và CA là fixture |
| Contract | **92 operation, 13 file OpenAPI, không trùng method/path** | Kiểm cấu trúc và test contract. Không chứng minh SQL Server thực thi đúng |
| Migration | Source chỉ có một version V122 | Chưa chạy Flyway validate hoặc V122 trên DB |
| Diff | `git diff --check` PASS | Không commit, push hoặc đổi nhánh |

### Lệnh đã chạy

Backend sử dụng Maven tại cache wrapper hiện có.

```powershell
$maven = 'C:/Users/Miu Miu/.m2/wrapper/dists/apache-maven-3.9.16-bin/5grr65jo27hi51sujmtcldfovl/apache-maven-3.9.16/bin/mvn.cmd'
& $maven -o -B -ntp -q `
  '-Dmaven.repo.local=C:/Users/Miu Miu/.m2/repository' `
  '-Dtest=pbl6.ctsv.shcn.**.*Test,PermissionResolverTest' test

$tests = (Get-ChildItem frontend/tests/shcn-*.test.mjs).FullName
node --test --test-concurrency=3 $tests
npm.cmd --prefix frontend run build
node frontend/e2e/shcn-round-authz.mjs
node frontend/e2e/shcn-notice-authz.mjs
node frontend/e2e/shcn-participant-authz.mjs
git diff --check
```

Report backend nằm tại `target/surefire-reports/TEST-*.xml`, log cuối `target/shcn-authz-tests.log`. Tổng hợp đã lọc timestamp tại `target/shcn-authz-20261223/verification.json`. Log frontend tại `frontend/test-shcn-authz.log`, `frontend/build-shcn-authz.log` và `frontend/test-shcn-*-browser.log`. Các đường dẫn target/log là artifact local, không chứa credential và không cần đưa lên Git.

### Các tình huống Chrome đã xác minh

- Script Đợt có 5 vai trò quản lý đợt, phát hành, duyệt, xếp lịch và chỉ có quyền IAM cũ. Kiểm tab, hành động được phép, xếp lịch tự động/thủ công và URL trực tiếp sau thu hồi.
- Script Thông báo có 4 vai trò quản lý, duyệt, trả lại và chỉ có quyền cũ. Kiểm tải/ghép/trình tài liệu synthetic, duyệt hoặc trả lại qua API mô phỏng và chặn URL sau thu hồi.
- Script vai trò động có SV, lớp trưởng, GVCN chỉ còn lịch sử, Trưởng khoa và tài khoản chỉ có quyền cũ. Profile IAM của các vai trò chuẩn rỗng. SV chỉ có lịch và bị chặn biên bản; lớp trưởng soạn và lưu nháp qua frontend thật; GVCN lịch sử chỉ đọc hồ sơ hoàn tất; Trưởng khoa thấy đúng chức năng khoa và không có tạo báo cáo Thư ký. Kiểm lại URL sau thu hồi.

Fixture Chrome không chứng minh việc suy ra quan hệ từ SIS. Việc đó được kiểm riêng bằng các test reader/authorization, và vẫn cần SQL test thực tế trước nghiệm thu DEV.

## Những quyết định được giữ

- Chuyên viên có 6 mã. Phó phòng có 2 mã. BGH có 1 mã và tạm ánh xạ role chuẩn `pho_hieu_truong` như migration đã chuẩn bị.
- Trưởng khoa có 2 mã qua vai trò động KHOA. Xác minh chức vụ TRUONG_KHOA còn phục vụ, cán bộ liên kết và khoa hiện hành nhóm nguồn `199` qua public StaffReferenceSource; chỉ cùng khoa không đủ.
- GVCN có `lop.read` và `bienBanLop.signGvcn`. Nếu đã bàn giao lớp nhưng còn biên bản CHO_GVCN_KY do chính mình chịu trách nhiệm, GVCN cũ vẫn ACTIVE để hoàn tất việc ký. Khi hết cả phân công và công việc ký mới HISTORY_ONLY. GVCN nhận bàn giao chỉ đọc biên bản chốt người khác, không ký thay.
- Lớp trưởng có một mã manage cho biên bản, từ phân công LT theo học kỳ trong SIS. Quyền lịch dùng chung SINH_VIEN/readOwn. SV thường không được đọc biên bản.
- HTTP, worker và file policy tiếp tục kiểm phạm vi đối tượng, trạng thái, CAS và người ký. Không thay thuật toán, thư viện hoặc kiểm tra chữ ký.
- Contributor báo quan hệ thật, Foundation áp ceiling/template/công tắc và projection lịch sử. Menu `/shcn/**` lấy cờ live từ backend. Giữ URL và lớp bọc hiện hành; chưa đăng ký bộ URL khu vực mới trong areaRegistry.
- Thư ký khoa vẫn dùng nhánh hiện hành, chưa chuyển thành `baoCaoKhoa.manage`, chưa tạo role hoặc phân công mới.

## Những lỗi phát hiện trong quá trình chuyển

Browser âm tính phát hiện probe phạm vi khoa chạy kèm màn Đợt, khiến lỗi khoa che kết quả kiểm quyền của Đợt. Đã giới hạn probe theo đúng URL, chạy lại cả ba script đạt PASS.

Các fixture cũ giả định role IAM lớp trưởng/GVCN tự cấp quyền đã được chuyển sang kiểm quyền chuẩn và quan hệ nguồn. Riêng quyền ký tiếp của GVCN cũ có việc chưa xong được giữ theo contract. Không tắt/xóa assertion để làm xanh suite. Không đổi nghiệp vụ Thư ký.

## Phần chưa thực thi trên môi trường thật

**BLOCKED đối với nghiệm thu SQL/DEV**, vì lượt này chưa được giao chạy migration, cấp quyền tài khoản hoặc sử dụng DB test SQL Server riêng. Theo [AGENTS SHCN](../../src/main/java/pbl6/ctsv/shcn/AGENTS.md), chỉ chạy migration khi owner yêu cầu rõ.

- Chưa chạy V122 trên SQL Server test hoặc DEV; chưa Flyway validate/schema validation trên DB sau V122.
- Chưa xác minh cấu hình nguồn và baseline thực tế của staff, units, classes, semesters, students, class-officers, conduct-class-assignments. Thiếu hoặc mơ hồ phải trả lỗi nguồn; không tạo quyền thay cho dữ liệu thiếu.
- Chưa cấp lượt chuẩn SHCN cho tài khoản CV/Phó phòng/BGH. V122 chỉ tạo catalog/ceiling/template; role IAM cũ không tự chuyển thành lượt chuẩn. Không tự khôi phục quyền đã bị thu hồi.
- Chưa kiểm dữ liệu chức vụ Trưởng khoa hoặc người nghỉ/hết hiệu lực trên DEV theo reader mới. Không sửa nguồn để tài khoản mẫu có chức vụ.
- Chưa restart/backend deploy, kiểm HTTPS với tài khoản thật hoặc ký CA thật. Các bằng chứng DEV lịch sử trong dev-readiness không chứng minh bản mã nguồn này.

Khi có phạm vi DEV được giao, thực hiện tuần tự.

1. Fetch/đối chiếu main, kiểm version migration thực tế và backup đích đã xác minh. Giữ SQL/checksum migration của main. Không dùng V122 nếu số đó đã bị nhánh chung sử dụng.
2. Chạy migration và kiểm schema/catalog trên DB test được cấp phép, cùng ca account/quyền cũ, thiếu quyền, thu hồi và công tắc. Kiểm query source bằng hai khoa, hai lớp, hai học kỳ, GVCN bàn giao còn việc ký và GVCN hết việc.
3. Áp migration lên DEV trong phạm vi được giao. Dùng quản trị Authz để cấp lượt chuẩn SHCN cho các vai trò quản lý và kiểm ngoại lệ từng người. Vai trò động được suy từ dữ liệu thực; không seed role IAM để thay bằng chứng trách nhiệm.
4. Cập nhật backend và frontend cùng phiên bản, chạy launcher chuẩn rồi kiểm menu, URL, API, tệp và worker bằng tài khoản thật có/thiếu quyền. Frontend mới dùng thêm các cờ quyền nên không ghép với JAR backend cũ.
5. Kiểm luồng ký bằng môi trường CA được cho phép. Giữ phần Thư ký theo quyết định đang hoãn, không coi kết quả mock là đã nghiệm thu toàn bộ quy trình khoa.
