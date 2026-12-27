[Bổ sung đối chiếu điểm, điều kiện và xem PDF](hoc-bong-sponsored-application-context.md) — API đọc; không đổi bản nộp bất biến.

# HBTT hồ sơ sinh viên — T11.5/T11.6

[OpenAPI/schema](hoc-bong-sponsored-applications.openapi.json).

T11.7/T11.8/V135 đã mở bổ sung theo yêu cầu và đọc hồ sơ/minh chứng cho CV bằng quyền
record.manage riêng. [Contract bổ sung](hoc-bong-sponsored-supplements.md) ·
[OpenAPI](hoc-bong-sponsored-supplements.openapi.json). Các giới hạn bên dưới mô tả slice
ban đầu V134; nộp lần đầu/rút/receipt cũ giữ nguyên, không mở sửa tự do snapshot.

Contract `sponsored-applications-1`, media `application/vnd.ctsv.hocbong.sponsored-applications-1+json`.
CTSV; không có notification/bổ sung/xét duyệt/Hội đồng trong slice này.

- Cá nhân → Học bổng có lựa chọn **Học bổng Tài trợ** và **Hồ sơ Tài trợ của tôi**;
  giữ quyền/trang kết quả KKHT. Không đưa chức năng SV vào menu quản lý của CV.
- Sinh viên có identity source và dynamic `hocbong.taitro.self.read` để đọc;
  `hocbong.taitro.self.interact` để upload/nộp/rút. Không nhận studentId/owner từ client.
- Một hồ sơ/thông báo/SV, một lần nộp ban đầu bất biến; chưa sửa/nộp bổ sung tự do.
  DA_RUT kết thúc, không nộp lại. Bổ sung theo yêu cầu thuộc T11.7/T11.8.
- Chỉ nộp khi thông báo DANG_HIEN, server mở ≤ now < hạn. Phải đúng exact formId hiện tại.
  Public ThongBaoTaiTroAccess chốt căn cứ cùng TX với hồ sơ/answers/files/audit.
  Kiểm form bằng BieuMauAccess; conditions là thông tin để xét, không tự kết luận đạt HB.
- File PDF theo type FILE/rules/maxFiles; answers chứa array ID string; `files` chứa đúng
  fieldCode/fileId/sha256 tương ứng, không dư/thiếu/trùng. Kho chung kiểm PDF/ready/scope/
  owner/hash/evidence/unbound dưới file row lock; bind FK cùng TX. Không lưu bytes/URL ở HBTT.
- Ảnh chụp MSSV/họ tên/lớp/Khoa lấy public Foundation StudentClassSource.profile.
  ma_sv dùng MSSV của hồ sơ nguồn, sinh_vien_id scalar FK phục vụ ownership theo trusted identity.
  Không suy lớp/Khoa thiếu hoặc bắt người dùng chọn technical ID.
- Own-list/detail/receipt/file chỉ của SV đó; bản nộp giữ form/căn cứ cả khi tin bị ẩn/hết hạn.
  Không fallback uploader sau khi có binding. Shared metadata nhận biết FK HBTT.
- Rút cần lý do 1–2000ký tự và If-Match; không bị chặn bởi hạn nhận/ẩn tin.
  Chỉ chặn khi CV đã chốt mốc khóa rút. Notice fence → application row lock dùng chung với
  public khóa rút cho consumer Hội đồng tương lai; chưa mở HTTP/UI khóa Hội đồng ở task này.
  Mốc khóa/rút kiểm cùng TX, giữ dấu thời gian/người khóa và không mở khóa/xóa lịch sử.

## API cá nhân

Base `/api/ctsv/hoc-bong/ca-nhan/tai-tro`:

| Method/path | Body/kết quả |
| --- | --- |
| GET `/thong-bao`, `/{id}` | API sponsored-notices-1 đã có, không đổi media |
| GET `/ho-so` | Page own summaries, page0/size20/max50 |
| GET `/ho-so/{id}` | Detail + strong ETag, exact form, immutable answers/files/source snapshot |
| GET `/ho-so/theo-thong-bao/{id}` | Own record theo thông báo, 404 nếu chưa nộp; UI mở bản đã có thay vì mời nộp lại |
| POST `/thong-bao/{id}/nop-ho-so` | `{formId,answers,files:[{fieldCode,fileId,sha256}]}`; 201 detail |
| POST `/ho-so/{id}/rut` | `{reason}`, 200 detail; If-Match bắt buộc |
| GET `/ho-so/lenh/{key}` | Actor-scoped receipt `{operation,targetId,detail}` |
| POST `/tep` | Một multipart file PDF ≤10.000.000bytes, Idempotency-Key; ready metadata |
| GET `/tep/lenh-tai/{key}` | Own upload operation pending/ready; SQL lookup không cần provider |
| GET `/tep/{id}/noi-dung` | PDF backend, reauthorize trước/sau storage ngoài TX |

ID bigint string; tiền trong căn cứ string. UUIDv4 lệnh; request hash+receipt trong hb_nhat_ky,
lookup/replay kiểm quyền và owner hiện tại, replay trước CAS/window. Khác body/key→409;
đã có hồ sơ key khác→409 APPLICATION_EXISTS; sai chủ→404; form đổi→409 FORM_CHANGED;
chưa nhận→409 NOTICE_NOT_ACCEPTING; khóa rút→409 WITHDRAWAL_LOCKED; stale→412; thiếu If-Match→428.
Nộp lần đầu không có If-Match, client ghim formId và server kiểm dưới notice fence.
Tất cả JSON/PDF no-store, strict JSON/query, không path alias quản lý cho thao tác SV.

V134 thêm đúng hbtt_ho_so/hbtt_lan_nop_ho_so/hbtt_tep_ho_so, khóa rút notice,
unique/index/FK/append-only guards, quyền self.interact; không sửa1–133 hoặc grants user.
Entity/JPA cho ba bảng, SQL chuyên biệt khóa/receipt, một TX local. Storage ngoài TX, không xóa
asset khi nộp thất bại; upload recovery giữ nguyên key/file hash và đối chiếu trước gửi lại.
UI unknown pending scoped account, dirty guard/reload, upload riêng từng file và giữ metadata đã
upload khi lần nộp thất bại; không coi mất phản hồi là đã thất bại để cấp key mới.

Detail có `canWithdraw` tính từ trạng thái hồ sơ và mốc khóa hiện tại; không chỉ từ hạn nhận.
Khi thông báo đã khóa danh sách, `accepting=false` ngay cả khi vẫn DANG_HIEN và còn hạn.
Phục hồi biên nhận phải khớp operation/target/form/answers/fileIDs/hash hoặc reason; KEY_REUSED
không xóa pending. Đọc bản nhập phục hồi hoàn tất trước khi cho đối chiếu để tránh kết quả đọc
trễ ghi đè tệp mới phục hồi. Refresh lỗi vẫn giữ bản nhập/metadata với barrier chờ đọc lại.
Download PDF bị hủy và kiểm account/session-generation/lifecycle trước khi lưu blob.
