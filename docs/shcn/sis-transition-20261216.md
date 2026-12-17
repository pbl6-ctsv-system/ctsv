# Chuyển từ demo SHCN sang seed SIS mới — 16/12/2026

Owner chọn **bỏ bộ demo SHCN cũ, chuyển sang dữ liệu SIS mới**. Đây là thao tác bảo trì DEV có phạm vi riêng, không phải fixture reset dùng chung hoặc quyền xóa dữ liệu ở môi trường khác.

## Phần đã hoàn tất

- `sis_dev` đã được owner thay seed bằng `NGHIEP_VU/db_ref/seed_sis_dev_24_tables.sql`: các bảng phân công/phân lớp có số dòng 617 / 1.590 / 258, 7.354 SV. SIS V9, CTSV V103.
- Phát hiện mapping demo trùng ID với đối tượng khác trong SIS mới. Ví dụ đơn vị demo A/B đang giữ ID nguồn 3/4, ba cán bộ và ba lớp demo cũng giữ ID của các hồ sơ/lớp khác trong SIS mới. Không bootstrap bằng checkpoint giả hoặc bỏ guard.
- Công cụ [Reset-SisDemo.ps1](../../tools/dev/shcn/Reset-SisDemo.ps1) v1.0.0 lập plan/hash, kiểm exact DEV2022/ctsv_dev/owner/marker/V103, registry `DEV-SIS-SYNC` ID 1 và checkpoint rỗng. Plan lưu riêng dưới `.local/shcn-sis-transition` (ngoài Git).
- Đã dừng backend CTSV, backup COPY_ONLY/CHECKSUM và RESTORE VERIFYONLY, rồi dọn trong một transaction: **122 dòng SHCN và 321 dòng projection demo**. Không reset identity, Flyway, source epoch hoặc thêm/xóa checkpoint.
- Đóng liên kết hồ sơ SIS cũ của **12 tài khoản demo**, bỏ các role SHCN của chúng và tăng phiên bản token. **Không xóa tài khoản, không đổi mật khẩu**. Admin và các tài khoản ngoài phạm vi được giữ.
- Ba quan hệ công tác demo và quyền theo đơn vị demo được dọn cùng phạm vi. Thông báo SHCN cũ được xóa. Mười dòng danh bạ cổng SV được giữ nội dung và bỏ FK đến hồ sơ SV demo đã xóa.
- Giữ lịch sử tệp/PDF/chữ ký dùng chung; bỏ FK đơn vị sở hữu trên năm tài liệu SHCN cũ, hủy cục bộ một yêu cầu ký `prepared`. Không gọi CA hoặc xóa tệp trên storage.
- **172 nhóm dữ liệu bảo toàn khớp SHA256** trong transaction. Giữ định nghĩa và khôi phục trạng thái bật của **13 trigger SHCN**; không tắt FK hoặc trigger Auth/Foundation.
- CTSV đã khởi động lại bằng `dev.ps1 start -EnableSync`; provider SIS vẫn tại `https://127.0.0.1:9443`.

Operation: `f3dbf270-d37e-46d4-9f27-4794a7ccbcd9`.

Backup đã verify:

```text
C:\Program Files\Microsoft SQL Server\MSSQL16.DEV2022\MSSQL\Backup\ctsv_dev_pre_sis_transition_58b0cf565a1d4713bfa8c6052419ff99.bak
```

Ledger DB: extended property `shcn_sis_transition_20261216_v1`, audit `SHCN_DEMO_RETIRED_FOR_SIS`. Công cụ nhìn thấy ledger này sẽ trả kết quả đã áp, không xóa lại dữ liệu SIS được đồng bộ sau đó.

## Trạng thái đồng bộ

Đăng nhập `dev.admin` ban đầu thành công nhưng API quản trị đồng bộ trả 403. Công cụ chuẩn `tools/dev/authz/Bootstrap-AuthzDev.ps1 -Action plan` xác nhận tài khoản chưa có grant chuẩn `admin_ctsv/CTSV`, không có grant chưa kết thúc gây xung đột.

Lần xin thực thi đầu tiên bị **kiểm duyệt tự động từ chối** vì quyền quản trị lâu dài chưa được owner xác nhận rõ trong yêu cầu đồng bộ. Sau đó owner được hỏi rõ vai trò/phạm vi/thời hạn và trả lời **“ok”**. Đã chạy lại đúng công cụ chuẩn, tạo grant **10040**, `admin_ctsv/CTSV` không thời hạn cho `dev.admin`, `authz_version=1`; không đổi mật khẩu/catalog hoặc chạy migration. Không dùng SQL/HTTP khác để vượt từ chối trước khi có xác nhận.

Đã chạy ALL qua API `/api/ctsv/nen-tang/quan-tri/dong-bo/goi`, group **`acc5a239-4506-4614-a5be-521de0c2717e`**, kết thúc **SUCCESS, 26/26 tài nguyên thành công**. Script vận hành riêng `.local/shcn-sis-transition/Run-AllSync.ps1` giữ mật khẩu/token trong bộ nhớ, dùng Idempotency-Key, lưu group ID và trạng thái không chứa credentials. Kết quả cuối tại `.local/shcn-sis-transition/full-sync-result.json`.

Hậu kiểm SQL chỉ đọc tại `.local/shcn-sis-transition/verified.json`: **24 bảng / 44.496 dòng** khớp số dòng và ID nguồn; **0 ID thiếu, 0 tham chiếu nguồn khác NULL chưa ánh xạ**; **26 checkpoint**, cùng epoch `8d562d07-9e01-433e-819c-f811e843857b`. API readiness **26 ready / 0 dirty / 0 missing / 0 running / 0 error**. Cặp học phí nguồn và bảng tổng đích vẫn rỗng, đúng phạm vi seed nền.

Số dòng chính sau đồng bộ: **7.354 SV, 223 cán bộ, 228 lớp, 18.621 học vụ, 617 cố vấn/GVCN nguồn, 1.590 cán sự lớp, 258 phân lớp rèn luyện**. Các bảng `shcn.*` bắt đầu trống theo lựa chọn bỏ demo của owner; đồng bộ dữ liệu nền không tự tạo lại nghiệp vụ SHCN.

**96 bảng nghiệp vụ Học bổng/MGHP/DRL khớp hash trước chuyển dữ liệu**. Lượt hậu kiểm đầu bị báo nhầm ở bảng rỗng `hb_anh_xa_ky_nguon` do công cụ ép SQL NULL thành chuỗi rỗng; đã sửa cách biểu diễn NULL, giữ nguyên assertion, chạy lại hậu kiểm PASS. Không sửa dữ liệu hoặc bỏ kiểm bảng đó để đạt kết quả.

Quyền không thời hạn là hành vi của công cụ bootstrap DEV hiện có, **không phải điều kiện kỹ thuật bắt buộc của đồng bộ**. Grant duy trì đến khi bị thu hồi; đã giải thích điều này khi owner hỏi tác động. Chưa có yêu cầu thu hồi hoặc đổi thời hạn.

## Kiểm chứng

- [Reset-SisDemo.Tests.ps1](../../tools/dev/shcn/Reset-SisDemo.Tests.ps1): **11 kiểm tra ngoại tuyến PASS**, kiểm thứ tự xóa theo FK, self reference, từ chối chu trình/identifier không hợp lệ và cú pháp script. Không kết nối DB trong bộ này.
- Plan/guard/hash, backup/verify, transaction dọn và hậu kiểm đã chạy trên SQL Server DEV thật theo phạm vi owner cho phép. Đây là thao tác bảo trì thật, không phải SQL integration suite trên DB test.
- Không sửa các thay đổi frontend, README hay seed kiến nghị đang có sẵn trong working tree của owner.
- Không chạy lại các gói seed demo SHCN cũ sau chuyển dữ liệu; chúng dùng ID/ledger thuộc bộ demo đã nghỉ sử dụng.
- Sau đồng bộ, SHCN bắt đầu lại từ phân công GVCN cho bộ dữ liệu mới. Quan hệ công tác, tài khoản/quyền cho hồ sơ mới và mapping lớp học phần/TKB vẫn cần chuẩn bị theo báo cáo [đối chiếu SIS–SHCN](../../../NGHIEP_VU/DOI_CHIEU_SEED_SIS_SHCN_20261216.md).
