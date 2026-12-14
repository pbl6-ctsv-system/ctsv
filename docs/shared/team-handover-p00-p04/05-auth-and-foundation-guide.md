# 05 — Đăng nhập Auth và sử dụng API Foundation

[Mục lục](README.md) · [Kiến trúc](04-architecture-and-integration.md) · [Troubleshooting](07-troubleshooting.md)

Tài liệu này hướng dẫn xác thực, chọn API và xử lý phiên bản dữ liệu. Tra [bàn giao AUTHZ](../authz-team-handover.md) để xác định quyền cho từng màn hình, quy trình tạo tài khoản CTSV và cách tích hợp phân hệ. Tra [hướng dẫn DEV](../../../tools/dev/authz/README.md) để chuẩn bị tài khoản thử.

## 1. Phân biệt đăng nhập, danh tính và quyền

| Cần làm gì? | API cần dùng | Điều kiện |
|---|---|---|
| Đăng nhập, xem thông tin cá nhân, tự đổi mật khẩu | `/api/xac-thuc` | Dùng cơ chế xác thực của Auth. Tự đổi mật khẩu chỉ cần phiên Auth hợp lệ và kiểm tra CSRF. |
| Quản trị đăng nhập, vai trò Auth, liên kết nguồn của Auth | `/api/xac-thuc/tai-khoan` | `auth.accounts.manage` |
| Tra cứu danh mục vai trò và quyền đăng nhập | `/api/xac-thuc/phan-quyen` | `auth.rbac.read` |
| Cấp tài khoản kèm danh tính CTSV, hoàn tất hoặc sửa liên kết | API Quản lý người dùng và danh tính tại [mục 2 và 3 của bàn giao AUTHZ](../authz-team-handover.md) | `ctsv.users.manage` |
| Xác định quyền thực tế để mở màn hình nghiệp vụ | `GET /api/ctsv/nen-tang/toi/quyen-han` | Tài khoản có quyền vào cổng và danh tính CTSV hợp lệ |

`AUTH_ADMIN` và `CTSV_USER` là vai trò đăng nhập. Vai trò `admin_ctsv` được cấp riêng trong CTSV. Nếu chỉ cần đăng nhập, dùng chức năng Auth. Nếu cần tài khoản sử dụng cổng, dùng quy trình cấp tài khoản CTSV để tạo đủ liên kết trong một lần xác nhận. Không suy quyền nghiệp vụ từ tên đăng nhập, UUID hoặc email.

## 2. Vòng đời phiên đăng nhập

1. **Đăng nhập.** Auth cấp JWT truy cập RS256 có hiệu lực 15 phút, gồm `iss`, `aud`, `sub`, `iat`, `exp`, `tokenVersion` và header `kid`. Mỗi máy giữ cặp khóa riêng qua các lần khởi động.
2. **Giữ phiên.** Trình duyệt chỉ giữ access token trong bộ nhớ. Cookie `ctsv_refresh` có `HttpOnly`, `Secure`, `SameSite=Strict` và `Path=/api/xac-thuc`. Refresh token có hạn tối đa 7 ngày. Cơ sở dữ liệu chỉ lưu giá trị băm.
3. **Làm mới.** Mỗi refresh token chỉ dùng một lần. Web Locks tuần tự hóa thao tác cookie giữa các tab. BroadcastChannel chỉ đồng bộ trạng thái, không truyền token. Nếu mất phản hồi khi xoay cookie, yêu cầu đăng nhập lại. Không tự thử lại bằng cookie cũ. Dấu `ctsv.auth.uncertain` không chứa token.
4. **Thu hồi.** Dùng lại refresh token có thể làm mất các phiên của tài khoản. Đăng xuất dùng cookie, Origin và CSRF, không gửi Bearer. Cookie cũ trong cùng thế hệ còn hiệu lực có thể thu hồi thế hệ đó, không thu hồi thế hệ mới.
5. **Kiểm tra yêu cầu.** Các truy vấn danh mục Foundation thông thường kiểm JWT và liên kết tại chỗ. Yêu cầu nhạy cảm và thao tác ghi kiểm thêm trạng thái hiện hành. Kiểm quyền nghiệp vụ tại từng API kể cả khi JWT còn hạn.

Khóa SQL `sp_getapplock` với `LockOwner='Session'` trong đồng bộ thuộc kết nối SQL. Vòng đời khóa này độc lập với phiên đăng nhập.

## 3. API Auth

Đường dẫn gốc là `/api/xac-thuc`. Các phương thức dưới đây đối chiếu với [AuthController](../../../src/main/java/pbl6/ctsv/auth/AuthController.java). Chỉ thử bằng tài khoản giả lập được phép.

| Phương thức và đường dẫn | Cách dùng |
|---|---|
| POST `/dang-nhap` | Gửi `username`, `password`, Origin hợp lệ và `X-CSRF-Protection: 1`. Trả 200 và đặt cookie. |
| POST `/lam-moi-token` | Cookie và CSRF, không gửi body hoặc query. Trả 200, cấp access token mới và xoay cookie. |
| POST `/dang-xuat` | Cookie và CSRF, không gửi Bearer, body hoặc query. Trả 204. |
| GET `/toi` | Bearer. Trả thông tin tài khoản, không tự cấp hồ sơ sinh viên. |
| GET `/tai-khoan` | Tìm tài khoản theo `q`, `page`, `size`. Trang bắt đầu từ 0, tối đa 100 dòng. |
| GET `/tai-khoan/{idTaiKhoan}` | Đọc chi tiết tài khoản Auth và ETag. |
| POST `/tai-khoan` | Tạo đăng nhập Auth với `profileLinks` đã xác minh nếu có. Trả 201. |
| GET `/phan-quyen` | Cần `auth.rbac.read`. Truyền `accountId` khi cần xem vai trò đã cấp cho tài khoản. |
| PUT hoặc DELETE `/tai-khoan/{idTaiKhoan}/vai-tro/{idVaiTro}` | Cấp hoặc thu hồi vai trò Auth với `If-Match`. |
| PATCH `/tai-khoan/{idTaiKhoan}` | Thay `profileLinks` sau khi đối chiếu liên kết, dùng `If-Match`. |
| PUT `/tai-khoan/{idTaiKhoan}/trang-thai` | Khóa hoặc mở đăng nhập, trả 200 và ETag. |
| PUT `/tai-khoan/{idTaiKhoan}/mat-khau` | Đặt lại mật khẩu bằng quyền quản trị Auth, trả 204 và ETag. |
| PUT `/toi/mat-khau` | Người dùng tự đổi bằng Bearer, Origin và `X-CSRF-Protection: 1`. Gửi `currentPassword` và `newPassword`. Thành công trả 204, thu hồi các phiên, xóa cookie và đăng nhập lại. |
| GET `/noi-bo/tai-khoan/{idTaiKhoan}/trang-thai-bao-mat` | Chỉ gọi từ backend được cấp khóa dịch vụ và quyền nội bộ tương ứng. |

### Chính sách mật khẩu và lỗi

- Mật khẩu mới khi khởi tạo, tạo tài khoản, đặt lại hoặc tự đổi được phép có từ 1 đến 1.024 điểm mã Unicode hợp lệ. Cần ít nhất một ký tự ngoài khoảng trắng. Giữ nguyên khoảng trắng hai đầu. Auth đối chiếu mật khẩu hiện tại nguyên trạng.
- Xem [quy trình tạo lô và bàn giao mật khẩu](../authz-team-handover.md#tao-lo) để chọn phương án khởi tạo.
- Lỗi Auth dùng trường `code`. Phân biệt `400 CURRENT_PASSWORD_INVALID`, `400 PASSWORD_INVALID`, `401 TOKEN_REVOKED` và `409 VERSION_CONFLICT`. Không ghi token, mật khẩu hoặc cookie vào log, Git hoặc bằng chứng kiểm thử.

<a id="etag"></a>

## 4. Chọn ETag theo đối tượng ghi

| Đối tượng | Nguồn lấy ETag | Lệnh dùng phiên bản đó |
|---|---|---|
| Đăng nhập Auth | `GET /api/xac-thuc/tai-khoan/{idTaiKhoan}` | Thay vai trò đăng nhập, hồ sơ Auth, trạng thái hoặc mật khẩu qua Auth |
| Chi tiết tài khoản CTSV | `GET /api/ctsv/nen-tang/quan-tri/nguoi-dung/tai-khoan/{accountId}` | Hoàn tất, khóa/mở đăng nhập hoặc đặt lại mật khẩu qua CTSV |
| Danh tính CTSV | `GET /api/ctsv/nen-tang/quan-tri/phan-quyen/nguoi-dung/{userId}` | Cập nhật danh tính bằng `PATCH` tại cùng URL |

Giữ nguyên ETag trong `If-Match`. Nếu phiên bản cũ, đọc lại đúng đối tượng rồi đối chiếu trước khi ghi tiếp. Với lệnh thành công không trả ETag mới, thực hiện GET để lấy lại phiên bản. Không dùng giá trị `rowversion` thô để tự dựng ETag.

## 5. API Foundation cho dữ liệu nền và phân quyền MGHP hiện hữu

Dùng đường dẫn gốc `/api/ctsv/nen-tang`, Bearer và ID nội bộ CTSV. Các đường dẫn trong [FoundationController](../../../src/main/java/pbl6/ctsv/foundation/web/FoundationController.java) phục vụ các màn hình dữ liệu nền và phân quyền MGHP hiện hữu. `GET /nguoi-dung` ở nhóm này khác với `GET /quan-tri/nguoi-dung` của B2.1.

| Phương thức và đường dẫn | Quyền và cách dùng |
|---|---|
| GET `/toi/quyen-giao-dien` | Trả quyền giao diện cho các màn hình cũ. Với chức năng AUTHZ mới, dùng `/toi/quyen-han`. |
| GET `/danh-muc` | Tra danh mục theo `kind`. Có thể tra bằng `ids` hoặc tìm kiếm và phân trang. Không kết hợp hai cách trong một yêu cầu. |
| GET `/sinh-vien` | Chuyên viên MGHP tìm theo `q`, `page`, `size`. Danh sách không trả CCCD. |
| GET `/sinh-vien/{idSinhVien}` | Chuyên viên MGHP đọc chi tiết được phép của sinh viên. |
| GET `/hoc-ky/{idHocKy}` | Đọc học kỳ và ETag. |
| PUT `/hoc-ky/{idHocKy}/xac-minh` | Gửi `If-Match`, thứ tự, ngày bắt đầu, ngày kết thúc và căn cứ. Chặn thay đổi khi học kỳ đã được sử dụng. |
| GET `/qua-trinh-hoc/{idQuaTrinhHoc}/lich-su` | Đọc quá trình học và ETag của toàn bộ lịch sử. |
| PUT `/qua-trinh-hoc/{idQuaTrinhHoc}/xac-minh` | Gửi `If-Match` và căn cứ, giữ mã quá trình học. |
| POST `/qua-trinh-hoc/{idQuaTrinhHoc}/lich-su-trang-thai` | Thêm lịch sử trạng thái với `If-Match`. Trả 201 khi thành công. |
| POST `/qua-trinh-hoc/{idQuaTrinhHoc}/lich-su-lop` | Thêm lịch sử lớp theo ID lớp nội bộ với `If-Match`. Trả 201 khi thành công. |
| GET `/nguoi-dung` hoặc GET `/vai-tro-mghp` | Tra người dùng hoặc vai trò cho màn hình cấp quyền MGHP. |
| GET `/nguoi-dung/{idNguoiDung}/vai-tro-mghp` | Đọc tập vai trò MGHP của người dùng và ETag. |
| PUT hoặc DELETE `/nguoi-dung/{idNguoiDung}/vai-tro-mghp/{idVaiTro}` | Cấp hoặc thu hồi vai trò trong danh sách cho phép với `If-Match`. Giữ lịch sử và tránh tạo trùng. |

Các API học kỳ và quá trình học ở trên yêu cầu quyền chuyên viên MGHP. Nhóm cấp quyền MGHP kiểm quyền cục bộ `ctsv.roles.manage` theo cơ chế hiện hữu. Tài khoản có hồ sơ cán bộ không tự trở thành chuyên viên MGHP. Sinh viên không dùng API danh sách để xem sinh viên khác.

[SourceProfileController](../../../src/main/java/pbl6/ctsv/foundation/web/SourceProfileController.java) cung cấp `GET /ho-so-nguon` cho bộ chọn hồ sơ của Auth. Bộ chọn này giới hạn theo loại hồ sơ và các nguồn mà Auth cho phép. Bộ lọc lớp, khoa, khóa học và đơn vị ở màn Quản lý người dùng dùng `GET /quan-tri/nguoi-dung/bo-loc`.

## 6. Giao diện backend giữa các mô-đun

```text
AuthAccess.verifyAccessToken(String) -> Principal(issuer, accountId, tokenVersion)
AuthAccess.requireCtsvAccess(Principal, UUID mappedAccountId) -> State
FoundationAccess.authorize(Principal, boolean online, String capability) -> Identity
FoundationUsage.semesterUsed(long) / processUsed(long) -> boolean
```

Chỉ ánh xạ `dinh_danh_dang_nhap.ma_nha_cung_cap` và `ma_chu_the_dang_nhap` đã xác minh với `nguoi_dung.id`. Đối chiếu `issuer`, `sub`, trạng thái và quyền trong giao dịch. Không lấy người thao tác từ `accountId` do client gửi. Các `profileLinks` chỉ là bằng chứng liên kết nguồn đã xác minh.

`FoundationAccess` cần giao dịch cục bộ. Việc xác minh trạng thái Auth có thể dùng giao dịch riêng. Riêng luồng tạo và hoàn tất tài khoản CTSV dùng [AuthUserManagementPort](../../../src/main/java/pbl6/ctsv/auth/AuthUserManagementPort.java) trong giao dịch do Foundation quản lý. Các phân hệ dùng [FoundationAuthzPort](../../../src/main/java/pbl6/ctsv/foundation/api/FoundationAuthzPort.java) để kiểm quyền, không truy cập trực tiếp repository hoặc service nội bộ của Auth và Foundation.

## 7. Kiểm tra sau khi cài đặt

- **Sinh viên mẫu** có thể đọc danh mục trong phạm vi được cấp. API danh sách sinh viên phải từ chối tài khoản thiếu quyền.
- **Chuyên viên mẫu** có thể tra sinh viên thử theo mã đã chuẩn bị và xem dữ liệu học tập được phép.
- **Quản trị viên mẫu** thực hiện [kiểm tra quyền và giao diện DEV](../../../tools/dev/authz/README.md) sau khi đủ điều kiện cấp quyền.
- **Phiên đăng nhập** cần được kiểm trên HTTPS. Tải lại trang, làm mới lần lượt ở hai tab, sau đó đăng xuất và kiểm tra trạng thái ở tab còn lại. Không chụp phản hồi chứa token.
