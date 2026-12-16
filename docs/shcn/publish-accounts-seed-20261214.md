# Seed tài khoản kiểm thử phát hành — 14/12/2026

Theo yêu cầu owner, đã thực hiện trên **DEV2022/ctsv_dev**, port SQL được registry xác minh **52661**, owner hiện hành, compat160, collation Vietnamese_100_CI_AS_SC và marker ctsv-local-dev-v1. Không dùng DB test hoặc fixture HTTP.

Đợt **68**: “DEV - Chưa ký - Xem giao diện ghép Phụ lục - 12/12/2026”, kỳ **2610**, trạng thái **DA_DUYET_KY**. Tên đợt giữ nguyên dù owner đã hoàn tất ký. **Chưa phát hành**, giữ quyền xác nhận cuối cho owner.

## Tài khoản

| Lớp | Người dùng | Vai trò |
|---|---|---|
| A1 | `dev.loptruong` | Lớp trưởng hiện có, giữ mật khẩu/quyền |
| A1 | `dev.shcn.sinhvien` | SV hiện có, giữ mật khẩu/quyền |
| A1 | `dev.shcn.s03`, `dev.shcn.s04` | SV mới, hồ sơ DEV-CV03-S03/S04 |
| A2 | `dev.loptruong.a2` | Lớp trưởng mới, hồ sơ DEV-CV03-S08 |
| A2 | `dev.shcn.s09` | SV mới, hồ sơ DEV-CV03-S09 |
| B | `dev.loptruong.b` | Lớp trưởng mới, hồ sơ DEV-CV03-S05 |
| B | `dev.shcn.s06`, `dev.shcn.s07` | SV mới, hồ sơ DEV-CV03-S06/S07 |
| A1/A2 | `dev.giangvien` | GVCN hiện có, giữ mật khẩu/quyền |
| B | `dev.thukykhoa` | Tài khoản cán bộ hiện có, thêm `shcn_giang_vien` ở Khoa B, giữ vai trò Thư ký khoa/mật khẩu |
| Toàn trường | `dev.chuyenvien` | Chuyên viên phát hành hiện có |

Tổng 7 account mới, đúng 3 Lớp trưởng cho 3 lớp, 9 SV thuộc audience có account. SV thôi học S10 không thuộc audience nên không seed tài khoản cho người này. Không tạo hồ sơ nguồn hoặc sửa dữ liệu lớp/học vụ; chỉ liên kết `nguoi_dung_id` còn trống của đúng 7 hồ sơ synthetic đã sở hữu.

7 tài khoản mới dùng chung một mật khẩu ngẫu nhiên phục vụ DEV, đã bàn giao riêng. DPAPI tại `<dev-home>/shcn-publish-accounts.dpapi.json`, không ghi mật khẩu vào tài liệu/Git/log. Tài khoản cũ giữ mật khẩu cũ. Có lệnh `-Action credentials` để owner xem lại tại máy đã seed.

## Công cụ và an toàn dữ liệu

[seed-publish-accounts.ps1](../../tools/dev/shcn/seed-publish-accounts.ps1), package `ctsv.shcn.dev.publish-accounts` **1.0.0**, các action `plan|seed|status|smoke|credentials`.

Đích/owner/V81, catalog/audience/preview ledger, nguồn DEV-SIS-SYNC, lớp đúng kỳ và profile source ID được kiểm trước thao tác. Mỗi account có ledger intent/ID/User/Grant/AuthAttempts. Auth create/grant qua API hiện có, ETag bảo toàn các role khác; identity/link/legacy scope qua transaction SERIALIZABLE, app lock và audit. Không nhận tài khoản trùng tên ngoài ledger hoặc tự reset/regrant quyền đã thu hồi. Kết quả create không rõ phải đối chiếu trước khi gửi lại.

`dev.admin` hiện là quản trị Auth, không có `ctsv.users.manage`; API quản trị người dùng mới trả 403. Không cấp thêm quyền quản trị để chạy seed. Sử dụng cùng luồng Auth API + liên kết Foundation legacy được gói `Phase2.Package.ps1` hiện có áp dụng. Không sửa Auth/Foundation/Shared code/catalog/schema.

Chạy lại seed thành công, không tạo account hoặc scope trùng, không đổi password hiện có. So sánh **16 nhóm bảo toàn**: 14 bảng SHCN, Flyway history, hash mật khẩu các tài khoản ngoài bộ mới; **0 thay đổi**. Không POST phát hành, không upload/trình/ký/CA, không migration hoặc reset.

## Lỗi đọc lịch được tìm thấy khi kiểm account

Lượt đầu seed đã tạo đủ account/grant; kiểm lịch thất bại 500. Đọc lại trạng thái để xác nhận mọi account READY, không gửi lại create. Kiểm cả `dev.loptruong` cũ và account mới cùng nhận 500. Chạy SELECT của repository trên SQL Server thật tái hiện `Invalid column name 'dang_hoat_dong'`: `dbo.don_vi` có **dang_hien_dien_nguon**, không có dang_hoat_dong.

Sửa đúng một predicate trong [XemLichRepository](../../src/main/java/pbl6/ctsv/shcn/xemlich/repository/XemLichRepository.java): kiểm hiện diện của Khoa bằng `u.dang_hien_dien_nguon=1`, giữ điều kiện source SIS active, grants/IAM/scope/hiệu lực. SELECT sau sửa chạy được; không thay schema hoặc bỏ phân quyền.

Đã chạy **59 ca** XemLich unit/MockMvc/contract, **0 failure/error/skip**; log `target/shcn-publish-xemlich-tests.log`. Build lại bằng launcher `dev.ps1 build`, start qua wrapper cấu hình SHCN hiện có `target/shcn-cv08-start.ps1` gọi `dev.ps1 start`, READY FE5173/BE8443. Launcher chỉ check Flyway/schema, không migrate; cấu hình CA/storage và signing hiện có giữ nguyên.

## Kiểm chứng cuối

- `seed-publish-accounts.ps1 -Action seed` lần kiểm lại: **READY**, 7/7 account đăng nhập thật và probe lịch `200`, đúng 2 `LOP_TRUONG`/5 `SINH_VIEN`; GVCN B `xemLich=true`, vaiTro=GVCN, giữ quyền báo cáo của Thư ký khoa.
- Chuyên viên GET `.../68/kiem-tra-phat-hanh`: **200**, `duocPhatHanh=true`, `tongSoLop=3`, `lopLoi=[]`, `soSinhVienChuaCoTaiKhoan=0`. Version vẫn `AAAAAAABfxU=` như trước seed, đợt vẫn DA_DUYET_KY.
- Chrome **158.0.8127.108**, **1280×800**, API/HTTPS/SQL DEV thật, không intercept: **5 nhóm PASS**. CV mở đúng đợt → modal 3/3 lớp đủ điều kiện → nút xác nhận bật → chọn Để sau. Hai LT mới, SV S09 và GVCN B đăng nhập, mở trang lịch đúng quyền; đợt 68 chưa phát hành nên lịch chưa xuất hiện. Không page error, **0 request ghi SHCN**.
- Đã xem ảnh [sẵn sàng phát hành](../../target/shcn-publish-accounts-20261214/browser/01-ready-to-publish.png). Các phiên browser/token giữ trong RAM, không lưu storage state.

Bằng chứng `target/shcn-publish-accounts-20261214/{result.json,protected.json,browser/report.json}`; browser script [shcn-publish-accounts-real.mjs](../../frontend/e2e/shcn-publish-accounts-real.mjs), wrapper cục bộ `target/shcn-publish-browser.ps1`. Lỗi SQL trước/sau ở `target/shcn-publish-diagnosis*.json`, chỉ dữ liệu synthetic và metadata, không token/password.

Owner đăng nhập `dev.chuyenvien`, mở `https://127.0.0.1:5173/shcn/dot-sinh-hoat?dotId=68`, bấm Phát hành đợt → Kiểm tra lại nếu modal đang mở → Xác nhận phát hành. Sau đó dùng các account LT/SV/GVCN ở bảng để kiểm `/thong-bao` và `/shcn/lich-hop`. Thao tác phát hành thực tế và việc nhận/đọc thông báo **chưa được thực hiện trong lượt này** để giữ đợt cho owner thử.
