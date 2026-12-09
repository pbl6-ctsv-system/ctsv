# SHCN-BGH-01 — bàn giao backend, 03/12/2026

Đã triển khai code và kiểm ngoại tuyến. **Chưa đạt toàn bộ DoD SQL/HTTPS/DEV**: owner xác nhận chưa có DB test riêng và yêu cầu chuẩn bị IT, ghi rõ phần chưa kiểm. Không chạy migration, SQL IT, launcher DEV hoặc ký CA DUT thật trong lượt này.

## Hành vi được triển khai

- `GET /api/shcn/phan-cong-tong-hop/{id}/ho-so-ky`: hồ sơ PDF gốc/đã ký, trạng thái và bước ký, lịch sử, `canSign`/`canReconcile`; `ETag` là rowversion có dấu nháy. Cần `shcn.phanCongTongHop.read` với scope toàn trường.
- `POST .../{id}/ky-so`: `{ expectedVersion, geometry: { page, x, y, width, height } }`, trả `202` sau khi consent, attempt và audit đã commit. Kiểm quyền trước cả parsing path/body, kiểm CropBox ngoài transaction, kiểm lại quyền/version/tệp/cấu hình ở pha commit.
- `POST .../{id}/ky-so/doi-soat`: `{ expectedVersion, reason }`, trả `202`. Lỗi an toàn trước dispatch trả về `prepared`/`waiting`, cần BGH bấm ký lại. Khi đã có receipt, chỉ khôi phục download/storage của chính attempt đó. Unknown không có receipt không được replay.
- `BghSigningWorker`: recheck `auth.requireAcceptedWorkAccess`, mapping và quyền hiện hành; CA06 active/valid/private key/owner; intent đã commit trước upload/sign; lease 5 phút và fencing token; kiểm receipt, SHA-256, incremental revision và CMS bằng shared CA. Không yêu cầu DER pin hoặc template override.
- Sau khi PDF đã lưu và xác minh: cùng một SQL transaction khóa range năm học, kiểm lease/tệp, ghi artifact `verified`, hoàn tất request/step/attempt, thay bản hiệu lực cũ **cùng năm**, kích hoạt bản hiện tại và audit. Không có DML đổi liên kết đợt SHCN cũ. Bất kỳ lỗi trước commit đều không kích hoạt bản mới.
- Scheduler 3 giây chỉ chọn job và đưa vào executor riêng 2 thread/queue 32; CA chậm không chiếm luồng timer chung. Queue đầy giữ job bền để tick sau nhặt lại. Lượt lỗi đã dừng không bị tự retry; lease hết ở intent được chuyển unknown.
- PDF đã ký verified của đúng adapter `ctsv-shcn-bgh-pc-v1` dùng FileReadPolicy hiện có, cho Chuyên viên/Phó phòng/BGH có quyền đọc; người upload không vượt qua quyền nghiệp vụ đã bị thu hồi.

Tái sử dụng `PhanCongSigningOptions`, `PhanCongSigningGateway`, `shared.ca` và `ManagedFiles`; không thay shared CA/files, Entity, dependency, DDL hoặc migration. Contract tổng hợp bổ sung 3 operation thành **16 operation**, catalog đủ 11 cột; `src/test/resources/shcn/phan-cong-tong-hop.openapi.json` version `1.1.0`. Các thay đổi frontend và CV/PP có sẵn được giữ nguyên; frontend BGH thuộc BGH-02.

## Cấu hình runtime

Sử dụng cơ chế secrets server-only hiện có trong `docs/shared/ca-dut.md` để tạo bean `CaDutClient` (`ca-dut.enabled=true` và cấu hình CA hợp lệ). Không lưu secrets vào repo.

| Property | Giá trị |
|---|---|
| `ctsv.shcn.signing.enabled` | `true` để nhận lệnh và chạy scheduler |
| `ctsv.shcn.signing.mode` | `TEST` hoặc `PRODUCTION` |
| `ctsv.shcn.signing.provider-id` | ID hệ thống CA đang hoạt động, cùng cấu hình khi Phó phòng chuẩn bị request |
| `ctsv.shcn.signing.category-id` | UUID danh mục CA, cùng cấu hình request |
| `ctsv.shcn.signing.test-signer-email` | Alias CA DUT được cấp phép, chỉ cho TEST |

PRODUCTION lấy email từ hồ sơ `dbo.nguoi_dung` còn hoạt động của BGH. TEST giữ danh tính/quyền CTSV và chỉ đổi email CA theo cấu hình. Không có STUB runtime. Thiếu bean CA/options/profile hoặc cấu hình khác mode/provider/category của request đã chuẩn bị trả `503 SIGNING_CONFIGURATION_REQUIRED`; phải đối chiếu cấu hình, không sửa request/mode âm thầm. Chứng thư phải có đúng một lựa chọn sẵn sàng; không tự chọn phần tử đầu.

## Kiểm chứng đã chạy

Cwd `G:\26-27\PBL6-CTSV\ctsv`; branch `shcn/phan-cong`, HEAD **1d08279**, có thay đổi chưa commit. Java **21.0.8**, Maven **3.9.16** từ cache wrapper. Lệnh thực tế dùng Maven cached `mvn.cmd`, offline và `-Dmaven.repo.local=C:/Users/Miu Miu/.m2/repository`:

```powershell
$shcnMvn = Join-Path $env:USERPROFILE '.m2/wrapper/dists/apache-maven-3.9.16/0daed3be3ebd1c706f0e69e8b07c6b73f5cc4ea3dfce72a8d0ec2e849ca2ddb0/bin/mvn.cmd'
& $shcnMvn -o "-Dmaven.repo.local=$env:USERPROFILE/.m2/repository" '-Dtest=pbl6.ctsv.shcn.**.*Test,pbl6.ctsv.ca.*Test' test
```

Kết quả cuối lúc 09:12 ngày 03/12/2026 (Asia/Saigon): **450 tests, 49 suite, 0 failure, 0 error, 0 skip**. Log `target/shcn-bgh-final-regression.log`; thống kê `target/shcn-bgh-summary.json`; XML mới tại `target/surefire-reports/TEST-pbl6.ctsv.shcn.*.xml` và `TEST-pbl6.ctsv.ca.*.xml`. Toàn bộ main/test source, gồm BGH SQL IT, đã biên dịch. `git diff --check` sạch; cảnh báo line ending có sẵn không phải lỗi whitespace. Không chạy suite ngoài SHCN/CA. Cảnh báo Mockito dynamic agent và deprecation hiện có vẫn được giữ trong log.

Riêng BGH **48 ca PASS**:

| Suite | Ca | Mức thật/giả |
|---|---:|---|
| `BghSigningRequestsTest` | 3 | JSON/Base64/geometry/reason thật, gồm nhiều biến thể dữ liệu |
| `BghSigningServiceTest` | 15 | Service/transaction Spring/PDF preflight thật; SQL, IAM, storage mock; TEST/PRODUCTION, cấu hình, quyền/version/tệp, queue đầy, đối soát |
| `BghSigningWorkerTest` | 17 | Worker và PDF/CMS thật; SQL/IAM/CA/storage mock; intent, receipt, hash/revision/CMS lỗi, lease, thứ tự khóa, thu hồi quyền, lỗi storage, checkpoint thiếu receipt và resume không ký lặp |
| `BghSigningControllerTest` | 10 | MockMvc + validator/service/preflight + JSON Schema thật; repository/Auth/storage mock; 202, ETag, lỗi và quyền năm vai trò âm tính |
| `BghSigningSchedulerTest` | 2 | Transaction chọn job thật, dispatcher kiểm soát; không chạy CA trên timer, queue đầy không mất job |
| `BghSigningCaHttpTest` | 1 | `CaDutClient` HTTP loopback thật, upload multipart/sign/download và CMS thật; CA là server synthetic, SQL/IAM/storage mock |

Quá trình red/green có bằng chứng trong `target/shcn-bgh-*-red.log`. Ba ca worker ban đầu lỗi do `when(...).then...` gọi Answer cũ ngay lúc restub; đổi sang `doReturn`/`doThrow`, giữ assertions. Rà soát bổ sung tái hiện **2 lỗi phân quyền**: path sai trả 400 trước scope và CA06 còn được gọi khi quyền bị thu hồi trong lúc tải PDF. Đã chuyển parsing path vào transaction đã kiểm quyền và thêm recheck ngay trước CA06; đúng hai ca chuyển FAIL → PASS trong `shcn-bgh-authorization-red.log` / `shcn-bgh-authorization-green.log`, rồi chạy hồi quy cuối ở trên. Không thay expected để che lỗi.

Hai ca bổ sung trong `shcn-bgh-recovery-red.log` / `shcn-bgh-recovery-green.log` kiểm thứ tự khóa Foundation trước root giống HTTP, và checkpoint download/storage thiếu receipt phải thành unknown thay vì quay lại ký. Đã giữ đúng thứ tự khóa ở bước claim và chặn mọi pha sau dispatch thiếu receipt. Unit kiểm thứ tự gọi khóa, chưa chứng minh không deadlock trên SQL Server thật.

Sandbox ban đầu chặn javac đọc cache `.m2` bằng `AccessDeniedException` trong ZipFileSystem; đã chạy lại Maven offline ngoài sandbox theo phê duyệt. Các log build bị chặn không được tính là test FAIL nghiệp vụ hoặc PASS.

Đã đọc AGENTS CTSV/SHCN, readiness, conventions/testing/gates/persistence và các skill Superpowers phù hợp. Skill `java-spring-best-practices` được AGENTS nhắc tới nhưng không có trong các nguồn skill tìm được; giữ Spring/JPA/SQL conventions và dependency của repo, không cài skill hoặc đổi framework.

## SQL/HTTPS IT đã chuẩn bị, chưa chạy

`BghSigningHttpIT` có **5 ca**, dùng Boot HTTPS + Auth/Foundation RBAC/JPA/SQL Server thật; CA loopback/CMS thật và private storage test double. Bao phủ kích hoạt/thay thế cùng năm/giữ năm khác, quyền đọc PDF đã ký, năm vai trò bị chặn, xác nhận đồng thời chỉ một lệnh được nhận, storage fault, audit fault và rollback/recovery không ký lại. Fixture bắt đầu bằng bản tổng hợp đã được Phó phòng xác nhận qua repository thật, không gọi lại toàn bộ luồng CV/PP. Năm học synthetic mang tiền tố `2026-2027`/`2027-2028` và hậu tố riêng để chạy lại không sửa dữ liệu lượt cũ.

Owner cần provision/cấp phép riêng:

- `SHCN_BGH_TEST_DATABASE=ctsv_shcn_bgh_test_<suffix>`, `P00_SQL_PORT` của instance `DEV2022` đã xác minh; Windows integrated auth/DLL theo runbook hiện có.
- Owner DB trùng Windows login hiện hành, compatibility **160**, collation **Vietnamese_100_CI_AS_SC**.
- Database extended property **`shcn_bgh_owner=SHCN-BGH-01`**; không suy quyền dùng DB CV/PP hoặc DB test cũ.
- Owner áp schema/migration hiện hành đến **V71**. Guard chỉ Flyway validate, không create/migrate/clean/reset hoặc fallback DEV.

Lệnh tiếp theo, **chưa thực thi**, từ `ctsv` sau khi có DB được phép:

```powershell
& $shcnMvn -o "-Dmaven.repo.local=$env:USERPROFILE/.m2/repository" '-Dshcn.bgh.test.enabled=true' '-Dit.test=BghSigningHttpIT' test-compile failsafe:integration-test failsafe:verify
```

**BLOCKED:** SQL/HTTPS IT vì chưa có DB riêng. **NOT VERIFIED:** transaction/range lock/CAS/trigger/rollback trên SQL Server thực, Hibernate `ddl-auto=validate` trên DB, Auth/RBAC/file policy qua HTTPS thật, CA DUT/cloud storage thật, launcher DEV, smoke luồng người dùng và kiểm độc lập G8. Test metadata Hibernate ngoại tuyến và HTTP CA loopback không thay các gate này. Giữ checklist DoD task chưa hoàn tất cho tới khi có bằng chứng tương ứng.
