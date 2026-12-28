# DEP-038 · Trạng thái phân hệ trong profile deploy

Áp dụng cho hai project D2 dùng dữ liệu giả, trước khi cấp quyền kết nối ngoài. Đối chiếu [cấu hình](../src/main/resources/application-deploy.properties) và [điều kiện khởi động](../src/main/java/pbl6/ctsv/deploy/modules/DeployWorkerPolicy.java). Khi một cờ trong danh sách bảo vệ bị thiếu hoặc khác `false`, ứng dụng dừng trước khi khởi chạy worker. Không sao chép biến môi trường từ launcher.

| Phạm vi | Cấu hình và hành vi | Điều kiện còn thiếu |
|---|---|---|
| Foundation | Bật Foundation. Tắt điều phối SYNC và chạy tài nguyên riêng lúc khởi động. | Chờ D4 trước khi cấp đích SIS hoặc chạy baseline. |
| Tệp và CA | Tắt FileConfiguration, Cloudinary, đối soát tệp và CA DUT. Không cấp thông tin xác thực. | Kiểm kho tệp, quyền và đích dịch vụ riêng ở D6. |
| ĐRL | Auth và Foundation cho phép tạo các bean nghiệp vụ. Khi tắt tệp, DrlSigningConfiguration và runner đối soát ký không chạy. | Dành riêng `/state/drl` cho checkpoint. Chưa kiểm ký hoặc phục hồi biên nhận. |
| Học bổng | Tắt LanXetWorker để không nhận hồ sơ chờ hoặc phục hồi lượt xét cũ. Tắt cả scheduler ký KKHT và tài trợ. | Dành riêng `/state/hocbong`. Khi bật lại cần kiểm hàng đợi và đích tệp. |
| MGHP | Tắt cấu hình, hồ sơ, công bố và ký. SigningSupportMaintenance phụ thuộc cấu hình ký. | Dành riêng `/state/mghp` cho kết quả ký. |
| SHCN | Tắt persistence và ký, do đó không khởi tạo runner lịch họp và các lịch ký. | Cần nguồn chức danh và cấu hình độc lập với DEV được duyệt. |

Trước khi mở lại chức năng, đối chiếu kho tệp, checkpoint và hàng đợi theo môi trường rồi duyệt riêng điều kiện bật. Việc gắn volume ghi được không xác nhận luồng ký. Không tự phát lệnh để thử trên dữ liệu đã phục hồi.

Từ repo CTSV chạy `./mvnw.cmd -o -Dtest=DeployWorkerPolicyTest test` trong PowerShell. Bộ kiểm dùng Spring context riêng và kiểm đăng ký bean, không mở DB, không gửi tác vụ hay HTTP. Việc khởi động toàn bộ API và kiểm quyền ghi thực tế cần bằng chứng runtime riêng.
