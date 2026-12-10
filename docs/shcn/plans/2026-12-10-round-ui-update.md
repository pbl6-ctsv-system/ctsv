# Update quản lý đợt SHCN — 10/12/2026

Nguồn: `NGHIEP_VU/UPDATE_UI_QUAN_LY_DOT_SHCN.md`. Chỉ frontend desktop, giữ API CV-03/CV-06, DB/seed, tokens/UI Kit và các thay đổi có sẵn. Thực hiện inline. Không migration, quyền, backend/dependency, commit/deploy hoặc xóa dữ liệu DEV để kiểm.

Bố cục: danh sách có bốn field + nút Lọc cùng đáy, học kỳ mới nhất mặc định, Tất cả ngay trong picker; Mở/Xóa cùng dòng. Chi tiết chỉ header tên/trạng thái và một bảng đối tượng theo nhóm. Tab lịch giữ tiến độ/chip/bảng tám cột, bỏ toolbar refresh/banner ready/checkbox trùng; ưu tiên nằm cùng metrics. Layout table cố định tỷ lệ trong vùng desktop 960px, tên dài wrap trong ô, nút Sửa ngắn.

- [x] Snapshot git/diff/hash; đọc dependency, API lookup/delete/CAS và code hiện tại. Chọn ca mặc định mới nhất, NHAP/BI_TRA_LAI/closed/all, xóa thành công/409/mất phản hồi/readback lỗi, PP/403 và bảng dài ở 1280px.
- [x] RED/GREEN model và actual TSX SSR liên quan: guard tạo, lookup mới nhất/phân trang/abort; chi tiết bỏ context/delete/preview phẳng; không hiện ba control lịch đã bỏ. Update assertion cũ theo yêu cầu mới, giữ assertion quyền/payload.
- [x] Implement picker/filter/state tải mặc định; dialog xóa riêng có latch/guard, strong If-Match, giữ lỗi, đối chiếu trước khi gửi lại và đồng bộ list+cờ học kỳ trước báo thành công. Không replay DELETE. Học kỳ đã mở bị khóa trong create picker.
- [x] Thu gọn cấu hình/đối tượng và CSS module header/filter/table; giữ polling/guard/recovery. Không đổi shared Auth hoặc backend.
- [x] Focused Node + build; Chrome synthetic desktop cho các luồng xóa/quyền/unknown và đo alignment/header/tám cột tại 1280px; đọc ảnh, giữ context khi lỗi. REAL DEV chỉ đọc/đổi tab/nhập form không lưu, không xóa/chạy lịch.
- [x] Ghi handover/readiness, bằng chứng thật–mô phỏng và giới hạn; so diff/hash bảo toàn và dừng helper thuộc lượt kiểm.
