## HBTT sổ tổng năm — V137 (T11.11/T11.12)

`SponsoredAwardLedgerEntry`/`hbtt_hoc_bong_da_nhan` là bảng mới duy nhất, khởi tạo rỗng, không backfill.
Append-only, unique nguồn/khóa, tiền decimal19 signed cho delta; FK notice/file/user/self hiện có,
parent chỉ khoản gốc cùng ma_sv/năm/thông báo. Window balance kiểm không âm tại mọi cutoff.
Reader callerTX/shared applock SV/năm trước clock cutoff + HOLDLOCK range; không mạng hoặc ghi cấp.
Phiên dự kiến mới chụp total/entries/scope ASSESSED, giữ rowversion/receipt cũ; phiên cũ NULL/NOT_ASSESSED
vẫn bất biến. Threshold dùng căn cứ thông báo của latest submission; giữ manual outcome và bật flag Chờ HĐ.
Current ledger là DTO quản lý, không bảng mới. FK design-only hb_hoc_bong/publicationTT chưa có nên
không tạo giả; T11.15 mới nối writer/FK công bố nguyên tử. Không thay Entity/schema Foundation.
[Contract/API/UI](hoc-bong-sponsored-review.md).

---

## HBTT sơ duyệt và đối chiếu gốc — V136

| Entity/projection | Bảng | Thay đổi |
| --- | --- | --- |
| OriginalDocumentCheck | hbtt_doi_chieu_ban_goc | Lịch hẹn append; xác nhận đối chiếu một lần trên lịch mới nhất/lần nộp hiện tại |
| SponsoredProvisionalResult | hbtt_ket_qua_du_kien | Kết quả dự kiến append/version; FK root/comparison/user; lần nộp trong JSON căn cứ, không FK submission |
| Precheck (native projection) | hbtt_ho_so | Nullable số lần nộp/note/actor/time đủ hồ sơ; tận dụng revision/rowversion V135 |
| Receipt (DTO) | hb_nhat_ky | Filtered unique actor/key cho hbtt_review_command; không bảng receipt mới |

Các phiên V136 giữ `tong_da_nhan_nam_hoc` NULL/NOT_ASSESSED; V137 thêm reader và snapshot mới ASSESSED.
Root và mọi ghi/audit/receipt cùng caller TX; không gọi storage/provider mạng trong TX.
Các Entity mới mapping-only, SQL ở ReviewRepository; schema validate cùng các Entity form/notice/application.
[Contract và giới hạn](hoc-bong-sponsored-review.md).

## HBTT bổ sung hồ sơ — V135

| Entity/projection | Bảng | Thay đổi |
| --- | --- | --- |
| SupplementRequest | hbtt_yeu_cau_bo_sung | Bảng mới duy nhất; scalar FK root/base submission/requester, content/deadline/state/timestamps |
| SponsoredApplication | hbtt_ho_so | Revision bổ sung, rowversion có sẵn tiếp tục làm CAS |
| ApplicationSubmission | hbtt_lan_nop_ho_so | Nullable yeu_cau_bo_sung_id; bản đầu NULL, bản sau gắn exact request; append-only |
| ApplicationAttachment | hbtt_tep_ho_so | Không cột mới; unique mỗi snapshot/file, reuse chỉ cùng root dưới guard |

Repository Học bổng sở hữu TX/SQL; Foundation profile/roles qua public ports, Shared tệp
giữ metadata/ledger/bytes; không Entity nguồn, bảng ký hoặc bảng receipt mới.
RequestView/SubmissionView/Snapshot/Workspace chỉ DTO, không phải bảng.
[Contract](hoc-bong-sponsored-supplements.md) · [Persistence](persistence.md).

## Học bổng — ký biên bản dùng ledger chung V128

Xem thêm [HBTT nhà tài trợ/thông báo V133](#hbtt-nhà-tài-trợthông-báo--v133) cho hai Entity mới, độc lập ledger ký.

`KyBienBanState` là projection tách rời, không phải Entity/bảng mới. `KyBienBanRepository` đọc/ghi các bảng chung `yeu_cau_ky`, `buoc_ky`, `lan_goi_dich_vu_ky`, `bien_nhan_ky`, `tep_ket_qua_ky` theo adapter `ctsv-hocbong-minutes-v1`, dùng `ManagedSigning.requireSlot` kiểm ancestry module/version/request/step. Review đã xác nhận nối qua đúng `phien_ban_van_ban` gốc, không tạo lại văn bản. Mọi ghi vẫn ở repository và transaction của caller; flush JPA trước SQL, refresh rowversion sau touch, giữ actor/key trước khóa review, lease và mạng ngoài TX.

V128 chuyển và đối chiếu toàn bộ dữ liệu hai bảng `hb_ky_bien_ban`/`hb_buoc_ky_bien_ban` từ V121 rồi gỡ chúng; V121 không đổi. Không thêm bảng. Metadata kỹ thuật nullable bổ sung và các giới hạn triển khai tại [hướng dẫn](hoc-bong-minutes-signing.md). Serial chung mở 1000 ký tự; không sửa dữ liệu/bộ quy tắc của MGHP/SHCN/ĐRL. V127 do task khác quản lý, cần có trước khi triển khai DEV V128.

---

## Current delta — Foundation SYNC V10 alignment / V107 (17/12/2026)

### MGHP SIS source — V122–V124 (đồng bộ main 23/12/2026)

MGHP new writers read synchronized Foundation facts through `foundation.api.MghpTrainingSource`; its JDBC provider owns queries, requires a transaction-scoped `FoundationSyncReadPort` gate and never writes source records. No new Foundation entity/table; `QuaTrinhTheoHoc` remains for historical consumers and FKs.

MGHP mappings extend `IntakeApplication` (program/source mode), `IntakeSubmission` (immutable source JSON), `EligibilityEvaluation` (program/source/resolution JSON), `EligibilityBenefit` and `PublicationResult` (recognized program), `DecisionCandidate` and `EvidenceSealedSource` (canonical student). The process FK is nullable only on the guarded SIS path. `cong_sv_ket_qua_mghp` stores program ID/name at publication; its student FK is the Portal profile ID, distinct from canonical `sinh_vien.id`. Scalar FK writes, no cascade or entity graph across modules; SQL rowversion/immutability/identity constraints remain authoritative. V122–V124 contain no source-data backfill and do not rewrite old hashes or publications. Previously applied as local V121–V123; reconcile version/script history with checksum/audit guards, never rerun the SQL. Main retains V121 for Học bổng.

`V107__foundation_program_unit_and_course_sections.sql` aligns Foundation schema with `daotao` Flyway `V10` (`27` canonical CT-26 resources; `V1–V106` unchanged):

- `foundation.entity.ChuongTrinhDaoTao` (`dbo.chuong_trinh_dao_tao`): adds nullable `khoa_quan_ly_id` (`FK → dbo.don_vi(id)`, `ix_chuong_trinh_dao_tao_khoa_quan_ly_id`), raw provenance `khoa_quan_ly_id_goc_nguon nvarchar(512) NULL`, and read-only LAZY `@ManyToOne` `khoaQuanLy`. `programs` mapping version bumps to `ct26-programs-management-unit-1` and adds `units` as a direct DAG parent.
- `foundation.entity.LopHocPhan` (`@Entity(name = "FoundationLopHocPhan")`, `dbo.lop_hoc_phan`): maps CT-26 resource #27 (`course-sections` ← `DaoTao dbo.LopHocPhan`) with distinct JPA entity name to avoid colliding with `shcn.lichhop.entity.LopHocPhan`. Scalar FK writes + read-only LAZY `@ManyToOne` relations (`heThongNguon`, `hocKy`, `canBo`, `hocPhan`), no cascade; `ma_lop_hoc_phan varchar(128)` non-blank CHECK, `ngay_cap_nhat_nguon datetimeoffset(7)`, standard Foundation sync columns (`ma_dinh_danh_ben_ngoai`, `dang_hien_dien_nguon NOT NULL DEFAULT 1`, `sha256_ban_ghi_nguon varchar(64)`).
- Extends `dbo.dong_bo_goi.ck_dong_bo_goi_tong_so_muc` and `dbo.dong_bo_goi_muc.ck_dong_bo_goi_muc_thu_tu` bounds from `<= 26` to `<= 27`.

---

## Học bổng T08.4/5 + NCTDT-06 / V97 (13/12/2026)

`kkht.kiemtra.entity.KiemTraKetQua` maps new `hb_kiem_tra_ket_qua`: each submitted dossier references an exact sealed Council revision and frozen business PDF/version, sender/time and actor-bound intent receipt. A submitted row can receive one terminal PP conclusion (`changes_requested` or `confirmed`), reason/time/receipt protected by SQL rowversion CAS. All authorized PP may process submitted dossiers; there is no individual assignment column, account grant or global PP round.read grant. History is retained without a two-version limit.

`KetQuaCuoiHoiDong` adds read-only, DB-defaulted `dang_hieu_luc`; its business fields and dataset hash remain immutable. A filtered unique local `(sinh_vien_id,hoc_ky_id) WHERE dang_hieu_luc=1` covers both CAP and KHONG_CAP. The confirmation trigger activates the exact Council universe, freezes every scope group including groups with no grants, and changes round lifecycle in the same caller transaction; a failed audit rolls everything back. Only effective CAP rows contribute to official totals. No extra scholarship ledger, copied dataset, source update, table drop or old migration rewrite.

Order: policy → rounds → request → Council run → configured-group fence → document/file/version → review CAS. Detail reads acquire the shared document fence then refresh mutable review state before reading effectivity, so ETag/state/totals cannot straddle a confirmation. PDF provider reads run outside SQL transactions with permission/ref/hash checks before and after. Public Foundation/Auth/ManagedFiles ports remain the boundaries; no cascade deletion or Entity output. V97 registers decision.confirm only for canonical PP/HOC_BONG ceiling/template; PHT only signs in its later task. Runtime REAL/STUB and preservation evidence belong in the task handover.

---

## Current delta — Học bổng T08.3 (13/12/2026)

No new migration, Entity, table or column. Source remains V96. GET an exact Council revision includes a `documentIds` read-sidecar projected by the HB Council repository from the existing `TaiLieuNghiepVu.phienKetQuaId` FK, ordered by document ID. It is outside the immutable dataset hash/receipt and does not change T08.1 DTOs or reparent documents. Existing round/run/revision ownership and READ authorization apply. UI stores only pending command metadata in account/context-bound session storage, never tokens or PDF bytes. Draft workflow is still separate from future effectivity and PP confirmation.

---

## Current delta — Học bổng T08.2 / V95–V96 (13/12/2026)

| HB Entity | Table / scalar references |
|---|---|
| `kkht.hoidong.entity.PhienKetQuaHoiDong` | New `hb_phien_ket_qua_hoi_dong`: exact round/completed run/published generation/Foundation semester/scope, optional prior Council revision and exact pre-meeting export, actor/time/UUID intent receipt, selection mode, count and sealed dataset SHA-256. |
| `kkht.hoidong.entity.KetQuaCuoiHoiDong` | New `hb_ket_qua_cuoi`: Council revision + exact eligible automatic result + student + Foundation semester, CAP/KHONG_CAP, integer VND final amount and reason. One row for every eligible person in each revision, including KHONG_CAP. |
| `tailieu.entity.TaiLieuNghiepVu` | Adds nullable `phien_ket_qua_id` → exact sealed Council revision. New Council-specific create API supplies this reference before persistence; an existing document cannot be reparented. |

Scalar FK writes, no cascade or Entity API output. Council mappings are immutable. SQL validates exact result/run/generation/student/term, complete eligible universe, mandatory adjustment reason, append-only rows/header and dataset hash before publishing a revision. Staging rows stay hidden. Auto A/B/C, automatic amount and demographics are read from existing immutable automatic output; no source/result JSON is copied. Only final money can change. Current context has an ETag; request receipts are actor-bound. A no-op keeps a small `council.noop` receipt in existing `hb_nhat_ky`, not another full revision.

One caller transaction owns header, all decisions, seal/hash and audit. Order: policy → rounds → actor/request → Council run → current group/fund proof; historical reads use immutable refs, not current Foundation data. PDF binding reads `PhienHoiDongAccess` without a reverse Council/round fence; existing document→file→version order is preserved and no network crosses the transaction. Council PDF versions carry the exact Council dataset hash; legacy T08.1 versions retain NULL. PDF byte SHA remains solely the file SHA.

V95 adds two tables, the nullable document FK and scoped guards. V96 corrects the SQL Server Unicode LIKE base64url whitelist (`_`/`-`) after V95 had already been applied on owned test DBs; it rewrites no data/history. V1–V95 remain immutable. All Council revisions are draft output: no grant effectivity, PP confirmation, CTĐT membership freeze, signing or UI is introduced. These belong to T08.3–T08.5/NCTDT-06; do not UPDATE a sealed draft header to implement a later workflow. Runtime and REAL/STUB evidence belongs in the task handover, not this inventory.

---

## Current delta — Học bổng T08.1 / V94 (13/12/2026)

`hocbong.tailieu` adds three scalar JPA mappings: `TaiLieuNghiepVu` → new `hb_tai_lieu_nghiep_vu`, `VanBanHocBong` → existing `van_ban`, and `PhienBanVanBanHocBong` → existing `phien_ban_van_ban`. The latter two mappings only write the `HOC_BONG` namespace; they do not use another module's Entity or Repository. No cascade delete or Entity API output. Root rowversion is a read-only `byte[8]`; JPA and JDBC fences/CAS/audit share the caller transaction with flush/clear/refresh.

The logical root references the exact completed round/run/scope, optional snapshot-group row, actor and Shared document. Versions reference the real PDF file, preserving all earlier versions. PDF bytes/SHA remain in ManagedFiles/`tep_dinh_kem`; `sha256_tap_du_lieu` retains its dataset meaning and stays NULL until the owning Council task supplies a real dataset binding. No result/selection/student copies, extra version table or BLOB. V94 adds scoped HB identity/append-only/freeze/file guards without changing existing Shared trigger definitions or other document namespaces. Writes use receipt → run/document → file → version locks; metadata GETs use a shared run fence. No network call crosses the transaction.

V94 registers only `hocbong.kkht.decision.manage` for canonical CV/HOC_BONG template/ceiling, without direct user grants. Council revision FK, PP confirmation, group freeze, PHT signing and UI remain later tasks. This inventory describes source/schema responsibility, not runtime or Cloudinary verification. [Runbook](../../tools/dev/hocbong/README.md).

---

## Current delta — NCTDT-07 / V93 (13/12/2026)

V93 drops `nganh_noi_bo`, both internal-major columns on `chuong_trinh_dao_tao`, legacy HB tuition table `kkht_hoc_phi_sinh_vien_ky`, internal-major column on results and obsolete scope scalar/format columns. `NganhNoiBo`, legacy HB tuition Entity and their active repositories/configuration are removed. CTĐT retains its existing direct `nganh_quoc_gia_id` FK; Foundation source tuition `hoc_phi_sinh_vien_ky` and due/paid meanings are unchanged.

Current scope retains `nhom_ctdt_id`, selected membership revision, metadata and exact `ctdt_json`; reads join configured membership as agreed. Group history, funds, run/results, selections/exports, receipts and audit remain. Unmapped opening-fund roots and frozen `hb_to_hop_dao_tao` cache retain original internal-major scalar provenance without FK or active provider; no automatic mapping or money transfer. Existing batch/snapshot tables are retained empty, with no supported publication lane. V93 refuses remaining legacy input rows or unknown consumers instead of deleting them. Existing migrations remain immutable.

Foundation active SYNC registry retires `internal-majors` and its programme binding; historical group/resource/order metadata remains readable. `NhomHocBongSource` and `ScholarshipCombinationSource` providers are removed; old `ScholarshipScopeSource.catalog` fails closed without querying the dropped table, while direct-national APIs remain. SYNC-08A runs 24 CT-26 bindings including `units`. DRL now requires 15 resources (11 core and four parents). The `programs` payload omits `internal_major_source_id` and references only plans and national majors. Run/Council membership-freeze integration remains NCTDT-06/T08.5. Sections below describing pre-V93 Entities/FKs/readers are historical; this current delta takes precedence. Tools/runbook: [Học bổng](../../tools/dev/hocbong/README.md).

---

# Entity – bảng – FK – module

## Foundation SYNC-04 (`migrationBatch: SYNC-M1`) — `DonVi`, `CanBo`, `PhanCongCoVanLop`, `PhanCongLop`, V83–V84

`V83__sync_04_target_schema.sql` mở rộng additive hai bảng Foundation hiện có mà không sửa `V1..V82`, và `V84__sync_04_unify_26_target_schema.sql` hoàn tất đồng nhất schema 25/25 bảng đích mà không sửa `V1..V83`:
- `dbo.can_bo`: `V83` thêm 6 cột sync chuẩn (`ma_dinh_danh_ben_ngoai nvarchar(128) NULL`, `dang_hien_dien_nguon bit NOT NULL DEFAULT (1)`, `sha256_ban_ghi_nguon varchar(64) NULL`, `phien_ban_anh_xa nvarchar(128) NULL`, `trang_thai_chuan_hoa nvarchar(128) NULL`, `loi_chuan_hoa nvarchar(max) NULL`) cùng filtered unique index `uq_can_bo_he_thong_nguon_id_ma_dinh_danh_ben_ngoai_filtered (he_thong_nguon_id, ma_dinh_danh_ben_ngoai) WHERE he_thong_nguon_id IS NOT NULL AND ma_dinh_danh_ben_ngoai IS NOT NULL`. `V84` kiểm fail-fast (`THROW 51401` xung đột hai cột định danh ngoài; `THROW 51402` trùng `(he_thong_nguon_id, eff_id)`), chuẩn hóa chuỗi rỗng `N'' → NULL`, backfill `can_bo_ben_ngoai_id → ma_dinh_danh_ben_ngoai`, rồi drop 5 cột không có nguồn Đào tạo (`can_bo_ben_ngoai_id`, `la_giang_vien`, `ma_gv`, `hoc_ham`, `so_dien_thoai`). Bảo toàn cột cục bộ `id`, `nguoi_dung_id`, `thoi_diem_tao`. Ba điểm đọc định danh ngoài (`AuthzIdentityAdminReadModel`, `AuthzIdentityAdminService`, `FoundationRepository`) đọc thẳng `ma_dinh_danh_ben_ngoai`.
- `dbo.phan_cong_co_van_lop`: `V83` thêm `dang_hien_dien_nguon bit NOT NULL DEFAULT (1)`; `V84` gỡ CHECK `[ck_phan_cong_co_van_lop_hieu_luc_tu_order]` và drop 3 cột không có nguồn Đào tạo (`vai_tro_co_van`, `hieu_luc_tu`, `hieu_luc_den`). Bảo toàn `id`, `thoi_diem_tao`.
- `dbo.don_vi`: `V84` thêm `dang_hien_dien_nguon bit NOT NULL CONSTRAINT df_don_vi_dang_hien_dien_nguon DEFAULT (1)`, backfill `COALESCE(dang_hoat_dong_nguon, dang_hoat_dong, 1)` và drop cả hai cột cũ (`dang_hoat_dong`, `dang_hoat_dong_nguon`), thống nhất 25/25 bảng đích dùng cùng một cột hiện diện nguồn `dang_hien_dien_nguon` và khóa ngoài `ma_dinh_danh_ben_ngoai`. Giữ vật lý `loai_don_vi` và `don_vi_cha_id` (không có nguồn Đào tạo — cấm lọc trên Đường đọc 1 / Foundation Port). Đã cập nhật cơ học `DonVi`, `UnitSyncRepository`, `JdbcFoundationTarget` (bỏ nhánh ngoại lệ `don_vi`), 5 adapter SHCN (`dang_hien_dien_nguon = 1`) và gói seed SHCN `1.6.0` (`requiredCtsvMigration = 84`).
- Hai JPA Entity `CanBo` → `dbo.can_bo` và `PhanCongCoVanLop` → `dbo.phan_cong_co_van_lop` (`pbl6.ctsv.foundation.entity`, `@DynamicInsert`/`@DynamicUpdate`, FK scalar ghi + `@ManyToOne(fetch = LAZY)` chỉ đọc, không cascade) cùng `DonVi` (`pbl6.ctsv.foundation.units.entity`) đã khớp hoàn toàn với `V84` (`ddl-auto=validate` toàn gói `pbl6.ctsv`). Danh mục CT-26 trong `FoundationResourceCatalog` sau V93 gồm 24 tài nguyên, kể cả `units`. V86 có sáu Filtered Covering Index §5.3.
- `PhanCongLop` ánh xạ `dbo.phan_cong_lop` (V83) với FK tới nguồn, lớp, học kỳ, SV và mã chức vụ bắt buộc. V84 gỡ cột chức vụ SV của V30, `diem_mien` và `tien_do_sinh_vien`. Học bổng lấy thành viên từ học vụ cùng kỳ, không suy từ hồ sơ hiện tại.

## Học bổng T09.1a — export references, V82

`hocbong/kkht/banxuat/entity/BanXuat` → `dbo.hb_ban_xuat`, `@Immutable`, không cascade;8cột refs/metadata: id, lan_xet_id, lua_chon_xuat_id, phien_mau, nguoi_tao_id, request_id, request_hash, tao_luc. FK tới run/selection/Foundation người tạo đều NO ACTION; trigger append-only/exact fresh refs, unique actor/request. Không JSON/rows/counts/money copy, file FK hoặc BLOB. DTO whitelist, JPA Repository; caller HocBongAccess sở hữu confirm refs+receipt+audit một transaction theo rule fence→round fence→receipt→current proof. Historical reads không đòi current proof.

XLSX dựng từ đúng selection/results/manifest và renderer v1, đọc≤200rows/batch, render/stream ngoài DBTX, không Shared Files/Cloudinary. Mẫu11cột kết quả + Quỹ nhóm do owner chốt11/12. Migration không thay schema nguồn hoặc Entity của module khác; không sửa V1–81. Test/pipeline/DEV đã nângV82 bảo toàn, Hibernate/Flyway validate và source/JAR bytes khớp. UI/Council/final/PDF thuộc task sau; chi tiết lệnh/giới hạn ở tài liệu local T09_1A_HANDOVER.

## Học bổng T06.2/T05.1.4 — publish và lựa chọn xuất, V74–V76

`LanXet` → `dbo.kkht_lan_xet` bổ sung `ket_qua_cong_bo_json`: manifest bất biến gồm thứ tự result IDs, nhóm/quỹ đã dùng, counts/totals và data hash. Chỉ run `KKHT-GROUPS-FULL-1` hoàn tất đủ pipeline mới có manifest/published generation/result hash. Kết quả/điều kiện V72–V73 vẫn append-only; không UPDATE các dòng tự động để xếp hạng hoặc chọn xuất. Reader chỉ đọc đúng generation đã publish. Các ghi chú “chưa production pipeline” ở các mốc V72/V73 bên dưới là lịch sử trước V74.

`kkht/xet/entity/LuaChonXuat` → `dbo.kkht_lua_chon_xuat`: scalar FK tới đợt, lần xét và Foundation người tạo; `@Immutable`, không cascade. Mỗi row là một phiên lựa chọn độc lập với exact ordered result IDs, result hash, summary/quỹ nhóm, request/hash/actor/time; unique actor/request và run/version. Trigger cấm UPDATE/DELETE, kiểm published eligible membership; không có con trỏ “danh sách hiện tại”. Đây chưa là tệp Excel hoặc quyết định Hội đồng; T09.1a phải tham chiếu exact selection ID.

V74 kiểm membership/count/group/condition/generation và hash UTF-8 bằng `fn_hb_json_sha256`. V75 bổ sung so hash Base64url theo `Latin1_General_100_BIN2`, vì collation CI của DB không phân biệt hoa/thường. V74 đã áp dụng được giữ nguyên; V75 là correction additive, không sửa history/checksum hoặc dữ liệu cũ. Không thêm bảng snapshot đầu vào, ranking, job, nguồn seal hoặc schema Foundation.

V76 giữ V74/V75 bất biến, bổ sung exact digest và summary run/hash/ordered IDs/count của selection so với cột đã kiểm. Reader kiểm chéo cùng các giá trị đó trước khi trả lịch sử; không tin một tập IDs trùng trong summary chưa được đối chiếu membership.

`HoanTatLanXetService` sở hữu transaction publish: accepted-work Auth ở ngoài DB transaction; local identity/grant, rule fence → round fence → root → run → quỹ và recheck source/page/context; CAS succeeded+manifest/hash, root rowversion và audit cùng commit. CPU kiểm/rank bên ngoài transaction, projection tối đa200/đợt đọc; giữ metadata O(n), không giữ toàn bộ raw học phần. Selection dùng transaction của `HocBongAccess`: fence/current proof → append → audit, không đổi root/run/auto results. Proof hiện hành chỉ từ latest fullsuccess đúng context/quỹ; lịch sử success giữ quyền sở hữu nhóm kể cả lần chạy mới lỗi.

## Học bổng T05.2/T06.1 — phân loại và tiền, V73

Mở rộng `KetQuaXet`/`dbo.kkht_ket_qua_xet`, không thêm bảng hoặc đổi FK: `dinh_dang_ket_qua` mặc định1 giữ các row cũ với toàn bộ trường derived NULL; format2 lưu gate gốc, mức A/B/C, hệ số, tiền chưa làm tròn, tiền tự động, trace phân loại và căn cứ tính tiền. Row vẫn immutable/append-only theo run+generation, worker tính condition→classification→amount trước một INSERT mỗi SV; condition rows và progress `amounts` cùng transaction batch tối đa200. Không UPDATE kết quả cũ hoặc publish staging.

`he_so_hoc_phi` decimal(19,4), `so_tien_tu_dong` decimal(38,0). Tích chính xác của học phí decimal(28,10) và hệ số có thể precision47: `so_tien_chua_lam_tron` là varchar(80) canonical decimal, không scientific notation. Java BigDecimal nhân chính xác rồi HALF_UP tới đồng một lần. CHECK/trigger V73 kiểm format/NULL, ngưỡng và hệ số từ policy snapshot của run, trace A→B→C và tiền qua inline TVF `fn_hb_kkht_tien`; không đọc nguồn/latest policy. Giữ nguyên trigger fence/append-only V72.

Không schema học bổng tuyển sinh hoặc tự động so quyền hưởng: chuyên viên xử lý ở Hội đồng theo quyết định owner03/12. Chưa có production `HoanTatQuyTrinh`; ranking/publish/proof thuộc T06.2 + T05.1.4, submit vẫn503 khi pipeline chưa đủ. Inventory mô tả mapping, không thay bằng chứng runtime.

## Học bổng T05.1 — durable runs, V72

HB `kkht/xet/entity/`: `LanXet` → `dbo.kkht_lan_xet`, `KetQuaXet` → `dbo.kkht_ket_qua_xet`, `KiemTraDieuKien` → `dbo.kkht_kiem_tra_dieu_kien`. FK scalar tới root/scope/policy, Foundation kỳ/SV/Khóa/Ngành nội bộ/CTĐT và phiên quỹ; không Entity/Repository Foundation xuyên module, không cascade hoặc input snapshot/profile/batch mới. Giá trị dùng xét được lưu theo run+generation.

Run vừa là receipt vừa là durable queue; unique actor/request, root/run number và filtered unique active/root. Rowversion byte[8] read-only/BINARY; lifecycle CAS state/owner/generation và lease/deadline DB UTC, JPA flush/clear. CHECK xử lý NULL owner/lease/published/terminal, status↔active, retry/counters/UTC. Trigger giữ accepted context/terminal run và output append-only; NULLaverage không condition giả.

Caller `HocBongAccess` sở hữu enqueue/read transaction; terminal/recovery có transaction riêng theo rule fence→round fence→root→run→fund. Claim/heartbeat chỉ run; tính thuần ngoài transaction, worker bounded và watchdog độc lập. Accepted-work Auth ngoài local transaction rồi Foundation identify(false)/grant trong claim; không lưu JWT/session. Shared-fund guard kiểm cả active run của đợt khác dùng cùng nhóm/kỳ.

Production chưa có `HoanTatQuyTrinh`: submit fail-closed, không run succeeded/proof. T05.1.4/T06.2 mới tích hợp phân loại/tiền/ranking/publish và reader published generation. Inventory không thay báo cáo kiểm thực thi; xem handover T05.1.

Owner03/12 cấp phép mở rộng đọc Foundation: `HocVuHocBongTheoKySource.docTrang`/repository keyset selected SV ID, giới hạn1..200 trước join facts; doc/hashv1 cũ giữ nguyên. Worker giữ ordered page refs/digest trong run, đọc/compute/write200SV và dùng financial projection đối chiếu hash quỹ cũ. Không DDL, seal hoặc copy input mới cho phần phân trang; không Entity qua chunk/transaction qua mạng.

## SHCN-TK-01 — phân công Khoa v2, V71

`V71__shcn_faculty_assignment_v2.sql` thay đổi riêng hai bảng phân công Khoa và bỏ `shcn_lien_ket_van_ban_khoa`. `DanhSachPhanCongKhoa` bỏ hai scalar `maHoSoTaiLieu`, `lyDoHuy`; association `danhSachTruoc` vẫn LAZY/read-only, FK ghi `ma_danh_sach_truoc` đơn trỏ `id`. Service kiểm cùng Khoa và nguồn đã gửi/thay thế; không cascade delete. `PhanCongGvcnKhoa` giữ mapping, FK cha và unique lớp. Root rowversion vẫn `byte[]` chỉ đọc, không `@Version`.

Ba trạng thái root: `NHAP`, `DA_GUI_CHUYEN_VIEN`, `DA_THAY_THE`. Hai filtered unique index bảo đảm tối đa một nháp và một bản hiện hành/Khoa/năm. Migration dừng khi còn trạng thái/dữ liệu gửi không hợp lệ, nháp/bản hiện hành trùng hoặc liên kết tài liệu cũ còn dữ liệu; không tự dọn. Giữ V1–V70 và DDL/index `dbo.*` bất biến.

Xóa nháp trong transaction: khóa root, kiểm token, xóa con, đọc lại token do child trigger xoay, xóa cha CAS, audit append-only. Chốt gửi khóa theo thứ tự bản tổng hợp nháp/gap cùng năm → range Khoa/năm → root; thay thế bản hiện hành cùng năm, chốt root và upsert `TongHopNguonKhoa` khi có tổng hợp nháp. Flush trước native SQL, clear sau CAS/trigger; audit cùng JPA/JDBC transaction. Foundation/Auth chỉ đọc qua adapter SHCN; không Entity/Repository xuyên module.

`PhanCongKhoaPersistenceIT`, `PhanCongKhoaDeleteIT`, `PhanCongKhoaWorkflowHttpIT`, `PhanCongKhoaDeleteHttpIT` dùng guard mới `ShcnTk01Database`: DB riêng `ctsv_shcn_tk01_test_20261203`, opt-in `-Dshcn.tk01.test.enabled=true`, `P00_SQL_PORT`, instance `DEV2022`, owner là Windows login hiện hành, compat 160, collation `Vietnamese_100_CI_AS_SC`, extended property `shcn_tk01_owner=SHCN-TK-01`. Owner phải áp dụng V71 riêng; các IT này chỉ validate history/schema rồi ghi fixture synthetic, không migrate/create/clean/reset hoặc dùng DEV. Boot HTTP suite validate Entity toàn CTSV. Trong lượt triển khai này không chạy SQL/HTTP IT hoặc Flyway; không coi kiểm metadata offline là Hibernate schema validation thực tế.

Kiểm chứng offline (cwd `ctsv`, Java 21.0.8, Maven 3.9.16 cache): `mvn.cmd -o clean test "-Dtest=pbl6.ctsv.shcn.**.*Test"` ban đầu 262 ca PASS; sau bổ sung contract/edge cases, `mvn.cmd -o test "-Dtest=pbl6.ctsv.shcn.**.*Test"` chạy 267 ca và phát hiện đúng một ví dụ DELETE sai trong OpenAPI. Đã sửa ví dụ; chạy lại `mvn.cmd -o test "-Dtest=PhanCongKhoaContractTest,PhanCongKhoaControllerTest"`: 15 ca PASS. Tổng các XML mới nhất trong `target/surefire-reports`: 26 suite, 267 ca, 0 fail/error/skip (kết hợp lượt đầy đủ và lượt kiểm lại); log `target/shcn-tk01-unit.log`, `target/shcn-tk01-contract.log`. Toàn bộ main/test source, gồm IT mới, biên dịch được. V71 qua Microsoft ScriptDom TSql160Parser với 0 lỗi; `git diff --check` sạch. Không chạy lại bộ test các module ngoài SHCN; lỗi baseline Học bổng/MGHP ở mục P0-01 không được sửa/miễn trong task này. Flyway migrate, Hibernate schema validation SQL Server và HTTP/DEV thật: **NOT VERIFIED**, chưa đánh dấu toàn bộ DoD SQL/HTTP đã đạt.

## SHCN-P0-01 — 4 bảng mới Pha 1, 02/12/2026

Migration mới `V68__shcn_phase1_new_tables.sql` chỉ thêm 4 bảng trong schema `shcn`; không sửa V1–V67 hoặc DDL `dbo.*`. Những Entity SHCN cũ tiếp tục ánh xạ schema hiện hành; refactor bảng cũ thuộc V70/V71 và task sau.

| Entity (package `pbl6.ctsv.shcn`) | Bảng `shcn` | FK scalar ghi → association LAZY chỉ đọc |
|---|---|---|
| `phancongtonghop.entity.DanhSachPhanCongTongHop` | `shcn_danh_sach_phan_cong_tong_hop` | `ma_danh_sach_truoc` → `danhSachTruoc` (self-FK, nullable) |
| `phancongtonghop.entity.TongHopNguonKhoa` | `shcn_tong_hop_nguon_khoa` | `ma_danh_sach_tong_hop` → `danhSachTongHop`; `ma_danh_sach_khoa` → `danhSachKhoa` |
| `lichhop.entity.LichHopLop` | `shcn_lich_hop_lop` | `ma_dot` → `dot`; `ma_phan_cong_khoa` → `phanCongKhoa`; `ma_doi_tuong_ap_dung` → `doiTuongApDung` |
| `lichhop.entity.LopHocPhan` | `shcn_lop_hoc_phan` | Không có FK vật lý; mã lớp học phần/học kỳ/giảng viên giữ scalar |

Tổng cộng 45 cột, 6 FK đơn trỏ PK `id`, `ON DELETE NO ACTION ON UPDATE NO ACTION`. Không cascade hoặc association sang Foundation/Auth/tài liệu/phòng học `dbo.*`. `nvarchar` dùng `@Nationalized`; `datetimeoffset(7)` dùng `OffsetDateTime` với `@TimeZoneStorage(NATIVE)`. Hai cột `phien_ban_ghi` của bản tổng hợp và lịch họp là `byte[]`/`SqlTypes.BINARY`, read-only, getter trả bản sao; không `@Version Long`. Trigger bảo vệ bản đã chốt, khóa cha khi sửa dòng con và xoay token tổng hợp khi nguồn khoa thay đổi; JPA phải flush trước native SQL và clear/refresh sau trigger/CAS.

`ShcnPhase1EntityTest` kiểm constructor, defensive copy, metadata toàn bộ CTSV và mapping từng cột so với V68 mà không kết nối DB. `ShcnPhase1NewTablesIT` chuẩn bị kiểm Flyway fresh V1→V68, upgrade V67→V68, Boot Hibernate `ddl-auto=validate` toàn `pbl6.ctsv`, CHECK/index/FK/trigger và JPA round-trip trên SQL Server thật. Không coi kiểm metadata ngoại tuyến là Hibernate schema validation.

**Giới hạn theo yêu cầu owner:** chỉ tạo migration, không chạy migration hoặc SQL integration test trong lượt triển khai này. IT chỉ chạy khi có `-Dshcn.test.enabled=true`, `P00_SQL_PORT`, hai biến `SHCN_PHASE1_FRESH_DATABASE=ctsv_shcn_fresh_test_<suffix>` và `SHCN_PHASE1_UPGRADE_DATABASE=ctsv_shcn_persistence_test_<suffix>`. Owner chuẩn bị hai DB riêng (fresh trống; upgrade trống hoặc đúng V67), instance `DEV2022`, owner trùng Windows login, compat 160, collation `Vietnamese_100_CI_AS_SC`, database extended property `shcn_phase1_owner=SHCN-P0-01`. Không dùng lại DB test cũ theo suy đoán, không tạo/clean/reset DB hoặc fallback DEV. Khi được owner cho phép chạy migration test, dùng Failsafe theo POM: `test-compile failsafe:integration-test failsafe:verify "-Dit.test=ShcnPhase1NewTablesIT" "-Dshcn.test.enabled=true"`.

**Kết quả kiểm chứng 02/12/2026:** cwd `ctsv`, Java 21.0.8, Maven 3.9.16 từ cache wrapper (wrapper `mvnw.cmd` hiện lỗi `Cannot index into a null array`). Lệnh `mvn.cmd -o test "-Dtest=pbl6.ctsv.shcn.ShcnPhase1EntityTest"`: 15 ca mới PASS; `mvn.cmd -o test`: 1.298 ca, 8 failure, 7 error, 0 skip; riêng SHCN 230 ca PASS, 0 fail/error/skip. Report XML tại `target/surefire-reports`. Đối chiếu đúng 3 lớp lỗi trên bản export HEAD `6245c07` chưa có thay đổi SHCN bằng `mvn.cmd -o test "-f=target/shcn-p0-01-baseline/pom.xml" "-Dtest=HocBongPersistenceMappingTest,ToHopDaNgungTest,ProcessingStageStatusTest"`: 21 ca, lặp đúng 8 failure/7 error ở cùng tên ca. Học bổng có 2 assertion NULL cũ và 7 lỗi thiếu bean `HocVuHocBongSource`; MGHP có 6 assertion trạng thái. Bằng chứng tại `target/shcn-p0-01-baseline/target/surefire-reports` và `target/shcn-p0-01-baseline-test.log`; không sửa các module đó. V68 qua Microsoft ScriptDom `TSql160Parser` với 0 lỗi cú pháp. Toàn bộ source/test mới biên dịch; SQL IT/Flyway migrate/Hibernate schema validation trên DB: **NOT VERIFIED**, không kết nối DB. Gate hồi quy toàn repo vẫn FAIL do các ca tái hiện trên HEAD; không đánh dấu DoD toàn bộ đã đạt.

## HSI-05/06 — consumer trực tiếp/legacy đọc lại, 02/12/2026

Không migration, Entity hoặc bảng mới. `NguCanhNhomDotXetAccess`/`ChuanBiNhomService` giữ metadata scope5/roundEtag trong authorized caller TX; `DuLieuTheoKyService` đọc public `HocVuHocBongTheoKySource`, kiểm hierarchy qua Ngành nội bộ và toàn tập CTĐT đã lưu, không đòi optional FK quốc gia trực tiếp của CTĐT. Tiến độ là fallback chẩn đoán thiếu học vụ; CTĐT lịch sử lấy từ học vụ đúng kỳ, không current SV. Dữ liệu tốt nghiệp/tiền đọc Foundation đã có V62/V63.

GET chỉ đọc/chẩn đoán, giữ NULL/decimal/tuition toàn tập; không tạo `kkht_ho_so_ky`, `hb_lan_dong_bo`, snapshots hoặc `kkht_hoc_phi_sinh_vien_ky`, không touch root/pointer/audit. Các writer input HB production chỉ replay đúng actor/key/hash đã commit, fresh command410; fee writer trực tiếp cũng retired. Legacy header/student/course/receipt reader giữ dữ liệu và FK đã lưu, không đổi provenance Excel thành Foundation. Parser và producer fixture lịch sử chỉ ở src/test, không JAR; không cờ bật writer cũ. Schema V1–65,V67 và dữ liệu cũ giữ nguyên, không DROP bảng. [Vận hành/kiểm](../../tools/dev/hocbong/README.md).

## HB-GROUP-SCOPE — nhóm Khóa–Ngành nội bộ, 02/12/2026

V67 (V66 dành cho contributor khác theo owner) thêm FK nullable `nganh_quoc_gia.don_vi_id → don_vi.id`. `NganhQuocGia` ghi FK scalar, association `donVi` LAZY/read-only, không cascade. Không backfill Khoa theo tên hoặc thay quan hệ Ngành nội bộ → Ngành quốc gia → CTĐT đang có.

Scope5 dùng hai bảng phạm vi hiện có. `NhomPhamVi` giữ cặp `khoa_hoc_id + nganh_noi_bo_id`, FK quốc gia/Khoa, năm và nhãn metadata; `ctdt_json` chỉ chứa toàn bộ CTĐT khả dụng của cặp tại kỳ xét. Scalar CTĐT cũ NULL ở format5; không copy SV/điểm/phí vào nhóm. SQL kiểm identity/UQ/đủ tập CTĐT/JSON whitelist, root canonical chấp nhận scope4/5; scope cũ1–4, append-only, CAS/revision/hash/receipt giữ nguyên. Không thêm bảng, không DROP bảng hoặc sửa history cũ.

Public `foundation.api.NhomHocBongSource` / `NhomHocBongRepository` đọc batch metadata Khóa, hierarchy và CTĐT với HOLDLOCK trong transaction caller đã kiểm quyền. `don_vi` không có cột `dang_hien_dien_nguon`; đường hierarchy kiểm FK/row thực tồn tại, không giả định cột hoặc tự áp quy tắc loại đơn vị. HB không nhập Entity/Repository Foundation. Không network, SV/học vụ/học phí hoặc seal nguồn trong catalogue.

`PhamViNhomService` resolve/lưu/đọc scope5; `DotXetNhomService` điều phối use case tạo/sửa qua transaction `HocBongAccess`, giữ khóa rule → round, sequence proof trước scope, flush/CAS/clear và audit cùng transaction. `KetQuaXetHoanTatAccess.NhomKey` là cặp Khóa/Ngành nội bộ, khác `GroupKey` quốc gia/CTĐT cũ; provider engine tương lai phải triển khai đúng kỳ/owner. Placeholder chưa engine vẫn trả rỗng đúng contract, không chứng minh nhóm đã xét.

HTTP mới opt-in `application/vnd.ctsv.hocbong.groups-1+json`, cùng URL; các client JSON/foundation-1 không bị đổi nghĩa ID. UI nhóm thuộc HSI-07; quỹ/engine thuộc task sau. Cách seed/smoke backend tại [runbook HB](../../tools/dev/hocbong/README.md).

## HSI-00–04 — Foundation source và canonical semester, 02/12/2026

V62 thêm `DuLieuHocVuDongBo.duDieuKienTotNghiep` nullable bit, không default/backfill hoặc suy nguồn SIS chưa có. V63 thêm Entity `foundation.entity.HocPhiSinhVienKy` với entity name riêng `FoundationHocPhiSinhVienKy` để không trùng Entity HB legacy; bảng `hoc_phi_sinh_vien_ky`, PK local IDENTITY, FK scalar đến SV/kỳ/nguồn, UNIQUE(source,rawID) và filtered UNIQUE(SV,kỳ) khi hiện diện, tiền decimal28,10 không âm. Không đổi tên/binding `kkht_hoc_phi_sinh_vien_ky` legacy.

JDBC source/sync chuyên biệt: `HocPhiNguonAdapter` và target resolve MaHS bằng source+ma_ho_so_nguon, IDCode bằng source+ma kỳ (không PK/MSSV). Chưa khai báo URL/schema CT26 giả; 23 production resource bindings cũ không đổi. Graduation upstream/tuition transport thật còn thiếu.

Public `HocVuHocBongTheoKySource`/`HocVuHocBongTheoKyRepository` đọc historical CTĐT từ học vụ và giữ NULL/duplicates/tiền/học phần; không dùng current CTĐT hoặc HB inputs. Owner bảo đảm các dữ liệu cần dùng sẽ có trong Foundation; port không có cờ chứng nhận coverage, validator kiểm các bản ghi/giá trị thực. Authorized caller sở hữu local TX/HOLDLOCK, không network trong TX. Port T04.1 cũ giữ để legacy không đổi hành vi. Thay đổi này không triển khai seal hoặc thay cách chọn thành viên trong repository.

V64: `DotXet.hocKyFoundationId` trỏ canonical `hoc_ky`, hai FK HB cũ nullable nhưng CHECK buộc lane tách biệt; filtered UNIQUE kỳ+số theo từng lane, cùng application fence/crosswalk+proof bảo vệ counter liên lane. Scope4 metadata-only với membership/count NULL; formats1–3, immutable rows/aliases/FKs/hash/receipt giữ. Không backfill root/READY hoặc drop bảng cũ. Chi tiết [runbook](../../tools/dev/hocbong/README.md).

## Học bổng T04.1 — public projection học vụ, 01/12/2026

Không thêm Entity, bảng hoặc migration. `foundation.api.HocVuHocBongSource` được cung cấp bởi `HocVuHocBongRepository`, dùng JDBC chuyên biệt để đọc/fence dữ liệu nguồn trong physical transaction của caller đã kiểm quyền: `chuong_trinh_dao_tao`, `sinh_vien`, `du_lieu_hoc_vu_dong_bo`, `diem_ky_hoc` và nhãn từ `hoc_phan`; kỳ/roster qua public `ScholarshipScopeSource`. Mọi batch giữ HOLDLOCK đến cuối transaction; không lời gọi mạng, không truy vấn theo từng SV/HP và không query `diem_mien`/Khóa hoặc bảng HB tương lai.

HB chỉ nhập public API Foundation qua `kkht/hocvu`, không nhập Entity/Repository Foundation. Projection giữ ID local, decimal/NULL/raw và provenance; chưa resolve xung đột nguồn, lưu snapshot hoặc đánh giá điều kiện. Metadata của mọi CTĐT đã chọn, kể cả nhóm0SV, được kiểm với phạm vi đã lưu. `kkht_ho_so_ky` và dữ liệu tốt nghiệp bổ sung thuộc T04.3; T04.1 không tạo mapping hay kết quả giả. Schema/Entity/source sync hiện hành giữ nguyên, source migration V1–V55. Chi tiết chạy ở [runbook HB](../../tools/dev/hocbong/README.md).

## MGHP DR — dời xét cùng học kỳ, 30/11/2026

`ReviewContinuationRepository.Link` ánh xạ `mghp_luot_xet_tiep` (V53), FK scalar đến root/candidate/evaluation/version/đợt nguồn và context EL/đợt đích. Link append-only; unique source version+evaluation và root+target round. Không đổi origin round, không tạo root hay tự kế thừa kết luận đánh giá; workflow status theo lượt đích là processing. Context/giấy/response/check/niêm phong tái sử dụng EL và P08.


## MGHP EL — vòng đời minh chứng, 30/11/2026

V47–V52 là migration EL sau đồng bộ main (main giữ V41–V46 Học bổng). Chín Entity package `mghp.application.EvidenceLifecycleEntities` dùng FK scalar, không cascade và không xuất Entity qua API:

| Entity | Bảng | Quan hệ/bảo vệ chính |
|---|---|---|
| EvidenceType | mghp_loai_minh_chung | Mã loại ổn định qua physical policy revision; requirement trỏ nullable |
| Context | mghp_ngu_canh_cap_nhat_minh_chung | Root/kỳ/scope/vòng, predecessor, publication+submission gốc; gắn đợt một lần, không chuyển nguồn chốt |
| Duty | mghp_nghia_vu_minh_chung | Context/type/chủ thể unique; rule snapshot, confirmation được dùng |
| ContentRevision | mghp_phien_ban_noi_dung_bo_sung | Request+revision unique, reason/deadline/round-at-issue bất biến |
| ContentItem | mghp_muc_phien_ban_bo_sung | Revision/duty/rule snapshot bất biến |
| Confirmation | mghp_xac_nhan_minh_chung | Đúng giấy/submission/context/duty; item nullable cho xác nhận giấy cũ hiện tại, aggregate finalized rồi bất biến |
| ConfirmationBasis | mghp_can_cu_xac_nhan_minh_chung | Composite FK check+document; một loại check/xác nhận; append trước finalized |
| SealedSource | mghp_nguon_chot_dot | Group unique trong đợt/process/kỳ/scope; payload+hash bất biến |
| SealedMember | mghp_thanh_phan_nguon_chot | Pin evaluation/context/paper/confirmation và payload+hash cụ thể |

Tái sử dụng `ApplicationEntities` (submission/document/request/item/event), `EvaluationEntities` và file/inbox hiện có. Một response/request, một active request/root vẫn giữ unique hiện hành. Rowversion đọc-only, SQL locks/CAS và trigger bảo vệ history. Mốc đóng xét v2 cùng manifest trong một transaction; các đợt v1 không bị rewrite. Test SQL/HTTPS trên DB EL riêng và launcher `ctsv_dev` đã validate V52; phạm vi và giới hạn tại [plan EL](../../../nghiepvu/09-trien-khai/mghp-evidence-lifecycle-implementation-plan.md).

## Học bổng HB-REFACTOR-BACKEND — Java30/11/2026

Đổi tên/package Java, **không đổi schema/bảng/cột/FlywayV1–46**. Tên Entity mặc định và JPQL/scan/reflection đã cập nhật đồng bộ. Các tên trong mục lịch sử phía dưới là tên tại slice cũ.

| Entity hiện tại (sau `pbl6.ctsv.hocbong.`) | Bảng giữ nguyên |
|---|---|
| `kkht.dotxet.entity.DotXet` | `kkht_dot_xet` |
| `kkht.hocky.entity.HocKyHocBong` | `hb_hoc_ky` |
| `kkht.hocky.entity.AnhXaHocKyNguon` | `hb_anh_xa_ky_nguon` |
| `kkht.phamvi.entity.PhienPhamViDotXet` | `kkht_pham_vi_dot` |
| `kkht.phamvi.entity.NhomPhamVi` | `kkht_nhom_pham_vi` |
| `kkht.cauhinh.quytac.entity.PhienQuyTac` | `kkht_phien_ban_quy_tac` |
| `nhatky.entity.NhatKyHocBong` | `hb_nhat_ky` |

`DotXetRepository` giữ fence/CAS/projection, service/mapper dựng wirePage; `HocKyRepository` giữ kỳ/alias, `PhamViRepository` giữ snapshot/group. `HocBongAccess` tiếp tục sở hữu TX; `DauVaoDotXetService` điều phối input/replay/readiness, `NhatKyHocBongWriter` persist+flush đồng bộ cùngTX. Rowversion/CAS/lock resources/first-use/append-only và historyformat1/2/3 giữ nguyên. Rule list batch parentIDs trong một query, emptyIDs không query; get/PUT giữ khóa riêng. Binder DATE chuyển `kkht.cauhinh.quytac.entity.SqlServerLocalDateJdbcType` với semantics cũ. Không sửa persistence module khác; test helper `ScholarshipTestDatabase` giữ FQCN cho Foundation.

Đã kiểm379unit/provider và121SQL thật (116rollback trên DB test hiện có,5race trên DB riêng owner cấp); SQL Hibernate validate/JPQL/history/CAS/lateauditrollback/firstuse và freshV1–46 trên DB race đạt. DEVJARcuối6chặngthậtvàpostflightdữliệu/source-JAR-historyđãđạt; formalG8/engine/tích hợpngoài vẫn ngoài bằng chứng. Lệnh/giới hạn ở local [HB_REFACTOR_BACKEND_HANDOVER.md](../../my_docs/plans/archive/HB_REFACTOR_BACKEND_HANDOVER.md).


> **Migration hiện hành sau tích hợp main28/11:** main giữ V33 SHCN/V34 Học bổng; sáu migration MGHP local V33–V38 đã chuyển thành V35–V40, giữ SQL/checksum. Các đoạn có ngày nghiệm thu cũ bên dưới là lịch sử. [Mapping, backup và kiểm chứng](migration-main-reconciliation-20261128.md).

## Học bổng T03.3c — phạm vi format1/2, 29/11/2026

V41 (`V41__hoc_bong_scope_formats.sql`) mở rộng đúng hai bảng scope V19, không thay Foundation hoặc migration V1–V40.

| Entity Học bổng | Bảng / delta | FK / bảo vệ |
|---|---|---|
| `hocbong.kkht.scope.entity.RoundScopeVersion` | `kkht_pham_vi_dot`: thêm `dinh_dang_pham_vi` tinyint1/2, độc lập `phien_ban` | UNIQUE(id,format) cho composite FK của group; giữ parent/root pointer, revision, UTC/source checks và append-only |
| `hocbong.kkht.scope.entity.RoundScopeGroup` | `kkht_nhom_pham_vi`: format, scalar FK Ngành quốc gia/CTĐT, nhãn CTĐT Unicode; old major nullable theo format | Format1 giữ old major/new IDs NULL; format2 old major NULL/new IDs bắt buộc. FK parent+format và Foundation hiện có; filtered unique pair1/triple2, không cascade |

Entity khai báo rõ JDBC TINYINT; mặc định1 để giữ consumer0.3 trong giai đoạn chuyển, đường ghi2 phải đặt2 tường minh ở task d/g. Không đổi nghĩa `majorId` lịch sử hoặc backfill CTĐT; metadata/default của migration nhận diện rows cũ. API/service/UI0.4 và rollout DEV chưa thuộc task c. Kết quả kiểm và giới hạn tại tài liệu local [T03_3C_HANDOVER.md](../../my_docs/plans/archive/T03_3C_HANDOVER.md); không suy fresh-scope DDL là toàn bộ Flyway trên DB trống.

## Học bổng T03.3d-fix — scope Ngành/CTĐT, 30/11/2026

V42 bổ sung format3, giữ nguyên rows và CHECK/FK/unique/append-only của history1/2. Không sửa Entity/schema Foundation, không DROP `khoa_hoc`.

| Entity | Delta V42 | Bảo vệ |
|---|---|---|
| `RoundScopeVersion` | `phien_thanh_vien_nguon` varchar(43) nullable | CHECK: format3 bắt buộc membership revision riêng; format1/2 phải NULL. `phien_nguon` vẫn là revision catalogue, không đổi nghĩa giá trị cũ. |
| `RoundScopeGroup` | `khoa_hoc_id` nullable vật lý; thêm `loai_ctdt_snapshot` nvarchar(2), `hoc_ky_bat_dau_ctdt_id` bigint, `ma_ky_bat_dau_ctdt_snapshot` varchar(4) | CHECK: format1/2 vẫn bắt cohort; format3 cohort/old major NULL, national major/programme/start semester bắt buộc. Type NULL/CN/KS, mã kỳ YY10/20/21; FK start → hoc_ky; filtered UNIQUE(scope,program) cho3, parent+format FK và indexes1/2 giữ nguyên. |

Luồng mới đọc metadata CTĐT/Ngành/kỳ qua `ScholarshipScopeSource.programCatalog`; chỉ `programRoster` đọc SV theo tập programme IDs, dùng HOLDLOCK và index CTĐT đã có ở V1 để giữ range đến commit. Không dùng khoa_hoc hoặc kỳ nhập riêng SV; hai method catalog legacy chỉ giữ compatibility, consumer scope mới không gọi. Đọc history từ snapshot HB, không JOIN nguồn. `appendV3` nội bộ chưa mở full writer: T03.3g còn rule/options/inputRevision và transaction public; UI h/i, DEV k chưa rollout.

DB test d-fix đã nâng V41→V42 và Flyway validate; SQL/JPA/locks/upgrade rỗng–legacy phạm vi scope đã chạy. Bằng chứng, số ca và giới hạn trong tài liệu local [T03_3D_FIX_HANDOVER.md](../../my_docs/plans/archive/T03_3D_FIX_HANDOVER.md). Schema scope riêng không chứng minh full Flyway trên DB trống; DEV không thay đổi trong task này.

## Học bổng T03.3 — phiên quy tắc, 26/11/2026

| Module / Entity | Bảng / migration | FK / bảo vệ |
|---|---|---|
| Học bổng / `hocbong.kkht.configuration.rules.entity.RuleVersion` | `dbo.kkht_phien_ban_quy_tac`, V34;15cột gồm5JSON cấu hình typed tại API, phiên nghiệp vụ, hiệu lực, trạng thái/first-use và rowversion | `kkht_dot_xet.quy_tac_id` thêm FK/index tới root này; giữ FK scalar trong `ScholarshipRound`, không cascade hoặc trả Entity qua API |

RuleVersion dùng JPA/Repository trong transaction chung; SQL applock/row lock giữ cấp version và ETag, trigger ghi first-use thật từ đợt và bảo vệ lịch sử. `da_su_dung_luc`/rowversion đọc-only ở Entity; bỏ liên kết đợt không mở lại phiên đã dùng. JSON được trả qua DTO whitelist, ID/decimal string canonical; không dùng Entity hoặc JSON tùy ý làm DTO. Binder ngày SQL DATE dùng lại type HB hiện có cho đủ miền0001–9999. Không thay mapping Foundation/MGHP/DRL/SHCN hoặc V1–V32.

Kiểm thực thi T03.3: Hibernate validate + schema/FK/check/trigger/concurrency/rollback trên DB test HB riêng; launcher DEV validate và HTTP thật. Migration Học bổng đổi V33→V34 theo owner26/11/2026 để giữ V33 SHCN trên main; giữ nguyên SQL/checksum. Chi tiết/report/lệnh và trạng thái kiểm lại sau đổi số tại tài liệu local [T03_3_HANDOVER.md](../../my_docs/plans/archive/T03_3_HANDOVER.md); không diễn giải kết quả này thành nghiệm thu engine T05/T06.

> **Delta P10 22/11:** `DecisionEntities` map sáu bảng hiện hữu: Root→mghp_quyet_dinh, Version→mghp_phien_ban_qd, Minutes→mghp_bien_ban, Candidate→mghp_ung_vien_phien_ban_qd, Line→mghp_dong_qd, GrantedPeriod→mghp_khoang_huong. FK scalar, không cascade/xuyên module hoặc trả Entity ra API. V22 thêm fence/header/source snapshot/unique; V23 append-only children. Hibernate validate đã chạy trên SQL P10 và DEV V23. Không thay 24 resource/7 bảng P05 trong inventory lịch sử phía dưới.

Nguồn: migrations CTSV V1–V8 (và V83–V84 SYNC-04 bổ sung `CanBo`, `PhanCongCoVanLop` và đồng nhất 25/25 bảng đích dùng `ma_dinh_danh_ben_ngoai` + `dang_hien_dien_nguon`). Sau V93 còn 24 tài nguyên + 7 bảng hỗ trợ Foundation; 7 bảng P05. Auth 8 bảng và bảng kỹ thuật sync giữ JDBC.

| Module | Entity | Bảng | FK thành quan hệ LAZY | FK giữ ID ngoài tập Entity |
|---|---|---|---|---|
| Foundation | DonVi | `don_vi` | don_vi_cha_id → don_vi; he_thong_nguon_id → he_thong_ngoai | V84 thống nhất `dang_hien_dien_nguon bit NOT NULL DEFAULT (1)`, drop `dang_hoat_dong`/`dang_hoat_dong_nguon`; giữ vật lý `loai_don_vi`/`don_vi_cha_id` (cấm lọc trên Đường đọc 1). |
| Foundation | DanToc | `dan_toc` | he_thong_nguon_id → he_thong_ngoai | — |
| Foundation | QuocTich | `quoc_tich` | he_thong_nguon_id → he_thong_ngoai | — |
| Foundation | DiaPhuong | `dia_phuong` | he_thong_nguon_id → he_thong_ngoai | — |
| Foundation | HocKy | `hoc_ky` | he_thong_nguon_id → he_thong_ngoai | — |
| Foundation | KhoaHoc | `khoa_hoc` | he_thong_nguon_id → he_thong_ngoai | — |
| Foundation | NganhQuocGia | `nganh_quoc_gia` | he_thong_nguon_id → he_thong_ngoai; don_vi_id → don_vi (V67) | — |
| Foundation (retired V93) | NganhNoiBo removed | `nganh_noi_bo` dropped | No active FK/provider | Historical migrations unchanged |
| Foundation | ChuongTrinhDaoTao | `chuong_trinh_dao_tao` | nganh_quoc_gia_id → nganh_quoc_gia; hoc_ky_bat_dau_id → hoc_ky; hoc_ky_ket_thuc_id → hoc_ky; he_thong_nguon_id → he_thong_ngoai | — |
| Foundation | LopSinhHoat | `lop_sinh_hoat` | chuong_trinh_dao_tao_id → chuong_trinh_dao_tao; khoa_quan_ly_id → don_vi; khoa_hoc_id → khoa_hoc; he_thong_nguon_id → he_thong_ngoai | — |
| Foundation | SinhVien | `sinh_vien` | nguoi_dung_id → nguoi_dung; noi_sinh_id → dia_phuong; dan_toc_id → dan_toc; quoc_tich_id → quoc_tich; lop_hien_tai_id → lop_sinh_hoat; khoa_quan_ly_hien_tai_id → don_vi; khoa_hoc_hien_tai_id → khoa_hoc; chuong_trinh_hien_tai_id → chuong_trinh_dao_tao; hoc_ky_ap_dung_nguon_id → hoc_ky; hoc_ky_bat_dau_nguon_id → hoc_ky; hoc_ky_ket_thuc_nguon_id → hoc_ky; he_thong_nguon_id → he_thong_ngoai; hoc_ky_han_hoc_nguon_id → hoc_ky | V84 bỏ cột chức vụ của V30. Phân công SV được lưu theo lớp và kỳ. |
| Foundation | CanBo | `can_bo` | nguoi_dung_id → nguoi_dung; he_thong_nguon_id → he_thong_ngoai; don_vi_nguon_id → don_vi | V83 thêm 6 cột sync chuẩn + filtered unique `(he_thong_nguon_id, ma_dinh_danh_ben_ngoai)`; V84 backfill + drop `can_bo_ben_ngoai_id`, `la_giang_vien`, `ma_gv`, `hoc_ham`, `so_dien_thoai`; bảo toàn `nguoi_dung_id`. |
| Foundation | PhanCongCoVanLop | `phan_cong_co_van_lop` | lop_id → lop_sinh_hoat; can_bo_id → can_bo; hoc_ky_id → hoc_ky; he_thong_nguon_id → he_thong_ngoai; can_bo_chu_nhiem_id → can_bo | V83 thêm `dang_hien_dien_nguon`; V84 gỡ CHECK hiệu lực và drop `vai_tro_co_van`, `hieu_luc_tu`, `hieu_luc_den`. |
| Foundation | DuLieuHocVuDongBo | `du_lieu_hoc_vu_dong_bo` | sinh_vien_id → sinh_vien; hoc_ky_id → hoc_ky; chuong_trinh_dao_tao_id → chuong_trinh_dao_tao; qua_trinh_hoc_id → qua_trinh_theo_hoc; he_thong_nguon_id → he_thong_ngoai | dot_dong_bo_id → dot_dong_bo |
| Foundation | HocPhan | `hoc_phan` | he_thong_nguon_id → he_thong_ngoai | — |
| Foundation | KhungChuongTrinh | `khung_chuong_trinh` | he_thong_nguon_id → he_thong_ngoai; hoc_phan_id → hoc_phan; hoc_phan_duoc_thay_the_id → hoc_phan | — |
| Foundation | DiemKyHoc | `diem_ky_hoc` | he_thong_nguon_id → he_thong_ngoai; hoc_ky_id → hoc_ky; sinh_vien_id → sinh_vien; hoc_phan_id → hoc_phan; hoc_phan_tuong_duong_id → hoc_phan | — |
| Foundation | TieuThuc | `tieu_thuc` | he_thong_nguon_id → he_thong_ngoai | — |
| Foundation | PhongHoc | `phong_hoc` | he_thong_nguon_id → he_thong_ngoai | — |
| Foundation | LichSuDungPhong | `lich_su_dung_phong` | he_thong_nguon_id → he_thong_ngoai | — |
| Foundation | KhoaPhong | `khoa_phong` | he_thong_nguon_id → he_thong_ngoai | — |
| Foundation | ChiTietKhoaPhong | `chi_tiet_khoa_phong` | he_thong_nguon_id → he_thong_ngoai | — |
| Foundation | PhanLopRenLuyen | `phan_lop_ren_luyen` | he_thong_nguon_id → he_thong_ngoai; hoc_ky_id → hoc_ky; sinh_vien_id → sinh_vien; lop_ren_luyen_id → lop_sinh_hoat | — |
| Foundation | GhepLopSinhHoat | `ghep_lop_sinh_hoat` | he_thong_nguon_id → he_thong_ngoai; hoc_ky_id → hoc_ky; lop_goc_id → lop_sinh_hoat; lop_nhan_id → lop_sinh_hoat | — |
| Foundation | PhanCongLop | `phan_cong_lop` | he_thong_nguon_id → he_thong_ngoai, hoc_ky_id → hoc_ky, lop_id → lop_sinh_hoat, sinh_vien_id → sinh_vien | V83, SYNC-M1 |
| Foundation | HeThongNgoai | `he_thong_ngoai` | — | — |
| Foundation | QuaTrinhTheoHoc | `qua_trinh_theo_hoc` | sinh_vien_id → sinh_vien; chuong_trinh_dao_tao_id → chuong_trinh_dao_tao; khoa_hoc_id → khoa_hoc; hoc_ky_bat_dau_id → hoc_ky; hoc_ky_ket_thuc_nguon_id → hoc_ky; hoc_ky_ap_dung_trang_thai_id → hoc_ky; nguoi_xac_minh_id → nguoi_dung; he_thong_nguon_id → he_thong_ngoai | tep_can_cu_id → tep_dinh_kem |
| Foundation | LichSuTrangThaiSv | `lich_su_trang_thai_sv` | qua_trinh_hoc_id → qua_trinh_theo_hoc; hoc_ky_ap_dung_id → hoc_ky; he_thong_nguon_id → he_thong_ngoai; nguoi_xac_minh_id → nguoi_dung | — |
| Foundation | QuaTrinhThuocLop | `qua_trinh_thuoc_lop` | qua_trinh_hoc_id → qua_trinh_theo_hoc; lop_id → lop_sinh_hoat; he_thong_nguon_id → he_thong_ngoai; nguoi_xac_minh_id → nguoi_dung | — |
| Foundation | NguoiDung | `nguoi_dung` | — | Từ [V98](../../src/main/resources/db/migration/V98__authz_m3_users.sql), `dia_chi_email nvarchar(254)` cho phép `NULL`. Email có giá trị phải duy nhất. Giữ nguyên ID, FK, `authz_version` kiểu `bigint` chỉ đọc từ V60 và `phien_ban` kiểu `rowversion` từ V7. Auth lưu tài khoản đăng nhập riêng. |
| Foundation | VaiTro | `vai_tro` | — | V60: metadata `cach_gan`/`pham_vi_mac_dinh` nullable legacy, protected bit, rowversion BINARY(8) read-only; giữ ma128/ten512/active nullable |
| Foundation | PhanQuyenNguoiDung | `phan_quyen_nguoi_dung` | nguoi_dung_id → nguoi_dung; vai_tro_id → vai_tro; don_vi_id → don_vi; nguoi_cap_quyen_id → nguoi_dung | — |
| MGHP/P05 | MghpChinhSach | `mghp_chinh_sach` | — | — |
| MGHP/P05 | MghpPhienBanChinhSach | `mghp_phien_ban_chinh_sach` | chinh_sach_id → mghp_chinh_sach | nguoi_tao_id → nguoi_dung |
| MGHP/P05 | MghpTieuChiChinhSach | `mghp_tieu_chi_chinh_sach` | phien_ban_chinh_sach_id → mghp_phien_ban_chinh_sach | — |
| MGHP/P05 | MghpNhomYeuCauGiayTo | `mghp_nhom_yeu_cau_giay_to` | phien_ban_chinh_sach_id → mghp_phien_ban_chinh_sach | — |
| MGHP/P05 | MghpGiayToBatBuoc | `mghp_giay_to_bat_buoc` | nhom_id → mghp_nhom_yeu_cau_giay_to | — |
| MGHP/P05 | MghpDotXet | `mghp_dot_xet` | — | hoc_ky_id → hoc_ky; thong_bao_dot_xet_id → thong_bao; nguoi_khoa_id → nguoi_dung; nguoi_chot_hoi_dong_id → nguoi_dung; nguoi_tao_id → nguoi_dung; nguoi_khoa_cau_hinh_id → nguoi_dung |
| MGHP/P05 | MghpChinhSachDotXet | `mghp_chinh_sach_dot_xet` | dot_xet_id → mghp_dot_xet; phien_ban_chinh_sach_id → mghp_phien_ban_chinh_sach | tep_mau_don_id → tep_dinh_kem |

AUTHZ-M1 (V60) bổ sung `PhanQuyenNguoiDung.laGrantChuan` bit mặc định false, chỉ ghi lúc INSERT; rowversion BINARY(8) read-only. Giữ `@DynamicInsert`/`@DynamicUpdate`, toàn bộ width/NULL và unique legacy. Grant chuẩn khóa user trước DML; trigger không thay protocol khóa, CAS, audit và tăng authz_version trong cùng TX của command AUTHZ-03. Không dùng `@Version Long`.

Bảy bảng Foundation mới chưa cần Entity nghiệp vụ: `quyen`, `vai_tro_tran_quyen` (PK3 + UK4), `vai_tro_quyen` (PK4/FK4), `phan_quyen_nguoi_dung_tu_choi` (clustered PK grant/permission), `authz_catalog_meta`, `nhat_ky_phan_quyen`, `authz_idempotency_receipt`. FK danh mục/grant/actor dùng ID CTSV, NO ACTION, không cascade. Metadata singleton id1/version0 là dữ liệu kỹ thuật; V61 (AUTHZ-M2) seed Standby Catalogue: 8 role chuẩn, 6 quyền CTSV + 15 quyền ĐRL, 26 ceiling và template (4 admin/CTSV + 22 ĐRL), catalog_version=1; duy nhất CV/DRL/reconcile defaultDenied. Không chuyển grant legacy, không tài khoản/grant DEV và chưa bật enforcement. Upgrade SQL IT kiểm V59→V60→V61 trên DB AUTHZ riêng. V60 thêm 4 index phân công/vòng đời ĐRL, không thêm Entity/cột/FK vai_tro ở L2.

V66 giữ V60/V61 bất biến và chỉ loại `ctsv.student.read`/`ctsv.foundation.verify` cùng bốn binding liên quan. Catalogue mặc định sau V66 là 19 permission / 22 ceiling / 22 template, gồm hai binding admin/CTSV và 20 binding ĐRL; tám role chuẩn cùng role legacy vẫn được giữ. `catalog_version` tăng tương đối một lần; upgrade bảo toàn template tùy chỉnh/kill-switch/audit/receipt, không reseed cho đủ 22. Nếu DENY còn tham chiếu hai mã bị loại thì dừng `56601`. Mapping ba Entity không đổi; kiểm cài mới/nâng cấp hiện hành tra báo cáo AUTHZ-02 trong Plan của workspace.

V79 (hoàn tất lô `AUTHZ-M2`, giữ V60/V61/V66 bất biến) drop hẳn cột `mac_dinh_chan` (cùng `CK_vttq_default_mandatory`, `DF_vttq_denied`) trên `dbo.vai_tro_tran_quyen`, giữ bảng mẫu `dbo.vai_tro_quyen`, cập nhật `TR_vttq_authz_guard`, đổi `UX_pqnd_user_module_indefinite` thành `UX_pqnd_user_role_module_indefinite (nguoi_dung_id, vai_tro_id, ma_phan_he) WHERE la_grant_chuan = 1 AND hieu_luc_den IS NULL`, cập nhật `TR_pqnd_authz_guard` chỉ chặn chồng khoảng trên cùng `(nguoi_dung_id, vai_tro_id, ma_phan_he)` để mở kiêm nhiều vai trò trực tiếp đồng thời, và tăng `catalog_version` thêm 1. Mapping ba JPA Entity Foundation không đổi.

## MGHP/P06

Các entity sau thuộc `mghp.application.ApplicationEntities`. FK của luồng nộp ghi bằng ID local; repo resolve owner/version trước khi ghi. Root `Application.fence` ánh xạ read-only cột `phien_ban_ky_thuat` của V11.

| Entity | Bảng | Quan hệ dùng trong P06 |
|---|---|---|
| Application | `mghp_ho_so` | Đợt, sinh viên, quá trình, chính sách và phiên bản |
| Submission | `mghp_phien_ban_ho_so` | Root và người nộp; unique operationId |
| Document, EvidenceLink | `mghp_giay_to_ho_so`, `mghp_tep_minh_chung` | Bản nộp, yêu cầu giấy, người liên quan và tệp TEP đã commit |
| SemesterRequest, RelatedPerson, Comparison | `mghp_hoc_ky_de_nghi`, `mghp_nguoi_lien_quan`, `mghp_doi_chieu_ke_khai` | Snapshot của đúng bản nộp |
| ApplicationEvent, Supplement | `mghp_nhat_ky_ho_so`, `mghp_yeu_cau_bo_sung` | Audit chuyển trạng thái và đóng vòng khi rút; wire vòng thuộc P07 |
| Notification, Recipient | `thong_bao`, `nguoi_nhan_thong_bao` | Thông báo và mốc đọc riêng của người nhận |

## MGHP/P08

`mghp.application.EvaluationEntities` bổ sung mapping cho các bảng đã có trong baseline. V13 thêm rowversion và bảo vệ chain; không thay V1–V12 đã áp dụng. Repository JPA ghi Entity, SQL chuyên biệt giữ khóa/CAS/audit cùng transaction. Các FK dưới đây ghi bằng ID CTSV đã kiểm nguồn, không cascade xóa hoặc trả Entity ra API.

| Entity | Bảng | FK / bảo đảm chính |
|---|---|---|
| Evaluation | `mghp_danh_gia_dieu_kien` | XOR hồ sơ+bản nộp hoặc quyền+bản cập nhật; process/kỳ/policy/scope; predecessor và một draft/chain |
| Criterion | `mghp_ket_qua_tieu_chi` | Đánh giá và tiêu chí đúng phiên bản chính sách |
| Evidence | `mghp_can_cu_danh_gia` | Đánh giá, kết quả tiêu chí tùy chọn và giấy đúng bản nguồn |
| Period | `mghp_khoang_du_dieu_kien` | Đánh giá; giữ từng khoảng inclusive, không lấp khoảng trống |
| Benefit | `mghp_quyen_huong` | Sinh viên/process/policy/bản nộp nguồn; QH04 chỉ cập nhật dữ kiện rà soát |
| BenefitEvent | `mghp_bien_dong_quyen_huong` | Quyền hưởng/predecessor; observation append, không ghi lại sự kiện cũ |

`Evaluation.fence` và `Benefit.fence` ánh xạ read-only `rowversion` bằng JDBC BINARY. Strong ETag gắn đúng projection; khóa SQL Server và UNIQUE bảo vệ concurrency. Trigger giữ bất biến evaluation và các bảng con sau confirm, kể cả bản đã superseded. Confirm không cấp quyền hưởng; quyền synthetic chỉ có trong fixture DB P08, công bố thật thuộc P12.

## Học bổng/T01

Module Học bổng sở hữu bốn Entity trong `hocbong.kkht.round.entity` và bốn bảng mới của Flyway V14. Các quan hệ dùng ID scalar, với khóa ngoại trên SQL Server theo bảng dưới.

| Entity | Bảng | Khóa ngoại và ràng buộc |
|---|---|---|
| `ScholarshipSemester` | `hb_hoc_ky` | PK CTSV độc lập. Khóa duy nhất theo `nam_hoc`, `thu_tu_ky`. Thứ tự kỳ dương và ngày bắt đầu ≤ ngày kết thúc |
| `SourceSemesterMapping` | `hb_anh_xa_ky_nguon` | `hoc_ky_id` → `hb_hoc_ky`, `xac_nhan_boi` → `nguoi_dung`. Khóa duy nhất theo hệ thống, loại mã, mã kỳ và mã đợt, gồm ngữ cảnh `NULL`. Trigger bảo vệ alias đã dùng |
| `ScholarshipRound` | `kkht_dot_xet` | `hoc_ky_id` → `hb_hoc_ky`, `nguoi_tao_id` → `nguoi_dung`, cặp `anh_xa_ky_nguon_id`, `hoc_ky_id` → cặp `id`, `hoc_ky_id` của `hb_anh_xa_ky_nguon`. Số đợt dương và duy nhất trong kỳ. `quy_tac_id` chờ bổ sung FK ở T03 |
| `ScholarshipAudit` | `hb_nhat_ky` | `nguoi_dung_id` → `nguoi_dung`, `vai_tro_id` → `vai_tro`. `doi_tuong_id` là tham chiếu đa hình. Snapshot lưu JSON, thời điểm UTC và correlation UUID. Trigger từ chối sửa hoặc xóa bản ghi |

Alias T01 dùng hệ thống `CTSV`, loại mã `ctsv_hoc_ky_id` và PK nguồn Foundation dưới dạng chuỗi. `ScholarshipRound.version` ánh xạ `phien_ban_ky_thuat` dưới dạng `byte[8]` chỉ đọc qua JDBC BINARY.

## PRE-P10-01 — Entity/migration timeline, Gate B20/11

Nguồn [DATA-TL01–05](../../../nghiepvu/01-thiet-ke/api-data-readiness.md#timeline-schema-delta), [Detailed Plan §3/7](../../../nghiepvu/09-trien-khai/pre-p10-timeline-implementation-plan.md). Mapping đã triển khai: bổ sung Embeddable RoundSchedule và Entity MghpLichSuLichTrinh. V17 đã chạy trên ctsv_timeline_test_20261120; Hibernate validate đạt. Các bảng module khác và lịch sử migration cũ giữ nguyên.

| Owner | Entity dự kiến | Bảng / delta | Quy tắc |
|---|---|---|---|
| MGHP configuration | MghpDotXet hiện có | 8planned nullable scalar + actual close-review actor/time/source hash | Migration additive và Entity cùng thay khi Gate B; rowversion V8/CAS giữ, không planned vào cột actual/khóa cấu hình |
| MGHP configuration | MghpLichSuLichTrinh mới | mghp_lich_su_lich_trinh append-only, UNIQUE(round,revision), typed snapshots/FK round/actor/audit | Không JSON/cascade delete/Entity trả API; scalar FK ghi/LAZY association read-only; JPA/JDBC cùng TX, flush/refresh quanh CAS |

Giữ Auth/sync JDBC và mọi module khác; service dùng Entity/typed parameters/DTO whitelist. V17 additive/history append-only/closure marker, SQL/HTTP runtime và Entity validation có evidence trong Detailed Plan §11. Owner đã cho phép áp V14–V17; ctsv_dev hiện V17 và launcher/smoke4/4PASS, không reset dữ liệu hoặc account.

## Đợt xét: delta owner21/11/2026

V18 bỏ huong_dan_ke_khai/huong_dan_can_cu_nop_muon tại mghp_dot_xet; MghpDotXet, ConfigurationEntities/Mapper/Repository và wire hiện hành cùng bỏ hai field. Các entity/FK/rowversion/timeline/history khác giữ nguyên. Không sửa V1–V17.


**Delta review lifecycle22/11:** không thêm cột/bảng/Entity hoặc migration. ApplicationWorkflow là repository read projection trên hồ sơ/evaluation/receiving-round/candidate/publication hiện có; ReviewLifecycleRules phân loại trạng thái. status intake giữ nguyên, workflowStatus/evaluationAllowed là DTO, không lưu đè snapshot nguồn đã chốt. JPA validation/Flyway vẫn V23.

## P11 — văn bản và pipeline ký23/11

`mghp.application.SigningEntities` thêm5 Entity nghiệp vụ trên bảng đã có: Document→van_ban; DocumentVersion→phien_ban_van_ban; Link→mghp_lien_ket_phien_ban_van_ban; Request→yeu_cau_ky; Step→buoc_ky. FK scalar, không cascade, không trả Entity ra API. V24 bổ sung request rowversion read-only byte[8], checkpoint/lease/principal/output ở lan_goi_dich_vu_ky; không sửa V1–V23.

Attempt/receipt/artifact/certificate observation dùng JDBC chuyên biệt trong SigningRepository để giữ fencing/CAS/short transaction; storage bytes ở Cloudinary authenticated, metadata/ledger Shared Files. Dùng public ManagedFiles/FileReadPolicy, không import repository/entity Shared Files xuyên module. Thêm role PHT vào registry và danh mục role Foundation, không tự grant account. SQL/JPA mapping được validate trên DB P11 riêng; DEV nâng sau gate UI.

## Delta V31 — chốt hồ sơ online (25/11/2026)

Không thêm Entity/table. MghpDotXet và MghpLichSuLichTrinh thêm nguoi_chot_online_id bigint FK NguoiDung, thoi_diem_chot_online datetimeoffset(7), sha256_nguon_chot_online varchar(64). Tất cả nullable cho lịch sử cũ. Root tuple đủ3/không có3, bất biến sau chốt; history append-only hiện có tiếp tục bảo vệ. Migration hiện hành V31 giữ nguyên SQL/checksum của V26 MGHP cũ để nhường V26–V30 cho main; không chạy lại SQL đã áp dụng. Entity/JPA validation và CAS rowversion hiện hành giữ nguyên. Plan/evidence lịch sử: [stage handoff](../mghp/stage-handoff-20261125.md).

## ĐRL — Lô M1–M5 (`V104`–`V106`, `V115`–`V118`, `V120`, `V125`–`V126`, `V130`)

Module ĐRL ánh xạ 11 bảng nghiệp vụ dùng PK `ID bigint IDENTITY(1,1)` qua `DrlEntity`, ba cột `rowversion` trực tiếp trên các scope root, bảng revision kết quả và bảng lịch sử điều chỉnh trong schema `dbo` tại `pbl6.ctsv.drl.entity`. [V17](../../src/main/resources/db/migration/V17__drl_schema.sql) tạo các bảng nghiệp vụ ban đầu và view. [V26](../../src/main/resources/db/migration/V26__drl_dossier_freeze.sql) bổ sung `dbo.RLLopDot.NgayLapHoSo` kiểu `datetimeoffset(7) NULL`, ánh xạ thành `OffsetDateTime` với `@TimeZoneStorage(NATIVE)`. [V104](../../src/main/resources/db/migration/V104__drl_m1_sealed_forms.sql) bổ sung `PhienBanGocID` và `DaNiemPhong` cho `RLBieuMau`, hai field chỉ đọc qua JPA.

| Entity | Bảng `dbo` | FK giữ ID scalar `Long` → bảng/cột đích |
|---|---|---|
| `RlBieuMau` | `RLBieuMau` | `PhienBanGocID` → `RLBieuMau.ID` (NULL) |
| `RlNhomTieuChi` | `RLNhomTieuChi` | `BieuMauID` → `RLBieuMau.ID` |
| `RlBieuMauCt` | `RLBieuMauCT` | `NhomTieuChiID` → `RLNhomTieuChi.ID`, `TieuChiChaID` → `RLBieuMauCT.ID` (NULL) |
| `RlXepLoai` | `RLXepLoai` | `BieuMauID` → `RLBieuMau.ID` |
| `RlDot` | `RLDot` | `HocKyID` → `hoc_ky.id`, `BieuMauID` → `RLBieuMau.ID` |
| `RlKhoaDot` | `RLKhoaDot` | `DotID` → `RLDot.ID`, `KhoaID` → `don_vi.id`, `DaiDienKhoaID` → `can_bo.id` (NULL) |
| `RlLopDot` | `RLLopDot` | `KhoaDotID` → `RLKhoaDot.ID`, `LopID` → `lop_sinh_hoat.id`, `LopTruongID` → `sinh_vien.id` (NULL), `GVCNID` → `can_bo.id` (NULL), `NguoiXNCTSVID` → `nguoi_dung.id` (NULL) |
| `RlPhieu` | `RLPhieu` | `LopDotID` → `RLLopDot.ID`, `HocKyID` → `hoc_ky.id` (bất biến, cùng học kỳ với đợt), `SinhVienID` → `sinh_vien.id` |
| `RlPhieuDiemCt` | `RLPhieuDiemCT` | `PhieuID` → `RLPhieu.ID`, `BieuMauCTID` → `RLBieuMauCT.ID` |
| `RlHopLop` | `RLHopLop` | `LopDotID` → `RLLopDot.ID` |
| `RlVanBanKy` | `RLVanBanKy` | `LopDotID` → `RLLopDot.ID`, `PhienBanVanBanID` → `phien_ban_van_ban.id`; V120 `LayoutVersion nvarchar(64) NULL` preserves unknown historical layouts |

22 FK của 11 bảng nghiệp vụ giữ ID scalar, kể cả FK tới Foundation và bảng văn bản dùng chung. Giữ Entity và proxy trong nội bộ ĐRL. API và trao đổi xuyên module dùng DTO hoặc projection qua public boundary. Biên nhận lệnh `RLBieuMauBienNhan` ([V104](../../src/main/resources/db/migration/V104__drl_m1_sealed_forms.sql)) thuộc đường JDBC của biểu mẫu, có FK tới `nguoi_dung.id` và `RLBieuMau.ID`.

[V105](../../src/main/resources/db/migration/V105__drl_m2_round_schedule_and_versions.sql) (`DRL-M2`) cho phép cặp mốc Khoa lịch sử trên `RlDot` cùng `NULL`; bổ sung `NgayChotLop`, `NgayXNGVCN`, `NgayKhoaKy` kiểu `OffsetDateTime` và `XacNhanGVCN` kiểu `Boolean` cho `RlLopDot`; bổ sung `HanGiaHanSV` kiểu `OffsetDateTime`, `TongDiemLopChot` kiểu `BigDecimal` và `NguonDiemLopChot` kiểu `String` (`nvarchar(32)`) cho `RlPhieu`; bổ sung bảng JDBC `RLDotBienNhan` (PK actor + UUID, fingerprint `binary(32)`, unique `DotID`, FK tới `nguoi_dung.id` và `RLDot.ID`). V105 ban đầu tạo các bảng companion và trigger lan truyền phiên bản.

[V116](../../src/main/resources/db/migration/V116__drl_direct_aggregate_rowversions.sql) chuyển token kỹ thuật sang `PhienBan rowversion` trực tiếp trên `RLDot`, `RLKhoaDot` và `RLLopDot`. Các bảng `RLDotPhienBan`, `RLKhoaDotPhienBan`, `RLLopDotPhienBan`, `RLPhieuPhienBan` và `RLHopLopPhienBan`, cùng `RL_TouchAggregateVersions` và các trigger companion, được gỡ bỏ sau khi nâng cấp. Ghi phiếu, điểm nháp và nội dung họp không tăng phiên bản phân công lớp. Điểm danh chỉ kiểm tra khóa họp khi giá trị tham dự thay đổi. `RLDotPhienBanKetQua` vẫn giữ riêng vì là revision nghiệp vụ kết quả công bố.

[V106](../../src/main/resources/db/migration/V106__drl_m3_result_revision_and_history.sql) (`DRL-M3`) bổ sung `RlDotPhienBanKetQua` (`DotID bigint` là PK assigned-ID đồng thời là FK scalar tới `RLDot.ID`, `PhienBanKetQua bigint NOT NULL` bắt đầu từ `0` cùng giao dịch lập đợt) và `RlDot.PhienBanKetQuaCongBo` (`Long` nullable, chỉ có giá trị khi công bố ngoại trừ đợt legacy); ánh xạ `RlDieuChinhDiem` vào bảng lịch sử `RLDieuChinhDiem` dạng `@Immutable` với PK identity `ID` và 5 FK scalar `Long` (`PhieuID` → `RLPhieu.ID`, `XepLoaiTruocID`/`XepLoaiSauID` → `RLXepLoai.ID`, `TepToTrinhID` → `tep_dinh_kem.id`, `NguoiDieuChinhID` → `nguoi_dung.id`, dùng `UUID` cho `MaChongTrung`, `String` cho hash `char(64)` và `OffsetDateTime` native cho `ThoiDiemDieuChinh`); bổ sung bảng JDBC `RLDanhSachXetBienNhan` (PK actor + đợt + loại lệnh + UUID, FK tới `nguoi_dung.id` và `RLDot.ID`, lưu fingerprint `binary(32)`, body biên nhận JSON và tập ID sinh viên đã xác định).

[V115](../../src/main/resources/db/migration/V115__drl_round_management.sql) bổ sung sáu cột chỉ đọc qua JPA. Trigger duy trì `RlDot.DaTungCoSinhVien` (`Boolean`, bắt buộc) kể cả sau khi gỡ hết sinh viên. Khi thêm phiếu, JDBC lưu loại lớp, khóa học, hệ và lớp đào tạo tại thời điểm xét vào `RlPhieu.LoaiLopGhep` (`Boolean`), `KhoaHocID` và `LopDaoTaoID` (`Long`), `MaKhoaHoc` và `HeDaoTao` (`String`, tương ứng `nvarchar(128)` và `nvarchar(16)`). Năm cột này cho phép `NULL` để giữ nguyên phiếu cũ.

[V117](../../src/main/resources/db/migration/V117__drl_empty_draft_deletion.sql) bỏ `RlDot.DaTungCoSinhVien`. Đợt Đã lập được xét xóa theo danh sách hiện tại. Thêm phiếu không cập nhật phiên bản lịch. Hai bảng JDBC `RLDotBienNhan` và `RLDanhSachXetBienNhan` vẫn giữ `DotID` gốc sau khi xóa đợt.

[V118](../../src/main/resources/db/migration/V118__drl_ballot_semester_and_sealed_forms.sql) bổ sung `RlPhieu.hocKyId` (`Long`, bắt buộc, `updatable = false`). Học kỳ lấy từ đợt, mỗi sinh viên có tối đa một phiếu trong học kỳ.

[V120](../../src/main/resources/db/migration/V120__drl_dossier_layout.sql) bổ sung `RlVanBanKy.LayoutVersion` (`nvarchar(64) NULL`, không default/backfill) để lưu phiên bản bố cục PDF (`drl-dossier-5`), nâng tổng mapping JPA ĐRL lên **13 bảng JPA, 111 cột bảng và 29 FK scalar** cùng một view `@Immutable` 14 cột (kiểm bởi `DrlPersistenceIT`).

[V125](../../src/main/resources/db/migration/V125__drl_signing_ledger.sql) và [V126](../../src/main/resources/db/migration/V126__drl_signing_reconciliation.sql) bổ sung hai bảng kỹ thuật JDBC không ánh xạ JPA (`dbo.RLLenhKy` 28 cột / 8 FK và `dbo.RLDoiSoatKy` 20 cột / 5 FK), hai filtered unique index trên `dbo.yeu_cau_ky` cho adapter `ctsv-drl-b5h-v1` và hai trigger outbox XOR.

[V130](../../src/main/resources/db/migration/V130__drl_m3_integrity_and_score_range.sql) (nhường V129 cho owner khác) không thêm bảng hoặc cột mới: bổ sung trigger `TR_RLDieuChinhDiem_LichSu` (`51720`, `51722`) và `TR_TepDinhKem_DrlToTrinh` (`51724`, phối hợp `FileMetadata.links` nhận biết `RLDieuChinhDiem.TepToTrinhID`), giữ `FORCESEEK` cho `TR_RLPhieuDiemCT_Diem` và thêm covering index `IX_RLPhieuDiemCT_Phieu_Tong` trên `RLPhieuDiemCT(PhieuID) INCLUDE (DiemCN, DiemLop)`.

Read-model `RlKetQuaSv` ánh xạ view `dbo.RLKetQuaSV` bằng `@Immutable`, dùng `PhieuID` làm `@Id`. View giữ 9 cột ban đầu `PhieuID`, `SinhVienID`, `LopDotID`, `DotID`, `HocKyID`, `TongDiemCN`, `TongDiemLop`, `XepLoai`, `DaCongBo` và thêm 5 cột `TongDiemLopChot`, `NguonDiemLopChot`, `TongDiemCTSV`, `DiemCuoi`, `XepLoaiLop`. View là projection 14 cột dùng cho truy vấn đọc.

- Service ĐRL quản lý giao dịch, repository thực thi SQL qua `JdbcTemplate`. Hibernate kiểm tra 14 `@Entity` bằng `ddl-auto=validate`. Helper JPA `DrlRepository` chỉ dùng trong test tại `pbl6.ctsv.drl.fixture.DrlRepository`.
- `DrlConfiguration` đăng ký `DrlPhysicalNamingStrategy`, mặc định `hibernate.hbm2ddl.jdbc_metadata_extraction_strategy=individually` và `DrlContextualRoleContributor`. Strategy giữ nguyên tên PascalCase đã quote của ĐRL trong các danh sách `TABLES` và `COLUMNS` và dùng quy tắc mặc định cho các tên khác. Nếu bổ sung bảng, view hoặc cột PascalCase cho ĐRL, cập nhật danh sách tương ứng cùng annotation mapping và kiểm lại Hibernate validate.

**Phạm vi Hibernate validate đã ghi nhận ở DRL-02.2**

- **SQL Server test `ctsv_drl_fresh_test`.** `DrlPersistenceIT` chạy `ddl-auto=validate` với scan toàn bộ `pbl6.ctsv` và kiểm đếm 91 mapping gồm ĐRL 12, Foundation 31, MGHP 38, Học bổng 6 và SHCN 4.
- **DEV `ctsv_dev`.** Log khởi động JAR qua launcher với profile `dev` ngày 24/11/2026 ghi nhận `EntityManagerFactory` mặc định khởi tạo thành công và backend đã khởi động với `ddl-auto=validate`. Mốc 91 là số đếm của SQL IT. Lượt DRL-02.3 chỉ đối chiếu tài liệu và bằng chứng đã có.

## P12 — công bố và Portal26/11/2026

- `PublicationEntities.Publication` → `mghp_cong_bo`; scalar FK version, actor, notification và hai file bằng chứng P11. V33 additive thêm2FK tới `tep_dinh_kem` và2hash nullable cho lịch sử cũ; ghi mới luôn đủ bộ, trigger append-only. `ly_do_chan_cong_bo` trên version QĐ là marker readonly, không sửa snapshot hoặc mở API correction.
- `PublicationEntities.Result` → `mghp_ket_qua_hoc_ky`; scalar FK student/process/term/policy/line/benefit/evaluation. Không cascade, không trả entity qua API. Tái dùng Benefit/BenefitEvent P08; root không thay lịch sử công bố, event/result lưu từng kỳ.
- `PublicationRepository` dùng JPA cho aggregate có identity và JDBC chuyên biệt cho Portal outbox/projection có CAS/unique hiện hành; flush trước native write. Consumer không truy cập field của repository proxy.
- Tái dùng `cong_sv_su_kien_cap_nhat`, `cong_sv_thong_tin_sv`, `cong_sv_ket_qua_mghp`; không tạo scheduler engine/bảng message mới. Job result có `sinh_vien_nguon_id=NULL` theo XOR, student được lấy từ FK result, trạng thái DB `pending/failed/processed`. Projection trạng thái `granted/adjusted/revoked` theo enum có sẵn. Portal `sinh_vien_id` là ID profile, không nhầm ID canonical student.
- Công bố/worker cùng transaction manager, không network trong TX. ManagedFiles/CMS đọc bytes ngoài TX rồi recheck metadata/fence trước commit. Hạ tầng/test/evidence thực tế tại Detailed Plan P12, không suy mapping này là runtime PASS.

### P12 completion delta27/11

V34 additive: MghpDotXet thêm thoi_diem_hoan_tat (datetimeoffset7, nullable) và cong_bo_hoan_tat_id (nullable scalar FK mghp_cong_bo). Không Entity mới, không cascade hoặc sửa schema cũ; actor completion đọc từ publication. Pair/state CHECK và trigger bảo toàn metadata khi đã ghi. Legacy completed cả hai null vẫn đọc được, không backfill ngày giả.

<!-- v1-checklist-v2-20261128 -->
## V35 — checklist online28/11

OnlineChecklistSnapshot (entity name MghpOnlineChecklist) → mghp_checklist_online; scalar FKs ho_so_id/phien_ban_ho_so_id/phien_ban_chinh_sach_id/nguoi_xac_nhan_id, không cascade hoặc association bắt buộc. Snapshot items/checkedKeys là JSON audit bất biến có version, không serialized Entity. Evaluation thêm nullable onlineChecklistId FK; server pin đúng approved source. OnlineChecklistRepository dùng JPA persist + JDBC source/history reads và lock hiện hành; audit/snapshot/root cùng TX. Hibernate validate và13ca SQL/HTTPS đã chạy trên DB riêng, DEV V35 launcher đã lên. Không thay tổng Entity91 của mốc DRL24/11 thành số hiện hành. [Evidence](../mghp/mghp-v1-checklist-v2-simplification-report.md).


## Policy catalog28/11

Ba entity PolicyCatalogEntities.Root/Version/Revision ánh xạ lần lượt mghp_policy_catalog_root/mghp_policy_version_config/mghp_policy_content_revision. Scalar FK, không cascade xóa dữ liệu nghiệp vụ; rowversion BINARY(8) read-only cho Root/Version, không dùng @Version Long. Physical typed revisions giữ FK lịch sử, ORM không tạo schema. [Thiết kế](../../../nghiepvu/01-thiet-ke/ctsv/policy-catalog-management.md). Không thay số đếm lịch sử của inventory trước đây thành tổng hiện hành.

## Học bổng T03.3e/f/g — 30/11/2026

- `RuleVersion` → `kkht_phien_ban_quy_tac`: V43 thêm `dinh_dang_quy_tac` tinyint default1, `so_quyet_dinh` nvarchar(128) nullable và `ke_thua_tu_id` bigint nullable scalar self-FK, không cascade. Format1 giữ JSON/ID/version/usedAt lịch sử; format2 có quyết định/parent, tie JSON và hai cột suất cuối NULL theo CHECK. Unique filtered index bảo đảm một bootstrap format2; trigger kiểm parent/version order, định danh bất biến và nội dung parent đã có con/đã dùng. V45 phân biệt lỗi used và parent có con; giữ first-use/sticky guards V34. Không chuyển legacy thành1414 hoặc sửa migration đã áp.
- `ScholarshipRound` → `kkht_dot_xet`: V44 thêm `ap_dung_dieu_kien_tot_nghiep` bit nullable, `loc_loai_ctdt` nvarchar(16) nullable và `phien_ban_dau_vao` int default0. Legacy giữ NULL/NULL/0. Bản đã cấu hình có counter≥1, rule2, scope3 thuộc đúng root và đủ hai lựa chọn; input thay đổi tăng đúng1, không downgrade/jump hoặc tăng counter với no-op. V46 chặn gán rule2 cho root counter0. Root có thể stage0/ruleNULL rồi hoàn tất cùng transaction với scope/options/audit; không endpoint ghi dở.
- `RoundRepository` dùng native CAS cho toàn bộ input, flush trước SQL và clear sau. Rowversion BINARY(8) vẫn chỉ đọc; không `@Version Long`. `RulePolicyAccess` là public application boundary trong Học bổng; round consumer không dùng Entity/repository rules. Application lock rule→round, root/ETag và policy row giữ cùng transaction với source locks/first-use/audit.
- Không thêm Entity/bảng variant hoặc sửa Foundation. Source V1–46 duy nhất; test DB được cấp riêng đã nâng bảo toàn và Flyway/Hibernate validate. Lượt cuối351 unit/provider/MockMvc/HTTP transport và107 SQL integration PASS0fail/error/skip; SQL postflight8 bảng giữ count/checksum các cột cũ. Module DDL rỗng/legacy không thay full fresh DB; formal G8/full JWT+SQL+TCP/DEV rollout chưa xác minh. Chi tiết lệnh và giới hạn tại tài liệu local [T03_3EFG_HANDOVER.md](../../my_docs/plans/archive/T03_3EFG_HANDOVER.md) (không nằm trong Git); không suy DEV đã lên46 từ kết quả test DB.

## Học bổng T03.5 — quỹ nhóm, 02/12/2026

- `hocbong.kkht.cauhinh.quy.entity.NhomQuy` → `kkht_nhom_quy` (V69): unique Foundation học kỳ + Khóa + Ngành nội bộ; scalar FKs, không cascade. Số dư nullable `decimal(37,12)` do owner nạp, không chuyên viên nhập hoặc tự mặc định0. SQL rowversion BINARY(8) chỉ đọc. Pointer hiện hành có composite FK tới đúng root/phiên.
- `PhienQuy` → `kkht_phien_quy`: append-only, predecessor trong cùng root, unique(root,version), actor/time/correlation/basis. Tổng học phí `decimal(35,10)`, số dư/phát sinh `decimal(37,12)`, ngân sách `decimal(38,12)`; phép nhân8% và cộng giữ chính xác scale12, không chặn số dư/ngân sách âm. Không copy raw SV/điểm/phí và không thêm source-seal/coverage flag.
- `QuyRepository` dùng JPA cho entity/history; native SQL chỉ fence `hocbong:fund:<Foundation kỳ>:<Khóa>:<Ngành nội bộ>` và khóa root. AFTER INSERT phiên kiểm Exclusive applock + expected rowversion + predecessor/number/opening rồi CAS pointer ngay cùng TX. Append-only/identity/pointer/CHECK/FK bảo vệ SQL; flush trước native/insert, clear sau trigger. Không `@Version Long`.
- `HocBongAccess` giữ một transaction cho ngữ cảnh hiện hành → fund fence/root → Foundation facts → append/pointer → audit. Mất response đọc lại current/history; conditional PUT không thêm receipt/replay mới. No-op không thay phiên/pointer/tag/audit/đợt. Số dư và lịch sử quỹ dùng chung giữa các đợt cùng nhóm/kỳ; không nhân ngân sách theo đợt. Các migration V1–68 và reader lịch sử giữ nguyên. Runtime evidence nằm ở runbook HB khi thực thi, không suy mapping này là PASS.

## Học bổng T04.4 — tuition versions and full input, 01/12/2026

- `hocbong.kkht.hocphi.entity.HocPhiSinhVienKy` → `kkht_hoc_phi_sinh_vien_ky` (V58): scalar FKs to student, HB semester, origin batch and confirming actor. Append-only exact `decimal(28,10)` amount, source/profile/raw provenance, unique(student,semester,version) and unique(student,semester,basis digest). Confirmed zero is present data; NULL is never converted to zero. V59 indexes origin batch lookups.
- `LanDongBoHocBong` also represents `DAU_VAO_DOT` with an exact academic parent, tuition count and versioned import metadata. Read-only SQL rowversion remains a byte array. READY content/receipt is immutable; batch type separates academic and full-input readers.
- Full-input `SnapshotSinhVien` rows carry scalar composite FKs to the exact academic student snapshot and exact tuition version for the same student/semester. Course readers follow that academic snapshot FK, without copying or joining current source grades. Historical readers never select latest tuition.
- `DotXet.boDuLieuHienTaiId` → matching READY full-input batch of the same round/context. Final confirmation owns one caller transaction for fees, copies, READY seal, root rowversion CAS, receipt and audit. Real scope/config changes and successful academic refresh clear the pointer; no-op keeps it. `inputRevision` continues to count scope/config changes only.
- XLSX parsing and any external network calls stay outside the SQL transaction. T04.4 uses stored confirmed HB versions and explicit file fallback; no Finance provider, inferred money, fund readiness or engine proof is fabricated. Auth/Foundation/Shared runtime/schema are unchanged. Applied V56/V57 are preserved; V58/V59 are additive.

## Học bổng T04.3 — academic component, 01/12/2026

- `hocbong.kkht.snapshot.entity.LanDongBoHocBong` → `hb_lan_dong_bo`: receipt unique(actor,requestId), context/rule/source/membership/prepared revisions, counts, PREPARING→READY atomically. READY content/receipt immutable; component only, no full-run pointer yet.
- `HoSoKy` → `kkht_ho_so_ky`: unique(SV,hb-kỳ), nullable graduation Boolean with source/time loaded by data owner. Missing is never false; no inferred graduation or extra unfinished-course field.
- `SnapshotSinhVien` → `kkht_snapshot_sinh_vien`: unique(batch,SV), composite FK to batch/semester and profile/SV/semester. Academic average NULL retains the person and explicit not-assessed reason; immutable copied identity/academic/graduation/provenance.
- `SnapshotHocPhan` → `kkht_snapshot_hoc_phan`: unique(snapshot,source-grade-row), all selected course/retake rows and raw provenance; `decimal(28,10)` matches Foundation source, including skipped condition data. V57 extends the V56 precision without rewriting applied migration history.
- Scalar FKs only, no cascade deletion or cross-module Entity/repository import. JPA caller transaction owns all writes/audit; flush/clear around fenced root rowversion CAS. No schema changes to Auth/Foundation/Shared, no money table/worker/full-ready pointer in this task. Root inputRevision remains for scope/config only.

## Học bổng T03.3j/k — ngừng tổ hợp và cutover DEV, 30/11/2026

- Gỡ Entity `TrainingCombination`, repository/service/usage/controller/config/DTO/rules thuộc HB; sáu route tổ hợp ngừng, không có consumer HB mới. Bảng `hb_to_hop_dao_tao`/14 cột/3 FK/trigger/index và V28 giữ nguyên; không DROP hoặc sửa migration đã áp. Public Foundation `ScholarshipCombinationSource`/provider/bean/test giữ ngoài phạm vi ownership. Không phục hồi UI tổ hợp.
- `SqlServerLocalDateJdbcType` chuyển từ package combination/entity sang rules/entity, tiếp tục phục vụ `RuleVersion` với cùng semantics SQL DATE. Không thêm Entity, thay schema nguồn hoặc cơ chế rowversion/transaction của đợt/quy tắc. Không cập nhật các tổng mapping lịch sử của module khác trong inventory.
- Source/JAR/test/DEV thực tế đều V1–46. Không có migration pending, không chạy nâng lại. JAR không còn class package HB combination; all46 SQL source/JAR khớp byte, DEV history/checksum không đổi, Hibernate validate qua startup. Backup DEV COPY_ONLY/CHECKSUM và VERIFYONLY trước seed đã đạt; 15 bảng giữ projection dữ liệu cũ, gồm 3585 SV CSV cũ. Seed chỉ thêm nguồn/lịch sử SYN riêng, idempotent, không reset account/quyền/CSV hoặc ghi engine proof.
- Kiểm cuối: 370 unit/provider/MockMvc/HTTP có mock + 50 SQL thật + 64 Node + 10 fixture guards, 0 fail/error/skip; 6 chặng DEV HTTPS/JWT/Tomcat/HB/Foundation/SQL thật đạt, gồm CV create/edit/readback/legacy và SV403. Scope/rule UI h/i đã nối0.5; dữ liệu thử và lệnh ở [runbook HB](../../tools/dev/hocbong/README.md). Không suy formal G8/kiểm độc lập/full fresh DB/engine/dịch vụ ngoài đã đạt. Chi tiết log/giới hạn ở local [T03_3JK_HANDOVER.md](../../my_docs/plans/archive/T03_3JK_HANDOVER.md), không nằm trong Git.

## MGHP truy lĩnh — delta 02/12/2026

- `BackpayEntities.Confirmation` → `mghp_truy_linh_xac_nhan`: đợt nguồn/SV, ghi chú riêng, revision, source/selection hash, snapshot và rowversion SQL chỉ đọc. Unique đợt–SV; CAS và audit chung trong transaction.
- `BackpayEntities.Period` → `mghp_truy_linh_ky`: kỳ/nguồn học phí và snapshot; FK xác nhận–SV, unique SV–kỳ xuyên đợt. `BackpayEntities.Export` → `mghp_truy_linh_lan_xuat`: operation UUID, snapshot/hash bất biến, trigger cấm sửa/xóa. Scalar FK, không cascade, không trả Entity ra API.
- V65 additive; không thay schema Auth/Foundation/Học bổng. MGHP đọc học phí qua public `foundation/api/PaidTuitionSource`, không dùng repository/entity Học bổng. Projection read-only Foundation giữ transaction caller, không gọi sync/SIS.
- Truy lĩnh chỉ ghi đề nghị/xác nhận và danh sách Excel; không sửa kết quả công bố/quyền hưởng hoặc ghi nhận chi trả. Snapshot xuất cũ và replay không phụ thuộc metadata nguồn hiện hành; lệnh mới kiểm nguồn/ETag/quyền hiện hành.
- Không sửa các mốc đếm Entity/migration trong evidence lịch sử bên trên thành số runtime mới. Plan/contract: `nghiepvu/09-trien-khai/mghp-backpay-implementation-plan.md`, `nghiepvu/01-thiet-ke/ctsv/api-contracts/mghp-backpay-api.md`.

## SHCN-P2-01 — bảng Pha 2, V80 (10/12/2026)

`V80__shcn_phase2_tables_and_triggers.sql` bổ sung đúng bốn bảng SHCN, không seed/RBAC và không DDL `dbo.*`. Migration giữ V1–V79 bất biến; dừng nếu còn lịch sử hủy cần đối chiếu, không tự xóa dữ liệu.

| Entity (package `pbl6.ctsv.shcn`) | Bảng `shcn` / số cột | FK scalar ghi → association LAZY chỉ đọc |
|---|---|---|
| `thongbaodot.entity.ThongBaoDot` | `shcn_thong_bao_dot` / 13 | `ma_dot` → `dot` |
| `bienbanlop.entity.BienBanLop` | `shcn_bien_ban_lop` / 17 | `ma_dot` → `dot`; `ma_lich_hop` → `lichHop`; `ma_mau` → `mau` |
| `baocaokhoa.entity.BaoCaoKhoa` | `shcn_bao_cao_khoa` / 13 | `ma_dot` → `dot` |
| `kiennghi.entity.KienNghi` | `shcn_kien_nghi` / 15 | `ma_dot` → `dot`; `ma_bien_ban` → `bienBan`; `ma_kien_nghi_tong_hop` → `kienNghiTongHop` |

Tám FK đơn, `NO ACTION`, không cascade hoặc association sang `dbo.*`. `rowversion` là `byte[]` BINARY chỉ đọc và getter defensive copy; `nvarchar` dùng `@Nationalized`, `datetimeoffset(7)` dùng native timezone. Không `@Version` hoặc thay đổi persistence unit.

`MauBienBan` thêm `cau_hinh_hanh_chinh nvarchar(max) NULL`, CHECK JSON; trigger cho cập nhật hành chính ở `DA_DUYET_KY` và khóa mẫu ở `DA_DUYET_KY`/`DA_PHAT_HANH`. `DotSinhHoat` bỏ `maNguoiHuy`, `ngayHuy`, `lyDoHuy`; trạng thái `DA_PHAT_HANH` khóa toàn dòng. Repository xóa thông báo `NHAP` trước xóa đợt, chặn thông báo ngoài nháp và chặn tạo nháp cùng kỳ đang chờ Phó phòng.

`ShcnPhase2EntityTest` kiểm metadata ngoại tuyến toàn CTSV và defensive copy; `ShcnPhase2TablesIT` kiểm SQL/trigger/repository, boot Hibernate `validate` toàn CTSV. Chế độ DB test riêng hỗ trợ fresh V1→V80 và upgrade V79→V80; chế độ DEV được owner cho phép chỉ kiểm DB đã migrate, fixture SHCN riêng luôn rollback, không migrate/reset/clean từ test. Bằng chứng và giới hạn: [bàn giao P2-01](../shcn/p2-01-20261210.md).

## HPTS — tuition split (V88)

`foundation.entity.HocPhiSinhVienKy` / `FoundationHocPhiSinhVienKy` maps nullable `hoc_phi decimal(28,10)` (tuition due), separately from non-null `hoc_phi_da_nop` (actual paid). `HocVuHocBongTheoKySource.docTrangHocPhiTach` returns both amounts in <=200-student keyset batches with its own revision namespace. Existing source read/hash shapes remain unchanged.

`hocbong.kkht.xet.entity.KetQuaXet` maps both immutable values: existing getHocPhi()/hoc_phi_da_nop remains paid; getHocPhiPhaiNop()/hoc_phi is due. Format3/engine KKHT-GROUPS-FULL-2 calculates the scholarship from due, while group financial reconciliation sums paid across every status. Historical format1/2 rows are not backfilled; engine1 continues its paid formula. V88 extends existing checks/publication/selection/export triggers in place, preserves append-only/fence/lease/generation/exact-hash safeguards and creates no tables or FKs. Upgrade/fresh verification status belongs in the task handover, not this mapping inventory.

## NCTDT-00..05 — configured programme groups (V89–V92)

| Entity / owner | Table / scalar FK |
|---|---|
| `hocbong.kkht.cauhinh.nhomctdt.entity.NhomCtdt` / HB | `hb_nhom_ctdt`: `khoa_hoc_id` → Foundation `khoa_hoc`; `nganh_quoc_gia_id` → Foundation `nganh_quoc_gia`; actor, UUID/hash receipt, member revision, soft delete, nullable future Council freeze, read-only SQL `rowversion` |
| `hocbong.kkht.cauhinh.nhomctdt.entity.ThanhVienNhomCtdt` / HB | `hb_nhom_ctdt_thanh_vien`: programme PK/FK → Foundation `chuong_trinh_dao_tao`; `nhom_ctdt_id` → group. Programme PK enforces one current group globally. No group FK added to Foundation CTĐT. |
| `hocbong.kkht.phamvi.entity.NhomPhamVi` / HB | Existing `kkht_nhom_pham_vi` adds actual group FK, selected member revision and saved group name. Writer stores exact immutable `ctdt_json` metadata; current scope reader joins configured membership and reports revision mismatch. |
| `hocbong.kkht.cauhinh.quy.entity.NhomQuy` / HB | Existing `kkht_nhom_quy` adds nullable configured-group FK. Unique group+Foundation semester; unmapped legacy opening roots remain unchanged and are not transferred to a new group. |
| `hocbong.kkht.xet.entity.KetQuaXet` / HB | Existing `kkht_ket_qua_xet` adds `nhom_ctdt_id`; new result/ranking/fund/output identity is the configured group, never an internal-major ID. |

All new FK writes are scalar, no cascade delete or cross-module Entity graph. `NhomCtdtDanhMucSource` is a metadata-only Foundation public port (cohorts, national majors/faculties, direct CTĐT relation/start). Its repository owns SQL, not the HB service; it never scans students, grades or fees to build selectors.

Caller `HocBongAccess` owns one local transaction for group+members+opening balance+audit, and one for round+scope+snapshot+configuration+inputRevision+audit. Order remains policy → rounds fence → `hocbong:configured-groups:1` → group/fund/run. Config-only CRUD takes config/group first and does not acquire round locks or update all affected rounds. CAS uses SQL rowversion; native member replacement flushes/clears; new group refreshes after trigger/rowversion generation. Fund lock resources use `hocbong:configured-fund:<semester>:<cohort>:<group>`.

V89 creates the two configuration tables; V90 requires owner-cleaned operational KKHT data and updates scope/pipeline guards without deleting rows; V91 adds published student+semester overlap, root-cohort and selection/export member guards; V92 corrects exact CN/KS source comparison (SQL trailing-space equality must not normalize unknown values). Historical funds/results/selections/exports use stored immutable basis/refs. Current member JOINs do not rewrite old snapshots.

Physical retirement of `nganh_noi_bo`, legacy FK/format columns and `kkht_hoc_phi_sinh_vien_ky` is deferred to **NCTDT-07**, after consumer retirement. Council confirmation and activating the freeze in the real workflow are **NCTDT-06 / T08.5**; neither a completed run nor an Excel export freezes membership. Runtime verification belongs in the local NCTDT handover; this inventory is not evidence of fresh migration or Council completion.

## Nguồn học phí full-pair — source 16/12/2026, DB chưa áp

HP-SYNC-06/07 sau đó đã kiểm35 SQL nguồn,13 schema CTSV,55 hai-backend và36 HB SQL/JPA. V100 thêm GO trước lần áp thành công đầu tiên; V101 giữ nguyên; V102/V103 mở hai CHECK tổng mục/thứ tự từ25 lên26, giữ history và WITH CHECK. Writer temp strings dùng DATABASE_DEFAULT, không đổi collation toàn DB. DEV hiện CTSV103/SIS9,11.121 tổng đối chiếu đúng và25 bảng HB giữ SHA256. Agent đã migrate DEV không đúng quy tắc owner tự migrate; không coi kết quả kỹ thuật là chấp thuận quy trình/owner nghiệm thu. Xem [bàn giao và runbook hiện hành](tuition-full-pair-sync.md); đoạn dưới là snapshot trước kiểm thật.

CTSV V100 thêm hai FK lineage từ hoc_phi_sinh_vien_ky tới dong_bo_luot (luot_thuc_nop_id/luot_phai_nop_id), báo cáo doi_chieu_json trên dong_bo_luot và miền signed due/paid riêng mapping tuition-full-sum-21-to-20-1. Writer JDBC chuyên biệt tổng hợp hai full export trong một transaction, không mirror chi tiết thường trực và không chuyển sang Entity.save(). V101 hỗ trợ FULL-3/result4/fund basis2; giữ migration và lịch sử cũ. Đào tạo V9 tạo đúng hai bảng raw HocPhiNop/HocPhiCanNop; raw kỳ20/21 giữ riêng. [Contract, mapping và rollout](tuition-full-pair-sync.md). SQL Server/fresh/upgrade/Hibernate-runtime trong lượt này NOT VERIFIED.
## KKHT final list and publication — V129 (24/12/2026)

`hb_cong_bo` is the only new table: immutable publication identity, exact confirmed review, shared final-list signing request/output file, publisher, operation UUID and timestamp. It is written/read through the specialized JDBC use case in `hocbong/kkht/kysobienban/KyDanhSachService`, inside its caller transaction; it is not a second copy of award rows or a generic mutable CRUD entity. FKs/UQs and scoped triggers enforce exact signed output and append-only publication. No new signing table or result/amount columns.

List PDFs reuse `hb_tai_lieu_nghiep_vu` (`DANH_SACH_KET_QUA`, pinned Council revision, round scope) and shared document/version/files/signing tables, adapter `ctsv-hocbong-awards-v1`. The same HB signing engine/worker supports two slots PP→PHT and preserves three-slot minutes CV→PP→PHT. Upload recovery pins actor/key/review/original ETag in existing immutable `hb_nhat_ky` before network. V1–V128 remain unchanged. [Contract/OpenAPI](hoc-bong-final-list-publication.md) separates implemented source from TEST/REAL rollout.

---


## Học bổng — biểu mẫu phiên bản, V132 (25/12/2026)

| Entity | Bảng | Sở hữu và tham chiếu |
| --- | --- | --- |
| `pbl6.ctsv.hocbong.forms.entity.FormVersion` | `hb_form_phien_ban` | Học bổng; scalar FK `phien_cha_id` tự tham chiếu, `nguoi_tao_id`/`nguoi_phat_hanh_id` → Foundation `nguoi_dung`; rowversion 8bytes read-only. Không import Entity/Repository Foundation để ghi nguồn |

Một dòng cho một phiên TT/DH; JSON definition/rules schema1, mã/loại/parent/number bất biến, một NHAP/mã, PHAT_HANH bất biến. Entity được JPA ghi trong transaction caller; repo giữ applock/rowlock SQL, flush/clear/refresh và ETag/CAS. Receipt lệnh dùng hb_nhat_ky/NhatKyHocBong đã có, thêm index actor/key và trigger riêng chỉ cho loại form; không thêm bảng receipt/audit/file.

V132 còn đăng ký đúng hai capability quản lý form qua catalog/cap/default CV, không tự đổi user-selected grants. Upgrade131→132 đã kiểm trên guarded TEST cùng Hibernate validate; runtime DEV do owner, không suy từ tài liệu này. [Contract và ranh giới public consumer](hoc-bong-forms.md) · [OpenAPI](hoc-bong-forms.openapi.json).


**Tự sinh mã, follow-up25/12/2026:** Không có DDL/migration mới. Backend cấp mã `bm_<UUIDhex>` cho họ biểu mẫu và `f_<UUIDhex>` cho trường mới sau kiểm receipt của actor/key. `clientId` tạm của editor không lưu vào JSON định nghĩa hoặc detail/receipt. Sửa nhãn/sắp thứ tự/kế thừa giữ mã đã lưu; payload/receipt cũ vẫn replay theo hash cũ, không viết lại lịch sử. Hai ô mã và mã trong danh sách đã bỏ khỏi UI.

## HBTT nhà tài trợ/thông báo — V133

| Entity | Bảng | Sở hữu và tham chiếu |
| --- | --- | --- |
| `hocbong.sponsorship.notice.entity.Sponsor` | `hbtt_nha_tai_tro` | Học bổng; creator scalar FK tới `nguoi_dung`, rowversion8bytes read-only; trạng thái danh mục dùng `dang_su_dung` bit |
| `hocbong.sponsorship.notice.entity.SponsoredNotice` | `hbtt_thong_bao` | Học bổng; scalar FK sponsor/form/creator, tên sponsor snapshot; tiền decimal(19,0), JSON điều kiện schema1, mốc datetimeoffset(7), rowversion8bytes read-only |

JPA Entity → NoticeRepository → NoticeService → DTO/HTTP; không import Entity/Repository
Foundation hoặc forms để đi tắt public port. Chưa thêm các cột khóa rút/Hội đồng/sổ cho
task tương lai; hiện chỉ mốc bắt đầu dùng căn cứ nhằm khóa nội dung khi T11.5 nhận hồ sơ.
Receipt dùng `hb_nhat_ky` cũ với loại `hbtt_notice_command`, unique actor/key và guard
bất biến. Không có bảng file/hồ sơ/ledger mới ngoài đúng hai bảng trên.
[Contract và public intake boundary](hoc-bong-sponsored-notices.md).

## HBTT hồ sơ sinh viên — V134

| Entity | Bảng | Ownership/FK |
| --- | --- | --- |
| `hocbong.sponsorship.application.entity.SponsoredApplication` | `hbtt_ho_so` | HBTT; notice, exact form, sinh_vien_id và người nộp scalar FK; ma_sv=MSSV source; rowversion8bytes read-only |
| `hocbong.sponsorship.application.entity.ApplicationSubmission` | `hbtt_lan_nop_ho_so` | HBTT; root/form FK; câu trả lời, lớp/Khoa/profile và căn cứ JSON bất biến, số1 trong slice nộp đầu |
| `hocbong.sponsorship.application.entity.ApplicationAttachment` | `hbtt_tep_ho_so` | HBTT; submission/file FK; fieldCode exact FILE, unique file, không copy bytes/metadata storage |

V134 còn thêm hai nullable field khóa rút vào SponsoredNotice. Public notice port sở hữu
same fence cho nộp/rút/khóa; chưa có HTTP Hội đồng riêng trong task này. Ba Entity dùng JPA
caller TX; nativeSQL chỉ command/root/file fencing, receipt và resolver link thật.
StudentClassRepository bổ sung public profile projection; FoundationSecurity bổ sung audit role
lookup, không đổi Entity/schema nguồn. [Contract/OpenAPI](hoc-bong-sponsored-applications.md).
# HBTT Council/signing — V138 additive inventory

Không thêm bảng hoặc Entity tệp/ký riêng. Mở rộng `hb_phien_ket_qua_hoi_dong` với `thong_bao_tt_id`, `tt_xac_nhan_luc`, `tt_nguoi_xac_nhan_id`, `tt_rowversion`; `hb_ket_qua_cuoi` với `ho_so_tt_id`, `du_kien_tt_id`; `hb_tai_lieu_nghiep_vu` với `thong_bao_tt_id`. Các cột nguồn KKHT tương ứng nullable có CHECK XOR và guard cha/con cùng nguồn. Unique theo phiên/thông báo/hồ sơ được lọc nguồn; dữ liệu/hashes KKHT giữ nguyên.

TT Council và signing repository dùng protocol SQL trên những bảng chung: receipt nguyên tử, append-only, fence và CAS; căn cứ lần nộp tham chiếu qua JSON của dự kiến bất biến, không thêm FK lần nộp. Các repository JPA KKHT lọc nguồn KKHT trước hydrate để không đọc cột nguồn TT NULL vào primitive. Năm bảng ký Shared và public `ManagedSigning` giữ nguồn duy nhất của state/lease/receipt/output; không khôi phục bảng ký Học bổng riêng đã gỡ ở V128. [Chi tiết](hoc-bong-sponsored-council-signing.md).


## Học bổng — xóa biểu mẫu chưa phát hành, V139

V139 chỉ ALTER `tr_hb_form_immutable`: cho xóa NHAP, giữ chặn xóa/sửa PHAT_HANH và bảo vệ metadata/parent. Không thêm Entity/bảng/cột/quyền. Service kiểm tham chiếu, CAS, khóa họ và command; xóa row cùng audit `form.delete` trong một transaction. Receipt trong `hb_nhat_ky` giữ snapshot đã lưu, không xóa theo row; replay/lookup vẫn đọc được sau xóa. [Contract](hoc-bong-forms.md).

Upgrade138→139 trên đúng TEST NCTDT07 đã backup/VERIFYONLY, Flyway validate139; rerun4SQL đạt, Hibernate validate và đối chiếu62bảng/history gốc không đổi. V1–138 giữ checksum. FreshV1→139 và HTTP/UAT DEV chưa kiểm; không migrate DEV.


## HBTT công bố/ghi sổ chính thức — V140 (T11.15/T11.16)

Không thêm bảng/Entity. `hb_cong_bo` thêm thong_bao_tt_id/phien_tt_id, tên/năm frozen và hash command; kiem_tra_id nullable với XOR nguồn, unique notice/revision TT và filtered unique KKHT. Giữ trigger publication bất biến và exact signed output; TT có guard exact Council/list/minutes/owner. Writer JDBC trong cùng TX JPA/HocBongAccess append CAP vào `hbtt_hoc_bong_da_nhan` với HBTT_MODULE/application ID, audit cùng TX; không ghi Không cấp/Đã rút. Mức tiền theo căn cứ đã chốt, không nhận từ client. Khóa notice chung và MSSV/năm Exclusive phối hợp reader Shared, actor/key dùng namespace signing chung; receipt vẫn replay khi notice ẩn.

V140 rawSHA256 sau TEST: `d6c4dc195b22a580fca573255928076bb8f5c5b88987c157c534a14fbda2a136`. Giữ V1–139. TEST NCTDT07 đã backup/VERIFYONLY, upgrade139→140 và validate/Hibernate,6SQL +1lượt auth-context đạt; fingerprint62bảng/history giữ, fixtures rollback. Fresh1→140 và DEV chưa kiểm/migrate. [Contract/rollout](hoc-bong-sponsored-publication.md).
