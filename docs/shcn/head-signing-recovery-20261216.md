# Sửa phạm vi Trưởng khoa và code ký theo ràng buộc V80 — 16/12/2026

## Quyết định và kết quả hiện tại

Owner xác nhận mỗi tài khoản Trưởng khoa chịu trách nhiệm **một Khoa tại một thời điểm**. Hai lựa chọn A/B trước đây là lỗi seed: công cụ 1.0.0 đã thêm B vào `dev.truongkhoa` trong khi giữ A. Tài liệu vai trò chỉ mô tả phạm vi Khoa, không yêu cầu seed hai Khoa. Đã ghi rõ xác nhận một Khoa trong `NGHIEP_VU/phan-tich-nghiep-vu-shcn.md` §2.

`seed-faculty-report-test.ps1` **1.1.0**, action `single-faculty`, đã hết hạn đúng grant legacy Khoa A của account owned, giữ grant B và toàn bộ lịch sử. Transaction Serializable/applock/audit `SHCN_DEV_HEAD_SINGLE_FACULTY`, ledger `shcn_dev_faculty_report_pair_v1` lưu grant A đã hết hạn. Không xóa grant hoặc sửa hồ sơ nguồn, mật khẩu, Auth roles, báo cáo/PDF. Chạy lại no-op, 16 nhóm bảo vệ không thay đổi. Seed cũ không được tự thêm lại A hoặc tự nâng version. API ngữ cảnh head chỉ còn `DEV-SHCN-KHOA-B`; frontend tự hiện badge Khoa và ẩn select theo đúng dữ liệu quyền backend.

## Lỗi ký thực tế

DEV `https://127.0.0.1:5173`, backend8443, SQL `DEV2022/ctsv_dev`. Báo cáo **8**, đợt **68**, Khoa B, đang `CHO_TRUONG_KHOA_KY`. Request **10035 failed / SIGNING_INTERNAL_ERROR**; bước 1 **10037 completed**, bước 2 **10038 failed**. Work bước 2 **10025 storage**, đã có **1 biên nhận**, tệp **35 committed**. Dossier cho `choPhepKyTruongKhoa=false`, `choPhepDoiSoat=true`. Ba kiến nghị **15/16/17** đều có `duoc_chon_gui_ctsv=0`.

Nguyên nhân: worker cũ gọi `forwardAllOriginals` sau `completeSigning`. Trigger V80 `tr_shcn_kien_nghi_bao_ve` chỉ cho đổi cờ khi báo cáo `DANG_SOAN` (52115). Vì các cờ của bản cũ còn false, code đổi lựa chọn sau khi hồ sơ đã khóa nên bị chặn, dù biên nhận và tệp đã có. Owner xác nhận giữ ràng buộc này: lỗi nằm ở thời điểm ghi trong code. Đề xuất nới trigger V100 đã rút và file SQL đã loại bỏ; V80 và DB không sửa.

UI đã có thông báo riêng cho `SIGNING_INTERNAL_ERROR` và **một nút Đối soát phiên ký ngay cạnh lỗi**, theo `choPhepDoiSoat` và quyền hiện hành. Lược bỏ card đối soát trùng bên phải khi đã có thao tác tại lỗi, PDF dùng đủ bề rộng. Không mở khóa ký mới, không tự gửi lệnh đối soát.

## Bản sửa code và dữ liệu lịch sử

`BaoCaoKhoaService.create` vẫn chọn toàn bộ GOC hợp lệ khi tạo nháp. `BaoCaoKhoaSigningService.sign(order=1)` chuẩn bị lại toàn bộ tập ngay trước enqueue, sau khi kiểm version/role/scope/PDF/cấu hình, trong cùng transaction khóa root còn `DANG_SOAN`. Chuẩn bị thất bại thì rollback và không dispatch ký. Worker chốt bước 1/bước 2/đối soát không gọi `forwardAllOriginals`. Không đổi DTO, endpoint, digest/PDF đã ký, thuật toán CA hoặc persistence dùng chung.

Hồ sơ lịch sử đã ký giữ nguyên lựa chọn cũ, kể cả cờ false. Với báo cáo 8, ba cờ 15/16/17 vẫn false: nếu owner đối soát sau cập nhật code, báo cáo có thể hoàn tất theo danh sách đã khóa nhưng ba kiến nghị này **không được tự thêm vào inbox KN của Chuyên viên**. Không tuyên bố ca cũ tự chuyển sang quy tắc gửi 100%; việc thay danh sách lịch sử cần quyết định nghiệp vụ riêng. Lượt sửa code không tự đối soát, ký mới, đưa về nháp hoặc sửa dữ liệu báo cáo 8.

Kiểm thật sau khi owner hoàn tất báo cáo: báo cáo 8 `HOAN_TAT_DA_GUI_CTSV`, gửi lúc `2026-12-16T17:08:40+07:00`; ba GOC **15/16/17** vẫn false và `CHUA_PHAN_LOAI`. API Chuyên viên danh sách toàn đợt lẫn lọc Khoa B/chưa phân loại đều trả **0 items**; tiến độ nhận **1/2 Khoa**, Khoa B `soKienNghiGuiCtsv=0`, PDF35. Điều kiện inbox KN yêu cầu cả báo cáo hoàn tất và `duoc_chon_gui_ctsv=1`; đây là dữ liệu lựa chọn cũ, không phải bộ lọc frontend làm mất kiến nghị. Evidence chỉ đọc: `target/shcn-specialist-empty/inspection.json`; không sửa cờ đã khóa hoặc cấu trúc DB.

Đã fetch `origin main` thực tế trước cập nhật code, remote **d496315**; main có V99 catalog quyền DRL ngoài source/DEV V98 hiện tại. Lượt này chỉ build JAR theo schema V98 đang có, không merge/apply V99, không có migration V100 và không nâng database. Giữ lựa chọn owner không chạy migration. Backup/hash JAR theo launcher chuẩn; kiểm hash trigger/history/kiến nghị và version/trạng thái báo cáo trước/sau trong `target/shcn-report-draft-lock/{before,after}.json`.

DEV đã cập nhật JAR và launcher trả **READY**. Source SHA256 `0EEF8E7B320AD25611C6C1262CFCFF34EDC761F02531808E74570F2AF2B8743C`, JAR SHA256 `CAAF368752C745B4CEF7B6AD652567AF52BA7645462449BFCE30777378C2556D`; backup/hash tại `target/shcn-faculty-report-pair/build.json`. Đọc lại xác nhận source khớp build, **V98**, hash trigger/Flyway/GOC và version báo cáo không đổi; `target/shcn-report-draft-lock/verification.json`. HTTPS smoke quyền và **3 nhóm desktop thật PASS** trên JAR mới; 0 ghi SHCN, 0 migration, không đối soát/ký. Đây chưa phải kiểm hoàn tất ký/đối soát trên SQL thật.

## Kiểm chứng

Kiểm đỏ trước sửa lần này: `BaoCaoKhoaSigningServiceTest,BaoCaoKhoaSigningWorkerTest` **41 ca, 4 failure**, log `target/shcn-report-draft-lock-red.log`; sau sửa **41/41 PASS**, log `target/shcn-report-draft-lock-green.log`.

Hồi quy từ `ctsv`, Java21/Maven3.9.16 offline `test -Dtest=BaoCaoKhoa*Test,KienNghi*Test`: **236 ca / 17 lớp, 0 failure/error/skip**, log `target/shcn-report-draft-lock-regression.log`, XML `target/surefire-reports`. Gồm kiểm chuẩn bị khi nháp trước enqueue, không dispatch khi lỗi chuẩn bị, bước head không ghi lựa chọn, worker hoàn tất/đối soát không chạm cờ đã khóa, tái sử dụng PDF committed/receipt không upload/ký/store lại. Persistence/storage ports mock; CMS/PDFBox và CA loopback trong test có chạy thực. Không gọi CA DUT thật.

`BaoCaoKhoaSigningHttpIT` đã cập nhật/biên dịch: draft cũ cờ false được chọn đủ trong transaction nhận chữ ký đầu; cờ/nội dung/ID không đổi từ lúc chờ head tới hoàn tất/đối soát; V80 vẫn chặn đổi cờ khi đã khóa. Không còn tiền điều kiện V100. **SQL IT chưa chạy**, chưa có DB test riêng được cấp. Kiểm frontend **28/28 và build PASS** ở lượt trước, không sửa frontend trong lượt code này.

Chrome/Playwright desktop **1280×900**, Auth/SQL/storage thật, API không mock: **3 nhóm PASS** về head chỉ có B, một nút đối soát cạnh lỗi và không có ký mới, version/trạng thái không đổi. **0 ghi SHCN, 0 migration, 0 ký/đối soát được gửi**. Ảnh cuối đã xem; report `target/shcn-head-recovery/browser/report.json`, ảnh `head-single-faculty.png` / `head-failed-recovery-action.png`. Đây là smoke UI/quyền đọc, không phải bằng chứng phục hồi thành công.

Lệnh DEV đã chạy:

```powershell
pwsh -NoProfile -File ./tools/dev/shcn/seed-faculty-report-test.ps1 -Action single-faculty
pwsh -NoProfile -File ./tools/dev/shcn/seed-faculty-report-test.ps1 -Action smoke
pwsh -NoProfile -File ./tools/dev/shcn/smoke-faculty-report-pair.ps1 -Scenario head-recovery
```

Các bàn giao trước về “giữ scope A” hoặc “cần nới trigger để phục hồi” đã được thay bởi quyết định một Khoa và bản sửa code giữ V80 nêu trên. Kết quả smoke đọc/UI không thay cho kiểm phục hồi SQL/HTTPS thật; phiên 10035 chưa được tự đối soát trong lượt này.
