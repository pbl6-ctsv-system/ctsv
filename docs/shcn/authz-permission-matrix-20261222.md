# Ma trận permission SHCN để tích hợp AUTHZ — 22/12/2026

**Cập nhật ngày 23/12/2026** — [V122](../../src/main/resources/db/migration/V122__shcn_authz_catalog.sql) khai báo 15 mã quyền cho 7 vai trò Authz trong trần và bộ quyền mặc định. Vai trò động `khoa` chỉ có hai mã SHCN dành cho Trưởng khoa là `shcn.phanCongKhoa.manage` và `shcn.baoCaoKhoa.signTruongKhoa`, cùng phạm vi `DON_VI`. Đã chuyển các nhóm Kiến nghị, Đợt, Mẫu, Lịch họp, Thông báo, Phát hành, Tổng hợp, Phân công khoa, Biên bản/lịch của LT–GVCN–SV và nhánh Trưởng khoa đọc/ký trong mã nguồn. Có contributor động và menu theo backend; GVCN cũ còn biên bản chờ chính mình ký được giữ ACTIVE, chỉ hết cả phân công và việc ký mới HISTORY_ONLY. [Bảng API](authz-api-mapping-20261223.md) ghi phạm vi hiện tại và các nhóm còn lại. Thư ký khoa đang tạm hoãn. Số liệu và mô tả runtime bên dưới là mốc ngày 22/12.

Phạm vi: ghi quyết định tối giản quyền của owner và đề xuất cho các trách nhiệm còn lại, dựa trên source/contract hiện hành. Đây là đầu vào cho catalog/template/policy/test, chưa phải migration hoặc xác nhận quyền đang cấp cho từng tài khoản DEV. Không cấp quyền, sửa ứng dụng hoặc truy vấn DB trong lượt này.

Đối chiếu backend tại HEAD `a3a67c4` và working tree hiện tại: có **30 mã permission SHCN được dùng trong runtime**. Mã mục tiêu sau tối giản được ghi ở mục 0; source hiện chưa chuyển sang bộ này. `shcn.phanCongKhoa.sign` là mã lịch sử đã bỏ mapping Trưởng khoa tại V70, không thuộc 30 quyền runtime.

Nguồn: [bàn giao AUTHZ](../shared/authz-team-handover.md), [V15](../../src/main/resources/db/migration/V15__shcn_role_permissions.sql), [V18](../../src/main/resources/db/migration/V18__shcn_draft_round.sql), [V33](../../src/main/resources/db/migration/V33__shcn_faculty_assignment_signing.sql), [V70](../../src/main/resources/db/migration/V70__shcn_phase1_rbac_catalog.sql), [V81](../../src/main/resources/db/migration/V81__shcn_phase2_rbac_catalog.sql), [quyết định bỏ quyền biên bản CV/Trưởng khoa](bien-ban-lop-api.md), [visibility báo cáo Khoa](bao-cao-khoa-api.md), [lịch cá nhân và bàn giao GVCN](xem-lich-api.md).

## 0. Quyết định tối giản và bộ quyền đang xét

    ### 0.1. Chuyên viên — owner đã chốt 6 permission

Quyết định trong phiên 22/12/2026: owner chốt bộ Chuyên viên sau khi thống nhất gộp đọc báo cáo Khoa vào xử lý kiến nghị. Quyết định này thay cột CV gồm 16 quyền và binding CV ở phần đối chiếu nguồn bên dưới.

```text
shcn.phanCongTongHop.manage
shcn.dot.manage
shcn.lichHop.manage
shcn.thongBaoDot.manage
shcn.dot.publish
shcn.kienNghi.manage
```

| Quyền mục tiêu đã chốt | Permission runtime được thay thế trong nhánh Chuyên viên |
|---|---|
| `shcn.phanCongTongHop.manage` | `shcn.phanCongTongHop.read`, `shcn.phanCongTongHop.prepare`, `shcn.phanCongTongHop.submit` |
| `shcn.dot.manage` | `shcn.dot.read`, `shcn.dot.prepare`, `shcn.reference.read`; gồm cấu hình mẫu và lookup phục vụ đợt |
| `shcn.lichHop.manage` | `shcn.lichHop.read`, `shcn.lichHop.schedule` |
| `shcn.thongBaoDot.manage` | `shcn.thongBaoDot.read`, `shcn.thongBaoDot.prepare`, `shcn.thongBaoDot.submit`; gồm Excel lịch theo hành vi chuẩn bị hiện hành |
| `shcn.dot.publish` | Giữ quyền phát hành riêng; không bỏ kiểm thông báo đã ký, tài khoản người nhận, trạng thái và CAS |
| `shcn.kienNghi.manage` | `shcn.kienNghi.read`, `shcn.kienNghi.manage`, `shcn.kienNghi.export`, `shcn.baoCaoKhoa.read` của CV |

`shcn.kienNghi.manage` được mở rộng nghĩa: tiếp nhận/đọc báo cáo và PDF **đã hoàn tất gửi CTSV**, đọc/đối chiếu/gán đơn vị/gộp/tách/xuất kiến nghị. Không mở báo cáo nháp hoặc biên bản lớp. API và file policy phải có nhánh quản lý dùng quyền này; không tiếp tục đòi CV đồng thời có `shcn.baoCaoKhoa.read`.

Gộp quyền không gộp thao tác: UI/backend vẫn tính `canEdit`, `canSubmit`, `canPublish` theo đúng trạng thái/phiên bản. AUTHZ không tự suy `.manage` bao hàm các mã khác; mapping hành động sang mã mục tiêu phải được triển khai rõ trong SHCN. Người dùng chỉ có mã đọc hẹp của vai trò khác không được hưởng thao tác quản lý.

### 0.2. Phó phòng — owner đã chốt 2 permission

Owner xác nhận sau khi xem mapping trước/sau. Hai mã giữ nguyên tên nhưng mở rộng gồm các phép đọc phục vụ đúng công việc; chưa áp dụng vào runtime.

```text
shcn.phanCongTongHop.confirm
shcn.thongBaoDot.approveSign
```

| Quyền mục tiêu đã chốt | Permission runtime được gộp trong nhánh Phó phòng |
|---|---|
| `shcn.phanCongTongHop.confirm` | `shcn.phanCongTongHop.read`, `shcn.phanCongTongHop.confirm` |
| `shcn.thongBaoDot.approveSign` | `shcn.dot.read`, `shcn.lichHop.read`, `shcn.thongBaoDot.read`, `shcn.thongBaoDot.approveSign` |

Phó phòng xem tổng hợp/PDF, xác nhận hoặc trả lại bằng `.confirm`; xem đợt/lịch/thông báo phục vụ duyệt, ký/trả lại/đối soát bằng `.approveSign`. Không cấp thao tác chuẩn bị, xếp lịch, Excel lịch hoặc phát hành. Các mã đọc có thể còn phục vụ role khác; việc gộp ở bộ Phó phòng không đồng nghĩa xóa catalog chung.

### 0.3. Các role còn lại và điều chỉnh đang xét

Phản hồi của owner trong phiên: mỗi khoa có một Thư ký phụ trách xuyên suốt việc lập báo cáo/biên bản tổng hợp Khoa, ký và chuyển Trưởng khoa; bộ Thư ký đang xét một permission. Sau khi rà tương thích AUTHZ, owner đã chọn **thêm quyền đọc riêng cho GVCN để giữ nguyên khung**. Mã đọc được đề xuất là `shcn.lop.read`, bao gồm cả lịch và biên bản/PDF đúng phạm vi; GVCN có hai permission. Không dùng lại `shcn.khoa.read` trong bộ khoa đang xét. Những bộ khác chưa được xác nhận thành bộ quyền cuối như CV/PP.

**Quyết định owner đã xác nhận riêng về SV:** giữ hiện tại, chỉ Lớp trưởng/GVCN/Thư ký được đọc nội dung biên bản trong đúng phạm vi. SV thường chỉ xem lịch, không cấp `shcn.bienBanLop.read` cho role `sinh_vien`.

**Yêu cầu mới của owner về LT:** gộp đọc biên bản vào `shcn.bienBanLop.manage`; quyền đọc lịch dùng chung mã `shcn.lichHop.readOwn` với SV. Bộ riêng của role LT còn một permission quản lý biên bản; người dùng LT đồng thời là SV có thêm quyền lịch từ presence SV. Đây không phải cơ chế kế thừa role tự động: contributor phải xác minh và báo cả hai quan hệ khi đủ điều kiện.

| Trách nhiệm | Bộ permission đề xuất | Số lượng |
|---|---|---|
| BGH | `shcn.phanCongTongHop.sign` | 1 |
| Trưởng khoa | `shcn.phanCongKhoa.manage`, `shcn.baoCaoKhoa.signTruongKhoa` | 2 |
| Thư ký khoa | `shcn.baoCaoKhoa.manage` | 1 |
| GVCN | `shcn.lop.read`, `shcn.bienBanLop.signGvcn` | 2 |
| Lớp trưởng | `shcn.bienBanLop.manage`; lịch dùng `shcn.lichHop.readOwn` qua SV | 1 riêng LT + 1 dùng chung SV |
| Sinh viên | `shcn.lichHop.readOwn` | 1 |

Quyền ký của BGH được đề xuất bao gồm đọc tổng hợp/PDF và ký/đối soát đúng hồ sơ được giao bằng `.sign`; chưa được owner chốt.

`shcn.phanCongKhoa.manage` gom đọc/lập/sửa/xóa/kế thừa/gửi phân công khoa của Trưởng khoa. `shcn.baoCaoKhoa.signTruongKhoa` bao gồm đọc báo cáo/PDF đúng visibility, ký bước 2 và đối soát. Trưởng khoa thuần không đọc biên bản lớp hoặc nháp/chờ Thư ký, không ký bước Thư ký.

Quyền đọc biên bản được quyết định qua cùng policy visibility: Thư ký đọc đầu vào bằng `shcn.baoCaoKhoa.manage`, GVCN đọc bằng `shcn.lop.read`, LT đọc bằng `shcn.bienBanLop.manage`. Không tiếp tục bắt các nhánh đã chuyển có thêm mã `shcn.bienBanLop.read` cũ. SV thường không có đường cấp đọc biên bản trong các nhánh này.

`shcn.baoCaoKhoa.manage` chỉ dành cho trách nhiệm Thư ký, gom đọc biên bản/PDF đầu vào của khoa, đọc báo cáo/tiến độ/kiến nghị trong báo cáo/PDF, soạn/sửa báo cáo, xem trước, ký bước 1 và chuyển Trưởng khoa/đối soát. Không cho Thư ký sửa hoặc ký thay biên bản lớp; đầu vào lớp vẫn thuộc LT/GVCN. Quy trình trạng thái và lần xác nhận ký chủ động không bị bỏ khi gộp permission.

`shcn.lop.read` của GVCN có `chi_doc=1`: đọc lịch, biên bản/PDF và hồ sơ ký trong phạm vi phụ trách/lịch sử/bàn giao được phép. Quyền này gộp hai phép đọc runtime `shcn.lichHop.readOwn` và `shcn.bienBanLop.read`; không cấp nó cho SV thường. `shcn.bienBanLop.signGvcn` có `chi_doc=0`: ký bước 2 và đối soát đúng actor theo contract. Cả hai vẫn yêu cầu SHCN xác minh quan hệ với đối tượng; không cho sửa phần soạn LT hoặc cho GV mới ký hồ sơ bàn giao. Không yêu cầu GVCN có thêm hai mã đọc cũ sau khi chuyển.

`shcn.bienBanLop.manage` của LT gom đọc danh sách/chi tiết/biên bản/PDF/hồ sơ ký và soạn/sửa/điểm danh/kiến nghị/xem trước/ký bước 1/đối soát. Vẫn kiểm LT đúng lớp/học kỳ, đợt đã phát hành, trạng thái và đúng actor ký; không ký bước GVCN hoặc sửa sau khóa. Không cấp riêng `shcn.bienBanLop.read` cho LT trong bộ mục tiêu này.

API lịch cho LT/SV cùng dùng `checkDynamic(SINH_VIEN, SHCN, shcn.lichHop.readOwn)` sau khi xác minh identity SV và membership theo kỳ; không tạo mã lịch riêng cho LT. Khi thôi làm LT nhưng vẫn là SV hợp lệ, người dùng còn quyền xem lịch; quyền quản lý biên bản không còn được suy ra nếu hết phân công LT. Một mã đọc lịch dùng chung không mở nội dung biên bản cho SV thường.

Hai trách nhiệm khoa vẫn được biểu diễn bằng role động chung `khoa`; hợp catalog đề xuất của KHOA có ba mã: `shcn.phanCongKhoa.manage`, `shcn.baoCaoKhoa.signTruongKhoa`, `shcn.baoCaoKhoa.manage`. Policy tiếp tục giới hạn đúng trách nhiệm/người/khoa/hồ sơ; không coi đây là hai template role động riêng. Có permission trong catalog chung không cho Trưởng khoa đọc biên bản hoặc thực hiện bước Thư ký.

**Quyết định xử lý lịch sử GVCN:** giữ nguyên AUTHZ, dùng thêm `shcn.lop.read`. Khi contributor chỉ còn HISTORY_ONLY, quyền đọc vẫn xuất hiện và quyền ký bị loại khỏi projection điều hướng; backend tiếp tục chặn ghi bằng ngữ cảnh đối tượng. Pinned GVCN cũ còn biên bản được phép ký tiếp theo contract phải được nhận diện là còn công việc ACTIVE tương ứng, không tự cắt quyền đó chỉ vì lớp đã giao người mới. Không gắn `chi_doc=1` cho quyền ghi/ký và không sửa bộ lọc dùng chung. Đọc lịch sử sau thôi phân công của khoa vẫn là chính sách cần chốt riêng; không suy quyết định thêm read cho GVCN thành đã hỗ trợ mọi tình huống lịch sử của TK/Thư ký/LT.

**Rà dữ liệu nguồn mới:** đã tìm thấy chức vụ `CV1220 — Thư ký khoa` và 8 cán bộ trong CSV Đào tạo/seed 27 bảng. Một khoa có hai ứng viên và một số khoa chưa có ứng viên. Nguồn có chức vụ khác với đã có phân công SHCN và liên kết tài khoản; xem [đánh giá nguồn Thư ký và phương án nghiệp vụ](secretary-role-assessment-20261222.md).

### 0.4. Trước/sau theo từng trách nhiệm đang xét

Trưởng khoa: 5 quyền runtime thành 2 quyền đề xuất cho công việc hiện hành; đọc sau khi thôi phân công có giới hạn đã nêu ở mục 0.3.

| Trước | Sau đề xuất |
|---|---|
| `shcn.phanCongKhoa.read`, `shcn.phanCongKhoa.prepare`, `shcn.phanCongKhoa.submit` | `shcn.phanCongKhoa.manage` |
| `shcn.baoCaoKhoa.read`, `shcn.baoCaoKhoa.signTruongKhoa` | `shcn.baoCaoKhoa.signTruongKhoa` |

Thư ký khoa: 4 quyền runtime thành 1 quyền đề xuất bao trọn công việc.

| Trước | Sau đề xuất |
|---|---|
| `shcn.bienBanLop.read`, `shcn.baoCaoKhoa.read`, `shcn.baoCaoKhoa.prepare`, `shcn.baoCaoKhoa.signThuKy` | `shcn.baoCaoKhoa.manage` |

GVCN: owner đã chọn bổ sung quyền đọc để giữ AUTHZ nguyên trạng; 3 quyền runtime thành 2 quyền mục tiêu, mã đọc đề xuất là `shcn.lop.read`.

| Trước | Sau đề xuất |
|---|---|
| `shcn.lichHop.readOwn`, `shcn.bienBanLop.read` | `shcn.lop.read` |
| `shcn.bienBanLop.signGvcn` | `shcn.bienBanLop.signGvcn` |

Lớp trưởng: owner yêu cầu gộp 3 quyền biên bản riêng thành 1 permission quản lý. Quyền xem lịch dùng chung SV theo mapping Authz khi triển khai.

| Trước | Sau đề xuất |
|---|---|
| `shcn.bienBanLop.read`, `shcn.bienBanLop.prepare`, `shcn.bienBanLop.signLopTruong` | `shcn.bienBanLop.manage` |

LT đồng thời có presence SV nhận `shcn.lichHop.readOwn` từ vai trò SV khi binding này được triển khai. Bộ riêng LT có 1 permission; bộ hiệu lực của người chỉ kiêm LT/SV có 2 mã là `shcn.bienBanLop.manage` và `shcn.lichHop.readOwn`. Không sao chép thêm binding lịch vào role LT nếu đã suy đúng presence SV.

Sinh viên: mã mục tiêu giữ nguyên `shcn.lichHop.readOwn` so với đề xuất AUTHZ trước tối giản. Runtime hiện tại chưa yêu cầu mã SHCN riêng cho lịch SV mà dựa Foundation studentId và membership theo kỳ; khi chuyển AUTHZ mới bổ sung binding và guard động tương ứng. Không mô tả thành thu gọn một quyền đã cấp trong DB.

### 0.5. Điều kiện chuyển từ bộ nguồn sang bộ tối giản

Đối chiếu grant/DENY trước chuyển: một mã gộp không còn biểu diễn được ngoại lệ tách riêng như cho chuẩn bị nhưng cấm trình, hoặc cho xử lý nhưng cấm xuất. Không lấy hợp quyền nhỏ để tự cấp mã lớn cho người trước đó bị hạn chế một phần. Catalog, contract, service, capability UI, worker, file policy và test phải đổi cùng mapping; không giữ đường legacy cấp lại hành động đã bị từ chối.

Phần từ mục 1 trở xuống giữ lại làm bảng nguồn trước tối giản; không dùng CV 16 quyền hoặc PP 6 quyền làm bộ đích sau quyết định mục 0.1 và 0.2. Trong mục 0.3–0.4, owner đã xác nhận SV chỉ xem lịch; yêu cầu LT gộp đọc/quản lý biên bản và dùng chung quyền lịch SV; chọn thêm quyền đọc cho GVCN để giữ khung AUTHZ. Bộ BGH/Trưởng khoa/Thư ký và tên mã đọc GVCN vẫn ở mức đề xuất nếu chưa được xác nhận cụ thể.

### 0.6. Nhận xét bộ tối giản sau khi đối chiếu khung AUTHZ

Đánh giá thiết kế theo source hiện tại, chưa phải kết quả chạy runtime. Bộ mục tiêu đang xét có **16 mã duy nhất** sau khi thêm đọc GVCN; `shcn.lichHop.readOwn` dùng chung SV/LT. Gộp theo công việc phù hợp với một người chịu trách nhiệm xuyên suốt từng luồng. Không cần mỗi endpoint/nút có một mã riêng. Quyết định đọc GVCN đã chọn hướng tương thích khung hiện tại; chính sách phân công và lịch sử khoa vẫn cần hoàn thiện.

| Vấn đề | Căn cứ hiện tại | Điều cần hoàn thiện |
|---|---|---|
| Đọc lịch sử khi chỉ còn permission quản lý/ký | `PermissionResolver.resolveDynamicRolePermissions(..., historyOnly)` loại permission không readOnly | GVCN đã chọn thêm `shcn.lop.read` (`chi_doc=1`) và giữ quyền ký (`chi_doc=0`), không sửa khung chung. Giữ ngoại lệ pinned GVCN cũ còn được ký. Các trường hợp đọc lịch sử sau thôi phân công ở khoa/LT phải theo chính sách được chốt riêng |
| Hai trách nhiệm khoa cùng role động KHOA | SPI có KHOA, không có role riêng Thư ký/Trưởng khoa; `checkDynamic()` không nhận userId hoặc đối tượng | Template KHOA thực tế có hợp ba mã của khoa; SHCN phải xác minh trách nhiệm/khoa/người/bước để giới hạn thành bộ nghiệp vụ TK/Thư ký. Không coi số mã từng chức trách là các template độc lập đã có sẵn trong Authz Admin |
| Lookup và dữ liệu đọc phục vụ từng công việc | Lookup học kỳ/nhóm lớp hiện qua `DotController` với Action.REFERENCE; mục tiêu gộp reference vào dot.manage. Các màn/job/file còn có guard theo mã cũ | Người chỉ có lichHop.manage vẫn nhận được lookup cần xếp lịch; người chỉ có dot.publish vẫn đọc được ngữ cảnh/kiểm tra phát hành. Phân quyền lookup theo đúng công việc và scope cần dùng, không bắt cấp thêm quyền sửa đợt chỉ để mở bộ lọc |
| Mở rộng nghĩa mã cũ và chuyển ngoại lệ | Các mã như kienNghi.manage/signGvcn/confirm/approveSign nay bao gồm nhiều phép đọc hoặc export hơn; DENY của Authz là trên từng mã/từng grant | Lập bảng action–mã mục tiêu–scope–trạng thái cho tất cả consumer; đối chiếu grant/DENY và quyền đã thu hồi trước chuyển. Một người từng bị cấm export/submit không tự nhận mã gộp bao gồm hành động đó |

Ranh giới tác vụ nên giữ: CV chuẩn bị/trình và phát hành; PP xác nhận tổng hợp hoặc ký thông báo; BGH ký tổng hợp; LT ký bước 1 biên bản, GVCN bước 2; Thư ký ký bước 1 báo cáo khoa, Trưởng khoa bước 2. Cùng có mã template KHOA không cho một người bỏ qua yêu cầu người ký/chứng thư khác nhau giữa hai bước theo contract.

Mô tả catalog nên ghi đầy đủ việc đọc kèm theo: `shcn.bienBanLop.signGvcn` là quyền công việc xem lịch/biên bản và ký bước GVCN; `shcn.kienNghi.manage` bao gồm đọc báo cáo hoàn tất/PDF; `shcn.baoCaoKhoa.manage` chỉ cho Thư ký chuẩn bị/ký báo cáo và đọc đầu vào, không quản lý mọi hồ sơ khoa. Có thể giữ tên mã hiện đề xuất, không cần đổi chỉ để đổi tên.

Tối thiểu khi triển khai cần kiểm: tài khoản chỉ có từng quyền CV vẫn hoàn tất tác vụ của quyền đó; TK/Thư ký không làm thay bước nhau; SV chỉ xem lịch; LT thôi nhiệm vụ còn lịch SV nhưng mất quản lý biên bản; GVCN chỉ còn lịch sử vẫn đọc đúng contract; CV kiêm GVCN không đọc biên bản toàn trường; menu/URL/PDF/worker cùng decision hiện hành; kill switch/thu hồi không bị đường quyền cũ mở lại.

Lượt rà soát này chỉ đọc source/contract và cập nhật đánh giá thiết kế; chưa sửa quyền ứng dụng, catalog hoặc chạy SQL/API/browser. Giữ trạng thái đã chốt/chưa chốt từng bộ theo mục 0.1–0.5.

## 1. Quy ước của bảng nguồn trước tối giản

- Bảng dưới mô tả cơ sở quyền nghiệp vụ trước tối giản sau khi áp cả permission lẫn policy đối tượng. Dấu `✓` không cho phép truy cập mọi khoa/lớp hoặc bỏ trạng thái, CAS, consent và signer binding.
- `—` là trách nhiệm đó không đóng góp permission. Nếu người dùng kiêm nhiệm, đánh giá từng trách nhiệm trên đúng đối tượng rồi hợp các đường cấp hợp lệ; không cấm tuyệt đối người đó chỉ vì họ đồng thời là CV/Trưởng khoa.
- **Binding mới đề xuất:** dùng mã sẵn có `shcn.lichHop.readOwn` trong template động `sinh_vien` để kiểm lịch cá nhân. Hiện SV vào API lịch bằng Foundation studentId, chưa được kiểm qua binding này. Cần cập nhật contract/service/test khi chuyển; không mô tả đây là hành vi đã triển khai.
- Lớp trưởng nhận quyền xem lịch qua vai trò `sinh_vien` của chính hồ sơ SV, không cần chép `readOwn` vào template `lop_truong`. Không có cơ chế kế thừa role tự động; contributor báo hai presence khi đủ quan hệ.
- Bảng là cơ sở đối chiếu, không biến mọi quyền thành bắt buộc trong trần. Quyền thực tế còn phụ thuộc template, kill switch, hiệu lực grant và DENY đúng cơ chế Foundation.

## 2. Ma trận nguồn theo trách nhiệm nghiệp vụ trước tối giản

| Permission | CV | PP | BGH | Trưởng khoa | Thư ký | GVCN | Lớp trưởng | SV |
|---|---|---|---|---|---|---|---|---|
| `shcn.dot.read` | ✓ | ✓ | — | — | — | — | — | — |
| `shcn.dot.prepare` | ✓ | — | — | — | — | — | — | — |
| `shcn.dot.publish` | ✓ | — | — | — | — | — | — | — |
| `shcn.reference.read` | ✓ | — | — | — | — | — | — | — |
| `shcn.phanCongKhoa.read` | — | — | — | ✓ | — | — | — | — |
| `shcn.phanCongKhoa.prepare` | — | — | — | ✓ | — | — | — | — |
| `shcn.phanCongKhoa.submit` | — | — | — | ✓ | — | — | — | — |
| `shcn.phanCongTongHop.read` | ✓ | ✓ | ✓ | — | — | — | — | — |
| `shcn.phanCongTongHop.prepare` | ✓ | — | — | — | — | — | — | — |
| `shcn.phanCongTongHop.submit` | ✓ | — | — | — | — | — | — | — |
| `shcn.phanCongTongHop.confirm` | — | ✓ | — | — | — | — | — | — |
| `shcn.phanCongTongHop.sign` | — | — | ✓ | — | — | — | — | — |
| `shcn.lichHop.read` | ✓ | ✓ | — | — | — | — | — | — |
| `shcn.lichHop.schedule` | ✓ | — | — | — | — | — | — | — |
| `shcn.lichHop.readOwn` | — | — | — | — | — | ✓ | ✓ | ✓ |
| `shcn.thongBaoDot.read` | ✓ | ✓ | — | — | — | — | — | — |
| `shcn.thongBaoDot.prepare` | ✓ | — | — | — | — | — | — | — |
| `shcn.thongBaoDot.submit` | ✓ | — | — | — | — | — | — | — |
| `shcn.thongBaoDot.approveSign` | — | ✓ | — | — | — | — | — | — |
| `shcn.bienBanLop.read` | — | — | — | — | ✓ | ✓ | ✓ | — |
| `shcn.bienBanLop.prepare` | — | — | — | — | — | — | ✓ | — |
| `shcn.bienBanLop.signLopTruong` | — | — | — | — | — | — | ✓ | — |
| `shcn.bienBanLop.signGvcn` | — | — | — | — | — | ✓ | — | — |
| `shcn.baoCaoKhoa.read` | ✓ | — | — | ✓ | ✓ | — | — | — |
| `shcn.baoCaoKhoa.prepare` | — | — | — | — | ✓ | — | — | — |
| `shcn.baoCaoKhoa.signThuKy` | — | — | — | — | ✓ | — | — | — |
| `shcn.baoCaoKhoa.signTruongKhoa` | — | — | — | ✓ | — | — | — | — |
| `shcn.kienNghi.read` | ✓ | — | — | — | — | — | — | — |
| `shcn.kienNghi.manage` | ✓ | — | — | — | — | — | — | — |
| `shcn.kienNghi.export` | ✓ | — | — | — | — | — | — | — |

Tổng theo cột của bảng nguồn: CV **16**, PP **6**, BGH **2**, Trưởng khoa **5**, Thư ký **4**, GVCN **3**, Lớp trưởng **4** (3 quyền lớp + 1 quyền lịch qua sinh viên), SV **1** (binding đề xuất ban đầu). Bộ Chuyên viên mục tiêu hiện đã chốt 6 quyền tại mục 0.1.

## 3. Đối chiếu binding vào role AUTHZ trước tối giản

Không seed hai template độc lập mang cùng mã `khoa`. SPI hiện chỉ có một `KHOA`; cần phân biệt quyền catalog với quyền được phép thực hiện sau policy trách nhiệm.

| Role AUTHZ | Phân hệ / phạm vi | Bộ binding trước tối giản để đối chiếu |
|---|---|---|
| `cv_ctsv` | `SHCN` / `TOAN_TRUONG` | 16 quyền cột CV |
| `pho_truong_phong` | `SHCN` / `TOAN_TRUONG` | 6 quyền cột PP |
| `pho_hieu_truong` | `SHCN` / `TOAN_TRUONG` | 2 quyền cột BGH; mapping chức trách BGH phải đúng người được giao ký |
| `khoa` | `SHCN` / `DON_VI` | Hợp hai cột Trưởng khoa/Thư ký: 8 quyền; policy trách nhiệm tiếp tục giới hạn thành từng cột |
| `gvcn` | `SHCN` / `LOP` | 3 quyền cột GVCN |
| `lop_truong` | `SHCN` / `LOP` | 3 quyền biên bản; quyền lịch đến từ `sinh_vien` |
| `sinh_vien` | `SHCN` / `CA_NHAN` | `shcn.lichHop.readOwn` — binding mới đề xuất |

Bộ 8 binding cho `khoa`:

```text
shcn.phanCongKhoa.read
shcn.phanCongKhoa.prepare
shcn.phanCongKhoa.submit
shcn.bienBanLop.read
shcn.baoCaoKhoa.read
shcn.baoCaoKhoa.prepare
shcn.baoCaoKhoa.signThuKy
shcn.baoCaoKhoa.signTruongKhoa
```

Ví dụ: `checkDynamic(KHOA, SHCN, shcn.baoCaoKhoa.signTruongKhoa)` có thể trả allow cho catalog chung, nhưng Thư ký vẫn bị policy SHCN từ chối vì không có trách nhiệm TRUONG_KHOA trên khoa/hồ sơ đó. Tương tự, Trưởng khoa không được đọc biên bản hoặc soạn báo cáo chỉ vì template KHOA có các permission này.

`navPermissions` là tập phục vụ điều hướng, không phải bộ hành động đã lọc theo từng chức trách. UI đơn vị phải dùng thêm capability SHCN theo trách nhiệm/ngữ cảnh. Nếu yêu cầu quản trị cấu hình template Thư ký/Trưởng khoa độc lập ngay trong AUTHZ, cần thay đổi thiết kế chung với owner Foundation; port/enum hiện tại chưa biểu diễn hai role động riêng.

## 4. Phạm vi và điều kiện bắt buộc theo vai trò

| Trách nhiệm | Phạm vi/điều kiện đi cùng permission |
|---|---|
| Chuyên viên | Nhánh quản lý đúng grant `SHCN`; quyền báo cáo Khoa chỉ cho báo cáo `HOAN_TAT_DA_GUI_CTSV` và dữ liệu được tiếp nhận; không đọc nháp/nội dung/PDF biên bản lớp bằng role CV |
| Phó phòng | Hồ sơ tổng hợp ở bước xác nhận và thông báo ở bước duyệt/ký; không chuẩn bị đợt/thông báo hoặc phát hành bằng role PP |
| BGH | Đúng bản tổng hợp đã qua Phó phòng, đúng signer assignment, chứng thư/consent và phiên bản; không có quyền nghiệp vụ SHCN toàn bộ |
| Trưởng khoa | Phân công TRUONG_KHOA còn hiệu lực tại khoa của đối tượng; không mặc nhiên là mọi cán bộ trong khoa. Báo cáo/kiến nghị trong báo cáo/PDF chỉ đọc khi `CHO_TRUONG_KHOA_KY` hoặc `HOAN_TAT_DA_GUI_CTSV`; không đọc nháp/chờ Thư ký; ký bước 2 đúng người/bước |
| Thư ký | Phân công THU_KY_KHOA đúng khoa. Đọc biên bản khoa hiện còn yêu cầu `bienBanLop.read` kèm `baoCaoKhoa.prepare` trên cùng phạm vi Thư ký hợp lệ; không mượn prepare của khoa/trách nhiệm khác. Báo cáo chỉ soạn khi trạng thái cho phép và đủ biên bản; ký bước 1 |
| GVCN | Hồ sơ cán bộ liên kết đúng người, phân công/lịch đúng lớp và đợt. Đọc biên bản cần read + readOwn. Chỉ ký bước 2 nếu là GVCN đã chốt trên lịch/hồ sơ, biên bản `CHO_GVCN_KY` và còn quyền ký; không được sửa phần soạn của LT |
| Lớp trưởng | Đúng SV, đúng lớp/học kỳ theo phân công LT đã xác minh; đợt đã phát hành; chỉ soạn khi chưa lập/`DANG_SOAN`; ký bước 1 của chính lớp. Nguồn nhiều LT không được chọn tùy tiện |
| Sinh viên | Hồ sơ SV liên kết đúng user và lớp của học kỳ; chỉ lịch đã phát hành. Không có quyền đọc nội dung biên bản, báo cáo hoặc ký từ trách nhiệm SV thường |

Kiến nghị có hai ngữ cảnh: Thư ký/Trưởng khoa xem kiến nghị trong báo cáo Khoa bằng `shcn.baoCaoKhoa.read` theo visibility báo cáo; LT nhập kiến nghị của biên bản bằng `shcn.bienBanLop.prepare`. Các quyền `shcn.kienNghi.*` dành cho workspace tiếp nhận/phân loại/gộp/xuất của CV; không cấp thêm cho khoa/lớp chỉ để họ xem/nhập nội dung ở ngữ cảnh riêng.

Ngoại lệ GVCN cũ theo contract `xem-lich-api.md`: người đã chốt trên lịch vẫn có thể ký tiếp biên bản đang chờ GVCN nếu còn permission/đủ điều kiện; GVCN mới chỉ đọc hồ sơ bàn giao, không ký thay. Không dùng nhãn lịch sử để tự cắt ngoại lệ này. Contributor chỉ báo HISTORY_ONLY khi thực sự không còn công việc ghi được phép; hồ sơ đang mở còn quyền ký phải được phản ánh phù hợp. Giữ receipt/đối soát theo accepted-work hiện hành, không phát lại ký mới chỉ vì đổi phân công.

## 5. Những thao tác không cần tự tạo thêm mã quyền

| Thao tác | Permission hiện hành cần giữ |
|---|---|
| Cấu hình mẫu biên bản của đợt | `shcn.dot.prepare` khi trạng thái cho phép |
| Xếp tự động, chạy lại lỗi, xếp thủ công | `shcn.lichHop.schedule` |
| Xuất Excel lịch phục vụ chuẩn bị thông báo | `shcn.thongBaoDot.prepare`; PP thuần không có quyền này dù đọc được lịch/PDF |
| Phó phòng xác nhận hoặc trả lại tổng hợp | `shcn.phanCongTongHop.confirm` |
| Phó phòng ký, trả lại hoặc đối soát thông báo | `shcn.thongBaoDot.approveSign` theo trạng thái và người ký |
| LT xem trước PDF để ký biên bản | `shcn.bienBanLop.signLopTruong` |
| Thư ký xem trước PDF để ký báo cáo | `shcn.baoCaoKhoa.signThuKy` |
| Đối soát chữ ký | Permission ký đúng bước, đúng actor theo contract; không có `shcn.signing.reconcile` chung trong runtime |
| Tải PDF | Permission đọc/ký và visibility của hồ sơ tương ứng qua `FileReadPolicy`; không có quyền đọc mọi PDF SHCN |

Các contract có quan hệ bao hàm đọc hiện hữu cần giữ khi chuyển: ví dụ lịch quản lý cho phép quyền schedule đọc lịch; nhóm đợt/phân công cũng có boolean đọc được suy từ hành động theo code. Ma trận mặc định đã cấp rõ cả quyền đọc và ghi; không tự đổi contract thành read/write độc lập chỉ vì chuyển AUTHZ. DENY theo từng grant và UNION giữa các đường cấp tiếp tục theo Foundation; không thay bằng một luật DENY toàn cục.

## 6. Quyền nền tảng và tài khoản

Tất cả người dùng phải đáp ứng Auth/`ctsv.access`, danh tính CTSV hoạt động và liên kết hồ sơ đúng. `CTSV_USER` là role truy cập cổng, không thay vai trò nghiệp vụ SHCN. Không tự đưa các quyền Auth quản lý tài khoản vào template SHCN.

`admin_ctsv` không mặc nhiên có permission `shcn.*`. Các quyền nền tảng của admin vẫn theo handover: `ctsv.roles.manage` bắt buộc; `ctsv.users.manage` và `ctsv.sync.manage` mặc định bật, có thể bỏ. Khi admin kiêm nhiệm công việc SHCN, xét grant/phân công nghiệp vụ riêng như các người dùng khác.

Chưa tìm thấy đường frontend SHCN dùng trực tiếp API upload chung đòi `ctsv.files.uploadDocument`; SHCN đang có luồng chuẩn bị tệp theo nghiệp vụ riêng. Vì vậy không tự thêm quyền upload chung vào mọi role. Nếu thay consumer sang API upload chung, phải cập nhật mapping theo contract endpoint đó.

## 7. Kiểm chứng trước khi dùng ma trận để triển khai

- Kiểm tĩnh: 30 permission trong bảng phải khớp đủ tập literal permission đang có trong backend; mã lịch sử `shcn.phanCongKhoa.sign` không được cấp lại.
- Kiểm policy: CV/Trưởng khoa thuần không đọc biên bản/PDF; Thư ký và Trưởng khoa không ký thay nhau; GVCN/LT không truy cập chéo lớp/kỳ; CV chỉ nhận báo cáo hoàn tất.
- Kiểm chuyển đổi: có grant chuẩn nhưng không có role Auth SHCN cũ vẫn dùng được; chỉ quyền cũ không mở được nhánh đã chuyển; template/kill switch/hiệu lực/DENY có tác dụng lên HTTP, file và worker.
- Kiểm binding đề xuất SV: contributor, `checkDynamic(SINH_VIEN, ...)`, menu, API và nguồn membership cùng dùng mapping readOwn; LT vẫn có quyền lịch khi có presence SV và mất quyền soạn/ký khi thôi phân công LT.
- Kiểm kiêm nhiệm: CV là GVCN lớp A được đọc biên bản A qua nhánh GVCN, không vì role CV mà đọc toàn trường; Thư ký khoa A kiêm Trưởng khoa B không mượn quyền/trách nhiệm qua khoa.
- Kiểm lịch sử: hồ sơ bàn giao chỉ đọc; pinned GVCN cũ có quyền còn được ký tiếp ca contract cho phép; không dùng HISTORY_ONLY sai để mất công việc đang chờ.

Lượt này chỉ đối chiếu source/contract và kiểm cấu trúc ma trận. Chưa chạy lại unit, SQL/HTTP, browser hoặc truy vấn quyền hiệu lực của tài khoản DEV. Binding SV và cấu hình catalog AUTHZ trong tài liệu là đề xuất triển khai, chưa được áp dụng.
