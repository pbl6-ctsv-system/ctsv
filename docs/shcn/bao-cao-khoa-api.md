# SHCN-BCK-01 — contract 1.3.0

> Cập nhật 27/12/2026: nhánh Thư ký chuyển sang `shcn.baoCaoKhoa.manage` qua Authz, sau khi SHCN xác minh nhiệm vụ còn hiệu lực và đúng khoa. Nguồn DEV giả lập được bật riêng, mặc định tắt. Thư ký đọc biên bản/PDF đầu vào, lập/sửa/xem trước/ký bước 1 và đối soát bằng cùng permission; Trưởng khoa tiếp tục dùng `shcn.baoCaoKhoa.signTruongKhoa`, Chuyên viên dùng `shcn.kienNghi.manage`. Các mã read/prepare/signThuKy bên dưới là dấu nghiệp vụ nội bộ hoặc mô tả lịch sử, không còn là quyền IAM cần cấp thêm. V141 mới được chuẩn bị, owner tự đồng bộ/migrate và bật DEV. [Runbook](secretary-dev-authz-20261227.md).


> Authz 23/12/2026. Trưởng khoa đọc/ký bằng `shcn.baoCaoKhoa.signTruongKhoa`, sau khi xác minh chức vụ nguồn và đúng khoa. Chuyên viên đọc báo cáo đã gửi bằng `shcn.kienNghi.manage`. Nhánh Thư ký khoa giữ nguyên. Hợp đồng quyền hiện hành xem [ánh xạ API](authz-api-mapping-20261223.md); các mô tả role IAM cũ bên dưới chỉ còn áp dụng cho nhánh Thư ký đã hoãn.


Từ 23/12/2026, các API GET bên dưới dùng `shcn.kienNghi.manage` qua Authz cho nhánh Chuyên viên, chỉ với báo cáo đã hoàn tất gửi CTSV. Mã `shcn.baoCaoKhoa.read` trong bảng tiếp tục áp dụng cho nhánh khoa. Phạm vi của Trưởng khoa và Thư ký giữ nguyên.

Cập nhật **riêng Phần 4**: Trưởng khoa không có prepare trên đúng Khoa chỉ đọc báo cáo/kiến nghị/PDF ở `CHO_TRUONG_KHOA_KY` hoặc `HOAN_TAT_DA_GUI_CTSV`; trước trình ký trả 404. Cùng quy tắc cho nội dung, hồ sơ ký và tệp riêng tư. Thư ký có prepare đúng Khoa giữ quyền soạn/xem; Chuyên viên toàn trường giữ quyền hồ sơ hoàn tất.

GET `/api/shcn/bao-cao-khoa/ngu-canh` cần `shcn.baoCaoKhoa.read`, Bearer, không query/body; trả `{items:[{dotId,tenDot,maKhoa,tenKhoa}]}`, ID chuỗi, private/no-store. Chỉ đợt đã phát hành thuộc scope đọc Khoa; global CV chỉ lựa chọn có báo cáo hoàn tất. Không trả lớp, trạng thái hoặc nội dung nháp. FE dùng lookup này thay API biên bản lớp để Trưởng khoa vẫn chọn được đợt khi không có quyền xem biên bản. OpenAPI/catalog nay có 8 operations; không migration.

Cập nhật theo `NGHIEP_VU/UPDATE_BAO_CAO_KHOA_BCK.md` ngày 15/12/2026 và xác nhận owner 16/12/2026 giữ trigger V80: bỏ lựa chọn gửi trên UI. Đặt `duoc_chon_gui_ctsv=1` cho mọi GOC hợp lệ khi tạo nháp và ngay trước khi enqueue chữ ký Thư ký, trong cùng transaction khóa root còn `DANG_SOAN`. Sau chữ ký đầu tiên, bước Trưởng khoa/worker/đối soát giữ nguyên danh sách đã khóa. PATCH cũ giữ để tương thích nhưng chỉ dùng khi nháp; bước ký đầu sẽ chuẩn bị lại toàn bộ tập trước khi khóa. Báo cáo lịch sử đã ký với cờ false giữ lựa chọn cũ; không tự thêm kiến nghị sau ký. Không sửa nội dung gốc, PDF đã ký, trigger hoặc migration.

`lanSinhHoat` dùng cấu hình không rỗng, nếu trống lấy thứ tự đợt cùng học kỳ (đếm ID không lớn hơn đợt hiện tại), tối thiểu 1. Snapshot mới lưu số đã giải quyết. Detail và PDF mới của snapshot cũ bổ sung fallback trên bản sao, không sửa snapshot/tệp đã ký. Hồ sơ cũ đã chấp thuận ký giữ digest của dữ liệu/PDF gốc để tiếp tục bước 2; nháp có PDF cũ thiếu số lần phải xem trước lại trước chữ ký đầu tiên.

Nguồn: `NGHIEP_VU/TASKS_SHCN_PHA2.md` SHCN-BCK-01; `phan-tich-nghiep-vu-shcn.md` §4.5, §6.5, Quy tắc 3/4; V80/V81. Owner đã xác nhận ngày 15/12/2026: truyền `maKhoa`, kiểm scope; token `version` trong body, sai phiên bản trả 409. Owner chưa có DB test riêng. [OpenAPI 1.0.0](../../src/test/resources/shcn/bao-cao-khoa.openapi.json). Không thay schema, quyền, PDF/ký số hoặc API module khác.

| ID | Method | URL | Actor | Capability | Scope | Input | Output | Errors | Concurrency | Owner |
|---|---|---|---|---|---|---|---|---|---|---|
| BCK01-PROGRESS | GET | /api/shcn/dot-sinh-hoat/{dotId}/bao-cao-khoa/tien-do | Thư ký/Trưởng khoa/Chuyên viên | shcn.baoCaoKhoa.read | Khoa; CV chỉ hồ sơ đã gửi CTSV | dotId, query maKhoa | Progress | 400/401/403/404/503 | read transaction | SHCN |
| BCK01-CREATE | POST | /api/shcn/dot-sinh-hoat/{dotId}/bao-cao-khoa | Thư ký | shcn.baoCaoKhoa.prepare | đúng Khoa | dotId, body {maKhoa} | Detail, 201 + Location | 400/401/403/404/409/413/415/503 | khóa lịch + UNIQUE đợt/Khoa | SHCN |
| BCK01-GET | GET | /api/shcn/dot-sinh-hoat/{dotId}/bao-cao-khoa | Thư ký/Trưởng khoa/Chuyên viên | shcn.baoCaoKhoa.read | Khoa; CV chỉ HOAN_TAT_DA_GUI_CTSV | dotId, query maKhoa | Detail | 400/401/403/404/503 | read transaction | SHCN |
| BCK01-UPDATE | PUT | /api/shcn/bao-cao-khoa/{id} | Thư ký | shcn.baoCaoKhoa.prepare | đúng Khoa | {version,mucIiNoiDung} | Detail | 400/401/403/404/409/413/415/503 | khóa root + CAS rowversion | SHCN |
| BCK01-ORIGINALS | GET | /api/shcn/bao-cao-khoa/{id}/kien-nghi | Thư ký/Trưởng khoa/Chuyên viên | shcn.baoCaoKhoa.read | như GET báo cáo | id | danh sách GOC | 400/401/403/404/503 | read transaction | SHCN |
| BCK01-ORIGINALS-READ | GET | /api/shcn/bao-cao-khoa/{id}/kien-nghi-goc | Thư ký/Trưởng khoa/Chuyên viên | shcn.baoCaoKhoa.read | như GET báo cáo | id | danh sách GOC | 400/401/403/404/503 | read transaction | SHCN |
| BCK01-SELECT | PATCH | /api/shcn/bao-cao-khoa/{id}/kien-nghi | Thư ký | shcn.baoCaoKhoa.prepare | đúng Khoa | {version,items} | Originals + token mới | 400/401/403/404/409/413/415/503 | khóa root + toàn bộ batch nguyên tử | SHCN |

ID SQL bigint là chuỗi số dương. Các mã Khoa/lớp/cán bộ thuộc đúng nguồn SIS đã cấu hình. Phân quyền đọc/ghi thực hiện trong transaction, kiểm capability và scope trước trả dữ liệu. Không dùng tên role trong JWT làm bằng chứng. Chéo Khoa trả 404; Trưởng khoa thiếu prepare ghi trả 403. Chuyên viên không đọc nội dung/tick/progress nội bộ trước khi báo cáo HOAN_TAT_DA_GUI_CTSV.

Tiến độ đếm toàn bộ `shcn_lich_hop_lop` theo `(ma_dot,ma_khoa)`; không lấy danh sách lớp hiện hành Foundation làm mẫu số. Chỉ HOAN_TAT là hoàn tất; chưa có biên bản trả CHUA_LAP. Trả `tongSoLop,soLopHoanTat,tyLeHoanTat,nhanTienDo,duDieuKienLapBaoCao,danhSachLop`. Tỷ lệ phần trăm dạng decimal string hai chữ số, HALF_UP; 0 lớp là `0.00` và chưa đủ điều kiện. Nhãn `38/41 lớp đã có biên bản`.

Tạo khi đợt DA_PHAT_HANH và 100% lớp hoàn tất, mẫu DA_KHOA. 0 lớp hoặc còn lớp thiếu: 409 SHCN_CHUA_DU_100_PHAN_TRAM_BIEN_BAN cùng tiến độ/danh sách lớp thiếu. UNIQUE `(ma_dot,ma_khoa)` chặn báo cáo thứ hai. Thư ký ghi mã cán bộ từ Participant Port, maTruongKhoa=null cho đến BCK-02. GET không tự tạo dữ liệu. Không tự retry POST sau timeout; đọc GET để đối chiếu.

Snapshot Mục I gồm `lanSinhHoat,canCuThongBao,tongSoLop,soLopOffline,soLopOnline,tongSoSv,tongSoSvCoMat,tongSoSvVangMat,tyLeThamDu,danhSachLop`. Mỗi dòng gồm `tt,bienBanId,maLop,tenLop,tenGiaoVien,thoiGianSinhHoat:{ngayHop,tietDau,tietCuoi},tongSoSv,soSvCoMat,soSvVangMat,ghiChu,maHoSoTaiLieu`. Tên lấy từ snapshot biên bản đã hoàn tất; thời gian/phòng từ lịch đã khóa. Ghi chú Offline là mã phòng, Online là `Trực tuyến / Ms Teams`. Tỷ lệ tham dự là tổng có mặt / tổng SV, bằng 0.00 nếu tổng SV=0. Cộng bằng long. Snapshot chỉ tạo lần đầu, không tái tổng hợp khi PUT/PATCH.

Mục II có đúng 6 khóa `tinhHinhThucHien,yKienSvVoiKhoa,yKienSvVoiTruong,kienNghiGvcn,kienNghiKhoaVoiTruong,ketLuanChung`. Nháp cho lưu null/chuỗi rỗng; chỉ BCK-02 mới bắt buộc mục 1 và 6 trước PDF/ký và in “Không có.” ở các mục 2–5 để trống. Không chép kiến nghị/tick tự động vào văn bản Mục II.

Danh sách kiến nghị lấy tất cả GOC cùng `(ma_dot,ma_khoa)` có lớp nguồn, loại người đề xuất, nội dung và flag. PATCH chỉ đổi `duoc_chon_gui_ctsv,ma_nguoi_cap_nhat,ngay_cap_nhat` của các ID trong batch; không nhận nội dung/phân loại/hồ sơ nguồn từ client. Mọi ID phải đúng GOC và đúng đợt/Khoa, không trùng; sai ID từ chối toàn bộ batch. Không ghi một phần. Root báo cáo cũng cập nhật token trong cùng transaction để hai tab không âm thầm ghi đè. PUT/PATCH chỉ khi DANG_SOAN và đợt DA_PHAT_HANH; trạng thái khác chặn 409.

JSON UTF-8 tối đa 1 MiB; lỗi 413/415 theo API conventions. Không nhận field thừa, query lạ/lặp, JSON key trùng, JSON nối tiếp hoặc GET body. Lệnh ghi cần `X-CSRF-Protection: 1`. Lỗi application/problem+json có code/traceId, lỗi 400 có errors; không lộ SQL/stack trace. Response private,no-store. CORS theo cấu hình Auth của dự án.

Token là base64 canonical của đúng 8 byte rowversion báo cáo; bắt buộc ở PUT/PATCH, thiếu/sai định dạng trả 400. Sai phiên bản hiện hành trả 409 VERSION_CONFLICT. GET báo cáo và GET/PATCH kiến nghị trả cùng `version` của báo cáo; PATCH không dùng rowversion của từng kiến nghị. Batch rỗng là no-op, không đổi token/ghi audit. Không dùng If-Match/ETag. Các lệnh sửa khi báo cáo đã rời DANG_SOAN trả 409 SHCN_BAO_CAO_KHOA_DA_KHOA; đợt chưa phát hành trả 409 SHCN_DOT_CHUA_PHAT_HANH; POST lặp khi đã có báo cáo trả 409 SHCN_BAO_CAO_KHOA_DA_TON_TAI (race UNIQUE/deadlock có thể trả VERSION_CONFLICT). GET chưa có báo cáo trả 404.

Detail trả `id,dotId,maKhoa,tenKhoa,tenDot,maHocKy,tenHocKy,namHoc,maThuKyKhoa,maTruongKhoa,mucITongHop,mucIiNoiDung,trangThai,version,maHoSoTaiLieu,ngayGuiCtsv,duocSua`. Originals trả `{baoCaoKhoaId,version,items:[{kienNghiId,bienBanId,maLop,tenLop,loaiNguoiDeXuat,noiDung,duocChonGuiCtsv}]}`. API không tự chép kiến nghị vào Mục II và không thay cờ khi lưu Mục II.

Kiểm SQL thật còn BLOCKED vì chưa có DB test riêng. Unit/MockMvc không chứng minh SQL lock/CAS/trigger hoặc Auth/HTTP socket thật. Xem [kế hoạch và truy vết ca](plans/2026-12-15-shcn-bck-01.md).
