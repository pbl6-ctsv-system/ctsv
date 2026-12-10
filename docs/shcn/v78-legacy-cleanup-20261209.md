# Xóa cấu hình đợt cũ đang chặn V78 — 09/12/2026

Owner chạy `dev.ps1 migrate`: log lúc 21:20 xác nhận validate 78 migration, DB hiện ở V77, V78 thất bại và rollback. Đọc SQL có guard đúng `DEV2022/ctsv_dev`, owner Windows, compat160, `Vietnamese_100_CI_AS_SC`, marker `ctsv-local-dev-v1`: còn một đợt theo mô hình cũ, khớp điều kiện dừng trong V78.

Sau khi được hỏi cách xử lý, owner yêu cầu: **“xóa cấu hình/ data cũ đi, theo bộ dữ liệu mới”**. Phạm vi được thực hiện là đợt nháp đã đối chiếu, không mở rộng sang dữ liệu Foundation/Auth hoặc các bản phân công.

| Phạm vi | Trước | Sau đọc lại độc lập |
|---|---:|---:|
| Đợt ID 1 “SHCN ĐỢT 1”, học kỳ 2610, NHAP | 1 | 0 |
| Đối tượng ID 1–4 của đợt | 4 | 0 |
| Mẫu ID 1, trạng thái HOP_LE | 1 | 0 |
| Mục của mẫu ID 1 | 5 | 0 |
| Lịch họp của đợt | 0 | 0 |

Bốn bộ chọn cũ là `DEV-CV03-K2024`, `DEV-CV03-K2025`, `DEV-CV03-RL01`, `DEV-CV03-K2023`. Không tạo đợt/mẫu/bộ chọn mới hoặc reset identity. Phân công BGH **ID 4 / v2 / 2026–2027 / CO_HIEU_LUC** được giữ nguyên; học kỳ trên bản tổng hợp là 2620, còn học kỳ của đợt cũ là 2610. Không tự gắn hoặc chuyển đổi lịch sử giữa hai đối tượng.

## Công cụ và bảo vệ

`tools/dev/shcn/remove-legacy-round.ps1`, package `ctsv.shcn.dev.remove-legacy-round` **1.0.0**, có plan/apply/status. Kiểm chính xác target/owner/marker, schema cũ trước V78, tập ID/tên/trạng thái, root/template rowversion, không có tham chiếu workflow hoặc lịch, và bốn trigger cũ đang bật. Backend DEV phải dừng.

Backup COPY_ONLY/CHECKSUM trước lượt thành công đã `RESTORE VERIFYONLY WITH CHECKSUM`:

`C:\Program Files\Microsoft SQL Server\MSSQL16.DEV2022\MSSQL\Backup\ctsv_dev_pre_shcn_legacy_round_20261209_213126_d713e8cf.bak`

Xóa trong transaction Serializable, có maintenance application lock và khóa độc quyền năm bảng đợt/con. Trigger V27 không cho xóa mục hệ thống nên công cụ tạm disable **riêng** `tr_shcn_muc_bao_ve` trong cùng transaction/khóa bảng, xóa đúng năm mục và enable lại trước các bước còn lại/commit. Rollback cũng phục hồi DDL. Không thay nội dung trigger; snapshot trước/sau xác nhận definition hash và trạng thái enabled không đổi.

Audit append-only `SHCN_DEV_LEGACY_ROUND_REMOVED`, actor `dev_maintenance`, operation `5638ea80-b162-496a-a5d0-de76b2143378`, thời điểm **21:31:26 giờ Việt Nam**. Đây là SQL maintenance theo yêu cầu owner, không phải thao tác HTTP của account nghiệp vụ. Snapshot toàn bộ bản tổng hợp, nguồn Khoa, Flyway history và trigger khớp nguyên văn trước/sau trong transaction. Đọc lại sau commit xác nhận đúng một audit và `AlreadyApplied=true`; status không xóa hoặc ghi thêm.

## Bằng chứng và giới hạn

Cwd `G:\26-27\PBL6-CTSV\ctsv`, PowerShell 7, đã chạy plan → apply → status. Evidence tại `target/shcn-v78-legacy-round-removal/`: `result.json`, `independent-readback.json`; lượt thành công trong `20261209_213126_1e90e624/` có `backup.json`, `before.clixml`, `after.clixml`.

Lượt apply đầu dừng ở kiểm chuỗi JSON rỗng và **rollback hoàn toàn**; đọc lại độc lập còn nguyên root/template token và 4/1/5 cấu hình. Scalar `FOR JSON` trên tập rỗng trả NULL, bị công cụ ép thành chuỗi rỗng. Đã chuẩn hóa serialization và thêm COUNT_BIG riêng cho từng bảng để chứng minh xóa sạch; giữ nguyên guard ID/state/version/backup/audit. Lượt sau thành công. Backup và evidence lượt đầu vẫn được giữ riêng, không ghi đè.

**Không chạy lại migration**, không sửa file V78/V1–V77 hoặc Flyway history/checksum, không seed/reset, không đổi quyền/account, không gọi CA/storage. DB vẫn ở V77, schema cũ còn nguyên và các trigger đều bật. Đã gỡ điều kiện dữ liệu đang chặn; chưa kết luận DDL V78 hoặc launcher PASS. Owner có thể chạy lại `./dev.ps1 migrate`; không cần repair cho lần V78 đã rollback.
