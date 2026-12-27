# Sửa phạm vi lớp theo học kỳ của phân công tổng hợp — 25/12/2026

> Cập nhật 26/12/2026. [Quy tắc chọn sinh viên và lớp theo học kỳ](semester-roster-20261226.md) thay thế nguồn xác định lớp bên dưới. Các số liệu cũ dùng để đối chiếu lịch sử.

Owner yêu cầu: lọc lớp theo học kỳ Chuyên viên chọn trên giao diện, không lấy toàn bộ danh mục lớp trong DB. Đã triển khai source và cập nhật DEV qua launcher, không migration hoặc chỉnh dữ liệu nghiệp vụ.

## Hành vi sau sửa

- Bản tổng hợp dùng `nam_hoc` và `ma_hoc_ky` đã lưu để xác định phạm vi. Với bản **#75 / năm 2025–2026 / kỳ 2520**, đầu ra hiện là **482/482 lớp, 0 thiếu, 9/9 khoa, duDieuKienTrinh=true, canSubmit=true**. Giao diện đã hết cảnh báo thiếu 131 lớp và có nút **Tạo & Xem trước PDF** khả dụng.
- Nguồn phạm vi là các lớp có dòng trong `dbo.phan_cong_co_van_lop` gắn `dbo.hoc_ky` đúng nguồn/năm/kỳ; không suy phạm vi từ các dòng SHCN đã được điền GVCN. Dòng nguồn chưa có GVCN vẫn làm lớp đó thuộc phạm vi phải phân công.
- Nếu không gắn học kỳ, giữ khả năng lập theo năm: lấy hợp các lớp của các kỳ thuộc năm học đã chọn. Không quay lại toàn bộ `lop_sinh_hoat` hiện hành. Nguồn kỳ rỗng có 0 lớp và không đủ điều kiện trình.
- Dùng cùng phạm vi cho tiến độ tiếp nhận, chi tiết bản tổng hợp, khoa cần gom, dữ liệu PDF/kiểm trình trong cả hai pha và danh sách lớp phân trang SQL. Các dòng khoa thuộc kỳ khác không xuất hiện trong bảng lớp hoặc PDF của kỳ được chọn.
- Đổi học kỳ của nháp rồi lưu sẽ đồng bộ lại các khoa liên quan trong transaction hiện có. Các quyền, CAS, trạng thái, kiểm nguồn mới hơn và quy trình PDF/Phó phòng/BGH vẫn giữ.
- Frontend truyền kỳ của bản đang xem khi đọc tiến độ; hộp tạo bản tổng hợp tải lại tiến độ khi đổi học kỳ. Dữ liệu trong biểu mẫu chưa lưu chưa thay đổi kỳ của bản đã lưu.

Phạm vi này thực hiện định nghĩa nguồn kỳ mà owner đã chốt trong đợt nhập dữ liệu 2520. Không coi bảng phân công SIS là bằng chứng tự động cho mọi lớp hoạt động lịch sử ngoài các dòng nguồn; việc mở rộng phạm vi hoặc tiếp nhận dữ liệu hệ thống cũ thay cho hiệu lực BGH là nghiệp vụ riêng.

## Thay đổi chính

- `PhanCongTongHopReferencePort` / `JdbcPhanCongTongHopReference`: thay đọc tất cả lớp bằng `lopTheoHocKy(year, semester)`, dùng EXISTS để một lớp có nhiều dòng nguồn không nhân đôi; kiểm mã kỳ thuộc năm, lỗi ánh xạ lớp và mã lớp trùng.
- `PhanCongTongHopService`: truyền năm/kỳ qua các nhánh tạo/lưu/đồng bộ/đọc/PDF/kiểm trình; lọc cả dòng phân công theo cặp lớp–khoa trong phạm vi.
- `GET /api/shcn/phan-cong-tong-hop/tinh-hinh-khoa`: thêm query **`maHocKy` tùy chọn**, kiểm thuộc `namHoc`. Giữ URL, permission và response DTO; OpenAPI/catalog cập nhật **1.2.2**.
- `consolidated-assignments.ts`, model read-back, `CreateConsolidatedDialog`, `ConsolidatedClassBrowser`: truyền query đúng kỳ và mô tả phạm vi đúng ngữ cảnh.
- Fixture của SQL/HTTP IT được bổ sung các dòng phạm vi kỳ độc lập với GVCN SHCN. Không chạy fixture trên DEV.

## Kiểm chứng đã chạy

- RED trước sửa: 2 ca frontend thất bại vì bỏ mất `maHocKy`; 2 ca backend thất bại vì API từ chối query kỳ và PDF còn mang dòng ngoài phạm vi.
- **139 backend test của phân công tổng hợp PASS**, 0 fail/error/skip. Có các ca truyền đúng năm/kỳ, nguồn kỳ rỗng, lớp thiếu phân công vẫn bị chặn, PDF loại dòng khác kỳ, đổi kỳ đồng bộ lại khoa, query-binding, sai năm/kỳ, ánh xạ lỗi và mã lớp trùng.
- **334 frontend SHCN test PASS**; TypeScript/Vite build PASS, chỉ các cảnh báo chunk có sẵn.
- SQL Server/HTTPS thật đối chiếu độc lập:

| Năm học | Kỳ | Lớp trong phạm vi | Có phân công | Đủ điều kiện |
|---|---|---:|---:|---|
| 2025–2026 | 2520 | 482 | 482 | Có |
| 2025–2026 | 2510 | 402 | 401 | Chưa |
| 2025–2026 | Không gắn kỳ | 483 | 482 | Chưa |
| 2026–2027 | 2620 | 0 | 0 | Chưa |

- Bản #75: `cacLopThieu=[]`, không có nguồn khoa cũ, phân trang lớp `totalElements=482`, trang đầu 25 dòng, tìm `1022601` trả 0. Query kỳ khác năm hoặc lặp kỳ trả 400; sinh viên 403, không đăng nhập 401.
- **Chrome desktop thật PASS**, không mock API: đăng nhập Chuyên viên `11088`, mở #75, kiểm không còn cảnh báo cũ, nút xem trước PDF khả dụng; tab lớp có tổng 482 và không tìm thấy lớp khóa 2026 ngoài phạm vi. Đã xem ảnh chụp màn hình.
- **15 nhóm dữ liệu trước/sau không đổi**: 5 bảng nguồn, 5 bảng quyền, Flyway history và 4 bảng phân công/tổng hợp. Không request ghi SHCN trong HTTP/browser smoke.

## Lệnh và bằng chứng

Cwd `G:\26-27\PBL6-CTSV\ctsv`:

```powershell
pwsh -NoProfile -File .\target\shcn-semester-scope-20261225\Run-Backend.ps1 -Tests 'pbl6.ctsv.shcn.phancongtonghop.**.*Test' -Log backend-consolidated.log
# Cwd frontend:
node --experimental-strip-types --test --test-reporter=dot tests/shcn-*.test.mjs
npm.cmd run build
# Cwd ctsv, chỉ đọc DEV:
pwsh -NoProfile -File .\target\shcn-semester-scope-20261225\Verify-Dev.ps1 -Phase http
pwsh -NoProfile -File .\target\shcn-semester-scope-20261225\Browser-Dev.ps1
```

Evidence `target/shcn-semester-scope-20261225/`: `backend-red.log`, `backend-focused.log`, `backend-consolidated.log`, `http-verification.json`, `protected-before.json`, `protected-after.json`, `browser/report.json`, `browser/draft-75-complete.png`. JUnit XML tại `target/surefire-reports/TEST-pbl6.ctsv.shcn.phancongtonghop*.xml`.

Build và restart DEV bằng launcher (`dev.ps1 stop/build/start`), không migrate, không ghi lại phân công, không tạo PDF, không trình Phó phòng hoặc ký BGH trong lượt xác minh. Browser dùng `playwright-core` hiện có; không cài thêm dependency. Chưa chạy SQL IT có fixture trên DB riêng hoặc kiểm độc lập bởi thành viên khác; các kiểm SQL/HTTPS ở trên là đọc dữ liệu DEV thật, không phải fixture/mock. Không commit/push.
