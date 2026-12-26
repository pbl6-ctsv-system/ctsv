# Biểu mẫu Học bổng — T11.1/T11.2

Contract `forms-1`, implementation scope 25/12/2026: định nghĩa biểu mẫu hồ sơ Tài trợ và nội dung thông báo Du học. Chưa tiếp nhận hồ sơ sinh viên hoặc tạo thông báo học bổng trong slice này.

## Lifecycle và dữ liệu

Một bảng `hb_form_phien_ban` (V132), một dòng cho một phiên bản. `code` là mã họ biểu mẫu; `kind` là `TAI_TRO_HO_SO` hoặc `DU_HOC_THONG_BAO`. Phiên đầu số 1, phiên kế thừa dùng số tiếp theo trong cùng họ. Mã/loại/nguồn kế thừa/số phiên bất biến. Chỉ một bản NHAP cho mỗi mã; phiên PHAT_HANH được giữ nguyên vĩnh viễn, kể cả chưa có hồ sơ dùng. Bản phát hành cũ vẫn được đọc và kiểm câu trả lời theo đúng ID, không thay bằng bản mới nhất. Cho phép xóa bản NHAP chưa được tham chiếu; không xóa phiên PHAT_HANH (bổ sung owner26/12, V139).

**Tự sinh mã (owner25/12):** backend sinh mã họ `bm_<UUIDhex>` khi tạo mới và mã trường `f_<UUIDhex>` khi lưu trường mới; không suy từ tên/nhãn/thứ tự. UI không nhập/hiển thị các mã kỹ thuật. Đổi tên, sắp lại trường hoặc kế thừa giữ mã đã lưu; trường mới dùng mã mới. Việc gửi lại cùng actor/key trả nguyên mã của receipt. Không migration mới, không đổi dữ liệu/phiên cũ.

Một mã tối đa 64 ký tự ASCII `[a-z][a-z0-9_]*`, tên 200 ký tự, 1–50 trường theo thứ tự. Mã trường cùng quy tắc, duy nhất trong biểu mẫu, nhãn 120 ký tự, hướng dẫn 500 ký tự; `required` boolean. Không biểu thức JavaScript, HTML, regex do người dùng nhập hoặc công thức động.

Các loại trường: TEXT, TEXTAREA, NUMBER, DATE, URL, SELECT, MULTISELECT, CHECKBOX, FILE. TEXT/TEXTAREA có maxLength (1–4000); NUMBER có min/max dạng chuỗi decimal tối đa 28 chữ số/10 phần lẻ; DATE có minDate/maxDate ISO; SELECT/MULTISELECT có 1–100 lựa chọn `{value,label}` duy nhất. CHECKBOX là boolean; bắt buộc nghĩa là phải tích chọn. FILE khai báo 1–5 PDF, tối đa 10 MB/tệp; không cho cấu hình loại tệp ngoài khả năng PDF hiện hành. Thuộc tính không áp dụng theo loại bị từ chối, không âm thầm bỏ qua.

Định nghĩa đọc/lưu vẫn là `{code,label,type,required,help,options,rules}`. Khi ghi/xem trước, trường đã lưu gửi `code`; trường mới gửi `clientId` tạm dạng `draft_<UUIDhex>` thay `code`. Chỉ một trong hai khóa được gửi. Backend thay clientId tạm bằng mã trường mới lúc lưu; clientId không được lưu trong định nghĩa/receipt detail hoặc dùng làm mã hồ sơ thật. Xem trước dùng clientId để ánh xạ câu trả lời cục bộ, không cấp mã DB. Payload cũ có mã thủ công vẫn được nhận để phục hồi; code cũ tham chiếu trường đang có thì giữ, mọi trường mới/tạo form mới đều nhận mã backend. Request hash cũ được giữ cho payload cũ để replay lệnh đã nhận trước bản sửa. Các hint mã form cũ không lựa chọn mã DB cho lệnh tạo mới.

Định nghĩa wire còn lại giữ nguyên. `help` mặc định chuỗi rỗng, `options` mặc định mảng rỗng, `rules` mặc định object rỗng; server chuẩn hóa các giới hạn mặc định. `dinh_nghia_truong_json` và `quy_tac_kiem_tra_json` lưu riêng, cùng schemaVersion 1. Renderer gặp loại/schema chưa hỗ trợ phải báo lỗi.

Câu trả lời chỉ nhận mã trường có trong phiên: chuỗi cho văn bản/ngày/URL/số (số giữ chính xác bằng chuỗi), boolean cho CHECKBOX, mảng chuỗi không trùng cho MULTISELECT. FILE nhận mảng ID tệp bigint dạng chuỗi; validation ở đây chỉ kiểm cấu trúc/số lượng. Consumer tiếp nhận hồ sơ phải kiểm lại tệp thật, PDF/bytes/hash, người sở hữu và liên kết qua boundary kho tệp trước chấp nhận. Không coi kết quả kiểm cấu trúc là chứng nhận tệp hoặc quyền. Xem trước UI cho chọn PDF cục bộ để kiểm loại/kích thước, không upload hoặc gửi bytes trong T11.2.

## Quyền và transaction

Canonical API: `/api/ctsv/hoc-bong/quan-ly/bieu-mau`. Auth live và trusted staff binding như API Học bổng hiện hành. Loại TT cần `hocbong.taitro.notice.manage`, loại DH cần `hocbong.duhoc.notice.manage`. Đăng ký đúng hai quyền/cap/default CV trong V132, không tự cấp thêm quyền cho tài khoản đã có. Người chỉ có quyền KKHT, SV, PP/PHT không được cấu hình form từ quyền ký/xem KKHT. Consumer nội bộ dùng public `BieuMauAccess`, chịu trách nhiệm quyền hồ sơ/thông báo trước khi đọc/kiểm exact phiên PHAT_HANH.

Writer dùng transaction JPA/JDBC chung, applock theo mã họ biểu mẫu và command của actor; rowversion/If-Match cho sửa nháp/kế thừa/phát hành. Audit `hb_nhat_ky` cùng transaction, bao actor/role/time, trước/sau và receipt lệnh. Không transaction qua mạng/kho tệp. Published immutability và metadata phiên còn được bảo vệ bằng constraint/trigger DB; không sửa V1–V131.

Mỗi lệnh ghi cần `Idempotency-Key` UUID. Receipt dùng `hb_nhat_ky` sẵn có (không bảng receipt mới), theo actor/key. Body đã chuẩn hóa + method/target/If-Match quyết định request hash. Cùng key/cùng nội dung replay đúng body/ETag đã lưu; khác nội dung trả 409 KEY_REUSED. Replay vẫn kiểm quyền hiện tại theo loại form. GET lookup cho phục hồi khi chưa biết kết quả; client giữ đúng command/account/body/ETag tới khi đã xác định thành công/thất bại, không tự gửi key mới. Không lưu token/bytes PDF.

## API

Accept: `application/vnd.ctsv.hocbong.forms-1+json`; body `application/json`; no-store, nosniff; ETag tại header và `etag` của detail. ID bigint là chuỗi. Query/header trùng, field lạ, JSON key trùng, MIME/schema không hỗ trợ bị từ chối.

| Method/path tương đối | Input | Output |
| --- | --- | --- |
| GET `/` | kind bắt buộc; page/size, size ≤50 | items/page/size/totalElements, sắp theo mã và phiên giảm dần |
| GET `/{id}` | exact ID | detail: id/code/kind/name/version/status/parentId/fields/createdAt/updatedAt/releasedAt/etag |
| POST `/` | kind/name/fields; mã được backend sinh, code cũ chỉ tương thích payload trước | 201 detail, Location/ETag, key bắt buộc |
| PUT `/{id}` | name/fields | 200 detail, key + If-Match; chỉ NHAP |
| DELETE `/{id}` | không body/query; key + If-Match | 200 snapshot cuối của nháp đã xóa; không Location; không GET lại ID sau thành công |
| POST `/{id}/ke-thua` | `{}` | 201 bản NHAP sao chép exact phiên PHAT_HANH; key + If-Match |
| POST `/{id}/phat-hanh` | `{}` | 200 PHAT_HANH, key + If-Match |
| GET `/lenh/{key}` | kind bắt buộc | receipt `{operation,targetId,detail}` của chính actor hoặc 404; không thực hiện lại lệnh |
| POST `/xem-truoc` | kind/fields/answers | `{valid,issues:[{field,code,message}]}`, không lưu; cho kiểm định nghĩa chưa lưu |

400 VALIDATION_ERROR (field), 401/403 theo shared AUTHZ; 404 NOT_FOUND; 409 FORM_IMMUTABLE/FORM_DRAFT_EXISTS/FORM_CODE_EXISTS/FORM_IN_USE/KEY_REUSED; 412 VERSION_CONFLICT; 428 PRECONDITION_REQUIRED; 503 DEPENDENCY_UNAVAILABLE. Điều kiện giá trị thiếu/sai ở xem trước trả 200 valid=false; schema/định nghĩa không hợp lệ trả 400.

## Menu/UI

Một subsystem HOC_BONG; các menu KKHT hiện có nằm nhóm **Khuyến khích học tập**, giữ nguyên URL/ID/quyền. Các menu Tài trợ theo lộ trình: **Nhà tài trợ và thông báo** (T11.4), **Hồ sơ và xét duyệt** (T11.10, nhận hồ sơ từ T11.6), **Ký và công bố** (T11.14/16), **Sổ học bổng đã nhận** (T11.12). **Cấu hình biểu mẫu** dùng chung TT/DH, được triển khai T11.2. Nhóm rỗng/chưa có quyền không hiện; không tạo route hoặc menu giả cho task chưa triển khai. Student menus thuộc Cá nhân → Học bổng ở task tương ứng.

Shared navigation chỉ thêm metadata nhóm tùy chọn và renderer nhóm trong dropdown; descriptor không khai báo nhóm giữ hành vi cũ. Home/search/flatten vẫn dùng danh sách link phẳng và cùng guard. Menu không cấp quyền và không sửa route module khác.

T11.2 không có ô Mã biểu mẫu/Mã trường. Chuyên viên nhập tên/nhãn/kiểu/giới hạn; việc cấp mã và giữ mã thuộc hệ thống. T11.2 gồm list/lọc loại/chi tiết, thêm/sắp thứ tự/xóa trường nháp, lựa chọn/giới hạn, lưu nháp, kế thừa, phát hành, preview/render và cảnh báo chưa lưu/stale/unknown. Preview là chức năng cấu hình, không tạo hồ sơ hoặc suy diễn đủ điều kiện học bổng. Không có button ký/công bố TT trong slice này.


Cập nhật T11.12 ngày26/12: menu **Sổ học bổng đã nhận** đã được mở trong nhóm Tài trợ cho
record.manage. Chỉ tra cứu các khoản đã ghi sổ theo SV/năm, không nhập bù/xác nhận ngân hàng.
Căn cứ tổng năm tại mốc/hiện tại cũng hiện trong chi tiết hồ sơ. Ký/công bố TT vẫn thuộc task sau.

## Bổ sung xóa nháp và UI ngày 26/12/2026

Xóa cả bản nháp có hộp xác nhận riêng trong modal biểu mẫu, cảnh báo khi còn sửa chưa lưu. Backend kiểm quyền theo loại, ETag, trạng thái NHAP và tham chiếu trước khi xóa. Row và audit `form.delete` cùng transaction; audit giữ snapshot cuối đã lưu, không xóa receipt cũ. Replay update/delete và lookup vẫn hoạt động khi row không còn. UI giữ nguyên command khi chưa rõ kết quả, đối chiếu bằng key rồi đóng và cập nhật danh sách, không GET lại row đã xóa.

V139 chỉ sửa `tr_hb_form_immutable` để cho phép DELETE NHAP; giữ bảo vệ metadata, parent và PHAT_HANH. Không thêm bảng/quyền. V1–V138 giữ nguyên. Menu ký HBTT hiện tách **Ký biên bản HBTT** và **Ký danh sách HBTT**, dùng chung `hocbong.taitro.signing.sign`; công bố HBTT đã nối ở bước6 qua T11.15/T11.16 và V140 ([contract](hoc-bong-sponsored-publication.md)). Ô chọn **Biểu mẫu đăng ký** của thông báo chỉ hiển thị tên, vẫn gắn chính xác ID phiên phát hành, không tự đổi sang phiên mới.
