# SHCN-BB-02 — contract 1.1.0

> Cập nhật 27/12/2026: nhánh Thư ký chuyển sang `shcn.baoCaoKhoa.manage` qua Authz, sau khi SHCN xác minh nhiệm vụ còn hiệu lực và đúng khoa. Nguồn DEV giả lập được bật riêng, mặc định tắt. Thư ký đọc biên bản/PDF đầu vào, lập/sửa/xem trước/ký bước 1 và đối soát bằng cùng permission; Trưởng khoa tiếp tục dùng `shcn.baoCaoKhoa.signTruongKhoa`, Chuyên viên dùng `shcn.kienNghi.manage`. Các mã read/prepare/signThuKy bên dưới là dấu nghiệp vụ nội bộ hoặc mô tả lịch sử, không còn là quyền IAM cần cấp thêm. V141 mới được chuẩn bị, owner tự đồng bộ/migrate và bật DEV. [Runbook](secretary-dev-authz-20261227.md).


Owner 16/12/2026: loại quyền đọc biên bản toàn trường của Chuyên viên ở metadata, hồ sơ ký và PDF. Grant CV không cấp read; API hồ sơ ký và tệp của biên bản trả 403 với CV không có role đọc độc lập khác. Không fallback quyền uploader trên tệp biên bản. Giữ nguyên LT/GVCN/Thư ký đúng phạm vi và giao thức ký. Đây là thay đổi quyền theo yêu cầu mới, thay phần quyền CV của contract 1.0.0.

Nguồn nghiệp vụ: TASKS_SHCN_PHA2.md SHCN-BB-02; phan-tich-nghiep-vu-shcn.md §4.4, quy tắc 6 và 9; schema V80/V81 và shared signing V25. Cụ thể hóa request/response theo các route đã giao; không đổi schema, quyền, BB-01 hoặc giao thức CA. Consumer tiếp theo: BB-03.

| Domain | Function | Description | URL/API | Method | Authorization | Header | RequestParam | RequestBody | Response | Reference |
|---|---|---|---|---|---|---|---|---|---|---|
| SHCN | BB02-PREVIEW | Sinh PDF từ biên bản đã lưu | /api/shcn/bien-ban-lop/{id}/xem-truoc-pdf | POST | signLopTruong, đúng lớp/học kỳ | Bearer, JSON, CSRF | không | Version | 200 HoSoKy | BB-02 |
| SHCN | BB02-FIRST | Xác nhận ký bước 1 | /api/shcn/bien-ban-lop/{id}/lop-truong-ky | POST | signLopTruong, đúng lớp/học kỳ | như trên | không | Sign | 202 HoSoKy | BB-02 |
| SHCN | BB02-SECOND | Xác nhận ký bước 2 | /api/shcn/bien-ban-lop/{id}/gvcn-ky | POST | signGvcn, đúng GVCN chốt lịch | như trên | không | Sign | 202 HoSoKy | BB-02 |
| SHCN | BB02-GET | Xem hồ sơ ký | /api/shcn/bien-ban-lop/{id}/ho-so-ky | GET | bienBanLop.read, phạm vi BB-01 | Bearer | không | không | 200 HoSoKy | BB-02 |
| SHCN | BB02-RECONCILE | Phục hồi cùng attempt, không ký lại | /api/shcn/bien-ban-lop/{id}/doi-soat-ky | POST | đúng người ký của attempt | Bearer, JSON, CSRF | không | Version | 202 HoSoKy | BB-02 |

Capability đầy đủ có tiền tố `shcn.bienBanLop.`. `{id}` là ID biên bản, không phải ID lịch. Version = `{"version":"base64 canonical của 8 byte rowversion"}`. Sign thêm `soTrang` (số nguyên dương, tùy chọn, mặc định trang cuối), `x,y,width,height` (PDF points, gốc dưới trái, finite, width/height > 0). Không nhận khóa thừa, query/body GET, JSON key trùng, body nối tiếp; JSON tối đa 1 MiB theo DotRequests. CSRF `X-CSRF-Protection: 1`.

HoSoKy: `id,version,trangThai,sha256TapDuLieu,tepGoc,tepSauBuoc1,tepHoanTat,yeuCauKyId,trangThaiKy,maLoi,choPhepKyLopTruong,choPhepKyGvcn,choPhepDoiSoat,buocKy`. Tep: `id,tenTep,sha256,ready`; Buoc: `thuTu,trangThai,tenNguoiKy,emailNguoiKy,soSeriChungThu,vungKy`. Tất cả bigint là chuỗi. PDF đọc qua `/api/ctsv/tep/{id}/noi-dung` với policy theo scope BB-01, gồm GVCN lịch sử và nhận bàn giao chỉ đọc.

Lỗi ProblemDetail private,no-store: 400 VALIDATION_ERROR / CA_GEOMETRY_INVALID / CA_GEOMETRY_OVERLAP; 401 UNAUTHENTICATED; 403 FORBIDDEN / CSRF_REJECTED; 404 NOT_FOUND khi đọc ngoài scope; 409 VERSION_CONFLICT / SHCN_DOT_CHUA_PHAT_HANH / SHCN_BIEN_BAN_DA_KHOA / SIGNING_NOT_READY / RECONCILIATION_UNAVAILABLE / SHCN_NOI_DUNG_DA_THAY_DOI_CAN_XEM_LAI_PDF; 413/415 theo parser; 503 SIGNING_CONFIGURATION_REQUIRED / DEPENDENCY_UNAVAILABLE.

Xem trước kiểm đủ điểm danh và required động, hai pha kiểm quyền/version/hash quanh render/store ngoài SQL TX. Hash canonical bao gồm snapshot, mẫu, attendance, nội dung và kiến nghị gốc (ID/nhóm/nội dung); không gồm cờ chọn CTSV/phân loại. PDF và phiên bản đã chốt bất biến. Lớp trưởng ký chỉ khi hash khớp. Hai bước thuộc một request adapter `ctsv-shcn-bb-lop-v1`; upload CA chỉ bước 1. Bước 2 dùng bytes của artifact bước 1 làm input; khác email/user/cert/serial, hình học không chồng, đủ hai CMS và bảo toàn prefix từng byte. Không API trả lại.

Lỗi chắc chắn trước khi ký ngoài: bước 1 về DANG_SOAN, bước 2 giữ CHO_GVCN_KY; chữ ký bước 1 bất biến. Timeout/5xx/receipt không chắc chắn giữ hồ sơ khóa và đánh dấu unknown, không POST lại; đối soát GET CA theo external ID. Đã có receipt chỉ download/verify/store/commit lại, không gọi sign. Lease quá hạn không được tự phát lại intent. Hoàn tất bước 1 + artifact + thông báo đúng GVCN + audit trong cùng TX; bước 2 + artifact cuối + HOAN_TAT + audit trong cùng TX.

Kế hoạch kiểm trước triển khai: BB02-PDF (Việt ngữ/A4/ngày VN/mục động/kiến nghị/hai vùng ký/phân trang); BB02-VAL (strict request/geometry/hash canonical); BB02-SVC (scope/version/hash/thứ tự/Quy tắc 9); BB02-WORKER (CMS thật với CA double, rollback/unknown/receipt/recovery/lease/upload một lần); BB02-MVC (Auth/CSRF/errors/status); BB02-SQLHTTP (SQL Server riêng + file/CA thật, receipt/artifact/notification atomics). Fixture synthetic, không tự migrate/provision/đổi dữ liệu DEV. G0/G1(query)/G2/G3/G4/G5/G6 và G8 theo phạm vi; SQL/HTTPS/provider thật phải báo riêng. API Conventions, Testing Strategy, Quality Gates và Test Case Standard đọc tại `NGHIEP_VU/api_contract`. Skill Superpowers/Java và tài liệu kiến trúc tại đường dẫn `../nghiepvu` được AGENTS tham chiếu không hiện diện tại các đường dẫn đã tra; dùng quy tắc repo, nguồn task và các pattern runtime hiện có, không suy đã chạy các gate thiếu hạ tầng.
