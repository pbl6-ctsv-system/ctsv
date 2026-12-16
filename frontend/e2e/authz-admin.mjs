// Add UI regressions to the matching screen group; do not add standalone UI scripts.
import { runScreen } from './admin-browser.mjs';
import { checkDirectory, checkPeople, checkDirectorySession, checkKeyboard } from './authz/directory.mjs';
import { checkGrantCommands, checkInspectors } from './authz/commands.mjs';
import { checkGrantActions, checkRecipients, checkGrantHandoff, checkDirtyNavigation } from './authz/grants.mjs';
import { checkCatalogCommands, checkGrantModules, checkCatalogFilters, checkCatalogCache } from './authz/catalog.mjs';
import { checkAuditCommands, checkAuditFilters, checkNavigation } from './authz/audit-navigation.mjs';

await runScreen("Phân quyền", [
  ["Tra cứu, bộ lọc và bố cục bảng", checkDirectory],
  ["Tra quyền theo người, phân trang và quyền bị thu hồi", checkPeople],
  ["Đổi phiên và phản hồi đến trễ", checkDirectorySession],
  ["Bàn phím, tiêu điểm và chuyển động", checkKeyboard],
  ["Cấp, sửa và ngoại lệ với ETag", checkGrantCommands],
  ["Ngăn tra quyền", checkInspectors],
  ["Thao tác lượt cấp và ghi một lần", checkGrantActions],
  ["Điều kiện người nhận và xác nhận công tác", checkRecipients],
  ["Bàn giao người dùng và tài khoản", checkGrantHandoff],
  ["Giữ nháp khi quay lại", checkDirtyNavigation],
  ["Ma trận, công tắc và xung đột", checkCatalogCommands],
  ["Danh mục phân hệ động", checkGrantModules],
  ["Lọc ma trận và công tắc", checkCatalogFilters],
  ["Cache danh mục và phiên bản", checkCatalogCache],
  ["Nhật ký, quyền đọc và giữ ngữ cảnh", checkAuditCommands],
  ["Lọc và đọc nhật ký", checkAuditFilters],
  ["Điều hướng theo quyền", checkNavigation],
]);
