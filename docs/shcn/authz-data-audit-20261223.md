# Rà soát dữ liệu thật phục vụ phân quyền SHCN — 23/12/2026

> Báo cáo này giữ số liệu trước triển khai. Sau khi owner migrate V127, đã tạo 19.893 tài khoản SIS đủ điều kiện, cấp các lượt quản lý được duyệt và kiểm HTTPS/Chrome thật. Xem [bàn giao DEV hiện tại](authz-rollout-20261223.md).

Đã truy vấn SELECT trực tiếp trên `DEV2022/sis_dev` và `DEV2022/ctsv_dev`. Lượt đọc cuối lúc 18:50:04 23/12/2026 (UTC+7). Xác minh instance DEV2022, đúng DB, owner hiện tại, compatibility 160, collation Vietnamese_100_CI_AS_SC và marker DEV. Cấu hình issuer đang lưu là `https://127.0.0.1:8443`, khớp 17 danh tính trong DB; FE port 5173.

Lượt này chỉ kiểm dữ liệu. **Không migration, seed, tạo/liên kết tài khoản, cấp quyền hoặc thay phân công.** Không đọc mật khẩu, hash mật khẩu hoặc token; không đăng nhập vì đăng nhập có thể phát sinh ghi trạng thái. Thư ký khoa tiếp tục hoãn.

## Kết quả chính

Dữ liệu SIS cần cho SHCN đã được đưa sang CTSV. Chưa có liên kết từ các tài khoản DEV vào hồ sơ SIS mới; chưa có catalog/lượt cấp chuẩn SHCN và chưa có hồ sơ nghiệp vụ SHCN.

| Nội dung | Kết quả đọc được | Ảnh hưởng với bản Authz mới |
|---|---|---|
| Đồng bộ | 27/27 tài nguyên có checkpoint, cùng epoch, không dirty, không lỗi gần nhất, không có lượt RUNNING | Đầu vào đã có baseline; chưa cần chạy lại seed chỉ vì menu thiếu |
| Cán bộ / sinh viên nguồn | 1.646 cán bộ, 18.914 sinh viên | Dữ liệu nguồn tồn tại; cả hai nhóm có 0 hồ sơ gắn user |
| Trưởng khoa | 9 người đủ điều kiện nguồn, đúng 9 khoa, mỗi khoa 1 người | Chưa người nào gắn user/tài khoản nên chưa suy được vai trò cho các account DEV |
| Lớp trưởng | 1.977 phân công LT / 12 học kỳ; không trùng lớp–kỳ; tất cả khớp lớp hiệu lực | Kỳ 2610 và 2620 đều có 0 phân công LT ngay trong SIS |
| Phân công cố vấn kỳ 2610 | 477 dòng / 477 lớp; chỉ 10 dòng có GVCN riêng, thuộc 8 cán bộ | Không thể coi cả 477 dòng đều đã có GVCN riêng |
| Nghiệp vụ SHCN | Cả 14 bảng schema SHCN đều trống; các bảng cốt lõi đã COUNT_BIG trực tiếp xác nhận 0 | Không có bản phân công hiệu lực, đợt, lịch, biên bản hoặc việc ký tồn |
| Role chuẩn dùng chung | Đã có 7 role chuẩn, đúng loại gán và scope | Chưa thiếu định nghĩa role chuẩn |
| Catalog và lượt cấp SHCN | 0 permission trong dbo.quyen thuộc SHCN; 0 lượt SHCN la_grant_chuan=1 | Thiếu toàn bộ 15 mã trong catalog SHCN và các lượt quản lý tương ứng |
| Flyway | 113 migration, version cao nhất V113, 0 failed | V122 chưa được áp; chưa triển khai bản Authz mới lên DB này |

## Đồng bộ và đối chiếu nội dung

Nguồn `DEV-SIS-SYNC`, id 1, epoch `8d562d07-9e01-433e-819c-f811e843857b`. Change Tracking hiện tại của SIS là 3, khớp checkpoint 3 của 27 tài nguyên CTSV. Checkpoint đầu/cuối các lượt đối chiếu không đổi. Các điều kiện checkpoint sạch đã được đọc từ DB; không coi đây là bằng chứng đã gọi API/gate runtime hoặc kiểm mọi khóa ứng dụng.

| Nhóm dữ liệu | SIS | CTSV thuộc nguồn 1 |
|---|---:|---:|
| HoSoCanBo / can_bo | 1.646 | 1.646 |
| HoSoSV / sinh_vien | 18.914 | 18.914 |
| DonVi / don_vi | 62 | 62, trong đó 48 đang hiện diện |
| Lop / lop_sinh_hoat | 613 | 613 |
| KeHoach / hoc_ky | 20 | 20 |
| PhanCongLop / phan_cong_lop | 1.977 | 1.977 |
| PhanLopRenLuyen / phan_lop_ren_luyen | 689 | 689 |
| CVHT_GV / phan_cong_co_van_lop | 4.289 | 4.289 |

Đã kiểm bản ghi thiếu theo source ID cho cán bộ, sinh viên, học kỳ và phân công LT; kết quả đều 0. Các thuộc tính ảnh hưởng phân quyền của cán bộ, quan hệ lớp–kỳ–sinh viên của LT và hai loại cán bộ trên CVHT_GV không thấy sai khác trong phép đối chiếu đã chạy. Không suy kết quả này thành đã so sánh toàn bộ mọi trường của 27 bảng.

Ngoài nguồn SIS còn 2 cán bộ, 1 sinh viên, 1 lớp, 1 khoa và 1 học kỳ local nguồn NULL. Đây là dữ liệu local còn lưu, không được cộng vào tổng SIS hoặc dùng để chứng minh quan hệ với dữ liệu SIS mới.

## Trưởng khoa

Code suy chức trách qua `ma_chuc_vu_nguon=CV1209`, còn phục vụ, khoa hiện hành có nhóm nguồn 199. Cả SIS và CTSV có 9 người đạt điều kiện; không có khoa nào trong 9 khoa này thiếu hoặc có nhiều Trưởng khoa đạt điều kiện. Chưa cán bộ nào trong số này có `nguoi_dung_id`.

| Mã khoa | Khoa hiện hành | Mã cán bộ | Người đủ điều kiện | Người đã gắn user |
|---|---|---|---:|---:|
| 101 | K. Cơ khí | 10062 | 1 | 0 |
| 102 | K. Công nghệ Thông tin | 11333 | 1 | 0 |
| 103 | K. Cơ khí Giao thông và Năng lượng | 10237 | 1 | 0 |
| 105 | K. Điện | 10189 | 1 | 0 |
| 106 | K. Điện tử và Trí tuệ nhân tạo | 10514 | 1 | 0 |
| 107 | K. Hóa, Môi trường và Khoa học sự sống | 10354 | 1 | 0 |
| 110 | K. Xây dựng | 10477 | 1 | 0 |
| 118 | K. Quản lý dự án và Công nghiệp | 10508 | 1 | 0 |
| 121 | K. Kiến trúc | 10412 | 1 | 0 |

Danh sách có tên cán bộ, id hồ sơ và khóa nguồn nằm trong [CSV ứng viên Trưởng khoa](../../target/shcn-source-audit-20261223/faculty-head-candidates.csv). Tài khoản `dev.truongkhoa` đang có user 6 nhưng không liên kết cán bộ nguồn. Cần chọn đúng người/khoa khi được giao liên kết; tên tài khoản không chứng minh chức trách.

## Lớp trưởng và GVCN

1.977 phân công LT đều còn hiện diện, đủ tham chiếu, khớp lớp hiệu lực theo từng kỳ và không có hai LT trong cùng một lớp–kỳ. Chúng nằm trong 12 kỳ từ 2010 đến 2520. Riêng kỳ 2520 có 395 dòng, còn **2610 và 2620 đều 0 ngay trong SIS**, nên chạy lại đồng bộ không tạo ra phân công LT cho hai kỳ này.

Nguồn kỳ 2610 có 477 dòng CVHT cho 477 lớp. Trường GVCN riêng (`HoSoGVCNID` → `can_bo_chu_nhiem_id`) chỉ có 10 dòng, thuộc 8 cán bộ; cả 10 tham chiếu cán bộ đạt điều kiện nguồn. Còn 467 dòng chưa có GVCN riêng. Kỳ 2620 chưa có cả CVHT hoặc GVCN trong nguồn.

[CSV 10 phân công GVCN nguồn của kỳ 2610](../../target/shcn-source-audit-20261223/homeroom-candidates-2610.csv) dùng để đối chiếu. Vai trò GVCN trong SHCN hiện lấy từ bản tổng hợp SHCN đang CO_HIEU_LUC hoặc trách nhiệm ký còn tồn. DB hiện có 0 ở cả hai nhánh, nên thông tin CVHT/GVCN nguồn chưa tự trở thành nhiệm vụ SHCN. Chưa có đợt/đối tượng SHCN để kết luận mọi lớp trong tổng 613 lớp đều phải tham dự kỳ này.

## Tài khoản và quyền đang lưu

Có 17 tài khoản đang bật, mỗi tài khoản có một danh tính đã xác minh với issuer đúng cấu hình. Đây là trạng thái đọc trong DB, chưa phải kiểm đăng nhập. **Không tài khoản nào liên kết hồ sơ SIS mới.** Chỉ còn ba hồ sơ local đã gắn user là DEV-ADMIN, DEV-SPECIALIST và DEV-SV-001.

| Tài khoản cần đối chiếu | User | Trạng thái dữ liệu/quyền |
|---|---:|---|
| dev.chuyenvien | 3 | Còn role/grant cũ shcn_chuyen_vien, chưa có lượt chuẩn cv_ctsv/SHCN |
| dev.phophong | 7 | Còn role/grant cũ shcn_pho_phong, chưa có lượt chuẩn pho_truong_phong/SHCN |
| dev.bgh | 8 | Còn role/grant cũ shcn_pho_hieu_truong, chưa có lượt chuẩn pho_hieu_truong/SHCN |
| dev.truongkhoa | 6 | Chưa gắn cán bộ nguồn để xác minh người/khoa |
| dev.giangvien | 5 | Chưa gắn cán bộ nguồn; SHCN chưa có phân công hiệu lực |
| dev.loptruong | 48 | Chưa gắn sinh viên nguồn; hai kỳ 2610/2620 chưa có LT |
| dev.shcn.sinhvien | 47 | Chưa gắn sinh viên nguồn |
| dev.sinhvien | 2 | Có sinh viên local, nguồn NULL; chưa phải liên kết sinh viên SIS mới |
| dev.thukykhoa | 49 | Giữ hoãn, không đánh giá hoặc đổi cơ chế Thư ký |

[CSV đủ 17 tài khoản, vai trò cần đối chiếu, scope và phần thiếu](../../target/shcn-source-audit-20261223/accounts-and-gaps.csv). Cột role dự kiến là nhãn rà soát theo mục đích tên tài khoản, không phải kết luận đã được cấp vai trò đó. Role động vẫn phải suy từ quan hệ thực tế. Với CV/Phó phòng/BGH, thiếu liên kết cán bộ SIS không phải điều kiện chặn quyền quản lý trực tiếp; phần thiếu chính là catalog và lượt cấp Authz chuẩn.

Ba grant SHCN hiện có đều `la_grant_chuan=0`. Không có grant chuẩn SHCN nào, không có permission SHCN trong catalog Foundation, dù 7 role chuẩn dùng chung đã được khai báo. Các mã ChucNang/VaiTro của IAM cũ không thay thế catalog/trần/template mới. Đã đối chiếu đủ 15 mã từ migration V122 trong source, cả 15 chưa có trong catalog DB này.

## Dùng dữ liệu sẵn có — cập nhật theo owner

Owner xác nhận dùng nguyên dữ liệu trong `ctsv_dev`, không tạo thêm dữ liệu kiểm thử. Đã đối chiếu kỳ 2520: có 39 LT CNTT, trong đó các lớp 23T_DT1, 22PFIEV3 và 23PFIEV3 có cả GVCN nguồn, LT đúng kỳ và SV cùng lớp. Không cần tạo phân công LT mới để rà các lớp này. Auth hiện chưa có liên kết hồ sơ nào đến nguồn DEV-SIS-SYNC; hai liên kết đang mở còn lại thuộc SIS_MOCK cũ. [Dữ liệu cụ thể, phân biệt hồ sơ nguồn với phân công SHCN và trình tự liên kết qua API](authz-existing-data-20261223.md).

## Việc còn thiếu và thứ tự xử lý đề xuất

1. Dùng quan hệ đã có trong DB để đối chiếu, ưu tiên các lớp kỳ 2520 đã tìm đủ dữ liệu nguồn; không seed hoặc chép phân công sang 2610/2620. Cán bộ nguồn và chức vụ Trưởng khoa đã có; không cần tạo lại toàn bộ nguồn. Việc rà dữ liệu kỳ 2520 không tự tạo đợt SHCN mới trong kỳ cũ hoặc xác nhận chức trách lịch sử.
2. Chọn đúng hồ sơ SIS để liên kết các tài khoản kiểm thử GVCN, Trưởng khoa, LT và SV. Chưa tự ghép người dựa trên username hoặc đơn vị trùng tên.
3. Khi owner cho phép triển khai DB riêng, rà toàn bộ migration pending từ V113 và chuẩn bị catalog/lượt cấp quản lý. V122 không tự cấp lượt hoặc tự chuyển account IAM cũ. Lượt kiểm này không thực hiện bước đó.
4. Tạo và hoàn tất quy trình phân công SHCN để có bản CO_HIEU_LUC, sau đó mới tạo đợt/lịch và kiểm vai trò động bằng người thật đã liên kết. Hiện không có biên bản chờ ký cũ cần phục hồi.
5. Kiểm API/menu/tệp với tài khoản có và thiếu quyền khi backend, frontend, DB đã cùng phiên bản. Vẫn giữ phần Thư ký hoãn đến khi nghiệp vụ/nguồn trách nhiệm được chốt.

## Bằng chứng và giới hạn

[JSON tổng hợp](../../target/shcn-source-audit-20261223/summary.json) và các SQL/JSON chi tiết ở `target/shcn-source-audit-20261223/`. Mỗi JSON ghi DB đích, thời điểm đọc và số dòng. Các script dùng integrated Windows authentication, ApplicationIntent ReadOnly, kiểm owner/marker và chỉ cho SELECT/CTE, không có SQL ghi.

Đã kiểm DB thật bằng SELECT. Không chạy Flyway, không sửa nguồn hoặc liên kết, không cấp quyền, không đăng nhập/khởi động DEV hoặc gửi ký CA. Các báo cáo unit/mock trước đây chứng minh phần mã nguồn trong phạm vi của chúng; kết quả dữ liệu thật ở đây mô tả mức sẵn sàng hiện tại của DB.
