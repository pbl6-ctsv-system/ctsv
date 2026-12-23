# Nguồn Thư ký khoa và phương án tổ chức công việc SHCN — 22/12/2026

Phạm vi: đọc `NGHIEP_VU/db_ref`, file seed SIS 27 bảng, nghiệp vụ/contract và source SHCN; cập nhật quyết định thêm quyền đọc GVCN. Không kết nối SQL, cấp tài khoản/quyền, sửa dữ liệu nguồn, chạy seed hoặc thay quy trình ký. Phương án bỏ Thư ký và thiết kế phân công dưới đây là đánh giá/đề xuất, chưa phải quyết định thay nghiệp vụ.

## 1. Quyền đọc GVCN: giữ nguyên khung AUTHZ

Owner đã chọn thêm quyền chỉ đọc, không giữ mục tiêu GVCN đúng một mã bằng cách thay khung chung. Bộ đích đề xuất:

| Permission | Metadata đề xuất | Công việc |
|---|---|---|
| `shcn.lop.read` | `chi_doc=1` | Đọc lịch, biên bản/PDF/hồ sơ ký trong phạm vi phụ trách/lịch sử/bàn giao được phép |
| `shcn.bienBanLop.signGvcn` | `chi_doc=0` | Ký bước GVCN và đối soát đúng actor theo contract |

Mã đọc mới gộp hai quyền đọc runtime là `shcn.lichHop.readOwn` và `shcn.bienBanLop.read` trong nhánh GVCN. Không cấp `shcn.lop.read` cho SV thường; SV/LT vẫn dùng mã lịch cá nhân theo ma trận đã thống nhất.

Trong HISTORY_ONLY, bootstrap giữ `lop.read`, loại quyền ký khỏi projection; backend vẫn phải kiểm quan hệ từng hồ sơ và chặn mutation không được phép. Pinned GVCN cũ còn biên bản đang chờ được ký tiếp theo contract phải được nhận diện là còn công việc ACTIVE; không tự cấm ngoại lệ này chỉ vì hiện đã giao lớp cho người mới. Không sửa bộ lọc [PermissionResolver](../../src/main/java/pbl6/ctsv/foundation/authz/PermissionResolver.java) hoặc đổi metadata ký thành chỉ đọc.

Đây là quyết định về bộ quyền và mapping để triển khai, chưa xác nhận handler/DB đã chuyển. Xem [ma trận cập nhật](authz-permission-matrix-20261222.md).

## 2. Trong db_ref có Thư ký khoa không?

**Có.** [TieuThuc.csv](../../../NGHIEP_VU/db_ref/DaoTao/DaoTao/TieuThuc.csv), dòng 110 có `CV1220,Thư ký khoa`. [HoSoCanBo.csv](../../../NGHIEP_VU/db_ref/DaoTao/DaoTao/HoSoCanBo.csv) có 1.646 hồ sơ, trong đó 8 hồ sơ mang `MaChucVu=CV1220`. Join `HoSoCanBo.MaDonVi` với `DonVi.MaDV` được:

| MaHS / mã cán bộ nguồn | Họ tên | Mã khoa nguồn | Đơn vị | Dòng CSV |
|---|---|---|---|---:|
| 11317 | Nguyễn Thị Bích Ngọc | 101 | K. Cơ khí | 73 |
| 10222 | Hoàng Thị Hương | 102 | K. Công nghệ Thông tin | 92 |
| 11468 | Võ Hoài Thương | 103 | K. Cơ khí Giao thông và Năng lượng | 149 |
| 11280 | Đỗ Thị Thu Thảo | 105 | K. Điện | 211 |
| 11409 | Đoàn Ngọc Mỹ Duyên | 107 | K. Hóa, Môi trường và Khoa học sự sống | 286 |
| 11273 | Trần Thị Lan Oanh | 110 | K. Xây dựng | 363 |
| 10966 | Hồ Anh Dung | 110 | K. Xây dựng | 382 |
| 11278 | Lê Thị Ngọc Hiền | 121 | K. Kiến trúc | 537 |

Cả 8 MaHS cũng có `MaChucVu=CV1220` trong [seed_sis_dev_27_tables.sql](../../../NGHIEP_VU/db_ref/seed_sis_dev_27_tables.sql), dòng 48353, 48372, 48429, 48491, 48566, 48643, 48662, 48818. Đã parse đủ 1.646 dòng HoSoCanBo trong seed và đối chiếu tập MaHS, không chỉ tìm chuỗi trong danh mục.

Các điểm không được suy vượt bằng chứng:

- 8 ứng viên thuộc 7 mã khoa nguồn. Khoa 110 có hai người, chưa đáp ứng việc tự suy duy nhất một Thư ký SHCN/khoa.
- Hồ sơ 10966 có `MaDonVi=110` nhưng `MaBP=111`; không tự đổi khoa theo cột khác để làm dữ liệu trông duy nhất.
- Khoa 106 và 118 trong DonVi chưa có hồ sơ CV1220 tương ứng. Các đơn vị có hậu tố `(N)/(X2)/(X3)/(MT)/(123)` cũng cần đối chiếu tổ chức hiện hành, không mặc định mỗi dòng là một khoa độc lập cần thêm người.
- Không hồ sơ nào trong tám người có cờ HuuTri/HetHL bằng 1; một số để trống. Điều đó chưa chứng minh họ đang được giao SHCN, có tài khoản liên kết, chứng thư ký hoặc phân công còn hiệu lực tại thời điểm sử dụng.
- DonViID trong seed được chuẩn hóa thành ID nguồn; mã khoa CSV như 101 không phải PK CTSV. Giao nhiệm vụ phải resolve đúng hồ sơ và đơn vị đã đồng bộ, không lấy mã nguồn làm FK nội bộ.
- Các bản xuất khác cũng có CV1220 nhưng số dòng khác: `DHBK_CDS/tmHosoGV.csv` có 8 dòng; `tmProxDUT/tmHosoGV.csv` và `DataGVien1/tmHosoGV_X.csv` mỗi file 1 dòng; `tmHosoGV_His_1.csv` có 5 dòng. Không trộn các bản xuất để tự tạo một danh sách người đương nhiệm.

Trong danh mục TieuThuc của bộ 27 bảng chưa thấy một mã riêng tên “Người tổng hợp”. Trong [ERD SHCN](../../../NGHIEP_VU/db_ref/ERD_SHCN.dbml), `ma_thu_ky_khoa` được mô tả là Thư ký khoa/Người tổng hợp soạn và ký bước 1. Hai tên này chỉ cùng trách nhiệm nghiệp vụ trong luồng báo cáo Khoa.

## 3. Có chức vụ nguồn khác với đã có role ứng dụng

| Lớp dữ liệu | Kết quả đối chiếu | Còn phải xác minh/làm |
|---|---|---|
| Chức vụ SIS | Có CV1220 và 8 hồ sơ trong CSV/seed | Đúng người/khoa hiện hành, hiện diện, tình trạng nguồn và hồ sơ trùng/thiếu |
| Role SHCN legacy | [V81](../../src/main/resources/db/migration/V81__shcn_phase2_rbac_catalog.sql) có khai báo `shcn_thu_ky_khoa` | Chưa truy vấn DB DEV để xác nhận role/grant/account đang có |
| Role động AUTHZ | SPI có role chung KHOA, không có enum Thư ký riêng | Suy KHOA từ phân công có thẩm quyền, rồi SHCN kiểm nhiệm vụ Thư ký/Trưởng khoa trên từng hồ sơ |
| Danh tính đăng nhập | Foundation có mô hình account–user–profile | Đồng bộ cán bộ không tự tạo account hoặc liên kết user; phải xác minh liên kết và provisioning theo công cụ được phép |

Vì vậy không cần tạo thêm chức vụ giả trong SIS hoặc thêm canonical role mới chỉ vì module cần người tổng hợp. Cần dữ liệu chứng minh **ai được giao trách nhiệm gì, khoa nào, trong hiệu lực nào**. Tên role có trong catalog mà không có người/phạm vi hợp lệ vẫn chưa dùng được.

[StaffReferenceSource](../../src/main/java/pbl6/ctsv/foundation/api/StaffReferenceSource.java) hiện chỉ biểu diễn TRUONG_KHOA/PHO_TRUONG_KHOA/NONE; implementation ánh xạ CV1209/CV1210, chưa ánh xạ CV1220 thành Thư ký. Nhận định đúng là **public projection hiện chưa hỗ trợ loại chức vụ này**, không phải dữ liệu nguồn không có chức vụ Thư ký. Nếu dùng nguồn chức vụ làm candidate, bổ sung projection/reader qua phối hợp owner Foundation; không import repository/entity nội bộ xuyên module hoặc đổi bộ lọc GVCN ngày 18/12 để tiện triển khai.

## 4. Công việc Thư ký hiện có nặng không?

Theo [nghiệp vụ SHCN](../../../NGHIEP_VU/phan-tich-nghiep-vu-shcn.md), [contract báo cáo Khoa](bao-cao-khoa-api.md), [ký báo cáo](bck02-api.md) và [cập nhật giao diện/nội dung 15–16/12](../../../NGHIEP_VU/UPDATE_BAO_CAO_KHOA_BCK.md):

1. Theo dõi đủ 100% biên bản lớp của khoa hoàn tất; chưa đủ thì chờ/phối hợp lớp, không tự bỏ lớp thiếu.
2. Khởi tạo báo cáo Khoa. Hệ thống tự tổng hợp Mục I: danh sách lớp, GVCN, thời gian, sĩ số/có mặt/vắng và số liệu tổng.
3. Rà kiến nghị từ các lớp. Tập GOC hợp lệ được chuẩn bị tự động để gửi kèm; UI hiện không yêu cầu tick từng kiến nghị gửi CTSV.
4. Soạn Mục II gồm sáu tiểu mục; có chức năng chép nhanh nội dung kiến nghị. Mục 1 “Tình hình thực hiện” và mục 6 “Kết luận chung” bắt buộc trước PDF/ký; các mục khác tùy có nội dung.
5. Lưu, xem trước PDF, xác nhận và ký bước 1; hệ thống chuyển sang Trưởng khoa, giữ nội dung/PDF đã khóa.

Phần tính toán/tổng hợp số liệu chủ yếu tự động. Phần con người còn lại là phối hợp đủ biên bản, đọc/biên tập nội dung và chịu trách nhiệm chữ ký. Vì vậy thao tác nghiệp vụ ở mức ít đến vừa khi dữ liệu đã đủ; chất lượng tổng hợp không thể đánh giá chỉ bằng số nút. Chưa có đo thời gian thao tác/UAT mới để khẳng định mất bao nhiêu phút hoặc dễ dùng trong mọi khoa.

## 5. Giao cả công việc cho Trưởng khoa và bỏ Thư ký được không?

Được nếu owner chủ động đổi nghiệp vụ, nhưng đây là đổi quy trình báo cáo chứ không chỉ gộp role/permission.

| Tiêu chí | Giữ người tổng hợp + Trưởng khoa | Trưởng khoa tự lập và ký |
|---|---|---|
| Người làm nội dung | Thư ký/người được giao tổng hợp | Trưởng khoa |
| Chữ ký báo cáo | Hai bước, hai người theo contract hiện tại | Nên thiết kế một bước; không cho cùng người giả hai trách nhiệm rồi ký hai lần |
| Rà soát | Người tổng hợp chuẩn bị, Trưởng khoa xem/duyệt | Người lập tự kiểm tra và chịu trách nhiệm toàn bộ |
| Khối lượng ở Trưởng khoa | Đọc/rà soát và ký | Thêm phối hợp lớp thiếu, đọc kiến nghị, viết nội dung và chuẩn bị PDF |
| Phạm vi sửa hệ thống | Hoàn thiện nguồn phân công, account binding và AUTHZ | Thêm quyền soạn/xem nháp cho TK, sửa state machine/signing/PDF/persistence/API/UI/test; giữ hồ sơ cũ |
| Dữ liệu nguồn đang có | Tận dụng CV1220 và 8 ứng viên | Vẫn cần chọn đúng Trưởng khoa, khoa và tài khoản; không giải quyết mọi vấn đề danh tính chỉ bằng bỏ Thư ký |

Không thể chỉ cấp cả hai role cho Trưởng khoa rồi giữ nguyên hai bước: source [BaoCaoKhoaSigningService](../../src/main/java/pbl6/ctsv/shcn/baocaokhoa/signing/BaoCaoKhoaSigningService.java) và worker gọi kiểm khác người/chứng thư; contract có lỗi `CA_SIGNERS_NOT_DISTINCT`. Mẫu BM_CNL_02 hiện có ô Người tổng hợp/Thư ký và ô Trưởng khoa; cần cập nhật mẫu/nguồn nghiệp vụ được duyệt nếu chuyển một chữ ký.

Nếu bỏ Thư ký thật sự, phạm vi tối thiểu gồm:

- Chốt luồng mới nháp → chờ Trưởng khoa ký → hoàn tất/gửi CTSV; giữ việc người dùng chủ động xem PDF/xác nhận ký.
- Cho TK xem/soạn nháp đúng khoa, thay visibility hiện tại vốn chỉ mở sau chữ ký Thư ký.
- Sửa mô hình báo cáo: [V80](../../src/main/resources/db/migration/V80__shcn_phase2_tables_and_triggers.sql) đang yêu cầu `ma_thu_ky_khoa NOT NULL`; thêm migration mới và phương án dữ liệu, không sửa migration đã áp dụng.
- Sửa mẫu PDF, số bước ký, actor/chứng thư, worker, receipt/đối soát, notification, file policy và contract/UI/test.
- Chuyển việc chuẩn bị tập GOC vào transaction trước lần ký duy nhất mới, khi hồ sơ còn được phép chuẩn bị; không chuyển thao tác này sang sau khi đã khóa/ký và làm lỗi trigger V80.
- Giữ nguyên PDF/chữ ký/hồ sơ hai bước đã có. Nếu vận hành song song hồ sơ cũ/mới, phải phân biệt quy trình, không đổi lịch sử thành một bước.

Nhận xét: thao tác soạn có thể do Trưởng khoa thực hiện, nhưng không có căn cứ kỹ thuật buộc bỏ Thư ký chỉ vì nghĩ nguồn chưa có người. Nguồn thực tế đã có chức vụ và ứng viên; hoàn thiện phân công phù hợp với quy trình hiện có và phạm vi sửa nhỏ hơn.

## 6. Nếu giữ Thư ký, thiết kế phân công như thế nào?

Khuyến nghị giữ trách nhiệm **Người tổng hợp SHCN**. Chức vụ CV1220 là nguồn gợi ý; quyết định ai làm SHCN tại khoa vẫn cần có thẩm quyền và hiệu lực, nhất là khoa có hai ứng viên hoặc chưa có CV1220.

Luồng đề xuất:

```text
Hồ sơ cán bộ/đơn vị đã đồng bộ và xác minh
  → gợi ý ứng viên CV1220 thuộc khoa
  → Trưởng khoa xác nhận người được giao tổng hợp
  → lưu phân công nhiệm vụ SHCN có hiệu lực/audit
  → liên kết account–user–staff và xác minh trạng thái
  → contributor suy KHOA
  → policy xác minh nhiệm vụ Thư ký/khoa + permission + trạng thái/bước ký
```

Vai trò giao/thu hồi trên UI/API phải được owner chốt trong contract. Trưởng khoa xác nhận nghiệp vụ; người quản trị được ủy quyền có thể ghi nhận/provisioning theo phạm vi được giao. Không mặc định mọi người có quyền quản trị Auth được quyền quyết định nhân sự nghiệp vụ.

Tạo boundary thuộc SHCN, ví dụ `ShcnFacultyDutySource`; nếu chưa có nguồn phân công đáp ứng, lưu phân công trong schema SHCN. Tên bảng ví dụ `shcn_phan_cong_nhiem_vu_khoa` là đề xuất, chưa phải DDL:

| Dữ liệu tối thiểu | Mục đích |
|---|---|
| `khoa_id`, `can_bo_id`, nhiệm vụ `NGUOI_TONG_HOP` | Ai làm việc gì tại khoa nào, dùng PK CTSV đã resolve |
| Bắt đầu/kết thúc hiệu lực, trạng thái | Phân công hiện tại và thời điểm chấm dứt |
| Người giao/xác nhận, thời điểm, căn cứ/lý do | Chứng minh quyết định, phục vụ audit |
| Nguồn gợi ý CV1220/SIS hoặc chỉ định được duyệt | Phân biệt chức vụ nguồn với giao nhiệm vụ ứng dụng |
| Version/audit | Chống ghi đè và giữ lịch sử bàn giao |

Ràng buộc cần giữ:

- Mỗi khoa tối đa một người tổng hợp đang hiệu lực theo yêu cầu owner; không lấy TOP 1 trong tập hai người để giả lập tính duy nhất.
- Không tự cấm một người phụ trách nhiều khoa nếu owner chưa chốt quy tắc đó; ràng buộc một người/khoa khác với một khoa/người.
- Thiếu CV1220 không buộc sửa chức vụ trong SIS. Có thể giao một cán bộ đủ điều kiện làm Người tổng hợp SHCN qua phân công được duyệt, mặc định cùng khoa.
- Dữ liệu nguồn mất hiện diện/nghỉ hưu/hết hiệu lực, account bị khóa hoặc phân công hết hiệu lực phải được đối chiếu theo policy; không chỉ dựa vào mã chức vụ.
- Báo cáo và bước ký giữ người đã nhận/chấp thuận trên hồ sơ; đổi phân công không đổi trực tiếp người ký/PDF đã khóa. Bàn giao hồ sơ ký dở cần quy trình riêng được duyệt.
- Chức vụ/phân công trả về facts; permission vẫn từ AUTHZ. Không tạo thêm một catalog role–permission tự quản trong bảng phân công này.

Với thiết kế đó, không cần đưa canonical role Thư ký mới vào enum/constraint Authz chung. KHOA là vai trò động dùng chung; SHCN kiểm trách nhiệm cụ thể từ nguồn phân công. Role legacy đã có có thể còn phục vụ giai đoạn trước chuyển, nhưng không là nguồn chuẩn dài hạn cho phân công mới.

## 7. Khuyến nghị và giới hạn bằng chứng

Khuyến nghị giữ người tổng hợp và hai bước ký ở thời điểm này: có dữ liệu chức vụ/ứng viên, phần tính toán đã tự động, và tách người chuẩn bị/người ký duyệt đang được contract/code bảo vệ. Ưu tiên xác minh khoa 110, người phụ trách của 106/118, provisioning đúng hồ sơ và nguồn phân công. Nếu owner muốn Trưởng khoa tự lập và một chữ ký, lập một thay đổi nghiệp vụ riêng, không lách bằng gán hai role hoặc ký hai lần cùng người.

Đã kiểm bằng đọc/parse CSV và SQL seed; đối chiếu source/contract. Chưa đọc trạng thái DB DEV, chưa xác minh tám người có account/chứng thư/phân công SHCN hiện hành, chưa chạy lại test hoặc đo thao tác thực tế. Không dùng chức vụ trong file làm bằng chứng đã có quyền trên hệ thống đang chạy.
