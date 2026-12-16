# Báo cáo Khoa: thiếu hình chữ ký Trưởng khoa — 16/12/2026

Owner phản ánh PDF bước 2 chỉ hiện tên/thời gian ở ô Trưởng khoa. Đã kiểm chỉ đọc trên DEV/CA thật, không ký lại, không sửa cấu hình hoặc ảnh mẫu CA.

## Kết quả

Báo cáo **8** hiện `HOAN_TAT_DA_GUI_CTSV`, request completed sau thao tác của owner. PDF bước 1 **34**, PDF cuối **35** (`bao-cao-khoa-8-buoc-2.pdf`), SHA256 cuối `3d162956f4c51f6f9b9d78ef3b4f6a18d5cc1e566412b38cfba282299025d54c`. Tải bằng account head qua policy tệp, hash khớp metadata. Kiểm offline CMS: **2 chữ ký, cryptoVerified=true**; đây là kiểm toàn vẹn mật mã, không phải kết luận pháp lý/PKI trust.

PDFBox render độc lập cho cùng kết quả với ảnh của owner. Appearance chữ ký bước 1 có **1 image object**; bước 2 có **0 image object**, vẫn có chữ tên/thời gian. Ảnh không có trong PDF đã lưu; không phải PDF.js bỏ mất ảnh.

Đọc CA07 mẫu mặc định theo đúng hai email TEST và kiểm asset bằng HTTPS, không chuyển Bearer CA sang storage:

| Bước | Tài khoản CA TEST | Mẫu mặc định | Ảnh mẫu |
| --- | --- | --- | --- |
| Thư ký | `officer.e@dut.udn.vn` | 1 mẫu, `signature_type=draw` | HTTP **200**, PNG 580×200, có nét vẽ |
| Trưởng khoa | `staff.c@dut.udn.vn` | 1 mẫu, `signature_type=draw` | HTTP **404** |

Ảnh mẫu của head trỏ tới asset không tải được trên storage của CA. CA vẫn tạo chữ ký số nhưng phần appearance bước 2 thiếu ảnh. Payload CTSV gửi document/certificate/email/name/geometry; theo policy owner23/11 không gửi `user_signature_id` hoặc ảnh base64, dùng mẫu mặc định riêng của người ký (`CaDutClient.sign`, `docs/shared/ca-dut.md`). Gateway/worker dùng cùng cơ chế cho hai bước; không phát hiện CTSV tự bỏ ảnh trong PDF.

## Hướng xử lý

Cập nhật/tải lại đúng ảnh chữ ký trong mẫu mặc định của **staff.c** trên dịch vụ CA, rồi kiểm asset trả 200. Ảnh mẫu đã sửa dùng cho các lần ký sau; PDF 35 đã ký/lưu giữ nguyên. Lượt này chỉ chẩn đoán theo yêu cầu, không thay cấu hình dịch vụ ngoài hoặc tạo chữ ký mới.

Evidence local không token/password/signed URL/ảnh mẫu: `target/shcn-signature-appearance/inspection.json`, `dossier.json`; PDF tải thực và ảnh render `final-pdfbox.png` ở cùng thư mục. Chỉ giữ metadata/HTTP status ảnh mẫu, không lưu URL có chữ ký hoặc byte ảnh mẫu. Helper chẩn đoán trong `target/InspectFacultyAppearance.java` và `target/inspect-faculty-appearance.ps1`. Không thay code runtime hoặc migration.
