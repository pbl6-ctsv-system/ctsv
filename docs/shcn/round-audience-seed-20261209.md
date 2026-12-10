# Dữ liệu synthetic DEV cho SHCN-CV-03/CV-04 — 09/12/2026

Owner giao seed dữ liệu giả cho chức năng tạo đợt; file `NGHIEP_VU/TASKS_SHCN_PHA1.md` hiện đã gỡ tạm hoãn R6/D.3 và yêu cầu nối đầy đủ dữ liệu đúng kỳ, bảo toàn phân công BGH đã ký. Đã thực hiện trên **DEV2022 / ctsv_dev**, học kỳ **2610**, năm **2026-2027**. Đây là provisioning DEV được giao riêng, không dùng DEV thay DB test và không mở lại toàn bộ gói tài khoản/seed lịch sử.

## Bộ dữ liệu đã chuẩn bị

| Đối tượng trên form | Lớp | SV được API trả về | Căn cứ |
|---|---|---:|---|
| Khóa 2024 (`DEV-CV03-K2024`) | `DEV-SHCN-LOP-A1` | 4 | Học vụ kỳ 2610, lớp hiện tại |
| Khóa 2025 (`DEV-CV03-K2025`) | `DEV-SHCN-LOP-B` | 3 | Học vụ kỳ 2610, lớp hiện tại |
| Lớp trễ tiến độ `SYNTHETIC DEV - Lop ClassA2` | `DEV-SHCN-LOP-A2` | 2 | `dbo.phan_lop_ren_luyen`, đúng kỳ 2610 |

Tái sử dụng mười hồ sơ synthetic có ownership `SHCN-CV03-SYNTHETIC-20261124-v1`, không tạo sinh viên trùng. `DEV-CV03-S08/S09` có lớp hồ sơ thường A1 nhưng được phân riêng vào A2 trong kỳ; không trùng nhóm khóa. `DEV-CV03-S10` giữ nguyên trạng thái thôi học và không xuất hiện trong kết quả. Tổng **9 SV phù hợp, không trùng**, gồm **7 thường + 2 trễ tiến độ**.

Ba lớp đã có sẵn trong nguồn của bản phân công BGH **ID 4, v2, CO_HIEU_LUC**. Chỉ bổ sung liên kết khóa trên ba lớp, bốn liên kết lớp/khoa/khóa/chương trình trên mười hồ sơ owned và hai bản ghi phân lớp mới. Không thêm lớp ngoài bản ký. Mã/tên lớp, khoa, chương trình, toàn bộ học vụ, phân công/PDF/hồ sơ ký/nguồn Khoa, quyền và tài khoản được giữ nguyên.

## Công cụ và cách sử dụng

Từ root `ctsv`, dùng PowerShell 7:

```powershell
pwsh -File ./tools/dev/shcn/seed-round-audiences.ps1 -Action plan
pwsh -File ./tools/dev/shcn/seed-round-audiences.ps1 -Action seed
pwsh -File ./tools/dev/shcn/seed-round-audiences.ps1 -Action status
```

`seed-round-audiences.ps1` **v1.0.0**, package `ctsv.shcn.dev.round-audiences`, là script standalone, không đổi checksum/version gói `dev-shcn.ps1` cũ. Guard đúng checkout, DEV2022/ctsv_dev, owner hiện hành, marker `ctsv-local-dev-v1`, compat160/collation, V78 đã áp, nguồn DEV-SIS-SYNC, semester, ledger/codes/ownership và các lớp đã có trong bản ký. Không tự tạo DB/nguồn hoặc chạy migration. Tool này dành cho fixture local đã đối chiếu; dữ liệu khác phải dừng để xem xét.

Trước ghi đã `BACKUP ... COPY_ONLY,CHECKSUM` và `RESTORE VERIFYONLY ... CHECKSUM`. Ghi trong transaction Serializable có app lock của gói DEV. Không tắt FK/trigger. Hash trước/sau các bảng phân công, nguồn Khoa, đợt/mẫu/lịch, học vụ, Flyway, ledger gốc và definition/trạng thái trigger phải khớp. Ledger riêng lưu hash dữ liệu owned; khi người dùng sửa dữ liệu, tool dừng thay vì tự ghi đè. Chạy `seed` lần hai đã trả `AlreadyApplied=true`, không nhân đôi hoặc thêm audit.

Audit duy nhất: `SHCN_DEV_ROUND_AUDIENCES_SEEDED`, actor `dev_maintenance`, đối tượng học kỳ `2610`, operation **995ae758-cb36-4ead-99c9-9b097d8dc850**. Đây là provisioning trực tiếp SQL, không giả danh thao tác HTTP của Chuyên viên.

## Bằng chứng thực thi

- Seed thành công lúc **21:52 ngày 09/12/2026** (Asia/Saigon); `target/shcn-round-audiences-seed/result.json`.
- Backup: `C:\Program Files\Microsoft SQL Server\MSSQL16.DEV2022\MSSQL\Backup\ctsv_dev_pre_shcn_round_seed_20261209_215247_aac25a72.bak`.
- Trước/sau: `target/shcn-round-audiences-seed/20261209_215247_4b7488a4/`, gồm metadata backup, hash bảo toàn và CLIXML các liên kết owned.
- **2 nhóm kiểm REAL PASS** qua Chrome desktop 1440×1100 tại `https://127.0.0.1:5173`, account `dev.chuyenvien`: HTTPS/Auth/backend/SQL thật, dữ liệu synthetic; không intercept API. Login/GET thật có ghi nhật ký truy cập theo runtime, không gửi request ghi đợt/mẫu.
- API trả hai khóa, một lớp trễ, không lớp thiếu khóa; số SV **4/3/2**, duy nhất **9**, loại S10 và căn cứ nguồn trễ đúng kỳ; bản phân công ID 4 vẫn hiệu lực v2.
- Từ menu → Quản lý đợt SHCN → Tạo đợt → chọn học kỳ 2610: hết lỗi `SOURCE_MAPPING_INCOMPLETE`, thấy ba lựa chọn, nhập ngày 14–19/12 và Offline/Online, tổng **3 lớp**, nút **Lưu nháp** khả dụng. Chỉ nhập form, chưa tạo đợt mới để owner tiếp tục thao tác.
- Report `target/shcn-round-audiences-desktop/report.json`; ảnh đã xem `create-ready-desktop.png` cùng thư mục. Harness local `target/shcn-round-audiences-smoke.ps1/.mjs` dùng Playwright Core có sẵn, mật khẩu/token chỉ trong bộ nhớ, không lưu phiên.

Không sửa Java/React hoặc nâng DEV trong lượt seed. Không chạy SQL IT, không kiểm CA, không tạo/lưu/xóa đợt qua HTTP và không tuyên bố full DoD CV-03/CV-04. Cảnh báo `CHUA_XAC_MINH_DO_PHU_PHAN_LOP`/`CAN_XAC_MINH` của lớp thường vẫn đúng contract; synthetic không phải căn cứ xác nhận dữ liệu SIS thật. Phòng học/TKB/LHP phục vụ CV-05/06/07 là bước riêng, chưa nạp trong lượt chuẩn bị dữ liệu đối tượng CV-03/04 này.

Để dùng: tải lại trang hoặc bấm **Tải lại nhóm lớp**, chọn **Học kỳ 1 năm học 2026-2027**; đánh dấu khóa/lớp, nhập ngày và hình thức rồi lưu nháp. Mẫu năm mục được ứng dụng tạo khi lưu đợt, không cần seed mẫu trực tiếp.
