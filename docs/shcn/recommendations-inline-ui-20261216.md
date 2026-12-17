# Tối giản phân loại kiến nghị — 16/12/2026

Nguồn: phương án UI được owner chốt trong yêu cầu trực tiếp. Áp dụng AGENTS.md và frontend/SKILL.md; phạm vi frontend SHCN, test và tài liệu. Không đổi backend, API adapter/contract, schema, quyền, nội dung gốc, báo cáo Khoa hoặc ký số.

## Hành vi đã triển khai

- Cột **Đơn vị xử lý**: bấm **Chọn đơn vị…** hoặc nhãn đã gán để mở bộ chọn nhiều đơn vị ngay tại dòng, không cần checkbox. Danh mục từ API hiện hữu, tìm tiếng Việt có/không dấu, tối đa 10; **Áp dụng/Hủy**, `dsMaDonVi=[]` gỡ hết. Mỗi lần chỉ mở một dòng.
- Chỉ cập nhật nhãn/trạng thái sau PUT và GET đọc lại danh sách/tiến độ. Giữ lựa chọn khi lỗi; xung đột/kết quả chưa rõ có **Tải lại để đối chiếu**, không tự gửi lại PUT. GET lỗi sau PUT thành công vẫn cho Hủy/đối chiếu, đồng thời khóa ghi tiếp. Mất quyền dùng cơ chế forbidden hiện có.
- Bộ chọn dùng portal ngoài vùng cuộn bảng, đặt trong viewport, hỗ trợ Tab/Shift+Tab, Enter/Space, Escape và trả focus về nút mở. Gốc `DA_GOP` chỉ đọc; bản tổng hợp có quyền vẫn chỉnh được đơn vị.
- Checkbox dành cho hàng loạt/gộp. Thanh **Đã chọn N kiến nghị | Gán đơn vị | Gộp kiến nghị | Bỏ chọn** nằm trước bảng và bám phía trên khi cuộn.
- Bộ lọc gọn gồm trạng thái, Khoa nguồn, **Đơn vị xử lý** có tìm kiếm/chọn một, từ khóa. Giữ nút lọc/xóa, phân trang backend và Excel theo đơn vị đang áp dụng; các bộ lọc khác không đổi phạm vi Excel.

## Kết quả kiểm chứng

| Phạm vi | Kết quả và bằng chứng |
|---|---|
| TDD | Trước sửa: 8 ca cũ PASS, 4 ca mới FAIL; `target/shcn-kn-inline-red.log`. Sau sửa thêm ca phục hồi đọc lỗi; tổng kiến nghị **13/13 PASS**, 0 fail/skip. |
| Hồi quy frontend | **55/55 PASS**, 0 fail/skip: recommendations, shell-navigation, faculty-access, faculty-reports. `target/shcn-kn-inline/frontend-regression.log`. |
| Build | `npm.cmd run build` PASS TypeScript/Vite; `target/shcn-kn-inline/frontend-build.log`. Còn cảnh báo chunk >500 kB của build hiện hữu. |
| DEV thật | `dev.chuyenvien`, đợt **10069**, Chrome desktop 1440×1000 và 1280×900. Gán một dòng hai đơn vị (Phòng + Khoa), gỡ hết, Hủy không PUT, khóa lúc lưu, đọc lại nhãn/trạng thái, reload giữ kết quả; gán/gỡ hai dòng, gán bản tổng hợp; gốc đã gộp khóa chỉnh; phân trang, tìm không dấu/bàn phím, lọc/xóa và Excel. **7 nhóm PASS**, `target/shcn-kn-inline/browser/report.json`. |
| Lỗi mô phỏng trong browser | PUT 400/409/500 giữ draft, không retry; PUT thật được nhận rồi GET 503 → đối chiếu bằng GET, không gửi lại PUT; PUT 403 và capability read không manage. Đây là interception cục bộ, không thu hồi quyền trên DEV. Sáu trường hợp trong trường `mocked` của report. |
| Hồi quy chỉ đọc | **6 nhóm PASS**, 38 dòng, 2 XLSX hợp lệ có đủ hai sheet, Khoa nguồn/trạng thái/đơn vị/từ khóa, truy vết tổng hợp và các dialog gộp/sửa/tách. **0 ghi nghiệp vụ**; `target/shcn-kn-dev-seed/browser/report.json`. |
| Dữ liệu sau thử | GET đối chiếu đủ **38 DTO bằng snapshot đầu lượt**, gồm IDs, nội dung, nguồn, gán đơn vị, trạng thái và liên kết tổng hợp. Các gán thử đã trả về trước test. Chỉ PUT gán đơn vị trên DEMO 10069; không reset/reseed/migrate hoặc gọi CA. |

Đã chụp và xem ảnh thực tế: [bố cục desktop](../../target/shcn-kn-inline/browser/01-compact-desktop.png), [chọn nhiều tại dòng](../../target/shcn-kn-inline/browser/02-inline-multi-unit.png), [dropdown ở mép cuối bảng](../../target/shcn-kn-inline/browser/03-bottom-edge-popover.png), [bảng ở desktop 1280](../../target/shcn-kn-inline/browser/04-desktop-1280.png). Assertion kiểm portal là con của `document.body`, bounding box trong viewport, vẫn mở sau cuộn và không tràn ngang toàn trang.

Các lượt đầu phát hiện locator nút gỡ gán khác nút gán, assertion đếm cả checkbox header, thiếu chờ dữ liệu phân trang và chứng chỉ tự ký của request test. Đã sửa harness, chạy tiếp phần bị ảnh hưởng; không bỏ assertion nghiệp vụ. Ca GET lỗi sau PUT còn phát hiện khóa nhầm nút phục hồi của UI: đã sửa tách trạng thái đang xử lý khỏi lỗi danh sách và kiểm lại PASS. Report cuối ghi `resumedFrom`; các kết quả thao tác trước đó được tái sử dụng, không mô tả thành một lượt chạy liên tục. Mật khẩu/token không ghi vào report hoặc browser storage state.

**Giới hạn:** gộp/sửa/tách trên DEV chỉ kiểm dialog, validation và nguyên văn/truy vết; không submit các thao tác này trong lượt UI vì quyền thử được giới hạn gán/gỡ. Mất quyền/xung đột kiểm bằng phản hồi mô phỏng, chưa tạo tranh chấp hoặc thu hồi quyền thật. Chưa chạy SQL integration suite do chưa có DB test riêng; không kiểm lại chữ ký/PDF/CA và không nghiệm thu thay owner. Đợt DEMO là dữ liệu mô phỏng không có hồ sơ ký CA mới.

## Lệnh chạy

Cwd `G:\26-27\PBL6-CTSV\ctsv\frontend`, Node 22.14.0, TypeScript 5.9.3, Vite 7.1.12; Playwright 1.56.1 trong `frontend/e2e` và Chrome 159:

```powershell
node --test tests/shcn-recommendations.test.mjs tests/shcn-shell-navigation.test.mjs tests/shcn-faculty-access.test.mjs tests/shcn-faculty-reports.test.mjs
npm.cmd run build
```

Smoke mới: `node.exe e2e/shcn-kn-inline-real.mjs`, nhận `SHCN_KN_PASSWORD` từ DPAPI config DEV và `SHCN_KN_ROUND_ID=10069` trong bộ nhớ, xóa env ở `finally`. Không đưa mật khẩu vào command line. Mặc định chạy đủ các ca; `SHCN_KN_RESUME=remaining`/`final-errors` chỉ dùng khi đã có report checkpoint tương ứng và đã phục hồi gán thử. Nếu fail, context giữ tại CDP 9339 và chờ `target/shcn-kn-inline/browser/finish.flag` để khảo sát trước khi đóng. Chứng chỉ tự ký được bỏ kiểm chỉ trong browser context của test, không sửa cấu hình ứng dụng. Hồi quy chỉ đọc từ cwd repo: `tools/dev/shcn/smoke-kien-nghi-demo.ps1`.

## File thay đổi trong lượt UI

- `frontend/src/features/shcn/pages/RecommendationsPage.tsx`, `Recommendations.module.css`: tích hợp lưu/đọc lại, bộ lọc gọn, thanh chọn phía trên và trạng thái lỗi.
- `frontend/src/features/shcn/components/RecommendationUnitCell.tsx` (mới), `UnitPopover.tsx` (mới), `ProcessingUnitFilter.tsx` (mới): chỉnh từng dòng, portal/bàn phím, lọc một đơn vị.
- `frontend/src/features/shcn/components/RecommendationsTable.tsx`, `UnitMultiSelect.tsx`: gắn ô chỉnh, thống nhất nhãn, tái sử dụng tìm kiếm/giới hạn hiện có. Giữ `BulkAssignUnitsDialog.tsx` và nghiệp vụ dialog.
- `frontend/src/features/shcn/model/recommendations.mjs`: kiểm capability/snapshot/catalog cho payload một ID.
- `frontend/tests/shcn-recommendations.test.mjs`: thêm 5 ca UI/model/SSR, giữ 8 ca cũ.
- `frontend/e2e/shcn-kn-inline-real.mjs` (mới), `frontend/e2e/shcn-kn-demo-real.mjs`: smoke mới và cập nhật locator của smoke có sẵn theo UI chốt.
- Tài liệu này và `docs/shcn/dev-readiness.md`.

Các thay đổi seed/tool/tài liệu DEMO đã có sẵn trong working tree trước lượt UI được giữ nguyên; không chạy seed hoặc thay chúng trong lượt này.
