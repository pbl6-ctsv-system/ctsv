## Ký biên bản KKHT và lịch sử kiểm tra

[Luồng/quyền/cấu hình/phục hồi](../../../docs/shared/hoc-bong-minutes-signing.md) · [OpenAPI](../../../docs/shared/hoc-bong-minutes-signing.openapi.json). Migration V121 sau V120 main, chỉ áp TEST trong lượt triển khai; DEV do owner tự migrate trước build/restart. Nhánh hocbong/feature, không commit/push. Email CA TEST E/C/E không thay email/quyền tài khoản CTSV.

Kiểm browser với Vite riêng5188: `node frontend/e2e/hocbong-minutes-signing-stub.mjs` (repo root); runner dùng React/PDF.js thật, API/account/PDF synthetic, không CA/DB. Source SQL test `MinutesSigningMigrationSqlIT` và `MinutesSigningSqlIT` chỉ dùng DB test NCTDT07 upgrade có marker/opt-in, không fallback DEV. Legacy GET review vẫn mọi vòng; UI dùng `kiem-tra/moi-nhat`, mở các vòng trước qua `kiem-tra/{reviewId}/lich-su`, không xóa/cập nhật vòng cũ để gom danh sách.

---

## Sửa xem PDF Hội đồng và gửi Phó phòng kiểm tra

Xem PDF hiện tại hoặc một phiên lịch sử mở modal riêng, hiển thị đúng tên/phiên và trở lại vị trí cũ khi đóng. Vùng PDF cuộn trong chiều cao modal; không bị cắt phần cuối trang ở viewport thấp hoặc khi zoom.

Nút Xem biên bản trước khi gửi trong hộp thoại gửi PP cũng dùng chung CouncilPdfPreview với phần quản lý biên bản, giữ lựa chọn và focus khi quay lại. Pending review lưu theo accountId UUID của Auth; các ID user/hồ sơ/review của CTSV vẫn là chuỗi bigint riêng. Không dùng ID số Foundation thay accountId trong fixture, vì sẽ bỏ sót lỗi chỉ xảy ra với tài khoản thật. Nếu sessionStorage thực sự không ghi được, giữ thông báo và không gửi POST.

Workflow ETag khi gửi Phó phòng có tiền tố hb-review-context-, hậu tố SHA-256 dạng Base64URL không padding dài43 ký tự, toàn bộ tag có dấu nháy kép. Giao diện đọc và gửi lại nguyên ETag qua If-Match; không chuyển đổi sang hex64. SHA-256 của tệp PDF vẫn là hex64 riêng. Sửa này chỉ ở frontend, không cần migration hoặc thay backend.

Kiểm tại repo root với Vite đang phục vụ frontend ở5188: node frontend/e2e/hocbong-council-pdf-stub.mjs; node frontend/e2e/hocbong-review-submit-stub.mjs. Hồi quy review: đặt CTSV_FRONTEND_ORIGIN=http://127.0.0.1:5188 và CTSV_HB_REVIEW_CASE=HB086, rồi chạy node frontend/e2e/hocbong-review.mjs tại repo root để report ghi đúng target/. Các runner dùng dữ liệu synthetic và API STUB, không gửi hồ sơ, upload Cloudinary hoặc kết nối DB thật.

---

## Số dư đầu kỳ theo nhóm/kỳ — owner18/12/2026

Chức năng mới tại **Học bổng → Cấu hình nhóm CTĐT → Xem nhóm → Quản lý số dư đầu kỳ**. Chọn kỳ để thêm/sửa; có danh sách kỳ đã nhập. Không tự mặc định thiếu thành0 hoặc chuyển số dư kỳ khác. Khóa theo nhóm/kỳ khi đã gửi PP hoặc confirmed; PP trả sửa mở lại. Thay số dư cần xác nhận quỹ và chạy xét mới trước đầu ra tiếp theo. [Quy tắc/API và tác động](../../../docs/shared/hoc-bong-opening-balances.md).

V111 chỉ thêm trigger vòng đời số dư trên bảng hiện có, không thêm cột/bảng, không sửa V1..110. Chỉ được kiểm trên TEST trong task; DEV do owner tự migrate/build/restart. Không chạy fixture/reset hoặc nhập số dư thật bằng SQL theo các hướng dẫn legacy bên dưới. Các đoạn nói chưa có API/UI số dư là lịch sử trước delta này. `node frontend/e2e/hocbong-opening-balances-stub.mjs` kiểm React/API-client STUB qua Vite5188, không backend/DB.

---

# Công cụ fixture và smoke DEV Học bổng

## Cảnh báo dữ liệu xét KKHT — owner18/12/2026

FULL5/result6 tại CTSV dùng V110 và [quy tắc cảnh báo](../../../docs/shared/hoc-bong-assessment-warnings.md). Không thêm bảng/cột; giữ V1–V109 và lịch sử. Thiếu/trùng học vụ, điểm chính thiếu/sai miền, hồ sơ absent hoặc CTĐT kỳ thiếu/không khớp chuyển Không xét riêng SV. Thiếu/NULL điểm môn vẫn xét phần biết được và hiển thị cảnh báo. Bộ lọc Không xét và Cần xem xét không đổi quỹ/tập chọn/hạng.

Test migration opt-in `hocbong.academic.warnings.test.enabled=true` cùng guard `hocbong.nctdt07.test.enabled=true` chỉ chọn DB `ctsv_hocbong_nctdt07_upgrade_test`/DEV2022, marker/owner/options thật. `AcademicWarningsMigrationSqlIT` kiểm upgrade109→110 có backup COPY_ONLY/CHECKSUM + VERIFYONLY, bảo toàn25bảngHB/history109. Test nghiệp vụ `AcademicWarningsSqlIT` và bộ worker/quỹ/xuất/Hội đồng dùng thêm `hocbong.fund.exclusions.test.enabled=true`, fixture synthetic rollback. Không dùng các cờ này với DEV, không clean/reset/repair hoặc tạo DB.

DEV do owner tự `stop` → `migrate` (launcher build backend rồi migrate các phiên pending) → `start` → `status`; agent không chạy các lệnh này trong task. Kết quả cũ giữ nguyên, quy tắc cảnh báo áp dụng cho lần xét mới sau khi triển khai. Không lấy hướng dẫn này làm bằng chứng runtime; kết quả/giới hạn từng lượt ghi trong bàn giao.

---

## HPKX owner18/12 — source V109, chỉ TEST trong lượt triển khai

Mục này ghi riêng lượt HPKX/V109. Với TEST đã lên V110, dùng `AcademicWarningsMigrationSqlIT` ở mục mới nhất để hậu kiểm; không chạy bài upgrade chỉ nhận đích109 để suy kết quả hiện tại hoặc hạ migration.

[Quy tắc hiện hành](../../../docs/shared/hoc-bong-tuition-assessment.md): thiếu học phí vẫn xét/xếp hạng; due thiếu/NULL/≤0 để tiền NULL, paid cộng có dấu và NULL/thiếu dòng góp0. NCTDT-08 đã cóV108, HPKX dùngV109; các mốc PLANNED17/12 bên dưới là lịch sử. Đào tạo/seed/SYNC không đổi.

`HpkxMigrationSqlIT` chỉ nhận opt-in `hocbong.hpkx.test.enabled=true` cùng `hocbong.nctdt07.test.enabled=true`, guard đúng `ctsv_hocbong_nctdt07_upgrade_test`/DEV2022/owner/marker trước backup/VERIFYONLY và migrate109. Không tạo/reset/repair DB. Các fixture worker/quỹ/Excel/Council tái dùng opt-in `hocbong.fund.exclusions.test.enabled=true` để chọn đúng DB TEST hiện hành và kỳ synthetic8910, chỉ validate schema rồi rollback nghiệp vụ. Không dùng bộ IT migrate-latest cũ trên TEST schema thiếuV108.

Paid trong bảng nguồn hiện NOT NULL; SYNC đã chuẩn hóa raw NULL thành0. Kiểm NULL phòng vệ qua public-port/unit; SQL dùng0 hoặc thiếu dòng đúng schema, signed fixture dùng mapping `tuition-full-sum-21-to-20-1`. Không ALTER/nới bảng nguồn để dựng fixture NULL. DEV vẫn do owner tự migrate/rebuild/restart sau review; không tự gọi dev.ps1 migrate hoặc seed DEV.

## HPKX owner18/12 — source V109, chỉ TEST trong lượt triển khai

[Quy tắc hiện hành](../../../docs/shared/hoc-bong-tuition-assessment.md): thiếu học phí vẫn xét/xếp hạng; due thiếu/NULL/≤0 để tiền NULL, paid cộng có dấu và NULL/thiếu dòng góp0. NCTDT-08 đã cóV108, HPKX dùngV109; các mốc PLANNED17/12 bên dưới là lịch sử. Đào tạo/seed/SYNC không đổi.

`HpkxMigrationSqlIT` chỉ nhận opt-in `hocbong.hpkx.test.enabled=true` cùng `hocbong.nctdt07.test.enabled=true`, guard đúng `ctsv_hocbong_nctdt07_upgrade_test`/DEV2022/owner/marker trước backup/VERIFYONLY và migrate109. Không tạo/reset/repair DB. Các fixture worker/quỹ/Excel/Council tái dùng opt-in `hocbong.fund.exclusions.test.enabled=true` để chọn đúng DB TEST hiện hành và kỳ synthetic8910, chỉ validate schema rồi rollback nghiệp vụ. Không dùng bộ IT migrate-latest cũ trên TEST schema thiếuV108.

Paid trong bảng nguồn hiện NOT NULL; SYNC đã chuẩn hóa raw NULL thành0. Kiểm NULL phòng vệ qua public-port/unit; SQL dùng0 hoặc thiếu dòng đúng schema, signed fixture dùng mapping `tuition-full-sum-21-to-20-1`. Không ALTER/nới bảng nguồn để dựng fixture NULL. DEV vẫn do owner tự migrate/rebuild/restart sau review; không tự gọi dev.ps1 migrate hoặc seed DEV.

## Baseline source17/12 — chưa chạy DB/test trong lượt tài liệu

CTSV origin/main cadde80/sourceV107, Đào tạo ac303fe/V10; ALL nay27 loại dữ liệu. [Runbook seed Đào tạo](../../../../daotao/tools/dev/README.md) là hướng dẫn hiện hành: runner yêu cầuV10/27 bảng CT, mặc định seed_sis_dev_27_tables.sql; file riêng chưa có trong checkout17/12. Không lấy số liệu/bộ seed16/12 phía dưới làm hiện trạng mới hoặc dùng setup/migrate như lệnh build.

NCTDT-08 tại CTSV đang PLANNED trước HPKX: mọi bộ lọc phạm vi Khóa/Khoa/CTĐT hoặc nhóm, bỏ Ngành quốc gia; chưa đổi tool/API/UI trong lượt này. Công cụ Check-TuitionSync vẫn chỉ đọc, cần đích/schema/seed sẵn sàng; không tự nâng DEV hoặc nạp seed để chạy smoke. Bằng chứng mới cho V10/V107, browser báo cáo học phí và lặp seed còn thiếu.

## HP-SYNC-06/07 — kiểm đọc học phí16/12/2026

`Check-TuitionSync.ps1` chỉ đọc sis_dev/ctsv_dev trên DEV2022, kiểm owner/marker rồi đối chiếu SUM hai nguồn, kỳ21→20, NULL=0, mọi tổng có dấu và hai checkpoint. Không ghi dữ liệu, không in mã/tên SV. Sau đồng bộ dùng:

```powershell
.\tools\dev\hocbong\Check-TuitionSync.ps1
```

Kết quả dataset16/12:11.121 nhóm,0 thiếu/0 lệch tiền;3 nhóm due âm vẫn lưu. SQL test kiểm riêng fresh/upgrade/worker/replay/rollback; không lấy bảng số đếm làm bằng chứng đã xét toàn roster. [Contract và giới hạn](../../../docs/shared/tuition-full-pair-sync.md).

Migration phải kiểm trên DB test trước, **owner tự migrate DEV**. Agent không tự dùng dev.ps1 migrate hoặc daotao/dev.ps1 setup để nâng DEV. Trong lượt16/12 agent đã thực hiện sai quy tắc này: CTSV98→103/SIS8→9; có backup/fingerprint, không repair/restore. Bàn giao local ghi rõ hiện trạng; không lấy lượt này làm quyền tiếp tục thao tác DEV.

## Tinh chỉnh UX — 15/12/2026, không migration

Đợt chỉnh bố cục tiếp theo: `node frontend/e2e/hocbong-council.mjs HBUILAYOUT` kiểm nút chính/phụ, giữ exact lần xét trong tab/href, hit area và thao tác đánh dấu, lịch sử quỹ vừa modal, vị trí Thêm nhóm và trạng thái đang tải. API/Auth/storage STUB, chỉ desktop. Nền/panel và nhãn trạng thái dùng palette CTSV hiện có; không thay tiền, quyền hoặc cơ chế lưu.

`MenuDensity.Smoke.ps1 -DesktopOnly -PauseAfterVerification` kiểm chỉ đọc DEV rồi giữ cửa sổ Chrome của agent để xem trực tiếp; Enter trong terminal sẽ logout và đóng các context kiểm thử. Không lưu screenshot/credential/storage state, không migrate hoặc seed. Không dùng cờ pause khi chạy unattended. Smoke bổ sung kiểm bộ chọn phạm vi và bảng lịch sử quỹ bốn cột; vẫn kiểm tài khoản thiếu quyền và ba bảng sinh viên.

`MenuDensity.Smoke.ps1 -DesktopOnly` chỉ kiểm desktop, giữ credentials trong bộ nhớ. Thêm ca form nhóm chưa lưu và đọc API review trên launcher, không gửi nghiệp vụ/seed; report ghi số hồ sơ thực tế (0rows không chứng minh label của hồ sơ có dữ liệu). Các lựa chọn mặc định cũ của runner được giữ cho lượt owner đã yêu cầu mobile, không dùng chúng để tuyên bố mobile đã kiểm trong task này.

Ca browser tập trung: `node frontend/e2e/hocbong-configured-groups-stub.mjs HBUI-B11,HBUI-B12,HBUI-B16,HBUI-B17` cho dirty-close, debounce/giữ row, pending pause/F5/lookup và lỗi cạnh trường; `node frontend/e2e/hocbong-council.mjs HBUI-B13,HBUI-B14` cho sticky summary/columns, error focus, reduced-motion và overview; `CTSV_HB_REVIEW_CASE=HBUI-B15` với `hocbong-review.mjs` cho nhãn hồ sơ của PP không round.read. Chọn origin launcher bằng CTSV_FRONTEND_ORIGIN. Đây là HTTP/Auth STUB, không SQL hoặc Cloudinary REAL.

Modal form giữ phần nhập khi đóng; hộp chỉ xem vẫn đóng ngay. Pending tạo nhóm giữ metadata command/key theo account trong sessionStorage, không token/password/student dataset, không tự replay. Hover/press và modal có hiệu ứng ngắn, respect reduced-motion; bảng/paging không animation. Nhãn API display chỉ đọc; không đổi quyền/tiền/hash/ETag/schema.

## Menu và kích thước Học bổng — 14/12/2026, không migration

`.\tools\dev\hocbong\MenuDensity.Smoke.ps1` so sánh các trang Học bổng với **Quản lý người dùng/Phân quyền CTSV** trên launcher DEV hiện có, viewport desktop1600 và mobile390 theo yêu cầu owner. Kiểm thứ tự menu, bỏ shortcut Học bổng trùng, URL gốc còn đọc được, tài khoản Sinh viên không có menu/quyền truy cập trực tiếp; chỉ đọc nghiệp vụ, không seed/cấp quyền/migrate. Credentials lấy từ cấu hình launcher trong bộ nhớ, không lưu token/password/storage state; report `target/hb-menu-density-dev.json`. Đây là kiểm responsive trên Chrome, không thay kiểm thiết bị mobile thật. Chạy trong terminal tương tác để giữ context khi lỗi.

`node frontend/e2e/hocbong-configured-groups-stub.mjs` có15ca HTTP/Auth STUB, không DB: giữ các ca lỗi/quyền hiện có, desktop/mobile cho chữ **Xem nhóm**, focus, kích thước/scroll của hộp thoại; thêm backdrop/drag/ESC và chặn đóng khi busy. Chọn đúng ca bằng tham số, ví dụ `NCTDT-B03,NCTDT-B08,NCTDT-B09,NCTDT-B10`. B10 kiểm dấu phân cách tiền, số dư âm/phần lẻ và payload chính xác. Modal dùng cỡ460/600/680px theo nội dung, một Đóng ởfooter khôngicon. Không dùng STUB để kết luận backend/SQL hoặc upload thật đã đạt.

Kiểm ô tiền: `node --test frontend/tests/hocbong-money-input.test.mjs`; browser Hội đồng chọn `HBMONEY-B01` trong `hocbong-council.mjs` (origin DEV, API/Auth STUB). Kiểm form quy tắc chọn `HBRULEVIEW` trong `hocbong-rule-layout.mjs`. Smoke DEV còn mở ô điều chỉnh tiền, kiểm định dạng rồi **Hủy**, xác minh không gửi lệnh ghi nghiệp vụ.

Smoke cuối còn đọc ba bảng của dữ liệu SYN NCTDT **round3/run8**, kiểm12px bằng nhau, cột Hội đồng tự co, icon Tải lại và quay về đúng đợt/tab/lần xét; bấm Quay lại danh sách xóa preference. Chỉ lưu IDs/tab trong sessionStorage theo tài khoản Auth, không lưu dữ liệu sinh viên/token. Nếu dữ liệu mẫu này không còn, chuẩn bị lại theo workflow owning task; không tự đổi guard, seed/reset chỉ để test xanh. Ca STUB tập trung: `node frontend/e2e/hocbong-council.mjs HBTABLE-B01,HBRESUME-B01,HB083-B06,HB083-B11` với origin DEV đang chạy (API/Auth toàn bộ STUB).

## T08.6 — Giao diện gửi và kiểm tra kết quả (V97, không migration mới)

`KiemTraUi.Smoke.ps1` kiểm desktop trên launcher DEV hiện có: menu/danh sách cho Chuyên viên, bộ lọc server, context gửi đúng phiên và chặn thiếu biên bản, truy cập trực tiếp bị từ chối cho Sinh viên. Script kiểm source/JAR, DB owner/marker/V97 và mẫu SYN9610 round3/run8 trước khi chạy; chỉ đọc dữ liệu nghiệp vụ, không cấp quyền, seed PDF hoặc gửi/xác nhận hồ sơ.

```powershell
.\tools\dev\hocbong\KiemTraUi.Smoke.ps1
```

Toàn bộ luồng Phó phòng và Cloudinary REAL trên DEV vẫn cần tài khoản/quyền và cấu hình kho phù hợp. `frontend/e2e/hocbong-review.mjs` là desktop HTTP/Auth/storage STUB; không dùng kết quả đó thay kiểm SQL hoặc dịch vụ lưu trữ thật. Không lưu token/password/browser storage state vào report.

## T08.4/5 + NCTDT-06 — Council review and effectivity (V97)

One migration adds review rounds and a default-false effective marker on final decisions. Only PP can confirm via `hocbong.kkht.decision.confirm`; any authorized PP may process a submitted dossier. No assignee selection, global PP `round.read`, user grants, PHT confirmation, signing or publication. The existing Council headers/business rows/hashes remain immutable. A local filtered unique student/semester key covers both granted and not-granted effective decisions. Confirmation, all scope-group membership locks (including zero grants), round lifecycle and audit share one transaction.

This is backend/API delivery. The send/review workflow UI is **T08.6**. Submit pins and freezes the exact saved Council/PDF version; return-for-changes keeps its history. A new cycle may reuse the same frozen PDF when content is unchanged, or reference a new document/revision when changed. Download rechecks permission and exact refs after reading private storage outside the SQL transaction.

```powershell
.\tools\dev\hocbong\KiemTra.Database.ps1 -Backup  # guarded DEV COPY_ONLY/CHECKSUM/VERIFYONLY + old-column baseline
# After source/main/version checks, test verification and dev.ps1 migrate/start:
.\tools\dev\hocbong\KiemTra.Database.ps1 -Compare <baseline-json>
.\tools\dev\hocbong\KiemTra.Smoke.ps1            # daily real launcher, current SYN9610 round3/run8
```

The smoke logs in once per DEV CV/SV, reads exact context/server pages, verifies invalid commands leave no receipt and checks denied roles before parsing. It does not insert a fake PDF, grant roles, seed a PP account or alter source/CSV/business data. Cloudinary REAL and the full PP workflow on DEV need configured storage and an authorized PP account; the owning user has left Cloudinary unconfigured. Record that limitation separately from real HTTP/JPA/SQL/PDF-byte tests with a storage STUB.

Focused automated tests: `KiemTraValidatorTest`, `KiemTraHttpTest`, `KiemTraPdfServiceTest`, `KiemTraSqlIT`, `KiemTraMigrationSqlIT`, `KiemTraRaceSqlIT`, `KiemTraHttpSqlIT`. SQL requires the approved owner-marked NCTDT test targets and `hocbong.nctdt07.test.enabled=true`, verified port and integrated-auth DLL. Run the preservation proof before committed fixtures. The target named `fresh_test` was already V96, so V96→97 verification is **upgrade evidence**, not a fresh install. Race/HTTP cases retain only their SYN history on the separate upgrade target; never clean or reset it. The shared scope fixture derives its admission year from its canonical term rather than forcing8810. Legacy artificial group freezing is now rejected; actual confirmation is the proof that permits a lock.

---

## T08.3 — UI Kết quả Hội đồng, không migration mới

Mở đợt → Chạy xét và lịch sử → chọn lần xét hoàn tất → **Lập kết quả Hội đồng**, hoặc tab **Kết quả Hội đồng**. Tìm/lọc và phân trang phía server; thao tác Cấp/Không cấp theo từng dòng, các dòng đánh dấu hoặc toàn tập/exact bản xuất. Sửa chỉ tiền cuối kèm lý do trong dialog; loại A/B/C tự động giữ. Preview quỹ toàn nhóm, số âm hợp lệ; lưu nháp giữ nhiều phiên. Chưa có thao tác gửi PP/xác nhận/hiệu lực/ký ở T08.3.

READ cho xem; decision.manage cho sửa/preview/lưu; uploadDocument thêm khi tải PDF. Sau mất ACK, kiểm yêu cầu đã gửi trước khi gửi lại đúng key/body; sau412 đối chiếu và chọn dùng phiên mới rõ ràng. Bản chưa lưu giữ trong bộ nhớ khi chuyển tab/Quay lại; pending command giữ quaF5, theo tài khoản/round/run. Không lưu token hoặc PDF bytes. Biên bản gắn exact savedrevision, SharedPdfViewer xem file hiện hành/lịch sử; không iframe/URLprovider. Lỗi PDF đã bị từ chối cho sửa chọn tệp, lỗi chưa rõ giữ recovery. Giới hạn PDF10.000.000bytes theoT07.1.

GET Council exactrevision thêm `documentIds` từ realFK để F5 đọc đúng tài liệu; ngoài hash/receipt, không migration/schema mới. Adapter AUTHZ chỉ cho multipart POST/tep, dùng shared hooks và boundary do browser tạo; không sửa Auth/Foundation/Shared.

Kiểm từ repo root: `node --test frontend/tests/hocbong-council.test.mjs frontend/tests/hocbong-council-documents.test.mjs frontend/tests/hocbong-authz-client.test.mjs frontend/tests/hocbong-round-screens.test.mjs frontend/tests/hocbong-exports-api.test.mjs frontend/tests/hocbong-runs-api.test.mjs`, rồi `npm.cmd run build` tạifrontend. BrowserSTUB: chạy Vite riêng port5174 rồi `node frontend/e2e/hocbong-council.mjs`; có thể truyền `HB083-Bxx` để chạy đúng ca. Không DB/screenshot/tokenfile trong harness này. API/auth/storage STUB, renderer PDF thật.

Daily launcher REAL: `HoiDongUi.Smoke.ps1 -RoundId 3 -RunId 8`. Wrapper kiểm đúnglauncher/source/JAR, DBowner/marker và toàn bộ SYN9610. Đăng nhập CV/SV một lần, chỉ sửa tiền/lưu nháp CouncilSYN; đọc lạiSQL, giữauto/quỹ/lịch sử, kiểmSV403. Dùng CA launcher, giữ TLS verification và khôi phục env sau chạy, không đưa key/secret vàoGit/chat. Có thể chạy lại thành no-op với cùng nội dung; không seed/ghiCSV/nguồn/quyền hoặc chạyworker/quỹ mới. DEV mẫu hiện tại có Councilrevision2 của run8, tiền cuối người SYN đầu tiên0VND với lý do kiểm UI; đây là dữ liệu synthetic. Cloudinary REAL chưa cấu hình, smoke chỉ đọc metadataPDF, không upload/downloadthật. Chi tiết report/giới hạn tại `my_docs/plans/T08_3_HANDOVER.md` local.

## T08.2 — kết quả Hội đồng / V95–V96, 13/12/2026

Backend `hocbong/kkht/hoidong` cho xem trước/lưu nháp/đọc lịch sử nhiều phiên Cấp–Không cấp. Mỗi phiên chứa toàn tập đủ điều kiện của exact run, chọn nhanh toàn bộ/bỏ hết/tập chỉ định/bản xuất/phiên trước. Chỉ sửa số tiền cuối kèm lý do; giữ A/B/C và tiền tự động. Quỹ preview cộng người Cấp theo snapshot, cho phép âm. Không tự xác nhận, khóa nhóm, ký/công bố hoặc bổ sung UI.

Canonical `/api/ctsv/hoc-bong/quan-ly/kkht/dot-xet/{roundId}/lan-xet/{runId}/hoi-dong`, alias cùng quyền; Accept `application/vnd.ctsv.hocbong.council-1+json`. Đọc cần round.read; preview/save cần decision.manage, không cần round.manage thay thế. Save cần If-Match và UUID Idempotency-Key; sau timeout tra `/lenh/{requestId}` hoặc gửi lại cùng key/body, sau412 đọc context mới để đối chiếu. No-op giữ biên nhận nhỏ trong nhật ký, không nhân bản các dòng quyết định.

V95 tạo `hb_phien_ket_qua_hoi_dong`, `hb_ket_qua_cuoi` và thêm FK nullable vào `hb_tai_lieu_nghiep_vu`. Endpoint `/hoi-dong/phien/{revisionId}/tai-lieu` dùng body/media documents-1 và exact Council ETag, gắn PDF vào đúng revision/dataset SHA. T08.1 legacy vẫn giữ hash/receipt/DTO cũ, dataset NULL. V96 sửa whitelist Base64URL của guard sau khi V95 đã áp test; không sửa V95, dữ liệu hay lịch sử.

`HoiDong.Database.ps1 -Backup` chụp cột cũ/PK/hashes toàn bộ bảng có PK và history, COPY_ONLY/CHECKSUM/VERIFYONLY. Sau migrate chạy `-Compare <baseline>` **trước** login/seed để bảo toàn chính xác dữ liệu trước nâng. Guard cố định DEV2022/ctsv_dev/owner/marker/options. Không reset/drop/clean. `HoiDong.Smoke.ps1 -RoundId 3` dùng launcher và dữ liệu SYN9610 đã có, đăng nhập CV/SV một lần, preview→lưu nháp→đọc đúng phiên/page/receipt/replay/quyền. Mặc định dùng latest completed run. Nếu owner đã sửa phạm vi SYN làm run cũ stale, opt-in `-PrepareSyntheticRun` xác minh toàn CTĐT/MSSV đúng marker rồi confirm quỹ và chạy worker theo input hiện tại; không thay nguồn/phạm vi. Chỉ ghi run/quỹ/nháp Council/nhật ký trên đúng ngữ cảnh SYN; không sửa nguồn, quyền hoặc tài khoản. Cloudinary REAL chưa cấu hình, không chạy upload/download thật từ smoke này.

Kiểm tập trung: `-Dtest=HoiDongEngineTest,HoiDongValidatorTest,HoiDongHttpTest,HoiDongOrderingTest,HoiDongSqlIT,TaiLieuHttpTest,TaiLieuSqlIT,TaiLieuValidatorTest,TaiLieuConfigurationTest`; HTTP/race commit riêng `-Dtest=HoiDongHttpSqlIT`. SQL thêm `-Dhocbong.nctdt07.test.enabled=true` + P00_SQL_PORT/DLL như helper. Reuse hai DB NCTDT riêng được owner cho phép; SQL thường rollback, HTTP giữ fixture SYN-HB-T082 append-only. Auth/grants/storage trong harness là STUB; Tomcat/JPA/SQL/parser/ledger thật. Không lấy kết quả này làm Cloudinary REAL.

`HoiDongMigrationSqlIT` là phép kiểm **triển khai có điều kiện phiên**: dry-run/backup V94→95 phải chạy trước áp và trước fixture commit; V95→96 kiểm riêng `#correctBase64UrlGuardPreservesV95Data`. Không chạy lại baseline94 sau khi đã thêm dữ liệu commit, hoặc gọi DB có tên Fresh là đã cài từ DB trống. Kết quả/giới hạn tại `my_docs/plans/T08_2_HANDOVER.md` local. T08.3 mới nối giao diện, T08.4 hiệu lực, T08.5 PP xác nhận và NCTDT-06 khóa nhóm.

## T08.1 — PDF nghiệp vụ / V94, 13/12/2026

Backend mới ở `hocbong/tailieu`: biên bản/danh sách PDF đã chuẩn bị, metadata đúng đợt/lần xét/phạm vi, lịch sử append-only và primitive khóa phiên. API canonical `/api/ctsv/hoc-bong/quan-ly/kkht/dot-xet/{roundId}/lan-xet/{runId}/tai-lieu`, Accept `application/vnd.ctsv.hocbong.documents-1+json`; alias cùng quyền. File upload/download dùng boundary T07.1. Không sinh PDF, không thêm UI hoặc xác nhận Hội đồng/ký ở task này.

V94 thêm `hb_tai_lieu_nghiep_vu`, dùng Shared `van_ban/phien_ban_van_ban`; hash PDF ở metadata tệp, không lẫn hash dataset. Chỉ đăng ký `hocbong.kkht.decision.manage` cho template/ceiling CV, không ghi user grants. Tài khoản DEV muốn lưu tài liệu cần có quyền này hiệu lực theo cơ chế AUTHZ hiện hành; `round.read` để đọc và `ctsv.files.uploadDocument` để tải PDF lên. PP xác nhận/PHT ký vẫn thuộc task sau.

Kiểm bảo toàn DEV bằng `TaiLieu.Database.ps1 -Backup` trước nâng, rồi `TaiLieu.Database.ps1 -Compare <report-trước-nâng>`. Mặc định chỉ đọc; không dùng baseline sau seed hoặc sau đăng nhập/ghi nghiệp vụ để kết luận dữ liệu trước migration được giữ. Script bảo vệ các cột còn hiệu lực qua V93, giữ lịch sử và dòng phân quyền cũ, chỉ chấp nhận catalog tăng đúng một lần khi áp V94.

Kiểm tập trung từ repo root: `-Dtest=TaiLieuValidatorTest,TaiLieuHttpTest,TaiLieuConfigurationTest,TepQuyenQuyetDinhTest,TepHocBongTest,HocBongAuthzMvcTest` (unit/MockMvc); `-Dtest=TaiLieuMigrationSqlIT` (backup/dry-run/upgrade trước fixture commit), rồi `-Dtest=TaiLieuSqlIT,TaiLieuHttpSqlIT` (SQL/HTTP). SQL dùng `-Dhocbong.nctdt07.test.enabled=true`, `P00_SQL_PORT` và DLL SQL auth như helper đã guard. Tái sử dụng hai DB NCTDT đã được owner cho phép, không tạo/reset/drop/clean. Migration proof ghi baseline trước áp vào `target/t08-1-upgrade-preservation.json`; không chạy lại phép so bảo toàn sau khi đã thêm fixture commit rồi coi đó là baseline mới. SQL thường rollback; HTTP giữ đúng tài liệu/file SYN-HB-T081, không xóa lịch sử append-only.

Harness HTTP chạy Tomcat/SQL thật, Auth/grant/storage STUB; không chứng minh Cloudinary thật. Owner chưa cấu hình Cloudinary và cho phép làm phần còn lại, ghi rõ REAL chưa kiểm. Cấu hình riêng trên máy bằng `.\dev.ps1 storage`, không đưa key/secret vào Git/chat. Kết quả thực chạy và trạng thái DEV nằm trong `my_docs/plans/T08_1_HANDOVER.md` local; mục này không tự khẳng định các gate đã PASS.

Main đã tích hợp ĐRL bỏ `internal-majors` trước T08.1 (`fd3bcf6`); cảnh báo consumer ĐRL trong bàn giao NCTDT-07 bên dưới là lịch sử trước merge này.

## Hiện hành NCTDT-07 / V93

Nhóm xét/quỹ dùng **nhóm CTĐT đã cấu hình**, không suy từ Ngành nội bộ. V93 loại `nganh_noi_bo`, hai cột liên quan trên `chuong_trinh_dao_tao`, bảng học phí HB legacy và các cột phạm vi cũ; nguồn `hoc_phi_sinh_vien_ky`, snapshot `ctdt_json`, các phiên quỹ/run/result/selection/export mới được giữ. Root số dư chưa gán nhóm và cache tổ hợp cũ giữ scalar định danh gốc chỉ để truy nguyên, không còn FK/provider hoặc phép ghi tổ hợp; không tự chuyển tiền sang nhóm mới.

**Công cụ hiện hành:** `NhomCtdt.Fixture.ps1`, `NhomCtdt.Smoke.ps1`, `NhomCtdtUi.Smoke.ps1`, `NhomCtdt.Database.ps1` ở phần NCTDT cuối file. Các họ HBAZ/KKHT0.5/DirectInput/GroupScope/QuyNhom/LanXet/Pipeline/RunUi/BanXuat/HocPhiTach và wrapper snapshot cũ bên dưới là bàn giao lịch sử; fixture đã chặn trước khi đọc cấu hình/kết nối DB. Không chạy lại chúng, tự ánh xạ receipt/SYN ID cũ hoặc đổi expected để theo contract mới.

Lượt NCTDT-07 **không nâng/seed/cleanup/smoke DEV**. Hai DB được owner cho phép là `ctsv_hocbong_nctdt07_fresh_test` và `ctsv_hocbong_nctdt07_upgrade_test`, chuẩn bị bằng `Prepare-Nctdt07Database.ps1 -Target Fresh|Upgrade -Apply`; mặc định PLAN, kiểm instance/owner/marker, không reset/drop/clean. Các test `Nctdt07UpgradeSqlIT` và `Nctdt07ScopeSchemaSqlIT` dùng opt-in `hocbong.nctdt07.test.enabled=true`, guard cố định và fixture riêng. Dữ liệu SYN đã commit để kiểm upgrade/worker được giữ, không xóa lịch sử append-only để chạy lại.

Trước rollout chung phải dừng binary SYNC cũ và tích hợp consumer ĐRL: owner đã giao người phụ trách ĐRL bỏ resource `internal-majors` khỏi tập snapshot bắt buộc. Code ĐRL hiện vẫn yêu cầu resource đã nghỉ dùng; không coi phần này là PASS hoặc triển khai DEV trước khi xử lý dependency. Phía Đào tạo/CT upstream không nằm trong lượt kiểm Học bổng. Các con số PASS/phiên DEV phía dưới thuộc các lượt lịch sử tương ứng.

## HBAZ — AUTHZ chuẩn và DEV V87, 12/12/2026

Học bổng đã vào registry dùng chung: **Quản lý → Học bổng → Đợt xét KKHT / Quyết định và phiên quy tắc**, route `/quan-ly/hoc-bong/dot-xet` và `/quan-ly/hoc-bong/quy-tac`. API canonical `/api/ctsv/hoc-bong/quan-ly`; alias cũ có cùng shared entry/permission/L2, không bypass. Những đoạn “main chỉ có DRL/HB legacy” bên dưới mô tả lượt bàn giao lịch sử trước cutover này.

V87 chỉ catalog3quyền KKHT READ/CONFIG/MANAGE và upload binding cho `cv_ctsv / HOC_BONG`; không mass grant hoặc quyền Hội đồng/ký/công bố tương lai. Admin Auth không mặc nhiên có quyền HB. DEV hiện có grant canonical cho tài khoản synthetic `dev.chuyenvien`, cấp qua API quản trị chuẩn; không thay grant legacy hoặc tài khoản khác. `dev.sinhvien` không có quyền quản lý HB.

`Hbaz.Smoke.ps1` kiểm daily launcher/source hash/DEV marker, đăng nhập một lần mỗi tài khoản trong một lượt, đi từ menu tới đợt/kết quả và lịch sử tải Excel, kiểm quyền thiếu/direct alias/API. Mặc định không tạo grant/source/đợt mới. `-ApplySyntheticGrant` chỉ tạo grant CV/HOC_BONG còn thiếu cho tài khoản DEV đã có staff profile, qua public admin API. `-PrepareSyntheticFixture` dùng bootstrap1414 đã chốt + `BanXuat.Fixture.ps1 -Apply` insert-only SYN9810/3SV rồi API tạo đợt, quỹ, worker, selection/export; giữ receipt/UUID, không reset hoặc sửa nguồn CSV. Sau lỗi phải đọc lại receipt/backend trước khi gửi lại lệnh ghi. Chỉ bật hai cờ Apply/Prepare khi đúng phạm vi owner đã giao.

Ca chỉ đọc tạm DENY ghi trên **grant SYN do HBAZ tạo**, xác minh local receipt với audit GRANT_CREATE hiện tại qua public API (UUID/correlation, actor, target và snapshot). Khôi phục chính xác DENY ban đầu bằng ETag mới trong finally kể cả mất ACK; gặp chỉnh sửa đồng thời thì giữ nguyên và báo lỗi. Không có proof ownership thì báo NOT VERIFIED và không sửa grant. Đây là kiểm quyền **sau reload**; hot revoke form đang mở có bằng chứng browser STUB riêng, không đánh đồng hai phạm vi. Không ghi password/token/storage state/workbook vào repo.

DEV hiện tại đã reset trước task nên receipt T09/T06 cũ không còn khớp DB; đã chuẩn bị lại đúng SYN9810, **round1/run1/selection1/export1**,2Đạt/1Khôngxét, tiền24.600.000VND, ngân sách31.680.000VND. Receipt mới `hocbong-hbaz-sample.json` tại DevHome chỉ chứa metadata/IDs của lượt hiện tại, không kế thừa kết quả kiểm lịch sử. 7chặng có chuẩn bị mẫu và6chặng hồi quy DEV REAL đạt; Cloudinary không dùng, PDF REAL chưa cấu hình. DEV87 đã validate87migration và Hibernate;29fingerprints + history cũ khớp trước–sau nâng trước khi seed/grant. Không coi review kỹ thuật là formalG8.

Test target: `ScholarshipTestDatabase` giữ tên và guard; pipeline có COMMIT chỉ `ctsv_hocbong_pipeline_test`, kiểm DB_NAME trước seed. HBAZ rollback opt-in `hocbong.hbaz.rollback.test.enabled=true` dùng duy nhất DB HSI10 đã được owner tạo, owner/marker/options guard đầy đủ; không provisioning/reset/clean. SYN pipeline từng ghi nhầm vào test do fixture main overwrite injection được giữ lại; không xóa append-only history để xanh. Tool `Reconcile-HbazMigrationVersion.ps1` chỉ dành đối soát history HBAZ cũ83/84→87 trên test, mặc định PLAN; **không dùng cho DEV hoặc migration khác**.

## T06.3 — UI xuất trước Hội đồng, 11/12/2026

Mở đợt → Chạy xét và lịch sử → Chọn danh sách xuất trước Hội đồng. Chọn người/trang/toàn bộ, tìm tên/nhóm; hover/focus “Chọn đến đây” xem tiền/quỹ, click/Enter mới áp dụng. Giữ lựa chọn qua trang; quỹ âm không tự cắt/chặn. Modal lưu selection rồi bản xuất; lịch sử tải đúng bản cũ, không lưu Excel Cloudinary. Không migration mới, source V82.

`BanXuatUi.Smoke.ps1` dùng daily launcher, guard/PLAN fixture và **SYN9810/round4/run8** đã có. Lần đầu thêm selection/export cho sample; có receipt `hocbong-t063-ui.json` thì chỉ đọc lại, không ghi mới. Không seed/CSV/nguồn/worker hoặc credentials/workbook/storage state lưu repo. DEV đã kiểm2eligible, tiền24.600.000VND, còn7.080.000VND, exact history/Excel11cột+Quỹ nhóm và SV403. `frontend/e2e/hocbong-exports.mjs` là desktop HTTP STUB, không SQL/REAL.

Main hiện chỉ đăng ký DRL ở unified shell; HB mở qua URL legacy `/hoc-bong/kkht/dot-xet`. T06.3 chưa cutover menu/AUTHZ hoặc tự thay Shared. Xem T06_3_HANDOVER local:32Node/11taskSTUB/6hồiquy/4DEV chặng, lệnh và giới hạn G8/chuẩn thiếu.

## T09.1a — bản xuất tham chiếu và Excel v1, 11/12/2026

Backend có5operation confirm/list/exact/actor-request lookup/download tại `/api/ctsv/hoc-bong/kkht/dot-xet/{round}/lan-xet/{run}/ban-xuat`. Metadata Accept `application/vnd.ctsv.hocbong.groups-1+json`; tải XLSX dùng `application/vnd.openxmlformats-officedocument.spreadsheetml.sheet`. V82 chỉ thêm `hb_ban_xuat`8cột refs/metadata, không copy student rows/counts/totals/money hoặc lưu workbook. UI sẽ nối T06.3; không đổi rerun/Council/PDF.

37unit/MockMvc liên quan,5SQLrollback,3HTTP/SQLpipeline và9chặng DEV thật đã đạt đúng phạm vi; storage tắt vẫn xuất/tải XLSX. Test/DEV/pipeline V82,82source/JARmigration khớp. Bảo toàn dữ liệu cũ qua fingerprint và backup/VERIFYONLY, không reset/drop/clean/CSV update. FormalG8/full fresh install chưa kiểm; T07.1 Cloudinary REAL vẫn chưa cấu hình. Xem T09_1A_HANDOVER local cho lệnh/report/giới hạn.

`Check-BanXuatDatabase.ps1 -Target Test|Pipeline|Dev -Mode Guard -Backup` chỉ guard/backup; Capture trước và Verify sau kiểm, không migrate hoặc provision DB. `BanXuat.Fixture.ps1` mặc định PLAN, `-Apply` chỉ INSERT sample **SYN9810** riêng,3SV/2eligible/2CTĐT cùng nhóm và số dư giả lập rõ. Chạy lại không nhân đôi hoặc ghi đè; seed ngoài start. `BanXuat.Smoke.ps1` dùng launcher và2tài khoản cấu hình local, tạo/tra đúng round/run/selection/export receipt rồi tải Excel trong RAM; không ghi token/workbook hoặc sửa nguồn. Fixture SYN9710 cũ hiện lệch receipt với DB, được giữ nguyên.

## Quyết định owner 11/12/2026 — Bản xuất tham chiếu phiên bất biến

Thiết kế T09.1a: hb_ban_xuat chỉ giữ refs exact published result/selection ID, phiên mẫu và metadata xác nhận/idempotency; T09.1b trỏ exact confirmed Council revision. Danh sách/thứ tự/nhãn/điểm/tiền/quỹ/counts/totals đọc qua các phiên bất biến đã có, không copy JSON/rows/hash toàn payload hoặc mẫu vào từng bản xuất. Giữ nguồn/renderer cũ, không cascade/latest/current fallback. Tạo XLSX khi tải đúng exportId; không workbook/Cloudinary/BLOB, retry không tạo phiên mới. PDF/ký vẫn dùng storage/bytes/hash; gate REAL chưa kiểm không được miễn. Chỉ thiết kế, chưa exporter/schema/migration. Xem plan T09_1A_DATA_EXPORT_PLAN trong tài liệu local.

## T07.1 — boundary PDF Học bổng, 10/12/2026

Backend cung cấp POST `/api/ctsv/hoc-bong/tep` (multipart một part `file`, Idempotency-Key UUIDv4), GET `/tep/lenh-tai/{requestId}`, GET `/tep/{id}` và GET `/tep/{id}/noi-dung` dưới cùng base. Chỉ chuyên viên HB hiện hành; không dùng quyền MGHP/Auth Admin để thay quyền HB. PDF tối đa10MB, SHA-256 và metadata whitelist, không trả URL provider. Chưa có UI upload hoặc endpoint bind giả; các consumer PDF T08.1/T09.3 dùng primitive/resolver với FK thật; bản dữ liệu Excel không dùng file binding. [Boundary chung](../../../docs/shared/files-module-boundary.md).

Cấu hình lưu tệp DEV qua `./dev.ps1 storage`, nhập khóa trong terminal riêng ngoài Git rồi start lại launcher; xem [runbook](../../../docs/shared/team-handover-p00-p04/03-daily-operations.md#bật-upload-pdf-mghp-trên-dev). Khi `ctsv.files.cloudinary.enabled=false`, upload PDF hợp lệ trả503 STORAGE_UNAVAILABLE, không tự lưu tạm vào SQL hoặc tạo file ready giả. Metadata/lookup có thể đọc SQL mà không cần provider; lần tải chưa rõ phải tra operation, không phát key mới hoặc upload lại mù quáng. Task không thêm migration; main tại lúc bắt đầu có V81.

Kiểm tập trung (repo root, DB đã được owner cấp phép/guard/backup): `-Dtest=TepHocBongTest,FileScopePolicyTest,PdfValidationTest,ManagedPdfInputTest` cho unit/MockMvc; `-Dit.test=TepHocBongBindingSqlIT,TepHocBongCommitSqlIT,TepHocBongHttpSqlIT` cho SQL/HTTP. Hai cờ DB `hocbong.test.enabled=true` và `hocbong.pipeline.test.enabled=true`; helper yêu cầu P00_SQL_PORT và DLL SQL auth theo cấu hình local. Binding dùng fixture rollback ở ctsv_hocbong_test; các pha commit/race/HTTP dùng ctsv_hocbong_pipeline_test đã tồn tại, giữ lịch sử SYN-HB-T071, không reset/drop/clean hoặc xóa history. HTTP harness dùng Auth/grant/storage STUB, không thay chứng minh upload Cloudinary thật trên DEV. Trạng thái kiểm cuối và phần chưa kiểm ghi ở bàn giao local T07.1.

## Tìm tên trong kết quả và khoảng đệm đầu đợt — 10/12/2026

Ô **Tìm theo tên sinh viên** tìm toàn bộ kết quả của đúng lần xét, hỗ trợ không dấu/hoa thường, tự về trang đầu sau300ms ngừng gõ. Kết hợp bộ lọc trạng thái/nhóm; xóa từ khóa để xem lại toàn bộ. Tổng hợp nhóm và thứ tự đã xét không đổi. Backend nhận queryq≤100 trên GET results, chỉ tìm tên snapshot; không gọi nguồn học vụ hoặc cập nhật kết quả. Không migration mới.

Tên đợt nằm sát topbar hơn: bỏ paddingtop main riêng ngữ cảnh đợt, giữ4px của headersticky. Các form và module khác không đổi spacing. Nhóm browser tập trung: `node frontend/e2e/hocbong-runs.mjs 'HBSEARCH'`; đây là API STUB. Lượt này11unit/MVC,1SQL202SVrollback,16Node,7browserSTUB và3chặngDEV REAL chỉ đọc/build đạt; không fullsuite, seed, xét mới hoặc ghi CSV DEV. Contract/OpenAPI local cập nhật theo quy ước owner.

Bổ sung owner cùng lượt: chữ bảng kết quả (header, ô dữ liệu, Xem căn cứ) giảm riêng xuống **12px**, line-height1.5; không giảm cỡ chữ form, bộ lọc, tên đợt hoặc modal căn cứ.

## Bảng kết quả và không gian desktop — 10/12/2026

Kết quả dùng12 cột riêng: Thứ tự, MSSV, Họ tên, Khóa, CTĐT, Khoa, ĐTBHB, ĐRL, Kết quả, HB Loại, Giá trị HB, Căn cứ. Nhãn Khóa/CTĐT/Khoa lấy từ snapshot của lần xét. “Xem căn cứ” là chữ gạch chân không nền/viền, giữ thao tác bàn phím và modal.

Bỏ dòng tên module và metadata lặp của đợt; tên đợt/các nút/thanh tab nằm sticky trong vùng cuộn. Khung Học bổng không còn max-width1200px; module khác giữ giới hạn hiện tại. Bảng giữ độ rộng đọc được và cuộn ngang trong khung ở desktop hẹp.

Chạy nhóm kiểm bằng `node frontend/e2e/hocbong-runs.mjs 'HBWIDE'` khi Vite đang phục vụ đúng source. B04 dùng profile Chrome tạm chỉ có HTTP STUB để đặt zoom thật100/90/80%, đo DPR và viewport; không đưa tài khoản DEV/token thật vào profile đó. Tổng lượt sửa này14 Node/14browser STUB distinct/build/3chặng DEV REAL chỉ đọc đạt; không SQL suite/migration/ghi HB/CSV. Mô tả giữ eyebrow/bảng8cột phía dưới là lịch sử.

## Bỏ màn kiểm tra dữ liệu sinh viên — 10/12/2026

Giao diện đợt còn **Tổng quan → Phạm vi và cấu hình → Quỹ nhóm → Chạy xét và lịch sử**. Tổng quan có ba bước: phạm vi/cấu hình, quỹ, chạy xét. Không còn màn/nút kiểm dữ liệu riêng; URL cũ `manHinh=du-lieu-sinh-vien` trở về tổng quan đúng đợt. Thông báo chỉ đọc và khóa ghi khi quỹ/chạy xét chưa rõ kết quả vẫn giữ.

Backend tự kiểm dữ liệu khi tính quỹ/nhận chạy xét; không cần thao tác kiểm trước trên UI. Lần xét hoàn tất vẫn lưu đủ **Đạt, Không đạt, Không xét**, gồm người chưa có ĐTBHB. Giữ API diagnostics `/kiem-tra-du-lieu` và contract hiện hành để tương thích, giao diện không gọi API đó. Không migration mới hoặc thay đổi cơ chế worker/lịch sử/quyền.

Kiểm tập trung:24 Node,25 ca browser desktop HTTP STUB khác nhau,2 ca SQL worker/publish rollback và3 chặng DEV thật chỉ đọc đạt. DEV đọc exact run có510 sinh viên; không chạy xét mới, seed hoặc ghi CSV. DB test được backup rồi nâng theo các migration main có sẵn V77–80, DEV vốn đã V80. Các harness DEV cần SYN cũ đã cập nhật điều hướng/oracle HTTP nhưng chưa chạy toàn bộ vì fixture không hiện diện; không coi STUB là integration REAL hoặc formal G8.

Các mục ngày03/12 trở về trước bên dưới là lịch sử từng lát cắt; mô tả màn kiểm dữ liệu/bốn bước được thay bằng quyết định trên. Có thể chạy nhóm ca mới qua `node frontend/e2e/hocbong-runs.mjs 'HBREMOVE'` khi Vite đang chạy; đây là API STUB, không cần DB fixture.

## Điều chỉnh hiển thị — 03/12/2026

Học bổng dùng màu nút phụ DUT xanh dương, tên học kỳ không ghép mã; rawID/code/API giữ nguyên. Chọn Khóa→Khoa→**Ngành**,4selection cấu hình một hàng với **Áp dụng/Không áp dụng**, nội dung quy tắc nằm dưới. Cấu hình đã lưu ở khung trái hẹp, phạm vi ở khung phải. Nút tải dữ liệu dùng **Tải lại** hoặc **Làm mới** cho danh mục/danh sách; lookup/replay vẫn giữ đúng tác động.

Khi phân trangSV, chỉ khung danh sách hiện đangtải; số liệu toànphạmvi và checkbox giữ nguyên. Thànhcông cậpnhật sốliệutheoserver, lỗiliệtkêkhônggiữbảngcũ, stale yêu cầu tảilạingữcảnh. Cache là RAM UI, không thêm bảng/bảnchụpDB. Kiểm39Node/54browserSTUB/build đạt, không fullsuite/SQL/migration hoặc kiểmDEVthật lại tronglượt này; giới hạn SYNfixture theo mục dưới.

## Menu ngang, modal và phân trang — 03/12/2026

Chuyên viên mở một đợt rồi chuyển phần bằng menu ngang dưới tên đợt. Nút **← Quay lại danh sách** về danh sách của kỳ đang xem; **Tổng quan** trên menu/breadcrumb về đúng đợt. Form tạo/sửa đợt và quy tắc có nút quay lại ở header luôn nhìn thấy khi cuộn. Modal dùng cho căn cứ sinh viên, tổng hợp nhóm, xem trước/lịch sử/chi tiết quỹ và xác nhận/lịch sử chạy; đóng bằng nút hoặc Escape khi không lưu, focus về nút mở. Mất phản hồi lưu quỹ vẫn phải đọc current/history trước thao tác mới.

Danh sách kết quả sinh viên dùng cụm ba số trang, dấu … và Trang đầu/Trang cuối. Bộ lọc đổi thì về trang1; giữ20 SV/request. API đang giới hạn page≤5000: UI báo rõ và khóa Trang cuối khi vượt giới hạn, không giả trang cuối hoặc tăng giới hạn ở backend. Link tab chạy đang mở giữ chính xác lanXetId.

Kiểm có trọng tâm:37Node,30fund/overview/navSTUB,26run/results/modalSTUB,8HSI07STUB và1rule-backSTUB distinct đạt; build đạt, còn warning chunk>500kB. Các lượt sau polish chỉ chạy lại ca bị tác động, không chạy wholemodule/system. `node hocbong-workspace-back.mjs` (cwd frontend/e2e) tái dùng fixture quy tắc, kiểm desktop quay lại từ form dài không ghi. Không mobile/screenshot. DEV `RoundScreens.Smoke.ps1` chỉ đọc đã dừng do thiếu SYN-HB-GROUP-20261202 sau owner reset; chưa xác minh hành trình mới trên DB thật, không tựseed/migrate.

## Điều hướng chi tiết đợt — 03/12/2026

Chi tiết đợt mở **Tổng quan chuẩn bị**, chỉ chứa bốn mục điều hướng. Chọn một mục sẽ mở riêng Phạm vi cấu hình / Dữ liệu sinh viên / Quỹ nhóm / Chạy xét và lịch sử. Breadcrumb thêm tên màn hình; bấm **Đợt xét KKHT** trên breadcrumb hoặc **Tổng quan đợt** để quay lại đúng đợt. Sửa phạm vi nằm trong màn hình Phạm vi cấu hình. URL giữ `hocKyId`, `dotXetId`, thêm `manHinh`; liên kết cũ có `lanXetId` vẫn mở đúng lần xét. Back/Forward/reload không gửi lệnh chạy hay lưu quỹ.

Kiểm desktop liên quan (HTTP STUB, Chrome dùng trust store DEV):

```powershell
Push-Location frontend/e2e
node hocbong-funds.mjs
node hocbong-runs.mjs
node hocbong-hsi07.mjs HSI07-B01,HSI07-B02,HSI07-B04,HSI07-B05,HSI07-B06,HSI07-B07,HSI07-B10
Pop-Location
# Chỉ đọc trên daily DEV; cần SYN-HB-GROUP-20261202 và một đợt GROUPED có sẵn.
.\tools\dev\hocbong\RoundScreens.Smoke.ps1
```

Lượt này:33 Node +26quỹ/điều hướng +21run/recovery +7tạo/sửa/history browserSTUB đạt, build đạt (warning chunk>500kB). Hai reviewer chỉ đọc đã đóng race ACK/lookup đến muộn đổi URL ngoài màn chạy. DEV launcher chạy đúng ctsv_dev; tài khoản CV đã có quyền HB nhưng smoke dừng vì **không còn học kỳ SYN sau lần owner tạo lại DB**. Không tự seed/migrate/ghi quỹ/chạy xét để bù; DEV hành trình mới **NOT VERIFIED**. Các receipt/ID và kết quả DEV bên dưới là lịch sử trước reset, phải xác minh trước tái dùng. `module-navigation.test.mjs` có4assertion FAIL về mục Thông báo đã có trên HEAD; tái chạy bản nguyên HEAD635f6b6 cũng8pass/4fail, không sửa module khác hoặc nới expected trong lượt UI này.

## Khôi phục quyền sau khi tạo lại DB DEV

`dev.ps1 setup` hiện chỉ gán MGHP cho `dev.chuyenvien`. Sau setup DB mới, chạy từ repo root bằng Windows login sở hữu DB:

```powershell
$hbPort = (Get-ItemProperty 'HKLM:\SOFTWARE\Microsoft\Microsoft SQL Server\MSSQL16.DEV2022\MSSQLServer\SuperSocketNetLib\Tcp\IPAll').TcpDynamicPorts
sqlcmd -S "tcp:localhost,$hbPort" -d ctsv_dev -E -N -C -b -f 65001 -i '.\tools\dev\hocbong\Grant-DevSpecialist.sql'
```

Script chỉ gán global `hoc_bong_chuyen_vien`/`HOC_BONG` cho đúng tài khoản synthetic đã xác minh; guard tên DB/instance/owner/DEV marker, transaction và không tạo trùng quyền còn hiệu lực. Dữ liệu/quyền khác giữ nguyên, future grant xung đột thì dừng. Đây là seed DEV do owner chạy, không phải API phân quyền Admin và không tự chạy lúc start/setup. `created=1` là cấp mới, `0` là đã có; đăng xuất/đăng nhập lại để cập nhật menu. Lượt soạn lệnh chỉ kiểm offline theo source schema, **chưa thực thi lệnh cấp quyền**.

Owner yêu cầu thêm quyền chuyên viên SHCN: mở `tools/dev/hocbong/Grant-DevScholarshipShcn.sql` trong SSMS và Execute trực tiếp. Script đầy đủ cấp Foundation HOC_BONG/SHCN và Auth membership `shcn_chuyen_vien` theo catalogue sẵn có; không tự gán vai trò Khoa/BGH. Khi thêm Auth role sẽ xoay token version/thu hồi refresh tokens/ghi audit giống lifecycle Auth hiện hành, nên đăng nhập lại. Có guard DEV/identity/catalogue, transaction, no-op/idempotency và audit; không seed sinh viên/nguồn hoặc migration. File này mới được soạn/đối chiếu source, **chưa chạy SQL/kiểm menu SHCN runtime**. `docs/shcn/dev-readiness.md` được AGENTS SHCN dẫn hiện thiếu; không coi grant là provisioning toàn bộ lookup/source/ký số SHCN.

## T05.3 — UI chạy xét trong bố cục sidebar, 03/12/2026

Chuyên viên: **Học bổng → Đợt xét KKHT → chọn học kỳ → Xem chi tiết → Đến chạy xét và lịch sử**. Đọc ngữ cảnh, đối chiếu lý do chặn/dữ liệu/quỹ rồi **Chạy xét học bổng/Chạy xét lại → Xác nhận chạy xét**. Worker chạy tại server; có thể về danh sách rồi mở lại. Sửa đầu vào/quỹ bị khóa trong khi chạy hoặc chưa rõ yêu cầu; điều hướng và đọc lịch sử vẫn dùng được. Kết quả chỉ hiện sau publish, giữ Không xét/Không đạt và căn cứ từng người, chưa là quyết định cấp hoặc danh sách xuất.

Mất phản hồi: **Kiểm tra yêu cầu đã gửi** trước;404 chưa chứng minh thất bại. Chỉ chủ động **Gửi lại đúng yêu cầu này** sau tra cứu, giữ UUID/body/tag. sessionStorage chỉ giữ metadata không bí mật, tách theo account+round; không token/password/SV. `lanXetId` ghim đúng lần đang xem. Reload/đóng tab không tự POST; server history/active/latest phục hồi hiển thị.

```powershell
# Daily launcher đang chạy, đúng source/JAR; chỉ dùng SYN9710 đã có, không seed/nguồnCSV/migration.
.\tools\dev\hocbong\RunUi.Smoke.ps1
# Sau lỗi harness/đã chạy xong: chỉ đọc lại, không tạo thêm run.
.\tools\dev\hocbong\RunUi.Smoke.ps1 -ReadbackOnly
# Repo root: adapter/session + quỹ/overview/navigation liên quan.
node --test frontend/tests/hocbong-runs-api.test.mjs frontend/tests/hocbong-run-session.test.mjs frontend/tests/hocbong-preparation.test.mjs frontend/tests/hocbong-funds-api.test.mjs frontend/tests/hocbong-grouped-navigation.test.mjs
# Cwd frontend/e2e, HTTP hoàn toàn STUB, desktop1440x1000.
node hocbong-runs.mjs
```

Không migration mới, source vẫn V76. Kiểm UI desktop theo owner; không mobile/screenshot/storage-state. Bằng chứng backend fullpipeline ở mốc trước không được tính là SQL suite mới của T05.3. Lượt DEV tạo đúng một run mới trên SYN9710, sau đó đọc lại; tài khoản/fixture/các giới hạn và lỗi harness xem handover local [T05_3_HANDOVER.md](../../../my_docs/plans/archive/T05_3_HANDOVER.md). Chưa UI chọn xuất T06.3 hoặc tệp T09.1a.

## T06.2/T05.1.4 — full pipeline và lựa chọn xuất, 03/12/2026

V74 thêm manifest publish và `kkht_lua_chon_xuat`; V75 bổ sung exact case-sensitive hash guard; V76 kiểm exact selection digest và summary run/hash/ordered IDs/count. Giữ SQL V74/V75 đã áp dụng. Worker production `KKHT-GROUPS-FULL-1` chạy điều kiện → phân loại → tiền → xếp hạng → publish nguyên tử. Danh sách đủ điều kiện giữ toàn bộ, không tự cắt theo quỹ; lựa chọn xuất có phiên độc lập, không sửa kết quả tự động. UI chạy ở T05.3, tệp Excel ở T09.1a. Các hướng dẫn HTTP503 ở mốc T05.1/T05.2 bên dưới là bằng chứng lịch sử trước full pipeline, không là smoke cho runtime mới.

```powershell
# Fixed targets Test/Dev; COPY_ONLY/CHECKSUM + VERIFYONLY sau guard owner/marker.
.\tools\dev\hocbong\Check-PipelineDatabase.ps1 -Target Test -Mode Guard -Backup
.\tools\dev\hocbong\Check-PipelineDatabase.ps1 -Target Test -Mode Capture
# Chỉ Capture một lần trước nâng, không ghi đè baseline; Verify sau kiểm.
.\tools\dev\hocbong\Check-PipelineDatabase.ps1 -Target Test -Mode Verify
# Đổi -Target Dev khi nâng DEV; trước mỗi nâng fetch/đối chiếu origin/main thực tế.
# Sau build/migrate/start bằng dev.ps1:
.\tools\dev\hocbong\Pipeline.Smoke.ps1
```

Smoke dùng daily launcher HTTPS/Auth/Foundation/SQL/worker thật, CV/SV đăng nhập một lần/role trong RAM. Tái dùng SYN9710, không sửa nguồn/CSV: hai người gồm NULL average và học lại dưới ngưỡng nên zero eligible là kết quả đúng. Run intent/receipt cố định được lookup trước POST; đọc lại sau mất phản hồi, không sinh key mới. Kiểm full publish, exact results/căn cứ, preview/lưu/replay/đọc phiên lựa chọn, sáu API bị từ chối với SV; đối chiếu quỹ/auto hash không đổi. Chỉ metadata và response synthetic được lưu ngoài Git, không token/password/storage state.

DB `ctsv_hocbong_pipeline_test` riêng đã được owner cho phép cho ca cần COMMIT: `Prepare-PipelineDatabase.ps1` mặc định chỉ đọc; `-Apply` chỉ tạo mới hoặc xác minh đúng marker/owner, không reset/drop/clean. Helper `PipelineTestDatabase` yêu cầu `-Dhocbong.pipeline.test.enabled=true`; fixture SYN commit giữ lại history, marker tái dùng, không xóa append-only rows. `PipelineCommitSqlIT` kiểm hai kết nối claim, watchdog/retry generation, mất ACK sau commit qua fault injection, worker executor scan queue không cần submit signal trong RAM. Không đồng nghĩa đã kiểm kill tiến trình/mất socket vật lý/load. Có thể dùng `Check-PipelineDatabase.ps1 -Target Pipeline` cho checkpoint riêng; không dùng baseline rollback cho DB committed.

## T05.2/T06.1 — phân loại và tiền, 03/12/2026

V73 mở rộng bảng kết quả V72, không thêm bảng: format1 giữ meaning/NULL; format2 lưu gate gốc, mức/hệ số, tích chính xác, tiền HALF_UP tới đồng và trace. Worker vẫn tối đa200 SV/batch, ghi condition→classification→amount một lần append-only. Không tự so HB tuyển sinh; chuyên viên xử lý tại Hội đồng. Chưa ranking/publish, production `canStart=false`/submit503 tiếp tục đến T06.2 + T05.1.4.

Checkpoint riêng không ghi đè baseline T05.1 (31 bảng HB/Foundation +12 Auth ổn định, history prefix; format1 cũ/derived NULL):

```powershell
.\tools\dev\hocbong\Check-LanXetDatabase.ps1 -Task T05.2-T06.1 -Target Test -Mode Guard -Backup
.\tools\dev\hocbong\Check-LanXetDatabase.ps1 -Task T05.2-T06.1 -Target Test -Mode Capture
# Chạy bộ SQL liên quan với ScholarshipTestDatabase guard, fixture rollback.
.\tools\dev\hocbong\Check-LanXetDatabase.ps1 -Task T05.2-T06.1 -Target Test -Mode Verify
```

Dùng `-Target Dev` để backup/capture trước nâng DEV, Verify sau smoke. Trước **mỗi** nâng DEV fetch/đối chiếu main thực tế; khi không trùng version: stop → build → migrate → start. Không sửa migration đã áp hoặc chạy SQL đổi tên lần hai. `Main` chỉ hỗ trợ target71 lịch sử của T05.1, không dùng cho task mới. Nếu đã có baseline, chỉ Verify; không ghi đè. Verify này dành cho lượt nâng với mọi fixture mới rollback, không dùng sau khi đã có run format2 commit thật.

HTTP regression trên daily launcher: `.\tools\dev\hocbong\LanXet.Smoke.ps1 -Task T05.2-T06.1`. Tái dùng SYN9710 và hai tài khoản CV/SV, báo riêng `hocbong-t052-t061-smoke.json` ngoài Git; không seed run/proof thành công. Đây là kiểm quyền/context/precondition/no-write; engine/phân loại/tiền kiểm ở SQL IT, không suy fullpipeline từ HTTP503. Giữ dữ liệu CSV DEV và các phiên quỹ cũ.

## T05.1 — nền tảng chạy nền, 03/12/2026

V72 bổ sung `kkht_lan_xet`, `kkht_ket_qua_xet`, `kkht_kiem_tra_dieu_kien`; không input snapshot/seal hoặc nguồn giả. Source V70/V71 thuộc main, không đổi SQL/checksum. Trước mỗi nâng DEV fetch main thực tế, guard đúng đích và backup COPY_ONLY/CHECKSUM+VERIFYONLY; không reset/repair/drop/clean. Checkpoint riêng T05.1 không ghi đè baseline task cũ:

```powershell
.\tools\dev\hocbong\Check-LanXetDatabase.ps1 -Target Test -Mode Guard -Backup
# Main chỉ áp các migration main tới71, cần backup receipt của đúng đích.
.\tools\dev\hocbong\Check-LanXetDatabase.ps1 -Target Test -Mode Main
.\tools\dev\hocbong\Check-LanXetDatabase.ps1 -Target Test -Mode Capture
# Sau SQL IT/migration: Verify giữ toàn giá trị28 bảng HB/Foundation,12 Authstable, history prefix.
.\tools\dev\hocbong\Check-LanXetDatabase.ps1 -Target Test -Mode Verify
```

DEV dùng cùng script `-Target Dev`, backup/checkpoint trước V72, rồi launcher build/migrate/start theo runbook chung. Không tự tái dùng hoặc ghi đè baseline. `Main` không phải quyền bỏ qua việc fetch, không repair hoặc chuyển định danh history. Test dùng guard `ScholarshipTestDatabase`, synthetic rollback; không ghi CSV DEV.

Worker một compute slot/instance; DB scan và watchdog5s độc lập, heartbeat30s, lease120s, deadline1800s; queue100, write/compute chunks≤200. Property `ctsv.hocbong.run.max-attempts` mặc định3, validated1..10; `lease-seconds`, `heartbeat-seconds`, `deadline-seconds` validated cùng policy. Snapshot policy trong run; deploy đổi property chỉ tác động run mới. Maintenance log chỉ count/queue age/health và mã lỗi, không SV/token/SQLstack. CPU không chịu dừng → unavailable đến restart an toàn; không thêm thread vô hạn hoặc Thread.stop. Không shutdown SQL chung để test crash.

Owner đã duyệt additive `HocVuHocBongTheoKySource.docTrang`: keyset/limit1..200 trước join facts, giữ `doc()`/hash cũ. Luồng run đọc/compute/write từng trang, lưu ordered page refs/digest thay raw input copy; kiểm quỹ từ projection tài chính đã đọc. Adapter không hỗ trợ paging phải báo unavailable, không fallback đọc toàn tập. Không migration mới cho phần API đọc này.

Năm API đọc/nhận runs dùng Accept groups-1 và role CV HB; source/JAR/test/DEV/gates thực đọc tại bàn giao. **Chưa có full pipeline:** context `canStart=false`, submit503 `RUN_ENGINE_UNAVAILABLE` khi ngữ cảnh/quỹ hợp lệ, không seed run thành công hoặc tạo proof. API lookup/history giữ intent/actor, không tự POST lại khi chưa rõ commit. UI chạy thuộc T05.3; T05.1.4 publish cùng T06.2, không bật giả bằng config.

```powershell
# Chỉ đọc + POST bị chặn; dùng CV/SV và SYN9710/quỹ đã có, không seed thêm.
.\tools\dev\hocbong\LanXet.Smoke.ps1
```

## T03.8 — tổng quan chuẩn bị đợt, 03/12/2026 (lịch sử UI)

Chi tiết đợt nhóm có **Tổng quan chuẩn bị**: phạm vi/cấu hình đã lưu, lần kiểm dữ liệu sinh viên, phiên quỹ của các nhóm và khả dụng chạy xét. Các nút dẫn đến đúng phần xử lý; thứ tự nội dung là cấu hình/phạm vi → dữ liệu → quỹ. Không tự gọi nguồn khi mở đợt hoặc tạo checker T04.5 lần hai.

Trạng thái phản ánh kết quả server vừa đọc, không là `canStart` hoặc xác nhận nguồn bất biến. NULL average giữ lý do Không xét/full tuition; số dư/quỹ âm không tự chặn. Tổng học phí các phiên quỹ khác lần kiểm mới sẽ được nhắc đối chiếu bằng số chính xác; bằng nhau không chứng minh cùng bộ nguồn. Backend chạy xét tương lai vẫn phải recheck context/financial basis. Hiện chạy xét chưa khả dụng, không có nút chạy giả.

Đọc lại chi tiết/đổi ngữ cảnh đặt lại các quan sát. Lỗi, pending, unknown không giữ nhãn thành công. Nếu một phần phát hiện ngữ cảnh cũ, cả hai trạng thái kiểm được đặt thành cần đọc lại; mở lịch sử không xóa cảnh báo đó. Đợt readonly giữ metadata/lịch sử quỹ, không mời kiểm dữ liệu mới.

```powershell
# Repo root; reuse fixture9710/9720 đã có của T03.6, không seed/migrate.
.\tools\dev\hocbong\QuyNhomUi.Smoke.ps1 -Task T03.8
node --test frontend/tests/hocbong-preparation.test.mjs frontend/tests/hocbong-funds-api.test.mjs frontend/tests/hocbong-grouped-api.test.mjs frontend/tests/hocbong-grouped-navigation.test.mjs
# Cwd frontend/e2e, đúng URL Vite; STUB hoàn toàn.
$env:CTSV_FRONTEND_ORIGIN='https://127.0.0.1:5173'
node hocbong-funds.mjs 'HB038-'
```

T03.8 đã kiểm40Node,24browserSTUB(quỹ+overview),5hồi quyHSI07STUB và7chặngDEV thật; không fullsuite/MavenSQL. Không backend/API/migration mới, source/JAR/history69 giữ. Receipt riêng `hocbong-t038-smoke.json` không ghi đè lượt T03.6. [Bàn giao local](../../../my_docs/plans/archive/T03_8_HANDOVER.md) ghi lệnh, stale-history regression, giới hạn G8/visual và phần run context chưa triển khai.

## T03.6 — UI quỹ nhóm, 02/12/2026

Chuyên viên: **Học bổng → Đợt xét KKHT → chọn học kỳ → Xem chi tiết → Xem quỹ nhóm**. Mỗi nhóm hiện số dư nguồn, ngân sách/phiên đã xác nhận. **Xem trước quỹ → đối chiếu toàn học phí, số dư,8%,ngân sách → Xác nhận quỹ**; sau lưu đọc lại current và lịch sử. **Lịch sử quỹ → Xem phiên** giữ đúng tiền/căn cứ của phiên đã chọn, có phân trang. Không nhập số dư/rate/số suất hoặc dùng thao tác này để chạy xét.

Số dư thiếu vẫn là “Chưa có dữ liệu”, cần chủ dữ liệu bổ sung rồi Đọc lại quỹ. Stale context/fund cần Đọc lại chi tiết để đối chiếu; sourcechanged cần xem trước lại. Mất response/đọc lại sau ghi lỗi: dùng **Kiểm tra kết quả lưu quỹ**, không tự gửi lại PUT với tag mới. Phiên/ETag kỹ thuật không thành ô nhập. Tiền hiển thị chính xác bằng chuỗi, không chuyển qua Number/làm tròn.

DEV hằng ngày `https://127.0.0.1:5173`, DB `ctsv_dev`, backend `https://127.0.0.1:8443`; `dev.chuyenvien` thao tác, `dev.sinhvien` không có menu/route/API chuyên viên. Tái dùng SYN9710/allA+B/2SV và quỹ đã có T03.5. SYN9720/allA+B+FUTURE/0SV dùng kiểm xác nhận phiên mới hợp lệ tổng phí0, số dư **1.000,000000000001 VND**; chỉ thêm số dư nguồn của nhóm này, không sửa CSV/điểm/phí/account hoặc xóa lịch sử. Fixture/receipt giữ ngoài Git trong DEVhome, có marker và kiểm đúng Khóa/Ngành/kỳ/draft; chạy lại không overwrite/nhân phiên.

```powershell
# Repo root; PLAN không ghi. Apply chỉ source opening của đúng nhóm SYN9720 đã có.
.\tools\dev\hocbong\QuyNhomUi.Fixture.ps1
.\tools\dev\hocbong\QuyNhomUi.Fixture.ps1 -Apply
.\tools\dev\hocbong\QuyNhomUi.Smoke.ps1
# Cwd frontend/e2e; mọi API STUB, không ghi DB. URL phải đúng Vite đang chạy.
$env:CTSV_FRONTEND_ORIGIN='https://127.0.0.1:5173'
node hocbong-funds.mjs
```

Node từ root: `node --test frontend/tests/hocbong-funds-api.test.mjs frontend/tests/hocbong-grouped-api.test.mjs frontend/tests/hocbong-grouped-navigation.test.mjs`. Build tại frontend: `npm.cmd run build`.26Node+15browserSTUB+4hồi quyHSI07STUB+6chặngbrowserDEV đạt ở lượt T03.6; không fullsuite/MavenSQL/engine/G8. Không migration mới; nguồn/JAR/history69 đã đối chiếu. Nếu checkout đổiLF/CRLF làm JAR/sourcebyte khác, đối chiếu nội dung/Flywaychecksum rồi build/start lại; không sửa migration/history để qua checker. Chi tiết lệnh/lỗi trung gian/giới hạn ở local [T03_6_HANDOVER.md](../../../my_docs/plans/archive/T03_6_HANDOVER.md).

## T03.5 — API quỹ nhóm, 02/12/2026

Backend tại `hocbong/kkht/cauhinh/quy/`, migration **V69** additive; V68 SHCN giữ nguyên. Một quỹ theo Foundation kỳ + Khóa + Ngành nội bộ, dùng chung giữa các đợt. `kkht_nhom_quy` giữ định danh, số dư do owner nạp và pointer; `kkht_phien_quy` giữ phiên tính toán bất biến, căn cứ và actor/time. Không đổi bảng nguồn, API cũ hoặc inputRevision của đợt.

Số dư là dữ liệu đã có trong DB, không có API/UI cho chuyên viên nhập; không tự mặc định thiếu thành0. Owner nạp `hoc_ky_id`, `khoa_hoc_id`, `nganh_noi_bo_id`, `so_du_ky_truoc` (kể cả0/âm) và căn cứ nguồn nếu có vào root duy nhất. Không tự sửa `phien_quy_hien_tai_id`/rowversion hoặc phiên lịch sử. Quỹ phát sinh=8% toàn học phí của nhóm, gồm NULLaverage/Không đạt; ngân sách=số dư+phát sinh, giữ nguyên phần lẻ. Chưa tính số dư sau Hội đồng, chưa engine và chưa UI T03.6.

Exact Accept `application/vnd.ctsv.hocbong.groups-1+json`, role Chuyên viên Học bổng. Base `/api/ctsv/hoc-bong/kkht/dot-xet/{id}/quy`: GET metadata; POST `/{cohortId}/{internalMajorId}/xem-truoc` với `{roundEtag}`; PUT cùng group với `{roundEtag,previewRevision}` và `If-Match` của quỹ; GET `/phien` và `/phien/{idPhien}`. Tiền/IDs là string. Preview chỉ đọc; no-op giữ phiên/tag/audit. Nếu mất response, GET current/history để đối chiếu trước gửi tiếp; không tự đổi If-Match rồi gửi lại.

```powershell
# Repo root; mặc định fixture chỉ đọc/plan. Apply chỉ nạp số dư nguồn của nhóm SYN đã có.
.\tools\dev\hocbong\QuyNhom.Fixture.ps1
.\tools\dev\hocbong\QuyNhom.Fixture.ps1 -Apply
# Daily launcher đúng source phải đang chạy; login dev.chuyenvien + dev.sinhvien bằng cấu hình ngoài Git.
.\tools\dev\hocbong\QuyNhom.Smoke.ps1
# Chỉ SELECT/hash: baseline riêng T03.5 không bị ghi đè. -Backup tạo COPY_ONLY/CHECKSUM sau guard.
.\tools\dev\hocbong\Check-QuyDatabase.ps1 -Target Test -Mode Verify
```

Fixture tái dùng SYN9710/Khóa2097/Ngành nội bộ SYN/all A+B và2SV có từ GroupScope/DirectInput. Chỉ thêm root số dư SYN **1.000.000,123456789012**; tổng phí **30.000.000,123456789**, phát sinh **2.400.000,00987654312**, ngân sách **3.400.000,133333332132 VND**. Không ghi CSV/account/quyền hoặc sửa tiền nguồn thật. Receipt ở DEV home ngoài Git; chạy lại kiểm đúng marker/giá trị và không nhân đôi/overwrite.

Kiểm tập trung: `CanCuQuyValidatorTest`, `QuyHttpTest`, `QuyNhomSqlIT`; thêm `HsiDuLieuHttpTest`/`DotXetNhomHttpTest` và SQL `HsiDuLieuSqlIT`/guard sequence khi kiểm tác động. SQL dùng `ctsv_hocbong_test` đã xác minh owner/marker, fixture rollback; ca hai connection kiểm tranh fence/release, không phải committed race hoặc crash recovery. Chưa chạy fullsuite/freshDB V1–69/engine/UI/formal G8; kết quả thực và giới hạn chi tiết ở local [T03_5_HANDOVER.md](../../../my_docs/plans/archive/T03_5_HANDOVER.md) sau lượt kiểm.

## HSI-10 — rollout đã kiểm, 02/12/2026

[Runbook rollout](INPUT-ROLLOUT.md) mô tả checker chỉ đọc source/JAR/Flyway/history, full-value SHA-256 của26bảng và12bảng tài khoản/quyền ổn định; inventory24FK/bốntrigger legacy, không DROP. Fresh DB riêng đã được owner cho phép:0bảng→V1–67→Hibernate/Foundation/HB validate; default recheck0migration.28SQL compatibility,12SELECT đối kháng fingerprint,2guard từ chối và10chặng HTTP DEV cuối đạt; UI/buildHSI07 dùng lại với bytes/profile đã đối chiếu, không fullsuite. Không migration mới hoặc sửa source Auth/Foundation/Shared/runtime; **V68 để dành contributor khác**. Task kế tiếp T03.5; không tự triển khai quỹ/engine trong HSI-10.

## HSI-07 — UI nhóm và kiểm dữ liệu, 02/12/2026 (lịch sử UI)

UI hiện hành dùng kỳ Foundation và `groups-1`: chọn Khóa → Khoa → Ngành nội bộ; CTĐT chỉ xem, luôn gồm toàn bộ nhóm. Chi tiết có **Kiểm tra dữ liệu sinh viên**, tổng toàn phạm vi, danh sách Không xét, lỗi và kiểm lại. Đây chưa phải chạy xét/quỹ/kết quả học bổng. Không upload Excel hoặc xác nhận snapshot mới.

DEV: đăng nhập `dev.chuyenvien` bằng cấu hình riêng ngoài Git → Học bổng → Đợt xét KKHT → tìm **9710**, chọn `SYN-HB-GROUP-20261202` → xem đợt1. Nhóm SYN Khóa2097/Khoa SYN/Ngành nội bộ SYN gồm A+B; dữ liệu2SV,1Không xét, tổng **30.000.000,123456789 VND**. Kỳ SYN9720 có thêm CTĐT FUTURE; smoke tạo nháp nếu chưa có, đọc lại trước khi thử ghi. `dev.sinhvien` bị chặn menu/URL/API chuyên viên. Không đổi credentials hoặc ghi CSV.

```powershell
# Repo root; daily launcher phải đang chạy với JAR đúng source.
.\tools\dev\hocbong\GroupInputUi.Smoke.ps1
# Cwd frontend/e2e: browser synthetic, tất cả API được STUB, không ghi DB.
$env:CTSV_FRONTEND_ORIGIN='https://127.0.0.1:5173'
node hocbong-hsi07.mjs
```

Node unit/transport: `node --test frontend/tests/hocbong-grouped-api.test.mjs frontend/tests/hocbong-grouped-navigation.test.mjs` tại root. Build ở `frontend`: `npm.cmd run build`. Browser scripts Học bổng trước HSI-07 chứa expected UI0.3/0.5 cũ; dùng hai harness `hocbong-hsi07*.mjs` cho UI hiện hành. Các test parser/API legacy vẫn có giá trị cho reader/domain/hash tương ứng; chưa chạy toàn bộ E2E hoặc toàn module trong task này.

Main hiện có V66 Auth và V67 nhóm. DB từng áp V67 trước khi V66 được merge không cần tạo lại:

```powershell
.\tools\dev\hocbong\Apply-Hsi07MainMigration.ps1 -Target Test # PLAN read-only
# Chỉ với đúng gap V66, đã dừng owned DEV: backup COPY_ONLY/CHECKSUM + VERIFYONLY,
# outOfOrder chỉ một invocation, giữ history cũ; không repair/renumber/rerun V67.
.\tools\dev\hocbong\Apply-Hsi07MainMigration.ps1 -Target Test -Apply
.\tools\dev\hocbong\Apply-Hsi07MainMigration.ps1 -Target Dev -Apply
```

Script pin chính xác bytes V66 của main6245c07, guard DB/instance/owner/marker/options, chỉ chấp nhận missing66 với history66/max67. Không dùng như migrator chung cho version tương lai. Lượt HSI-07 đã backup/nâng/validate cả test và DEV đủ67scripts, lần hai0writes; 66historyrows và164table count/checksum projections ngoài4Authcatalogue tables giữ. Không sửa SQL đã áp hoặc cấu hình outOfOrder toàn ứng dụng.

Kiểm cuối:29Node,26SQL rollback,11browser HTTP STUB,9chặng browser DEV REAL đạt; build/JAR67SQLbytes/launcher và dữ liệu cũ/CSV đã đối chiếu. Report DEV không secret: `hocbong-hsi07-smoke.json` trong DEV home. Credentials/token/cookie chỉ RAM, exact DEV certificate với kiểm TLS bật; không screenshot/storage-state. FreshDB/worker/quỹ/engine/Council/upstream/G8 chưa được chứng minh bởi các phép kiểm này. Tiếp theo HSI-10 theo kế hoạch, không tự gộp task.

## HSI-05/06 — đọc Foundation trực tiếp, ngừng input/import cũ, 02/12/2026

Backend groups-1 đã có GET `/kkht/dot-xet/{id}/ngu-canh-chuan-bi` trả round/roundEtag/scope5 và GET `/kkht/dot-xet/{id}/kiem-tra-du-lieu` đọc học vụ/học phần/học phí Foundation theo nhóm đã lưu. Gửi exact Accept `application/vnd.ctsv.hocbong.groups-1+json`; kiểm dữ liệu cần If-Match bằng **roundEtag**, không tag context. Query page/size/notAssessed chỉ lọc danh sách hiển thị, tổng/count/lỗi tính toàn phạm vi. canUseData chỉ là dữ liệu hợp lệ, chưa phải đủ quỹ/engine để chạy xét.

Không ghi profile/batch/snapshot/phiên học phí HB hoặc audit từ GET. ĐTBHB NULL giữ người/lý do Không xét, bỏ điều kiện tiếp theo, vẫn lấy học phí; tiền0 khác thiếu. Tiến độ chỉ giúp phát hiện thiếu học vụ, không bắt có dòng tiến độ độc lập khi học vụ đã xác định CTĐT theo kỳ. Không có seal/coverage flag hoặc yêu cầu chứng minh upstream.

Fresh POST snapshot-hoc-vu/hoc-phi preview/confirm đã ngừng, trả410 `INPUT_PREPARATION_RETIRED`; đúng actor/key/hash đã commit vẫn replay200, các GET lịch sử vẫn đọc đúng IDs/phiên/provenance. Parser/ZIP guard import chỉ còn ở src/test để dựng fixture lịch sử; không nằm trong JAR DEV. POI export MGHP và FileUpload Shared giữ nguyên. Bốn script HocPhi/HocVuSnapshot cũ phía dưới là lịch sử: fixture `-Apply` đã bị chặn, smoke chuyển sang DirectInput. Không dùng chúng để tạo HB input mới.

```powershell
.\tools\dev\hocbong\DirectInput.Fixture.ps1          # guard/PLAN
.\tools\dev\hocbong\DirectInput.Fixture.ps1 -Apply   # SYN Foundation facts riêng, lần hai chèn0
.\tools\dev\hocbong\DirectInput.Smoke.ps1           # GET/retired/legacy, HTTPS/JWT/SQL thật
```

Tái dùng nhóm `SYN-HB-GROUP-20261202`/kỳ9710/đợt tạo bởi GroupScope smoke. Source fixture `SYN-HB-HSI56-20261202` có2SV, CTĐT theo học vụ khác current ở SV A, hai điểm học lại4,5/8,5, SV B ĐTBHB NULL; học phí10.000.000,1234567890 và20.000.000 VND, tổng exact30.000.000,123456789. Đây chỉ là kiểm dữ liệu; điểm4,5 vẫn là dữ liệu hợp lệ nhưng có thể không đạt điều kiện khi engine được làm. Decimal seed dùng invariant Decimal.Parse, không ép chuỗi tài chính qua cast PowerShell làm tròn. Script không UPDATE dữ liệu đã có; collision thì dừng. Không CSV/account/grant/DB reset hoặc input HB mới.

Lượt này82unit/MockMvc/archive-parser,45SQL distinct(43+1retry+1ownership) và10chặng HTTP DEV đạt0fail/error/skip cuối. Không migration mới HSI-05/06: source/JAR/test/DEV vẫn66script/max67, V66 reserved; không fetch theo owner. UI nút kiểm dữ liệu/canonical nhóm thuộc HSI-07, không browser/UX/engine/G8 PASS từ smoke backend này. Receipt không secret ở DEV home/hocbong-hsi56-smoke.json; credentials chỉ RAM. Chi tiết và giới hạn ở handover local [HSI_05_06_HANDOVER.md](../../../my_docs/plans/archive/HSI_05_06_HANDOVER.md).

## HB-GROUP-SCOPE — backend nhóm Khóa–Ngành nội bộ, 02/12/2026

Backend mới dùng `Accept: application/vnd.ctsv.hocbong.groups-1+json` trên URL đợt/phạm vi hiện có. Catalogue nhận `semesterId`, tùy chọn `cohortId/facultyId/internalMajorId/roundId/q/page/size`; trả nhóm Khóa–Ngành nội bộ và toàn bộ CTĐT khả dụng. Request scope chỉ gửi `{mode:"groups",groups:[{cohortId,internalMajorId}]}`. Không gửi tập CTĐT tùy chọn. Tạo nháp không đọc SV/điểm/tiền; saved scope5 giữ nhãn/tập CTĐT, chưa bind membership/count.

V67 thêm FK nullable Ngành quốc gia → Khoa và metadata format5 vào hai bảng phạm vi cũ; không thêm/xóa bảng hoặc sửa migration cũ. V66 dành contributor khác theo chỉ định owner, không placeholder và không tự bật out-of-order toàn cục. Source local tại lượt này có V1–65,V67; khi V66 xuất hiện trên main cần kiểm/điều phối lịch sử trước lần nâng tiếp, không chạy lại V67 hoặc repair tùy tiện. Mapping FK Khoa của dữ liệu thực do owner dữ liệu nạp; fixture chỉ tạo mapping SYN riêng.

Hierarchy dữ liệu Khoa → Ngành quốc gia → Ngành nội bộ → CTĐT; identity nhóm là Khóa+Ngành nội bộ, năm tuyển sinh trùng năm bắt đầu CTĐT sau trim bốn chữ số. UI nhóm/canonical kỳ và kiểm dữ liệu mới làm tại HSI-07/HSI-05; không có picker tạm trong task backend. JSON/foundation-1 cũ giữ meaning/hash/reader; client cũ gặp current scope5 nhận yêu cầu nâng contract. Không thêm seal/coverage flag, quỹ hoặc engine giả.

Sau guard/backup và launcher migrate/start đúng source:

```powershell
.\tools\dev\hocbong\GroupScope.Fixture.ps1          # guard/PLAN, không seed
.\tools\dev\hocbong\GroupScope.Fixture.ps1 -Apply   # owned SYN metadata, lần hai chèn0
.\tools\dev\hocbong\GroupScope.Smoke.ps1           # backend HTTPS/JWT/SQL thật, hai vai trò
```

Mẫu `SYN-HB-GROUP-20261202`: kỳ9710, Khóa năm2097, một Khoa/Ngành quốc gia/Ngành nội bộ, CTĐT A(CN)+B(KS), CTĐT FUTURE bắt đầu9720 không thuộc nhóm tại9710. Dùng rule2 SYN1414 đã có, chuyên viên `dev.chuyenvien` và SV `dev.sinhvien`; không đổi password/grant/CSV/dữ liệu nguồn cũ. Collision thì dừng, không overwrite. Manifest/request/receipt ngoài Git trong DEV home; request có idempotency key cố định và lookup trước ghi lại, token/password chỉ RAM. Smoke kiểm fullgroup/readback/no-op/CAS/stale/replay/403/sequence guard, không chứng minh UI/browser/quỹ/engine hoặc G8.

## HSI-00–04 — kỳ Foundation và draft backend, 02/12/2026

Expand phase dùng kỳ `hoc_ky` trực tiếp, root `hoc_ky_foundation_id` và scope format4. API `/hoc-ky` đọc canonical ID; các URL đợt/phạm vi cũ có representation opt-in với `Accept: application/vnd.ctsv.hocbong.foundation-1+json`. JSON0.5/ID/hash/receipt cũ giữ nguyên; frontend chuyển đổi thuộc HSI-07. Root mới không tạo kỳ HB, alias, profile/batch/snapshot hoặc đọc roster/điểm/tiền khi lưu nháp; studentCount/membershipRevision chưa bind là NULL.

V62 thêm graduation nullable ở học vụ; V63 thêm `hoc_phi_sinh_vien_ky` Foundation (khác bảng `kkht_hoc_phi_sinh_vien_ky` legacy), V64 mở rộng root/scope và giữ legacy FKs/checks/history. V60/V61 giữ nguyên SQL/checksum của main `3fa3ff0` (AUTHZ-M1/M2). Adapter4cột ID/MaHS/IDCode/SoTien chỉ là đích đồng bộ nội bộ: MaHS ghép `ma_ho_so_nguon`, IDCode ghép mã kỳ, một tổng tiền/SV/kỳ; không giả URL/CT26 upstream. Nguồn graduation và transport học phí thật chưa nối.

Owner xác nhận database Foundation sẽ có các bảng/dữ liệu cần dùng; nguồn bên Đào tạo và đường đồng bộ do owner phụ trách. Consumer Học bổng đọc dữ liệu trong DB và kiểm các giá trị/liên kết thực tế, không yêu cầu cờ chứng minh đầy đủ. Đã bỏ boolean Java `baoPhuDaXacMinh` và phép chặn `SOURCE_ROSTER_UNVERIFIED`; không thay schema/migration/HTTP hoặc cách chọn thành viên ở lượt sửa cờ. Seal/freeze/read-by-reference HSI-02 chưa hoàn thành, không lấy việc chưa xác định upstream làm blocker. Các hướng dẫn T04.2/3/4 dưới đây còn dùng cho legacy, chưa bị gỡ sớm.

Sau guard/main/backup/test DB và build/migrate/start launcher:

```powershell
.\tools\dev\hocbong\FoundationInput.Fixture.ps1        # guard/plan, read-only
.\tools\dev\hocbong\FoundationInput.Fixture.ps1 -Apply # SYN9810/Ngành/CTĐT, không SV/điểm/tiền
.\tools\dev\hocbong\FoundationInput.Smoke.ps1
```

Fixture -Apply chỉ thêm metadata SYN có marker `SYN-HB-HSI-20261202`, kiểm idempotence và tái dùng SYN1414 phiên2 đã có. Không overwrite user data/CSV/accounts hoặc fake nguồn đầy đủ. Smoke dùng specialist/student của launcher, credential/token chỉ trong RAM; tra receipt trước ghi, kiểm create/detail/list/update/no-op/stale/replay/sequence/legacy và quyền. Chỉ request/receipt SYN không secrets giữ ở DEV home; không browser storage state. Đây là HTTP launcher HTTPS/Auth/SQL thật, chưa là UI/engine/transport SIS thật hoặc formal G8. Kết quả runtime được ghi riêng trong bàn giao local HSI.

Riêng hai DB local đã áp ba script HSI dưới số60/61/62 trước khi main cập nhật: **không chạy lại SQL hoặc repair**. Tool `Reconcile-HsiMigrationVersions.ps1 -Target Test|Dev` mặc định PLAN ONLY, chỉ nhận đúng ba script/checksum/SHA256 đã biết. `-Apply` yêu cầu DEV đã dừng, tự COPY_ONLY/CHECKSUM/VERIFYONLY, đổi duy nhất version/script trong history, giữ installed_rank/time/by/checksum/execution metadata, kiểm21bảng và ghi extended-property audit. Lặp lại trả Writes0. Không áp tool này cho DB mới hoặc lịch sử khác; DB mới dùng migration thông thường theo số.

Sau reconciliation, `Apply-HsiMainMigrations.ps1 -Target Test|Dev` PLAN ONLY; `-Apply` chỉ nhận hai script mainV60/V61 đúng SHA/checksum, backup rồi áp hai migration còn thiếu với outOfOrder **chỉ trong invocation này**. Không đổi cấu hình ứng dụng hoặc grant/account legacy. Giữ62 history cũ và validate bằng mặc định sau áp; lặp lại không backup/ghi SQL. Đã kiểm Test trước DEV. Các warning out-of-order và kết quả từng giai đoạn phải ghi trong bàn giao, không gọi đây là freshDB PASS. Source/JAR hiện hành phải có đúng64script, không để bản build cũ của HSI60/61/62 trùng version.

Smoke có `-ResumeAfterList` để kiểm tiếp phần guard/quyền/legacy trên fixture đã commit mà không lặp create/update. Report ghi Resumed và đúng chặng thực chạy. Helper đặt rõ Accept cho từng request vì PowerShell WebRequestSession nhớ header; không suy request bỏ Accept đã trở về JSON cũ.


## T04.4 — học phí có phiên và bộ đầu vào, 01/12/2026

Backend có preview, xác nhận và receipt cho học phí; full input giữ đúng phiên học vụ và học phí. Chưa có màn hình T04.5, quỹ hoặc engine xét. Nguồn Tài chính thật chưa có contract/provider; không coi dữ liệu Excel là tích hợp Tài chính thật.

Sau khi kiểm main, backup và đồng bộ source/JAR/DB qua launcher theo runbook chung:

```powershell
.\tools\dev\hocbong\HocPhi.Fixture.ps1        # plan only, không DB
.\tools\dev\hocbong\HocPhi.Fixture.ps1 -Apply # chỉ tạo XLSX SYN ở DEV home
.\tools\dev\hocbong\HocPhi.Smoke.ps1
```

Smoke cần launcher DEV hiện hành và fixture/receipt T04.3 đã có; không tự reset hoặc dựng lại đợt đã thao tác. Tái dùng kỳ8810, Ngành/CTĐT A+B và hai MSSV `SYN-HB-V05-20261130-SV-A/B`; học phí A=0, B=1234567.8901234567 VND. Workbook deterministic riêng, không đọc file Excel của owner hoặc CSV DEV. Nếu receipt/scope/source đã đổi, dừng để đối chiếu.

`hocbong-t044-request.json` giữ ý định không chứa credentials trước ghi; luôn tra receipt trước resend. Smoke kiểm preview → confirm → lookup sau bỏ response → replay → current → đọc tiền/NULL average/học phần, có sẵn phiên thì không ép upload; kiểm CV được phép, SV403 và anonymous401. Token/cookie/password chỉ trong RAM, đăng xuất sau lượt. Receipt `hocbong-t044-smoke.json` ghi đích và chặng thực chạy. Đây là HTTP DEV thật qua HTTPS/Vite/Tomcat/Auth/Foundation/HB/SQL; không là browser UI hoặc kiểm worker/crash.

V58 thêm phiên tiền/FK snapshot/pointer/guards, V59 thêm index theo origin batch. Giữ các migration đã áp dụng và dữ liệu hiện có, không clean/drop/reset/repair. Full input READY chỉ chứng minh học vụ+học phí đã chốt, không phải đủ quỹ hoặc đã chạy xét. Kết quả/lỗi hạ tầng và phần chưa xác minh được ghi riêng trong bàn giao local T04.4.


## T04.2/T04.3 — parser học phí và component snapshot học vụ, 01/12/2026

T04.2 có parser `.xlsx` profile `hoc-phi-xlsx-v1`: Sheet1/dòng1 với `MaSinhVien`, `MaHocKy`, `HocPhiDaNop`. Mã SV là MSSV/số thẻ; mã kỳ3chữ số thêm0/4chữ giữ, rồi resolve tường minh đúng kỳ. Tiền lấy trực tiếp, BigDecimal không làm tròn/tính lại; Accounting0 hoặc literal `-` là0, blank thiếu. Parser streaming có giới hạn ZIP/XML/row/cell, không evaluate formula hoặc nhận active/external content. `sangLoNguon()` chỉ dùng khi không lỗi; preview thuần không lưu. Tài chính thật chưa có contract/provider; upload/xác nhận/phiên tiền và UI thuộc T04.4/5.

T04.3 thêm API dưới `/api/ctsv/hoc-bong/kkht/dot-xet/{id}/snapshot-hoc-vu`: POST `{}` cùng `If-Match` và `Idempotency-Key` UUIDv4; GET `/{snapshotId}`, `/yeu-cau/{requestId}`, `/{snapshotId}/sinh-vien?khongXet=true`, `/{snapshotId}/sinh-vien/{studentId}/hoc-phan`. Tất cả yêu cầu capability Chuyên viên HB. IDs/decimal JSON là string, paging theo convention hiện có.

POST chốt học vụ nguyên tử với audit/root CAS; inputRevision không tăng. Cùng actor/key/intent replay200, lần đầu201; khác intent409. Sau mất response, đọc receipt trước khi gửi lại; đọc lại ngữ cảnh khi412. Header READY chỉ là component học vụ, chưa đủ học phí/quỹ hoặc chạy engine. Bốn bảng HB mới qua V56; V57 giữ precision điểm nguồn28,10. SV/HP và receipt READY append-only, không reset/drop/clean/history repair.

Giá trị tốt nghiệp do chủ dữ liệu nạp trước vào `kkht_ho_so_ky` đúng SV/kỳ HB, không suy từ đã tốt nghiệp/đồ án. Khi Bật mà người cần đánh giá thiếu Có/Không:422 `ACADEMIC_DATA_INCOMPLETE` và không có snapshot dở. Tắt hoặc ĐTBHB NULL bỏ qua. Người ĐTBHB NULL vẫn trong snapshot với lý do **Không xét: chưa có điểm trung bình học bổng**, có count/list riêng; học phí vẫn tính cho đầy đủ tập ở task sau. Không có `mon_chua_tich_luy_json`.

Sau build/migrate/start bằng launcher trong phạm vi owner đã giao:

```powershell
.\tools\dev\hocbong\HocVuSnapshot.Fixture.ps1         # chỉ kiểm đích/plan
.\tools\dev\hocbong\HocVuSnapshot.Fixture.ps1 -Apply  # chỉ thêm SYN sở hữu, kiểm 2 lượt trong TX
.\tools\dev\hocbong\HocVuSnapshot.Smoke.ps1
```

Dùng dữ liệu SYN8810/Ngành thực hành HB0.5/CTĐTA+B/đợt1 hiện có. Fixture chỉ bổ sung học vụ A=9.1/ĐRL90/tốt nghiệpCó/HP8.5 học lại; B=ĐTBHBNULL. Không đọc file Excel thật để seed, không ghi CSV/tài khoản/quyền/scope/rule, không ghi đè SYN đã bị chỉnh. Các JSON tại DEV home chỉ chứa fixture/intent/receipt/kết quả; credentials/token/cookie ở RAM, logout cuối lượt. Smoke10chặng qua HTTPS/Vite/Tomcat/Auth/Foundation/HB/SQL thật, không SIS/Tài chính/engine. API chuẩn bị chưa có nút UI ở task này; màn hình dữ liệu ở T04.5.

Test tập trung: `HocPhiExcelParserTest`, core tiền; `HocVuSnapshotValidatorTest`, `SnapshotHocVuHttpTest`; SQL `SnapshotHocVuSqlIT` cùng source/context liên quan. Không gọi mock/MVC là DEV REAL, không yêu cầu full module/system suite.

## Lịch sử T04.2 — core trước khi có mẫu/parser

`kkht/hocphi` có canonical port `NguonHocPhiAccess`, facade từ chối gọi nguồn trong Spring transaction và `DoiChieuHocPhiService` thuần. Caller có quyền cung cấp ngữ cảnh đợt/tập SV đầy đủ cùng mapping mã SV/kỳ đã xác minh. Giữ raw code, decimal/NULL, mọi dòng/trace và mọi người trong phạm vi; báo trùng theo cặp ID SV/kỳ, không tự cộng/chọn dòng hoặc suy mã nguồn là PK CTSV.

Owner sẽ cung cấp mẫu Excel thực tế sau, có mã SV/mã kỳ/học phí nộp. Hiện chưa có parser byte Excel, profile nhận file hay adapter HTTP Tài chính/bean giả; không có nút/API/lưu DB mới. Kết quả core chỉ là đối chiếu/coverage, không chứng minh giá trị tiền hợp lệ, ready chạy xét hoặc xác nhận import. T04.2 chưa hoàn tất toàn bộ; parser cần mẫu và mapping cụ thể, lưu/xác nhận ở T04.4, UI ở T04.5. Kiểm core: `DoiChieuHocPhiServiceTest`, `HocPhiSourceServiceTest`; dữ liệu canonical synthetic/port mock không là bằng chứng file hoặc Tài chính thật. Không cần migration hoặc seed DEV cho phần này.

## T04.1 — nguồn học vụ nội bộ, 01/12/2026

`foundation.api.HocVuHocBongSource` đọc batch CTĐT, sinh viên, học vụ và điểm học phần đúng kỳ/phạm vi qua public projection. Consumer HB ở `kkht/hocvu` kiểm lại ngữ cảnh T03.7 trước đọc, trong transaction của caller đã kiểm quyền. Giữ ĐTBHB NULL, điểm0, các dòng học lại và metadata nguồn; không lọc người theo điều kiện học bổng. Snapshot/chuẩn bị dữ liệu thuộc T04.3, chạy điều kiện thuộc T05.1.

Đây là Java API local, chưa có nút/HTTP mới và không đọc bảng `kkht_ho_so_ky` tương lai hoặc giả lập điều kiện tốt nghiệp. Không thêm migration HB; source hiện V1–V55 theo main. Kiểm tập trung: `HocVuHocBongSourceTest`, `HocVuServiceTest`, `HocVuHocBongWiringTest` và SQL `HocVuNguonSqlIT` trên DB test đã được cấp phép/guard; fixture rollback, không dùng CSV DEV. `ChuanBi.Smoke.ps1` vẫn chỉ kiểm API ngữ cảnh hiện hành, không chứng minh source học vụ đã được gọi qua HTTP.

## T03.7 — ngữ cảnh chuẩn bị dữ liệu

API `GET /api/ctsv/hoc-bong/kkht/dot-xet/{idDotXet}/ngu-canh-chuan-bi` dành cho Chuyên viên HB, trả `round`, `roundEtag`, `scope` đang được đợt sử dụng. Header ETag của ngữ cảnh khác field `roundEtag`; các lệnh thay đầu vào đợt vẫn dùng ETag round. API không lấy học vụ/học phí, không tạo snapshot hoặc tính quỹ/chạy xét.

`NguCanhChuanBiDotXetAccess.yeuCauHienHanh(id, roundEtag)` dành cho consumer HB đã kiểm quyền trong transaction của `HocBongAccess`. Sau lời gọi nguồn ngoài phải mở transaction mới và kiểm lại ngữ cảnh trước ghi. Context cũ trả412; UI chuẩn bị dữ liệu tương lai cho xem thiết lập mới và chủ động lấy lại, không tự retry hoặc ghi đè. Không giữ transaction qua mạng.

Chạy `./tools/dev/hocbong/ChuanBi.Smoke.ps1` sau khi daily launcher đã build/start đúng source. Script kiểm API qua HTTPS/JWT/SQL thật với tài khoản DEV Chuyên viên/Sinh viên, tái dùng kỳ SYN-HB-V05-20261130/mã8810 và đợt1 có sẵn; không seed, sửa đợt/rule hoặc CSV. Kiểm readback với detail/scope, tag ổn định, SV403/anonymous401 và logout. Credential/token/cookie chỉ ở RAM; receipt `<dev-home>/hocbong-t037-smoke.json` không chứa secret. Source hiện V1–V52 sau đồng bộ main; T03.7 không thêm migration hoặc thay history đã áp dụng.

## T03.4 — quản lý quyết định và phiên quy tắc

Chuyên viên vào **Học bổng → Quyết định và phiên quy tắc**, URL `/hoc-bong/kkht/quy-tac`. Chọn phiên để xem chi tiết, tạo phiên kế thừa hoặc sửa bản chưa áp dụng/chưa có con. Quy tắc lịch sử chỉ đọc; phiên dùng trên đợt vẫn chọn ở form đợt hiện có.

`tools/dev/hocbong/QuyTac.Smoke.ps1` kiểm qua daily launcher với HTTPS/JWT/SQL thật. Script tái dùng bootstrap SYN-HB-V05-20261130 có sẵn; tạo một child marker `SYN-HB-T034-20261130` nếu chưa có, sau đó tái dùng đúng phiên. Mẫu ngày30/11 là ID3/parentID2, đã bỏ điều kiện tốt nghiệp và có hệ số mức A1,6000. Không đổi CSV/account/grant/đợt hoặc seed bootstrap mới. Va chạm marker hoặc phiên đã bị khóa thì dừng, không reset/delete lịch sử.

Chạy từ root bằng PowerShell7: `.\tools\dev\hocbong\QuyTac.Smoke.ps1`. Cấu hình/credential DEV chỉ ở RAM; receipt `<dev-home>/hocbong-t034-smoke.json` không chứa token hoặc password. Không cần migration/schema mới.

## Backend sau HB-REFACTOR-BACKEND, 30/11/2026

Java Học bổng chia theo `kkht/dotxet`, `hocky`, `phamvi`, `cauhinh/quytac` và phần chung `access/web/nhatky/api`. URL, JSON, quyền, schema và dữ liệu mẫu dưới đây giữ nguyên; không cần seed lại để dùng backend mới. Flyway source vẫn V1–V46, đổi tên Java không tạo migration mới. Inventory hiện tại ở [persistence](../../../docs/shared/persistence-entity-inventory.md).

Kiểm race commit dùng DB riêng được owner cấp theo task để không làm nhiễm các ca first-bootstrap rollback trên `ctsv_hocbong_test`. Không đổi helper `ScholarshipTestDatabase` mà test Foundation đang dùng. Trước khi dùng trên máy khác cần quyền và DB owner/marker đúng task; script không reset hoặc nhận quyền sở hữu một DB có dữ liệu không khớp.

```powershell
.\tools\dev\hocbong\Prepare-RefactorRaceDatabase.ps1          # PLAN, chỉ đọc
# Chỉ sau khi owner cấp phép tạo DB riêng theo task:
.\tools\dev\hocbong\Prepare-RefactorRaceDatabase.ps1 -Apply
# Cần P00_SQL_PORT vừa xác minh, JDK/JDBC Windows auth hiện hành:
.\mvnw.cmd '-Dhocbong.test.enabled=true' '-Dit.test=DotXetConcurrencySqlIT' test-compile failsafe:integration-test failsafe:verify
```

`HocBongRaceDatabase` khóa đích `ctsv_hocbong_refactor_race_test`/DEV2022/owner/marker, áp source Flyway và validate, không clean/baseline/reset. Bootstrap SYN được tạo một lần qua service thật, kiểm nội dung trước tái dùng. Hai SQL session giữ fixture lease, mỗi ca có kỳ/actor/key/Ngành/CTĐT riêng; lịch sử commit append-only được giữ lại. Pool tối đa 200 kỳ canonical, mỗi lượt 5 kỳ; hết pool dừng để owner xử lý, không tự xóa lịch sử. Các kiểm rollback còn lại tiếp tục dùng DB test cũ và guard cũ.

Các lệnh ở đoạn này là hướng dẫn chạy lại; bằng chứng và giới hạn lượt triển khai được ghi riêng trong bàn giao local. Các số liệu j/k bên dưới giữ đúng thời điểm cũ.

T03.3j/k, 30/11/2026. Luồng mới chọn Ngành → CTĐT theo kỳ bắt đầu CTĐT, phiên quy tắc định dạng 2 và hai lựa chọn tường minh. API tổ hợp đào tạo đã ngừng; bảng lịch sử và Foundation được giữ. Không có engine/chứng nhận hoàn tất xét giả.

Chạy tại repository root bằng PowerShell 7. DEV phải được owner thiết lập trước. Các lệnh dùng đúng cấu hình checkout, SQL instance DEV2022, `ctsv_dev`, owner/marker, compatibility 160 và collation hiện hành; không có fallback sang DB khác.

```powershell
.\dev.ps1 status
.\tools\dev\hocbong\KkhtV05.Fixture.ps1          # chỉ kiểm đích, không seed
.\tools\dev\hocbong\KkhtV05.Fixture.ps1 -Apply   # seed SYN riêng, ngoài start
.\tools\dev\hocbong\KkhtV05.Smoke.ps1
```

Trước cutover: đối chiếu source/JAR/Flyway, backup COPY_ONLY WITH CHECKSUM và RESTORE VERIFYONLY. Chỉ khi có migration pending hợp lệ mới dừng launcher, build/migrate/start theo runbook `docs/shared/team-handover-p00-p04/03-daily-operations.md`. Không reset/drop/clean/repair hoặc sửa migration đã áp. Lượt j/k: cả source, JAR, test và DEV đã V46, không cần và không áp migration mới; đã build/start qua launcher.

Fixture marker `SYN-HB-V05-20261130`. Seed không sửa CSV, mật khẩu, quyền hoặc dữ liệu đã có. Trùng mã nhưng khác nội dung/nguồn SIS/đã xóa thì dừng. Mỗi lần thực hiện hai lượt trong cùng transaction: lượt hai phải chèn 0 và giữ ID. Đợt đã thao tác không bị reset; lịch sử không được dựng lại nếu thiếu. Manifest ID không chứa credentials ở DEV home `hocbong-v05-fixture.json`.

| Cần chọn | Dữ liệu synthetic |
|---|---|
| Tài khoản chuyên viên | `dev.chuyenvien`, quyền Học bổng đã có từ DEV |
| Tài khoản thiếu quyền | `dev.sinhvien` |
| Kỳ thao tác | **8810 — SYN HB 0.5 · kỳ thực hành** |
| Ngành | **Ngành thực hành HB 0.5** |
| CTĐT | **CTĐT thực hành A HB 0.5** (CN, bắt đầu 8720), **B** (KS, bắt đầu 8810), mỗi nhóm 1 SV SYN |
| CTĐT sau kỳ | **CTĐT kỳ sau HB 0.5** bắt đầu 8820, không xuất hiện trong phạm vi 8810 |
| Quy tắc | `1414/QĐ-ĐHBK`, định dạng 2, căn cứ bắt đầu bằng marker; xem tóm tắt trước khi chọn |
| Lịch sử riêng | Kỳ 8720 có scope1; kỳ 8820 có scope2, count snapshot 7/8. Scope1 đã được smoke chọn lại thành3; history1 vẫn giữ, scope2 còn đọc được |

Mật khẩu dùng cấu hình DEV hiện có, không ghi vào repo. Smoke đăng nhập một lần mỗi tài khoản trong lượt thành công; token/cookie chỉ trong bộ nhớ. Kiểm HTTPS với cert DEV được tin cậy, không route interception, không tắt TLS. Receipt `hocbong-v05-smoke.json` chỉ chứa thời điểm, đích, ID và tên chặng, không lưu storage state.

Smoke tạo rule2 bootstrap synthetic qua API nếu danh mục chưa có rule2. Nếu có rule2 của người dùng mà thiếu fixture sở hữu, dừng để tránh đổi chính sách/ngụy tạo bootstrap; không đổi rule1 thành 1414. Tạo đợt qua menu → chọn kỳ → Ngành/CTĐT → quy tắc và hai lựa chọn → xác nhận; sửa và đọc lại cấu hình/phạm vi/danh sách, kiểm legacy/reselect, retired404, SV403 và mobile. Sau smoke, đợt 8810 đã tồn tại: mở và sửa đợt này cho lần tiếp theo. Tạo đợt tiếp bị `ROUND_SEQUENCE_NOT_READY` vì engine chưa thuộc task; không seed proof để vượt chặn.

Khi lỗi, giữ browser context để chẩn đoán rồi nhập `retry` ở terminal tương tác. Đọc backend trước ghi lại để tránh tạo trùng. Nếu nguồn hoặc fixture bị người khác thay đổi, dừng, không ghi đè. `RuleVersion.Smoke.ps1` chỉ còn là entry tương thích gọi smoke0.5.

Kiểm tự động SQL chỉ dùng DB test được cấp quyền theo từng task:

```powershell
.\tools\dev\hocbong\KkhtV05.Fixture.Tests.ps1     # 10 guard/parse checks, không DB
.\tools\dev\hocbong\KkhtV05.Fixture.ps1 -TestRollback
```

`-TestRollback` khóa đích `ctsv_hocbong_test` với marker test hiện hành; tự tạo actor SYN riêng, kiểm idempotency rồi rollback, không đọc hoặc ghi DEV. Không suy quyền DB test cho task mới.

Lượt cuối j/k: 370 unit/provider/MockMvc/HTTP có mock, 50 SQL thật, 64 Node và 10 guard checks đạt 0 lỗi/skip; 6 chặng DEV HTTPS/JWT/HB/Foundation/SQL thật đạt. Source/JAR/history V1–46 khớp; 15 bảng giữ projection dữ liệu cũ, bao gồm 3585 SV cũ. Ba tài khoản cũ khớp danh tính/mật khẩu/trạng thái; token version và rowversion đổi do đăng xuất bình thường. Không có baseline riêng để chứng minh password hash giữ từng byte. Formal G8/kiểm độc lập, full fresh DB, engine, dịch vụ ngoài SIS/Tài chính/Files/CA và nghiệm thu UX của owner chưa được xác minh trong task này.

### HPTS — two independent tuition amounts

**Historical tools:** `HocPhiTach.*` write steps target the pre-NCTDT inferred-group contract; do not run them on V90+. Use the configured-group tools below. V88 and the two tuition meanings remain unchanged.

V88 adds `hoc_phi` (tuition due used for scholarship amounts) beside `hoc_phi_da_nop` (actual paid used for the 8% group fund). Existing rows keep NULL due; do not populate it from paid or zero. New runs pin engine2; legacy runs/history keep engine1 and their original formula. This task does not add an import or a fully-paid eligibility rule.

After the guarded backup/migration/launcher steps, `.\tools\dev\hocbong\HocPhiTach.Fixture.ps1` is read-only by default; `-Apply` inserts only the owned SYN9710 dataset (marker SYN-HB-HPTS-20261212), verifies a repeated seed makes zero inserts, and never overwrites existing rows or CSV. The fixture uses due10m/paid6m for A and due10m/paid4m for B; a NULL-average student contributes paid3m to the fund. Opening balance30m gives fund budget31.04m, automatic scholarship total27m. `.\tools\dev\hocbong\HocPhiTach.Smoke.ps1` uses daily DEV Auth/HTTP/SQL, request receipts, checks both bases, selection27m, memory-only Excel and direct student403. It neither grants permissions nor configures Cloudinary. Private account/receipt configuration stays outside Git.


### NCTDT — configured programme groups (V89–V92)

Configure groups first at **Học bổng → Cấu hình nhóm CTĐT**: cohort → faculty → national major → programme subset → name + explicit opening semester/balance. Round filters show the full source catalogue (including cohorts without groups); the last selector contains only preconfigured groups. Empty matches link to group configuration. No group is inferred from an internal major or created by opening a round form.

```powershell
.\tools\dev\hocbong\NhomCtdt.Database.ps1 -Target Dev          # read-only guard/history and hashed protected data
.\tools\dev\hocbong\NhomCtdt.Database.ps1 -Target Dev -Backup  # COPY_ONLY/CHECKSUM + VERIFYONLY, no migration/cleanup
.\tools\dev\hocbong\NhomCtdt.Fixture.ps1                       # read-only guard/plan
.\tools\dev\hocbong\NhomCtdt.Fixture.ps1 -Apply                # own SYN9610 INSERTs only; repeat seed inserts zero
.\tools\dev\hocbong\NhomCtdt.Smoke.ps1                         # real DEV group/round/fund/run/selection/export receipts
.\tools\dev\hocbong\NhomCtdtUi.Smoke.ps1 -ReadOnly             # current desktop inspection + denied-role checks
.\tools\dev\hocbong\NhomCtdtUi.Smoke.ps1 -LayoutOnly           # scroll/spacing/sticky header, no business writes
```

Before migration: stop backend, fetch/compare actual origin/main, verify backup, have owner clean old operational KKHT data. The database script never migrates/deletes; use `dev.ps1 migrate`/`start`. Do not run pre-V90 cleanup against the new schema, edit applied scripts/history, reset a DB or transfer unmapped opening balances into a new group.

Marker `SYN-HB-NCTDT-20261212`, semester9610/cohortK96: three programmes have direct national-major FKs, no internal-major FK; four students include three eligible and one NULL-average. Groups A/B share cohort/major but rank independently. A paid13m + opening30m gives budget31.04m; B paid5m + opening20m gives20.4m. Automatic total39m uses **due**, not paid. Fixture does not create groups, policies or permissions directly; HTTP smoke reuses the approved1414 rule and existing canonical CV grant. Secrets remain in encrypted DEV configuration/process memory; no token or browser storage-state files.

The full UI scenario (without `-ReadOnly`) changes only owned SYN membership, creates/deletes an owned group and updates its round scope. It requires initial group revision1. After A+B → A → A+B the member revision is3, explicitly updated round inputRevision2; stored fund history/Excel remain readable and a new run requires fund reconfirmation. Reuse `-ReadOnly` after this scenario; do not re-exercise writes on already-used fixtures. Council freeze is NCTDT-06/T08.5, physical legacy-table retirement NCTDT-07.

Desktop error/security tests with **HTTP STUB, no DB**: from `frontend/e2e`, `node hocbong-configured-groups-stub.mjs` (`CTSV_FRONTEND_ORIGIN` when different). All API paths are intercepted, including auth; no real credentials or DB. Excel uses immutable refs and is generated in memory, no Cloudinary/PDF. Browser failures retain context for investigation; no screenshots are created.
