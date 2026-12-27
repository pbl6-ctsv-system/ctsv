[Bổ sung đối chiếu điểm, điều kiện và xem PDF](hoc-bong-sponsored-application-context.md) — API đọc; không đổi bản nộp bất biến.

# HB Tài trợ — bổ sung hồ sơ (supplements-1)

T11.7/T11.8. Dùng Auth/Foundation/Shared hiện có; không thay nghiệp vụ xét hoặc thông báo chung.
Media: `application/vnd.ctsv.hocbong.sponsored-supplements-1+json`. ID bigint là chuỗi; timestamp ISO8601 có offset; dữ liệu tiền/căn cứ giữ contract applications-1. Mọi response JSON no-store/Vary Accept, lỗi ProblemDetail chuẩn Học bổng.

[OpenAPI/schema](hoc-bong-sponsored-supplements.openapi.json). Deadline chuẩn hóa UTC và
precision100ns, năm lưu được1..9999; ngoài miền trả400 trước persistence.

| Khu vực | Method/path tương đối | Quyền |
| --- | --- | --- |
| Quản lý `/api/ctsv/hoc-bong/quan-ly/tai-tro` | GET `/ho-so?q=&page=0&size=20` (+ noticeId tùy chọn) | `hocbong.taitro.record.manage` |
| Quản lý | GET `/ho-so/danh-muc-hoc-bong?page=0&size=50` | record.manage |
| Quản lý | GET `/ho-so/{id}/bo-sung` | record.manage |
| Quản lý | POST `/ho-so/{id}/yeu-cau-bo-sung` | record.manage |
| Quản lý | GET `/ho-so/lenh-bo-sung/{key}` | record.manage + đúng actor |
| Cá nhân `/api/ctsv/hoc-bong/ca-nhan/tai-tro` | GET `/ho-so/{id}/bo-sung` | self.read + own |
| Cá nhân | POST `/ho-so/{id}/yeu-cau-bo-sung/{requestId}/nop` | self.read/interact + own |
| Cá nhân | GET `/ho-so/lenh-bo-sung/{key}` | self.read/interact + đúng actor/own |
| Cả hai | GET `/ho-so/{id}/lan-nop/{number}` | như đọc hồ sơ tương ứng |
| Quản lý | GET `/ho-so/tep/{id}/noi-dung` (Accept application/pdf) | record.manage + binding thực |

GET danh sách quản lý size1..50, q≤200 ký tự, tìm literal theo mã SV/tên học bổng; q thiếu/rỗng/chỉ khoảng trắng thì bỏ điều kiện tìm kiếm. noticeId là ID thông báo HBTT tùy chọn (bỏ hẳn tham số khi chọn Tất cả; giá trị rỗng/không hợp lệ trả400), kết hợp AND với q. Danh sách và totalElements dùng cùng bộ lọc; thứ tự id giảm. Item gồm application (applications-1 Item) và profile snapshot mới nhất.

GET workspace trả `{application,requests,submissions,canRequest}`. Application là applications-1 Detail của lần mới nhất. Requests giảm ID: `{id,baseSubmissionId,content,deadline,requestedAt,status,respondedAt,canRespond}`; status CHO_BO_SUNG/DA_BO_SUNG/HET_HAN. Submissions giảm number: `{id,number,requestId,submittedAt}`. Lịch sử chỉ metadata, mở số lần mới đọc snapshot `{id,number,requestId,submittedAt,form,answers,profile,basis,files}`; không suy lịch sử từ form/current profile mới nhất. ETag header bằng application.etag.

Hai POST bắt buộc If-Match strong ETag của application và Idempotency-Key UUIDv4. CV body đóng `{content,deadline}`, content trim1..2000, deadline phải sau giờ backend; SV body như Submit applications-1 `{formId,answers,files}` đầy đủ. Không nhận student/actor/number/status từ client. Response201/200 (replay200) workspace + ETag + Idempotency-Replayed. Receipt GET `{operation,targetId,workspace}`, operation request/supplement, targetId=application ID; lookup chỉ cùng actor và quyền hiện tại. Cùng key/body/ETag replay nguyên kết quả trước kiểm state/hạn; khác nội dung409 KEY_REUSED. Không tự gửi intent mới khi timeout.

Một yêu cầu CHO_BO_SUNG tại một thời điểm. Yêu cầu hết hạn chỉ chuyển HET_HAN khi CV tạo yêu cầu thay thế; lúc đọc vẫn có thể là CHO_BO_SUNG nhưng canRespond=false. Mỗi request nhận tối đa một lần nộp mới. Nội dung/hạn/căn cứ yêu cầu và mọi lần nộp/tệp cũ bất biến. Số lần tăng liên tiếp từ MAX(lan_nop)+1 trong root lock; baseSubmissionId phải là lần mới nhất. Hạn bổ sung độc lập hạn nhận ban đầu; thông báo ẩn/đã hết hạn ban đầu không chặn trả lời. Đã rút hoặc khóa trước Hội đồng chặn cả hai POST. Thời gian đáp ứng `[requestedAt,deadline)`.

SV sửa bản sao lần gần nhất; có thể giữ minh chứng của cùng hồ sơ, thay bằng upload mới qua endpoint evidence cũ; không chia sẻ tệp chéo hồ sơ. CV đọc tệp bằng endpoint `/api/ctsv/hoc-bong/quan-ly/tai-tro/ho-so/tep/{id}/noi-dung` dùng Shared storage; policy kiểm record.manage và binding hồ sơ, không dùng quyền KKHT thay thế. API PDF không giữ TX qua storage.

409: SUPPLEMENT_PENDING, SUPPLEMENT_CLOSED, SUPPLEMENT_EXPIRED, APPLICATION_STATE_CONFLICT, WITHDRAWAL_LOCKED, FORM_CHANGED, KEY_REUSED; 412 VERSION_CONFLICT; 428 thiếu If-Match; 404 sai đối tượng/actor; 400 body/query/media lỗi. Request/response + root revision + file links + audit receipt cùng TX; khóa command→notice→application→request/file; lỗi audit rollback tất cả.

V135 thêm đúng `hbtt_yeu_cau_bo_sung`, nullable `yeu_cau_bo_sung_id` vào lần nộp, root revision và mở reuse tệp trong cùng hồ sơ bằng trigger/index. Không đổi bytes/migration cũ, không bảng kho/receipt/inbox mới. Chỉ đăng ký record.manage vào ceiling/default CV, không tự sửa quyền đã chọn của tài khoản hiện có.

Owner ưu tiên11.7/11.8 trước07.4/07.5: yêu cầu hiển thị ngay trong hồ sơ SV/CV và lưu audit; chưa gửi inbox/email/push, không báo delivery thành công. T07.4/07.5 nối event/dedup sau.

Danh mục bộ lọc dùng cùng media supplements-1 và quyền record.manage, không đòi notice.manage. Trả `{items:[{id,title,academicYear}],page,size,totalElements}`, page≥0/size1..50, ID giảm dần; gồm mọi thông báo (kể cả nháp/ẩn/hết hạn/chưa có hồ sơ). Cùng tên khác ID/năm là các lựa chọn riêng. UI tải thêm theo trang, lỗi danh mục cho phép thử lại, không chặn đọc danh sách Tất cả; đổi học bổng/xóa lọc về trang đầu, xóa lọc xóa cả từ khóa và noticeId. Không thêm quyền hay migration.
