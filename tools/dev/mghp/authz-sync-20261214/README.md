# Kiểm chứng chuyển MGHP sang AUTHZ — 14/12/2026

Đây là công cụ theo task, **không phải setup/seed mặc định**. Chỉ dùng hai đích đã được owner cho phép: `ctsv_dev` và clone `ctsv_authz_upgrade_test_20261214` trên `DEV2022`. Các script có guard tên/owner/marker; không reset DB. Evidence nội bộ ở `docs/mghp/main-authz-sync-20261214`, ngoài Git.

- `Database.ps1`: snapshot/backup/clone/compare; `compare-baseline` kiểm mọi bản ghi nghiệp vụ cũ sau khi có test additions. Observation timestamps chứng thư được tách rõ; không bỏ qua các cột khác.
- `Upgrade.ps1`, `UpgradeAuthz.java`, các `*Probe.java`: Flyway/schema/catalogue/ownership và SQL thực. Clone đã V99 nên không coi lệnh migrate là một bộ fixture reset.
- `ReconcileClone.java`: one-off clone V98 MGHP→V99 sau main V98; exact checksum, backup/verify, audit, no SQL replay. Evidence tồn tại thì dừng, không tự dùng lại cho migration khác.
- `Run-Clone.ps1`: backend clone HTTPS8445, worker tắt. Phải stop process được sở hữu trước khi biên dịch lại target/classes; không thay launcher DEV.
- `Grant-Dev.sql`: mapping bốn định danh DEV đã kiểm. Không phải lệnh cấp quyền cho người dùng bất kỳ. Admin dùng bootstrap chuẩn của team trước; không sửa mật khẩu/dữ liệu MGHP.
- `Http-Smoke.ps1`: `-Target clone|dev`; `-MutateAuthorization` chỉ clone và phục hồi qua Admin API; `-IncludeFiles` tải PDF Cloudinary thật, kiểm hash. Mỗi lượt lưu/giữ cả attempt lỗi; không lưu token. Đọc lại phiên bản SQL trước chạy vì fixture IDs cố định theo task.
- `Inventory.cjs`: thống kê source149 handler/20 controller, chỉ ghi evidence.
- `frontend/e2e/mghp-authz-dev.cjs`: harness desktop tương tác, dùng Chrome và ứng dụng thật trên DEV, giữ phiên trong RAM; đọc actions trong `mghp-authz-dev-actions.cjs`. Evidence đã tồn tại thì không tự ghi đè/chạy lại commands.
- `frontend/e2e/mghp-authz-final-visual.cjs`: screenshot read-only sau tải hoàn chỉnh, không tạo dữ liệu.

Các script chỉnh source một lần đã lưu ở evidence `archived-edit-scripts`, không cung cấp như lệnh cài đặt. Không chạy lại upload/ký vì thiếu kết quả; đọc ledger/trạng thái trước. Không chạy CA sign/renew trong bộ xác minh này. Không sửa main authorization để bỏ source readiness khi Sync tắt.
# Lưu ý sau đồng bộ main 22/12/2026

Các lệnh V98/V99 trong thư mục này phục vụ lượt nâng lịch sử ngày 14/12, không dùng để nâng DB hiện tại. Migration MGHP đã đổi tên sang `V119__mghp_authz_integration.sql` để nhường V99–V118 cho main; SQL được giữ nguyên. DB từng áp dụng MGHP V99 cần một lượt reconciliation riêng có backup/guard/audit; lượt merge source chưa thay DB.
