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

# Entity, Repository và migration CTSV

## HBTT sơ duyệt — V136 (T11.9/T11.10)

Hai bảng `hbtt_doi_chieu_ban_goc` và `hbtt_ket_qua_du_kien` giữ lịch/đối chiếu và phiên dự kiến;
metadata đủ hồ sơ nullable trên root, giữ revision/rowversion V135. Lịch hẹn append, kết quả đối chiếu
xác nhận một lần; dự kiến append/version. Căn cứ bám lần nộp mới nhất, không FK submission ở kết quả.
Tại V136, annual total NULL/NOT_ASSESSED; V137 thêm sổ/reader, giữ nguyên các phiên cũ.
Command → notice → root → review rows; business/CAS/audit/receipt cùng callerTX, không mạng/storage
trongTX. Audit hb_nhat_ky có sẵn, filtered unique actor/key; không receipt table/quyền mới.
Không sửa V1–V135. [Chi tiết và contract](hoc-bong-sponsored-review.md).

## HBTT bổ sung — V135 (T11.7/T11.8)

`SupplementRequest`/`hbtt_yeu_cau_bo_sung` là bảng mới duy nhất: nội dung/hạn/người/mốc,
root và lần nộp căn cứ, trạng thái chờ/đã trả lời/hết hạn. `ApplicationSubmission` thêm
nullable FK yêu cầu, bản đầu giữ NULL; các lần sau tăng số trong khóa root. Root thêm
revision để rowversion/ETag thay đổi cả khi CV yêu cầu và SV trả lời. Không sửa snapshot cũ.
Một pending/root, một response/request bằng filtered unique; trigger giữ exact form/root,
cửa sổ bổ sung, trạng thái rút/khóa và lịch sử bất biến. File có thể lặp qua các lần nộp
của cùng root, không chia sẻ chéo root; unique(snapshot,file) và guard thay global unique(file).

Thứ tự command receipt range/applock → notice fence → root lock/CAS → request/submission/
sorted file validation. Cùng TX với audit/receipt `hbtt_supplement_command` trong bảng cũ;
replay nguyên kết quả trước state/deadline/CAS. Storage/bytes ngoài TX và kiểm quyền lại.
V1–V134 không đổi; V135 đăng ký record.manage/ceiling/default, không sửa user-selected grants.
Không bảng thông báo hoặc bảng kho tệp mới. [Contract/rollout](hoc-bong-sponsored-supplements.md).

## HBTT nộp/rút — V134 (25/12/2026)

T11.5/T11.6 thêm `hbtt_ho_so`, `hbtt_lan_nop_ho_so`, `hbtt_tep_ho_so` và ba Entity HBTT;
notice thêm mốc/người khóa rút. Mỗi notice/student một root, MSSV nguồn và CTSV studentId
tách biệt, bản đầu số1 immutable; bổ sung từ V135 ở mục trên. Lớp/Khoa/họ tên/MSSV chụp qua
public StudentClassSource.profile (read-only join nguồn), không viết dữ liệu Foundation.
Audit role sinh viên dùng public FoundationRoleAccess.findActiveDynamicRole để lưu provenance,
không yêu cầu global user grant và không thay quyết định quyền dynamic/L2.

Lệnh: actor/key receipt range (khởi động JDBC TX trước applock) → notice fence → root →
sorted file row locks. Same TX nộp chốt căn cứ+root+answers+links+audit/receipt. Rút không xét
lại deadline/visibility; cùng notice fence với khóa Hội đồng, giữ root/answers/file/history.
Storage dùng Shared ngoài TX, liên kết thật và immutable guard metadata; không bảng kho/ledger
mới. MigrationDataSnapshot của SQL tests so các cột trước upgrade, không coi cột nullable mới
là dữ liệu cũ bị đổi; history/checksum/owner/marker/constraints vẫn kiểm nghiêm.
[Contract và giới hạn rollout](hoc-bong-sponsored-applications.md).

## HBTT nhà tài trợ/thông báo — V133 (25/12/2026)

T11.3/T11.4 thêm đúng hai Entity `Sponsor`/`SponsoredNotice` thuộc Học bổng, hai bảng
`hbtt_nha_tai_tro`/`hbtt_thong_bao`. Nhà tài trợ dùng bit `dang_su_dung` cho trạng thái
danh mục; không thêm mã kỹ thuật phải nhập. Notice ghim scalar FK sponsor/form/creator,
chép tên sponsor và giữ exact phiên `TAI_TRO_HO_SO` đã phát hành qua public `BieuMauAccess`.
Điều kiện là nội dung cấu hình JSON schema1, chưa là engine tự động xét HBTT.

JPA ghi/refresh rowversion trong TX caller; SQL chuyên biệt giữ command applock actor/key,
sponsor row lock → notice applock/row lock → CAS. Port `ThongBaoTaiTroAccess` chốt căn cứ
ở lần nhận đầu trong cùng TX với submission tương lai. Không HTTP intake giả, không query
bảng hồ sơ chưa có. Đăng/ẩn độc lập, không xóa dữ liệu; text đã dùng được so digest byte
để giữ nguyên cả hoa/thường/khoảng trắng. Receipt/audit dùng `hb_nhat_ky` hiện có cùng TX.
Hai quyền mới publish/self.read qua catalog/cap/default, không sửa user-selected grants.
Không schema nguồn, bảng ký hoặc ledger mới; V1–V132 giữ nguyên.
[Contract/rollout](hoc-bong-sponsored-notices.md).

Ngày 13/11/2026, owner giao refactor Foundation và persistence MGHP P05 theo hướng Entity → Repository → Service → DTO/Controller, giữ schema và Flyway. [Inventory Entity–bảng–FK–owner](persistence-entity-inventory.md) là nơi tra cứu các class cụ thể. [Kế hoạch/kết quả](../../../nghiepvu/09-trien-khai/foundation-jpa-refactor-plan.md) ghi bằng chứng của đợt refactor.

## HSI expand phase, 02/12/2026

V62–V64 bổ sung nguồn học phí Foundation, bit tốt nghiệp nullable tại học vụ và lane đợt dùng kỳ Foundation; V60/V61 giữ nguyên từ main AUTHZ. Ba script HSI từng được áp local dưới số60/61/62 đã chuyển định danh có guard/backup/audit, không chạy lại SQL hoặc sửa checksum/execution metadata. Migration cũ bất biến, không backfill lịch sử. Entity mới `FoundationHocPhiSinhVienKy` có tên Hibernate riêng với Entity HB legacy; SQL schema/table không đổi theo tên Java. Source/sync vẫn JDBC chuyên biệt và caller local TX, không chuyển sync sang save(). Owner bảo đảm dữ liệu cần dùng sẽ có trong Foundation; consumer Học bổng kiểm dữ liệu thực, không có cờ chứng nhận coverage hoặc yêu cầu xác định upstream. Phần bảo toàn tham chiếu phục vụ chạy xét chưa được triển khai bởi thay đổi này. Xem [inventory](persistence-entity-inventory.md) và [HB runbook](../../tools/dev/hocbong/README.md).

## 1. Phạm vi hiện tại

- 24 Entity tài nguyên Foundation sau V93 gồm `DonVi` và 23 bảng đã có production binding (gồm `CanBo`, `PhanCongCoVanLop` và `PhanCongLop` bổ sung từ V83–V84 SYNC-04, tại V84 đồng nhất 25/25 bảng đích dùng `ma_dinh_danh_ben_ngoai` và `dang_hien_dien_nguon NOT NULL DEFAULT (1)`); thêm 7 Entity hỗ trợ: `HeThongNgoai`, `QuaTrinhTheoHoc`, `LichSuTrangThaiSv`, `QuaTrinhThuocLop`, `NguoiDung`, `VaiTro`, `PhanQuyenNguoiDung`.
- 7 Entity MGHP P05: chính sách, phiên bản, tiêu chí, nhóm giấy, giấy bắt buộc, đợt xét, chính sách của đợt.
- P06 dùng Entity cho hồ sơ, bản nộp, giấy, đối chiếu, audit chuyển trạng thái và inbox. V11 và Entity root cùng ánh xạ cột rowversion mới. Repository giữ SQL khóa/CAS; service làm việc với Entity và mapper trả DTO.
- P08 dùng `EvaluationEntities` cho đánh giá/tiêu chí/căn cứ/khoảng và quyền/sự kiện rà soát; V13 và Entity cùng ánh xạ rowversion evaluation/benefit. Giữ confirmed snapshot và source chain; quan sát không sửa mức hưởng hoặc mốc công nhận. Chi tiết trong inventory.
- `foundation/entity/` sở hữu các Entity nền tảng; `DonVi` giữ đường dẫn `foundation/units/entity/` để không làm gãy tham chiếu cũ. `mghp/configuration/entity/` chỉ sở hữu dữ liệu P05.
- Auth vẫn là module JDBC đã triển khai; không tạo Entity cho 8 bảng Auth. `NguoiDung`/`VaiTro` của Foundation không phải `TaiKhoan`/`VaiTro` của Auth. Cột mật khẩu legacy của `nguoi_dung` không phải nguồn credentials đăng nhập.
- Bảng kỹ thuật CT/staging/checkpoint, file/audit/notification và các nghiệp vụ chưa triển khai không được tạo Entity máy móc. `PhanLopRenLuyen` là projection dữ liệu SIS dùng chung, không phải triển khai nghiệp vụ DRL.
- Một datasource, một `JpaTransactionManager` do Boot cấu hình, một Flyway history CTSV. Không tạo persistence unit hoặc transaction manager Auth riêng.

## 2. Dữ liệu chảy qua các layer

```text
FoundationController
  → FoundationService.execute: transaction + AuthAccess/FoundationSecurity
  → FoundationService: validation/invariant/ETag
  → FoundationRepository: truy vấn JPA, Entity; khóa/audit SQL khi cần
  → FoundationMapper → FoundationDtos → HTTP

MghpController → ConfigurationAccess → PolicyService / RoundService
  → ConfigurationRepository → Entity P05
  → ConfigurationMapper: projection whitelist đúng contract → HTTP
```

`FoundationService` vẫn ở package `foundation.web` hiện có để hạn chế thay đổi boundary/test; persistence mới nằm trong `foundation.repository`, DTO/mapper có package riêng. `ConfigurationEntities` gán field typed cho INSERT P05; không deserialize request trực tiếp thành Entity. Repository hiện dùng JPA `EntityManager`, không tạo hàng chục interface Spring Data chưa có nhu cầu chỉ để đủ tên layer.

Chỉ Repository chứa SQL của các luồng nghiệp vụ vừa refactor. `FoundationSecurity`, Auth và sync vẫn giữ SQL chuyên biệt vì đây là ranh giới bảo mật/đồng bộ hiện có. Module khác dùng public `FoundationAccess`/`FoundationUsage` và Auth interface, không nhập Entity/Repository nội bộ Foundation để ghi tắt vào bảng.

## 3. Thêm field hoặc quan hệ cho member

1. Xác định owner bảng và contract bị tác động. Kiểm schema thực thi tại `src/main/resources/db/migration/V1__baseline.sql` cộng delta V2–V8; không dùng số bảng ở báo cáo thiết kế cũ thay schema runtime.
2. Nếu cột/FK đã có: bổ sung annotation đúng tên, kiểu, length, precision/scale, NULL và identity. Việc ánh xạ Java không tự thay schema. Giữ `ddl-auto=validate`, `open-in-view=false`.
3. Nếu cần cột/FK/index mới: thống nhất thay đổi thiết kế và thêm migration Flyway tiếp theo trong chuỗi CTSV chung. Không sửa migration đã áp dụng; kiểm version/history/checksum trước khi ghi. Entity và migration cùng phản ánh một thay đổi đã được giao.
4. Quan hệ hiện có dùng `@ManyToOne(fetch=LAZY)`, không cascade xóa. FK scalar là phía ghi; association `insertable=false, updatable=false` là phía đọc. Ví dụ `sinhVien.setDanTocId(idCtsv)`, rồi `EntityManager.refresh` khi cần đọc lại `getDanToc()` trong cùng transaction. Không đồng thời khai báo hai phía cùng ghi một cột.
5. Không dùng ID SIS làm PK CTSV. Association trỏ PK CTSV đã resolve; raw source ID giữ cột riêng. FK ngoài tập Entity vẫn giữ ID scalar và được ghi rõ trong inventory; không tự thêm Entity xuyên module để nối đồ thị.
6. Mapper chỉ trả field DTO được contract cho phép; ID `Long` ra JSON string, decimal ra string đúng scale, ngày `LocalDate`, instant UTC. Không trả Entity/proxy hoặc tự thêm các field CCCD/liên hệ vào response tra cứu.

Ví dụ dùng quan hệ trong transaction của Foundation:

```java
SinhVien sinhVien = entityManager.find(SinhVien.class, idCtsv);
Long idDanToc = sinhVien.getDanTocId();      // FK local, có thể NULL
String tenDanToc = sinhVien.getDanToc() == null ? null : sinhVien.getDanToc().getTen();
// Tạo DTO ở đây; không trả sinhVien ra controller/module khác.
```

## 4. Transaction, version và SQL chuyên biệt

- `JdbcTemplate` và JPA cùng tham gia transaction nghiệp vụ. Auth tiếp tục transaction độc lập theo implementation hiện có; không gộp thu hồi token vào transaction MGHP chỉ vì chung DB.
- Foundation khóa root bằng `UPDLOCK,HOLDLOCK` trước khi đọc/so ETag và sửa Entity. Grant/revoke hoặc append lịch sử flush rồi chạm root bằng CAS; audit cùng transaction. Không dùng trực tiếp Entity setter + flush ngoài luồng khóa/kiểm quyền này.
- P05 giữ `WHERE id=? AND rowversion=?` khi cập nhật root; giữ application lock, thứ tự khóa, bất biến và thứ tự bulk replacement con. INSERT/read dùng Entity; bulk SQL còn lại có lý do trigger/FK/concurrency.
- SQL Server `rowversion` là `byte[8]`, read-only, `JdbcTypeCode(BINARY)`. Không dùng `@Version Long`, không biến `phien_ban` nghiệp vụ thành khóa concurrency, không để Hibernate tự ghi giá trị rowversion.
- JPA flush trước native SQL; sau CAS, bulk replacement hoặc trigger thay root, clear/refresh persistence context trước khi trả body/tag. `@DynamicUpdate` giúp cập nhật field local không ghi đè các cột nguồn SIS đã thay đổi; đây không thay khóa/CAS.
- Không bật cache Entity dùng chung hoặc giữ Entity qua nhiều lượt sync. Quan hệ LAZY chỉ đọc trong transaction; không bật Open Session in View để che lỗi.

## 5. Đồng bộ SIS giữ nguyên

Provider SIS không biết tên cột CTSV. Mapping cho cả 24 tài nguyên (gồm cả `units`) nằm tại `contracts/foundation-resources.json` và `JdbcFoundationTarget`. Engine vẫn dùng JDBC connection riêng cho staging/seen-ID/fencing/presence/checkpoint, không chuyển từng item sang `Repository.save()`.

Full bootstrap → incremental CT/SNAPSHOT, transport, checkpoint và recovery không đổi. Entity là cách backend CTSV làm việc với schema hiện có; không phải giao thức sync mới. Một cột đích bị xóa mà mapping chưa sửa vẫn gây lỗi SQL; rollback trang lỗi, giữ checkpoint thành công, không tự bỏ qua cột. First full bị dở có thể cần recovery/baseline confirmation theo contract, không tự xóa checkpoint để chạy tiếp.

## 6. Kiểm lại khi sửa persistence

| Thay đổi | Kiểm tra phù hợp |
|---|---|
| Field/Entity | `FoundationEntityMappingTest`, `FoundationJpaIT`: Hibernate validate và đối chiếu đủ cột/NULL/length/precision/identity trên SQL thật |
| Query/DTO | Mapper tests, Foundation/P05 HTTP regression: NULL, string ID/decimal/date, whitelist, sort/paging/count |
| Ghi dữ liệu | JPA+JDBC rollback, audit fault, ETag 412/428, race, trigger và bất biến |
| Field nhận SIS | `JpaSyncCompatibilityIT`: consumer/target thật + SQL thật; envelope JSON synthetic, không gọi đó là SIS provider/CT runtime |
| Hạ tầng chung | Auth HTTP chọn lọc: login/rotation/reuse/logout/tokenVersion, CSRF/CORS |
| Luồng người dùng | Browser smoke qua HTTPS thật trên DB riêng; nhãn danh sách và chi tiết phải cùng cập nhật sau thao tác thành công |

Đợt refactor dùng duy nhất DB `ctsv_jpa_refactor_test_20261113`, marker `jpa_refactor_owner=ctsv-jpa-refactor-20261113`, DEV2022, owner trùng Windows login, compat160/collation Vietnamese_100_CI_AS_SC. DB phải được người thực hiện chuẩn bị/cho phép trước; `RefactorDatabase` fail-closed nếu sai đích, không tự fallback, drop hoặc reset. Không dùng DB dev/evidence cũ để chạy các test này.

Lệnh tối thiểu từ root CTSV, sau khi xác minh port TCP và có integrated-auth DLL theo runbook hiện có:

```powershell
.\mvnw.cmd test
$env:P00_SQL_PORT = '<port DEV2022 vừa xác minh>'
$env:PATH = (Join-Path $env:USERPROFILE '.m2\repository\com\microsoft\sqlserver\mssql-jdbc_auth\12.10.2.x64') + ';' + $env:PATH
.\mvnw.cmd '-Drefactor.test.enabled=true' '-Dit.test=FoundationJpaIT,JpaSyncCompatibilityIT,FoundationJpaHttpIT,ConfigurationJpaHttpIT' test-compile failsafe:integration-test failsafe:verify
```

Chạy Failsafe trực tiếp giúp không ghi đè executable JAR DEV đang chạy. Browser harness chỉ dành cho kiểm thử có thời hạn: chọn `JpaBrowserHarnessIT#serve`, DB refactor, origin test5175/backend9445, leaf127.0.0.1 đã tin cậy và config TLS local riêng. `frontend/e2e/persistence-refactor.mjs` đọc credentials synthetic từ `P05_BROWSER_HOME` ngoài tập chia sẻ; tuyệt đối không commit file credentials/key/PFX. Harness không thay launcher DEV hằng ngày. Kết quả/lệnh browser cụ thể được ghi ở kế hoạch refactor.
## KKHT list signing/publication — V129 (24/12/2026)

Final-list upload requires completed minutes for the exact confirmed review before receiving bytes and after storage returns. File upload and CA requests stay outside SQL transactions. Short transactions own the review/document fences, exact ETag, immutable upload journal intent and metadata binding; prepare freezes the current list version. Signing reuses the existing engine/ledger, PP→PHT, storing verified output before moving forward.

Publication inserts one immutable `hb_cong_bo` row plus audit in the same transaction, linking the exact review and shared signed list request/output. It does not recreate award effectivity, change final amounts or add to a fund again. Unique review and actor/key plus scoped DB guards back application checks. Student reads use the canonical personal entry context and only published metadata/final PDF; management and signing callers retain their existing staff checks. [Contract and API](hoc-bong-final-list-publication.md).

---


## Học bổng forms-1 — V132 (25/12/2026)

T11.1/T11.2 thêm hb_form_phien_ban/FormVersion, không thay schema nguồn. Chỉ NHAP được sửa, PHAT_HANH luôn bất biến; kế thừa tạo dòng mới ghim exact parent. Public BieuMauAccess cần transaction caller và quyền thông báo/hồ sơ từ consumer; chỉ nhận exact published ID/kind, không latest. FILE validation của form chỉ kiểm ID/cấu trúc, consumer tiếp nhận phải resolve/authorize/bind tệp thật qua public kho tệp.

Writer giữ command fence actor/UUID → family applock → row lock/CAS; JPA flush/clear/refresh đúng lúc. Form và receipt/audit trong hb_nhat_ky cùng transaction; audit lỗi rollback cả hai. Receipt giữ exact response/hash/ETag để replay, kể cả sau phiên được phát hành, và kiểm quyền hiện tại trước replay. Không transaction qua mạng hoặc upload trong builder. Một bảng mới, dùng audit cũ với filtered unique index/immutable guard; V1–V131 không sửa. [Contract](hoc-bong-forms.md) · [Entity inventory](persistence-entity-inventory.md#học-bổng--biểu-mẫu-phiên-bản-v132-25122026).


**Tự sinh mã, follow-up25/12/2026:** Không có DDL/migration mới. Backend cấp mã `bm_<UUIDhex>` cho họ biểu mẫu và `f_<UUIDhex>` cho trường mới sau kiểm receipt của actor/key. `clientId` tạm của editor không lưu vào JSON định nghĩa hoặc detail/receipt. Sửa nhãn/sắp thứ tự/kế thừa giữ mã đã lưu; payload/receipt cũ vẫn replay theo hash cũ, không viết lại lịch sử. Hai ô mã và mã trong danh sách đã bỏ khỏi UI.
# HBTT Hội đồng và ký — V138

V138 không tạo bảng mới. `hb_phien_ket_qua_hoi_dong`, `hb_ket_qua_cuoi` và `hb_tai_lieu_nghiep_vu` mở rộng nguồn XOR KKHT/TT; khóa ngoại TT trỏ thông báo, hồ sơ và phiên dự kiến. Căn cứ lần nộp lấy từ JSON bất biến của phiên dự kiến, không thêm FK lần nộp vào kết quả. Lưu phiên, xác nhận và receipt/audit nằm cùng transaction; số tiền CAP lấy thông báo đã chốt, không nhận tiền từ client.

Đọc Hội đồng lấy Shared notice fence, ghi dùng Exclusive cùng fence với nộp/rút/bổ sung. ETag bao gồm rowversion thông báo, các hồ sơ và phiên Hội đồng; không đọc nội dung cũ rồi gắn token mới. Lưu thay đổi tạo phiên niêm phong mới; xác nhận chỉ phiên mới nhất, sau xác nhận không sửa. Các guard KKHT giữ nguyên thân và được tách nguồn, có guard chống liên kết chéo nguồn và câu lệnh trộn TT/KKHT.

TT dùng `van_ban`, `phien_ban_van_ban`, `tep_dinh_kem` và các bảng `yeu_cau_ky` / `buoc_ky` / `lan_goi_dich_vu_ky` / `bien_nhan_ky` / `tep_ket_qua_ky`. Adapter `ctsv-hbtt-minutes-v1` và `ctsv-hbtt-awards-v1` phân biệt hai kế hoạch hai bước. Upload/CA/storage ở ngoài SQL transaction; ghi intent trước network, lease/receipt/verified output và rebind theo exact actor/key/ETag. V138 không ghi khoản cấp chính thức hoặc công bố TT; T11.15/16 nối sau. [Contract và vận hành](hoc-bong-sponsored-council-signing.md).


## Học bổng — xóa biểu mẫu chưa phát hành, V139

V139 chỉ ALTER `tr_hb_form_immutable`: cho xóa NHAP, giữ chặn xóa/sửa PHAT_HANH và bảo vệ metadata/parent. Không thêm Entity/bảng/cột/quyền. Service kiểm tham chiếu, CAS, khóa họ và command; xóa row cùng audit `form.delete` trong một transaction. Receipt trong `hb_nhat_ky` giữ snapshot đã lưu, không xóa theo row; replay/lookup vẫn đọc được sau xóa. [Contract](hoc-bong-forms.md).

Upgrade138→139 trên đúng TEST NCTDT07 đã backup/VERIFYONLY, Flyway validate139; rerun4SQL đạt, Hibernate validate và đối chiếu62bảng/history gốc không đổi. V1–138 giữ checksum. FreshV1→139 và HTTP/UAT DEV chưa kiểm; không migrate DEV.


## HBTT công bố/ghi sổ chính thức — V140 (T11.15/T11.16)

Không thêm bảng/Entity. `hb_cong_bo` thêm thong_bao_tt_id/phien_tt_id, tên/năm frozen và hash command; kiem_tra_id nullable với XOR nguồn, unique notice/revision TT và filtered unique KKHT. Giữ trigger publication bất biến và exact signed output; TT có guard exact Council/list/minutes/owner. Writer JDBC trong cùng TX JPA/HocBongAccess append CAP vào `hbtt_hoc_bong_da_nhan` với HBTT_MODULE/application ID, audit cùng TX; không ghi Không cấp/Đã rút. Mức tiền theo căn cứ đã chốt, không nhận từ client. Khóa notice chung và MSSV/năm Exclusive phối hợp reader Shared, actor/key dùng namespace signing chung; receipt vẫn replay khi notice ẩn.

V140 rawSHA256 sau TEST: `d6c4dc195b22a580fca573255928076bb8f5c5b88987c157c534a14fbda2a136`. Giữ V1–139. TEST NCTDT07 đã backup/VERIFYONLY, upgrade139→140 và validate/Hibernate,6SQL +1lượt auth-context đạt; fingerprint62bảng/history giữ, fixtures rollback. Fresh1→140 và DEV chưa kiểm/migrate. [Contract/rollout](hoc-bong-sponsored-publication.md).
