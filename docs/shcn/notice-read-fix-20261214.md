# Sửa lỗi tab Thông báo & Trình ký của chuyên viên — 14/12/2026

Đã sửa và cập nhật ứng dụng DEV. Chuyên viên mở thông báo của đợt đã phát hành, xem PDF gốc/đã ký bình thường. Không sửa dữ liệu, quyền, schema, hợp đồng API hoặc gửi lại lệnh ký.

## Nguyên nhân và thay đổi

Tái hiện bằng `dev.chuyenvien` trên `https://127.0.0.1:5173/shcn/dot-sinh-hoat?dotId=68`: GET chi tiết đợt 200, nhưng GET `.../68/thong-bao` trả **500 INTERNAL_ERROR**. Frontend vì vậy không có danh sách/hồ sơ để hiển thị và rơi vào StateView lỗi như ảnh owner.

`ThongBaoDotService.list` đọc snapshot lịch để đối chiếu hash. Truy vấn trong [JdbcThongBaoDotReference.java](../../src/main/java/pbl6/ctsv/shcn/thongbaodot/reference/JdbcThongBaoDotReference.java) JOIN `dbo.don_vi f` bằng `f.dang_hoat_dong=1`. SQL Server DEV thực không có cột này trên don_vi; cột hiện diện nguồn là **dang_hien_dien_nguon**. SELECT nguyên bản tái hiện `Invalid column name 'dang_hoat_dong'` ngay trước sửa.

Đổi đúng predicate thành `f.dang_hien_dien_nguon=1`. Giữ nguyên mã Khoa, nguồn SIS, điều kiện lớp, GVCN, thứ tự và dữ liệu snapshot. Không nới quyền hoặc bỏ kiểm tra trạng thái. SELECT sau sửa trả đủ **3 lớp**.

## Kiểm chứng thực hiện

- Cwd `ctsv`, Java 21, Maven offline 3.9.16: `test -Dtest=ThongBaoDotServiceTest,ThongBaoDotControllerTest,PhoPhongSigningServiceTest`: **44 ca, 0 failure/error/skip**. Thêm ca `CV08_READ_13`: đợt DA_PHAT_HANH/mẫu DA_KHOA vẫn đọc được thông báo DA_DUYET_KY, PDF được đọc ngoài SQL TX và không chuẩn bị/gửi ký. Đây là unit/MockMvc, không SQL fixture.
- Launcher `dev.ps1 stop`, `dev.ps1 build`, cấu hình SHCN hiện có qua `target/shcn-cv08-start.ps1` gọi `dev.ps1 start`: **READY** FE5173/BE8443, chỉ validate schema/Flyway; không migrate/reset/seed.
- SQL/HTTPS thật trên **DEV2022/ctsv_dev**, owner/marker/compat160/collation/source đã kiểm. GET thông báo và hồ sơ ký đều **200**. Đợt 68 vẫn DA_PHAT_HANH, version `AAAAAAABf1k=`; thông báo 42 vẫn DA_DUYET_KY, version `AAAAAAABfxQ=`.
- Metadata trước/sau khớp: phiên bản văn bản 42, file gốc **25**, file đã ký **26**, request **33 completed**, hash lịch `13301df39ab94eeb0ccde312695280fdbf5119b2f7c5bc6d984283e0855112bd`, artifact giữ `verified/cryptographic_verified`. Không gọi lại CA hoặc sửa PDF.
- Chrome **158.0.8127.108**, desktop **1280×800**, HTTPS/API/storage thật, không intercept: **3 nhóm PASS**. CV mở tab, render đủ trang PDF đã ký; chuyển gốc → đã ký; SV GET thông báo vẫn **403**. Cả hai file GET **200**, viewer kiểm hash của bytes tải được theo metadata. Không page error, **0 request ghi SHCN**.
- `git diff --check` và `node --check frontend/e2e/shcn-notice-read-real.mjs` PASS. Không sửa mã giao diện nên không chạy lại frontend build hoặc suite ngoài phạm vi.

Evidence:

- `target/shcn-notice-read-before.json`: HTTP/SQL lỗi trước sửa và metadata cần bảo toàn.
- `target/shcn-notice-read-sql-fixed.json`: SELECT sau sửa trả 3 lớp.
- `target/shcn-notice-read-after.json`: HTTP đã phục hồi và metadata không đổi.
- `target/shcn-notice-read-tests.log`: 44 ca.
- `target/shcn-notice-read-browser/report.json`, `01-specialist-signed-notice.png`: Chrome thật, 3 nhóm kiểm và status từng request.

Browser harness [shcn-notice-read-real.mjs](../../frontend/e2e/shcn-notice-read-real.mjs), wrapper local `target/shcn-notice-read-browser.ps1`. Mỗi account đăng nhập một lần, credential/token chỉ trong RAM, không lưu browser storage state. Nếu lỗi, giữ context tại CDP 9334 đến khi điều tra xong và tạo finish.flag trong thư mục evidence.

Owner bấm **Thử lại** ở tab hiện tại để đọc lại hồ sơ. Các file và trạng thái đã phát hành giữ nguyên; không cần upload/trình/ký lại.
