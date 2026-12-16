// Add UI regressions to the matching screen group; do not add standalone UI scripts.
import { runScreen } from './admin-browser.mjs';
import { checkAccounts, checkAccountHandoff } from './users/accounts.mjs';
import { checkUserFilters, checkUserDirectory, checkUserDialogs } from './users/workspace.mjs';

await runScreen("Người dùng", [
  ["Tài khoản, hồ sơ, cấp lô và lỗi ghi", checkAccounts],
  ["Handoff và kích hoạt đúng tài khoản", checkAccountHandoff],
  ["Bộ lọc tài khoản, khoa và lớp", checkUserFilters],
  ["Tìm kiếm, cache và lịch sử", checkUserDirectory],
  ["Hộp thoại, nháp và phản hồi đến trễ", checkUserDialogs],
]);
