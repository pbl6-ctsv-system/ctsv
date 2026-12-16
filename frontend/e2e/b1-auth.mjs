// Add UI regressions to the matching screen group; do not add standalone UI scripts.
import { runScreen } from './admin-browser.mjs';
import { checkAuthDirectory, checkAuthFilters, checkAuthForms, checkAuthCommands } from './auth/accounts.mjs';
import { checkAuthCatalog } from './auth/catalog.mjs';

await runScreen("Auth gốc", [
  ["Tài khoản Auth độc lập Foundation", checkAuthDirectory],
  ["Bộ lọc, URL và lỗi đọc", checkAuthFilters],
  ["Tạo tài khoản, vai trò và lệnh ghi", checkAuthForms],
  ["Tài khoản khóa và xung đột vai trò", checkAuthCommands],
  ["Danh mục vai trò và chức năng", checkAuthCatalog],
]);
