# Dữ liệu và bảo vệ DEV cho dời xét

Phạm vi owner cấp: DB test ctsv_deferred_review_test_20261130; DEV ctsv_dev/DEV2022, target30054, giữ dữ liệu cũ. G8 WAIVED BY OWNER riêng DR; không commit/push.

- Protect-Dev.ps1 backup: guard DEV/owner/marker, baseline52, COPY_ONLY/CHECKSUM/VERIFYONLY và snapshot20bảng. Không ghi đè baseline.
- Protect-Dev.ps1 verify: kiểm đúng các hàng đã có trước baseline; cho phép thêm SYNTHETIC. Không reset/clean/drop.
- seed-dev.sql: historical V1/V2 SQL precondition, hai root DRDEV-20261201-*; chạy lại không nhân đôi. Không chứng minh công bố/ký CA. File cũ đã được liên kết từ kho DEV để xem PDF; vì tệp đã thuộc root khác, đây KHÔNG là fixture positive tái sử dụng file. FileHash guard phải chặn việc xác nhận dùng lại. Không nới guard hoặc sửa nguồn đã chốt.
- Driver browser hiện hành: frontend/e2e/deferred-review-dev.cjs và -actions.cjs. Gọi các action qua stdin, giữ context để sửa lỗi locator; không lưu password/token/storage state. Sau guard tệp dùng chung, đi qua request/upload mới/response/verify/P08 đúng quy trình.
- Dữ liệu đang bàn giao: root20052, context4, request21, file mới20068; target30054 vẫn mở. Không chạy lại các lệnh ghi browser lên fixture đã hoàn tất; đọc API trạng thái trước.

Kết quả/lệnh/giới hạn: docs/mghp/deferred-review-implementation-plan.md §8; docs/mghp/deferred-review-dev/browser/evidence.json.
