# Thiết kế kỹ thuật — Authentication & Authorization RBAC tập trung CTSV

**Ngày: 29/11/2026 · DESIGN FOR OWNER REVIEW · CHƯA TRIỂN KHAI.**

Mục tiêu kiến trúc do owner chốt: Auth quyết định toàn bộ quyền chức năng; 5 bảng lõi TaiKhoan → TaiKhoan_VaiTro → VaiTro → VaiTro_ChucNang → ChucNang. Không dùng Foundation role/scope/thời hạn làm nguồn quyền, không yêu cầu grant hai nơi. Các lựa chọn kỹ thuật và Permission mới dưới đây là **đề xuất để duyệt**, chưa phải contract/schema/code đã sửa.

Phạm vi lượt này: đọc source, 40 migration V1–V40, frontend, tài liệu; tạo duy nhất file thiết kế này. Không kết nối DB, gọi API, cấp quyền, chạy test ứng dụng, sửa file hiện hữu, commit/push. Báo cáo trước [Auth/Foundation](auth-foundation-role-permission-analysis-20261129.md) là đầu vào; các khuyến nghị giữ scope trong báo cáo trước không phải mục tiêu mới.

**Phạm vi kiểm kê có thể kiểm chứng:** quét 344 file Java, tìm 25 controller có @RestController và **192 mapping HTTP**. Một mapping regex có thể khớp nhiều URL; đây không phải số API trong catalogue kế hoạch hoặc số endpoint đã bật trên DEV. Bảng §6 có đủ 192 mapping, gồm endpoint retired. Đã đối chiếu các lớp security/access, service guard, SQL role/permission/FK, worker và menu liên quan; không tuyên bố đã đọc/kiểm thử từng dòng nghiệp vụ của mọi module hay quan sát dữ liệu DB thực tế.

## 1. Hiện trạng: phần nào là thiết kế, phần nào là code

| Kết luận xác minh | Bằng chứng |
|---|---|
| Thiết kế cũ tách Auth quyền chung và Foundation quyền nội bộ; Modular Monolith dùng public boundary | [Kiến trúc §4](../../../nghiepvu/01-thiet-ke/kien-truc-va-quy-tac-cong-tac.md#4-ranh-giới-module-và-dữ-liệu-chung). Đoạn trạng thái vật lý “Auth chưa có migration” trong tài liệu này là lịch sử; source hiện có V6, không dùng đoạn cũ để mô tả runtime hôm nay |
| Auth có 5 bảng RBAC và 3 bảng hỗ trợ, không chỉ 5 bảng vật lý | [V6__auth_module.sql:11](../../src/main/resources/db/migration/V6__auth_module.sql#L11): TaiKhoan, VaiTro, ChucNang, hai bảng cạnh; RefreshToken:47, NhatKyAuth:58, LienKetHoSo:77 |
| Auth đã tính hợp Permission DISTINCT từ các role active; không cần xây lại đăng nhập | [AuthRepository.java:99](../../src/main/java/pbl6/ctsv/auth/AuthRepository.java#L99); [AuthService.java:117](../../src/main/java/pbl6/ctsv/auth/AuthService.java#L117) |
| Auth JWT xác thực principal; live account/tokenVersion và function nằm ở bước actor/requireCtsvAccess, không phải mọi controller đều gọi permission | [AuthAccess.java:6](../../src/main/java/pbl6/ctsv/auth/AuthAccess.java#L6), [AuthService.java:115](../../src/main/java/pbl6/ctsv/auth/AuthService.java#L115) |
| Role account thay đổi hiện làm tăng PhienBanToken và thu hồi refresh | [AuthAdministration.java:112](../../src/main/java/pbl6/ctsv/auth/AuthAdministration.java#L112). Không âm thầm mang cơ chế logout này sang mọi thay đổi Role–Permission mới |
| MGHP hardcode role Foundation, kể cả menu; một số GET dùng online=false | [FoundationSecurity.java:15](../../src/main/java/pbl6/ctsv/foundation/web/FoundationSecurity.java#L15), [ConfigurationAccess.java:6](../../src/main/java/pbl6/ctsv/mghp/configuration/ConfigurationAccess.java#L6), [ApplicationController.java:65](../../src/main/java/pbl6/ctsv/mghp/application/ApplicationController.java#L65) |
| Học bổng dùng global hoc_bong_chuyen_vien và ghi roleId Foundation vào audit | [RoundAccess.java:39](../../src/main/java/pbl6/ctsv/hocbong/kkht/round/RoundAccess.java#L39), [ScholarshipAudit.java:29](../../src/main/java/pbl6/ctsv/hocbong/kkht/round/entity/ScholarshipAudit.java#L29) |
| SHCN trộn Permission Auth, role mã trùng Foundation, đơn vị/thời hạn | [JdbcPhanCongKhoaFoundation.java:24](../../src/main/java/pbl6/ctsv/shcn/foundation/JdbcPhanCongKhoaFoundation.java#L24), [JdbcDotReference.java:17](../../src/main/java/pbl6/ctsv/shcn/dotsinhhoat/reference/JdbcDotReference.java#L17) |
| Shared File đang có nhánh gắn với MGHP, không thể chỉ đổi navbar | [FileService.java:43](../../src/main/java/pbl6/ctsv/shared/files/FileService.java#L43), [FileService.java:89](../../src/main/java/pbl6/ctsv/shared/files/FileService.java#L89) |
| Admin Auth có đọc danh mục và cấp/thu hồi role tài khoản; chưa có editor Role–Permission hoặc CRUD role | [AuthController.java:78](../../src/main/java/pbl6/ctsv/auth/AuthController.java#L78), [AuthAdministration.java:97](../../src/main/java/pbl6/ctsv/auth/AuthAdministration.java#L97), [AuthAdminPage.tsx:72](../../frontend/src/features/auth/pages/AuthAdminPage.tsx#L72) |
| UI đang hợp functions Auth + boolean Foundation + quyền riêng Học bổng/SHCN | [modules.mjs:35](../../frontend/src/app/navigation/modules.mjs#L35), [App.tsx:109](../../frontend/src/app/App.tsx#L109) |

**Suy luận có căn cứ:** debt nằm ở nhiều evaluator/cầu nối role và quản trị phân tán. Không có bằng chứng trong lượt đọc này để nói DB đang có grant sai, bị tấn công hoặc tác giả đã thiết kế nhầm. Mục tiêu mới thay chủ đích cũ theo quyết định owner, không cần chứng minh mô hình cũ vốn vô lý.

## 2. Kiến trúc mục tiêu và ranh giới quyền

### 2.1. Quy tắc duy nhất

Permission hiệu lực(U) = tập DISTINCT mã ChucNang active qua cạnh account-role và role-permission hiện hành, với TaiKhoan active và VaiTro active. Không có direct user-permission, deny override, role hierarchy, ABAC, scope theo khoa, thời hạn grant hoặc role sinh tự động theo từng khoa.

- API chức năng kiểm Permission cố định. Role chỉ là nhóm cấu hình của Admin; module không kiểm MaVaiTro để cho phép chức năng.
- Thiếu/inactive Permission, role inactive, account bị khóa: từ chối. Có nhiều role thì UNION; thu một đường cấp mà còn đường khác thì Permission vẫn hiệu lực.
- Auth là nguồn duy nhất; không query phan_quyen_nguoi_dung/vai_tro để grant hay deny Permission.
- Role không tự có quyền vì tên “Admin/CV/PHT”; seed tạo quan hệ, không if(role == AUTH_ADMIN) bypass.
- Giữ credential/JWT/refresh/CSRF/CORS/TLS; login rate limit giữ false theo owner. Không đổi CA token hoặc secret service thành JWT user.
- ctsv.access giữ mã hiện hữu, là cửa vào API CTSV ngoài namespace Auth; ngoài nó phải có Permission chức năng tương ứng. Login/logout/refresh và self có ngoại lệ nêu §6; không tạo vòng phải có rbac.read mới đọc được quyền của chính mình.

### 2.2. Ba phép kiểm khác nhau

| Phép kiểm | Nguồn mục tiêu | Ví dụ |
|---|---|---|
| Quyền chức năng | Auth RBAC | Có mghp.hoSo.reviewOnline mới được kết luận online |
| Quan hệ đối tượng | Domain identity và dữ liệu gốc, sau khi đã có Permission | Sinh viên chỉ đọc hồ sơ của mình; người ký trùng người đã được giao trong buoc_ky |
| Điều kiện nghiệp vụ | Service/domain/SQL guard hiện có | Đã chốt online; PDF/hash/version đúng; ký đúng thứ tự; biên bản xong mới gửi QĐ |

Các phép kiểm đối tượng **không được cài lại scope Foundation**. Chỉ giữ ownership/assignment có dữ liệu nghiệp vụ thật và được mô tả công khai. Không đổi tên phan_quyen thành “phạm vi xử lý” rồi vẫn kiểm đơn vị của actor. DonViID trong hồ sơ/đợt/lớp vẫn là dữ liệu cần đúng quan hệ, nhưng không giới hạn quyền actor chỉ vì actor thuộc khoa đó.

**Identity không phải quyền:** giữ nguoi_dung, dinh_danh_dang_nhap, sinh_vien, quan hệ giảng viên và FK actor. Auth chỉ cấp quyền chức năng; thiếu hồ sơ sinh viên không thể trả kết quả người khác. Không dùng nguoi_dung.dang_hoat_dong như nguồn khóa tài khoản thứ hai: việc khóa truy cập thuộc TaiKhoan. Trạng thái/tombstone hồ sơ địa phương chỉ phục vụ kiểm tồn tại/đủ dữ liệu của nghiệp vụ, không làm mất Permission hiệu lực.

### 2.3. Những hệ quả không được giấu

| Thay đổi | Trước | Mục tiêu thuần RBAC | Tác động cần owner duyệt trước code |
|---|---|---|---|
| SHCN theo khoa | Permission + grant từng khoa/đơn vị con | Permission phân công áp dụng mọi khoa hợp lệ | Có thể đọc/sửa/chuẩn bị ở khoa khác; bộ lọc maKhoa chỉ là tìm dữ liệu, không là security scope |
| SHCN ký | Permission theo khoa + signer assignment | Permission sign toàn module + đúng người được giao tài liệu | Không ký thay người khác, nhưng người được cấp sign có thể được giao tài liệu khoa khác |
| Hiệu lực grant | Tự tới hạn/mất hạn qua hieu_luc_tu/den | Cạnh hiện hành không có thời hạn | Admin phải thu hồi thủ công; không giữ scheduler hoặc truy vấn thời hạn cũ làm quyền ngầm |
| Role trùng hai catalogue | Cần cấp hai phía ở SHCN | Một cấp trong Auth | Cấp Foundation cũ không tạo quyền; không tự sync sang Auth |
| Global MGHP/Học bổng | Global role cụ thể | Global Permission theo chức năng | Role mới bất kỳ có Permission vẫn thực hiện được; không bắt có tên CV |
| Nhiều chức năng trên một role cũ | Một role thường mở cả bộ module | Tách read/write/close/publish/sign | Có thể cấp “chỉ đọc” hoặc “xét nhưng không công bố” thực sự ở backend |
| Scope đọc tài liệu | File policy có role/đơn vị lẫn ownership | Permission đọc file + policy đối tượng khai báo rõ | Không để shared File tự suy “không phải sinh viên thì là CV” |

**Lựa chọn thiết kế khuyến nghị:** đi thẳng thuần RBAC như owner yêu cầu, chấp nhận và hiển thị rõ SHCN quyền toàn khoa. Nếu owner vẫn cần chỉ-khoa-A thì mục tiêu mới cần sửa chính thức; **không tự thêm mô hình scoped RBAC trong tài liệu này**.

## 3. ERD hiện tại và ERD đề xuất

Tên TaiKhoan/VaiTro khác bảng Foundation có dấu gạch dưới; không map ID giữa hai catalogue. Sơ đồ chọn những bảng liên quan, không thay ERD đầy đủ.

```mermaid
erDiagram
    TaiKhoan ||--o{ TaiKhoan_VaiTro : granted
    VaiTro ||--o{ TaiKhoan_VaiTro : assigned
    VaiTro ||--o{ VaiTro_ChucNang : owns
    ChucNang ||--o{ VaiTro_ChucNang : included
    TaiKhoan ||--o{ RefreshToken : sessions
    TaiKhoan ||--o{ LienKetHoSo : profile_links
    TaiKhoan ||--o{ NhatKyAuth : actor_or_target
    nguoi_dung ||--o{ dinh_danh_dang_nhap : identity_binding
    nguoi_dung ||--o{ phan_quyen_nguoi_dung : local_grants
    vai_tro ||--o{ phan_quyen_nguoi_dung : local_roles
    don_vi o|--o{ phan_quyen_nguoi_dung : local_scope
    vai_tro o|--o{ doi_tuong_nhan_thong_bao : audience
    vai_tro o|--o{ cong_viec : assignment
    vai_tro ||--o{ hb_nhat_ky : audit
```

Mục tiêu: **5 bảng lõi** cộng 3 bảng hỗ trợ đã có; không giới hạn toàn hệ chỉ có 5 bảng. LienKetHoSo và dinh_danh_dang_nhap nối thông qua trusted issuer/subject/profile; sơ đồ không bịa một FK account→nguoi_dung đang không có.

```mermaid
erDiagram
    TaiKhoan ||--o{ TaiKhoan_VaiTro : grants
    VaiTro ||--o{ TaiKhoan_VaiTro : groups
    VaiTro ||--o{ VaiTro_ChucNang : grants
    ChucNang ||--o{ VaiTro_ChucNang : permits
    TaiKhoan ||--o{ RefreshToken : authenticates
    TaiKhoan ||--o{ NhatKyAuth : audits
    TaiKhoan ||--o{ LienKetHoSo : identifies
    nguoi_dung ||--o{ dinh_danh_dang_nhap : trusted_identity
    nguoi_dung ||--o{ hb_nhat_ky : business_actor
    TaiKhoan {
        uuid ID PK
        bit TrangThai
        bigint PhienBanToken
        rowversion PhienBan
        bigint PhienBanPhanQuyen
    }
    VaiTro {
        bigint ID PK
        string MaVaiTro UK
        string TenVaiTro
        bit TrangThai
        rowversion PhienBan
    }
    ChucNang {
        bigint ID PK
        string MaChucNang UK
        string MaModule
        bit TrangThai
        rowversion PhienBan
    }
    TaiKhoan_VaiTro {
        uuid TaiKhoanID PK,FK
        bigint VaiTroID PK,FK
        datetimeoffset CapLuc
        uuid CapBoiID FK
    }
    VaiTro_ChucNang {
        bigint VaiTroID PK,FK
        bigint ChucNangID PK,FK
        datetimeoffset CapLuc
        uuid CapBoiID FK
    }
```

Không còn vai_tro/phan_quyen_nguoi_dung trong **đường quyết định quyền** sau cutover. Bảng cũ có thể còn tạm để di chuyển FK/lịch sử; giữ bảng vật lý không đồng nghĩa được đọc nó để authorize.

## 4. Thiết kế dữ liệu chi tiết

### 4.1. Từng bảng và từng thuộc tính

Nguồn schema hiện tại: [V6__auth_module.sql:11](../../src/main/resources/db/migration/V6__auth_module.sql#L11), [V1__baseline.sql:26](../../src/main/resources/db/migration/V1__baseline.sql#L26), [V7__foundation_access.sql:1](../../src/main/resources/db/migration/V7__foundation_access.sql#L1). Tên/cột “đề xuất” dưới đây chưa tồn tại trong migration.

| Bảng hiện tại | Vai trò hiện tại | Giữ/Xóa/Sửa | Cột/constraint đề xuất | Lý do / module API ảnh hưởng |
|---|---|---|---|---|
| TaiKhoan | Account, active, security generation, ETag rowversion | Giữ + sửa additive | Giữ ID UUID, username/hash/active/timestamps/PhienBanToken/PhienBan; thêm PhienBanPhanQuyen bigint NOT NULL default0 CHECK>=0 | CAS tập User–Role, tách đổi quyền khỏi logout; Auth và mọi API |
| VaiTro | Catalogue Role Auth | Sửa | Giữ ID bigint/code/name/active; thêm MoTa, PhienBan rowversion, TaoLuc/CapNhatLuc UTC, TaoBoiID/CapNhatBoiID nullable cho seed; code unique hiện có giữ nguyên; code không sửa/reuse | Admin tạo/đổi tên/vô hiệu hóa role; CAS Role–Permission |
| ChucNang | Permission Auth | Sửa | Giữ ID/code/name/active; thêm MaModule, MoTa, PhienBan rowversion; mã unique/case-sensitive giữ hiện có; không thêm endpoint tùy ý để “tạo quyền” | Module để nhóm UI; metadata không cấp quyền, code gắn handler |
| TaiKhoan_VaiTro | Cạnh hiện hành, PK kép | Giữ + metadata | Giữ PK/FK; thêm CapLuc UTC, CapBoiID Auth nullable seed. Không DonVi/MaPhanHe/hiệu lực thời gian | Current membership; thu hồi xóa cạnh, audit giữ lịch sử; không thêm direct permission |
| VaiTro_ChucNang | Cạnh hiện hành, PK kép | Giữ + metadata | Giữ PK/FK; thêm CapLuc/CapBoiID; index ngược ChucNangID,VaiTroID nếu cần | UNION; tác động ngay mọi member; chạm PhienBan role khi sửa cạnh |
| NhatKyAuth | Append-only audit, đã có VaiTroID/ChucNangID | Sửa additive | Giữ nguyên lịch sử/trigger; thêm PhienBanQuyenTruoc/Sau nullable, ChiTietThayDoiJson nullable (CHECK ISJSON), mã batch MaTuongQuan dùng sẵn | Role CRUD, cạnh/thay active, before/after và actor; không ghi password/token/raw profile |
| RefreshToken | Session, rotation/revoke | Giữ | Không đổi semantics do RBAC; khóa account/password/logout vẫn như hiện có | Không gộp cấp quyền với refresh credential |
| LienKetHoSo | Trusted profile provenance | Giữ | Không đổi ID/FK/audit; không biến thành bảng Role | Liên kết dữ liệu sinh viên/cán bộ với Auth |
| nguoi_dung | Người nghiệp vụ/FK actor | Giữ, giảm trách nhiệm | Giữ ID/email/name/phone/timestamps/deleted/profile status; ma_bam_mat_khau không dùng đăng nhập, kiểm consumer trước đề xuất bỏ sau. Không dùng active làm Permission gate | Hồ sơ MGHP, SHCN, Học bổng, audit/signing; không xóa người |
| dinh_danh_dang_nhap | Trusted issuer/subject binding | Giữ | Giữ verified binding; không sinh Permission từ role Foundation | Định danh khác quyền; cập nhật public identity resolver |
| vai_tro | Catalogue role Foundation | Ngừng dùng quyền, đề xuất xóa sau FK retirement | Không đổi tên thành catalogue phân quyền khác; nếu cần giữ ID/ma/ten cho chuyển lịch sử thì readonly tạm | FoundationAccess/SHCN/Học bổng + 4 FK dưới |
| phan_quyen_nguoi_dung | Scoped/time grant Foundation | Ngừng dùng, đề xuất bỏ sau cutover | Không thêm các scope cũ vào Auth; export lịch sử nếu thực sự cần rồi DROP có điều kiện trong migration riêng | Toàn bộ evaluator và màn “Phân quyền MGHP” cũ |
| don_vi | Danh mục đơn vị | Giữ | Không xóa cấu trúc đơn vị/con; vẫn dùng xác minh lớp/khoa thuộc đúng đối tượng | Bỏ scope grant không đồng nghĩa bỏ dữ liệu khoa |

Không ép Auth JDBC sang JPA. Source Auth hiện dùng JdbcTemplate chuyên biệt ([AuthRepository.java:10](../../src/main/java/pbl6/ctsv/auth/AuthRepository.java#L10)); tiếp tục kiến trúc hiện có. Entity Foundation thay đổi phải đi cùng Entity/schema inventory, không ddl-auto=create/update.

### 4.2. Các cột grant Foundation xử lý thế nào?

| Cột hiện tại | Đích đề xuất |
|---|---|
| id | Giữ trong export lịch sử nếu cần, không làm Auth grant ID |
| nguoi_dung_id / NguoiDungID | Không đổi thành UUID một cách máy móc; dùng trusted identity để lập manifest cấp Auth mới, giữ actor/FK nghiệp vụ |
| vai_tro_id / VaiTroID | Không copy số ID sang VaiTro Auth; mapping mã có duyệt nếu chuyển một FK audience/assignment |
| ma_phan_he / MaPhanHe | Ngừng điều kiện cấp quyền. Module trên ChucNang là metadata UI của code, không grant scope |
| don_vi_id / DonViID | Ngừng actor scope. Vẫn giữ don_vi_id của lớp/đơn/hồ sơ/đối tượng nghiệp vụ; không chuyển sang bảng grant mới |
| bao_gom_don_vi_con | Bỏ khỏi evaluator và schema grant cuối; không giữ recursive traversal đơn vị để authorize |
| hieu_luc_tu / hieu_luc_den | Bỏ khỏi evaluator. Không tự đưa grant hết hạn cũ thành grant vĩnh viễn. Cấp mới bằng manifest owner duyệt |
| nguoi_cap_quyen_id / thoi_diem_tao | Lịch sử cũ giữ/export khi cần; lần cấp mới dùng UUID actor Auth và UTC metadata/audit |

### 4.3. FK đến role Foundation — phải xử lý trước DROP

Bốn dependency vật lý tìm thấy: [V1__baseline.sql:2283](../../src/main/resources/db/migration/V1__baseline.sql#L2283), [V1__baseline.sql:2387](../../src/main/resources/db/migration/V1__baseline.sql#L2387), [V1__baseline.sql:2394](../../src/main/resources/db/migration/V1__baseline.sql#L2394), [V16__hoc_bong_t01_round.sql:68](../../src/main/resources/db/migration/V16__hoc_bong_t01_round.sql#L68). Khi triển khai vẫn chạy kiểm sys.foreign_keys/SQL dependencies trên đúng DB được phép để phát hiện drift; lượt này chỉ đọc migration.

| Bảng/cột FK | Phương án đề xuất | Cách bảo toàn |
|---|---|---|
| phan_quyen_nguoi_dung.vai_tro_id | Bỏ cả grant khi kết thúc chuyển đổi | Grant cũ không cần ưu tiên bảo toàn theo owner; không đụng hồ sơ |
| doi_tuong_nhan_thong_bao.vai_tro_id | Nếu còn dùng audience theo role: thêm auth_role_id FK VaiTro, map có duyệt; nếu chỉ legacy thì chuyển snapshot mã/tên | Audience chọn người nhận không cấp quyền gọi API; resolve người nhận qua Auth directory public, không JOIN grant cũ |
| cong_viec.vai_tro_duoc_giao_id | Kiểm consumer khác module: Auth role ID cho audience hoặc chốt người nhận cụ thể, không dùng Role Foundation | Không phục hồi task UI MGHP đã rút. Không mặc định xóa task chung để dọn schema |
| hb_nhat_ky.vai_tro_id NOT NULL | Thêm snapshot ma_vai_tro_lich_su/ten_vai_tro_lich_su cho dữ liệu cũ, actor_auth_id/permission_code cho sự kiện mới; relax/drop FK cũ sau backfill | Không yêu cầu phải chọn “một role đã cho phép” khi user có nhiều role; audit quyền đã kiểm + actor, có thể ghi contributing role IDs từ Auth |

Không bịa mapping role lịch sử đã mất. Nếu có FK không map được, giữ physical archive readonly hoặc dừng cleanup migration, **không fallback authorize bằng bảng đó**.

### 4.4. Catalogue và trạng thái

- Admin **được tạo Role**, đổi tên/mô tả, active/inactive, cấp Permission catalogue có sẵn. Mã role immutable, unique, không hàm ý privilege; không tạo role từng khoa để lén giữ scope.
- **Developer định nghĩa Permission** bằng hằng số + migration/catalogue kèm endpoint binding, tests, tên/mô tả/module. Admin không tự tạo code tùy ý vì API sẽ không tự biết kiểm code đó.
- Đề xuất Admin được bật/tắt Permission đã đăng ký (có xác nhận tác động và guard quản trị cuối); không đổi code/module, không hard delete Permission đang có tham chiếu/audit. Chính sách này cần duyệt ở §12.
- Không có implication read←write ẩn. Nếu màn cần đọc và sửa, seed cả hai; mutation endpoint chỉ đòi Permission write riêng của nó. Menu/action DTO phản ánh chính xác cả hai.
- Role inactive: giữ cạnh để xem/quản trị, toàn bộ quyền từ role đó không hiệu lực. Kích hoạt lại phục hồi các cạnh còn có; dialog phải nói rõ. Account inactive có thể chuẩn bị quan hệ Role nhưng chưa có Permission hiệu lực.
- Role/Permission “xóa” dùng inactive trước; nếu sau này cần hard delete catalogue phải là task riêng giữ audit/FK, không nằm trong refactor này.


## 5. Permission catalogue và seed đề xuất

Có **94 mã user Permission** trong thiết kế: **10 mã hiện hữu giữ nguyên**, **84 mã mới đề xuất**. Số lượng nhiều hơn số màn hình vì read/write/own/all/close/sign/publish khác tác động; Admin thao tác theo Role mẫu và bộ lọc module, không phải nhập 94 mã bằng tay. Có thể gộp các quyền mới trước code nếu owner muốn ít phân cấp hơn; không gộp ngầm quyền ký/công bố/quản trị hoặc readOwn/readAll.

| Module | Catalogue đề xuất (đủ mọi mã trong mapping) |
|---|---|
| auth | `auth.accounts.manage` (giữ)<br>`auth.rbac.manage`<br>`auth.rbac.read` (giữ) |
| ctsv | `ctsv.access` (giữ) |
| files | `files.minhChung.upload`<br>`files.tep.read`<br>`files.vanBan.upload` |
| foundation | `foundation.danhMuc.read`<br>`foundation.hocKy.read`<br>`foundation.hocKy.verify`<br>`foundation.nguoiDung.read`<br>`foundation.quaTrinhHoc.read`<br>`foundation.quaTrinhHoc.update`<br>`foundation.sinhVien.read` |
| hocbong | `hocbong.dotXet.create`<br>`hocbong.dotXet.read`<br>`hocbong.dotXet.update`<br>`hocbong.nguonDaoTao.read`<br>`hocbong.phamVi.read`<br>`hocbong.quyTac.create`<br>`hocbong.quyTac.read`<br>`hocbong.quyTac.update`<br>`hocbong.toHopDaoTao.create`<br>`hocbong.toHopDaoTao.delete`<br>`hocbong.toHopDaoTao.read`<br>`hocbong.toHopDaoTao.update` |
| mghp | `mghp.baoCao.readOperations`<br>`mghp.baoCao.readResults`<br>`mghp.bienBan.signFinal`<br>`mghp.bienBan.signFirst`<br>`mghp.boSung.manage`<br>`mghp.boSung.readAll`<br>`mghp.boSung.readOwn`<br>`mghp.boSung.respondOwn`<br>`mghp.canCuGuiKy.manage`<br>`mghp.chinhSach.create`<br>`mghp.chinhSach.delete`<br>`mghp.chinhSach.read`<br>`mghp.chinhSach.update`<br>`mghp.chungThu.manage`<br>`mghp.chungThu.read`<br>`mghp.congBo.read`<br>`mghp.doiChieu.confirm`<br>`mghp.doiChieu.create`<br>`mghp.doiChieu.read`<br>`mghp.doiChieu.revise`<br>`mghp.doiChieu.update`<br>`mghp.dotXet.closeIntake`<br>`mghp.dotXet.closeOnline`<br>`mghp.dotXet.closeReview`<br>`mghp.dotXet.complete`<br>`mghp.dotXet.create`<br>`mghp.dotXet.extend`<br>`mghp.dotXet.open`<br>`mghp.dotXet.readAll`<br>`mghp.dotXet.readPublic`<br>`mghp.dotXet.schedule`<br>`mghp.dotXet.update`<br>`mghp.hoSo.checkPdf`<br>`mghp.hoSo.readAll`<br>`mghp.hoSo.readOwn`<br>`mghp.hoSo.reviewOnline`<br>`mghp.hoSo.submit`<br>`mghp.hoSo.withdrawOwn`<br>`mghp.luuTru.read`<br>`mghp.quyenHuong.read`<br>`mghp.quyenHuong.readOwn`<br>`mghp.quyenHuong.review`<br>`mghp.quyetDinh.create`<br>`mghp.quyetDinh.lock`<br>`mghp.quyetDinh.publish`<br>`mghp.quyetDinh.read`<br>`mghp.quyetDinh.recordMeeting`<br>`mghp.quyetDinh.signFinal`<br>`mghp.quyetDinh.signFirst`<br>`mghp.suCoKy.manage`<br>`mghp.suCoKy.read`<br>`mghp.taiLieuKy.prepare`<br>`mghp.taiLieuKy.readAll`<br>`mghp.taiLieuKy.readOwn`<br>`mghp.tepLuuCho.delete`<br>`mghp.tepLuuCho.read` |
| portal | `portal.hoSo.readOwn`<br>`portal.mghp.readOwn` |
| shared | `shared.thongBao.markReadOwn`<br>`shared.thongBao.readOwn` |
| shcn | `shcn.dot.prepare` (giữ)<br>`shcn.dot.read` (giữ)<br>`shcn.phanCongKhoa.prepare` (giữ)<br>`shcn.phanCongKhoa.read` (giữ)<br>`shcn.phanCongKhoa.readReceived`<br>`shcn.phanCongKhoa.sign` (giữ)<br>`shcn.phanCongKhoa.submit` (giữ)<br>`shcn.reference.read` (giữ) |

### 5.1. Mapping mã hiện hữu, không đổi tùy tiện

| Mã / danh mục hiện tại | Đích | Lý do |
|---|---|---|
| auth.accounts.manage, auth.rbac.read | Giữ nguyên | Consumer/Auth Admin hiện dùng; xem [V6__auth_module.sql:203](../../src/main/resources/db/migration/V6__auth_module.sql#L203) |
| ctsv.access | Giữ nguyên dù chỉ hai thành phần | Permission nền hiện hữu; không đổi chỉ để khớp quy ước mới |
| shcn.phanCongKhoa.read/prepare | Giữ nguyên | [V15__shcn_role_permissions.sql:20](../../src/main/resources/db/migration/V15__shcn_role_permissions.sql#L20) |
| shcn.dot.read/prepare, shcn.reference.read | Giữ nguyên | [V18__shcn_draft_round.sql:69](../../src/main/resources/db/migration/V18__shcn_draft_round.sql#L69) |
| shcn.phanCongKhoa.sign/submit | Giữ nguyên | [V33__shcn_faculty_assignment_signing.sql:35](../../src/main/resources/db/migration/V33__shcn_faculty_assignment_signing.sql#L35) |
| auth.security-state.read | Giữ là capability M2M, không tạo checkbox user Permission cùng tên | [AuthController.java:156](../../src/main/java/pbl6/ctsv/auth/AuthController.java#L156) |
| ctsv.roles.manage | Là **role Foundation**, không phải Permission Auth hiện hữu | Ngừng dùng role đó; chức năng quản trị tương ứng chuyển sang auth.rbac.manage bằng cấp mới có duyệt, không copy ID |
| mghp_chuyen_vien / mghp_pho_phong / mghp_pho_hieu_truong / mghp_quan_tri_ky / hoc_bong_chuyen_vien | Chỉ dùng làm tên Role mẫu Auth nếu phù hợp, không check mã trong module | Không seed Permission tên role, không bắt Role mới cùng mã ở hai catalogue |

**Không có Permission Auth hiện hữu nào bị đổi mã trong thiết kế này.** Mã mới theo module.resource.action; resource/action dùng camelCase nhất quán với mã SHCN hiện có. Module metadata không trở thành scope cấp quyền.

### 5.2. Role mẫu giúp Admin vận hành

| Role mẫu, không phải if-role trong code | Nhóm quyền seed đề xuất |
|---|---|
| Quản trị Auth | auth.accounts.manage, auth.rbac.read, auth.rbac.manage; ctsv.access khi dùng UI CTSV; không tự có quyền module/đọc mọi PDF |
| Người dùng CTSV | ctsv.access và shared.thongBao.readOwn/markReadOwn nếu có local recipient; không tự là SV |
| Sinh viên MGHP | Nhóm own/submit/withdraw/respond; dotXet.readPublic; portal own; foundation.danhMuc.read; files.minhChung.upload/files.tep.read |
| Chuyên viên MGHP | Chọn các quyền policy/round/hoSo.readAll/checkPdf/reviewOnline/boSung/đối chiếu/QĐ/lưu trữ/báo cáo; prepare tài liệu; BB signFirst. Publish cấp tường minh, không từ tên role |
| Phó phòng | taiLieuKy.readOwn, quyetDinh.signFirst, baoCao.readResults, files.tep.read, filter signing theo assignment; đọc BB liên quan đúng bộ |
| Phó Hiệu trưởng | taiLieuKy.readOwn, bienBan.signFinal, quyetDinh.signFinal, baoCao.readResults, files.tep.read |
| Quản trị ký MGHP | Nhóm chungThu/suCoKy/tepLuuCho; ctsv.access + inbox; không sign hoặc readAll PDF ngầm |
| Chuyên viên Học bổng | Nhóm hocbong đọc/ghi phù hợp, foundation dữ liệu cần dùng; không kèm quyền MGHP |
| Role SHCN hiện hữu | Giữ mã catalogue nếu cần; cấp đúng nhóm dot/reference hoặc phanCongKhoa. Cấp readReceived riêng cho chuyên viên cần xem PDF đã gửi, không từ role/permission tra cứu chung |
| DRL | Chưa seed quyền mới khi chưa có endpoint cần kiểm; dành namespace drl, áp cùng Auth khi module có API |

Seed read cùng write nếu hành trình cần đọc; đây là dữ liệu Role mẫu, **không là luật write luôn suy ra read trong evaluator**. User tự tạo Role “Nhân sự xét thử” có đúng các Permission vẫn được phép, không cần tên CV/PHT Foundation.

## 6. Mapping toàn bộ API hiện tại → Permission mục tiêu

Bảng dưới bao phủ **192 mapping** từ source, mỗi dòng ghi nơi sửa bằng file controller và service/access. Dấu **OR** chỉ các nhánh có kiểm đối tượng tương ứng, không cho readOwn đọc toàn bộ. Với mọi API CTSV, ctsv.access là điều kiện AND ngoài các mã liệt kê. Với file, files.tep.read còn AND với policy đối tượng/module. “—” là ngoại lệ self/auth/M2M hoặc retired đã giải thích, không phải cho anonymous.

Các query view/scope và SIGN_STEP được đóng ở §7, không nhận tên Permission tùy ý từ client. Điều kiện nghiệp vụ ghi tóm tắt; giữ toàn bộ guard/CAS/DB transaction/validation nguồn hiện có, không dùng refactor này để bỏ luật nghiệp vụ.


### Auth — nhóm mapping 1

| Module | Method + API hiện tại | Quyền hiện tại | Permission mục tiêu | File/controller + service cần sửa | Điều kiện còn giữ | Rủi ro |
|---|---|---|---|---|---|---|
| Auth | POST /api/xac-thuc/dang-nhap | Credential hoặc refresh cookie + CSRF | — (xem ngoại lệ/retired) | [AuthController.java:37](../../src/main/java/pbl6/ctsv/auth/AuthController.java#L37); AuthService/AuthAdministration | Giữ kiểm credential/rotation/logout | Phiên |
| Auth | POST /api/xac-thuc/lam-moi-token | Credential hoặc refresh cookie + CSRF | — (xem ngoại lệ/retired) | [AuthController.java:43](../../src/main/java/pbl6/ctsv/auth/AuthController.java#L43); AuthService/AuthAdministration | Giữ kiểm credential/rotation/logout | Phiên |
| Auth | POST /api/xac-thuc/dang-xuat | Credential hoặc refresh cookie + CSRF | — (xem ngoại lệ/retired) | [AuthController.java:49](../../src/main/java/pbl6/ctsv/auth/AuthController.java#L49); AuthService/AuthAdministration | Giữ kiểm credential/rotation/logout | Phiên |
| Auth | GET /api/xac-thuc/toi | Auth JWT + live account/version | — (xem ngoại lệ/retired) | [AuthController.java:57](../../src/main/java/pbl6/ctsv/auth/AuthController.java#L57); AuthService/AuthAdministration | Chỉ account của principal | Quản trị |
| Auth | GET /api/xac-thuc/noi-bo/tai-khoan/{idTaiKhoan}/trang-thai-bao-mat | X-Service-Key + auth.security-state.read | — (xem ngoại lệ/retired) | [AuthController.java:63](../../src/main/java/pbl6/ctsv/auth/AuthController.java#L63); AuthService/AuthAdministration | Caller allowlist, không JWT user | M2M |
| Auth | POST /api/xac-thuc/tai-khoan | Auth JWT + active/version + Permission | auth.accounts.manage | [AuthController.java:70](../../src/main/java/pbl6/ctsv/auth/AuthController.java#L70); AuthService/AuthAdministration | Credential/JWT/CSRF; ETag khi ghi | Quản trị |
| Auth | GET /api/xac-thuc/phan-quyen | Auth JWT + active/version + Permission | auth.rbac.read | [AuthController.java:78](../../src/main/java/pbl6/ctsv/auth/AuthController.java#L78); AuthService/AuthAdministration | Credential/JWT/CSRF; ETag khi ghi | Quản trị |
| Auth | GET /api/xac-thuc/tai-khoan/{idTaiKhoan} | Auth JWT + active/version + Permission | auth.accounts.manage | [AuthController.java:90](../../src/main/java/pbl6/ctsv/auth/AuthController.java#L90); AuthService/AuthAdministration | Credential/JWT/CSRF; ETag khi ghi | Quản trị |
| Auth | GET /api/xac-thuc/tai-khoan | Auth JWT + active/version + Permission | auth.accounts.manage | [AuthController.java:96](../../src/main/java/pbl6/ctsv/auth/AuthController.java#L96); AuthService/AuthAdministration | Credential/JWT/CSRF; ETag khi ghi | Quản trị |
| Auth | PATCH /api/xac-thuc/tai-khoan/{idTaiKhoan} | Auth JWT + active/version + Permission | auth.accounts.manage | [AuthController.java:107](../../src/main/java/pbl6/ctsv/auth/AuthController.java#L107); AuthService/AuthAdministration | Credential/JWT/CSRF; ETag khi ghi | Quản trị |
| Auth | PUT /api/xac-thuc/tai-khoan/{idTaiKhoan}/vai-tro/{idVaiTro} | Auth JWT + active/version + Permission | auth.rbac.manage | [AuthController.java:113](../../src/main/java/pbl6/ctsv/auth/AuthController.java#L113); AuthService/AuthAdministration | Credential/JWT/CSRF; ETag khi ghi | Quản trị |
| Auth | DELETE /api/xac-thuc/tai-khoan/{idTaiKhoan}/vai-tro/{idVaiTro} | Auth JWT + active/version + Permission | auth.rbac.manage | [AuthController.java:118](../../src/main/java/pbl6/ctsv/auth/AuthController.java#L118); AuthService/AuthAdministration | Credential/JWT/CSRF; ETag khi ghi | Quản trị |
| Auth | PUT /api/xac-thuc/tai-khoan/{idTaiKhoan}/trang-thai | Auth JWT + active/version + Permission | auth.accounts.manage | [AuthController.java:134](../../src/main/java/pbl6/ctsv/auth/AuthController.java#L134); AuthService/AuthAdministration | Credential/JWT/CSRF; ETag khi ghi | Quản trị |
| Auth | PUT /api/xac-thuc/tai-khoan/{idTaiKhoan}/mat-khau | Auth JWT + active/version + Permission | auth.accounts.manage | [AuthController.java:142](../../src/main/java/pbl6/ctsv/auth/AuthController.java#L142); AuthService/AuthAdministration | Credential/JWT/CSRF; ETag khi ghi | Quản trị |

### Foundation — nhóm mapping 15

| Module | Method + API hiện tại | Quyền hiện tại | Permission mục tiêu | File/controller + service cần sửa | Điều kiện còn giữ | Rủi ro |
|---|---|---|---|---|---|---|
| Foundation | GET /api/ctsv/nen-tang/toi/quyen-giao-dien | Foundation identity + tổng hợp role | — (xem ngoại lệ/retired) | [FoundationController.java:17](../../src/main/java/pbl6/ctsv/foundation/web/FoundationController.java#L17); FoundationSecurity/FoundationService | Thay projection quyền bằng Auth/self; identity chỉ là dữ liệu | Quyền chung |
| Foundation | GET /api/ctsv/nen-tang/sinh-vien | JWT + Foundation role CV/RoleAdmin hoặc identity | foundation.sinhVien.read | [FoundationController.java:21](../../src/main/java/pbl6/ctsv/foundation/web/FoundationController.java#L21); FoundationSecurity/FoundationService | Trusted binding, whitelist dữ liệu; ETag ghi | Quyền chung |
| Foundation | GET /api/ctsv/nen-tang/nguoi-dung | JWT + Foundation role CV/RoleAdmin hoặc identity | foundation.nguoiDung.read | [FoundationController.java:24](../../src/main/java/pbl6/ctsv/foundation/web/FoundationController.java#L24); FoundationSecurity/FoundationService | Trusted binding, whitelist dữ liệu; ETag ghi | Quyền chung |
| Foundation | GET /api/ctsv/nen-tang/vai-tro-mghp | Foundation ctsv.roles.manage | — (xem ngoại lệ/retired) | [FoundationController.java:27](../../src/main/java/pbl6/ctsv/foundation/web/FoundationController.java#L27); FoundationSecurity/FoundationService | Retire 410; không đổi localRoleID thành Auth RoleID | Retired |
| Foundation | GET /api/ctsv/nen-tang/sinh-vien/{idSinhVien} | JWT + Foundation role CV/RoleAdmin hoặc identity | foundation.sinhVien.read | [FoundationController.java:30](../../src/main/java/pbl6/ctsv/foundation/web/FoundationController.java#L30); FoundationSecurity/FoundationService | Trusted binding, whitelist dữ liệu; ETag ghi | Quyền chung |
| Foundation | GET /api/ctsv/nen-tang/danh-muc | JWT + Foundation role CV/RoleAdmin hoặc identity | foundation.danhMuc.read | [FoundationController.java:33](../../src/main/java/pbl6/ctsv/foundation/web/FoundationController.java#L33); FoundationSecurity/FoundationService | Trusted binding, whitelist dữ liệu; ETag ghi | Quyền chung |
| Foundation | GET /api/ctsv/nen-tang/hoc-ky/{idHocKy} | JWT + Foundation role CV/RoleAdmin hoặc identity | foundation.hocKy.read | [FoundationController.java:39](../../src/main/java/pbl6/ctsv/foundation/web/FoundationController.java#L39); FoundationSecurity/FoundationService | Trusted binding, whitelist dữ liệu; ETag ghi | Quyền chung |
| Foundation | PUT /api/ctsv/nen-tang/hoc-ky/{idHocKy}/xac-minh | JWT + Foundation role CV/RoleAdmin hoặc identity | foundation.hocKy.verify | [FoundationController.java:42](../../src/main/java/pbl6/ctsv/foundation/web/FoundationController.java#L42); FoundationSecurity/FoundationService | Trusted binding, whitelist dữ liệu; ETag ghi | Quyền chung |
| Foundation | GET /api/ctsv/nen-tang/qua-trinh-hoc/{idQuaTrinhHoc}/lich-su | JWT + Foundation role CV/RoleAdmin hoặc identity | foundation.quaTrinhHoc.read | [FoundationController.java:45](../../src/main/java/pbl6/ctsv/foundation/web/FoundationController.java#L45); FoundationSecurity/FoundationService | Trusted binding, whitelist dữ liệu; ETag ghi | Quyền chung |
| Foundation | PUT /api/ctsv/nen-tang/qua-trinh-hoc/{idQuaTrinhHoc}/xac-minh | JWT + Foundation role CV/RoleAdmin hoặc identity | foundation.quaTrinhHoc.update | [FoundationController.java:48](../../src/main/java/pbl6/ctsv/foundation/web/FoundationController.java#L48); FoundationSecurity/FoundationService | Trusted binding, whitelist dữ liệu; ETag ghi | Quyền chung |
| Foundation | POST /api/ctsv/nen-tang/qua-trinh-hoc/{idQuaTrinhHoc}/lich-su-trang-thai | JWT + Foundation role CV/RoleAdmin hoặc identity | foundation.quaTrinhHoc.update | [FoundationController.java:52](../../src/main/java/pbl6/ctsv/foundation/web/FoundationController.java#L52); FoundationSecurity/FoundationService | Trusted binding, whitelist dữ liệu; ETag ghi | Quyền chung |
| Foundation | POST /api/ctsv/nen-tang/qua-trinh-hoc/{idQuaTrinhHoc}/lich-su-lop | JWT + Foundation role CV/RoleAdmin hoặc identity | foundation.quaTrinhHoc.update | [FoundationController.java:53](../../src/main/java/pbl6/ctsv/foundation/web/FoundationController.java#L53); FoundationSecurity/FoundationService | Trusted binding, whitelist dữ liệu; ETag ghi | Quyền chung |
| Foundation | GET /api/ctsv/nen-tang/nguoi-dung/{idNguoiDung}/vai-tro-mghp | Foundation ctsv.roles.manage | — (xem ngoại lệ/retired) | [FoundationController.java:58](../../src/main/java/pbl6/ctsv/foundation/web/FoundationController.java#L58); FoundationSecurity/FoundationService | Retire 410; không đổi localRoleID thành Auth RoleID | Retired |
| Foundation | PUT /api/ctsv/nen-tang/nguoi-dung/{idNguoiDung}/vai-tro-mghp/{idVaiTro} | Foundation ctsv.roles.manage | — (xem ngoại lệ/retired) | [FoundationController.java:61](../../src/main/java/pbl6/ctsv/foundation/web/FoundationController.java#L61); FoundationSecurity/FoundationService | Retire 410; không đổi localRoleID thành Auth RoleID | Retired |
| Foundation | DELETE /api/ctsv/nen-tang/nguoi-dung/{idNguoiDung}/vai-tro-mghp/{idVaiTro} | Foundation ctsv.roles.manage | — (xem ngoại lệ/retired) | [FoundationController.java:62](../../src/main/java/pbl6/ctsv/foundation/web/FoundationController.java#L62); FoundationSecurity/FoundationService | Retire 410; không đổi localRoleID thành Auth RoleID | Retired |
| Foundation | GET /api/ctsv/nen-tang/ho-so-nguon | Auth auth.accounts.manage qua AuthDirectoryAccess | auth.accounts.manage | [SourceProfileController.java:16](../../src/main/java/pbl6/ctsv/foundation/web/SourceProfileController.java#L16); SourceProfileService/AuthAdministration | Trusted binding, whitelist dữ liệu; ETag ghi | Quyền chung |

### Học bổng — nhóm mapping 31

| Module | Method + API hiện tại | Quyền hiện tại | Permission mục tiêu | File/controller + service cần sửa | Điều kiện còn giữ | Rủi ro |
|---|---|---|---|---|---|---|
| Học bổng | GET /api/ctsv/hoc-bong/kkht/to-hop-dao-tao/nguon | Foundation global hoc_bong_chuyen_vien + Auth fresh | hocbong.toHopDaoTao.read | [CombinationController.java:29](../../src/main/java/pbl6/ctsv/hocbong/kkht/configuration/combination/CombinationController.java#L29); RoundAccess/ScopeService/RuleService/CombinationService | Nguồn SIS, phạm vi đợt, requestId/ETag, audit | Audit role FK |
| Học bổng | GET /api/ctsv/hoc-bong/kkht/to-hop-dao-tao | Foundation global hoc_bong_chuyen_vien + Auth fresh | hocbong.toHopDaoTao.read | [CombinationController.java:41](../../src/main/java/pbl6/ctsv/hocbong/kkht/configuration/combination/CombinationController.java#L41); RoundAccess/ScopeService/RuleService/CombinationService | Nguồn SIS, phạm vi đợt, requestId/ETag, audit | Audit role FK |
| Học bổng | GET /api/ctsv/hoc-bong/kkht/to-hop-dao-tao/{id} | Foundation global hoc_bong_chuyen_vien + Auth fresh | hocbong.toHopDaoTao.read | [CombinationController.java:48](../../src/main/java/pbl6/ctsv/hocbong/kkht/configuration/combination/CombinationController.java#L48); RoundAccess/ScopeService/RuleService/CombinationService | Nguồn SIS, phạm vi đợt, requestId/ETag, audit | Audit role FK |
| Học bổng | POST /api/ctsv/hoc-bong/kkht/to-hop-dao-tao | Foundation global hoc_bong_chuyen_vien + Auth fresh | hocbong.toHopDaoTao.create | [CombinationController.java:57](../../src/main/java/pbl6/ctsv/hocbong/kkht/configuration/combination/CombinationController.java#L57); RoundAccess/ScopeService/RuleService/CombinationService | Nguồn SIS, phạm vi đợt, requestId/ETag, audit | Audit role FK |
| Học bổng | PUT /api/ctsv/hoc-bong/kkht/to-hop-dao-tao/{id} | Foundation global hoc_bong_chuyen_vien + Auth fresh | hocbong.toHopDaoTao.update | [CombinationController.java:67](../../src/main/java/pbl6/ctsv/hocbong/kkht/configuration/combination/CombinationController.java#L67); RoundAccess/ScopeService/RuleService/CombinationService | Nguồn SIS, phạm vi đợt, requestId/ETag, audit | Audit role FK |
| Học bổng | DELETE /api/ctsv/hoc-bong/kkht/to-hop-dao-tao/{id} | Foundation global hoc_bong_chuyen_vien + Auth fresh | hocbong.toHopDaoTao.delete | [CombinationController.java:74](../../src/main/java/pbl6/ctsv/hocbong/kkht/configuration/combination/CombinationController.java#L74); RoundAccess/ScopeService/RuleService/CombinationService | Nguồn SIS, phạm vi đợt, requestId/ETag, audit | Audit role FK |
| Học bổng | GET /api/ctsv/hoc-bong/kkht/phien-quy-tac | Foundation global hoc_bong_chuyen_vien + Auth fresh | hocbong.quyTac.read | [RuleController.java:25](../../src/main/java/pbl6/ctsv/hocbong/kkht/configuration/rules/RuleController.java#L25); RoundAccess/ScopeService/RuleService/CombinationService | Nguồn SIS, phạm vi đợt, requestId/ETag, audit | Audit role FK |
| Học bổng | GET /api/ctsv/hoc-bong/kkht/phien-quy-tac/{id} | Foundation global hoc_bong_chuyen_vien + Auth fresh | hocbong.quyTac.read | [RuleController.java:31](../../src/main/java/pbl6/ctsv/hocbong/kkht/configuration/rules/RuleController.java#L31); RoundAccess/ScopeService/RuleService/CombinationService | Nguồn SIS, phạm vi đợt, requestId/ETag, audit | Audit role FK |
| Học bổng | POST /api/ctsv/hoc-bong/kkht/phien-quy-tac | Foundation global hoc_bong_chuyen_vien + Auth fresh | hocbong.quyTac.create | [RuleController.java:35](../../src/main/java/pbl6/ctsv/hocbong/kkht/configuration/rules/RuleController.java#L35); RoundAccess/ScopeService/RuleService/CombinationService | Nguồn SIS, phạm vi đợt, requestId/ETag, audit | Audit role FK |
| Học bổng | PUT /api/ctsv/hoc-bong/kkht/phien-quy-tac/{id} | Foundation global hoc_bong_chuyen_vien + Auth fresh | hocbong.quyTac.update | [RuleController.java:39](../../src/main/java/pbl6/ctsv/hocbong/kkht/configuration/rules/RuleController.java#L39); RoundAccess/ScopeService/RuleService/CombinationService | Nguồn SIS, phạm vi đợt, requestId/ETag, audit | Audit role FK |
| Học bổng | GET /api/ctsv/hoc-bong/toi/nhom-chuc-nang | Foundation identity + role lookup | — (xem ngoại lệ/retired) | [RoundController.java:42](../../src/main/java/pbl6/ctsv/hocbong/kkht/round/RoundController.java#L42); RoundAccess/ScopeService/RuleService/CombinationService | Chuyển sang self Permission projection; không cần role cũ | Audit role FK |
| Học bổng | GET /api/ctsv/hoc-bong/hoc-ky-nguon | Foundation global hoc_bong_chuyen_vien + Auth fresh | hocbong.nguonDaoTao.read | [RoundController.java:51](../../src/main/java/pbl6/ctsv/hocbong/kkht/round/RoundController.java#L51); RoundAccess/ScopeService/RuleService/CombinationService | Nguồn SIS, phạm vi đợt, requestId/ETag, audit | Audit role FK |
| Học bổng | GET /api/ctsv/hoc-bong/hoc-ky-nguon/mac-dinh | Foundation global hoc_bong_chuyen_vien + Auth fresh | hocbong.nguonDaoTao.read | [RoundController.java:61](../../src/main/java/pbl6/ctsv/hocbong/kkht/round/RoundController.java#L61); RoundAccess/ScopeService/RuleService/CombinationService | Nguồn SIS, phạm vi đợt, requestId/ETag, audit | Audit role FK |
| Học bổng | GET /api/ctsv/hoc-bong/hoc-ky-nguon/{sourceSemesterId} | Foundation global hoc_bong_chuyen_vien + Auth fresh | hocbong.nguonDaoTao.read | [RoundController.java:70](../../src/main/java/pbl6/ctsv/hocbong/kkht/round/RoundController.java#L70); RoundAccess/ScopeService/RuleService/CombinationService | Nguồn SIS, phạm vi đợt, requestId/ETag, audit | Audit role FK |
| Học bổng | GET /api/ctsv/hoc-bong/kkht/dot-xet | Foundation global hoc_bong_chuyen_vien + Auth fresh | hocbong.dotXet.read | [RoundController.java:80](../../src/main/java/pbl6/ctsv/hocbong/kkht/round/RoundController.java#L80); RoundAccess/ScopeService/RuleService/CombinationService | Nguồn SIS, phạm vi đợt, requestId/ETag, audit | Audit role FK |
| Học bổng | POST /api/ctsv/hoc-bong/kkht/dot-xet | Foundation global hoc_bong_chuyen_vien + Auth fresh | hocbong.dotXet.create | [RoundController.java:97](../../src/main/java/pbl6/ctsv/hocbong/kkht/round/RoundController.java#L97); RoundAccess/ScopeService/RuleService/CombinationService | Nguồn SIS, phạm vi đợt, requestId/ETag, audit | Audit role FK |
| Học bổng | GET /api/ctsv/hoc-bong/kkht/dot-xet/{idDotXet} | Foundation global hoc_bong_chuyen_vien + Auth fresh | hocbong.dotXet.read | [RoundController.java:112](../../src/main/java/pbl6/ctsv/hocbong/kkht/round/RoundController.java#L112); RoundAccess/ScopeService/RuleService/CombinationService | Nguồn SIS, phạm vi đợt, requestId/ETag, audit | Audit role FK |
| Học bổng | PUT /api/ctsv/hoc-bong/kkht/dot-xet/{idDotXet} | Foundation global hoc_bong_chuyen_vien + Auth fresh | hocbong.dotXet.update | [RoundController.java:122](../../src/main/java/pbl6/ctsv/hocbong/kkht/round/RoundController.java#L122); RoundAccess/ScopeService/RuleService/CombinationService | Nguồn SIS, phạm vi đợt, requestId/ETag, audit | Audit role FK |
| Học bổng | GET /api/ctsv/hoc-bong/kkht/pham-vi-nguon | Foundation global hoc_bong_chuyen_vien + Auth fresh | hocbong.phamVi.read | [RoundController.java:133](../../src/main/java/pbl6/ctsv/hocbong/kkht/round/RoundController.java#L133); RoundAccess/ScopeService/RuleService/CombinationService | Nguồn SIS, phạm vi đợt, requestId/ETag, audit | Audit role FK |
| Học bổng | GET /api/ctsv/hoc-bong/kkht/dot-xet/{idDotXet}/pham-vi | Foundation global hoc_bong_chuyen_vien + Auth fresh | hocbong.phamVi.read | [RoundController.java:145](../../src/main/java/pbl6/ctsv/hocbong/kkht/round/RoundController.java#L145); RoundAccess/ScopeService/RuleService/CombinationService | Nguồn SIS, phạm vi đợt, requestId/ETag, audit | Audit role FK |
| Học bổng | GET /api/ctsv/hoc-bong/kkht/lenh-tao-dot/{requestId} | Foundation global hoc_bong_chuyen_vien + Auth fresh | hocbong.dotXet.read | [RoundController.java:153](../../src/main/java/pbl6/ctsv/hocbong/kkht/round/RoundController.java#L153); RoundAccess/ScopeService/RuleService/CombinationService | Nguồn SIS, phạm vi đợt, requestId/ETag, audit | Audit role FK |

### MGHP — nhóm mapping 52

| Module | Method + API hiện tại | Quyền hiện tại | Permission mục tiêu | File/controller + service cần sửa | Điều kiện còn giữ | Rủi ro |
|---|---|---|---|---|---|---|
| MGHP | GET /api/ctsv/mghp/toi/ngu-canh-ke-khai | JWT + Foundation identity sinh viên | mghp.hoSo.submit | [ApplicationController.java:43](../../src/main/java/pbl6/ctsv/mghp/application/ApplicationController.java#L43); ApplicationReads/ApplicationService/InboxService | Đúng student/process/đợt mở | Tách quyền |
| MGHP | GET /api/ctsv/mghp/ho-so | JWT + Foundation CV hoặc owner | mghp.hoSo.readAll OR mghp.hoSo.readOwn | [ApplicationController.java:51](../../src/main/java/pbl6/ctsv/mghp/application/ApplicationController.java#L51); ApplicationReads/ApplicationService/InboxService | Nhánh staff/internal khác own; không suy staff từ studentId null | Ownership |
| MGHP | GET /api/ctsv/mghp/ho-so/{idHoSo} | JWT + Foundation CV hoặc owner | mghp.hoSo.readAll OR mghp.hoSo.readOwn | [ApplicationController.java:70](../../src/main/java/pbl6/ctsv/mghp/application/ApplicationController.java#L70); ApplicationReads/ApplicationService/InboxService | Nhánh staff/internal khác own; không suy staff từ studentId null | Ownership |
| MGHP | GET /api/ctsv/mghp/ho-so/{idHoSo}/phien-ban/{idPhienBan} | JWT + Foundation CV hoặc owner | mghp.hoSo.readAll OR mghp.hoSo.readOwn | [ApplicationController.java:81](../../src/main/java/pbl6/ctsv/mghp/application/ApplicationController.java#L81); ApplicationReads/ApplicationService/InboxService | Nhánh staff/internal khác own; không suy staff từ studentId null | Ownership |
| MGHP | POST /api/ctsv/mghp/ho-so | JWT + student identity | mghp.hoSo.submit | [ApplicationController.java:89](../../src/main/java/pbl6/ctsv/mghp/application/ApplicationController.java#L89); ApplicationReads/ApplicationService/InboxService | Đúng student/process/đợt, unique hồ sơ/cửa nhận | Tách quyền |
| MGHP | POST /api/ctsv/mghp/ho-so/{idHoSo}/ban-nop | Auth JWT + Foundation mghp_chuyen_vien | — (xem ngoại lệ/retired) | [ApplicationController.java:92](../../src/main/java/pbl6/ctsv/mghp/application/ApplicationController.java#L92); ApplicationReads/ApplicationService/InboxService | Retired 410 APPLICATION_REOPEN_RETIRED; không khôi phục | Retired |
| MGHP | POST /api/ctsv/mghp/ho-so/{idHoSo}/yeu-cau-bo-sung | Auth JWT + Foundation mghp_chuyen_vien | mghp.boSung.manage | [ApplicationController.java:111](../../src/main/java/pbl6/ctsv/mghp/application/ApplicationController.java#L111); ApplicationReads/ApplicationService/InboxService | Trạng thái, đúng đợt/source và ETag/CAS | Tách quyền |
| MGHP | GET /api/ctsv/mghp/yeu-cau-bo-sung/{idYeuCauBoSung} | JWT + Foundation CV hoặc owner | mghp.boSung.readAll OR mghp.boSung.readOwn | [ApplicationController.java:122](../../src/main/java/pbl6/ctsv/mghp/application/ApplicationController.java#L122); ApplicationReads/ApplicationService/InboxService | Nhánh readOwn đúng hồ sơ/vòng của SV | Tách quyền |
| MGHP | GET /api/ctsv/mghp/yeu-cau-bo-sung/{idYeuCauBoSung}/phan-hoi | JWT + Foundation CV hoặc owner | mghp.boSung.readAll OR mghp.boSung.readOwn | [ApplicationController.java:127](../../src/main/java/pbl6/ctsv/mghp/application/ApplicationController.java#L127); ApplicationReads/ApplicationService/InboxService | Nhánh readOwn đúng hồ sơ/vòng của SV | Tách quyền |
| MGHP | PUT /api/ctsv/mghp/yeu-cau-bo-sung/{idYeuCauBoSung}/han-nop | Auth JWT + Foundation mghp_chuyen_vien | mghp.boSung.manage | [ApplicationController.java:150](../../src/main/java/pbl6/ctsv/mghp/application/ApplicationController.java#L150); ApplicationReads/ApplicationService/InboxService | Trạng thái, đúng đợt/source và ETag/CAS | Tách quyền |
| MGHP | POST /api/ctsv/mghp/yeu-cau-bo-sung/{idYeuCauBoSung}/phan-hoi | JWT + student ownership | mghp.boSung.respondOwn | [ApplicationController.java:159](../../src/main/java/pbl6/ctsv/mghp/application/ApplicationController.java#L159); ApplicationReads/ApplicationService/InboxService | Đúng vòng/owner, hạn cứng, CAS/bản nộp | Ownership |
| MGHP | PUT /api/ctsv/mghp/muc-bo-sung/{idMuc}/danh-gia | Auth JWT + Foundation mghp_chuyen_vien | mghp.boSung.manage | [ApplicationController.java:168](../../src/main/java/pbl6/ctsv/mghp/application/ApplicationController.java#L168); ApplicationReads/ApplicationService/InboxService | Trạng thái, đúng đợt/source và ETag/CAS | Tách quyền |
| MGHP | POST /api/ctsv/mghp/yeu-cau-bo-sung/{idYeuCauBoSung}/huy | Auth JWT + Foundation mghp_chuyen_vien | mghp.boSung.manage | [ApplicationController.java:177](../../src/main/java/pbl6/ctsv/mghp/application/ApplicationController.java#L177); ApplicationReads/ApplicationService/InboxService | Trạng thái, đúng đợt/source và ETag/CAS | Tách quyền |
| MGHP | POST /api/ctsv/mghp/yeu-cau-bo-sung/{idYeuCauBoSung}/hoan-tat | Auth JWT + Foundation mghp_chuyen_vien | mghp.boSung.manage | [ApplicationController.java:182](../../src/main/java/pbl6/ctsv/mghp/application/ApplicationController.java#L182); ApplicationReads/ApplicationService/InboxService | Trạng thái, đúng đợt/source và ETag/CAS | Tách quyền |
| MGHP | GET /api/ctsv/mghp/ho-so/{idHoSo}/ngu-canh-xet-duyet | Auth JWT + Foundation mghp_chuyen_vien | mghp.hoSo.readAll | [ApplicationController.java:195](../../src/main/java/pbl6/ctsv/mghp/application/ApplicationController.java#L195); ApplicationReads/ApplicationService/InboxService | Trạng thái, đúng đợt/source và ETag/CAS | Tách quyền |
| MGHP | POST /api/ctsv/mghp/giay-to-da-nop/{idGiayTo}/xac-nhan-ban-cung | Auth JWT + Foundation mghp_chuyen_vien | mghp.doiChieu.update | [ApplicationController.java:205](../../src/main/java/pbl6/ctsv/mghp/application/ApplicationController.java#L205); ApplicationReads/ApplicationService/InboxService | Đúng giấy; V1 đã chốt; source chưa đóng | Tách quyền |
| MGHP | POST /api/ctsv/mghp/giay-to-da-nop/{idGiayTo}/kiem-tra | Auth JWT + Foundation mghp_chuyen_vien | mghp.hoSo.checkPdf | [ApplicationController.java:210](../../src/main/java/pbl6/ctsv/mghp/application/ApplicationController.java#L210); ApplicationReads/ApplicationService/InboxService | Đúng giấy/bản nộp; không tự kết luận hồ sơ | Tách quyền |
| MGHP | POST /api/ctsv/mghp/ho-so/{idHoSo}/rut | JWT + student ownership | mghp.hoSo.withdrawOwn | [ApplicationController.java:231](../../src/main/java/pbl6/ctsv/mghp/application/ApplicationController.java#L231); ApplicationReads/ApplicationService/InboxService | Đúng owner; cửa nhận/trạng thái | Ownership |
| MGHP | POST /api/ctsv/mghp/ho-so/{idHoSo}/ket-luan | Auth JWT + Foundation mghp_chuyen_vien | mghp.hoSo.reviewOnline | [ApplicationController.java:239](../../src/main/java/pbl6/ctsv/mghp/application/ApplicationController.java#L239); ApplicationReads/ApplicationService/InboxService | V1 checklist + PDF, lý do khi từ chối, chưa chốt | Tách quyền |
| MGHP | POST /api/ctsv/mghp/ho-so/{idHoSo}/mo-lai | Auth JWT + Foundation mghp_chuyen_vien | — (xem ngoại lệ/retired) | [ApplicationController.java:251](../../src/main/java/pbl6/ctsv/mghp/application/ApplicationController.java#L251); ApplicationReads/ApplicationService/InboxService | Retired 410 APPLICATION_REOPEN_RETIRED; không khôi phục | Retired |
| MGHP | GET /api/ctsv/toi/thong-bao | JWT + Foundation identify, GET online=false | shared.thongBao.readOwn | [ApplicationController.java:257](../../src/main/java/pbl6/ctsv/mghp/application/ApplicationController.java#L257); ApplicationReads/ApplicationService/InboxService | Đúng recipient; readAt đơn điệu/idempotent | Ownership |
| MGHP | PUT /api/ctsv/toi/thong-bao/{idThongBao}/da-doc | JWT + Foundation identify, GET online=false | shared.thongBao.markReadOwn | [ApplicationController.java:268](../../src/main/java/pbl6/ctsv/mghp/application/ApplicationController.java#L268); ApplicationReads/ApplicationService/InboxService | Đúng recipient; readAt đơn điệu/idempotent | Ownership |
| MGHP | GET /api/ctsv/mghp/quyen-huong/{id} | Auth JWT + Foundation mghp_chuyen_vien | mghp.quyenHuong.read | [BenefitController.java:24](../../src/main/java/pbl6/ctsv/mghp/application/BenefitController.java#L24); BenefitService | Đúng SV nếu own; revision/current/next review theo nguồn | Tách quyền |
| MGHP | GET /api/ctsv/mghp/quyen-huong/can-ra-soat | Auth JWT + Foundation mghp_chuyen_vien | mghp.quyenHuong.read | [BenefitController.java:29](../../src/main/java/pbl6/ctsv/mghp/application/BenefitController.java#L29); BenefitService | Đúng SV nếu own; revision/current/next review theo nguồn | Tách quyền |
| MGHP | GET /api/ctsv/mghp/toi/quyen-huong | JWT + Foundation student identity | mghp.quyenHuong.readOwn | [BenefitController.java:34](../../src/main/java/pbl6/ctsv/mghp/application/BenefitController.java#L34); BenefitService | Đúng SV nếu own; revision/current/next review theo nguồn | Tách quyền |
| MGHP | GET /api/ctsv/mghp/quyen-huong/{id}/ngu-canh-xet-duyet | Auth JWT + Foundation mghp_chuyen_vien | mghp.quyenHuong.read | [BenefitController.java:39](../../src/main/java/pbl6/ctsv/mghp/application/BenefitController.java#L39); BenefitService | Đúng SV nếu own; revision/current/next review theo nguồn | Tách quyền |
| MGHP | POST /api/ctsv/mghp/quyen-huong/{id}/ghi-nhan-ra-soat | Auth JWT + Foundation mghp_chuyen_vien | mghp.quyenHuong.review | [BenefitController.java:42](../../src/main/java/pbl6/ctsv/mghp/application/BenefitController.java#L42); BenefitService | Đúng SV nếu own; revision/current/next review theo nguồn | Tách quyền |
| MGHP | POST /api/ctsv/mghp/quyen-huong/{id}/yeu-cau-cap-nhat | Auth JWT + Foundation mghp_chuyen_vien | mghp.quyenHuong.review | [BenefitController.java:45](../../src/main/java/pbl6/ctsv/mghp/application/BenefitController.java#L45); BenefitService | Đúng SV nếu own; revision/current/next review theo nguồn | Tách quyền |
| MGHP | POST /api/ctsv/mghp/quyet-dinh | Auth JWT + Foundation mghp_chuyen_vien | mghp.quyetDinh.create | [DecisionController.java:48](../../src/main/java/pbl6/ctsv/mghp/application/DecisionController.java#L48); DecisionService/DecisionReads | Đã đóng xét, một root, snapshot/hash, M thắng, version khóa | Tách quyền |
| MGHP | GET /api/ctsv/mghp/quyet-dinh | Auth JWT + Foundation mghp_chuyen_vien | mghp.quyetDinh.read | [DecisionController.java:51](../../src/main/java/pbl6/ctsv/mghp/application/DecisionController.java#L51); DecisionService/DecisionReads | Đã đóng xét, một root, snapshot/hash, M thắng, version khóa | Tách quyền |
| MGHP | GET /api/ctsv/mghp/quyet-dinh/{id} | Auth JWT + Foundation mghp_chuyen_vien | mghp.quyetDinh.read | [DecisionController.java:54](../../src/main/java/pbl6/ctsv/mghp/application/DecisionController.java#L54); DecisionService/DecisionReads | Đã đóng xét, một root, snapshot/hash, M thắng, version khóa | Tách quyền |
| MGHP | GET /api/ctsv/mghp/quyet-dinh/{id}/lich-su | Auth JWT + Foundation mghp_chuyen_vien | mghp.quyetDinh.read | [DecisionController.java:57](../../src/main/java/pbl6/ctsv/mghp/application/DecisionController.java#L57); DecisionService/DecisionReads | Đã đóng xét, một root, snapshot/hash, M thắng, version khóa | Tách quyền |
| MGHP | GET /api/ctsv/mghp/phien-ban-quyet-dinh/{id} | Auth JWT + Foundation mghp_chuyen_vien | mghp.quyetDinh.read | [DecisionController.java:60](../../src/main/java/pbl6/ctsv/mghp/application/DecisionController.java#L60); DecisionService/DecisionReads | Đã đóng xét, một root, snapshot/hash, M thắng, version khóa | Tách quyền |
| MGHP | GET /api/ctsv/mghp/phien-ban-quyet-dinh/{id}/{part:ung-vien\|dong} | Auth JWT + Foundation mghp_chuyen_vien | mghp.quyetDinh.read | [DecisionController.java:63](../../src/main/java/pbl6/ctsv/mghp/application/DecisionController.java#L63); DecisionService/DecisionReads | Đã đóng xét, một root, snapshot/hash, M thắng, version khóa | Tách quyền |
| MGHP | POST /api/ctsv/mghp/phien-ban-quyet-dinh/{id}/ket-luan-hop | Auth JWT + Foundation mghp_chuyen_vien | mghp.quyetDinh.recordMeeting | [DecisionController.java:66](../../src/main/java/pbl6/ctsv/mghp/application/DecisionController.java#L66); DecisionService/DecisionReads | Đã đóng xét, một root, snapshot/hash, M thắng, version khóa | Tách quyền |
| MGHP | POST /api/ctsv/mghp/phien-ban-quyet-dinh/{id}/xac-nhan | Auth JWT + Foundation mghp_chuyen_vien | mghp.quyetDinh.lock | [DecisionController.java:69](../../src/main/java/pbl6/ctsv/mghp/application/DecisionController.java#L69); DecisionService/DecisionReads | Đã đóng xét, một root, snapshot/hash, M thắng, version khóa | Tách quyền |
| MGHP | GET /api/ctsv/mghp/danh-gia/{id} | Auth JWT + Foundation mghp_chuyen_vien | mghp.doiChieu.read | [EvaluationController.java:38](../../src/main/java/pbl6/ctsv/mghp/application/EvaluationController.java#L38); EvaluationService | V1 approved/chốt online, snapshot/criteria/period, không sửa nguồn confirmed/locked | Tách quyền |
| MGHP | POST /api/ctsv/mghp/danh-gia | Auth JWT + Foundation mghp_chuyen_vien | mghp.doiChieu.create | [EvaluationController.java:41](../../src/main/java/pbl6/ctsv/mghp/application/EvaluationController.java#L41); EvaluationService | V1 approved/chốt online, snapshot/criteria/period, không sửa nguồn confirmed/locked | Tách quyền |
| MGHP | PUT /api/ctsv/mghp/danh-gia/{id} | Auth JWT + Foundation mghp_chuyen_vien | mghp.doiChieu.update | [EvaluationController.java:44](../../src/main/java/pbl6/ctsv/mghp/application/EvaluationController.java#L44); EvaluationService | V1 approved/chốt online, snapshot/criteria/period, không sửa nguồn confirmed/locked | Tách quyền |
| MGHP | POST /api/ctsv/mghp/danh-gia/{id}/xac-nhan | Auth JWT + Foundation mghp_chuyen_vien | mghp.doiChieu.confirm | [EvaluationController.java:47](../../src/main/java/pbl6/ctsv/mghp/application/EvaluationController.java#L47); EvaluationService | V1 approved/chốt online, snapshot/criteria/period, không sửa nguồn confirmed/locked | Tách quyền |
| MGHP | POST /api/ctsv/mghp/danh-gia/{id}/phien-ban | Auth JWT + Foundation mghp_chuyen_vien | mghp.doiChieu.revise | [EvaluationController.java:51](../../src/main/java/pbl6/ctsv/mghp/application/EvaluationController.java#L51); EvaluationService | V1 approved/chốt online, snapshot/criteria/period, không sửa nguồn confirmed/locked | Tách quyền |
| MGHP | PUT /api/ctsv/mghp/ho-so/{idHoSo}/dieu-kien-online | Auth JWT + Foundation mghp_chuyen_vien | mghp.hoSo.reviewOnline | [OnlineChecklistController.java:11](../../src/main/java/pbl6/ctsv/mghp/application/OnlineChecklistController.java#L11); OnlineChecklistService | Checklist đúng hồ sơ+bản nộp+policy; chốt online khóa | Tách quyền |

### Portal MGHP — nhóm mapping 94

| Module | Method + API hiện tại | Quyền hiện tại | Permission mục tiêu | File/controller + service cần sửa | Điều kiện còn giữ | Rủi ro |
|---|---|---|---|---|---|---|
| Portal MGHP | GET /api/cong-sinh-vien/toi/thong-tin | JWT + Foundation student identity (online=false) | portal.hoSo.readOwn | [PortalController.java:14](../../src/main/java/pbl6/ctsv/mghp/application/PortalController.java#L14); PortalReads | Chỉ SV của principal; chỉ kết quả đã công bố | Ownership |
| Portal MGHP | GET /api/cong-sinh-vien/toi/ket-qua-mghp | JWT + Foundation student identity (online=false) | portal.mghp.readOwn | [PortalController.java:15](../../src/main/java/pbl6/ctsv/mghp/application/PortalController.java#L15); PortalReads | Chỉ SV của principal; chỉ kết quả đã công bố | Ownership |

### MGHP — nhóm mapping 96

| Module | Method + API hiện tại | Quyền hiện tại | Permission mục tiêu | File/controller + service cần sửa | Điều kiện còn giữ | Rủi ro |
|---|---|---|---|---|---|---|
| MGHP | GET /api/ctsv/mghp/cong-bo/quyet-dinh | Auth JWT + Foundation mghp_chuyen_vien | mghp.congBo.read | [PublicationController.java:20](../../src/main/java/pbl6/ctsv/mghp/application/PublicationController.java#L20); PublicationService/PublicationReads | BB/QĐ ký đủ, PDF/hash, atomic outbox/Portal/current, completed | Công bố |
| MGHP | GET /api/ctsv/mghp/phien-ban-quyet-dinh/{id}/cong-bo | Auth JWT + Foundation mghp_chuyen_vien | mghp.congBo.read | [PublicationController.java:21](../../src/main/java/pbl6/ctsv/mghp/application/PublicationController.java#L21); PublicationService/PublicationReads | BB/QĐ ký đủ, PDF/hash, atomic outbox/Portal/current, completed | Công bố |
| MGHP | POST /api/ctsv/mghp/phien-ban-quyet-dinh/{id}/cong-bo | Auth JWT + Foundation mghp_chuyen_vien | mghp.quyetDinh.publish | [PublicationController.java:22](../../src/main/java/pbl6/ctsv/mghp/application/PublicationController.java#L22); PublicationService/PublicationReads | BB/QĐ ký đủ, PDF/hash, atomic outbox/Portal/current, completed | Công bố |
| MGHP | GET /api/ctsv/mghp/ket-qua-cong-bo | Auth JWT + Foundation mghp_chuyen_vien | mghp.congBo.read | [PublicationController.java:23](../../src/main/java/pbl6/ctsv/mghp/application/PublicationController.java#L23); PublicationService/PublicationReads | BB/QĐ ký đủ, PDF/hash, atomic outbox/Portal/current, completed | Công bố |
| MGHP | GET /api/ctsv/mghp/dot-xet/{round}/luu-tru | Auth JWT + Foundation mghp_chuyen_vien | mghp.luuTru.read | [RoundArchiveController.java:18](../../src/main/java/pbl6/ctsv/mghp/application/RoundArchiveController.java#L18); RoundArchiveReads | Completed, đúng round/source/child, readonly | Lịch sử/PII |
| MGHP | GET /api/ctsv/mghp/dot-xet/{round}/luu-tru/ho-so | Auth JWT + Foundation mghp_chuyen_vien | mghp.luuTru.read | [RoundArchiveController.java:19](../../src/main/java/pbl6/ctsv/mghp/application/RoundArchiveController.java#L19); RoundArchiveReads | Completed, đúng round/source/child, readonly | Lịch sử/PII |
| MGHP | GET /api/ctsv/mghp/dot-xet/{round}/luu-tru/ho-so/{application} | Auth JWT + Foundation mghp_chuyen_vien | mghp.luuTru.read | [RoundArchiveController.java:20](../../src/main/java/pbl6/ctsv/mghp/application/RoundArchiveController.java#L20); RoundArchiveReads | Completed, đúng round/source/child, readonly | Lịch sử/PII |
| MGHP | GET /api/ctsv/mghp/dot-xet/{round}/luu-tru/lich-su | Auth JWT + Foundation mghp_chuyen_vien | mghp.luuTru.read | [RoundArchiveController.java:21](../../src/main/java/pbl6/ctsv/mghp/application/RoundArchiveController.java#L21); RoundArchiveReads | Completed, đúng round/source/child, readonly | Lịch sử/PII |
| MGHP | GET /api/ctsv/mghp/bo-loc-dot-xet | Foundation CV/SV/PP/PHT theo scope | THEO_SCOPE | [RoundFilterController.java:26](../../src/main/java/pbl6/ctsv/mghp/application/RoundFilterController.java#L26); RoundFilterController | rounds/readAll hoặc readPublic; reports/baoCao; signing/taiLieuKy theo §7 | Lộ phạm vi |
| MGHP | GET /api/ctsv/mghp/quan-tri-ky/chung-thu | Foundation global mghp_quan_tri_ky | mghp.chungThu.read | [SigningCertificateController.java:15](../../src/main/java/pbl6/ctsv/mghp/application/SigningCertificateController.java#L15); SigningSupportAccess/SigningCertificateService | CA active/renew, actor, CAS; không ký thay | CA/admin |
| MGHP | GET /api/ctsv/mghp/quan-tri-ky/chung-thu/{id} | Foundation global mghp_quan_tri_ky | mghp.chungThu.read | [SigningCertificateController.java:16](../../src/main/java/pbl6/ctsv/mghp/application/SigningCertificateController.java#L16); SigningSupportAccess/SigningCertificateService | CA active/renew, actor, CAS; không ký thay | CA/admin |
| MGHP | POST /api/ctsv/mghp/quan-tri-ky/chung-thu/kiem-tra | Foundation global mghp_quan_tri_ky | mghp.chungThu.manage | [SigningCertificateController.java:17](../../src/main/java/pbl6/ctsv/mghp/application/SigningCertificateController.java#L17); SigningSupportAccess/SigningCertificateService | CA active/renew, actor, CAS; không ký thay | CA/admin |
| MGHP | POST /api/ctsv/mghp/quan-tri-ky/chung-thu/{id}/kiem-tra | Foundation global mghp_quan_tri_ky | mghp.chungThu.manage | [SigningCertificateController.java:18](../../src/main/java/pbl6/ctsv/mghp/application/SigningCertificateController.java#L18); SigningSupportAccess/SigningCertificateService | CA active/renew, actor, CAS; không ký thay | CA/admin |
| MGHP | POST /api/ctsv/mghp/quan-tri-ky/chung-thu/{id}/ghi-chu | Foundation global mghp_quan_tri_ky | mghp.chungThu.manage | [SigningCertificateController.java:19](../../src/main/java/pbl6/ctsv/mghp/application/SigningCertificateController.java#L19); SigningSupportAccess/SigningCertificateService | CA active/renew, actor, CAS; không ký thay | CA/admin |
| MGHP | POST /api/ctsv/mghp/quan-tri-ky/chung-thu/{id}/gia-han | Foundation global mghp_quan_tri_ky | mghp.chungThu.manage | [SigningCertificateController.java:20](../../src/main/java/pbl6/ctsv/mghp/application/SigningCertificateController.java#L20); SigningSupportAccess/SigningCertificateService | CA active/renew, actor, CAS; không ký thay | CA/admin |
| MGHP | POST /api/ctsv/mghp/quan-tri-ky/chung-thu/{id}/kiem-tra-gia-han | Foundation global mghp_quan_tri_ky | mghp.chungThu.manage | [SigningCertificateController.java:21](../../src/main/java/pbl6/ctsv/mghp/application/SigningCertificateController.java#L21); SigningSupportAccess/SigningCertificateService | CA active/renew, actor, CAS; không ký thay | CA/admin |
| MGHP | POST /api/ctsv/mghp/bien-ban/{id}/van-ban | Foundation role + tài liệu/assignment/step | mghp.taiLieuKy.prepare | [SigningController.java:33](../../src/main/java/pbl6/ctsv/mghp/application/SigningController.java#L33); SigningAccess/SigningDocuments/SigningService/SigningAuthorizations | Đúng tài liệu, người giao, thứ tự, hash/ETag, BB trước QĐ | CA/assignment |
| MGHP | POST /api/ctsv/mghp/phien-ban-quyet-dinh/{id}/van-ban | Foundation role + tài liệu/assignment/step | mghp.taiLieuKy.prepare | [SigningController.java:34](../../src/main/java/pbl6/ctsv/mghp/application/SigningController.java#L34); SigningAccess/SigningDocuments/SigningService/SigningAuthorizations | Đúng tài liệu, người giao, thứ tự, hash/ETag, BB trước QĐ | CA/assignment |
| MGHP | GET /api/ctsv/phien-ban-van-ban/{id} | Foundation role + tài liệu/assignment/step | mghp.taiLieuKy.readAll OR mghp.taiLieuKy.readOwn | [SigningController.java:35](../../src/main/java/pbl6/ctsv/mghp/application/SigningController.java#L35); SigningAccess/SigningDocuments/SigningService/SigningAuthorizations | Đúng tài liệu, người giao, thứ tự, hash/ETag, BB trước QĐ | CA/assignment |
| MGHP | POST /api/ctsv/phien-ban-van-ban/{id}/yeu-cau-ky | Foundation role + tài liệu/assignment/step | mghp.taiLieuKy.prepare | [SigningController.java:36](../../src/main/java/pbl6/ctsv/mghp/application/SigningController.java#L36); SigningAccess/SigningDocuments/SigningService/SigningAuthorizations | Đúng tài liệu, người giao, thứ tự, hash/ETag, BB trước QĐ | CA/assignment |
| MGHP | GET /api/ctsv/yeu-cau-ky/{id} | Foundation role + tài liệu/assignment/step | mghp.taiLieuKy.readAll OR mghp.taiLieuKy.readOwn | [SigningController.java:37](../../src/main/java/pbl6/ctsv/mghp/application/SigningController.java#L37); SigningAccess/SigningDocuments/SigningService/SigningAuthorizations | Đúng tài liệu, người giao, thứ tự, hash/ETag, BB trước QĐ | CA/assignment |
| MGHP | POST /api/ctsv/yeu-cau-ky/{id}/gui-ky | Foundation role + tài liệu/assignment/step | SIGN_STEP | [SigningController.java:38](../../src/main/java/pbl6/ctsv/mghp/application/SigningController.java#L38); SigningAccess/SigningDocuments/SigningService/SigningAuthorizations | Đúng tài liệu, người giao, thứ tự, hash/ETag, BB trước QĐ; người ký tự consent; lưu output trước chuyển bước | CA/assignment |
| MGHP | POST /api/ctsv/yeu-cau-ky/{id}/doi-soat | Foundation role + tài liệu/assignment/step | — (xem ngoại lệ/retired) | [SigningController.java:39](../../src/main/java/pbl6/ctsv/mghp/application/SigningController.java#L39); SigningAccess/SigningDocuments/SigningService/SigningAuthorizations | Retired 410 SIGNING_SUPPORT_MANUAL_ONLY; không mở lại retry | Retired |
| MGHP | GET /api/ctsv/tai-lieu-ky | Foundation role + tài liệu/assignment/step | mghp.taiLieuKy.readAll OR mghp.taiLieuKy.readOwn | [SigningController.java:40](../../src/main/java/pbl6/ctsv/mghp/application/SigningController.java#L40); SigningAccess/SigningDocuments/SigningService/SigningAuthorizations | Đúng tài liệu, người giao, thứ tự, hash/ETag, BB trước QĐ | CA/assignment |
| MGHP | GET /api/ctsv/buoc-ky/{id}/can-cu-gui-ky | Foundation role + tài liệu/assignment/step | mghp.canCuGuiKy.manage | [SigningController.java:41](../../src/main/java/pbl6/ctsv/mghp/application/SigningController.java#L41); SigningAccess/SigningDocuments/SigningService/SigningAuthorizations | Đúng tài liệu, người giao, thứ tự, hash/ETag, BB trước QĐ | CA/assignment |
| MGHP | POST /api/ctsv/buoc-ky/{id}/can-cu-gui-ky | Foundation role + tài liệu/assignment/step | mghp.canCuGuiKy.manage | [SigningController.java:42](../../src/main/java/pbl6/ctsv/mghp/application/SigningController.java#L42); SigningAccess/SigningDocuments/SigningService/SigningAuthorizations | Đúng tài liệu, người giao, thứ tự, hash/ETag, BB trước QĐ | CA/assignment |
| MGHP | POST /api/ctsv/can-cu-gui-ky/{id}/thu-hoi | Foundation role + tài liệu/assignment/step | mghp.canCuGuiKy.manage | [SigningController.java:43](../../src/main/java/pbl6/ctsv/mghp/application/SigningController.java#L43); SigningAccess/SigningDocuments/SigningService/SigningAuthorizations | Đúng tài liệu, người giao, thứ tự, hash/ETag, BB trước QĐ | CA/assignment |
| MGHP | GET /api/ctsv/mghp/quan-tri-ky/su-co | Foundation global mghp_quan_tri_ky | mghp.suCoKy.read | [SigningSupportController.java:23](../../src/main/java/pbl6/ctsv/mghp/application/SigningSupportController.java#L23); SigningSupportAccess/SigningSupportService | Phiếu khác kết quả ký; không auto recover/đánh dấu PDF hoàn tất | Admin/spool |
| MGHP | GET /api/ctsv/mghp/quan-tri-ky/su-co/{id} | Foundation global mghp_quan_tri_ky | mghp.suCoKy.read | [SigningSupportController.java:24](../../src/main/java/pbl6/ctsv/mghp/application/SigningSupportController.java#L24); SigningSupportAccess/SigningSupportService | Phiếu khác kết quả ký; không auto recover/đánh dấu PDF hoàn tất | Admin/spool |
| MGHP | POST /api/ctsv/mghp/quan-tri-ky/su-co/{id}/bat-dau | Foundation global mghp_quan_tri_ky | mghp.suCoKy.manage | [SigningSupportController.java:25](../../src/main/java/pbl6/ctsv/mghp/application/SigningSupportController.java#L25); SigningSupportAccess/SigningSupportService | Phiếu khác kết quả ký; không auto recover/đánh dấu PDF hoàn tất | Admin/spool |
| MGHP | POST /api/ctsv/mghp/quan-tri-ky/su-co/{id}/ket-thuc | Foundation global mghp_quan_tri_ky | mghp.suCoKy.manage | [SigningSupportController.java:26](../../src/main/java/pbl6/ctsv/mghp/application/SigningSupportController.java#L26); SigningSupportAccess/SigningSupportService | Phiếu khác kết quả ký; không auto recover/đánh dấu PDF hoàn tất | Admin/spool |
| MGHP | POST /api/ctsv/mghp/quan-tri-ky/su-co/{id}/ghi-chu | Foundation global mghp_quan_tri_ky | mghp.suCoKy.manage | [SigningSupportController.java:27](../../src/main/java/pbl6/ctsv/mghp/application/SigningSupportController.java#L27); SigningSupportAccess/SigningSupportService | Phiếu khác kết quả ký; không auto recover/đánh dấu PDF hoàn tất | Admin/spool |
| MGHP | GET /api/ctsv/mghp/quan-tri-ky/tep-luu-cho | Foundation global mghp_quan_tri_ky | mghp.tepLuuCho.read | [SigningSupportController.java:28](../../src/main/java/pbl6/ctsv/mghp/application/SigningSupportController.java#L28); SigningSupportAccess/SigningSupportService | Phiếu khác kết quả ký; không auto recover/đánh dấu PDF hoàn tất | Admin/spool |
| MGHP | POST /api/ctsv/mghp/quan-tri-ky/tep-luu-cho/{operation}/xoa | Foundation global mghp_quan_tri_ky | mghp.tepLuuCho.delete | [SigningSupportController.java:29](../../src/main/java/pbl6/ctsv/mghp/application/SigningSupportController.java#L29); SigningSupportAccess/SigningSupportService | Phiếu khác kết quả ký; không auto recover/đánh dấu PDF hoàn tất | Admin/spool |
| MGHP | GET /api/ctsv/mghp/chinh-sach | Auth JWT + Foundation mghp_chuyen_vien | mghp.chinhSach.read | [MghpController.java:9](../../src/main/java/pbl6/ctsv/mghp/configuration/MghpController.java#L9); ConfigurationAccess/RoundService/RoundTimelineService/PolicyService | Trạng thái, đúng đợt/source và ETag/CAS | Tách quyền |
| MGHP | GET /api/ctsv/mghp/chinh-sach/{idChinhSach}/phien-ban | Auth JWT + Foundation mghp_chuyen_vien | mghp.chinhSach.read | [MghpController.java:10](../../src/main/java/pbl6/ctsv/mghp/configuration/MghpController.java#L10); ConfigurationAccess/RoundService/RoundTimelineService/PolicyService | Trạng thái, đúng đợt/source và ETag/CAS | Tách quyền |
| MGHP | GET /api/ctsv/mghp/phien-ban-chinh-sach/{idPhienBan} | Auth JWT + Foundation mghp_chuyen_vien | mghp.chinhSach.read | [MghpController.java:11](../../src/main/java/pbl6/ctsv/mghp/configuration/MghpController.java#L11); ConfigurationAccess/RoundService/RoundTimelineService/PolicyService | Trạng thái, đúng đợt/source và ETag/CAS | Tách quyền |
| MGHP | POST /api/ctsv/mghp/chinh-sach/{idChinhSach}/phien-ban | Auth JWT + Foundation mghp_chuyen_vien | mghp.chinhSach.update | [MghpController.java:12](../../src/main/java/pbl6/ctsv/mghp/configuration/MghpController.java#L12); ConfigurationAccess/RoundService/RoundTimelineService/PolicyService | Trạng thái, đúng đợt/source và ETag/CAS | Tách quyền |
| MGHP | PUT /api/ctsv/mghp/phien-ban-chinh-sach/{idPhienBan} | Auth JWT + Foundation mghp_chuyen_vien | — (xem ngoại lệ/retired) | [MghpController.java:13](../../src/main/java/pbl6/ctsv/mghp/configuration/MghpController.java#L13); ConfigurationAccess/RoundService/RoundTimelineService/PolicyService | Retired 410 POLICY_WORKFLOW_RETIRED | Retired |
| MGHP | POST /api/ctsv/mghp/phien-ban-chinh-sach/{idPhienBan}/xac-nhan | Auth JWT + Foundation mghp_chuyen_vien | — (xem ngoại lệ/retired) | [MghpController.java:14](../../src/main/java/pbl6/ctsv/mghp/configuration/MghpController.java#L14); ConfigurationAccess/RoundService/RoundTimelineService/PolicyService | Retired 410 POLICY_WORKFLOW_RETIRED | Retired |
| MGHP | GET /api/ctsv/mghp/dot-xet | Foundation CV hoặc student identity | mghp.dotXet.readAll OR mghp.dotXet.readPublic | [MghpController.java:15](../../src/main/java/pbl6/ctsv/mghp/configuration/MghpController.java#L15); ConfigurationAccess/RoundService/RoundTimelineService/PolicyService | Nhánh readPublic chỉ đợt được phép công khai | Tách quyền |
| MGHP | GET /api/ctsv/mghp/dot-xet/{idDotXet} | Foundation CV hoặc student identity | mghp.dotXet.readAll OR mghp.dotXet.readPublic | [MghpController.java:16](../../src/main/java/pbl6/ctsv/mghp/configuration/MghpController.java#L16); ConfigurationAccess/RoundService/RoundTimelineService/PolicyService | Nhánh readPublic chỉ đợt được phép công khai | Tách quyền |
| MGHP | POST /api/ctsv/mghp/dot-xet | Auth JWT + Foundation mghp_chuyen_vien | mghp.dotXet.create | [MghpController.java:17](../../src/main/java/pbl6/ctsv/mghp/configuration/MghpController.java#L17); ConfigurationAccess/RoundService/RoundTimelineService/PolicyService | Trạng thái, đúng đợt/source và ETag/CAS | Tách quyền |
| MGHP | PUT /api/ctsv/mghp/dot-xet/{idDotXet} | Auth JWT + Foundation mghp_chuyen_vien | mghp.dotXet.update | [MghpController.java:18](../../src/main/java/pbl6/ctsv/mghp/configuration/MghpController.java#L18); ConfigurationAccess/RoundService/RoundTimelineService/PolicyService | Trạng thái, đúng đợt/source và ETag/CAS | Tách quyền |
| MGHP | POST /api/ctsv/mghp/dot-xet/{idDotXet}/mo | Auth JWT + Foundation mghp_chuyen_vien | mghp.dotXet.open | [MghpController.java:19](../../src/main/java/pbl6/ctsv/mghp/configuration/MghpController.java#L19); ConfigurationAccess/RoundService/RoundTimelineService/PolicyService | Trạng thái, đúng đợt/source và ETag/CAS | Tách quyền |
| MGHP | POST /api/ctsv/mghp/dot-xet/{idDotXet}/dong-nhan-ho-so | Auth JWT + Foundation mghp_chuyen_vien | mghp.dotXet.closeIntake | [MghpController.java:20](../../src/main/java/pbl6/ctsv/mghp/configuration/MghpController.java#L20); ConfigurationAccess/RoundService/RoundTimelineService/PolicyService | Trạng thái, đúng đợt/source và ETag/CAS | Tách quyền |
| MGHP | POST /api/ctsv/mghp/dot-xet/{idDotXet}/hoan-tat | Auth JWT + Foundation mghp_chuyen_vien | mghp.dotXet.complete | [MghpController.java:21](../../src/main/java/pbl6/ctsv/mghp/configuration/MghpController.java#L21); ConfigurationAccess/RoundService/RoundTimelineService/PolicyService | Giữ RoundCompletion/Portal/publication predicate; không hoàn tất tùy ý | Tách quyền |
| MGHP | PUT /api/ctsv/mghp/dot-xet/{idDotXet}/lich-trinh | Auth JWT + Foundation mghp_chuyen_vien | mghp.dotXet.schedule | [MghpController.java:24](../../src/main/java/pbl6/ctsv/mghp/configuration/MghpController.java#L24); ConfigurationAccess/RoundService/RoundTimelineService/PolicyService | Trạng thái, đúng đợt/source và ETag/CAS | Tách quyền |
| MGHP | POST /api/ctsv/mghp/dot-xet/{idDotXet}/gia-han-nhan-ho-so | Auth JWT + Foundation mghp_chuyen_vien | mghp.dotXet.extend | [MghpController.java:25](../../src/main/java/pbl6/ctsv/mghp/configuration/MghpController.java#L25); ConfigurationAccess/RoundService/RoundTimelineService/PolicyService | Trạng thái, đúng đợt/source và ETag/CAS | Tách quyền |
| MGHP | GET /api/ctsv/mghp/dot-xet/{idDotXet}/dong-xet | Auth JWT + Foundation mghp_chuyen_vien | mghp.dotXet.closeReview | [MghpController.java:26](../../src/main/java/pbl6/ctsv/mghp/configuration/MghpController.java#L26); ConfigurationAccess/RoundService/RoundTimelineService/PolicyService | Trạng thái, đúng đợt/source và ETag/CAS | Tách quyền |
| MGHP | POST /api/ctsv/mghp/dot-xet/{idDotXet}/dong-xet | Auth JWT + Foundation mghp_chuyen_vien | mghp.dotXet.closeReview | [MghpController.java:27](../../src/main/java/pbl6/ctsv/mghp/configuration/MghpController.java#L27); ConfigurationAccess/RoundService/RoundTimelineService/PolicyService | Trạng thái, đúng đợt/source và ETag/CAS | Tách quyền |
| MGHP | GET /api/ctsv/mghp/dot-xet/{idDotXet}/lich-trinh/lich-su | Auth JWT + Foundation mghp_chuyen_vien | mghp.dotXet.readAll | [MghpController.java:28](../../src/main/java/pbl6/ctsv/mghp/configuration/MghpController.java#L28); ConfigurationAccess/RoundService/RoundTimelineService/PolicyService | Trạng thái, đúng đợt/source và ETag/CAS | Tách quyền |
| MGHP | GET /api/ctsv/mghp/dot-xet/{idDotXet}/tien-do | Auth JWT + Foundation mghp_chuyen_vien | mghp.dotXet.readAll | [MghpController.java:29](../../src/main/java/pbl6/ctsv/mghp/configuration/MghpController.java#L29); ConfigurationAccess/RoundService/RoundTimelineService/PolicyService | Trạng thái, đúng đợt/source và ETag/CAS | Tách quyền |
| MGHP | GET /api/ctsv/mghp/dot-xet/{idDotXet}/chot-ho-so-online | Auth JWT + Foundation mghp_chuyen_vien | mghp.dotXet.closeOnline | [MghpController.java:30](../../src/main/java/pbl6/ctsv/mghp/configuration/MghpController.java#L30); ConfigurationAccess/RoundService/RoundTimelineService/PolicyService | Trạng thái, đúng đợt/source và ETag/CAS | Tách quyền |
| MGHP | POST /api/ctsv/mghp/dot-xet/{idDotXet}/chot-ho-so-online | Auth JWT + Foundation mghp_chuyen_vien | mghp.dotXet.closeOnline | [MghpController.java:34](../../src/main/java/pbl6/ctsv/mghp/configuration/MghpController.java#L34); ConfigurationAccess/RoundService/RoundTimelineService/PolicyService | Trạng thái, đúng đợt/source và ETag/CAS | Tách quyền |
| MGHP | POST /api/ctsv/mghp/chinh-sach | Auth JWT + Foundation mghp_chuyen_vien | mghp.chinhSach.create | [PolicyCatalogController.java:11](../../src/main/java/pbl6/ctsv/mghp/configuration/PolicyCatalogController.java#L11); PolicyCatalogService | Revision, chưa dùng/đợt hoàn tất, rename/snapshot | Tách quyền |
| MGHP | GET /api/ctsv/mghp/chinh-sach/{policy} | Auth JWT + Foundation mghp_chuyen_vien | mghp.chinhSach.read | [PolicyCatalogController.java:12](../../src/main/java/pbl6/ctsv/mghp/configuration/PolicyCatalogController.java#L12); PolicyCatalogService | Revision, chưa dùng/đợt hoàn tất, rename/snapshot | Tách quyền |
| MGHP | PUT /api/ctsv/mghp/chinh-sach/{policy} | Auth JWT + Foundation mghp_chuyen_vien | mghp.chinhSach.update | [PolicyCatalogController.java:13](../../src/main/java/pbl6/ctsv/mghp/configuration/PolicyCatalogController.java#L13); PolicyCatalogService | Revision, chưa dùng/đợt hoàn tất, rename/snapshot | Tách quyền |
| MGHP | DELETE /api/ctsv/mghp/chinh-sach/{policy} | Auth JWT + Foundation mghp_chuyen_vien | mghp.chinhSach.delete | [PolicyCatalogController.java:14](../../src/main/java/pbl6/ctsv/mghp/configuration/PolicyCatalogController.java#L14); PolicyCatalogService | Revision, chưa dùng/đợt hoàn tất, rename/snapshot | Tách quyền |
| MGHP | POST /api/ctsv/mghp/chinh-sach/{policy}/ngung-su-dung | Auth JWT + Foundation mghp_chuyen_vien | mghp.chinhSach.update | [PolicyCatalogController.java:15](../../src/main/java/pbl6/ctsv/mghp/configuration/PolicyCatalogController.java#L15); PolicyCatalogService | Revision, chưa dùng/đợt hoàn tất, rename/snapshot | Tách quyền |
| MGHP | GET /api/ctsv/mghp/chinh-sach/{policy}/phien-ban/{version} | Auth JWT + Foundation mghp_chuyen_vien | mghp.chinhSach.read | [PolicyCatalogController.java:16](../../src/main/java/pbl6/ctsv/mghp/configuration/PolicyCatalogController.java#L16); PolicyCatalogService | Revision, chưa dùng/đợt hoàn tất, rename/snapshot | Tách quyền |
| MGHP | PUT /api/ctsv/mghp/chinh-sach/{policy}/phien-ban/{version} | Auth JWT + Foundation mghp_chuyen_vien | mghp.chinhSach.update | [PolicyCatalogController.java:17](../../src/main/java/pbl6/ctsv/mghp/configuration/PolicyCatalogController.java#L17); PolicyCatalogService | Revision, chưa dùng/đợt hoàn tất, rename/snapshot | Tách quyền |
| MGHP | DELETE /api/ctsv/mghp/chinh-sach/{policy}/phien-ban/{version} | Auth JWT + Foundation mghp_chuyen_vien | mghp.chinhSach.delete | [PolicyCatalogController.java:18](../../src/main/java/pbl6/ctsv/mghp/configuration/PolicyCatalogController.java#L18); PolicyCatalogService | Revision, chưa dùng/đợt hoàn tất, rename/snapshot | Tách quyền |
| MGHP | POST /api/ctsv/mghp/chinh-sach/{policy}/phien-ban/{version}/ngung-su-dung | Auth JWT + Foundation mghp_chuyen_vien | mghp.chinhSach.update | [PolicyCatalogController.java:19](../../src/main/java/pbl6/ctsv/mghp/configuration/PolicyCatalogController.java#L19); PolicyCatalogService | Revision, chưa dùng/đợt hoàn tất, rename/snapshot | Tách quyền |
| MGHP | GET /api/ctsv/mghp/bao-cao/tong-quan | Foundation CV operations hoặc PP/PHT results | THEO_VIEW | [ReportsController.java:12](../../src/main/java/pbl6/ctsv/mghp/reports/ReportsController.java#L12); ReportsService/ReportsRepository | operations mghp.baoCao.readOperations; results mghp.baoCao.readResults, completed+published | Lộ kết quả |
| MGHP | GET /api/ctsv/mghp/bao-cao/ho-so | Foundation CV operations hoặc PP/PHT results | THEO_VIEW | [ReportsController.java:13](../../src/main/java/pbl6/ctsv/mghp/reports/ReportsController.java#L13); ReportsService/ReportsRepository | operations mghp.baoCao.readOperations; results mghp.baoCao.readResults, completed+published | Lộ kết quả |

### Shared File — nhóm mapping 162

| Module | Method + API hiện tại | Quyền hiện tại | Permission mục tiêu | File/controller + service cần sửa | Điều kiện còn giữ | Rủi ro |
|---|---|---|---|---|---|---|
| Shared File | POST /api/ctsv/tep/minh-chung | JWT + Foundation identity/role + FileReadPolicy | files.minhChung.upload | [FileController.java:34](../../src/main/java/pbl6/ctsv/shared/files/FileController.java#L34); FileService/FileReadPolicy/SigningAccess/ShcnFileReadPolicy | Owner hoặc module object policy; hash/available/PDF | Lộ file nếu chỉ đổi role |
| Shared File | POST /api/ctsv/tep/van-ban | JWT + Foundation identity/role + FileReadPolicy | files.vanBan.upload | [FileController.java:39](../../src/main/java/pbl6/ctsv/shared/files/FileController.java#L39); FileService/FileReadPolicy/SigningAccess/ShcnFileReadPolicy | Owner hoặc module object policy; hash/available/PDF | Lộ file nếu chỉ đổi role |
| Shared File | GET /api/ctsv/tep/{idTep}/noi-dung | JWT + Foundation identity/role + FileReadPolicy | files.tep.read | [FileController.java:44](../../src/main/java/pbl6/ctsv/shared/files/FileController.java#L44); FileService/FileReadPolicy/SigningAccess/ShcnFileReadPolicy | Owner hoặc module object policy; hash/available/PDF; thêm Permission đọc module của đối tượng, không chỉ files.tep.read | Lộ file nếu chỉ đổi role |

### SHCN — nhóm mapping 165

| Module | Method + API hiện tại | Quyền hiện tại | Permission mục tiêu | File/controller + service cần sửa | Điều kiện còn giữ | Rủi ro |
|---|---|---|---|---|---|---|
| SHCN | GET /api/shcn/dot-sinh-hoat | Auth Permission + Foundation global role/thời hạn (SQL JOIN) | shcn.dot.read | [DotController.java:29](../../src/main/java/pbl6/ctsv/shcn/dotsinhhoat/controller/DotController.java#L29); DotService/MauService + JdbcDotReference | Khoa/lớp hợp lệ, trạng thái, version và ETag | Bỏ grant global/thời hạn |
| SHCN | GET /api/shcn/dot-sinh-hoat/{dotId} | Auth Permission + Foundation global role/thời hạn (SQL JOIN) | shcn.dot.read | [DotController.java:32](../../src/main/java/pbl6/ctsv/shcn/dotsinhhoat/controller/DotController.java#L32); DotService/MauService + JdbcDotReference | Khoa/lớp hợp lệ, trạng thái, version và ETag | Bỏ grant global/thời hạn |
| SHCN | GET /api/shcn/dot-sinh-hoat/{dotId}/doi-tuong | Auth Permission + Foundation global role/thời hạn (SQL JOIN) | shcn.dot.read | [DotController.java:35](../../src/main/java/pbl6/ctsv/shcn/dotsinhhoat/controller/DotController.java#L35); DotService/MauService + JdbcDotReference | Khoa/lớp hợp lệ, trạng thái, version và ETag | Bỏ grant global/thời hạn |
| SHCN | POST /api/shcn/dot-sinh-hoat | Auth Permission + Foundation global role/thời hạn (SQL JOIN) | shcn.dot.prepare | [DotController.java:38](../../src/main/java/pbl6/ctsv/shcn/dotsinhhoat/controller/DotController.java#L38); DotService/MauService + JdbcDotReference | Khoa/lớp hợp lệ, trạng thái, version và ETag | Bỏ grant global/thời hạn |
| SHCN | PATCH /api/shcn/dot-sinh-hoat/{dotId} | Auth Permission + Foundation global role/thời hạn (SQL JOIN) | shcn.dot.prepare | [DotController.java:42](../../src/main/java/pbl6/ctsv/shcn/dotsinhhoat/controller/DotController.java#L42); DotService/MauService + JdbcDotReference | Khoa/lớp hợp lệ, trạng thái, version và ETag | Bỏ grant global/thời hạn |
| SHCN | GET /api/shcn/tra-cuu/hoc-ky | Auth Permission + Foundation global role/thời hạn (SQL JOIN) | shcn.reference.read | [DotController.java:45](../../src/main/java/pbl6/ctsv/shcn/dotsinhhoat/controller/DotController.java#L45); DotService/MauService + JdbcDotReference | Khoa/lớp hợp lệ, trạng thái, version và ETag | Bỏ grant global/thời hạn |
| SHCN | GET /api/shcn/tra-cuu/nhom-lop | Auth Permission + Foundation global role/thời hạn (SQL JOIN) | shcn.reference.read | [DotController.java:48](../../src/main/java/pbl6/ctsv/shcn/dotsinhhoat/controller/DotController.java#L48); DotService/MauService + JdbcDotReference | Khoa/lớp hợp lệ, trạng thái, version và ETag | Bỏ grant global/thời hạn |
| SHCN | GET /api/shcn/tra-cuu/lop-theo-ky | Auth Permission + Foundation global role/thời hạn (SQL JOIN) | shcn.reference.read | [DotController.java:51](../../src/main/java/pbl6/ctsv/shcn/dotsinhhoat/controller/DotController.java#L51); DotService/MauService + JdbcDotReference | Khoa/lớp hợp lệ, trạng thái, version và ETag | Bỏ grant global/thời hạn |
| SHCN | GET /api/shcn/tra-cuu/sinh-vien-theo-ky | Auth Permission + Foundation global role/thời hạn (SQL JOIN) | shcn.reference.read | [DotController.java:54](../../src/main/java/pbl6/ctsv/shcn/dotsinhhoat/controller/DotController.java#L54); DotService/MauService + JdbcDotReference | Khoa/lớp hợp lệ, trạng thái, version và ETag | Bỏ grant global/thời hạn |
| SHCN | GET /api/shcn/tra-cuu/cau-truc-mau-bien-ban | Auth Permission + Foundation global role/thời hạn (SQL JOIN) | shcn.dot.read | [MauController.java:17](../../src/main/java/pbl6/ctsv/shcn/dotsinhhoat/controller/MauController.java#L17); DotService/MauService + JdbcDotReference | Khoa/lớp hợp lệ, trạng thái, version và ETag | Bỏ grant global/thời hạn |
| SHCN | GET /api/shcn/dot-sinh-hoat/{dotId}/mau-bien-ban | Auth Permission + Foundation global role/thời hạn (SQL JOIN) | shcn.dot.read | [MauController.java:18](../../src/main/java/pbl6/ctsv/shcn/dotsinhhoat/controller/MauController.java#L18); DotService/MauService + JdbcDotReference | Khoa/lớp hợp lệ, trạng thái, version và ETag | Bỏ grant global/thời hạn |
| SHCN | PUT /api/shcn/dot-sinh-hoat/{dotId}/mau-bien-ban | Auth Permission + Foundation global role/thời hạn (SQL JOIN) | shcn.dot.prepare | [MauController.java:19](../../src/main/java/pbl6/ctsv/shcn/dotsinhhoat/controller/MauController.java#L19); DotService/MauService + JdbcDotReference | Khoa/lớp hợp lệ, trạng thái, version và ETag | Bỏ grant global/thời hạn |
| SHCN | GET /api/shcn/khoa/pham-vi | Auth Permission + Foundation role/scope/time (SQL JOIN) | shcn.phanCongKhoa.read | [PhanCongKhoaController.java:59](../../src/main/java/pbl6/ctsv/shcn/phancongkhoa/controller/PhanCongKhoaController.java#L59); PhanCongKhoaService/PhanCongSigningService + JdbcPhanCongKhoaFoundation | Đề xuất trả các khoa hợp lệ toàn trường theo Permission; không grant scope | Mở rộng khoa |
| SHCN | GET /api/shcn/khoa/chuong-trinh | Auth Permission + Foundation role/scope/time (SQL JOIN) | shcn.phanCongKhoa.read | [PhanCongKhoaController.java:62](../../src/main/java/pbl6/ctsv/shcn/phancongkhoa/controller/PhanCongKhoaController.java#L62); PhanCongKhoaService/PhanCongSigningService + JdbcPhanCongKhoaFoundation | Khoa/lớp hợp lệ, trạng thái, version và ETag | Mở rộng khoa |
| SHCN | GET /api/shcn/khoa/lop | Auth Permission + Foundation role/scope/time (SQL JOIN) | shcn.phanCongKhoa.read | [PhanCongKhoaController.java:65](../../src/main/java/pbl6/ctsv/shcn/phancongkhoa/controller/PhanCongKhoaController.java#L65); PhanCongKhoaService/PhanCongSigningService + JdbcPhanCongKhoaFoundation | Khoa/lớp hợp lệ, trạng thái, version và ETag | Mở rộng khoa |
| SHCN | GET /api/shcn/khoa/giang-vien | Auth Permission + Foundation role/scope/time (SQL JOIN) | shcn.phanCongKhoa.read | [PhanCongKhoaController.java:68](../../src/main/java/pbl6/ctsv/shcn/phancongkhoa/controller/PhanCongKhoaController.java#L68); PhanCongKhoaService/PhanCongSigningService + JdbcPhanCongKhoaFoundation | Khoa/lớp hợp lệ, trạng thái, version và ETag | Mở rộng khoa |
| SHCN | GET /api/shcn/khoa/phan-cong | Auth Permission + Foundation role/scope/time (SQL JOIN) | shcn.phanCongKhoa.read | [PhanCongKhoaController.java:71](../../src/main/java/pbl6/ctsv/shcn/phancongkhoa/controller/PhanCongKhoaController.java#L71); PhanCongKhoaService/PhanCongSigningService + JdbcPhanCongKhoaFoundation | Khoa/lớp hợp lệ, trạng thái, version và ETag | Mở rộng khoa |
| SHCN | POST /api/shcn/khoa/phan-cong | Auth Permission + Foundation role/scope/time (SQL JOIN) | shcn.phanCongKhoa.prepare | [PhanCongKhoaController.java:74](../../src/main/java/pbl6/ctsv/shcn/phancongkhoa/controller/PhanCongKhoaController.java#L74); PhanCongKhoaService/PhanCongSigningService + JdbcPhanCongKhoaFoundation | Khoa/lớp hợp lệ, trạng thái, version và ETag | Mở rộng khoa |
| SHCN | GET /api/shcn/khoa/phan-cong/{danhSachId} | Auth Permission + Foundation role/scope/time (SQL JOIN) | shcn.phanCongKhoa.read | [PhanCongKhoaController.java:78](../../src/main/java/pbl6/ctsv/shcn/phancongkhoa/controller/PhanCongKhoaController.java#L78); PhanCongKhoaService/PhanCongSigningService + JdbcPhanCongKhoaFoundation | Khoa/lớp hợp lệ, trạng thái, version và ETag | Mở rộng khoa |
| SHCN | DELETE /api/shcn/khoa/phan-cong/{danhSachId} | Auth Permission + Foundation role/scope/time (SQL JOIN) | shcn.phanCongKhoa.prepare | [PhanCongKhoaController.java:81](../../src/main/java/pbl6/ctsv/shcn/phancongkhoa/controller/PhanCongKhoaController.java#L81); PhanCongKhoaService/PhanCongSigningService + JdbcPhanCongKhoaFoundation | Khoa/lớp hợp lệ, trạng thái, version và ETag | Mở rộng khoa |
| SHCN | PUT /api/shcn/khoa/phan-cong/{danhSachId} | Auth Permission + Foundation role/scope/time (SQL JOIN) | shcn.phanCongKhoa.prepare | [PhanCongKhoaController.java:85](../../src/main/java/pbl6/ctsv/shcn/phancongkhoa/controller/PhanCongKhoaController.java#L85); PhanCongKhoaService/PhanCongSigningService + JdbcPhanCongKhoaFoundation | Khoa/lớp hợp lệ, trạng thái, version và ETag | Mở rộng khoa |
| SHCN | POST /api/shcn/khoa/phan-cong/{danhSachId}/xuat-pdf | Auth Permission + Foundation role/scope/time (SQL JOIN) | shcn.phanCongKhoa.sign | [PhanCongKhoaController.java:91](../../src/main/java/pbl6/ctsv/shcn/phancongkhoa/controller/PhanCongKhoaController.java#L91); PhanCongKhoaService/PhanCongSigningService + JdbcPhanCongKhoaFoundation | Khoa/lớp hợp lệ, trạng thái, version và ETag | Mở rộng khoa |
| SHCN | GET /api/shcn/khoa/phan-cong/{danhSachId}/ho-so-ky | Auth Permission + Foundation role/scope/time (SQL JOIN) | shcn.phanCongKhoa.read | [PhanCongKhoaController.java:98](../../src/main/java/pbl6/ctsv/shcn/phancongkhoa/controller/PhanCongKhoaController.java#L98); PhanCongKhoaService/PhanCongSigningService + JdbcPhanCongKhoaFoundation | Khoa/lớp hợp lệ, trạng thái, version và ETag | Mở rộng khoa |
| SHCN | PUT /api/shcn/khoa/phan-cong/{danhSachId}/noi-dung-pdf | Auth Permission + Foundation role/scope/time (SQL JOIN) | shcn.phanCongKhoa.sign | [PhanCongKhoaController.java:104](../../src/main/java/pbl6/ctsv/shcn/phancongkhoa/controller/PhanCongKhoaController.java#L104); PhanCongKhoaService/PhanCongSigningService + JdbcPhanCongKhoaFoundation | Khoa/lớp hợp lệ, trạng thái, version và ETag | Mở rộng khoa |
| SHCN | POST /api/shcn/khoa/phan-cong/{danhSachId}/ky-so | Auth Permission + Foundation role/scope/time (SQL JOIN) | shcn.phanCongKhoa.sign | [PhanCongKhoaController.java:110](../../src/main/java/pbl6/ctsv/shcn/phancongkhoa/controller/PhanCongKhoaController.java#L110); PhanCongKhoaService/PhanCongSigningService + JdbcPhanCongKhoaFoundation | Khoa/lớp hợp lệ, trạng thái, version và ETag; đúng signer/consent, không ký lại unknown | Mở rộng khoa; CA |
| SHCN | POST /api/shcn/khoa/phan-cong/{danhSachId}/ky-so/doi-soat | Auth Permission + Foundation role/scope/time (SQL JOIN) | shcn.phanCongKhoa.sign | [PhanCongKhoaController.java:116](../../src/main/java/pbl6/ctsv/shcn/phancongkhoa/controller/PhanCongKhoaController.java#L116); PhanCongKhoaService/PhanCongSigningService + JdbcPhanCongKhoaFoundation | Khoa/lớp hợp lệ, trạng thái, version và ETag; đúng signer/consent, không ký lại unknown | Mở rộng khoa; CA |
| SHCN | POST /api/shcn/khoa/phan-cong/{danhSachId}/gui-chuyen-vien | Auth Permission + Foundation role/scope/time (SQL JOIN) | shcn.phanCongKhoa.submit | [PhanCongKhoaController.java:122](../../src/main/java/pbl6/ctsv/shcn/phancongkhoa/controller/PhanCongKhoaController.java#L122); PhanCongKhoaService/PhanCongSigningService + JdbcPhanCongKhoaFoundation | Khoa/lớp hợp lệ, trạng thái, version và ETag | Mở rộng khoa |
| SHCN | POST /api/shcn/khoa/phan-cong/{danhSachId}/huy-de-sua | Auth Permission + Foundation role/scope/time (SQL JOIN) | shcn.phanCongKhoa.sign | [PhanCongKhoaController.java:128](../../src/main/java/pbl6/ctsv/shcn/phancongkhoa/controller/PhanCongKhoaController.java#L128); PhanCongKhoaService/PhanCongSigningService + JdbcPhanCongKhoaFoundation | Khoa/lớp hợp lệ, trạng thái, version và ETag | Mở rộng khoa |

### 6.1. API không có trong source snapshot

- **DRL:** không có controller HTTP được tìm thấy trong package drl; có entity/repository/reference/config: [DrlConfiguration.java:1](../../src/main/java/pbl6/ctsv/drl/config/DrlConfiguration.java#L1) và [DrlRepository.java:1](../../src/main/java/pbl6/ctsv/drl/repository/DrlRepository.java#L1). Không bịa endpoint/permission đã triển khai từ tên bảng V17/V26. Giai đoạn DRL của refactor kiểm persistence/compile và consumer mới nếu xuất hiện trước code.
- **Callback:** không tìm thấy mapping HTTP callback CA/Kế toán trong 25 controller. Contract kế hoạch không đồng nghĩa source hiện có. Không tạo callback hoặc đổi webhook sang JWT user trong refactor; nếu bổ sung sau, dùng xác thực service/signature riêng và xử lý idempotency theo provider.
- **SIS/CA/Kế toán outbound:** RestClient/adapter/worker là caller đi ra, không phải endpoint được người dùng gọi. Giữ credential kỹ thuật; Auth Permission kiểm người phát lệnh trước khi gọi. Không cấp service key cho Admin qua ma trận.
- **Sync engine/CLI/scheduler:** không ép command nội bộ thành endpoint user. Kiểm danh tính hệ thống, cấu hình và audit theo runbook; không tự tạo API retry/sync mới.
- Mapping retired giữ 410 và không tạo Permission làm sống lại tính năng. API cũ được thay ở Admin/Foundation cần cập nhật contract/deprecation sau khi owner duyệt, chưa sửa contract hôm nay.


## 7. Public interface Auth và authorization flow

### 7.1. Boundary đề xuất — DRAFT, không phải API đang có

Giữ AuthAccess.verifyAccessToken và session/security state hiện có. Thêm public AuthAuthorization (đặt trong package auth theo cấu trúc hiện hành, không Shared và không Foundation):

```java
interface AuthAuthorization {
    AuthorizationDecision requirePermission(AuthAccess.Principal principal, String permissionCode);
    AuthorizationDecision requireAnyPermission(AuthAccess.Principal principal, Set<String> allowedCodes);
    EffectivePermissions effectivePermissions(AuthAccess.Principal principal);
    AuthorizationDecision requireAcceptedWorkPermission(UUID accountId, String permissionCode);
}
```

AuthorizationDecision/EffectivePermissions là DTO immutable đề xuất: accountId, Permission đã kiểm/tập Permission, checkedAt; contributingRoleIds chỉ phục vụ giải thích/audit, không giao entity/repository cho consumer. Không nhận accountId người khác từ body để thay principal. Phương thức accepted-work chỉ dùng worker sau consent bền vững, không cho controller dùng để bỏ JWT/session check.

**Vì sao không bắt module JOIN Auth:** module truyền mã constant, Auth sở hữu query/effective state và failure 401/403/503. IdentityResolver công khai tại Foundation chỉ map principal→local user/student, không nhận roleCode/capability, không gọi grant bảng cũ, không biến profile status thành Permission.

Các method authorize/identify/role của Foundation hiện nay không đổi chữ ký rồi giữ logic cũ. Consumer chuyển sang AuthAuthorization + identity resolver mới; FoundationRoleAccess được retire sau chuyển hết consumer. Thời gian tương thích có thể giữ adapter **forward vào Auth** nếu mọi lời gọi đã được chuyển sang mã Permission chính xác; không dùng nó để dịch roleCode tùy ý rồi lén giữ Foundation.

```mermaid
sequenceDiagram
    participant U as Browser
    participant C as Controller module
    participant A as Public AuthAuthorization
    participant DB as SQL RBAC
    participant I as Foundation Identity only
    participant S as Domain Service
    U->>C: JWT + dữ liệu thao tác
    C->>A: requirePermission(principal, constant)
    A->>DB: account active/version + UNION active Role/Permission
    DB-->>A: snapshot quyền hiện hành
    A-->>C: allow hoặc 401/403/503
    C->>I: resolve identity khi nghiệp vụ cần
    I-->>C: userId/studentId, không grant
    C->>S: kiểm object/assignment/state/CAS
    S-->>U: kết quả và ETag
```

Module không dùng AuthorizationDecision đã lưu lâu làm quyền cho request sau. Với method nội bộ public phục vụ user, service boundary cũng phải kiểm Permission, không chỉ controller; tránh gọi qua service bỏ được guard. Với method private thuần domain đã nhận actor được kiểm, giữ invariant không gọi Auth lặp từng dòng.

### 7.2. Read/own/all và các endpoint đa ngữ cảnh

- **ho-so list/detail:** nếu có readAll và yêu cầu staff thì trả whitelist staff; nếu chỉ readOwn bắt student identity và WHERE owner từ server. Trường hợp có cả hai không suy staff từ studentId==null như source cũ: có chế độ/ngữ cảnh rõ, default riêng tư cho trang Hồ sơ của tôi; staff stage filter cần readAll. Có readOwn không được mở staff details chỉ vì tự đặt query.
- **dot-xet read:** readPublic chỉ trạng thái hiện đang được cho SV xem và whitelist public; readAll mới có config nội bộ/draft. Không có Permission nào chỉ từ student flag.
- **scope=rounds:** readAll OR readPublic với projection tương ứng; các thao tác tiếp nhận/đối chiếu cần round selector thì Role mẫu cấp readAll cùng quyền công việc.
- **scope=reports:** readOperations cho tập vận hành; chỉ readResults thì buộc completed+published. Không dùng PP/PHT code.
- **scope=signing:** taiLieuKy.readAll cho điều phối; readOwn chỉ các tài liệu assigned/related hợp lệ của account; không query role trong buoc_ky để grant chức năng. Buoc_ky role/name vẫn là snapshot mô tả bước, không Auth role.
- **bao-cao view:** operations kiểm readOperations; results kiểm readResults. Không có readResults thì operations không mặc nhiên mở results; seed role CV cấp cả hai khi cần.
- **File read:** files.tep.read AND quyền module liên quan + object policy. Own unbound upload chỉ owner; evidence/template dùng quyền hồ sơ cá nhân hoặc staff readAll tương ứng; tài liệu ký dùng readOwn+assignment hoặc readAll. SHCN PDF nhận bởi chuyên viên cần readReceived và trạng thái đã gửi/thay thế; người có reference.read không được mặc nhiên đọc PDF ký. Auth Admin không bypass.
- API self/menu/nhom-chuc-nang là projection của chính user đã xác thực và account active; không phải màn mở nghiệp vụ. Giữ endpoint cũ nếu cần adapter đọc cùng Auth Permission snapshot, trả nhãn boolean compatibility từ các Permission cụ thể, không query Foundation grants.

### 7.3. Ký số: bỏ role check mà vẫn đúng người/đúng bước

Hiện SigningAccess.role nối mghp_ + stepRole và Service.guard kiểm đúng user; [SigningAccess.java:16](../../src/main/java/pbl6/ctsv/mghp/application/SigningAccess.java#L16), [SigningService.java:54](../../src/main/java/pbl6/ctsv/mghp/application/SigningService.java#L54). Mục tiêu chọn Permission **từ loại văn bản và thứ tự bước lưu ở server**:

| Văn bản/bước | Permission | Điều kiện nghiệp vụ giữ |
|---|---|---|
| BB bước1 | mghp.bienBan.signFirst | Đúng user assignment bước1, consent/PDF/geometry/ETag |
| BB bước2 | mghp.bienBan.signFinal | BB bước1 đã lưu output CTSV; đúng user bước2 |
| QĐ bước1 | mghp.quyetDinh.signFirst | BB ký đủ; ACK xem đúng phiên bản; user bước1 |
| QĐ bước2 | mghp.quyetDinh.signFinal | QĐ bước1 có output bền; đúng user bước2 |

Không check tên Role Auth CV/PP/PHT. Một Role khác được cấp signFinal **vẫn phải được giao đúng bước**, không tự ký tài liệu bất kỳ. Ngược lại, được giao bước nhưng Permission vừa bị thu hồi phải bị chặn.

Kế hoạch người ký đang deployment-owned tại [SigningOptions.java:15](../../src/main/java/pbl6/ctsv/mghp/application/SigningOptions.java#L15). Giữ mapping user/email/chứng thư, kiểm người được chọn có Permission cần thiết qua Auth public account eligibility (nội bộ, không mượn token của họ). Đề xuất thêm method public đọc eligibility của account cho điều phối nội bộ, được gọi sau quyền prepare; không expose endpoint giả mạo principal. Không dùng maPhanHe/donVi/time grant cũ.

ACK QĐ đầu tiên dựa loại văn bản/order nghiệp vụ, không dựa Role membership. Những căn cứ gửi ký có effective/expires trong SigningAuthorizations là **bằng chứng pháp lý của đúng bước ký**, khác hieu_luc_* của Foundation grant; giữ chúng nếu vẫn thuộc signing contract, không chuyển thành quyền chức năng thứ hai. Nguồn [SigningAuthorizations.java:17](../../src/main/java/pbl6/ctsv/mghp/application/SigningAuthorizations.java#L17).

Giữ quyết định không Từ chối ký, không user_signature_id/pin/trust gate, không thêm thu hồi tài liệu chờ ký. Refactor quyền không tự mở P12/P13 hoặc thay quy trình BB CV→PHT / QĐ PP→PHT.

### 7.4. Hiệu lực thu hồi, request đang chạy và worker

**Đề xuất policy nhất quán:**
1. Mọi API user cần quyền chức năng đọc live account/Permission tại Auth, kể cả GET. Không cache authorization cross-request; không lấy JWT roles/functions hay localStorage làm authority.
2. Request bắt đầu **sau khi transaction revoke commit** phải bị từ chối ở lần kiểm kế tiếp. Query vào primary SQL hiện có; DB lỗi →503/fail-closed, không dùng cache allow cũ.
3. Request đã được kiểm trước commit revoke là in-flight: có thể hoàn tất TX SQL hiện tại; không hứa “hủy tức thì” toàn bộ thao tác đã chạy. Những chỗ đã có hai giai đoạn/preflight/CAS kiểm lại Permission khi đi vào command cuối.
4. Worker trước **mỗi POST ký/renew có side effect mới** kiểm account active + Permission hiện hành, độc lập logout/tokenVersion cũ theo accepted-work semantics. Revoke trước dispatch chặn thao tác mới; không tự chọn signer khác hoặc ký lại.
5. Nếu CA **đã ký**, revoke sau đó không được làm mất PDF/receipt: tiếp tục tải/lưu/ghi nhận đúng kết quả đã nhận dưới hệ thống, audit original actor; không tạo một lệnh ký mới. Thu hồi quyền không rollback chữ ký đã thực hiện.
6. Quyền grant/revoke không làm logout mặc định: không bump PhienBanToken hoặc revoke refresh chỉ vì RBAC. Vẫn bump khi khóa/reset/logout như hiện có. Session bị logout không hủy consent đã commit, nhưng account lock hoặc mất Permission chặn side effect mới.
7. Web hết quyền hiển thị 403 và đọc lại self quyền/menu; không tự submit lại lệnh ghi. 401 khóa/phiên thì xử lý Auth; tránh bắt user đăng nhập lại chỉ vì mất một chức năng.

AuthService hiện mở REQUIRES_NEW ([AuthService.java:28](../../src/main/java/pbl6/ctsv/auth/AuthService.java#L28)). Không gọi live Auth khi module đang giữ khóa rồi Auth lại đợi khóa cùng account theo thứ tự ngược. Đặt authorization check ngoài/đầu transaction domain; callback/network ngoài TX. Không kéo dài SQL lock qua CA/Cloudinary. Strict “revoke hủy mọi TX đang chạy” là yêu cầu mạnh hơn, cần owner chọn ở §12; chưa thiết kế cơ chế fencing toàn hệ thống vì mục tiêu hiện chỉ request tiếp theo.

## 8. API quản lý RBAC — đề xuất contract, chưa áp dụng

### 8.1. Giữ/tái sử dụng và thay đổi có chủ đích

- Giữ login/refresh/logout/self, Account CRUD/status/reset, AuthAccess và AuthDirectoryAccess ở mức phù hợp. Giữ API service security-state/caller policy.
- GET /api/xac-thuc/phan-quyen giữ wire cũ để đọc tương thích; không dùng nó tải toàn bộ user×permission cho UI lớn.
- PUT/DELETE account/{id}/vai-tro/{roleId} hiện có có thể tái sử dụng service mutation mới và ETag hiện hành để không phá caller một lần. **Đổi quyền quản trị từ auth.accounts.manage sang auth.rbac.manage**; Role mẫu quản trị được seed tường minh cả hai. Không còn bump token khi chỉ đổi role.
- Endpoint vai-tro-mghp Foundation và màn riêng retire sau chuyển UI. Không redirect ngầm ID Foundation sang Role Auth; trả410 sau xác thực/quyền phù hợp trong cửa sổ deprecation.
- DTO/menu compatibility chỉ là projection của Auth mới; không là evaluator cũ.

### 8.2. Danh sách API mới đề xuất

Tất cả dưới prefix **/api/xac-thuc/rbac**, JWT user + current active/session. Read cần auth.rbac.read; write cần auth.rbac.manage. Không tự thêm implicit manage→read, Role mẫu cấp cả hai.

| Method + đường dẫn đề xuất | Mục đích/response chính | Quyền/ETag |
|---|---|---|
| GET /vai-tro?q=&active=&page=&size= | Page RoleSummary(id,code,name,active,memberCount,activeMemberCount,permissionCount,etag) | read |
| POST /vai-tro | Tạo role rỗng: code/name/description; không clone quyền âm thầm | manage;201, Location/ETag |
| GET /vai-tro/{roleId} | Role detail + ETag | read |
| PATCH /vai-tro/{roleId} | Đổi name/description/active; code immutable | manage + If-Match |
| GET /quyen?module=&q=&active=&page=&size= | Catalogue Permission + mô tả tác động, developer-managed code | read |
| PUT /quyen/{permissionId}/trang-thai | Bật/tắt Permission hiện hữu, reason | manage + If-Match; chờ duyệt chính sách §12 |
| GET /ma-tran-tai-khoan-vai-tro?q=&active=&page=&size=&roleQ=&rolePage= | User rows + role columns page, cell assigned/effective/inactive reason | read; có row ETag |
| GET /tai-khoan/{accountId}/vai-tro | Toàn bộ role của một account, gồm inactive có nhãn | read; ETag quan hệ |
| PATCH /tai-khoan/{accountId}/vai-tro | Apply delta cấp/thu hồi của **một account** | manage + If-Match row |
| GET /ma-tran-vai-tro-quyen?roleQ=&rolePage=&module=&q=&permissionPage= | Role rows + Permission columns theo module; cell assigned/effective | read; row ETag |
| GET /vai-tro/{roleId}/quyen | Quyền đang gán một role, có filter/paging khi nhiều | read; row ETag |
| PATCH /vai-tro/{roleId}/quyen | Apply delta cạnh của **một role** | manage + If-Match role |
| GET /tai-khoan/{accountId}/quyen-hieu-luc?module=&q=&page=&size= | Permission hợp DISTINCT, contributingRoleIds/labels, inactive account reason | read; current checkedAt |
| GET /lich-su?accountId=&roleId=&permissionId=&from=&to=&page=&size= | Audit whitelist, actor/time/diff/reason/correlation | read |

Page0-based, size1–100 mặc định20; role/permission columns giới hạn mặc định12, tối đa20 để không dựng bảng vô hạn. q≤128, code≤128, name≤512, description/reason≤4000; ID giữ UUID account/bigint string role/Permission. Duplicate query/body unknown field/duplicate JSON bị400. Không trả hash/mật khẩu/token/email riêng hoặc toàn bộ hồ sơ SV trong matrix.

DTO ví dụ, field đặt tên **DRAFT**:

```json
{
  "changes": [
    {"roleId": "12", "assigned": true, "expectedRoleEtag": "opaque-role-snapshot-from-detail"},
    {"roleId": "18", "assigned": false}
  ],
  "reason": "Điều chỉnh công việc"
}
```

Role–Permission dùng cùng envelope nhưng permissionId thay roleId; không có expectedRoleEtag của cạnh User–Role. Không nhận TaiKhoanID khác để override path. Một patch tối đa100 cạnh unique, không replace toàn bộ role/permission chỉ vì UI đang lọc một trang. Cạnh bỏ qua trong body giữ nguyên.

Response200: row hiện hành, ETag mới, changedCount, authzChanged, warnings cần thiết. No-op trả200 không nhân bản edge/audit thay đổi giả. Mỗi mutation có MaTuongQuan, audit từng cạnh hoặc diff JSON đầy đủ cùng một TX. Retry sau mất response: GET lại row trước; nếu đã đúng thì không ghi lại, còn khác dùng ETag mới và xác nhận phù hợp.

### 8.3. CAS và quản trị cuối cùng

- User–Role ETag dùng TaiKhoan.PhienBanPhanQuyen; transaction đổi cạnh increment revision, làm thay rowversion account nhưng không đổi PhienBanToken.
- Khi **cấp mới** Role cho User, gửi thêm expectedRoleEtag từ snapshot Role đã xem. Snapshot này gồm version Role/các cạnh và active/version của Permission liên quan, không chỉ tên Role. Nếu Admin khác vừa tăng quyền Role hoặc bật Permission trong đó sau lúc xác nhận, trả412 yêu cầu xem lại tác động; chỉ CAS account không phát hiện được thay đổi chéo này. Thu hồi Role không đòi snapshot quyền của Role vì mục đích là gỡ chính cạnh ấy. Không thêm bảng scope hoặc cơ chế grant thứ hai để xử lý việc này.
- Role–Permission ETag dùng rowversion VaiTro; mọi edge mutation chạm parent VaiTro trong cùng TX. Permission active ETag dùng ChucNang.rowversion.
- Matrix hiển thị nhiều row nhưng Lưu theo từng row. Không hứa snapshot toàn bảng vẫn đúng sau thời gian người dùng ngồi sửa.
- Missing If-Match→428 PRECONDITION_REQUIRED, stale→412 VERSION_CONFLICT; transaction rollback toàn bộ row patch. Dữ liệu người dùng đang tick giữ lại, đọc mới để so khác biệt; không auto ghi đè.
- PK kép và FK NO ACTION giữ; inactive Role/Permission không được cấp mới. Các cạnh đã có vẫn thấy và thu hồi được, không trở thành quyền hiệu lực.
- Tất cả mutation liên quan RBAC **và account active** lấy một SQL transaction app lock ngắn, ví dụ ctsv.auth.rbac.write, rồi row lock theo thứ tự ổn định. Cùng guard cho thay role active, permission active, cạnh, khóa account. Không chỉ một check count ngoài TX.
- Predicate quản trị còn lại sau thay đổi: ít nhất một **TaiKhoan active có hợp Permission chứa auth.accounts.manage + auth.rbac.read + auth.rbac.manage + ctsv.access**. Tính từ edges/active thật, không hardcode Role AUTH_ADMIN. Bao gồm ctsv.access để không còn Admin API nhưng mất đường dùng UI CTSV; không đòi Foundation role/profile để vào quản trị Auth. Seed/preflight kiểm đường truy cập thực tế.
- Nếu thay đổi làm mất người quản trị cuối:409 LAST_ADMIN_REQUIRED, không commit cạnh/status/audit thành công. Áp dụng cả xóa cạnh Role–Permission, role inactive, Permission inactive, account lock, không chỉ “tự thu hồi role”.
- Hai Admin/2 tab: khóa tuần tự + ETag tránh lost update và tránh cả hai cùng thấy “còn một Admin khác” rồi khóa hết.
- Không có nút bỏ qua guard. Break-glass nếu thật sự bị mất quyền ngoài app cần runbook riêng/offline có kiểm soát, không thêm admin backdoor hoặc role bypass.

Lỗi đề xuất khác: 400 VALIDATION_ERROR;401 UNAUTHENTICATED/TOKEN_REVOKED giữ;403 FORBIDDEN;404 NOT_FOUND (target/role/permission không tồn tại trong API quản trị);409 ROLE_UNAVAILABLE/ROLE_CODE_CONFLICT/PERMISSION_UNAVAILABLE;503 DEPENDENCY_UNAVAILABLE. Các mã mới phải được đóng contract sau duyệt. Kết quả tác nghiệp vẫn giữ lỗi nghiệp vụ hiện có, không đổi mọi lỗi thành403.

## 9. UX/UI Admin — theo công việc thực tế

### 9.1. Điều hướng

Trong AppShell/nhóm Quản trị hiện có: Quản trị tài khoản (giữ), **Phân quyền hệ thống** (mới/thay hai entry rời). Trang phân quyền có 5 mục: Tài khoản–Vai trò, Vai trò–Quyền, Danh mục vai trò, Danh mục quyền, Lịch sử. “Quyền hiệu lực của tài khoản” mở từ row account/drawer, không bắt nhớ ID.

User có read mà không manage: xem bảng/drawer, không thấy checkbox ghi/Lưu/Tạo/Bật-tắt. Role/Permission inactive vẫn có badge, không tô cùng trạng thái assigned. Không tạo thêm Navbar/router/library mới.

### 9.2. Ma trận Tài khoản–Vai trò

- Toolbar: tìm tài khoản (username/tên đã xác minh), active/khóa, lọc Role; role-column search/paging riêng.
- Cột trái cố định: tài khoản, trạng thái. Hàng=user, cột=role. Checkbox phản ánh **assigned**; role inactive có nhãn “Đã cấp — hiện không hiệu lực”.
- Nút mỗi row: **Xem tất cả vai trò**, **Quyền hiệu lực**, **Lịch sử**. Khi tick khác dữ liệu mới hiện **Lưu thay đổi** / **Bỏ thay đổi** cho row đó.
- Lưu → dialog nêu account, role cấp/thu, quyền thêm/mất nếu tính được từ catalogue đang xem, cảnh báo account khóa/role inactive; **Quay lại / Xác nhận lưu**. Backend vẫn quyết định từ current DB, không tin preview UI.
- Thành công cập nhật checkbox, row ETag, thông báo ngắn; không reload trang. Chuyển trang/thoát khi dirty cần xác nhận bỏ thay đổi.
- 412: giữ lựa chọn, hiện ai/thời điểm cập nhật từ audit được phép, so cũ/mới rồi user quyết định; không force-save.

### 9.3. Ma trận Vai trò–Permission

- Hàng=role; module tabs/filter, tìm Permission, active filter. Columns=permission trong module đang chọn; header tên dễ hiểu, tooltip code + mô tả tác động.
- Badge số tài khoản đang mang role và đang active. Checkboxes phân biệt assigned/effective; Permission inactive vẫn có thể đang gán nhưng không hiệu lực.
- **Lưu thay đổi / Bỏ thay đổi / Xem quyền role / Lịch sử** theo row. Không “tick cả hệ thống” hoặc auto grant future permissions.
- Dialog cho role cho biết thêm/thu những quyền nào, bao nhiêu tài khoản bị ảnh hưởng, tác động rộng SHCN/toàn khoa khi quyền thuộc nhóm đó; xác nhận trước ghi.
- Dùng cùng patch/ETag/rollback/412 như bảng1. Bộ lọc không làm thu hồi những checkbox bị ẩn.

### 9.4. Hai danh mục và quyền hiệu lực

| Màn | Thông tin | Nút |
|---|---|---|
| Role | Code/tên/mô tả/active/số user/số quyền | Tạo role, Sửa, Vô hiệu hóa/Kích hoạt, Cấu hình quyền, Lịch sử |
| Permission | Module, code, tên, mô tả, API liên quan, active | Xem API/tác động, Bật-tắt nếu owner duyệt; **không Tạo Permission tùy ý** |
| Quyền hiệu lực account | Active, hợp Permission theo module, role nào góp quyền; roleinactive không góp; identity/profile là trạng thái dữ liệu riêng | Đọc lại, tới Role nguồn, Lịch sử. Không checkbox cấp trực tiếp Permission cho user |
| Lịch sử | Actor, target, thao tác, trước/sau, reason, UTC hiển thị giờ VN, correlation | Lọc, xem chi tiết readonly; không nút sửa/xóa audit |

Mobile: giữ tìm/lọc, chọn một role/module để xem các cell theo nhóm trong cùng trang; không thu nhỏ cả ma trận 94 cột. Giữ read-only/keyboard/focus, checkbox có accessible name “Cấp [role/quyền] cho [user/role]”. Loading/empty/403/412/503 riêng, không biến lỗi thành mọi ô bỏ chọn.

### 9.5. Frontend phải chuyển gì

Nguồn [modules.mjs:35](../../frontend/src/app/navigation/modules.mjs#L35), [App.tsx:109](../../frontend/src/app/App.tsx#L109), [AuthAdminPage.tsx:72](../../frontend/src/features/auth/pages/AuthAdminPage.tsx#L72):

- Auth/self functions từ một nguồn; navigationItems.allow đổi các boolean role thành Permission chính xác/ANY như §6–7. Backend vẫn là enforcement.
- Foundation menu và Học bổng groups/SHCN capabilities chỉ dùng làm compatibility projection từ Auth trong giai đoạn chuyển, hoặc bỏ consumer sau đổi App. Identity.student là dữ liệu để lựa chọn màn “của tôi”, không làm grant.
- Role permission read không đồng nghĩa từng nút write: frontend dùng Permission + action availability từ domain để hiện thao tác. Ví dụ có readAll mà không confirm không có nút chốt; state khóa vẫn giải thích lý do.
- Đọc self sau lưu RBAC, khi tab focus hoặc gặp403; không cần polling engine/WebSocket. Khi quản trị user khác, user đó có thể còn thấy menu cũ tạm thời, nhưng request sau vẫn bị backend từ chối ngay.
- Direct URL kiểm Permission cùng map; không chỉ ẩn menu. Không lưu password/JWT ra file/browser storage để làm E2E.
- Auth Admin không có Foundation profile vẫn phải vào được quản trị Auth với Permission hợp lệ; không để lỗi Foundation/menu chặn toàn App/Auth Admin. Module nghiệp vụ cần local identity thì báo thiếu liên kết rõ ràng.
- Tận dụng AuthAdminPage, DirectoryPicker, shared Table/Dialog/Button/tokens và AuthClient; không biến các module UI khác thành bản sao Admin.

**Prototype tương lai:** trước code FE thật, tạo prototype riêng gồm đủ hai matrix, catalogue/drawer, confirm cấp/thu, inactive/empty/loading/403/412/last-admin/error, mobile và đường đi quay lại. Owner duyệt prototype rồi mới tích hợp; lượt thiết kế này chưa tạo prototype hoặc sửa React.


## 10. Kế hoạch migration/refactor theo thứ tự

Đây là kế hoạch để owner duyệt, mọi dòng dưới **NOT IMPLEMENTED / TEST NOT RUN**. Không đặt Task ID Pxx mới hoặc sửa Master Backlog lúc này. Các mã GĐ1–8 chỉ là bước trong tài liệu.

### 10.1. Các giai đoạn và điều kiện hoàn thành

| Giai đoạn | File/module cần sửa/tạo khi được duyệt | Migration/API | Dependency | Test và exit criteria | Tác động/rủi ro |
|---|---|---|---|---|---|
| GĐ1 — schema/catalogue | AuthRepository/AuthAdministration/AuthViews; Entity inventory; seed manifest mới | Migration additive A: metadata/CAS/audit; B: Permission catalogue/Role mẫu. Đặt version sau khi đọc history lúc thực thi, không sửa V1–V40 | Owner duyệt design/phạm vi quyền rộng | DB riêng upgrade từ schema hiện có, PK/FK/rowversion/audit, Flyway validate + JPA validate; chưa xóa bảng Foundation | Chung datasource; account/link/audit phải nguyên vẹn; không seed quyền vào tài khoản tùy tiện |
| GĐ2 — Auth authorization public | AuthAccess/AuthService/AuthRepository giữ; tạo AuthAuthorization + implementation/DTO/Permission constants ở auth; identity resolver chỉ identity | Interface nội bộ + self effective; không HTTP vòng trong cùng monolith | GĐ1 | UNION/active/revoke fresh; failure fail-closed; identity không grant/deny Permission; JWT/refresh/CSRF regression | Auth REQUIRES_NEW/lock order; không khiến logout phá accepted work |
| GĐ3 — API hai matrix | AuthController hoặc RbacController mới, RbacService/DTO/validators mới; AuthAdministration mutation chung | API §8, update account-role semantics/permission, last-admin guard cùng TX | GĐ1–2 | SQL/HTTP 401/403/412/428, hai Admin, last-admin mọi đường, audit rollback; API page bounded | Permission manage mạnh có thể cấp mọi chức năng, phải được cấp có chủ đích |
| GĐ4 — prototype Admin | Prototype riêng trong docs/shared/prototypes/rbac hoặc vị trí duyệt; không React chính | Không API production mới từ prototype | Design/API wire đủ, GĐ3 có thể kiểm độc lập | Đủ hai matrix/role/permission/effective/history/confirm/error/mobile, ảnh từng đường đi; owner duyệt trước tích hợp | Không dùng mock prototype để báo API thật PASS |
| GĐ5 — chuyển backend từng module | Các file trong §6 và bảng §10.2; File policies, workers, eligibility, Role FK audit | Chuyển về public Auth, không FK scope mới; deprecate Foundation role API | GĐ2–3; Q1 scope phải được duyệt trước SHCN | Một module qua auth matrix nhận/thu quyền thực sự, Role tên tùy ý; ownership/status/CAS giữ; không direct role/Auth JOIN | Tất cả module trong scope nên phối hợp reviewer/owner; không deploy một nửa rồi tự gọi đã thống nhất |
| GĐ6 — frontend/menu | App.tsx, navigation/modules.mjs, AuthAdminPage và trang Foundation role cũ; consumer action permissions ở MGHP/SHCN/Học bổng | Tái dùng self/live Permission; routes Admin §9 | Prototype được owner duyệt, GĐ5 endpoints ổn | Playwright REAL DEV: checkbox→API có/mất quyền ngay, direct URL, refresh/focus/error/mobile, account không Foundation grant | Menu permission phải khớp API; không khóa mất Admin vì lookup profile |
| GĐ7 — bỏ authorization Foundation | FoundationRoleAccess/FoundationSecurity grants/methods, repo grant methods, entities VaiTro/PhanQuyenNguoiDung và legacy admin DTO; audit Học bổng/FK audience/task | Migration C backfill snapshot/move FK; migration D DROP bảng/cột cũ **chỉ sau** consumer và data guard đạt. Có thể hoãn DROP vật lý mà vẫn không dùng quyền cũ | GĐ5–6 + kiểm FK/consumer thực tế | Source/runtime query không đọc grant Foundation, không mã role quyết định API; audit/hồ sơ/signature bảo toàn; DB guard chặn xóa khi phụ thuộc chưa xử lý | Dữ liệu lịch sử/audience/task khác module, không xóa business data để migration xanh |
| GĐ8 — cutover và nghiệm thu | Test fixtures/private DB runbook/evidence; cập nhật nguồn kiến trúc/contract/catalog/backlog/frontend docs sau duyệt | Migration sequence đã kiểm; DEV nâng trong lượt implementation được giao | Tất cả bước liên quan + API mapping không thiếu | Regression Auth/Foundation/MGHP/SHCN/Học bổng/DRL persistence/Shared; business source/count/hash/PDF không đổi; final authorization chỉ Auth | Chưa đủ test/CA/dev phải ghi blocker, không dùng waiver thay SQL/concurrency |

GĐ5 triển khai/kiểm tuần tự: **Foundation identity boundary → Shared File → SHCN Dot/reference → SHCN phân công/ký → Học bổng round/combination/rule → MGHP config/intake/review/decision/signing/publication/reports/archive → DRL readiness**. Đây là thứ tự code đề xuất dựa phụ thuộc, không thứ tự push/deploy bắt buộc. Mỗi bước test tập trung rồi regression phần bị ảnh hưởng; chốt một lượt liên module cuối vì đây là thay đổi quyền chung thực sự, khác sửa nhãn UI.

### 10.2. Inventory file tác động ngoài controller

Đây là danh sách điểm sửa chính đã đối chiếu, không lời hứa chỉ sửa các file này dù compiler/test còn consumer khác.

| Phần | File/service/DTO cần cập nhật | Thay đổi |
|---|---|---|
| Auth public/core | AuthAccess.java, AuthService.java, AuthRepository.java, AuthAdministration.java, AuthViews.java, AuthController.java, AuthConfiguration.java; mới AuthAuthorization/RbacService/RbacController/DTO/constants | Fresh permission API, RBAC metadata/CAS, CRUD/matrix, last-admin/audit; JWT/refresh giữ |
| Foundation | api/FoundationAccess.java, api/FoundationRoleAccess.java; web/FoundationSecurity/Controller/Service/SourceProfileService; repository/FoundationRepository; entity/VaiTro, PhanQuyenNguoiDung, NguoiDung | Tách identity khỏi authorization; bỏ grant methods/UI, giữ read dữ liệu với Auth Permission; entity cleanup đúng schema |
| MGHP config | ConfigurationAccess, MghpController, PolicyCatalogController, RoundService/RoundTimelineService nơi gọi source preflight | Thay role manager/read branch bằng Permission cụ thể; không đổi thời gian/chốt/sequence |
| MGHP hồ sơ/xét | ApplicationController/Service/Reads, OnlineChecklistController/Service, EvaluationController/Service, BenefitController/Service, IntakeConfiguration | Staff/own selection theo Permission, actor identity; giữ V1/V2/source lock/periods |
| MGHP QĐ/ký/công bố | DecisionController/Service/Reads, SigningAccess/Service/Reads/Repository/Options/Documents/Authorizations/Worker, SigningSupportAccess/Service, SigningCertificateService, PublicationController/Service/Worker, PortalController/Reads | Đặc biệt bỏ role filter trong SQL đọc ký, đổi eligibility người ký và accepted-work; không chỉ controller |
| MGHP báo cáo/archive/filter | ReportsService/Repository/Controller, RoundFilterController, RoundArchiveController/Reads | View operations/results, own/all/filter đúng scope quyền mới |
| Shared | FileService, FileReadPolicy, FileController; consumers SigningAccess, ShcnFileReadPolicy | Permission file + explicit module policy/identity, không suy staff từ local role |
| SHCN Dot | DotService, MauService, JdbcDotReference, DotReference.Quyen DTO và DotController/MauController | Auth permissions trực tiếp, Foundation chỉ lookup dữ liệu |
| SHCN phân công | PhanCongKhoaService; JdbcPhanCongKhoaFoundation; PhanCongKhoaFoundationPort Actor/Khoa DTO; PhanCongSigningService/Worker; ShcnFileReadPolicy | Không phan_quyen/vai_tro/Auth table JOIN; bỏ actor-scoped khoa, giữ khoa của đối tượng, signer assignment/trạng thái |
| Học bổng | RoundAccess.Actor(roleId), Round/Scope/Combination/Rule services; entity/ScholarshipAudit; mọi audit setter roleId | Permission + actor account/domain; audit không còn đòi một Foundation roleId |
| Frontend | app/App.tsx, app/navigation/modules.mjs, Auth admin API/page, FoundationWorkspace roles view; action checks tất cả module đã liệt kê | Một effective Permission source, hai matrix và permission aware actions; identity projection riêng |
| Test/fixtures/tools | AuthHttpIT/TransactionIT/MigrationIT, FoundationHttpIT, ReportsHttpIT, P06FileHttpIT, SigningHttpIT/AcceptedWork/Logout, PublicationHttpIT, SHCN HTTP/SQL, Scholarship SQL/HTTP, navigation/auth-client/e2e và provisioning DEV | Cấp role Auth mới qua API/seed có guard; không yêu cầu hai grant, không sửa oracle cho PASS khi policy chưa duyệt |

Nguồn consumer audit: [RuleService.java:62](../../src/main/java/pbl6/ctsv/hocbong/kkht/configuration/rules/RuleService.java#L62), [CombinationService.java:115](../../src/main/java/pbl6/ctsv/hocbong/kkht/configuration/combination/CombinationService.java#L115), [ScopeService.java:175](../../src/main/java/pbl6/ctsv/hocbong/kkht/round/ScopeService.java#L175). Nguồn file/worker SHCN: [ShcnFileReadPolicy.java:25](../../src/main/java/pbl6/ctsv/shcn/phancongkhoa/signing/ShcnFileReadPolicy.java#L25), [PhanCongSigningWorker.java:91](../../src/main/java/pbl6/ctsv/shcn/phancongkhoa/signing/PhanCongSigningWorker.java#L91).

### 10.3. Không tạo hai nguồn quyền trong giai đoạn chuyển

Phân giai đoạn **phát triển/test**, không mặc định chạy production “module cũ Foundation OR module mới Auth”:
- Migration expand có thể tồn tại cùng code cũ để chuẩn bị; chưa tuyên bố hệ thống đã ở mục tiêu mới.
- Code module chuyển xong chỉ gọi AuthAuthorization, tuyệt đối không fallback khi thiếu grant hoặc Auth lỗi.
- Kiểm đủ các module trong nhánh/release refactor, rồi cutover release có kế hoạch và thời gian dừng ngắn nếu cần. Không để role old/new cùng được Admin sửa với hai evaluator đang chạy.
- Nếu nhóm muốn rollout từng module trên môi trường chung, phải ghi trạng thái chuyển tiếp công khai và được duyệt riêng; không gọi là “Auth nguồn duy nhất toàn CTSV” khi module chưa chuyển.
- Đóng màn cấp Foundation grant, dừng script seed scope cũ trong release cutover; không sync grant từ Foundation sang Auth.

### 10.4. Dữ liệu và an toàn migration

1. Không cần ưu tiên giữ grant cũ, **nhưng** cần manifest cấp mới có account UUID + role code + Permission rõ ràng. Không tự cấp tất cả grant cũ vì có thể từng bị thu hồi/hết hạn hoặc có scope khoa hẹp.
2. Đọc metadata schema/version/FK/dependencies và account/profile binding trên đúng đích **trong lượt implementation được cấp phép**, không hôm nay. Bản sao/test DB có marker/owner, snapshot business counts/hash/signing receipts/PDF metadata trước và sau.
3. Dữ liệu DEV/test làm lại role/grant fixture có đánh dấu sau phê duyệt; không reset/drop DB, không đụng hồ sơ, quyết định, PDF, audit người dùng khác. Không sửa V6/V7/V15/V18/V33 để “seed từ đầu”.
4. Backfill metadata role/permission/edge với actor migration và thời điểm migration, không giả đó là thời điểm cấp lịch sử. Audit cũ append-only, không thay actor/decision nội dung cũ.
5. Thêm cột audit snapshot/nullable trước, cập nhật writer, backfill có kiểm, rồi mới drop FK/cột legacy. Chặn cleanup nếu orphan/unmapped/dependency còn; không bật cascade xóa để tránh lỗi.
6. Hibernate validate và entity inventory phải đồng bộ. Auth JDBC không bắt thêm entity cho mọi bảng.
7. Bootstrap đã là one-time ở [AuthAdministration.java:25](../../src/main/java/pbl6/ctsv/auth/AuthAdministration.java#L25); không reset cờ bootstrap. Cấp auth.rbac.manage cho đúng account quản trị xác nhận bằng migration/provisioning có audit, giữ khả năng truy cập Admin trước cutover.
8. Phiên đăng nhập hiện có giữ được nếu account/tokenVersion không đổi; UI đọc self mới. Nếu schema/migration buộc restart, giữ signing work/consent ledger, không chạy ký lại.

### 10.5. Rollback

- Trước cleanup vật lý: code/schema additive, có thể dừng triển khai và quay release cũ **chỉ với phương án grant tương thích đã kiểm**. Permission mới không tự tạo Foundation grant; vì vậy không hứa rollback code cũ sẽ đủ quyền ngay.
- Sau cutover, ưu tiên fix-forward; không bật lại evaluator Foundation như fallback. Nếu owner yêu cầu quay cũ, phải coi là rollback kiến trúc được duyệt riêng, có manifest/manual authorization và kiểm không mở rộng sai.
- Sau DROP legacy FK/tables: cần phục hồi từ bản sao/backup được duyệt hoặc migration sửa tiếp. Không rollback bằng xóa current Auth/business data, repair Flyway hay sửa history.
- Audit và output ký đã có không rollback cùng lần đổi quyền; không xóa evidence để “khôi phục”.
- No-op/412/last-admin/audit failure: chỉ rollback TX RBAC hiện tại, business/CA không bị gọi bởi matrix API.

## 11. Kiểm thử và acceptance — kế hoạch, chưa chạy

### 11.1. Ma trận test bắt buộc

| Nhóm | Ca kiểm | Kết quả mong đợi |
|---|---|---|
| R01 — xác thực | JWT sai/hết hạn/sai issuer; account khóa; tokenVersion cũ; refresh reuse; logout | Giữ 401/CSRF/CORS và refresh hiện hành; không Permission nào bypass |
| R02 — hợp quyền | 0/1/nhiều Role; Permission cấp qua hai Role; revoke một Role; role/permission inactive; inactive account | UNION DISTINCT đúng, thu một đường vẫn còn đường khác thì còn quyền; account khóa không có quyền hiệu lực |
| R03 — không role hardcode | Role tự tạo tên/code khác, cấp đúng Permission; role tên mghp_chuyen_vien nhưng không Permission | Role mới được đúng chức năng; tên role cũ không mở API |
| R04 — Foundation không là nguồn | Auth Permission có nhưng không Foundation grant; chỉ có Foundation grant; grant cũ quá hạn/khác khoa | Chỉ Permission Auth có tác dụng; trạng thái/đơn vị grant cũ không làm đổi effective Permission |
| R05 — tức thời | Giữ JWT cũ hợp lệ, revoke role/permission ở Admin khác, request mới không refresh; grant lại; lỗi DB | Request sau revoke commit bị403; không dùng cache allow; DB lỗi fail-closed503; RBAC không tự logout |
| R06 — scope rộng có chủ đích | SHCN user Permission xử lý khoaA và khoaB; sửa maKhoa/body khoa không khớp đối tượng; danh sách/PDF | Được trong cả hai khoa hợp lệ theo mục tiêu mới; vẫn không làm sai quan hệ/ký của user khác |
| R07 — own/all | SV-A/SV-B; staff readAll; dual identity student+staff; admin chỉ RBAC | Không đọc/ghi chéo khi chỉ own, staff mode có Permission, không bị studentId null/nonnull quyết định chức năng |
| R08 — signer | Có sign nhưng không assignment; assigned mà thiếu Permission; sai order/version; BB chưa xong | Bị chặn đúng quyền/business; không ký hộ/tự ký liên tiếp |
| R09 — accepted-work | Logout giữa enqueue/dispatch; revoke trước POST; revoke sau CA success; khóa account | Logout không hủy consent; revoke/lock chặn side effect mới; CA success vẫn lưu output, không ký lại |
| R10 — file | Thiếu files.tep.read; có file read nhưng thiếu module; đoán file ID/URL; SHCN PDF khác khoa; readReceived sai trạng thái | Permission + object policy bắt buộc; không mở raw Cloud URL; hash/available guard giữ |
| R11 — matrix CAS | Hai Admin cùng sửa cùng user/role; hai tab; stale/missing ETag; thay edge ở trang lọc; Role được tăng Permission/bật Permission giữa lúc xem và cấp User | 1 commit đúng, lượt cũ412/thiếu428; ô ẩn không bị xóa; giữ input khi conflict; cấp mới dùng Role snapshot cũ phải xem lại, không nhận thêm quyền ngoài preview một cách im lặng |
| R12 — last admin | Hai Admin đồng thời thu quyền nhau; tự khóa; role inactive; permission inactive; xóa cạnh quản trị cuối; bỏ ctsv.access cuối | Không làm mất mọi đường quản trị;409 và atomic rollback |
| R13 — rollback/audit | Fault khi audit, update revision, edge cuối batch; unique role code/cạnh; retry sau lost response | Không partial patch/no duplicate; audit actor/time/diff đúng; readback trước ghi lại |
| R14 — catalogue | Admin tạo role rỗng; đặt code trùng; sửa mã; tạo Permission không đăng ký; active toggle | Validate/409; mã Permission cố định, không checkbox vô tác dụng tạo arbitrary API |
| R15 — matrix query/privacy | Search/paging/module filter/role columns, SQL wildcard/input Unicode, empty/out-of-range | Cùng scope/count, bounded result, không password/hash/token/profile PII, không API200 rỗng khi DB lỗi |
| R16 — service boundary | Gọi app service/internal entry không qua controller; worker không JWT HTTP; AUTH11 service key | Không bypass chức năng; M2M không bị ép vào ma trận user; accepted-work không dùng để bypass request |
| R17 — source guard | Không runtime query Foundation grants/role authorization; module không JOIN Auth; route mới chưa map | Kiểm architecture/source và test coverage fail khi còn consumer/route bảo vệ thiếu |
| R18 — UI | Tìm user→tick→confirm→kết quả→API có quyền; revoke→API403; focus/refresh/directURL/keyboard/mobile/412/lỗi | Không navbar-only; UI giải thích assigned/effective/khóa, không nhấp tạo lệnh trùng |
| R19 — nghiệp vụ regression | MGHP V1/V2/checklist/chốt/M thắng/QĐ/PDF/sign/publish/Portal/completed; SHCN draft/class/sign/submit; Học bổng rule/combination/round; DRL JPA | Không đổi dữ liệu nguồn/history/hash/định mức hoặc luật nghiệp vụ ngoài các thay đổi quyền đã duyệt |
| R20 — migration dữ liệu | Clone schema hiện tại, backfill audit role cũ, FK audience/task, DB bảo vệ marker; clean upgrade riêng | V1→latest và upgrade hiện có hợp lệ; identity/FK/signature/dossier không mất; không sửa migration lịch sử |

### 11.2. Mức kiểm và fixture

- Unit cho UNION/active, mã Permission và mapping step, last-admin predicate, DTO validation.
- SQL Server thật cho joins/PK/FK/CAS/locks/rollback/metadata migrations; không thay bằng H2. DB test riêng được owner cấp ở lượt triển khai; không coi các quyền tạo DB của task P14 cũ là quyền mặc định cho refactor này.
- HTTP/security thật cho **tất cả 192 mapping**: phân loại positive/negative/retired/auth-only/M2M; route tách branch/view phải có case đúng nhánh. Không ép login phải403 khi không mang Permission.
- API có readOwn/readAll phải có ít nhất hai principal/owner khác nhau; dataset một SV không chứng minh chống truy cập chéo.
- Concurrency SQL barrier thực: role-permission vs revoke/user API; hai last-admin mutations; reader vs matrix patch; revoke vs signing dispatch.
- Playwright REAL trên DEV sau prototype được duyệt, frontend/backend/SQL thật; ghi từng role/Permission/fixture, HTTP và readback. Mock prototype/CA fixture đánh nhãn riêng.
- CA/Cloudinary: ưu tiên regression pipeline/accepted-work bằng stub có fault rõ; luồng tích hợp thật chọn số lượt tối thiểu được cấp phép khi quyền worker/File bị tác động. Không tạo chữ ký thật hoặc gia hạn thật chỉ vì chạy test matrix.
- Đối chiếu suite hiện có: [AuthHttpIT](../../src/test/java/pbl6/ctsv/auth/AuthHttpIT.java), [FoundationHttpIT](../../src/test/java/pbl6/ctsv/auth/FoundationHttpIT.java), [ReportsHttpIT](../../src/test/java/pbl6/ctsv/auth/ReportsHttpIT.java), [PhanCongKhoaWorkflowHttpIT](../../src/test/java/pbl6/ctsv/shcn/phancongkhoa/http/PhanCongKhoaWorkflowHttpIT.java), [ScholarshipRoundSqlIT](../../src/test/java/pbl6/ctsv/hocbong/kkht/round/ScholarshipRoundSqlIT.java). Cập nhật expected quyền do thay kiến trúc được owner duyệt, không thay expected chỉ để PASS.
- Evidence: version/schema/DB đích, actual command/count/fail/skip, source mapping version, user/permission/expected/actual, fixture ownership, SQL before/after/CAS/barrier, screenshots/trace đã lọc secrets, phạm vi REAL/STUB và business counts/hash.

### 11.3. Điều kiện nghiệm thu refactor

- [ ] Owner duyệt design, scope rộng SHCN và policy thu hồi; prototype Admin được duyệt trước FE chính.
- [ ] Catalogue seed + 192 API mapping không thiếu; code mới dùng constant Permission, không hardcode Role cho chức năng.
- [ ] Auth là nguồn quyền duy nhất ở **mọi** module trong scope, kể cả worker/file/menu; không double-grant, không hidden Foundation scope.
- [ ] Hai ma trận thay đổi quyền API thật; UNION/active/revoke-next-request và last-admin race có SQL/HTTP evidence.
- [ ] Identity/ownership/assignment/source lock và luật ký/công bố giữ đúng, trừ thay đổi scope đã được duyệt.
- [ ] DB safe migrations, JPA validate, account/profile/đợt/hồ sơ/signature/audit bảo toàn; FK cleanup không còn orphan.
- [ ] Browser hành trình Admin và người được cấp/thu, lỗi/refresh/mobile/directURL đạt.
- [ ] Chính sách in-flight/accepted-work được kiểm, không ký trùng/làm mất output.
- [ ] Tài liệu nguồn/contract/catalogue/frontend/backlog được đồng bộ trong lượt implementation sau duyệt; G8 áp theo phạm vi được cấp, không tự áp waiver MGHP P07–P16 cho refactor toàn hệ thống mới.
- [ ] Không còn blocker được xác định; chỉ báo PASS đúng phần đã chạy. **Lượt thiết kế này: không tick nghiệm thu runtime.**

## 12. Điểm cần owner xác nhận và khuyến nghị

Không hỏi lại việc tập trung Auth, bỏ Foundation grant, mô hình 5 bảng lõi hoặc hai ma trận: owner đã quyết định. Ba điểm sau là hệ quả/policy chi tiết cần chấp thuận trước code, không cản việc hoàn tất tài liệu:

| ID | Vấn đề và ví dụ | Lựa chọn | Khuyến nghị | Chặn phần nào |
|---|---|---|---|---|
| RBAC-Q1 | Trưởng khoa có prepare có thể sửa danh sách khoa khác sau bỏ scope; trước đây bị lọc ở JdbcPhanCongKhoaFoundation/PhanCongKhoaService | A: Permission SHCN toàn khoa như mục tiêu mới; B: vẫn cần giới hạn khoa thì phải sửa mục tiêu và thiết kế phạm vi riêng, không giữ Foundation ngầm | A nếu owner thực sự muốn pure RBAC; dialog/seed phải nói rõ “toàn trường”. Việc ký vẫn đúng user được giao | Chuyển SHCN và file policy tương ứng |
| RBAC-Q2 | Revoke khi lệnh SQL đang chạy/CA đã ký; đổi Role không nhất thiết nên logout | A: request mới bị chặn, in-flight đã kiểm có thể hoàn tất; worker kiểm trước side effect mới, lưu kết quả đã ký; RBAC không logout. B: muốn hủy mọi in-flight cần cơ chế mạnh hơn và chi phí riêng | A, đúng guarantee “request tiếp theo”, không hứa rollback HTTP/CA | Auth authorization/worker policy và tests |
| RBAC-Q3 | Permission catalogue do developer đăng ký, Admin cần quyền vô hiệu hóa tạm toàn chức năng hay chỉ thay cạnh? | A: Admin được active/inactive mã có sẵn, không tự tạo code; B: Admin chỉ quản lý cạnh, trạng thái catalogue do migration/code | A nếu muốn xử lý vận hành từ Admin, với last-admin guard/tác động rõ; B đơn giản và hạn chế hơn | API/nút trạng thái Permission, không cản catalogue/read matrix |

**Phần kỹ thuật phải xác minh trước implementation, không bắt owner tự trả lời bằng phỏng đoán:** DB metadata/FK và consumer còn dùng audience/task role; binding account→local user đủ hay chưa; tài khoản bootstrap đúng UUID cần cấp RBAC mới; DB test/owner/marker và quyền seedDEV; review chung các module. Nếu chưa đủ thì dừng đúng bước ghi dữ liệu, tiếp tục code/test độc lập được phép; không xóa người/role lịch sử cho qua FK.

### Khuyến nghị thực hiện

Duyệt tài liệu này và ba policy trên → đóng migration/API contract chính thức → schema additive + public Auth → matrix API/SQL tests → prototype Admin và duyệt → chuyển mọi backend consumer → tích hợp menu/action/UI → một cutover thống nhất → cleanup Foundation role/grant sau kiểm FK → regression liên module và evidence.

**DỪNG SAU THIẾT KẾ.** File này không thay contract hiện hành, không là bằng chứng migration/API/UI đã triển khai, không cấp quyền gọi CA/DB/commit/push và không tự mở refactor.

