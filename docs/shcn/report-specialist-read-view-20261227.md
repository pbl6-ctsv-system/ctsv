# Chuyên viên chỉ xem PDF báo cáo khoa — 27/12/2026

## Nguyên nhân

Màn `/shcn/bao-cao-khoa` có chín khoa trong phạm vi Chuyên viên. Khi chưa chọn khoa, ô đợt bị khóa và chưa đọc chi tiết báo cáo. Hướng dẫn cũ chỉ yêu cầu chọn đợt nên gây hiểu nhầm rằng không có dữ liệu.

Chín báo cáo của đợt **10071 — SHCN đợt 2, HK2/2520 năm 2025–2026** đã ở trạng thái `HOAN_TAT_DA_GUI_CTSV`, nhưng dữ liệu mô phỏng theo yêu cầu owner không có PDF ký CA. Sau khi chọn đúng khoa/đợt, màn hình vì vậy hiển thị “Chưa có PDF sẵn sàng”. Owner chốt chỉ xem PDF, không cần hiển thị nội dung báo cáo trực tiếp.

## Thay đổi

- Hướng dẫn chọn Khoa trước; ô đợt đang khóa ghi “Chọn Khoa trước”. Không tự chọn một khoa khi có nhiều khoa. Sau khi chọn khoa, tự mở đợt nếu chỉ có một lựa chọn như hành vi hiện hành.
- Chuyên viên chỉ có phần xem PDF trực tiếp, bỏ tab nội dung và các bảng/nội dung báo cáo trên trang. Khi chưa có tệp thì giữ trạng thái PDF chưa sẵn sàng.
- Bỏ cờ frontend `canReview` vừa thêm cho cách xem nội dung; quyền đọc tiếp tục dùng capability backend hiện hành. Không thêm permission hoặc thay authorization đối tượng.
- Không mở thao tác sửa, tạo PDF hoặc ký cho Chuyên viên. Giữ chế độ xem PDF trực tiếp của Trưởng khoa và bảo vệ báo cáo chưa trình ký.
- Không sửa DB, không seed lại, không migration và không gọi CA DUT. Chưa có PDF là giới hạn đã biết của bộ dữ liệu mô phỏng.

## Kiểm chứng

Thực thi tại `ctsv/frontend`:

| Phạm vi | Kết quả | Bằng chứng |
| --- | --- | --- |
| TDD `node --test tests/shcn-faculty-reports.test.mjs` theo yêu cầu chỉ xem PDF, trước sửa | 33 PASS, 2 FAIL mong đợi, tổng 35 | `target/report-pdf-only-red.log` |
| Cùng bộ test sau sửa | **35 PASS**, 0 fail/skip | `target/report-pdf-only-focused.log` |
| `npm.cmd run build` | **PASS**, TypeScript/Vite; có cảnh báo kích thước bundle | `target/report-pdf-only-build.log` |

Chrome desktop **1500×1050**, frontend `https://127.0.0.1:5173`, backend DEV thật đang chạy với `ctsv_dev` V141. Dùng dữ liệu mô phỏng hiện có; tài khoản/mật khẩu chỉ trong bộ nhớ. Chặn toàn bộ yêu cầu ghi SHCN và kết nối ngoài trong lượt kiểm:

1. Tài khoản **11088** đăng nhập, mở menu **Báo cáo tổng hợp Khoa** từ giao diện, API ngữ cảnh trả chín khoa. Chưa chọn khoa thì hiện hướng dẫn đúng và ô đợt bị khóa.
2. Chọn **Cơ khí (101)**, tự chọn đợt **10071**; API trả báo cáo đã gửi CTSV. Chỉ hiện phần PDF và “Chưa có PDF sẵn sàng”. Không có tab, bảng Mục I, nội dung Mục II, textarea hoặc nút sửa/ký.
3. Dữ liệu mô phỏng không có PDF nên lượt này không xác minh hiển thị tệp PDF thực tế; không tạo tệp hoặc gọi CA để phục vụ kiểm thử.
4. Tài khoản Sinh viên **101210008** không có menu báo cáo khoa; truy cập trực tiếp đường dẫn bị từ chối, không có tab nội dung.

Bằng chứng kiểm lại: `target/report-pdf-only-20261227/browser.json` và các ảnh `choose-faculty.png`, `pdf-unavailable.png`, `student-denied.png`. Các bằng chứng `report-specialist-view-*` thuộc cách xem nội dung trước khi owner chốt bỏ. Không xác minh ký CA end-to-end; owner đã yêu cầu mô phỏng và loại bỏ gọi CA.

## Cách mở

Đăng nhập Chuyên viên → **Sinh hoạt chủ nhiệm → Báo cáo tổng hợp Khoa** → chọn Khoa → chọn **SHCN đợt 2** nếu chưa tự chọn → xem PDF. Với chín báo cáo mô phỏng hiện tại, phần xem PDF báo chưa có tệp; không hiển thị nội dung thay thế.
