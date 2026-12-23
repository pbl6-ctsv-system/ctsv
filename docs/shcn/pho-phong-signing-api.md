# SHCN-PP-03 — hợp đồng ký thông báo

Cập nhật Authz ngày 23/12/2026, OpenAPI **2.0.0**. Dùng [ShcnNoticeAccess](../../src/main/java/pbl6/ctsv/shcn/shared/access/ShcnNoticeAccess.java) với quyền quản lý của chính `userId` trong SHCN. `shcn.thongBaoDot.manage` cho xem hồ sơ, `shcn.thongBaoDot.approveSign` cho xem và xử lý duyệt. Phó phòng thuần chỉ đọc bản đã trình và đúng trạng thái đợt. Tải PDF gốc hoặc đã ký dùng cùng quyền và phạm vi, không dựa vào người tải lên.

Đối soát yêu cầu đúng tài khoản đã xác nhận, đúng người ký, bước ký và yêu cầu ký. Người duyệt khác vẫn đọc được hồ sơ theo quyền, cờ `choPhepDoiSoat` không bật cho họ. Hồ sơ ký kiểm lại quyền sau khi đọc metadata tệp. Worker dùng quyền chuẩn trước mỗi lần chuyển sang bước gửi CA, giữ nguyên cách xử lý lượt có biên nhận để tránh ký lại. Các bước kiểm tra chữ ký không thay đổi.

Nguồn: TASKS_SHCN_PHA2.md, PP-03 §2–8; hồ sơ tài liệu ký SHCN; schema V1–V81. Consumer CVPP-09. Bổ sung bốn operation bên dưới, giữ nguyên năm operation CV-08.

| Domain | Function | Description | URL/API | Method | Authorization | Header | RequestParam | RequestBody | Response | Reference |
|---|---|---|---|---|---|---|---|---|---|---|
| SHCN | Thông báo | Hồ sơ ký | `/api/shcn/dot-sinh-hoat/{dotId}/thong-bao/{id}/ho-so-ky` | GET | shcn.thongBaoDot.manage hoặc shcn.thongBaoDot.approveSign, global SHCN | Bearer | — | — | 200 HoSoKy | PP-03 §2,5 |
| SHCN | Thông báo | Trả lại | cùng base + `/tra-lai` | POST | shcn.thongBaoDot.approveSign, global SHCN | Bearer, JSON | — | `{version,lyDo}` | 200 HoSoKy | PP-03 §2,7 |
| SHCN | Thông báo | Duyệt ký | cùng base + `/duyet-ky` | POST | shcn.thongBaoDot.approveSign, global SHCN | Bearer, JSON | — | `{version,soTrang?,x,y,width,height}` | 202 HoSoKy | PP-03 §2,6 |
| SHCN | Thông báo | Đối soát | cùng base + `/doi-soat-ky` | POST | shcn.thongBaoDot.approveSign, global SHCN | Bearer, JSON | — | `{version,lyDo}` | 202 HoSoKy | PP-03 §2,7 |

ID là chuỗi bigint dương, version là Base64 canonical của rowversion **thông báo**, 8 byte; mọi lệnh khóa đợt trước thông báo, kiểm trạng thái cả hai và CAS thông báo. Quyền kiểm trước parse/lookup, Auth + Foundation còn hiệu lực và phạm vi toàn trường. JSON strict, không query/field thừa; lý do chứa chữ, tối đa 4000 UTF-16; tọa độ hữu hạn, x/y không âm, width/height dương, nằm gọn MediaBox PDF thực. `soTrang` bỏ qua dùng trang cuối Thông báo, chỉ 1..soTrangThongBao; không cho ký phụ lục.

HoSoKy: `dotId,id,version,trangThai,soTrangThongBao,choPhepKy,choPhepTraLai,choPhepDoiSoat,tepGoc,tepDaKy,yeuCauKy,lichSu`. File `{id,name,size,sha256,ready}`; yêu cầu `{id,status,mode,errorCode,step}`; bước `{status,signerName,signerEmail,signedAt,certificateSerial,page,x,y,width,height}`. Lịch sử `{id,hanhDong,lyDo,thoiDiem}`. Giá trị chưa có nullable; tệp ký chỉ trả khi verified/cryptographic_verified. Bản NHAP 404 với Phó phòng không có prepare. File gốc/ký dùng policy SHCN và chỉ CV/PP có read toàn trường hiện hành được đọc.

401/403/404 theo Auth/scope; 400 VALIDATION_ERROR; 409 VERSION_CONFLICT/STATE_CONFLICT, SHCN_DANG_KY_SO, SHCN_DA_KY_SO, SHCN_CAN_DOI_SOAT_KY, RECONCILIATION_UNAVAILABLE; 503 SIGNING_CONFIGURATION_REQUIRED/DEPENDENCY_UNAVAILABLE. `Cache-Control: private, no-store`; lỗi ProblemDetail có code/traceId và authzAction khi bị Authz từ chối. Chỉ TEST/PRODUCTION, adapter ctsv-shcn-pp-tb-v1; file đã ký dừng tại Phó phòng, không phát hành.

Lệnh ký ghi consent và queue trước dispatch. CA/file ngoài SQL TX; lease chống worker trùng. Lỗi chắc chắn chưa ký trả prepared/waiting, giữ cả hai root chờ ký; receipt đã có chỉ download/store lại. Kết quả ngoài chưa rõ chặn ký/trả lại, đối soát theo external ID, không tự POST ký lại. Hoàn tất lưu artifact và review approved rồi chuyển cả hai root DA_DUYET_KY nguyên tử; trả lại cancelled + review returned + cả hai root BI_TRA_LAI nguyên tử. Mọi fixture SQL test rollback; kiểm DEV thật dùng ledger/target guard và kiểm lại trạng thái trước ghi.

`certificateSerial` là serial danh mục opaque của CA, có thể dạng DUT-SEED-*, không parse như DER/X.509 hex. Đối soát GET không coi `file_hash` CA là hash input bất biến: provider có thể đổi nó thành hash revision ký. Input đã chốt ở CTSV, hash output CA, bảo toàn revision gốc và CMS vẫn phải khớp. Summary CA có thể thiếu serial/certificate UUID; receipt phục hồi ghi rõ provenance, giữ binding chứng thư từ consent. Kết quả DEV và lựa chọn giữ chữ ký TEST officer.e của owner: [bàn giao PP-03](pp03-20261210.md).
