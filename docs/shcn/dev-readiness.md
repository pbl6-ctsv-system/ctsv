# SHCN Pha 1 — bàn giao backend và frontend

> 27/12/2026 — Đã sửa FE Thư ký dùng quyền gộp từ Authz CTSV, kiểm thêm bằng chứng soạn theo khoa/đợt; giữ PDF-only cho Chuyên viên/Trưởng khoa. **364 kiểm thử frontend PASS**, build PASS; Chrome kiểm bốn tài khoản, thao tác nháp là fixture RAM với Authz thật, không ghi DB/gọi CA. [Phạm vi và bằng chứng](secretary-frontend-authz-20261227.md).

> 27/12/2026 — Đã seed mô phỏng HK2/2520: **396/396 biên bản hoàn tất, 9/9 báo cáo khoa đã gửi CTSV, 791 kiến nghị**. Giữ biên bản/PDF ký thật 16, không gọi CA hoặc tạo artifact ký giả. Nguồn Thư ký DEV bền vững đã bật, 9 tài khoản/32 kiểm HTTP và Chrome thật PASS. [Kết quả, công cụ, backup và giới hạn PDF](full2520-simulated-reports-20261227.md).

> 27/12/2026 — Thư ký khoa giả lập: code/canonical permission `shcn.baoCaoKhoa.manage`, nguồn DEV có thời hạn và migration V141 đã được chuẩn bị. **Chưa triển khai DEV** theo lựa chọn owner tự đồng bộ main/migrate. Cần V135–V140 trước V141, sau đó chạy công cụ cấu hình và smoke. [Danh sách 9 tài khoản, lệnh và giới hạn](secretary-dev-authz-20261227.md).

## Nguồn thời khóa biểu GVCN ngày 26/12/2026

[Bộ đọc lịch giảng dạy](../../src/main/java/pbl6/ctsv/shcn/lichhop/adapter/JdbcGvcnTimetableAdapter.java) dùng `dbo.lop_hoc_phan` đã đồng bộ từ Đào tạo. Xếp lịch tự động, tra phòng và sửa lịch thủ công đều lấy kỳ qua `hoc_ky_id`, lấy mã giảng viên qua `can_bo_id` và nối `dbo.lich_su_dung_phong` bằng mã lớp học phần. Các bản ghi phải cùng nguồn và còn hiện diện. Không cần nhập CSV vào `shcn.shcn_lop_hoc_phan`.

Nếu gặp `SHCN_THIEU_DU_LIEU_LOP_HOC_PHAN`, kiểm tra học kỳ đã chọn có ít nhất một lớp học phần nối được với cán bộ có mã hay chưa. Điều kiện này chỉ xác nhận có dữ liệu cho kỳ. Cần đối chiếu thêm ngày tổ chức với lịch dạy thực tế vì lịch dạy của kỳ khác không được tính. Lịch họp SHCN đã xếp vẫn được kiểm tra xuyên kỳ.

Đã chạy `mvn -o -B "-Dtest=pbl6.ctsv.shcn.**.*Test" test` tại `ctsv` với Maven 3.9.16, JDK 21.0.8. Cả 1.282 kiểm thử đạt, không bỏ qua ca nào. Sau `.\dev.ps1 build` và `.\dev.ps1 start`, đã đối chiếu SQL Server `ctsv_dev` với API GET `phong-trong` trên DEV. Ngày 03/03/2026, lịch lớp 10059 của đợt 10070 trả GVCN bận tiết 1–3 và rảnh tiết 4–5 cho chuyên viên. Sinh viên nhận HTTP 403. Không chạy lệnh xếp lịch hàng loạt trên đợt thật. Hai bộ kiểm thử tích hợp CV-05 và CV-06 cần DB test riêng và chưa được chạy.

> Rà soát/chỉnh UI Chuyên viên **25/12/2026**: cột Lớp 180 px, mã/tên mỗi phần một dòng và căn trên; Ghi chú 200 px, nội dung dài mở khi cần. PDF nháp và hồ sơ chỉ đọc của Chuyên viên dùng cuộn liên tục, giữ chế độ từng trang khi BGH đặt chữ ký. Bổ sung tổng lớp, gọn danh sách khoa, tìm theo mã/tên và sửa icon tìm kiếm. **353 test/build PASS**, Chrome thật ở 1280/1440/1920 và PDF 19 trang PASS; 15 nhóm dữ liệu không đổi, không lệnh ghi SHCN. [Chi tiết thay đổi, ảnh và phạm vi đã kiểm](consolidated-specialist-ui-20261225.md).

> Sửa code theo kỳ chọn ngày **25/12/2026**: thống kê, chi tiết, bảng lớp phân trang, PDF và điều kiện trình của Tổng hợp phân công đã dùng phạm vi năm/kỳ từ nguồn SIS. Bản **#75 / kỳ 2520 hiện 482/482, 0 thiếu, có thể tạo PDF xem trước**; không còn yêu cầu 613 lớp hiện hành. Đã cập nhật DEV, 139 backend test và 334 frontend SHCN test/build PASS, HTTP/SQL/Chrome thật PASS, 15 nhóm dữ liệu không đổi. [Contract 1.2.2, quy tắc phạm vi, bằng chứng và giới hạn](consolidated-semester-scope-20261225.md).

> Hoàn thiện theo lựa chọn owner **25/12/2026: chỉ 482 lớp nguồn HK2/2520**. Đã bổ sung ngẫu nhiên **12 GVCN hiện có cùng khoa**, giữ nguyên 470 quan hệ cũ; đầu ra SHCN hiện hành **482/482, 0 thiếu**. Bốn phiên bản thay thế **81–84** đã gửi Chuyên viên, năm khoa khác giữ nguyên; 9 khoa đã gửi, chạy lại không đổi người hoặc tạo trùng. SQL/HTTPS thật PASS, 14 nhóm bảo vệ không đổi. Không ghi nguồn SIS, không tạo hiệu lực BGH. Giao diện vẫn đối chiếu 613 lớp nên còn báo 131 lớp ngoài phạm vi đã chọn. [Danh sách 12 người, 482 phân công, công cụ và bằng chứng](complete-faculty-2520-20261225.md).

> Nhập đúng dữ liệu cũ **HK2/2520, năm học 2025–2026**, theo lựa chọn mới của owner 24/12/2026: đã tạo **9 danh sách khoa 72–80**, **470 quan hệ GVCN nguyên nguồn**, trạng thái **DA_GUI_CHUYEN_VIEN**. Nguồn có 482 dòng, 12 dòng chưa có GVCN được tách CSV; giữ nguyên 38 quan hệ có đơn vị cán bộ hiện tại khác khoa lớp. Đọc HTTPS thật cả 9 khoa và Chuyên viên PASS, chạy lại không ghi thêm; 12 nhóm bảo vệ không đổi. Không tạo hiệu lực/ký BGH hay thay đổi phân công 2026–2027. Tiến độ vẫn so 613 lớp hiện hành nên thiếu 143 lớp theo quy tắc tổng hợp; chưa đủ điều kiện trình. [Chi tiết nguồn, script, ID, bằng chứng và giới hạn](legacy-faculty-2520-20261224.md).

> Bổ sung theo yêu cầu owner 24/12/2026: CNTT dùng **bản nháp 71, phiên bản 2**, với **51/65 phân công kế thừa từ `phan_cong_co_van_lop.can_bo_chu_nhiem_id`**; không sao chép phân công thủ công. Còn 14 lớp thiếu nguồn hợp lệ. Bản 62 đã gửi được giữ nguyên; theo workflow nó vẫn là bản đã gửi hiện hành cho tới khi bản mới đủ lớp và gửi thay thế. Tổng trên 9 bản nháp/làm việc mới nhất: **466/613 lớp có GVCN nguồn, 147 lớp còn thiếu**. Tám nháp khoa khác không đổi. [Cách chạy và giới hạn CNTT](sis-assignment-inheritance-20261224.md#cntt-chuyển-sang-kế-thừa-nguồn--yêu-cầu-bổ-sung-24122026).

> Nhập phân công kế thừa SIS ngày 24/12/2026 theo chấp thuận mới của owner: đã tạo **8 nháp (63–70), 415 phân công** cho 548 lớp của 8 khoa còn lại, giữ nguyên CNTT/bản đã gửi 62. Còn **133 lớp thiếu nguồn hợp lệ** (98 chưa có quan hệ GVCN, 32 sai/thiếu khoa, 3 hồ sơ hết hiệu lực); chưa khoa nào trong 8 khoa đủ điều kiện gửi, nên tiến độ vẫn **1/9**. Chạy lại không ghi thêm; 11 nhóm nguồn/quyền/dữ liệu bảo vệ không đổi. [Script, lệnh, CSV còn thiếu và bằng chứng](sis-assignment-inheritance-20261224.md). Các thông tin “không lập phân công” hoặc “14 bảng giữ nguyên” trong những lượt trước là phạm vi lịch sử trước đợt nhập này.

> Cập nhật 24/12/2026: đã triển khai bỏ ngành/CTĐT trong phân công cấp khoa, tải chi tiết một lần và chia 25 lớp/trang tại frontend, cache tra cứu GVCN trong phiên, họ tên sidebar toàn cổng. DEV đang chạy bản mới; 1.281 backend test, 351 frontend test, 51 HTTP thật/23 tài khoản và 10 nhóm Chrome thật PASS. SQL snapshot lớp giảm 67 → 2 truy vấn, trang 25 giảng viên giảm 28 → 3; 14 bảng SHCN không đổi. Không migrate/seed/ghi phân công thử. Giới hạn: chưa SQL IT hoặc lưu phân công thật trên DEV; bản chỉ đọc kiểm SSR/model. [Contract, lệnh, bằng chứng và giới hạn](faculty-ui-loading-20261224.md).

> Triển khai DEV ngày 23/12/2026 sau owner migrate V127: đã cấp và kiểm 19.893 tài khoản SIS, giữ 17 tài khoản cũ; cấp 9 lượt quản lý nguồn theo danh sách owner duyệt, xác minh 9 Trưởng khoa động. Đã sửa resource `semesters` → `plans`, 1.272 backend test PASS, 188 kiểm API thật và 7 tình huống Chrome thật PASS. Owner chốt chưa lập dữ liệu phân công SHCN. [Bàn giao hiện tại, tài khoản và cách lấy mật khẩu ban đầu](authz-rollout-20261223.md). Các trạng thái V113/chưa triển khai bên dưới là lịch sử trước lượt này.

> Rà soát SQL chỉ đọc ngày 23/12/2026. DEV2022/ctsv_dev hiện ở V113, 27/27 checkpoint sạch cùng epoch. Có 9 Trưởng khoa nguồn nhưng 0 liên kết user; 17 tài khoản chưa gắn hồ sơ SIS mới. Kỳ 2610/2620 thiếu LT; SHCN chưa có dữ liệu nghiệp vụ, catalog và lượt chuẩn SHCN đều 0. Không migration hoặc đổi dữ liệu. Xem [báo cáo dữ liệu thật và bảng tài khoản](authz-data-audit-20261223.md).

> Owner xác nhận dùng dữ liệu đang có, không seed thêm bộ kiểm thử. Đã tìm các lớp CNTT kỳ 2520 đủ GVCN nguồn/LT/SV để đối chiếu; Auth chưa có liên kết tới DEV-SIS-SYNC. Xem [dữ liệu cụ thể và điều kiện để dùng được qua SHCN](authz-existing-data-20261223.md).


> Cập nhật tiếp ngày 23/12/2026. Đã sửa dựng menu khi nguồn SIS lỗi và mở discovery từ quyền SHCN chuẩn. Kết quả mới gồm 1.270 backend test, 326 frontend SHCN test, 16 Authz test và 17 tình huống vai trò Chrome fixture PASS. Có 4 assertion điều hướng MGHP legacy FAIL ngoài phạm vi, đã ghi riêng. Không chạy migration hoặc cập nhật DEV. Xem [bàn giao sửa menu](authz-menu-source-isolation-20261223.md). Các kết quả cũ bên dưới giữ theo thời điểm.


## Authz SHCN — mã nguồn ngày 23/12/2026

Đã chuyển các vai trò đã chốt sang bộ 15 permission, giữ Thư ký khoa đang hoãn. Backend **1.256 test / 117 suite**, frontend **318 test**, build và **14 tình huống vai trò Chrome fixture PASS**. Chưa áp V122, cấp lượt chuẩn, cập nhật DEV hoặc ký CA thật. Giữ ngoại lệ GVCN cũ có biên bản chờ mình ký là ACTIVE. [Bàn giao, lệnh, bằng chứng và phần chưa xác minh](authz-verification-20261223.md). Các kết quả DEV bên dưới thuộc phiên bản cũ, không thay nghiệm thu bản Authz này.


## GVCN theo đơn vị cán bộ đồng bộ — owner 18/12/2026

SHCN chọn và kiểm GVCN bằng `can_bo.don_vi_nguon_id`, cùng nguồn/Khoa, còn hiện diện, không có cờ nghỉ hưu/hết hiệu lực bằng 1. Không còn truy vấn `qua_trinh_cong_tac` hoặc yêu cầu cấu hình trạng thái/thời hạn công tác cho chức năng này. Các mô tả công tác bên dưới là lịch sử trước quyết định mới. Không sửa schema, dữ liệu hoặc quyền. [Điều kiện và bằng chứng hiện tại](staff-unit-lookup-20261218.md).

## Tối giản phân loại kiến nghị — 16/12/2026

Đã triển khai **Đơn vị xử lý** chỉnh ngay tại dòng bằng bộ chọn nhiều có tìm kiếm, Áp dụng/Hủy, portal/bàn phím; thanh chọn hàng loạt ở trên bảng và bộ lọc đơn vị một lựa chọn gọn. Sau ghi đọc lại backend; lỗi giữ draft và có đối chiếu, chặn gửi lặp, giữ capability/gốc đã gộp. **55/55 frontend test PASS**, build PASS; **7 nhóm smoke thao tác + 6 nhóm read-only PASS** trên DEMO **10069** bằng `dev.chuyenvien`. Gán/gỡ thật và phục hồi đủ 38 DTO; lỗi 400/409/500/503/403/thiếu manage dùng interception cục bộ. Đã xem ảnh desktop và dropdown ở mép/cuộn bảng. Không đổi backend/API/DB/quyền, không reset/reseed/migrate/CA. Gộp/tách DEV mới kiểm dialog/validation, chưa submit; SQL IT chưa có DB test riêng. [File thay đổi, lệnh, ảnh và giới hạn](recommendations-inline-ui-20261216.md).

## Seed DEMO kiến nghị cho Chuyên viên — 16/12/2026

Đã seed đợt **10069**, tên **DEV DEMO - Tổng hợp kiến nghị - 16/12/2026 (mô phỏng)**. Dùng **`dev.chuyenvien`**, [mở đợt](https://127.0.0.1:5173/shcn/kien-nghi?dotId=10069) → tab **Tổng hợp & Phân loại kiến nghị**. Có **2/2 Khoa, 3 lớp, 36 GOC + 2 tổng hợp = 38 dòng**: 24 chưa phân loại, 8 GOC đã gán, 4 GOC trong 2 nhóm gộp; 4 đơn vị xử lý DEMO, đủ phân trang/lọc/gán nhiều/gộp/sửa/tách/Excel. API thật đã assign/merge dữ liệu mẫu; **6 nhóm Chrome desktop + tải/kiểm hai XLSX PASS**, browser không ghi dữ liệu. Seed lặp no-op, **23 nhóm cũ không đổi**, head/TK bị chặn403 ở inbox. Giữ đợt68/báo cáo8/chữ ký cũ, không migrate hoặc cấp quyền lại. Báo cáo mới là mô phỏng **không ký CA/không có PDF ký mới**. [Lệnh seed, ca thử, bằng chứng và giới hạn](kien-nghi-demo-20261216.md).

## Ảnh chữ ký Trưởng khoa trên CA TEST bị thiếu — 16/12/2026

Sau thao tác của owner, báo cáo **8** hiện completed/đã gửi CTSV, PDF cuối **35** có đủ **2 chữ ký CMS toàn vẹn**. Appearance Thư ký có ảnh, Trưởng khoa chỉ có tên/thời gian. Kiểm mẫu CA TEST thật: ảnh mặc định `officer.e@dut.udn.vn` tải **200**; ảnh của `staff.c@dut.udn.vn` trả **404**. Cần sửa asset ảnh mẫu mặc định trên CA cho lần ký tiếp theo; lượt này chỉ đọc, không sửa CA hoặc ký lại. [Bằng chứng và phạm vi](signature-appearance-20261216.md). Các mô tả phiên 10035 failed bên dưới là trạng thái quan sát trước khi owner hoàn tất đối soát.

## Trưởng khoa một Khoa; sửa code ký giữ trigger V80 — 16/12/2026

Đã sửa seed 1.1.0: `dev.truongkhoa` chỉ còn **Khoa B**, grant A hết hạn có audit/lịch sử; mật khẩu và dữ liệu nghiệp vụ giữ nguyên. API/trình duyệt thật xác nhận không còn lựa chọn hai Khoa. Hai Khoa trước đây do seed 1.0.0 thêm B và giữ A, không phải yêu cầu nghiệp vụ. UI lỗi ký đã có một nút đối soát ngay cạnh thông báo, theo quyền backend.

Theo yêu cầu owner, **giữ trigger V80 và rút V100**. Code chuẩn bị đủ GOC trong transaction chữ ký Thư ký trước enqueue khi còn nháp; bước Trưởng khoa/worker/đối soát không đổi danh sách đã khóa. **236 backend test / 17 lớp PASS**; draft cũ được chuẩn bị trước bước 1, hồ sơ đã ký giữ nguyên lựa chọn lịch sử. Phiên **10035** của báo cáo **8** có biên nhận bước 2/PDF **35 committed** nhưng ba cờ GOC đã khóa false; code mới không tự biến chúng thành true. Không tự đối soát/ký hoặc reset dữ liệu. SQL IT chưa chạy vì thiếu DB test riêng; chưa kết luận phục hồi ca DEV thành công. [Nguyên nhân, tài khoản và bằng chứng](head-signing-recovery-20261216.md). Quyết định này thay phần “giữ scope A” và đề xuất sửa trigger trong các bàn giao trước.

## Chặn Chuyên viên xem biên bản lớp; cặp tài khoản Khoa B — 16/12/2026

Đã cập nhật DEV theo yêu cầu owner: vai trò Chuyên viên không cấp quyền xem biên bản lớp; menu ẩn, URL bị chặn, API danh sách/chi tiết/hồ sơ ký/PDF đều **403**. Giữ quyền riêng từ LT/GVCN/TK đúng phạm vi. Hai tài khoản **`dev.thukykhoa` và `dev.truongkhoa`** cùng dùng **`DEV-SHCN-KHOA-B`**, head giữ thêm scope A cũ, mật khẩu hiện có không đổi. Đợt **68**, tiến độ **1/1**, báo cáo **8** có **3 kiến nghị**, đã ký bước 1 và đang **CHO_TRUONG_KHOA_KY** để owner tự test bước 2. [Mở báo cáo trên DEV](https://127.0.0.1:5173/shcn/bao-cao-khoa?dotId=68&maKhoa=DEV-SHCN-KHOA-B).

**291 backend test PASS**; HTTPS và **4 nhóm Chrome/Playwright desktop thật PASS**, Auth/SQL/storage thật, không mock API. Đã xem ảnh quyền CV và hộp xác nhận head. Sửa thêm truy vấn đơn vị SHCN dùng cột V84 `dang_hien_dien_nguon` để menu kiến nghị tải được. Seed lặp no-op, **16 nhóm dữ liệu bảo vệ không đổi**, 0 ghi SHCN/0 ký CA trong smoke; giữ **98 migrations**, không áp V99 DRL từ remote. Chưa chạy SQL IT do chưa có DB test riêng, chưa gửi ký bước 2 hoặc kiểm toàn luồng ghi kiến nghị thật. [Công cụ, contract, tài khoản và evidence](plans/2026-12-16-specialist-minutes-faculty-seed.md). Các mục KN01/KN02 bên dưới ghi kết quả của lượt trước; phạm vi kiểm DEV mới được nêu rõ tại đây.

## SHCN-KN-02 — frontend kiến nghị và desktop Smoke #2, 16/12/2026

Đã thêm `/shcn/kien-nghi` và menu theo kiểm quyền backend: inbox tiến độ K/M Khoa/PDF rộng 100%; bảng kiến nghị lọc/phân trang, chọn nhiều, gán/gỡ nhiều đơn vị ĐHBK, gộp/sửa/tách gộp có truy vết nguyên văn; Excel theo toàn đợt hoặc đơn vị đang lọc. Tìm kiếm không dấu, chip, modal, chặn mixed merge, abort đọc cũ và phục hồi 409. **303 test frontend SHCN (8 KN02) + 12 navigation, build và 1.179 test backend SHCN PASS**. **Playwright desktop 1280×800 PASS 12 nhóm**, đi đủ LT → GVCN → Thư ký → Trưởng khoa → Chuyên viên; Chrome/PDF.js/tải file thật với **API/Auth/CA/storage mô phỏng**, DB NONE. Đã xem ảnh, kiểm SHA/ZIP/XML file `.xlsx`. Theo xác nhận owner chưa có DB test, không SQL/migration/provision/seed/nâng DEV; tích hợp thật và UAT còn NOT VERIFIED, chưa full DoD/DEV READY. [Cách dùng, lệnh, evidence và giới hạn](plans/2026-12-16-shcn-kn-02.md).

## SHCN-KN-01 — backend tiếp nhận và phân loại kiến nghị, 15/12/2026

Đã bổ sung 8 API: tiến độ K/M Khoa, danh mục đơn vị nội bộ ĐHBK từ `dbo.don_vi` (100/199, is_us 1/2, loại lưu trữ/không hoạt động), kiến nghị đã gửi CTSV, gán/gỡ nhiều đơn vị, gộp/sửa tổng hợp/tách gộp và Excel hai sheet. Giữ nội dung GOC, lọc membership bằng OPENJSON, khóa đợt cho batch/merge/split và audit cùng transaction; POI chạy ngoài SQL TX. Chỉ Chuyên viên toàn trường có đúng capability được thao tác. **44 ca riêng KN01; 1.179 ca hồi quy SHCN / 108 lớp PASS, 0 fail/error/skip**. SQL/HTTPS IT có guard đã biên dịch, **chưa chạy theo xác nhận owner chưa có DB test riêng**. Không migration/provision/seed/nâng DEV hoặc thay UI. SQL/Auth/storage/DEV thật và kiểm độc lập còn NOT VERIFIED; chưa full DoD/DEV READY. [Contract và fixture](kien-nghi-api.md), [lệnh, bằng chứng và giới hạn](plans/2026-12-15-shcn-kn-01.md).

## SHCN-BCK-03 — màn hình báo cáo tổng hợp Khoa, 15/12/2026

Đã thêm `/shcn/bao-cao-khoa` và menu có kiểm quyền: tiến độ X/Y lớp, chỉ lập khi 100%, 8 cột Mục I chỉ đọc, 6 mục II (1/6 bắt buộc), picker kiến nghị riêng/batch save/copy độc lập checkbox. Luồng PDF và ký một chiều Thư ký → Trưởng khoa, ACK, polling/đối soát không POST lặp; hoàn tất khóa nội dung/kiến nghị và PDF toàn chiều rộng. Single Khoa ẩn select; danh sách đợt/Khoa lấy từ dữ liệu biên bản được quyền rồi xác minh qua API báo cáo. **23 ca riêng; 108 ca hồi quy PASS, build PASS**. Chrome CDP 1280px với API mô phỏng: copy/lưu riêng/preview/chọn vùng/ACK/lỗi polling và các vai trò PASS; ảnh đã xem. **Không Playwright riêng** theo task (dời Smoke #2 KN-02), không ghi SQL/CA/DEV hoặc nâng DEV. Auth/SQL/CA/storage thật, UAT và kiểm độc lập còn **NOT VERIFIED**; chưa DEV READY/full DoD. [Bàn giao, lệnh và evidence](plans/2026-12-15-shcn-bck-03.md).

## SHCN-BCK-02 — PDF báo cáo Khoa và ký hai bước, 15/12/2026

Đã triển khai backend sinh `BM_CNL_02` từ snapshot Khoa, 5 API xem trước/ký/hồ sơ/đối soát, adapter `ctsv-shcn-bc-khoa-v1`, thông báo Trưởng khoa sau bước 1 và Chuyên viên sau bước 2, policy tải file theo Khoa/trạng thái. Ký tiếp cùng CA document, kiểm hai chứng thư khác nhau và incremental/CMS; xử lý unknown/receipt/lease không phát lại POST. `ma_truong_khoa`, `ngay_gui_ctsv`, artifact và thông báo hoàn tất cùng transaction. **291 ca unit/MockMvc/contract/hồi quy PASS, 0 fail/error/skip; 78 ca riêng BCK-02**. PDFBox/CMS và HTTP loopback thật trong test; SQL/storage/Auth ports mock, CA provider loopback. SQL/HTTPS IT đã biên dịch, **chưa chạy: chưa có DB test BCK-02 được cấp**. CA DUT/Cloudinary/DEV thật và kiểm độc lập chưa xác minh; **chưa DEV READY hoặc full DoD**. [Contract, fixture và cách dùng](bck02-api.md), [kế hoạch, lệnh và bằng chứng](plans/2026-12-15-shcn-bck-02.md). Không chạy migration/provision/seed/nâng DEV.

## SHCN-BB-01 — backend soạn biên bản lớp, 14/12/2026

Đã bổ sung ba API danh sách/xem/lưu nháp theo lịch, validation mẫu động và điểm danh ba số, snapshot hệ thống, kiến nghị GOC hai nhóm, khóa/CAS và audit cùng transaction. Kiểm phạm vi lớp/khoa/toàn trường, giữ ba nhãn Quy tắc 9, chỉ Lớp trưởng đúng lớp có prepare được ghi. **193 ca unit/MockMvc/contract và hồi quy liên quan PASS, 0 fail/error/skip**; SQL/HTTPS IT có guard đã thêm nhưng **chưa chạy vì chưa có DB test BB-01 được cấp phép**. Không migration/provision/seed/nâng DEV/UI/PDF/ký số; **chưa kết luận DEV READY hoặc full DoD**. [Contract](bien-ban-lop-api.md), [bàn giao, lệnh, fixture và giới hạn](bb01-20261214.md).

## Chuyên viên quản lý đợt — 14/12/2026

Theo `UPDATE_CHUYEN_VIEN_QUAN_LY_DOT_SHCN.md`: hiện cấu trúc mẫu và **Chỉnh sửa mẫu biên bản** từ cả hai mode PDF; gom tên/mục/ba trường đầu trang vào một modal, một lần lưu, ba mục hệ thống khóa. Bỏ form lần/căn cứ rời rạc, nút dựng PDF thừa và card upload ở đợt đã trình/ký. Thông báo cuộn mọi trang với toolbar gọn; Phó phòng đang ký vẫn từng trang, default shared viewer giữ pager/footer. Đợt mới tự điền lần theo số đợt trong học kỳ trong cùng transaction (OpenAPI **2.5.0**); không sửa số đợt cũ. Tiêu đề Phụ lục gọn và không trùng “Lần/số”; BM_CNL_02 đã đo khoảng cách 23pt. **300 backend + 226 frontend + build + 10 Chrome mô phỏng + 7 nhóm Chrome DEV thật PASS**. **25/25 nhóm dữ liệu, 81 migration giữ nguyên**, 0 ghi SHCN trong smoke. DEV READY; đợt **68 và 3 hiện đã duyệt ký**, chỉ xem theo trạng thái. [Hướng dẫn, bằng chứng và giới hạn](specialist-ui-20261214.md). Quyết định này thay vị trí trường/nút ở các bàn giao cũ dưới đây, giữ tối giản Phó phòng.

## Tối giản giao diện Phó phòng — 13/12/2026

Theo `UPDATE_UI_PHO_PHONG_SHCN.md`: người không có prepare thấy **ba tab**, tự mở Thông báo ở bốn trạng thái duyệt/trả lại/đã ký/phát hành, danh sách năm cột và thông tin lịch gọn. Mẫu có `<dl>` chỉ đọc và hai PDF; bỏ Excel trên UI và **API trả 403** nếu không có `shcn.thongBaoDot.prepare` (OpenAPI **1.3.0**). Người kiêm nhiệm có prepare giữ công cụ Chuyên viên. **105 frontend + 30 backend + build + 4 nhóm Chrome mô phỏng + 7 nhóm Chrome DEV thật PASS**, viewport 1280px. Chuyên viên tải XLSX thật đủ bảy cột/ba lớp; PP xem PDF chờ duyệt/đã ký. **25/25 nhóm dữ liệu và 81 migration không đổi**, 0 ghi SHCN trong smoke thật. DEV READY; `dev.phophong`, đợt **68 hiện đang Chờ duyệt**, đợt **3 đã ký**. [Hướng dẫn, bằng chứng và giới hạn](deputy-ui-20261213.md).

## Gọn mẫu biên bản theo nhận xét owner — 13/12/2026

Một vùng **Xem trước PDF**, bỏ nút xem bản lưu riêng/form hành chính/hướng dẫn dài. **Chỉnh các mục biên bản lớp** hoạt động và chỉ hiện ở BM_CNL_01; BM_CNL_02 cố định. Chuyển **Lần sinh hoạt** sang Cấu hình, **Căn cứ thông báo** sang Thông báo & Trình ký; giữ dữ liệu cũ/API/schema. Có phản hồi khi chặn điều hướng do chưa lưu, không tự ghi lại sau 409/mất phản hồi. Giãn khoảng trống trước **Tổng số lớp**. **99 frontend + 7 renderer + build + 6 Chrome mô phỏng + 7 nhóm Chrome DEV thật PASS**; 0 ghi nghiệp vụ trong lượt thật, **25/25 nhóm dữ liệu và 81 migration không đổi**. DEV đã cập nhật, dùng `dev.chuyenvien`, đợt **68**. Quyết định này thay giao diện bốn trường ở các bàn giao cũ dưới đây. [Cách dùng, kiểm chứng và giới hạn](template-cleanup-20261213.md).

## BM_CNL_01/02 dùng song song — 13/12/2026

Theo `UPDATE_BIEU_MAU_BM_CNL_01_02.md`: bỏ dropdown chọn một mã; giữ bốn trường và hai chế độ xem PDF không dirty. Lưu JSON năm key, mã chuẩn 01; query `bieuMau` có ưu tiên, đọc tương thích caller cũ, OpenAPI 2.4.0. Mẫu lớp chỉ Lớp trưởng/Chủ nhiệm lớp; mẫu Khoa hai trang, bảng 10 dòng, sáu tiểu mục và Người tổng hợp/Trưởng khoa, không nhận nội dung lớp. **108 backend hồi quy + 6 renderer (109 ca duy nhất), 71 frontend, build và 9 nhóm Chrome DEV thật PASS**. DEV READY; **25/25 nhóm SQL và 81 migration giữ nguyên**, 0 ghi nghiệp vụ/CA. [PDF, hướng dẫn, kiểm chứng và giới hạn](two-forms-20261213.md). Quy tắc hai ô ký này thay bản xem trước ba ô ký bên dưới.

## Xem PDF mẫu biên bản trước khi lưu — 13/12/2026

Chuyên viên mở đợt đã tạo → **Mẫu biên bản** để xem PDF A4 cạnh thông tin hành chính; **Xem trước thay đổi bằng PDF** nhận cả dữ liệu chưa lưu. **Sửa mẫu → Xem trước** cũng render các mục đang sửa. Có đủ khối BM_CNL_01 và bố cục BM_CNL_02 riêng; giữ các trường theo từng biên bản trống. API render tạm, kiểm quyền/CAS hai pha, không lưu tệp/hồ sơ/ký hoặc sửa dữ liệu. **74 backend unit/MockMvc/contract, 69 frontend, build và 6 nhóm Chrome DEV thật PASS**; 4 ca renderer được kiểm lại sau chỉnh cuối. DEV launcher đã cập nhật, V81 và dữ liệu trước/sau giữ nguyên. Dùng `dev.chuyenvien`, đợt **68**, tab **Mẫu biên bản**. [Nguyên nhân, hướng dẫn, PDF/ảnh, lệnh và giới hạn](mau-pdf-preview-20261213.md); [contract/Catalog](minutes-template-preview-api.md).

## Seed đợt nháp xem giao diện ghép Phụ lục — 12/12/2026

Theo yêu cầu owner, đã tạo **đợt 68 / 2610 / NHAP**, đủ **3/3 lịch** và mẫu biên bản hợp lệ, **chưa upload/trình/ký**. Chuyên viên mở `/shcn/dot-sinh-hoat?dotId=68` → Thông báo & Trình ký; đã có PDF mẫu một trang chưa ký để tự thử ghép. Seed dùng API Auth/xếp lịch thật, backup/verify và ledger/audit, chạy lại no-op; 16 nhóm dữ liệu bảo vệ không đổi, giữ nguyên đợt 3 và hồ sơ ký 38/30/23. Chrome DEV thật xác nhận chọn file làm nút ghép bật, không upload thay owner. [Hướng dẫn, PDF mẫu, evidence và công cụ](notice-preview-seed-20261212.md).

## CVPP-09 sửa 403 Phó phòng và hướng dẫn tải/ghép PDF — 12/12/2026

Đã tái hiện bằng `dev.phophong`: GET đợt 200 nhưng danh mục học kỳ 403 làm frontend khóa sai cả màn hình. Bootstrap nay theo capability đọc đợt, không phụ thuộc danh mục Chuyên viên; giữ nguyên tài khoản/quyền/backend. Chuyên viên có vùng **Tải PDF & ghép Phụ lục lịch**, chọn file rồi bấm ghép khi Nháp/Bị trả lại; đợt đã ký hiện rõ lý do khóa. **115 ca frontend, build, 4 nhóm Chrome DEV thật chỉ đọc và 3 nhóm Chrome synthetic PASS**; đã xem ảnh desktop 1280px. DEV V81/hồ sơ 38/request 30/file 23 vẫn nguyên, 1 attempt/receipt, chưa phát hành; không gọi CA/ghi SHCN/reset/seed. Upload/ghép mới trên DEV thật và G8/UAT còn chưa kiểm. [Nguyên nhân, mã sửa, evidence và các lỗi harness đã xử lý](cvpp09-fix-20261212.md).

## SHCN-CVPP-09 — frontend Thông báo & Trình ký, 10/12/2026

Đã thêm tab trên chi tiết đợt cho Chuyên viên/Phó phòng: upload/ghép, Excel, PDF/preview theo SHA, trình/xóa nháp; chọn vùng trong phần Thông báo, ký/trả lại có modal, polling/abort và đối soát không tự POST ký lại; xem bản đã ký cố định. Mẫu có cấu hình hành chính BM_CNL_01/02; DA_DUYET_KY chỉ mở căn cứ trước phát hành. GET thông báo bổ sung ba capability Auth/Foundation, OpenAPI 1.2.0; Shared PDF bổ sung tùy chọn trang/giới hạn chọn/SHA, giữ mặc định cũ. **25 ca mới; 109 ca hồi quy frontend; 33 unit/MockMvc backend; build PASS; 28 kiểm HTTPS/Auth/Cloudinary thật chỉ đọc PASS**. Launcher/JAR mới READY, V1–V81 và **25/25 nhóm snapshot không đổi**, hồ sơ 38/request 30/file 23 vẫn completed, một attempt/receipt, chưa phát hành. Không ghi SHCN/gọi CA/provisioning trong lượt kiểm. Playwright desktop 1280px để tại `SHCN-LICH-02` theo task; G8/UAT/fresh V1→V81/CA hai bước thật chưa xác minh. [Code, lệnh, evidence và giới hạn](cvpp09-20261210.md).

## SHCN-PP-03 — backend Phó phòng ký/trả lại, 10/12/2026

Đã thêm bốn API, consent/queue/worker/lease/đối soát riêng `ctsv-shcn-pp-tb-v1`, kiểm trang/CropBox/MediaBox/CMS và policy file ký. **163 unit/MockMvc/CA loopback + 8 SQL duy nhất + 2 HTTPS/Auth/Cloudinary/CA TEST thật PASS** theo report hợp nhất, không fail/error/skip ở kết quả cuối. Đợt **3** và thông báo **38/v2 DA_DUYET_KY**, request **30 completed**, file ký **23**; bản 19 trả lại/request 11 cancelled, giữ PDF cũ 18. Owner chấp nhận chữ ký TEST **officer.e** hiện có sau sai lệch với email đề nghị ban đầu; chỉ đối soát, giữ **1 chữ ký/1 attempt/1 receipt**, không ký lại hoặc phát hành. Đã sửa giả định serial opaque và file_hash revision của CA bằng dữ liệu thật. JAR cuối READY, V1–V81 bất biến; 19/21 nhóm snapshot giữ nguyên, hai root đổi đúng workflow. Chưa nghiệm thu độc lập G8; fresh V1→V81, CA hai bước thật vẫn NOT VERIFIED. [Bàn giao, lịch sử FAIL, quyết định owner và bằng chứng](pp03-20261210.md); [contract CVPP-09](pho-phong-signing-api.md).

## SHCN-CV-08 cập nhật mẫu ĐHBK — 10/12/2026

Đã cập nhật Phụ lục **A4 dọc**, quốc hiệu hai cột, tiêu đề/căn cứ lấy cấu hình hành chính, bảng liền mạch có hàng Khoa gộp La Mã và căn lề đúng task mới. Online `Ms Teams`/`Online`; cảnh báo ngoài tiết ưu tiên chỉ còn ở Excel. **37 Unit/MockMvc/contract + 1 ca SQL/HTTPS/Auth/Cloudinary đọc thật PASS**; Excel khớp đủ 21 ô, có PDF/ảnh A4 dọc để review. JAR mới READY; V1–V81, 21 nhóm dữ liệu/quyền/profile/ledger và hồ sơ 19/file 18 đã chốt giữ nguyên. PDF mới là artifact cục bộ, chưa thay vào hồ sơ đã trình. [Code, kiểm chứng mới, artifact và giới hạn](cv08-update-20261210.md). Các kết quả CV-08 ngay bên dưới là lịch sử bản trước cập nhật; chưa nghiệm thu full DoD/G8.

## SHCN-CV-08 — thông báo ghép PDF, Excel và trình Phó phòng, 10/12/2026

Đã thêm năm operation backend, PDF/Excel bảy cột theo Khoa, hash/CAS hai pha, file policy và cấu hình hành chính mẫu/PATCH căn cứ. **93 unit/MockMvc/contract + 5 SQL IT + 1 luồng HTTPS/Auth/Cloudinary REAL + 1 read-back SQL/file PASS**, 0 fail/error/skip ở các lượt cuối. DEV JAR cuối READY, V1–V81 bất biến; không migrate/seed/provisioning/cấp lại quyền. Đợt **3** và thông báo **19/v1** đã trình, văn bản **19/v2**, file **18**, yêu cầu ký **11/prepared**, trang ký **2**, chưa gọi CA. Đã sửa lỗi khoảng cách Khoa sau khi xem ảnh; **file 18 đã chốt trước sửa nên giữ layout cũ**, bản render cuối từ snapshot SQL được lưu cục bộ, chưa thay phiên bản nghiệp vụ. Cần luồng PP-03 trả lại hợp lệ nếu muốn ghép lại sample đó. Chưa nghiệm thu full DoD/G8; fresh V1→V81 và CA hai bước thật vẫn chưa kiểm. [Bàn giao, credential đúng nguồn, evidence và giới hạn](cv08-20261210.md); [contract/Catalog CVPP-09](thong-bao-dot-api.md).

## SHCN-P2-02 — catalog và người tham gia Pha 2, 10/12/2026

Đã triển khai và áp V81 catalog thuần, Port/Adapter năm hàm, cấu hình ký hai bước tương thích Pha 1, gói DEV 1.5.0. **76 ca backend + 20 SQL IT thật + 83 kiểm tra PowerShell + 14 smoke HTTPS/SQL profile thật PASS**. Backup/verify, Flyway 81 và Hibernate validate PASS; 14 bảng SHCN và tám snapshot account/profile/ledger cũ giữ nguyên. Provision ba danh tính mới có ledger và lặp không tạo trùng/grant lại: `dev.shcn.sinhvien` (owner chọn giữ SV chung), `dev.loptruong`, `dev.thukykhoa`; năm account Pha 1 giữ nguyên. DEV đang chạy. Chưa kiểm fresh V1→V81, CA hai bước thật hoặc review độc lập; không coi full DoD đã nghiệm thu. [Bàn giao, dữ liệu, lệnh và bằng chứng](p2-02-20261210.md).

## SHCN-P2-01 — nền tảng DB Pha 2, 10/12/2026

Đã bổ sung V80, bốn Entity/bảng Pha 2, JSON hành chính và trigger khóa mẫu/đợt, bỏ hủy đợt, sửa xóa nháp và chặn kỳ đang chờ Phó phòng; đồng bộ cờ học kỳ/bộ lọc và OpenAPI 2.1.0. **307 ca unit/MockMvc/contract/metadata + 39 SQL IT trên SQL Server thật + 28 Node/SSR PASS, 0 fail/error/skip; build frontend PASS**. Theo yêu cầu owner, đã backup/verify rồi nâng `DEV2022/ctsv_dev` V78→V79→V80 bằng launcher; Flyway validate và Hibernate validate toàn CTSV PASS. Mười bảng SHCN cũ giữ nguyên hash/count; bốn bảng mới rỗng sau rollback fixture. Chưa kiểm fresh V1→V80 trên DB rỗng và review độc lập; không coi full DoD đã nghiệm thu. [Bàn giao, lệnh và bằng chứng](p2-01-20261210.md).

## Cập nhật UI quản lý đợt — 10/12/2026

**Rà soát lại 13/12/2026:** owner gửi lại cùng tài liệu; các mục đã có trên nhánh hiện tại. Kiểm mới **74 Node/TSX SSR + 8 Chrome synthetic + 5 nhóm Chrome DEV thật + build PASS**, viewport 1280px; gồm quyền Chuyên viên/Phó phòng/Sinh viên, xóa/409/mất phản hồi mô phỏng và bảng 400 lớp. 0 request ghi SHCN trong lượt thật, giữ toàn bộ mã ứng dụng và dữ liệu hiện có. [Kết quả và evidence mới](round-ui-update-20261210.md#rà-soát-lại-theo-yêu-cầu-owner--13122026).

Đã áp dụng `UPDATE_UI_QUAN_LY_DOT_SHCN.md`: học kỳ mới nhất mặc định/khóa tạo khi có đợt mở, filter cùng hàng, Xóa nháp tại danh sách có CAS/đối chiếu/refresh cờ; bỏ context và preview lớp phẳng trong chi tiết; thu gọn tab lịch và đủ tám cột tại 1280px. **69 Node/TSX SSR + 8 ca Chrome synthetic + 3 nhóm Chrome DEV REAL chỉ đọc PASS; build PASS**. Không API/backend/DB/seed/quyền/migration/deploy; 0 request ghi SHCN trong real smoke. [Chi tiết, phạm vi thật–mô phỏng và bằng chứng](round-ui-update-20261210.md).

## Seed dữ liệu CV-06/CV-07 — owner yêu cầu ngày 10/12/2026

Đã seed synthetic kỳ **2610** trên **DEV2022/ctsv_dev**: **2 LHP theo 2 GVCN của bản ký BGH ID 4/v2, 14 phòng, 241 lịch nguồn và 3 phiếu/3 chi tiết khóa**. Backup/verify, 28 hash bảo toàn khớp; seed lại no-op. **30 kiểm ngoại tuyến + 7 nhóm HTTPS/API/Chrome desktop REAL PASS**, không intercept, không ghi lịch. Manual đọc GVCN/phòng và bật Lưu đúng; giữ nguyên đợt ID 2/đối tượng/**0/3**. Không migration/reset/quyền/DEV deploy/CA. Engine ghi thật, SQL IT, Mốc chốt #2 đầy đủ/G8/UAT còn **NOT VERIFIED**. [Dữ liệu, hướng dẫn và bằng chứng](scheduling-seed-20261210.md).

## SHCN-CV-07 — Giao diện xếp lịch/xếp phòng desktop, 09/12/2026

Đã thêm tab lịch, tiến độ/polling, thống kê/lọc/phân trang server, chạy hai chế độ/retry giữ lịch thành công, manual tra phòng/GVCN với CAS và phục hồi mất phản hồi không replay; khóa cấu hình/mẫu khi chạy, Phó phòng chỉ đọc. **61 Node/TSX SSR + 9 ca Chrome desktop synthetic PASS; build PASS**. Không migration/SQL/seed/reset/DEV/CA. **Tìm mã phòng chưa được contract CV-06 hỗ trợ; REAL DEV Mốc chốt #2, SQL/CA/G8/UAT và full DoD còn NOT VERIFIED.** [Bàn giao, bằng chứng và giới hạn](cv07-20261209.md).

## SHCN-CV-06 — Engine xếp lịch hai vòng, worker và API, 09/12/2026

Đã thêm engine deterministic, chạy nền sau commit/khóa liên đợt, retry giữ lịch thành công và nới ngày tạm, manual CAS, tra phòng, watchdog 5 phút và contract 5 API; sửa tiến độ đợt hỗn hợp. **79 ca tập trung và 501 ca hồi quy backend PASS, 0 fail/error/skip**; 8 SQL/HTTPS IT biên dịch nhưng chưa chạy. Không migration/SQL/seed/reset/DEV/CA hoặc sửa UI. **SQL/concurrency/HTTP thật và full DoD còn NOT VERIFIED**, chưa có DB test riêng được cấp phép. [Chi tiết và bằng chứng](cv06-20261209.md); [contract cho CV-07](lich-hop-api.md).

## SHCN-CV-05 — Port/Adapter TKB và phòng học, 09/12/2026

Đã thêm Port Java thuần, JDBC adapter đọc TKB/ngày lễ/phòng/khóa phòng/occupancy SHCN chưa hủy, OPENJSON hàng loạt, snapshot phòng theo ngày và cấu hình scheduling có thể thay provider. Adapter chỉ đọc; mã giữ chỗ cục bộ do CV-06 lưu/nhả cùng lịch trong transaction có khóa. **25 ca CV-05 + 21 ca hồi quy PASS (46/46, 0 fail/error/skip)**; main/test compile PASS gồm 6 ca `LichHopAdaptersIT` chưa thực thi. Không migration/SQL/seed/reset/DEV/CA, không sửa UI. **SQL Server IT và full DoD còn NOT VERIFIED** vì chưa có DB test riêng được cấp phép. [Chi tiết, hợp đồng CV-06 và bằng chứng](cv05-20261209.md).

## Seed đối tượng CV-03/CV-04 — owner yêu cầu ngày 09/12/2026

Đã nối dữ liệu synthetic đúng kỳ **2610**: **2 khóa thường, 1 lớp trễ tiến độ, 10 hồ sơ/9 SV phù hợp**; giữ nguyên phân công BGH **ID 4/v2/CO_HIEU_LUC** và nguồn Khoa. Script riêng `seed-round-audiences.ps1` v1.0.0 có guard, backup/verify, transaction/audit/ledger; chạy lần hai không ghi trùng. **API và Chrome desktop REAL PASS**: hết lỗi ánh xạ, hiển thị ba đối tượng, nhập ngày/hình thức, tổng ba lớp và Lưu nháp khả dụng. Chưa lưu đợt mới, chưa kiểm SQL IT/CA hoặc dữ liệu xếp lịch CV-05/06/07. Không chạy migration/cấp quyền. [Dữ liệu, lệnh và bằng chứng](round-audience-seed-20261209.md).

## Bảo trì đợt cũ trước V78 — owner cho phép xóa, 09/12/2026

Sau lỗi migrate của owner, đã backup/verify và xóa đúng đợt NHAP ID **1**, **4** đối tượng, **1** mẫu/**5** mục cũ; chưa có lịch. SQL đọc lại xác nhận tất cả bằng 0 và một audit bảo trì. Giữ nguyên toàn bộ phân công/nguồn Khoa, gồm ID **4** hiện **CO_HIEU_LUC**, Flyway history và trạng thái/definition của các trigger. **Chưa chạy lại migration**; V77 thành công, V78 vẫn chưa áp. [Bằng chứng và công cụ](v78-legacy-cleanup-20261209.md). Đây là SQL maintenance được owner giao riêng, không thay kết quả kiểm mô phỏng CV-03/CV-04 phía dưới.

## SHCN-CV-03 / SHCN-CV-04 — 09/12/2026

Đã refactor Đợt/Đối tượng/Mẫu biên bản, gắn cố định phân công BGH, đồng bộ lớp và giữ lịch hợp lệ, xóa nháp có If-Match, R5 nguồn độc lập; cập nhật giao diện DUT desktop và contract 2.0.0/13 operation. **212 backend unit/MockMvc/contract/metadata + 63 Node PASS; build PASS; 3 luồng Chrome desktop synthetic PASS**, ca CV kiểm bổ sung preview Online PASS. V78 **chỉ lưu file**, giữ V1–V77; có guard đợt cũ cần reconciliation. Không SQL/migration/seed/reset/CA hoặc nâng DEV trong lượt này. SQL IT chỉ biên dịch; SQL thật/G8/UAT **NOT VERIFIED**, chưa đủ full DoD. [Chi tiết và lệnh kiểm](cv03-cv04-20261209.md).

## Điều chỉnh task lần tiếp theo — 09/12/2026, sau bản 14:16

Đã thêm dấu hiệu Khoa có bản cập nhật mới so với bản hiệu lực; bỏ banner bản đang xử lý thừa; bỏ cảnh báo TEST/email chứng thư ở UI BGH; ẩn hoàn toàn cột ký với Chuyên viên/Phó phòng để PDF rộng 100%, giữ chuyển bản ký/gốc và phục hồi lỗi đọc. **122 backend + 72 Node + 16 browser desktop synthetic PASS; build PASS** trong lượt này. Không chạy migration/SQL/DEV/CA thật, không cần SQL mới; V77 giữ nguyên. SQL/CA thật chưa được kiểm. [Chi tiết, lệnh và bằng chứng](assignment-update-20261209.md#điều-chỉnh-tiếp-theo--bản-task-cập-nhật-lúc-1416-ngày-09122026).

## Bảo trì sau lỗi V77 — owner chọn giữ ID 4, 09/12/2026

Đã sao lưu/verify và xử lý dữ liệu trùng trên `DEV2022/ctsv_dev`: giữ nguyên ID **4** chờ BGH; ID **2/5** chuyển `BI_TRA_LAI` với review/audit bảo trì, giữ lịch sử/PDF/nguồn. Đọc lại xác nhận chỉ ID 4 còn trong luồng năm 2026–2027 và không còn nhóm năm trùng. **Chưa chạy lại migration**; V73–V76 đã thành công từ lệnh owner chạy, V77/index vẫn chưa áp. [Bằng chứng, backup và phạm vi bảo trì](dev-v77-keep4-20261209.md).

## Cập nhật task TK-01 đến BGH-02 — 09/12/2026

Đã đồng bộ code/contract theo nội dung task mới: chặn tổng hợp trùng/không đổi nguồn Khoa, visibility theo trạng thái cho PP/BGH, giao diện theo vai trò, hai tab Chuyên viên và nhập liệu Trưởng khoa. **193 ca backend + 90 ca Node + 14 ca browser desktop synthetic PASS; build frontend PASS**. V77 chỉ lưu file, **không chạy migration/nâng DEV hoặc kết nối SQL** theo giới hạn trực tiếp của owner. SQL/CA thật và full DoD còn NOT VERIFIED. Xem [bàn giao ngày 09/12](assignment-update-20261209.md); các mục bên dưới là lịch sử tại thời điểm thực hiện, không thay bằng chứng mới.

## Cập nhật SHCN-BGH-02 — 03/12/2026

Đã triển khai UI BGH xem PDF, chọn vùng/ký/đối soát, polling và đồng bộ hiệu lực theo contract BGH-01. **86 test tập trung, build và 11 ca browser synthetic PASS**, có ảnh 1280px/390px. Xem [bàn giao frontend BGH-02](bgh-frontend-20261203.md).

**DEV hiện đang dừng:** đã fetch/đối chiếu main, build JAR mới không migrate; launcher từ chối start vì DEV thiếu **V73–V76 (Học bổng)**. Không bypass hoặc áp migration; chưa gọi CA hay ghi nghiệp vụ thật trong lượt BGH-02. Mốc smoke toàn luồng TEST CA vẫn **BLOCKED/NOT VERIFIED**, chưa đủ DoD; các kết quả DEV cũ bên dưới không thay thế kết quả này.

## Cập nhật SHCN-BGH-01 — 03/12/2026

Đã bổ sung backend hồ sơ ký BGH, consent/worker/lease/đối soát, xác minh PDF và transaction kích hoạt hiệu lực/thay thế cùng năm. Contract tổng hợp hiện có 16 operation. Chủ dự án xác nhận chưa có DB test riêng; SQL/HTTPS IT chỉ được chuẩn bị, chưa chạy. Xem [bàn giao BGH-01, cấu hình, kết quả và giới hạn kiểm chứng](bgh-signing-20261203.md). Các mục CV/PP và bằng chứng DEV bên dưới giữ nguyên theo từng lượt thực thi, không chứng minh luồng ký BGH mới đã chạy trên DEV.

Ngày 03/12/2026. Phạm vi do owner xác nhận trong phiên: triển khai đầy đủ backend CV-01 trước PP-01 trên workspace hiện tại. Owner xác nhận **chưa có DB test riêng**; không kết nối SQL, chạy migration, nâng DEV hoặc provision tài khoản trong lượt này.

## Mã nguồn và contract

- `phancongtonghop/controller/PhanCongTongHopController`: 12 endpoint thuộc `/api/shcn/phan-cong-tong-hop`, gồm năm học, tình hình khoa, danh sách/chi tiết, tìm kiếm lớp có phân trang SQL, tạo/kế thừa/sửa/xóa nháp, đồng bộ khoa, trình Phó phòng, xác nhận và trả lại.
- Root và nguồn khoa dùng Entity hiện có, JPA kết hợp SQL Server khóa/CAS; flush trước SQL native, clear sau trigger. Adapter Foundation/IAM chỉ đọc, kiểm quyền trong cả Auth và Foundation, grant SHCN còn hiệu lực với `don_vi_id IS NULL`.
- Trình gồm hai transaction riêng: khóa root/kiểm độ phủ/chốt hash dữ liệu → render PDFBox và `ManagedFiles.store` ngoài transaction → kiểm lại token, nguồn khoa, lớp hoạt động và hash → tạo hồ sơ, khóa nội dung, đổi trạng thái và audit nguyên tử. Mọi `ManagedFiles.describe`, kể cả metadata trả về từ GET, đều chạy sau transaction nghiệp vụ.
- Phó phòng xác nhận: kiểm PDF sẵn sàng ngoài transaction, sau đó kiểm lại root/document và quyền; review, yêu cầu ký `prepared`, bước BGH `waiting`, root `CHO_BGH_KY` và audit nằm cùng transaction. `sp_getapplock` cùng `NOT EXISTS` chống trùng yêu cầu trong adapter `ctsv-shcn-bgh-pc-v1`. Bước ký chưa gắn người ký; không gọi CA. Trả lại ghi lý do và lịch sử, giữ bản `BI_TRA_LAI` khóa cứng.
- `ShcnTongHopFileReadPolicy` kiểm liên kết hồ sơ và quyền hiện hành; chặn tải qua quyền sở hữu upload khi quyền SHCN đã bị thu hồi. Tệp ngoài SHCN tiếp tục do policy của module sở hữu xử lý.
- Contract OpenAPI 3.1 và catalog 11 cột: `src/test/resources/shcn/phan-cong-tong-hop.openapi.json`. Dùng `loai_van_ban = phan_cong_gvcn_tong_hop` theo bảng chi tiết CV-01; mục D.2 của task ghi một nhãn uppercase khác. Schema `dbo.van_ban` thực tế không có cột `trang_thai`, nên không ghi cột này. Không đổi DDL `dbo.*` hoặc migration hiện có.

Nguồn SIS dùng chung cấu hình hiện có `ctsv.shcn.phan-cong-khoa.source-code`. Chuẩn bị yêu cầu ký cần `ctsv.shcn.signing.enabled=true`, `mode=TEST|PRODUCTION`, `provider-id` dương có trong danh mục hệ thống đang hoạt động và `category-id` UUID. Chứng thư/email BGH chỉ giải quyết ở task ký thực tế; không dùng email của Phó phòng để chuẩn bị bước BGH.

## Bằng chứng kiểm chứng

Cwd `G:\26-27\PBL6-CTSV\ctsv`, Java 21.0.8, Maven 3.9.16 từ cache wrapper. Đã chạy test tập trung qua `mvn.cmd -o -Dmaven.repo.local=<cache người dùng> test "-Dtest=PhanCongTongHop*Test,PhanCongSigningOptionsTest,PhanCongPdfGeneratorTest"`.

Kết quả: **59 ca, 0 failure/error/skip**, 8 suite. Log: `target/shcn-tong-hop-unit.log`; XML: `target/surefire-reports/TEST-pbl6.ctsv.shcn.*.xml` của các suite đã chọn. Toàn bộ main/test source, gồm hai SQL IT, đã biên dịch. Không chạy full suite các module khác.

| Lớp kiểm | Ca | Phần thật / giả |
|---|---:|---|
| `PhanCongTongHopServiceTest` | 5 | Coverage thuần: lớp thường/rèn luyện, thiếu khoa/lớp, nguồn thay thế, sai khoa, trường rỗng |
| `PhanCongTongHopWorkflowTest` | 19 | Transaction demarcation Spring thật; repository/identity/storage mock; kiểm thay đổi dữ liệu/quyền giữa hai pha, lỗi upload, CAS, lịch sử, ranh giới tệp và quyền tải |
| `PhanCongTongHopRequestsTest` | 10 | JSON/Unicode/Base64/độ dài UTF-16/query thật, không DB |
| `PhanCongTongHopControllerTest` | 10 | MockMvc, request validator và service thật; Auth/SQL/storage mock; so response với JSON Schema OpenAPI |
| `PhanCongTongHopContractTest` | 1 | 12 operation, quyền và catalog 11 cột |
| `PhanCongTongHopPdfGeneratorTest` | 2 | PDFBox/font Unicode thật, trích xuất tiếng Việt/nhóm khoa/chữ ký và phân trang ghi chú dài |
| `PhanCongPdfGeneratorTest` | 3 | Hồi quy renderer cũ sau tái sử dụng bộ font |
| `PhanCongSigningOptionsTest` | 9 | Cấu hình hai mode thật, chuẩn bị bước chưa gắn BGH, lỗi mode/provider/category; không gọi CA |

Lượt đầu kiểm độ phủ thất bại biên dịch vì chưa có DTO/policy, sau triển khai đã xanh. Lượt mở rộng phát hiện mock boxed `Long` mặc định là 0 ở predecessor; đã sửa fixture thành `null` đúng schema và giữ nguyên assertion contract, chạy lại MockMvc rồi chạy cả tập trên. Không sửa expected để bỏ qua lỗi.

## Gate chưa đạt và cách chạy tiếp

**NOT VERIFIED:** SQL Server/Flyway validation, Hibernate `ddl-auto=validate`, SQL CAS/trigger/rollback, HTTPS với Auth/RBAC/DB thật, private storage thật, launcher DEV và kiểm độc lập G8. Hai task chưa đạt DoD đầy đủ. Không đánh dấu SQL IT PASS bằng kết quả mock. UI thuộc CV-02/PP-02, không triển khai trong lượt backend này.

Đã chuẩn bị `PhanCongTongHopHttpIT` và `PhanCongTongHopApprovalIT`. Chúng dùng Boot HTTPS, Auth/Foundation/JPA/SQL thật; chỉ private storage là test double trong bộ nhớ. Bao phủ nhận bản khoa thiếu → chốt TK-01 tự cập nhật tổng hợp → trình PDF, xóa nháp, duplicate draft, phân quyền, quyền đọc tệp/thu hồi quyền người upload, trả lại và kế thừa v2, xác nhận tạo đúng một request/step/review, replay và rollback tất cả khi audit lỗi. Không tự skip, migrate/create/clean/reset hoặc fallback DEV.

Owner cần chuẩn bị/cấp phép riêng DB với:

- Tên `ctsv_shcn_tonghop_test_<suffix>`; biến `SHCN_TONG_HOP_TEST_DATABASE` đúng tên này.
- Instance `DEV2022`, biến `P00_SQL_PORT` là cổng vừa xác minh; Windows integrated authentication và DLL tương ứng driver đã cấu hình theo runbook hiện có.
- Owner DB trùng Windows login hiện hành, compatibility 160, collation `Vietnamese_100_CI_AS_SC`.
- Database extended property `shcn_tong_hop_owner = SHCN-CV-01,SHCN-PP-01`.
- Migration hiện có được owner áp riêng đến V71; các IT chỉ validate history rồi ghi fixture synthetic của chính lần chạy.

Sau khi có DB được phép, từ `ctsv` chạy Maven với `test-compile failsafe:integration-test failsafe:verify "-Dshcn.test.enabled=true" "-Dit.test=PhanCongTongHopHttpIT,PhanCongTongHopApprovalIT"`. Đây là lệnh **chưa chạy**. Thu báo cáo `target/failsafe-reports`, kiểm đúng số ca và tiếp tục private storage/DEV cùng kiểm độc lập trước nghiệm thu.

## SHCN-CV-02 — giao diện Chuyên viên tổng hợp phân công

Đã triển khai route `/shcn/phan-cong-tong-hop`, deep link `?tongHopId=...`, tích hợp trong nhóm menu Phân công và `ShcnWorkspace`. App probe `GET /api/shcn/phan-cong-tong-hop?page=0&size=1`; menu/route chỉ mở khi backend trả capability đọc. Truy cập trực tiếp khi thiếu quyền dùng `StateView forbidden`; lỗi probe có đường thử lại.

Màn hình danh sách hiển thị tiến độ khoa/lớp với số liệu cụ thể, ba metric lọc khoa, các lớp thiếu và danh sách phiên bản có bộ lọc/phân trang. Bản nháp được kiểm bằng truy vấn `NHAP` riêng để vẫn chặn tạo trùng khi nháp nằm ngoài trang hoặc bộ lọc đang xem. Modal hỗ trợ tạo mới/kế thừa cùng năm học, chọn nguồn đã khóa, học kỳ tùy chọn và ghi chú; xóa nháp có xác nhận tác động.

Chi tiết có ba tab nguồn khoa, lớp–GVCN và PDF. Các dòng lớp–GVCN chỉ đọc, tìm kiếm/phân trang phía server; danh sách Khoa bên trái theo mẫu prototype, reflow một cột tại 760px. Nguồn mới hơn có cảnh báo và nút đồng bộ; trình Phó phòng kiểm capability, độ phủ và nguồn hiện hành, xác nhận phạm vi, khóa thao tác lặp khi đang sinh PDF. PDF dùng đúng `shared/ui/pdf/PdfViewer`, không remount theo rowversion. Có slot `actionPanel` để các task PP-02/BGH-02 tích hợp sau, chưa tạo nút xác nhận/trả lại/ký trong CV-02.

Mỗi lệnh ghi có latch chặn gửi lặp và đợi đọc đủ chi tiết, danh sách cha, bản nháp và độ phủ trước khi thông báo thành công. Kết quả đọc cũ bị hủy/bỏ qua; lỗi 409, lỗi mạng hoặc kết quả chưa rõ khóa ghi đến khi đọc lại. Thay đổi chưa lưu được giữ khi lỗi và có xác nhận trước khi bỏ để đọc bản mới/quay lại. Không dùng reload trang, token storage hoặc transport/Auth riêng.

Owner đã xác nhận trong phiên cho phép tái sử dụng `/api/shcn/tra-cuu/hoc-ky`. Bộ chọn chỉ cho chọn học kỳ cùng năm học, hỗ trợ tìm/phân trang theo contract sẵn có, không tự tạo mã hay thêm endpoint backend. Nếu lookup chưa có quyền/sẵn sàng, hiển thị rõ và vẫn cho tạo bản không gắn học kỳ. Không thêm dependency hoặc đổi AppShell/theme, backend/migration trong lượt CV-02.

Hai giới hạn dữ liệu được giữ rõ trên UI: DTO chưa có tên hiển thị người tổng hợp/xác nhận nên không in UUID thay tên; số lớp tại thanh Khoa được ghi rõ là lớp **đang hoạt động**, còn tổng kết quả của bảng lớp–GVCN lấy từ đúng tập nguồn đã gắn và phản hồi phân trang server. Không suy số lớp lịch sử từ một trang kết quả.

### Kiểm chứng CV-02 — 03/12/2026

Cwd `ctsv/frontend`, Node 22.14.0, npm 10.9.2, TypeScript 5.9.3, Vite 7.1.12, React 19.2.0 theo lockfile hiện có.

- `node --test tests/shcn-consolidated-assignments.test.mjs`: **20/20 PASS**, 0 fail/skip. Kiểm sáu trạng thái/tone, điều kiện trình, quyền, bản nháp ngoài bộ lọc, payload/Unicode, lookup học kỳ được phép, probe backend, API không retry ghi, đồng bộ snapshot và SSR từ các component thật.
- `node --test tests/shcn-consolidated-assignments.test.mjs tests/shcn-assignment-ui.test.mjs tests/shcn-faculty-access.test.mjs tests/shared-pdf.test.mjs`: **44/44 PASS**, 0 fail/skip. Log `target/shcn-cv02-focused.log`; log riêng task `target/shcn-cv02-node.log`.
- `npm.cmd run build`: **PASS**, TypeScript không lỗi; Vite còn cảnh báo chunk ứng dụng lớn hơn 500 kB, không đổi cấu hình để ẩn cảnh báo. Log `target/shcn-cv02-build.log`.
- Bộ trên thêm `tests/module-navigation.test.mjs`: **56 ca, 52 PASS, 4 FAIL**, log `target/shcn-cv02-regression.log`. Bốn ca navigation cũ loại mục `mghp-inbox` khỏi expected trong khi source đã có fallback `ctsvIdentity`. Export đúng module/navigation test/Auth helper của **HEAD `198ee01`** ra `target/shcn-cv02-baseline` rồi chạy lại: **12 ca, 8 PASS, đúng 4 FAIL cùng tên**, log `target/shcn-cv02-baseline-navigation.log`. Giữ nguyên behavior/expected các ca lỗi nền; chỉ thêm entry SHCN mới vào manifest navigation test. Không tuyên bố toàn bộ regression PASS.
- `git diff --check` và kiểm whitespace các file CV-02 sạch. Bộ SSR ban đầu lỗi do TypeScript giữ cú pháp ESM khi nạp `.mjs`; đã sửa loader kiểm thử dùng tên `.ts` ảo để biên dịch đúng CommonJS, giữ nguyên assertion UI. Build ban đầu phát hiện kiểu trả về DELETE 204 và JSDoc source nullable; đã sửa adapter/model, không nới TypeScript.

Phần thật trong kiểm chứng: model, adapter với transport giả có assertions, TSX render SSR, JSON payload, router model, shared PDF helper và TypeScript/Vite build. **Chưa kiểm browser/ảnh desktop-mobile, tài khoản DEV, HTTP/SQL/storage thật hoặc thao tác người dùng thực**. Theo CV-02 §8, không mở Playwright ở task trung gian; smoke toàn luồng và review ảnh gộp tại **SHCN-BGH-02**. Gate backend SQL của CV-01/PP-01 vẫn chưa đạt như phần bàn giao trước; không dùng kết quả frontend để thay nghiệm thu đó.

## Bổ sung theo yêu cầu xem dữ liệu mô phỏng — 03/12/2026

Đã kiểm trực tiếp SQL `ctsv_dev`/`DEV2022`, đúng owner, compat160 và collation. `sys.columns` xác nhận `shcn.shcn_danh_sach_phan_cong_tong_hop.ma_hoc_ky` là `varchar(32) NULL`. Bản tổng hợp ID 1 lưu `2610`, JOIN đúng nguồn `DEV-SIS-SYNC` vào `dbo.hoc_ky` ra “Học kỳ 1 năm học 2026-2027”; `2620` là học kỳ 2. Backend kiểm mã học kỳ/năm học/nguồn trong `kiemTraHocKy` trước khi tạo/lưu. Đã đổi tất cả nhãn UI “Học kỳ ngữ cảnh” thành “Học kỳ”, giữ giá trị DB.

Đã chạy tool có guard/audit/ledger `tools/dev/shcn/seed-consolidated-coverage.ps1`: tạo nguồn synthetic Khoa B ID 16, phiên bản 1, 1 dòng lớp và thêm 1 liên kết vào tổng hợp NHAP ID 1. Khoa A có nguồn ID 14 sẵn đủ 2 lớp; nháp Khoa A ID 15 được fingerprint trước/sau và giữ nguyên. Seed lần hai tạo 0 bản/0 liên kết. Không sửa học kỳ, ghi chú, quyền hoặc schema; không chạy migration.

Kiểm API thật sau seed phát hiện còn 5 lớp mẫu `DEV-CV03-*` có `khoa_quan_ly_id=NULL`. Thống kê SQL ban đầu theo các Khoa có lớp chỉ đếm 3 lớp, trong khi backend kiểm toàn nguồn là 8. Owner đã chọn **“chỉ view các lớp đã có khoa quản lí thôi”** thay vì sửa 5 lớp này. `managedFacultyView` vì vậy chỉ lọc phần hiển thị, tính lại số liệu và danh sách thiếu theo các Khoa hợp lệ, giữ nguyên dữ liệu gốc cùng `canSubmit`/`duDieuKienTrinh` do backend trả. UI hiện 2/2 Khoa và 3/3 lớp có Khoa quản lý; backend vẫn chặn trình ở mức 3/8 lớp và UI có giải thích phạm vi. Không bỏ kiểm tra lớp chưa có Khoa hoặc giả lập quyền trình.

Kiểm chứng mới:

- `node --test tests/shcn-consolidated-assignments.test.mjs`: **23/23 PASS**, gồm 3 ca bổ sung về lọc lớp có Khoa, giữ điều kiện trình và ẩn mã lớp ngoài phạm vi; log `target/shcn-managed-faculties-node.log`.
- `npm.cmd run build`: **PASS**, log `target/shcn-managed-faculties-build.log`; cảnh báo chunk >500 kB còn nguyên.
- Chrome headless qua `frontend/e2e/shcn-consolidated-preview-dev.mjs`: **4 nhóm kiểm PASS** trên DEV thật `https://127.0.0.1:5173`, đăng nhập account synthetic `dev.chuyenvien`, đọc API/SQL thật. Kiểm menu, năm học, 2/2 Khoa gửi đủ, 3 dòng lớp–GVCN, học kỳ `2610`, nhãn mới, ẩn nhóm lớp chưa có Khoa và giữ chặn trình. Mobile 390px không tràn ngang toàn trang. Đây là lượt preview được owner yêu cầu riêng; không gửi lệnh lưu/trình/upload/ký qua UI.
- Đã xem ảnh desktop tổng quan/chi tiết và mobile. Bằng chứng: `target/shcn-full-coverage-preview/report.json`, `all-faculties-overview.png`, `all-faculties-detail.png`, `all-faculties-classes.png`, `all-faculties-mobile.png`. Mật khẩu chỉ truyền qua bộ nhớ process, không ghi token/browser storage state.

Lượt preview này xác minh phần đọc/UI trên DEV; không thay các gate SQL IT riêng, rollback phê duyệt, PDF upload/ký thật và kiểm độc lập còn thiếu ở các task trước. Bốn lỗi baseline navigation đã ghi ở trên không thuộc thay đổi nhãn/phạm vi này.
# Bảo trì dữ liệu theo yêu cầu owner — 03/12/2026

## Tài khoản lãnh đạo SHCN — seed DB theo yêu cầu trực tiếp owner 03/12/2026

Sau lượt PP-02 thiếu credential, owner yêu cầu seed trực tiếp DB cả Phó phòng và Phó Hiệu trưởng rồi bàn giao username/password. SQL read-only xác nhận **hai account chưa tồn tại**, không phải mật khẩu sai của account đang có. Đã thêm gói `tools/dev/shcn/seed-leader-accounts.ps1` v1.0.0 và helper hash Java DEV, kiểm đúng checkout/DEV2022/ctsv_dev/owner marker/compat/collation/Auth V6/SHCN V70–71, tạo trong một transaction có app lock:

- `dev.phophong`: account `6b376ce1-51d3-4f4f-aaa5-70470ff1a21f`, user 7, global scope 7, role `CTSV_USER` + `shcn_pho_phong`.
- `dev.bgh`: account `fa060a5a-83b7-4648-806a-92c635966276`, user 8, global scope 8, role `CTSV_USER` + `shcn_pho_hieu_truong`.

Hash mật khẩu dùng `AuthCredentials` Argon2id của ứng dụng; mật khẩu ngẫu nhiên riêng, lưu DPAPI ngoài repo để bàn giao theo yêu cầu, không ghi plaintext/hash/token vào tài liệu. Có Auth audit `ACCOUNT_CREATED`/`ACCOUNT_ROLE_GRANTED`, Shared audit `SHCN_DEV_LEADER_ACCOUNT_SEEDED` và ledger `shcn_dev_leader_accounts_v1`. Không sửa tài khoản/quyền cũ, không sửa catalog/schema/Flyway/SIS, không tự tái cấp quyền bị thu hồi. Chạy `seed` lần hai giữ nguyên account/user/scope IDs và không reset mật khẩu.

**HTTPS REAL PASS:** login cả hai `200`, `GET /api/shcn/phan-cong-tong-hop?page=0&size=1` cả hai `200`. Phó phòng: canRead/canConfirm=true, canPrepare/canSubmit/canSign=false. Phó Hiệu trưởng: canRead/canSign=true, canPrepare/canSubmit/canConfirm=false. Tiền điều kiện login 401 của PP-02 ở mục lịch sử bên dưới đã được giải quyết. Chưa thao tác xác nhận/trả lại/ký hoặc chạy Playwright, không dùng kiểm account này để kết luận full DoD UI/BGH.

## SHCN-PP-02 — Frontend Phó phòng xác nhận / trả lại — 03/12/2026

Đã triển khai trong `features/shcn/` theo task PP-02 và UI Kit hiện có. Không thay backend, API contract, DB, quyền, Shared PDF hoặc account. Adapter bổ sung `confirm(id, expectedVersion, ghiChu)` và `returnToSpecialist(id, expectedVersion, lyDoTraLai)` đúng hai API PP-01. Payload chỉ có CAS token và nội dung ghi chú/lý do, không sửa nguồn Khoa hoặc GVCN.

Danh sách mặc định lọc **Chờ tôi xác nhận** khi scope probe trả `canConfirm=true`; chỉ áp mặc định một lần, không ghi đè lựa chọn lọc sau mỗi lần đọc lại. Chip `aria-pressed` cho phép bật/tắt bộ lọc. Trang giao quyền bằng giao của capability mới nhất từ scope probe và cờ trên chi tiết; Phó phòng không thấy tạo/lưu/đồng bộ/xóa/trình hoặc ký số. Banner mời mở/xóa nháp chỉ dành cho tài khoản có `canPrepare`.

Chi tiết bản chờ Phó phòng tự mở tab PDF; `DeputyApprovalActions` nằm ở cột phải theo grid `minmax(0,1.65fr) minmax(320px,1fr)`, về một cột ở <=960px. Card có năm học, phiên bản, số Khoa/lớp, người trình. Contract hiện chỉ có mã tài khoản `maNguoiTongHop`, nên hiển thị đúng giá trị nhận được, không tự tạo tên người hoặc API tra cứu ngoài scope.

Xác nhận có ghi chú tùy chọn; trả lại bắt buộc lý do non-blank và tối đa 4000 UTF-16 code units theo validator backend, hiển thị bộ đếm và lỗi inline. Modal dùng primitive `Modal`, `ReasonField`/`Textarea`, `Button` chuẩn. Giữ nội dung/modal khi lỗi; khóa khi busy/blocked/409 hoặc khi version, ID bản tổng hợp hay tệp đã khác snapshot mở hộp thoại. Không tự nhận dữ liệu mới vào lệnh cũ. Lỗi `503 SIGNING_CONFIGURATION_REQUIRED` có Banner danger, giải thích cấu hình ký và trạng thái vẫn chờ. Không tự retry. Trong khi hộp thoại đang mở, chặn rời trang và bỏ qua tự refresh khi đổi tab trình duyệt để không mất lý do đang soạn. Sau ghi, đọc lại cả chi tiết/token, list, coverage và nháp; chi tiết kết quả vẫn hiện dù bản vừa rời khỏi hàng đợi chờ xác nhận.

Kiểm thử từ cwd `ctsv/frontend`, Node runner/TSX SSR và HTTP adapter doubles: `node --test tests/shcn-consolidated-assignments.test.mjs tests/shcn-assignment-ui.test.mjs` **44/44 PASS, 0 fail/skip** (37 ca tổng hợp + 7 UI Kit), log `ctsv/target/shcn-pp02-tests.log`. Có 5 ca mới đỏ trước khi triển khai (24 cũ PASS), log `shcn-pp02-red.log`. `npm.cmd run build` PASS TypeScript/Vite, log `shcn-pp02-build.log`; chỉ cảnh báo chunk >500 kB có từ trước. `git diff --check` PASS. Đây là unit/SSR/adapter, không phải browser hay SQL/HTTP thật cho thao tác duyệt.

Thử đọc capability trên DEV bằng tài khoản `dev.phophong` với preset được package DEV hiện hữu sử dụng trả **401 ngay tại login**; chưa gọi được API danh sách/chi tiết với tài khoản này. Không kết luận account không tồn tại hoặc tự reset mật khẩu/cấp quyền. Report nguyên trạng FAIL tiền điều kiện đăng nhập tại `target/shcn-pp02-read-access-report.json`; chưa xác minh Phó phòng và ca âm tính Chuyên viên bằng tài khoản thật trong lượt này. Không ghi dữ liệu nghiệp vụ. Không chạy Playwright riêng theo yêu cầu task; smoke hai hành trình, desktop/mobile và ảnh thực tế dành cho mốc BGH-02 khi có credential hợp lệ. Chưa đánh dấu đầy đủ DoD hành trình chạy thật.

## Bổ sung CV-01/CV-02: xem PDF trước khi gửi — 03/12/2026

Nguồn: yêu cầu trực tiếp owner và thể thức PDF mới trong `NGHIEP_VU/phan-tich-nghiep-vu-shcn.md`, task `SHCN-CV-01`. Đã đồng bộ hai tài liệu với luồng mới và OpenAPI/catalog 13 operation. `POST /api/shcn/phan-cong-tong-hop/{id}/xem-truoc-pdf` dùng permission submit, strict `Lenh { expectedVersion }`; kiểm Auth/scope trước parse/lookup, kiểm CAS/NHAP/nguồn/100% lớp, render và `ManagedFiles.store` ngoài SQL TX, kiểm lại snapshot rồi gắn hồ sơ bằng CAS/audit nhưng giữ NHAP. Không thay DDL/migration/quyền/Entity Foundation. `tepGoc` ở nháp chỉ được trả nếu hash còn khớp phiên bản mẫu, dữ liệu nguồn và tên tham chiếu. Trình Phó phòng bắt buộc có preview hợp lệ (`SHCN_CAN_XEM_TRUOC_PDF` nếu thiếu/cũ), kiểm readiness tệp ngoài TX và kiểm lại quyền/CAS/hash/hồ sơ trước chuyển trạng thái; dùng nguyên tệp xem trước, không sinh/upload lần hai.

PDF dùng font serif tiếng Việt, hai cột đầu trang và gạch chân, ngày Đà Nẵng in nghiêng, tiêu đề/năm học/học kỳ tùy chọn, Kính gửi BGH và lời dẫn. Từng Khoa đánh số La Mã, bảng `STT | Họ tên GVCN | Lớp`, không mã cán bộ/ghi chú, lặp header khi sang trang, tổng mỗi Khoa/toàn trường in nghiêng. Góc phải cuối trang có `KT. HIỆU TRƯỞNG / PHÓ HIỆU TRƯỞNG / (Ký và ghi rõ họ tên)` và 90pt trống, không họ tên cá nhân in cứng. Đã kiểm text/toạ độ/phân trang và mở ảnh từ PDF sinh thật.

FE tái sử dụng `PdfViewer` và UI Kit hiện có; không sửa Shared PDF. Nút đầu tiên **Xem trước PDF để trình**, tạo xong tự mở tab PDF. Chuyên viên xác nhận đã xem nội dung trước khi nút trình được bật. Thay đổi version/file/dirty/blocked xóa xác nhận đã xem; modal gửi gắn với đúng version và ID tệp đã xem. Sau ghi đọc lại đầy đủ snapshot; xung đột/lỗi không retry mù.

Kiểm chứng từ cwd `ctsv`: Java 21.0.8/Maven 3.9.16 cache offline, `test -Dtest=PhanCongTongHop*Test,PhanCongSigningOptionsTest,PhanCongPdfGeneratorTest`: **68 test, 0 failure/error/skip**, log `target/shcn-preview-backend.log`; gồm HTTP MockMvc, persistence/storage mock và render PDFBox thật, không phải SQL IT. Frontend Node **24/24 PASS** (`target/shcn-preview-frontend-tests.log`) và `npm.cmd run build` PASS (`target/shcn-preview-frontend-build.log`, chỉ cảnh báo kích thước chunk có từ trước). Đã tái hiện lỗi mẫu cũ bằng assertion mới trước khi sửa (`target/shcn-pdf-update-red.log`).

DEV thực tế: build lại bằng `dev.ps1 build` không migrate/seed. `dev-shcn.ps1 start` bị lỗi guard vốn có: manifest yêu cầu version 71 nhưng script kiểm cùng tên file V70. Không sửa package/manifest/history để né lỗi. Dùng launcher chung qua wrapper local `target/shcn-start-preview-dev.ps1` có kiểm đúng database/owner/source và chính xác V68/V70/V71, tải cấu hình SHCN hiện hữu rồi `dev.ps1 start`; launcher vẫn validate toàn bộ Flyway/pending migrations và Hibernate `ddl-auto=validate`, trả READY ở FE5173/BE8443. Đây là fallback chạy DEV; lỗi tooling gói seed vẫn cần xử lý riêng.

Bản ID 2 hiện đã `CHO_PHO_PHONG_XAC_NHAN`; không đổi lại nháp hoặc sửa PDF của bản này. Để owner xem mẫu mới, tạo nháp synthetic ID **3**, phiên bản **2**, năm `2026-2027`, học kỳ `2610`, gom nguồn A14/B16; tạo tệp PDF **13** (85.881 bytes), giữ **NHAP**. Kiểm HTTPS thật bằng `dev.chuyenvien`, download qua business file policy, SHA-256 `40cd4b0b9a1d1876e90ee451ffadce70375cad1083ffabadb29abc12a23aa5e6` khớp metadata, read-back cùng tệp/trạng thái. Report `target/shcn-preview-dev-report.json` PASS; PDF/ảnh `target/shcn-preview-dev-real.pdf` và `.png` đã kiểm. Lượt đầu script thiếu CSRF bị chặn login, lượt sau không tìm thấy nháp vì ID2 đã gửi; không ghi dữ liệu ở hai lượt đó. Lượt cuối tạo nháp/preview thành công một lần, không gửi/duyệt/ký.

Chưa chạy Playwright riêng theo mốc quota của task; chưa chạy SQL IT vì chưa có DB test riêng. Không kết luận full DoD hoặc toàn luồng Phó phòng/BGH PASS từ kiểm preview HTTPS/storage thật này. Các mục/bằng chứng cũ bên dưới là lịch sử và không thay thế kết quả mới.

Owner tiếp tục yêu cầu xóa năm lớp chưa có Khoa. Đã chạy `tools/dev/shcn/remove-orphan-classes.ps1 -Action plan`, sau đó `-Action delete` trên `DEV2022/ctsv_dev`: xóa đúng ID 2–6, giữ 10 SV mẫu, gỡ 10 liên kết lớp hiện tại và 10 mã lớp projection cổng SV, xóa 2 phân lớp rèn luyện phụ thuộc. Có transaction, audit `SHCN_DEV_ORPHAN_CLASSES_REMOVED` và bản sao trước ghi tại `target/shcn-orphan-removal-backup-20261203T0034056306212.clixml`. Không thay schema/quyền/Flyway hoặc bản phân công Khoa. Ngoại lệ owner này thay thế quyết định trước đó chỉ ẩn các lớp trên UI; gói seed nền vẫn không được tự sửa các lớp ngoài ledger.

SQL đọc lại thành công: `OrphanClasses=[]`, Khoa A 2/2 và Khoa B 1/1, nháp Khoa A ID 15 còn nguyên. Tổng hợp hiện tại ID 2, phiên bản 1, NHAP, học kỳ 2610, hai nguồn. Browser sau xóa **chưa xác minh**: lượt đầu HTTP 404 vì harness dùng ID 1 đã không còn tồn tại; đã sửa harness nhận ID theo môi trường, nhưng lệnh chạy lại với ID 2 bị từ chối cấp quyền. Không báo PASS điều kiện trình qua HTTP/browser. Báo cáo browser PASS trước xóa không áp dụng cho trạng thái sau bảo trì này.

