# Nhập phân công GVCN cũ HK2/2520 vào danh sách cấp khoa — 24/12/2026

> Cập nhật 25/12/2026: đã hoàn thiện đúng 482 lớp nguồn bằng 12 phân công ngẫu nhiên cùng khoa theo chấp thuận mới. Bốn khoa có phiên bản thay thế 81–84; đầu ra SHCN hiện hành đủ **482/482**, giữ nguyên mọi dòng gốc. Không chạy lại bộ nhập cũ để ghi đè các phiên bản đã thay đổi. [Bàn giao hiện tại](complete-faculty-2520-20261225.md).

> Rà soát tiếp cùng ngày: **482 là số lớp có dòng trong nguồn phân công**, chưa đủ căn cứ chốt tổng mọi lớp hoạt động kỳ 2520. Xác nhận 12 lớp trống GVCN và phát hiện thêm 16 lớp không có dòng phân công nhưng có bằng chứng liên quan kỳ, cần xác minh phạm vi lịch sử. [Danh sách từng lớp, số liệu từng khoa và giới hạn](gvcn-2520-coverage-20261224.md).

Owner yêu cầu đọc DB và nhập toàn bộ phân công GVCN **Học kỳ 2 năm học 2025–2026**, sau khi chọn rõ kỳ **2520**. Đây là nhập dữ liệu DEV có sẵn từ hệ thống cũ vào hộp tiếp nhận của Chuyên viên; không phải triển khai cơ chế tiếp nhận lịch sử chính thức trong ứng dụng hoặc xác nhận BGH.

## Đúng kỳ và dữ liệu nguồn

| Thuộc tính | Giá trị |
|---|---|
| Mã học kỳ (`hoc_ky.ma`, mã nghiệp vụ tương ứng `id_code`) | **2520** |
| ID học kỳ trong CTSV (`hoc_ky.id`) | **10110** |
| ID kỳ SIS (`hoc_ky.ma_dinh_danh_ben_ngoai`) | **17** |
| Năm học | **2025–2026** |
| Dòng nguồn `dbo.phan_cong_co_van_lop` | **482** |
| Có `can_bo_chu_nhiem_id` | **470** |
| Chưa có GVCN | **12** |

Chỉ lấy quan hệ GVCN của chính kỳ 2520, không lấy `can_bo_id` của CVHT, không kế thừa từ kỳ khác, không lấy các nháp năm 2026–2027 và không gán người ngẫu nhiên. Có 38 quan hệ mà cán bộ hiện thuộc khoa khác khoa quản lý lớp: vẫn giữ đúng người nguồn, không kết luận phân công lịch sử sai chỉ từ đơn vị hiện tại. Nhóm khoa theo `lop_sinh_hoat.khoa_quan_ly_id` đang có; không khẳng định đã phục dựng đơn vị quản lý lớp tại thời điểm lịch sử khi nguồn chưa có dữ liệu đó.

Mười hai dòng chưa có `can_bo_chu_nhiem_id` không thể tạo phân công hợp lệ vì `ma_giao_vien NOT NULL`. Đã giữ cả 482 dòng trong bản xuất nguồn và tách 12 dòng để đối chiếu; không tạo mã cán bộ giả để lấp chỗ trống.

## Kết quả đã nhập

Ghi vào `shcn.shcn_danh_sach_phan_cong_khoa` và `shcn.shcn_phan_cong_gvcn_khoa`, năm học `2025-2026`, phiên bản 1, trạng thái **DA_GUI_CHUYEN_VIEN**:

| Khoa | ID danh sách | Phân công |
|---|---:|---:|
| 101 — Cơ khí | 72 | 66 |
| 102 — Công nghệ Thông tin | 73 | 53 |
| 103 — Cơ khí Giao thông và Năng lượng | 74 | 43 |
| 105 — Điện | 75 | 75 |
| 106 — Điện tử và Trí tuệ nhân tạo | 76 | 52 |
| 107 — Hóa, Môi trường và Khoa học sự sống | 77 | 65 |
| 110 — Xây dựng | 78 | 73 |
| 118 — Quản lý dự án và Công nghiệp | 79 | 29 |
| 121 — Kiến trúc | 80 | 14 |
| **Tổng** | **9 danh sách** | **470** |

Thời điểm tạo/gửi/tiếp nhận là thời gian nhập thực tế ngày 24/12/2026; không bịa ngày gửi cũ. `ma_nguoi_lap` là tài khoản Chuyên viên thực hiện nhập DEV (`11088`), không giả làm Trưởng khoa lịch sử. Mỗi dòng ghi mã kỳ, ID nguồn và ID projection; lý do header ghi package, operation và hash bộ dữ liệu. Chín audit `SHCN_DEV_LEGACY_FACULTY_IMPORTED` có loại chủ thể `dev_maintenance`, cùng operation `b4c50d89-0811-4083-8a50-a1b8df0837e6`.

Không tạo bản tổng hợp năm 2025–2026, chữ ký hoặc hiệu lực BGH. Vì cơ chế GVCN hiện hành vẫn đọc bản tổng hợp đã có hiệu lực, lần seed này **chưa tự mở quyền GVCN hoặc cho phép tạo đợt theo nguồn chuyển đổi**.

## Vì sao nhập qua công cụ DEV riêng

API lập/gửi phân công hiện hành kiểm cán bộ theo khoa hiện tại và yêu cầu đủ toàn bộ lớp đang hiện diện. Nếu dùng lại importer kế thừa hiện hành, 38 quan hệ lịch sử sẽ bị loại và dữ liệu có thể bị trộn với kỳ trước. Bộ nhập riêng cho yêu cầu này giữ đúng 470 quan hệ nguồn, không sửa hoặc nới quy tắc API của ứng dụng.

Package `ctsv.shcn.dev.legacy-faculty-2520` v1.0.0, gồm planner, script PowerShell và SQL trong `tools/dev/shcn/Import-LegacyFaculty2520.*` / `LegacyFacultyAssignments.Plan.ps1`. SQL được chạy bằng Windows owner trong một transaction SERIALIZABLE: guard đúng DEV2022/ctsv_dev/owner/marker/schema nguồn, kiểm epoch/checkpoint, khóa nhập, xác minh trực tiếp cặp nguồn với kế hoạch rồi tạo NHAP → chèn dòng → chuyển DA_GUI_CHUYEN_VIEN → audit. Không tắt trigger/constraint; không sửa schema, bảng nguồn, quyền, tài khoản hoặc các phân công năm khác.

Chạy lại chỉ nhận lại đúng bộ đã nhập qua operation/hash/audit; không cập nhật lại. Nếu đã có dữ liệu owner khác hoặc nội dung đã thay đổi, dừng để bảo toàn dữ liệu, không ghi đè.

```powershell
# Cwd: G:\26-27\PBL6-CTSV\ctsv
pwsh -NoProfile -File .\tools\dev\shcn\Import-LegacyFaculty2520.Tests.ps1
pwsh -NoProfile -File .\tools\dev\shcn\Import-LegacyFaculty2520.ps1 -Action plan
pwsh -NoProfile -File .\tools\dev\shcn\Import-LegacyFaculty2520.ps1 -Action apply
```

## Kiểm chứng và giới hạn

- **8 kiểm tra planner trong bộ nhớ PASS**, không SQL/API/fixture.
- SQL Server thật xác minh độc lập **470/470 quan hệ khớp chính kỳ 2520**; không có dòng ngoài nguồn.
- Đọc chi tiết cả **9 danh sách bằng tài khoản Trưởng khoa thật**, và đọc màn tiếp nhận bằng Chuyên viên, HTTPS native PASS.
- Chuyên viên thấy **9/9 khoa đã gửi, 470 lớp có phân công** khi chọn năm học **2025–2026**.
- Lượt apply thứ hai: cùng ID 72–80, không thêm/sửa phân công hay audit; `reused=true`.
- **12 nhóm bảo vệ không đổi**: 5 bảng nguồn, 5 bảng phân quyền, Flyway history và nhóm các phân công năm khác/bản tổng hợp/nguồn tổng hợp/số tài khoản–danh tính. Cả các nháp kế thừa năm 2026–2027 và bản thủ công CNTT cũ được giữ nguyên.
- **Mẫu số tiến độ hiện tại vẫn là 613 lớp hiện hành**, nên còn **143 lớp chưa có phân công** theo quy tắc tổng hợp hiện hành; 131 lớp không nằm trong 482 dòng kỳ 2520 và 12 lớp có dòng nguồn nhưng chưa có GVCN. Do đó `duDieuKienTrinh=false`; chưa thể coi bộ lịch sử này đủ điều kiện duyệt cho toàn bộ lớp hiện nay. Đây là giới hạn của cách xác định phạm vi lớp theo thời gian, không phải mất 143 dòng khi seed.
- Không kiểm trình duyệt hoặc chạy lại regression ứng dụng vì không sửa backend/frontend; kết quả API thật và nhập dữ liệu được tách khỏi nghiệm thu chức năng chuyển đổi lịch sử chưa triển khai.

Evidence local tại `target/shcn-legacy-faculty-2520/`: `plan.json`, `all-source-rows.csv`, `import-plan.csv`, **`missing-gvcn.csv`**, `result-first.json`, `result-repeat.json`, các fingerprint trước/sau và `verification-independent.json`. Không chứa mật khẩu/token. Không commit/push trong lượt này.
