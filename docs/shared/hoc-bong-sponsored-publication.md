# Công bố và kết quả HB Tài trợ — T11.15/T11.16

Bộ lọc danh sách hiện hành: [năm học, trạng thái ký và tìm kiếm](hoc-bong-list-filters.md). Tham số tùy chọn, giữ media/DTO và quyền hiện hành.

Contract `sponsored-publication-1`. Chuyên viên công bố phiên Hội đồng mới nhất đã xác nhận, sau biên bản CV→PHT và danh sách PP→PHT đều đủ ký. PDF công bố là đúng output đã kiểm toàn vẹn của bước PHT ký danh sách. Không tạo PDF, không xác nhận chuyển khoản, không nhập tiền riêng.

Giao dịch công bố dùng notice fence chung với nộp/rút/chốt/ký, command fence theo actor/key và ledger fence Exclusive theo MSSV/năm (thứ tự ổn định). Kiểm quyền/creator/ETag và exact request/phiên/output. Một thông báo chỉ công bố một lần. Chép tiền phải bằng GiaTriHB đã đóng băng trong căn cứ lần nộp của quyết định; chỉ CAP, không DA_RUT. Ghi `hb_cong_bo`, sổ `hbtt_hoc_bong_da_nhan` và audit/receipt cùng transaction. `HBTT_MODULE`/application ID là khóa nguồn sổ đang dùng; không ghi trùng khi replay. Thông báo, tiền, năm và kết quả lịch sử không đổi theo cấu hình về sau.

V140 mở rộng `hb_cong_bo` với FK/XOR TT, snapshot tên/năm và hash command, giữ bảo vệ KKHT và publication bất biến; đăng ký `hocbong.taitro.result.publish` cho CV (catalog/cap/default, không sửa grant tài khoản). Không bảng mới. Quyền đọc hồ sơ/báo cáo dùng record.manage; sinh viên dùng self.read và chỉ kết quả của mình. Quyền ký hiện tại không đổi.

Media `application/vnd.ctsv.hocbong.sponsored-publication-1+json`, no-store; ID và tiền nguyên VND là chuỗi. Management base `/api/ctsv/hoc-bong/quan-ly/tai-tro/cong-bo`:

| API | Mục đích |
|---|---|
| GET `/{noticeId}` | Tiến độ ký, quyền công bố, ETag và bản công bố nếu có |
| POST `/{noticeId}` | Body `{}`, Idempotency-Key UUID + If-Match, công bố/ghi sổ nguyên tử |
| GET `/lenh/{key}` | Đối chiếu receipt của chính actor, không gửi lại lệnh |
| GET `/bao-cao` | Phân trang/lọc academicYear, noticeId; số suất/tiền theo các công bố và sổ chính thức |
| GET `/da-cong-bo/{id}/noi-dung` | PDF đã công bố, Accept application/pdf |

Self base `/api/ctsv/hoc-bong/ca-nhan/tai-tro/ket-qua`: GET phân trang own-result gồm CAP/KHONG_CAP, số tiền và tổng HBTT cùng năm hiện tại; GET `/{id}/noi-dung` chỉ khi chính SV có kết quả thuộc công bố. Không lộ dự kiến, lý do/note nội bộ hoặc hồ sơ người khác. PDF qua Shared files ngoài transaction và tái kiểm quyền/binding/hash trước trả bytes.

UI công bố tại bước6 của quy trình học bổng; có xem PDF qua viewer chung trong modal, xác nhận và phục hồi command. SV xem tab Kết quả đã công bố trong HB Tài trợ. Báo cáo theo thông báo/năm dùng sổ, giữ riêng với kết quả KKHT. Các thao tác inbox/delivery T07.4/T07.5 vẫn riêng, không giả đã gửi email.

Trạng thái: đã triển khai và kiểm kỹ thuật trên TEST 26/12/2026; chưa migrate hoặc UAT DEV. [OpenAPI 1.0.0](hoc-bong-sponsored-publication.openapi.json) gồm6paths/7operations, các payload chính đóng schema.

Kiểm mới:33Java/API/unit (MockMvc và port/repository doubles),6SQL TEST (JPA/JDBC/transaction/trigger thật, synthetic signing protocol; thêm1lượt kiểm contextual role sau ẩn thông báo),26Node,69browser fixture (10publication+33workflow+26student), TS/Vite build đạt. SQL upgrade139→140 sau backup/VERIFYONLY và validate140/Hibernate, fingerprint62bảng/history giữ nguyên; fixtures rollback. FreshV1→140, HTTP/JWT/UAT DEV và CA/Cloudinary/PDF ký thật chưa kiểm trong task này. Không lấy protocol fixture làm chứng minh chữ ký thật.

Consumer KKHT được giữ tách nguồn: total list chỉ đếm kiem_tra_id không NULL; key TT dùng lại ở KKHT trả KEY_REUSED thay vì lỗi unbox; command fence dùng namespace actor/key chung của engine. Statistics KKHT đã lọc theo review ID. Contextual role school-wide vẫn chỉ theo công bố KKHT; thông báo TT đang hiển thị hoặc hồ sơ của chính SV mới mở nhánh TT. Ẩn thông báo không làm mất kết quả của người đã nộp.

DEV owner tự migrate V140, build backend/frontend và restart. Quản trị cấp quyền hocbong.taitro.result.publish cho CV phụ trách; migration chỉ đăng ký catalog/cap/default, không thay selected grants của tài khoản. Không cần thêm quyền ký hoặc bảng công bố riêng. Kết quả và khoản cấp đã công bố bất biến; chưa có thao tác sửa/hủy công bố hoặc xác nhận chuyển khoản.
