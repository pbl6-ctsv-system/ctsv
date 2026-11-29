# Tích hợp main và chuyển MGHP V33–V38 sang V35–V40

> Thực hiện inline theo `superpowers:executing-plans`; không commit/push. Nguồn yêu cầu: owner28/11 trong chat và AGENTS.md §11.

**Mục tiêu:** giữ nguyên SQL/dữ liệu MGHP đã áp dụng, nhận V33 SHCN/V34 Học bổng từ main và validate một chuỗi Flyway duy nhất.

**Cách làm:** bảo toàn working tree; backup DEV và thử trên clone mới. Đổi tên sáu script MGHP, reconciliation duy nhất version/script trong history với guard checksum/provenance; chỉ chạy hai migration còn thiếu qua outOfOrder một lần trong helper, rồi validate bình thường. Không chạy lại sáu SQL MGHP.

**Giới hạn:** không reset/drop/repair, không sửa migrations main để né lỗi, không seed tài khoản hoặc ký CA; chỉ kiểm phần chung bị ảnh hưởng và MGHP có liên quan. Không kiểm cả nghiệp vụ SHCN/Học bổng.

| Cũ local | Mới | Nội dung giữ nguyên |
|---|---|---|
| V33 | V35 | mghp_publication_evidence |
| V34 | V36 | mghp_round_publication_completion |
| V35 | V37 | mghp_online_checklist |
| V36 | V38 | mghp_policy_catalog_management |
| V37 | V39 | mghp_policy_unused_deletion |
| V38 | V40 | mghp_policy_unused_group_deletion |

## Checklist và ledger

- [x] Fetch main; HEAD là ancestor của origin/main, không cần tạo merge commit. Main mới b51ccef.
- [x] Đối chiếu: V33 SHCN thêm FK/index vào kho ký dùng chung và seed Auth RBAC; cần kiểm phần chung. V34 Học bổng thêm bảng/FK/trigger trong module; không chạy suite nghiệp vụ của họ theo yêu cầu owner.
- [x] Snapshot400file local chưa commit (21.187.623byte) và backup DB COPY_ONLY/CHECKSUM + VERIFYONLY.
- [x] Restore clone mới có marker/owner guard; đối chiếu toàn bộ dữ liệu/schema/checksum trước thử.
- [x] Đổi số file, tích hợp main fast-forward không tạo commit;399file ngoài tài liệu giao nhau giữ byte-identical, tài liệu hợp nhất đủ nội dung hai bên.
- [x] Thử reconciliation trên clone: giữ provenance/checksum và mọi dòng dữ liệu cũ; chỉ V33/V34 thực thi; validate normal,0pending.
- [x] Áp đúng quy trình đã đạt vào DEV, schema validation/launcher và smoke tập trung.
- [x] Rà diff, secrets, tài liệu/readme/migration guards; evidence35file/manifest và báo cáo đã hoàn tất. Review tĩnh độc lập không có Critical/Important; minor ledger đã sửa.

Ruling: dùng working tree hiện hành vì đây là nơi chứa toàn bộ thay đổi chưa commit của owner; bảo vệ bằng file snapshot/hash và ba chiều trên file giao nhau. Không tạo commit/stash hoặc đổi checkout để “làm sạch”.

Ruling: các báo cáo/evidence nghiệm thu cũ giữ số migration ở thời điểm chạy; chỉ cập nhật đường dẫn/guard thực thi hiện hành. Ghi mapping mới tại runbook này, không sửa lịch sử thành lần chạy mới.

Evidence gốc trong `target/main-v40-reconcile-20261128/`; bản bàn giao có chọn lọc tại [evidence](evidence/migration-main-v40-20261128/manifest.json). Không đưa backup SQL hoặc400file snapshot vào Git.

## Kết quả thực chạy28/11, xác minh lại29/11

| Kiểm tra | Kết quả |
|---|---|
| Source main | Tích hợp b51ccef (8commit có sẵn), không tạo commit mới; main V33/V34 nguyên nội dung theo Git EOL; sáu SQL MGHP byte/SHA-256/checksum không đổi |
| Clone mới | ctsv_v40_clone_20261128, owner/marker riêng; chỉ chạy main33/34,0MGHP replay |
| DEV | ctsv_dev trên localhost\\DEV2022;40migration hợp lệ/0pending; outOfOrder chỉ dùng trong helper một lần, cấu hình thường=false |
| Dữ liệu |147bảng cũ được kiểm schema cột và hash từng dòng;3bảngAuth chỉ cho append đã dự kiến, giữ nguyên tất cả dòng cũ;10receipt/10PDF ký giữ nguyên |
| Schema/JAR |40SQL trong JAR khác version, nội dung khớp source; source/build hash khớp; Hibernate validate và Spring Boot đã khởi động |
| Unit/Mock |42PASS/0fail/error/skip: AuthJwtTest, AuthPolicyTest, FoundationPolicyTest, FoundationReadPortsTest, FoundationUsageWiringTest, SigningRulesTest, PdfValidationTest |
| Build React | TypeScript/Vite PASS; warning chunk lớn hiện hữu, không phải build failure |
| Smoke DEV |7nhóm assertions PASS,0pageerror; login CV/SV/Admin thật, anonymous/private-file401, own-file200, SV/Admin staffroute bị chặn, admin không có quyền đọc evidence, hồ sơ/checklist còn nguyên;2PDF tải đúng SHA/size và PDF.js render thật |

Main V33 chạm Auth RBAC và thêm filtered unique index/FK vào kho ký dùng chung, nên kiểm đúng phần chung đó. V34 chỉ sở hữu bảng/FK/trigger Học bổng; không chạy suite nghiệp vụ Học bổng hoặc SHCN theo owner. Không chạy lại toàn Playwright, không CA signing, không upload/seed/cleanup dữ liệu để thử merge. Các dịch vụ của smoke: React/Spring/SQL/Cloudinary download REAL, không API mock; Unit/Mock ở42ca được ghi riêng, không gọi đó là SQL integration.

**Backup:** `D:/DevTools/SQL2022Data/MSSQL16.DEV2022/MSSQL/Backup/ctsv_dev_pre_v40_20261128_194505_a649f1.bak`, COPY_ONLY + CHECKSUM + RESTORE VERIFYONLY đạt. Clone giữ nguyên, không DROP/REPLACE/reset; DEV không downgrade hoặc chạy lại SQL dưới số mới. Flyway history chỉ cập nhật version/script của đúng6row với CAS rank/oldversion/oldscript/checksum/success; giữ description/checksum/installed_by/on/execution_time và mọi migration cũ khác. Hai migration main có rank39/40 nhưng version33/34; schema hiện hành vẫn maxV40.

**Đường dẫn/guard được đồng bộ:** e2e checklist kiểm đúng V37 + tên script; live DDL links trỏ V37. Publication migration assertion đổi từ global MAX=34 sang đúng2milestone P12 V35/V36, không đổi expected nghiệp vụ hoặc bỏ assertion. Compilation đã đạt; không chạy lại toàn PublicationHttpIT trên DB test cũ chưa reconciliation. Các báo cáo/manifest cũ giữ số tại thời điểm chạy, có ghi chú mapping hiện hành.

**Giới hạn:** chỉ reconciliation DEV và clone mới. Các DB test cũ từng áp local33–38 chưa được tự đổi history; trước lần integration tiếp theo cần đối chiếu/reconcile đúng DB đó, không chạy migrate mù. Chưa nghiệm thu các luồng mới riêng của SHCN/Học bổng; không suy từ startup/schema rằng nghiệp vụ của họ đã PASS. Không dùng contextLoads hoặc waiver để thay evidence. Không repair/drop/reset hoặc commit/push.

## Lệnh chính đã chạy

Tại `D:/7rd_semester/pbl6_src/ctsv`:

```powershell
git fetch origin main
# Snapshot working tree và merge ba chiều inventory trước fast-forward.
node target/main-v40-reconcile-20261128/preserve-working-tree.cjs
.\target\main-v40-reconcile-20261128\Backup-Dev.ps1
.\target\main-v40-reconcile-20261128\Restore-Clone.ps1
.\target\main-v40-reconcile-20261128\Run-Reconcile.ps1 -Compile -Action check
.\target\main-v40-reconcile-20261128\Run-Reconcile.ps1 -Action apply
.\target\main-v40-reconcile-20261128\Run-Reconcile.ps1 -Database ctsv_dev -Action apply
.\target\main-v40-reconcile-20261128\Run-Reconcile.ps1 -Database ctsv_dev -Action verify
.\mvnw.cmd -o -B -ntp '-Dtest=AuthJwtTest,AuthPolicyTest,FoundationPolicyTest,FoundationReadPortsTest,FoundationUsageWiringTest,SigningRulesTest,PdfValidationTest' test
node target/main-v40-reconcile-20261128/smoke.cjs
.\target\main-v40-reconcile-20261128\Final-Check.ps1
```

`dev.ps1 build` thực hiện khi backend đã dừng; `dev.ps1 start` sau validate. React: `npm run build` tại frontend. Không tự chạy lại lệnh apply: helper fail-closed nếu history không còn đúng38row cũ. Rerun chỉ verify/read; muốn đổi thêm version phải có mapping/gate mới.

Các lỗi công cụ đã xử lý trước nghiệm thu: CRLF khiến merge-file báo conflict giả; Git cần restore có backup riêng inventory trước FF; helper nhầm tên hàm/ambiguous Timestamp; custom applock yêu cầu khởi tạo TX đọc trước (đã rollback trên clone, DEV chưa sửa khi fail). Cuối29/11 có1lần JDBC read lỗi08S01 trước gate history; kiểm named instance/readback vẫnV40 và verify thường sau đó đạt, không thay DB để “chữa” kết nối. Không đổi expected hoặc checksum để che lỗi.

**Bàn giao29/11:** DEV đã bật lại bằng launcher (backend12152/frontend5084 tại thời điểm kiểm), source/build và40SQL source/JAR vẫn khớp; normal validate40/0pending. Snapshot/test/smoke chính thực chạy28/11 được giữ, không nhận là đã chạy lại29/11. Review cuối là đọc source/evidence, không thay runtime gate; không có Critical/Important, minor ledger đã cập nhật. Quét evidence không phát hiện credential/token/private key dạng giá trị;35file chọn lọc có SHA-256 trong manifest, không chứa400file backup working tree hoặc DB backup bytes. Đối chiếu399file là tại bước tích hợp; các thay đổi guard/link/report trong task được liệt kê riêng, không ghi đè thay đổi nghiệp vụ local.
