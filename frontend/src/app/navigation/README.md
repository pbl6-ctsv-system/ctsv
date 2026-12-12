# Hướng dẫn cắm phân hệ mới vào khung điều hướng CTSV

Khung điều hướng (`App.tsx`, `AuthzStore`, `AppShell`, `Navbar`, `area-model.ts`) được thiết kế dùng chung cho cả 4 phân hệ (`DRL`, `MGHP`, `HOC_BONG`, `SHCN`) mà **không sửa lõi Foundation/AppShell**.

## 3 bước chuyển một phân hệ sang khung chuẩn mới

1. **Backend:** Tạo 1 lớp triển khai `SubsystemContextualRoleContributor` trong package của phân hệ đó (tham khảo `pbl6.ctsv.drl.authz.DrlContextualRoleContributor`) và seed danh mục quyền trong migration của phân hệ.
2. **Frontend — tạo `<module>Module.tsx`:** Copy mẫu từ `src/features/drl/drlModule.tsx` (~55 dòng), khai báo `code`, `slug`, `label`, `description`, `managementSubMenus` (gắn mã quyền tương ứng) và component `AreaPage` nhận `SubsystemAreaPageProps` từ `src/shared/authz/authzTypes.ts`.
3. **Đăng ký 1 dòng:** Import và thêm `<module>Module` vào mảng `subsystemModules` tại `src/app/navigation/areaRegistry.tsx`.

Học bổng đã đăng ký `HOC_BONG` bằng `hocBongModule.tsx`: menu đợt/quy tắc theo quyền đọc, thao tác dùng permission và `allowedActions` từ backend. `SubsystemAreaPageProps.client` là extension optional để tái dùng AuthClient một-tab từ App qua `apiJson`/`downloadBlob`; plugin không nhận client vẫn tương thích. Không tự tạo client/refresh loop riêng. Canonical route HB ở `/quan-ly/hoc-bong/*`; URL HB cũ chuyển sang route này trước khi mở legacy adapter. Cầu nối của các module khác vẫn giữ nguyên tới khi chính module đó cutover.

## Dọn sạch phần legacy sau khi cả 3 phân hệ chuyển đổi xong

- Toàn bộ cầu nối legacy hiện được cô lập trong đúng 1 thư mục `src/app/legacy/LegacyAdapter.tsx` (chỉ chạy lazy khi truy cập trực tiếp URL cũ).
- Khi `MGHP`, `SHCN` và `Học bổng` đã cắm vào `areaRegistry.tsx`, chỉ cần xóa thư mục `src/app/legacy/` cùng 3 file điều hướng cũ còn lại (`modules.mjs`, `role-ui.mjs`, `featureRegistry.tsx`).
