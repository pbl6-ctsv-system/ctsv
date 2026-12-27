# Bộ lọc danh sách Học bổng

Delta query tương thích ngược; không thay media, response DTO, quyền ký/công bố hoặc persistence. Không có migration.

| Danh sách | Query mới | Ý nghĩa |
| --- | --- | --- |
| KKHT `ky-bien-ban`, `ky-danh-sach` | `academicYear`, `state` | Năm học của học kỳ Foundation; trạng thái ký hiện hành |
| HBTT `tai-tro/ky-bien-ban`, `tai-tro/ky-danh-sach` | `academicYear`, `state` | Năm học của thông báo; trạng thái ký hiện hành |
| KKHT `ket-qua-cong-bo` (quản lý/cá nhân và alias hiện có) | `academicYear`, `q` | Năm học của học kỳ; từ khóa tên đợt xét |
| HBTT `tai-tro/cong-bo/bao-cao` | `q` (giữ `academicYear`, `noticeId`) | Tên học bổng trong snapshot đã công bố |
| HBTT `tai-tro/so-duyet/so-da-nhan` | `entryType` (giữ `academicYear`, `q`) | `grant`: khoản cấp; `adjustment`: khoản điều chỉnh |

Mỗi query tối đa một giá trị; query không hỗ trợ, bị lặp hoặc sai định dạng trả `VALIDATION_ERROR` sau kiểm quyền như giao thức hiện hành. Bỏ query để xem tất cả trong phạm vi được phép. `academicYear` phải có dạng `2026-2027`, hai năm liên tiếp, năm đầu từ 0001. `q` tối đa 200 ký tự, trim và xem chuỗi trống là không lọc; tìm literal, ký tự `%`/`_` không là wildcard. Tên đợt/tên snapshot được tìm không phân biệt hoa thường/dấu. Sổ giữ cách tìm MSSV/tên học bổng đã có.

`state` chỉ nhận `unprepared`, `waiting`, `queued`, `upload_intent`, `uploaded`, `sign_intent`, `receipt`, `unknown`, `completed`, `stopped`. Hệ thống suy ra cùng cách hiển thị chi tiết: chưa có yêu cầu → `unprepared`; không còn bước chưa hoàn tất → `completed`; bước hiện tại có lỗi → `stopped`; còn lại dùng trạng thái bước đó. Query dùng adapter đúng loại tài liệu và giữ phạm vi CV/PP/PHT, không cấp thêm quyền xem. Năm học KKHT đọc qua public service học kỳ Foundation, không suy từ tên đợt hoặc truy vấn bảng Foundation trực tiếp.

Điều kiện lọc chạy ở backend trước phân trang và được dùng cho cả danh sách/tổng đếm. Báo cáo HBTT dùng cùng predicate cho số lượng công bố, lượt nhận và tổng tiền; giữ snapshot bất biến. Sổ chỉ đọc bản ghi đã xác nhận trong cùng mốc `asOf`, kể cả khoản điều chỉnh âm. Query không thực hiện thao tác ghi, không đổi CAS, idempotency hoặc worker.

Giao diện đổi bộ lọc sẽ về trang đầu; ô tìm kiếm thường debounce 300 ms, chờ nhập tiếng Việt hoàn tất, không mở gợi ý học bổng. Xóa bộ lọc xóa mọi điều kiện của danh sách. Hai trang chỉ đọc kết quả đã công bố không có bộ lọc trạng thái giả. Biểu đồ so sánh nhóm ở thống kê KKHT hiển thị tĩnh, theo nhóm/học kỳ trong phạm vi đang chọn; không có cụm phát, thanh thời gian hoặc tốc độ.

Kiểm chứng cho delta: `SigningListFiltersTest`, `PublicationLedgerFiltersTest`, các HTTP/service/configuration test ký và công bố liên quan; Node `hocbong-list-filters.test.mjs`, `hocbong-chart-model.test.mjs`; browser fixture `hocbong-list-filters-stub.mjs`, `hocbong-charts-stub.mjs`. JDBC/provider trong các test này là giả; không thay cho nghiệm thu SQL Server/DEV/CA/Cloudinary thật.

Backend phải được build và khởi động lại cùng frontend mới để nhận các query này. Bản backend cũ từ chối query mới bằng `VALIDATION_ERROR`; không bỏ điều kiện lọc ở frontend để che lỗi tương thích.

Kiểm tra KKHT mới nhất và tổng quan công việc HBTT hỗ trợ lọc năm độc lập theo [bổ sung workspace](hoc-bong-workspace-lists.md); giữ nguyên các endpoint và quyết định lọc trong tài liệu này.
