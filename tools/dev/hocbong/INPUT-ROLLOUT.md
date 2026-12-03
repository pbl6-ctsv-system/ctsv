# Kiểm rollout dữ liệu đầu vào Học bổng — HSI-10

HSI-10 chỉ kiểm rollout và tương thích của mô hình kỳ Foundation/nhóm Khóa–Ngành nội bộ. Không thêm migration, đổi schema nghiệp vụ, chạy engine/quỹ/Hội đồng hoặc xóa bảng legacy. Lượt 02/12/2026 dùng main `c10d264`, V1–V67; **V68 dành contributor khác**.

## Kiểm DB hiện hữu, không ghi DB

Tại repo root, PowerShell7, JDK21 và classpath DEV đã build:

```powershell
.\tools\dev\hocbong\Check-InputRollout.ps1 -Target Test -Mode Inspect
.\tools\dev\hocbong\Check-InputRollout.ps1 -Target Dev -Mode Inspect
# Capture một lần trước lượt kiểm; từ chối ghi đè baseline đã có.
.\tools\dev\hocbong\Check-InputRollout.ps1 -Target Test -Mode Capture
.\tools\dev\hocbong\Check-InputRollout.ps1 -Target Dev -Mode Capture
# Sau SQL rollback hoặc smoke chỉ đọc/retired commands:
.\tools\dev\hocbong\Check-InputRollout.ps1 -Target Test -Mode Verify
.\tools\dev\hocbong\Check-InputRollout.ps1 -Target Dev -Mode Verify
```

Cả ba mode chỉ đọc SQL. `Capture`/`Verify` ghi báo cáo local trong `target`, không thêm bảng/cờ nguồn. Guard cố định `ctsv_hocbong_test`/`ctsv_dev`, instance DEV2022, owner Windows, marker, compat160 và collation. Checker không migrate/repair/clean/seed, không tự xử lý pending hay checksum lỗi.

Checker kiểm các phần sau:

- Chuỗi version source không trùng/thiếu; từng script SQL trong JAR phải khớp SHA-256 source; Flyway mặc định validate và không pending. Launcher tiếp tục chịu trách nhiệm kiểm build-source/JAR/profile trước start.
- SHA-256 history chứa đầy đủ execution metadata; report không xuất username của người đã chạy migration.
- 26 bảng Foundation/Học bổng: băm toàn giá trị JDBC, metadata kiểu/NULL và thứ tự PK. Không dùng `BINARY_CHECKSUM`, vì JSON dài cần được kiểm cả phần sau ký tự255. Không xuất dữ liệu hàng hoặc JSON nghiệp vụ ra report.
- 12 bảng tài khoản/phân quyền thật: `TaiKhoan`, `VaiTro`, `ChucNang`, assignments, `LienKetHoSo` và các bảng grant/catalogue Foundation/Authz. Mật khẩu, trạng thái, liên kết và quyền được đưa vào fingerprint, không xuất giá trị thô. Riêng giá trị `TaiKhoan.PhienBanToken/ThoiDiemCapNhat/PhienBan` được loại vì logout có thể thay chúng; metadata của cột vẫn được kiểm. Refresh/audit đăng nhập không nằm trong tập bảo toàn ổn định.
- Các FK vào/ra năm bảng input legacy: tên, bảng, cột, thứ tự và action, enabled/trusted; bốn trigger bất biến kèm SHA-256 toàn thân trigger.

Baseline hiện hành là `target/hsi10-{test|dev}-baseline-v3.json`; v1/v2 ban đầu được giữ để truy nguyên, không thay bằng kết quả mới. `Verify` yêu cầu report bằng baseline. Nếu có thay đổi hợp lệ của task khác, đối chiếu nguyên nhân và giữ baseline cũ; không ghi đè để làm xanh. Đây là checkpoint của HSI-10, không baseline cố định cho mọi task sau này.

```powershell
.\tools\dev\hocbong\Verify-RolloutFingerprints.ps1
```

Lệnh trên kiểm12 ca đối kháng bằng biểu thức SELECT trên DB test được guard: chuỗi sau255ký tự, NULL/literal/0, chữ số tiền cuối, Unicode/khoảng trắng, kiểu và ranh giới cột, binary, thứ tự PK, activity token hợp lệ, trạng thái account và target không được phép. Không tạo fixture hoặc đổi hàng DB.

## Kiểm fresh riêng — không dùng để chạy ứng dụng

Owner đã cấp quyền tạo `ctsv_hocbong_hsi10_fresh_test` cho HSI-10. Quyền dùng DB hiện hữu không tự cấp quyền tạo DB mới cho task khác.

```powershell
.\tools\dev\hocbong\Prepare-Hsi10FreshDatabase.ps1 # PLAN mặc định, không ghi
# Chỉ chạy Apply khi có quyền tạo đúng DB này:
.\tools\dev\hocbong\Prepare-Hsi10FreshDatabase.ps1 -Apply
.\tools\dev\hocbong\Verify-Hsi10FreshDatabase.ps1 -ApplyMigrations
# Kiểm lần sau, không chạy lại SQL:
.\tools\dev\hocbong\Verify-Hsi10FreshDatabase.ps1
```

Prepare chỉ tạo đúng DB mới hoặc xác minh DB có đúng marker; không tiếp quản DB không marker. ApplyMigrations chỉ chấp nhận DB thực sự trống và source1–67 đã review. Không có reset/drop/clean/repair; DB đã khởi tạo hoặc report fresh gốc đã tồn tại sẽ bị từ chối. Khi source có migration mới, phải đối chiếu trước khi mở rộng phạm vi helper này, không đổi tên SQL đã áp.

Fresh đã chạy: ban đầu0bảng →67migration theo thứ tự →Flywayvalidate67 →Hibernate Foundation/HB validate, kiểm graduation/tuition/domain/group và legacy guards. Năm bảng input legacy vẫn tồn tại nhưng không có dữ liệu tự tạo. Default verify lần sau thực thi0migration. Hai report local là `target/hsi10-fresh-fresh.json` và `target/hsi10-fresh-verify.json`. DB fresh được giữ nguyên sau kiểm, không phải DB của launcher DEV.

## Vì sao chưa xóa bảng input legacy

Inventory thực tại Test/DEV: **24 FK liên quan, đều enabled/trusted; bốn trigger bất biến đang bật**. Luồng mới không tạo input-copy, nhưng consumer lịch sử chưa bằng0:

| Bảng | Consumer hoặc phụ thuộc còn tồn tại |
| --- | --- |
| `hb_lan_dong_bo` | Receipt/header/current của `SnapshotHocVuService`, `ChotDuLieuService`, hai repository snapshot/prepared; root còn FK tới batch đã xác nhận, batch còn FK academic batch |
| `kkht_ho_so_ky` | `SnapshotHocVuRepository.hoSo`/`NguCanhHocPhiService` compatibility; snapshot còn FK hồ sơ lịch sử |
| `kkht_snapshot_sinh_vien` | Reader danh sách/header theo batch và exact academic/tuition identity; không chọn latest để thay dữ liệu đã lưu |
| `kkht_snapshot_hoc_phan` | Reader học phần theo đúng student snapshot; FK tới bản chụp SV và căn cứ học phần nguồn |
| `kkht_hoc_phi_sinh_vien_ky` | Exact fee-version FK trong prepared snapshot và provenance Excel lịch sử; getter compatibility trong `HocPhiPhienService` |

Fresh snapshot/import/confirm trả410; đúng actor/key/hash đã commit vẫn replay/đọc lịch sử. Parser và producers chỉ ở test; POI export/SharedFiles của module khác giữ nguyên. Phương thức repository còn tồn tại không đồng nghĩa public writer được bật lại. Cần task cleanup riêng sau khi giải quyết hết reader/receipt/FK và đường đọc dữ liệu cũ; backup không đủ để tự drop trong HSI-10.

## DEV và bằng chứng

```powershell
.\dev.ps1 start
.\tools\dev\hocbong\DirectInput.Smoke.ps1
.\tools\dev\hocbong\Check-InputRollout.ps1 -Target Dev -Mode Verify
```

Launcher dùng JAR thường/HTTPS/JWT/Hibernate validate trên `ctsv_dev`. Smoke dùng fixture SYN đã có,10 chặng kiểm dữ liệu trực tiếp/NULL/full tuition/stale/retired command/legacy và hai vai trò; không tạo input mới. Giao diện: `dev.chuyenvien` →Học bổng→Đợt xét KKHT→kỳSYN9710→đợt1. `dev.sinhvien` bị chặn API/route chuyên viên. Mật khẩu/token/cookie chỉ RAM, không storage-state/screenshot.

HSI-10 mới chạy28SQL compatibility (13Foundation+3legacy input+12đợt lịch sử),12SELECT fingerprint checks,2guard từ chối và fresh67/Hibernate; HTTP DEV cuối10chặng đạt. V3 Test trước/sau các suite16+12SQL và V3 DEV trước/sau login/logout/smoke bằng nhau. UI/build HSI07 được dùng lại, không ghi thành test mới: source/frontend/launcher/POM từad1cc88 tới mainc10d264 không đổi, JAR/profile/source được launcher và checker đối chiếu. Không chạy toàn module/hệ thống.

HSI-10 không đổi application runtime, nên không có bước rollback dữ liệu. Baseline application HSI07 đã có dual reader/canonical/groups và retired writers; giữ DB67 và lịch sử khi quay về baseline đó. Không downgrade DB hoặc bật lại writer cũ để rollback tool kiểm.

Formal G8/owner UX acceptance và chuẩn sibling/API-conventions còn thiếu được ghi trong bàn giao local; review source không thay nghiệm thu. Upstream transport, quỹ/engine/worker/Council nằm ngoài task. Chưa có rollout cho migrationV68 vì chưa có SQL đó trong source của lượt kiểm.
