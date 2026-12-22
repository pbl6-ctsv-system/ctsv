# Ký biên bản Hội đồng KKHT

Luồng thử nghiệm tại CTSV: sau khi Phó phòng xác nhận kết quả, **Chuyên viên → Phó phòng → Phó Hiệu trưởng** lần lượt mở PDF, chọn vùng ký và tự xác nhận. Mục **Học bổng → Ký biên bản KKHT** dùng đúng hồ sơ kiểm tra, phiên PDF đã xác nhận; mỗi bước tiếp theo dùng output đã lưu của bước trước. Có thể mở từ liên kết **Ký biên bản đã xác nhận** tại hồ sơ kiểm tra.

## Quyền và phạm vi

V121 thêm quyền `hocbong.kkht.signing.sign` vào catalogue, ceiling và bộ mẫu ba vai trò canonical `cv_ctsv`, `pho_truong_phong`, `pho_hieu_truong`. Không tự sửa các grant người dùng đang có; quản trị kiểm tra/cấp thêm quyền ký qua giao diện phân quyền hiện hành. Không thêm `round.read` cho lãnh đạo hoặc `decision.confirm` cho Phó Hiệu trưởng.

- Chuyên viên ký phải là người đã gửi đúng hồ sơ được xác nhận.
- Phó phòng ký phải là người đã xác nhận hồ sơ đó.
- Phó Hiệu trưởng có quyền/vai trò tương ứng chỉ thấy hồ sơ sau khi bước Phó phòng hoàn tất; khi bước cuối đã có người nhận thì chỉ người đó và hai người ký trước được đọc hồ sơ ký.
- Quyền CTSV và lượt ký được kiểm tại HTTP, khi tiếp nhận và trước mỗi POST CA. Email CA không cấp quyền CTSV.

Theo yêu cầu owner, chế độ hiện tại là `TEST`, alias CA cố định:

| Bước | Email chứng thư |
| --- | --- |
| Chuyên viên | officer.e@dut.udn.vn |
| Phó phòng | staff.c@dut.udn.vn |
| Phó Hiệu trưởng | officer.e@dut.udn.vn |

Cho phép chứng thư/email E lặp ở bước 1 và 3; không gộp hai lượt ký. Không sửa email tài khoản/hồ sơ CTSV, không đổi quy tắc distinct riêng của MGHP/SHCN. Tên người ký gửi CA lấy từ chứng thư thực tế. Đây là mapping thử nghiệm, chưa phải chính sách chứng thư cá nhân production.

## Tái sử dụng và lưu trữ

- `CaDutClient`, token manager và CA06 active/valid/private-key được dùng lại; không thêm HTTP client, cấp/gia hạn chứng thư hoặc mẫu chữ ký.
- Shared `CaSignedPdf` tách kiểm hash, incremental revision và CMS từ MGHP để cả MGHP/Học bổng dùng cùng phép kiểm. Không nới kiểm chữ ký cũ. Đây là kiểm tính toàn vẹn, không tuyên bố PKI trust/pháp lý.
- Shared `PdfViewer` dùng xem/chọn vùng; `ManagedFiles.store(scope,...)` đã có từ main dùng private storage và upload ledger. Network ở ngoài transaction SQL; API chỉ trả bytes qua backend.
- Hai bảng mới `hb_ky_bien_ban`, `hb_buoc_ky_bien_ban` giữ exact review, ba bước, tài khoản/vai trò đã xác nhận, geometry/input/cert/receipt/output/hash và lease. Không sửa file gốc, dữ liệu kết quả, tiền/quỹ hoặc trạng thái xác nhận/công bố. Shared file binding nhận biết input/output này để chặn tái gắn qua uploader.
- Mỗi bước gửi bản input của chính bước đó lên CA. Output sau ký được kiểm và lưu thành file mới trước khi mở bước kế tiếp. Mỗi người chỉ phát sinh chữ ký khi tự xác nhận bước của mình.

## Phục hồi

Idempotency key thuộc tài khoản Auth UUID và giữ nguyên body/ETag. Namespace key được khóa chung theo actor/key trước khóa review; replay đọc lại cùng thao tác, không gửi thêm POST CA. Browser lưu intent nhỏ trong sessionStorage, không token/PDF/danh sách sinh viên. Mất ACK thì **Kiểm tra thao tác đã gửi** trước explicit replay.

Worker ghi intent bền trước POST, dùng lease và kiểm quyền lại khi dispatch. Receipt nhận được được ghi checkpoint cục bộ rồi SQL; lỗi checkpoint không cản lưu receipt vào SQL. Sau receipt chỉ tải/kiểm/lưu PDF, không ký lại; dữ liệu đã ký vẫn được hoàn tất lưu khi grant đã bị thu hồi. Nếu storage lỗi hoặc CA từ chối rõ ràng, người thực hiện có thể **Tiếp tục hoàn tất bước ký** khi backend xác định an toàn. Upload/sign timeout chưa rõ hoặc checkpoint hỏng chuyển trạng thái dừng cần đối soát, không tự gửi lại. Chưa có chức năng nhận receipt thủ công từ nhà cung cấp trong slice này.

Checkpoint mặc định `%LOCALAPPDATA%/CTSV/hocbong-signing/receipts`, có thể đổi bằng `ctsv.hocbong.signing.checkpoint-directory`; không xóa checkpoint/ledger đang dở để thử ký lại.

## Cấu hình và triển khai DEV do owner thực hiện

V121 nối sau V120 ĐRL. Agent chỉ kiểm migration trên DB TEST đã được cho phép; DEV phải được owner migrate trước khi khởi động backend source mới. Không sửa checksum/history hoặc migration cũ.

Backend cần:

| Thiết lập | Giá trị/nguồn |
| --- | --- |
| `CA_DUT_ENABLED` | `true` để bật adapter chung |
| `CA_DUT_CLIENT_ID`, `CA_DUT_CLIENT_SECRET`, `CA_DUT_URL` | Cấu hình CA server hiện hành; DEV launcher đã hỗ trợ credential DPAPI ngoài Git |
| `CTSV_HOCBONG_SIGNING_CATEGORY_ID` | UUID loại văn bản tại CA; nếu chưa đặt, đọc lại `ctsv.mghp.signing.category-id` đã cấu hình |
| `CA_DUT_SIGNER_E_CERTIFICATE_ID`, `CA_DUT_SIGNER_C_CERTIFICATE_ID` | Không bắt buộc khi mỗi email chỉ có đúng một chứng thư hợp lệ; dùng để chọn exact UUID nếu có nhiều chứng thư |
| Kho tệp | Cấu hình Cloudinary/private storage chung đang dùng cho PDF Hội đồng |

`ctsv.hocbong.signing.enabled` mặc định true; worker mặc định bật, chu kỳ 5 giây, có thể tắt bằng `ctsv.hocbong.signing.worker.enabled=false` khi vận hành/kiểm riêng. Không cần cấu hình userId/email thử nghiệm ở Auth hoặc template ký CA. Không đưa secret vào repo/frontend hay log.

[OpenAPI](hoc-bong-minutes-signing.openapi.json) mô tả API. Slice này chỉ ký **biên bản**. Xuất Excel/tạo PDF danh sách cuối, ký danh sách PP→PHT và công bố vẫn là task tiếp theo, không được đánh dấu đã triển khai từ chức năng này.
