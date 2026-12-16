# Cập nhật Báo cáo Khoa — 15/12/2026

Nguồn yêu cầu: `NGHIEP_VU/UPDATE_BAO_CAO_KHOA_BCK.md`, owner yêu cầu triển khai đầy đủ và chạy Phần 3 đến PASS. Quyết định mới thay cơ chế tick gửi kiến nghị trong BCK-01/03; giữ API PATCH cũ để tương thích, luồng ký một chiều và schema hiện có.

Phạm vi:

1. Trong transaction tạo báo cáo và hoàn tất ký bước 2, tự chọn toàn bộ GOC cùng đợt/khoa thuộc biên bản HOAN_TAT; giữ audit, không thay nội dung/quan hệ kiến nghị. GET kiến nghị giữ tương thích và hỗ trợ tên `kien-nghi-goc` trong yêu cầu mới.
2. Context mang thứ tự đợt cùng học kỳ. Snapshot mới, Detail cũ và PDF dùng số lần đã cấu hình, nếu trống lấy ordinal tối thiểu 1. Bổ sung vào read model, không ghi đè snapshot hay PDF đã ký. PDF không lặp năm học hoặc tiền tố KHOA.
3. Desktop: ngữ cảnh → trạng thái + badge tiến độ → tabs. Nội dung: Mục I → kiến nghị gốc để chép nhanh → Mục II → nút lưu/tạo PDF. Không có tick/lưu lựa chọn; dropdown/nút chép cùng hàng, đánh dấu đã chép và giữ vị trí cuộn. PDF giữ viewer/ACK/polling/đối soát/guard và nút cập nhật nhỏ ở header.

Kiểm chứng: RED/GREEN các ca tự chọn khi create/worker bước 2, rollback, số lần cấu hình/fallback/cũ/tối thiểu, digest đúng PDF và giữ bước ký tiếp của hồ sơ cũ; PDF text chuẩn. FE SSR/API/session + browser desktop synthetic cho bố cục/chép/scroll/guard. Gate cuối: `mvn.cmd ... -Dtest=BaoCaoKhoa*Test test`, toàn `npm.cmd test`, `npm.cmd run build`. Không dùng mock để kết luận SQL/CA/DEV thật. Không migration, provisioning, commit/push hoặc thay dữ liệu DEV trong task này. Nhắc build/restart backend để áp dụng lên DEV theo Phần 3.

## Kết quả

Backend dùng Maven cache 3.9.16 / Java 21.0.8, từ `ctsv`: `mvn.cmd -o -Dmaven.repo.local=<existing .m2/repository> -Dtest=BaoCaoKhoa*Test test` **164/164 PASS, 0 fail/error/skip**. Test dùng service/transaction manager, JDBC/JPA doubles, MockMvc, PDFBox/CMS thật và CA loopback; chưa chạy SQL/CA/storage DEV thật cho cập nhật này. RED trước sửa: 74 ca, 11 fail; log `target/bck-update-backend-red.log`. Gate xanh `target/bck-update-backend.log`, XML mới trong `target/surefire-reports`.

Frontend từ `ctsv/frontend`, Node 22.14.0: `npm.cmd test` với `NODE_OPTIONS=--experimental-strip-types` và `npm.cmd run build`. Cờ type stripping chỉ áp dụng cho process kiểm thử vì Node hiện có chưa tự đọc các `.ts` được import trực tiếp. Lượt đầu không có cờ: 543 pass/26 file lỗi `ERR_UNKNOWN_FILE_EXTENSION`, lưu tại `target/bck-update-frontend-node22-errors.log`; không bỏ test/sửa expected/nâng dependency để né lỗi. Bộ riêng báo cáo Khoa có **25 ca**, gồm guard/quyền và ký hai bước cũ. RED trước đổi UI 20 pass/5 fail.

Browser Chrome CDP desktop 1280×900 và 1100×900 với React/PDF.js thật, API synthetic trong bộ nhớ: đúng thứ tự Mục I → kiến nghị → Mục II → hành động; 8 cột tổng hợp/4 cột kiến nghị, không checkbox, một ghi chú, rows 4/3/3/3/3/4, input ≤900px; có báo cáo chỉ còn badge tiến độ. Chép SV/GVCN đúng mặc định, badge, nguồn tên lớp và đọc lại sau lưu, không gửi PATCH. Đã phát hiện banner thành công đầu trang gây dịch bố cục; bỏ banner lặp khi chép, giữ feedback ở dòng và dành chỗ cho badge. Kiểm lại vị trí dòng chỉ lệch dưới 1px, không nhảy về đầu trang.

PDF dùng nút cập nhật ở header, không tràn ngang; layout một cột ở 1100px. ACK bắt buộc, mất polling không phát lại POST bước 2, báo cáo hoàn tất không còn thao tác ký/cập nhật. Harness ban đầu chạy trước cổng Chrome sẵn sàng rồi dừng vì regex đếm dấu `*`; đã sửa harness và tiếp tục trên context đang giữ để phân biệt lỗi công cụ với lỗi UI. Bằng chứng `target/bck-update-browser-report.json`, `target/bck-update-copy-checkpoint.json`, ảnh `target/bck-update-editor.png`, `target/bck-update-pdf.png`, `target/bck-update-pdf-1100.png`. Đây không phải kiểm DEV/SQL/CA thật hay nghiệm thu owner.

Lượt gate cuối sau sửa scroll/CSS: **755/755 test frontend PASS, 0 fail/cancel/skip**, log `target/bck-update-frontend-all.log`; **TypeScript + Vite build PASS**, log `target/bck-update-build.log` (cảnh báo chunk >500kB hiện có, không lỗi build). Hai ảnh PDF cuối dùng viewport capture sau resize ổn định: 40.278/47.678 dark pixels ở 1280/1100px, không tràn trang; dữ liệu tại `target/bck-update-pdf-render-verification.json`, đã mở ảnh để review. Không dùng ảnh full-page làm canvas render lại giữa lúc chụp làm bằng chứng PDF hoàn chỉnh. Đã dừng Vite/Chrome của harness và xóa entry frontend tạm. `git diff --check` PASS. Không thêm/sửa Flyway migration; server DEV vẫn là JAR trước cập nhật này. Build và restart backend trước khi thử chức năng mới trên DEV.
