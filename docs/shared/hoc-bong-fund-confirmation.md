# KKHT: xem trước quỹ đã xác nhận

Delta24/12/2026, dùng endpoint/media/quyền quỹ hiện hành. Không migration hoặc đổi cách tính/lưu quỹ.

POST `/api/ctsv/hoc-bong/quan-ly/kkht/dot-xet/{roundId}/quy/{cohortId}/{groupId}/xem-truoc` bổ sung boolean `confirmationRequired` trong response:

| Trạng thái | Giá trị |
| --- | --- |
| Chưa có phiên quỹ | `true` |
| Có phiên, căn cứ tài chính mới khác căn cứ đã lưu | `true` |
| Có phiên, căn cứ tài chính không thay đổi | `false` |

So sánh dùng chính `sourceRevision` mà PUT hiện dùng để quyết định tạo phiên hay trả phiên cũ; không chỉ so tổng tiền. Căn cứ số dư, thành viên CTĐT, từng khoản đóng góp hoặc lý do bỏ qua thay đổi vẫn có thể cần xác nhận dù tổng tiền bằng nhau. Thay generation kỹ thuật của nguồn mà căn cứ tài chính không đổi không tự tạo phiên quỹ mới.

`false` luôn đi cùng `currentVersionId` khác null. UI hiện “Đã xác nhận quỹ”, khóa nút và giải thích quỹ/căn cứ không thay đổi. Quyền `allowedActions` vẫn được kiểm độc lập; cờ này không cấp quyền hoặc là dấu xác nhận do client gửi lên.

Client mới chấp nhận server cũ chưa có thuộc tính này và giữ luồng xác nhận trước đây. Nếu có thuộc tính thì phải đúng boolean; không chấp nhận `false` khi chưa có phiên. Server mới luôn trả thuộc tính được tính từ dữ liệu hiện hành.

PUT giữ body `{roundEtag, previewRevision}` và If-Match hiện hành, đọc lại nguồn/CAS/guard trong transaction như trước. Xác nhận lặp với căn cứ không đổi vẫn trả `changed=false`, không tạo phiên, audit hoặc cộng quỹ lần nữa. Nếu kết quả request chưa rõ vẫn phải đọc current/history trước thao tác mới. Cờ xem trước không thay cơ chế đó, không được dùng để bỏ kiểm backend hoặc sửa lịch sử.

Kiểm cho delta này tách service/MockMvc, Node và browser component có API synthetic. Không suy nghiệm thu DEV/DB thật từ các tầng kiểm ấy.
