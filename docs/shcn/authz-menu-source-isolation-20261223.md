# Tách lỗi nguồn SIS khỏi menu quản lý SHCN — 23/12/2026

Phạm vi theo yêu cầu owner “thực hiện bước tiếp theo, không migration”. Lượt này sửa dựng menu và thông báo nguồn chưa sẵn sàng, không đổi bộ permission, phân công nghiệp vụ, nhánh Thư ký khoa hoặc cấu hình quyền tài khoản. Không chạy migration, seed, deploy, restart DEV hoặc truy vấn SQL thật.

## Lỗi và kết quả sau sửa

Trước sửa, `/api/shcn/lich-cua-toi/quyen` gọi reader nguồn trước khi tính quyền quản lý. Khi reader lớp/khoa ném lỗi nguồn, endpoint trả 503 và sidebar mất cả mục Chuyên viên/Phó phòng. Có thêm bộ lọc frontend chỉ nhận profile IAM cũ hoặc studentId, nên người có quyền SHCN chuẩn với IAM rỗng không được dò menu.

Đã tái hiện bằng test mới trước khi sửa. Log `target/shcn-menu-red.log` có 58 test, 2 failure và 3 error; các lỗi mới đều liên quan việc không giữ được kết quả quản lý khi nguồn lỗi. Frontend red log có 2 ca thất bại về cảnh báo menu một phần và mở discovery bằng quyền chuẩn.

Sau sửa, kiểm quan hệ lớp, trách nhiệm Trưởng khoa và quyền quản lý chạy qua các transaction đọc độc lập. Transaction nguồn lỗi được rollback trước khi đọc quyền quản lý. Danh tính được kiểm lại trong từng phần và phải khớp danh tính ban đầu. Các cờ quản lý được tính bằng Authz ở lần đọc cuối, không dùng giá trị cache hoặc quyền IAM cũ để bù cho lỗi nguồn.

| Tình huống | Kết quả |
|---|---|
| Có quyền quản lý, nguồn lớp/khoa chưa sẵn sàng | 200, giữ các cờ quản lý được xác minh; nhóm động chưa xác minh có cờ false |
| Quan hệ GVCN xác minh được, trách nhiệm Trưởng khoa gặp lỗi | Giữ lịch/biên bản theo GVCN đã xác minh; không cho quyền khoa chưa xác minh |
| Nguồn lỗi, không có quyền quản lý chuẩn | Không mở menu quản lý |
| Nguồn phục hồi và người dùng thử lại | Dùng kết quả mới, hiện lại nhóm động đủ quyền và hết cảnh báo |
| Quyền quản lý bị thu hồi khi nguồn vẫn lỗi | Các cờ quản lý chuyển false, không lấy quyền lần trước hoặc IAM cũ |
| Danh tính bị đổi giữa các phần, xác thực lỗi hoặc Authz gặp lỗi | Giữ lỗi, không trả thành công một phần |
| API dữ liệu lịch gặp lỗi nguồn | Giữ 503, không chuyển thành danh sách rỗng hoặc cấp quyền mặc định |

## Hợp đồng và frontend

Không có endpoint hoặc permission mới. Phản hồi `Quyen` bổ sung `vaiTroDongSanSang`, true khi cả nhóm quan hệ lớp và trách nhiệm khoa đều được xác minh xong. Không có nhiệm vụ hoặc không được cấp quyền là kết quả xác minh hợp lệ; cờ này không biểu thị người dùng có quyền.

Khi một nhóm nguồn lỗi đã nhận diện, cờ là false. Frontend giữ các menu có cờ quyền true, hiển thị thông báo chưa xác minh đầy đủ quyền và cho thử lại. Quyền trong bootstrap Authz là điều kiện cho phép dò menu, không trực tiếp cấp menu; endpoint trả kết quả quyết định. Tài khoản chỉ thuộc phân hệ khác vẫn không phát sinh probe SHCN chỉ vì được đăng nhập CTSV.

Các URL lịch/báo cáo chưa xác minh được quyền do nguồn lỗi hiển thị trạng thái chưa tải được nội dung để thử lại. Trường hợp thực sự thiếu quyền vẫn bị từ chối. Các endpoint nghiệp vụ và file policy giữ kiểm quyền/phạm vi tại nơi sử dụng.

Provider và consumer chính đã cập nhật.

- `XemLichService`, `XemLichDtos`, OpenAPI và [hợp đồng lịch/menu](xem-lich-api.md).
- `navigation.mjs`, hook navigation, kiểu MySchedulePermissions, điều kiện bootstrap trong App và thông báo thử lại.
- Probe báo cáo khoa và nhánh URL lịch trong LegacyAdapter.
- Fixture của các browser Authz khai báo managementPermissions/contextualAreas chuẩn tương ứng, giữ profile IAM rỗng cho vai trò đã chuyển. Không thêm role IAM để làm test qua.

## Kiểm chứng đã chạy

Cwd `G:\26-27\PBL6-CTSV\ctsv`, source nền HEAD `0051e0e` và working tree hiện có. Java 21.0.8, Maven 3.9.16 cache offline, Node 22.14.0.

| Phạm vi | Kết quả |
|---|---|
| Backend SHCN và PermissionResolver | **1.270 test / 117 suite, 0 failure/error/skip**, chỉ đếm XML mới của lượt cuối |
| Frontend SHCN | **326 test, 0 fail/skip** |
| Authz navigation/store dùng chung | **16 test, 0 fail/skip**, chạy với `--experimental-strip-types` |
| TypeScript/Vite | **PASS**, còn cảnh báo chunk hiện hữu |
| Chrome desktop mới cho lỗi nguồn | **3 vai trò PASS** gồm quản lý chuẩn, SV và chỉ có quyền IAM cũ |
| Chrome hồi quy Đợt/Thông báo/vai trò động | **14 tình huống vai trò PASS** |

Backend kiểm cả rollback transaction nguồn trước khi tính quyền quản lý, không cộng quyền từ hai danh tính, thử lại sau phục hồi, thu hồi quyền trong khi nguồn lỗi, không nuốt lỗi Authz/ngoại lệ ngoài nhóm nguồn và API lịch vẫn 503. MockMvc xác nhận JSON một phần 200, cờ nguồn false và no-store; contract test xác nhận whitelist schema mới.

Chrome dùng frontend build và trình duyệt thật. Toàn bộ HTTP API, Auth, Foundation, SIS/SQL, storage và CA đều là fixture. Có ca quản lý IAM rỗng mở danh sách Đợt trong khi quyen báo nguồn lỗi, SV thấy thông báo thử lại, phục hồi nguồn rồi tải lại thành công, và quyền cũ/đã thu hồi không mở được URL.

Lệnh backend dùng distribution Maven đã có trong cache wrapper.

```powershell
$maven = 'C:/Users/Miu Miu/.m2/wrapper/dists/apache-maven-3.9.16-bin/5grr65jo27hi51sujmtcldfovl/apache-maven-3.9.16/bin/mvn.cmd'
& $maven -o -B -ntp -q `
  '-Dmaven.repo.local=C:/Users/Miu Miu/.m2/repository' `
  '-Dtest=pbl6.ctsv.shcn.**.*Test,PermissionResolverTest' test

$tests = (Get-ChildItem frontend/tests/shcn-*.test.mjs).FullName
node --test --test-concurrency=3 $tests
node --experimental-strip-types --test frontend/tests/authz-navigation.test.mjs frontend/tests/authz-store.test.mjs
npm.cmd --prefix frontend run build
node frontend/e2e/shcn-menu-source-failure.mjs
node frontend/e2e/shcn-round-authz.mjs
node frontend/e2e/shcn-notice-authz.mjs
node frontend/e2e/shcn-participant-authz.mjs
```

Log local gồm `target/shcn-menu-final.log`, `frontend/test-shcn-menu-shcn.log`, `frontend/test-shcn-menu-authz-core.log`, `frontend/build-shcn-menu.log` và các `frontend/test-shcn-*-browser.log`. Các XML backend mới ở `target/surefire-reports`.

## Kết quả ngoài phạm vi còn thất bại

Lượt kiểm mở rộng chạy thêm `module-navigation.test.mjs` có **4 assertion FAIL** vì vẫn mong đợi mục MGHP legacy `mghp-inbox`. Gồm các ca SHCN faculty/round, đồng tồn tại SHCN–học bổng, menu chuyên viên học bổng và người thiếu quyền học bổng. Mã `frontend/src/app/navigation/modules.mjs` và file test đó trùng HEAD, không thay đổi trong lượt này; hàm navigation được kiểm không phụ thuộc các file SHCN vừa sửa. Không sửa module MGHP hoặc thay expected của các ca này để làm xanh lượt kiểm.

Lượt chạy mở rộng đầu tiên còn có 2 lỗi runner khi Node đọc `.ts` trực tiếp. Đã chạy lại đúng cờ `--experimental-strip-types`; 16 ca Authz navigation/store đã PASS. Log mở rộng ban đầu `frontend/test-shcn-menu-final.log` giữ nguyên để không che kết quả FAIL. Không tuyên bố toàn bộ bộ test frontend đều xanh.

## Giới hạn

Chưa kiểm SQL Server thật, trạng thái baseline thực tế, áp migration, tài khoản DEV, HTTPS DEV hoặc CA thật. Các giới hạn triển khai trong [bàn giao Authz trước](authz-verification-20261223.md) vẫn giữ nguyên. Việc xử lý người ký nghỉ việc/nghỉ hưu hoặc khóa tài khoản vẫn là vấn đề nghiệp vụ riêng chưa thực hiện trong bản sửa menu.
