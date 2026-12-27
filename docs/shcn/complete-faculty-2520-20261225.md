# Hoàn thiện phân công GVCN HK2/2520 — 25/12/2026

> Sau lần seed, đã sửa code để bản tổng hợp dùng đúng kỳ Chuyên viên chọn. Bản #75 / kỳ 2520 hiện **482/482, 0 thiếu, canSubmit=true** trên API và giao diện thật, không còn mẫu số 613. Các mô tả 613/131 bên dưới là giới hạn tại thời điểm seed trước bản sửa này. [Bàn giao sửa phạm vi học kỳ](consolidated-semester-scope-20261225.md).

Owner chốt rõ phạm vi: **“482 lớp trong nguồn kỳ 2520; chỉ gán 12 lớp còn thiếu”**. Đã hoàn thành **482/482 lớp có GVCN**, giữ nguyên 470 quan hệ cũ và bổ sung ngẫu nhiên 12 quan hệ DEV từ danh sách cán bộ hiện có được hệ thống cho chọn trong đúng khoa. Không bổ sung 16 lớp ngoài nguồn đã nêu trong báo cáo rà soát trước.

## Kết quả hiện hành

| Khoa | Danh sách đang gửi Chuyên viên | Phiên bản | Đủ phân công | Bổ sung |
|---|---:|---:|---:|---:|
| 101 — Cơ khí | 81 | 2 | 67/67 | 1 |
| 102 — Công nghệ Thông tin | 73 | 1 | 53/53 | 0 |
| 103 — Cơ khí Giao thông và Năng lượng | 82 | 2 | 52/52 | 9 |
| 105 — Điện | 75 | 1 | 75/75 | 0 |
| 106 — Điện tử và Trí tuệ nhân tạo | 83 | 2 | 53/53 | 1 |
| 107 — Hóa, Môi trường và Khoa học sự sống | 84 | 2 | 66/66 | 1 |
| 110 — Xây dựng | 78 | 1 | 73/73 | 0 |
| 118 — Quản lý dự án và Công nghiệp | 79 | 1 | 29/29 | 0 |
| 121 — Kiến trúc | 80 | 1 | 14/14 | 0 |
| **Tổng** | **9 khoa đã gửi** | | **482/482** | **12** |

Bốn danh sách 72, 74, 76, 77 được đóng thành DA_THAY_THE và có phiên bản mới 81–84, liên kết `ma_danh_sach_truoc` tương ứng. Không mở khóa/sửa dòng của bản đã gửi. Tất cả 470 dòng gốc ở các bản cũ giữ nguyên cả ID, cặp lớp–GVCN, ghi chú và thời gian; bản thay thế sao chép đúng nội dung cần giữ và chỉ thêm các lớp thiếu. Năm khoa còn lại giữ nguyên danh sách đang gửi.

## 12 phân công bổ sung

| Khoa | Mã lớp | Lớp | Mã cán bộ | GVCN được chọn |
|---|---|---|---|---|
| 101 | 1032004 | 20HTCN | 11448 | Đỗ Lê Hưng Toàn |
| 103 | 1032001 | 20KTTT | 10451 | Phạm Quốc Thái |
| 103 | 1032002 | 20C4CLC1 | 11468 | Võ Hoài Thương |
| 103 | 1032003 | 20C4A | 10970 | Nguyễn Xuân Sơn |
| 103 | 1032007 | 20C4B | 11596 | Lê Công Tín |
| 103 | 1032008 | 20C4CLC2 | 11625 | Hoàng Thắng |
| 103 | 1032009 | 20C4CLC3 | 11468 | Võ Hoài Thương |
| 103 | 1032010 | 20C4CLC4 | 11596 | Lê Công Tín |
| 103 | 1042001 | 20N | 10089 | Thái Bá Chiến |
| 103 | 1042002 | 20NCLC | 10971 | Võ Anh Vũ |
| 106 | 1062307 | 23DT_B2 | 11490 | Nguyễn Thị Thu Trang |
| 107 | 1072312 | 23H5_B2 | 11626 | Đoàn Ngọc Trà My |

Mỗi dòng mới ghi rõ là **gán ngẫu nhiên DEV theo yêu cầu owner**, không trình bày thành quan hệ GVCN gốc của SIS hoặc xác nhận BGH. Một cán bộ có thể được chọn cho nhiều lớp. Khoa của lớp được lấy theo FK quản lý lớp, không suy theo đầu mã lớp.

## Công cụ và kiểm chứng

Package `ctsv.shcn.dev.complete-faculty-2520` v1.0.0; operation `55a741bc-a04a-4bc0-8b25-79812b86df5d`. Công cụ tại `tools/dev/shcn/Complete-Faculty2520.ps1`, SQL cùng tên và planner `RandomFaculty2520.Plan.ps1`.

Kế hoạch chọn ngẫu nhiên được lưu một lần dưới DEV home ngoài Git, gắn checkout/package/kỳ/phạm vi/hash nguồn/hash 470 quan hệ gốc. Chạy lại dùng đúng lựa chọn đã lưu; không tự chọn lại nếu cán bộ hết điều kiện hoặc nguồn đã đổi. Trước apply, bốn danh sách chọn GVCN được kiểm qua API native với tài khoản Trưởng khoa thực tế. SQL transaction SERIALIZABLE kiểm owner/marker/epoch/checkpoint, phạm vi đúng 482 lớp, CAS 9 bản gốc, 12 cán bộ cùng khoa và nội dung 470 dòng cũ; không tắt trigger hoặc constraint.

```powershell
# Cwd: G:\26-27\PBL6-CTSV\ctsv
pwsh -NoProfile -File .\tools\dev\shcn\Complete-Faculty2520.Tests.ps1
pwsh -NoProfile -File .\tools\dev\shcn\Complete-Faculty2520.ps1 -Action plan
pwsh -NoProfile -File .\tools\dev\shcn\Complete-Faculty2520.ps1 -Action apply
```

- **8 kiểm tra planner trong bộ nhớ PASS**: đúng khoa, chỉ điền lớp thiếu, giữ dữ liệu cũ, chặn pool rỗng/lớp ngoài phạm vi/mã trùng, provenance và phát hiện nội dung bị đổi. Không dùng fixture SQL.
- SQL thật xác minh độc lập: **482 lớp phân biệt, 482 phân công, 0 lớp thiếu**, giữ đúng 470 GVCN nguồn, 12 cán bộ bổ sung đều cùng khoa và còn hợp lệ.
- HTTPS native: 4 pool GVCN trước apply, đọc lại 9 danh sách bằng tài khoản Trưởng khoa và tiến độ Chuyên viên PASS.
- Bốn bản thay thế DA_GUI_CHUYEN_VIEN; bốn tiền nhiệm DA_THAY_THE; chín khoa hiện hành đều có danh sách đã gửi.
- Chạy apply lần hai: `reused=true`, cùng 12 GVCN, cùng ID danh sách, không thêm/sửa phân công hoặc audit.
- **14 nhóm bảo vệ không đổi**: nguồn SIS, quyền, Flyway history, phân công năm khác, bản tổng hợp và nguồn tổng hợp, số tài khoản/danh tính, toàn bộ 470 dòng gốc và năm khoa không cần bổ sung.
- Có đúng 4 audit `SHCN_DEV_RANDOM_2520_COMPLETED` theo operation, ghi chủ thể `dev_maintenance` với tài khoản Chuyên viên thực hiện nhập. Không tạo hiệu lực, hồ sơ ký hoặc chữ ký BGH, không migration, không đổi backend/frontend.

## Phạm vi kết luận “full”

**Full là 482 lớp nguồn HK2/2025–2026 (mã 2520), đúng lựa chọn owner.** Ghi dữ liệu chỉ ở hai bảng phân công SHCN; không ghi ngược `dbo.phan_cong_co_van_lop`, nên nguồn SIS vẫn giữ 12 giá trị GVCN NULL ban đầu. Cần đọc các danh sách SHCN hiện hành để kiểm kết quả hoàn thiện.

Màn tổng hợp ứng dụng vẫn dùng **613 lớp hiện hành**, vì vậy còn hiển thị **131 lớp ngoài phạm vi nguồn đã chọn**, `duDieuKienTrinh=false`. Lần seed này không thay đổi logic xác định phạm vi học kỳ hoặc làm 131 lớp đó thành lớp của kỳ 2520. Cơ chế sử dụng dữ liệu chuyển đổi mà không cần BGH ký vẫn là phần thiết kế riêng; việc đủ GVCN trong dữ liệu chưa tự mở quyền GVCN hoặc cho phép tạo đợt khi chưa có bản tổng hợp hiệu lực.

Các báo cáo số 12 lớp thiếu trong nguồn hoặc ID 72–80 ở các lượt trước mô tả trạng thái trước khi bổ sung. Bộ nhập cũ `Import-LegacyFaculty2520.ps1 -Action apply` sẽ dừng bảo toàn dữ liệu vì các phiên bản đã thay đổi; không dùng nó để ghi đè kết quả hiện tại.

Evidence: `target/shcn-random-completion-2520/`:

- **`full-482-verified.csv`**: toàn bộ 482 phân công đọc lại từ DB, có mã/tên khoa, lớp, cán bộ và nguồn gốc.
- **`random-12-verified.csv`**: 12 phân công mới đọc lại từ DB.
- `plan-summary.json`, `full-482-plan.csv`, `random-12-plan.csv`: kế hoạch đã lưu.
- `result-first.json`, `result-repeat.json`, các fingerprint trước/sau và `verification-independent.json`: kết quả SQL/HTTPS thật và kiểm chạy lại.

Không chứa mật khẩu/token, không commit/push. Không chạy regression ứng dụng hoặc kiểm browser vì đây là seed có phạm vi rõ, không sửa chức năng ứng dụng.
