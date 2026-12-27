# Đối chiếu hồ sơ HB Tài trợ: điểm, thông báo và PDF

Phạm vi bổ sung được owner chốt: ĐTB học tập hệ 10, ĐRL trong học kỳ tại ngày nộp hồ sơ,
nội dung/điều kiện học bổng trong màn hồ sơ, xem/tải PDF bằng icon và sắp xếp hai cột điểm.
Không tự xét điều kiện học bổng từ điểm và không đổi các bước sơ duyệt, Hội đồng, ký hoặc công bố.

## Căn cứ và thời gian

- Dùng ngày **nộp ban đầu** `hbtt_ho_so.nop_luc`, đổi sang ngày Việt Nam (`Asia/Ho_Chi_Minh`).
  Các lần bổ sung không tự chuyển học kỳ đối chiếu sang kỳ khác.
- Foundation tìm đúng một học kỳ còn hiện diện có `ngay_bat_dau ≤ ngày nộp ≤ ngay_ket_thuc`.
  Không suy từ tên/năm học hoặc tự chọn học kỳ gần nhất. Thiếu mốc hay không khớp trả
  `SEMESTER_UNAVAILABLE`; nhiều kỳ khớp trả `SEMESTER_AMBIGUOUS`.
- Trong kỳ đó, cần đúng một bản ghi `du_lieu_hoc_vu_dong_bo` còn hiện diện của sinh viên.
  Thiếu/trùng trả `ACADEMIC_UNAVAILABLE`/`ACADEMIC_AMBIGUOUS` và điểm NULL.
- ĐTB lấy **`diem_tb_hoc_tap_he_10`**, không lấy ĐTB học bổng hay tích lũy.
  ĐRL lấy `diem_ren_luyen_nguon`, đọc số thập phân dấu chấm hoặc phẩy. NULL/trống/không phải số/
  ngoài khoảng ĐTB 0–10 hoặc ĐRL 0–100 giữ NULL cho điểm đó, trạng thái `SCORES_INCOMPLETE`.
- Đây là **điểm nguồn đồng bộ hiện tại của kỳ được xác định**, không phải bản điểm đã chụp
  bất biến tại giờ nộp. Giao diện nêu rõ ý nghĩa này; không sửa profile/basis/answers, receipt,
  lịch sử lần nộp hoặc phiên kết quả cũ để thêm điểm. Các trạng thái thiếu không chặn xử lý hồ sơ.

## API và ranh giới

`StudentAcademicSource` là public interface Foundation, provider dùng truy vấn batch có tham số.
Học bổng chỉ truyền tập ứng viên đã kiểm quyền gồm reference, sinh viên và ngày nộp;
không import Entity/Repository Foundation. Không có HTTP truy vấn điểm tùy ý theo studentId.

GET `/api/ctsv/hoc-bong/{quan-ly|ca-nhan}/tai-tro/ho-so/{id}/doi-chieu` dùng media
`application/vnd.ctsv.hocbong.sponsored-supplements-1+json`. Quản lý cần `record.manage`;
cá nhân cần `self.read` và sở hữu hồ sơ, sai chủ trả 404. Kiểm quyền trước khi đọc nguồn.
Không nhận query mở rộng. Kết quả no-store gồm `applicationId`, `academic` và `notice`.
`notice` chỉ có nội dung/điều kiện; đọc qua public `ThongBaoTaiTroAccess` sau khi kiểm hồ sơ,
bao gồm tin đã ẩn/hết hạn mà không yêu cầu quyền quản lý thông báo.

Danh sách quản lý `GET .../so-duyet` bổ sung `academic` mỗi dòng và cặp query
`sortBy=average|conduct`, `sortDirection=asc|desc`. Chỉ nhận đúng whitelist/cặp đầy đủ.
Giữ bộ lọc học bổng/từ khóa/tiến độ và số đếm; sắp xếp toàn tập ứng viên rồi mới phân trang,
NULL luôn cuối, bằng điểm thì ID hồ sơ giảm dần. Không tải toàn bộ profile/câu trả lời để sắp xếp:
chỉ chuyển khóa/ngày qua Foundation, SQL sắp xếp và giới hạn trang, sau đó đọc các hồ sơ của trang.

Không thêm bảng/cột, migration, quyền hoặc dữ liệu seed. Không sửa schema Foundation.
OpenAPI hiện hành: [bổ sung](hoc-bong-sponsored-supplements.openapi.json),
[sơ duyệt](hoc-bong-sponsored-review.openapi.json).

## Giao diện và PDF

Chi tiết hiện tại, lịch sử và màn sinh viên có khối điểm/ngữ cảnh, nội dung và điều kiện ngay
trong hồ sơ. Trạng thái thiếu/lỗi nguồn có lời giải thích/thử lại, không làm mất câu trả lời
và tác vụ hồ sơ. Bảng quản lý có ĐTB/ĐRL, header đổi tăng → giảm → thứ tự ban đầu qua server.

Minh chứng có hai nút icon **FileText / download** với tên truy cập và tooltip. FileText mở
modal riêng, dùng `shared/ui/pdf` và endpoint PDF đã kiểm quyền của đúng khu vực. Giữ SHA-256,
cancel/session guards, không URL Cloudinary/JWT hoặc iframe. Adapter giữ Accept dạng plain record
phù hợp AuthClient; Escape chỉ đóng PDF, trả focus về nút xem và giữ nguyên modal hồ sơ.

## Kiểm chứng

Unit/MockMvc kiểm quyền, ownership, whitelist sort, NULL và query binding; browser dùng API/tài khoản/
PDF tổng hợp để kiểm renderer, modal, keyboard và session. Các phép kiểm này không thay SQL Server
integration hoặc HTTP DEV thật. Lượt này không kết nối DB hay migrate DEV; nguồn có đủ mốc học kỳ
và điểm hay không cần đối chiếu khi triển khai vận hành.

Bộ tìm hồ sơ ở workflow áp dụng sau250ms, chờ kết thúc ghép chữ và hỗ trợ Enter ngay; không còn nút Tìm/Xóa bộ lọc. Các tab tiến độ và số đếm vẫn theo đúng học bổng/từ khóa.
