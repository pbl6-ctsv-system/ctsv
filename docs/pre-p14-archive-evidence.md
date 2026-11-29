# PRE-P14-01 — Archive đợt completed

Owner duyệt prototype/implementation27/11/2026; hoàn thiện27–28/11. **PRE-P14-01: VERIFIED trong phạm vi kỹ thuật đã giao.** G8 WAIVED BY OWNER riêng PRE-P14-01, không G8 PASS. [Manifest đã lọc thông tin nhạy cảm](evidence/pre-p14/manifest.json) và 26 ảnh nằm trong `docs/evidence/pre-p14/`.

## Thay đổi

- Bốn chức năng Tổng quan / Hồ sơ của đợt / Lịch sử đợt / Văn bản & kết quả cạnh Về danh sách, chỉ chuyên viên trên completed. Closed không có bốn mục.
- ARC01–04 GET tại /api/ctsv/mghp/dot-xet/{id}/luu-tru, /ho-so, /ho-so/{applicationId}, /lich-su. No-store; online capability, round/child guard; không endpoint ghi mới.
- Membership từ round nguồn/receiving/evaluation, chọn source theo candidate đã chốt hoặc bản nộp trong đợt; không theo latest toàn hệ. History NULL-version ràng theo khoảng bản nộp và cutoff.
- Giữ original/1sig/2sig và superseded versions, biên nhận duoc_chon/đúng request/crypto; thiếu file/actual giữ null. Kết quả đúng publication của đợt, không tự lấy revision current của đợt khác.
- Shared PDF.js + FILE authenticated; không thêm iframe, editor, ký hoặc công bố. Planned/actual/derived tách biệt.
- Không migration; DEV V34. Không seed/ghi fixture DEV, không ký CA mới.

## Kiểm thử thực chạy

CWD D:/7rd_semester/pbl6_src/ctsv. Java21.0.12.1, Boot3.5.16; npm build React19.2/Vite7.1.12.

| Lớp | Kết quả / evidence | Giới hạn |
|---|---|---|
| Unit | RoundArchiveRulesTest3 + PublicationRulesTest5 =8 PASS,0fail/error/skip; target/pre-p14-implementation/event-category-green.log | Pure Java; fixture repository cho nullable audit, không SQL |
| SQL/HTTP/security |10 ca riêng biệt đạt sau sửa fixture; final-all-10.xml có9 PASS +1 fixture ERROR, final-multi-m.xml chạy lại đúng ca đó PASS1 | REAL HTTPS/JWT/SQL/JPA trên ctsv_archive_test_20261127; CA/storage STUB chỉ khi tạo fixture ký |
| FE focused |32 PASS,0skip; fe-last-tests.log; các lần chạy cùng subset không cộng trùng | Cấu hình/round/filter/archive/PDF model, chưa là browser |
| FE build | fe-last-build.log PASS; cảnh báo chunk cũ >500kB giữ nguyên | Build không thay browser acceptance |
| Playwright DEV |9 nhóm riêng biệt PASS,0 lỗi JavaScript,5 assertion tải PDF khớp SHA-256; ba lượt browser/browser-followup/browser-navigation, lấy kết quả mới nhất từng ID | React/Spring/SQL/Cloudinary downloads REAL; controlled abort chỉ cho ca transport error |

SQL instance localhost\DEV2022 = DESKTOP-7PPHP5B\DEV2022, TCP56826. DB test riêng được owner cấp, collation Vietnamese_100_CI_AS_SC, compat160; archive_test_owner=ctsv-archive-20261127, kiểm owner và target trước migrate/fixture. Flyway migrate/validate34 trên DB test. DEV marker ctsv_dev_owner=ctsv-local-dev-v1.

Commands: P00_SQL_PORT=56826 và integrated-auth DLL PATH hiện hành; mvnw -Darchive.test.enabled=true -Dtest=RoundArchiveRulesTest,PublicationRulesTest -Dit.test=RoundArchiveHttpIT -Dspring-boot.repackage.skip=true verify. Sau lỗi fixture, chạy lại -Dit.test=RoundArchiveHttpIT#multiplePoliciesForOneStudentAreNotCountedAsMultipleStudents; các9 ca trước giữ source/phạm vi. Unit cuối: mvnw -Dtest=RoundArchiveRulesTest,PublicationRulesTest test. Node --test frontend/tests/{mghp-round-archive,mghp-configuration,mghp-round-filter,round-form,shared-pdf}.test.mjs; npm --prefix frontend run build.

Browser: frontend/e2e/round-archive-dev.cjs, tài khoản DEV DPAPI→RAM, không lưu mật khẩu/JWT/storage state. Đích https://127.0.0.1:5173 ↔8443 / ctsv_dev, fixture đã có20051 completed,20052 legacy completed,20040 closed. Hành trình qua menu và nút Xem đợt. Raw reports trong target/pre-p14-implementation/browser, browser-followup và browser-navigation; manifest/ảnh bàn giao bền vững tại docs/evidence/pre-p14. Không có trace chứa header xác thực. Sau FAIL giữ browser/context và chỉ chạy lại ca liên quan, không đăng nhập lại toàn bộ suite.

### Coverage browser bằng assertion thực thi

| ID | Hành vi đã kiểm | Evidence cuối |
|---|---|---|
| ARC-DEV01 | Menu → đợt completed → năm/kỳ/đợt, số hồ sơ/SV, bốn mục cạnh Back cùng hàng, chính sách thực dùng | browser-followup; 01-overview.png |
| ARC-DEV02 | Danh sách đúng đợt, q/empty, kê khai gồm học kỳ, bản nộp/giấy/PDF thật, bổ sung/lịch sử chỉ đọc | browser-navigation; 02–06 |
| ARC-DEV03 | Lịch sử thực tế, lọc nhóm ký, planned tách actual | browser-followup; 07-history.png |
| ARC-DEV04 | Biên bản gốc + sau CV/PHT, đúng file ID render; tải hai output khớp SHA-256 | browser; 10/11 |
| ARC-DEV05 | Filter diện M giữ qua refresh, Back, mobile390px, closed không có archive | browser; 12–14 |
| ARC-DEV06 | SV/Admin/PP/PHT đi direct URL không thấy archive | browser; 15-no-archive-* |
| ARC-DEV07 | Legacy completed thiếu actual vẫn đọc được; lỗi GET transport và retry thật giữ tìm kiếm | browser-followup; 16–18 |
| ARC-DEV08 | Quyết định gốc + sau PP/PHT, mỗi file ID đúng, tải ba bản khớp SHA-256 | browser-followup; 19-decision-file-* |
| ARC-DEV09 | Escape đóng modal, lịch sử trang2/trở về trang1, nhóm công bố chứa đúng một mốc hoàn tất | browser-navigation; 20/21 |

Assertion chứng minh dữ liệu/API/UI/file bytes, không lấy screenshot làm PASS. 26 ảnh phục vụ review bố cục/từng bước. Không cộng các lần chạy lại thành test mới.

## Lỗi phát hiện và khắc phục

1. Repository proxy field access gây NPE: inject IntakeRepository trực tiếp, SQL5 ca đầu đã xanh.
2. Intake event NULL-version: temporal binding + source history; regression approved/rejected/withdrawn trước/sau receiving round mới.
3. Output sau ký: đúng chosen receipt/request/step/crypto; legacy original null không làm hỏng trang. Fixture7 file riêng và1 bản legacy thiếu file đã đạt.
4. History: publisher actor, source-ID events/Instant ordering, không nạp context/results toàn bộ cho mỗi trang; nullable actual không suy mở nhận.
5. FE policy filter: giữ URL/refresh, clear khi drilldown số tổng; generation guard cho restore không đè chọn mới; bổ sung nội dung/response/history/criteria/published result trong hồ sơ.
6. REAL browser bắt count kiểu string; đổi numeric. Mốc complete có audit+marker lệch microsecond được gộp, giữ actor/reason và thời điểm nghiệp vụ.
7. Harness: integrated-auth DLL PATH thiếu lần đầu; JAR DEV bị Maven package thay trong lúc chạy khiến login chờ. Đã giữ log/ảnh, dừng launcher trước package/build và chỉ start bản cuối sau tests. Mockito inline attach treo ca mapping thuần: dừng đúng JVM test, dùng stub Java đơn giản, assertion không đổi; chạy RED NPE→GREEN.
8. Fixture bị trigger chặn sửa config completed/identity: sửa cách tạo fixture đúng từ đầu, không bỏ guard hoặc sửa expected.
9. Browser phân trang/lọc phát hiện mốc complete sau merge vẫn mang category round. Unit tái hiện FAIL expected publication/actual round; merge giữ actor/reason, đặt lại category chuẩn; unit8 GREEN rồi chạy lại đúng ARC-DEV09 trên DEV đạt. Không sửa expected để bỏ qua lỗi.

## Bàn giao DEV và đối chiếu acceptance

- `dev.ps1 stop` → `build` → `start` sau khi unit đạt; không package trong lúc backend đang dùng JAR. Bản cuối: dev-category-final-build.log và dev-category-final-start.log, launcher RUNNING cả BE/FE.
- [Đối chiếu DB cuối](evidence/pre-p14/dev-preservation.txt): đúng ctsv_dev/DEV2022/owner marker, V33/V34 thành công; **10 biên nhận ký và10 PDF output** giữ nguyên. Không migration mới, không ghi fixture DEV hoặc gọi ký CA mới.
- SQL/HTTP10 ca gồm quyền/state/query, count/filter/page, một SV nhiều M, source ở receiving round khác, NULL-version history, legacy/missing file, các PDF/version, GET không ghi business audit, completed mutation guard và receiving round khác vẫn được xử lý, SQL reader thực sự bị block chờ completion commit.
- Hồi quy tập trung P05 cấu hình/round filter/form, luồng đọc HS/P08/P10/P11/P12 và guard liên quan; không chạy lại tất cả suite phase cũ. ARC-01–08 đạt trong các lớp kiểm phù hợp; không có blocker còn mở trong phạm vi.
- Các quyết định kỹ thuật: dùng common classifier thay bản sao logic status; lọc projection metadata trước paging; lịch sử chỉ load dữ liệu cần thiết; dữ liệu thiếu giữ null; event không có version ràng khoảng nguồn/cutoff. Không tạo snapshot toàn DB. Các quyết định này không thay nghiệp vụ đã duyệt.
- Có thể xem bằng `dev.chuyenvien` → Miễn giảm học phí → Đợt xét MGHP → Xem đợt **Thực hành chốt hồ sơ online và bản cứng — SYNTHETIC** (20051). Legacy: **Thực hành Admin ký số** (20052).
- Không commit/push/merge. Không tự bắt đầu task P14 khác.

## Giới hạn

Không test tải lớn/SLA; list lọc từ một projection metadata server trước paging, giữ common classifier, không hydrate toàn bộ hồ sơ. Chưa/không triển khai P13/P17, ký/công bố lại hoặc thu hồi. Legacy không đủ dữ liệu hiển thị thiếu, không backfill giả. Nghiệm thu archive không chứng minh toàn bộ phase cũ hay CA signing mới.
