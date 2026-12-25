## Học bổng — output ký biên bản dùng bảng chung V128

Ký biên bản dùng lại `ManagedFiles.store("module:hoc_bong",operation,owner,bytes,name)` từ main và private storage/ledger hiện hành. Từ V128, Shared metadata nhận biết input/output qua `lan_goi_dich_vu_ky` và `tep_ket_qua_ky` cùng ancestry văn bản chung; không còn phụ thuộc bảng ký riêng Học bổng, không fallback uploader hoặc cho rebind sang module khác. HTTP ký biên bản tự authorize exact confirmed review, vai trò/lượt trước và sau tải bytes tại `/api/ctsv/hoc-bong/quan-ly/kkht/ky-bien-ban/{reviewId}/tep/{fileId}/noi-dung`; không cấp global round.read cho PP/PHT. Các file cũ và API MGHP/SHCN giữ nguyên. [Hướng dẫn](hoc-bong-minutes-signing.md).

---

# Boundary tệp theo module

## HBTT bổ sung và CV đọc minh chứng — V135/T11.7/T11.8

SV tiếp tục dùng endpoint evidence V134. Khi bổ sung có thể giữ file đã liên kết cùng root:
service xác minh binding/root, metadata/hash qua public port; metadata đã gắn được guard
V134 bảo vệ. File mới vẫn phải unbound/committed evidence/owner/scope/hash; không reuse
chéo root. Mỗi submission lưu bộ links riêng, không thay links/answers cũ, không upload lại
mọi minh chứng chỉ để tạo lần nộp mới. Shared metadata đã nhận diện hbtt_tep_ho_so từ V134.

`ApplicationService` binding resolver bổ sung `hocbong.taitro.record.manage` cho CV;
dynamic own+self.read giữ nguyên cho SV. Không dùng quyền KKHT để đọc HBTT.
Public `TepHocBongAccess.describeForSponsoredRecord` yêu cầu record.manage và file bound.
CV tải `/api/ctsv/hoc-bong/quan-ly/tai-tro/ho-so/tep/{id}/noi-dung`, dùng cùng Shared read,
kiểm Auth/identity/capability/binding trước và sau storage ngoài TX, đối chiếu exact metadata/hash.
Không mở upload cho CV dưới route hồ sơ hoặc thêm uploader fallback cho file đã gắn.

## HBTT evidence — V134/T11.5/T11.6

API cá nhân `/api/ctsv/hoc-bong/ca-nhan/tai-tro/tep` dùng cùng `ManagedFiles.uploadEvidence`,
scope `module:hoc_bong`, ledger/validator/PDFBox/storage chung. Chỉ identity sinh viên có
dynamic self.read+self.interact; không cấp cho SV global uploadDocument/KKHT manage.
Upload/download tách khỏi SQL TX và kiểm lại identity/quyền sau mạng; lookup operation chỉ SQL.
`forEvidenceBinding` kiểm ledger evidence/committed/owner và giữ file row lock; consumer ghi
`hbtt_tep_ho_so` cùng hồ sơ/lần nộp/receipt/audit. Không bảng kho hoặc bytes mới.

Shared metadata projection nhận diện FK HBTT, `ApplicationService` là resolver binding thật:
own studentId+self.read mới đọc, kể cả file cũ/hồ sơ đã rút; không fallback uploader/KKHT read.
Resolver tài liệu KKHT giữ kiểm quyền riêng. V134 bảo vệ mọi UPDATE/DELETE metadata của file
đã gắn HBTT, gồm scope/state/soft-delete, để không mất căn cứ hoặc đổi bytes qua đổi state.
API trả backend PDF/metadata whitelist; UI abort và kiểm account/session/lifecycle trước lưu blob.
Cloudinary thật chưa được kiểm bởi browser fixture hoặc metadata SQL IT của slice này.
[Contract](hoc-bong-sponsored-applications.md).

T07.1, 10/12/2026. Tái dùng `pbl6.ctsv.shared.files.ManagedFiles`, kho authenticated/raw và các bảng `tep_dinh_kem`, `luot_tai_tep`, `lan_kiem_tra_tep`, audit chung. Không thêm bảng, Entity hoặc transaction manager riêng; không đổi SQL/checksum migration đã áp dụng. Các API tệp MGHP/SHCN và phương thức ManagedFiles trước đây được giữ tương thích.

## Scope và quyền đọc

Upload module đặt scope server-side `module:hoc_bong` trong cột `tep_dinh_kem.pham_vi_hien_thi` đã có. Các giá trị cũ, gồm NULL, giữ nguyên. Không nhận scope từ request hoặc dùng folder/public URL làm quyền truy cập.

`FileReadPolicy.scope()` mặc định NULL cho policy cũ. Tệp có scope `module:*` chỉ được đọc khi có policy đăng ký đúng scope và tất cả policy đó đồng ý. Policy module khác, người tải lên hoặc quyền MGHP không được làm đường dự phòng khi bị từ chối/thiếu policy. Scope không thuộc `module:*` giữ cơ chế legacy; policy có scope không can thiệp tệp legacy. API chung `/api/ctsv/tep/{id}/noi-dung` cũng thực hiện quy tắc này và hậu kiểm quyền của tệp scoped trước khi stream.

Học bổng dùng `TepHocBongReference` để consumer tài liệu/hồ sơ báo binding thật: Optional rỗng là chưa gắn; true/false đều là đã gắn, lần lượt có/không quyền đọc đối tượng. Khi có binding, không fallback uploader. Khi có reference Shared nhưng chưa có resolver hợp lệ, từ chối đọc. Resolver thực thi trong SQL transaction của caller, không gọi storage/mạng, không nhận quyết định quyền từ client. Các consumer PDF T08.1/T09.3/T11 đăng ký resolver khi bảng/link của mình thực sự được triển khai.

## Upload, recovery và bytes

- `ManagedFiles.upload(scope, operation, owner, request)` dùng parser streaming/spool/PDFBox có sẵn: một part file, tối đa10.000.000bytes và65.536bytes overhead; file PDF không mã hóa, cấu trúc hợp lệ. Namespace scope được ghi cùng commit metadata/check/audit/ledger.
- Operation UUID/owner/hash/size/namespace phải khớp. Ledger được ghi trước mạng, key provider xác định từ operation; mất phản hồi chỉ tra/adopt asset của key đó, không POST provider lần hai. `operation(scope, id, owner)` chỉ đọc SQL và vẫn hoạt động khi provider không cấu hình; pending không có nghĩa upload chắc chắn thất bại.
- `ManagedFiles.read` kiểm byte length/SHA-256 trước trả; caller vẫn phải kiểm quyền đối tượng trước và sau mạng. Không giữ SQL transaction qua upload/download/find. API trả bytes qua backend, không trả URL Cloudinary/publicId hoặc credential.
- Cloudinary hiện tạo yêu cầu tải nội bộ TTL180s; không thay retention của file hoặc tự thêm tác vụ xóa. Provider hết hạn/lỗi là503; bytes sai hash là502.

## Học bổng T08.1 — phiên PDF nghiệp vụ

`hocbong/tailieu` lưu liên kết thật `hb_tai_lieu_nghiep_vu` → `van_ban` → `phien_ban_van_ban.tep_goc_id`, namespace `HOC_BONG`. Metadata gắn exact round/run/scope đã hoàn tất, loại biên bản/danh sách; thay nháp tạo phiên mới. `TepHocBongReference` của tài liệu kiểm quyền đọc thật cho các file đã gắn, kể cả phiên cũ; không fallback uploader. PDF hash ở `tep_dinh_kem`, không dùng `sha256_tap_du_lieu` thay hash file.

Ghi tài liệu dùng `decision.manage`; primitive `requireBindableForDecision` tách khỏi bind đầu vào đợt `round.manage`. Upload cần `uploadDocument` và một quyền ghi Học bổng đã triển khai (`round.manage` hoặc `decision.manage`). Giữ kiểm quyền trước/sau mạng và không SQL transaction qua mạng. Primitive nội bộ khóa exact document/version/file/hash trong caller transaction; đây chưa là xác nhận Hội đồng hoặc bước ký. T08.2/T08.5 nối Council revision/transition thật, không suy từ trạng thái PDF. Cloudinary REAL vẫn cần cấu hình và kiểm riêng trên DEV, không suy PASS từ storage STUB.

## Gắn tệp vào đối tượng thật

`TepHocBongAccess.requireBindable(actor, fileId, expectedHash)` là primitive trong process, không phải HTTP bind. Use case sở hữu toàn transaction: kiểm quyền/root state/ETag và khóa root → flush JPA nếu có pending writes → gọi primitive khóa hàng tệp → kiểm scope/owner/ready/hash/chưa có reference → ghi FK/link thật → commit cùng audit của use case. Primitive không tự ghi rằng đã bind hoặc tự commit.

Projection `ManagedFiles.describeScoped(...).bound` gồm các reference business hiện hành: hồ sơ/template MGHP; phiên văn bản; ảnh/ủy quyền/kết quả ký; căn cứ quá trình học; input/output lần gọi ký và PDF công bố MGHP. Ledger tải và bản ghi kiểm tra file không phải business binding. Thêm FK nghiệp vụ dùng file phải cập nhật projection/resolver tương ứng. Không sửa policy bằng cách cho phép owner khi không xác minh được đối tượng.

T07.1 không triển khai tài liệu/Hội đồng, UI upload, Word hoặc Range/206. Theo quyết định owner10–11/12/2026, Excel T09.1a/b chỉ lưu tham chiếu phiên kết quả/lựa chọn bất biến (bản cuối: phiên Hội đồng), phiên mẫu/metadata và sinh XLSX khi tải, không sao chép dữ liệu đã có; không gọi boundary/kho tệp, không cần Cloudinary hoặc resolver file. PDF/biên bản/tệp ký tiếp tục dùng boundary này. Khi thêm một định dạng tệp thực sự cần lưu trong task được giao, bổ sung validator/contract vào boundary hiện có thay vì tạo kho riêng. Xem hướng dẫn DEV tại [runbook](team-handover-p00-p04/03-daily-operations.md#bật-upload-pdf-mghp-trên-dev).
