# Chỉnh giao diện Tổng hợp phân công GVCN của Chuyên viên — 25/12/2026

Nguồn yêu cầu: ảnh và chỉ dẫn owner về cột Lớp bị bẻ dòng, cột Ghi chú quá rộng, PDF phải chuyển từng trang và rà soát bố cục cho rõ ràng. Chỉ kiểm desktop, dùng bản #75 / kỳ 2520 và PDF 19 trang đã có; không tạo dữ liệu thử hoặc PDF mới.

## Kết quả giao diện

- Cột **Lớp 180 px**: mã lớp ở dòng trên, tên lớp ở dòng dưới, mỗi phần một dòng, không bị bẻ giữa mã. Các ô căn trên cùng; dòng tên có màu phụ để phân biệt với mã.
- Cột **Ghi chú 200 px**. Ghi chú dài trên 120 ký tự thu gọn thành **Xem ghi chú**, mở bằng chuột hoặc bàn phím để xem nguyên nội dung. Ghi chú ngắn vẫn hiển thị, không có ghi chú hiển thị dấu gạch. Không sửa dữ liệu ghi chú trong DB.
- Danh sách khoa bên trái gọn hơn (220 px); bỏ lặp câu mô tả phạm vi ở từng khoa, giữ số lớp. Tìm khoa nhận cả tên và mã, có thông báo không tìm thấy. Bảng có dòng ngữ cảnh cho khoa đang chọn và tổng số kết quả.
- Bổ sung **482 / 482 lớp đã phân công** cạnh tiến độ **9 / 9 khoa**. Rút gọn đoạn hướng dẫn về liên kết nguồn; đổi tên thao tác thành **Chỉnh sửa học kỳ, ghi chú** để đúng nội dung hộp thoại.
- Sửa biểu tượng tìm kiếm trong bộ icon SHCN: trước đó tên `search` chưa có nên rơi về biểu tượng thông tin.

Tại desktop 1440 px, đo trên cùng các hàng thực:

| Chỉ số | Trước | Sau |
|---|---:|---:|
| Cột Lớp | 97 px | 180 px |
| Cột Ghi chú | 502 px | 200 px |
| Số dòng của mã lớp | 2 | 1 |
| Số dòng tên dài `20TCLC_NHAT2` | 2 | 1 |
| Chiều cao hàng mẫu | 104–126 px | 74–75 px |

Bảng giữ vùng cuộn ngang riêng khi chiều rộng không đủ, thay vì bẻ mã hoặc gây tràn toàn trang. Không thay đổi phân trang, bộ lọc lớp, thứ tự dữ liệu hoặc API.

## Xem PDF

Ảnh owner là **một PDF 19 trang**. Màn hình trước dùng mặc định xem một trang của `PdfViewer`, chưa bật chế độ `continuous` đã có trong Shared. Đã bật riêng chế độ cuộn liên tục cho Chuyên viên ở PDF nháp/đã trình và các hồ sơ chỉ đọc sau ký: các trang xếp theo thứ tự để cuộn xuống, có tổng số trang, giữ phóng to/xoay/tải xuống.

Không sửa renderer Shared hoặc đổi mặc định toàn hệ thống. Nhánh xem hồ sơ sau ký nhận tùy chọn `continuousReadOnly`; khi có quyền/chế độ đặt chữ ký của BGH, vẫn dùng từng trang và giữ nguyên chọn vùng ký. Bản đã ký và bản gốc vẫn là hai lựa chọn để đối chiếu, mỗi lần xem một tệp.

Renderer hiện có vẽ các trang **tuần tự, một tác vụ render tại một thời điểm**; không phải cơ chế chỉ render các trang gần vùng nhìn. Với tài liệu 19 trang đang có, Chrome đã hiển thị đủ 19 canvas và cuộn tới trang cuối. Không fetch hay tạo PDF mới cho từng trang.

## Phạm vi source

- `ConsolidatedClassBrowser.tsx`, `ConsolidatedAssignments.module.css`: bố cục cột, nội dung ô Lớp, ghi chú mở rộng, lọc khoa và dòng tổng kết.
- `ConsolidatedDetailPanel.tsx`: tiến độ lớp, nhãn thao tác, hướng dẫn nguồn và bật PDF liên tục cho Chuyên viên.
- `BghSigningPanel.tsx`: tùy chọn chỉ đọc để Chuyên viên xem PDF gốc/đã ký liên tục; không thay quyền/chọn vùng/lệnh ký.
- `ui/icons.ts`: thêm icon tìm kiếm trong module SHCN.
- Các ca kiểm thử SHCN tương ứng; không sửa API, backend, schema hoặc dữ liệu.

## Kiểm chứng

- Trước sửa: Chrome đo được mã/tên bẻ 2 dòng, ghi chú chiếm 502 px, viewer chỉ có một canvas và bộ điều hướng trang.
- Thêm 3 ca kiểm tra ô lớp/ghi chú/tổng số lớp và 1 ca cho PDF chỉ đọc sau ký so với chế độ đặt chữ ký; đã tái hiện RED trước sửa rồi PASS sau sửa. Assertion tên nút cũ được cập nhật vì nhãn mới phải khớp cả hai trường của hộp thoại, không bỏ kiểm quyền/thao tác.
- **353 test SHCN + Shared PDF PASS**, 0 fail/skip; TypeScript/Vite production build PASS, chỉ cảnh báo chunk có sẵn. Không chạy lại backend test vì không sửa backend.
- **Chrome thật, API thật, không mock**, Chuyên viên `11088`, bản #75, desktop **1280/1440/1920 px**: mã và tên ở một dòng, cột ghi chú hẹp, căn trên, không tràn chiều ngang toàn trang; mở/đóng ghi chú giữ nguyên nội dung; tìm khoa theo mã hoạt động.
- Viewer: đủ **19 trang**, không còn ô chuyển từng trang; cuộn tới trang cuối, phóng to và tải PDF PASS. Đã xem ảnh sau sửa. Nhánh PDF hồ sơ sau ký và giữ chọn vùng ký được kiểm SSR/props với PDF renderer mock, chưa chạy ký CA hoặc tạo hồ sơ đã ký thật trong lượt này.
- **15 nhóm dữ liệu không đổi** trước/sau: nguồn SIS, quyền, Flyway history và các bảng phân công/tổng hợp. Browser không gửi POST/PUT/PATCH/DELETE vào SHCN; không tạo lại PDF, không trình Phó phòng hoặc ký BGH.
- Frontend DEV đang chạy đã nhận thay đổi; backend giữ nguyên. Không migration hoặc commit/push. Chưa có kiểm nghiệm độc lập bởi người khác.

Lệnh (cwd `ctsv/frontend`):

```powershell
node --experimental-strip-types --test tests/shcn-*.test.mjs tests/shared-pdf.test.mjs
npm.cmd run build
```

Evidence local tại `target/shcn-consolidated-ui-20261225/`: `frontend-tests-final.log`, `frontend-build-final.log`, `protected-before.json`, `protected-after.json`, `browser-before/report.json`, `browser-after/report.json`, ảnh `classes-1440.png`, `pdf-first.png`, `pdf-last.png`. Script kiểm Chrome lấy thông tin đăng nhập DEV từ DPAPI vào bộ nhớ, không lưu mật khẩu/token trong báo cáo, ảnh hoặc command line.
