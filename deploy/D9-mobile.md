# Android ARM64 cho bản bảo vệ

Dùng APK đã ký cho đúng bản phát hành. Mở ứng dụng, nhập mật khẩu chung và thông tin tài khoản CTSV. Vé truy cập chỉ nằm trong bộ nhớ. Khi hết hạn, đóng ứng dụng và đăng nhập lại. Không đưa mật khẩu vào APK.

## Dựng lại khi được giao

Chạy trong PowerShell 7 từ gốc CTSV với JDK 21, Android SDK, cache build và khóa ký nội bộ đã cấp. Dùng thư mục mới cho mỗi lần dựng. Hai lệnh phải dùng cùng đường dẫn và cùng cờ Aws.

```powershell
$build = 'D:\ctsv-d6-defense'
.\mobile\tools\build-deploy.ps1 -BuildRoot $build -Aws
.\mobile\tools\sign-deploy.ps1 -BuildRoot $build -Aws
```

Cờ Aws chọn https://ctsvdut.duckdns.org cho cả API và origin, dùng kho CA hệ thống. Không nhúng CA local. Bỏ cờ này sẽ chọn môi trường D5. Không tạo khóa mới để cập nhật ứng dụng đã cài. Đối chiếu SHA-256, chữ ký và zipalign trước khi giao.

## Kiểm thiết bị

Trên Android ARM64, tắt Wi-Fi để thử dữ liệu di động. Kiểm tra từ chối khi thiếu mật khẩu chung, đăng nhập đúng, đọc đúng quyền, đăng xuất và mở lại. Không dùng Metro hoặc ADB reverse. Ghi rõ phiên bản Android và kết quả. Build đạt chưa thay cho nghiệm thu trên điện thoại.
