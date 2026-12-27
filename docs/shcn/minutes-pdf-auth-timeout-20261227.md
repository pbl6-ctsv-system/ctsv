# Sửa timeout khi tạo PDF biên bản lớp ngày 27/12/2026

## Hiện tượng và nguyên nhân

Tài khoản DEV `118200144`, Trần Huy Hùng, Lớp trưởng lớp `23RenLuyen_KX`, gặp thông báo `signal timed out` khi thao tác biên bản. Biên bản hiện có là **16**, lịch họp **10861**, đợt **10071**, học kỳ **2520**. Nội dung đã được lưu ở trạng thái `DANG_SOAN`.

Log DEV lúc **11:19:12** và **11:20:23**, giờ Việt Nam, ghi nhận `SocketTimeoutException: Read timed out` trên truy vấn khóa `dbo.TaiKhoan WITH(UPDLOCK,HOLDLOCK)`. Stack đi từ `BienBanSigningService.preview` qua `FoundationSecurity.identify` tới `AuthService.state`.

Sau khi ghi hồ sơ PDF và audit, SHCN gọi lại `load(...)` để dựng response. Hàm này xác thực lại danh tính qua Auth. Auth chạy `REQUIRES_NEW`, trong khi giao dịch SHCN bên ngoài đang giữ khóa chưa commit. Lần xác thực lặp chờ khóa của giao dịch đang bị tạm dừng, dẫn đến timeout và rollback. Yêu cầu đọc lại hồ sơ trên giao diện có giới hạn 20 giây nên có thể hiện nguyên văn lỗi của `AbortSignal.timeout`.

Đọc lại trang thông thường vẫn trả HTTP 200 nhanh. Đây không phải bằng chứng tài khoản thiếu quyền Lớp trưởng.

## Thay đổi

- `BienBanSigningService` nạp lại trạng thái, rowversion và tài liệu trong giao dịch đã được xác thực, bằng `reloadSaved(...)`, sau khi ghi PDF, tiếp nhận ký hoặc đối soát. Phần nạp kết quả không gọi lặp Auth.
- Giữ kiểm tra danh tính, quyền, phạm vi, rowversion và hash trước khi ghi. Các lệnh hai giai đoạn vẫn kiểm lại quyền sau khi render hoặc đọc file ngoài giao dịch.
- Giao diện chuyển `TimeoutError` thành thông báo tiếng Việt và yêu cầu đọc lại trạng thái trước khi tiếp tục. Không tự gửi lại thao tác ghi hoặc ký.
- Không đổi contract API, Auth/Foundation, schema, permission hoặc mật khẩu.

## Kiểm chứng

Tại `G:\26-27\PBL6-CTSV\ctsv`, JDK 21 và Maven 3.9.16.

| Phạm vi | Thực thi | Kết quả |
| --- | --- | --- |
| TDD backend | Hai ca hồi quy chặn xác thực lặp sau ghi PDF/yêu cầu ký | Trước sửa, 2 lỗi trong 30 ca service. Sau sửa, cả 30 đạt |
| Backend biên bản | `mvn -o -B "-Dtest=pbl6.ctsv.shcn.bienbanlop.*Test" test` | 192 ca đạt, 0 lỗi, 0 bỏ qua. Unit/mock và MockMvc |
| Frontend SHCN | `node --test tests/shcn*.test.mjs` tại `frontend` | 355 ca đạt, 0 lỗi, 0 bỏ qua |
| Frontend build | `npm run build` tại `frontend` | TypeScript và Vite thành công |
| DEV launcher | `.\dev.ps1 stop`, `build`, `start` | READY trên DB `ctsv_dev`, schema V134. Không migration |
| HTTPS thật | Một POST `/api/shcn/bien-ban-lop/16/xem-truoc-pdf` từ nội dung đã lưu, dùng version đọc mới | HTTP 200 trong **4.782 ms**, file **46** sẵn sàng |
| SQL/HTTPS thật | Đọc lại hồ sơ và đối chiếu SHA-256 nội dung, điểm danh, snapshot, người phụ trách và kiến nghị trước/sau | GET 200 trong **142 ms**. Dữ liệu người dùng không đổi. Vẫn `DANG_SOAN`, không có yêu cầu ký |
| Chrome thật | Tài khoản trên, desktop 1500×1050, mở biên bản rồi tab **Xem PDF & Ký số** | PDF hiển thị đúng lớp, không banner timeout. GET hồ sơ 200 trong **192 ms**. Chặn toàn bộ yêu cầu ghi SHCN trong lượt browser |

Đã fetch `origin/main` trước khi cập nhật DEV. Main có thêm V135–V140 của Học bổng. Bản vá này giữ baseline DEV V134 theo phạm vi không migration, không tích hợp các thay đổi module khác.

## Bằng chứng và giới hạn

- Log TDD và bộ kiểm thử nằm trong `target/shcn-minutes-auth-{red,green}.log`, `target/shcn-minutes-auth-ui-{all,build}.log`.
- Kết quả HTTPS/SQL nằm trong `target/shcn-minutes-16-verified.json`.
- Browser/network nằm trong `target/shcn-minutes-16-browser-after.json`, ảnh `target/shcn-minutes-16-after.png`.
- Trích log lỗi trước sửa nằm trong `target/shcn-minutes-16-timeout-excerpt.log`.
- Không chạy ký số thật, gọi CA, phát hành đợt hoặc sửa nội dung người dùng. Luồng ký và đối soát của thay đổi này được kiểm bằng unit/mock, chưa được xác minh end-to-end với CA trong lượt này.
- Không chạy bộ SQL integration trên DB test riêng. Phần SQL/HTTPS thật chỉ kiểm biên bản DEV hiện có nêu trên, không reset hoặc seed fixture.
