# Dùng dữ liệu đang có để kiểm phân quyền SHCN — 23/12/2026

> Cập nhật sau owner migrate và yêu cầu triển khai: đã hoàn tất tài khoản SIS đủ điều kiện và các lượt quản lý được duyệt trên V127. [Trạng thái DEV hiện tại và cách đăng nhập](authz-rollout-20261223.md). Các số 0/V113 bên dưới mô tả lần đọc trước triển khai; phần phân công SHCN vẫn chưa được lập theo lựa chọn cuối của owner.

Owner xác nhận dùng dữ liệu hiện có trong `ctsv_dev`. Không tạo thêm bộ seed/fixture, không chép LT từ kỳ cũ sang kỳ mới, không migration. Thư ký khoa tiếp tục hoãn.

Lượt này chỉ đọc SQL trên `DEV2022/ctsv_dev`, đối chiếu source và contract hiện hành. Các lớp dưới đây là ví dụ quan hệ nguồn đã có, chưa phải phân công SHCN đã có hiệu lực hoặc quyết định gắn tài khoản DEV vào người trong hồ sơ.

## 1. Dữ liệu hiện có dùng được

Kỳ `2520` đã có 395 phân công LT toàn nguồn, trong đó 39 ở Khoa CNTT `102`. Đối chiếu thêm danh sách CVHT/GVCN có 394 dòng lớp–kỳ vừa có GVCN nguồn vừa có LT khớp lớp hiệu lực. Số 394 là giao với danh sách CVHT/GVCN, không thay tổng 395 phân công LT. Không cần bổ sung LT mới để rà soát dữ liệu kỳ này.

Ba ví dụ cùng Khoa CNTT, tất cả còn hiện diện đúng nguồn:

| Học kỳ | Mã lớp | Tên lớp | Mã GVCN trong nguồn | Hồ sơ cán bộ CTSV / ID SIS | Hồ sơ LT CTSV / ID SIS | Hồ sơ SV thường có thể đối chiếu CTSV / ID SIS |
|---|---|---|---|---|---|---|
| 2520 | 1022301 | 23T_DT1 | 10960 | 1765 / 101 | 10131 / 2741 | 10102 / 2712 |
| 2520 | 1232205 | 22PFIEV3 | 10253 | 1757 / 93 | 25341 / 17951 | 25342 / 17952 |
| 2520 | 1232305 | 23PFIEV3 | 10125 | 1749 / 85 | 25594 / 18204 | 25508 / 18118 |

Cả ba cán bộ trên hiện còn phục vụ và thuộc đúng đơn vị `102`. LT được kiểm theo đúng kỳ `2520`, mã nguồn nhị phân chính xác `LT` và lớp hiệu lực: ưu tiên `phan_lop_ren_luyen` của kỳ, nếu không có mới dùng lớp hiện tại trong hồ sơ. Không lấy chức vụ của kỳ này làm căn cứ cho kỳ khác.

Khoa CNTT hiện có một Trưởng khoa đủ điều kiện: mã cán bộ `11333`, hồ sơ CTSV `1769`, ID SIS `105`, đơn vị CTSV `153`, mã đơn vị `102`, chức vụ `CV1209`. Kết quả này xác minh chức trách hiện tại; không chứng minh ai giữ chức trong kỳ 2520 trước đây.

Tên, MSSV và chi tiết đối chiếu nằm trong bằng chứng local, không cần đưa thông tin định danh sinh viên vào tài liệu theo Git:

- [39 LT CNTT kỳ 2520](../../target/shcn-source-audit-20261223/existing_cntt_leaders.json).
- [Ba GVCN nguồn và điều kiện cán bộ hiện tại](../../target/shcn-source-audit-20261223/existing_cntt_homeroom.json).
- [LT và một số SV cùng ba lớp](../../target/shcn-source-audit-20261223/existing_cntt_students.json).
- [Thống kê quan hệ theo học kỳ](../../target/shcn-source-audit-20261223/existing_class_coverage.json).

Các ID CTSV chỉ đúng với lần đọc này. Khi thao tác sau đó phải đọc lại hồ sơ theo `DEV-SIS-SYNC` và ID nguồn, không coi PK CTSV sẽ giữ nguyên sau reseed.

## 2. Dữ liệu nguồn đủ chưa đồng nghĩa tài khoản dùng được SHCN

| Lớp dữ liệu | Kết quả thực tế | Ý nghĩa |
|---|---|---|
| Hồ sơ SIS, lớp, học kỳ, LT | Đã có, có thể chọn các ví dụ kỳ 2520 | Có căn cứ nghiệp vụ sẵn, không cần tạo giả |
| Liên kết Auth đến nguồn DEV-SIS-SYNC | 0 liên kết đang mở | Tài khoản chưa được xác minh với hồ sơ của bộ nguồn này |
| Hồ sơ SIS gắn người dùng Foundation | 0 cán bộ, 0 sinh viên | Chưa suy được Trưởng khoa/GVCN/LT/SV cho các tài khoản đang có |
| Catalog permission SHCN | 0/15 mã đã chốt | Bản code Authz mới chưa có dữ liệu cấu hình quyền tương ứng trong DB |
| Lượt cấp chuẩn SHCN | 0 | CV/Phó phòng/BGH mới chỉ có lượt legacy, chưa dùng được nhánh quản lý chuẩn |
| Nghiệp vụ SHCN | Cả 14 bảng trống | Chưa có phân công SHCN hiệu lực, đợt, lịch hoặc biên bản để thử thao tác thực tế |

Auth chỉ còn hai liên kết đang mở đến nguồn cũ `SIS_MOCK`: một cán bộ của `dev.chuyenvien`, một sinh viên của `dev.sinhvien`. Chúng không phải liên kết hồ sơ `DEV-SIS-SYNC` mới. [Bằng chứng liên kết Auth](../../target/shcn-source-audit-20261223/existing_auth_profile_links.json).

`dev.giangvien`, `dev.truongkhoa`, `dev.loptruong`, `dev.shcn.sinhvien` đang có danh tính nhưng chưa gắn hồ sơ SIS. Tên tài khoản không đủ để suy ra người tương ứng. `dev.sinhvien` đã có hồ sơ sinh viên local; API Foundation không cho thay hồ sơ sinh viên đã gắn bằng hồ sơ SIS khác. Không dùng tài khoản này làm lựa chọn gắn mới mặc định.

Thông tin GVCN của `phan_cong_co_van_lop` là dữ liệu tham chiếu. Theo code SHCN hiện tại, vai trò GVCN để làm việc đến từ bản tổng hợp SHCN `CO_HIEU_LUC`, hoặc trách nhiệm ký riêng còn tồn tại. Không có bản đó thì riêng việc có `HoSoGVCNID` trong SIS chưa mở được quyền SHCN. SHCN cũng cho phân công cán bộ đủ điều kiện cùng Khoa qua quy trình hiện hành; không bắt mọi lớp phải có sẵn GVCN trong SIS. [Quy tắc chọn cán bộ](staff-unit-lookup-20261218.md).

## 3. Trình tự dùng dữ liệu này khi triển khai được môi trường

Đây là thứ tự thao tác sau này, **chưa thực hiện các bước ghi** trong lượt rà soát này.

1. Đối chiếu đúng người dùng với hồ sơ đã có. Nếu cần bổ sung liên kết cho tài khoản chưa có hồ sơ loại tương ứng, dùng API Auth xác minh nguồn trước, rồi API Foundation gắn hồ sơ; không UPDATE thẳng một phía.
2. Hoàn tất triển khai catalog và lượt cấp chuẩn cho nhóm quản lý. DB đang V113, V122 chưa áp; cần rà toàn bộ chuỗi migration pending riêng khi owner cho phép. Hiện yêu cầu không migration nên chưa thực hiện bước này, không chèn tay catalog để thay thế.
3. Dùng các lớp/cán bộ đã có để làm quy trình phân công SHCN thật qua ứng dụng. Phân công nguồn và phân công SHCN là hai dữ liệu khác nhau. Nếu cần thử GVCN, phải có bản SHCN hiệu lực hoặc trách nhiệm ký hợp lệ; không INSERT fixture để giả trạng thái.
4. Khi đã có đợt/lịch/biên bản nghiệp vụ, kiểm bằng tài khoản thật đã liên kết: người đúng lớp/Khoa được thao tác trong phạm vi; SV thường không đọc biên bản; người khác lớp bị chặn; GVCN lịch sử chỉ đọc, không ký.

Không cần API mới chỉ để gắn hồ sơ. Các API hiện có cần dùng đúng đối tượng và ETag:

| Bước | API hiện hành | Ràng buộc |
|---|---|---|
| Đọc tài khoản Auth | `GET /api/xac-thuc/tai-khoan/{accountId}` | UUID tài khoản; quyền quản trị Auth cần thiết |
| Xác minh liên kết nguồn Auth | `PATCH /api/xac-thuc/tai-khoan/{accountId}` | `If-Match` từ tài khoản Auth; body `profileLinks` gồm `sourceSystem`, `profileType`, `sourceId` |
| Đọc danh tính Foundation | `GET /api/ctsv/nen-tang/quan-tri/phan-quyen/nguoi-dung/{userId}` | ID danh tính; lấy ETag mới sau bước Auth |
| Gắn hồ sơ lần đầu | `PATCH /api/ctsv/nen-tang/quan-tri/phan-quyen/nguoi-dung/{userId}` | `If-Match` của danh tính; `profiles: [{profileType, profileId}]` và `reason`; hồ sơ phải khớp liên kết Auth đã xác minh |

`sourceId` là `ma_dinh_danh_ben_ngoai`/ID SIS, còn `profileId` là PK hồ sơ CTSV. Ví dụ hồ sơ GVCN `10125` có `sourceId="85"`, `profileId="1749"`; không dùng mã cán bộ `10125` thay cho hai ID đó. `profileType` nhận `staff` hoặc `student`.

PATCH Auth cập nhật tập liên kết và thu hồi phiên theo cơ chế hiện có; phải bảo toàn các liên kết khác còn hợp lệ, lấy lại trạng thái thay vì ghi đè bằng danh sách thiếu. API `hoan-tat` của Quản lý người dùng chỉ hoàn thành tài khoản `INCOMPLETE` và các liên kết đã được Auth xác minh, không phải API tùy ý đổi người của tài khoản. Không đổi mật khẩu, không chuyển hồ sơ đã gắn, không cấp role động bằng grant trực tiếp.

Nguồn contract: [AuthController](../../src/main/java/pbl6/ctsv/auth/AuthController.java), [AuthAdministration](../../src/main/java/pbl6/ctsv/auth/AuthAdministration.java), [AuthzIdentityAdminController](../../src/main/java/pbl6/ctsv/foundation/authz/admin/AuthzIdentityAdminController.java), [AuthzIdentityAdminService](../../src/main/java/pbl6/ctsv/foundation/authz/admin/AuthzIdentityAdminService.java), [UserAdminService](../../src/main/java/pbl6/ctsv/foundation/authz/admin/UserAdminService.java).

## 4. Kết quả và giới hạn

Đã thực thi SELECT trên DB DEV thật để tìm quan hệ hiện có và đọc code kiểm ràng buộc API. Các truy vấn bổ sung ở `target/shcn-source-audit-20261223/08-ExistingRelations.ps1` và `09-ExistingCnttDetails.ps1`, kèm SQL/JSON theo từng truy vấn. Truy vấn đối chiếu Auth đã chỉ rõ collation nhị phân do hai module dùng collation khác nhau; không đổi schema hoặc collation DB.

Đọc lại cuối lượt vẫn có 113 dòng Flyway, 0 permission/lượt chuẩn/liên kết hồ sơ SHCN mới, 27 checkpoint sạch cùng epoch và CT version 3. [Trạng thái DB cuối lượt](../../target/shcn-source-audit-20261223/existing_data_final_state.json), [đối chiếu ID/quan hệ và đường dẫn tài liệu](../../target/shcn-source-audit-20261223/existing-data-verification.json). Đây là kiểm dữ liệu và tài liệu, không phải test phân quyền qua API.

Đã xác định dữ liệu nguồn có thể dùng ngay để đối chiếu. Chưa kiểm luồng thao tác SHCN bằng API/menu thật vì các điều kiện môi trường phía trên còn thiếu. Không seed thêm, không ghi DB, không migration, không tự gắn tài khoản, không ký CA, không thay cơ chế Thư ký khoa.
