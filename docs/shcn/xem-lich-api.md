# SHCN-LICH-01 — API Catalog và contract 1.1.0

## Menu khi nguồn SIS chưa sẵn sàng — 23/12/2026

`GET /api/shcn/lich-cua-toi/quyen` bổ sung boolean `vaiTroDongSanSang`. Giá trị true thể hiện các lần dò quan hệ theo lớp/khoa đều hoàn tất; không có nhiệm vụ hoặc bị từ chối quyền vẫn là một kết quả xác minh thành công. Khi có lỗi nguồn được nhận diện, API trả 200 với cờ này false, giữ các quyền quản lý vừa được Authz xác minh và chỉ trả true cho nhóm động đã xác minh được. Nhóm không xác minh được trả các cờ false. Ví dụ thiếu nguồn lớp/khoa nhưng có quyền Kiến nghị thì `kienNghi=true`, `baoCaoKhoa=true`, còn quyền lịch/biên bản chưa xác minh là false.

Việc dò quan hệ lớp, trách nhiệm Trưởng khoa và quyền quản lý chạy trong các transaction đọc độc lập. Lỗi nguồn ở transaction động được rollback trước khi kiểm quyền quản lý. Mỗi phần kiểm lại danh tính, không cộng kết quả của hai danh tính khác nhau. Lỗi xác thực, đổi liên kết danh tính, lỗi Authz và ngoại lệ ngoài nhóm lỗi nguồn không được chuyển thành quyền mặc định. API lịch, biên bản, báo cáo và tệp vẫn kiểm nguồn/quyền tại nơi sử dụng và giữ lỗi 503 khi không xác minh được.

Frontend dùng cờ false để báo chưa tải đầy đủ quyền và cho thử lại, vẫn giữ các menu đã xác minh. Khi thử lại, dùng kết quả mới; không khôi phục quyền từ cache hoặc role IAM cũ. Bộ lọc trước khi gọi API nhận cả quyền SHCN trong bootstrap Authz, giữ cơ chế không dò SHCN với tài khoản chỉ thuộc phân hệ khác.


> Authz 23/12/2026. SV và lớp trưởng xem lịch bằng `shcn.lichHop.readOwn` theo lớp hiệu lực trong kỳ; GVCN dùng `shcn.lop.read`. Menu lấy cờ quyền trực tiếp từ backend, gồm phanCongKhoa, phanCongTongHop, kyBaoCaoKhoa. GVCN chỉ còn lịch sử không được ký. Hợp đồng quyền hiện hành xem [ánh xạ API](authz-api-mapping-20261223.md); các mô tả role IAM cũ bên dưới chỉ còn áp dụng cho nhánh Thư ký đã hoãn.


Cờ `dotSinhHoat` cho biết có quyền mở màn Đợt theo [quyền và phạm vi công việc](authz-api-mapping-20261223.md). Cờ này bao gồm người chỉ thực hiện một tác vụ như xếp lịch hoặc duyệt thông báo. API đợt kiểm lại quyền khi lấy từng hồ sơ.

Từ 23/12/2026, API `/lich-cua-toi/quyen` lấy cờ `kienNghi` từ quyền quản lý `shcn.kienNghi.manage` của chính người dùng trong SHCN. Quyền đó cũng bật cờ `baoCaoKhoa` để đọc báo cáo đã gửi CTSV. Nhánh đọc theo khoa vẫn kiểm tra phạm vi khoa riêng. Hai cờ này không cấp quyền xem lịch hoặc biên bản lớp.

Nguồn: `NGHIEP_VU/TASKS_SHCN_PHA2.md` §SHCN-LICH-01 (đặc tả §6), `NGHIEP_VU/phan-tich-nghiep-vu-shcn.md` §5 quy tắc 9; API Conventions hiện hành. Provider CTSV, consumer SHCN-LICH-02. Backend chỉ đọc; không thay contract API xếp lịch của Chuyên viên.

| Module | Resource | Operation | URL | Method | Capability/scope | Auth | Request | Concurrency | Response | Source |
|---|---|---|---|---|---|---|---|---|---|---|
| SHCN | Lịch của tôi | Danh sách | `/api/shcn/lich-cua-toi` | GET | SV qua Foundation studentId hoặc `shcn.lichHop.readOwn`; lọc từng dòng theo lớp/kỳ hoặc Quy tắc 9 | Bearer | maHocKy?,dotId?,cheDo?,page?,size? | Transaction đọc SERIALIZABLE | 200 Page | LICH-01 §2,5,6 |
| SHCN | Quyền menu | Probe | `/api/shcn/lich-cua-toi/quyen` | GET | Actor Foundation hoạt động; flags theo capability/scope hiện tại | Bearer | Không body/query | Transaction đọc SERIALIZABLE | 200 Quyen | LICH-01 §2,6 |

Chọn đúng tên probe trong đặc tả chi tiết §6: `{xemLich,bienBanLop,baoCaoKhoa,kienNghi,dotSinhHoat,vaiTro}`. Đây là các flag menu; endpoint nghiệp vụ vẫn phải kiểm quyền từng đối tượng. `vaiTro` là `SINH_VIEN`, `LOP_TRUONG`, `GVCN` hoặc null nếu không có quyền xem lịch; actor vừa SV vừa cán bộ dùng ngữ cảnh SV. Probe cho actor không liên quan trả flags false, không 403; list vẫn 403 nếu không phải SV và thiếu readOwn. Không tự cấp quyền cho Admin Auth.

`maHocKy` code không whitespace, tối đa 32 ký tự; `dotId` số nguyên dương int64; `cheDo=TAT_CA|DANG_PHU_TRACH|LICH_SU_DA_PHU_TRACH|HO_SO_BAN_GIAO`, mặc định TAT_CA. Sinh viên dùng mode khác TAT_CA nhận danh sách rỗng (các nhóm đó chỉ dành cho GVCN). `page` mặc định 0, int32 không âm; `size` mặc định 25, miền 1..100; offset tính 64-bit, vượt 100.000 trả 400 field page trước truy vấn. Unknown/duplicate query, GET body, code rỗng/sai UTF-16, số thập phân/overflow bị 400. Quyền list kiểm trước parse. Không có sort tùy ý: thứ tự cố định `dotId DESC, ngayHop ASC, lichHopId ASC`. Page ngoài tổng trả items=[] và totalElements đúng scope.

Page: `{items,page,size,totalElements,thongBao}`. `thongBao` bình thường null; GVCN có readOwn nhưng chưa gắn hồ sơ cán bộ nhận items=[], totalElements=0 và `"Tài khoản chưa liên kết hồ sơ cán bộ"`.

Item whitelist theo task: `lichHopId,dotId,tenDot,maHocKy,tenHocKy,namHoc,trangThaiDot,maLop,tenLop,maKhoa,tenKhoa,maGiaoVien,tenGiaoVien,hinhThuc,ngayHop,tietDau,tietCuoi,maPhong,phongHienThi,tenMauBienBan,laLopTruong,loaiHienThiGvcn,cheDoBanGiao,duocKyBienBan,bienBanId,trangThaiBienBan`. ID dạng string; date ISO YYYY-MM-DD. Online: maPhong=null, phongHienThi=`Trực tuyến / Ms Teams`. Biên bản chưa có: bienBanId/trangThaiBienBan=null. Không trả nội dung biên bản, IAM/email hoặc rowversion. Metadata tên lớp/Khoa/GVCN fallback code nếu projection nhãn không còn; mã GVCN luôn giữ mã đã chốt trên lịch của đợt.

Mọi truy vấn danh sách/count chỉ nhận đợt DA_PHAT_HANH, nguồn SIS active đúng cấu hình, kỳ present; lọc ownership **trước** count/pagination. SV giải lớp qua ShcnParticipantRolePort riêng từng kỳ (lớp rèn luyện ưu tiên), không dùng một lớp hiện tại cho mọi kỳ; kiểm khớp studentId và userId của Foundation. laLopTruong lấy theo port đúng lớp/kỳ, không suy từ tên role. GVCN giải hồ sơ từ userId, activeClasses từ bản phân công CO_HIEU_LUC hiện hành:

- Pinned GVCN và lớp còn active: DANG_PHU_TRACH, cheDoBanGiao=false.
- Pinned GVCN và lớp không còn active: LICH_SU_DA_PHU_TRACH, cheDoBanGiao=false; frontend dùng nhãn `Lịch sử đã phụ trách (chỉ đọc)`.
- Lớp active nhưng pinned GVCN khác: HO_SO_BAN_GIAO, cheDoBanGiao=true, giữ tenGiaoVien cũ; frontend dùng nhãn `Hồ sơ bàn giao (chỉ đọc) · GVCN đợt này: ...`.

`duocKyBienBan` chỉ true cho chính pinned GVCN, còn capability signGvcn, biên bản CHO_GVCN_KY, đợt đã phát hành; signer của biên bản nếu đã ghi phải khớp GVCN đó. Điều này bao gồm ngoại lệ ký tiếp biên bản đang mở của GVCN cũ theo LICH-01 §2; GVCN mới không được ký hồ sơ bàn giao. SV/LT không dùng flag ký GVCN này. Không có API ghi/sửa lịch.

Probe bienBanLop cần read capability kèm ngữ cảnh tương ứng: LT gắn studentId với role toàn trường, GVCN có readOwn và hồ sơ, hoặc Thư ký có read và prepare trên cùng grant Khoa hợp lệ. Owner 16/12/2026 bỏ nhánh đọc biên bản toàn trường của CV; CV thuần nhận bienBanLop=false, giữ baoCaoKhoa/kienNghi theo quyền độc lập. baoCaoKhoa cần global read hoặc scope Khoa hợp lệ; kienNghi cần global read. Role/grant/Auth capability phải active, SHCN, cùng IAM account, hiệu lực UTC; scope Khoa phải thuộc nguồn SIS active, không suy từ role string trong JWT. Probe không phụ thuộc việc đã có đợt phát hành.

Response `Cache-Control: private, no-store`, không ETag. Lỗi ProblemDetail có code/traceId, 400 có errors field: 400 VALIDATION_ERROR; 401 UNAUTHENTICATED; 403 FORBIDDEN; 503 DEPENDENCY_UNAVAILABLE (thiếu/ambiguous metadata nguồn hoặc mapping); 500 INTERNAL_ERROR. Filter đợt/lớp không thuộc actor trả page rỗng, không 404 để lộ đợt.

Kiểm thử nguồn: LICH01-UNIT (ba nhóm Quy tắc 9, pending ký GVCN cũ, người không liên quan, lớp theo từng kỳ, LT, probe và missing staff), MVC (auth/parse/paging/DTO/no-store), CONTRACT (OpenAPI/whitelist), SQL/HTTPS IT có guard V81 (published-only, cross-user/cross-class, bàn giao, phân trang). G0/G1/G3/G4/G5/G8 áp dụng; G2 chỉ tính nhất quán đọc, không mutation; G6 không có provider mới; G7 N/A (backend, browser ở LICH-02). SQL/HTTP chưa chạy khi chưa có DB test V81 được owner cấp phép.
