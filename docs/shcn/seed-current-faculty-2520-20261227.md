# Seed phân công GVCN kỳ 2520 ngày 27/12/2026

> Cập nhật sau khi owner yêu cầu gửi Chuyên viên ngày 27/12/2026. Cả 9 bản cấp khoa đã chuyển sang `DA_GUI_CHUYEN_VIEN`. Bản tổng hợp nháp `76`, đúng kỳ `2520`, đã tiếp nhận 9/9 khoa và 396/396 lớp, đủ điều kiện tiếp tục bước PDF và trình Phó phòng. Các mô tả bản Nháp bên dưới là trạng thái của lần seed ban đầu.

Đã tạo 9 bản nháp cấp khoa cho năm học 2025–2026, gồm đầy đủ 396 lớp có sinh viên đủ điều kiện của HK2 mã 2520. Phạm vi được lấy từ cùng truy vấn học vụ của SHCN hiện tại. Không lấy nguyên 482 lớp trong nguồn phân công cũ làm danh mục lớp.

Nguồn GVCN là `dbo.phan_cong_co_van_lop.can_bo_chu_nhiem_id` đúng kỳ, đối chiếu `dbo.can_bo`. Giữ 362 quan hệ nguồn còn hợp lệ theo bộ chọn giảng viên của khoa. Gán bổ sung 34 lớp bằng cán bộ hiện diện, còn hiệu lực, có mã duy nhất và thuộc đúng khoa. Trong 34 lớp có 1 lớp chưa có dòng nguồn và 33 lớp có GVCN nguồn không còn đáp ứng điều kiện chọn của khoa hiện tại. Không dùng `can_bo_id` của CVHT thay cho GVCN.

Các dòng bổ sung ưu tiên cán bộ có tài khoản hiện hữu đã xác minh và chọn ngẫu nhiên trong nhóm có ít lớp hơn. Kế hoạch dùng hạt ngẫu nhiên cố định để tái lập. Ghi chú và CSV giữ mã GVCN nguồn, ID nguồn và lý do cần gán bổ sung. Tất cả nguồn SIS được giữ nguyên.

| Khoa | Bản nháp | Lớp | Giữ nguồn | Tự gán |
|---|---:|---:|---:|---:|
| Cơ khí | 85 | 54 | 43 | 11 |
| Công nghệ Thông tin | 86 | 39 | 37 | 2 |
| Cơ khí Giao thông và Năng lượng | 87 | 43 | 42 | 1 |
| Điện | 88 | 53 | 45 | 8 |
| Điện tử và Trí tuệ nhân tạo | 89 | 49 | 41 | 8 |
| Hóa, Môi trường và Khoa học sự sống | 90 | 56 | 55 | 1 |
| Xây dựng | 91 | 65 | 64 | 1 |
| Quản lý dự án và Công nghiệp | 92 | 25 | 23 | 2 |
| Kiến trúc | 93 | 12 | 12 | 0 |
| **Tổng** | **9** | **396** | **362** | **34** |

Lớp `1012114 / 23RenLuyen_C1` đã được gán GVCN `11317 / Nguyễn Thị Bích Ngọc` trong khoa Cơ khí. Đây là phân công bổ sung DEV.

Đã chọn trạng thái **Nháp** để Trưởng khoa rà soát trước khi gửi Chuyên viên. Chưa tạo bản tổng hợp, đợt SHCN hoặc phê duyệt BGH. Phân công cấp khoa lưu theo năm nên các bản mang năm 2025–2026, với danh sách lớp được chọn từ kỳ 2520.

Script chỉ đọc SQL. Tất cả thao tác tạo và lưu đi qua API hiện có bằng danh tính Trưởng khoa đã xác minh, giữ kiểm tra Authz, phạm vi khoa, phiên bản và tính hợp lệ của lớp/GVCN. Lần đầu có 18 thao tác ghi SHCN qua API. Lặp apply xác nhận 0 thao tác ghi SHCN và không sinh thêm bản ghi.

Đã kiểm tra 8 trường hợp lập kế hoạch trong bộ nhớ. API xác nhận cả 9 khoa còn 0 lớp chưa phân công và tất cả tham chiếu đều có thể chọn. Đối chiếu SQL độc lập cho kết quả 396/396 lớp, 0 lớp ngoài phạm vi, 0 GVCN không hợp lệ và 0 lớp trùng. So sánh dấu vân tay của 34 nhóm dữ liệu xác nhận nguồn SIS, mật khẩu, quyền và các quy trình khác không đổi.

- [Toàn bộ 396 phân công](../../target/shcn-seed-current-2520-20261227/assignments.csv)
- [34 phân công tự gán](../../target/shcn-seed-current-2520-20261227/automatic-assignments.csv)
- [Kết quả lần đầu](../../target/shcn-seed-current-2520-20261227/result-first.json)
- [Kết quả chạy lặp](../../target/shcn-seed-current-2520-20261227/result.json)
- [Script thực hiện](../../tools/dev/shcn/Seed-CurrentFaculty2520.ps1)

```powershell
pwsh.exe -NoProfile -File .\tools\dev\shcn\Seed-CurrentFaculty2520.ps1 -Action plan
pwsh.exe -NoProfile -File .\tools\dev\shcn\Seed-CurrentFaculty2520.ps1 -Action apply
```

Lệnh chạy trong thư mục `ctsv`. Script giữ bản nháp có thay đổi từ thao tác khác và dừng để rà soát, không ghi đè dữ liệu người dùng.

Đã gửi bằng [Submit-CurrentFaculty2520.ps1](../../tools/dev/shcn/Submit-CurrentFaculty2520.ps1) qua API hiện có, giữ nguyên nội dung 396 phân công. Kết quả HTTP và kiểm tra nằm trong [submitted-result.json](../../target/shcn-seed-current-2520-20261227/submitted-result.json). Có 9 thao tác chốt gửi cấp khoa. Các nguồn khoa được cập nhật vào bản tổng hợp đang mở theo workflow hiện tại. Chưa trình Phó phòng hoặc ký BGH.
