# P12 DEV evidence và kiểm đọc lại

Đích cố định: SQL Server DEV2022/localhost:56826, `ctsv_dev`, React5173/Spring8443. Chỉ dùng bộ `version9/round20051` có markerSYNTHETIC; bộ này đã công bố nên kiểm lại bằng GET, không reset/xóa để tạo lại201.

- `capture.ps1 before|after`: ghi count/SHA256 toàn9bảng source/PDF/ký; `after` phải khớp trước. Không ghi DB.
- `P12PortalAccount.java`: fixture CLI riêng, từ chối đích khác/identity khác/password khác; chỉ tạo accountCTSV_USER cho canonical sinh viênDEMO2511001 đã có. Hash mật khẩu qua AuthCredentials thật. `P12_DEMO_PASSWORD` và `P00_SQL_PORT` chỉ trong môi trường tiến trình; không in/lưu mật khẩu hoặc JWT.
- `browser.cjs`: Playwright Chrome thật, context riêng từng tài khoản, đăng nhập một lần và tái dùng trong RAM, không storage-state/HAR/trace chứa token. Chỉ ghi method/path/status, assertion result và screenshot vào `target/p12-dev/browser/manifest.json`. Giữ context khi lỗi để điều tra. `readSmoke(session)` kiểm lại CV/SV/hai ownership/Admin sau restart, chỉ GET và login/refresh thông thường.

Lượt E2E26/11 thực thi qua Node REPL: `require('./tools/p12-dev/browser.cjs').start()`; dùng `session.account`, `session.check`, các locator đã đối chiếu DOM và `session.shot` theo manifest. Flow ghi đã chạy: menu→học kỳ/đợt→PDF35trang/chuyển trang2/đổi file/tải→danh sách/lịch sử→confirm→SQL no-op fence trên đúng fixture→HTTP412→đọc lại/giữ note→confirmHTTP201→PortalProcessed→SVxem/refresh→SVkhác[]/Admindenied→mobile. Không mock API nghiệp vụ, không gọi ký CA lại.

Các kiểm SQL/HTTP có fault nằm trong `PublicationHttpIT` trên `ctsv_publication_test_20261126` có guard/marker, không dùng DEV. CA/private storage trong harness đó là STUB rõ ràng, CMS synthetic kiểm thật. Evidence DEV dùng PDF P11 đã ký thật và Cloudinary thật; không lấy prototype làm runtime PASS.

Đọc manifest giữ cả lỗi locator/HMR đã sửa và ca đã chạy lại; không coi screenshot riêng là assertion. Bằng chứng cuối/counts/giới hạn/G8 tại [Detailed Plan P12](../../../nghiepvu/09-trien-khai/p12-implementation-plan.md). Không commit/push/merge từ các script này.

`start({outDirectory:'target/p12-dev/final-readback'})` dùng thư mục evidence riêng khi kiểm đọc lại để giữ nguyên manifest chính. Sau kiểm contract nullable số/ngày, lượt cuối chỉ đọc CV/2SV/Admin và preflight v10, không công bố lại hoặc tạo fixture DEV mới.
