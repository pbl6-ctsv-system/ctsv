# Seed hoàn tất biên bản và báo cáo khoa HK2/2520 ngày 27/12/2026

## Kết quả trên DEV

Owner chốt **giả lập, không gọi CA DUT**. Đích đã xác minh là `localhost\DEV2022/ctsv_dev`, marker `ctsv-local-dev-v1`, đúng owner, nguồn `DEV-SIS-SYNC`. DB đã được owner migrate đến V141 trước lượt seed. Lượt này không chạy migration.

Đợt **10071 — SHCN đợt 2**, học kỳ **2520 — HK2 năm học 2025–2026**.

- **396/396 biên bản lớp `HOAN_TAT`**. Tạo mới 395, giữ nguyên biên bản **16** đã hoàn tất và hồ sơ/PDF ký thật của nó.
- **9/9 báo cáo khoa `HOAN_TAT_DA_GUI_CTSV`**, ID 11–19. Dùng đúng chín Thư ký giả lập đã được owner duyệt và các Trưởng khoa đang có.
- **791 kiến nghị gốc đã chuyển CTSV**: 790 kiến nghị mẫu mới, cộng một kiến nghị có sẵn. Nội dung mẫu ghi rõ mô phỏng; giữ nội dung kiến nghị cũ, cập nhật cờ gửi theo luồng báo cáo.
- Chuyên viên đọc được đủ chín khoa. Chín tài khoản Thư ký đọc đúng báo cáo của khoa mình, chéo khoa trả 404.

| Khoa | Biên bản hoàn tất | Báo cáo |
| --- | --- | --- |
| 101 — Cơ khí | 54/54 | Đã gửi CTSV |
| 102 — Công nghệ Thông tin | 39/39 | Đã gửi CTSV |
| 103 — Cơ khí Giao thông và Năng lượng | 43/43 | Đã gửi CTSV |
| 105 — Điện | 53/53 | Đã gửi CTSV |
| 106 — Điện tử và Trí tuệ nhân tạo | 49/49 | Đã gửi CTSV |
| 107 — Hóa, Môi trường và Khoa học sự sống | 56/56 | Đã gửi CTSV |
| 110 — Xây dựng | 65/65 | Đã gửi CTSV |
| 118 — Quản lý dự án và Công nghiệp | 25/25 | Đã gửi CTSV |
| 121 — Kiến trúc | 12/12 | Đã gửi CTSV |

## Giới hạn mô phỏng

Các dòng mới có nhãn **MÔ PHỎNG DEV**, marker `ctsv.shcn.full2520.v1`, chế độ `SIMULATED_NO_CA`. Trạng thái hoàn tất/gửi chỉ phục vụ kiểm thử nội dung, tiến độ, tiếp nhận và phân loại.

**Không tạo PDF đã ký, yêu cầu ký, biên nhận CA, chứng thư hoặc artifact `cryptographic_verified` giả.** Cột PDF của chín báo cáo mẫu hiện **PDF chưa sẵn sàng**. Biên bản 16 đã ký trước đó vẫn giữ PDF thật sẵn sàng. Không gọi CA DUT, không gửi email/thông báo ngoài hệ thống và không thay bằng chứng ký cũ.

Sĩ số lấy từ đúng bộ lọc sinh viên đang học theo kỳ của SHCN/ĐRL bằng `SemesterRosterSql`, gồm học vụ có học phần đăng ký, HT1, lớp nhận rèn luyện hợp lệ và khoa nhóm 199. Các lớp/GVCN/cán bộ/SV lấy từ DB hiện có, không nhập nguồn ngoài. Điểm danh của biên bản mẫu là giả lập có mặt đủ; số liệu biên bản cũ được giữ.

Có **65 lớp** không xác định được duy nhất một Lớp trưởng hợp lệ sau bộ lọc sinh viên của kỳ. Riêng snapshot mẫu dùng một sinh viên đang học đúng lớp làm đại diện và đánh dấu `lopTruongMoPhong=true`. Không sửa `phan_cong_lop`, không cấp quyền Lớp trưởng hoặc đổi SIS. Đây không phải xác nhận người đó thực tế được phân công làm Lớp trưởng.

## Công cụ và bảo toàn dữ liệu

Tại `ctsv/`:

```powershell
pwsh -NoProfile -File .\tools\dev\shcn\Seed-FullSemester2520.ps1 -Action plan
pwsh -NoProfile -File .\tools\dev\shcn\Seed-FullSemester2520.ps1 -Action status
```

`apply` đã chạy thành công. Chạy lại `-Action apply` đã xác minh **idempotent**, không thêm trùng hoặc ghi đè. Ledger DB `shcn_dev_full2520_v1` gắn fingerprint dữ liệu; nếu dữ liệu sau seed đã được người dùng thay đổi thì công cụ dừng để đối chiếu, không tự khôi phục.

Trước seed đã tạo và kiểm tra backup `COPY_ONLY`, nén và `CHECKSUM`, tại `target/shcn-full2520-20261227/ctsv_dev-before-full2520-202612270651205042464.bak`. Toàn bộ seed ở một giao dịch, có khóa ứng dụng, kiểm lại phạm vi/roster trước ghi và rollback khi sai. Không tắt trigger hoặc constraint. Kiến nghị được thêm khi biên bản còn nháp; cờ gửi được chuẩn bị khi báo cáo còn nháp, rồi mới chuyển trạng thái gửi.

Đối chiếu SHA-256 **39 nhóm bảo vệ không đổi**, gồm kỳ khác, cấu hình đợt/lịch/mẫu, tài khoản/mật khẩu/quyền, dữ liệu SIS, bảng hồ sơ ký/tài liệu/tệp và biên bản cũ. Chỉ thêm các dòng nghiệp vụ mô phỏng của đợt 10071, cập nhật cờ gửi kiến nghị hiện có theo báo cáo, cùng audit/ledger của công cụ.

## Hai chỉnh sửa hỗ trợ kiểm thực tế

1. File cấu hình `application-dev.properties` của launcher được tạo lại mỗi lần build/start. Công cụ Thư ký được sửa để lưu hai khóa riêng của Thư ký vào **`shcn.settings.json`** bền vững, giữ mọi cấu hình khác. Có backup, kiểm idempotency và giữ thu hồi. Nguồn giả lập chín người hiện đã bật, hiệu lực đến **27/03/2027 UTC** theo lần tạo đầu. Không thay role/mật khẩu hoặc dữ liệu cán bộ.
2. Snapshot lưu nội bộ có nhãn fixture. `BaoCaoKhoaSnapshot.resolved` được sửa để chỉ xuất đúng mười trường Summary của contract, giữ snapshot trong DB và mọi PDF đã ký bất biến. TDD đã tái hiện lỗi schema trước sửa và kiểm sau sửa, gồm luồng giữ digest hồ sơ cũ.

## Bằng chứng thực thi

| Kiểm tra | Kết quả |
| --- | --- |
| Bộ dựng dữ liệu `FullSemester2520.Tests.ps1` | **11 PASS**, dữ liệu trong bộ nhớ, không ghi DB/CA |
| Công cụ cấu hình `SecretaryDev.Tests.ps1` | **17 PASS**, bảo toàn JSON hiện có, idempotency, giữ thu hồi và đường dẫn |
| Backend báo cáo khoa `-Dtest=pbl6.ctsv.shcn.baocaokhoa.*Test` | **197 PASS**, 0 fail/error/skip; Unit/mock, contract, MockMvc |
| Seed SQL thật và lần chạy lại | PASS, 395 mới + 1 giữ nguyên, 9 báo cáo, idempotent, 39 nhóm không đổi |
| HTTPS thật qua `Test-FullSemester2520.ps1` | **32 kiểm tra PASS**, chín Thư ký đúng khoa, chéo khoa 404, Chuyên viên 9/9 và 791 kiến nghị, LT xem biên bản hoàn tất, biên bản/PDF 16 còn nguyên |
| Chrome thật desktop 1500×1050 | PASS, màn Chuyên viên 9/9 và Thư ký khoa 101 có báo cáo hoàn tất; chặn toàn bộ yêu cầu ghi SHCN/kết nối ngoài trong lượt browser |
| DEV launcher | build/start READY, không migration |

Bằng chứng nằm ở `target/shcn-full2520-20261227/{plan,apply,http-verification,browser}.json`, `specialist.png`, `secretary.png`, `target/full2520-idempotent.log` và `target/secretary-fixture-summary-{red,green}.log`. Các lỗi kiểm thử/config ban đầu đã được sửa rồi chạy lại; không coi ảnh đang tải là bằng chứng hoàn tất.

Không chạy bộ SQL integration phá fixture trên DB test riêng, không kiểm ký CA end-to-end vì owner đã loại bỏ phần đó. Lượt này xác minh dữ liệu mẫu và quyền đọc trên DEV hiện có.

## Mở dữ liệu

- Chuyên viên: `https://127.0.0.1:5173/shcn/kien-nghi?dotId=10071`.
- Thư ký Cơ khí `11317`: `https://127.0.0.1:5173/shcn/bao-cao-khoa?dotId=10071&maKhoa=101`.
- Tài khoản các khoa khác nằm trong `TAI_KHOAN_SHCN_DEV.md` ở thư mục workspace. Đăng nhập và chọn SHCN đợt 2, đúng khoa đã giao.
