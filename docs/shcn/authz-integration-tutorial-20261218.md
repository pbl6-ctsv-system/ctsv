**Tutorial chuyển SHCN sang Foundation AUTHZ — 18/12/2026**

Tài liệu hướng dẫn triển khai dựa trên source hiện tại. Các lớp `Shcn*` mới và mapping đề xuất bên dưới chưa được triển khai. Việc viết tutorial không chạy migration, cấp quyền, thay code ứng dụng hoặc xác nhận hệ thống DEV đã chuyển AUTHZ.

**Cập nhật ngày 23/12/2026** — Xem [bảng API, quyền và ca kiểm tra](authz-api-mapping-20261223.md) để theo dõi phạm vi đã chuyển. V122 khai báo catalog. Nhóm Thông báo và phê duyệt ký đã dùng [ShcnNoticeAccess](../../src/main/java/pbl6/ctsv/shcn/shared/access/ShcnNoticeAccess.java). Nhóm Lịch họp đã dùng [ShcnSchedulingAccess](../../src/main/java/pbl6/ctsv/shcn/shared/access/ShcnSchedulingAccess.java). Nhóm Đợt và Mẫu đã dùng [ShcnDotAccess](../../src/main/java/pbl6/ctsv/shcn/shared/access/ShcnDotAccess.java). Nhóm Kiến nghị đã dùng [ShcnRecommendationAccess](../../src/main/java/pbl6/ctsv/shcn/shared/access/ShcnRecommendationAccess.java) trong source. Màn Kiến nghị gọi API tra cứu đợt đã phát hành riêng. Tạm hoãn thay đổi vai trò, quyền và phân công Thư ký khoa. Các ví dụ dùng mã quyền cũ bên dưới chỉ để đối chiếu.

**Cập nhật quyết định owner 22/12:** Bộ Chuyên viên đã chốt 6 permission, gộp đọc báo cáo Khoa vào `shcn.kienNghi.manage`; Phó phòng đã chốt 2 permission `shcn.phanCongTongHop.confirm` và `shcn.thongBaoDot.approveSign`. Xem [ma trận mục 0.1–0.2](authz-permission-matrix-20261222.md). Các ví dụ dùng mã nhỏ trong tutorial mô tả ranh giới/cách tích hợp ban đầu; khi triển khai phải thay bằng mapping mới đã chốt, bắt đầu nhóm đợt với `shcn.dot.manage`. Các role khác đang được xét, không coi đề xuất mục 0.3–0.4 của ma trận là quyết định đã duyệt.

**Cập nhật tiếp:** owner đã chọn bổ sung quyền đọc cho GVCN để giữ AUTHZ nguyên trạng; mã đề xuất là `shcn.lop.read` (`chi_doc=1`) bên cạnh `shcn.bienBanLop.signGvcn` (`chi_doc=0`). Rà db_ref tìm thấy chức vụ `CV1220 — Thư ký khoa` và 8 cán bộ; xem [nguồn dữ liệu và phương án phân công](secretary-role-assessment-20261222.md). Không coi public projection chưa có Thư ký là dữ liệu nguồn không có chức vụ đó.

Đích đến: Auth xác thực đăng nhập; Foundation quyết định quyền chức năng CTSV; SHCN xác minh người dùng được thao tác bản ghi nào. Cơ chế hiện hành được mô tả trong [bàn giao AUTHZ](../shared/authz-team-handover.md). Bản [thiết kế RBAC 29/11](../shared/centralized-rbac-technical-design-20261129.md) chứa đề xuất khác, không dùng nó để tự bỏ giới hạn khoa/lớp hiện có.

**Bước 1. Chốt bảng mapping trước khi sửa code.**

Mỗi API cần một dòng gồm: method/path hiện tại, khu vực đích, permission, quan hệ đối tượng, điều kiện trạng thái, kiểm thử tương ứng. Liệt kê cả API đọc, lookup, export, preview/PDF, ký, đối soát và tác vụ nền. Dùng contract SHCN hiện có trong `docs/shcn/*-api.md`, đối chiếu API Catalog/Conventions và nguồn nghiệp vụ đã duyệt.

Repo `nghiepvu` được các AGENTS tham chiếu chưa có tại đường dẫn `../nghiepvu` trong workspace đã khảo sát. Cần lấy đúng bản được duyệt trước khi triển khai thay đổi contract hoặc schema; các URL và phân công mới trong tutorial là đề xuất cần đối chiếu, không tự trở thành contract.

| Công việc | Khu vực | Nguồn vai trò đề xuất | Kiểm đối tượng phải giữ |
|---|---|---|---|
| Đợt, mẫu biên bản, xếp lịch, phát hành, kiến nghị | `QUAN_LY` | Grant `cv_ctsv`, phân hệ `SHCN` | Trạng thái đợt, nguồn dữ liệu, phiên bản, giới hạn nghiệp vụ |
| Xác nhận tổng hợp, duyệt/ký thông báo | `QUAN_LY` | Grant `pho_truong_phong`, phân hệ `SHCN` | Đúng hồ sơ, bước và người ký theo luồng hiện hành |
| BGH ký phân công tổng hợp | `QUAN_LY` | Grant `pho_hieu_truong`, phân hệ `SHCN` | Đúng tài liệu và người ký |
| Phân công GVCN, báo cáo khoa | `DON_VI` | Vai trò động `khoa` | Đúng khoa, đúng trách nhiệm Thư ký/Trưởng khoa |
| Biên bản lớp | `LOP` | Vai trò động `lop_truong`, `gvcn` | Đúng lớp/đợt và người được giao |
| Lịch của sinh viên | `CA_NHAN` | Vai trò động `sinh_vien` | Đúng sinh viên, lớp và học kỳ |

Đây là bảng định hướng, không phải quyết định cấp toàn bộ quyền của một hàng cho mọi người có vai trò đó. Một API đọc báo cáo khoa có thể có cả nhánh quản lý và đơn vị, với visibility khác nhau.

Giữ các quyết định SHCN mới nhất: Chuyên viên không được xem biên bản lớp; Trưởng khoa chỉ xử lý khoa được phân công; Thư ký và Trưởng khoa là hai trách nhiệm khác nhau. Xem [dev-readiness](dev-readiness.md).

Với read/write, ghi rõ hợp đồng: quyền ghi có được mở API đọc hay không. Không tự thay hành vi hiện tại khi chuẩn hóa; nếu chọn read/write độc lập thì seed đủ quyền đọc cho hành trình cần dùng, API và menu cùng tuân theo mapping đó.

Kết quả cần có trước bước tiếp theo: bảng API–permission–phạm vi, chính sách lịch sử, danh sách tài khoản/dữ liệu tổng hợp sẽ dùng để kiểm; các phần còn thiếu được ghi rõ.

**Bước 2. Chuyển nhóm quản lý đợt trước để hoàn thành một luồng nhỏ.**

Chọn nhóm đầu tiên: danh sách/chi tiết đợt, tạo/sửa nháp và tra cứu phục vụ đợt. Chưa mở rộng ngay sang ký số hoặc thay nguồn phân công khoa.

Tạo `src/main/java/pbl6/ctsv/shcn/authz/` với các thành phần đề xuất:

| Thành phần mới | Trách nhiệm |
|---|---|
| `ShcnPermissions` | Hằng số mã quyền, tránh chuỗi rải rác |
| `ShcnAuthorization` | Gọi public `FoundationAuthzPort` |
| `ShcnAuthzFailure` và bộ chuyển lỗi | Giữ `errorCode`, `authzAction`, HTTP status đúng contract |
| `ShcnAuthzConfiguration` | Đăng ký bean theo cấu hình bật Foundation/SHCN của dự án |

Các tên trên là đề xuất trong module SHCN, không phải API có sẵn. Không import nội bộ `foundation.authz.*` hoặc repository/entity Auth để quyết định quyền.

Ví dụ phần gọi public port trong `ShcnAuthorization`:

```java
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.AuthorizationDecision;
import pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicRoleCode;

import static pbl6.ctsv.foundation.api.FoundationAuthzPort.SubsystemCode.SHCN;

// Các phương thức trong lớp mới, nhận authz qua constructor injection.
public AuthorizationDecision management(long userId, String permission) {
    return authz.checkManagement(userId, SHCN, permission);
}

// Chỉ gọi sau khi SHCN xác minh vai trò trên đúng đối tượng.
public AuthorizationDecision dynamic(DynamicRoleCode role, String permission) {
    return authz.checkDynamic(role, SHCN, permission);
}
```

Đây là đoạn trích minh họa. Tham khảo cách chuyển kết quả kiểm quyền thành lỗi tại [HocBongFailure](../../src/main/java/pbl6/ctsv/hocbong/exception/HocBongFailure.java) và [DrlAccess](../../src/main/java/pbl6/ctsv/drl/authz/DrlAccess.java). SHCN gọi cổng công khai của Foundation.

Khi bị từ chối, bảo toàn decision:

| `errorCode` | `authzAction` | Hành vi |
|---|---|---|
| `PERMISSION_DENIED` | `NONE` | Trả 403 thiếu quyền |
| `PERMISSION_REVOKED_OR_CHANGED` | `RELOAD_CAPABILITIES` | Trả 403, frontend tải lại quyền |
| `FEATURE_DISABLED_BY_KILLSWITCH` | `RELOAD_CAPABILITIES` | Trả 403, frontend tải lại quyền |

Lỗi dependency/catalogue không sẵn sàng trả 503 theo cơ chế chung; không đổi thành danh sách rỗng, không fallback sang quyền cũ. JWT/phiên không hợp lệ vẫn xử lý bởi Auth/filter.

Trong [DotService](../../src/main/java/pbl6/ctsv/shcn/dotsinhhoat/service/DotService.java), thay điểm quyết định quyền đang gọi `reference.permissions(identity)` bằng permission từ public port. Giữ transaction, khóa dữ liệu, validation và audit hiện tại. Nếu cần booleans cho giao diện, tính từ cùng bộ quyền hiệu lực, kết hợp trạng thái đối tượng.

Sau khi chuyển nhóm này, bỏ trách nhiệm `permissions()` khỏi `DotReference`/`JdbcDotReference`; giữ nguyên phần đọc học kỳ, nhóm lớp, sinh viên. Cập nhật wiring và test tương ứng trong cùng thay đổi.

Kết quả cần kiểm: một người có grant chuẩn SHCN dùng được nhóm đợt dù không có role Auth `shcn_chuyen_vien`; người chỉ có quyền cũ không dùng được nhánh đã chuyển.

**Bước 3. Đăng ký catalogue cho phần đang triển khai.**

Tạo migration mới theo version được nhóm thống nhất khi thực hiện. Không sửa các migration V15/V18/V33/V70/V81 đã có. Tham khảo mẫu đã tích hợp thật tại [V87](../../src/main/resources/db/migration/V87__hoc_bong_authz_integration.sql).

Với nhóm đầu tiên, dữ liệu binding tối thiểu đề xuất là:

| Vai trò | Phân hệ áp dụng | Permission | Phạm vi | `chi_doc` |
|---|---|---|---|---|
| `cv_ctsv` | `SHCN` | `shcn.dot.read` | `TOAN_TRUONG` | 1 |
| `cv_ctsv` | `SHCN` | `shcn.dot.prepare` | `TOAN_TRUONG` | 0 |
| `cv_ctsv` | `SHCN` | `shcn.reference.read` | `TOAN_TRUONG` | 1 |

Migration cần kiểm catalogue hiện có, thêm `quyen`, thêm trần vào `vai_tro_tran_quyen`, thêm template đã chốt vào `vai_tro_quyen`, rồi tăng `authz_catalog_meta.catalog_version` trong transaction với cơ chế phối hợp catalogue hiện hành. Không bật lại role/permission đã bị tắt và không tự cấp cho tài khoản từ migration catalogue.

Seed chỉ phần có handler sẵn sàng sử dụng AUTHZ, tránh xuất hiện checkbox chưa điều khiển được chức năng. Với upload/PDF, đối chiếu thêm permission dùng chung mà luồng file thực sự cần.

Inventory mã quyền SHCN hiện có để mở rộng từng nhóm:

| Nhóm | Mã hiện có cần đối chiếu |
|---|---|
| Đợt/tra cứu | `shcn.dot.read`, `shcn.dot.prepare`, `shcn.dot.publish`, `shcn.reference.read` |
| Phân công khoa | `shcn.phanCongKhoa.read`, `.prepare`, `.submit`, `.sign` |
| Tổng hợp phân công | `shcn.phanCongTongHop.read`, `.prepare`, `.submit`, `.confirm`, `.sign` |
| Lịch | `shcn.lichHop.read`, `.schedule`, `.readOwn` |
| Thông báo | `shcn.thongBaoDot.read`, `.prepare`, `.submit`, `.approveSign` |
| Biên bản lớp | `shcn.bienBanLop.read`, `.prepare`, `.signLopTruong`, `.signGvcn` |
| Báo cáo khoa | `shcn.baoCaoKhoa.read`, `.prepare`, `.signThuKy`, `.signTruongKhoa` |
| Kiến nghị | `shcn.kienNghi.read`, `.manage`, `.export` |

Trong bảng, `.prepare` v.v. là cách viết gọn theo tiền tố ngay trước, không phải mã permission độc lập. Metadata chỉ đọc của export/preview phải được chốt theo tác động thật. Không suy từ method GET hay POST một cách máy móc.

Quyền quản lý là hợp các `(template ∩ ceiling) − DENY của từng grant`, có xét active và hiệu lực. DENY của grant A không xóa quyền vẫn được grant B cấp. Grant chuẩn dùng `la_grant_chuan=1`; việc sao chép role Auth cũ không tự tạo grant chuẩn.

Kết quả cần kiểm: catalogue đủ binding, metadata đúng, không mất trạng thái tắt và không có thay đổi quyền người dùng ngoài manifest đã duyệt. Kiểm Flyway/JPA validation trên DB test được phép trước khi nâng DEV theo quy trình repo.

**Bước 4. Đưa API vào đường dẫn được Entry Filter bảo vệ.**

Khung hiện tại nhận diện bốn khu vực backend:

```text
/api/ctsv/shcn/quan-ly/...
/api/ctsv/shcn/don-vi/...
/api/ctsv/shcn/lop/...
/api/ctsv/shcn/ca-nhan/...
```

Ví dụ đích đề xuất cho API danh sách đợt là `GET /api/ctsv/shcn/quan-ly/dot-sinh-hoat`. Đây là đề xuất mapping; cập nhật contract/OpenAPI/catalogue/consumer trước khi phát hành route.

Filter kiểm phiên Auth, `ctsv.access`, danh tính CTSV, trạng thái người dùng và catalogue. Controller lấy danh tính bằng public accessor:

```java
var identity = FoundationAuthzRequestContext.requireIdentity(request);
var decision = authz.checkManagement(
        identity.userId(), SubsystemCode.SHCN, ShcnPermissions.DOT_READ);
```

Phần chuyển decision sang lỗi và xử lý nghiệp vụ nằm trong boundary service thích hợp. Filter không tự kiểm `DOT_READ`; service vẫn phải kiểm permission tương ứng. Không lấy `userId`/`staffId` từ body để thay danh tính đã xác thực.

Nếu tạm giữ URL `/api/shcn/**`, public accessor trên không tự có dữ liệu vì route đó không thuộc filter mới. Route cũ phải tiếp tục xác thực live và chuyển vào cùng service dùng AUTHZ mới, hoặc được ngừng theo kế hoạch tương thích. Không bỏ guard cũ rồi giả định filter đã bao phủ; không cho phép điều kiện `quyền cũ OR quyền mới` trên cùng chức năng đã chuyển.

Kiểm CORS cho route mới, preflight, header `X-Authz-Revision`, `ETag`, `If-Match`, download và ProblemDetail. Tái dùng cấu hình AUTHZ chung; không sao chép thêm filter Auth riêng cho module. Giữ các status conflict nghiệp vụ hiện có, không thay toàn bộ thành status của quản trị grant.

Kết quả cần kiểm: truy cập trực tiếp route mới không thể vượt xác thực/quyền; route cũ không trở thành đường vòng. HTTP redirect không phải cơ chế chuyển quyền cho các lệnh POST/PUT/PATCH.

**Bước 5. Tạo nguồn phân công để suy diễn vai trò lớp/khoa.**

Hoàn thành được nhóm quản lý ở các bước trước không đồng nghĩa đã chuyển xong quyền động. Trước khi chuyển khoa/lớp, cần nguồn dữ liệu có thẩm quyền:

| Vai trò | Nguồn cần có | Điểm hiện tại cần thay |
|---|---|---|
| `sinh_vien` | Danh tính sinh viên, membership đúng học kỳ/đợt | Không suy membership lịch sử chỉ từ lớp hiện tại |
| `lop_truong` | Phân công lớp trưởng xác minh, gắn lớp và thời gian/đợt | Adapter hiện còn dùng role `shcn_lop_truong` |
| `gvcn` | Phân công GVCN của đúng lớp/đợt | Phân biệt phân công hiện hành và snapshot của hồ sơ cũ |
| `khoa` | Phân công phụ trách khoa, trách nhiệm cụ thể và hiệu lực | Adapter hiện còn dùng grant/role `shcn_thu_ky_khoa`, `shcn_truong_khoa` |

Xem [JdbcShcnParticipantRoleAdapter](../../src/main/java/pbl6/ctsv/shcn/shared/access/JdbcShcnParticipantRoleAdapter.java) để xác định phần đọc identity/membership giữ lại và phần dùng role cũ cần thay.

Nếu nguồn SIS đã có dữ liệu này, dùng public boundary/ánh xạ đã được xác minh. Nếu chưa có, thiết kế nguồn phân công thuộc SHCN và contract quản lý tương ứng để duyệt trước; không tự tạo bảng Foundation hoặc suy từ tên chức danh chưa xác nhận.

Phân công nghiệp vụ tối thiểu cần biểu diễn được ai, làm trách nhiệm gì, tại khoa/lớp nào, hiệu lực nào và nguồn xác minh. Đây là yêu cầu mô hình, không phải DDL đã được chốt.

`can_bo.don_vi_nguon_id` chỉ chứng minh đơn vị cán bộ dùng trong bộ chọn GVCN theo [quyết định 18/12](staff-unit-lookup-20261218.md); nó không tự cho người đó quyền Thư ký hoặc Trưởng khoa. Đổi lớp, đổi GVCN hoặc chuyển khoa không tự chuyển quyền xem/ký lịch sử cho người mới nếu contract không quy định như vậy.

SPI chung có một role `khoa`, không có role động riêng cho Thư ký/Trưởng khoa. Có thể cấp các permission tương ứng trong template `khoa`, nhưng SHCN vẫn phải kiểm trách nhiệm cụ thể trên đối tượng trước khi prepare/sign. Nếu cần cấu hình độc lập hai nhóm ngay tại tầng role chung, đó là thay đổi mô hình AUTHZ chung cần phối hợp owner, không tự thêm enum hoặc role mới để lách.

Kết quả cần có: cùng một bộ đọc phân công được dùng nhất quán cho danh sách, chi tiết, người ký, contributor và policy tệp; hai người cùng khoa không vì thế ký thay nhau.

**Bước 6. Triển khai contributor và kiểm quyền từng bản ghi.**

Tạo một bean `ShcnContextualRoleContributor` triển khai [SubsystemContextualRoleContributor](../../src/main/java/pbl6/ctsv/foundation/api/SubsystemContextualRoleContributor.java). Trả `SubsystemCode.SHCN` và tối đa bốn `DynamicRolePresence`, mỗi role xuất hiện một lần:

```java
new DynamicRolePresence(DynamicScope.CA_NHAN, DynamicRoleCode.SINH_VIEN, mode);
new DynamicRolePresence(DynamicScope.LOP, DynamicRoleCode.LOP_TRUONG, mode);
new DynamicRolePresence(DynamicScope.LOP, DynamicRoleCode.GVCN, mode);
new DynamicRolePresence(DynamicScope.DON_VI, DynamicRoleCode.KHOA, mode);
```

Chỉ trả dòng khi có quan hệ nghiệp vụ được xác minh. Nếu một role có cả phân công hiện hành và lịch sử, gộp thành một presence `ACTIVE`; nếu chỉ có lịch sử, trả `HISTORY_ONLY` theo chính sách đã chốt. Tham khảo [DrlContextualRoleContributor](../../src/main/java/pbl6/ctsv/drl/authz/DrlContextualRoleContributor.java).

Contributor chỉ báo khu vực điều hướng, không trả quyền truy cập mọi lớp/khoa. Dùng query gọn, có timeout; lỗi nguồn phải được thể hiện thành module degraded theo khung chung, không trả rỗng như thể không có quyền. Seed template/trần cho các role động SHCN ở bước này.

Trong request xử lý biên bản, luồng phải là:

```text
Danh tính từ server
  → tải ngữ cảnh biên bản/lớp/đợt cần thao tác
  → xác minh người dùng là GVCN hoặc lớp trưởng của ngữ cảnh đó
  → checkDynamic(role đã xác minh, SHCN, permission)
  → kiểm read-only lịch sử, trách nhiệm ký, trạng thái, ETag/CAS
  → thực hiện và audit
```

Nếu có nhiều vai trò phù hợp với cùng đối tượng, hợp các đường cấp hợp lệ theo mapping; không lấy vai trò đầu tiên rồi từ chối khi vai trò khác vẫn cho phép. Vai trò có trong bootstrap nhưng thuộc một lớp khác không được tính là vai trò trên bản ghi đang truy cập.

`checkDynamic()` không nhận userId, objectId hoặc AccessMode. Nó chỉ kiểm catalogue. `HISTORY_ONLY` ở bootstrap chỉ lọc menu/quyền điều hướng; SHCN phải chặn mutation trên đối tượng lịch sử ở backend. Tương tự, một vai trò `ACTIVE` ở khu vực không làm mọi hồ sơ lịch sử trở thành có thể sửa.

Với danh sách/search/count/export, áp scope trong truy vấn trước phân trang, không tải toàn trường rồi lọc ở frontend. Giữ quy ước 403/404 che đối tượng theo contract. Với route quản lý chỉ dùng `checkManagement`; không mở rộng quyền toàn trường sang route đơn vị/lớp khi mapping chưa cho phép.

**Bước 7. Chuyển tất cả điểm kiểm quyền còn lại, đặc biệt ký và PDF.**

Sau nhóm đợt, chuyển từng nhóm lịch/thông báo/phát hành/kiến nghị/tổng hợp và nhóm động theo thứ tự phụ thuộc. Các vị trí cần kiểm gồm:

| Vị trí | Việc cần làm |
|---|---|
| `foundation/JdbcPhanCongKhoaFoundation` | Tách quyết định quyền khỏi lookup; scope khoa lấy từ nguồn phân công được duyệt |
| `shared/access/JdbcShcnParticipantRoleAdapter` | Giữ identity/membership; thay phần suy vai trò từ grant/Auth cũ |
| Các reference/repository của `lichhop`, `thongbaodot`, `phancongtonghop`, `phathanh`, `kiennghi`, `xemlich` | Bỏ join bảng quyền Auth; dùng decision AUTHZ và scope nghiệp vụ |
| `BaoCaoKhoaRepository`, `BaoCaoKhoaSigningRepository` | Thay đọc permission, faculty scopes và lựa chọn người ký dựa role cũ |
| `BienBanSigningAccess`, `BaoCaoKhoaSigningAccess` và các signing service khác | Kiểm permission cùng phân công và đúng bước ký |
| Mọi `*SigningWorker`/job nền | Kiểm lại identity/quyền/phân công theo semantics accepted-work hiện hành trước side effect |
| Mọi `Shcn*FileReadPolicy` | Dùng cùng quyền và visibility đối tượng, kể cả tải PDF trực tiếp |

Giữ consent, signer assignment, thứ tự ký, hash/PDF, rowversion/CAS, trạng thái khóa, audit và cơ chế đối soát. Không sửa nhãn vai trò lịch sử trong `buoc_ky` thành nguồn cấp quyền hiện hành. Không giữ transaction SQL mở qua cuộc gọi CA/storage.

Tác vụ nền không có `HttpServletRequest`; không dùng request accessor để lấy identity. Lưu/resolve actor qua boundary hiện có và kiểm lại quyền. Việc logout có hủy việc đã được chấp nhận hay không phải giữ đúng contract hiện hành; không tự thay bằng một phép kiểm token mới.

Kết quả cần kiểm: người mất quyền không tiếp tục ký/tải qua đường cũ; người có permission ký nhưng sai assignment vẫn bị chặn; Chuyên viên không đọc được PDF biên bản lớp chỉ nhờ quyền quản lý chung.

**Bước 8. Chuyển menu và màn hình vào registry mới.**

Tham khảo [hướng dẫn khung frontend](../../frontend/src/app/navigation/README.md), [hocBongModule](../../frontend/src/features/hocbong/hocBongModule.tsx) và [kiểu plugin](../../frontend/src/shared/authz/authzTypes.ts).

Tạo `frontend/src/features/shcn/shcnModule.tsx`. Ví dụ phần descriptor tối thiểu, sau khi đã triển khai `ShcnAreaPage`:

```tsx
import type {SubsystemModulePlugin} from '../../shared/authz/authzTypes';
import {ShcnAreaPage} from './pages/ShcnAreaPage';

export const shcnModule: SubsystemModulePlugin = {
  code: 'SHCN',
  slug: 'shcn',
  label: 'Sinh hoạt chủ nhiệm',
  description: 'Đợt sinh hoạt, phân công và báo cáo',
  managementSubMenus: [
    {
      id: 'shcn-rounds',
      slug: 'dot-sinh-hoat',
      label: 'Quản lý đợt SHCN',
      description: 'Danh sách và cấu hình đợt',
      requiredPermissions: ['shcn.dot.read'],
    },
  ],
  AreaPage: ShcnAreaPage,
};
```

Mẫu trên chỉ minh họa một submenu với chính sách đọc độc lập. Nếu mapping bước 1 cho phép quyền khác mở màn đọc, khai báo đúng tập đó. `requiredPermissions` hiện được khung dùng theo nghĩa có ít nhất một quyền, không phải bắt buộc đủ tất cả.

`ShcnAreaPage` nhận `SubsystemAreaPageProps`, tái dùng `client` chung và phân phối component theo `scope`, `activeSubMenu`, `subPath`. Đọc quyền từ `managementPermissions` hoặc `area.navPermissions`; dùng capability theo bản ghi cho nút thao tác. Tái dùng trang SHCN hiện có thay vì viết lại toàn bộ UI.

Sau khi các khu vực cần phát hành đã sẵn sàng, đăng ký `shcnModule` vào `frontend/src/app/navigation/areaRegistry.tsx`. Route frontend do khung dựng là `/quan-ly/shcn/...`, `/don-vi/shcn`, `/lop/shcn`, `/ca-nhan/shcn`; chúng khác URL API ở bước 4.

Điểm chuyển đổi cần chú ý: `App.tsx` hiện chỉ bật `useShcnNavigation` khi SHCN chưa có trong registry. Thêm một entry SHCN sẽ tắt cầu nối menu cũ cho toàn SHCN. Không đăng ký descriptor một màn khi vẫn cần các menu cũ mà chưa có đường truy cập mới; việc code có thể chia nhỏ, nhưng thời điểm phát hành registry phải bảo đảm các luồng đang dùng có đường đi đầy đủ. `releasedNavigation` chỉ giới hạn menu, không thay backend guard.

Chuyển các link điều hướng nội bộ/URL cũ sang route mới bằng mapping frontend được thống nhất. Không xóa `LegacyAdapter` hoặc menu của module khác. Các endpoint/probe SHCN cũ chỉ bỏ khi không còn consumer.

Kết quả cần kiểm: menu, URL trực tiếp và nút khớp quyền; đổi tài khoản không giữ quyền cũ; thay quyền có thể refresh theo cơ chế chung; lỗi `degradedModules: ["SHCN"]` có phản hồi/thử lại, không hiện như không có dữ liệu.

**Bước 9. Cấp quyền cho người dùng qua quản trị hiện có.**

Developer đăng ký permission/trần và nối handler; Admin cấu hình template trong trần và cấp grant. Admin không tự tạo mã permission để API tự hiểu.

Trên môi trường được phép, vào `/quan-tri/nguoi-dung` kiểm tài khoản có `CTSV_USER`/`ctsv.access`, danh tính CTSV và liên kết đã xác minh. Phân biệt `accountId` UUID, `userId` nội bộ và ID hồ sơ cán bộ/sinh viên.

Vào `/quan-tri/phan-quyen`, chọn đúng người, role trực tiếp và phân hệ `SHCN`, thời hạn, ngoại lệ và lý do theo manifest được duyệt. Các role quản lý nghiệp vụ chuẩn yêu cầu danh tính cán bộ; không cấp `admin_ctsv` để thay quyền chuyên viên. Người quản trị cần `ctsv.roles.manage` nhưng không tự có quyền nghiệp vụ SHCN.

Các API hiện có để đối chiếu:

```text
GET  /api/ctsv/nen-tang/quan-tri/phan-quyen/vai-tro
GET  /api/ctsv/nen-tang/quan-tri/phan-quyen/vai-tro/cv_ctsv/phan-he/SHCN/quyen
GET  /api/ctsv/nen-tang/quan-tri/phan-quyen/cap-quyen
POST /api/ctsv/nen-tang/quan-tri/phan-quyen/cap-quyen
GET  /api/ctsv/nen-tang/toi/quyen-han
```

Xem [AuthzAdminController](../../src/main/java/pbl6/ctsv/foundation/authz/admin/AuthzAdminController.java) nếu tự viết công cụ: tạo grant cần `Idempotency-Key`; sửa/thu hồi dùng ETag/`If-Match` của đúng grant; giữ reason/audit. Quyền sinh viên/lớp trưởng/GVCN/khoa được suy từ dữ liệu bước 5, không POST grant trực tiếp cho các role động.

Kiểm bootstrap của chính tài khoản đã cấp: `managementPermissions.SHCN` phản ánh nhánh quản lý; `contextualAreas.SHCN` phản ánh vai trò động. `authFunctions` của bootstrap chỉ chứa nhóm Auth/cổng truy cập; không tìm các quyền SHCN ở đó.

Provisioning DEV dùng công cụ có guard/audit/idempotency theo quy định repo, chỉ thực hiện khi được giao. Không tự copy mọi grant cũ sang grant chuẩn hoặc khôi phục quyền đã hết hạn/thu hồi.

**Bước 10. Kiểm chứng và ngừng cơ chế cũ theo từng nhóm.**

Viết/chuyển test theo mapping được chốt trước mỗi nhóm; chạy test tập trung, SQL/HTTP trên DB test được phép và smoke desktop theo mức tác động. Các tên ca dưới đây là đề xuất cho tutorial, chưa phải test đã có hoặc đã chạy.

| Ca đề xuất | Kết quả cần chứng minh |
|---|---|
| SHCN-AZ-01 | Có grant chuẩn SHCN, thiếu role Auth SHCN cũ: dùng được chức năng đã chuyển |
| SHCN-AZ-02 | Chỉ có role/grant cũ: không dùng được chức năng đã chuyển |
| SHCN-AZ-03 | GVCN/lớp trưởng đúng lớp được phép; đổi ID sang lớp khác bị chặn |
| SHCN-AZ-04 | Người phụ trách khoa A không xem/sửa/ký khoa B ngoài nhánh được phép |
| SHCN-AZ-05 | Có permission ký nhưng sai trách nhiệm hoặc signer assignment: bị chặn |
| SHCN-AZ-06 | Bỏ permission khỏi template hoặc tắt permission/role: API và UI phản ánh đúng decision |
| SHCN-AZ-07 | Grant tương lai/hết hạn/thu hồi không cấp quyền; DENY một đường không xóa đường khác còn cấp |
| SHCN-AZ-08 | Chỉ còn lịch sử: được đọc đúng hồ sơ nhưng mutation bị backend chặn |
| SHCN-AZ-09 | Danh sách, count, export, lookup và PDF đều giới hạn scope, không chỉ trang chi tiết |
| SHCN-AZ-10 | Chuyên viên không xem biên bản lớp; TK/Trưởng khoa không ký thay nhau |
| SHCN-AZ-11 | Worker kiểm lại quyền trước side effect và giữ accepted-work/consent semantics |
| SHCN-AZ-12 | URL mới, URL cũ, lỗi nguồn/degraded và đổi tài khoản không mở đường vòng |

Ví dụ lệnh unit/MockMvc cho nhóm đợt từ `ctsv/`, sau khi cập nhật test cho dependency mới:

```powershell
.\mvnw.cmd -o -B -ntp test '-Dtest=DotServiceTest,DotHttpTest'
```

Ví dụ kiểm frontend liên quan từ `ctsv/frontend/`:

```powershell
node --experimental-strip-types --test tests/authz-navigation.test.mjs tests/authz-store.test.mjs tests/shcn-shell-navigation.test.mjs
npm.cmd run build
```

Bổ sung test module mới vào đúng runner; các lệnh mẫu trên không tự bao phủ toàn bộ refactor. `mvn test` không chạy các lớp `*IT`; dự án dùng Failsafe ở pha integration-test/verify. Chỉ chạy IT sau khi xác minh cấu hình DB test riêng và fixture được phép, không dùng DEV làm đích mặc định cho test reset/cleanup. Khi hoàn tất từng nhóm, hồi quy phần bị ảnh hưởng; làm một lượt liên luồng khi chuyển xong toàn SHCN.

Tìm các nguồn quyền cũ còn sót để review:

```powershell
rg -n 'TaiKhoan_VaiTro|VaiTro_ChucNang|ChucNang|phan_quyen_nguoi_dung|shcn_lop_truong|shcn_thu_ky_khoa|shcn_truong_khoa' src/main/java/pbl6/ctsv/shcn
rg -n 'probeRoundAccess|probeFacultyScope|loadShcnNavigation|startsWith.*shcn' frontend/src/features/shcn frontend/src/app
```

Mỗi kết quả phải được phân loại: quyết định quyền cũ cần bỏ, dữ liệu lịch sử cần giữ, hoặc consumer chưa chuyển. Không xóa các chuỗi lịch sử hoặc assertion nghiệp vụ chỉ để tìm kiếm không còn kết quả.

Chỉ ngừng cấp mới role/grant cũ và dọn runtime legacy sau khi đã đối chiếu tài khoản, dữ liệu phân công, đường dẫn và quyền PDF/worker. Giữ migration/history/FK/audit; không DROP bảng Auth/Foundation dùng chung trong task SHCN. Ghi rõ kết quả mock, SQL/HTTP thật, browser thật và phần chưa xác minh.

Bắt đầu bằng `shcn.dot.manage` cho Chuyên viên trên nhóm đợt và mẫu. Kiểm riêng các đường đọc dùng chung cho Phó phòng, Kiến nghị và Tổng hợp trước khi chuyển. Sau đó áp dụng cùng cách kiểm cho các nhóm tiếp theo.
