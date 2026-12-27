[Bổ sung đối chiếu điểm, điều kiện và xem PDF](hoc-bong-sponsored-application-context.md) — API đọc; không đổi bản nộp bất biến.

# HB Tài trợ — sơ duyệt và đối chiếu bản gốc (review-1)

Bộ lọc danh sách hiện hành: [năm học, trạng thái ký và tìm kiếm](hoc-bong-list-filters.md). Tham số tùy chọn, giữ media/DTO và quyền hiện hành.

T11.9–T11.12, mở rộng **Tài trợ → Hồ sơ và xét duyệt**. Tái sử dụng Auth/Foundation,
application/supplement và Shared UI; không tạo menu hoặc kho tệp riêng.
[OpenAPI/schema](hoc-bong-sponsored-review.openapi.json).

Media bắt buộc: `application/vnd.ctsv.hocbong.sponsored-review-1+json`.
Bigint và tiền nguyên VND là chuỗi; số lần nộp/phiên là số nguyên dương; timestamp ISO8601 có offset,
chuẩn hóa UTC precision100ns. Mọi JSON response no-store/Vary Accept, lỗi ProblemDetail chuẩn Học bổng.

| Method | Path tương đối dưới `/api/ctsv/hoc-bong` | Quyền |
| --- | --- | --- |
| GET | `/quan-ly/tai-tro/so-duyet?q=&noticeId=…&stage=CHUA_SO_DUYET&page=0&size=20` | `hocbong.taitro.record.manage` |
| GET | `/quan-ly/tai-tro/so-duyet/{id}` | record.manage |
| GET | `/quan-ly/tai-tro/so-duyet/{id}/tong-nam` | record.manage |
| GET | `/quan-ly/tai-tro/so-duyet/so-da-nhan?q=&academicYear=2026-2027&page=0&size=20` | record.manage |
| GET | `/quan-ly/tai-tro/so-duyet/lenh/{key}` | record.manage + đúng actor |
| POST | `/quan-ly/tai-tro/so-duyet/{id}/du-ho-so` | record.manage |
| POST | `/quan-ly/tai-tro/so-duyet/{id}/hen-doi-chieu` | record.manage |
| POST | `/quan-ly/tai-tro/so-duyet/{id}/doi-chieu/{appointmentId}` | record.manage |
| POST | `/quan-ly/tai-tro/so-duyet/{id}/ket-qua-du-kien` | record.manage |
| GET | `/ca-nhan/tai-tro/so-duyet/{id}` | `hocbong.taitro.self.read` + own |

Danh sách dùng cùng q/noticeId, thứ tự và quy tắc phân trang của
[supplements-1](hoc-bong-sponsored-supplements.md); thêm mỗi item `review:{applicationId,submissionNumber,stage}`.
Size1..50, q≤200, rỗng/bỏ q là tất cả; bỏ noticeId khi chọn tất cả. Progress được đọc theo lô của trang,
không đọc toàn bộ hồ sơ để lọc trong trình duyệt. Page thêm `stageCounts:{ALL,...8 stage}`: toàn bộ
hồ sơ khớp q/noticeId, không áp stage hiện tại hoặc phân trang. ALL bằng tổng tám bucket, kể cả0.
Badge đọc cùng response danh sách; đổi filter/ghi tiến độ/đóng modal đọc lại, không lấy số dòng trang làm tổng. Danh mục học bổng tiếp tục dùng API supplements-1.

`stage` tùy chọn, nhận đúng một trong tám mã tiến độ dưới đây; bỏ tham số để xem tất cả.
Giá trị rỗng/lạ hoặc tham số trùng trả400. Stage AND noticeId AND q được áp dụng tại DB trước
phân trang; `totalElements` đếm cùng điều kiện. Không thêm quyền cho bộ lọc stage; Page mở rộng stageCounts và V137 dành riêng cho sổ T11.11.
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

**T11.11/T11.12:** sổ `hbtt_hoc_bong_da_nhan` khởi tạo rỗng một lần; không nhập bù hoặc reset
theo thông báo. `duplicateCheckAvailable=true` là khả năng đọc sổ, không có nghĩa phiên cũ đã được xét lại.
Candidate mới có `receivedYearTotal` thật (kể cả `"0"`), `ledgerStatus=ASSESSED`, thêm `ledgerScope` và
`ledgerBasis`. Hai trường mới có thể thiếu/null khi đọc receipt cũ. Phiên cũ giữ totalNULL/NOT_ASSESSED,
không backfill hay lấy tổng hiện tại thay căn cứ đã lưu.

Tổng chỉ gồm khoản TT đã xác nhận, cùng **ma_sv chuẩn và năm học của lần nộp**, recorded/confirmed trước
cutoff; cộng các delta điều chỉnh. Loại khoản gốc sourceHBTT_MODULE/key=rootId của hồ sơ đang xét và
mọi điều chỉnh của nó. Không cộng KKHT, năm khác, khoản dự kiến hoặc GiaTriHB đang xét.
Tiền signed decimal19 ở từng dòng, tổng BigDecimal chính xác và kiểm max19 trước lưu/trả; vượt kiểu
trả409 LEDGER_AMOUNT_OVERFLOW, căn cứ sai/nhóm âm409 LEDGER_INTEGRITY_FAILED, không làm tròn/clamp.

Khi đề xuất TRUNG_TUYEN và total>=ngưỡng đã chụp từ thông báo, backend bật `waitingCouncil=true`.
Giữ outcome/note người nhập; UI ưu tiên nhãn **Chờ Hội đồng xem xét**, không tự từ chối hoặc ghi khoản cấp.
CHO_HOI_DONG thủ công vẫn cần lý do; KHONG_TRUNG_TUYEN không tự bật nhãn chỉ vì tổng đạt ngưỡng.
Các nhãn thuộc sơ duyệt, không tự ghi sổ hoặc công bố. Hội đồng/ký/công bố thực hiện ở các bước sau (T11.13–16).

`ledgerScope` gồm studentCode/academicYear/capturedAt/source/operatingHistory/excludedApplicationId/status.
`ledgerBasis` gồm schemaVersion1/statusASSESSED/studentCode/academicYear/asOf/total/entries.
Mỗi entry giữ ID, thông báo/tên, tiền signed, ngày nghiệp vụ, source/key, actor/time xác nhận, time ghi sổ,
parent/reason điều chỉnh và file căn cứ nullable. Các JSON này append cùng phiên dự kiến và receipt,
không đổi khi khoản mới được ghi vào sổ hoặc cấu hình thông báo đổi về sau.

GET `/{id}/tong-nam` không nhận query/student/year tùy ý. Lấy root và latest submission trong cùng callerTX,
trả `{applicationId,etag,submissionNumber,studentCode,academicYear,asOf,total,threshold,reachesThreshold,entries}`
và strong ETag/no-store. CV mới được đọc; SV không nhận tổng, khoản, ghi chú hoặc dự kiến nội bộ.
UI kiểm ETag/submission với hồ sơ đang mở, hủy read cũ/mất phiên, chặn lưu khi chưa đọc được căn cứ
và cung cấp retry/đối chiếu. Tổng hiện tại khác bản chụp thì cảnh báo và cho tạo phiên mới; giữ phiên cũ.

Sinh viên chỉ nhận `{applicationId,submissionNumber,stage,appointments:[{id,submissionNumber,scheduledAt,location,completed}]}`.
Không trả ghi chú sơ duyệt/đối chiếu nội bộ, danh sách dự kiến, tiền, người thao tác hoặc căn cứ.
Lịch hẹn hiện trong hồ sơ của mình; email/inbox/push/dedup chưa thuộc slice này (T07.4/T07.5).

V136 thêm `hbtt_doi_chieu_ban_goc`, `hbtt_ket_qua_du_kien`, metadata đủ hồ sơ nullable trên `hbtt_ho_so`;
không thay dữ liệu lần nộp cũ. Dùng revision/rowversion và audit `hb_nhat_ky` có sẵn, thêm filtered unique
actor/key cho receipt review, không tạo bảng receipt mới/quyền mới. Khóa command → notice → root → review rows;
business/revision/audit/receipt cùng caller transaction; lỗi audit rollback. Không gọi mạng hoặc kho tệp trong TX.
Các guard DB giữ lịch hẹn, kết quả/receipt bất biến và kiểm căn cứ hiện hành; không sửa V1–V135.


V137 thêm đúng một Entity/bảng sổ TT; unique(source,key), immutable, adjustment chỉ tham chiếu khoản gốc
cùng SV/năm/thông báo, không tạo vòng. Trigger kiểm số dư không âm ở mọi prefix theo recordedAt/id;
tín dụng tương lai không bù một khoản ghi giảm trước đó. Một trạng thái DA_XAC_NHAN thể hiện khoản
đã được công bố/xác nhận theo nghiệp vụ, không thêm bước xác nhận chuyển tiền.

Ledger reader giữ shared applock `ctsv:hb:tt:ledger:<ma_sv>:<nam_hoc>` trước lấy cutoff, rồi HOLDLOCK
keyrange. Thứ tự propose command→notice→root→ledger→review/audit, không mạng trong TX.
Writer công bố T11.15 phải lấy exclusive cùng key (sorted roots/keys) và ghi khoản gốc cùng transaction
công bố theo GiaTriHB đã chốt; ghi_nhan_luc là thời gian server, ngày nghiệp vụ riêng. Task này không
public write/import/confirm-bank endpoint. Chưa có hb_hoc_bong hoặc publicationTT nên không tạo FK giả
đến bảng/quan hệ tương lai; T11.15 nối FK/provenance công bố sau khi mở rộng publication XOR TT.

Rollout backend/frontend đồng bộ: UI mới yêu cầu counts và hiểu snapshot ASSESSED; V137 cần triển khai
trước backend mới. V1–V136 giữ checksum; dữ liệu/receipt cũ không sửa. TEST execution và DEV rollout
được ghi riêng trong bàn giao, tài liệu contract không tự chứng minh đã migrate DEV.


**Tài trợ → Sổ học bổng đã nhận** giữ menu tra cứu đã chốt. GET `/so-da-nhan` chỉ đọc, không có POST/
PUT/DELETE. Query q≤200 (MSSV/tên khoản, literal), academicYear tùy chọn hai năm liên tiếp, page≥0,
size1..50. Lọc cùng predicate cho count và trang, sort recordedAt DESC/id DESC, chỉ đã xác nhận/ghi
nhận trước asOf. Page `{items:[{studentCode,academicYear,entry}],page,size,totalElements,asOf}`;
entry cùng LedgerEntry ở snapshot. Một trang có thể chỉ chứa delta, parent ở trang khác nên không
cộng tiền trên trang thành tổng năm. Tổng xét vẫn dùng reader theo hồ sơ với fence/cutoff riêng.
UI có tìm kiếm/năm học/phân trang/reset đỏ nhạt/empty/error/retry/quyền/mobile; không thao tác xác nhận
chuyển tiền hoặc nhập bù sổ. Quyền record.manage có sẵn, không thêm migration cho menu/API tra cứu.


T11.15/16 đã nối writer công bố V140: [contract](hoc-bong-sponsored-publication.md). Writer lấy Exclusive theo MSSV/năm, append khoản CAP và audit cùng publication trong một TX; reader ở đây vẫn chỉ đọc sổ/căn cứ, không ghi khoản dự kiến. Provenance qua FK công bố→thông báo/phiên HĐ và khóa nguồn application ID của khoản cấp, không thêm bảng hoặc FK ledger→publication. SV xem kết quả chính thức ở tab Kết quả đã công bố; stage sơ duyệt không thay trạng thái intake.
