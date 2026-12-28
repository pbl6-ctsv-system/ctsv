# Demo SHCN HK2 năm 2025–2026

Dùng nội bộ trên máy DEV được phép dùng dữ liệu SIS. Không đưa ZIP hoặc JSON lên Git. Gói chứa mã cán bộ, lớp và lịch. Không có mật khẩu nguồn, nội dung biên bản thật, PDF hay khóa ký.

## Trước khi chạy

- Máy nhận dùng đúng checkout CTSV có V141 và cấu hình bật SHCN, SQL Server localhost\DEV2022, DB ctsv_dev do người chạy sở hữu. Chạy quy trình DEV chung và đăng nhập được. Kiểm tra API /api/shcn/lich-cua-toi/quyen không còn trả 404.
- Đã đồng bộ đủ 27 tài nguyên từ DEV-SIS-SYNC cùng bộ SIS gốc, epoch 8d562d07-9e01-433e-819c-f811e843857b. Công cụ kiểm tra cả phiên bản đồng bộ, danh mục quyền và 396 lớp theo SemesterRosterSql. Nếu khác bộ nguồn thì dừng để rà soát. Không sửa epoch hoặc tắt điều kiện bảo vệ.
- Dùng PowerShell 7 trong thư mục ctsv. Backend DEV đang chạy trên 8443, FE 5173, HTTPS đã được tin cậy. Sao lưu ctsv_dev trước khi apply. SQL Server cần ghi được backup vào target/shcn-full2520-20261227 khi chạy Full. Bản backup tự động của bước Full được tạo sau khi đã có lịch.
- Giải nén đúng cấp thư mục để script tìm được dự án. Nếu đã giải nén thì bỏ qua lệnh Expand-Archive.

~~~powershell
Expand-Archive "$HOME\Downloads\SHCN-Demo-2520.zip" -DestinationPath .\target\demo2520
$dir = '.\target\demo2520\shcn'
& "$dir\Seed-ShcnDemo.ps1" -Action plan
~~~

existingWork=true nghĩa là đã có dữ liệu SHCN ngoài gói trong phạm vi năm hoặc kỳ. Không chạy apply, không xóa dữ liệu. Các số đếm chỉ phản ánh đợt demo. Nếu thiếu tài khoản, xem số lượng dự kiến trước khi tạo.

~~~powershell
& "$dir\Provision-SisAccounts.ps1" -Action plan
~~~

## Chọn cách chạy

Nếu máy đã có tài khoản, phân quyền và cấu hình Thư ký, chỉ cần lệnh này.

~~~powershell
& "$dir\Seed-ShcnDemo.ps1" -Action apply -Stage Full
~~~

Với máy mới, chỉ dùng những cờ tùy chọn được người quản lý máy DEV cho phép.

- -ProvisionAccounts tạo tài khoản cho **tất cả hồ sơ cán bộ và sinh viên SIS đủ điều kiện**, có thể gần 20.000, dùng API quản trị. Không dùng lại mật khẩu máy nguồn. Bỏ cờ này nếu đã có tài khoản.
- -GrantManagement dùng API Authz cấp 3 Chuyên viên, 2 Phó phòng, 4 BGH đã duyệt trong SHCN. Giữ phân quyền cũ, dừng nếu danh sách lệch.
- -ConfigureSecretaries ghi cấu hình giả lập 9 Thư ký theo khoa tại máy nhận, mặc định 90 ngày. Khởi động lại backend để nạp cấu hình.

~~~powershell
& "$dir\Seed-ShcnDemo.ps1" -Action apply -Stage Full -ProvisionAccounts -GrantManagement -ConfigureSecretaries
# Khi apply thành công
.\dev.ps1 stop
.\dev.ps1 start
& "$dir\Seed-ShcnDemo.ps1" -Action status
~~~

Để đăng nhập bằng tài khoản mới tạo trên chính máy này, chủ máy xem mật khẩu khởi tạo của từng người tại máy, không chia sẻ màn hình hay gửi log có mật khẩu.

~~~powershell
& "$dir\Get-SisDevCredential.ps1" -Username 11088 -Reveal
~~~

## Các mốc demo

| Stage | Kết quả |
|---|---|
| Assignments | 9 bản khoa, 396 phân công và bản tổng hợp mô phỏng có hiệu lực |
| Published | Thêm đợt [DEMO] SHCN đợt 2, mẫu khóa, 396 lịch đã phát hành để thao tác biên bản |
| Full | Thêm 396 biên bản hoàn tất, 9 báo cáo đã gửi, 791 kiến nghị gốc |

Có thể tiến dần từ Assignments tới Published rồi Full khi dữ liệu chưa bị thay đổi. Không hạ mốc hoặc ghi đè các biên bản đã thao tác. Nếu cần demo từ Lớp trưởng thì dừng ở Published. Nếu cần duyệt kiến nghị thì chọn Full từ đầu. Chạy status để lấy ID thật trên máy nhận. Không dùng ID của máy gửi.

Từng bước tài khoản, quyền, cấu hình, phân công/lịch và biên bản/báo cáo được xử lý riêng. Nếu lỗi giữa chừng, bước trước có thể đã lưu. Đọc status và thông báo lỗi trước khi chạy tiếp. Không chạy song song, không tự xóa dữ liệu. studentsWithoutUserLink là số sinh viên chưa liên kết người dùng trong kỳ, không đồng nghĩa tất cả đủ điều kiện tạo tài khoản.

Trạng thái duyệt/ký/phát hành là dữ liệu mô phỏng. Không gọi CA, không ghi hộp thư, không phục dựng PDF và không sao chép nội dung biên bản thật. Tên, mã sinh viên và sĩ số được lấy từ SIS máy nhận. Với lớp thiếu Lớp trưởng hợp lệ, đại diện mô phỏng không được cấp quyền Lớp trưởng. Không sử dụng gói này để kiểm thử xác thực chữ ký hay thông báo.
