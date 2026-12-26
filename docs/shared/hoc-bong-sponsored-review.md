# HB Tài trợ — sơ duyệt và đối chiếu bản gốc (review-1)

T11.9/T11.10, mở rộng **Tài trợ → Hồ sơ và xét duyệt**. Tái sử dụng Auth/Foundation,
application/supplement và Shared UI; không tạo menu hoặc kho tệp riêng.
[OpenAPI/schema](hoc-bong-sponsored-review.openapi.json).

Media bắt buộc: `application/vnd.ctsv.hocbong.sponsored-review-1+json`.
Bigint và tiền nguyên VND là chuỗi; số lần nộp/phiên là số nguyên dương; timestamp ISO8601 có offset,
chuẩn hóa UTC precision100ns. Mọi JSON response no-store/Vary Accept, lỗi ProblemDetail chuẩn Học bổng.

| Method | Path tương đối dưới `/api/ctsv/hoc-bong` | Quyền |
| --- | --- | --- |
| GET | `/quan-ly/tai-tro/so-duyet?q=&noticeId=…&stage=CHUA_SO_DUYET&page=0&size=20` | `hocbong.taitro.record.manage` |
| GET | `/quan-ly/tai-tro/so-duyet/{id}` | record.manage |
| GET | `/quan-ly/tai-tro/so-duyet/lenh/{key}` | record.manage + đúng actor |
| POST | `/quan-ly/tai-tro/so-duyet/{id}/du-ho-so` | record.manage |
| POST | `/quan-ly/tai-tro/so-duyet/{id}/hen-doi-chieu` | record.manage |
| POST | `/quan-ly/tai-tro/so-duyet/{id}/doi-chieu/{appointmentId}` | record.manage |
| POST | `/quan-ly/tai-tro/so-duyet/{id}/ket-qua-du-kien` | record.manage |
| GET | `/ca-nhan/tai-tro/so-duyet/{id}` | `hocbong.taitro.self.read` + own |

Danh sách dùng cùng q/noticeId, thứ tự và quy tắc phân trang của
[supplements-1](hoc-bong-sponsored-supplements.md); thêm mỗi item `review:{applicationId,submissionNumber,stage}`.
Size1..50, q≤200, rỗng/bỏ q là tất cả; bỏ noticeId khi chọn tất cả. Progress được đọc theo lô của trang,
không đọc toàn bộ hồ sơ để lọc trong trình duyệt. Danh mục học bổng tiếp tục dùng API supplements-1.

`stage` tùy chọn, nhận đúng một trong tám mã tiến độ dưới đây; bỏ tham số để xem tất cả.
Giá trị rỗng/lạ hoặc tham số trùng trả400. Stage AND noticeId AND q được áp dụng tại DB trước
phân trang; `totalElements` đếm cùng điều kiện. Không thay response Page hoặc thêm quyền/migration.
Một hồ sơ thuộc đúng một tiến độ hiện hành. Ưu tiên đã rút → còn yêu cầu chờ bổ sung → có lần nộp mới
chưa sơ duyệt → chưa sơ duyệt ban đầu → các bước đủ hồ sơ/hẹn/đối chiếu/dự kiến.
Lần bổ sung thứ2 trở đi thuộc CAN_SO_DUYET_LAI kể cả chưa từng xác nhận đủ hồ sơ lần1.
Khi xác nhận đủ hồ sơ lần mới nhất, hồ sơ rời tab Có bổ sung mới; lịch và kết quả của lần cũ giữ nguyên.

Giao diện CV có thanh tab cuộn ngang: **Tất cả · Chờ sơ duyệt · Chờ bổ sung · Có bổ sung mới ·
Đủ hồ sơ · Đã hẹn đối chiếu · Đã đối chiếu · Có kết quả dự kiến · Đã rút**. Chọn tab/bộ lọc về trang1,
Xóa bộ lọc về Tất cả. Mở chi tiết trong modal, giữ bộ lọc khi đóng và đọc lại tiến độ sau thao tác.

Workspace quản lý: `{applicationId,etag,submissionNumber,stage,precheck,appointments,candidates,candidateCurrent,capabilities,duplicateCheckAvailable}`.
`precheck` nullable gồm submissionNumber/note/actorId/reviewedAt; appointments giảm ID,
candidates giảm version. Capabilities gồm canComplete/canSchedule/canCompare/canPropose.
Tiến độ: DA_RUT, CAN_BO_SUNG, CHUA_SO_DUYET, CAN_SO_DUYET_LAI, DU_HO_SO, DA_HEN,
DA_DOI_CHIEU, CO_KET_QUA_DU_KIEN. ETag header bằng etag trong workspace, dùng cùng rowversion
của hồ sơ với nộp/rút/bổ sung. Consumer phải đọc lại sau write/replay trước thao tác mới.

Các body đóng, không nhận actor/status/tiền tự nhập:

| Thao tác | Body |
| --- | --- |
| Đủ hồ sơ | `{submissionNumber,note?}`; note≤2000 hoặc null |
| Hẹn | `{submissionNumber,scheduledAt,location}`; lịch sau giờ server, địa điểm trim1..500 |
| Đối chiếu | `{submissionNumber,matchesOriginal,note?}`; boolean, không khớp bắt buộc lý do |
| Dự kiến | `{submissionNumber,comparisonId,outcome,note?}`; outcome TRUNG_TUYEN/KHONG_TRUNG_TUYEN/CHO_HOI_DONG; hai loại sau bắt buộc lý do |

POST bắt buộc strong If-Match và Idempotency-Key UUIDv4. Thành công201, replay200, body workspace,
ETag/Idempotency-Replayed. Receipt `{operation,targetId,view}`; operation complete/schedule/compare/propose.
Key/hash giữ cả root, thao tác, body và ETag; cùng key trả nguyên biên nhận trước kiểm vòng đời/CAS,
khác nội dung409 KEY_REUSED. Lookup actor-scoped và kiểm quyền hiện tại. Mất response không sinh key mới.
Query lạ/trùng, body lạ/duplicate JSON/ID sai/Accept sai trả400; thiếu auth401, thiếu quyền403,
không có/không sở hữu404, thiếu If-Match428, stale412 VERSION_CONFLICT.

Sơ duyệt là xác nhận thủ công đúng MAX(lan_nop). Khi thiếu dùng yêu cầu bổ sung có sẵn.
Mọi CHO_BO_SUNG chưa được trả lời (kể cả đã hết hạn nhưng chưa thay thế) chặn sơ duyệt/hẹn/đối chiếu/dự kiến.
Lần nộp mới làm dấu đủ hồ sơ, lịch và kết quả cũ thành lịch sử. Phải xác nhận đủ hồ sơ lần mới rồi hẹn lại.
Hẹn lại tạo dòng mới; chỉ lịch mới nhất của lần nộp hiện tại được ghi nhận; một lịch chỉ xác nhận một lần.
Có thể ghi nhận đối chiếu thực tế trước giờ hẹn. Không khớp không đề xuất Trúng tuyển.
Hồ sơ đã rút hoặc thông báo khóa rút trước Hội đồng chặn mọi write; lịch sử vẫn đọc được.

Kết quả dự kiến luôn append phiên mới, tham chiếu lượt đối chiếu của chính hồ sơ, mới nhất và đã xác nhận.
`can_cu_json` giữ submissionNumber/submissionId/formId/comparisonId. Không thêm FK lần nộp vào kết quả.
Mức tiền/ngưỡng/năm lấy từ căn cứ thông báo bất biến của lần nộp; không lấy cấu hình mới hơn.
`candidateCurrent=false` khi có lần nộp hoặc lịch hẹn mới hoặc còn yêu cầu bổ sung.

**T11.11 còn thiếu:** sổ và tổng học bổng đã nhận trong năm. Tại phiên này `receivedYearTotal=null`,
`ledgerStatus=NOT_ASSESSED`, `duplicateCheckAvailable=false`; căn cứ tổng ghi LEDGER_FEATURE_PENDING.
Không dùng số0 giả, không tự kết luận đã lọc trùng. Các nhãn Trúng/Không trúng/Chờ Hội đồng đều là dự kiến,
chưa ghi sổ, chưa chuyển Hội đồng, ký hoặc công bố (T11.13–15).

Sinh viên chỉ nhận `{applicationId,submissionNumber,stage,appointments:[{id,submissionNumber,scheduledAt,location,completed}]}`.
Không trả ghi chú sơ duyệt/đối chiếu nội bộ, danh sách dự kiến, tiền, người thao tác hoặc căn cứ.
Lịch hẹn hiện trong hồ sơ của mình; email/inbox/push/dedup chưa thuộc slice này (T07.4/T07.5).

V136 thêm `hbtt_doi_chieu_ban_goc`, `hbtt_ket_qua_du_kien`, metadata đủ hồ sơ nullable trên `hbtt_ho_so`;
không thay dữ liệu lần nộp cũ. Dùng revision/rowversion và audit `hb_nhat_ky` có sẵn, thêm filtered unique
actor/key cho receipt review, không tạo bảng receipt mới/quyền mới. Khóa command → notice → root → review rows;
business/revision/audit/receipt cùng caller transaction; lỗi audit rollback. Không gọi mạng hoặc kho tệp trong TX.
Các guard DB giữ lịch hẹn, kết quả/receipt bất biến và kiểm căn cứ hiện hành; không sửa V1–V135.
