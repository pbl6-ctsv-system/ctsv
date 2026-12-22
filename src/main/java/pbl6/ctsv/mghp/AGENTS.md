# Hướng dẫn riêng module MGHP

Áp dụng cho mọi công việc MGHP: backend tại đây, frontend/src/features/mghp, kiểm thử và docs/mghp. Đọc cùng AGENTS.md gốc; file này không cấp quyền sửa module khác hoặc tự mở phase ngoài yêu cầu.

## Phạm vi và kiểm chứng

- Chỉ sửa MGHP và Auth/Foundation/Shared/frontend chung khi được giao rõ ràng; không sửa SHCN/DRL/Học bổng để phục vụ MGHP.
- Với P07–P16 của backlog CTSV/MGHP, [G8 = WAIVED BY OWNER](../../../../../../../nghiepvu/09-trien-khai/master-implementation-backlog.md#g8-waiver-p07-p16); giữ mọi kiểm thử kỹ thuật và evidence theo phạm vi.
- Persistence P05: 7 Entity MGHP ở baseline13/11; xem inventory hiện hành trước khi sửa, không coi số baseline là inventory hiện tại.
- Quyết định/nghiệp vụ/API/backlog hiện hành trong repo nghiepvu là nguồn chuẩn. Báo cáo cũ là evidence theo thời điểm, không thay quyết định owner mới nhất.
- Không tự thay Q01–Q08 hoặc các quyết định MGHP đã duyệt; mọi thay đổi nghiệp vụ phải nằm trong phạm vi owner giao.
- Tài liệu MGHP cục bộ ở `docs/mghp`; giữ thư mục này ngoài Git, không force-add. Tài liệu dùng chung ở `docs/shared`.

## AUTHZ dùng chung — owner14/12/2026

- Theo `docs/shared/authz-team-handover.md` hiện hành: Auth xác thực (L0), Foundation quyết định quyền hiệu lực qua public `FoundationAuthzPort` (L1), MGHP kiểm sở hữu/phân công/trạng thái/CAS (L2). Không dùng role legacy hoặc JOIN bảng cấp quyền để cho phép thao tác MGHP.
- API nghiệp vụ dùng `/api/ctsv/mghp/quan-ly/**`, cá nhân dùng `/api/ctsv/mghp/ca-nhan/**`. Handler mới phải khai báo permission trong `MghpEndpointPolicy`; chưa khai báo thì từ chối. URL API cũ đã nghỉ; deep-link frontend cũ được chuyển ngữ cảnh.
- Admin hỗ trợ dùng permission `ctsv.signing.support` của `admin_ctsv/CTSV`, prefix `/api/ctsv/nen-tang/quan-tri/ky-so/mghp/**`; không suy quyền ký thay hoặc đọc hồ sơ/PDF sinh viên.
- Giữ đúng ownership/non-draft404, người được giao bước ký, nguồn niêm phong và lịch sử. Nhãn CV/PP/PHT trong bước ký là trách nhiệm nghiệp vụ, không là nguồn cấp quyền.
- FE dùng MGHP plugin/AuthzStore và HTTP helper chung; nút thao tác là giao của permission với điều kiện nghiệp vụ/allowedActions. Không tạo cache/quyền JWT hoặc probe role cũ riêng.
- Tệp mới có scope `module:mghp`; không lấy file của module khác để tái gắn, kể cả file legacy còn liên kết văn bản cũ. Giữ kiểm lại quyền trước khi trả PDF sau tải mạng.
- Khi dùng transaction-owned SQL app-lock, tự materialize SQL transaction bằng table SELECT trước khóa; không phụ thuộc truy vấn của authorization. Quyền mới không thay CAS/idempotency hay quy trình V1/V2/P10/P11/P12.

<a id="p11-signing-memory-20261123"></a>

## 12. P11 ký số MGHP — quyết định owner23/11/2026

- Trước plan/code P11 đọc [thiết kế đã chốt](../../../../../../../nghiepvu/09-trien-khai/p11-signing-design.md) cùng signing/FILE contracts. Đây là memory theo dự án; business/UX APPROVED, wire/DTO/schema/version PDF.js còn phải đóng kỹ thuật trước code, không tự bắt đầu P11 từ task tài liệu.
- Một mục ký chung CV/PP/PHT theo capability/assignment. BB CV→PHT rồi QĐ PP→PHT; mỗi người tự bấm. CV không Từ chối ký; mọi role không có Từ chối ký theo quyết định cuối23/11, ký không cần lý do. PP ACK xem PDF gộp trong dialog/command ký, PP đọc BB đã ký xong của đúng bộ QĐ được giao. Không áp quy tắc này sang quyền CV từ chối hồ sơ HS08.
- PDF.js/canvas/overlay chọn trang-kéo-di chuyển-resize vùng, không nhập tọa độ; viewer lấy bytes CTSV, backend kiểm đúng input/geometry. TX SQL ngắn trước/sau CA/Cloudinary, không network trong TX, không rollback HTTP hoặc blind POST retry.
- Mỗi người ký thành công phải có output riêng trên Cloudinary CTSV authenticated và metadata/link SQL commit; chỉ khi đó hoàn tất/chuyển bước. Giữ file1người/2người, xem/tải từ CTSV qua backend; CA URL/receipt success không thay lưu bền. Không khôi phục user_signature_id, external pin/trust gate đã bỏ.
- CV thu hồi tài liệu đang chờ PHT là [ghi chú DEFERRED](../../../../../../../nghiepvu/09-trien-khai/master-implementation-backlog.md#p11-future-cv-recall); không dựng nút/API/case chức năng trong P11 hiện tại hoặc sửa ngầm bản đã ký. Giữ history/unknown guards và scope C10/C14 đã chốt.

### Quyết định P11 cuối23/11 — không Từ chối ký

Owner đã bỏ **toàn bộ Từ chối ký của PP/PHT trong P11**, CV cũng không có. Không tái dựng nút/API/reason từ chối hoặc case sửa dữ liệu đã chốt. Phần memory cũ về PP/PHT refusal đã superseded. Giữ ký chủ động đúng bước, PP ACK, PDF.js, output từng bước CTSV, lịch sử và phục hồi lỗi; không auto retry unknown. Thu hồi tài liệu chờ ký vẫn DEFERRED. Nguồn: [Owner Decisions](../../../../../../../nghiepvu/06-bao-cao/phan-loai-readiness-api-ctsv-2026-11-05.md#p11-no-refusal-20261123).
