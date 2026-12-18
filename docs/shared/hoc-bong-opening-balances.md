# Số dư đầu kỳ theo nhóm CTĐT và học kỳ

Quyết định owner18/12/2026: cho thêm/sửa số dư của nhóm tại từng học kỳ. Không tự chuyển số dư giữa các kỳ, không mặc định kỳ thiếu thành0. Số dư có dấu, tối đa25 chữ số nguyên và12 chữ số thập phân. Dùng `kkht_nhom_quy.so_du_ky_truoc` và `can_cu_so_du` hiện có, không thêm bảng/cột.

Quyền ghi là `hocbong.kkht.config.manage`, đọc theo READ hiện hành; canonical management API và alias cùng kiểm quyền. API mới bên dưới có prefix `/api/ctsv/hoc-bong/quan-ly/kkht/nhom-ctdt/{groupId}/so-du`:

- `GET /`: `{items:[{groupId,semesterId,semesterCode,semesterName,amount,editable,lockReason,etag}]}` cho các kỳ đã có root.
- `GET /{semesterId}`: cùng representation, headerETag/no-store; chưa nhập thì `amount:null`, trả200 cùng ETag của tài nguyên chưa có.
- `PUT /{semesterId}`, `If-Match`, body duy nhất `{ "amount": "-12.123456789012" }`: thay thế tuyệt đối, trả200 representation/ETag mới. Không cộng vào số dư cũ. Thiếu If-Match428, cũ412; sai shape/decimal400; không có nhóm/kỳ404. Gửi lại tag cũ không ghi thêm; đọc lại để đối chiếu khi mất response, không tự retry write. Cùng số tiền/tag hiện hành là no-op.

Khóa áp dụng đúng nhóm/kỳ nếu bất kỳ đợt có nhóm trong phạm vi hiện hành đang `reviewing` hoặc `confirmed`. Khi đang gửi PP kiểm tra:409 `ROUND_REVIEW_IN_PROGRESS`; PP trả yêu cầu sửa vềdraft thì được sửa. Khi đã PP xác nhận có hiệu lực:409 `FUND_BALANCE_LOCKED`. Khóa thành viên toàn nhóm không ngăn nhập số dư cho kỳ khác chưa chốt. Nhóm đã xóa và kỳ không còn chọn được không cho ghi. Worker đang giữ nhóm/kỳ:409 `ROUND_RUN_ACTIVE`.

Giao dịch ghi dùng thứ tự rule → global round → configured group → fund, giữ fence đến commit; rowversionCAS và audit trước/sau cùng transaction. V111 chỉ thêm trigger bảo vệ vòng đời số dư, không đổi snapshot/migration đã áp dụng. PP submit/confirm và chạy xét dùng cùng global round fence nên không vượt nhau khi ghi đồng thời. Không có lời gọi mạng trong transaction.

Đổi số dư giữ con trỏ phiên quỹ cũ để tra cứu và nối lịch sử. `fund.needsConfirmation=true` khi chưa có phiên, số dư khác hoặc căn cứ số dư khác phiên đã chốt. Trường mới chỉ thêm vào current fund projection; không rewrite căn cứ/hash/receipt kết quả lịch sử. A→B→A vẫn cần kiểm tra lại nhờ căn cứ lần sửa mới. Các mốc cần làm lại:

1. Xem trước và xác nhận quỹ lại, tạo phiên quỹ tiếp theo khi căn cứ thay đổi.
2. Chạy xét mới; chưa xác nhận quỹ không được chạy. Lần xét trước không còn là căn cứ hiện hành ngay khi số dư/rootETag đổi.
3. Chọn danh sách/xuất và lập kết quả Hội đồng mới theo lần xét mới; gửi PP lại. Tệp/lựa chọn/phiên cũ vẫn đọc được, không dùng để tiếp tục quy trình hiện hành.

Số dư tác động ngân sách và số dư còn lại của nhóm; không đổi điểm, loại học bổng hoặc công thức tiền dựa học phí phải nộp. Có nhiều đợt cùng nhóm/kỳ thì cùng chịu ảnh hưởng; kỳ và nhóm khác giữ nguyên. Không tự chạy xét, xóa lịch sử hoặc ghi đè điều chỉnh Hội đồng cũ. Trước V111 trênDEV cần owner tự migrate/build/restart; kết quả kiểm phải lấy từ bàn giao, tài liệu này không là chứng nhận runtime.

Kiểm18/12 trên TEST:36unit/API,112SQLnghiệp vụ unique và1upgrade110→111/postflight,34Node,8browserpage API-clientSTUB và build đạt. Dữ liệu25bảng/history≤110 giữ nguyên. Không freshV1→111, HTTP/UI với backend thật hoặc DEV PASS.
