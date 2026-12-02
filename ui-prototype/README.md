# Cổng CTSV · UI prototype DUT

Task 1 xây khung giao diện, điều hướng và phân quyền in-memory. Task 2 triển khai Quản trị Phân quyền bốn tab tại `/quan-tri/phan-quyen`; trang Đồng bộ và nghiệp vụ ĐRL vẫn là placeholder chờ Task 3–5. Dữ liệu và đăng nhập đều là **MOCK**, không gọi backend CTSV, Đào tạo, Office 365 hay CA_DUT.

## Mốc đối chiếu Task 2

`task2-baseline.sha256.json` lưu SHA-256 của source, tài nguyên, test và cấu hình tại mốc hoàn tất Task 2. Giữ nguyên file này khi phát triển tiếp để đối chiếu những file đã thay đổi. `node_modules/`, `dist/` và `test-results/` là dữ liệu sinh lại được, không thuộc mốc đối chiếu.

## Chạy và kiểm tra

Tại `CTSV_Workspace/ui-prototype/` (PowerShell, Node >=24.12):

```powershell
npm.cmd run dev
# http://127.0.0.1:5173/

npm.cmd run check && npm.cmd run build
```

Các script browser smoke tự đóng Chrome, chờ tiến trình thoát rồi xóa riêng profile tạm trong `finally`, kể cả khi smoke báo lỗi. Log và ảnh kiểm thử trong `test-results/` được giữ lại. Kiểm riêng cơ chế dọn: `node --test tests/browser-profile-cleanup.test.mjs`.

Dependency hiện tại đã đủ; Task 1 không thêm package UI, router hay icon. Login DUT và 9 tài khoản mẫu giữ nguyên tại `src/features/auth/`; mở **Tài khoản mẫu** trên trang đăng nhập để chọn nhanh.

## Tài khoản review

| Tài khoản | Phạm vi cần đối chiếu |
|---|---|
| `dev.admin` | Phân quyền, Đồng bộ, tra cứu và xác minh nền; không tự có nghiệp vụ ĐRL |
| `dev.admin2` | Phân quyền, tra cứu và xác minh; không có Đồng bộ, không cần staffId |
| `dev.cba` | CB A trong API §3.3: MGHP; ĐRL thiếu tạo đợt, upload và C9 |
| `dev.ctsv` | Đủ quyền CV ĐRL, gồm Đối soát ký số C9 được giao tường minh |
| `dev.ptp` | Xem đợt, gói hồ sơ duyệt, duyệt và công bố; không có upload/ký |
| `dev.cbdv.a` | CB ĐV A: Đơn vị và Lớp của ĐRL/SHCN đều ACTIVE |
| `dev.cbdv.b` | CB ĐV B: Đơn vị ĐRL HISTORY_ONLY; Lớp ĐRL ACTIVE |
| `dev.lt` | Cá nhân và Lớp ĐRL ACTIVE |
| `dev.sve` | SV E: Cá nhân ĐRL/MGHP ACTIVE, Học bổng HISTORY_ONLY; Lớp ĐRL HISTORY_ONLY |

Các payload CB A, CB ĐV A/B và SV E khớp nguyên bốn ví dụ tại `docs/authorization/api-contract.md` §3.3. Ca biên `CTSV_ACCESS_DENIED` và `ACCOUNT_DISABLED` có thể khởi tạo bằng options của `MockApiClient`; kiểm thử tự động xác minh trạng thái tương ứng.

## Bản đồ nguồn

- `src/main.tsx`: composition root duy nhất chọn `src/mock/runtime.ts`.
- `src/app/`: AppShell, Navbar, projection/guard điều hướng, Home và placeholder. CSS AppShell/Navbar lấy nguyên bản bảo tồn, gồm desktop 244px/72px, mức trung gian 218px và menu mobile.
- `src/features/auth/`: Login DUT giữ nguyên.
- `src/features/authz-admin/`: bốn tab quản trị, chỉ nhận `api: ApiClient` và `contextPath`, không import mock.
- `src/mock/authz/`: catalogue, resolver L1B, grant/DENY, ledger idempotency, audit và 14 endpoint quản trị cùng endpoint tra tài khoản.
- `src/features/drl/navigation.ts`: metadata các sub-menu ĐRL và mã quyền tương ứng; chưa triển khai nghiệp vụ.
- `src/shared/api/ApiClient.ts`: interface transport, ProblemDetail/ApiError và Fetch adapter. Headers revision được giữ cả trên response lỗi.
- `src/shared/authz/`: snapshot bất biến in-memory, bootstrap duy nhất, single-flight, ba kênh đồng bộ nóng và chống phản hồi đến muộn.
- `src/shared/navigation/`: URL History API và Link dùng chung, không thêm router.
- `src/shared/styles/tokens.css`, `src/shared/ui/`: bảng màu DUT; Icon, Button, Badge, Card, Tabs, Table, Modal, Banner, StateView.
- `src/mock/`: transport giả lập và bốn payload mẫu; UI không import mock. Login cũ vẫn sử dụng danh sách demo đã được yêu cầu bảo toàn.

Khi clone sang `ctsv/frontend/`, ghép các primitive chung vào cơ chế có sẵn của CTSV và thay factory mock tại composition root bằng Auth/client thật. `AuthzStore` nhận `ApiClient` và `options.canAccess(snapshot, path)` từ route resolver; có thể truyền `options.refreshSession` từ cơ chế refresh cookie hiện hành. Store không tự sở hữu token hoặc dựng endpoint refresh mới.

## URL và đồng bộ quyền

- Bốn khu vực: `/ca-nhan/{module}`, `/lop/{module}`, `/don-vi/{module}`, `/quan-ly/{module}`; module slug: `drl`, `mghp`, `hoc-bong`, `shcn`.
- Nền tảng: `/quan-tri/phan-quyen`, `/quan-tri/dong-bo`, `/nen-tang/sinh-vien`, `/nen-tang/xac-minh`.
- `HISTORY_ONLY` mở thẳng `?roundLifecycle=HISTORY`, có badge và banner chỉ đọc. ACTIVE có hai tab Đang mở/Lịch sử. Guard không thay quyết định anti-IDOR của backend cho deep-link chi tiết.
- Kênh 1: 403 `RELOAD_CAPABILITIES`, chỉ khi đã có quyền khu vực; single-flight, tối đa một lượt mỗi 5s; không gửi lại request 403.
- Kênh 2: `X-Authz-Revision` khác snapshot, debounce 500ms; giữ tín hiệu mới nếu một bootstrap cũ đang chạy.
- Kênh 3: focus/visibilitychange khi visible, throttle 30s.
- 401 refresh tối đa một lần nếu có adapter refresh; 401 không phục hồi hoặc 403 `ACCOUNT_DISABLED` kết thúc phiên. 403 `CTSV_ACCESS_DENIED` giữ màn thiếu quyền cổng. Lỗi mạng cho phép thử lại, không đăng xuất.
- Không lưu token/snapshot vào browser storage, không có Active Role Switcher hoặc `X-Active-Role`.

Ba nút trên dải ngữ cảnh: tải lại quyền; bật/tắt lỗi SPI ĐRL; bật/tắt giả lập đổi quyền qua 403. Nút thứ ba thu hồi quyền ĐRL/Đồng bộ trong mock, cập nhật revision và điều hướng về khu vực hợp lệ khi cần. Bấm lại để khôi phục. Khi đang bật giả lập SPI, nút **Thử lại** vẫn trả trạng thái lỗi cho đến khi tắt giả lập; các phân hệ khác và admin vẫn dùng được.

## Kiểm thử trình duyệt tùy chọn

Dùng Chrome đã cài trên Windows, không cần thêm thư viện. Chạy Vite trên cổng kiểm riêng rồi chạy smoke:

```powershell
npm.cmd run dev -- --port 5174
# Trong terminal khác tại ui-prototype:
node tests/browser-smoke.mjs
```

Script dùng profile headless riêng trong `test-results/`, kiểm Login/Home, gập/mở sidebar, cô lập SPI, đổi quyền không logout, đăng nhập lại, HISTORY_ONLY và mobile. Screenshot cũng nằm trong `test-results/`. Đây là kiểm prototype; không phải nghiệm thu backend hoặc toàn bộ WCAG bằng screen reader.

## Review Task 2 — Quản trị Phân quyền

Đăng nhập `dev.admin`, mở **Nền tảng CTSV → Quản trị Phân quyền**. Dữ liệu nằm trong bộ nhớ của trang: giữ qua đăng xuất/đăng nhập cùng trang; tải lại trình duyệt sẽ khởi tạo lại fixture. Đây là mock có validation/resolver thật trong JavaScript, không phải backend hay transaction SQL thật.

- **Cấp quyền cá nhân:** lọc 8 grant mẫu theo tài khoản/vai trò/phân hệ/trạng thái; `dev.cbdv.a` có lịch cấp MGHP trong tương lai, `dev.cbdv.b` có lượt Học bổng đã kết thúc. CB A (`dev.cba`, grant 412) có ba mục bỏ tích của ĐRL. Xem chi tiết để chỉnh thời hạn, DENY hoặc thu hồi qua modal có lý do. Cấp CV ĐRL mới mặc định bỏ tích C9. Đích `dev.no-staff` kiểm lỗi 422; `dev.disabled` kiểm lỗi 409. Tài khoản không có staffId vẫn được nhận `admin_ctsv` trên CTSV.
- **Ma trận vai trò:** bốn vai trò cấp trực tiếp tách khỏi bốn vai trò theo phân công. Chọn CV → ĐRL, bỏ C9 khỏi template rồi xem grant 412: dấu bỏ tích cũ chuyển sang nhóm ngoài template. Bật C9 lại không tự xóa DENY này. Mục bắt buộc quản trị luôn khóa.
- **Tắt / Bật khẩn cấp:** namespace CTSV có `ctsv.sync.manage`; tắt rồi bật để thấy Sidebar tự ẩn/hiện Đồng bộ sau debounce 500ms, phiên đăng nhập vẫn giữ. `admin_ctsv` và `ctsv.roles.manage` được bảo vệ. `dev.admin2` có DENY Đồng bộ riêng nên bật công tắc chung không tự cấp cho tài khoản này.
- **Nhật ký:** lọc tối đa 90 ngày, xem đối chiếu trước/sau cùng lý do và mã truy vết. Chỉ đọc.

Mọi mutation có lý do trim 5–500 ký tự. Các lệnh sửa dùng strong quoted If-Match, tạo grant dùng UUID v4 Idempotency-Key (replay, chống dùng lại key cho payload khác và chặn request đang chạy). Mock kiểm SoD theo khoảng nửa mở `[from,to)`, bảo vệ admin cuối cùng, cấm tự thu hồi/đặt hạn, giữ DENY khi đổi template và tăng đúng version catalog/tài khoản đích. Header revision là version của người gọi; sửa grant người khác tăng version của tài khoản đích, không tự đổi version actor.

Khi gặp 412, dùng **Tải lại bản mới nhất** trước khi quyết định gửi lại. Nếu đọc lại danh sách lỗi sau một lệnh ghi thành công, dùng **Thử lại** để chỉ tải dữ liệu; không gửi lại lệnh ghi.

Smoke Task 2 (Vite trên 5174):

```powershell
node tests/browser-authz-admin.mjs
```

Screenshot ghi tại `test-results/task2-*.png`, gồm bốn tab desktop/mobile, grant theo hiệu lực và modal. Kiểm tự động không thay thế nghiệm thu bằng screen reader.

## Review Task 3 — Quản trị Đồng bộ

Đăng nhập `dev.admin`, mở `/quan-tri/dong-bo`. Trang gồm dải sức khỏe toàn CTSV và ba tab: **Tài nguyên (26)**, **Gói & Tiến độ**, **Lịch sử lượt**. Bảng tài nguyên thống nhất có tìm kiếm không dấu, lọc nhóm/trạng thái và phân trang; nhóm được ghi trên từng dòng. Dải tổng quan cho phép lọc nhanh trạng thái. Chỉ số ĐRL là phần phụ để kiểm Đường đọc 1. Mẫu ban đầu đạt 13/15: cán bộ lỗi giữa lượt, GVCN bị bỏ qua theo DAG. Chọn **Kích hoạt đồng bộ → Chạy lại phần chưa đạt → Xem kế hoạch**, đọc modal DAG/chế độ và cảnh báo bốn phân hệ, rồi xác nhận để lên 15/15. Bạn cũng có thể chạy lại từ tab Gói & Tiến độ; gói vừa nhận sẽ tự được chọn để theo dõi. Nút chạy lẻ chỉ mở khi các cha đạt. Gói đang chạy giữ toàn bộ phạm vi đến khi kết thúc; phạm vi độc lập vẫn chạy được.

**Kịch bản giả lập** là nút phụ trên đầu trang, mở modal riêng. Chọn `SOURCE_EPOCH_CHANGED`, áp dụng rồi chọn Kích hoạt đồng bộ → Gói ĐRL: chương trình bị chặn trước khi mở export, các con bị bỏ qua, nhánh cán bộ tiếp tục. Checkpoint cũ không che lỗi. Chọn `INTERRUPTED` rồi chạy Gói ĐRL để dừng worker ở sinh viên. Chuyển về nguồn ổn định và chạy lại phần chưa đạt để phục hồi bằng gói mới tham chiếu gói cũ. Không có nút xóa checkpoint, ép trạng thái hoặc scheduler.

`src/features/sync-admin/` chỉ nhận `api: ApiClient` và `contextPath: '/quan-tri/dong-bo'`; không import mock. `src/mock/sync/` chứa catalogue/DAG, state và worker mẫu. Mọi API Đồng bộ kiểm `ctsv.sync.manage` trực tiếp từ resolver Task 2. `dev.admin2` bị DENY; bỏ tích quyền này hoặc tắt khẩn cấp từ Phân quyền trả 403 `RELOAD_CAPABILITIES` ngay, gồm request đang dùng snapshot quyền cũ. Worker đã được nhận tiếp tục độc lập; công tắc quyền chặn truy cập và kích hoạt mới, không biến thành nút hủy gói.

Tiến độ được lưu trước lượt đầu và sau mỗi bước bằng **sessionStorage chỉ cho metadata vận hành Đồng bộ của tab**. Không lưu token hoặc snapshot phân quyền. Chuyển route hoặc đăng xuất/đăng nhập cùng trang vẫn giữ worker và groupId. Tải lại toàn trang tạo runtime mới, đánh dấu các gói cũ còn RUNNING là INTERRUPTED sau khi worker tài liệu cũ đã kết thúc; không tự replay POST. Nếu browser chặn storage, UI ghi rõ chỉ giữ trong bộ nhớ. Đây là mô phỏng lưu bền theo tab, không phải DB/lease hay khả năng khôi phục worker backend thật. Phân quyền Task 2 vẫn chỉ ở bộ nhớ và khởi tạo lại khi reload.

API dưới đây là seam **của prototype**, không thay cho contract backend được duyệt. Prefix `/api/ctsv/nen-tang/quan-tri/dong-bo`:

| Method / path | Nội dung |
|---|---|
| GET `/trang-thai` | 26 tài nguyên, điều kiện Đường đọc 1, gói và `allowedActions[]` |
| GET `/ke-hoach?scope=DRL\|ALL\|SINGLE&resourceCode=...&retryOfGroupId=...` | DAG, full/incremental dự kiến, điều kiện chặn và planToken |
| POST `/goi` | `{ scope, mode: 'auto', resourceCode?, retryOfGroupId?, planToken? }` + `Idempotency-Key`; 202 và groupId |
| GET `/goi/{groupId}` | Metadata tiến độ gói đã lưu; GET không điều khiển worker |
| GET `/lich-su` | `resourceCode`, `groupId`, `status`, `page`, `size` (tối đa 100); tách lượt export / lỗi trước lượt / bỏ qua / chưa bắt đầu |
| POST `/mo-phong` | Đổi phản hồi nguồn mẫu khi không có gói chạy; cũng kiểm quyền Đồng bộ |

PlanToken cũ trả 409 `SYNC_PLAN_CHANGED`; phạm vi chồng trả `SYNC_SCOPE_BUSY`; chạy lẻ thiếu cha trả `SYNC_PARENT_NOT_READY`. Khóa idempotency dùng lại với payload khác trả `IDEMPOTENCY_KEY_REUSED`; retry cùng lệnh trả cùng groupId. Lỗi và response đều mang revision quyền hiện hành. Lịch sử chỉ có thông điệp được kiểm soát, không trả dữ liệu nguồn thô, credential hoặc chuỗi kết nối.

Nguồn mẫu mở đủ binding để review giao diện; điều đó không khẳng định `staff`/`class-advisors` ở Đào tạo thật đã mở. Đường đọc 1 ở đây chỉ là chỉ báo readiness của prototype. Chưa triển khai Task 4 hoặc nghiệp vụ ĐRL.

Smoke Chrome (Vite ở 5174): `node tests/browser-sync-admin.mjs`. Ảnh giao diện mới trong `test-results/sync-redesign-*.png`. Bảng dùng một kiểu phân trang (10/20/50/100 dòng) cho tài nguyên và lịch sử; danh sách gói có 5/10/20 dòng. Tài nguyên hiện phân trang trên snapshot 26 dòng của API hiện tại; lịch sử phân trang tại API. Chuyển tab giữ bộ lọc trong phiên của trang. GET lịch sử chạy tuần tự khi tab đang mở, không bị polling tổng quan hủy khi response chậm. Unit và browser smoke không thay nghiệm thu toàn bộ WCAG bằng screen reader.


## Review Task 4 — Biểu mẫu bất biến, Đợt, Lịch & Hạn cá nhân

Mở `/quan-ly/drl/bieu-mau` hoặc `/quan-ly/drl/quan-ly-dot` với tài khoản mẫu **dev.ctsv**. **dev.cba** chỉ vào được Biểu mẫu; quyền `drl.round.manage` của tài khoản này bị DENY nên menu và URL trực tiếp Quản lý đợt bị chặn. Mọi request mock kiểm lại `MockAuthzBackend.state` hiện hành, gồm thay đổi grant/template/Kill-switch, không dùng snapshot UI để cấp quyền.

- **Biểu mẫu:** RL2120 v1 đã niêm phong gồm đủ 5 nhóm, 16 tiêu chí chấm, 36 hướng dẫn và 6 ngưỡng. Chọn nhóm bên trái, bật Hiện hướng dẫn hoặc mở tab Ngưỡng xếp loại. Tạo mới từ đầu bắt đầu bằng cây trống; thêm nhóm, tiêu chí, hướng dẫn và ngưỡng ở trong trình soạn cục bộ. Điều chỉnh sao chép nội dung vào trình soạn rồi gửi trọn cây để tạo ID mới và phiên bản MAX+1 cùng mã. Không có lưu đè, xóa bản đã niêm phong hay bản nháp qua API. Bỏ nhóm/dòng trong trình soạn chỉ thay nội dung đang nhập trước khi tạo phiên bản mới.
- **Đợt:** 3 fixture gồm một Đã công bố lịch sử, một Đang mở trong khung LT và một Đã lập ở kỳ sau. Tạo mới ghim học kỳ/mẫu; học kỳ còn đợt chưa công bố bị chặn. Thời gian nhập/hiển thị UTC+7, wire lưu UTC. Mốc lịch trước khung LT chỉnh được theo thứ tự; khi khung LT bắt đầu chỉ còn kết thúc LT được gia hạn. Lịch không được nuốt/cắt hạn riêng đang hiệu lực. Đợt công bố chỉ đọc.
- **Hạn cá nhân:** đợt `2610RL01` có 18 phiếu synthetic, gồm chưa xác nhận, đã xác nhận và lớp đã chốt. Tab Gia hạn cá nhân có tìm kiếm/phân trang, ba cột hạn chung/riêng/hiệu lực. Cấp, sửa, hủy chỉ mở theo `allowedActions` của phiếu. Hủy trả hạn riêng về null; lịch sử lý do/trước-sau/người/giờ được giữ. Phiếu xác nhận hoặc lớp chốt không được mở lại. Không có điểm nháp hoặc điểm SV trong DTO quản lý hạn.
- **Task 5:** hai tab Danh sách xét và Phân công & Mở đợt đã có chọn/bổ sung, gợi ý, lưu phân công, mở đợt và thay người. Chấm điểm và ký số (Task 6–7) chưa triển khai.

`src/features/drl/` chỉ nhận ApiClient và contextPath; `src/mock/drl/` giữ state, validation, queue lệnh và ledger riêng. `tools/import-rl2120.py` xác minh đúng byte/SHA-256 cả bốn CSV theo manifest rồi sinh `src/mock/drl/rl2120-v1.json`; không sửa nguồn `docs/`. Seed đi qua validation và niêm phong. ID phiên bản/nhóm/dòng/ngưỡng mới đều được remap; ngưỡng/trần truyền chuỗi thập phân không quá 2 chữ số lẻ, không tự làm tròn.

API sau là seam của prototype, chưa thay contract backend được duyệt. Prefix `/api/ctsv/drl/quan-ly`:

| Method / path | Hành vi |
|---|---|
| GET `/bieu-mau?search&page&size`, `/bieu-mau/{formVersionId}` | Danh sách/chi tiết phiên bản với actions từng cấp |
| POST `/bieu-mau` | Tạo mã mẫu mới v1, kiểm/niêm phong toàn cây |
| POST `/bieu-mau/{formVersionId}/dieu-chinh` | Kế thừa bản nguồn; strong If-Match; baseFormVersionId và mã mẫu phải khớp |
| GET `/danh-muc/bieu-mau`, `/danh-muc/bieu-mau/{id}`, `/danh-muc/hoc-ky` | Đọc phụ trợ cho người có quyền quản lý đợt, không cấp quản trị biểu mẫu |
| GET/POST `/dot`, GET `/dot/{roundId}` | Liệt kê/tạo/đọc đợt đã ghim |
| PATCH `/dot/{roundId}/lich` | Bốn mốc lịch UTC + reason; kiểm lại giờ server/If-Match/phụ thuộc |
| GET `/dot/{roundId}/han-ca-nhan`, `/dot/{roundId}/han-ca-nhan/{ballotId}` | Metadata hạn, xác nhận/chốt, chi tiết lịch sử hạn; không trả điểm |
| POST `/dot/{roundId}/han-ca-nhan/{ballotId}/cap-han`, `/sua-han`, `/huy-han` | extendedSelfDeadline + reason, strong If-Match, action đúng trạng thái |

Collection dùng `{ items, page, allowedActions, meta }`, offset page từ 0/size mặc định20 tối đa100. Item/detail/sub-resource có actions riêng. Detail trả strong ETag gắn kind/ID/version/hash toàn body thực trả, response mang giờ server/revision quyền/no-store. Tất cả lệnh ghi có UUIDv4 lowercase Idempotency-Key; fingerprint SHA-256 gồm path ID thật/query/body. Replay kiểm quyền rồi trả biên nhận gốc trước ETag/trạng thái mới. Dữ liệu, audit, receipt commit cùng candidate state được tuần tự hóa trong JavaScript; đây không phải SQL transaction/rowversion thật. Mẫu bất biến và cây con từ chối ghi trực tiếp với409 DRL_FORM_IMMUTABLE. Validation trả ProblemDetail với errors.field trỏ đường dẫn dòng/trường.

Dữ liệu và ledger ĐRL chỉ trong bộ nhớ runtime, giữ qua đăng xuất/đăng nhập trong cùng trang, tải lại toàn trang khởi tạo lại fixture. Không lưu token, snapshot quyền hoặc dữ liệu ĐRL vào browser storage. Đây là prototype/mock, không phải nghiệm thu SQL/DEV hay nguồn Đào tạo thật. Lịch seed tương đối giờ server để đợt đang mở luôn có ca thao tác; nội dung RL2120 giữ đúng nguồn chuẩn.

Chạy smoke với Vite ở5174: `node tests/browser-drl-admin.mjs`; ảnh `test-results/task4-*.png`. Unit gồm bảo toàn nguyên CSV, bất biến cây, queue/cạnh tranh, ETag/replay, biên lịch/hạn, quyền và UI giữ nội dung khi412 hoặc đọc lại lỗi. Bàn giao chỉ ghi nhận bằng chứng prototype; chưa kiểm bằng screen reader.


## Task 5 — Danh sách xét và phân công (prototype)

Mở `/quan-ly/drl/quan-ly-dot` bằng `dev.ctsv`. Đợt `2610RL01` vẫn ở khung LT: đọc 18 phiếu (gồm SV vắng nguồn), xem hạn và phân công; LT lớp–đợt201 đã ký, GVCN lớp–đợt202 có lượt PENDING_SAVE nên chặn thay đúng vai trò. GVCN lớp–đợt201 còn thay được, có lý do, ETag riêng và lịch sử. `dev.cba` bị DENY quản lý đợt; hiệu lực Kill-switch được kiểm trực tiếp tại mỗi request.

Nguồn mock ban đầu 13/15: đăng xuất, vào `dev.admin` → Quản trị Đồng bộ → Gói & Tiến độ → Chạy lại phần chưa đạt → xem DAG → Xác nhận chạy. Đợi ĐRL15/15, đăng xuất rồi vào lại `dev.ctsv` trong cùng trang. Chọn đợt Đã lập `2620RL01` để thử C3/C4, ba chế độ chọn, phân công và Mở đợt. Tìm `102260013` để thêm một SV với mặc định Khoa CNTT hợp lệ. Sau mở đợt, bổ sung `04001` sẽ tạo lớp/Khoa Điện mới; cần chọn Phó trưởng khoa601 làm Đại diện Khoa trước khi bổ sung thành công. Fixture có 0/1/2 Trưởng khoa đủ điều kiện, SV thiếu/NULL/0 HP, kết quả chính thức, khác khóa cá nhân/lớp ghép và cán bộ thư ký/không phải giáo viên.

`FoundationSource` là dữ liệu normalized synthetic; GVCN nguồn gắn lớp–học kỳ. Một `DrlAssignmentValidator` áp dụng cho mọi đường ghi và gợi ý. MockSyncBackend dùng chung với ĐRL, giữ lease trọn Đường đọc1 tới commit; gói Sync chồng phạm vi bị chặn. Đường đọc2 tra các định danh đã gắn bằng PK, không lọc hiện diện và không bị khóa bởi Sync. Mở đợt/thay người cập nhật membership cùng revision quyền trong bộ nhớ; quyền vai trò khác của cùng người vẫn giữ.

Endpoint Task5 dưới prefix `/api/ctsv/drl/quan-ly`:

| Method / path | Hành vi |
|---|---|
| GET `/dot/{id}/danh-sach`, `/phan-cong`, `/phan-cong/lop/{scopeId}`, `/phan-cong/khoa/{scopeId}` | Đường đọc2; danh sách xét lọc/phân trang, chi tiết phân công có ETag riêng |
| GET `/dot/{id}/ung-vien`, `/phan-cong/ung-vien-phan-cong` | Đường đọc1; C3/C4, tìm người theo scope, phân trang |
| POST `/dot/{id}/danh-sach/xem-truoc` | Preview toàn phạm vi với sourceToken; không tạo receipt ghi |
| POST `/dot/{id}/danh-sach/bo-sung` | Chọn/bổ sung nguyên tử, bỏ qua trùng thành công kể cả0 SV; OPEN yêu cầu đủ người cho từng phạm vi mới |
| PUT `/dot/{id}/phan-cong/lop/{scopeId}`, `/phan-cong/khoa/{scopeId}` | Hoàn thiện phân công CREATED; If-Match riêng |
| POST `/dot/{id}/goi-y`, `/mo-dot` | Gợi ý chỉ chỗ trống; kiểm toàn bộ trước mở CREATED→OPEN; If-Match của đợt |
| POST `/dot/{id}/phan-cong/lop/{scopeId}/thay-nguoi`, `/phan-cong/khoa/{scopeId}/thay-nguoi` | OPEN reassign theo đúng vai trò/người cũ/phạm vi, lý do5..500, If-Match riêng, lịch sử/audit |

Wizard giữ form và cùng Idempotency-Key sau lỗi trước commit, kể cả phải đọc lại preview. Với lệnh tổ chức Task5 chưa được chấp nhận (validation/nguồn/ETag), ledger không ghi nhận receipt; vì vậy sửa nội dung rồi gửi cùng key được phép. Lệnh đang xử lý hoặc đã commit vẫn ràng buộc fingerprint và trả409 nếu dùng lại key cho payload khác. Key bổ sung có scope người–đợt–thao tác; không có thao tác xóa sinh viên, ép trạng thái, chấm điểm hay ký.

Kiểm: `npm.cmd run check` và `npm.cmd run build`. Với Vite5174, chạy `node tests/browser-drl-organization.mjs`; ảnh và log trong `test-results/task5-*`. Smoke dùng Chrome headless, thao tác UI desktop1440 và mobile390, nguồn/API đều mock trong prototype; không dùng backend/SQL hay CA thật.


## Luồng tổ chức đợt sau chỉnh UX

- **Tạo đợt:** nhập thông tin và chọn học kỳ/biểu mẫu ở bước1, thiết lập lịch ở bước2. Quay lại vẫn giữ nội dung. Validation tự mở đúng bước và focus trường lỗi. Tạo xong đi thẳng đến chọn SV.
- **Danh sách xét:** workspace trong trang, không dùng modal dài. Cột lọc giới hạn lớp theo Khoa, khóa/hệ theo từng SV; đổi Khoa xóa lớp không còn phù hợp. Xem trước tách rõ số thêm, trùng, không đạt và thiếu dữ liệu. Có đủ toàn bộ kết quả, theo lớp và từng SV.
- **Rà soát theo Khoa:** danh sách Khoa ở trái, Đại diện Khoa và các lớp ở phải, hiển thị tên người thay cho ID. Phạm vi đã gắn chỉ đọc; phạm vi mới chỉnh bằng modal chọn người nhỏ. CREATED có thể hoàn thiện phân công sau; OPEN vẫn bắt buộc đủ người trong cùng lệnh bổ sung.
- **Phân công & Mở đợt:** điều hướng Khoa, số lớp/SV và vị trí còn thiếu; tìm lớp, lọc lớp thiếu người. Bổ sung xong có nút Tiếp tục phân công. Tab hạn đổi nhãn thành **Gia hạn**; quy tắc hạn riêng giữ nguyên.
- **Tải và phục hồi:** chuyển Khoa chỉ thay vùng bảng, bộ lọc/điều hướng còn nguyên. Phản hồi cũ không ghi đè lựa chọn mới. Nội dung chọn SV còn khi chuyển tab. Lỗi preview/commit nhận focus để đọc được sau cuộn; source503 có đường sang Đồng bộ. Mobile thu gọn bộ lọc bằng nút Bộ lọc sinh viên.

Kiểm UX: `node --test tests/round-workflow.test.mjs`; smoke Chrome với Vite5174: `node tests/browser-drl-admin.mjs` và `node tests/browser-drl-organization.mjs`. Ảnh/log mới nằm trong `test-results/round-ux-*`. Tất cả vẫn là prototype/API mock; các quy tắc nghiệp vụ, quyền và điểm dừng trước chấm/ký không thay đổi.
