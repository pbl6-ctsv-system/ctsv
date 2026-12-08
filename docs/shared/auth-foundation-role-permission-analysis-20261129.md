# Phân tích hai cơ chế Role/Permission: Auth và Foundation

Ngày: **29/11/2026**. Source tham chiếu tại HEAD **27f3352** của CTSV; tài liệu kiến trúc/contract từ workspace `nghiepvu`. Đây là báo cáo phân tích và đề xuất, **không phải thiết kế thay thế đã được phê duyệt**.

Chỉ đọc source, migration, contract, hướng dẫn bàn giao và một số test source. Không truy cập DB, không gọi API, không chạy test có fixture, không đổi code/migration/cấu hình/Git. Chỉ tạo file báo cáo mới này theo yêu cầu. Những nhận xét về API bên dưới mô tả implementation trong source, không khẳng định tiến trình DEV đang bật đủ mọi feature hoặc dữ liệu DEV nhất quán.

## 1. Kết luận dễ hiểu

Hiện tại có **một cơ chế đăng nhập/JWT**, nhưng có **hai nơi biểu diễn quyền**:

- **Auth** trả lời: tài khoản đăng nhập là ai, còn hoạt động không, phiên còn hợp lệ không, tài khoản có quyền Auth hoặc quyền truy cập CTSV không.
- **Foundation** trả lời: người dùng CTSV tương ứng có vai trò nghiệp vụ gì, trong phân hệ/phạm vi đơn vị nào và trong khoảng thời gian nào.
- Quyền nghiệp vụ còn cần kiểm **đúng đối tượng, người được giao, bước xử lý, phiên bản và trạng thái**. Có role không đồng nghĩa được thao tác mọi hồ sơ/tài liệu.

**Tách tài khoản với người dùng nghiệp vụ là lựa chọn kiến trúc được ghi rõ, có lý do hợp lý.** Nhưng cách quản lý role/permission giữa các module hiện chưa thống nhất: MGHP/Học bổng kiểm mã role Foundation; SHCN kết hợp permission Auth với grant Foundation. Đặc biệt SHCN thực sự có danh mục role cùng mã ở hai bảng.

Vì vậy:

1. **Thống nhất giao diện quản lý trong Admin:** làm được, ít ảnh hưởng hơn việc đổi storage.
2. **Thống nhất nguồn role/permission về Auth:** làm được về kỹ thuật nhưng là refactor liên module, không chỉ chuyển menu hoặc copy dữ liệu.
3. **Chỉ dùng nguyên trạng 5 bảng RBAC Auth rồi bỏ Foundation role/grant:** không bảo toàn được scope/thời hạn/hành vi hiện tại. Muốn đi hướng này phải mở rộng mô hình grant và chuyển các consumer/FK/lịch sử có kiểm soát.

## 2. Điều gì là quyết định được ghi trong tài liệu?

| Nguồn đã đọc | Nội dung được ghi rõ | Ý nghĩa và giới hạn |
|---|---|---|
| [Kiến trúc chung:80](D:/7rd_semester/pbl6_src/nghiepvu/01-thiet-ke/kien-truc-va-quy-tac-cong-tac.md:80) | Auth sở hữu tài khoản, JWT/refresh và quyền chung; caller nội bộ dùng public interface, kiểm fresh state/binding/fail-closed | Đây là ranh giới kiến trúc được ghi nhận, không phải suy luận của báo cáo |
| [Thiết kế Auth DB:13](D:/7rd_semester/pbl6_src/nghiepvu/01-thiet-ke/auth/auth-db-design.md:13) | Không gộp `TaiKhoan` với `nguoi_dung`, `VaiTro` với `vai_tro`, hoặc `ChucNang` với capability MGHP; không FK Auth→Foundation | Tài liệu chủ động giữ hai mô hình; không chứng minh rằng không bao giờ được refactor |
| [Contract Auth:7](D:/7rd_semester/pbl6_src/nghiepvu/01-thiet-ke/auth/api-contracts/auth-api.md:7) | Quyền chung/Auth và quyền MGHP vẫn tách; UUID Auth khác ID local | Không thể coi cùng tên role hoặc cùng số ID là cùng bản ghi |
| [Contract Foundation:98](D:/7rd_semester/pbl6_src/nghiepvu/01-thiet-ke/ctsv/api-contracts/ctsv-foundation-api.md:98) | Admin Auth không tự có `ctsv.roles.manage`; cấp quyền MGHP qua allowlist riêng | Không có quy tắc hiện hành rằng `AUTH_ADMIN` được làm mọi nghiệp vụ |
| [Contract Foundation:99](D:/7rd_semester/pbl6_src/nghiepvu/01-thiet-ke/ctsv/api-contracts/ctsv-foundation-api.md:99) | Grant MGHP P01 là global, không nhận scope/thời hạn trong body; revoke kết thúc hiệu lực và giữ lịch sử, không thu hồi Auth token | Phân biệt khả năng schema chung với API MGHP đang hỗ trợ |
| [Auth DB:270](D:/7rd_semester/pbl6_src/nghiepvu/01-thiet-ke/auth/auth-db-design.md:270) | Role ký CV/PP/PHT thuộc Foundation; không thêm role ký vào RBAC Auth chỉ vì có tài khoản | Củng cố quyết định cho MGHP; không được suy rộng rằng mọi module đều không dùng permission Auth |
| [Migration SHCN V15:11](D:/7rd_semester/pbl6_src/ctsv/src/main/resources/db/migration/V15__shcn_role_permissions.sql:11) | Comment ghi Foundation lưu scope grant, Auth sở hữu danh mục role/permission; mã canonical là cầu nối | Đây là mô tả thiết kế nằm ngay trong migration SHCN; code thực tế được đối chiếu ở §5 |

Một số đoạn tài liệu còn giữ mốc cũ như “chưa triển khai” hoặc “8 bảng sẽ bổ sung”. Báo cáo dùng chúng để xác định **quyết định/ràng buộc**, còn sự tồn tại bảng/API lấy từ migration/source hiện tại. Không dùng những câu lịch sử đó để phủ nhận code đã có.

**Không có căn cứ để kết luận tác giả “quên RBAC”, “làm nhầm” hoặc “buộc phải có hai hệ thống vì Spring Boot/SQL Server”.** Điều xác minh được là: thiết kế đã chọn tách và implementation hiện có các consumer khác nhau.

## 3. Hai mô hình khác nhau cụ thể thế nào?

### 3.1. Auth: role–permission gắn với tài khoản

Migration [V6:11](D:/7rd_semester/pbl6_src/ctsv/src/main/resources/db/migration/V6__auth_module.sql:11) tạo `TaiKhoan` với UUID, mật khẩu, trạng thái, token generation và rowversion. [V6:23](D:/7rd_semester/pbl6_src/ctsv/src/main/resources/db/migration/V6__auth_module.sql:23) tạo `VaiTro`, `ChucNang`; [V6:37](D:/7rd_semester/pbl6_src/ctsv/src/main/resources/db/migration/V6__auth_module.sql:37) tạo hai bảng nối.

```text
TaiKhoan(UUID) → TaiKhoan_VaiTro → VaiTro → VaiTro_ChucNang → ChucNang
```

`AuthRepository.functions()` join đúng chuỗi trên, lọc role/function đang hoạt động: [AuthRepository:99](D:/7rd_semester/pbl6_src/ctsv/src/main/java/pbl6/ctsv/auth/AuthRepository.java:99). `AuthService.actor()` kiểm account active, tokenVersion rồi mới kiểm mã chức năng: [AuthService:117](D:/7rd_semester/pbl6_src/ctsv/src/main/java/pbl6/ctsv/auth/AuthService.java:117).

V6 seed `AUTH_ADMIN` với `auth.accounts.manage`, `auth.rbac.read`; `CTSV_USER` có `ctsv.access`: [V6:202](D:/7rd_semester/pbl6_src/ctsv/src/main/resources/db/migration/V6__auth_module.sql:202). `AUTH_ADMIN` không được seed mặc nhiên với `ctsv.access` tại migration này.

Auth hiện có **8 bảng**, không chỉ 5: còn `RefreshToken`, `NhatKyAuth`, `LienKetHoSo` ([V6:47](D:/7rd_semester/pbl6_src/ctsv/src/main/resources/db/migration/V6__auth_module.sql:47), [V6:58](D:/7rd_semester/pbl6_src/ctsv/src/main/resources/db/migration/V6__auth_module.sql:58), [V6:77](D:/7rd_semester/pbl6_src/ctsv/src/main/resources/db/migration/V6__auth_module.sql:77)). Nói “dùng 5 bảng RBAC” không được hiểu là bỏ audit/refresh/profile binding.

### 3.2. Foundation: role gắn với người dùng và ngữ cảnh nghiệp vụ

Baseline đã có `nguoi_dung` và mapping đăng nhập trước khi V6 bổ sung Auth: [V1:26](D:/7rd_semester/pbl6_src/ctsv/src/main/resources/db/migration/V1__baseline.sql:26), [V1:40](D:/7rd_semester/pbl6_src/ctsv/src/main/resources/db/migration/V1__baseline.sql:40). `vai_tro` và `phan_quyen_nguoi_dung` ở [V1:51](D:/7rd_semester/pbl6_src/ctsv/src/main/resources/db/migration/V1__baseline.sql:51), [V1:60](D:/7rd_semester/pbl6_src/ctsv/src/main/resources/db/migration/V1__baseline.sql:60).

Một grant Foundation có:

- `nguoi_dung_id`, `vai_tro_id`;
- `ma_phan_he`;
- `don_vi_id`, `bao_gom_don_vi_con`;
- `hieu_luc_tu`, `hieu_luc_den`;
- người cấp và thời điểm tạo.

Ngược lại, cạnh Auth `TaiKhoan_VaiTro` hiện chỉ có `TaiKhoanID`, `VaiTroID`, với PK ghép đúng hai cột. Nó chưa chứa scope đơn vị hoặc thời hạn cho từng lần cấp. **Đây là khác biệt schema thực tế, không phải lý do kỹ thuật khiến Auth không thể được mở rộng.**

Foundation không có bảng role→function tương đương `VaiTro_ChucNang`. Ví dụ tham số tên `capability` trong `FoundationSecurity.authorize()` thực tế được đối chiếu với **`vai_tro.ma`**, không với `ChucNang`: [FoundationSecurity:23](D:/7rd_semester/pbl6_src/ctsv/src/main/java/pbl6/ctsv/foundation/web/FoundationSecurity.java:23), [FoundationSecurity:67](D:/7rd_semester/pbl6_src/ctsv/src/main/java/pbl6/ctsv/foundation/web/FoundationSecurity.java:67). `ctsv.roles.manage` dù giống tên permission vẫn đang được lưu/kiểm như một role Foundation.

### 3.3. Vì sao cần `nguoi_dung` riêng?

Auth UUID là danh tính tài khoản; `nguoi_dung.id` là danh tính nghiệp vụ local. Foundation resolve `(issuer, sub)` qua `dinh_danh_dang_nhap`, chỉ chấp nhận mapping đã xác minh, user active/chưa xóa: [FoundationSecurity:30](D:/7rd_semester/pbl6_src/ctsv/src/main/java/pbl6/ctsv/foundation/web/FoundationSecurity.java:30).

**Thống nhất role không đồng nghĩa xóa `nguoi_dung`.** Các hồ sơ, actor, sinh viên và lịch sử CTSV còn dùng ID local. Việc đổi liên kết Auth cũng không tự đổi owner hồ sơ; tài liệu quy định đối soát mapping riêng: [Auth DB:232](D:/7rd_semester/pbl6_src/nghiepvu/01-thiet-ke/auth/auth-db-design.md:232), [Auth DB:240](D:/7rd_semester/pbl6_src/nghiepvu/01-thiet-ke/auth/auth-db-design.md:240).

Cột mật khẩu legacy trong `nguoi_dung` không phải nguồn đăng nhập hiện tại. Source Auth đọc `dbo.TaiKhoan`: [AuthRepository:23](D:/7rd_semester/pbl6_src/ctsv/src/main/java/pbl6/ctsv/auth/AuthRepository.java:23); hướng dẫn persistence cũng nói rõ hai entity không phải cùng đối tượng: [persistence:12](D:/7rd_semester/pbl6_src/ctsv/docs/shared/persistence.md:12).

## 4. Một request hiện được kiểm như thế nào?

```mermaid
flowchart TD
    A[JWT CTSV] --> B[Auth xác minh chữ ký và claims]
    B --> C{API thuộc loại nào?}
    C --> D[API quản trị Auth: account active, tokenVersion, ChucNang]
    C --> E[API CTSV: mapping issuer/sub sang nguoi_dung]
    E --> F[API nhạy cảm hoặc ghi: kiểm trạng thái Auth mới và ctsv.access]
    E --> G[GET thường được phép: JWT local và mapping]
    F --> H[Quyền nghiệp vụ theo module]
    G --> H
    H --> I[Role Foundation hoặc kết hợp Auth permission và scope]
    I --> J[Ownership, assignment, bước, phiên bản, trạng thái]
```

- JWT tạo ra chỉ có thông tin định danh/thời gian/tokenVersion trong đoạn mint token; không chứa danh sách quyền nghiệp vụ: [AuthJwt:40](D:/7rd_semester/pbl6_src/ctsv/src/main/java/pbl6/ctsv/auth/AuthJwt.java:40).
- `requireCtsvAccess()` kiểm mới account/version và quyền **`ctsv.access`**; nó không tự kiểm xem người đó là CV/PHT: [AuthService:133](D:/7rd_semester/pbl6_src/ctsv/src/main/java/pbl6/ctsv/auth/AuthService.java:133), [AuthService:153](D:/7rd_semester/pbl6_src/ctsv/src/main/java/pbl6/ctsv/auth/AuthService.java:153).
- Foundation gọi gate Auth khi `online=true`, rồi kiểm local mapping/role trong transaction: [FoundationSecurity:30](D:/7rd_semester/pbl6_src/ctsv/src/main/java/pbl6/ctsv/foundation/web/FoundationSecurity.java:30).
- Không phải mọi GET đều gọi fresh Auth. Chính sách GET thường/GET nhạy cảm/mọi lệnh ghi được ghi ở [Auth contract:113](D:/7rd_semester/pbl6_src/nghiepvu/01-thiet-ke/auth/api-contracts/auth-api.md:113); ví dụ source danh mục dùng `online=false` tại [FoundationController:33](D:/7rd_semester/pbl6_src/ctsv/src/main/java/pbl6/ctsv/foundation/web/FoundationController.java:33).

Do đó cách hỏi “API kiểm Auth **hay** Foundation?” cần hiểu là **lớp nào quyết định hành động nghiệp vụ**; nhiều API thực tế kiểm **cả hai**, không phải chọn một bỏ một.

## 5. API thực tế đang dùng cơ chế nào?

| API / nhóm ví dụ | Lớp quyết định quyền | Dẫn chứng source |
|---|---|---|
| `POST /api/xac-thuc/dang-nhap`, refresh/logout | Credential/refresh Auth; không cần role nghiệp vụ để xác thực tài khoản | [AuthController:37](D:/7rd_semester/pbl6_src/ctsv/src/main/java/pbl6/ctsv/auth/AuthController.java:37) |
| `GET /api/xac-thuc/toi` | Account/tokenVersion hiện hành, trả roles/functions Auth | [AuthService:126](D:/7rd_semester/pbl6_src/ctsv/src/main/java/pbl6/ctsv/auth/AuthService.java:126) |
| `GET /api/xac-thuc/phan-quyen` | `auth.rbac.read` từ RBAC Auth | [AuthAdministration:97](D:/7rd_semester/pbl6_src/ctsv/src/main/java/pbl6/ctsv/auth/AuthAdministration.java:97) |
| Tạo/xem/sửa/khóa/reset account; PUT/DELETE role account tại `/api/xac-thuc/tai-khoan/...` | `auth.accounts.manage`, account/version, ETag; không dùng local role MGHP | [AuthAdministration:13](D:/7rd_semester/pbl6_src/ctsv/src/main/java/pbl6/ctsv/auth/AuthAdministration.java:13), [AuthAdministration:112](D:/7rd_semester/pbl6_src/ctsv/src/main/java/pbl6/ctsv/auth/AuthAdministration.java:112), [AuthAdministration:168](D:/7rd_semester/pbl6_src/ctsv/src/main/java/pbl6/ctsv/auth/AuthAdministration.java:168) |
| `GET /api/xac-thuc/noi-bo/tai-khoan/{id}/trang-thai-bao-mat` | Service key/capability `auth.security-state.read`; không phải grant Foundation hoặc role người dùng | [AuthController:63](D:/7rd_semester/pbl6_src/ctsv/src/main/java/pbl6/ctsv/auth/AuthController.java:63), [AuthController:164](D:/7rd_semester/pbl6_src/ctsv/src/main/java/pbl6/ctsv/auth/AuthController.java:164) |
| `GET /api/ctsv/nen-tang/sinh-vien` | Auth JWT/fresh access + local `mghp_chuyen_vien` | [FoundationController:21](D:/7rd_semester/pbl6_src/ctsv/src/main/java/pbl6/ctsv/foundation/web/FoundationController.java:21) |
| GET/PUT/DELETE `/api/ctsv/nen-tang/nguoi-dung/{id}/vai-tro-mghp...` | Auth fresh gate + local `ctsv.roles.manage`, phân hệ CTSV; role đích phải thuộc allowlist MGHP | [FoundationController:58](D:/7rd_semester/pbl6_src/ctsv/src/main/java/pbl6/ctsv/foundation/web/FoundationController.java:58), [FoundationSecurity:67](D:/7rd_semester/pbl6_src/ctsv/src/main/java/pbl6/ctsv/foundation/web/FoundationSecurity.java:67), [FoundationRepository:158](D:/7rd_semester/pbl6_src/ctsv/src/main/java/pbl6/ctsv/foundation/repository/FoundationRepository.java:158) |
| `GET /api/ctsv/mghp/ho-so` và detail | Auth + Foundation; nhánh staff cần CV, nhánh SV cần identity/ownership. Danh sách SV thường không fresh Auth như staff; detail nhạy cảm dùng fresh | [ApplicationController:51](D:/7rd_semester/pbl6_src/ctsv/src/main/java/pbl6/ctsv/mghp/application/ApplicationController.java:51), [ApplicationController:70](D:/7rd_semester/pbl6_src/ctsv/src/main/java/pbl6/ctsv/mghp/application/ApplicationController.java:70) |
| Quản lý cấu hình chính sách/đợt MGHP | Auth fresh + Foundation `mghp_chuyen_vien`, ngoài guard nguồn/trạng thái của command | [ConfigurationAccess:6](D:/7rd_semester/pbl6_src/ctsv/src/main/java/pbl6/ctsv/mghp/configuration/ConfigurationAccess.java:6) |
| `GET /api/ctsv/mghp/bao-cao/tong-quan`, `/ho-so` | Auth fresh + local CV hoặc PP/PHT, khác phạm vi operations/results | [ReportsController:12](D:/7rd_semester/pbl6_src/ctsv/src/main/java/pbl6/ctsv/mghp/reports/ReportsController.java:12), [ReportsService:21](D:/7rd_semester/pbl6_src/ctsv/src/main/java/pbl6/ctsv/mghp/reports/ReportsService.java:21) |
| `POST /api/ctsv/yeu-cau-ky/{id}/gui-ky` | Auth + local role MGHP **và đúng người được giao/bước/nguồn** | [SigningController:38](D:/7rd_semester/pbl6_src/ctsv/src/main/java/pbl6/ctsv/mghp/application/SigningController.java:38), [SigningService:56](D:/7rd_semester/pbl6_src/ctsv/src/main/java/pbl6/ctsv/mghp/application/SigningService.java:56), [SigningAccess:16](D:/7rd_semester/pbl6_src/ctsv/src/main/java/pbl6/ctsv/mghp/application/SigningAccess.java:16) |
| `/api/ctsv/mghp/quan-tri-ky/su-co`, `/chung-thu` | Auth fresh + local global role `mghp_quan_tri_ky` | [SigningSupportController:13](D:/7rd_semester/pbl6_src/ctsv/src/main/java/pbl6/ctsv/mghp/application/SigningSupportController.java:13), [SigningCertificateController:10](D:/7rd_semester/pbl6_src/ctsv/src/main/java/pbl6/ctsv/mghp/application/SigningCertificateController.java:10), [SigningSupportAccess:11](D:/7rd_semester/pbl6_src/ctsv/src/main/java/pbl6/ctsv/mghp/application/SigningSupportAccess.java:11) |
| `/api/ctsv/hoc-bong/kkht/dot-xet` | Auth fresh + Foundation global role `hoc_bong_chuyen_vien`, phân hệ `HOC_BONG` | [RoundController:25](D:/7rd_semester/pbl6_src/ctsv/src/main/java/pbl6/ctsv/hocbong/kkht/round/RoundController.java:25), [RoundController:80](D:/7rd_semester/pbl6_src/ctsv/src/main/java/pbl6/ctsv/hocbong/kkht/round/RoundController.java:80), [RoundAccess:39](D:/7rd_semester/pbl6_src/ctsv/src/main/java/pbl6/ctsv/hocbong/kkht/round/RoundAccess.java:39) |
| `GET /api/shcn/khoa/pham-vi`, đọc/ghi `/api/shcn/khoa/phan-cong...` | Auth fresh + permission Auth + grant Foundation + phạm vi khoa | [PhanCongKhoaController:59](D:/7rd_semester/pbl6_src/ctsv/src/main/java/pbl6/ctsv/shcn/phancongkhoa/controller/PhanCongKhoaController.java:59), [PhanCongKhoaService:31](D:/7rd_semester/pbl6_src/ctsv/src/main/java/pbl6/ctsv/shcn/phancongkhoa/service/PhanCongKhoaService.java:31), [JdbcPhanCongKhoaFoundation:27](D:/7rd_semester/pbl6_src/ctsv/src/main/java/pbl6/ctsv/shcn/foundation/JdbcPhanCongKhoaFoundation.java:27) |

Đây là bảng phân loại các nhóm implementation đã đối chiếu, không thay API Catalog đầy đủ. Không suy cơ chế API Điểm rèn luyện từ tên bảng: package DRL hiện được rà chỉ thấy entity/repository/reference/config, chưa thấy controller HTTP để phân loại tại snapshot này.

### Điểm đặc biệt của SHCN

`JdbcPhanCongKhoaFoundation` join **cả** `phan_quyen_nguoi_dung`, `vai_tro`, `VaiTro`, `TaiKhoan_VaiTro`, `VaiTro_ChucNang`, `ChucNang`. Hai role catalogue nối bằng **mã role**, không bằng ID. Nó đòi cả hai role active, function active, grant đúng `SHCN` và còn hiệu lực; sau đó mở rộng đơn vị con theo grant: [JdbcPhanCongKhoaFoundation:27](D:/7rd_semester/pbl6_src/ctsv/src/main/java/pbl6/ctsv/shcn/foundation/JdbcPhanCongKhoaFoundation.java:27), [JdbcPhanCongKhoaFoundation:60](D:/7rd_semester/pbl6_src/ctsv/src/main/java/pbl6/ctsv/shcn/foundation/JdbcPhanCongKhoaFoundation.java:60).

Service vẫn kiểm đúng khoa của đối tượng: [PhanCongKhoaService:39](D:/7rd_semester/pbl6_src/ctsv/src/main/java/pbl6/ctsv/shcn/phancongkhoa/service/PhanCongKhoaService.java:39). Nhánh đợt SHCN cũng kết hợp hai mô hình nhưng đòi global grant: [JdbcDotReference:17](D:/7rd_semester/pbl6_src/ctsv/src/main/java/pbl6/ctsv/shcn/dotsinhhoat/reference/JdbcDotReference.java:17).

V15 seed cùng mã SHCN vào hai role catalogue, đồng thời seed permission Auth. V33 thêm permission ký/gửi phân công: [V15:5](D:/7rd_semester/pbl6_src/ctsv/src/main/resources/db/migration/V15__shcn_role_permissions.sql:5), [V33:34](D:/7rd_semester/pbl6_src/ctsv/src/main/resources/db/migration/V33__shcn_faculty_assignment_signing.sql:34). Hướng dẫn SHCN còn yêu cầu cấp cả role Auth và global grant Foundation, nêu rõ hai transaction riêng: [SHCN readiness:41](D:/7rd_semester/pbl6_src/ctsv/docs/shcn/dev-readiness.md:41), [SHCN readiness:62](D:/7rd_semester/pbl6_src/ctsv/docs/shcn/dev-readiness.md:62).

**Kết luận:** câu “Auth chỉ quản lý quyền chung, không có permission nghiệp vụ nào” không còn đúng cho toàn source CTSV. Nó đúng với cách phân tách MGHP đang dùng, nhưng SHCN đã có permission nghiệp vụ trong Auth.

## 6. Có trùng lặp hoặc mâu thuẫn không?

### 6.1. Những khác biệt là có chủ đích

| Tình huống giả định, không phải dữ liệu DEV đã quan sát | Kết quả theo code | Có phải mâu thuẫn? |
|---|---|---|
| Có Auth account hợp lệ nhưng không có grant CV MGHP | Có thể đăng nhập; không đủ quyền xét MGHP | Không; đăng nhập khác quyền nghiệp vụ |
| Có `AUTH_ADMIN` nhưng không có local `ctsv.roles.manage` | Quyền quản trị Auth không bảo đảm quản trị grant MGHP | Không; hai quyền quản trị đã được tách trong contract |
| Có grant MGHP nhưng account mất `ctsv.access` hoặc bị khóa | Request có fresh gate bị chặn | Không; cần đủ các lớp điều kiện |
| Thu hồi local CV nhưng Auth account còn hợp lệ | Không còn quyền CV ở lần kiểm tiếp; vẫn có thể dùng chức năng Auth được phép | Không; đây là semantics đã chốt |
| SHCN chỉ được cấp role ở một nơi | Không đạt phép join hai lớp; hoặc chưa đủ scope để truy cập khoa | Phù hợp implementation SHCN, nhưng khó vận hành nếu UI không giải thích đủ |

Test source thể hiện rõ mục tiêu thu hồi local role không thu hồi account Auth: [FoundationHttpIT:164](D:/7rd_semester/pbl6_src/ctsv/src/test/java/pbl6/ctsv/auth/FoundationHttpIT.java:164) mong API sinh viên trả403 sau revoke, còn `/api/xac-thuc/toi` vẫn200. **Chỉ đọc test, không tuyên bố ca đó đã chạy trong lượt này.**

### 6.2. Trùng lặp và technical debt xác minh được

1. **Trùng role catalogue ở SHCN là có thật.** Hai bảng chứa cùng mã role; hiệu lực của role, cạnh account-role và scope grant phải nhất quán mới dùng được. Không có căn cứ từ lượt đọc source này để nói dữ liệu DB đang sai, nhưng có nhiều điểm cần quản trị/đối soát hơn một catalogue.
2. **Cơ chế quyết định action không nhất quán giữa module.** MGHP/Học bổng chủ yếu kiểm role code trong Java; SHCN đọc permission từ `ChucNang`. Thêm một permission mới trong Admin Auth không tự có tác dụng với API MGHP đang hardcode role.
3. **Thuật ngữ dễ nhầm.** `VaiTro`/`vai_tro`, `auth.accounts.manage`/`ctsv.roles.manage`, và tham số tên `capability` nhưng thực chất là role code. Không phải cùng một ID, cùng namespace hoặc cùng evaluator.
4. **Admin hiện chưa quản lý toàn bộ grant nghiệp vụ bằng một chức năng.** Foundation repository chỉ liệt kê/cấp bốn role MGHP, đọc grant `maPhanHe='MGHP'`: [FoundationRepository:37](D:/7rd_semester/pbl6_src/ctsv/src/main/java/pbl6/ctsv/foundation/repository/FoundationRepository.java:37), [FoundationRepository:153](D:/7rd_semester/pbl6_src/ctsv/src/main/java/pbl6/ctsv/foundation/repository/FoundationRepository.java:153). Nó không phải trình quản trị scope/time mọi module, dù bảng nền tảng có các cột ấy.
5. **Coupling trực tiếp giữa module với bảng Auth.** Adapter SHCN join bảng Auth thay vì nhận projection permission qua public Auth interface. Kiến trúc chung hướng caller qua public interface ở [kiến trúc:80](D:/7rd_semester/pbl6_src/nghiepvu/01-thiet-ke/kien-truc-va-quy-tac-cong-tac.md:80). Đây là độ kết dính source quan sát được; không đủ bằng chứng để kết luận tác giả tự ý vi phạm phê duyệt, vì migration/hướng dẫn SHCN mô tả cầu nối này rõ ràng.

**Chưa xác minh:** có grant bị lệch trên DB thật hay không; tần suất Admin cấp thiếu một phía; có lỗi vượt quyền runtime hay không. Các điểm này cần một đợt kiểm được cho phép riêng, không suy từ sự tồn tại hai bảng.

## 7. Quản lý thống nhất trong Admin có làm được không?

### Phương án A — một giao diện quản trị, giữ hai storage hiện tại

**Khả thi và ít rủi ro nhất nếu vấn đề chính là Admin khó sử dụng.**

Admin chọn một tài khoản, thấy người dùng CTSV được mapping, quyền hệ thống, quyền nghiệp vụ và scope/thời hạn hiện có. UI giải thích riêng “được đăng nhập”, “được làm gì”, “trong phạm vi nào”; dùng backend quyền thực tế để hiển thị quyền hiệu lực thay vì chỉ các tên role.

Backend tiếp tục dùng public boundary và contract hiện có; phần scope/time/module chưa có API quản lý phải được thiết kế/duyệt thêm. Không tự join/ghi Auth repository từ frontend hoặc controller tổng hợp. Không giả hai lệnh cấp Auth/CTSV là một transaction atomic: Auth đang dùng **REQUIRES_NEW** tại [AuthService:28](D:/7rd_semester/pbl6_src/ctsv/src/main/java/pbl6/ctsv/auth/AuthService.java:28).

Phương án này **thống nhất trải nghiệm**, chưa thống nhất database catalogue. Nó cũng không tự giải quyết việc thiếu editor role→permission: màn “Danh mục quyền Auth” hiện chủ yếu đọc RBAC, còn API hiện có cấp/thu hồi role tài khoản. Contract hiện không mở CRUD danh mục quyền: [Auth contract:33](D:/7rd_semester/pbl6_src/nghiepvu/01-thiet-ke/auth/api-contracts/auth-api.md:33); [AuthAdminPage:72](D:/7rd_semester/pbl6_src/ctsv/frontend/src/features/auth/pages/AuthAdminPage.tsx:72).

### Phương án B — Auth là nguồn chuẩn role/permission, giữ scope nghiệp vụ rõ ràng

**Khả thi, là hướng hợp lý nếu mục tiêu dài hạn thật sự là một nơi định nghĩa/cấp role–permission.** Nhưng phải chốt mô hình trước:

- Catalogue role/function và policy cấp quyền có một nguồn chuẩn tại Auth.
- Scope phân hệ/đơn vị/đơn vị con, thời hạn và lịch sử grant vẫn có chỗ lưu và evaluator tương ứng. Có thể mở rộng mô hình cấp role Auth hoặc giữ grant scope riêng; đây là lựa chọn thiết kế chưa được duyệt, không phải bảng/API đã có.
- `nguoi_dung`/trusted binding/ownership vẫn tồn tại. Không thay UUID account vào mọi FK nghiệp vụ.
- Các consumer MGHP, Học bổng, SHCN, file access, worker và menu đều phải chuyển sang public authorization contract nhất quán; không chỉ seed thêm hàng `ChucNang`.
- Catalogue `vai_tro` cũ có thể còn cần giữ để đọc lịch sử/FK trong giai đoạn chuyển; chỉ bỏ sau khi chứng minh không còn consumer/dependency.

Đích đến có thể là **5 bảng làm lõi RBAC**, nhưng không thể hứa giữ nguyên 5 bảng như hôm nay mà vẫn mô tả toàn bộ scoped/time-bound grant. Không khuyến nghị tạo một role riêng cho từng khoa/kỳ chỉ để tránh sửa mô hình: số role sẽ tăng và ý nghĩa phạm vi khó kiểm soát.

### Phương án C — bỏ Foundation grants, dùng nguyên 5 bảng Auth hiện có

**Không khuyến nghị.** Cạnh account-role không biểu diễn được quyền cùng role nhưng khác đơn vị/thời hạn; không giữ được lịch sử từng lần cấp bằng chính cạnh hiện hành; các consumer/FK vẫn trỏ role local. Chỉ đổi tên role, copy ID hoặc gán thêm `CTSV_USER` sẽ không giải quyết được vấn đề.

## 8. Những chức năng/ràng buộc có nguy cơ bị ảnh hưởng

| Phần bị tác động | Rủi ro khi chuyển thẳng về Auth | Điều phải bảo toàn |
|---|---|---|
| Đăng nhập, khóa tài khoản, phiên cũ | Thay grant nghiệp vụ có thể làm logout toàn tài khoản do Auth tăng tokenVersion; mất `ctsv.access` chặn cả hệ thống | Credential/JWT/refresh/lock và ngữ nghĩa thu hồi phải phân biệt rõ với revoke một quyền nghiệp vụ |
| Cấp/thu hồi grant | Auth xóa cạnh current; Foundation đóng `hieu_luc_den`. Copy dữ liệu dễ làm mất lịch sử hoặc mở rộng thời gian | Thời điểm/actor cấp/thu hồi, CAS/ETag/audit; chỉ những grant còn hiệu lực mới tạo quyền |
| Phân quyền SHCN theo khoa | Mất `don_vi_id` hoặc descendant flag có thể làm người của khoa A thấy/sửa khoa B | Đúng scope khoa, chức năng read/prepare/sign/submit và hiệu lực |
| Học bổng | `RoundAccess` còn đọc role Foundation; audit Học bổng còn FK tới `vai_tro` | Chuyên viên được phép và FK lịch sử. [V16:68](D:/7rd_semester/pbl6_src/ctsv/src/main/resources/db/migration/V16__hoc_bong_t01_round.sql:68) |
| MGHP tiếp nhận/xét/công bố/báo cáo | Chuyển cấp quyền nhưng evaluator chưa đổi gây mất quyền; mapping quá rộng gây cấp cả chức năng không được giao | Các vai trò và guard hiện hành, bao gồm visibility kết quả trước/sau công bố |
| Ký số và xem/tải PDF | Role `được ký` rộng hơn quyền ký đúng tài liệu; bỏ assignment/bước có thể cho ký hoặc đọc sai đối tượng | Đúng signer, role, tài liệu, bước, consent, phiên bản và trạng thái. [SigningAccess:19](D:/7rd_semester/pbl6_src/ctsv/src/main/java/pbl6/ctsv/mghp/application/SigningAccess.java:19) |
| Worker ký đã nhận consent | Dùng tokenVersion như request mới sẽ làm logout phá lượt đã nhận; chỉ kiểm account access mà bỏ role mới có thể tiếp tục khi quyền nghiệp vụ đã bị thu hồi | Giữ accepted-work semantics và kiểm lại quyền nghiệp vụ trước side effect. [SigningAccess:15](D:/7rd_semester/pbl6_src/ctsv/src/main/java/pbl6/ctsv/mghp/application/SigningAccess.java:15), [AuthService:149](D:/7rd_semester/pbl6_src/ctsv/src/main/java/pbl6/ctsv/auth/AuthService.java:149) |
| Admin ký số | Gộp với AUTH_ADMIN dễ làm mọi quản trị tài khoản có quyền xử lý sự cố/gia hạn | Quyền quản trị ký riêng; không ký thay, không tự đọc mọi PDF |
| Mapping và ownership | Dùng UUID/role Auth thay người CTSV có thể chuyển nhầm actor/owner | Trusted issuer/sub binding, local user và toàn bộ FK/history của người nghiệp vụ |
| Menu/direct URL | Menu có thể đổi trước khi backend hoặc ngược lại; người thấy chức năng nhưng API403 | Menu và evaluator cùng nguồn quyền, backend vẫn kiểm từng đối tượng |
| FK role local dùng chung | Drop `vai_tro` có thể thất bại hoặc làm hỏng history | FK của grants/đối tượng nhận thông báo/công việc chung và audit Học bổng. [V1:2283](D:/7rd_semester/pbl6_src/ctsv/src/main/resources/db/migration/V1__baseline.sql:2283), [V1:2387](D:/7rd_semester/pbl6_src/ctsv/src/main/resources/db/migration/V1__baseline.sql:2387), [V1:2394](D:/7rd_semester/pbl6_src/ctsv/src/main/resources/db/migration/V1__baseline.sql:2394). Đây là kiểm phụ thuộc vật lý, không đề xuất khôi phục task UI MGHP đã rút |

Source thu hồi hai phía: [AuthAdministration:112](D:/7rd_semester/pbl6_src/ctsv/src/main/java/pbl6/ctsv/auth/AuthAdministration.java:112) thay role account, tăng generation và audit; [FoundationService:112](D:/7rd_semester/pbl6_src/ctsv/src/main/java/pbl6/ctsv/foundation/web/FoundationService.java:112) cấp/revoke grant local, touch root user và audit. Chúng không phải hai endpoint thay thế lẫn nhau.

## 9. Đánh giá kiến trúc và khuyến nghị

**Phần hợp lý nên giữ:** một Auth/JWT chung; tài khoản khác danh tính nghiệp vụ; ràng buộc đăng nhập khác quyền hành động; scope/thời gian/ownership nằm trong phép kiểm; không coi Admin tài khoản là superuser mọi nghiệp vụ.

**Technical debt nên xử lý:** danh mục role trùng ở SHCN; cách khai báo action permission khác nhau giữa module; truy vấn phân quyền phân tán/coupling trực tiếp với bảng Auth; quản trị viên phải cấp ở nhiều nơi; tên role/capability dễ nhầm. Đây là đánh giá kỹ thuật dựa vào source nêu trên, không phải kết luận về động cơ tác giả hoặc bằng chứng lỗ hổng runtime.

Tôi khuyến nghị:

1. Nếu ưu tiên hiện tại là **Admin dùng dễ hơn**, chọn A: một màn quản trị, thấy rõ quyền hiệu lực và phần còn thiếu, chưa di chuyển bảng.
2. Nếu owner xác nhận muốn **một nguồn chuẩn RBAC thật sự**, lập refactor theo B với sự phối hợp owner các module. Không mở rộng từ một task MGHP thành sửa ngầm toàn hệ thống.
3. Trước code, inventory consumer/FK/seed/worker/menu và chốt mapping mã/ID, scope/time, quyền cấp quyền và semantics revoke. Không sửa migration cũ hoặc drop bảng đang dùng để “đồng nhất”.
4. Chuyển từng consumer có đối chiếu kết quả trước/sau; tránh hai nguồn được ghi độc lập vô thời hạn. Nếu có giai đoạn chuyển tiếp, phải biết rõ nguồn nào là chuẩn và xử lý cấp quyền dở dang ra sao.
5. Kiểm riêng: Auth-only/local-only/both, sai khoa/đơn vị con, grant tương lai/hết hạn/thu hồi, role/function inactive, SV ownership, PP/PHT assignment, Admin Auth tách Admin ký, worker đã nhận consent, audit rollback và concurrent grant/revoke. Đây là kế hoạch kiểm cần có nếu triển khai, **chưa chạy trong báo cáo này**.

**Câu trả lời cuối:** thiết kế hiện tại có cơ sở kiến trúc được ghi nhận, nhưng implementation quyền đã phát triển thành nhiều biến thể và có technical debt cần chuẩn hóa. Hợp nhất **quản trị** là việc nhỏ hơn; hợp nhất **nguồn quyền** là một refactor có thể làm nhưng phải giữ đầy đủ scope, thời gian, lịch sử và guard nghiệp vụ. Không có căn cứ để chọn “xóa Foundation role ngay” chỉ vì Auth đã có năm bảng RBAC.
