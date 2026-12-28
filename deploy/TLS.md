# Chứng thư và truststore

Mỗi môi trường dùng thư mục runtime riêng ngoài cả hai checkout. Người phụ trách triển khai quản lý DNS, cấp chứng thư, kiểm fingerprint CA qua kênh quản trị và giới hạn quyền đọc theo dịch vụ. Không đưa khóa, mật khẩu hoặc tệp runtime vào Git, build context và log.

| Đích | Tên DNS bắt buộc trong SAN | Phân phối |
|---|---|---|
| SQL Local | `sqlserver` | Chỉ SQL nhận `sqlserver.crt` và `sqlserver.key`. CTSV và provider Đào tạo khi chạy nhận `sql-trust.p12` chứa CA của SQL |
| Đào tạo tại Integration | `daotao-api` | Chỉ provider nhận `daotao-api.crt` và `daotao-api.key`. Chỉ CTSV Integration nhận `sis-trust.p12` chứa CA nguồn |
| Web Local | `ctsv.home.arpa` | DNS LAN trỏ tới IP máy chạy Caddy. Cấp cho thiết bị thử nghiệm bản công khai CA Caddy của đúng project khi được duyệt |
| SQL AWS | `sql.ctsv.internal` | DNS riêng trỏ tới IP riêng EC2-02. Máy SQL giữ cặp khóa và chứng thư riêng cho AWS. CTSV trên EC2-01 chỉ nhận truststore SQL của AWS |
| Web AWS | Tên miền công khai đã duyệt | Caddy trên EC2-01 quản lý chứng thư ACME |

Gắn tệp khóa, chứng thư và truststore chỉ đọc. Giữ khóa ký CA nội bộ ngoài container ứng dụng. Dùng `sql-ca.crt` và `sis-ca.crt` đã kiểm nguồn gốc để tạo truststore PKCS12 riêng bằng `keytool -importcert` với mật khẩu nhập tương tác. Dùng `keytool -list` để đối chiếu fingerprint, chỉ cho phép mục `trustedCertEntry` dự kiến. Không cấp CA nguồn, truststore SIS hoặc bí mật Đào tạo cho Standalone và AWS.

## Kiểm trước triển khai

Từ `deploy/`, dùng PowerShell 7.4+ và OpenSSL 3. Lệnh đầu tạo chứng thư mô phỏng trong thời gian chạy, không cài CA. Các lệnh sau yêu cầu tệp PEM thật của đích tương ứng. Nếu có CA trung gian, thêm `-Intermediates` với đường dẫn chuỗi trung gian PEM.

```powershell
./scripts/test-tls.ps1 -SelfTest

# Chọn thư mục runtime Local ngoài checkout
$dir = (Get-Item -LiteralPath (Read-Host 'Thư mục runtime')).FullName
./scripts/test-tls.ps1 -Certificate "$dir/sqlserver.crt" -CaFile "$dir/sql-ca.crt" -DnsName sqlserver

# Chỉ Integration
./scripts/test-tls.ps1 -Certificate "$dir/daotao-api.crt" -CaFile "$dir/sis-ca.crt" -DnsName daotao-api
```

Phép kiểm ngoại tuyến xác minh DNS SAN chính xác, chuỗi tin cậy, hạn dùng và mục đích máy chủ. Dừng nếu lệnh lỗi. Tại AWS chạy lại phép kiểm SQL trên chứng thư AWS với `-DnsName sql.ctsv.internal`. Từ EC2-01, so kết quả `getent ahostsv4 sql.ctsv.internal` với IP riêng EC2-02 đã cấp. Cấu hình JDBC đúng tên DNS, kiểm xác thực TLS bằng JDBC và thử lại với sai tên hoặc sai CA trước khi tiếp nhận lưu lượng. Khi chưa cấp EC2, chưa thể xác minh DNS riêng thực tế.

Kiểm HTTPS từ client thật qua LAN và kiểm provider từ CTSV qua TLS ở giai đoạn tích hợp. Không suy ra DNS, nội dung truststore, cặp khóa hoặc kết nối của ứng dụng từ kết quả kiểm ngoại tuyến.

## Gia hạn và khôi phục

1. Kiểm hạn dùng trước mỗi phiên phát hành. Cấp lại chứng thư nội bộ trước khi hết hạn và khi đổi hostname. Nếu đổi CA, bổ sung CA mới vào truststore của đúng client trước khi thay chứng thư máy chủ.
2. Kiểm SAN, chuỗi và fingerprint. Thay tệp có kiểm soát, tạo lại container liên quan để đọc mount mới và kiểm kết nối thực. Giữ bộ cũ ở vùng bảo vệ để quay lui. Chỉ gỡ CA cũ sau khi mọi client đã chuyển thành công.
3. Bảo toàn và sao lưu có bảo vệ hai volume Caddy `/data` và `/config` riêng theo project. Caddy tự quản lý gia hạn. Kiểm lại fingerprint CA Local sau restore trước khi mở truy cập. Không chép khóa CA giữa các môi trường. Gỡ tin cậy CA thử nghiệm khỏi thiết bị sau phiên khi không còn dùng.
