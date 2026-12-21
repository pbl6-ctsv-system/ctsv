# Demo và nguồn triển khai UI DRL-108 / DRL-109

**Phiên bản 1.0-ui · Khung UI đã được người dùng chốt.**

Production có bổ sung ngày 21/12/2026 theo yêu cầu owner: một phiếu hiện hành dùng khối thông tin gọn, các tập nhỏ ẩn phân trang, tab và phân trang dùng thành phần M1. Quy tắc nằm tại UI-BRIEF §4.1 và §10. Demo 1.0-ui và số đo phía dưới giữ nguyên mốc phác thảo; kiểm các bổ sung production bằng `e2e/drl/personal.mjs` và `e2e/drl/class.mjs`.

Đọc **[UI-BRIEF.md](UI-BRIEF.md)** trước khi triển khai. Đây là bản phác thảo chuẩn về màn hình, luồng điều hướng, thứ tự cột, nguồn điểm, hộp thoại, trạng thái, responsive, thành phần chung và tiêu chí nghiệm thu hai task. [reference.json](reference.json) là danh mục quyết định hiển thị trực tiếp trong demo, không thay thế contract nghiệp vụ/API.

## Mở demo

Từ `ctsv/frontend/`:

```powershell
node .\node_modules\vite\bin\vite.js --configLoader native --config prototypes/drl-108-109/vite.config.mjs
```

Mở <http://127.0.0.1:5193/>. Mặc định là phiếu tự đánh giá. Thanh **NGUỒN ĐỐI CHIẾU UI** là công cụ xem mẫu, không thuộc UI sản phẩm.

- **Màn hình:** chọn một trong năm màn hình hoặc Bản đối chiếu thiết kế.
- **Tình huống:** trước giờ, hết hạn, hạn bổ sung, xác nhận, điểm lớp đã lưu, chốt/công bố, chỉ đọc, loading/empty/error, thu hồi quyền và lỗi ghi/đọc lại.
- **Ngữ cảnh thử:** SV, SV kiêm LT, GVCN chỉ đọc. Đây không phải role-switcher hoặc AuthzStore thật.
- **Đối chiếu:** xem quyết định đã chốt và phần Chờ contract; mở bản phác thảo chuẩn.
- **Đang nhập → Hết hạn / Gia hạn / Thu hồi:** chọn tình huống này, sửa điểm rồi dùng các nút mô phỏng sự kiện để kiểm giữ nội dung chưa lưu, khóa/mở ghi và che nội dung khi mất quyền đọc.
- Nút đặt lại hoặc refresh khởi tạo dữ liệu giả. Điểm chỉ ở RAM, không lưu nháp vào localStorage/URL.

| Mẫu | URL khi server đang chạy |
|---|---|
| Danh sách phiếu SV | `/?screen=self-list&scenario=ready&actor=sv` |
| SV đối chiếu hai tổng | `/?screen=self-list&scenario=class-scored&actor=sv` |
| Phiếu tự đánh giá | `/?screen=self-ballot&scenario=ready&actor=sv` |
| Danh sách lớp LT | `/?screen=class-list&scenario=ready&actor=lt` |
| Tổng quan lớp | `/?screen=class-overview&scenario=ready&actor=lt` |
| Phiếu chấm lớp | `/?screen=class-ballot&scenario=ready&student=sv002&actor=lt` |
| Lớp đủ điều kiện chốt | `/?screen=class-overview&scenario=class-ready&actor=lt` |
| GVCN chỉ đọc | `/?screen=class-overview&scenario=ready&actor=gvcn` |
| Thay đổi hạn khi đang nhập | `/?screen=self-ballot&scenario=deadline-change&actor=sv` |
| Quyết định đối chiếu | `/?screen=reference` |

## Dùng làm nguồn đối chiếu

1. Bố cục hiện tại và các bổ sung Q12–Q14 đã được chốt trong hội thoại: bảng danh sách SV và LT có **Điểm cá nhân → Điểm lớp**, không có xếp loại; hết hạn còn quyền đọc giữ phần chưa lưu và khóa ghi.
2. `approved` trong reference.json là lựa chọn đã được xác nhận; `contract` là ràng buộc nguồn chuẩn; `pending-contract` chỉ phần nối API/route/read model cần hoàn thiện trước code phụ thuộc, không phải đề xuất UI còn bỏ ngỏ.
3. UI-BRIEF là nguồn mô tả UI duy nhất của gói này. Bản JSON chỉ ghi quyết định ngắn; README này chỉ hướng dẫn chạy và lưu giới hạn/bằng chứng.
4. Business, Architecture, API và Plan vẫn quyết định luật, quyền và contract. Các mục phải đồng bộ trước triển khai được tập trung tại UI-BRIEF §11. Chưa sửa năm tài liệu chuẩn, navigation thật, Backend hoặc DB trong lượt phác thảo.
5. Sau khi nối dịch vụ thật, kiểm theo các mã UI-108, UI-109 và UI-SHARED tại UI-BRIEF §12; không xem kết quả demo là nghiệm thu hai task.

## Nguồn dữ liệu và tái sử dụng M1

Demo import trực tiếp AppShell, token `--ed-*`, DrlChrome, ModalDialog, StatusTag, NoticeBanner, StatePanel, SearchBox, SegmentedControl, EditorialTabs. Không sửa các file dùng chung hoặc tạo cơ chế Auth thứ hai.

`form.json` trích nội dung từ bốn CSV RL2120: **5 nhóm, 16 tiêu chí chấm, 36 hướng dẫn**. `sourceHashes` lưu hash byte của nguồn theo [manifest RL2120](../../../../docs/database/DuLieuFull_DUT/DRL/manifest.md). Không sửa CSV hoặc dùng bản trích này để seed DEV.

Danh tính/lớp/điểm/thời gian là synthetic. Ghi điểm, quyền và thay đổi thời hạn là **SIMULATED**. Auth, API nghiệp vụ, SQL, SYNC, DEV **không kết nối**. Không có họp, PDF, ký, điều chỉnh hoặc lệnh công bố. Demo không thay thế code tính điểm DRL-107.

## Kiểm tra lại

Từ `ctsv/frontend/`:

```powershell
.\node_modules\.bin\tsc.cmd --noEmit -p prototypes/drl-108-109/tsconfig.json
node .\node_modules\vite\bin\vite.js build --configLoader native --config prototypes/drl-108-109/vite.config.mjs
node prototypes/drl-108-109/verify.mjs
npm.cmd run build
npm.cmd test
```

`verify.mjs` dùng Chrome headless qua `playwright-core` và axe hiện có; không cài dependency. Mặc định chạy toàn bộ. Khi cần tái hiện một nhóm có thể đặt `DRL_UI_CASE` bằng regex tên ca; report chỉ đếm ca thực chạy, phải bỏ biến khi nghiệm thu bộ đầy đủ. `evidence/verification.json` và ảnh là output sinh lại được; `.cache/`, `dist/`, `evidence/` không đưa vào Git.

## Bằng chứng và giới hạn

Nền source: `feature/drl@402874178a07c12a9a36d9ab4761012df7f31565` cùng prototype chưa commit. Hai thư mục scoring DRL-107 untracked có trước được giữ nguyên. Lượt phác thảo chỉ sửa gói `frontend/prototypes/drl-108-109/`, không đổi threshold/assertion cũ để làm xanh và không cập nhật tiến độ.

Kết quả dưới đây trên bản **1.0-ui**, cwd lệnh là `ctsv/frontend/`, Windows/Chrome headless, không dùng DB hoặc profile nghiệp vụ:

| Phép kiểm | Kết quả thực chạy |
|---|---|
| `tsc --noEmit -p prototypes/drl-108-109/tsconfig.json` | Exit 0, strict TypeScript. |
| Vite build prototype bằng lệnh phía trên | Exit 0, 65 module, đầu ra `dist/` riêng trong prototype. |
| `node prototypes/drl-108-109/verify.mjs` | **54 chạy, 54 pass, 0 fail, 0 error, 0 skip**. Gồm năm màn hình/ba viewport, hai nguồn điểm đúng thứ tự, không xếp loại, nháp/validation/đồng thời request UI, hai nguồn 0, chốt, giữ bộ lọc, hết hạn khi đang nhập, gia hạn/thu hồi và focus sau cả thành công lẫn phục hồi. Report có `uiVersion: 1.0-ui` tại `evidence/verification.json`. |
| `npm.cmd run build` của frontend hiện hành | Exit 0; vẫn có cảnh báo chunk lớn hơn 500 kB từ ứng dụng hiện hành, không đổi ngưỡng. Log `evidence/frontend-build.txt`. |
| `npm.cmd test` của frontend hiện hành | **899 chạy, 899 pass, 0 fail, 0 error, 0 skip**. Log `evidence/frontend-unit.txt`. Production source/config/dependency không đổi sau lượt chạy này; test không thay kiểm prototype riêng. |
| Liên kết/anchor và nguồn dữ liệu | 11 liên kết nội bộ/anchor trong README và brief đúng; bốn hash CSV không đổi, đủ 5 nhóm/16 tiêu chí/36 hướng dẫn. |
| Standards review | 0 phát hiện còn mở sau khi sửa focus kết quả sau đóng dialog tại consumer; Shared không đổi. |
| Spec review | 0 phát hiện còn mở; đã sửa câu chữ khóa thao tác đóng dialog trong lúc pending. |
| Floor Guard / phạm vi | Không thêm dependency, hạ ngưỡng, bỏ test cũ, suppression, sửa Shared/Backend/CSV/DB hoặc cập nhật Plan. Các thay đổi nằm trong gói phác thảo. |

Ba ca bổ sung cột điểm/sự kiện hạn đã chạy đỏ đúng thiếu hành vi rồi xanh. Các ca focus sau xác nhận/chốt và phục hồi đã tái hiện đỏ; sau sửa thứ tự focus sau cleanup dialog, bốn ca tập trung đạt rồi bộ đầy đủ 54/54 đạt. Các lần fail ban đầu là lỗi prototype đã xử lý, không phải bằng chứng tích hợp production.

**Accessibility nền:** link logo AppShell M1 có accessible name “DUT · Trang chủ” thiếu chữ đang hiển thị “Công tác Sinh viên”. Quét toàn trang giữ chi tiết trong `evidence/accessibility-reference.json`; checker chỉ nhận diện chính xác lỗi nền này để tách khỏi lỗi mới. Không sửa Shared trong phạm vi demo và không tuyên bố toàn trang đạt WCAG.

**Chưa chứng minh:** quyền/nháp ở server, rollback/audit, tranh chấp hai tab hoặc DB thật, tải lớn/phân trang và đổi lịch thực tế. Ca legacy dùng bản sao mẫu synthetic để kiểm trần nhóm, không đổi mẫu RL2120 hay CSV. Nghiệm thu tích hợp phải thực hiện riêng theo Plan và Development.
