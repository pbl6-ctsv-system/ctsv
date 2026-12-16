# Đề xuất V100 đã rút — 16/12/2026

Owner yêu cầu giữ ràng buộc V80: danh sách kiến nghị chỉ thay đổi khi báo cáo `DANG_SOAN`. Đề xuất nới trigger sau hai chữ ký đã rút; file SQL V100 bị loại bỏ, không có migration nào cần áp cho bản sửa này.

Code chuẩn bị toàn bộ GOC khi tạo nháp và ngay trước enqueue chữ ký Thư ký trong cùng transaction, khi root vẫn `DANG_SOAN`. Worker hoàn tất/đối soát không ghi lại cờ gửi. Báo cáo cũ đã khóa giữ nguyên lựa chọn lịch sử, kể cả cờ false; không tự bổ sung kiến nghị sau chữ ký đầu tiên.

[Bản sửa code, bằng chứng và giới hạn](../../../../docs/shcn/head-signing-recovery-20261216.md).
