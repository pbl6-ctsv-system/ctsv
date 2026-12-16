# Seed đợt chưa ký để thử ghép Phụ lục — 12/12/2026

Owner yêu cầu trực tiếp tạo dữ liệu chưa ký để xem/thao tác giao diện ghép Phụ lục. Đã tạo **đợt 68**, tên **DEV - Chưa ký - Xem giao diện ghép Phụ lục - 12/12/2026**, học kỳ **2610**, trạng thái **NHAP**, đủ **3/3 lớp DA_XEP_LICH**, mẫu biên bản hợp lệ. Chưa upload Thông báo, chưa trình, chưa có yêu cầu ký và không gọi CA.

## Cách mở

1. Đăng nhập **dev.chuyenvien** và mở `https://127.0.0.1:5173/shcn/dot-sinh-hoat?dotId=68`.
2. Chọn tab **Thông báo & Trình ký**.
3. Chọn [PDF mẫu một trang chưa ký](../../target/shcn-notice-preview-seed-20261212/Thong-bao-mau-chua-ky.pdf), rồi bấm **Tải PDF & ghép Phụ lục**. Backend tự sinh Phụ lục từ lịch và ghép vào cuối PDF.

Nếu đi từ danh sách, chọn **học kỳ 2610** hoặc **Tất cả học kỳ**; mặc định Chuyên viên đang là kỳ mới nhất 2620. Phó phòng chưa thấy Thông báo nháp, đúng phân quyền hiện hành; owner thao tác tải/ghép bằng Chuyên viên.

## Thực hiện và kiểm chứng

- Công cụ standalone `tools/dev/shcn/seed-notice-preview.ps1` v1.0.0, mặc định `plan`; tạo/xếp lịch bằng **API thật có Auth** theo contract, không INSERT trực tiếp dữ liệu nghiệp vụ hoặc reset trạng thái. Dùng danh sách phân công BGH **4/v2/CO_HIEU_LUC** và ba nhóm/lớp synthetic đang có của kỳ 2610; không seed lại SIS/IAM/quyền.
- Xác minh **localhost:52661 / DEV2022 / ctsv_dev**, owner/marker `ctsv-local-dev-v1`, compat 160, collation `Vietnamese_100_CI_AS_SC`, Flyway **81** trước ghi.
- Backup `COPY_ONLY,CHECKSUM` và `RESTORE VERIFYONLY WITH CHECKSUM` thành công; manifest `target/shcn-notice-preview-seed-20261212/backup.json`. File `ctsv_dev_pre_unsigned_notice_20261212_233026_4977c8bb.bak` trong thư mục backup chuẩn của instance.
- Ledger `shcn_dev_notice_preview_20261212_v1` có operation `d77c94e2-e289-4a64-8d50-1f85c6be8512`, intent tạo/xếp lịch, ID 68 và trạng thái ready. Audit API tạo/xếp lịch và audit seed `SHCN_DEV_UNSIGNED_NOTICE_PREVIEW_SEEDED`. SQL không giữ transaction khi gọi HTTP; command không retry mù.
- API tạo đợt thành công, engine xếp đủ **3 lớp Offline**, 0 lỗi, không trùng lịch/GVCN/phòng hiện hữu. Hai lớp ngoài tiết ưu tiên được backend đánh dấu đúng; không sửa fixture cũ để ép lịch vào ưu tiên.
- So sánh **16 nhóm hash bảo vệ trước/sau: không đổi**, gồm đợt 3 và con, thông báo cũ, yêu cầu 11/30, attempt/receipt/artifact ký, các bản phân công, IAM/role/scope/link và Flyway. Đợt 3/hồ sơ 38/file ký 23 vẫn giữ nguyên; không phát hành hoặc ký lại.
- Chạy lại `-Action seed` trả **ALREADY_EXISTS**, ID **68**, **Writes=0**; không tạo đợt trùng hoặc ghi đè khi owner đã sử dụng mẫu.
- Chrome desktop **1280×1000**, account thật `dev.chuyenvien`, không intercept: file picker bật, hiển thị đủ 3/3 lịch; chọn PDF mẫu làm nút ghép bật và **0 request ghi SHCN** trong lượt kiểm giao diện. Đã xem ảnh [sẵn sàng ghép](../../target/shcn-notice-preview-seed-20261212/ready-to-merge.png).
- PDF mẫu được sinh bằng PDFBox, font Times Việt, A4 **1 trang**, không Phụ lục và **0 chữ ký**; ghi rõ dữ liệu DEV, không phải văn bản phát hành chính thức. Chỉ là file cục bộ để owner tự thử, không upload tự động.

Lệnh từ `G:\26-27\PBL6-CTSV\ctsv`:

```powershell
pwsh -NoProfile -File .\tools\dev\shcn\seed-notice-preview.ps1 -Action plan
pwsh -NoProfile -File .\tools\dev\shcn\seed-notice-preview.ps1 -Action seed
pwsh -NoProfile -File .\tools\dev\shcn\seed-notice-preview.ps1 -Action status
```

Lượt seed đầu dừng **trước mọi ghi** vì truy vấn snapshot dùng nhầm tên cột FK `ma_mau_bien_ban`; đã đối chiếu Entity/schema và sửa thành `ma_mau`, rồi thực thi thành công. Không tính lượt lỗi là PASS. Không thay schema, trigger, migration, account/password hoặc quyền. Không chạy lại test backend/frontend vì không đổi mã sản phẩm; bằng chứng là seed/HTTP/SQL/Chrome thực tế, không phải mock.

Evidence ở `target/shcn-notice-preview-seed-20261212/{result.json,meetings.json,protected-before.json,protected-after.json,backup.json,browser-readonly.json,ready-to-merge.png}`. Credential DEV/DPAPI chỉ trong RAM, không lưu token/password/browser storage state. Chưa bấm upload/trình/ký trong lượt xác minh này để owner tự thao tác từ đầu; không gọi đó là kiểm end-to-end upload/CA thật. Không commit/push.
