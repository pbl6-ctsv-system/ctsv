# Bàn giao phân quyền dùng chung CTSV

Tài liệu mô tả mô hình quản trị ngang quyền B2.1 áp dụng từ [Flyway V98](../../src/main/resources/db/migration/V98__authz_m3_users.sql). Mục 1–3 dành cho người vận hành. Mục 4–6 dành cho nhóm tích hợp API, giao diện và dữ liệu. Mục 7 dùng để kiểm chứng sau tích hợp.

[Hướng dẫn Auth và Foundation](team-handover-p00-p04/05-auth-and-foundation-guide.md) · [Khởi tạo quyền DEV](../../tools/dev/authz/README.md) · [Khai báo phân hệ trên frontend](../../frontend/src/app/navigation/README.md)

## 1. Quyền nào mở chức năng nào?

[App.tsx](../../frontend/src/app/App.tsx) hiển thị từng mục trong nhóm **Quản trị hệ thống** theo quyền hiệu lực của tài khoản. Quản trị viên có đủ ba quyền nền tảng thấy ba mục dưới đây.

| Chức năng | URL giao diện | Quyền yêu cầu | Mẫu mặc định của `admin_ctsv / CTSV` |
|---|---|---|---|
| Quản lý người dùng | `/quan-tri/nguoi-dung` | `ctsv.users.manage` | Bật, có thể bỏ |
| Phân quyền CTSV | `/quan-tri/phan-quyen` | `ctsv.roles.manage` | Bắt buộc, khóa trong ma trận |
| Đồng bộ dữ liệu | `/quan-tri/dong-bo` | `ctsv.sync.manage` | Bật, có thể bỏ |

### Khi một người quản trị cả Auth và CTSV

| Quyền hiệu lực | Người dùng thấy gì? |
|---|---|
| Có `ctsv.users.manage` | Mở **Quản lý người dùng**. Trong chi tiết, `auth.accounts.manage` cho phép quản lý đăng nhập qua Auth. Quyền `auth.rbac.read` mở thêm tab **Vai trò đăng nhập**. Menu không lặp mục Auth. |
| Thiếu `ctsv.users.manage`, có `auth.accounts.manage` | Mở **Quản trị tài khoản** tại `/quan-tri/tai-khoan`. Có thể chuyển sang danh mục nếu có thêm `auth.rbac.read`. |
| Thiếu hai quyền trên, có `auth.rbac.read` | Mở **Danh mục quyền Auth** tại `/quan-tri/danh-muc-quyen`. |
| Chỉ có `ctsv.roles.manage` | Có thể chọn người để cấp vai trò. Bộ chọn chỉ hiện thông tin cần thiết. Không được đọc chi tiết tài khoản hoặc sửa danh tính. |

Các URL Auth trực tiếp vẫn kiểm quyền Auth tương ứng. Tên vai trò, chức vụ nguồn và việc nhìn thấy một nút trên màn hình không đủ để cấp quyền. [Bộ định tuyến](../../frontend/src/app/navigation/area-model.ts) kiểm quyền trước khi mở màn hình. Backend kiểm lại quyền trên từng yêu cầu và đối tượng.

### Quản trị ngang quyền

- `admin_ctsv` có tên hiển thị **Quản trị hệ thống**, chỉ áp dụng trong `CTSV`. Vai trò này không tự cấp quyền nghiệp vụ của bốn phân hệ.
- Quản trị viên được chỉnh ngoại lệ của mình và của nhau. Bỏ tích một quyền tùy chọn tạo `DENY` cho đúng lượt cấp. Tích lại gỡ ngoại lệ trong giới hạn mẫu và công tắc đang bật. Thao tác cần lý do và được ghi nhật ký.
- Thay đổi mẫu áp dụng cho cả lượt cấp hiện hữu. Tắt rồi bật lại một quyền trong mẫu vẫn giữ ngoại lệ cá nhân. Quyền quản lý phân quyền luôn bắt buộc. Hệ thống chặn tự khóa và bảo vệ quản trị viên cuối cùng.
- Tài khoản có `AUTH_ADMIN` luôn mang nhãn **Quản trị Auth gốc**, kể cả khi kiêm `admin_ctsv`. Phần CTSV chỉ hiện thông tin tối thiểu và ngăn thay đổi trực tiếp hoặc qua danh tính dùng chung. Thao tác quản trị gốc đi qua Auth. Ngoại lệ CTSV vẫn chỉnh tại Phân quyền CTSV.

## 2. Quản lý người dùng

**Chọn đúng đối tượng.** `accountId` là UUID tài khoản Auth, `userId` là ID danh tính CTSV, `profileId` là ID hồ sơ kèm loại sinh viên hoặc cán bộ. Một danh tính có thể gắn nhiều tài khoản. Chỉ dùng liên kết đã xác minh để xác định chủ sở hữu.

### 2.1. Tìm tài khoản hoặc chọn hồ sơ

| Tab giao diện | Cách sử dụng | Dữ liệu được tải |
|---|---|---|
| **Tài khoản** | Mở mặc định, bảng chiếm trọn vùng nội dung. Mỗi UUID một dòng, kể cả người có hai loại hồ sơ. Chọn dòng để mở chi tiết, đóng để trở lại bộ lọc và trang đang xem. | `tab=accounts`, lọc `profileType` theo `student`, `staff` hoặc `system`. Chỉ gọi chi tiết khi chọn dòng hoặc mở liên kết có đích. |
| **Cấp từ hồ sơ** | Chọn sinh viên hoặc cán bộ bằng bộ lọc. Có thể chọn từng người, trang hiện tại hoặc toàn bộ kết quả. | URL giao diện dùng `tab=provision&profile=student` hoặc `profile=staff`. API dùng `tab=student` hoặc `tab=staff` kèm `status=NO_ACCOUNT`. |
| **Vai trò đăng nhập** | Tra cứu vai trò và quyền Auth khi có `auth.rbac.read`. | Chỉ nạp danh mục khi cần. Cấp và thu hồi vai trò đăng nhập nằm ở chi tiết tài khoản khi có quyền Auth tương ứng. |

| Trạng thái | Cách xử lý |
|---|---|
| Chưa có tài khoản | Kiểm điều kiện tạo trong **Cấp từ hồ sơ**. |
| Chờ hoàn tất | Đã có đăng nhập nhưng thiếu quyền vào cổng, danh tính hoặc liên kết. Mở đúng tài khoản và chọn **Hoàn tất**. |
| Đang hoạt động | Có thể chỉnh sửa theo `allowedActions` của bản ghi. |
| Đã khóa | Kiểm trạng thái đăng nhập và danh tính CTSV trước khi mở khóa. Trạng thái này được ưu tiên khi liên kết cũng chưa đầy đủ. |

Cảnh báo xung đột và nhãn quản trị gốc hiển thị riêng với trạng thái. Khóa danh tính có thể ảnh hưởng nhiều tài khoản. Khi nguồn không còn hồ sơ, giữ liên kết lịch sử và chặn gắn mới. Đồng bộ dữ liệu không tự cấp, khóa hoặc xóa tài khoản.

### 2.2. Tạo mới hoặc hoàn tất

- **Sinh viên và cán bộ.** Cần họ tên, mã hợp lệ, loại hồ sơ và định danh ngoài xác minh được từ nguồn tin cậy còn hiện diện. Dùng MSSV hoặc mã cán bộ làm tên đăng nhập, giữ số 0 đầu. Lớp, đơn vị, ngày sinh, điện thoại và email đều có thể thiếu. Email nếu có phải hợp lệ và duy nhất. Nghiệp vụ ký có thể yêu cầu email riêng.
- **Tài khoản độc lập.** Chọn **Tạo tài khoản hệ thống** rồi nhập tên đăng nhập và họ tên. Người có quyền quản trị Auth có thể chọn **Chỉ tạo đăng nhập Auth** nếu chưa cần danh tính CTSV.
- **Tài khoản CTSV mới.** Một lần xác nhận tạo đăng nhập Auth, cấp `CTSV_USER`, tạo danh tính và gắn hồ sơ hợp lệ nếu có. Nếu một bước thất bại, toàn bộ thay đổi của người đó được hoàn tác. Quy trình này không cấp `AUTH_ADMIN`, vai trò nghiệp vụ hoặc phân công trong phân hệ.
- **Tài khoản cũ.** Đối chiếu đúng UUID và hồ sơ Auth đã xác minh, bổ sung phần thiếu trong một lần xác nhận, tối đa một hồ sơ mỗi loại. Giữ tài khoản, mật khẩu và quyền hiện có. Không hoàn tất theo lô hoặc tự hoàn tất khi đăng nhập hay đồng bộ.

<a id="tao-lo"></a>

### 2.3. Tạo hàng loạt

1. Chọn từng hồ sơ, trang hiện tại hoặc toàn bộ kết quả theo bộ lọc. Chọn `PROFILE_CODE` để dùng MSSV hoặc mã cán bộ của từng người làm mật khẩu ban đầu, hoặc `SHARED` để nhập một mật khẩu chung.
2. Xem trước toàn bộ tập chọn. Kiểm số đủ điều kiện, đã có tài khoản, thiếu dữ liệu, ngoài diện và xung đột. Chỉ đưa hồ sơ đang học hoặc đang công tác, đủ dữ liệu và không xung đột vào lô. Người đã nghỉ, tốt nghiệp hoặc chưa rõ tình trạng được xem xét riêng. Nếu đổi tập chọn hay chế độ mật khẩu, cần xem trước lại.
3. Xác nhận một lần với lý do chung. Gửi tối đa 100 hồ sơ mỗi yêu cầu. Mỗi hồ sơ có giao dịch, nhật ký và biên nhận riêng. Khi mất quyền hoặc nguồn bận, dừng gửi tiếp và giữ kết quả đã biết.
4. Nếu mất phản hồi, đối chiếu từng cặp `requestId` và `profileId`. `RECORDED` trả kết quả đã ghi. Với `UNKNOWN`, tải lại dữ liệu, xem trước lần nữa rồi quyết định có tiếp tục hay không. Không tự gửi lại mật khẩu.

Nhà trường bàn giao mật khẩu ngoài CTSV. Người dùng chủ động đổi mật khẩu sau khi đăng nhập. Hệ thống không yêu cầu kích hoạt hoặc ép đổi mật khẩu lần đầu. Thông báo nghiệp vụ gửi riêng cho tài khoản liên quan và không chứa mật khẩu. [Chính sách mật khẩu của Auth](team-handover-p00-p04/05-auth-and-foundation-guide.md) áp dụng cho cả tạo đơn, tạo lô, đặt lại và tự đổi.

### 2.4. API quản lý tài khoản

Các đường dẫn dưới đây tương đối với `/api/ctsv/nen-tang/quan-tri/nguoi-dung`. [UserAdminController](../../src/main/java/pbl6/ctsv/foundation/authz/admin/UserAdminController.java) yêu cầu `ctsv.users.manage` cho toàn bộ nhóm.

| Phương thức và đường dẫn | Yêu cầu tích hợp |
|---|---|
| `GET` tại đường dẫn gốc | Danh sách theo tab, bộ lọc và phân trang. API vẫn nhận `tab=system` cho luồng cũ. |
| `GET /bo-loc` | `kind` nhận `classes`, `units` hoặc `cohorts`. Tải khi mở bộ lọc hoặc khôi phục ID đã chọn. Giữ nguyên quyền danh mục MGHP. |
| `POST /tai-khoan` | Dùng `Idempotency-Key` cho một lần tạo. Với hồ sơ dùng `profileId`, với tài khoản độc lập dùng `tab=system`, `username` và `fullName`. |
| `GET /tai-khoan/{accountId}` | Đọc đúng UUID và ETag chi tiết tài khoản CTSV. |
| `POST /tai-khoan/{accountId}/hoan-tat` | Gửi `If-Match`, hồ sơ cần hoàn tất và lý do. |
| `PUT /tai-khoan/{accountId}/trang-thai` hoặc `PUT /tai-khoan/{accountId}/mat-khau` | Gửi `If-Match` của chi tiết tài khoản CTSV và lý do. Đặt lại mật khẩu thành công trả `204`. |
| `POST /hang-loat/xem-truoc` | Giao diện gửi `format: "compact"` để nhận `selectionVersion`, `eligible` và `excluded` trong một lần, bỏ `page` và `size`. Bỏ `format` để dùng phân trang cũ. |
| `POST /hang-loat` | Từng dòng có `profileId`, ETag và `requestId` UUID v4 riêng. Chỉ gửi `sharedPassword` với chế độ `SHARED`. |
| `POST /hang-loat/doi-chieu` | Chỉ gửi `tab` và `items` gồm các cặp khóa và ID hồ sơ. |

[AuthUserManagementPort](../../src/main/java/pbl6/ctsv/auth/AuthUserManagementPort.java) tham gia giao dịch Foundation của từng tài khoản. Auth chuẩn bị giá trị băm trước khi giữ khóa và chịu trách nhiệm thu hồi phiên. Xem [bảng ETag theo đối tượng](team-handover-p00-p04/05-auth-and-foundation-guide.md#etag) trước khi ghi.

### 2.5. Liên kết đã lưu từ giao diện cũ

| Liên kết | Kết quả |
|---|---|
| `/quan-tri/phan-quyen?tab=templates&activateAccountId=%20+` | Giữ tab ma trận, kiểm `ctsv.roles.manage` và không đọc tài khoản. Áp dụng cả khi thiếu tham số hoặc giá trị rỗng. |
| `/quan-tri/phan-quyen?activateAccountId={uuid}` | Nếu còn giá trị sau khi bỏ khoảng trắng, cần `ctsv.users.manage` để mở chi tiết đúng UUID. Chỉ mở liên kết không làm thay đổi dữ liệu. |
| `/quan-tri/nguoi-dung?tab=staff&unitId=` | Mở Tài khoản. Với `tab=student` hoặc `tab=staff`, chỉ chuyển sang Cấp từ hồ sơ khi có `status=NO_ACCOUNT` hoặc ID bộ lọc hợp lệ của loại hồ sơ đó. |
| `/quan-tri/nguoi-dung?tab=provision&profile=staff&accountId=%20` | Giữ Cấp từ hồ sơ của cán bộ. Chỉ ưu tiên chi tiết tài khoản khi `accountId` có nội dung. |

Cách đọc tham số được dùng chung tại [adminPaths.mjs](../../frontend/src/shared/authz/adminPaths.mjs) và [userAdminModel.ts](../../frontend/src/features/foundation/users/userAdminModel.ts).

## 3. Phân quyền CTSV và Đồng bộ dữ liệu

### 3.1. Phân quyền CTSV

[AuthzAdminController](../../src/main/java/pbl6/ctsv/foundation/authz/admin/AuthzAdminController.java) xử lý các tác vụ dưới `/api/ctsv/nen-tang/quan-tri/phan-quyen`.

| Tab | Tác vụ | Đường dẫn chính |
|---|---|---|
| Cấp quyền & Ngoại lệ | Tìm người đang hoạt động, cấp vai trò theo phân hệ, sửa hiệu lực, thu hồi hoặc chỉnh ngoại lệ từng lượt cấp | `/cap-quyen`, `/cap-quyen/{grantId}`, `/nguoi-dung/{userId}/hieu-luc` |
| Ma trận quyền vai trò | Xem trần và thay đổi quyền mặc định của vai trò trong phân hệ | `/vai-tro`, `/vai-tro/{roleCode}/phan-he/{moduleCode}/quyen` |
| Tắt / Bật khẩn cấp | Đổi trạng thái vai trò hoặc quyền được phép thay đổi | `/vai-tro/{roleCode}/trang-thai`, `/quyen/{permissionCode}/trang-thai` |
| Nhật ký phân quyền | Đối chiếu người thao tác, đối tượng, lý do và thay đổi | `/nhat-ky` |

**Cùng tiền tố URL, quyền phụ thuộc thao tác.** [AuthzIdentityAdminController](../../src/main/java/pbl6/ctsv/foundation/authz/admin/AuthzIdentityAdminController.java) dùng `ctsv.roles.manage` cho bộ chọn `GET /nguoi-dung`. Đọc chi tiết, tra tài khoản chưa kích hoạt, tra hồ sơ chưa gắn, tạo hoặc sửa danh tính cần `ctsv.users.manage`. Khi sửa danh tính bằng `PATCH /nguoi-dung/{userId}`, bỏ trường email để giữ giá trị hoặc gửi `null` để xóa.

### 3.2. Đồng bộ dữ liệu

- [SyncAdminController](../../src/main/java/pbl6/ctsv/foundation/sync/SyncAdminController.java) nhận yêu cầu dưới `/api/ctsv/nen-tang/quan-tri/dong-bo`. Ba API đọc là `GET /tong-quan`, `GET /luot` và `GET /goi/{groupId}`. Hai lệnh ghi là `POST /goi` và `POST /goi/{groupId}/chay-lai`.
- SYNC nằm trong Foundation. [SyncAdminService](../../src/main/java/pbl6/ctsv/foundation/sync/SyncAdminService.java) kiểm `ctsv.sync.manage` qua `AuthzAdminSupport` trước khi xử lý và kiểm lại quyền hiệu lực trong giao dịch. Lệnh chạy và chạy lại dùng `Idempotency-Key`. Chỉ theo dõi nhóm khi nhận `202` và `Location` khớp với `groupId`.

## 4. Cách hệ thống xác định quyền

### 4.1. Phân chia trách nhiệm

| Lớp | Dữ liệu và trách nhiệm |
|---|---|
| L0 · Auth | Xác thực JWT, kiểm `PhienBanToken`, cổng `ctsv.access` và quyền Auth. Các bảng `TaiKhoan`, `VaiTro`, `ChucNang` lưu dữ liệu đăng nhập. |
| L1A · Danh tính CTSV | `nguoi_dung` và `dinh_danh_dang_nhap` liên kết tài khoản đã xác minh với danh tính, hồ sơ cán bộ hoặc sinh viên. Kiểm `dang_hoat_dong` và phiên bản `authz_version`. |
| L1B · Phân quyền CTSV | Foundation quản lý vai trò, quyền, trần, mẫu, lượt cấp trực tiếp, ngoại lệ, phiên bản danh mục và nhật ký. |
| L2 · Phân hệ | Mỗi phân hệ kiểm người được phân công, chủ sở hữu, phạm vi lớp hoặc đơn vị, vòng đời đợt, trạng thái hồ sơ và hành động được phép. |

### 4.2. Danh mục vai trò và quyền hiệu lực

Tại V98, [AuthzSchemaIT](../../src/test/java/pbl6/ctsv/foundation/authz/AuthzSchemaIT.java) đối chiếu **8 vai trò chuẩn, 25 quyền, 29 liên kết trần và 29 liên kết mẫu mặc định** trên toàn hệ thống, gồm Học bổng. Chỉ đếm vai trò có `cach_gan IS NOT NULL`. Số liên kết mẫu có thể thay đổi khi quản trị viên sửa ma trận.

| `vai_tro.ma` | `cach_gan` | `pham_vi_mac_dinh` | Phạm vi áp dụng | Điều kiện định danh | Bảo vệ |
|---|---|---|---|---|:-:|
| `admin_ctsv` | `GAN_TRUC_TIEP` | `TOAN_TRUONG` | Chỉ `CTSV` | Không bắt buộc `staffId` | `true` |
| `pho_hieu_truong` | `GAN_TRUC_TIEP` | `TOAN_TRUONG` | Một trong bốn phân hệ nghiệp vụ | Bắt buộc `staffId != null` | `false` |
| `pho_truong_phong` | `GAN_TRUC_TIEP` | `TOAN_TRUONG` | Một trong bốn phân hệ nghiệp vụ | Bắt buộc `staffId != null` | `false` |
| `cv_ctsv` | `GAN_TRUC_TIEP` | `TOAN_TRUONG` | Một trong bốn phân hệ nghiệp vụ | Bắt buộc `staffId != null` | `false` |
| `khoa` | `SUY_DIEN_DONG` | `DON_VI` | Suy từ bảng phân công L2 | `staffId != null` | `false` |
| `gvcn` | `SUY_DIEN_DONG` | `LOP` | Suy từ bảng phân công L2 | `staffId != null` | `false` |
| `lop_truong` | `SUY_DIEN_DONG` | `LOP` | Suy từ bảng phân công L2 | `studentId != null` | `false` |
| `sinh_vien` | `SUY_DIEN_DONG` | `CA_NHAN` | Suy từ vòng đời đợt / hồ sơ L2 | `studentId != null` | `false` |

- **Vai trò cấp trực tiếp.** [PermissionResolver](../../src/main/java/pbl6/ctsv/foundation/authz/PermissionResolver.java) xét từng lượt cấp chuẩn còn hiệu lực (`la_grant_chuan = 1`). Lấy giao của trần và mẫu trong đúng phân hệ, loại vai trò hoặc quyền đã tắt rồi trừ `DENY` của lượt cấp đó. Quyền hiệu lực là hợp của các kết quả. Một cán bộ có thể kiêm `cv_ctsv` và `pho_truong_phong` trên cùng phân hệ.
- **Vai trò động.** Bốn vai trò `khoa`, `gvcn`, `lop_truong`, `sinh_vien` được suy ra từ dữ liệu L2. Không ghi lượt cấp trực tiếp cho các vai trò này hoặc tạo khóa ngoại từ bảng phân công đến `dbo.vai_tro`.
- **Mã phân hệ.** `SubsystemCode` gồm `MGHP`, `HOC_BONG`, `SHCN`, `DRL`. `GrantModuleCode` có thêm `CTSV`. Luôn chỉ định mã cụ thể, không dùng ký tự đại diện.
- **Quyền tệp.** Trong 5 mã `ctsv.*`, chỉ ba quyền ở mục 1 có thể xuất hiện trong `platformPermissions`. Hai quyền `ctsv.files.uploadDocument` và `ctsv.files.uploadEvidence` chỉ có hiệu lực tại phân hệ có trần và mẫu tương ứng.

## 5. Tích hợp backend và frontend

### 5.1. Nhận diện người gọi và kiểm quyền

[AuthzEntryFilter](../../src/main/java/pbl6/ctsv/foundation/authz/AuthzEntryFilter.java) chuẩn hóa đường dẫn, kiểm L0 và L1A rồi gắn danh tính vào yêu cầu. [AuthzWebAdvice](../../src/main/java/pbl6/ctsv/foundation/authz/AuthzWebAdvice.java) gắn `Cache-Control: no-store, private`, `Vary: Authorization` và `X-Authz-Revision`. Phiên bản quyền có dạng `c<catalogVersion>-u<userAuthzVersion>`.

| Nhóm API | Đường dẫn qua bộ lọc | Header được công bố qua CORS |
|---|---|---|
| Nền tảng | `GET /api/ctsv/nen-tang/toi/quyen-han` và `/api/ctsv/nen-tang/quan-tri/**` | [FoundationConfiguration](../../src/main/java/pbl6/ctsv/foundation/web/FoundationConfiguration.java) công bố `ETag`, `Location`, `X-Authz-Revision`, `Idempotency-Replayed`. |
| Phân hệ | `/api/ctsv/{phan-he}/{vung}/**` với phân hệ `mghp`, `hoc-bong`, `shcn`, `drl` và vùng `ca-nhan`, `lop`, `don-vi`, `quan-ly` | [AuthzConfiguration](../../src/main/java/pbl6/ctsv/foundation/authz/AuthzConfiguration.java) công bố thêm `Content-Disposition`. |

Các API Auth, Foundation P03/P04 và đường dẫn cũ của phân hệ giữ cơ chế kiểm quyền riêng. Khi tích hợp mới, dùng các giao diện công khai trong `pbl6.ctsv.foundation.api`. Phân hệ không import lớp nội bộ, entity hoặc repository của Foundation, cũng không tự đọc bảng phân quyền hoặc sửa `nguoi_dung`.

| Giao diện | Cách dùng |
|---|---|
| [FoundationAuthzRequestContext](../../src/main/java/pbl6/ctsv/foundation/api/FoundationAuthzRequestContext.java) | Gọi `requireIdentity(request)` để nhận `userId`, `studentId`, `staffId`. Không lấy danh tính người thao tác từ body. |
| [FoundationAuthzPort](../../src/main/java/pbl6/ctsv/foundation/api/FoundationAuthzPort.java) | Dùng `checkPlatformPermission` cho tác vụ nền tảng bên ngoài Foundation, `checkManagement` cho quản lý phân hệ và `checkDynamic` cho vai trò động. Dùng `resolveManagementPermissions` hoặc `resolveDynamicRolePermissions` khi cần tập quyền. |
| [SubsystemContextualRoleContributor](../../src/main/java/pbl6/ctsv/foundation/api/SubsystemContextualRoleContributor.java) | Cài đặt `subsystem()` và `findDynamicRoles(identity)` cho phân hệ có vai trò theo ngữ cảnh. Tác vụ nền tảng không cần đăng ký SPI. |

### 5.2. Vai trò động và phạm vi bản ghi

Đăng ký một Spring bean cho mỗi phân hệ tham gia SPI. Mỗi vai trò trả tối đa một `DynamicRolePresence(scope, roleCode, mode)`, tối đa bốn vai trò theo bảng ở mục 4.2. Foundation gọi tuần tự ngoài giao dịch và cô lập lỗi vào `degradedModules[]`.

Theo mẫu [DrlContextualRoleContributor](../../src/main/java/pbl6/ctsv/drl/authz/DrlContextualRoleContributor.java), tạo `JdbcTemplate` nội bộ với `setQueryTimeout(2)`, không đăng ký bean thứ hai. Để xác định vùng cá nhân, kiểm `studentId` và bộ nhớ đệm vòng đời đợt 30 giây. Gọi `invalidateAfterCommit()` sau khi mở hoặc công bố đợt. Không quét bảng hồ sơ cá nhân khi tải quyền ban đầu.

**Vùng quản lý.** Gọi `checkManagement(userId, subsystem, permissionCode)` trước khi tìm bản ghi đích. Nếu bị từ chối, trả `403` theo quyết định của Foundation. Nếu không tìm thấy bản ghi, trả `404`. Kiểm tiếp vòng đời đợt và trạng thái nghiệp vụ trước khi ghi.

**Chi tiết vùng động**

1. Kiểm định danh tối thiểu. Vùng cá nhân cần `studentId`, vùng đơn vị cần `staffId`, vùng lớp cần ít nhất một trong hai. Thiếu định danh trả `403 PERMISSION_DENIED`.
2. Kiểm `isPermissionActive` và `isRoleActive` trên các vai trò ứng viên trong bộ nhớ. Nếu công tắc chặn chức năng, trả `403 FEATURE_DISABLED_BY_KILLSWITCH`.
3. Tìm bản ghi theo khóa chính, đối chiếu chủ sở hữu hoặc phân công L2 và kiểm đợt. Trả cùng lỗi `404 RESOURCE_NOT_FOUND` nếu bản ghi không tồn tại, ngoài phạm vi hoặc thuộc đợt `KHOI_TAO`.
4. Gọi `checkDynamic` trên vai trò khớp. Đọc theo quyền ở đợt `DANG_MO` hoặc `DA_HOAN_TAT`. Trạng thái `HISTORY_ONLY` chỉ giữ các quyền có `chi_doc = 1`. Endpoint ghi vẫn phải chặn bằng `403 ROUND_READ_ONLY` khi đợt chỉ đọc.
5. Kiểm trạng thái nghiệp vụ. Với lệnh ghi có kiểm phiên bản, xác nhận `If-Match`, cập nhật có điều kiện theo `rowversion` và ghi nhật ký trong cùng giao dịch.

**Danh sách vùng động.** Áp dụng hai bước đầu, sau đó xác minh còn ít nhất một vai trò hợp lệ được `checkDynamic` cho phép. Nếu tư cách truy cập đã mất, trả `403 PERMISSION_REVOKED_OR_CHANGED`. Giới hạn truy vấn trong phạm vi L2 của các vai trò đạt quyền trước khi phân trang. Bộ lọc ngoài phạm vi hoặc đợt `KHOI_TAO` trả `items: []` và `allowedActions: []`.

### 5.3. Phản hồi API và xử lý lỗi

- Truyền khóa `bigint` dưới dạng chuỗi JSON và thời gian theo ISO-8601 UTC. Giới hạn trang ở 100 dòng. Lấy ngữ cảnh từ URL, không gửi `X-Active-Role`.
- Với API yêu cầu `If-Match`, gửi nguyên ETag mạnh gồm cả dấu ngoặc kép. Từ chối `*` và ETag yếu. Khi dữ liệu đã đổi, tải lại để đối chiếu trước khi ghi tiếp.
- Với API dùng `Idempotency-Key`, dùng UUID v4 chữ thường cho mỗi ý định tạo mới. Giữ biên nhận tối thiểu 24 giờ, không lưu kết quả `5xx`. Header `Idempotency-Replayed` cho biết kết quả có được trả lại từ biên nhận hay không. Tạo lô dùng `requestId` từng dòng như mục 2.4.
- Trả lỗi AUTHZ dưới dạng `application/problem+json`. Giữ `type`, `title`, `status`, `detail`, `instance`, `errorCode`, `authzAction`, `traceId`, `timestamp` và `errors[]` khi có lỗi trường. Phân hệ tạo `ProblemDetail` theo `decision.errorCode()` và `decision.authzAction()`.

| HTTP | `errorCode` tiêu chuẩn | `authzAction` | Cách xử lý |
|---:|---|---|---|
| `401` | `TOKEN_MISSING`, `TOKEN_EXPIRED`, `TOKEN_REVOKED`, `UNAUTHENTICATED` | `RELOGIN` | Mất/hết phiên L0 → làm mới token hoặc đăng nhập lại |
| `403` | `ACCOUNT_DISABLED` | `RELOGIN` | Danh tính CTSV bị khóa, buộc đăng xuất |
| `403` | `FEATURE_DISABLED_BY_KILLSWITCH`, `PERMISSION_REVOKED_OR_CHANGED` | `RELOAD_CAPABILITIES` | Giữ phiên và tải lại quyền |
| `403` | `CTSV_ACCESS_DENIED`, `PERMISSION_DENIED`, `ROUND_READ_ONLY`, `ACTION_FORBIDDEN_IN_STATE` | `NONE` | Thiếu quyền hoặc sai trạng thái nghiệp vụ → giữ phiên, hiện lỗi |
| `404` | `RESOURCE_NOT_FOUND` | `NONE` | Không tồn tại, ngoài phạm vi L2 hoặc thuộc đợt `KHOI_TAO` (anti-IDOR) |
| `428`/`400`/`412` | `PRECONDITION_REQUIRED` / `INVALID_PRECONDITION_HEADER` / `ETAG_MISMATCH` | `NONE` | Thiếu `If-Match`, gửi `*`/`W/`, hoặc phiên bản cũ |
| `409` | `IDEMPOTENCY_KEY_REUSED`, `IDEMPOTENCY_IN_PROGRESS` | `NONE` | Trùng `Idempotency-Key` khác payload hoặc đang xử lý |
| `503` | `DEPENDENCY_UNAVAILABLE` | `NONE` | Tạm thời không thể xác minh quyền, chặn thao tác |

### 5.4. Tải quyền và điều hướng

1. Sau đăng nhập, [authzStore.ts](../../frontend/src/shared/authz/authzStore.ts) gọi [API quyền hiện tại](../../src/main/java/pbl6/ctsv/foundation/authz/AuthzBootstrapController.java) tại `GET /api/ctsv/nen-tang/toi/quyen-han`. [Kết quả](../../frontend/src/shared/authz/authzTypes.ts) gồm `authzRevision`, `identity`, `authFunctions`, `platformPermissions`, `managementPermissions`, `contextualAreas` và `degradedModules`. Không gọi thử từng phân hệ khi đăng nhập.
2. Dùng `apiJson` và `downloadBlob` trong [http.ts](../../frontend/src/shared/api/http.ts). Tải lại quyền khi nhận `403 RELOAD_CAPABILITIES` với khoảng chờ 5 giây, khi `X-Authz-Revision` thay đổi hoặc khi quay lại cửa sổ với giới hạn một lần mỗi 30 giây.
3. Dùng [adminPaths.mjs](../../frontend/src/shared/authz/adminPaths.mjs) cho các đường dẫn quản trị. Tải màn hình khi được mở, hiển thị hành động theo `allowedActions[]`. Với phân hệ lỗi, cho phép thử lại và giữ các phân hệ khác hoạt động.
4. Để thêm vùng nghiệp vụ, khai báo mô-đun theo [drlModule.tsx](../../frontend/src/features/drl/drlModule.tsx) và đăng ký tại [areaRegistry.tsx](../../frontend/src/app/navigation/areaRegistry.tsx). Các màn hình chưa chuyển đổi tiếp tục dùng [LegacyAdapter](../../frontend/src/app/legacy/LegacyAdapter.tsx) theo điều hướng hiện có.

## 6. Thay đổi danh mục và cơ sở dữ liệu

- **Giữ nguyên lịch sử Flyway.** Các mốc AUTHZ gồm [V60](../../src/main/resources/db/migration/V60__authz_m1_schema.sql), [V61](../../src/main/resources/db/migration/V61__authz_m2_standby_catalogue.sql), [V66](../../src/main/resources/db/migration/V66__authz_remove_unused_aux_permissions.sql), [V79](../../src/main/resources/db/migration/V79__authz_m2_finalize.sql) và [V98](../../src/main/resources/db/migration/V98__authz_m3_users.sql). Đồng bộ `main` và kiểm tra các migration trên nhánh làm việc trước khi cấp số mới. Giữ nguyên SQL, checksum và version đã áp dụng.
- **Khi nâng lên V98**, kiểm tra email trùng sau khi bỏ khoảng trắng đầu cuối và chuyển về chữ thường. Migration dừng nếu phát hiện trùng. Đối chiếu đúng chủ sở hữu trước khi xử lý. V98 cho phép nhiều email `NULL`, giữ duy nhất với email có giá trị, đổi tên hiển thị vai trò và thêm `ctsv.users.manage` vào danh mục, trần và mẫu.

### Đăng ký quyền cho phân hệ

1. Chọn tiền tố `mghp`, `hocbong`, `shcn` hoặc `drl` theo phân hệ. Chỉ khai báo quyền có nghiệp vụ tương ứng, ví dụ `drl.round.read` hoặc `drl.record.review`.
2. Trong giao dịch, lấy khóa độc quyền `ctsv:authz:admin-ctsv-guard` bằng `sp_getapplock` với chủ sở hữu `Transaction`. Khóa dòng `dbo.authz_catalog_meta` có `id = 1` bằng `UPDLOCK, HOLDLOCK` trước khi thay đổi danh mục.
3. Thêm quyền vào `dbo.quyen`. Đặt `chi_doc = 1` cho quyền chỉ đọc và `la_quyen_bao_ve = 0` cho quyền nghiệp vụ thông thường.
4. Gắn trần trong `dbo.vai_tro_tran_quyen` theo vai trò, quyền, phân hệ áp dụng và phạm vi yêu cầu. Phạm vi phải bằng `vai_tro.pham_vi_mac_dinh`. Quyền nghiệp vụ có `la_bat_buoc = 0`. Chỉ `admin_ctsv` được gắn với `CTSV`.
5. Ghi các quyền bật mặc định vào `dbo.vai_tro_quyen`. Khóa ngoại bốn cột bảo đảm mẫu nằm trong trần. Tăng `catalog_version` và đặt `updated_at = SYSUTCDATETIME()` trong cùng giao dịch. Danh mục trong bộ nhớ được nạp lại sau khi ghi thành công và làm mới định kỳ 30 giây.

Giữ chỉ mục duy nhất `UX_pqnd_user_role_module_indefinite` cho lượt cấp vô thời hạn theo người dùng, vai trò và phân hệ. Với bảng phân công L2, tạo chỉ mục lọc `WHERE <cot_phu_trach> IS NOT NULL` và ghi tường minh điều kiện này trong truy vấn SPI. Khi đổi ánh xạ JPA, cập nhật [danh mục entity](persistence-entity-inventory.md) theo [quy ước persistence](persistence.md) và kiểm `ddl-auto=validate`.

## 7. Kiểm tra trước khi bàn giao

| Phạm vi | Kết quả cần kiểm |
|---|---|
| Điều hướng | Đủ ba quyền nền có ba mục. Không lặp menu Auth. Thu hồi quyền làm mất mục tương ứng và chặn URL trực tiếp. |
| Tài khoản | Bảng mở trước chi tiết. URL rỗng xử lý theo mục 2.5. Không sửa được tài khoản gốc qua CTSV. Dữ liệu cũ bị từ chối khi gửi ETag hết hiệu lực. |
| Tạo lô | Chỉ gửi dòng đủ điều kiện. Kiểm lô trên 100 người, xung đột hồ sơ và đối chiếu sau khi mất phản hồi. |
| Phân quyền | Người chỉ có quyền phân quyền vẫn chọn được người để cấp vai trò. Kiểm quyền bắt buộc, ngoại lệ từng lượt cấp và nhật ký. |
| Đồng bộ | Kiểm đủ quyền, bị chặn riêng và thiếu quyền. Kiểm `403`, `authzAction` và biên nhận điều phối. |
| Phân hệ | Kiểm danh sách và chi tiết ngoài phạm vi, đợt chỉ đọc, quyền bị thu hồi, lỗi SPI và việc tải lại quyền. |
| Dữ liệu | Kiểm trần, mẫu, phiên bản danh mục, khóa, nhật ký và khả năng hoàn tác trên DB test riêng. |

Khi kiểm trình duyệt, phân biệt API giả lập và ứng dụng thật trên DEV. Chỉ thực hiện thao tác ghi với dữ liệu thử được phép theo [hướng dẫn DEV](../../tools/dev/authz/README.md).
