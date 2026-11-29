# Prototype quản lý chính sách MGHP — bản không Nháp

[Prototype tương tác](http://127.0.0.1:4193/?revision=3) · [Ảnh mới theo trình tự](review.html) · [Plan hiện hành](../../../nghiepvu/09-trien-khai/mghp-policy-crud-implementation-plan.md).

Quy tắc owner đã chốt:

- Không Nháp hoặc bước xác nhận phiên bản riêng. Nội dung hợp lệ lưu trực tiếp.
- Root bị chặn sửa khi bất kỳ version gắn với một đợt chưa Hoàn tất.
- Version chỉ bị chặn nếu chính nó gắn với đợt chưa Hoàn tất. Chưa dùng/completed-only sửa được; không tự tạo số version mới khi sửa.
- Xem → Chỉnh sửa ở đầu trang. Thêm version chỉ tại danh sách.
- Chưa dùng được xóa; đã dùng thì ngừng chọn mới và giữ lịch sử. Kết quả/PDF/căn cứ đã chốt của đợt cũ không đổi khi sửa cấu hình hiện hành.

Dữ liệu xem thử:

1. **M2:** root có một đợt chưa Hoàn tất nên không sửa mã/nội dung chung.
2. **M2 – Bản1:** chỉ gắn đợt completed, được sửa trực tiếp dù root bị khóa bởi Bản2.
3. **M2 – Bản2:** gắn đợt đã đóng nhận nhưng chưa Hoàn tất, chỉ xem.
4. **M2 – Bản3:** chưa gắn đợt, được sửa riêng.
5. **M1:** các đợt liên quan đã Hoàn tất, sửa được root và version.
6. **M3:** vừa có đợt completed vừa có đợt chưa hoàn tất, vẫn chặn sửa.
7. **M10:** chưa dùng; thêm/sửa/xóa để xem luồng lưu trực tiếp.

Tất cả sample/prototype chạy trong localStorage riêng `ctsv-policy-crud-direct-save-20261128`, không credential/JWT hoặc dữ liệu thật. “Làm lại dữ liệu xem thử” chỉ reset sample này.

Manifest hiện hành: [direct-save-evidence.json](direct-save-evidence.json). Manifest và ảnh của các vòng draft/confirm trước là lịch sử đã superseded, không dùng làm bằng chứng cho luồng mới. Không có API/SQL/security runtime hoặc Playwright DEV thật trong lượt này; chỉ prototype chờ owner duyệt.
