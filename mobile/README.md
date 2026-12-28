# CTSV Mobile · Android DEV

Ứng dụng cho sinh viên và lớp trưởng. Hướng dẫn này dùng cho Windows và máy ảo Android x86_64. Mỗi thành viên tự build bằng cấu hình DEV của máy mình.

## 1. Cài công cụ trên Windows

Dùng PowerShell 7, Node.js 24, npm 11 và **một JDK 21 cho cả Backend và Mobile**. Có thể cài Android Studio và SDK ở hai ổ khác nhau. Trong Android Studio, mở SDK Manager và bật **Show Package Details** để chọn phiên bản. Bộ công cụ đã dùng cho máy ảo x86_64 gồm

- **SDK Platforms** · Android SDK Platform 37 và system image Google Play x86_64 API 37.
- **SDK Tools** · Platform-Tools, Emulator, Command-line Tools (latest), Build-Tools 37.0.0 và 36.0.0, NDK (Side by side) 27.1.12297006, CMake 3.22.1.
- **Device Manager** · Tạo máy ảo x86_64 với image đã tải. Có thể bắt đầu với 4 CPU và 4 GB RAM nếu máy đủ tài nguyên.

Trong **Environment Variables → User variables**, đặt `JAVA_HOME` trỏ tới thư mục JDK 21 chứa `bin\javac.exe` và `ANDROID_HOME` trỏ tới **Android SDK Location** trong SDK Manager. Trong **Path** của cùng người dùng, thêm từng dòng còn thiếu.

```text
%JAVA_HOME%\bin
%ANDROID_HOME%\platform-tools
%ANDROID_HOME%\emulator
%ANDROID_HOME%\cmdline-tools\latest\bin
```

Mở lại PowerShell. Kiểm tra cả Java trên Path và JDK mà script sẽ dùng. Nếu kết quả khác nhau, dùng `where.exe java` để tìm mục Path đang được ưu tiên.

```powershell
node -v
npm.cmd -v
java -version
& "$env:JAVA_HOME\bin\javac.exe" -version
adb version
emulator -list-avds
```

## 2. Kiểm tra mã nguồn

Từ thư mục `ctsv/mobile`, dùng Node.js 24 và npm 11. Các lệnh sau chạy độc lập với Backend và database. `npm ci` cài lại phụ thuộc theo lockfile.

```powershell
npm.cmd ci
npm.cmd test
npm.cmd run typecheck
```

## 3. Chuẩn bị môi trường tích hợp

- **Backend** · Trên máy mới, hoàn tất [thiết lập DEV của nhóm](../docs/shared/team-handover-p00-p04/README.md) trước khi build APK. Cần dữ liệu SYNC hợp lệ và tài khoản thử nghiệm đúng vai trò để đăng nhập.
- **Phiên bản** · Đối chiếu migration trong checkout với lịch sử Flyway trước khi chạy. Nếu database mới hơn mã nguồn, dừng và dùng bản tích hợp có đủ migration. Không reset, repair hay hạ database để chạy nhánh cũ.
- **Launcher** · Khởi động Đào tạo theo quy trình DEV của nhóm, sau đó dùng `.\dev.ps1 start -EnableSync` ở gốc CTSV nếu chưa chạy. Dùng `.\dev.ps1 status` để xác nhận cổng BE và FE. Dùng cùng checkout CTSV cho launcher và Mobile.
- **Android** · Khởi động máy ảo trong Device Manager và chờ đến màn hình chính.
- **HTTPS** · [Công cụ chuẩn bị DEV](tools/prepare-dev.mjs) đọc cấu hình và chứng thư công khai của launcher theo đường dẫn checkout. Nếu thiếu cấu hình, hoàn tất thiết lập launcher trên máy này. Không sao chép cấu hình, chứng thư hay khóa của thành viên khác.

Từ đây chạy PowerShell tại `ctsv/mobile`. Giữ cùng terminal cho các bước bên dưới. Thay hai giá trị ví dụ theo kết quả thực tế. Cổng BE dùng cho API, cổng FE được công cụ đọc làm Origin.

```powershell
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

## 4. Chọn cách chạy

Dùng [build-dev.ps1](tools/build-dev.ps1) cho cả hai bản. Lệnh này chạy Expo prebuild, chuẩn bị HTTPS và nạp [jdk21.gradle](tools/jdk21.gradle) riêng cho lần build. Gradle dùng JDK 21 trong `JAVA_HOME`, tắt tự tìm và tải thêm JDK. Các module Android yêu cầu trình biên dịch 17 vẫn giữ đích bytecode JVM 17 cho Java và Kotlin. Không cần cài thêm JDK 17.

Chạy trực tiếp `npm run android`, `gradlew` hoặc nút Run trong Android Studio sẽ bỏ qua một phần quy trình trên. Khi nâng Expo hoặc React Native, kiểm tra lại cả Debug và Demo.

Chọn đường dẫn ngắn, tuyệt đối, chưa tồn tại, ngoài repo và có quyền ghi. Ví dụ bên dưới dùng ổ D, hãy thay bằng ổ phù hợp. Mỗi lần build dùng thư mục mới. Script tự cài phụ thuộc tại đó. Lần đầu cần Internet để tải gói npm và Gradle. Chỉ cài APK khi thấy `BUILD SUCCESSFUL`.

### Xem bản demo độc lập với Metro

```powershell
$build = 'D:\ctsv-demo-01'
.\tools\build-dev.ps1 -Demo -BuildRoot $build
adb -s $serial install -r "$build\android\app\build\outputs\apk\demo\app-demo.apk"
```

Mở **CTSV DUT · DEV**. Bản này dùng chữ ký debug, có sẵn JavaScript và vẫn cần Backend DEV cùng ánh xạ ADB. Build lại để nhận thay đổi mã nguồn, cổng hoặc chứng thư.

### Phát triển với Metro

Hoàn tất mục 2 trước. Dùng cổng Metro 8081 còn trống. Cài bản debug sau khi build thành công.

```powershell
$build = 'D:\ctsv-dev-01'
.\tools\build-dev.ps1 -BuildRoot $build
adb -s $serial install -r "$build\android\app\build\outputs\apk\debug\app-debug.apk"
adb -s $serial reverse tcp:8081 tcp:8081
npm.cmd start -- --port 8081
```

Mở bản phát triển và kết nối Metro tại `http://127.0.0.1:8081` trên máy ảo. Sửa TypeScript ở checkout gốc. Build lại nếu đổi phụ thuộc native, plugin, manifest hoặc chứng thư. Thư mục `android/` do Expo sinh ra.

Nếu Android hỏi quyền truy cập mạng cục bộ cho CTSV, chọn **Allow** để kết nối DEV. Khi chạy lại với APK đã cài, kiểm tra Backend và ánh xạ ADB ở mục 3. Với Debug, khôi phục thêm ánh xạ 8081 và chạy lại Metro từ `ctsv/mobile`. Nếu đổi cổng DEV hoặc chứng thư, build và cài lại APK rồi khởi động lại Metro.

## 5. Kiểm tra và kết thúc phiên

1. Đăng nhập bằng tài khoản DEV được cấp, đối chiếu menu và dữ liệu theo quyền. Kiểm tra phiếu cá nhân với sinh viên và danh sách lớp với lớp trưởng. Không xác nhận phiếu chỉ để thử kết nối.
2. Đưa ứng dụng về nền, mở lại, kiểm tra phiên rồi đăng xuất. Nếu mất kết nối sau khi khởi động lại AVD, kiểm tra `adb reverse --list` trên đúng thiết bị. Nếu đăng nhập bị từ chối, đối chiếu cổng FE, BE và chứng thư của checkout đã build.
3. Dừng Metro bằng Ctrl+C nếu đang chạy. Chỉ gỡ những ánh xạ do phiên này tạo.

```powershell
# Chỉ dùng dòng đầu nếu đã tạo ánh xạ Metro.
adb -s $serial reverse --remove tcp:8081
adb -s $serial reverse --remove "tcp:$bePort"
```

Khi bàn giao, giữ `package-lock.json`, mã nguồn, tài nguyên, công cụ và test trong Git. Không đưa APK, thư mục build, `node_modules`, cấu hình cá nhân, chứng thư hoặc khóa ký vào Git.

## APK Deploy D6 cho Android ARM64

Chạy PowerShell 7.4+ từ thư mục mobile trên máy D5 đã có JDK 21, Android SDK, cache npm và Gradle 9.4.1. Quy trình dùng thư mục mới ngoài Git. Chọn tên khác theo mẫu dưới đây khi build lại.

```powershell
$build='D:\ctsv-d6-build'
./tools/build-deploy.ps1 -BuildRoot $build
./tools/sign-deploy.ps1 -BuildRoot $build
```

Lần đầu khi đã có phê duyệt tạo khóa riêng, thêm `-CreateSigningKey` vào lệnh ký. Giữ thư mục `D:\PBL6-Deployment\d6-signing` ngoài Git, giới hạn quyền đọc cho tài khoản tạo khóa. Các lần sau dùng lại khóa. Chỉ chuyển tệp `ctsv-d6-arm64.apk` trong thư mục build khi có quyền.

Biến thể `vn.dut.ctsv.mobile.deploy` đóng gói bundle và chứng thư CA công khai từ D5. API và Origin cùng dùng `https://ctsv.home.arpa`. Khi thay CA cần build lại. Tên này hiện chỉ phân giải trong mạng máy khách Docker. Kiểm trên điện thoại thật cần DNS, truy cập HTTPS từ LAN và phê duyệt riêng. Không dùng Metro hay ADB reverse cho phép kiểm đó.
