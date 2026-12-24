# Xem trước PDF mẫu biên bản SHCN — 13/12/2026

Owner 14/12/2026 (`UPDATE_CHUYEN_VIEN_QUAN_LY_DOT_SHCN.md`), OpenAPI đợt **2.5.0**: khi tạo đợt, lần sinh hoạt trống/thiếu được điền bằng số đợt cùng học kỳ, tối thiểu 1, tính cả root vừa tạo trong cùng SERIALIZABLE transaction. Giá trị caller nhập giữ nguyên; PUT mẫu không đánh số lại đợt cũ. UI chỉnh tên/mục và ba trường đầu trang trong một modal, không nhập căn cứ ở tab Thông báo. GET PDF tự tải; POST xem nháp vẫn giữ CAS/không ghi dữ liệu. API PATCH căn cứ giữ nguyên cho consumer phát hành về sau.

UI hiện hành theo [yêu cầu Chuyên viên ngày 14/12/2026](specialist-ui-20261214.md): danh sách mục lớp cạnh hai chế độ PDF; mở cùng modal chỉnh mẫu khi đang xem 01 hoặc 02. Lần sinh hoạt/tiêu đề/kính gửi ở nhóm đầu trang tùy chọn trong modal; căn cứ không có ô nhập ở Cấu hình hoặc Thông báo. Nút dựng PDF đã bỏ, lỗi tải có nút thử lại. Giữ contract và dữ liệu năm key bên dưới; cấu trúc Khoa vẫn cố định.

Nguồn: owner yêu cầu đối chiếu BM_CNL_01 và xem PDF render từ cấu hình trước khi lưu; cập nhật theo `NGHIEP_VU/UPDATE_BIEU_MAU_BM_CNL_01_02.md` và quy tắc ký Pha 2 ngày 13/12/2026. Mỗi đợt dùng song song mẫu lớp và mẫu Khoa. JSON hành chính vẫn giữ năm key; khi lưu chuẩn hóa `maBieuMau=BM_CNL_01`, giữ các giá trị tùy chỉnh còn lại. BM_CNL_02 chỉ kế thừa lần sinh hoạt/căn cứ, có tiêu đề/nơi nhận cố định. Không migration hoặc sửa tài liệu đã ký.

| Domain | Function | Description | URL/API | Method | Authorization | Header | RequestParam | RequestBody | Response | Reference |
|---|---|---|---|---|---|---|---|---|---|---|
| SHCN | Mẫu biên bản | Xem PDF cấu hình đã lưu | `/api/shcn/dot-sinh-hoat/{dotId}/mau-bien-ban/xem-truoc-pdf` | GET | `shcn.dot.manage`, scope global | Bearer | `bieuMau?` | — | 200 application/pdf, inline | Owner 13/12/2026 |
| SHCN | Mẫu biên bản | Xem PDF cấu hình đang chỉnh | cùng URL | POST | `shcn.dot.manage`, scope global | Bearer, application/json | `bieuMau?` | `MauInput` hiện có: `{expectedVersion,tenMau,muc,cauHinhHanhChinh?}` | 200 application/pdf, inline | Owner 13/12/2026 |

`bieuMau` nhận duy nhất `BM_CNL_01`/`BM_CNL_02`; query có ưu tiên cao hơn mã trong JSON cũ. Thiếu query dùng mã hành chính của caller cũ/cấu hình đã lưu, fallback `BM_CNL_01`. Query lặp, rỗng, sai mã hoặc key lạ trả 400 VALIDATION_ERROR. Tên tải tương ứng `mau-bm-cnl-01-shcn-{dotId}.pdf`/`mau-bm-cnl-02-shcn-{dotId}.pdf`. Chuyển chế độ không lưu cấu hình hoặc làm dirty form.

PDF tạm thời chỉ được trả qua response, `Cache-Control: private, no-store`; không tạo tệp ManagedFiles, hồ sơ văn bản, version, yêu cầu ký, audit ghi nghiệp vụ hoặc chuyển trạng thái. Snapshot và kiểm quyền/CAS ở SQL transaction hiện hữu; render ngoài transaction. Kiểm lại quyền/version sau render. POST validate như cấu hình lưu, nhưng không thực hiện lưu; không được coi bản xem trước là cấu hình đã được chốt.

BM_CNL_01: A4 dọc, đầu trang/quốc hiệu/tiêu ngữ, các khối theo DOCX; mục động đánh số tiếp nối trước hai kiến nghị cuối. Chỉ hai ô ký Lớp trưởng – Chủ nhiệm lớp theo Pha 2, thay quy tắc ba ô cũ. BM_CNL_02: mẫu chuẩn hai trang, bảng tám cột/mười dòng, sáu tiểu mục đúng DOCX, không mục III hoặc nội dung động của lớp; hai ô Người tổng hợp – Trưởng khoa. Mã mẫu lặp trên mỗi trang. Căn cứ bỏ prefix “số ” khi nối sau “theo thông báo số”. Để trống thông tin từng biên bản; chuỗi dài phải wrap/phân trang, không cắt nội dung. Mẫu hai trang áp dụng dữ liệu hành chính thông thường; dữ liệu dài có thể thêm trang.

ID/CAS/JSON strict như API mẫu hiện hành; quyền trước parse/lookup. Lỗi 400 VALIDATION_ERROR, 401 UNAUTHENTICATED, 403 FORBIDDEN, 404 NOT_FOUND, 409 VERSION_CONFLICT/STATE_CONFLICT, 503 DEPENDENCY_UNAVAILABLE. GET không body; hai operation chỉ cho query `bieuMau`. Khi đổi cấu hình/chế độ hoặc lỗi 409, UI hủy bản xem trước cũ, thu hồi blob URL và chặn response đến trễ; không tự POST lưu mẫu.
