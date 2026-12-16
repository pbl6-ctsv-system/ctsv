# E2E quản trị AUTHZ

Ba suite STUB chính dùng Chrome thật và frontend Vite. Chạy từ `ctsv/frontend/` với frontend cục bộ đã mở.

```powershell
$env:CTSV_FRONTEND_ORIGIN = 'http://127.0.0.1:5188'
node --test e2e/authz-admin.mjs
node --test e2e/user-admin.mjs
node --test e2e/b1-auth.mjs
```

Chạy cả ba màn trong một lệnh, tối đa hai suite song song.

```powershell
node --test --test-concurrency=2 e2e/authz-admin.mjs e2e/user-admin.mjs e2e/b1-auth.mjs
```

| Màn | Entry | Nhóm kịch bản |
|---|---|---|
| Phân quyền | `authz-admin.mjs` | `authz/`: tra cứu, lượt cấp, ngoại lệ, ma trận, công tắc, nhật ký và điều hướng |
| Người dùng | `user-admin.mjs` | `users/`: tài khoản, cấp từ hồ sơ, cấp lô, bộ lọc, hộp thoại và handoff |
| Auth gốc | `b1-auth.mjs` | `auth/`: tài khoản đăng nhập, vai trò, danh mục quyền và thao tác ghi |

`admin-browser.mjs` dùng chung vòng đời trình duyệt, đăng nhập và runner cho từng ca. Mỗi nhóm hoặc ca giữ context và fixture độc lập. `authz-admin-stub.mjs` vẫn là fixture HTTP dùng chung, tương thích các consumer hiện có. Suite chỉ nhận frontend localhost/127.0.0.1 và không dùng backend hoặc DB thật.

Khi sửa UI nhỏ, bổ sung assertion vào hành trình tương ứng trong nhóm đã có. Không tạo script E2E độc lập theo từng lần sửa nút, dropdown hoặc bố cục. Chỉ tách module khi có trách nhiệm riêng đủ lớn; giữ ba entry trên. Trước khi bỏ ca trùng, chuyển mọi kiểm tra riêng sang ca được giữ, nhất là quyền, masking, CAS/ETag, gửi lặp, phản hồi cũ và giữ nháp. Không xóa ca hoặc nới assertion để làm xanh.

`login-ui.mjs` kiểm trang đăng nhập riêng. Các script `*-dev.mjs` là kiểm DEV thật, giữ tách khỏi ba suite STUB và chỉ chạy với môi trường, tài khoản và phạm vi dữ liệu được phép. Không dùng kết quả STUB để kết luận backend hoặc DB thật đã đạt.
