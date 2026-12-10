# Dữ liệu synthetic DEV cho CV-06/CV-07 — 10/12/2026

Owner yêu cầu seed đầy đủ sau lỗi thiếu thời khóa biểu. Đã nạp trên **DEV2022 / ctsv_dev**, nguồn **DEV-SIS-SYNC / ID 1**, kỳ **2610**, khoảng **01/09/2026–31/01/2027**. Đây là provisioning DEV được giao riêng, không dùng DEV thay DB test.

## Dữ liệu đã nạp

| Loại | Số lượng | Nội dung |
|---|---:|---|
| Lớp học phần | 2 | `DEVLHP-2610-001` → `DEV-SHCN-GV-001`; `DEVLHP-2610-002` → `DEV-SHCN-GV-B` |
| Phòng | 14 | 11 phòng dùng được: `DEV-F101/F102`, `DEV-H201/H202`, `DEV-E301/E302`, `DEV-B401/A101/C101/G101/S101`; 3 mẫu locked/unused/absent bị loại |
| TKB/sử dụng phòng | 241 | Lịch lặp theo tuần, phòng dùng riêng, ca ẩn/online/thi và ngày lễ 01/01/2027 |
| Phiếu khóa / chi tiết | 3 / 3 | F102 khóa tối; H202 khóa sáng và cuối tuần 09–19/12; E302 khóa chiều 17–18/12 |

GVCN đúng theo ba lớp của bản phân công BGH **ID 4 / v2 / CO_HIEU_LUC**: A1/A2 dùng GV-001, B dùng GV-B. Không thêm lớp/GVCN ngoài bản ký hoặc nạp CSV thật có mã không khớp fixture.

GVCN A bận tiết **11–12 từ thứ Tư đến thứ Bảy**, có tiết thay thế **13–14**. GVCN B dạy sáng thứ Hai/Ba 1–2 và tối thứ Năm 13–14. Ca ẩn thứ Hai 3–4 và online thứ Ba 6–7 vẫn làm GVCN B bận, phòng vật lý rảnh; ca thi thứ Sáu 8–9 làm bận cả GVCN B và `DEV-B401`. Không có quy tắc sức chứa phòng.

## Cách thao tác

1. Tải lại `https://127.0.0.1:5173/shcn/dot-sinh-hoat?dotId=2`, đăng nhập `dev.chuyenvien` nếu cần; mở **Xếp lịch & Xếp phòng** của **shcn đợt 1**.
2. Chọn **Chạy tự động xếp lịch hàng loạt**, chọn phạm vi và xác nhận. LHP/TKB/phòng đã sẵn sàng. Theo mẫu, các lớp A có slot thay thế ngoài tiết ưu tiên, B có phòng H/E/dự phòng khi F bận/khóa; kết quả còn phụ thuộc lịch có tại lúc chạy.
3. Manual lớp B: **17/12/2026, tiết 11–12, DEV-H201** đã kiểm GVCN rảnh, phòng khả dụng, nút Lưu bật. A2 Online ngày **10/12, tiết 11–12** báo bận; đổi **13–14** có slot rảnh. Online không chọn phòng.
4. Chạy lại chỉ xử lý lỗi/chưa xếp và giữ lịch thành công; có thể nới ngày. Seed không tạo trạng thái lỗi nghiệp vụ để diễn tập. Chủ nhật và ngày lễ 01/01/2027 bị chặn.

Giữ nguyên đợt **ID 2**, ba đối tượng/ngày/hình thức và ba dòng lịch **CHUA_XEP_LICH (0/3)** lúc kiểm. Không tự bấm chạy/retry/lưu hoặc xóa lịch của owner. Không thay mẫu, bản phân công/PDF/ký BGH, nguồn Khoa, SV, tài khoản/quyền.

## Công cụ, backup và bảo toàn

Standalone **ctsv.shcn.dev.scheduling v1.0.0**, không đổi version/checksum gói seed nền:

```powershell
# Cwd G:\26-27\PBL6-CTSV\ctsv, PowerShell 7
pwsh -NoProfile -File tools/dev/shcn/Scheduling.Fixture.Tests.ps1
pwsh -NoProfile -File tools/dev/shcn/seed-scheduling.ps1 -Action plan
pwsh -NoProfile -File tools/dev/shcn/seed-scheduling.ps1 -Action seed
pwsh -NoProfile -File tools/dev/shcn/seed-scheduling.ps1 -Action status
```

Guard checkout, DEV2022/ctsv_dev, Windows owner, marker `ctsv-local-dev-v1`, compat160/collation, V78 đã áp, catalog/audience ledger, nguồn/kỳ và bản ký 4/v2. Lần đầu từ chối code xung đột hoặc GVCN đã có lịch lưu/đang chạy để không tạo xung đột với lịch owner. Không tự tạo DB/nguồn hoặc chạy migration.

Đã **BACKUP COPY_ONLY,CHECKSUM** và **RESTORE VERIFYONLY WITH CHECKSUM** trước ghi. INSERT trong transaction Serializable, khóa fixture/import/scheduler; không disable FK/trigger. **28 hash bảo toàn khớp**: phân công/nguồn, đợt/đối tượng/mẫu/lịch, dữ liệu nền/SV/học vụ, tệp/văn bản/hồ sơ ký, dữ liệu không owned trong bảng đích, Flyway, ledger khác và trigger.

Ownership `SHCN-SCHEDULE-SYNTHETIC-20261210/...`, mapping `SHCN-CV06-CV07-SYNTHETIC-20261210-v1`. Ledger `shcn_dev_scheduling_2610_v1` lưu package/version/spec/tool/owned hashes. Chạy seed lần hai **AlreadyApplied=true**, không tăng số dòng/audit. Nếu dữ liệu owned hoặc tool bị sửa thì dừng; không ghi đè/reset/xóa để né mismatch. Thay bộ fixture đã chia sẻ cần version/upgrade có guard riêng.

Audit duy nhất: **SHCN_DEV_SCHEDULING_SEEDED**, actor `dev_maintenance`, kỳ 2610, operation **23aa26b2-8075-47f2-9fc5-2e84398504d4**; không giả danh HTTP Chuyên viên.

## Bằng chứng kiểm chứng

- Seed commit **00:05 ngày 10/12/2026 (Asia/Saigon)**; `target/shcn-scheduling-seed/result.json`, `idempotent.json`.
- Backup verify: `C:\Program Files\Microsoft SQL Server\MSSQL16.DEV2022\MSSQL\Backup\ctsv_dev_pre_shcn_scheduling_seed_20261210_000515_7a90a756.bak`.
- Snapshot/hash/metadata: `target/shcn-scheduling-seed/20261210_000515_b441b294/`.
- **30 kiểm PowerShell ngoại tuyến PASS**, SQL/HTTP NONE; `fixture-green.log`. RED đầu là thiếu generator, không tính là assertion nghiệp vụ đã chạy.
- **7 nhóm REAL PASS**, URL trên, Chrome desktop **1440×1100**, `dev.chuyenvien`, HTTPS/Auth/backend/SQL thật với dữ liệu synthetic, **không intercept**. Kiểm API lịch/availability, teacher busy/free, phòng bận/khóa, flags ẩn/online/thi/ngày lễ, Chủ nhật, modal Offline/Online và dialog start; **0 request ghi SHCN**. Login/GET có nhật ký runtime theo cơ chế sẵn có.
- Report/ảnh đã xem: `target/shcn-scheduling-seed/desktop-real/report.json`, `manual-offline-ready-desktop.png`, `manual-online-busy-desktop.png`, `start-ready-desktop.png`, `schedule-ready-desktop.png`. Harness local `target/shcn-scheduling-smoke.ps1/.mjs`; credential/token chỉ trong bộ nhớ, browser đã đóng.

Không migration/reset/quyền, build/deploy backend hoặc sửa Java/React. DB đã có V78 trước lượt này. SQL IT tự động, POST/worker/retry/manual ghi thật, crash/race, CA và full Mốc chốt #2/G8/UAT **chưa kiểm trong lượt seed**. Không suy PASS engine ghi thật từ GET availability hoặc mô phỏng CV-07 trước đó.

Rà source cuối: **73 phần diff có sẵn ngoài README/readiness và SHA-256 của 79 file untracked có sẵn giữ nguyên**; `git diff --check` sạch. PowerShell **7.7.0**, ba file tool/fixture/test parse PASS. Không commit/push/deploy.
