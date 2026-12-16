# Chuyên viên quản lý đợt SHCN — 14/12/2026

Nguồn được owner giao: `NGHIEP_VU/UPDATE_CHUYEN_VIEN_QUAN_LY_DOT_SHCN.md`. Yêu cầu này thay cách bố trí lần sinh hoạt/căn cứ và nút sửa mẫu ở các bàn giao 13/12, giữ capability/phân quyền Phó phòng, schema/Flyway V1–V81 và dữ liệu lịch sử.

## Hành vi hiện hành

- **Cấu hình & Đối tượng:** giữ thông số/bảng đối tượng/Sửa thông tin, bỏ form lần sinh hoạt và nút lưu riêng. Danh sách/bộ lọc/tạo/xóa nháp và tab xếp lịch giữ các điều kiện hiện có.
- **Mẫu biên bản:** Chuyên viên thấy tên/trạng thái và danh sách đánh số các mục, badge Cố định/Bắt buộc/Tùy chọn. **Chỉnh sửa mẫu biên bản** dùng được khi xem 01 hoặc 02, chỉ khi đợt/mẫu cho phép. Trạng thái chờ ký, đã ký, phát hành có nhãn lý do chỉ xem. Phó phòng vẫn có `<dl>` gọn và hai PDF, không có form sửa.
- **Một modal:** tên mẫu, thêm/xóa/đổi tên/đổi bắt buộc/sắp xếp mục tùy chỉnh; ba mục hệ thống khóa sửa và nút di chuyển. Nhóm **Thông tin đầu trang biểu mẫu (tùy chọn)** đóng mặc định, gồm lần sinh hoạt, tiêu đề và kính gửi mẫu lớp. Một lệnh PUT khi bấm **Lưu mẫu**, giữ nguyên căn cứ đang lưu. Có validation đúng trường, xem PDF nháp trước lưu, CAS và đọc lại khi 409/mất phản hồi; không tự gửi lại lệnh lưu.
- **PDF mẫu:** tự tải khi mở/đổi chế độ/sau lưu; bỏ nút Xem trước PDF. Giữ tải/phóng to; lỗi có nút Thử lại. Modal sửa vẫn có bước Xem trước cho dữ liệu chưa lưu. Mẫu Khoa vẫn dùng cấu trúc cố định, không nhận mục tùy chỉnh của lớp.
- **Thông báo & Trình ký:** bỏ hẳn card căn cứ và module/form metadata không còn dùng. Upload chỉ hiện khi Nháp/Bị trả lại, ô file và nút ghép cùng hàng; giữ một ghi chú giới hạn tệp. Card PDF có padding, tóm tắt số trang Thông báo/Phụ lục/phiên bản; checkbox một dòng, trình/xóa nháp cùng hàng. Khi chờ ký/đã ký/phát hành không còn card upload chỉ để giải thích khóa.
- **PDF nhiều trang:** thêm `continuous` và `compact` tùy chọn, mặc định false. Khi continuous và không chọn vùng ký, render lần lượt mọi trang trong một vùng cuộn, giữ zoom/xoay/tải và số trang; compact bỏ tiêu đề/nguồn lặp. Chỉ có một render task hoạt động, hủy đúng khi đổi file/zoom/rotation, giữ kích thước giấy khi vẽ lại. `renderKey` có SHA và guard nhận callback để kết quả cũ không báo sẵn sàng cho tài liệu mới. Phó phòng đang duyệt/ký vẫn dùng từng trang mở tại trang cuối phần Thông báo; PDF đã ký (cả bản gốc khi xem lại) dùng liên tục. Default viewer của consumer khác giữ pager, footer và chọn vùng ký.

## Backend và contract

`DotRepository.countInSemester` đọc số đợt bằng JPQL trên Entity hiện hữu, trong transaction bắt buộc. `MauService.saveWithRound` của luồng tạo đợt dùng `max(1,count)` (tính cả root vừa persist) nếu lần sinh hoạt thiếu/trống; giữ tiêu đề/nơi nhận/căn cứ và giá trị lần do caller nhập. Vẫn cùng **SERIALIZABLE transaction** của `DotService.create`; không có bước gợi ý/ghi riêng. PUT mẫu đợt cũ không đánh số lại. Không backfill các đợt đã có.

[Contract/Catalog](minutes-template-preview-api.md), OpenAPI đợt **2.5.0**, thêm quyết định về mặc định này; không đổi endpoint/shape JSON/quyền. API PATCH căn cứ giữ nguyên cho consumer phát hành về sau, frontend không đặt ô căn cứ tại đây. Xuất Excel vẫn chỉ cho prepare theo yêu cầu Phó phòng trước.

Phụ lục mới: thiếu lần thì bỏ cả cụm LẦN, không ghép tên đợt dài vào tiêu đề; có lần thì bỏ prefix “Lần” trùng, căn cứ bỏ prefix “số” trùng. Chỉ áp dụng cho lần render mới, không sửa file đã ghép/ký.

Khoảng cách bảng BM_CNL_02 đã là **18pt** trong source hiện tại, rộng hơn 16pt mà tài liệu đề nghị từ bản cũ 8pt. Giữ giá trị này; test tọa độ và PDF response thực đo chênh baseline **23pt**, không chạm bảng, mẫu Khoa thường vẫn hai trang.

## Kiểm chứng bản cuối

| Tầng | Kết quả thực chạy |
|---|---|
| Backend unit/MockMvc/contract/PDF | **300 PASS**, 0 fail/error/skip; đúng pattern `Mau*Test,Dot*Test,ThongBaoAppendixLayoutTest,ThongBaoPdfMergerTest` |
| Frontend model/Node/TSX SSR, gồm shared PDF | **226 PASS**, 0 fail/skip; toàn bộ `shcn-*.test.mjs` và `shared-pdf.test.mjs` |
| TypeScript/Vite | **PASS**, exit 0; không đổi dependency, cảnh báo chunk lớn hiện hữu |
| Chrome 1280×1000, mọi API mô phỏng, không DB/CA | **10 nhóm PASS**: sửa/lưu từ mode 02 và khóa mục hệ thống; lý do khóa/Phó phòng; PDF nháp liên tục/zoom/xoay/nút ngang; hai role xem bản ký; chọn ký không đặt ở Phụ lục; 409; mất phản hồi; retry PDF; default viewer/StrictMode/đổi tệp; SHA đổi lúc vẽ không nhận readiness cũ |
| Chrome DEV 1280×1100, Auth/HTTPS/SQL/PDFBox/ManagedFiles thật | **7 nhóm PASS**: Chuyên viên đủ tab/cấu trúc/hai template; PDF đã ký mọi trang/đổi bản/zoom/xoay; Phó phòng ba tab và PDF liên tục; template chỉ đọc; default shared pager/footer/geometry thật; Excel/quyền; dữ liệu không đổi |
| PDF/XLSX artifact | **PASS**: hai PDF response đúng vai trò ký, lớp một trang/Khoa hai trang và khoảng cách 23pt; hai Phụ lục cục bộ có/không có lần đúng tiêu đề; XLSX thật bảy cột/ba lớp |
| Bảo toàn/DEV | **25/25 nhóm dữ liệu và 81/81 Flyway** không đổi; JAR khớp class service/repository/PDF đã kiểm; launcher READY |

Lệnh từ `ctsv`, Java 21.0.8/Maven 3.9.16 cache offline:

```powershell
mvn -o "-Dmaven.repo.local=C:/Users/Miu Miu/.m2/repository" "-Dtest=Mau*Test,Dot*Test,ThongBaoAppendixLayoutTest,ThongBaoPdfMergerTest" test
```

Lệnh từ `ctsv/frontend`, Node 22.14:

```powershell
node --test tests/shcn-*.test.mjs tests/shared-pdf.test.mjs
npm.cmd run build
```

Evidence ở `target/shcn-specialist-ui-20261214/`: `backend-red.log`, `backend-final.log`, `frontend-red.log`, `frontend-final.log`, `build-final.log`; `synthetic-verified/report.json` và `real-final/browser-report.json`/ảnh desktop; `response-verification.log`, `artifacts/`, `preservation.json`, `source-jar.json`, `inspect-*.json`. PDF/Excel response dùng để đối chiếu đầu ở `real/`; backend không đổi giữa hai smoke thành công. Harness hiện hành: `frontend/e2e/shcn-specialist-ui.mjs`, `frontend/e2e/shcn-specialist-ui-real.mjs`; tái dùng fixture shared-PDF hiện có. Credential/header chỉ giữ trong RAM, không lưu storage state.

RED trước sửa: **4/20 backend** và **4/4 ca frontend mới** thất bại đúng hành vi thiếu. Lượt hồi quy trung gian phát hiện restub Mockito gọi answer ngoài transaction; đã dùng `doAnswer`, giữ assertion trong transaction và chạy lại đúng ca. Expected upload cũ ở trạng thái chờ ký được cập nhật theo yêu cầu mới. Test loader notice đã đổi sang đường dẫn tương đối file, tránh phụ thuộc cwd. Chrome fixture lỗi PDF một lần và đếm GET tuyệt đối bị ảnh hưởng bởi GET bị hủy khi StrictMode mount: đã đọc DOM, giữ context, chỉnh fixture giữ lỗi đến retry và đo số fetch trước/sau zoom, chạy lại đúng ca rồi toàn bộ. Helper artifact có lỗi cú pháp `var` khai báo nhiều biến, đã sửa và chạy thành công; không tính lượt lỗi là PASS. Test metadata bị gỡ cùng chức năng cũ theo yêu cầu, các ca UI mới thay thế chúng.

## Thử trên DEV và giới hạn

FE **https://127.0.0.1:5173**, BE **https://127.0.0.1:8443**, SQL **localhost:52661 / DEV2022/ctsv_dev**, marker `ctsv-local-dev-v1`, compatibility 160, collation `Vietnamese_100_CI_AS_SC`. Đã launcher stop/build/start, không migrate/seed/cấp quyền.

Dùng **dev.chuyenvien**, mở `/shcn/dot-sinh-hoat?dotId=68`. Đợt **68 và 3 hiện đều Đã duyệt ký**, đủ 3/3 lịch; nút sửa ẩn kèm lý do đúng trạng thái. Phó phòng dùng **dev.phophong**, Sinh viên **dev.shcn.sinhvien** bị chặn quản lý. Không đổi trạng thái các đợt để demo. Chuyên viên tạo đợt Nháp mới hoặc mở đợt Bị trả lại mới có thao tác chỉnh mẫu; lần được tính lúc tạo và vẫn sửa được trong nhóm tùy chọn.

Smoke thật có **0 lệnh ghi nghiệp vụ SHCN**, không gọi CA/upload/trình/trả lại/ký. Auto-number khi tạo, lưu mẫu nháp, các trạng thái Nháp/Bị trả lại/chờ ký/phát hành và tài khoản kiêm nhiệm được kiểm bằng unit/MockMvc/Chrome mô phỏng khi DEV không có đúng fixture; không báo thành kiểm ghi SQL thật. Không chạy SQL IT tạo mới/reset DB hoặc luồng phát hành CV-10/LICH-02. Default shared viewer được kiểm với bytes thật qua fixture component, không tuyên bố toàn bộ MGHP/BGH UAT. Review độc lập G8/UAT và mobile chưa thực hiện. Không commit/push/PR/merge.
