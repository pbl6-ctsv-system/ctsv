# SHCN • Ánh xạ API sang quyền Authz ngày 23/12/2026

> Cập nhật 27/12/2026: nhánh Thư ký chuyển sang `shcn.baoCaoKhoa.manage` qua Authz, sau khi SHCN xác minh nhiệm vụ còn hiệu lực và đúng khoa. Nguồn DEV giả lập được bật riêng, mặc định tắt. Thư ký đọc biên bản/PDF đầu vào, lập/sửa/xem trước/ký bước 1 và đối soát bằng cùng permission; Trưởng khoa tiếp tục dùng `shcn.baoCaoKhoa.signTruongKhoa`, Chuyên viên dùng `shcn.kienNghi.manage`. Các mã read/prepare/signThuKy bên dưới là dấu nghiệp vụ nội bộ hoặc mô tả lịch sử, không còn là quyền IAM cần cấp thêm. V141 mới được chuẩn bị, owner tự đồng bộ/migrate và bật DEV. [Runbook](secretary-dev-authz-20261227.md).


Tài liệu triển khai theo [bộ quyền SHCN](authz-permission-matrix-20261222.md) và [hướng dẫn Authz](../shared/authz-team-handover.md). Các URL trong bảng là URL hiện có, bỏ tiền tố `/api/shcn`. Cột quyền là hợp đồng đã triển khai trong source cho từng thao tác. Chưa áp migration hay chuyển tài khoản trên DB DEV. Các dòng ghi “Hoãn” giữ nguyên luồng Thư ký khoa. Dòng dùng chung chỉ mô tả phần được chuyển của các vai trò khác.

## Tiến độ triển khai

[Migration V127](../../src/main/resources/db/migration/V127__shcn_authz_catalog.sql) khai báo 15 mã cho 7 vai trò Authz. Chín API trong nhóm [Kiến nghị](kien-nghi-api.md), cờ menu, quyền Chuyên viên xem báo cáo đã gửi, PDF và người nhận thông báo sau khi ký đã chuyển sang `shcn.kienNghi.manage` trong source. Đã chuyển thêm 16 API Đợt và Mẫu, 5 API Lịch họp cùng 9 API Thông báo và phê duyệt ký. Đã chuyển tiếp Phát hành, Tổng hợp phân công, Phân công khoa, GVCN, Lớp trưởng, Sinh viên và nhánh Trưởng khoa đọc/ký báo cáo. Chỉ nhánh Thư ký khoa giữ nguyên cơ chế cũ theo quyết định owner.

V127 đưa `shcn.phanCongKhoa.manage` và `shcn.baoCaoKhoa.signTruongKhoa` vào trần và bộ quyền mặc định của vai trò động `khoa` trong phạm vi `DON_VI`. SHCN xác minh người dùng đang là Trưởng khoa của đúng đơn vị trên hồ sơ trước khi gọi `checkDynamic(KHOA, SHCN, mã)`. Cần kiểm tra cả trường hợp người cùng khoa thiếu chức trách, Trưởng khoa khác đơn vị và người đã hết nhiệm kỳ. Phần Thư ký khoa vẫn tạm hoãn.

Trước khi đưa lên DEV, đối chiếu phiên bản migration trên nhánh chung và kiểm tra V127 trên SQL Server test. Khi cấp lượt chuẩn `cv_ctsv` cho SHCN, rà các ngoại lệ riêng từng người. Việc gộp xem, xử lý và xuất thành một mã không thể giữ ngoại lệ chỉ cấm xuất. Migration không chuyển tài khoản, không cấp lượt và không thay phân công khoa.

## Đợt và Mẫu đã chuyển sang Authz ngày 23/12/2026

[ShcnDotAccess](../../src/main/java/pbl6/ctsv/shcn/shared/access/ShcnDotAccess.java) đọc quyền quản lý của đúng người dùng trong SHCN qua [FoundationAuthzPort](../../src/main/java/pbl6/ctsv/foundation/api/FoundationAuthzPort.java). [DotService](../../src/main/java/pbl6/ctsv/shcn/dotsinhhoat/service/DotService.java) xác thực trước khi phân tích yêu cầu. [DotController](../../src/main/java/pbl6/ctsv/shcn/dotsinhhoat/controller/DotController.java) có 10 thao tác và [MauController](../../src/main/java/pbl6/ctsv/shcn/dotsinhhoat/controller/MauController.java) có 6 thao tác. Xem [OpenAPI 3.2.0](../../src/test/resources/shcn/dot-nhap.openapi.json).

| Quyền khi đứng riêng | Đợt được xem | Dữ liệu trả về |
|---|---|---|
| `shcn.dot.manage` | Tất cả | Cấu hình đầy đủ, đối tượng áp dụng, mẫu, tra cứu và bộ lọc khoa. Ghi theo trạng thái và phiên bản |
| `shcn.lichHop.manage` | Tất cả | Tóm tắt và tab Xếp lịch |
| `shcn.thongBaoDot.manage` | Tất cả | Tóm tắt và tab Thông báo |
| `shcn.thongBaoDot.approveSign` | Chờ duyệt ký, bị trả lại, đã duyệt ký, đã phát hành | Tóm tắt và tab Thông báo |
| `shcn.dot.publish` | Đã duyệt ký và đã phát hành | Tóm tắt. Nút phát hành chỉ hiện trên đợt đã duyệt ký |
| `shcn.phanCongTongHop.manage` | Không mở màn đợt | Dùng chung API học kỳ, không mở tra cứu nhóm, lớp hay sinh viên |

Danh sách lọc cùng phạm vi khi đếm và phân trang. Chi tiết ngoài phạm vi trạng thái trả 404. Thiếu quyền vào API trả 403 kèm mã lỗi và `authzAction`. Khi có nhiều quyền, từng cờ trong `tacVu` còn phụ thuộc trạng thái đợt. Ví dụ, người vừa xếp lịch vừa duyệt được xem tóm tắt đợt nháp để xếp lịch nhưng không mở được Thông báo nháp qua vai trò duyệt. Xem trước PDF mẫu kiểm lại quyền và phiên bản sau khi dựng.

Menu đọc cờ `dotSinhHoat` từ API quyền lịch cá nhân. Đường dẫn trực tiếp kiểm bằng API danh sách. Danh mục khoa dùng bộ lọc tùy chọn của Tổng hợp phân công, nếu API này trả 403 thì các bộ lọc khác vẫn dùng được.

## Lịch họp đã chuyển sang Authz ngày 23/12/2026

[ShcnSchedulingAccess](../../src/main/java/pbl6/ctsv/shcn/shared/access/ShcnSchedulingAccess.java) kiểm trực tiếp quyền chuẩn tại Foundation. Năm API trong [hợp đồng Lịch họp](lich-hop-api.md) đã chuyển. Quyền `shcn.lichHop.manage` cho phép đọc, chạy tự động, chạy lại, sửa thủ công và tra phòng. Trạng thái đợt, phiên bản lịch, xung đột giảng viên và phòng vẫn được kiểm.

Người chỉ có `shcn.thongBaoDot.approveSign` đọc danh sách lịch của đợt chờ duyệt ký, bị trả lại, đã duyệt ký hoặc đã phát hành. Lịch đợt nháp trả 404. Nhánh này trả `canSchedule=false` và không được tra phòng. `tacVu.xemLich` điều khiển tab lịch, `tacVu.xepLich` thể hiện quyền xếp lịch. Cờ xem độc lập giúp Phó phòng tra lịch phục vụ duyệt.

Tiến trình nền xác minh lại danh tính và quyền khi nhận việc, sau khi tính toán và trước khi chốt transaction. Lượt bị thu hồi quyền được dừng, chuyển sang lỗi với lý do kiểm tra quyền và vẫn có cơ chế dọn trạng thái đang chạy. Backend cũng kiểm lại quyền sau bước tra cứu lịch bận trước khi nhận lượt hoặc lưu sửa thủ công.

## Thông báo và phê duyệt ký đã chuyển sang Authz ngày 23/12/2026

[ShcnNoticeAccess](../../src/main/java/pbl6/ctsv/shcn/shared/access/ShcnNoticeAccess.java) là nguồn kiểm quyền cho HTTP, policy tệp và kiểm tra người đã xác nhận ký của worker.

| Quyền | Thao tác |
|---|---|
| `shcn.thongBaoDot.manage` | Xem thông báo và hồ sơ ký, tải PDF, ghép PDF, xóa nháp, trình Phó phòng và xuất Excel |
| `shcn.thongBaoDot.approveSign` | Xem bản đã trình trong đúng trạng thái đợt, tải PDF được xem, duyệt ký, trả lại và đối soát đúng người đã xác nhận |

Phó phòng không thấy thông báo nháp, PDF nháp hoặc lịch sử tệp đã tách khỏi hồ sơ, kể cả URL trực tiếp của người tải lên. Policy gốc và tệp ký kiểm trạng thái đợt. Cả danh sách và hồ sơ ký kiểm lại quyền sau khi lấy dữ liệu tệp. Danh sách đối chiếu lại phiên bản và tệp trước khi trả phản hồi. Đối soát kiểm tài khoản xác nhận, người ký, bước ký và yêu cầu ký. Cờ `choPhepDoiSoat` dùng cùng điều kiện với lệnh đối soát.

Tóm tắt đợt chỉ trả thêm `mauBienBanHopLe` cho người có quyền quản lý thông báo. Đây là dữ liệu phục vụ nút tải PDF và trình ký, không mở API đọc hoặc sửa cấu hình mẫu. Cờ `canPrepare` và `canSubmit` cùng đi từ quyền manage, `canApproveSign` đi từ quyền approveSign.

Worker dùng quyền chuẩn ở những điểm kiểm trước khi gửi sang CA. Một lượt đã có biên nhận vẫn được tiếp tục nhận và lưu kết quả theo cơ chế hiện hữu, không tạo lệnh ký mới. Các kiểm tra PDF và chữ ký được giữ nguyên. Tệp thử và API mô phỏng không phải nghiệm thu CA thật.

## Các nhóm đã chuyển tiếp

- Phát hành dùng `dot.publish` khi ghi. Kiểm tra điều kiện và tiến độ cho `dot.manage` hoặc `dot.publish`. Giữ kiểm trạng thái, phiên bản, người nhận và nguồn.
- Tổng hợp phân công dùng `phanCongTongHop.manage` cho đọc/lập/sửa/trình, `confirm` cho Phó phòng xác nhận/trả lại, `sign` cho BGH ký/đối soát. Danh sách lọc trạng thái trước phân trang. Hồ sơ ký đọc lại quyền và phiên bản sau khi lấy metadata tệp. Đối soát ràng buộc tài khoản, user, request và step đã chấp thuận.
- Phân công khoa dùng `phanCongKhoa.manage` cho cả đọc và ghi, chỉ trong khoa do Trưởng khoa hiện hành phụ trách. Không mở rộng đơn vị con.
- Lớp trưởng dùng `bienBanLop.manage` cho đọc/soạn/ký bước 1. Sinh viên dùng `lichHop.readOwn` để xem lịch lớp của mình theo từng học kỳ. Không cấp đọc biên bản cho SV thường.
- GVCN dùng `lop.read` để xem lịch và biên bản trong lớp phụ trách, bàn giao hoặc lịch sử của mình. `bienBanLop.signGvcn` còn yêu cầu đúng GVCN đã chốt trên biên bản. GVCN cũ còn biên bản CHO_GVCN_KY do mình chịu trách nhiệm vẫn ACTIVE để hoàn tất việc ký; GV nhận bàn giao không ký thay. Người đã hết phân công và không còn việc ký mới là HISTORY_ONLY, không được ký, kể cả API, worker và policy tệp.
- Trưởng khoa dùng `baoCaoKhoa.signTruongKhoa` để đọc báo cáo chờ ký/đã gửi và ký bước 2 đúng khoa. Không được lập hoặc ký bước Thư ký.

## Nguồn vai trò động và menu

[Contributor SHCN](../../src/main/java/pbl6/ctsv/shcn/shared/access/ShcnContextualRoleContributor.java) đăng ký một bean cho SHCN. Contributor trả sự hiện diện vai trò, không cấp quyền. Foundation tiếp tục áp trần, template, công tắc và `HISTORY_ONLY` theo `chi_doc`.

- Sinh viên phải khớp liên kết user–hồ sơ SIS còn hiện diện. Lớp hiệu lực lấy theo học kỳ, ưu tiên phân lớp rèn luyện nếu có.
- Lớp trưởng phải có `phan_cong_lop.ma_chuc_vu_nguon=LT` đúng lớp/học kỳ và tài khoản liên kết còn hoạt động. Role IAM `shcn_lop_truong` không còn là bằng chứng nghiệp vụ.
- GVCN hiện hành lấy từ bản tổng hợp SHCN đang hiệu lực, khớp cán bộ nguồn còn phục vụ. Lịch sử lấy từ lịch đã phát hành có mã GVCN đã chốt. Việc ký còn treo ở CHO_GVCN_KY giữ vai trò ACTIVE cho người đã chốt còn phục vụ, kể cả đã bàn giao lớp; hết cả phân công và việc ký mới HISTORY_ONLY. Đọc bàn giao không cấp ký thay.
- Trưởng khoa lấy qua public `StaffReferenceSource.findServingStaff` với `TRUONG_KHOA`, đúng cán bộ đang liên kết, đúng đơn vị hiện hành và nhóm khoa nguồn `199`. Hồ sơ hưu trí, hết hiệu lực, vắng nguồn, người chỉ cùng khoa hoặc nhiều Trưởng khoa chưa phân định không được nhận quyền. [Reader](../../src/main/java/pbl6/ctsv/shcn/shared/access/ShcnFacultyHeadSource.java) yêu cầu snapshot staff/units đã xác minh. Việc thực tế có đủ dữ liệu chức vụ trên DEV vẫn cần đối chiếu SQL, không tự tạo chức vụ để chạy demo.

Các reader lấy gate nguồn trước khi đọc dữ liệu dùng để suy vai trò; cấu hình nguồn SHCN phải khớp nguồn của snapshot. Thiếu baseline hoặc nguồn mơ hồ trả 503 và không giả tạo quyền.

Menu hiện hành dùng `/api/shcn/lich-cua-toi/quyen` với cờ `xemLich`, `bienBanLop`, `baoCaoKhoa`, `kienNghi`, `dotSinhHoat`, `phanCongKhoa`, `phanCongTongHop`, `kyBaoCaoKhoa` và cờ trạng thái `vaiTroDongSanSang`. Các cờ được tính từ quyền và trách nhiệm hiện tại, không yêu cầu mã IAM cũ cho các vai trò đã chuyển. URL trực tiếp vẫn kiểm bằng API nghiệp vụ của đúng màn. Probe khoa không chạy kèm màn Đợt hoặc Tổng hợp.

SHCN giữ các URL `/shcn/**` và lớp bọc frontend hiện hành để nhánh Thư ký đang hoãn tiếp tục sử dụng. Chưa đăng ký khu vực giao diện mới `/quan-ly/shcn/**`, `/lop/shcn/**`, `/don-vi/shcn/**` trong `areaRegistry`; đây là chuyển đổi URL/shell riêng. Backend và contributor đã dùng public Authz. Không dùng việc chưa đổi URL làm lý do cấp role IAM cho GVCN/Lớp trưởng/Trưởng khoa.

Các marker `bienBanLop.read`, `prepare`, `signLopTruong` trong DTO nội bộ được suy từ `manage` và chỉ phục vụ scope/query cũ. Chúng không được gửi vào `checkDynamic`, không đọc grant IAM để cấp quyền cho vai trò đã chuyển. Mã Thư ký cũ còn tồn tại ở các nhánh đã ghi Hoãn.

SQL Server test, migration V127, tài khoản DEV có quyền chuẩn và CA thật vẫn cần kiểm trên môi trường được cấp phép. Không coi unit/mock hoặc Chrome chặn API là nghiệm thu các phần đó.

## Cách đọc bảng

Các mã trong bảng có tiền tố `shcn.`. “Hoặc” cho phép một nhánh đủ cả quyền lẫn điều kiện của chính nhánh đó. Chỉ cộng kết quả sau khi từng nhánh đã lọc đúng bản ghi. Mọi ca cho phép đều cần thử lại khi thiếu quyền và sau thu hồi. Cột cuối nêu thêm tình huống dễ cấp nhầm.

| Khu vực | Vai trò và nguồn xác minh | Cách kiểm |
|---|---|---|
| Quản lý | Chuyên viên `cv_ctsv`, Phó phòng `pho_truong_phong`, BGH dự kiến `pho_hieu_truong` | `checkManagement(userId, SHCN, mã)` và trạng thái hồ sơ, người ký nếu có |
| Lớp | Lớp trưởng từ [phân công theo lớp và kỳ](../../src/main/java/pbl6/ctsv/foundation/api/StudentReferenceSource.java), GVCN từ phân công SHCN có hiệu lực và người đã chốt trên lịch | Đối chiếu danh tính, lớp, kỳ và hồ sơ rồi `checkDynamic(LOP_TRUONG/GVCN, SHCN, mã)` với đúng vai trò |
| Cá nhân | Sinh viên có liên kết hồ sơ và thuộc lớp trong kỳ, bao gồm lớp trưởng đủ điều kiện | `checkDynamic(SINH_VIEN, SHCN, mã)` trong phạm vi lớp của sinh viên |
| Đơn vị | Trưởng khoa theo trách nhiệm đã xác minh tại đúng khoa | Dùng `checkDynamic(KHOA, SHCN, mã)` sau khi xác minh chức vụ và điều kiện nguồn qua public StaffReferenceSource. Không suy chức trách từ đơn vị công tác |

V127 tạm dùng `pho_hieu_truong` cho BGH. Giữ hai mã GVCN đã chọn theo hướng hỗ trợ lịch sử. `lop.read` và `lichHop.readOwn` là hai mã chỉ đọc. Các mã còn lại trong phạm vi chuyển có thao tác ghi hoặc ký.

## Các API đọc dùng chung

- [Kiến nghị](../../frontend/src/features/shcn/api/recommendations.ts) dùng tra cứu đợt đã phát hành riêng. Backend giới hạn trạng thái và nguồn học kỳ khi liệt kê và khi nhận ID trực tiếp.
- [Tổng hợp phân công](../../frontend/src/features/shcn/api/consolidated-assignments.ts) gọi tra cứu học kỳ. Quyền tổng hợp được tra cứu học kỳ khi lập hồ sơ mà không cần quyền sửa đợt. Tra cứu sinh viên vẫn yêu cầu quyền quản lý đợt.
- [Màn đợt](../../frontend/src/features/shcn/pages/RoundsPage.tsx) dùng chung cho nhiều tác vụ. API danh sách và chi tiết dùng chung phạm vi trạng thái và kiểu dữ liệu đã mô tả ở trên.
- Trong bảng, “đọc đợt theo việc” gồm `lichHop.manage`, `thongBaoDot.manage`, `thongBaoDot.approveSign` hoặc `dot.publish`, chỉ trong phạm vi cần cho tác vụ. “Đọc tổng hợp” gồm `phanCongTongHop.manage`, `phanCongTongHop.confirm` hoặc `phanCongTongHop.sign` theo trạng thái mà từng người được xem. “Đọc báo cáo” gồm `kienNghi.manage` khi đã gửi CTSV hoặc `baoCaoKhoa.signTruongKhoa` đúng khoa khi chờ Trưởng khoa ký hay đã gửi CTSV. Giữ riêng các kiểm tra hiện hành của Thư ký trên API dùng chung.

## Đối chiếu 92 phương thức và đường dẫn trong 13 controller

### Đợt sinh hoạt • `DotController`

| API hiện tại | Quyền mục tiêu | Điều kiện và tình huống kiểm tra |
|---|---|---|
| `GET /dot-sinh-hoat` | `dot.manage` hoặc đọc đợt theo việc | Lọc danh sách và tổng số trước phân trang. Thử người chỉ xử lý kiến nghị theo tra cứu hẹp ở trên. |
| `GET /dot-sinh-hoat/{dotId}` | `dot.manage` hoặc đọc đợt theo việc | Chỉ trả chi tiết phục vụ tác vụ. Phó phòng không có cờ sửa. |
| `GET /dot-sinh-hoat/{dotId}/doi-tuong` | `dot.manage` | Đúng đợt và phiên bản dữ liệu. Không cấp hàng loạt danh sách lớp cho người chỉ duyệt. |
| `POST /dot-sinh-hoat` | `dot.manage` | Học kỳ hợp lệ, có bản phân công hiệu lực, đủ GVCN, chưa có đợt mở trùng. Thử thiếu GVCN. |
| `PATCH /dot-sinh-hoat/{dotId}` | `dot.manage` | NHAP hoặc BI_TRA_LAI, chưa phát hành, đúng phiên bản, không đang xếp lịch. Thử thay học kỳ. |
| `DELETE /dot-sinh-hoat/{dotId}` | `dot.manage` | Chỉ NHAP, đúng If-Match, không đang xếp lịch. Thử xóa BI_TRA_LAI và bản đã đổi. |
| `GET /tra-cuu/hoc-ky` | `dot.manage` hoặc `phanCongTongHop.manage` | Tra cứu học kỳ cho đợt hoặc lập tổng hợp. Thử chỉ có quyền tổng hợp. Màn chỉ duyệt cần hỗ trợ lọc hoặc bỏ qua bộ lọc nếu thiếu quyền. |
| `GET /tra-cuu/nhom-lop` | `dot.manage` | Đúng học kỳ. Chặn người chỉ có quyền tổng hợp. |
| `GET /tra-cuu/lop-theo-ky` | `dot.manage` | Đúng nhóm và kỳ. Chặn người chỉ có quyền ký thông báo. |
| `GET /tra-cuu/sinh-vien-theo-ky` | `dot.manage` | Đúng lớp và kỳ. Thử người chỉ xử lý kiến nghị. |

### Mẫu biên bản • `MauController`

| API hiện tại | Quyền mục tiêu | Điều kiện và tình huống kiểm tra |
|---|---|---|
| `GET /tra-cuu/cau-truc-mau-bien-ban` | `dot.manage` | Chỉ trả cấu trúc mẫu, không suy ra quyền đọc biên bản thật. |
| `GET /dot-sinh-hoat/{dotId}/mau-bien-ban` | `dot.manage` | Đọc đúng mẫu của đợt. Mẫu đã khóa không có cờ sửa. |
| `PUT /dot-sinh-hoat/{dotId}/mau-bien-ban` | `dot.manage` | Đợt cho sửa, đúng phiên bản, mẫu chưa khóa, không đang xếp lịch. |
| `PATCH /dot-sinh-hoat/{dotId}/mau-bien-ban/hanh-chinh` | `dot.manage` | Mẫu đã tồn tại và chưa khóa, đúng phiên bản, kiểm trạng thái đợt. |
| `GET /dot-sinh-hoat/{dotId}/mau-bien-ban/xem-truoc-pdf` | `dot.manage` | Xem mẫu đã lưu. Kiểm lại quyền và phiên bản sau khi tạo PDF. |
| `POST /dot-sinh-hoat/{dotId}/mau-bien-ban/xem-truoc-pdf` | `dot.manage` | Xem bản gửi lên qua nhánh chuẩn bị. Thử thu hồi quyền trong khi tạo PDF. |

### Phân công tổng hợp • `PhanCongTongHopController`

| API hiện tại | Quyền mục tiêu | Điều kiện và tình huống kiểm tra |
|---|---|---|
| `GET /phan-cong-tong-hop/nam-hoc` | Đọc tổng hợp | Trả năm học phục vụ tra cứu, không mở quyền lập danh sách. |
| `GET /phan-cong-tong-hop/tinh-hinh-khoa` | Đọc tổng hợp | Giới hạn theo năm và thông tin cần đối chiếu khi duyệt. |
| `GET /phan-cong-tong-hop` | Đọc tổng hợp | Lọc theo vai trò trước phân trang, không lộ nháp qua tổng số. |
| `GET /phan-cong-tong-hop/{id}` | Đọc tổng hợp | Đúng bản tổng hợp được xem. Thử truy cập trực tiếp nháp ngoài phạm vi. |
| `GET /phan-cong-tong-hop/{id}/chi-tiet-lop` | Đọc tổng hợp | Cùng điều kiện với bản cha. Thử thay ID bản tổng hợp. |
| `POST /phan-cong-tong-hop` | `phanCongTongHop.manage` | Đúng năm, nguồn kế thừa hợp lệ. Chặn người chỉ xác nhận. |
| `PUT /phan-cong-tong-hop/{id}` | `phanCongTongHop.manage` | Đúng phiên bản nháp. Thử sửa sau khi trình. |
| `POST /phan-cong-tong-hop/{id}/dong-bo-khoa` | `phanCongTongHop.manage` | Đồng bộ nguồn khoa cho nháp hợp lệ. Thử nguồn thay đổi. |
| `DELETE /phan-cong-tong-hop/{id}` | `phanCongTongHop.manage` | Chỉ xóa bản nháp đủ điều kiện, đúng phiên bản. |
| `POST /phan-cong-tong-hop/{id}/trinh-pho-phong` | `phanCongTongHop.manage` | Đủ dữ liệu và PDF đúng bản đã xem. Thử dữ liệu thay đổi sau xem trước. |
| `POST /phan-cong-tong-hop/{id}/xem-truoc-pdf` | `phanCongTongHop.manage` | Tạo PDF từ nháp đủ điều kiện. Phó phòng chỉ được đọc PDF đã trình. |
| `POST /phan-cong-tong-hop/{id}/xac-nhan` | `phanCongTongHop.confirm` | CHO_PHO_PHONG_XAC_NHAN, đúng phiên bản. Chuyên viên thuần bị chặn. |
| `POST /phan-cong-tong-hop/{id}/tra-lai` | `phanCongTongHop.confirm` | Đúng bước xác nhận, đúng phiên bản và lý do. Thử trả lại lần hai. |
| `GET /phan-cong-tong-hop/{id}/ho-so-ky` | Đọc tổng hợp | Đúng hồ sơ và tài liệu. Chỉ hiện hành động ký cho người đủ điều kiện. |
| `POST /phan-cong-tong-hop/{id}/ky-so` | `phanCongTongHop.sign` | CHO_BGH_KY, đúng người và tài liệu. Chặn Phó phòng thuần. |
| `POST /phan-cong-tong-hop/{id}/ky-so/doi-soat` | `phanCongTongHop.sign` | Đúng người và yêu cầu ký đang cần đối soát. Không tạo lần ký mới. |

### Lịch họp • `LichHopController`

| API hiện tại | Quyền mục tiêu | Điều kiện và tình huống kiểm tra |
|---|---|---|
| `GET /dot-sinh-hoat/{dotId}/lich-hop` | `lichHop.manage` hoặc `thongBaoDot.approveSign` | Đúng đợt. Phó phòng xem lịch phục vụ duyệt, không có cờ chỉnh lịch. |
| `POST /dot-sinh-hoat/{dotId}/xep-lich` | `lichHop.manage` | Đợt được sửa, chưa có lượt xếp đang chạy. Thử gửi hai lần. |
| `POST /dot-sinh-hoat/{dotId}/xep-lich/chay-lai-loi` | `lichHop.manage` | Đúng đợt và tập lịch lỗi hoặc chưa xếp. Giữ lịch đã xếp. |
| `PUT /dot-sinh-hoat/{dotId}/lich-hop/{lichHopId}` | `lichHop.manage` | Lịch thuộc đợt, kiểm phiên bản và xung đột phòng, giảng viên. Thử ID lịch đợt khác. |
| `GET /dot-sinh-hoat/{dotId}/phong-trong` | `lichHop.manage` | Đúng đợt, lịch và khoảng thời gian. Đề xuất giới hạn tra cứu phục vụ xếp lịch cho người xếp. |

### Thông báo đợt • `ThongBaoDotController`

| API hiện tại | Quyền mục tiêu | Điều kiện và tình huống kiểm tra |
|---|---|---|
| `GET /dot-sinh-hoat/{dotId}/thong-bao` | `thongBaoDot.manage` hoặc `thongBaoDot.approveSign` | Đúng đợt và bản được xem. Kiểm riêng cờ chuẩn bị, trình và duyệt. |
| `POST /dot-sinh-hoat/{dotId}/thong-bao` | `thongBaoDot.manage` | Đợt được sửa, mẫu hợp lệ, đã xếp đủ lịch, PDF đạt điều kiện. Chặn Phó phòng thuần. |
| `DELETE /dot-sinh-hoat/{dotId}/thong-bao/{id}` | `thongBaoDot.manage` | Đúng bản nháp thuộc đợt và If-Match. Thử xóa bản đã trình. |
| `POST /dot-sinh-hoat/{dotId}/thong-bao/{id}/trinh-pho-phong` | `thongBaoDot.manage` | Đã xem PDF, lịch chưa đổi, bản hiện hành và đúng phiên bản. |
| `GET /dot-sinh-hoat/{dotId}/lich-hop/xuat-excel` | `thongBaoDot.manage` | Xuất lịch phục vụ chuẩn bị thông báo. Từ chối nếu chỉ có quyền xếp lịch hoặc duyệt. |
| `GET /dot-sinh-hoat/{dotId}/thong-bao/{id}/ho-so-ky` | `thongBaoDot.manage` hoặc `thongBaoDot.approveSign` | Đúng thông báo thuộc đợt, bản PDF được xem. Không suy ra quyền ký từ quyền đọc. |
| `POST /dot-sinh-hoat/{dotId}/thong-bao/{id}/duyet-ky` | `thongBaoDot.approveSign` | Đúng bước chờ Phó phòng, đúng người và bản trình. Chặn Chuyên viên thuần. |
| `POST /dot-sinh-hoat/{dotId}/thong-bao/{id}/tra-lai` | `thongBaoDot.approveSign` | Đúng bước, lý do và phiên bản. Thử trả bản đã ký. |
| `POST /dot-sinh-hoat/{dotId}/thong-bao/{id}/doi-soat-ky` | `thongBaoDot.approveSign` | Đúng yêu cầu ký và người đã xác nhận, không tạo lượt ký mới. |

### Phát hành • `PhatHanhDotController`

| API hiện tại | Quyền mục tiêu | Điều kiện và tình huống kiểm tra |
|---|---|---|
| `GET /dot-sinh-hoat/{dotId}/kiem-tra-phat-hanh` | `dot.manage` hoặc `dot.publish` | Kiểm điều kiện, không ghi dữ liệu. Người chỉ quản lý đợt không có cờ phát hành. |
| `POST /dot-sinh-hoat/{dotId}/phat-hanh` | `dot.publish` | DA_DUYET_KY, đúng phiên bản, thông báo đã ký, đủ người nhận theo quy tắc. Thử thiếu hoặc trùng lớp trưởng và gửi lặp. |
| `GET /dot-sinh-hoat/{dotId}/tien-do-thong-bao` | `dot.manage` hoặc `dot.publish` | Chỉ tiến độ của đợt, lọc theo khoa và lớp. Thử chỉ có quyền duyệt thông báo. |

### Kiến nghị • `KienNghiController`

| API hiện tại | Quyền mục tiêu | Điều kiện và tình huống kiểm tra |
|---|---|---|
| `GET /tra-cuu/dot-da-phat-hanh` | `kienNghi.manage` | Chỉ trả `id`, `tenDot` của đợt đã phát hành, ID giảm dần. Thử gửi bộ lọc trạng thái khác và dùng tài khoản chỉ có quyền cũ. |
| `GET /tra-cuu/don-vi-xu-ly` | `kienNghi.manage` | Đơn vị xử lý thuộc nguồn hợp lệ. Không mở quyền sửa đợt. |
| `GET /dot-sinh-hoat/{dotId}/tiep-nhan-bao-cao-khoa` | `kienNghi.manage` | Đúng đợt, chỉ nhận nội dung báo cáo hoàn tất đã gửi CTSV. |
| `GET /dot-sinh-hoat/{dotId}/kien-nghi` | `kienNghi.manage` | Đúng đợt và tập kiến nghị được gửi. Kiểm tổng số sau lọc. |
| `PUT /dot-sinh-hoat/{dotId}/kien-nghi/gan-don-vi` | `kienNghi.manage` | Kiểm từng kiến nghị và đơn vị hợp lệ. Thử danh sách lẫn ID của đợt khác. |
| `POST /dot-sinh-hoat/{dotId}/kien-nghi/gop` | `kienNghi.manage` | Các bản gốc đủ điều kiện và cùng đợt. Thử gộp lại bản đã gộp. |
| `PATCH /dot-sinh-hoat/{dotId}/kien-nghi/{tongHopId}` | `kienNghi.manage` | Bản tổng hợp thuộc đúng đợt, dữ liệu còn hợp lệ. Thử thay ID. |
| `POST /dot-sinh-hoat/{dotId}/kien-nghi/{tongHopId}/tach-gop` | `kienNghi.manage` | Đúng nhóm đã gộp. Thử tách lần hai. |
| `GET /dot-sinh-hoat/{dotId}/kien-nghi/xuat-excel` | `kienNghi.manage` | Cùng tập dữ liệu với danh sách. Thử thu hồi quyền trước khi xuất. |

### Lịch cá nhân • `XemLichController`

| API hiện tại | Quyền mục tiêu | Điều kiện và tình huống kiểm tra |
|---|---|---|
| `GET /lich-cua-toi` | `lichHop.readOwn` hoặc `lop.read` | Lịch đã phát hành. SV và lớp trưởng theo lớp trong kỳ. GVCN theo lịch chốt, lịch sử hoặc bàn giao hợp lệ. Thử sai kỳ. |
| `GET /lich-cua-toi/quyen` | Danh tính CTSV, tính riêng từng cờ | Người không liên quan nhận 200 với các cờ tắt. Không đòi quyền xem lịch để kiểm cờ Kiến nghị. Bỏ phụ thuộc API này khi toàn bộ menu đã chuyển. |

### Biên bản lớp • `BienBanLopController`

| API hiện tại | Quyền mục tiêu | Điều kiện và tình huống kiểm tra |
|---|---|---|
| `GET /bien-ban-lop` | `bienBanLop.manage` hoặc `lop.read` | Lớp trưởng theo lớp và kỳ, GVCN theo hồ sơ được giao hoặc được đọc. Lọc cả tổng số. Chặn SV thường và Chuyên viên thuần. |
| `GET /bien-ban-lop/theo-lich/{lichHopId}` | `bienBanLop.manage` hoặc `lop.read` | Đúng lịch đã phát hành. Đọc lịch sử và bàn giao theo hợp đồng. Thử ID lịch lớp khác. |
| `PUT /bien-ban-lop/theo-lich/{lichHopId}` | `bienBanLop.manage` | Lớp trưởng đúng lớp và kỳ, CHUA_LAP hoặc DANG_SOAN, đợt đã phát hành. GVCN không được sửa. |

### Ký biên bản lớp • `BienBanSigningController`

| API hiện tại | Quyền mục tiêu | Điều kiện và tình huống kiểm tra |
|---|---|---|
| `POST /bien-ban-lop/{id}/xem-truoc-pdf` | `bienBanLop.manage` | Lớp trưởng đúng lớp và kỳ, nháp đã lưu, đúng phiên bản. Chặn GVCN. |
| `POST /bien-ban-lop/{id}/lop-truong-ky` | `bienBanLop.manage` | Đúng lớp trưởng và bước 1, khớp PDF đã xem. Thử thay nội dung sau xem trước. |
| `POST /bien-ban-lop/{id}/gvcn-ky` | `bienBanLop.signGvcn` | CHO_GVCN_KY, đợt đã phát hành, đúng GVCN được chốt trên lịch và người ký đã ghi. GVCN mới nhận bàn giao không ký thay. |
| `GET /bien-ban-lop/{id}/ho-so-ky` | `bienBanLop.manage` hoặc `lop.read` | Dùng cùng phạm vi với biên bản. Không cho phép ký dựa vào quyền xem. |
| `POST /bien-ban-lop/{id}/doi-soat-ky` | `bienBanLop.manage` hoặc `bienBanLop.signGvcn` | Đúng người của lần ký, theo bước 1 hoặc 2 tương ứng. Không đổi người và không ký lại. |

### Phân công khoa • `PhanCongKhoaController`

| API hiện tại | Quyền mục tiêu | Điều kiện và tình huống kiểm tra |
|---|---|---|
| `GET /khoa/pham-vi` | `phanCongKhoa.manage` | Chỉ trả khoa được giao. Từ chối suy quyền từ đơn vị làm việc. |
| `GET /khoa/chuong-trinh` | Đã rút theo yêu cầu 24/12/2026 | Phân công cấp khoa không dùng ngành/CTĐT. Lookup cũ trả 404; `/khoa/lop` bỏ `chuongTrinhId`. |
| `GET /khoa/lop` | `phanCongKhoa.manage` | Lớp thuộc đúng khoa và năm. Thử đổi mã khoa. |
| `GET /khoa/giang-vien` | `phanCongKhoa.manage` | Cùng nguồn, khoa, còn hiện diện. Loại cán bộ có cờ nghỉ hưu hoặc hết hiệu lực bằng 1. |
| `GET /khoa/phan-cong` | `phanCongKhoa.manage` | Danh sách trong phạm vi khoa, lọc trước khi đếm. |
| `POST /khoa/phan-cong` | `phanCongKhoa.manage` | Đúng khoa và năm, nguồn kế thừa hợp lệ. Thử kế thừa khoa khác. |
| `GET /khoa/phan-cong/{danhSachId}` | `phanCongKhoa.manage` | Đọc theo khoa của danh sách lưu trong DB. Thử ID khoa khác. |
| `DELETE /khoa/phan-cong/{danhSachId}` | `phanCongKhoa.manage` | Bản NHAP đúng khoa và phiên bản. Thử xóa sau gửi. |
| `PUT /khoa/phan-cong/{danhSachId}` | `phanCongKhoa.manage` | Bản NHAP, kiểm từng lớp và cán bộ khi lưu. Thử cán bộ đã hết hiệu lực. |
| `GET /khoa/nam-hoc` | `phanCongKhoa.manage` | Năm học phục vụ phân công, chỉ khi có trách nhiệm khoa. |
| `POST /khoa/phan-cong/{danhSachId}/gui-chuyen-vien` | `phanCongKhoa.manage` | Đúng khoa, NHAP, phiên bản và đủ phân công. Kiểm lại GVCN trước khi gửi. |

### Báo cáo khoa • `BaoCaoKhoaController`

| API hiện tại | Quyền mục tiêu | Điều kiện và tình huống kiểm tra |
|---|---|---|
| `GET /bao-cao-khoa/ngu-canh` | Đọc báo cáo | Đợt đã phát hành, lọc cả danh sách chọn theo vai trò. Không cần đọc biên bản lớp. |
| `GET /dot-sinh-hoat/{dotId}/bao-cao-khoa/tien-do` | Đọc báo cáo | Kiểm trạng thái báo cáo trước khi trả tiến độ. Không lộ số lớp của báo cáo chưa được xem. |
| `GET /dot-sinh-hoat/{dotId}/bao-cao-khoa` | Đọc báo cáo | Đúng đợt và khoa. Trưởng khoa không xem nháp, Chuyên viên không xem bản chờ ký. |
| `POST /dot-sinh-hoat/{dotId}/bao-cao-khoa` | Hoãn | Giữ nguyên xử lý tạo báo cáo. |
| `PUT /bao-cao-khoa/{id}` | Hoãn | Giữ nguyên xử lý cập nhật báo cáo. |
| `GET /bao-cao-khoa/{id}/kien-nghi` | Đọc báo cáo | Đúng báo cáo cha. Thử trường hợp báo cáo chưa gửi CTSV với Chuyên viên. |
| `GET /bao-cao-khoa/{id}/kien-nghi-goc` | Đọc báo cáo | Tên đường dẫn thứ hai của cùng thao tác. Áp dụng cùng kiểm tra như đường dẫn chính. |
| `PATCH /bao-cao-khoa/{id}/kien-nghi` | Hoãn | Giữ nguyên xử lý kiến nghị trong bản dự thảo. |

### Ký báo cáo khoa • `BaoCaoKhoaSigningController`

| API hiện tại | Quyền mục tiêu | Điều kiện và tình huống kiểm tra |
|---|---|---|
| `POST /bao-cao-khoa/{id}/xem-truoc-pdf` | Hoãn | Giữ nguyên xử lý tạo PDF. |
| `POST /bao-cao-khoa/{id}/thu-ky-ky` | Hoãn | Giữ nguyên bước ký đầu tiên. |
| `POST /bao-cao-khoa/{id}/truong-khoa-ky` | `baoCaoKhoa.signTruongKhoa` | Đúng trách nhiệm và khoa, CHO_TRUONG_KHOA_KY, đúng bước 2, hai người ký phân biệt. |
| `GET /bao-cao-khoa/{id}/ho-so-ky` | Đọc báo cáo | Hồ sơ ký và tệp có cùng phạm vi với báo cáo. Thử tải khi chưa tới bước Trưởng khoa. |
| `POST /bao-cao-khoa/{id}/doi-soat-ky` | `baoCaoKhoa.signTruongKhoa` | Riêng bước 2, kiểm đúng người và lần ký. Giữ nguyên bước 1. |

## Kiểm tra ngoài controller

- **Tải tệp** qua `GET /api/ctsv/tep/{id}/noi-dung`. Bốn lớp `Shcn*FileReadPolicy` phải theo đúng quyền đọc và phạm vi của tổng hợp, thông báo, biên bản lớp và báo cáo khoa. Thử tải bằng ID sau khi thu hồi quyền, dùng tài khoản từng tải lên, Chuyên viên chỉ được xem báo cáo hoàn tất và Chuyên viên kiêm GVCN chỉ được xem biên bản lớp được giao.
- **Việc chạy nền** gồm xếp lịch và bốn luồng ký. Tại [LichHopService](../../src/main/java/pbl6/ctsv/shcn/lichhop/service/LichHopService.java), kiểm lại `shcn.lichHop.manage` của người gửi khi tác vụ chạy. Với `BghSigningWorker`, `PhoPhongSigningWorker`, `BienBanSigningWorker` và bước 2 của `BaoCaoKhoaSigningWorker`, kiểm người, quyền, đối tượng và bước trước khi gửi yêu cầu ký mới. Giữ luồng đối soát cùng yêu cầu đã gửi, không tự ký lại.
- **Menu** hiện hành lấy cờ từ `GET /api/shcn/lich-cua-toi/quyen`. Bootstrap Authz `GET /api/ctsv/nen-tang/toi/quyen-han` đồng thời nhận quan hệ từ contributor cho các khu vực động; URL giao diện mới chưa chuyển. SHCN báo quan hệ động qua [SubsystemContextualRoleContributor](../../src/main/java/pbl6/ctsv/foundation/api/SubsystemContextualRoleContributor.java). Khi chỉ còn lịch sử, GVCN có `shcn.lop.read` mà không có quyền ký trong menu. Nếu GVCN cũ còn được ký tiếp một biên bản mở theo [quy tắc bàn giao](xem-lich-api.md), phải ghi nhận công việc đó và giới hạn ký đúng biên bản. Lớp trưởng hết nhiệm vụ có thể còn xem lịch theo tư cách sinh viên.
- **Tài khoản thử** dùng dữ liệu tổng hợp. Thử người chỉ có vai trò cũ, chỉ có quyền chuẩn, chỉ có quyền duyệt, bị thu hồi, bị tắt quyền, có hai lượt cấp với một lượt bị từ chối, hai khoa, hai lớp và hai kỳ. Đối chiếu menu, truy cập trực tiếp, thao tác ghi, tệp và kết quả lưu trên cùng tình huống.

## Tiêu chí hoàn tất nhóm đợt

| Tình huống cần thử | Kết quả mong đợi |
|---|---|
| Chuyên viên chỉ có `shcn.dot.manage`, dữ liệu hợp lệ | Tạo nháp thành công, đọc lại được, `X-SHCN-Can-Prepare` đúng. Không được phát hành, xếp lịch hoặc duyệt ký. |
| Chỉ có role cũ hoặc tài khoản quản trị không có quyền nghiệp vụ | Không tạo được đợt qua cả đường dẫn mới và đường cũ còn phục vụ. Không có bản ghi mới. |
| Phó phòng chỉ có `shcn.thongBaoDot.approveSign` | Mở được đợt, lịch và tài liệu cần duyệt. Không sửa đợt, thay mẫu hoặc xuất Excel lịch. |
| Chỉ có quyền Kiến nghị hoặc chỉ có quyền Tổng hợp | Chọn được đợt đã phát hành hoặc học kỳ tương ứng. Không sửa đợt hay tra cứu danh sách sinh viên. |
| Người có quyền gửi phiên bản cũ | Giữ phản hồi 409 khi sửa và 412 khi xóa đợt bằng If-Match cũ. Dữ liệu không đổi. |
| Quyền bị thu hồi trong lúc tạo PDF mẫu | Lần kiểm lại từ chối trả tệp. |


Kết quả thực thi và các gate SQL/DEV/CA chưa xác minh nằm tại [bàn giao kiểm thử](authz-verification-20261223.md).


Đã tách lỗi nguồn khỏi quyền quản lý khi dựng menu. Khi nguồn chưa xác minh được, các menu quản lý vẫn theo Authz mới nhất, còn nhóm động chưa xác minh có cờ false. Xem [hợp đồng và bằng chứng sửa menu](authz-menu-source-isolation-20261223.md).
