# Nhập phân công GVCN bằng dữ liệu SIS hiện có — 24/12/2026

Owner đã chấp thuận kế thừa phân công học kỳ cũ cho năm 2026–2027, chỉ dùng lớp, cán bộ và quan hệ GVCN đã có trong DB. Đây là dữ liệu DEV được suy ra theo chính sách kế thừa đã chốt, không khẳng định SIS đã ban hành phân công chính thức năm mới cho các dòng lấy từ kỳ cũ.

## Chính sách và cách chạy

- Công cụ: `tools/dev/shcn/Import-SisFacultyAssignments.ps1`, package `ctsv.shcn.sis-faculty-assignments` v1.0.0; planner tại `SisAssignments.Plan.ps1`.
- Chỉ SELECT trên projection SIS đã đồng bộ trong `ctsv_dev`, source `DEV-SIS-SYNC`, epoch `8d562d07-9e01-433e-819c-f811e843857b`. Kiểm instance DEV2022, DB owner/marker, checkpoint sạch và catalog V127 bằng guard hiện hành. Không gọi file CSV/SQL ngoài làm nguồn seed, không ghi DB SIS, không migration.
- Lấy lớp đang hiện diện thuộc khoa quản lý hiện tại. Ưu tiên GVCN hợp lệ kỳ 2610; nếu chưa có thì lấy quan hệ GVCN hợp lệ gần nhất trong lịch sử đến kỳ 2610. Xếp kỳ theo năm học nguồn rồi mã kỳ số, không lấy kỳ tương lai.
- Chỉ đọc `phan_cong_co_van_lop.can_bo_chu_nhiem_id` cho quan hệ GVCN; không dùng `can_bo_id` của CVHT thay thế. Cán bộ phải hiện diện, không có cờ hưu trí/hết hiệu lực, thuộc đúng khoa và mã hợp lệ. Quan hệ mâu thuẫn, không có nguồn hoặc không đủ điều kiện được đưa vào CSV, không tự chia lớp cho người khác.
- Mỗi dòng mới ghi kỳ/năm học và ID bản ghi nguồn trong `ghiChu`. Không tạo cán bộ, sinh viên, lớp, tài khoản hoặc lượt cấp quyền mới.
- Ghi phân công bằng API native, đăng nhập tài khoản Trưởng khoa hiện hành của từng khoa và kiểm scope trước thao tác. Tạo nháp → lưu toàn bộ dòng hợp lệ → chỉ chốt gửi nếu đủ toàn bộ lớp và có `-SubmitCompleteFaculties`. Backend tiếp tục kiểm quyền, trạng thái, nguồn và CAS.
- Giữ nguyên khoa đã gửi; không chiếm bản nháp của owner. Nháp do script tạo có marker riêng, state/receipt bền vững dưới DEV home ngoài Git, kiểm hash nội dung/phiên bản trước khi tiếp tục. Không ghi đè nếu owner sửa nháp hoặc nguồn thay đổi làm đổi kế hoạch; cần review kế hoạch mới. Sau lỗi mạng phải đọc đối chiếu trạng thái, không gửi lại lệnh ghi một cách mù quáng.
- Chạy script theo lô dùng ít tương tác hơn thao tác trình duyệt từng lớp. Owner tự chạy hoặc Codex chạy cùng script đều dùng cùng nguồn, guard và workflow; chỉ cần đọc bảng tóm tắt và CSV khi có phần thiếu.

Từ `G:\26-27\PBL6-CTSV\ctsv`:

```powershell
# Chỉ lập kế hoạch và xuất CSV, không ghi nghiệp vụ.
pwsh -NoProfile -File .\tools\dev\shcn\Import-SisFacultyAssignments.ps1 -Action plan -SchoolYear 2026-2027 -Semester 2610

# Áp dụng kế hoạch từ dữ liệu DB; chỉ gửi khoa đủ lớp.
pwsh -NoProfile -File .\tools\dev\shcn\Import-SisFacultyAssignments.ps1 -Action apply -SchoolYear 2026-2027 -Semester 2610 -SubmitCompleteFaculties
```

Thông tin đăng nhập lấy từ kho DPAPI DEV hiện có của Windows owner, chỉ dùng trong bộ nhớ. Không ghi mật khẩu/token vào script, CSV, report hoặc command line. Script không đổi mật khẩu hoặc khôi phục quyền bị thu hồi.

## Kết quả đã thực hiện

Đã tạo **8 bản nháp, 415 phân công** trên **548 lớp** của 8 khoa còn lại. Khoa CNTT/bản đã gửi **62** giữ nguyên. Cả 8 khoa vẫn thiếu lớp, nên không có thao tác chốt gửi; tiến độ tiếp nhận vẫn **1/9 khoa**.

| Khoa | Bản nháp | Đã nhập | Tổng lớp | Còn thiếu |
|---|---:|---:|---:|---:|
| 101 — Cơ khí | 63 | 58 | 84 | 26 |
| 103 — Cơ khí Giao thông và Năng lượng | 64 | 52 | 64 | 12 |
| 105 — Điện | 65 | 69 | 90 | 21 |
| 106 — Điện tử và Trí tuệ nhân tạo | 66 | 51 | 73 | 22 |
| 107 — Hóa, Môi trường và Khoa học sự sống | 67 | 66 | 84 | 18 |
| 110 — Xây dựng | 68 | 78 | 102 | 24 |
| 118 — Quản lý dự án và Công nghiệp | 69 | 27 | 34 | 7 |
| 121 — Kiến trúc | 70 | 14 | 17 | 3 |

**133 lớp chưa thể tự điền theo chính sách đã duyệt:** 98 lớp chưa tìm thấy quan hệ GVCN trong các kỳ nguồn được dùng; 32 lớp có GVCN nguồn sai/thiếu khoa hiện tại; 3 lớp có GVCN nguồn bật cờ hồ sơ hết hiệu lực. Không lấy CVHT hoặc giảng viên bất kỳ để lấp chỗ trống. Muốn đạt 9/9 cần bổ sung nguồn hoặc có quyết định phân công mới cho các lớp này.

## Bằng chứng và phạm vi kiểm

- **9 kiểm tra planner trong bộ nhớ PASS**, không dùng DB test/fixture ngoài.
- Lượt áp đầu: **16 request ghi SHCN native** (8 tạo nháp + 8 lưu), không request gửi/chốt.
- SQL Server thật xác minh cả **415 cặp lớp–GVCN đều có quan hệ SIS hiện có** và đạt điều kiện; 8 bản nháp đọc lại đúng nội dung.
- Chạy lại cùng importer: **0 request ghi SHCN**, không tạo trùng hoặc cập nhật lại nháp.
- **11 nhóm bảo vệ không đổi**: nguồn cán bộ/lớp/phân công SIS/học kỳ/đơn vị, bảng quyền, số tài khoản/danh tính và toàn bộ bản CNTT hiện có. Audit vận hành/đăng nhập vẫn được ghi theo cơ chế native.
- Không sửa backend/frontend, không chạy lại regression ứng dụng vì đây là nhập dữ liệu qua workflow đã có. Không xác nhận BGH, tạo bản tổng hợp, đợt, lịch hoặc kích hoạt quyền GVCN hiệu lực.

Artifacts local: `ctsv/target/shcn-sis-faculty-assignments-2026-2027-2610/`:

- `source-plan.csv`, `plan.json`: toàn bộ kế hoạch/provenance từ DB; khoa đã gửi có cờ giữ nguyên.
- `needs-review.csv`, **`needs-review-details.csv`**: 133 lớp, GVCN nguồn gần nhất và lý do không đủ điều kiện.
- `apply-result-first.json`: lượt ghi đầu; `apply-result-repeat.json`: lượt chạy lại không ghi.
- `verification.json`: đối chiếu độc lập dữ liệu đã lưu với quan hệ SIS.
- `protected-before.json`, `protected-after.json`: bảo toàn nguồn, quyền và khoa CNTT.

Các artifacts không chứa mật khẩu/token; không commit hoặc push trong lượt này.

## CNTT chuyển sang kế thừa nguồn — yêu cầu bổ sung 24/12/2026

Owner yêu cầu bỏ việc dùng danh sách CNTT tự phân công làm đầu vào, thay bằng cùng chính sách kế thừa từ `dbo.phan_cong_co_van_lop.can_bo_chu_nhiem_id`. Tùy chọn dưới đây chỉ xử lý khoa **102**, năm **2026–2027**, kỳ giới hạn **2610**; không sao chép dòng từ bản thủ công hoặc thay đổi tám khoa khác.

```powershell
pwsh -NoProfile -File .\tools\dev\shcn\Import-SisFacultyAssignments.ps1 -Action plan -SchoolYear 2026-2027 -Semester 2610 -ReplaceManualCnttWithSourceDraft
pwsh -NoProfile -File .\tools\dev\shcn\Import-SisFacultyAssignments.ps1 -Action apply -SchoolYear 2026-2027 -Semester 2610 -ReplaceManualCnttWithSourceDraft
```

Nguồn có **51/65 lớp CNTT** đủ điều kiện, lấy từ kỳ 2610, 2520 và 2420. **14 lớp còn thiếu**: 12 lớp không tìm thấy quan hệ GVCN nguồn, 2 lớp có GVCN nguồn không đủ điều kiện hiện tại. Không bù bằng các phân công thủ công cũ hoặc GVCN ngẫu nhiên trong lượt này.

Bản thủ công 62 đã gửi chuyên viên nên API khóa sửa/xóa. Công cụ tạo phiên bản nháp mới với `maDanhSachTruoc=null` và 51 dòng nguồn; giữ bản 62 trong lịch sử. **Bản nháp mới chưa thay thế bản 62 ở màn tiếp nhận của Chuyên viên**: theo workflow, chỉ gửi thay thế được khi đủ 65 lớp; bản 62 vẫn là bản đã gửi hiện hành cho tới lúc đó. Không ghi SQL trực tiếp hoặc nới điều kiện gửi để bỏ qua 14 lớp thiếu.

Artifacts riêng: `target/shcn-sis-cntt-replacement-2026-2027-2610/`, gồm kế hoạch/provenance, `needs-review.csv` cho 14 lớp và kết quả thực thi/xác minh. Các kết quả 480 lớp/133 lớp thiếu và thông tin giữ nguyên CNTT ở phần trên là thời điểm trước yêu cầu bổ sung này.

Đã thực hiện: **nháp 71, phiên bản 2, 51 phân công, 14 lớp thiếu**. Hai request ghi SHCN native (tạo nháp + lưu); chạy lại nhận đúng nháp 71, **0 request ghi SHCN**. SQL Server độc lập xác minh cả 51 cặp lớp–GVCN có bằng chứng nguồn và đủ điều kiện; API đọc lại đúng nội dung/provenance, không có `maDanhSachTruoc`. **11 nhóm bảo vệ không đổi**, bao gồm nguồn, quyền, tài khoản/danh tính, bản thủ công 62 và toàn bộ tám nháp khoa khác. Kiểm tra planner: 9 ca trong bộ nhớ PASS. Không sửa backend/frontend hoặc migration.

Trên các bản làm việc mới nhất của 9 khoa, tổng hiện có **466/613 phân công từ nguồn, 147 lớp thiếu** (133 lớp của 8 khoa + 14 lớp CNTT). Tiến độ tiếp nhận chuyên viên vẫn dùng các bản đã gửi, hiện có bản CNTT 62; không diễn giải 466 là số đã được gửi/phê duyệt. Các file `apply-result-first.json`, `apply-result-repeat.json`, `protected-before.json` và `verification.json` lưu bằng chứng của lần bổ sung này.
