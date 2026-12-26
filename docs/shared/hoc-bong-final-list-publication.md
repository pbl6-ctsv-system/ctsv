# KKHT: PDF danh sách, ký và công bố — owner24/12/2026

Bộ lọc danh sách hiện hành: [năm học, trạng thái ký và tìm kiếm](hoc-bong-list-filters.md). Tham số tùy chọn, giữ media/DTO và quyền hiện hành.

Trạng thái: source triển khai tại CTSV/hocbong/feature; kết quả TEST và giới hạn được bàn giao riêng, không suy CA/Cloudinary/DEV thật từ source. Excel cuối T09.1b giữ nguyên, hệ thống không sinh PDF. CV tự chuẩn bị PDF danh sách toàn hồ sơ, tải lên sau khi biên bản đúng hồ sơ đã đủ CV→PP→PHT ký/lưu thành công. Danh sách PP→PHT; CV không ký danh sách. Công bố do CV, chỉ sau đủ ký cả hai tài liệu của đúng confirmed Council.

## Tái sử dụng và bất biến

Dùng hb_tai_lieu_nghiep_vu loại DANH_SACH_KET_QUA và phiên văn bản chung, ghim phien_ket_qua_id; một danh sách toàn hồ sơ, có thể thay PDF nháp trước chuẩn bị ký, giữ phiên cũ. Chuẩn bị ký khóa phiên hiện hành. Không bảng ký riêng; adapter ctsv-hocbong-awards-v1 dùng yeu_cau_ky/buoc_ky/lan_goi_dich_vu_ky/bien_nhan_ky/tep_ket_qua_ky, worker CA và ManagedFiles hiện hành. Chứng thư TEST PP=C, PHT=E; vai trò CTSV quyết định quyền, không email.

Upload/CA/storage ngoài transaction; metadata, đối chiếu quyền/ETag/hash, bind/freeze/audit trong transaction ngắn, kiểm lại sau network. Intent upload/sign ghi bền trước POST; replay giữ actor/key/body/ETag. Backend ghim intent upload actor/key/review/ETag gốc trong hb_nhat_ky hiện có trước network, dưới commandFence; bind/recovery kiểm lại để không chuyển tệp upload dở sang hồ sơ khác. Unknown không tự ký lại. Ghi công bố nguyên tử, append-only/idempotent; tham chiếu exact review và request/output danh sách, kiểm biên bản đủ ký của review, không chép lại kết quả/tiền hoặc cộng lại quỹ. V129 chỉ thêm hb_cong_bo; các bảng ký/tài liệu/tệp/lịch sử dùng lại.

## API đã triển khai trong source

Hai prefix hiện hành public/management Học bổng; JSON media application/vnd.ctsv.hocbong.awards-signing-1+json. ID string, ETag opaque, không parse thành số. JSON whitelist; read trước parse nội dung sau xác thực như các API HB.

- GET /kkht/ky-danh-sach?page&size: hồ sơ đã xác nhận thuộc quyền CV/PP/PHT. GET /{reviewId}: trạng thái ký tương tự minutes-signing-1, original/input nullable khi chưa có PDF; canPrepare chỉ CV khi đã có PDF, canSign theo PP/PHT, thêm capability tải/công bố ở GET /{reviewId}/hoan-tat.
- POST /{reviewId}/tai-len: multipart PDF qua ManagedFiles hiện hành, Idempotency-Key + If-Match; chặn trước xử lý file khi biên bản chưa đủ ký, kiểm lại sau upload. Lookup operation upload qua endpoint files hiện hành; replay cùng nội dung, không upload lại khi kết quả chưa rõ.
- POST /{reviewId}/gan-tep-da-tai: empty JSON, cùng key/If-Match gốc; phục hồi bước gắn từ operation upload đã lưu và intent đúng hồ sơ. Không gửi lại bytes. File chưa ready:409; key không có intent hoặc khác review/ETag:409. Các POST chỉ kiểm query-string, không dùng GET empty-body guard trên multipart/JSON.
- POST /{reviewId}/chuan-bi, /buoc/{1|2}, /phuc-hoi; GET /lenh/{key}, /{reviewId}/tep/{fileId}/noi-dung: cùng semantics ký hiện hành. Body ký geometry + confirmReviewed=true, exact If-Match/Idempotency-Key; PP rồi PHT dùng output bước trước.
- GET /{reviewId}/hoan-tat: minutesCompleted, canUpload, canPublish, published và thông tin công bố; không cấp quyền từ capability frontend.
- POST /{reviewId}/cong-bo: empty JSON, Idempotency-Key + If-Match; quyền hocbong.kkht.result.publish/CV của hồ sơ, đủ output xác minh PP/PHT và biên bản exact. Chưa đủ/sai phiên:409, stale:412, khác actor:403/404, trùng key khác ngữ cảnh:409. Replay không đổi thời điểm/actor/refs hoặc lặp audit. Công bố tạo mốc hiển thị và PDF đã ký, không tự sửa kết quả/hiệu lực/quỹ.
- GET /kkht/ket-qua-cong-bo, /{publicationId}, /{publicationId}/noi-dung: CV qua /api/ctsv/hoc-bong/quan-ly; SV qua /api/ctsv/hoc-bong/ca-nhan. Cả hai qua Foundation entry filter; personal caller yêu cầu verified student identity, không nới staff-only caller của các API quản lý. Quyền hocbong.kkht.result.read; chỉ metadata đã công bố và exact PDF danh sách đủ ký, phân trang, không mở dữ liệu ký/biên bản chưa công bố cho SV. Frontend dùng đường personal cho CA_NHAN, giữ management cho CV.

[OpenAPI/schema](hoc-bong-final-list-publication.openapi.json) ghi endpoint canonical, media, body và DTO. PDF gốc/input nullable khi danh sách chưa được tải. Migration đăng ký publish/read ở catalog, ceiling/template CV và read cho SV; không tự thêm lựa chọn quyền trực tiếp vào tài khoản hiện có.

## Phạm vi kiểm

Unit/API: gate trước upload, CV không ký danh sách, sai PP/PHT/phiên/thứ tự, ETag/CAS, durable replay/unknown, quyền công bố/đọc. SQL Server TEST: schema/trigger, reuse ledger, rollback, công bố một lần, bảo toàn kết quả/quỹ/lịch sử/tài liệu module khác. Browser: upload, PP/PHT, pending và công bố/đọc chỉ khi đủ điều kiện, Shared UI thực với API/PDF synthetic. CA/Cloudinary thật và migrate DEV không được chạy trong task.
