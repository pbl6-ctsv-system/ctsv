# Checklist V1 và đối chiếu V2 — 28/11/2026

> **Sau tích hợp main cùng ngày:** migration checklist đổi V35→V37; DEV được reconciliation lên V40, giữ nguyên SQL/dữ liệu. Các số V35/V38 trong evidence và phần nghiệm thu dưới đây là tại thời điểm chạy. [Mapping và kiểm chứng hiện hành](migration-main-reconciliation-20261128.md).

## Phạm vi được duyệt

Theo [plan/prototype đã duyệt](../../nghiepvu/09-trien-khai/mghp-v1-checklist-v2-simplification-plan.md), chuyên viên kiểm 28 mục của M1–M9 tại hồ sơ online. Checklist gắn hồ sơ + bản nộp + phiên bản chính sách, tách khỏi từng PDF. Bản nộp bổ sung mới cần xác nhận lại; mọi snapshot cũ giữ nguyên. V2 application dùng snapshot approved V1, không nhập lại từng tiêu chí. Luồng đánh giá từ quyền hưởng riêng giữ criteria hiện hành.

Đủ checklist không thay kiểm PDF/vòng bổ sung, chốt online, giấy bản cứng, nguồn xác minh, tuổi M3 hoặc căn cứ thời gian hưởng. Từ chối bản cứng cần lý do và không có khoảng hưởng; không ép tạo tiêu chí/evidence thất bại giả. Không triển khai P10–P13 hoặc sửa chính sách để test xanh.

## Thiết kế đã triển khai

- `OnlineChecklistDefinition`: catalog server có kiểu rõ, version `mghp-online-20261128-v1`; M1–M9 lần lượt 2/2/3/3/3/4/4/4/3 mục. UI dùng catalog server, không nhân đôi luật.
- HS-CK01 PUT `/api/ctsv/mghp/ho-so/{idHoSo}/dieu-kien-online`: CV có capability, source IDs + definition version + checked keys; root ETag/CAS bắt buộc. JSON UTF-8 tối đa 65.536 byte, strict shape/duplicate/trailing/key validation; media/encoding sai415, quá lớn413. Actor/time/status từ server. Không nhận auto-pass hoặc actor từ client.
- GET ngữ cảnh xét duyệt hiện có trả current checklist và history staff-only. Root/SV representation không thêm dữ liệu kiểm nội bộ, giữ ETag đúng representation. Archive dùng danh sách source đã được giới hạn theo đợt, không lấy latest-global.
- Mỗi sửa là snapshot append-only; lưu cùng nội dung/tag hợp lệ không tạo thêm snapshot. Duyệt V1 pin approved snapshot trong cùng transaction với disposition/audit. Mutation dùng lock MGHP→round→root/CAS hiện hành, không gọi network trong transaction.
- V35 additive tạo `mghp_checklist_online`, unique approved theo bản nộp, ISJSON/nguồn/FK/trigger append-only; evaluation có nullable FK `checklist_online_id`. Migrations cũ bất biến. JSON tại đây là snapshot audit có version, không generic rule engine hoặc thay các bảng chính sách quan hệ.
- V2 application chỉ nhận `criteria:[]`, evidence chung `criterionId:null`; server tự pin snapshot đúng nguồn approved. Snapshot không thay bằng dữ liệu client. Luồng dat vẫn kiểm giấy/nguồn/tuổi/khoảng chứng minh. Reject cần reason, periods rỗng, không cần failed evidence giả.
- React: checklist riêng dưới section PDF, đổi/auto-next PDF giữ state; lỗi save giữ input và khóa duyệt đến khi đọc lại/lưu hợp lệ. V2 giữ kiểm giấy + ngày chứng minh + đề xuất thời gian, bỏ khối nhập criteria lặp. Kết quả confirmed vẫn hiển thị actor/time V1. Lịch sử CV/archive chỉ đọc.

## Kiểm chứng đã thực hiện

| Mức | Kết quả thực tế | Phạm vi |
|---|---|---|
| Unit Java | 23 PASS, 0 fail/error/skip | Catalog3 và regression disposition/evaluation/lifecycle/decision/archive |
| SQL/HTTPS/security | 14 ca duy nhất PASS, 0 fail/error/skip (13ca +1regression riêng) | SQL Server `ctsv_v1_checklist_test_20261128`, migration/JPA, JWT thật, CAS hai request200/412, rollback audit, source mới, immutable snapshot, V1→V2, reject, strict JSON/media, archive scope |
| Frontend model | 31 PASS, 0 fail/skip | Checklist/source/snapshot, V2/common evidence và regression review; benefit fixture giữ nguyên luật criteria |
| React production build | PASS | TypeScript + Vite; warning kích thước chunk hiện hữu, không build failure |
| DEV upgrade | V35 đã áp và launcher READY | `localhost\DEV2022/ctsv_dev`; kiểm Flyway/Hibernate cuối ở evidence bàn giao |
| Playwright DEV | 19 nhóm chức năng PASS +1nhóm chuẩn bị fixture, 0 lỗi JavaScript | React/Spring/SQL/Cloudinary download thật; không lấy prototype hoặc screenshot riêng làm nghiệm thu |

SQL/HTTP dùng file metadata synthetic, không gọi CA/Cloudinary; không báo REAL storage integration từ chúng. Browser dùng React/Spring/SQL thật và PDF từ kho Cloudinary thật, không mock API nghiệp vụ. Không ký CA mới trong delta này.

Lệnh tại `D:/7rd_semester/pbl6_src/ctsv`:

```powershell
.\mvnw.cmd '-Dtest=OnlineChecklistDefinitionTest,ApplicationDispositionRulesTest,ApplicationDispositionHttpShapeTest,EvaluationRulesTest,ReviewLifecycleRulesTest,DecisionRulesTest,RoundArchiveRulesTest' test
$env:P00_SQL_PORT='56826'
$env:PATH=(Join-Path $env:USERPROFILE '.m2/repository/com/microsoft/sqlserver/mssql-jdbc_auth/12.10.2.x64')+';'+$env:PATH
.\mvnw.cmd '-Dv1checklist.test.enabled=true' '-Dit.test=OnlineChecklistHttpIT' test-compile failsafe:integration-test failsafe:verify
node --test frontend/tests/mghp-online-checklist.test.mjs frontend/tests/mghp-v2-checklist.test.mjs frontend/tests/hard-copy-form.test.mjs frontend/tests/review-flow.test.mjs frontend/tests/review-lifecycle.test.mjs frontend/tests/p1-review-context.test.mjs
node frontend/e2e/v1-checklist-dev.cjs
```

`frontend`: `npm run build`. Browser harness tương tác giữ context khi fail; các action phải chạy đúng trình tự ghi tại manifest. JWT/password chỉ trong RAM, không ghi storage state/trace chứa token. Không package/verify vào executable JAR đang chạy; DEV stop→build→migrate→start đã dùng launcher, không clean/reset/repair.

Thứ tự action đã dùng trong harness trên fixture chưa xử lý: `seedRound` → `seedApplications` → `inspectUI` → `pdfScope` → `stale` → `supplementRequest` → `studentInspect` → `studentSubmit` → `preflight` → `resetAndReject` → `seal` → `v2Inspect` → `v2Approve` → `v2Reject` → `finalSeal` → `readonly` → `security` → `pdfStable` → `captureDataset`. Khi lỗi chỉ chạy lại đoạn resume tương ứng, không khởi động lại toàn luồng hoặc lặp upload. Lần này sau đó dọn đúng owned fixture, seed mới, chạy `handover` rồi `finish`. Không chạy các action ghi trên một bộ đã chốt hoặc tự mở lại/cleanup để lặp test nếu chưa xác minh đúng quyền và scope.

Kiểm cuối tài liệu:37liên kết file trong phần delta hợp lệ, syntax hai script E2E đạt, `git diff --check` trên các file code liên quan sạch; quét evidence không phát hiện JWT/private key/header bearer hoặc giá trị password/API secret. Không coi các kiểm tra này thay acceptance nghiệp vụ.

## Dọn dữ liệu DEV được owner giao

Owner trả lời inventory rõ ràng: **không cần backup, xóa dữ liệu mẫu cũ**. Quyết định này thay bước backup trong plan cũ chỉ cho lần dọn được giao. Đích guarded `ctsv_dev_owner=ctsv-local-dev-v1`, đúng instance và đúng7 round IDs: 20040/20047/20048/20049/20051/20052/30052.

Dry-run thực thi rồi rollback trước; lần đầu phát hiện FK tự tham chiếu version QĐ, rollback giữ7đợt/12hồsơ/0trigger tắt. Sửa thứ tự xóa leaf-first kể cả self-FK; dry-run lần hai đạt. Execute thật đã xóa656 dòng trong phạm vi phụ thuộc MGHP/Portal được duyệt, gồm7đợt/12hồsơ/8đánhgiá. 50 tập dữ liệu giữ lại được kiểm count/hash;41trigger được khôi phục đúng definition/state trước commit. FK/CHECK không bị tắt.

Readback sau commit:0đợt/0hồsơ,10biênnhận ký/10PDF ký chung,0trigger bị tắt. Giữ account/policy/student/process/semester/kho tệp/cloud và shared signing history. Seed mới có đánh dấu `CK28-DEV-20261128`, không sửa kết luận dữ liệu người dùng để giúp test PASS.

## Review và giới hạn

Một lượt review code độc lập theo workflow; đã sửa: application không còn nhận criteria trái contract, PUT kiểm media/UTF8/size, confirmed V2 giữ summary V1 đã pin. Ca RED được ghi rồi chạy GREEN13 HTTP. Review static không thay runtime. G8 giữ **WAIVED BY OWNER** theo phạm vi hiện hành, không đổi thành PASS; không miễn kỹ thuật bằng waiver.

Không tự commit/push/merge. Các phase nghiệm thu lịch sử và tổng Task ID giữ nguyên; delta ghi tại P06/P07/P08/P16 và archive read có liên quan. Kết quả cuối bên dưới.

## Kết quả cuối và bàn giao

**TECHNICAL PASS trong phạm vi delta**. [Manifest](evidence/mghp-v1-checklist-20261128/manifest.json), [browser assertions](evidence/mghp-v1-checklist-20261128/evidence.json), [plan đã đánh dấu](../../nghiepvu/09-trien-khai/mghp-v1-checklist-v2-simplification-plan.md). Browser có19nhóm chức năng +1nhóm seed, không cộng retry thành PASS mới. Java23/FE31/SQL-HTTPS14 là ba tập riêng; SQL14 gồm13ca ở log13 và1ca nguồn P10 chạy riêng.

| Browser | Đã xác minh tự động |
|---|---|
| B01–03 | Ba PDF thật đổi1→2→3→1/auto-next giữ checklist; thiếu mục chặn; refresh/approved readonly; stale412 giữ input, đọc lại rồi xử lý tiếp |
| B04–07 | CV gửi bổ sung, SV sửa kê khai và gửi phản hồi thật; bản mới0check, bốn snapshot cũ giữ nguồn; từ chối online bắt lý do và terminal |
| B08–09 | Một hồ sơ và vòng bổ sung chưa xong tạo đúng2blocker; chưa chốt không vào V2; chốt tự đóng nhận, chỉ2hồsơ approved chuyển V2 |
| B10–14 | V2 không criteria lặp, giữ giấy/dateproof/readiness, proposal và confirm/reject; reject không fake evidence; chốt cả đợt, readonly, refresh vẫn có actor/time V1;390px không tràn |
| B15–16 | SV/Admin Auth bị chặn2direct routes; SV không thấy history nội bộ/context;0pageerror |
| B17–18 | PDF thật trong V2 sau đối chiếu và resize/mobile; handover qua menu, một dropdown, fresh pending hồ sơ cho CV/SV |

**Ảnh:** [V1 đã duyệt](evidence/mghp-v1-checklist-20261128/02-v1-approved.png), [bổ sung làm mới checklist](evidence/mghp-v1-checklist-20261128/04-new-submission-reset.png), [V2/PDF thật](evidence/mghp-v1-checklist-20261128/12-v2-confirmed-real-pdf.png), [mobile/PDF thật](evidence/mghp-v1-checklist-20261128/13-v2-mobile-real-pdf.png), [mẫu bàn giao](evidence/mghp-v1-checklist-20261128/14-handover-new-public-round.png). Ảnh07/08 chụp lúc PDF còn loading sau mutation; không nhận riêng ảnh đó làm bằng chứng PDF. B01/B17 có canvas/file ID và pixel-content assertions. Không ghi trace/raw network/storage-state chứa token.

Các lần lỗi harness đã giữ trong evidence và xử lý đúng ca: reload danh sách phải mở lại hồ sơ; locator alert bị trùng; preflight đếm2blocker thay vì1hồsơ; sai tên dialog và promise chưa được handle; root landing cần “Tiếp tục đăng nhập”; đếm dropdown trước khi navigation xong. Không sửa expected của ứng dụng để xanh. Có1lần HTTP read timeout khi chạy regressionP10, chạy lại đúng ca không tăng timeout và đạt. Một lỗi compile của test do tham chiếu biến fixture đã sửa trước khi chạy lại. Không còn FAIL/BLOCKED trong phạm vi; các giới hạn không được coi là PASS.

**DEV hiện hành V38**, source/build hash khớp, Flyway validate38migration đạt; V35 checksum 538535743. V36–V38 quản lý chính sách phát sinh từ công việc khác trong cùng workspace; giữ nguyên, không nhận chúng là code do delta này triển khai. Các ca browser chính chạy trên V35; final handover smoke đã chạy lại trên V38. Lần mất kết nối cuối do DEV đang được restart bên ngoài task, đã chờ READY rồi kiểm lại.

Bộ test cũ round30053/apps10044–10046 đã được lưu snapshot và dọn riêng sau acceptance:123dòng owned fixture,36tập dữ liệu ngoài scope kiểm hash,22trigger khôi phục. Không sửa code/nguồn để hoàn tác trạng thái, không reset DB. Seed mới qua API thật, reuse cùng PDF, không upload thêm.

**Mẫu hiện tại để owner thao tác:** đăng nhập dev.chuyenvien → Tiếp nhận & bổ sung hồ sơ → chọn “2026–2027 — Học kỳ DEV giả lập — SYNTHETIC · Thực hành checklist V1 và bản cứng V2”, code CK28-DEV-20261128, round30054. Ba hồ sơ M1 #10047, M2 #10048, M8 #10049 đều pending, checklist chưa tích, V1 có thể xử lý từ đầu. dev.sinhvien thấy đúng3hồsơ này trong Hồ sơ của tôi. M1 có3PDF, M2/M8 dùng policy synthetic có1giấy; không giả rằng file demo chứng minh điều kiện pháp lý thật. Đợt chưa chốt nên V2 chưa thấy mẫu này, đúng nghiệp vụ.

Readback:1đợt mẫuopen/3hồsơsubmitted,10biênnhận/10PDF ký chung,0trigger tắt. Không backup theo quyết định owner cho lần dọn; không xóa kho cloud/tài khoản/chính sách.

**Giới hạn:** REAL browser đại diện M1/M2/M8; sáu M khác được kiểm catalog unit/prototype, chưa nhận full browser từng M. Một student owner không chứng minh cross-owner; không chạy lại toàn suite hoặc CA/kế toán. Archive bounds/read-only kiểm SQL/HTTP, không tạo completed DEV giả để chạy archive UI. Các giới hạn này không chặn delta hiện tại và không thay trạng thái các phase khác. G8 giữ WAIVED BY OWNER theo phạm vi hiện hành, không PASS. Không commit/push/merge.
