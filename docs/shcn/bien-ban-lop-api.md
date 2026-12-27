# SHCN-BB-01 — contract 1.1.0

> Cập nhật 27/12/2026: nhánh Thư ký chuyển sang `shcn.baoCaoKhoa.manage` qua Authz, sau khi SHCN xác minh nhiệm vụ còn hiệu lực và đúng khoa. Nguồn DEV giả lập được bật riêng, mặc định tắt. Thư ký đọc biên bản/PDF đầu vào, lập/sửa/xem trước/ký bước 1 và đối soát bằng cùng permission; Trưởng khoa tiếp tục dùng `shcn.baoCaoKhoa.signTruongKhoa`, Chuyên viên dùng `shcn.kienNghi.manage`. Các mã read/prepare/signThuKy bên dưới là dấu nghiệp vụ nội bộ hoặc mô tả lịch sử, không còn là quyền IAM cần cấp thêm. V141 mới được chuẩn bị, owner tự đồng bộ/migrate và bật DEV. [Runbook](secretary-dev-authz-20261227.md).


> Authz 23/12/2026. Lớp trưởng dùng `shcn.bienBanLop.manage`; GVCN đọc dùng `shcn.lop.read`, ký dùng `shcn.bienBanLop.signGvcn`. Lịch sử và bàn giao chỉ đọc. SV thường không được đọc biên bản. Hợp đồng quyền hiện hành xem [ánh xạ API](authz-api-mapping-20261223.md); các mô tả role IAM cũ bên dưới chỉ còn áp dụng cho nhánh Thư ký đã hoãn.


Owner 16/12/2026: Chuyên viên không được xem biên bản cấp lớp. Grant `shcn_chuyen_vien` không còn đóng góp `shcn.bienBanLop.read`, dù catalog IAM cũ còn quyền; list/detail/hồ sơ ký/PDF bị chặn, menu và direct URL không cấp truy cập. Loại nhánh đọc toàn trường. Quyền riêng của LT/GVCN/Thư ký được kiểm độc lập khi kiêm nhiệm; Trưởng khoa thuần vẫn không xem biên bản lớp. Không đổi migration/capability catalog hoặc quyền đọc báo cáo Khoa đã gửi CTSV.

Nguồn: `NGHIEP_VU/TASKS_SHCN_PHA2.md`, SHCN-BB-01; `phan-tich-nghiep-vu-shcn.md` §4.4, §5 quy tắc 9; V80/V81. Đây là phần cụ thể hóa DTO cho task backend được giao, không thay đổi schema hoặc quy trình ký.

| ID | Method | URL | Actor | Capability | Scope | Input | Output | Errors | Concurrency | Owner |
|---|---|---|---|---|---|---|---|---|---|---|
| BB01-LIST | GET | /api/shcn/bien-ban-lop | LT/GVCN/Thư ký, gồm kiêm nhiệm hợp lệ | shcn.bienBanLop.read | lớp/Khoa Thư ký | dotId,maKhoa,trangThai,cheDo,page,size | Page<Item> | 400/401/403/503 | read transaction | SHCN |
| BB01-GET | GET | /api/shcn/bien-ban-lop/theo-lich/{lichHopId} | như trên | shcn.bienBanLop.read | như trên | ID | Detail | 400/401/403/404/503 | read transaction | SHCN |
| BB01-PUT | PUT | /api/shcn/bien-ban-lop/theo-lich/{lichHopId} | Lớp trưởng | shcn.bienBanLop.prepare | đúng lớp/học kỳ | Draft | Detail | 400/401/403/404/409/413/415/503 | khóa lịch + CAS root | SHCN |

ID SQL bigint ra JSON là chuỗi số dương. Page gồm `items,page,size,totalElements`; page=0, size=25, tối đa 100, offset tối đa 100000. Lọc trạng thái gồm `CHUA_LAP,DANG_SOAN,CHO_LOP_TRUONG_KY,CHO_GVCN_KY,HOAN_TAT`; CHUA_LAP là trạng thái hiển thị cho lịch chưa có biên bản, không ghi DB. `cheDo=TAT_CA|DANG_PHU_TRACH|LICH_SU_DA_PHU_TRACH|HO_SO_BAN_GIAO`, mặc định TAT_CA. Lọc và phạm vi áp dụng trước COUNT/pagination; thứ tự dotId giảm, ngày họp tăng, lichHopId tăng.

GET không tạo dữ liệu. Chi tiết khi chưa lưu có `id/version=null`, `trangThai=CHUA_LAP`, điểm danh null, nội dung hệ thống điền sẵn và kiến nghị rỗng. `duocSua` chỉ true với Lớp trưởng đúng lớp/học kỳ có prepare khi đợt DA_PHAT_HANH và biên bản chưa lập/DANG_SOAN. Cán bộ đọc lịch sử/bàn giao không được PUT. Lịch chưa phát hành không xuất hiện; PUT đúng lớp trước phát hành trả 409 SHCN_DOT_CHUA_PHAT_HANH.

Detail gồm `id,lichHopId,dotId,maKhoa,trangThai,version,thongTinChot,mauBienBan,tongSoSv,soSvCoMat,soSvVangMat,noiDung,kienNghiSinhVien,kienNghiGvcn,duocSua,loaiHienThiGvcn,cheDoBanGiao`. Item gồm định danh/trạng thái/version, thông tin đợt/lớp/khoa/GVCN/ngày họp, nhãn Quy tắc 9 và duocSua. `thongTinChot` chứa đủ thông tin được task yêu cầu và `cauHinhHanhChinh`; giữ nguyên snapshot sau lần tạo đầu tiên. Mẫu khóa của đợt trả `id,tenMau,muc,cauHinhHanhChinh`.

PUT nhận đúng các khóa sau (không nhận link minh chứng, snapshot, trạng thái hoặc chế độ ký):

```json
{"version":null,"tongSoSv":null,"soSvCoMat":null,"soSvVangMat":null,"noiDung":{"TRIEN_KHAI":{"NOI_DUNG":"Nội dung đã trao đổi"}},"kienNghiSinhVien":[{"id":null,"noiDung":"Đề xuất của SV"}],"kienNghiGvcn":[]}
```

`version=null` chỉ cho lần tạo; sau đó bắt buộc base64 canonical của 8 byte rowversion. Thiếu khóa version hoặc token sai định dạng: 400; version=null cho bản đã tồn tại hoặc token của bản cũ: 409 VERSION_CONFLICT. Hai lần tạo đồng thời chỉ một lần thành công; không replay ghi sau timeout, đọc lại GET để đối chiếu.

`noiDung` là object `maMuc -> object maTruong -> giá trị`. Ba mục hệ thống DIEM_DANH/KIEN_NGHI_SV/KIEN_NGHI_GV dùng các trường top-level tương ứng, không nhân đôi vào noiDung. Trường HE_THONG điền từ snapshot, chỉ chấp nhận giá trị client gửi lại nếu giống nguồn. CHUOI/VAN_BAN là string, SO_NGUYEN là số nguyên 32-bit, NGAY là yyyy-MM-dd hợp lệ, BOOLEAN là JSON boolean; null/missing được lưu dở. Hoàn thiện để ký sử dụng cùng validator với `hoanThienDeKy=true` (BB-02), không cho client kích hoạt qua PUT. Khi nhập điểm danh phải đủ cả ba số không âm và tổng khớp (tính bằng long tránh overflow).

Mỗi kiến nghị `{id:null|Id,noiDung:string}` được trim, không rỗng/blank, tối đa 4000 ký tự UTF-16. ID cũ phải thuộc đúng biên bản và đúng nhóm, không được lặp. Giữ ID khi cập nhật, thêm dòng mới, xóa dòng bị gỡ; cả root/kiến nghị/audit trong một transaction. Không cho client thay cờ gửi CTSV, phân loại hoặc gộp. Body UTF-8 tối đa 1 MiB, không nhận khóa thừa, query lặp/lạ, JSON key trùng hoặc JSON nối tiếp. PUT yêu cầu application/json và X-CSRF-Protection: 1, CORS theo cấu hình Auth hiện hành.

Lỗi ProblemDetail có code/traceId và errors khi 400; mọi response private,no-store. 404 cho đối tượng ngoài quyền; 403 cho SV thường, thiếu capability hoặc GVCN ghi. Biên bản đã rời DANG_SOAN trả 409 SHCN_BIEN_BAN_DA_KHOA. Không PDF/ký số/UI, không migration/provision/deploy.

Kiểm thử dự kiến trước code: BB01-VAL (năm kiểu, trường hệ thống, attendance/overflow, kiến nghị), BB01-SVC (phân quyền lớp/khoa/toàn trường, ba nhãn Quy tắc 9, snapshot, CAS/trạng thái, không ghi GET), BB01-MVC (route, auth, strict JSON/query/media/CSRF/ProblemDetail), BB01-SQL/HTTP (SQL Server thật, guard DB riêng, CRUD kiến nghị, race, rollback audit, chéo quyền). G0/G1(query)/G2/G3/G4/G5/G8 áp dụng; G6 provider và G7 UI không áp dụng. Unit/mock không chứng minh SQL locks/trigger/commit. Chưa có DB test được cấp phép cho BB-01; không tái sử dụng quyền của task khác.
