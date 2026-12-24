# Danh sách nhận học bổng KKHT — T09.1b

Quyết định owner 24/12/2026 thay thiết kế cũ lưu lịch sử bản xuất: tải trực tiếp, không bảng/cột/migration mới. Không thay bản xuất trước Hội đồng template1.

GET `/api/ctsv/hoc-bong/quan-ly/kkht/dot-xet/{round}/lan-xet/{run}/hoi-dong/{revision}/danh-sach-nhan-hoc-bong.xlsx`; alias `/api/ctsv/hoc-bong/kkht/...` theo routing chung. Quyền `hocbong.kkht.round.read`, Auth và binding hiện hành; Accept XLSX duy nhất. Query chỉ `groupId` optional, bigint dương; thiếu nghĩa tất cả nhóm. Không nhận q/page/danh sách SV từ browser.

Chỉ exact phiên Hội đồng đã được Phó phòng xác nhận (review confirmed), cùng đợt/lần xét. Chưa xác nhận:409 REVIEW_NOT_CONFIRMED; tham chiếu sai:404; nhóm ngoài manifest:400 validation theo envelope chung. Đọc quyết định CAP và tiền cuối từ phiên bất biến; thứ tự theo manifest. Không lấy selection trước họp, tiền tự động hay dữ liệu hiện tại để tính lại. Tên/Khóa/CTĐT/Khoa/điểm/loại từ căn cứ đã lưu; chỉ Lớp dùng hồ sơ hiện tại theo quyết định owner. Không có CAP thì file chỉ có tiêu đề và tổng nhóm0.

Workbook12 cột: Thứ tự,MSSV,Họ tên,Lớp,Khóa,CTĐT,Khoa,ĐTBHB,ĐRL,Kết quả,HB Loại,Giá trị HB. Sheet Quỹ nhóm có ngân sách/tiền cuối/còn lại theo nhóm được chọn. Tiền nguyên VND chính xác; vượt độ chính xác Excel lưu STRING; tên/MSSV/lớp luôn STRING chống formula injection. Tổng có thể vượt decimal38 và cộng BigDecimal.

Filename `<academicYear>_HKI|HKII_Dot<number>_<groupName|TatCaNhom>.xlsx`; thay ký tự cấm của filesystem (kể cả `/`) bằng `-`, bỏ control/CRLF, giới hạn phần tên nhóm. Content-Disposition UTF8, no-store/nosniff, byte length thật. Lấy nhãn học kỳ qua public Foundation API; không yêu cầu nguồn còn hiện diện để tải lịch sử.

Không transaction SQL xuyên render/stream. Đọc batch tối đa200, kiểm quyền từng batch và Auth/binding/quyền ngay trước stream. Dọn tệp tạm khi lỗi/render/xuất xong; không Cloudinary/CA hoặc ghi nghiệp vụ.

Cột `className` nullable bổ sung cho DTO tự động và autoResult Hội đồng/kiểm tra; lấy qua public `StudentClassSource` -> sinh_vien.lop_hien_tai_id -> lop_sinh_hoat.ten (fallback ma). Thiếu lớp hiển thị —; không thay sourceBasis/hash/xếp hạng/ETag hay JSON lịch sử. Cả bốn bảng sinh viên Học bổng đặt Lớp sau Họ tên, trước Khóa. Backend mới cung cấp trường này, frontend tương thích backend cũ chưa có trường.

GET sibling `/danh-sach-nhan-hoc-bong` đọc trạng thái xuất với cùng quyền round.read và media configured-groups-2+json, không query. DTO whitelist roundId/runId/revisionId/confirmed. UI kiểm chính xác phiên bằng API này, không phụ thuộc quyền gửi/kiểm tra hồ sơ. Backend download luôn kiểm lại.

[OpenAPI máy đọc](hoc-bong-final-excel.openapi.json). Canonical JSON có thể kèm allowedActions theo sidecar chung; không lưu vào kết quả hoặc dùng thay quyền backend.
