# Bàn giao Phân quyền Dùng chung CTSV (`AUTHZ`)

> **Mốc áp dụng:** Hạ tầng `AUTHZ` hoàn tất tại nền Flyway `V79` (`V60`/`V61`/`V66`/`V79`; danh mục chuẩn `8 vai trò / 19 quyền / 22 trần / 22 mẫu`; nhánh `main` hiện đã có thêm `V80`–`V81` của SHCN Phase 2 nên migration mở rộng tiếp theo đánh số từ `V82+` sau Cổng Git). Tài liệu này là ngữ cảnh tích hợp độc lập trong repo `ctsv/` dành cho lập trình viên và AI coding agent của khối `SYNC` cùng 4 phân hệ (`DRL`, `MGHP`, `HOC_BONG`, `SHCN`).
> **Lưu ý:** Tài liệu này là chuẩn vận hành hiện hành, thay thế 2 bản phân tích/thiết kế nháp ngày 29/11/2026 trong `docs/shared/` (`auth-foundation-role-permission-analysis-20261129.md`, `centralized-rbac-technical-design-20261129.md`). Hướng dẫn bootstrap DEV cục bộ xem tại [tools/dev/authz/README.md](../../tools/dev/authz/README.md).

---

## 0. Hai đường tích hợp & tương thích ngược

| Đường tích hợp | Đối tượng áp dụng | Thành phần chạm tới | Tương thích cũ |
|---|---|---|---|
| **Đường A — Nền tảng** | `SYNC` (và tác vụ quản trị nền tảng CTSV) | API `/api/ctsv/nen-tang/quan-tri/**` · `FoundationAuthzRequestContext` + `checkPlatformPermission` · FE `/quan-tri/dong-bo` theo `platformPermissions` (`ctsv.sync.manage`) | Không cần SPI, không đụng `areaRegistry.tsx` |
| **Đường B — 4 Phân hệ** | `DRL`, `MGHP`, `HOC_BONG`, `SHCN` | DB migration tiếp theo sau Cổng Git (`V82+`: `quyen`, `vai_tro_tran_quyen`, `vai_tro_quyen`, Filtered Index L2) · BE `FoundationAuthzPort` + 1 Spring bean `SubsystemContextualRoleContributor` · FE `areaRegistry.tsx` + `allowedActions[]` | Phân hệ chưa cắt chuyển chạy song song qua [LegacyAdapter.tsx](../../frontend/src/app/legacy/LegacyAdapter.tsx) và đường API cũ mà không vỡ |

Màn hình quản trị `/quan-tri/phan-quyen` (20 API tại [AuthzAdminController.java](../../src/main/java/pbl6/ctsv/foundation/authz/admin/AuthzAdminController.java) và [AuthzIdentityAdminController.java](../../src/main/java/pbl6/ctsv/foundation/authz/admin/AuthzIdentityAdminController.java)) đọc động theo danh mục DB — phân hệ mới chỉ cần seed danh mục ở migration tiếp theo (`V82+`) là tự quản trị được cấp quyền, mẫu vai trò, tắt khẩn cấp và nhật ký mà **không sửa lõi Foundation hay FE quản trị**.

---

## 1. Kiến trúc 3 lớp (`L0 → L1A → L1B`) & 8 vai trò chuẩn

| Lớp | Trách nhiệm | Bảng / Nguồn dữ liệu |
|---|---|---|
| **L0 — Auth** | Xác thực JWT, `PhienBanToken`, cổng vào `ctsv.access` và quyền tài khoản `auth.accounts.manage`, `auth.rbac.read` | `TaiKhoan`, `VaiTro`, `ChucNang` (cấm lưu vai trò/quyền nghiệp vụ phân hệ ở L0) |
| **L1A — Định danh** | Hồ sơ người dùng CTSV (`userId`, `staffId`, `studentId`), trạng thái `dang_hoat_dong`, `authz_version` | `dbo.nguoi_dung`, `dbo.dinh_danh_dang_nhap` (đã xác minh), `dbo.can_bo`, `dbo.sinh_vien` |
| **L1B — Phân quyền nền** | Danh mục 8 vai trò, `quyen`, trần `vai_tro_tran_quyen`, mẫu `vai_tro_quyen`, bản cấp chuẩn `la_grant_chuan = 1`, ngoại lệ `DENY`, audit | `dbo.vai_tro`, `dbo.quyen`, `dbo.vai_tro_tran_quyen`, `dbo.vai_tro_quyen`, `dbo.phan_quyen_nguoi_dung`, `dbo.phan_quyen_nguoi_dung_tu_choi`, `dbo.authz_catalog_meta`, `dbo.nhat_ky_phan_quyen` |
| **L2 — Phân hệ** | Phân công đợt/đơn vị/lớp, sở hữu hồ sơ cá nhân, vòng đời đợt, trạng thái bàn giao, `allowedActions[]` | Bảng nghiệp vụ riêng của từng phân hệ |

### 8 vai trò chuẩn ([V61](../../src/main/resources/db/migration/V61__authz_m2_standby_catalogue.sql), [V79](../../src/main/resources/db/migration/V79__authz_m2_finalize.sql))

| `vai_tro.ma` | `cach_gan` | `pham_vi_mac_dinh` | `GrantModuleCode` hợp lệ | Điều kiện định danh | Bảo vệ |
|---|---|---|---|---|:-:|
| `admin_ctsv` | `GAN_TRUC_TIEP` | `TOAN_TRUONG` | Chỉ `CTSV` *(không phủ 4 phân hệ)* | Không bắt buộc `staffId` | `true` |
| `pho_hieu_truong` | `GAN_TRUC_TIEP` | `TOAN_TRUONG` | `MGHP \| HOC_BONG \| SHCN \| DRL` *(cấm `CTSV`)* | Bắt buộc `staffId != null` | `false` |
| `pho_truong_phong` | `GAN_TRUC_TIEP` | `TOAN_TRUONG` | `MGHP \| HOC_BONG \| SHCN \| DRL` *(cấm `CTSV`)* | Bắt buộc `staffId != null` | `false` |
| `cv_ctsv` | `GAN_TRUC_TIEP` | `TOAN_TRUONG` | `MGHP \| HOC_BONG \| SHCN \| DRL` *(cấm `CTSV`)* | Bắt buộc `staffId != null` | `false` |
| `khoa` | `SUY_DIEN_DONG` | `DON_VI` | Suy từ bảng phân công L2 | `staffId != null` | `false` |
| `gvcn` | `SUY_DIEN_DONG` | `LOP` | Suy từ bảng phân công L2 | `staffId != null` | `false` |
| `lop_truong` | `SUY_DIEN_DONG` | `LOP` | Suy từ bảng phân công L2 | `studentId != null` | `false` |
| `sinh_vien` | `SUY_DIEN_DONG` | `CA_NHAN` | Suy từ vòng đời đợt / hồ sơ L2 | `studentId != null` | `false` |

**Công thức quyền hiệu lực ([PermissionResolver.java](../../src/main/java/pbl6/ctsv/foundation/authz/PermissionResolver.java)):**
- **Cấp trực tiếp:** Hợp (`UNION`) trên mọi bản cấp chuẩn (`la_grant_chuan = 1`) đang hiệu lực của cùng `moduleCode`: `(vai_tro_tran_quyen ∩ vai_tro_quyen ∩ role.active ∩ perm.active) \ DENY(grantId)`.
- Từ `V79`, một cán bộ **được kiêm nhiều vai trò trực tiếp cùng lúc trên cùng phân hệ** (ví dụ `cv_ctsv` + `pho_truong_phong`); cột `mac_dinh_chan` đã bị bỏ hẳn, chỉ dùng `DENY` thủ công theo từng `grantId`.
- **Không có ký hiệu wildcard `'*'`** ở mã quyền hay mã phân hệ. Hai enum tách biệt: `SubsystemCode` (`MGHP | HOC_BONG | SHCN | DRL`) và `GrantModuleCode` (thêm `CTSV`).

**4 quyền `ctsv.*` hiện có trong `dbo.quyen` (sau [V66](../../src/main/resources/db/migration/V66__authz_remove_unused_aux_permissions.sql)):**
- `ctsv.roles.manage` (`chi_doc = 0`, `la_quyen_bao_ve = 1`, `la_bat_buoc = 1` trên `admin_ctsv`/`CTSV` — khóa cứng bất biến).
- `ctsv.sync.manage` (`chi_doc = 0`, `la_quyen_bao_ve = 0` trên `admin_ctsv`/`CTSV` — mở `/quan-tri/dong-bo`, có thể `DENY` riêng).
- `ctsv.files.uploadDocument` & `ctsv.files.uploadEvidence` (`chi_doc = 0`, `la_quyen_bao_ve = 0`) — quyền nền có sẵn để các phân hệ tái sử dụng bằng cách bind vào `vai_tro_tran_quyen` theo đúng `ma_phan_he_ap_dung` (ví dụ `DRL` đã bind `uploadDocument` cho `cv_ctsv`; `MGHP`/`HOC_BONG` có thể bind `uploadEvidence` cho `sinh_vien`).

---

## 2. Ranh giới trách nhiệm & đường dẫn qua `AuthzEntryFilter`

| Hạng mục | `Foundation` (L1) | `SYNC` / 4 Phân hệ (L2) |
|---|---|---|
| Kiểm L0 (`JWT`, `PhienBanToken`, `ctsv.access`) + L1A (`dang_hoat_dong = 1`) + nạp `UserIdentity` | Sở hữu tập trung tại [AuthzEntryFilter.java](../../src/main/java/pbl6/ctsv/foundation/authz/AuthzEntryFilter.java) | Chỉ đọc `FoundationAuthzRequestContext.requireIdentity(req)` |
| Gắn `Cache-Control: no-store, private`, `Vary: Authorization`, `X-Authz-Revision` | Tự động tại [AuthzWebAdvice.java](../../src/main/java/pbl6/ctsv/foundation/authz/AuthzWebAdvice.java) (0 SQL) | Không tự gắn header `X-Authz-Revision` |
| RAM Catalog (1 node, lazy load, reload `afterCommit`, tự làm mới 30s), Kill-switch, `DENY`, Role Ceiling | Sở hữu tập trung (`FoundationAuthzPort`) | Không tự đọc `vai_tro_quyen`/`phan_quyen_nguoi_dung` |
| Bootstrap `GET /api/ctsv/nen-tang/toi/quyen-han`, cô lập lỗi SPI (`degradedModules[]`), chiếu `HISTORY_ONLY` | Sở hữu tập trung tại [AuthzBootstrapController.java](../../src/main/java/pbl6/ctsv/foundation/authz/AuthzBootstrapController.java) | Chỉ cài đặt `SubsystemContextualRoleContributor` |
| Kiểm sở hữu bản ghi đích, lọc đợt `KHOI_TAO`, vòng đời `DANG_MO`/`DA_HOAN_TAT`, `allowedActions[]`, masking dữ liệu nhạy cảm | Không can thiệp | Bắt buộc kiểm ở từng endpoint nghiệp vụ |

**Prefix URL đi qua `AuthzEntryFilter` (fail-closed, chuẩn hóa percent-encoding và matrix params):**
- `GET /api/ctsv/nen-tang/toi/quyen-han` (Bootstrap đơn nhất) và `/api/ctsv/nen-tang/quan-tri/**` (Quản trị phân quyền `/phan-quyen/**` và Đồng bộ `/dong-bo/**`) — CORS cấu hình tại [FoundationConfiguration.java](../../src/main/java/pbl6/ctsv/foundation/web/FoundationConfiguration.java) expose `ETag`, `Location`, `X-Authz-Revision`, `Idempotency-Replayed` *(không expose `Content-Disposition`)*.
- `/api/ctsv/{mghp|hoc-bong|shcn|drl}/{ca-nhan|lop|don-vi|quan-ly}/**` (4 vùng tác nghiệp) — CORS cấu hình tại [AuthzConfiguration.java](../../src/main/java/pbl6/ctsv/foundation/authz/AuthzConfiguration.java) expose đầy đủ 5 header: `ETag`, `Location`, `X-Authz-Revision`, `Idempotency-Replayed`, `Content-Disposition`.
- **Đường cũ không bị chặn:** `/api/xac-thuc/**`, `/api/ctsv/nen-tang/ho-so-nguon`, `/api/ctsv/nen-tang/toi/quyen-giao-dien`, `/api/ctsv/mghp/<legacy>`, `/api/shcn/**`, `/api/hoc-bong/**` giữ nguyên hành vi cũ cho tới khi từng phân hệ chuyển đổi.

---

## 3. Hợp đồng Backend (`pbl6.ctsv.foundation.api`)

Mọi module ngoài `foundation` **chỉ được import** 3 kiểu công khai trong package `pbl6.ctsv.foundation.api` (cấm import `pbl6.ctsv.foundation.authz.*`):

```java
// 1. Lấy định danh đã qua AuthzEntryFilter — FoundationAuthzRequestContext.java
UserIdentity identity = FoundationAuthzRequestContext.requireIdentity(request); // (userId, studentId, staffId)

// 2. Cổng kiểm quyền runtime — FoundationAuthzPort.java
AuthorizationDecision checkPlatformPermission(long userId, String permissionCode);
EffectivePermissionView resolveManagementPermissions(long userId, SubsystemCode subsystem);
AuthorizationDecision checkManagement(long userId, SubsystemCode subsystem, String permissionCode);
EffectivePermissionView resolveDynamicRolePermissions(DynamicRoleCode role, SubsystemCode subsystem);
AuthorizationDecision checkDynamic(DynamicRoleCode role, SubsystemCode subsystem, String permissionCode);
boolean isPermissionActive(String permissionCode);
boolean isRoleActive(DynamicRoleCode role);
// AuthorizationDecision(boolean allowed, DenialReason reason, String errorCode, String authzAction)

// 3. SPI vai trò động (1 Spring bean/phân hệ) — SubsystemContextualRoleContributor.java
SubsystemCode subsystem(); // MGHP | HOC_BONG | SHCN | DRL
List<DynamicRolePresence> findDynamicRoles(UserIdentity identity);
// DynamicRolePresence(DynamicScope scope, DynamicRoleCode roleCode, AccessMode mode)
```

Chữ ký đầy đủ tại [FoundationAuthzPort.java](../../src/main/java/pbl6/ctsv/foundation/api/FoundationAuthzPort.java), [FoundationAuthzRequestContext.java](../../src/main/java/pbl6/ctsv/foundation/api/FoundationAuthzRequestContext.java) và [SubsystemContextualRoleContributor.java](../../src/main/java/pbl6/ctsv/foundation/api/SubsystemContextualRoleContributor.java).

### 3.1 Đường A — Khối nền tảng (`SYNC`)

1. Đặt toàn bộ endpoint đồng bộ dưới `/api/ctsv/nen-tang/quan-tri/dong-bo/**` để tự động đi qua `AuthzEntryFilter`, CORS và `X-Authz-Revision`.
2. Đọc `identity = FoundationAuthzRequestContext.requireIdentity(request)` và gọi `foundationAuthzPort.checkPlatformPermission(identity.userId(), "ctsv.sync.manage")`.
3. Nếu `!decision.allowed()`, trả `403 application/problem+json` mang đúng `decision.errorCode()` và `decision.authzAction()` (xem §3.3). Không cần viết SPI contributor.

### 3.2 Đường B — 4 Phân hệ (`DRL`, `MGHP`, `HOC_BONG`, `SHCN`)

**Cài đặt SPI Contributor — đối chiếu mẫu sống [DrlContextualRoleContributor.java](../../src/main/java/pbl6/ctsv/drl/authz/DrlContextualRoleContributor.java):**
- Đăng ký đúng **1 Spring bean (`@Component` hoặc `@Bean`)** mỗi phân hệ; trả tối đa 4 `DynamicRolePresence` khớp đúng trần phạm vi (`SINH_VIEN → CA_NHAN`, `LOP_TRUONG`/`GVCN → LOP`, `KHOA → DON_VI`).
- **0 truy vấn bảng hồ sơ cá nhân (~20.000 dòng/đợt) cho `CA_NHAN`:** chỉ kiểm `identity.studentId() != null` kết hợp cache vòng đời đợt nội bộ (TTL 30s + gọi `invalidateAfterCommit()` sau khi mở/công bố đợt).
- Khởi tạo `JdbcTemplate` nội bộ riêng với `setQueryTimeout(2)` (không đăng ký `@Bean JdbcTemplate` thứ 2). Foundation gọi SPI tuần tự ngoài transaction và tự cô lập lỗi/timeout vào `degradedModules[]`.
- Khi contributor trả `AccessMode.HISTORY_ONLY`, Foundation tự chiếu chỉ còn các quyền có `chi_doc = 1` ở bootstrap; tại endpoint ghi, phân hệ **vẫn bắt buộc chặn** với `403 ROUND_READ_ONLY`.

**Quy tắc kiểm quyền 5 bước trên 3 dạng endpoint phân hệ (chống IDOR):**

| Dạng endpoint | Thứ tự kiểm bắt buộc |
|---|---|
| **A. Vùng `/quan-ly/**`** | 1) `checkManagement(userId, subsystem, perm)` → lỗi trả `403` theo `decision` · 2) PK Seek bản ghi đích (thiếu → `404`) · 3) Kiểm vòng đời đợt & mốc trạng thái (`403 ROUND_READ_ONLY` / `ACTION_FORBIDDEN_IN_STATE`) · 4) Nếu ghi: kiểm strong `If-Match` (`428`/`400`/`412`), CAS `rowversion` và ghi audit cùng transaction. |
| **B. Chi tiết vùng động `/{id}`** (`/ca-nhan`, `/lop`, `/don-vi`) | 1) Kiểm định danh tối thiểu (`CA_NHAN`: `studentId != null`; `DON_VI`: `staffId != null`; `LOP`: `studentId != null \|\| staffId != null`; thiếu → `403 PERMISSION_DENIED`) · 2) Kill-switch RAM (`0 SQL`): `isPermissionActive(perm)` + `isRoleActive(...)` ứng viên vùng (tắt → `403 FEATURE_DISABLED_BY_KILLSWITCH`, `RELOAD_CAPABILITIES`) · 3) PK Seek đích + sở hữu/phân công L2 + lọc đợt `DANG_MO \| DA_HOAN_TAT` (không tồn tại, ngoài phạm vi, hoặc thuộc đợt `KHOI_TAO` → **`404 RESOURCE_NOT_FOUND`** đồng nhất) · 4) `checkDynamic` trên vai trò khớp + kiểm vòng đời (`GET` mở `DANG_MO`/`DA_HOAN_TAT`, lệnh ghi đòi `DANG_MO` → `403 ROUND_READ_ONLY`) + mốc trạng thái · 5) Nếu ghi: `If-Match` + CAS `rowversion` + audit nguyên tử. |
| **C. Collection vùng động** | 1) Bước 1 & 2 của dạng B · 2) Kiểm người dùng còn tư cách vùng và ít nhất 1 vai trò khớp vượt qua `checkDynamic` (mất hết → `403 PERMISSION_REVOKED_OR_CHANGED`, `RELOAD_CAPABILITIES`) · 3) Giao cứng bộ lọc query với phạm vi L2 của đúng vai trò đã đạt (tham số ngoài phạm vi hoặc đợt `KHOI_TAO` → `items: []`, `allowedActions: []`) · 4) Phân trang `size <= 100` dùng Covering/Filtered Index. |

### 3.3 Chuẩn lỗi RFC 7807 `ProblemDetail`, `authzAction` & quy ước wire

Mọi response lỗi trả `Content-Type: application/problem+json` gồm `type` (`https://ctsv.dut.udn.vn/errors/<kebab-code>`), `title`, `status`, `detail`, `instance`, `errorCode`, `authzAction`, `traceId`, `timestamp` (thêm `errors[]` cho `400`/`422`). Module ngoài tự tạo `ProblemDetail` từ `decision.errorCode()` và `decision.authzAction()` (không import `AuthzWebAdvice.AuthzException`); `AuthzWebAdvice` vẫn tự gắn `X-Authz-Revision: c<catalogVersion>-u<userAuthzVersion>`.

| HTTP | `errorCode` tiêu chuẩn | `authzAction` | Ý nghĩa & phản ứng phía FE |
|---:|---|---|---|
| `401` | `TOKEN_MISSING`, `TOKEN_EXPIRED`, `TOKEN_REVOKED`, `UNAUTHENTICATED` | `RELOGIN` | Mất/hết phiên L0 → làm mới token hoặc đăng nhập lại |
| `403` | `ACCOUNT_DISABLED` | `RELOGIN` | Tài khoản bị khóa mềm L1A → buộc đăng xuất |
| `403` | `FEATURE_DISABLED_BY_KILLSWITCH`, `PERMISSION_REVOKED_OR_CHANGED` | `RELOAD_CAPABILITIES` | Quyền vừa đổi/tắt → giữ phiên, gọi lại bootstrap nóng |
| `403` | `CTSV_ACCESS_DENIED`, `PERMISSION_DENIED`, `ROUND_READ_ONLY`, `ACTION_FORBIDDEN_IN_STATE` | `NONE` | Thiếu quyền hoặc sai trạng thái nghiệp vụ → giữ phiên, hiện lỗi |
| `404` | `RESOURCE_NOT_FOUND` | `NONE` | Không tồn tại, ngoài phạm vi L2 hoặc thuộc đợt `KHOI_TAO` (anti-IDOR) |
| `428`/`400`/`412` | `PRECONDITION_REQUIRED` / `INVALID_PRECONDITION_HEADER` / `ETAG_MISMATCH` | `NONE` | Thiếu `If-Match`, gửi `*`/`W/`, hoặc phiên bản cũ |
| `409` | `IDEMPOTENCY_KEY_REUSED`, `IDEMPOTENCY_IN_PROGRESS` | `NONE` | Trùng `Idempotency-Key` khác payload hoặc đang xử lý |
| `503` | `DEPENDENCY_UNAVAILABLE` | `NONE` | DB/RAM catalog lỗi tạm thời (fail-closed) |

**Quy ước wire bắt buộc:**
- Mọi khóa `bigint` truyền dạng `string` trong JSON; thời điểm ISO-8601 UTC từ `SYSUTCDATETIME()`; phân trang trần cứng `size <= 100`; cấm header `X-Active-Role` (ngữ cảnh lấy từ `{scope-slug}` trong URL).
- Lệnh cập nhật/chuyển trạng thái dùng strong quoted `ETag` + `If-Match` (từ chối `*` và `W/`). Lệnh tạo mới/ký số không tự idempotent dùng `Idempotency-Key` (UUID v4 chữ thường, lưu biên nhận tối thiểu 24 giờ, không cache `5xx`, trả `Idempotency-Replayed: true | false`).

---

## 4. Quy tắc Database khi mở phân hệ mới (migration tiếp theo sau Cổng Git)

- **Bất biến lịch sử Flyway:** giữ nguyên SQL/checksum/version của toàn bộ các migration đã merge trên `main` (gồm nhóm AUTHZ [V60](../../src/main/resources/db/migration/V60__authz_m1_schema.sql), [V61](../../src/main/resources/db/migration/V61__authz_m2_standby_catalogue.sql), [V66](../../src/main/resources/db/migration/V66__authz_remove_unused_aux_permissions.sql), [V79](../../src/main/resources/db/migration/V79__authz_m2_finalize.sql) và các bản đã hợp nhất tiếp theo như `V80`–`V81`). Không đặt cứng số version tương lai trước khi đồng bộ `main`; cấp số kế tiếp sau Cổng Git (hiện `V82+`).
- **Quy ước đặt tên mã quyền phân hệ:** dùng tiền tố `<prefix>` ∈ `{mghp, hocbong, shcn, drl}` với hậu tố thống nhất theo vai trò/chức năng: `config.manage`, `round.manage`, `round.read` (`chi_doc=1`), `record.review`, `record.adjust`, `decision.manage`, `round.approve`, `unit.read` (`chi_doc=1`), `unit.manage`, `class.read` (`chi_doc=1`), `class.manage`, `self.read` (`chi_doc=1`), `self.interact`, `signing.sign`, `signing.reconcile` (chỉ đăng ký các mã khớp nghiệp vụ thực tế).
- **4 bước đăng ký danh mục quyền mới trong migration mở rộng (`V82+`):**
  1. `INSERT dbo.quyen(ma, ma_phan_he, chi_doc, la_quyen_bao_ve, dang_hoat_dong)` (`la_quyen_bao_ve = 0`, đánh dấu chính xác `chi_doc = 1` cho quyền đọc để `HISTORY_ONLY` chiếu đúng).
  2. `INSERT dbo.vai_tro_tran_quyen(vai_tro_id, quyen_id, ma_phan_he_ap_dung, pham_vi_yeu_cau, la_bat_buoc)` (không còn cột `mac_dinh_chan`): `pham_vi_yeu_cau` phải bằng `vai_tro.pham_vi_mac_dinh`, `la_bat_buoc = 0`, `admin_ctsv` chỉ bind `CTSV`, 7 vai trò còn lại cấm bind `CTSV`.
  3. `INSERT dbo.vai_tro_quyen(...)` cho tập quyền bật mặc định (FK 4 cột sang `vai_tro_tran_quyen` ép cứng Role Ceiling tại DB).
  4. **Bắt buộc tăng `catalog_version` theo đúng thứ tự khóa** trong transaction: `sp_getapplock('ctsv:authz:admin-ctsv-guard', 'Exclusive', 'Transaction')` → `SELECT ... FROM dbo.authz_catalog_meta WITH (UPDLOCK, HOLDLOCK) WHERE id = 1` → `UPDATE dbo.authz_catalog_meta SET catalog_version = catalog_version + 1, updated_at = SYSUTCDATETIME() WHERE id = 1`.
- **Thiết kế bảng & index Lớp 2:**
  - Không đặt FK từ bảng phân công phân hệ sang `dbo.vai_tro` (liên kết mềm bằng `DynamicRoleCode`); grant trực tiếp chuẩn nhận diện bằng `la_grant_chuan = 1` với unique vô thời hạn `UX_pqnd_user_role_module_indefinite (nguoi_dung_id, vai_tro_id, ma_phan_he)`.
  - Tạo Filtered Index trên cột người phụ trách (`WHERE <cot_phu_trach> IS NOT NULL`, mẫu `IX_RLKhoaDot_Authz_*` trong `V60`) và **luôn viết tường minh `AND <cot_phu_trach> IS NOT NULL`** trong câu `WHERE` của SPI để SQL Server dùng đúng index.
  - Khi thêm/sửa JPA Entity, cập nhật [persistence-entity-inventory.md](persistence-entity-inventory.md) và giữ chuẩn [persistence.md](persistence.md) (`ddl-auto=validate`).

---

## 5. Hợp đồng Frontend & Tương thích ngược (`LegacyAdapter`)

- **Bootstrap 1 lần & 0 legacy probe:** Sau đăng nhập, [authzStore.ts](../../frontend/src/shared/authz/authzStore.ts) gọi duy nhất `GET /api/ctsv/nen-tang/toi/quyen-han` nhận snapshot gồm 7 khóa gốc (`authzRevision`, `identity`, `authFunctions[]`, `platformPermissions[]`, `managementPermissions{}`, `contextualAreas{}`, `degradedModules[]` — chi tiết tại [authzTypes.ts](../../frontend/src/shared/authz/authzTypes.ts)), không gọi API thăm dò phân hệ cũ lúc login/Trang chủ.
- **Bắt buộc gọi API qua [http.ts](../../frontend/src/shared/api/http.ts):** dùng `apiJson` và `downloadBlob` để tự động ăn 3 kênh đồng bộ nóng không cần logout (Kênh 1: `403 RELOAD_CAPABILITIES` cooldown 5s; Kênh 2: lệch header `X-Authz-Revision`; Kênh 3: `visibilitychange`/`focus` throttle 30s).
- **Phân quyền hiển thị:** sidebar/route suy từ `AuthzStore` ([area-model.ts](../../frontend/src/app/navigation/area-model.ts)); các nút thao tác trên từng bản ghi suy từ `allowedActions[]` do backend trả về, không kiểm tên vai trò cứng trên UI. Xử lý rõ trạng thái `HISTORY_ONLY` (chỉ xem lịch sử) và `degradedModules[]` (nút thử tải lại).
- **2 nhánh cắm UI:**
  - **Nhánh A (`SYNC`):** Route `/quan-tri/dong-bo` đã mở sẵn trong `area-model.ts` theo `platformPermissions.includes('ctsv.sync.manage')`; thay [PlatformAdminPlaceholder.tsx](../../frontend/src/features/foundation/authz/PlatformAdminPlaceholder.tsx) tại `App.tsx` khi triển khai màn hình đồng bộ.
  - **Nhánh B (Phân hệ):** Tạo `<module>Module.tsx` theo mẫu [drlModule.tsx](../../frontend/src/features/drl/drlModule.tsx) và đăng ký 1 dòng vào [areaRegistry.tsx](../../frontend/src/app/navigation/areaRegistry.tsx) (xem thêm [frontend/src/app/navigation/README.md](../../frontend/src/app/navigation/README.md)).
- **Tương thích ngược UI cũ:** [LegacyAdapter.tsx](../../frontend/src/app/legacy/LegacyAdapter.tsx) chỉ mount lazy khi người dùng mở URL cũ (`/mghp`, `/shcn`, `/hoc-bong`, `/du-lieu-nen`, `/thong-bao`, ...) và giữ nguyên `skin="dut"` / `"legacy"` hiện hành — các phân hệ chưa cắt chuyển **không bị buộc viết lại giao diện** khi đồng bộ AUTHZ.

---

## 6. 6 điều cấm bắt buộc & Checklist nghiệm thu

### 6 điều cấm bắt buộc

1. **Cấm import nội bộ Foundation:** Không import `pbl6.ctsv.foundation.authz.*`, Entity hay Repository nội bộ của `foundation`; chỉ dùng `pbl6.ctsv.foundation.api.*`.
2. **Cấm tự đọc/ghi bảng L1B & `nguoi_dung`:** Phân hệ/SYNC không tự query `vai_tro_quyen`, `phan_quyen_nguoi_dung` hay ghi chéo `dbo.nguoi_dung` (`authz_version`).
3. **Cấm bỏ qua kiểm sở hữu L2 hoặc làm lộ IDOR:** Không chỉ kiểm `checkDynamic` mà quên kiểm bản ghi đích thuộc phạm vi người gọi và lọc đợt `KHOI_TAO`; vùng động `/{id}` luôn trả `404 RESOURCE_NOT_FOUND` khi ngoài phạm vi.
4. **Cấm lưu 4 vai trò động trong L1B hoặc đặt FK sang `dbo.vai_tro`:** `sinh_vien`, `lop_truong`, `gvcn`, `khoa` chỉ suy diễn động qua SPI; không cấp trong `phan_quyen_nguoi_dung`.
5. **Cấm probe phân hệ cũ lúc login và cấm gửi `X-Active-Role`:** Ngữ cảnh vai trò lấy từ URL `{scope-slug}`; mọi request FE mới đi qua `apiJson`/`downloadBlob`.
6. **Cấm sửa migration đã merge hoặc bỏ qua `catalog_version`:** Giữ nguyên checksum toàn bộ lịch sử Flyway đã hợp nhất trên `main` (`V1..V81`), đánh số migration mới sau Cổng Git (`V82+`) và tăng `authz_catalog_meta.catalog_version` đúng thứ tự khóa.

### Checklist tích hợp nhanh

**A. Khối nền tảng (`SYNC`):**
- [ ] Mọi endpoint nằm dưới `/api/ctsv/nen-tang/quan-tri/dong-bo/**` và gọi `FoundationAuthzRequestContext.requireIdentity(req)` + `checkPlatformPermission(userId, "ctsv.sync.manage")`.
- [ ] Lỗi `403` trả RFC 7807 `ProblemDetail` đúng `errorCode` + `authzAction` từ `AuthorizationDecision`; lệnh ghi dùng `If-Match`/`Idempotency-Key` theo contract.
- [ ] FE thay placeholder ở `/quan-tri/dong-bo`, mọi request gọi qua `apiJson`/`downloadBlob`, test đủ ca có quyền (`admin_ctsv`), bị `DENY` `ctsv.sync.manage` và user thường (`403`).

**B. Phân hệ mới (`DRL`, `MGHP`, `HOC_BONG`, `SHCN`):**
- [ ] Migration mới (`V82+` sau Cổng Git) đăng ký `quyen` (`chi_doc` chuẩn), `vai_tro_tran_quyen`, `vai_tro_quyen`, Filtered Index L2 và tăng `authz_catalog_meta.catalog_version`.
- [ ] 1 Spring bean (`@Component` hoặc `@Bean`) cài đặt `SubsystemContextualRoleContributor` (`setQueryTimeout(2)`, cache vòng đời đợt + `invalidateAfterCommit()`, 0 query bảng hồ sơ cá nhân, `AND <col> IS NOT NULL`).
- [ ] Endpoint áp đủ quy tắc 5 bước (§3.2), trả `allowedActions[]`, chặn ghi khi `HISTORY_ONLY` (`403 ROUND_READ_ONLY`), trả `404 RESOURCE_NOT_FOUND` khi ngoài phạm vi hoặc đợt `KHOI_TAO`.
- [ ] FE khai báo `<module>Module.tsx`, đăng ký 1 dòng tại `areaRegistry.tsx`, gọi API qua `apiJson`/`downloadBlob`, có test đủ quyền / thiếu quyền / truy cập trực tiếp URL / đồng bộ nóng sau thu hồi.
- [ ] Khởi tạo DEV `ctsv_dev` bằng `Bootstrap-AuthzDev.ps1` theo [tools/dev/authz/README.md](../../tools/dev/authz/README.md) và kiểm thử trình duyệt thật.
