# Triển khai CTSV

**Bản bảo vệ** dùng [AWS Standalone](D9.md) và [APK ARM64](D9-mobile.md). Các bước D1–D8 bên dưới dành cho máy kiểm thử riêng. Không áp dụng các lệnh dựng local lên AWS.

## Diễn tập local

Chạy từ `ctsv/deploy/` trên nhánh `feature/deployment`. D1 kiểm cấu hình với Docker Compose 5.8.1. [D2 chạy riêng SQL Linux với dữ liệu giả](D2.md). [D3 chạy hai Backend theo profile deploy](D3.md). [D4 đồng bộ dữ liệu giả tại Integration](D4.md). [D5 chạy Web HTTPS trên loopback và mạng máy khách Docker](D5.md).

[D6 kiểm nghiệp vụ, PDF và APK Deploy](D6.md).
[D7 phục hồi cặp DB và diễn tập Standalone trên volume mới](D7.md).
[D8 kiểm CI, đóng gói và quay lui trên Standalone](D8.md).


## Kiểm tra không cần bí mật

Dùng PowerShell 7.4+, OpenSSL 3 và Bash (Git Bash trên Windows). Chạy từ shell sạch, không đặt trước các biến Compose hoặc biến trong [.env.example](.env.example).

```powershell
pwsh -NoProfile -File scripts/test-contexts.ps1
pwsh -NoProfile -File scripts/test-compose.ps1
pwsh -NoProfile -File scripts/test-tls.ps1 -SelfTest
```

```bash
bash scripts/test-runtime.sh
```

Test Compose chỉ sao chép các YAML cần thiết vào thư mục tạm và kiểm mô hình với dữ liệu giả. Test context kiểm tĩnh danh sách cho phép. Hai Backend dùng context gốc repo tương ứng, Web dùng `ctsv/frontend/`. Khi build Integration, tìm Đào tạo tại `../../daotao/` tính từ thư mục này. Dùng `-DaoTaoRoot` cho checkout khác hoặc `-CtsvOnly` khi chỉ có CTSV. Compose dùng image có sẵn nên không cần checkout nguồn trên máy phát hành.

## Tách cấu hình và dữ liệu

Mỗi đích dùng bản riêng của [.env.example](.env.example) ngoài Git. Đặt `RUNTIME_ROOT` thành đường dẫn tuyệt đối của đúng đích, dùng dấu / trên Windows. Cấp image đã duyệt theo dịch vụ, bỏ biến của dịch vụ vắng mặt. Không đặt bí mật trong tệp nội suy. Giữ cùng `AUTH_ISSUER` và `SOURCE_CODE` của bộ demo sau restore. Kiểm đủ binding. Thay khóa JWT và origin khi đổi đích.

| Đích | DEPLOY_PROJECT | Tệp theo thứ tự | Ghi chú |
|---|---|---|---|
| Integration | ctsv-integration | app, db, local | SQL_HOST=sqlserver. Với D4 thêm compose.d4.yaml sau local và dùng profile sync khi cần Đào tạo. Giữ SIS_SOURCE_EPOCH ổn định |
| Standalone | ctsv-standalone | app, db | SQL_HOST=sqlserver. Chỉ khôi phục ctsv_demo |
| EC2-01 | ctsv-app | app | SQL_HOST=sql.ctsv.internal, WEB_HOST là tên công khai |
| EC2-02 | ctsv-db | db và ánh xạ cổng từ stdin | Xác minh IP thuộc giao diện riêng của EC2-02 và Security Group chỉ cho phép EC2-01 |

Không đặt `COMPOSE_PROJECT_NAME` hoặc `-p` ghi đè tên. Chạy luân phiên hai project local vì cùng dùng 80/443. Caddy nối mạng web. CTSV nối web và data, không phụ thuộc provider lúc khởi động. Bridge cho phép kết nối đi. Trên EC2-02 giới hạn bằng subnet và Security Group. Volume SQL, Caddy, checkpoint và spool nằm trong từng project. Không dùng `down -v` khi chuyển chế độ. Dừng provider sau khi phiên hoàn tất. Provider dùng restart no, các dịch vụ khác dùng unless-stopped.

## Tệp runtime

Quản trị viên chỉ cấp quyền đọc tệp cho danh tính cần dùng. Mỗi dòng env có dạng `TÊN=giá_trị` UTF-8, LF, không bọc dấu nháy. Compose đọc raw, không chạy lệnh từ nội dung tệp. Biến tiến trình có thể được quản trị Docker xem. Không ghi nội dung vào log, không chia sẻ đầu ra inspect hay config đầy đủ. Tài khoản migration và backup cấp riêng cho nhiệm vụ tương ứng.

| Tệp | Dịch vụ nhận | Đầu vào |
|---|---|---|
| sqlserver.env | SQL | ACCEPT_EULA khi đã đồng ý điều khoản, MSSQL_SA_PASSWORD. Chỉ SQL nhận sqlserver.crt và sqlserver.key |
| ctsv.env | CTSV | SPRING_DATASOURCE_USERNAME và SPRING_DATASOURCE_PASSWORD cho ctsv_demo, CTSV_SQL_TRUST_PASSWORD. Riêng CTSV nhận jwt-private.pem, jwt-public.pem. Khi bật tích hợp cần CLOUDINARY_CLOUD_NAME, CLOUDINARY_API_KEY, CLOUDINARY_API_SECRET, CLOUDINARY_FOLDER, CLOUDINARY_FOLDER_MODE hoặc CA_DUT_URL, CA_DUT_CLIENT_ID, CA_DUT_CLIENT_SECRET theo dịch vụ |
| sync.env | CTSV Integration | CTSV_SYNC_SERVICEKEY, CTSV_SYNC_TRUSTPASSWORD và CTSV_SYNC_EXPECTEDINSTANCE=default@sqlserver. D4 dùng provider-d4.env riêng theo [hướng dẫn](D4.md) |
| daotao.env | Đào tạo Integration | SPRING_DATASOURCE_USERNAME và SPRING_DATASOURCE_PASSWORD riêng cho sis_demo, SQL_TRUST_PASSWORD. SIS_CT26_SERVICEKEYS_CTSV khớp khóa CTSV. SIS_CT26_SERVICERESOURCES_CTSV là danh sách tài nguyên được duyệt phân cách bằng dấu phẩy |

Xem [TLS và gia hạn](TLS.md) cho sql-trust.p12, sis-trust.p12, chứng thư, khóa riêng và kiểm DNS. Các tệp khóa được gắn chỉ đọc. Xác minh lại quyền đọc trong container và cấu hình sử dụng truststore ở D2–D3. Không dùng cờ tắt xác minh TLS.

## Kiểm từng đích trước khi chạy

Dùng Bash với `set -euo pipefail`. Các biến I, S, A, B là đường dẫn tới tệp nội suy Integration, Standalone, EC2-01 và EC2-02 ngoài Git. Với mỗi đích chạy `bash scripts/check-runtime.sh MODE DIR` trước, MODE là integration, standalone, app hoặc db. DIR phải trùng RUNTIME_ROOT của tệp tương ứng. Dừng nếu có bất kỳ lỗi nào. Kiểm tra này chỉ xác nhận đầu vào cơ bản và khóa dịch vụ khớp. Quyền DB, binding Spring, TLS thật và quyền ứng dụng phải kiểm riêng.

```bash
set -euo pipefail
base=(-f compose.app.yaml -f compose.db.yaml)
docker compose --env-file "$I" "${base[@]}" -f compose.local.yaml config -q
docker compose --env-file "$I" "${base[@]}" -f compose.local.yaml --profile sync config -q
docker compose --env-file "$S" "${base[@]}" config -q
docker compose --env-file "$A" -f compose.app.yaml config -q
bash scripts/ec2-db-port.sh "$SQL_PRIVATE_IP" |
  docker compose --env-file "$B" -f compose.db.yaml -f - config -q
```

Lệnh cuối chỉ dùng cho máy DB diễn tập. Script từ chối địa chỉ ngoài RFC 1918. Tệp db khi đứng riêng không công bố cổng. Luôn giữ cùng cấu hình stdin khi vận hành EC2-02 về sau. Không dùng override này tại local.
