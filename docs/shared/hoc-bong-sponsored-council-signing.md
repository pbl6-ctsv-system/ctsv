# Hội đồng và ký học bổng Tài trợ

Bộ lọc danh sách hiện hành: [năm học, trạng thái ký và tìm kiếm](hoc-bong-list-filters.md). Tham số tùy chọn, giữ media/DTO và quyền hiện hành.

## Quy trình theo từng học bổng — cập nhật owner26/12/2026

Hồ sơ và xét duyệt giữ danh sách tổng hợp. Chọn một học bổng rồi **Mở quy trình học bổng** để vào trang riêng, có tên/năm học, tiến độ từ backend và sáu bước: Hồ sơ và sơ duyệt → Danh sách trình Hội đồng → Kết quả Hội đồng → Ký biên bản → Danh sách nhận học bổng → Công bố. URL có `hocBongId` và `buoc`; mở lại/Back giữ ngữ cảnh. Chi tiết hồ sơ vẫn dùng modal ngắn. Chặn rời bước khi đang sửa, xác nhận, tải PDF hoặc đối chiếu thao tác chưa rõ; giữ CAS/intent/replay.

**Hai bản Excel riêng:** GET `/{noticeId}/excel-truoc-hoi-dong` (cùng API Hội đồng) xuất toàn bộ danh sách dự kiến đã chốt, gồm Không trúng tuyển/Chờ Hội đồng, `If-Match` bắt buộc. Tiền ở cột “Giá trị HB theo thông báo” là giá trị nền, không phải quyết định cấp. Không yêu cầu ký/xác nhận cuối, không ghi DB/lịch sử xuất. Sau họp, kết quả cuối có cột dự kiến để đối chiếu, Cấp/Không cấp/lý do, lưu phiên bất biến rồi xác nhận. GET `/excel` cũ vẫn chỉ CAP kết quả cuối sau biên bản đủ ký. Không dùng file xuất trước họp làm kết quả chính thức.

Trang bước4/5 nhúng UI ký chung theo đúng ID phiên Hội đồng đã xác nhận, giữ biên bản CV→PHT và danh sách PP→PHT. Hai menu **Ký biên bản HBTT** (`tai-tro-ky-bien-ban`) và **Ký danh sách HBTT** (`tai-tro-ky-danh-sach`) phục vụ hàng đợi theo vai trò, cùng quyền `hocbong.taitro.signing.sign`. URL `tai-tro-ky` cũ vẫn mở được nhưng không thêm menu thứ ba. Bước Công bố đã nối T11.15/16: đủ chữ ký thì CV công bố và hệ thống ghi sổ nguyên tử; SV xem kết quả của mình và PDF, có báo cáo theo năm/học bổng. [Contract công bố](hoc-bong-sponsored-publication.md). Phần tách giao diện giữ nguyên quyền ký. Công bố T11.15/16 dùng V140 và quyền công bố riêng; không thêm bảng hoặc sửa V1–139.


T11.13/14 dùng bảng Hội đồng và tài liệu chung của Học bổng cùng ledger ký Shared. Không tạo hồ sơ Phó phòng xác nhận kết quả theo KKHT.

CV chốt danh sách trước họp: tất cả hồ sơ còn DA_NOP phải có sơ duyệt, đối chiếu và dự kiến đúng lần nộp mới nhất. Thao tác khóa rút dùng cùng fence với nộp/rút/bổ sung; hồ sơ đã rút bị loại. Lưu kết quả đầy đủ tạo phiên bất biến; tiền CAP bằng giá trị thông báo đã đóng băng, KHONG_CAP bằng0. Thay dự kiến hoặc quyết định cho hồ sơ chờ Hội đồng phải có lý do. Xác nhận phiên mới nhất trước tải biên bản.

Biên bản ký CV→PHT, danh sách nhận học bổng ký PP→PHT. Chỉ tải danh sách khi biên bản đủ hai chữ ký. Trial CA CV/PHT=officer.e@dut.udn.vn, PP=staff.c@dut.udn.vn; email không cấp quyền CTSV. Mỗi vai trò tự chọn vùng, đồng ý ký; output bước trước là input bước sau. Tái sử dụng CA, storage private, ManagedSigning, worker/receipt/lease/recovery và [giao diện ký chung](shared-signing-ui-guide.md).

Quyền mới: hocbong.taitro.decision.manage cho CV; hocbong.taitro.signing.sign cho CV/PP/PHT. Không tự cấp grant người dùng; quản trị cấp theo catalogue. Upload cần thêm ctsv.files.uploadDocument. Không dùng quyền ký KKHT để ký TT.

API Hội đồng: /api/ctsv/hoc-bong/quan-ly/tai-tro/hoi-dong, media application/vnd.ctsv.hocbong.sponsored-council-1+json. GET /{noticeId} xem nguồn/phiên/lịch sử; POST /{noticeId}/chot-danh-sach, /luu, /xac-nhan dùng Idempotency-Key+If-Match; GET /lenh/{key} phục hồi; GET /{noticeId}/excel xuất danh sách CAP đã xác nhận, không ghi lịch sử bản xuất.

API ký: /api/ctsv/hoc-bong/quan-ly/tai-tro/ky-bien-ban và /ky-danh-sach; media application/vnd.ctsv.hocbong.sponsored-minutes-signing-1+json / sponsored-awards-signing-1+json. Dossier ID là ID phiên Hội đồng, không phải ID hồ sơ kiểm tra KKHT. Reuse shape/read/prepare/sign/recover/lookup/PDF của signing-1; đúng2bước. POST /{id}/tai-pdf nhận multipart qua Shared files, POST /{id}/gan-tep phục hồi upload đã lưu. Intent được ghi trước network, rebind exact file/hash/ETag, không tự gửi lại khi unknown.

V138 chỉ mở rộng bảng/cột/constraint/index/guards, giữ nguyên V1–137 và dữ liệu KKHT/MGHP/SHCN. Công bố/ghi khoản cấp chính thức đã nối tại T11.15/16 với V140; vẫn không ghi sổ ở bước Hội đồng hay ký.

[OpenAPI 1.1.0](hoc-bong-sponsored-council-signing.openapi.json) mô tả25path. Pending lưu Hội đồng giữ exact decisions cho replay sau khi mở lại; pending ký/upload chỉ metadata. Công bố/ghi sổ chính thức dùng contract sponsored-publication-1 riêng; không thay API ký.


### Bổ sung điều hướng và xem hồ sơ 26/12/2026

Nút **Mở quy trình học bổng →** nằm cạnh bộ lọc học bổng. Khi quay lại từ menu, trang phục hồi học bổng/bước đã chọn trong sessionStorage theo account và session generation của AuthClient; URL rõ ràng được ưu tiên. **Về danh sách hồ sơ** xóa lựa chọn này; lỗi 401/403/404 đọc nguồn hoặc 401/403 khi ghi/lookup xóa context không còn truy cập được. Đây là tùy chọn điều hướng, không phải trạng thái nghiệp vụ. Kho lưu trình duyệt bị chặn không ngăn mở quy trình.

Modal hồ sơ nhóm thông tin nhận diện, câu trả lời đã nộp và minh chứng theo từng trường; phần đọc dùng nội dung văn bản thay ô nhập bị khóa. Tiến độ, việc cần làm tiếp và lịch sử giữ tách biệt; bản snapshot vẫn đọc đúng phiên đã nộp. Các nút xử lý giữ quyền, CAS và phục hồi hiện hành. Không sửa Shared/MGHP/SHCN; thứ tự ký không đổi.
