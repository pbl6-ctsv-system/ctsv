# Báo cáo Khoa: PDF và ký số — SHCN-BCK-02

> Cập nhật 27/12/2026: nhánh Thư ký chuyển sang `shcn.baoCaoKhoa.manage` qua Authz, sau khi SHCN xác minh nhiệm vụ còn hiệu lực và đúng khoa. Nguồn DEV giả lập được bật riêng, mặc định tắt. Thư ký đọc biên bản/PDF đầu vào, lập/sửa/xem trước/ký bước 1 và đối soát bằng cùng permission; Trưởng khoa tiếp tục dùng `shcn.baoCaoKhoa.signTruongKhoa`, Chuyên viên dùng `shcn.kienNghi.manage`. Các mã read/prepare/signThuKy bên dưới là dấu nghiệp vụ nội bộ hoặc mô tả lịch sử, không còn là quyền IAM cần cấp thêm. V141 mới được chuẩn bị, owner tự đồng bộ/migrate và bật DEV. [Runbook](secretary-dev-authz-20261227.md).


> Authz 23/12/2026. Trưởng khoa ký bước 2 dùng checkDynamic(KHOA, SHCN, shcn.baoCaoKhoa.signTruongKhoa) sau khi xác minh chức trách nguồn còn hiệu lực. Không dùng role IAM Trưởng khoa cũ. Nhánh Thư ký giữ nguyên. Hợp đồng quyền hiện hành xem [ánh xạ API](authz-api-mapping-20261223.md); các mô tả role IAM cũ bên dưới chỉ còn áp dụng cho nhánh Thư ký đã hoãn.


Từ 23/12/2026, Chuyên viên đọc hồ sơ ký và PDF qua `shcn.kienNghi.manage` khi báo cáo đã hoàn tất gửi CTSV. Thông báo khi hoàn tất chỉ gửi tới tài khoản liên kết đang hoạt động có quyền hiệu lực này. Quyền theo khoa tuân theo [quy tắc hiển thị báo cáo](bao-cao-khoa-api.md).

Sửa lỗi theo yêu cầu owner 16/12/2026: **giữ trigger V80**, rút đề xuất V100. Chuẩn bị toàn bộ GOC trong transaction nhận chữ ký Thư ký, trước enqueue khi báo cáo vẫn `DANG_SOAN`. Bước Trưởng khoa và worker/đối soát không đổi cờ gửi, kể cả báo cáo lịch sử có cờ false. Lỗi chuẩn bị rollback transaction và không dispatch chữ ký. UI hỗ trợ đối soát phiên hiện tại; không mở khóa ký mới hoặc tự retry. [Bằng chứng và giới hạn](head-signing-recovery-20261216.md).

Phần 4, 15/12/2026: Trưởng khoa thuần chỉ đọc dossier/PDF sau khi Thư ký ký gửi (`CHO_TRUONG_KHOA_KY` / hoàn tất); bản nháp/chờ Thư ký trả 404, kể cả tải trực tiếp file và trường hợp uploader fallback. Việc ký bước 2 trước khi trình cũng trả 404 để không tiết lộ bản nháp. Thư ký có prepare trên đúng Khoa vẫn soạn/xem/đối soát; CV chỉ hồ sơ hoàn tất. Luồng CA/ACK/CAS/unknown và tệp đã ký không đổi.

Cập nhật 15/12/2026 theo `UPDATE_BAO_CAO_KHOA_BCK.md`, sửa thời điểm theo owner 16/12/2026: toàn bộ GOC hợp lệ được chọn tự động khi tạo nháp và trước chấp thuận ký bước 1; chốt ký bước 2 chỉ dùng danh sách đã khóa. UI không chọn/bỏ chọn kiến nghị. Digest vẫn gắn nội dung in PDF, không gắn flag. Snapshot thiếu số lần dùng thứ tự đợt cùng học kỳ, tối thiểu 1 cho Detail/PDF mới; không thay bytes hoặc digest của PDF cũ đã chấp thuận ký. Những mô tả lựa chọn thủ công bên dưới là lịch sử BCK-02 trước cập nhật này.

Contract và catalog 11 cột: [bao-cao-khoa-signing.openapi.json](../../src/test/resources/shcn/bao-cao-khoa-signing.openapi.json). Kế thừa API soạn báo cáo BCK-01; chưa có UI BCK-03 trong task này.

Các route dưới `/api/shcn/bao-cao-khoa/{id}` đều cần một `Authorization: Bearer …`, trả `Cache-Control: private, no-store`. POST cần JSON và `X-CSRF-Protection: 1`. GET không nhận body/query. Không có trả lại.

| Method / suffix | Capability | Status | Body |
|---|---|---|---|
| POST `xem-truoc-pdf` | `shcn.baoCaoKhoa.signThuKy` | 200 | `{ "version": "AAAAAAAAAAA=" }` |
| POST `thu-ky-ky` | `shcn.baoCaoKhoa.signThuKy` | 202 | version + vùng ký |
| POST `truong-khoa-ky` | `shcn.baoCaoKhoa.signTruongKhoa` | 202 | version + vùng ký |
| GET `ho-so-ky` | `shcn.baoCaoKhoa.read` hoặc quyền ký đúng Khoa | 200 | — |
| POST `doi-soat-ky` | Quyền ký đúng bước và chính người đã đồng ý ký | 202 | `{ "version": "AAAAAAAAAAA=" }` |

`version` là Base64 canonical của rowversion 8 bytes hiện tại từ hồ sơ ký; dùng token mới sau mỗi thao tác. Vùng ký gồm `x`, `y`, `width`, `height` là số PDF points, gốc dưới trái; `soTrang` là số nguyên từ 1 (bỏ qua thì dùng trang cuối). Hai vùng gợi ý ở trang cuối: bước 1 `(60,60,180,70)`, bước 2 `(320,60,180,70)`. Backend kiểm bounds và không chồng vùng ký, không nhận email/chứng thư từ client.

Response `HoSoKy` có `id`, `version`, `trangThai`, `sha256TapDuLieu`, ba file `tepGoc` / `tepSauBuoc1` / `tepHoanTat`, trạng thái yêu cầu ký, mã lỗi, các cờ thao tác và danh sách bước ký. File có `id`, `tenTep`, `sha256`, `ready`; tải qua `/api/ctsv/tep/{id}/noi-dung` theo policy. Trưởng khoa/Thư ký có quyền đọc đúng Khoa tải mọi trạng thái; Chuyên viên CTSV chỉ thấy báo cáo/file sau `HOAN_TAT_DA_GUI_CTSV`; ngoài phạm vi trả 404.

Luồng: `DANG_SOAN → CHO_THU_KY_KHOA_KY → CHO_TRUONG_KHOA_KY → HOAN_TAT_DA_GUI_CTSV`. Khi Thư ký xác nhận, khóa phiên bản PDF và tập lựa chọn kiến nghị; bước 2 ban đầu pending, chưa gắn đích danh. Trưởng khoa có capability đúng Khoa xác nhận sẽ được gắn vào bước 2 cùng transaction; không tự chọn một người khi Khoa có nhiều người có quyền.

Digest canonical gắn Mục I và toàn bộ 6 mục II, không gắn các cờ chọn kiến nghị. Sửa nội dung sau preview yêu cầu sinh lại PDF (`409 SHCN_NOI_DUNG_DA_THAY_DOI_CAN_XEM_LAI_PDF`); token cũ trả `409 VERSION_CONFLICT`. Khác vai trò trả 403; chéo Khoa trả 404. Tọa độ sai/chồng trả 400 `CA_GEOMETRY_INVALID` / `CA_GEOMETRY_OVERLAP`. Chứng thư/email/CA user/serial trùng trả 409 `CA_SIGNERS_NOT_DISTINCT` trước enqueue bước 2; worker kiểm lại trước ký. Lỗi cấu hình/dịch vụ trả 503 theo ProblemDetail. `202` chỉ xác nhận đã lưu yêu cầu, client đọc lại hồ sơ để biết kết quả.

Worker dùng CA DUT hiện có qua `PhanCongSigningGateway`, không có runtime stub. TEST dùng `officer.e@dut.udn.vn` rồi `staff.c@dut.udn.vn`; PRODUCTION dùng profile cán bộ đúng nguồn SIS. Chỉ upload PDF ở bước 1 và ký tiếp cùng CA document ID ở bước 2. Kiểm incremental update, hash và CMS trước khi lưu artifact mới. Thông báo Trưởng khoa sau bước 1 và Chuyên viên sau bước 2 cùng transaction với artifact/trạng thái; cập nhật `ma_truong_khoa` và `ngay_gui_ctsv` cùng lần hoàn tất.

Lỗi được CA xác nhận chưa ký: bước 1 về `DANG_SOAN`, bước 2 giữ `CHO_TRUONG_KHOA_KY`. Khi POST mất phản hồi hoặc đã có receipt nhưng lỗi tải/lưu/commit, giữ khóa và hồ sơ đối soát; không phát lại upload/sign. Đối soát chỉ GET CA hoặc dùng receipt đã lưu, tiếp tục cùng operation/file. Không mở khóa nội dung đã có thể được ký.

SQL/HTTPS IT thật: [BaoCaoKhoaSigningHttpIT](../../src/test/java/pbl6/ctsv/shcn/baocaokhoa/BaoCaoKhoaSigningHttpIT.java), chỉ bật `-Dshcn.bck02.test.enabled=true` trên DB riêng đã được cấp. Guard yêu cầu `SHCN_BCK02_TEST_DATABASE=ctsv_shcn_bck02_test_<suffix>`, instance `DEV2022`, owner là login hiện hành, compat160, collation `Vietnamese_100_CI_AS_SC`, marker `shcn_bck02_owner=SHCN-BCK-02`, và `P00_SQL_PORT`. Không tạo/migrate/reset/provision DB.

Fixture cần đợt đã phát hành, báo cáo `DANG_SOAN` chưa preview, đầy đủ Mục I/II và ít nhất một kiến nghị GOC thuộc báo cáo. Các biến `SHCN_BCK02_TEST_SOURCE`, `REPORT`, `RECOMMENDATION`, `SECRETARY`, `HEAD`, `OTHER_FACULTY` (Trưởng khoa Khoa khác), `SPECIALIST`, `DENIED`, `CA_PROVIDER_ID`, `CA_CATEGORY_ID` đều dùng cùng prefix `SHCN_BCK02_TEST_`. Profile CA/Cloudinary cần cấu hình thật qua cơ chế server hiện có; không ghi secrets vào source. IT có tác động ký thật và commit lịch sử bất biến, chỉ chạy khi được cấp đích/fixture cho task.

Chưa chạy IT thật khi chưa có DB được cấp. Unit/MockMvc/CA loopback không thay bằng chứng SQL Server, CA DUT và lưu trữ thật.
