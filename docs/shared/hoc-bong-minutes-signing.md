# Ký biên bản Hội đồng KKHT

Bộ lọc danh sách hiện hành: [năm học, trạng thái ký và tìm kiếm](hoc-bong-list-filters.md). Tham số tùy chọn, giữ media/DTO và quyền hiện hành.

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
- V128 dùng các bảng chung `yeu_cau_ky`, `buoc_ky`, `lan_goi_dich_vu_ky`, `bien_nhan_ky`, `tep_ket_qua_ky`, nối vào đúng `van_ban`/`phien_ban_van_ban` đã có. Không tạo bảng ký Học bổng mới. `phien_ban_adapter=ctsv-hocbong-minutes-v1` phân biệt worker/lệnh với MGHP, SHCN và ĐRL; quyền đọc vẫn theo exact confirmed review. Hai bảng riêng của V121 được chuyển dữ liệu, đối chiếu rồi gỡ trong cùng migration. File gốc, tiền/quỹ, kết quả và lịch sử kiểm tra giữ nguyên.
- Mỗi bước gửi bản input của chính bước đó lên CA. Output sau ký được kiểm và lưu thành file mới trước khi mở bước kế tiếp. Mỗi người chỉ phát sinh chữ ký khi tự xác nhận bước của mình.

## Phục hồi

Idempotency key thuộc tài khoản Auth UUID và giữ nguyên body/ETag. Namespace key được khóa chung theo actor/key trước khóa review; replay đọc lại cùng thao tác, không gửi thêm POST CA. Browser lưu intent nhỏ trong sessionStorage, không token/PDF/danh sách sinh viên. Mất ACK thì **Kiểm tra thao tác đã gửi** trước explicit replay.

Worker ghi intent bền trước POST, dùng lease và kiểm quyền lại khi dispatch. Receipt nhận được được ghi checkpoint cục bộ rồi SQL; lỗi checkpoint không cản lưu receipt vào SQL. Sau receipt chỉ tải/kiểm/lưu PDF, không ký lại; dữ liệu đã ký vẫn được hoàn tất lưu khi grant đã bị thu hồi. Nếu storage lỗi hoặc CA từ chối rõ ràng, người thực hiện có thể **Tiếp tục hoàn tất bước ký** khi backend xác định an toàn. Upload/sign timeout chưa rõ hoặc checkpoint hỏng chuyển trạng thái dừng cần đối soát, không tự gửi lại. Chưa có chức năng nhận receipt thủ công từ nhà cung cấp trong slice này.

Checkpoint mặc định `%LOCALAPPDATA%/CTSV/hocbong-signing/receipts`, có thể đổi bằng `ctsv.hocbong.signing.checkpoint-directory`; không xóa checkpoint/ledger đang dở để thử ký lại.

## Cấu hình và triển khai DEV do owner thực hiện

V121 giữ nguyên. V128 chuyển sang bảng ký chung; V127 dành cho task khác và chưa có trong checkout lúc triển khai. **DEV cần nhận đủ V127 trước khi migrate V128**; không tạo placeholder V127 hoặc bật out-of-order để né thứ tự. Agent chỉ kiểm trên TEST được cho phép; DEV do owner tự migrate trước khi khởi động backend mới. Không sửa checksum/history hoặc migration cũ.

Trước V128: dừng backend/worker ký cũ, backup và VERIFYONLY, kiểm không còn lease chưa hết hạn. Migration từ chối lease đang hoạt động hoặc phiên PDF đã được một request khác nhận. Mọi bước waiting/queued/upload_intent/uploaded/sign_intent/receipt/completed/unknown được chuyển cùng key của actor, Auth account/role đã tiếp nhận, operation UUID, geometry JSON gốc, receipt và file/hash; trạng thái chưa rõ vẫn không được gửi lại tự động. Rowversion và ID kỹ thuật request/step sẽ đổi; UI cần tải trạng thái mới, lookup/replay vẫn theo key cũ và review cũ.

Các cột nullable bổ sung trên bảng chung: `yeu_cau_ky.ma_lenh_noi_bo`; `lan_goi_dich_vu_ky.ma_lenh_noi_bo/nguoi_thao_tac_noi_bo_id/vai_tro_noi_bo_id/vung_ky_goc_json`; `bien_nhan_ky.du_lieu_bien_nhan_json`. Chúng giữ ý định/ủy quyền đã tiếp nhận và raw receipt, không chứa token/secret. Các trường input, operation, lease, trạng thái, cert, receipt và output tiếp tục dùng cột native. Serial CA chung mở lên 1000 ký tự để không cắt dữ liệu V121; geometry JSON giữ chính xác double, các cột decimal chung chỉ là projection. Bản ghi provider kỹ thuật `he_thong_ngoai.ma=CA_DUT` được dùng lại hoặc tạo khi chưa có, không chứa credential hay cấp quyền.

API giữ contract `minutes-signing-1`; Học bổng giữ orchestration/role/object authorization riêng tương tự MGHP/SHCN. Không gọi workflow nội bộ của module khác. Từ 24/12/2026, MGHP và Học bổng dùng [giao diện ký chung](shared-signing-ui-guide.md): PDF trực tiếp trên trang, tiến trình bên phải và hộp xác nhận nhỏ. Học bổng giữ đủ ba bước CV → PP → PHT; component Shared không gọi API hoặc quyết định quyền ký.

Backend cần:

| Thiết lập | Giá trị/nguồn |
| --- | --- |
| `CA_DUT_ENABLED` | `true` để bật adapter chung |
| `CA_DUT_CLIENT_ID`, `CA_DUT_CLIENT_SECRET`, `CA_DUT_URL` | Cấu hình CA server hiện hành; DEV launcher đã hỗ trợ credential DPAPI ngoài Git |
| `CTSV_HOCBONG_SIGNING_CATEGORY_ID` | UUID loại văn bản tại CA; nếu chưa đặt, đọc lại `ctsv.mghp.signing.category-id` đã cấu hình |
| `CA_DUT_SIGNER_E_CERTIFICATE_ID`, `CA_DUT_SIGNER_C_CERTIFICATE_ID` | Không bắt buộc khi mỗi email chỉ có đúng một chứng thư hợp lệ; dùng để chọn exact UUID nếu có nhiều chứng thư |
| Kho tệp | Cấu hình Cloudinary/private storage chung đang dùng cho PDF Hội đồng |

`ctsv.hocbong.signing.enabled` mặc định true; worker mặc định bật, chu kỳ 5 giây, có thể tắt bằng `ctsv.hocbong.signing.worker.enabled=false` khi vận hành/kiểm riêng. Không cần cấu hình userId/email thử nghiệm ở Auth hoặc template ký CA. Không đưa secret vào repo/frontend hay log.

[OpenAPI](hoc-bong-minutes-signing.openapi.json) mô tả API ký **biên bản**. Xuất Excel cuối trực tiếp từ kết quả đã xác nhận được triển khai riêng ở [T09.1b](hoc-bong-final-excel.md). Từ V129, [PDF danh sách và công bố](hoc-bong-final-list-publication.md) đã có source/API/UI riêng, dùng lại engine/ledger/giao diện ký chung: CV tải PDF do mình chuẩn bị sau khi biên bản đủ ký, PP→PHT ký danh sách rồi CV công bố. Hệ thống không sinh PDF danh sách; TEST không thay nghiệm thu CA/Cloudinary/DEV thật.
