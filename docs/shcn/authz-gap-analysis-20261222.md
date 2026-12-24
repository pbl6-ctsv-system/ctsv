# Đối chiếu báo cáo SHCN với AUTHZ hiện tại — 22/12/2026

Phạm vi: đọc báo cáo rà soát ngày 17/12, cập nhật owner ngày 18/12 và working tree CTSV tại HEAD `a3a67c4`. Bao gồm thay đổi local về đơn vị GVCN; không coi source HEAD là bằng chứng về binary đang chạy. Đây là phân tích và đề xuất triển khai; chưa chuyển quyền, chạy migration, provisioning hoặc kiểm SQL/HTTP trong lượt này.

Nguồn: [báo cáo rà soát](../../../NGHIEP_VU/BAO_CAO_RA_SOAT_TOAN_DIEN_SHCN.md), [bàn giao AUTHZ](../shared/authz-team-handover.md), [cập nhật GVCN ngày 18/12](staff-unit-lookup-20261218.md), [tutorial chuyển đổi](authz-integration-tutorial-20261218.md). Bộ permission từng trách nhiệm và binding vào role chuẩn được cụ thể hóa trong [ma trận permission](authz-permission-matrix-20261222.md).

**Quyết định owner mới trong phiên 22/12:** Chuyên viên đã chốt 6 permission tại mục 0.1 và Phó phòng đã chốt 2 permission tại mục 0.2 của ma trận. Các mã nhỏ trong phân tích dưới đây là cơ sở runtime trước tối giản; nhóm đợt khi triển khai chuyển sang `shcn.dot.manage`, không cấp lại bộ CV 16 quyền/PP 6 quyền. Bộ tối giản cho các role còn lại đang là đề xuất mục 0.3–0.4, chưa được owner chốt. Chưa có thay đổi source/catalog/DB.

**Cập nhật sau rà soát tiếp:** owner chọn thêm quyền đọc GVCN để giữ nguyên khung AUTHZ; bộ đề xuất là `shcn.lop.read` + `shcn.bienBanLop.signGvcn`. Đã tìm thấy chức vụ nguồn `CV1220 — Thư ký khoa` cùng 8 cán bộ trong CSV/seed; không còn giả định dữ liệu nguồn chưa có Thư ký. Vấn đề cần giải quyết là nguồn phân công SHCN, public projection và account binding; xem [đánh giá dữ liệu/nghiệp vụ Thư ký](secretary-role-assessment-20261222.md).

## 1. Kết luận từ báo cáo còn áp dụng đến đâu?

| Phát hiện | Đối chiếu hiện tại | Hướng xử lý |
|---|---|---|
| A1: thiếu dữ liệu nền, danh tính và liên kết tài khoản | Đúng về loại điều kiện cần có. Các số 223 cán bộ, 7.354 SV, 228 lớp, V103 và 14 bảng trống là snapshot ngày 17/12; không dùng làm inventory sau reseed/đồng bộ | Kiểm lại sau khi nguồn và đồng bộ ổn định; tách hồ sơ SIS, tài khoản Auth, liên kết người dùng và phân công nghiệp vụ |
| A1/T02: phải bổ sung `qua_trinh_cong_tac` để chọn GVCN | Đã được quyết định 18/12 thay thế. Lookup/validate SHCN dùng `can_bo.don_vi_nguon_id` | Giữ bộ lọc đơn vị/nguồn/hiện diện và cờ nghỉ hưu/hết hiệu lực hiện hành; không bổ sung công tác chỉ để đáp ứng điều kiện cũ |
| A2: lịch dạy nạp thiếu vẫn có thể được hiểu là rảnh | Còn trong code: `JdbcGvcnTimetableAdapter` kiểm EXISTS theo kỳ rồi INNER JOIN `shcn.shcn_lop_hoc_phan` | Xử lý coverage/readiness riêng; chưa có căn cứ nói đã phát sinh lịch sai thực tế |
| A3/T05: SHCN chưa tích hợp AUTHZ chuẩn | Còn trong code: không có lời gọi `FoundationAuthzPort` hoặc implementation `SubsystemContextualRoleContributor` trong backend SHCN; 11 file còn JOIN quyền legacy | Chuyển catalog, điểm kiểm quyền, nguồn phân công, API, worker/file và menu theo cùng mapping |
| A4/A5: N+1 và over-fetch | Vẫn có đường đọc bổ sung khi tạo DTO đợt; kiến nghị hydrate nguồn toàn đợt và xử lý từng ID | Đo rồi tối ưu riêng, giữ lock/CAS/audit và hành vi nghiệp vụ |
| A6/A7: tài liệu cũ và phạm vi Trưởng khoa/lịch sử | Còn cần thống nhất phạm vi quyết định và thời điểm hiệu lực | Không dùng fixture nhiều khoa cũ hoặc quyền lịch sử để tự cấp quyền hiện tại |

V107 đã tạo `dbo.lop_hoc_phan` cho resource đồng bộ thứ 27. Adapter xếp lịch SHCN vẫn đọc bảng khác là `shcn.shcn_lop_hoc_phan`. Vì vậy, đồng bộ đủ 27 resource không tự chứng minh SHCN đã có đủ mapping lịch dạy; cần đối chiếu/chuyển adapter và tiêu chí coverage trong một thay đổi có contract, không chỉ bỏ strict mode.

Báo cáo ghi 1.183 backend test và 319 frontend test đã chạy ngày 17/12. Đây là bằng chứng lịch sử với giới hạn mock/unit đã nêu trong báo cáo, không phải kết quả chạy lại ngày 22/12 hoặc nghiệm thu SQL/CA/browser.

## 2. AUTHZ thực tế đang hoạt động thế nào?

Ba trách nhiệm tách nhau:

1. Auth xác thực tài khoản/phiên và quyền vào cổng `ctsv.access`.
2. Foundation quản lý catalog quyền CTSV, role, template, trần, grant quản lý và DENY.
3. Phân hệ xác minh người dùng có quan hệ gì với bản ghi, thời hạn phân công, trạng thái và quyền ký trên hồ sơ đó.

[FoundationAuthzPort](../../src/main/java/pbl6/ctsv/foundation/api/FoundationAuthzPort.java) có hai nhánh:

| Nhánh | Cách kiểm | Điều không được suy ra |
|---|---|---|
| Quản lý | `checkManagement(userId, SHCN, permission)` | Có grant ở DRL/Học bổng hoặc là admin không tự có quyền SHCN |
| Động | SHCN xác minh quan hệ trước, rồi `checkDynamic(role, SHCN, permission)` | Phương thức không nhận userId, khoa, lớp, kỳ hoặc chế độ lịch sử; nó không xác minh ownership |

Catalog gồm `dbo.quyen`, `dbo.vai_tro`, `dbo.vai_tro_tran_quyen`, `dbo.vai_tro_quyen`. Grant trực tiếp đọc từ `phan_quyen_nguoi_dung` với `la_grant_chuan=1`; DENY gắn từng grant tại `phan_quyen_nguoi_dung_tu_choi`. Source: [AuthzGrantReader](../../src/main/java/pbl6/ctsv/foundation/authz/AuthzGrantReader.java), [PermissionResolver](../../src/main/java/pbl6/ctsv/foundation/authz/PermissionResolver.java).

Quyền quản lý là hợp các đường cấp còn hiệu lực: `(template ∩ ceiling ∩ quyền/role đang bật) − DENY của từng grant`. DENY ở grant A không triệt quyền vẫn được grant B hợp lệ cấp. Quyền động dùng template/trần/kill switch của role động sau khi phân hệ xác minh phân công; không có DENY cá nhân tự động trong `checkDynamic()`.

Grant chuẩn hiện bắt buộc `don_vi_id IS NULL`, `bao_gom_don_vi_con=0`; API cấp grant chuẩn chỉ nhận role gán trực tiếp. Không thể chuyển grant khoa cũ thành grant chuẩn bằng cách đổi mỗi `la_grant_chuan`. Xem [V60](../../src/main/resources/db/migration/V60__authz_m1_schema.sql) và [AuthzGrantAdminService](../../src/main/java/pbl6/ctsv/foundation/authz/admin/AuthzGrantAdminService.java).

[SubsystemContextualRoleContributor](../../src/main/java/pbl6/ctsv/foundation/api/SubsystemContextualRoleContributor.java) cho mỗi phân hệ báo tối đa bốn role, mỗi role một lần: `sinh_vien`, `lop_truong`, `gvcn`, `khoa`. Foundation kết hợp chúng vào bootstrap `GET /api/ctsv/nen-tang/toi/quyen-han`:

- `managementPermissions.SHCN`: quyền quản lý.
- `contextualAreas.SHCN`: khu vực cá nhân/lớp/đơn vị; có `ACTIVE` hoặc `HISTORY_ONLY`.
- `degradedModules`: contributor lỗi không được hiểu thành người dùng không có phân công.
- `authFunctions`: nhóm Auth/cổng; không phải nơi đọc permission SHCN.

Bootstrap phục vụ điều hướng. `HISTORY_ONLY` chỉ lọc permission `chi_doc` ở projection này; backend SHCN vẫn phải kiểm quyền ghi trên từng hồ sơ. Hồ sơ bàn giao chỉ đọc; ngoại lệ contract cho pinned GVCN cũ còn quyền ký tiếp biên bản đang mở phải được giữ, không gắn HISTORY_ONLY chỉ vì người đó không còn phụ trách lớp hiện tại. Một người có cả phân công mới và hồ sơ cũ không vì khu vực mang mode ACTIVE mà được sửa mọi hồ sơ.

## 3. Mapping vai trò SHCN đề xuất

Đây là mapping để lập contract/test và triển khai, chưa phải quyết định tự chuyển mọi tài khoản legacy.

| Người làm việc | Role AUTHZ/khu vực | Phần SHCN phải kiểm thêm |
|---|---|---|
| Chuyên viên | `cv_ctsv` + grant `SHCN` / `QUAN_LY` | Trạng thái đợt, bản tổng hợp, kiến nghị đã được tiếp nhận; role này không cấp đọc nội dung/PDF biên bản lớp |
| Phó phòng | `pho_truong_phong` + grant `SHCN` / `QUAN_LY` | Đúng hồ sơ xác nhận hoặc thông báo chờ ký, người ký và thứ tự ký |
| BGH ký tổng hợp | `pho_hieu_truong` + grant `SHCN` / `QUAN_LY` | Mapping tên BGH phải khớp chức trách được phê duyệt; đúng người, đúng tài liệu và bước ký |
| Trưởng khoa | `khoa` / `DON_VI` | Trách nhiệm TRUONG_KHOA đang hiệu lực tại đúng khoa; phân công GVCN và ký bước 2 báo cáo |
| Thư ký khoa | `khoa` / `DON_VI` | Trách nhiệm THU_KY_KHOA đang hiệu lực tại đúng khoa; chuẩn bị báo cáo và ký bước 1 |
| GVCN | `gvcn` / `LOP` | Đúng phân công/lớp/đợt; người của lịch đã phát hành và quy tắc bàn giao |
| Lớp trưởng | `lop_truong` / `LOP` | Đúng SV được giao lớp trưởng của lớp trong học kỳ; không chỉ đang học lớp đó |
| Sinh viên | `sinh_vien` / `CA_NHAN` | Đúng liên kết hồ sơ và lớp của học kỳ; chỉ lịch đã phát hành |

Một người có thể có nhiều đường cấp hợp lệ; phải đánh giá trên đối tượng đang truy cập rồi hợp quyền. Có role GVCN của lớp A không được dùng như GVCN của lớp B. Admin quản trị tài khoản/quyền vẫn phải có phân công hoặc grant nghiệp vụ riêng nếu muốn làm việc SHCN.

## 4. Cần chốt nguồn khoa/lớp như thế nào?

Không bắt đầu từ câu hỏi cấp role gì cho tài khoản. Bắt đầu từ dữ liệu có thẩm quyền chứng minh trách nhiệm, phạm vi và thời hạn.

### 4.1. Lớp trưởng: tái sử dụng nguồn đã đồng bộ

Foundation hiện có public API [StudentReferenceSource.findAssignedClassLeaders](../../src/main/java/pbl6/ctsv/foundation/api/StudentReferenceSource.java), đọc `phan_cong_lop` theo nguồn, lớp, học kỳ và `ma_chuc_vu_nguon='LT'`; trả toàn bộ ứng viên kể cả xung đột, không tự trao quyền.

Đề xuất dùng API này thay `findActiveClassPresidentsByClasses()` đang nhận diện bằng `shcn_lop_truong` + grant toàn cục. Sau đó SHCN đối chiếu liên kết user–SV, lớp theo kỳ và điều kiện đúng một LT/lớp của luồng phát hành. Không lấy người đầu tiên nếu nguồn có nhiều LT, không đổi lớp phó thành lớp trưởng để đủ dữ liệu.

Các public reader dùng `VerifiedSourceContext`. Gọi `FoundationSyncReadPort.acquireVerifiedSnapshotGate(requiredResources)` theo contract ngay đầu transaction DB, không cache context hoặc import repository/entity nội bộ Foundation. Không thêm gate này tùy tiện sau các truy vấn đã giữ khóa khác.

### 4.2. GVCN: giữ nguồn phân công nghiệp vụ SHCN

SHCN đã có quy trình khoa lập → tổng hợp → xác nhận/ký → bản có hiệu lực, và snapshot GVCN trong lịch phát hành. Đây là nguồn nên giữ để suy vai trò GVCN của SHCN.

`StaffReferenceSource.findAssignedHomeroomTeachers()` cũng có dữ liệu cố vấn lớp SIS nhưng không tự đồng nghĩa với phân công SHCN đã được phê duyệt. Không âm thầm đổi sang nguồn đó khi refactor quyền.

Khi ký biên bản, đối chiếu GVCN trên lịch/hồ sơ và người ký đã khóa; phân công mới có thể cho đọc bàn giao theo contract, không tự đổi người ký của hồ sơ cũ.

### 4.3. Trưởng khoa/Thư ký: cần nguồn trách nhiệm riêng

`can_bo.don_vi_nguon_id` chứng minh đơn vị để chọn GVCN theo quyết định 18/12. Nó không chứng minh mọi cán bộ của khoa đều là Trưởng khoa hoặc Thư ký.

Foundation có public [StaffReferenceSource](../../src/main/java/pbl6/ctsv/foundation/api/StaffReferenceSource.java); implementation đã ánh xạ `CV1209 → TRUONG_KHOA`, `CV1210 → PHO_TRUONG_KHOA`. Có thể tận dụng làm dữ kiện/candidate nếu được chọn làm nguồn thẩm quyền cho SHCN. API đó chưa biểu diễn trách nhiệm Thư ký khoa, thời hạn ủy nhiệm và ngoại lệ kiêm nhiệm của SHCN. Bộ lọc serving của reader chung cũng khác bộ chọn GVCN SHCN ngày 18/12; không thay adapter lookup chỉ để tiện dùng chung rồi vô tình đổi tập GVCN.

Đối chiếu db_ref mới xác nhận `CV1220 → Thư ký khoa` và 8 cán bộ có chức vụ đó trong bộ Đào tạo/seed. Đây là thiếu sót projection hiện tại, không phải bằng chứng SIS thiếu chức vụ. Hai cán bộ cùng trỏ khoa 110 và các khoa chưa có ứng viên vẫn cần người có thẩm quyền xác nhận phân công, không tự lấy một bản ghi.

Khuyến nghị tạo một boundary thuộc SHCN, ví dụ `ShcnFacultyDutySource`, trả các phân công đã được duyệt cho TRUONG_KHOA/THU_KY_KHOA. Mỗi phân công tối thiểu có cán bộ, khoa, trách nhiệm, bắt đầu/kết thúc hiệu lực và nguồn/căn cứ xác nhận; thay đổi cần người thực hiện, lý do và audit. Nếu chưa có nguồn bên ngoài đáp ứng, bổ sung dữ liệu phân công trong schema SHCN và contract quản lý tương ứng. Tên lớp/bảng ở đây là đề xuất, chưa phải schema được phê duyệt.

Lấy tập cán bộ/đơn vị để xác minh qua public Foundation port; không tạo thêm grant khoa chuẩn trong Foundation, không dựng một hệ role–permission thứ ba trong bảng phân công này. Phân công chỉ trả lời ai chịu trách nhiệm ở đâu; quyền chức năng vẫn lấy từ AUTHZ.

Chốt bằng văn bản trước khi đặt constraint: một Trưởng khoa/một khoa áp dụng cho người/cán bộ hay tài khoản; cấm/chấp nhận kiêm nhiệm thế nào; ai được lập/thu hồi phân công; thời điểm cắt quyền ký; chính sách người cũ đọc lịch sử. Cấu hình DEV một khoa không tự là ràng buộc dữ liệu toàn hệ thống.

### 4.4. Một role `khoa` không thay được hai trách nhiệm

SPI hiện chỉ có KHOA. Template có thể chứa các quyền cho cả hai trách nhiệm, nhưng SHCN phải giới hạn prepare/sign theo phân công và bước của hồ sơ. Thư ký không ký bước Trưởng khoa, Trưởng khoa không tự ký bước Thư ký.

`navPermissions` của KHOA có thể rộng hơn hành động thực tế của từng người trong khoa. Nút/tab và capability SHCN cần kết hợp AUTHZ với trách nhiệm đã xác minh; không chỉ nhìn template chung. Nếu muốn cấu hình hai role động độc lập ngay trong quản trị AUTHZ chung, cần thiết kế thay đổi SPI/catalog/schema chung với owner Foundation; đó là phạm vi lớn hơn tích hợp SHCN bằng port hiện có.

## 5. Các phần mã cần sửa

Đề xuất thêm trong `pbl6.ctsv.shcn.authz`: hằng số permission, service gọi public AUTHZ port, policy kiểm đối tượng, contributor và bộ chuyển lỗi. Tên cụ thể có thể theo conventions module; không cần thay framework hoặc viết lại UI/nghiệp vụ.

11 điểm legacy được tìm thấy:

| File trong `src/main/java/pbl6/ctsv/shcn` | Thay đổi |
|---|---|
| `foundation/JdbcPhanCongKhoaFoundation.java` | Tách `quyen()` khỏi lookup; scope lấy từ trách nhiệm khoa đã xác minh; giữ thay đổi lookup GVCN ngày 18/12 |
| `dotsinhhoat/reference/JdbcDotReference.java` | Bỏ quyết định `permissions()` từ Auth JOIN; service dùng `checkManagement` |
| `phancongtonghop/reference/JdbcPhanCongTongHopReference.java` | Chuyển quyền đọc/lập/trình/xác nhận/ký; giữ guard nguồn và quy trình tổng hợp |
| `lichhop/reference/JdbcLichHopReference.java` | Chuyển quyền xếp lịch; giữ luật lịch/phòng/khóa và kiểm lại tại tác vụ nền |
| `thongbaodot/reference/JdbcThongBaoDotReference.java` | Chuyển quyền chuẩn bị/trình/duyệt ký thông báo |
| `phathanh/repository/PhatHanhRepository.java` | Chuyển quyền phát hành và cách resolve người nhận/permission; giữ điều kiện GVCN, đúng một LT và cảnh báo SV thường |
| `kiennghi/repository/KienNghiRepository.java` | Chuyển quyền đọc/manage/export, không nới tập kiến nghị được tiếp nhận |
| `xemlich/repository/XemLichRepository.java` | Bỏ permission/scopes từ role cũ; giữ lọc lịch đã phát hành, kỳ và visibility |
| `shared/access/JdbcShcnParticipantRoleAdapter.java` | Tách identity/membership khỏi permission; LT qua nguồn SIS, GVCN qua phân công SHCN, khoa qua nguồn trách nhiệm |
| `baocaokhoa/repository/BaoCaoKhoaRepository.java` | Phân nhánh quản lý/đơn vị theo permission và visibility, không hợp thành quyền toàn trường cho mọi role |
| `baocaokhoa/signing/BaoCaoKhoaSigningRepository.java` | Thay faculty scope và chọn người ký từ role legacy bằng phân công trách nhiệm và signer binding |

Đổi các service/config/test đang tiêu thụ booleans từ những reader này trong cùng thay đổi. Chỉ bỏ phần tự quyết định quyền legacy; giữ đọc định danh đã xác minh và dữ liệu lịch sử cần thiết.

Bắt buộc đi cùng bốn worker ký: `BghSigningWorker`, `PhoPhongSigningWorker`, `BienBanSigningWorker`, `BaoCaoKhoaSigningWorker`; hai signing access biên bản/báo cáo; bốn `Shcn*FileReadPolicy`; và job xếp lịch. Cùng một policy phải được dùng cho HTTP, PDF trực tiếp và worker trước side effect. Giữ accepted-work, consent, receipt/đối soát, hash, CAS, khóa hồ sơ và lịch sử ký; không phát lại ký mới chỉ vì việc kiểm quyền thay đổi.

## 6. Catalog, API và frontend

### Catalog

- Tạo migration mới theo version nhóm thống nhất; giữ nguyên V15/V18/V33/V70/V81 và history đã áp dụng.
- Đăng ký permission SHCN đang có handler thực tế trong `quyen`, trần và template của role phù hợp; đặt `chi_doc` theo hành vi thật, không suy từ GET/POST. Không mang permission cũ đã bỏ nghiệp vụ sang chỉ để đủ số 31.
- Tham khảo [V87](../../src/main/resources/db/migration/V87__hoc_bong_authz_integration.sql): guard metadata/transaction, không tự bật lại kill switch, tăng `authz_catalog_meta.catalog_version`. Không gộp catalog rollout với tự cấp grant cho mọi tài khoản.
- Chuyển CV/PP/BGH bằng manifest user–role–module–hiệu lực–DENY được đối chiếu; không tái tạo quyền đã thu hồi. Khoa/LT/GVCN/SV được suy từ quan hệ nghiệp vụ, không cấp grant động thủ công tại API grant quản lý.

### API

[AuthzEntryFilter](../../src/main/java/pbl6/ctsv/foundation/authz/AuthzEntryFilter.java) hiện bảo vệ khu vực `/api/ctsv/<module>/<area>`. SHCN hiện dùng `/api/shcn/**`, nên request accessor mới không tự có identity trên URL cũ.

Đích đề xuất để cập nhật contract/OpenAPI/consumer:

```text
/api/ctsv/shcn/quan-ly/...
/api/ctsv/shcn/don-vi/...
/api/ctsv/shcn/lop/...
/api/ctsv/shcn/ca-nhan/...
```

Controller ở namespace mới lấy identity qua `FoundationAuthzRequestContext`; service kiểm permission và scope. Nếu giữ URL cũ trong giai đoạn tương thích, route đó phải xác thực live và vào cùng service AUTHZ mới, không dùng `legacyAllowed OR authzAllowed` để cứu request bị DENY/kill switch.

Giữ `errorCode`/`authzAction`: `PERMISSION_DENIED`, `PERMISSION_REVOKED_OR_CHANGED`, `FEATURE_DISABLED_BY_KILLSWITCH`; hai lỗi sau yêu cầu tải lại capabilities. Lỗi nguồn/catalog không sẵn sàng trả 503 theo boundary chung, không giả thành danh sách rỗng. Giữ 403/404 che đối tượng theo contract, CORS/download/ETag/If-Match và revision.

### Frontend

Tạo plugin SHCN theo [kiểu plugin chung](../../frontend/src/shared/authz/authzTypes.ts), tái sử dụng trang hiện có và AuthClient. Menu quản lý dùng `managementPermissions.SHCN`; khu vực động dùng `contextualAreas.SHCN`; thao tác dùng thêm capability theo trách nhiệm/đối tượng. Có thể tái sử dụng cơ chế `RELOAD_CAPABILITIES` và `X-Authz-Revision` của HTTP/AuthzStore hiện hành.

Đăng ký tại [areaRegistry](../../frontend/src/app/navigation/areaRegistry.tsx) sau khi những luồng đang phát hành có đủ đường đi mới. `App.tsx:291` bật `useShcnNavigation` chỉ khi SHCN chưa được đăng ký; thêm plugin sẽ tắt menu dự phòng cho toàn SHCN, kể cả các màn chưa chuyển. Chuyển dần code được, nhưng không phát hành registry chỉ có màn đợt rồi làm mất phân công/biên bản/báo cáo.

Route frontend mới theo khung là `/quan-ly/shcn/...`, `/don-vi/shcn`, `/lop/shcn`, `/ca-nhan/shcn`; không lẫn thứ tự segment với URL API. Chuyển link nội bộ và deep link theo mapping; giữ route tương thích có cùng guard nếu cần.

## 7. Thứ tự triển khai và tiêu chí hoàn tất

| Bước | Đầu ra review được | Điều kiện kiểm |
|---|---|---|
| 1 | Bảng từng API → permission → khu vực → quan hệ đối tượng → trạng thái → ca kiểm; chốt trách nhiệm khoa/lớp và lịch sử | Có cả lookup, count/export, preview/PDF, ký, đối soát và job; quyết định CV không đọc biên bản được giữ |
| 2 | Boundary AUTHZ trong SHCN + catalog cho nhóm đợt + thay service/ref/controller/wiring/test liên quan | Grant chuẩn SHCN dùng được khi không có role Auth SHCN; chỉ role cũ không mở được nhánh đã chuyển |
| 3 | Chuyển quản lý tổng hợp, lịch, thông báo, phát hành, kiến nghị | Đúng từng permission, nhiều grant, DENY từng grant, kill switch, grant tương lai/hết hạn/thu hồi |
| 4 | Nguồn trách nhiệm khoa + reader LT qua SIS + giữ phân công GVCN và contributor SHCN | Hai khoa/hai lớp/hai kỳ kiểm chéo; nguồn thiếu hoặc xung đột không tự thành quyền |
| 5 | Chuyển biên bản/báo cáo, file và worker sang cùng policy | Quyền chức năng có nhưng sai người/sai khoa/sai bước vẫn bị chặn; worker kiểm lại trước dispatch; đối soát receipt đúng contract |
| 6 | Plugin/route/UI đầy đủ, chuyển link và ngừng menu/probe legacy của SHCN | Menu, URL trực tiếp, tab/nút, PDF cùng quyền; đổi account/quyền không giữ state cũ; degraded có thể thử lại |
| 7 | Provisioning được duyệt và đối soát account–user–profile–phân công–grant | Không sao chép UUID/ID SIS cũ sau reseed; đồng bộ hồ sơ không tự tạo tài khoản hoặc trách nhiệm |
| 8 | Hồi quy đa vai trò và ghi rõ môi trường/bằng chứng | Unit/MockMvc; SQL/HTTP fixture trong DB test riêng được cấp phép; smoke desktop đủ account/phạm vi; không coi mock là CA/SQL thật |

Ca bắt buộc thêm: Thư ký không ký bước Trưởng khoa và ngược lại; CV thuần không đọc biên bản/PDF; CV kiêm GVCN chỉ đọc lớp được giao theo nhánh GVCN; người chỉ có lịch sử không ghi; LT nguồn bị trùng không được chọn ngẫu nhiên; đổi GVCN không thay người ký trên lịch đã khóa; URL cũ không mở đường vòng; lấy lại PDF sau thu hồi phải theo cùng policy hiện hành.

Phần dữ liệu/xếp lịch A1/A2 là điều kiện nghiệm thu nghiệp vụ độc lập. Chuyển AUTHZ xong không tự hoàn tất đồng bộ, account binding, coverage lịch dạy hoặc nghiệm thu ký số.

## 8. Giới hạn của lần đối chiếu này

Đã đọc tài liệu và truy vết mã trong working tree, kiểm danh sách điểm quyền legacy và các public interface hiện có. Chưa chạy lại unit/build, SQL/HTTP, browser, CA/storage hoặc kiểm inventory DB. Tài liệu mới này không khẳng định catalog/grant trên DEV đang có số lượng giống snapshot 17/12. Không sửa source ứng dụng, migration, dữ liệu hay thay đổi quyền người dùng trong task phân tích.
