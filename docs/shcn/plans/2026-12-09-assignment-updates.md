# Đồng bộ task TK-01 đến BGH-02 ngày 09/12/2026

Nguồn yêu cầu: owner yêu cầu đọc lại `NGHIEP_VU/TASKS_SHCN_PHA1.md`, Nhóm 1–2C. Không chạy migration, nâng DEV, seed hoặc ký CA trong lượt này; chỉ lưu migration mới. Bảo toàn working tree/staging hiện có.

1. Backend/contract: kiểm một bản đang xử lý mỗi năm (NHAP/chờ PP/chờ BGH); so nguồn khoa với bản hiệu lực, cho phép kế thừa bản trả lại; công bố eligibility trong tiến độ. Áp điều kiện cho tạo và cả hai pha preview/gửi. Thêm migration V77 có guard dữ liệu trùng, giữ V68–V76 bất biến.
2. Backend phân quyền đọc theo trạng thái: prepare xem mọi bản; confirm không xem NHAP; sign không prepare/confirm chỉ xem chờ BGH/hiệu lực/thay thế. Lọc trước phân trang/count, kiểm chi tiết/lớp/hồ sơ ký/tệp để tránh truy cập vòng.
3. Frontend Trưởng khoa: thu gọn lý do bản đầu, ghi chú một dòng, bộ đếm chưa gán, bảng sticky header và footer chỉ ghim khi dirty; giữ lưu/chốt/CAS/quyền hiện hành.
4. Frontend CV: tự chọn năm mới nhất, hai tab phiên bản/tiếp nhận Khoa, gate tạo dùng server; bốn cột tiếp nhận và tìm Khoa; metadata chỉ đọc + modal sửa; CTA preview rồi trình, checkbox xem PDF; đồng bộ ba tab không bấm lưu nguồn.
5. Frontend PP/BGH: tiêu đề theo vai trò, chips không lặp dropdown, nhóm lọc truy vấn server có phân trang đúng; vào PDF/hành động trực tiếp, không render tab hay banner tiếp nhận CV. Giữ Shared PDF/CA state machine và UI Kit cô lập, không sửa AppShell/Auth/Foundation.
6. Kiểm chứng: test trước sửa cho gate/phân quyền/UI; Maven Unit/MockMvc SHCN có lọc, Node tests và build; browser synthetic chỉ desktop tại mốc BGH-02 nếu cần xác minh layout/hành trình. Không SQL IT/DEV thật vì không có DB được cấp phép và owner cấm migration. Báo đúng giới hạn, cập nhật contract/catalog/report.

Đã thực hiện code/contract/file V77 và các kiểm ngoại tuyến: 193 backend, 90 Node, 14 ca browser desktop synthetic PASS, build PASS. Không chạy migration/SQL/DEV/CA thật. Chi tiết kết quả và giới hạn ở [bàn giao](../assignment-update-20261209.md).

Lượt owner yêu cầu đọc lại sau bản task 14:16: đã thêm cờ Khoa cập nhật so với nguồn hiệu lực vào contract/API/UI, thay banner bản đang xử lý bằng tooltip nút tạo, bỏ TEST/email khỏi UI ký, dùng capability để ẩn panel với CV/PP và mở rộng PDF. Đã kiểm riêng 122 backend, 72 Node, 16 ca browser desktop synthetic và build PASS; không chạy migration hay SQL. Xem phần điều chỉnh tiếp theo trong báo cáo trên.
