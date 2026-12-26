# Giao diện ký PDF dùng chung — MGHP và Học bổng

Owner24/12/2026: Học bổng theo bố cục MGHP, PDF trên trang và tiến trình bên phải; hộp thoại nhỏ chỉ dùng xác nhận. Hai module dùng component public tại frontend/src/shared/ui/signing. Shared không import features, không đọc role/token/ETag, gọi API, lưu intent hoặc tự gửi/retry thao tác ký.

Public UI: PdfSigningWorkspace chứa PdfViewer chung và sidebar; SigningPanel và SigningProgress nhận nhãn/trạng thái đã ánh xạ từ module, không giả định số bước; SigningConfirmation/SigningDialog trình bày xác nhận, đóng/Escape bị chặn khi busy. Đồng ý ký tùy chọn theo nghiệp vụ caller. Khi file/version/bước/ETag/selection thay đổi, caller phải bỏ xác nhận cũ. Shared không tự xác định quyền ký.

MGHP giữ hai bước theo loại tài liệu, allowedActions/canSign, ACK của Phó phòng, lịch sử chỉ đọc, read/retry và API hiện có. Biên bản Học bổng giữ CV→PP→PHT, TEST E/C/E, exact review/input/hash/ETag và actor, pending intent ghi trước POST, lookup/replay cùng key, unknown không ký mới. Slice UI chung không sửa API minutes-signing-1 hoặc backend/schema/migration/CA/files; không ký/upload thật trong kiểm UI.

Học bổng hiển thị PDF input hiện hành ngay khi mở hồ sơ; PDF gốc/bản sau từng bước mở trong cùng vùng và chỉ đọc. Quay về PDF hiện hành mới được chọn vùng ký. Lượt chưa chuẩn bị, chờ người khác, đang xử lý, pending hoặc thiếu quyền đều không chọn/gửi ký. Xác nhận dùng đúng snapshot đã xem; đọc lại không tự nhận ETag mới cho consent cũ. Metadata refresh cùng file không remount/fetch PDF; đổi hồ sơ/tệp hủy request cũ và xóa vùng/ACK cũ.

Layout xếp một cột khi màn hình hẹp, không iframe/worker/SDK/Auth client mới. SHCN tiếp tục dùng PdfViewer hiện hành; không sửa nghiệp vụ hoặc giao diện SHCN trong slice MGHP/Học bổng này. Component mới là entry có thể tích hợp cho consumer khác sau khi đối chiếu contract của consumer đó.

Kiểm yêu cầu: layout/2–3bước và ACK/disabled qua React SSR; browser với PDF thật + API stub, CV/PP/PHT, exact input của bước trước, history readonly, cancel/Escape/busy, stale ETag, storage block, lostACK/lookup/replay/sessionrevoke, desktop/mobile; MGHP giữ hai bước/ACK Phó phòng, read-only/superseded và shared use. Không lấy STUB làm CA/Cloudinary/DBDEV PASS.

T09.3/09.4 danh sách cuối dùng lại cùng trang/engine UI Học bổng với kind=awards và đúng hai bước PP→PHT; namespace API/ETag/pending khác biên bản. CV chỉ tải/thay PDF nháp, chuẩn bị lượt ký và công bố khi backend cho phép. Cột tiến trình/confirmation/PdfViewer Shared không thêm điều kiện nghiệp vụ; xem [contract danh sách và công bố](hoc-bong-final-list-publication.md).

T11.13/14 HBTT dùng cùng trang ký Học bổng, `PdfSigningWorkspace`, tiến trình, chọn vùng và confirmation của Shared. Hai kind `tt-minutes` / `tt-awards` giữ namespace API/ETag/intent riêng; biên bản CV→PHT, danh sách PP→PHT. Điểm nối backend là phiên Hội đồng TT đã được CV xác nhận, không tạo hồ sơ kiểm tra PP KKHT. CV tải PDF do mình chuẩn bị; danh sách chỉ tải sau biên bản đủ ký. Engine/worker/CA/ManagedSigning/ledger ký được dùng lại, không đổi source UI MGHP/SHCN. [Contract HBTT](hoc-bong-sponsored-council-signing.md).
