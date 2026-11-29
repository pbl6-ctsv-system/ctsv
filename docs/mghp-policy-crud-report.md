# Báo cáo triển khai quản lý chính sách MGHP — 28/11/2026

**Kết quả:** đã triển khai FE/backend/DB trên DEV; TECHNICAL PASS trong phạm vi bên dưới. **G8 độc lập NOT VERIFIED cho delta này**, không tự ghi G8 PASS hoặc mở rộng waiver lịch sử P05. Không commit/push/merge.

## Nghiệp vụ đã thực hiện

- CV thêm/sửa mã và nội dung/xóa chính sách, thêm/sửa/xóa phiên bản; không Nháp/confirm lại trong luồng quản lý mới.
- Root kiểm union mọi phiên bản/revision liên quan. Version kiểm own revisions. Một đợt draft/open/closed chưa Hoàn tất đủ chặn; completed-only/unused được sửa.
- Xóa thật unused aggregate, ngừng dùng khi đã reference. Không xóa hồ sơ/đợt/PDF hoặc hủy link hiện hành khi retire.
- Sửa giữ business number/count; append typed physical revisions và child IDs mới, nguồn cũ giữ nguyên. Đổi mã hiển thị không đổi stable rule profile. Mới/đổi mã không bị bộ lọc cố định M1–M9 loại nhầm.
- Thêm phiên bản nằm ở danh sách; chi tiết chỉ có Chỉnh sửa. Parent ETag chống tạo trùng khi gửi lại, ETag/CAS/audit/reference guard cùng transaction. Legacy chưa đủ cấu hình được báo rõ và backend chặn lựa chọn mới.

## API / persistence / triển khai DEV

Wire đầy đủ: [Policy contract](../../nghiepvu/01-thiet-ke/ctsv/api-contracts/mghp-policy-api.md#policy-crud-direct-20261128). Root CRUD/retire, version manager CRUD/retire; physical GET vẫn exact historical. PUT physical/confirm cũ410 sau authorization.

- V36: catalog root/configuration/revision typed, rule/display snapshots, counters, mở mã chính sách khỏi domain M1–M9.
- V37/V38: nhánh DELETE unused; giữ INSERT/UPDATE guards và FK. Không sửa migration lịch sử/repair/reset/disable trigger.
- DEV localhost\DEV2022 / ctsv_dev đã V38; Hibernate validate/start thành công. Source/JAR/schema cùng version qua launcher.
- Backup COPY_ONLY + CHECKSUM + VERIFYONLY: xem [baseline](../target/policy-crud-implementation/dev-before.json). Tên file backup ctsv_dev_pre_policy_crud_20261128_145027.bak trong thư mục Backup SQL Server.
- 13 bảng cũ giữ nguyên count/SHA256 ngay sau migration; kiểm lại cuối lượt biên nhận ký và PDF outputs vẫn nguyên hash,0 physical revisions thiếu mapping. [Trước](../target/policy-crud-implementation/dev-before.json), [sau nâng](../target/policy-crud-implementation/dev-after-migration.json), [kiểm cuối](../target/policy-crud-implementation/dev-handover-db.json).

## Bằng chứng kiểm thử thực chạy

| Nhóm | Kết quả / phạm vi |
|---|---|
| Unit Java MGHP | **23 PASS**,0 fail/error/skip; class qualified để không lẫn module khác |
| SQL / HTTPS | **16 ca riêng biệt PASS**: HTTP11, migration1, archive/benefit projection3, legacy selection1; real SQL/JPA/JWT/HTTPS; race save/save và save/attach, rollback audit, quyền và CAS |
| Frontend model | **4 PASS**,0 fail/skip, decimal/whitelist/eligibility/stable URI/availability |
| React build | TypeScript + Vite PASS; cảnh báo chunk>500KB hiện hữu, không mở task bundle ngoài phạm vi |
| Browser | **18 ca cuối PASS**,0 FAIL/SKIP/BLOCKED; Chrome158, React/Spring thật trên ctsv_dev |

Lượt unit với tên ngắn RoundRulesTest từng khớp thêm22 test Học bổng; có chạy đạt nhưng **không tính vào23 unit MGHP**. Đã chạy lại đúng qualified class. Browser thực thi assertions tự động qua phiên REPL Playwright giữ context, không phải chỉ chụp ảnh; không tuyên bố đây là suite CI tự chạy hoàn chỉnh.

Lệnh/cwd thực tế: D:/7rd_semester/pbl6_src/ctsv. Dùng Maven isolated-pom trong target/policy-crud-implementation để không ghi đè build DEV lúc test. Lệnh và source isolated được giữ trong task folder; DB test ctsv_policy_crud_test_20261128 có exact instance/owner/collation/marker guard. Không ghi DB evidence P05.

- mvnw -f target/policy-crud-implementation/isolated-pom.xml -Dtest=<qualified6classes> test → [unit log](../target/policy-crud-implementation/unit-final-mghp-only.log).
- test-compile failsafe:integration-test failsafe:verify với -Dpolicy.crud.test.enabled=true và -Dit.test=PolicyCatalogHttpIT/PolicyCatalogMigrationIT/PolicyCatalogArchiveIT/PolicyCatalogSelectionIT theo từng lượt → [HTTP11](../target/policy-crud-implementation/backend-parent-cas.log), [migration](../target/policy-crud-implementation/backend-final.log), [projection3](../target/policy-crud-implementation/display-codes-sql.log), [selection/race](../target/policy-crud-implementation/selection-green.log). Rerun không cộng đếm đôi.
- node --test frontend/tests/mghp-policy-crud.test.mjs; npm --prefix frontend run build → [model](../target/policy-crud-implementation/fe-model-handover-current.log), [build](../target/policy-crud-implementation/fe-build-handover-current.log).
- dev.ps1 stop → migrate → start lần nâng; các lần sửa Java chỉ stop → build → start, không migrate lại SQL đã áp.
- Playwright: [harness](../tools/dev/policy-crud/browser.cjs), [regressions đã thực thi](../tools/dev/policy-crud/regressions.cjs); [JSON mọi attempts + readback](../target/policy-crud-implementation/browser/evidence.json), [gallery](../target/policy-crud-implementation/browser/review.html). Không lưu password/JWT/storageState/trace chứa header; không gọi CA/Cloudinary trong task CRUD.

| Ca browser | Kết quả cuối |
|---|---|
| PC01_FIND_CREATE_ROOT | PASS |
| PC02_EDIT_ROOT_REFRESH | PASS |
| PC03_CREATE_DIRECT_VERSION | PASS |
| PC04_EDIT_VERSION_REFRESH | PASS |
| PC05_STALE_PRESERVES_FORM | PASS |
| PC06_COPY_CREATE_VERSION_2 | PASS |
| PC07_ROOT_UNFINISHED_GUARD | PASS |
| PC08_VERSION_GUARD_IS_SPECIFIC | PASS |
| PC09_COMPLETED_EDIT_PRESERVES_OLD_SOURCE | PASS |
| PC10_DELETE_UNUSED_VERSION | PASS |
| PC11_RETIRE_USED_VERSION | PASS |
| PC12_ROOT_DUPLICATE_RECOVERY_DELETE | PASS |
| PC13_MOBILE_CATALOG | PASS |
| PC14_ARCHIVE_SNAPSHOT_REGRESSION | PASS |
| PC16_ROLE_STUDENT | PASS |
| PC16_ROLE_ADMIN | PASS |
| PC15_RELATED_READ_PROJECTIONS | PASS |
| PC17_ACTIVE_SELECTION_WATERMARK | PASS |

11 attempts FAIL ban đầu vẫn giữ trong JSON:3 vấn đề ứng dụng bên dưới và các lỗi script/locator/TLS/readback/HMR. Sau sửa, chạy lại đúng ca trên context giữ nguyên; không đổi expected để che lỗi.

## Lỗi ứng dụng phát hiện và sửa

1. Quay lại từ editor không refresh parent ETag: tạo phiên bản sau thay đổi đồng thời bị412. Back handler nay đọc lại root/list/validator; PC06 tái hiện→PASS.
2. Alert portal ngoài native modal bị inert/che: lỗi mã trùng nay hiển thị inline trong dialog. PC12 nhập sai→thấy lỗi→sửa→lưu→xóa PASS.
3. Archive dùng alias pv thay vì v trong projection policy: SQL4104. Sửa alias và business number, thêm SQL RED/GREEN regression; PC14 đối chiếu mã/rate cũ sau edit/rename/retire PASS.

Rà phụ thuộc bổ sung: filter policyCode động trong archive/report/publication/benefit; benefit sử dụng stable rule profile cho chu kỳ. Guard không cho gắn legacy incomplete revision vào đợt mới; unit availability + SQL RED/GREEN. Không triển khai P10/P11/P12/P13 mới.

## Dữ liệu DEV do task tạo/thay đổi/xóa

- Root10, code SYN-POL-1795866428446-EDITED; giữ Bản1 đã ngừng sử dụng (có reference) và **Bản3 đang dùng/được sửa**, physical ID 10024 để owner thực hành.
- Bản2 chưa dùng đã xóa qua UI; Bản3 xác minh watermark không tái dùng số2. Root11 thử tạo rồi xóa qua UI. Các content revisions chưa dùng thuộc Bản2 được xóa cùng aggregate; không xóa revisions đã reference.
- Round30055, code SYN-POL-1795866428446-ROUND, tên SYNTHETIC do task tạo qua API. Chuyển draft→completed bằng SQL có ID/code/ownership/no-application guard **chỉ để dựng fixture**; không coi đây là bằng chứng quy trình công bố P12.
- Applied physical revision 10019 vẫn giữ mã SYN-POL-1795866428446, business1 và rate60%; cấu hình hiện hành Bản1 đã đổi55% nhưng archive/source cũ vẫn60%.
- Không sửa chính sách M1–M9/đợt/hồ sơ người dùng khác; không reset account, xóa PDF/cloud, drop/clean DB hoặc tắt trigger.

## Tài liệu và giới hạn

Đồng bộ policy/round/review/publication contracts, API Catalog/readiness, nghiệp vụ/logic/Owner Decisions, DB design, test cases/fixtures, Master Backlog/Roadmap và detailed plan. Delta dùng các ID P05 hiện hữu, không thêm task/phase hoặc sửa tổng count. Baseline P05 VERIFIED và waiver cũ giữ lịch sử; delta chưa VERIFIED/G8 độc lập.

Không chạy lại toàn P05–P12 hoặc ký/công bố một bộ mới. Các expected draft/confirm của P05 cũ là baseline đã superseded, không được lấy làm expected của delta hoặc sửa evidence cũ để xanh. SQL/HTTP và browser chỉ chứng minh phạm vi liệt kê, không tuyên bố full-system regression. Không có blocker kỹ thuật còn mở trong phạm vi CRUD đã kiểm.

Vào DEV bằng dev.chuyenvien → Miễn giảm học phí → Chính sách MGHP, chọn root SYNTHETIC nêu trên; [mở trực tiếp](https://127.0.0.1:5173/mghp/chinh-sach?policyId=10). Source changes theo [manifest](../target/policy-crud-implementation/integration-manifest.json) cộng hai file PolicyCatalogRules/Test ban đầu và nhóm frontend/policies + RoundPolicySelection/ReviewWorkspace/ConfigurationPage; manifest không nhận các thay đổi owner có trước là của task này.
