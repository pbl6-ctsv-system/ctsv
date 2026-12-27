# CTSV Mobile · Android DEV

Ứng dụng cho sinh viên và lớp trưởng. Hướng dẫn này dùng cho Windows và máy ảo Android x86_64. Mỗi thành viên tự build bằng cấu hình DEV của máy mình.

## 1. Kiểm tra mã nguồn

Từ thư mục `ctsv/mobile`, dùng Node.js 24 và npm 11. Các lệnh sau chạy độc lập với Backend và database. `npm ci` cài lại phụ thuộc theo lockfile.

```powershell
npm.cmd ci
npm.cmd test
npm.cmd run typecheck
```

## 2. Chuẩn bị môi trường tích hợp

- **Backend** · Dùng JDK 21 trong terminal riêng. Cần có môi trường DEV đã được nhóm cấu hình, có dữ liệu SYNC hợp lệ và tài khoản thử nghiệm đúng vai trò.
- **Phiên bản** · Đối chiếu migration trong checkout với lịch sử Flyway trước khi chạy. Nếu database đã lên V140 mà mã nguồn mới đến V139, dừng và dùng bản tích hợp có đủ migration. Không reset, repair hay hạ database để chạy nhánh cũ.
- **Launcher** · Khởi động Đào tạo theo quy trình DEV của nhóm, sau đó dùng `.\dev.ps1 start -EnableSync` ở gốc CTSV nếu chưa chạy. Dùng `.\dev.ps1 status` để xác nhận cổng BE và FE. Dùng cùng checkout CTSV cho launcher và Mobile.
- **Android** · Dùng terminal riêng với `JAVA_HOME` trỏ tới JDK 17, `ANDROID_HOME` trỏ tới Android SDK, có SDK Platform 37 và `adb` trên PATH. Mở một AVD x86_64 API 36, chờ khởi động xong.
- **HTTPS** · [Công cụ chuẩn bị DEV](tools/prepare-dev.mjs) đọc cấu hình và chứng thư công khai của launcher theo đường dẫn checkout. Nếu thiếu cấu hình, hoàn tất thiết lập launcher trên máy này. Không sao chép cấu hình, chứng thư hay khóa của thành viên khác.

Từ đây chạy PowerShell tại `ctsv/mobile`. Giữ cùng terminal cho các bước bên dưới. Thay hai giá trị ví dụ theo kết quả thực tế. Cổng BE dùng cho API, cổng FE được công cụ đọc làm Origin.

```powershell
java -version
adb devices
$serial = 'emulator-5554'
$bePort = 8443
adb -s $serial shell getprop sys.boot_completed
adb -s $serial reverse --list
```

Chờ `sys.boot_completed` trả về `1`. Chỉ tạo ánh xạ còn thiếu. Nếu đã có ánh xạ khác đích, kiểm tra phiên đang sử dụng trước khi tiếp tục.

```powershell
adb -s $serial reverse "tcp:$bePort" "tcp:$bePort"
```

## 3. Chọn cách chạy

### Xem bản demo độc lập với Metro

[Build DEV](tools/build-dev.ps1) yêu cầu đường dẫn mới, chưa tồn tại, đủ ngắn và nằm ngoài repo. Script tự cài phụ thuộc trong thư mục build. Chỉ cài APK khi Gradle thành công.

```powershell
$build = Join-Path $env:TEMP ("ctsv-demo-" + [guid]::NewGuid().ToString('N').Substring(0,8))
.\tools\build-dev.ps1 -Demo -BuildRoot $build
adb -s $serial install -r "$build\android\app\build\outputs\apk\demo\app-demo.apk"
```

Mở **CTSV DUT · DEV**. Bản này dùng chữ ký debug, có sẵn JavaScript và vẫn cần Backend DEV cùng ánh xạ ADB. Build lại để nhận thay đổi mã nguồn, cổng hoặc chứng thư.

### Phát triển với Metro

Hoàn tất mục 1 trước. Dùng cổng Metro 8081 còn trống. Cài bản debug sau khi build thành công.

```powershell
$build = Join-Path $env:TEMP ("ctsv-dev-" + [guid]::NewGuid().ToString('N').Substring(0,8))
.\tools\build-dev.ps1 -BuildRoot $build
adb -s $serial install -r "$build\android\app\build\outputs\apk\debug\app-debug.apk"
adb -s $serial reverse tcp:8081 tcp:8081
npm.cmd start -- --port 8081
```

Mở bản phát triển và kết nối Metro tại `http://127.0.0.1:8081` trên máy ảo. Sửa TypeScript ở checkout gốc. Build lại nếu đổi phụ thuộc native, plugin, manifest hoặc chứng thư. Thư mục `android/` do Expo sinh ra.

## 4. Kiểm tra và kết thúc phiên

1. Đăng nhập bằng tài khoản DEV được cấp, đối chiếu menu và dữ liệu theo quyền. Kiểm tra phiếu cá nhân với sinh viên và danh sách lớp với lớp trưởng. Không xác nhận phiếu chỉ để thử kết nối.
2. Đưa ứng dụng về nền, mở lại, kiểm tra phiên rồi đăng xuất. Nếu mất kết nối sau khi khởi động lại AVD, kiểm tra `adb reverse --list` trên đúng thiết bị. Nếu đăng nhập bị từ chối, đối chiếu cổng FE, BE và chứng thư của checkout đã build.
3. Dừng Metro bằng Ctrl+C nếu đang chạy. Chỉ gỡ những ánh xạ do phiên này tạo.

```powershell
# Chỉ dùng dòng đầu nếu đã tạo ánh xạ Metro.
adb -s $serial reverse --remove tcp:8081
adb -s $serial reverse --remove "tcp:$bePort"
```

Khi bàn giao, giữ `package-lock.json`, mã nguồn, tài nguyên, công cụ và test trong Git. Không đưa APK, thư mục build, `node_modules`, cấu hình cá nhân, chứng thư hoặc khóa ký vào Git.
