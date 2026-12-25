# KKHT nhiều đợt trong cùng học kỳ — T10.3

Phần này mô tả các chốt đã có trong source, được rà soát ở `5ab33d5f` trên nhánh `hocbong/feature`. T10.3 tái sử dụng API, worker và bảng hiện hành; không thêm endpoint, bảng, cột hoặc migration. Không thay quy trình Hội đồng, ký biên bản, ký danh sách hay công bố.

## Trình tự và phạm vi

1. Tạo đợt đầu trong một học kỳ Foundation, chọn các nhóm CTĐT đã cấu hình, xác nhận quỹ rồi chạy xét.
2. Chỉ được tạo đợt tiếp khi lần chạy mới nhất của đợt trước đã hoàn tất toàn bộ pipeline và còn khớp phạm vi, cấu hình, quy tắc và quỹ hiện hành. Dữ liệu mới chỉ staging, lần chạy đang xử lý hoặc lần chạy mới nhất thất bại chưa đáp ứng điều kiện này.
3. Đợt tiếp được đánh số tự động và chỉ chọn phạm vi CTĐT chưa được xét trong các đợt khác của cùng kỳ. Không cần chờ Phó phòng xác nhận, ký hoặc công bố kết quả của đợt trước.
4. Cùng đợt có thể chạy lại khi các chốt chỉnh sửa hiện hành cho phép. Không tự chuyển sinh viên Không cấp, Không đạt hoặc Không xét sang đợt sau.

Ví dụ: đợt 1 xét nhóm A, đợt 2 xét nhóm B, đợt 3 xét nhóm C trong cùng kỳ. Mỗi nhóm cần có quỹ hợp lệ của chính nhóm/kỳ đó. Việc tạo đợt sau không tạo lại phiên quỹ hay sửa kết quả của đợt trước.

## Chống xét trùng

| Đối tượng | Chốt hiện hành |
| --- | --- |
| CTĐT đã xét | Đọc `scopeGroups` bất biến của các lần chạy full pipeline đã thành công và công bố đúng generation; không suy chỉ từ sinh viên được cấp. Nhóm không có sinh viên hoặc không có sinh viên đạt vẫn giữ phạm vi đã xét. |
| Xóa, tạo lại hoặc chia nhóm | Đổi tên hoặc có `groupId` mới không giải phóng CTĐT trong snapshot đã xét. Thay đổi cấu hình có thể làm bằng chứng hoàn tất hiện tại không còn hợp lệ; các reservation lịch sử vẫn được giữ. |
| Sinh viên đổi CTĐT | Kiểm theo sinh viên và học kỳ Foundation, không chỉ theo nhóm/CTĐT hiện tại. Các kết quả Đạt, Không đạt và Không xét đã xuất bản ở đợt khác đều được tính là đã xét. |
| Worker đang chạy | Kiểm giao nhau cả CTĐT và sinh viên với các lần chạy đang hoạt động dưới khóa ghi chung. Không dựa riêng vào danh mục đã đọc trên trình duyệt. |
| Chạy lại cùng đợt | Các truy vấn chống trùng loại chính đợt đang chạy lại; vẫn áp dụng quyền, CAS, khóa chỉnh sửa và kiểm dữ liệu hiện hành. |
| Khác học kỳ | Phạm vi đã xét và sinh viên đã xét được phân biệt theo học kỳ Foundation. Không dùng nhãn kỳ hoặc ID kỳ riêng của nguồn làm khóa thay thế. |

Một lần chạy mới thất bại không xóa kết quả thành công cũ hoặc giải phóng phạm vi cũ. Đồng thời, nó không được dùng làm bằng chứng cho phép mở đợt tiếp.

## API và giao dịch dùng lại

Các đường dẫn dưới đây dùng tiền tố quản lý `/api/ctsv/hoc-bong/quan-ly`; alias hiện hành giữ nguyên:

| Thao tác | API hiện có |
| --- | --- |
| Đọc danh mục phạm vi khả dụng | `GET /kkht/pham-vi-nguon` |
| Tạo đợt | `POST /kkht/dot-xet` |
| Đọc/sửa đợt và phạm vi | `GET/PUT /kkht/dot-xet/{id}`; `GET /kkht/dot-xet/{id}/pham-vi` |
| Đọc ngữ cảnh, yêu cầu chạy xét | `GET /kkht/dot-xet/{id}/ngu-canh-chay-xet`; `POST /kkht/dot-xet/{id}/lan-xet` |

Giữ media type, quyền, binding Auth/Foundation, ID chuẩn, `If-Match`, revision và khóa idempotency theo contract của từng API. Không thêm thao tác "tạo đợt sau" riêng. Tạo lại cùng lệnh/key trả kết quả đã ghi, kể cả khi danh mục đã đổi hoặc đã có đợt mới hơn; dùng lại key với nội dung khác vẫn bị từ chối.

`ROUND_SEQUENCE_NOT_READY` báo đợt trước chưa có bằng chứng hoàn tất hiện hành. `SCOPE_GROUP_UNAVAILABLE` biểu thị nhóm không khả dụng trong danh mục; gửi lựa chọn/danh mục đã cũ hoặc chứa CTĐT đã xét có thể nhận `SCOPE_SOURCE_CHANGED`. Client phải đọc lại nguồn và để người dùng đối chiếu, không tự đổi lựa chọn hoặc gửi lại lệnh khác.

Khóa giao dịch `ctsv.hocbong.kkht.rounds` điều phối các writer liên quan. Kiểm trước khi enqueue và chốt SQL khi công bố generation cùng bảo vệ tính nhất quán; kiểm Java không thay ràng buộc SQL. Không giữ giao dịch SQL trong lúc người dùng chọn phạm vi, không bỏ qua CAS/idempotency hoặc viết lại lịch sử để mở đợt mới.

## Điểm đọc source và kiểm hồi quy

- [DotXetNhomService](../../src/main/java/pbl6/ctsv/hocbong/kkht/dotxet/service/DotXetNhomService.java): đánh số, bằng chứng đợt trước và replay lệnh tạo.
- [PhamViNhomService](../../src/main/java/pbl6/ctsv/hocbong/kkht/phamvi/service/PhamViNhomService.java): danh mục và xác định phạm vi.
- [KetQuaHoanTatService](../../src/main/java/pbl6/ctsv/hocbong/kkht/xet/service/KetQuaHoanTatService.java): bằng chứng hoàn tất còn hiệu lực.
- [KetQuaRepository](../../src/main/java/pbl6/ctsv/hocbong/kkht/xet/repository/KetQuaRepository.java), [LanXetRepository](../../src/main/java/pbl6/ctsv/hocbong/kkht/xet/repository/LanXetRepository.java), [LanXetService](../../src/main/java/pbl6/ctsv/hocbong/kkht/xet/service/LanXetService.java): phạm vi lịch sử, sinh viên/kỳ và worker đang hoạt động.
- [T103MultiRoundSqlIT](../../src/test/java/pbl6/ctsv/hocbong/kkht/dotxet/T103MultiRoundSqlIT.java): hành trình nhiều đợt và các ca chống trùng, bảo toàn quỹ/kết quả.
- [T103TestDatabase](../../src/test/java/pbl6/ctsv/hocbong/kkht/dotxet/T103TestDatabase.java): chỉ DB TEST có opt-in, đúng instance/owner/marker/options; không tạo, reset, clean hoặc xóa DB.

Các ca SQL dùng dữ liệu synthetic và rollback giao dịch nghiệp vụ. Worker chạy thật trong giao dịch fixture; không thay thế kiểm HTTP, worker qua các giao dịch độc lập hoặc nghiệm thu DEV. Ca hai kết nối chứng minh khóa loại trừ và được nhả sau rollback, không phải hai request HTTP tạo đợt đồng thời. Việc nâng DB TEST theo migration có sẵn từ main không phải migration mới của T10.3.

Kết quả kiểm 25/12/2026:43unit/MockMvc đạt;11/13ca SQL đạt. Ca0sinh viên bị timeout kết nối, ca failed-newer kế tiếp và postflight fingerprint không hoàn tất vì kết nối đã đóng. Lượt thử ngắn tiếp theo timeout tại metadata Hibernate. Chưa đánh dấu cả suite/T10.3 hoàn tất; không coi các lỗi môi trường này là assertion nghiệp vụ đã được kiểm đạt. Kiểm chỉ đọc cuối xác nhận TEST ởV131/131history, không còn kỳ fixture8810/8820 và không có FK/CHECK bị tắt hoặc mất trust.
