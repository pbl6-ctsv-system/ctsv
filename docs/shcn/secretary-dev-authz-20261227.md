# Thư ký khoa DEV — code và hướng dẫn triển khai ngày 27/12/2026

> Cập nhật sau bàn giao cùng ngày: owner đã migrate V141; khi seed mô phỏng kỳ 2520, đã bật nguồn DEV trong `shcn.settings.json` và kiểm đủ 9 tài khoản, đúng khoa/chéo khoa. [Trạng thái triển khai hiện tại](full2520-simulated-reports-20261227.md). Phần “chưa bật” bên dưới là trạng thái tại lần bàn giao code trước đó.

## Trạng thái bàn giao

**Đã hoàn thiện code và migration. Chưa bật trên DEV.** Owner đã chốt tự đồng bộ main và chạy migration, nên lượt này không chạy migrate, không sửa chức vụ SIS, không cấp role IAM, không thay mật khẩu hoặc ký thay người dùng.

Permission duy nhất của công việc Thư ký là `shcn.baoCaoKhoa.manage`, role động `khoa`, phân hệ `SHCN`, phạm vi `DON_VI`, `chi_doc=0`. Quyền bao gồm đọc biên bản/PDF đầu vào của khoa, xem tiến độ, lập/sửa báo cáo, PDF xem trước, ký bước 1 chuyển Trưởng khoa và đối soát. Quyền không cho sửa/ký biên bản lớp, phân công GVCN hoặc ký bước Trưởng khoa. Trưởng khoa và Chuyên viên giữ các permission đã chốt.

## Những phần đã làm

1. `ShcnSecretarySource` tách dữ liệu phân công khỏi policy và nguồn chức vụ SIS. Khi có nguồn thật, bổ sung implementation của interface này, giữ nguyên các bước kiểm quyền.
2. `DevShcnSecretarySource` chỉ hoạt động khi bật rõ ràng trên profile `dev`, issuer loopback và nguồn `DEV-SIS-SYNC`. Đọc file ánh xạ mỗi lần kiểm, có ngày bắt đầu/kết thúc, kiểm trùng và thu hồi. Mỗi khoa chỉ một người hiệu lực. Kiểm DB `ctsv_dev`, marker, owner và snapshot đồng bộ trước khi xác nhận cán bộ, tài khoản hoạt động, đơn vị khoa hiện tại và trạng thái công tác. Người đổi khoa/nghỉ việc/không còn liên kết hợp lệ mất nhiệm vụ.
3. Cùng policy `ShcnFacultyAccess.secretaryScopes` dùng cho đọc đầu vào, menu, soạn báo cáo, PDF/ký/đối soát/worker và file riêng tư. Các truy vấn quyền IAM cũ của nhánh Thư ký đã được bỏ. Mã read/prepare/signThuKy còn trong các DTO/port cũ chỉ là dấu thao tác nội bộ, không cần cấp thêm permission tương ứng.
4. Contributor nhận `khoa` từ nhiệm vụ Thư ký hợp lệ. Kiểm nhiệm vụ riêng vẫn phân biệt Thư ký với Trưởng khoa khi role `khoa` có hợp ba quyền trong catalog.
5. `V141__shcn_secretary_authz_permission.sql` chỉ thêm catalog/ceiling/template. Không tạo tài khoản hoặc gán người dùng. Giữ permission đã tắt/template đã bị bỏ. Có guard yêu cầu V135–V140 trước V141, tránh chạy trực tiếp trên nhánh còn V134 rồi bỏ qua migration của main.
6. Báo cáo khoa dùng trạng thái đã nạp lại trong cùng giao dịch sau ghi PDF, enqueue ký và đối soát. Giữ xác thực/quyền/CAS ở đầu mỗi giai đoạn, tránh gọi Auth `REQUIRES_NEW` khi giao dịch ghi chưa commit. Giao diện có thông báo timeout tiếng Việt và đọc lại trạng thái, không tự gửi lại ký.

## Tài khoản owner đã duyệt cho mô phỏng

Tất cả là tài khoản cán bộ đang có. Danh sách này không xác nhận họ thực tế là Thư ký khoa. Giữ nguyên mật khẩu và chức vụ SIS.

| Khoa | Họ tên | Username |
| --- | --- | --- |
| Cơ khí | Nguyễn Thị Bích Ngọc | `11317` |
| Công nghệ Thông tin | Hoàng Thị Hương | `10222` |
| Cơ khí Giao thông và Năng lượng | Nguyễn Văn Thiên Ân | `10046` |
| Điện | Đỗ Thị Thu Thảo | `11280` |
| Điện tử và Trí tuệ nhân tạo | Nguyễn Văn Cường | `10106` |
| Hóa, Môi trường và Khoa học sự sống | Nguyễn Phước Quý An | `10043` |
| Xây dựng | Hồ Anh Dung | `10966` |
| Quản lý dự án và Công nghiệp | Hồ Thị Kiều Oanh | `10050` |
| Kiến trúc | Trương Phan Thiên An | `10045` |

Đã chạy `Configure-SecretaryDev.ps1 -Action plan` trên SQL Server thật, xác minh đủ chín tài khoản/đơn vị; V141 chưa áp dụng, chưa có file bật mô phỏng. File bằng chứng không chứa mật khẩu/token nằm ở `target/secretary-dev-plan.json`.

## Các bước owner thực hiện sau bàn giao

Tại `G:\26-27\PBL6-CTSV\ctsv`, bảo toàn working tree rồi đồng bộ main theo quy trình nhóm. Main đã được fetch/đối chiếu có V135–V140. Kiểm lại phiên bản migration nếu main phát sinh thêm phiên bản mới trước lúc tích hợp. Không sửa V127/V141 nếu chúng đã được áp dụng vào DB. Sao lưu DB trước khi nâng theo runbook chung.

Sau khi source đã có đủ migration của main và V141:

```powershell
.\dev.ps1 stop
.\dev.ps1 migrate
pwsh -NoProfile -File .\tools\dev\shcn\Configure-SecretaryDev.ps1 -Action plan
pwsh -NoProfile -File .\tools\dev\shcn\Configure-SecretaryDev.ps1 -Action apply
.\dev.ps1 start
pwsh -NoProfile -File .\tools\dev\shcn\Configure-SecretaryDev.ps1 -Action status
```

`apply` chỉ tạo `.local/shcn-secretaries.dev.json` và thêm hai cấu hình `ctsv.shcn.secretary.dev.enabled`, `ctsv.shcn.secretary.dev.assignments-file` vào **`shcn.settings.json`** hiện có của DEV. File này được profile DEV import và giữ qua các lần build/start; không ghi vào `application-dev.properties` do launcher tự sinh. Công cụ sao lưu cấu hình trước khi sửa, không ghi DB. Mặc định hiệu lực 90 ngày tính từ lần bật đầu, có thể truyền `-Until '2027-03-31T23:59:59+07:00'` ở lần tạo đầu. Chạy lại giữ nguyên thời hạn và danh sách, không tự gia hạn hoặc khôi phục mapping đã bị thu hồi. Có thay đổi/thu hồi thì dừng để người vận hành kiểm tra.

Để thu hồi một Thư ký, đặt `active=false` trong file ánh xạ. Có hiệu lực ở lần đọc backend tiếp theo; tải lại quyền/menu để đồng bộ giao diện. Để tắt toàn bộ mô phỏng, đặt khóa JSON `"ctsv.shcn.secretary.dev.enabled": false` trong `shcn.settings.json` rồi khởi động lại. Công cụ không tự bật lại khi phát hiện cấu hình đã tắt rõ ràng.

Sau bật, đăng nhập một tài khoản trong bảng và kiểm hai menu **Biên bản cấp lớp**, **Báo cáo tổng hợp Khoa** theo nhiệm vụ. Quyền khác người đó đang có vẫn tuân theo nhiệm vụ riêng. Kiểm cùng khoa thành công, đổi `maKhoa`/ID sang khoa khác bị chặn, và tài khoản chỉ làm Thư ký không thấy phân công GVCN hoặc ký bước Trưởng khoa.

## Kiểm chứng đã chạy

| Thực thi | Kết quả | Mức thật/giả |
| --- | --- | --- |
| `mvn -o -B "-Dtest=pbl6.ctsv.shcn.**.*Test" test`, JDK 21 / Maven 3.9.16 | **1.307 PASS**, 0 fail/error/skip | Unit/mock, contract, MockMvc. Không thay cho SQL/CA thật |
| `node --test tests/shcn*.test.mjs` tại `frontend` | **357 PASS**, 0 fail/skip | Model/menu/React tests |
| `npm run build` tại `frontend` | PASS | TypeScript/Vite. Có cảnh báo bundle lớn đã có của dự án |
| `pwsh -NoProfile -File tools/dev/shcn/SecretaryDev.Tests.ps1` | **12 PASS** | Kiểm bảo toàn cấu hình, idempotency, duplicate/path, thu hồi/hết hạn bằng dữ liệu trong bộ nhớ; không DB/file writes |
| `Configure-SecretaryDev.ps1 -Action plan` | PASS, 9 tài khoản đúng khoa | SQL chỉ đọc thật trên `DEV2022/ctsv_dev` |

TDD có bằng chứng đỏ trước sửa: `secretary-access-red.log` tái hiện hai thiếu sót của policy; `secretary-signing-red-and-policy.log` tái hiện hai lần Auth sau ghi. Kiểm UI đỏ có hai ca mới thất bại trước khi bổ sung permission vào discovery và thông báo timeout. Một lượt hồi quy phát hiện hai ca kiểm còn giả định quyền IAM Thư ký cũ; đã đổi fixture sang nhiệm vụ/quyền canonical được owner duyệt, giữ kiểm Trưởng khoa không có đọc toàn khoa và kiêm nhiệm độc lập. Lượt cuối toàn bộ 1.307 ca đạt, không bỏ assertion để che lỗi. Các log nằm trong `target/secretary-*.log`.

## Phần chưa được xác minh

- Migration V141 chưa chạy trên SQL Server, chưa kiểm Flyway/schema sau nâng DB. Test catalog hiện kiểm guard/nội dung hợp đồng, không chứng minh SQL thực thi.
- Chưa bật nguồn giả lập trong launcher, chưa chạy HTTPS/Chrome thật với permission mới hoặc ký hai bước qua CA trong lượt này. Cần thực hiện sau owner migrate và bật cấu hình.
- Không tạo/reset DB test, không seed báo cáo hoặc hoàn tất biên bản thay người dùng. Lần rà dữ liệu có 396 lớp của đợt 10071 và một biên bản hoàn tất. Quyền đúng chưa làm báo cáo đủ điều kiện nếu khoa chưa đủ 100% biên bản hoàn tất.
- Nguồn phân công thực tế và nghiệm thu độc lập/UAT còn ở giai đoạn sau. [Kế hoạch và acceptance SK-01–SK-08](plans/2026-12-27-secretary-dev-authz.md).
