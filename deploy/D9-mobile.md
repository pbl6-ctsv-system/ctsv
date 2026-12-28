# D9 · Kiểm trước khi phát hành APK

Từ `ctsv/deploy` với Node 24.12.0, chạy kiểm thử ngoại tuyến bằng `node --test scripts/test-d9-mobile.test.mjs`. Bộ thử chỉ dùng fixture, không nạp dotenv hay gọi mạng.

## Trước khi build

Chờ chốt tên miền, DNS và chứng thư công khai. Trong một phiên PowerShell riêng, lấy đúng giá trị WEB_HOST do người vận hành xác nhận. Dùng tên miền chữ thường, không kèm giao thức, cổng hoặc đường dẫn.

```powershell
$env:WEB_HOST=Read-Host 'WEB_HOST đã duyệt'
$env:EXPO_PUBLIC_CTSV_API="https://$env:WEB_HOST"
$env:EXPO_PUBLIC_CTSV_ORIGIN=$env:EXPO_PUBLIC_CTSV_API
$env:EXPO_NO_DOTENV='1'
node scripts/test-d9-mobile.mjs
if ($LASTEXITCODE) {throw 'Dừng trước build'}
```

Bước này kiểm cú pháp và sự trùng khớp của hai origin. Cần xác minh riêng quyền quản lý domain, địa chỉ phân giải và chuỗi tin cậy HTTPS trên điện thoại.

[Build D6](../mobile/tools/build-deploy.ps1) ghi đè hai biến origin. [Cấu hình Android D6](../mobile/tools/deploy.mjs) yêu cầu CA D5 và [script ký D6](../mobile/tools/sign-deploy.ps1) kiểm chính CA đó. Vì vậy đổi biến shell chưa tạo được APK D9. Giữ APK D6 cho môi trường local tương ứng. Khi được giao build D9, dùng thư mục mới, giữ [manifest release](../mobile/tools/demo.mjs) và [chính sách HTTPS hệ thống](scripts/test-d9-mobile.mjs) trong res/xml/ctsv_network.xml. Không đóng gói chứng thư D5. Giữ package vn.dut.ctsv.mobile.deploy, ARM64 và ký bằng khóa được duyệt ngoài Git.

## Sau khi có bản build

Trong cùng phiên, đặt `$release` là thư mục android/app/src/release sinh ra khi build và `$extracted` là thư mục giải nén riêng từ chính APK ứng viên. Chạy `node scripts/test-d9-mobile.mjs $release $extracted`. Kiểm mã thoát trước bước tiếp theo.

Phép kiểm so mẫu XML nguồn, tên tệp và chuỗi nhận dạng trong bundle. Nó không giải mã toàn bộ Hermes hoặc XML nhị phân. Vẫn cần kiểm manifest và network policy đã biên dịch, xác minh chữ ký, package, ABI, cờ debuggable và hash APK. Kiểm đăng nhập, làm mới phiên, phân quyền, chống truy cập chéo và tệp qua Wi-Fi và dữ liệu di động trên thiết bị thật, không Metro hoặc ADB reverse. Ghi riêng bằng chứng DEP-094 và giữ bí mật khóa ký.
