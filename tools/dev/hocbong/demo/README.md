# Dữ liệu thử Học bổng trên DEV2022 / ctsv_dev

Chỉ dùng trên DEV cô lập. Sao lưu DB trước khi chạy để có thể quay lại bản gốc. Tắt đồng bộ và tránh sửa dữ liệu trong lúc tạo mẫu. Các tài khoản thử truy cập dữ liệu cá nhân thật và có quyền sinh viên của hệ thống, có thể bao gồm các phân hệ khác. Không chia sẻ tài khoản, mã approved, ảnh chụp danh sách hoặc tệp chứa dữ liệu thật. Chỉ dùng PDF giả lập đã ẩn danh. Không ký hoặc công bố thông tin giả như hồ sơ chính thức.

## 1. Kiểm tra và chọn người

Dùng PowerShell tại thư mục ctsv, Node 24.11 trở lên, Chrome và các dependency frontend đã cài sẵn. Lệnh dưới không kết nối DB.

```powershell
node .\tools\dev\hocbong\demo\demo.mjs check
```

Trong SSMS chọn DEV2022 / ctsv_dev. Mở seed-hoc-bong.sql và chạy toàn bộ trong cửa sổ mới. Mặc định @apply=0, kết thúc bằng rollback. Đối chiếu danh sách 15 SV thật chưa có liên kết, đã có điểm học tập và rèn luyện kỳ 2520. Ưu tiên có điểm kỳ 2610 và trải đều các khoa. Không sao chép điểm giữa kỳ. Nếu đồng ý, lấy giá trị approved 64 ký tự từ kết quả.

```powershell
node .\tools\dev\hocbong\demo\demo.mjs prepare MA_APPROVED
```

Thay MA_APPROVED bằng giá trị đã kiểm tra. Lệnh chỉ tạo bản SQL có mã xác nhận và các hash Argon2id. **Mở đường dẫn apply-....sql được in ra trong SSMS và chạy toàn bộ**. Không đổi @apply bằng tay. SQL tự hủy nếu danh sách thay đổi. Bản đã ghi đủ được nhận biết bằng mã biểu mẫu. Không chạy đồng thời hai tiến trình.

SQL tạo 15 tài khoản demo.hb.01 đến demo.hb.15, chỉ gán CTSV_USER. Quyền sinh viên được suy ra từ hồ sơ. Chỉ cập nhật nguoi_dung_id đang NULL của 15 sinh viên cũ. Không thay thông tin học tập, thiết lập mật khẩu tài khoản cũ hoặc cập nhật nhóm cũ. Mật khẩu ngẫu nhiên từng tài khoản được bảo vệ bằng Windows DPAPI tại %LOCALAPPDATA%\CTSV\hb-demo-v1. Dùng cùng tài khoản Windows. Khi cần đăng nhập thủ công tài khoản số 3, chạy riêng trên máy cá nhân:

```powershell
node .\tools\dev\hocbong\demo\demo.mjs password 3
```

Mục tiêu với dữ liệu hiện tại là 301 nhóm K20–K26, gồm 5 nhóm cũ và 296 nhóm mới. Giữ cả chương trình lịch sử có cờ ngừng dùng nếu thỏa trigger. 569/572 CTĐT có thể liên kết. Ba mã K21 1093049, 1093050, 1237001 thiếu học kỳ bắt đầu nên chỉ báo cáo. Không động đến K18. Số dư thử chỉ thêm cho các nhóm mới được chọn thuộc K23/K24 ở 2510 và 2520. Có tình huống số âm, bằng 0 và dương.

## 2. Tạo đợt và hồ sơ bằng nghiệp vụ thật

Sau khi SQL đã commit, mở DEV với Vite tại https://127.0.0.1:5173 trỏ đúng backend ctsv_dev. Cần có tài khoản Chuyên viên có quyền tương ứng. Mỗi lệnh mở Chrome riêng. Đăng nhập Chuyên viên, đợi trang chính tải xong rồi nhấn Enter trong PowerShell. Không đóng Chrome khi đang chạy. Chỉ chạy từng lệnh một.

```powershell
node .\tools\dev\hocbong\demo\demo.mjs kkht
```

Tạo 7 đợt bổ sung theo quy tắc 1414/QĐ-ĐHBK phiên 1, không áp dụng điều kiện tốt nghiệp, không lọc loại CTĐT. Tên và số đợt do hệ thống sinh. Đọc ID mới trong terminal. Không nhầm với đợt cũ.

| Kỳ | Khóa | Nhóm | Điểm dừng |
|---|---|---|---|
| 2510 | K23 | KTMT, H2 | Kết quả chạy xét |
| 2510 | K24 | C1 | Đã xác nhận quỹ |
| 2510 | K23 | CDT | Đã lưu phạm vi |
| 2520 | K24 | KTMT, QLCN | Kết quả chạy xét |
| 2520 | K23 | C1 | Kết quả chạy xét |
| 2520 | K24 | D | Đã xác nhận quỹ |
| 2520 | K24 | H2 | Đã lưu phạm vi |

Để nộp hồ sơ HBTT, tự tạo thư mục my_db\pdf\minh_chung và đặt ít nhất một PDF minh chứng mẫu vào đó. Mỗi tệp tối đa 10.000.000 byte. Kiểm tra Cloudinary private hoạt động. Lệnh sau sẽ **tải tệp thật** qua backend theo từng tài khoản, có thể phát sinh chi phí lưu trữ. Không đặt biên bản hay kết quả vào thư mục minh chứng.

```powershell
node .\tools\dev\hocbong\demo\demo.mjs hbtt
```

Cùng 15 SV nộp chéo vào Tiếp sức đến trường (15), Kỹ sư tương lai (10), Nghiên cứu sinh viên (10), Đồng hành vì cộng đồng (8). Nữ sinh công nghệ là bản nháp chưa nhận hồ sơ. Mỗi hồ sơ và mỗi lần bổ sung dùng một lượt upload độc lập. Mục tiêu 43 hồ sơ, 46 lần nộp kèm 46 tệp. Các trạng thái dự kiến gồm 3 chờ sơ duyệt, 5 chờ bổ sung, 3 có bổ sung mới, 6 đủ hồ sơ, 4 đã hẹn, 5 đã đối chiếu, 13 có kết quả dự kiến và 4 đã rút. Học bổng Nghiên cứu sinh viên có đủ 10 kết quả dự kiến để thử Hội đồng. Các ghi chú [DEMO] là tình huống giả lập.

## 3. Kiểm tra và ký

Chạy verify.sql trong SSMS sau các lệnh. Mở hồ sơ thử xem và tải minh chứng. Các bước API ghi riêng từng thao tác. Nếu lỗi, những thao tác đã thành công vẫn được lưu. Giữ nguyên progress.json và bộ PDF, chạy lại đúng lệnh với cùng Chuyên viên để tiếp tục. Nếu gặp xung đột trạng thái, đối chiếu UI trước khi thao tác tiếp. Không xóa tiến độ để chạy lại trên DB đã seed. Sau khi phục hồi backup cần tách riêng thư mục trạng thái cũ trước khi tạo bộ mới.

Với KKHT, chọn đợt đã chạy xong, xuất trước họp, lưu kết quả Hội đồng, tải biên bản, gửi Phó phòng xác nhận. Sau đó ký biên bản CV → PP → PHT, tải danh sách và ký PP → PHT. Với HBTT, vào Nghiên cứu sinh viên, kiểm tra danh sách, thực hiện các bước Hội đồng, ký biên bản CV → PHT và danh sách PP → PHT. Dùng tệp có nội dung đúng đợt, đúng danh sách. Không dùng hai mẫu KKHT để chứng nhận dữ liệu HBTT. Nếu chỉ kiểm tra kỹ thuật, ghi rõ DEMO và dùng CA thử nghiệm. Chỉ công bố trên môi trường cô lập, sau khi kiểm tra file đã ký. Script không gọi CA, gửi kiểm tra, ký hay công bố. Khôi phục DB không xóa các tệp đã tải lên Cloudinary.

