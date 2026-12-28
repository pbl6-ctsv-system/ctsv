# Thống kê KKHT — T10.4/T10.5, statistics-1

Phương án owner duyệt: thống kê từng đợt, từng kỳ và so sánh giữa các kỳ; cột ghép tiền, cột chồng kết quả xét, thanh ngang theo nhóm. Bộ lọc năm học, học kỳ Foundation, đợt, Khóa, Khoa, nhóm CTĐT, CTĐT. Không có lọc Ngành quốc gia. Chỉ đọc, không bảng/cột/migration, không thay engine/quỹ/ký/công bố.

## API

Các GET tại `/api/ctsv/hoc-bong/quan-ly/kkht/thong-ke`, alias `/api/ctsv/hoc-bong/kkht/thong-ke`:

- `/danh-muc?academicYear=2025-2026`: năm optional, mặc định năm mới nhất có đợt; trả `academicYears`, `academicYear`, `rounds`. Đọc danh sách kỳ riêng, lọc năm TRƯỚC giới hạn1000đợt; lịch sử nhiều năm không chặn đổi năm. Nhãn kỳ qua public Foundation và nhóm/CTĐT từ snapshot đã lưu, kể cả nhóm/nguồn hiện tại không còn sử dụng.
- Đường dẫn gốc: `academicYear=2025-2026` bắt buộc; optional `semesterId`, `roundId`, `cohortId`, `facultyId`, `groupId`, `programmeId`. ID là chuỗi bigint dương chuẩn; năm liên tiếp2000..2100. Kỳ/đợt được chọn phải thuộc năm/kỳ tương ứng. Query lạ, trùng, body GET hoặc ID sai bị400.

Accept `application/vnd.ctsv.hocbong.statistics-1+json`, no-store, Vary:Accept, nosniff. Cùng Auth/canonical binding và quyền quản lý `hocbong.kkht.round.read` như đọc đợt; không cấp quyền từ UI hoặc thêm grant. Tài khoản chỉ có quyền kiểm tra/ký/đọc PDF công bố không tự có quyền thống kê toàn trường. Không trả danh sách ID/tên SV trong JSON thống kê.

## Nguồn và cách đếm

Tiến độ đọc mỗi đợt một lần: đã chạy full pipeline, đã được PP xác nhận, đã công bố. Phần kết quả/quỹ chính thức chỉ đọc đúng phiên Hội đồng đã xác nhận và các quyết định còn hiệu lực. Không lấy bản nháp hoặc lần chạy mới nhất bất kỳ thay phiên được xác nhận. Chạy lại/gửi lại không cộng thêm số liệu.

Đạt/Không đạt/Không xét lấy từ generation đã xuất bản của đúng lần xét gắn với phiên Hội đồng đó. Cấp/Không cấp và tiền dùng `hb_ket_qua_cuoi.dang_hieu_luc=1` của exact revision. Cấp theo loạiA/B/C dùng loại của kết quả tự động liên kết. Người Không đạt/Không xét không bị tính thành Không cấp của Hội đồng. Sai liên kết/hash/count hoặc thiếu quyết định hiệu lực phải409 RESULT_INTEGRITY_FAILED, không bỏ qua hay trả số0 giả.

`studentCount`/`recipientCount` là số người khác nhau; `assessmentCount`/`awardCount` là lượt theo kỳ. Ví dụ cùng SV được cấp ở2kỳ:1người,2lượt. Trùng SV cùng kỳ ở2đợt chính thức là lỗi dữ liệu. Các bucket theo kỳ, đợt, nhóm được tổng hợp từ cùng tập fact đã lọc. Neo vào confirmed review+manifest, kể cả0eligible/0SV: số quyết định hiệu lực phải bằng số eligible, cho phép cả hai bằng0 và vẫn giữ quỹ nhóm.

Tiền giữ decimal string, cộng BigDecimal tại backend, kể cả tổng vượt decimal(38). Giữ dấu của số dư/thực nộp/quỹ và phần còn lại; không clamp số âm. Không tính lại học phí hoặc8% từ nguồn hiện tại. Quỹ dùng exact fund snapshot trong manifest; mỗi nhóm/kỳ chỉ tính một lần. Bucket `groups` khóa bằng kỳ+nhóm, không gộp quỹ cùng groupId qua nhiều kỳ. Chọn nhiều kỳ: `funds` tổng chung=null, hiển thị quỹ riêng từng kỳ; chỉ tiền cấp và các dòng phát sinh được so sánh, không cộng lặp số dư chuyển kỳ.

Quỹ luôn thuộc TOÀN NHÓM (`fundScope=WHOLE_GROUP`), kể cả lọc một CTĐT thành viên. Lọc CTĐT áp dụng cho số SV/lượt và tiền cấp trong `counts`; `funds.grantedAmount/remaining` vẫn theo quyết định toàn nhóm. UI ghi rõ phạm vi này, không lấy ngân sách cả nhóm trừ riêng tiền của CTĐT rồi gọi là số dư nhóm.

## Kết quả và giới hạn

`catalogue.rounds` gồm metadata đợt, kỳ, snapshot nhóm/CTĐT và cờ tiến độ. Report trả `filters`, `progress`, `totals`, `funds`, `fundScope`, `semesters`, `rounds`, `groups`. Mỗi bucket có `counts`; `funds` có openingBalance/tuitionPaid/generatedFund/budget/grantedAmount/remaining. Đợt chưa xác nhận có counts/funds=null; tổng chính thức rỗng là0 và UI giải thích chưa có kết quả xác nhận.

Giới hạn cứng1000đợt trong catalogue và100000dòng kết quả trong một báo cáo năm; vượt giới hạn trả400 để thu hẹp kỳ/đợt, không cắt dữ liệu âm thầm. Repository projection chỉ lấy scalar HB và snapshot, đọc SV theo batch/stream tối đa200, không load học phần/điều kiện/căn cứ từng SV hoặc query nguồn live. Không mạng trong transaction; không NOLOCK, không khóa ghi/preview/chạy xét để xem thống kê.

Biểu đồ dùng SVG/React hiện có; tỷ lệ hình học chuẩn hóa từ bigint, chỉ chuyển tỷ lệ hữu hạn sang Number. Tiền/sốSV ở biểu đồ riêng; số chính xác luôn có trong tooltip và bảng. Loading/error/403/đăng xuất phải xóa số liệu cũ, abort/race không ghi đè bộ lọc mới. Biểu đồ có legend/nhãn, bàn phím/hover và bảng đối chiếu, không chỉ dựa màu.

Nút **Xóa bộ lọc** nằm cùng luồng hàng với các bộ lọc, sát ô cuối với gap12px, không đẩy về mép phải; ô Khóa và nút cùng rộng144px, tự xuống hàng khi thiếu chỗ. Nút dùng sắc đỏ nhạt hiện có của Học bổng (`secondary`, `danger` tone); giữ năm học bắt buộc đang chọn, đưa học kỳ/đợt/Khóa/Khoa/nhóm/CTĐT về Tất cả và trang bảng về1. Xóa số liệu cũ rồi đọc lại máy chủ; không dùng số liệu cache để giả kết quả sau reset.

[OpenAPI/schema](hoc-bong-statistics.openapi.json).

## Xuất Excel bảng chi tiết

`GET /chi-tiet.xlsx` dùng cùng bộ lọc của báo cáo, cùng quyền `hocbong.kkht.round.read` và alias nêu trên.
Accept: `application/vnd.openxmlformats-officedocument.spreadsheetml.sheet`; phản hồi attachment,
no-store/nosniff. Tên tệp `ThongKe_KKHT_2025-2026.xlsx` theo năm đang chọn.

Optional `sort` là một trong recipients/awards/amount/openingBalance/tuitionPaid/generatedFund/budget/grantedAmount/remaining;
phải kèm `direction=asc|desc` và ngược lại. Không chọn sort thì giữ thứ tự báo cáo; bằng nhau giữ thứ tự ổn định.
Xuất toàn bộ dòng, không có page/size. Sheet Chi tiết nhóm giữ các cột của bảng và thêm năm học;
sheet Phạm vi thống kê nêu bộ lọc, sắp xếp, đơn vị và ý nghĩa quỹ/tiền cấp. Không cộng quỹ qua các kỳ.
Số âm và thập phân giữ nguyên; quá 15 chữ số có nghĩa lưu dạng text để tránh Excel tự làm tròn.
Nhãn luôn là ô chuỗi, không thực thi công thức từ dữ liệu.

Đọc lại báo cáo hiện hành nhất quán trong read-only TX thống kê có sẵn; tạo workbook ngoài TX,
kiểm tra lại quyền trước trả tệp. Không ghi lịch sử bản xuất, không tạo bảng/migration. UI hủy/bỏ bản tải cũ
khi đổi bộ lọc, sắp xếp, quyền hoặc phiên đăng nhập. Thay đổi dữ liệu máy chủ kể từ lần xem trước có thể
xuất hiện trong lần xuất mới; không giả đây là snapshot bất biến riêng.

## Phân trang bảng chi tiết

Dùng GET `/api/ctsv/hoc-bong/quan-ly/kkht/thong-ke/trang` hoặc `/api/ctsv/hoc-bong/kkht/thong-ke/trang` với quyền xem thống kê hiện có. Giữ bộ lọc báo cáo và cặp `sort`, `direction` như khi xuất Excel. `page` bắt đầu từ 0, tối đa 50.000, mỗi trang 20 dòng.

- Lần đầu bỏ qua `revision`. Đọc tổng hợp từ `report`, biểu đồ so sánh từ `ranking`, bảng từ `items` và tổng số dòng từ `total`. `report.groups` rỗng.
- Khi lật trang hoặc đổi sắp xếp, gửi lại `revision` gồm 43 ký tự URL-safe cùng bộ lọc. Khi đó `report` là null và `ranking` rỗng. Dùng lại số liệu tổng hợp đã nhận.
- Khi đổi bộ lọc hoặc gặp HTTP 409 `VERSION_CONFLICT`, bỏ dữ liệu tổng hợp cũ và đọc lại từ trang 0 không kèm `revision`. Mã này kiểm tra bộ lọc và nguồn báo cáo, không giữ giao dịch mở xuyên suốt các lần gọi.

API đọc toàn bộ và xuất Excel tiếp tục hoạt động độc lập với trang đang xem.
