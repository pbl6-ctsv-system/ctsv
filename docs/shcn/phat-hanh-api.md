# SHCN-CV-10 — contract và API Catalog 1.1.0

> Quyết định owner 27/12/2026. Thiếu tài khoản hoặc phân công Lớp trưởng là cảnh báo và vẫn cho phép phát hành. Thiếu tài khoản GVCN, trùng nhiều Lớp trưởng hoặc chưa đạt điều kiện duyệt ký, lịch, mẫu, phạm vi vẫn chặn. Danh sách `lopLoi` có thể khác rỗng khi `duocPhatHanh=true`.

> Authz 23/12/2026. Phát hành kiểm `shcn.dot.publish`; đọc điều kiện/tiến độ kiểm `dot.manage` hoặc `dot.publish` qua FoundationAuthzPort. Hợp đồng quyền hiện hành xem [ánh xạ API](authz-api-mapping-20261223.md); các mô tả role IAM cũ bên dưới chỉ còn áp dụng cho nhánh Thư ký đã hoãn.


Nguồn: `NGHIEP_VU/TASKS_SHCN_PHA2.md`, task SHCN-CV-10, quyết định `1b=B`, `1a=A`; API Conventions hiện hành. Provider CTSV backend, consumer SHCN-LICH-02. Không thay contract các API đợt/mẫu/thông báo ký hiện có.

| Module | Resource | Operation | URL | Method | Capability/scope | Auth | Request | Concurrency | Response | Source |
|---|---|---|---|---|---|---|---|---|---|---|
| SHCN | Đợt | Kiểm tra | `/api/shcn/dot-sinh-hoat/{dotId}/kiem-tra-phat-hanh` | GET | `shcn.dot.manage` hoặc `shcn.dot.publish`, cấp trường | Bearer | Không body/query | Đọc nhất quán | 200 KiemTra | CV-10 §2,5 |
| SHCN | Đợt | Phát hành | `/api/shcn/dot-sinh-hoat/{dotId}/phat-hanh` | POST | `shcn.dot.publish`, cấp trường | Bearer | JSON `{expectedVersion}` | rowversion byte[8] Base64 canonical, khóa root + CAS | 200 PhatHanh | CV-10 §2,7 |
| SHCN | Thông báo | Tiến độ | `/api/shcn/dot-sinh-hoat/{dotId}/tien-do-thong-bao` | GET | `shcn.dot.read` hoặc `shcn.dot.publish`, cấp trường | Bearer | `maKhoa?`, `maLop?` | Đọc nhất quán | 200 TienDo | CV-10 §2,5 |

`dotId` là số nguyên dương int64, ID ra JSON dạng string. `expectedVersion` lấy từ GET đợt hoặc kiểm tra phát hành; là token ứng dụng, không phải HTTP If-Match/ETag. Chỉ chấp nhận một key, query/body không khai báo bị 400; POST yêu cầu application/json UTF-8, trần 1MiB theo parser đợt hiện có. Filter code tối đa 32 ký tự theo DotRequests. Mọi response `Cache-Control: private, no-store`. Quyền kiểm trước parse/lookup; chỉ chấp nhận Foundation grant SHCN cấp trường còn hiệu lực, cùng tài khoản IAM giữ capability.

`KiemTra = {dotId,version,trangThai,duocPhatHanh,lyDo: string[],tongSoLop,soSinhVienChuaCoTaiKhoan,lopLoi: [{maLop,tenLop,maKhoa,thieuTaiKhoanGvcn,thieuTaiKhoanLopTruong,trungLopTruong}]}`. GET trả 200 với các lý do chưa đủ điều kiện; không ghi dữ liệu. Điều kiện: DA_DUYET_KY, bản thông báo đã duyệt có request completed và artifact verified/cryptographic_verified, lịch đầy đủ không rỗng, mẫu NHAP hợp lệ, mọi lớp có tài khoản GVCN hoạt động. Participant port xác định Lớp trưởng đúng kỳ. Thiếu Lớp trưởng chỉ cảnh báo, có nhiều Lớp trưởng vẫn chặn.

`PhatHanh = {dotId,trangThai,ngayPhatHanh,maThongBaoPhatHanh,soThongBao,soNguoiNhan,soSinhVienChuaCoTaiKhoan}`. Một transaction SERIALIZABLE khóa root UPDLOCK,HOLDLOCK, so phiên bản, đọc lại điều kiện/tài khoản, khóa mẫu, ghi thông báo/đối tượng/người nhận, CAS đợt, append audit. Bất kỳ lỗi nào rollback toàn bộ. Replay/đồng thời trả 409, không nhân bản thông báo. Không có hủy phát hành.

Một thông báo/lịch lớp; người nhận khử trùng theo user trong lớp. Nhóm snapshot lưu tại `doi_tuong_nhan_thong_bao.loai_doi_tuong_nhan`: `GVCN`, `LOP_TRUONG`, `SINH_VIEN`, kèm lớp/user. Người vừa là Lớp trưởng vừa là SV đếm một lần, ưu tiên GVCN → Lớp trưởng → SV. Tiến độ là số lượt nhận **theo thông báo**, GVCN ba lớp tính ba lượt. Không phân loại lại theo role hiện tại. `thoi_diem_chuyen_thanh_cong` được ghi khi lưu thành công vào inbox trong cùng transaction; không biểu thị email/push. SV không có IAM hoạt động không chặn, được thống kê ở kiểm tra/kết quả phát hành. Projection sinh viên dùng nguồn audience đúng kỳ hiện có (lớp rèn luyện ưu tiên), không gọi SIS trực tiếp.

`TienDo = {dotId,trangThai,tong: Counts,theoNhom: [{nhom,tongSoNguoiNhan,soDaChuyenThanhCong,soDaDoc}],theoLop: [{maLop,tenLop,maKhoa,tong: Counts,theoNhom: CountsByGroup[]}]}`; `Counts = {tongSoNguoiNhan,soDaChuyenThanhCong,soDaDoc}`. Chưa phát hành trả số 0; filter không khớp trả danh sách rỗng/số 0. Số tổng là tổng các nhóm loại trừ nhau.

Lỗi ProblemDetail có `code`, `traceId`; lỗi tài khoản thêm `lopLoi` giống kiểm tra. 400 VALIDATION_ERROR; 401 UNAUTHENTICATED; 403 FORBIDDEN; 404 NOT_FOUND; 409 VERSION_CONFLICT / SHCN_DOT_DA_PHAT_HANH / STATE_CONFLICT / SHCN_CHUA_DU_LICH_HOP / SHCN_CHUA_CO_MAU_BIEN_BAN / SHCN_THONG_BAO_CHUA_DUYET_KY / SHCN_THIEU_TAI_KHOAN_PHAT_HANH; 413 PAYLOAD_TOO_LARGE; 415 UNSUPPORTED_MEDIA_TYPE; 503 DEPENDENCY_UNAVAILABLE. SQL timeout/deadlock không tự retry lệnh ghi.

Nội dung chỉ gồm đợt/học kỳ/lớp/ngày/tiết/hình thức/phòng/GVCN/mẫu và nhắc lập biên bản. URL `/shcn/lich-hop?dot={dotId}`, không liên kết PDF Phó phòng. Không DDL/migration/Entity dbo, không sửa InboxService hoặc FileService.

Kiểm thử CV10: UNIT-01..12 điều kiện/tài khoản/khử trùng/nội dung/quyền; MVC-01..06 auth/validation/contract; SQL/HTTP-01 happy-path/đọc inbox/tiến độ; 02 thiếu tài khoản rollback; 03 lỗi audit rollback; 04 CAS/replay/race; 05 trigger bất biến. G0–G6/G8 áp dụng; G7 N/A (backend, browser milestone ở LICH-02). SQL/HTTP chỉ chạy trên DB SHCN đã được owner cho phép và guard owner/marker/schema; không migrate/reset/clean/DEV fallback.
