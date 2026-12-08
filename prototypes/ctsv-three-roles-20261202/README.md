# CTSV — Prototype tổng quan ba vai trò

Ngày: 02/12/2026. Phạm vi: **desktop**, theo yêu cầu owner; không triển khai mobile.

## Mở bản xem thử

```powershell
cd D:\7rd_semester\pbl6_src\ctsv
node prototypes/ctsv-three-roles-20261202/serve.cjs
```

Mở `http://127.0.0.1:5208/`. Không cần cài package, đăng nhập hoặc khởi động Spring Boot. Cổng riêng, không dùng cổng CTSV 5173/8443.

- Chuyên viên: `http://127.0.0.1:5208/#staff/home`
- Admin: `http://127.0.0.1:5208/#admin/home`
- Sinh viên: `http://127.0.0.1:5208/#student/home`
- Bộ ảnh theo trình tự: `http://127.0.0.1:5208/gallery.html`
- Có thể mở `index.html` trực tiếp trên máy nếu chỉ cần xem/click; dùng server để sao chép clipboard và kiểm tra ổn định hơn.

## Nhận xét sau khi đọc nguồn

Thư mục tham khảo thực tế là **ui-prototype**, không phải ui_prototype. Mẫu đã có AppShell, menu trái và nhiều chức năng giả lập, không chỉ là bộ ảnh.

Những phần kế thừa:

- Xanh DUT `#075794`, xanh đậm `#0d3556`, nền xanh rất nhạt `#e6eff8`; mặt làm việc trắng, viền nhẹ.
- Logo DUT và bộ icon SVG cục bộ được sao chép từ mẫu; không thêm thư viện, font hoặc tài nguyên mạng.
- Menu trái có nhóm, thu gọn được; header nhỏ có đường dẫn, tìm chức năng, thông báo và tài khoản.
- Ngôn ngữ tiếng Việt, nội dung ưu tiên công việc và bước tiếp theo.

Những phần chủ động điều chỉnh:

- Không sao chép cùng một dashboard cho cả ba vai trò. Chuyên viên cần biết việc gì đang chờ; sinh viên cần biết hồ sơ đang ở đâu và mình phải làm gì; Admin cần thông tin để quản trị và hỗ trợ.
- Không biến menu trong mẫu thành chức năng thật của CTSV. Phân quyền và Đồng bộ/ĐRL trong thư mục tham khảo là thiết kế mock riêng. Prototype mới không ngầm tích hợp các chức năng đó vào frontend hiện hành.
- Menu được đối chiếu với `frontend/src/app/navigation/modules.mjs` và `featureRegistry.tsx`: MGHP, SHCN, KKHT, dữ liệu nền và quản trị đang có. ĐRL hiện chưa có route production trong registry nên không dựng nghiệp vụ ĐRL mới.
- Chuyên viên mẫu được giả định có quyền đọc các khu vực được trình bày. Đây là tài khoản thiết kế với các capability phối hợp, không có nghĩa mọi chuyên viên thật đều được nhìn tất cả các module. Tích hợp sau này vẫn phải theo quyền backend.
- Một dropdown hiển thị đầy đủ **Năm học · Học kỳ · Đợt xét**; không tách thành ba ô chọn.
- PDF mẫu được vẽ bằng HTML để xem bố cục; không thay viewer PDF.js thật và không dùng iframe production.

## Chia mục theo vai trò

| Vai trò | Mục | Mục đích |
|---|---|---|
| Chuyên viên | Tổng quan | Hồ sơ cần xử lý, việc sắp đến hạn, tiến độ đợt, đường mở đúng ngữ cảnh |
| Chuyên viên | MGHP | Đợt xét; tiếp nhận/bổ sung; bản cứng; minh chứng; quyền hưởng; Hội đồng; ký số; công bố; thống kê; chính sách |
| Chuyên viên | SHCN | Đợt SHCN và phân công GVCN, giữ đúng tên chức năng đã có |
| Chuyên viên | Học bổng | Đợt KKHT, quyết định và phiên quy tắc |
| Chuyên viên | Dữ liệu nền | Tra cứu sinh viên, danh mục, xác minh |
| Admin | Tài khoản và quyền | Tài khoản, danh mục quyền Auth, quyền nghiệp vụ MGHP theo cơ chế hiện hành |
| Admin | Quản trị ký số | Sự cố và chứng thư; không ký thay chuyên viên/PP/PHT |
| Sinh viên | MGHP của tôi | Đợt đang nhận, hồ sơ, yêu cầu cập nhật, kết quả công bố, quyền hưởng |
| Cả ba | Thông báo | Mở thẳng hồ sơ hoặc công việc liên quan; không chỉ đưa về danh sách chung |

## Luồng nên thử

### Chuyên viên

1. Chọn **Chuyên viên** trên thanh xem thử.
2. Tại **Cần bạn xử lý**, tìm `Hai Yen` không dấu, thử một từ không có kết quả, đổi dropdown hoặc tab.
3. Mở **Nguyễn Minh Anh**: kiểm PDF, tích điều kiện của hồ sơ, chuyển sang giấy khác để thấy checklist vẫn giữ.
4. Bấm **Đồng ý PDF**: tự chuyển giấy chưa kiểm tiếp theo. Kiểm đủ ba giấy và hai điều kiện rồi **Duyệt hồ sơ online**; không cần lý do.
5. Mở hồ sơ khác: thử **Từ chối hồ sơ** không có lý do rồi nhập lý do; thử **Yêu cầu bổ sung** với nội dung và hạn nộp.
6. Thử **Chốt hồ sơ online** để xem thông báo khi còn hồ sơ chưa xử lý.
7. Xem **Đối chiếu bản cứng**: chỉ các phần kiểm giấy/bản cứng và thời gian hưởng, không lặp checklist điều kiện V1.
8. Xem **Tài liệu ký số** → mở văn bản → ký thử. Chỉ mô phỏng bước chuyên viên, sau đó chờ PHT; không có Từ chối ký.
9. Dùng **Tìm chức năng** hoặc phím `/` để mở nhanh Hội đồng, công bố, SHCN, KKHT…

### Admin

1. Chọn **Admin** → mở một dòng sự cố.
2. Đọc người thao tác, tài khoản, vai trò, tài liệu, đợt, API, bước và lỗi.
3. **Bắt đầu xử lý** → nhập/lưu ghi chú → **Kết thúc xử lý**. Nút kết thúc chỉ đóng phiếu hỗ trợ, không làm văn bản hoàn tất ký.
4. Thử **Sao chép thông tin hỗ trợ** để thấy dữ liệu có thể gửi cho CA qua kênh ngoài.
5. Vào **Quản lý chứng thư** → **Gửi đề nghị gia hạn**. Kết quả chỉ là đã gửi, chờ CA; ngày hết hạn không tự đổi.
6. Tìm tài khoản trong **Quản trị tài khoản** và mở đúng dòng vừa tìm.

### Sinh viên

1. Chọn **Sinh viên** → **Bổ sung ngay**.
2. Thử gửi khi chưa chọn file; sau đó chọn một PDF bất kỳ trên máy. File chỉ được chọn, **không upload lên hệ thống/cloud**.
3. **Gửi bổ sung** → xác nhận → xem trạng thái chờ kiểm và lịch sử. Phản hồi đã gửi không sửa tiếp được.
4. Xem **Kết quả MGHP của tôi**: kỳ mới chưa công bố được phân biệt với kết quả kỳ trước đã công bố hưởng.
5. Mở chuông thông báo → **Mở đúng nội dung**.

**Khôi phục dữ liệu mẫu** đặt lại các thao tác trong bộ nhớ. Refresh trang cũng khởi tạo dữ liệu mẫu mới; không có dữ liệu thật bị thay đổi.

## Ranh giới mô phỏng

- Đây là nghiên cứu tổng quan UI/UX, chưa phải engine chạy trọn một đợt. Các danh sách minh họa những màn/giai đoạn khác nhau; không dùng số liệu hoặc chuyển trạng thái của prototype làm bằng chứng nghiệp vụ/SQL.
- Luồng tương tác đầy đủ nhất: dashboard → hồ sơ → kiểm PDF/checklist → kết luận/bổ sung; sinh viên bổ sung; Admin hỗ trợ và đề nghị gia hạn.
- SHCN/KKHT/chính sách/dữ liệu nền/Hội đồng/công bố được trình bày ở mức danh sách và hộp chi tiết để xem cách chia mục. Form tạo hồ sơ mới chỉ minh họa bước thông tin và giấy tờ. Chưa dựng lại toàn bộ chức năng của mỗi module.
- Không gọi API, Auth, CA, SQL Server, Cloudinary; không đọc token/mật khẩu, không lưu browser storage. Server có CSP `connect-src 'none'`.
- Menu riêng từng vai trò là mô phỏng UX, **không phải kiểm chứng authorization thật**.
- Chỉ tạo file trong thư mục prototype mới này. Không sửa `ui-prototype`, React production, backend, migration, contract, DB hoặc Git state.

## Kiểm tra trình duyệt

```powershell
node prototypes/ctsv-three-roles-20261202/check.cjs
```

Dùng Playwright đã có ở `frontend/e2e/node_modules` và Chromium đã cài. Không cài thêm package. Evidence thực tế ở `verification.json`, ảnh ở `screenshots/`. Kiểm desktop 1440×1000, 1280×800 và 1920×1080; **không kiểm mobile**.

Các điểm cần owner nhận xét: bố cục tổng thể/màu sắc; cách chia nhóm menu; mức ưu tiên trên từng dashboard; độ dễ hiểu của tên và đường đi. Prototype này chưa là yêu cầu tích hợp production.
