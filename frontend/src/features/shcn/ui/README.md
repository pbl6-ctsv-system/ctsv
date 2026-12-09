# SHCN DUT UI Kit

SHCN-TK-02 chuyển thể primitive, icon và token từ `NGHIEP_VU/ui-prototype/src/shared`, theo B.2/R10 trong `TASKS_SHCN_PHA1.md`. Không thêm dependency hoặc thay AppShell, Navbar, AuthClient, `package.json`, `tsconfig.json` và style dùng chung.

Import từ `../ui` trong component SHCN. Root trang dùng `<div className="shcn-dut page-stack">`; selector/token trong `shcn-dut.css` đều nằm dưới `.shcn-dut`. Các portal ra ngoài root cũng cần wrapper `.shcn-dut`. Tên keyframe có prefix `shcn-dut-`.

- `Button`: primary/secondary/ghost/danger, sm/md, icon và loading khóa thao tác lặp.
- `Badge`, `Banner`, `StateView`: trạng thái theo tone và feedback có ARIA. Badge phân công Khoa dùng neutral/success/history cho NHAP/DA_GUI_CHUYEN_VIEN/DA_THAY_THE.
- `Modal`: native dialog, header/body/footer, md/lg, focus-trap, trả focus và Escape. `busy` chặn đóng trong lúc xử lý yêu cầu.
- `Input`, `Select`, `Textarea`, `Field`, `CheckboxRow`, `ReasonField`, `FilterBar`: label/hint/error liên kết; không tự đặt thêm quy tắc nghiệp vụ. `ReasonField` mặc định tùy chọn, tối đa 4000 ký tự; `required` chỉ dùng khi contract yêu cầu.
- `Table`, `Card`, `Tabs`, `Pager`: vùng bảng cuộn ngang, cột số, tab keyboard và phân trang điều khiển từ caller. Pager không tự gọi API.

Trang phân công sử dụng API thật qua AuthClient. Danh sách năm học lấy từ `/nam-hoc`; payload create/save không có ngày hiệu lực hay phiên bản dự kiến. Ngày gửi hiển thị từ `ngayGuiChuyenVien` chỉ đọc (DTO TK-01 đã bổ sung theo xác nhận owner), không suy từ ngày hiệu lực. Khi lỗi thiếu lớp, frontend đọc detail để lấy `lopChuaPhanCong` vì AuthClient chung không chuyển tiếp các extension tùy ý của ProblemDetail.

Kiểm TK-02 từ cwd `ctsv/frontend`: `node --test tests/shcn.test.mjs tests/shcn-faculty-access.test.mjs tests/shcn-assignment-ui.test.mjs` và `npm.cmd run build`. Unit/SSR dùng transport giả và render tĩnh, không chứng minh HTTP/SQL hoặc tương tác browser thật. Theo task, không chạy Playwright riêng; E2E và ảnh desktop/mobile gộp ở mốc SHCN-BGH-02.

Kết quả lượt triển khai: Node 22.14.0 chạy 21 ca PASS, 0 fail/error/skip; TypeScript/Vite build PASS (còn cảnh báo chunk ứng dụng lớn hơn 500 kB). Log tại `ctsv/target/shcn-tk02-node.log`, `ctsv/target/shcn-tk02-build.log`. Backend chỉ thêm field ngày gửi đã được owner đồng ý: `mvn.cmd -o test "-Dtest=PhanCongKhoaServiceTest,PhanCongKhoaContractTest,PhanCongKhoaControllerTest"` trong `ctsv` chạy 33 ca PASS, 0 fail/error/skip; log `target/shcn-tk02-date-dto.log`. Không chạy migration hoặc thay đổi DB, không coi SSR/build là kiểm UX/HTTP thật.
