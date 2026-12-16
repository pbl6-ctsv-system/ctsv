# Chuyên viên xem PDF mẫu biên bản trước khi lưu — 13/12/2026

**Cập nhật tiếp theo cùng ngày:** owner chốt hai mẫu song song và ký Pha 2. [Bản sửa mới](two-forms-20261213.md) thay dropdown/mô hình một mã và ba ô ký trong mô tả lịch sử bên dưới; API preview hiện nhận query `bieuMau`.

Nguồn yêu cầu: owner đối chiếu ảnh BM_CNL_01 với phần thông tin hành chính của CVPP-09. Đã đọc các mẫu `NGHIEP_VU/BM_CNL_01.docx`, `BM_CNL_02.docx`. Giữ các thay đổi SHCN có sẵn, không commit/push, migration, seed hoặc cấp quyền.

## Nguyên nhân và kết quả

Năm trường trong ảnh là cấu hình hành chính dùng chung, chưa phải toàn bộ biên bản. Tên Khoa/lớp/GVCN, lịch họp, điểm danh và nội dung thuộc từng biên bản. Tuy nhiên, nút xem mẫu trước đây chỉ dựng HTML minh họa, không đưa cấu hình hành chính vào và không cho thấy bố cục PDF. Đây là phần thiếu của giao diện.

Tab **Mẫu biên bản** của đợt đã tạo nay đặt thông tin hành chính cạnh **Xem trước PDF biểu mẫu**. PDF đã lưu tự được tải khi mở tab. Khi sửa thông tin, PDF cũ được gỡ; bấm **Xem trước thay đổi bằng PDF** để dựng đúng bản đang nhập, không cần lưu trước. Trong **Sửa mẫu → Xem trước**, các mục chưa lưu cũng được đưa vào PDF. Có tải PDF và mở **Xem PDF mẫu đã lưu** ở cửa sổ lớn. Hủy request, rời tab, đổi version hoặc lỗi sẽ xóa bản xem trước không còn phù hợp và thu hồi blob URL. Không tự retry POST.

BM_CNL_01 có khổ A4 dọc, mã mẫu, đầu trang/quốc hiệu/tiêu ngữ/ngày, tiêu đề/lần/học kỳ/năm học, Kính gửi, GVCN/lớp, điểm danh, thời gian/địa điểm, căn cứ/nội dung, kiến nghị và ba vị trí ký. Học kỳ dùng tên thay vì mã 2610. Tiêu đề mục kết quả mặc định rút gọn được trình bày đầy đủ theo mẫu giấy; tiêu đề chuyên viên tự sửa vẫn được thể hiện. BM_CNL_02 dùng bố cục tổng hợp Khoa riêng. Nội dung dài/mục bổ sung xuống dòng và phân trang; không điền tên/điểm danh giả. Đã mở ảnh sinh từ PDF thật để đối chiếu.

Hai operation mới GET/POST cùng đường dẫn `.../{dotId}/mau-bien-ban/xem-truoc-pdf` trả PDF tạm qua response. GET kiểm `shcn.dot.read`; POST dùng `shcn.dot.prepare`, DTO whitelist và CAS hiện có. Kiểm Auth/scope trước parse/lookup; đọc snapshot trong transaction, render ngoài transaction rồi kiểm lại quyền/version. Không gọi ManagedFiles, không tạo văn bản/audit ghi/yêu cầu ký hoặc cập nhật root. [Contract và Catalog](minutes-template-preview-api.md), OpenAPI `dot-nhap.openapi.json` 2.3.0, 16 operation.

## Kiểm chứng

| Kiểm tra | Kết quả | Phạm vi |
|---|---|---|
| Backend `Mau*Test,Cv03ContractTest,RoundTemplateSaveTest` | **74 PASS**, không failure/error/skip | Unit/MockMvc, IAM/repository doubles; PDFBox render thật. Gồm 10 ca HTTP mới, 4 ca renderer mới |
| Renderer sau đối chiếu nhãn/tiêu đề tùy chỉnh | **4 PASS** | Chạy lại đúng 4 ca trên sau chỉnh sửa cuối |
| Frontend hồi quy tập trung | **69 PASS**, không fail/skip | Model/session, abort/fencing/revoke/409, adapter byte PDF/JSON/size, SSR và consumer liên quan |
| `npm.cmd run build` | **PASS, exit 0** | TypeScript/Vite; cảnh báo chunk >500 kB hiện hữu |
| Chrome desktop DEV | **6 nhóm PASS** | Chuyên viên GET PDF, sửa hành chính chưa lưu, thêm mục chưa lưu; PP GET 200/POST 403; SV API/route 403; không ghi nghiệp vụ |
| PDF response và ảnh | **PASS** | PDFBox đọc lại marker hành chính/mục chưa lưu, A4 một trang ở fixture ngắn; ảnh Chrome và ảnh PDF được xem trực tiếp |

Lệnh từ `ctsv`:

```powershell
mvn -o "-Dmaven.repo.local=C:/Users/Miu Miu/.m2/repository" "-Dtest=Mau*Test,Cv03ContractTest,RoundTemplateSaveTest" test
mvn -o "-Dmaven.repo.local=C:/Users/Miu Miu/.m2/repository" "-Dtest=MauTemplatePdfGeneratorTest" test
```

Lệnh từ `ctsv/frontend`:

```powershell
node --test tests/shcn-minutes-template.test.mjs tests/shcn-template-pdf-preview.test.mjs tests/shcn-round-notice.test.mjs tests/shcn-round-ui.test.mjs tests/shcn-rounds.test.mjs
npm.cmd run build
```

Node 22.14, Java 21.0.8, Maven 3.9.16 cache offline; dependency/lockfile giữ nguyên. Harness browser: `frontend/e2e/shcn-template-pdf-preview.mjs`, wrapper DPAPI cục bộ `target/shcn-mau-pdf-browser.ps1`. Dùng credential DEV hiện hữu trong RAM, không ghi token/password/storage state. Lượt đầu chụp quá sớm khi plugin PDF còn đang vẽ; đã bổ sung thời gian chờ paint và kiểm lại ảnh, không dùng ảnh nền đen để kết luận PDF đã hiển thị. Đọc PDF response còn phát hiện tên học kỳ nguồn đã chứa “năm học 2026-2027”; renderer nay bỏ phần năm trong nhãn học kỳ trước khi in năm học riêng. Đã bổ sung assertion cho dữ liệu này; không bỏ assertion để che lỗi.

Evidence: `target/shcn-mau-pdf-{backend-final,render-final,fe-regression-final,fe-build,launcher-build}.log`; `target/shcn-mau-pdf-20261213/{browser-report.json,01-stored-template.pdf,02-unsaved-administration.pdf,03-unsaved-section.pdf,standard-bm-cnl-01.pdf,*-page-1.png,inspect-*.json,preservation.json,source-jar.json}`. Các assertion RED khi chưa có feature được giữ trong log PDF unit/FE ban đầu; không tính lỗi harness/build ban đầu là PASS.

## DEV và phạm vi

DEV được cập nhật bằng launcher `dev.ps1 stop/build/start`, có SHCN settings hiện hữu: FE `https://127.0.0.1:5173`, BE `https://127.0.0.1:8443`, SQL `localhost:52661`, `DEV2022/ctsv_dev`, owner marker `ctsv-local-dev-v1`, compatibility 160, collation `Vietnamese_100_CI_AS_SC`. Launcher kiểm Flyway và Hibernate; V1–V81 giữ nguyên. Smoke dùng Auth/HTTPS/SQL/PDFBox thật, không intercept API; chỉ POST render tạm, **0 lệnh ghi SHCN**. Không gọi CA hoặc storage ngoài.

Mở tài khoản `dev.chuyenvien`, đợt **68 / học kỳ 2610 / NHAP** → **Mẫu biên bản**. Đợt hiện có thông báo nháp **41**, do thao tác sau lần seed; không reset hoặc tải thay. Đợt đã ký **3**, thông báo **38**, request **30 completed**, file **23**, vẫn một attempt/receipt và chưa phát hành. Snapshot trước/sau chứng minh **25/25 nhóm** gồm bảng SHCN, IAM/profile/ledger và hồ sơ ký được bảo toàn; lịch sử **81/81 migration** không đổi. Hash lớp đã kiểm thử và migration trong JAR DEV khớp source/target.

Đây là PDF **mẫu trống của đợt đã tồn tại**, chưa phải PDF biên bản có nội dung thực hoặc tài liệu đã ký. Luồng cấu hình mẫu lồng trong màn hình tạo đợt chưa có dotId vẫn giữ preview HTML hiện hữu. Không triển khai thêm luồng lập/ký biên bản lớp, không kiểm mobile. MockMvc không thay SQL integration test độc lập; chưa có DB test riêng hoặc nghiệm thu G8/UAT cho thay đổi này.
