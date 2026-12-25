# HBTT — nhà tài trợ và thông báo (T11.3/T11.4)

Contract `sponsored-notices-1`, backend và giao diện CTSV. Media type:
`application/vnd.ctsv.hocbong.sponsored-notices-1+json`. Đây là quản lý tin tuyển hồ sơ,
không phải gửi notification/inbox (T07.4), nộp hồ sơ (T11.5/6), ghi sổ hoặc công bố kết quả.

CV vào Học bổng → Tài trợ → **Nhà tài trợ và thông báo**. Dùng
`hocbong.taitro.notice.manage` để đọc/soạn nhà tài trợ và thông báo;
`hocbong.taitro.notice.publish` để đăng/ẩn (đồng thời phải có manage để đọc đối tượng).
SV có identity sinh viên và dynamic `hocbong.taitro.self.read` chỉ đọc tin `DANG_HIEN`.
Không mở menu/hồ sơ SV trước T11.6. Không cấp quyền KKHT, DH hoặc PP/PHT thay thế.

## API

Base quản lý `/api/ctsv/hoc-bong/quan-ly/tai-tro`:

| Method/path | Nội dung |
| --- | --- |
| GET/POST `/nha-tai-tro` | List/create; create: name, contact, active |
| GET/PUT `/nha-tai-tro/{id}` | Read/update đúng ETag |
| GET/POST `/thong-bao` | List/create; lọc status, q, page, size |
| GET/PUT `/thong-bao/{id}` | Detail/update đúng ETag |
| POST `/thong-bao/{id}/dang` | Đăng nháp/đăng lại tin ẩn |
| POST `/thong-bao/{id}/an` | Ẩn tin đang hiện |
| GET `/lenh/{key}` | Receipt của chính actor, recovery nguyên thao tác |

Base SV `/api/ctsv/hoc-bong/ca-nhan/tai-tro/thong-bao`: GET list và GET `/{id}`.
Không có create/update/hidden detail, danh bạ liên hệ nội bộ hay receipt cho SV.
Page mặc định 0/20, size ≤50; q ≤200, status NHAP/DANG_HIEN/DA_AN (quản lý).
ID bigint dạng chuỗi chính tắc; tiền VND nguyên dạng chuỗi dương (awardAmount) hoặc
không âm (annualThreshold), tối đa 15 chữ số; không ép qua float.

Thông báo cần đủ title, content (plain text), conditions (plain text được lưu JSON schema1),
sponsorId, academicYear YYYY-YYYY+1, awardAmount, annualThreshold (UI mặc định 5000000),
opensAt, closesAt (ISO8601 offset, chính xác tới phút), formId.
Mở < đóng; khi đăng hạn đóng phải ở tương lai, nhà tài trợ còn sử dụng và form đúng
`TAI_TRO_HO_SO`/`PHAT_HANH`. Không tự chọn phiên form mới nhất. Tên nhà tài trợ được chép
vào thông báo lúc lưu để việc đổi danh mục không âm thầm đổi nội dung tin.
Form detail trả exact phiên qua public `BieuMauAccess`, không SQL xuyên private forms.
Không thêm chức năng tải tệp thông báo chưa có trong từ điển; FILE là trường của form
hồ sơ, preview không upload và không nhận tệp/hồ sơ thật trong slice này.

Tin hết hạn vẫn đọc được nếu DANG_HIEN, `accepting=false`.
`accepting=true` chỉ khi DANG_HIEN, opensAt ≤ serverNow < closesAt và chưa khóa danh sách
(mốc khóa rút được bổ sung ở V134/T11.5).
Ẩn không xóa lịch sử hoặc hồ sơ, đăng lại không đổi mốc đăng đầu.

## Transaction, căn cứ và recovery

Mọi lệnh ghi có UUIDv4 Idempotency-Key, update/đăng/ẩn cần strong If-Match;
428 thiếu, 412 cũ. Receipt trong `hb_nhat_ky`, actor/key khóa xuyên hai loại đối tượng;
replay đúng request hash trước CAS, key khác payload trả409. Audit + mutation cùng JPA TX.
Không có bảng receipt mới, không gọi mạng trong TX. Response no-store, ETag body/header khớp.

Trước lần tiếp nhận đầu có thể sửa đầy đủ; sau đó khóa toàn bộ nội dung/điều kiện,
nhà tài trợ, năm, tiền, ngưỡng, mốc và exact form. Chỉ đăng/ẩn còn độc lập.
Public `ThongBaoTaiTroAccess.chotCanCuTiepNhan` dành cho T11.5: consumer phải xác thực
own-object/quyền trước, gọi trong **cùng TX** với bản nộp. Port khóa cùng notice row với
writer, kiểm cửa sổ theo clock và chốt `bat_dau_su_dung_luc` một lần. Không có HTTP
endpoint giả lập nhận hồ sơ, không tự giả định chưa có hồ sơ bằng constant/query bảng tương lai.
T11.5 bắt buộc tích hợp port này; rollback bản nộp phải rollback mốc chốt.
DB bảo vệ identity, không xóa notice/sponsor, frozen terms và receipt bất biến;
so sánh digest byte của nội dung để collation không cho lọt sửa hoa/thường hoặc khoảng trắng.
Không lưu ledger-start/reset cấu hình ở từng thông báo; sổ rỗng một lần thuộc T11.11.

V133 thêm đúng `hbtt_nha_tai_tro`, `hbtt_thong_bao`, FK/rowversion/guard/index và
notice.publish/self.read catalog/cap/default. Giữ nguyên lựa chọn grants của user hiện có.
DEV owner tự migrate/build; kết quả kiểm thực tế xem handover, không suy PASS từ contract.

[OpenAPI và JSON schema](hoc-bong-sponsored-notices.openapi.json).
