# Prototype Chính sách MGHP — 22/12/2026

Chỉ desktop. HTML/CSS/JavaScript độc lập, dữ liệu mẫu trong trình duyệt; không có API, không kết nối Auth, SQL hoặc Cloudinary. Không thay frontend/backend thật. Các mẫu M1–M9 phục vụ đánh giá UX, không thay văn bản nghiệp vụ.

## Mở prototype

Mở `index.html` trực tiếp, hoặc từ thư mục repository chạy:

```powershell
node prototypes/mghp-policy-simplified-20261222/serve.cjs
```

Truy cập http://127.0.0.1:5208. Xem ảnh theo trình tự trong `gallery.html`.

## Luồng xem

1. Từ danh sách, tìm M2 → **Xem phiên bản** → mở **Bản 2** → **Chỉnh sửa phiên bản**.
2. Chuyển qua 5 bước. Điều kiện chỉ còn nội dung và “Bắt buộc”. Giấy cần nộp là các dòng phẳng, có dropdown, thêm/bỏ; tên giữ nguyên chữ “hoặc”. Không có tầng nhóm/con hoặc số giấy tối thiểu.
3. Mỗi dòng giấy chỉ có dropdown và nút bỏ. Không còn điều khiển chứng thực, bản cứng, quy tắc bổ sung hoặc “Giấy xác nhận cho”. Cấu hình được giữ phía sau; tên lựa chọn ghi rõ bản sao chứng thực và chủ thể khi cần. M6 có hai lựa chọn cư trú riêng cho sinh viên và cha/mẹ.
4. **Quy tắc áp dụng** chỉ giữ chu kỳ hiện có, số văn bản, điều khoản và văn bằng thứ nhất. Các ô owner yêu cầu bỏ không xuất hiện. Không đổi logic M4/M6/M8; ví dụ M6 vẫn có hai chủ thể cư trú.
5. **Kiểm tra & lưu** → **Lưu thay đổi**. Kết quả chỉ lưu vào localStorage của prototype. Reload để xem lại.
6. **Thêm phiên bản**: nhập mới, không có “Nội dung ban đầu” hoặc lựa chọn sao chép. Thử lưu thiếu dữ liệu để xem báo lỗi.
7. M8 Bản 2 mô phỏng phiên bản đang dùng trong đợt chưa hoàn tất: chỉ xem, không sửa/ngừng sử dụng.
8. **Xóa chính sách** có ở danh sách chính sách và danh sách phiên bản. Hộp xác nhận ghi rõ số phiên bản sẽ xóa kèm. M2 là ví dụ chưa được đợt xét sử dụng: xóa sẽ mất chính sách và cả hai phiên bản trong bản mẫu.
9. **Xóa** ở từng dòng phiên bản chỉ xóa riêng bản đó. Phiên bản đang được sử dụng bị chặn xóa. M8 Bản 2 là ví dụ bị chặn; chính sách M8 cũng bị chặn xóa vì có Bản 2 đang dùng.
10. “Cho phép sử dụng” là trạng thái bật chính sách, khác với việc đã có đợt đang sử dụng. Chính sách đang bật nhưng chưa được đợt sử dụng vẫn có thể xóa trong prototype.
11. Có thể thêm/sửa thông tin chính sách và bật/ngừng sử dụng trên mock data. **Khôi phục dữ liệu mẫu** để bắt đầu lại.

## Phạm vi chờ owner duyệt

- Cách đặt tên các lựa chọn giấy; không hiển thị lại bốn phần điều khiển đã bỏ.
- Hộp xác nhận xóa chính sách kèm các phiên bản và cách giải thích trường hợp bị chặn.
- Các trường còn lại ở bước Quy tắc áp dụng.

Toàn bộ thao tác là mock; không phải xác nhận backend đã tương thích với form mới. Bảo toàn dữ liệu lịch sử và chuyển đổi payload sẽ được xử lý khi được giao tích hợp chính thức.

Backend hiện có guard chặn tham chiếu lịch sử ngoài việc đang dùng trong đợt. Prototype không thay đổi guard đó; khi được giao triển khai chính thức cần bảo toàn các hồ sơ/kết quả cũ có tham chiếu.
