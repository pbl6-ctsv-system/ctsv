// Real-browser verification for AUTHZ-07 (Vite DEV + real Chrome via playwright-core + stateful HTTP stub faithful to AUTHZ-05, 0 DB writes).
import { chromium } from 'playwright-core';
import assert from 'node:assert/strict';
import { checkInspectors } from './authz-admin-inspectors.mjs';
import { checkGrantModules } from './authz-admin-modules.mjs';
import { toLocalDateTimeInput } from '../src/features/foundation/authz/authzAdminModel.ts';
import {
  BASE_ADMIN,
  createAdminFixtures,
  registerAdminStubRoutes,
} from './authz-admin-stub.mjs';

const origin = process.env.CTSV_FRONTEND_ORIGIN ?? 'http://127.0.0.1:5179';
const grantsView = '/quan-tri/phan-quyen?tab=grants&view=grants';
const screenshotDir = process.env.AUTHZ_SCREENSHOT_DIR ?? '';
const desktopOnly = process.argv.includes('--desktop');

const browser = await chromium.launch({ channel: 'chrome', headless: true });
let passed = 0;

async function waitVisible(locator) {
  await locator.waitFor({ state: 'visible', timeout: 8000 });
}

async function openPermissionOptions(form) {
  const section = form.locator('summary').filter({ hasText: 'Xem quyền và ngoại lệ' });
  await waitVisible(section);
  if (!await section.evaluate((element) => element.parentElement.open)) await section.click();
}

async function showB1Tools(panel, branch) {
  const toggle = panel.getByLabel('Thao tác ' + branch, { exact: true });
  const access = panel.getByRole('button', { name: /^Kiểm tra truy cập/ });
  await waitVisible(access.or(toggle).first());
  if (await access.isVisible() && await access.getAttribute('aria-expanded') === 'false') await access.click();
  await waitVisible(toggle);
  const expanded = await toggle.evaluate((element) =>
    element instanceof HTMLButtonElement ? element.getAttribute('aria-expanded') === 'true' : element.parentElement.open,
  );
  if (!expanded) await toggle.click();
}

async function runCase(name, options, fn) {
  const viewport = options.viewport ?? { width: 1920, height: 1080 };
  if (desktopOnly && viewport.width < 960) {
    return;
  }
  const context = await browser.newContext({ viewport });
  const page = await context.newPage();
  page.setDefaultTimeout(8000);

  const pageErrors = [];
  const recordedRequests = [];
  page.on('pageerror', (err) => pageErrors.push(err.message));

  const fixtures = createAdminFixtures(options.extraSubsystem ?? null);
  const hooks = options.hooks ?? {};
  const isAdmin = options.isAdmin !== false;

  const authProfile = await registerAdminStubRoutes({
    page,
    fixtures,
    hooks,
    isAdmin,
    recordedRequests,
  });

  const login = async (targetPath = '/') => {
    await page.goto(origin);
    await page.getByLabel('Tên đăng nhập', { exact: true }).fill(authProfile.username);
    await page.getByLabel('Mật khẩu', { exact: true }).fill('synthetic-pass');
    await page.getByRole('button', { name: 'Đăng nhập', exact: true }).click();
    await waitVisible(page.getByRole('heading', { name: 'Tổng quan', exact: true }));
    if (targetPath !== '/') {
      await page.goto(origin + targetPath);
    }
  };

  try {
    await fn({ page, fixtures, recordedRequests, login });
    assert.deepEqual(pageErrors, [], `Unexpected page errors in ${name}: ${pageErrors.join('; ')}`);
    passed++;
    console.log(`PASS ${name} (Chrome + Vite DEV + HTTP STUB, ${viewport.width}x${viewport.height})`);
  } finally {
    await context.close();
  }
}

try {
  // B01: Non-admin direct URL to /quan-tri/phan-quyen is blocked without hitting admin APIs
  await runCase('AUTHZ07-B01-forbidden-direct-url', { isAdmin: false }, async ({ page, recordedRequests, login }) => {
    await login('/quan-tri/phan-quyen');
    await waitVisible(page.getByRole('heading', { name: 'Không có quyền truy cập', exact: true }));
    const adminCalls = recordedRequests.filter((r) => r.pathname.startsWith(BASE_ADMIN));
    assert.equal(adminCalls.length, 0, 'Non-admin must not call AUTHZ admin APIs');
  });

  await runCase('AUTHZ09-U08-empty-legacy-account-keeps-matrix', {}, async ({ page, recordedRequests, login }) => {
    await login('/quan-tri/phan-quyen?tab=templates&activateAccountId=%20+');
    await waitVisible(page.getByRole('heading', { name: 'Phân quyền CTSV', exact: true }));
    await waitVisible(page.getByRole('tab', { name: /Ma trận quyền/, selected: true }));
    await waitVisible(page.getByText('ctsv.roles.manage'));
    assert.equal(await page.locator('dialog[open]').count(), 0);
    assert.equal(recordedRequests.some((r) => r.pathname.startsWith('/api/ctsv/nen-tang/quan-tri/nguoi-dung')), false);
  });

  // B02: Tab 1 create grant with atomic DENY, dual direct roles on DRL, reused 2-bound match, and 409 overlap
  await runCase('AUTHZ07-B02-tab1-create-dual-roles-deny-reused-overlap', {}, async ({ page, fixtures, recordedRequests, login }) => {
    const now = new Date('2026-12-12T03:00:00Z');
    await page.clock.setFixedTime(now);
    const scheduled = fixtures.grants.find((g) => g.grantId === '102');
    scheduled.effectiveFrom = new Date(now.getTime() + 30 * 86_400_000).toISOString();
    scheduled.effectiveTo = new Date(now.getTime() + 60 * 86_400_000).toISOString();
    await login(grantsView);
    await waitVisible(page.getByRole('heading', { name: 'Phân quyền CTSV', exact: true }));
    assert.equal(
      await page.locator('main#ctsv-main').getAttribute('data-content-skin'),
      'editorial',
      'AuthzAdminPage must render under isolated editorial skin',
    );
    await waitVisible(page.getByText('Nguyễn Thị Chuyên Viên').first());

    // Verify bottom PaginationBar page-size selector sends size=50 cleanly
    const size50Resp = page.waitForResponse(
      (res) => new URL(res.url()).pathname === `${BASE_ADMIN}/cap-quyen` && res.url().includes('size=50'),
    );
    await page.getByLabel('Số dòng mỗi trang', { exact: true }).selectOption('50');
    await size50Resp;
    const size20Resp = page.waitForResponse(
      (res) => new URL(res.url()).pathname === `${BASE_ADMIN}/cap-quyen` && res.url().includes('size=20'),
    );
    await page.getByLabel('Số dòng mỗi trang', { exact: true }).selectOption('20');
    await size20Resp;

    if (screenshotDir) {
      await page.screenshot({ path: `${screenshotDir}/authz07-tab1-desktop.png`, fullPage: false });
    }

    // Exercise Tab 1 quick status segmented filter (strictly 1 GET /cap-quyen per click, 0 size=1 probes)
    const statusPills = page.getByRole('group', { name: 'Lọc nhanh theo trạng thái hiệu lực' });
    const scheduledResp = page.waitForResponse(
      (res) => new URL(res.url()).pathname === `${BASE_ADMIN}/cap-quyen` && res.url().includes('status=SCHEDULED'),
    );
    await statusPills.getByRole('button', { name: 'Hẹn giờ', exact: true }).click();
    await scheduledResp;
    assert.equal(await statusPills.getByRole('button', { name: 'Hẹn giờ', exact: true }).getAttribute('aria-pressed'), 'true');

    // Combined filter returning 0 rows (CTSV + SCHEDULED) MUST preserve selected moduleCode in <select>
    await page.getByRole('button', { name: 'Bộ lọc vai trò, phân hệ', exact: true }).click();
    const moduleFilterSelect = page.getByLabel('Phân hệ', { exact: true });
    const emptyCombinedResp = page.waitForResponse(
      (res) =>
        new URL(res.url()).pathname === `${BASE_ADMIN}/cap-quyen` &&
        res.url().includes('moduleCode=CTSV') &&
        res.url().includes('status=SCHEDULED'),
    );
    await moduleFilterSelect.selectOption('CTSV');
    await emptyCombinedResp;
    await waitVisible(page.getByText('Chưa có bản cấp quyền phù hợp'));
    assert.equal(await moduleFilterSelect.inputValue(), 'CTSV', 'Selected moduleCode must stay selected on 0-row result');
    await moduleFilterSelect.selectOption('');

    const allResp = page.waitForResponse(
      (res) => new URL(res.url()).pathname === `${BASE_ADMIN}/cap-quyen` && !res.url().includes('status='),
    );
    await statusPills.getByRole('button', { name: 'Tất cả', exact: true }).click();
    await allResp;
    const sizeOneProbes = recordedRequests.filter(
      (r) => r.pathname === `${BASE_ADMIN}/cap-quyen` && r.search.includes('size=1'),
    );
    assert.equal(sizeOneProbes.length, 0, 'Tab 1 must NOT send extra size=1 count probes');

    // Verify Tab 1 module filter shows ONLY real active V66 modules (CTSV + DRL), 0 empty out-of-scope modules
    const filterModuleValues = await moduleFilterSelect
      .locator('option')
      .evaluateAll((opts) => opts.map((o) => o.value));
    assert.deepEqual(filterModuleValues, ['', 'CTSV', 'DRL'], 'Tab 1 filter must only list populated catalog modules');

    // Verify 4-tab bar has zero vertical scrollbar overflow
    const tabOverflowY = await page
      .getByRole('tablist', { name: 'Bốn chức năng quản trị phân quyền 3 cấp' })
      .evaluate((el) => el.scrollHeight - el.clientHeight);
    assert.ok(tabOverflowY <= 0, `Tab bar must not show vertical scrollbar (delta=${tabOverflowY}px)`);

    // Create a second direct role (pho_truong_phong / DRL) for user #10 (who already has cv_ctsv / DRL)
    await page.getByRole('button', { name: 'Cấp quyền mới', exact: true }).click();
    const dialog = page.locator('dialog[open]');
    await waitVisible(dialog);
    // The role comes first; the active-only picker still excludes disabled user #12.
    assert.equal(await dialog.getByLabel('Vai trò', { exact: true }).inputValue(), '');
    const createModSelect = dialog.getByLabel('Phân hệ áp dụng');
    assert.equal(await createModSelect.isDisabled(), true);
    assert.equal(await createModSelect.locator('option:checked').innerText(), 'Chọn vai trò trước');
    await dialog.getByLabel('Vai trò', { exact: true }).selectOption('admin_ctsv');
    await waitVisible(dialog.getByRole('button', { name: /Trần Văn Chưa Có Hồ Sơ CB/ }));
    assert.equal(await dialog.getByRole('button', { name: /Tài Khoản Đang Khóa/ }).count(), 0, 'Inactive user must be excluded from grant creation');
    await dialog.getByRole('button', { name: /Trần Văn Chưa Có Hồ Sơ CB/ }).click();
    await dialog.getByLabel('Vai trò', { exact: true }).selectOption('cv_ctsv');
    await waitVisible(dialog.getByText(/Tài khoản chưa gắn hồ sơ cán bộ/));
    assert.equal(await createModSelect.isEnabled(), true);
    assert.equal(await createModSelect.inputValue(), '');
    assert.equal(await dialog.getByRole('button', { name: 'Xác nhận cấp quyền' }).isDisabled(), true);
    assert.equal(recordedRequests.filter((r) => r.pathname.includes('/vai-tro/cv_ctsv/phan-he/')).length, 0);
    assert.deepEqual(
      await createModSelect.locator('option').evaluateAll((opts) => opts.map((o) => o.value)),
      ['', 'DRL'],
      'CreateGrantModal must only list populated subsystem modules for cv_ctsv',
    );
    await createModSelect.selectOption('DRL');
    await dialog.getByRole('button', { name: 'Đổi người', exact: true }).click();
    await dialog.getByRole('button', { name: /Nguyễn Thị Chuyên Viên/ }).click();
    assert.equal(await createModSelect.inputValue(), 'DRL');
    await openPermissionOptions(dialog);
    await waitVisible(dialog.getByText('Đối soát ký số'));
    await waitVisible(dialog.getByText(/Đã chọn 3\/3 · 1 đang tắt toàn hệ thống/));
    await dialog.locator('summary').filter({ hasText: 'Đối chiếu thời hạn' }).click();
    await waitVisible(dialog.getByText(/Thời hạn chồng lấn/));
    await waitVisible(dialog.getByText('drl.signing.reconcile'));
    if (screenshotDir) {
      await page.screenshot({ path: `${screenshotDir}/authz07-create-grant-modal.png`, fullPage: false });
    }
    const immediate = dialog.getByLabel('Có hiệu lực ngay');
    const start = dialog.getByLabel('Bắt đầu hiệu lực');
    await immediate.uncheck();
    await start.fill('2030-05-01T14:30');
    await immediate.check();
    assert.equal(await start.inputValue(), '');
    await immediate.uncheck();
    assert.equal(await start.inputValue(), '2030-05-01T14:30');
    await immediate.check();
    // Uncheck drl.signing.reconcile (atomic DENY) and attempt overlap on existing cv_ctsv/DRL
    await dialog.getByRole('checkbox', { name: /drl\.signing\.reconcile/ }).uncheck();
    await dialog.getByLabel(/Lý do cấp quyền/).fill('Kiểm thử chồng khoảng và bỏ tích');
    await dialog.getByRole('button', { name: 'Xác nhận cấp quyền', exact: true }).click();
    await waitVisible(dialog.getByText(/Không thể tạo bản cấp quyền/));
    const conflict = dialog.getByText(/Khoảng thời gian cấp quyền bị chồng lấn/);
    await waitVisible(conflict);
    assert.ok(await conflict.evaluate((el) => {
      const rect = el.getBoundingClientRect();
      return el.contains(document.elementFromPoint(rect.left + 5, rect.top + 5));
    }), 'Conflict should be in view despite scrolling to the bottom');
    // Form state must be preserved on 409
    assert.equal(await dialog.getByLabel(/Lý do cấp quyền/).inputValue(), 'Kiểm thử chồng khoảng và bỏ tích');

    // DRL has no vice rector template. Changing roles always resets the subsystem.
    await dialog.getByLabel('Vai trò', { exact: true }).selectOption('pho_hieu_truong');
    assert.equal(await createModSelect.inputValue(), '');
    await createModSelect.selectOption('DRL');
    await waitVisible(dialog.getByText(/Vai trò này chưa có mẫu trong phân hệ đã chọn/));
    assert.equal(await dialog.getByRole('button', { name: 'Xác nhận cấp quyền' }).isDisabled(), true);

    // A second role is allowed up to the start of the already scheduled grant.
    await dialog.getByLabel('Vai trò', { exact: true }).selectOption('pho_truong_phong');
    assert.equal(await createModSelect.inputValue(), '');
    await createModSelect.selectOption('DRL');
    await dialog.getByLabel('Không giới hạn thời gian').uncheck();
    await dialog.getByLabel('Kết thúc hiệu lực').fill(toLocalDateTimeInput(scheduled.effectiveFrom));
    await dialog.getByRole('button', { name: 'Xác nhận cấp quyền', exact: true }).click();
    await waitVisible(page.getByText(/Đã cấp quyền Phó Trưởng phòng/));

    const postReqs = recordedRequests.filter((r) => r.method === 'POST' && r.pathname === `${BASE_ADMIN}/cap-quyen`);
    assert.equal(postReqs.length, 2);
    assert.deepEqual(postReqs[0].body.deniedPermissionCodes, ['drl.signing.reconcile']);
    assert.deepEqual(postReqs[1].body.deniedPermissionCodes, []);
    assert.equal(postReqs[1].body.moduleCode, 'DRL');

    // Re-create exact 2-bound match against grant #101 (timezone-portable!) -> reused: true banner
    await page.getByRole('button', { name: 'Cấp quyền mới', exact: true }).click();
    await waitVisible(dialog);
    await dialog.getByLabel('Vai trò', { exact: true }).selectOption('cv_ctsv');
    await createModSelect.selectOption('DRL');
    await dialog.getByRole('button', { name: /Nguyễn Thị Chuyên Viên/ }).click();
    assert.equal(await dialog.getByLabel('Phân hệ áp dụng').inputValue(), 'DRL');
    await dialog.getByLabel('Có hiệu lực ngay').uncheck();
    await dialog.getByLabel('Bắt đầu hiệu lực').fill(toLocalDateTimeInput('2026-10-01T00:00:00Z'));
    await dialog.getByLabel('Không giới hạn thời gian').uncheck();
    await dialog.getByLabel('Kết thúc hiệu lực').fill(toLocalDateTimeInput('2027-06-30T00:00:00Z'));
    await dialog.getByLabel(/Lý do cấp quyền/).fill('Cấp lại trùng nguyên 2 mốc thời gian');
    await dialog.getByRole('button', { name: 'Xác nhận cấp quyền', exact: true }).click();
    await waitVisible(page.getByText(/Đã dùng lại bản cấp quyền hiện có #101/));
  });

  // B03: Tab 1 detail modal — 3 statuses, clearEffectiveTo, 412 ETag reload, DENY toggle, locked admin_ctsv, self-lockout, effective modal
  let forceDeny412Once = true;
  await runCase(
    'AUTHZ07-B03-tab1-detail-3-statuses-deny-etag-conflict',
    {
      hooks: {
        onRequest: ({ method, pathname }) => {
          if (forceDeny412Once && method === 'PUT' && pathname === `${BASE_ADMIN}/cap-quyen/101/ngoai-le-chan`) {
            forceDeny412Once = false;
            return { status: 412, json: { errorCode: 'ETAG_MISMATCH', authzAction: 'NONE' } };
          }
          return null;
        },
      },
    },
    async ({ page, recordedRequests, login }) => {
      await login(grantsView);
      const inspector = page.locator('aside[aria-label*="Chi tiết và thao tác nhanh"]');
      // On-Demand Inspector MUST be closed by default (0 GET /cap-quyen/{id} before click)
      assert.equal(await inspector.count(), 0);
      assert.equal(
        recordedRequests.filter((r) => r.method === 'GET' && r.pathname.startsWith(`${BASE_ADMIN}/cap-quyen/`)).length,
        0,
        'Must not lazy-load grant detail before clicking a row',
      );

      // 1) ACTIVE grant #101 -> click row opens On-Demand Inspector -> open Detail modal
      const row101 = page.locator('tbody tr', { hasText: 'Chuyên viên CTSV' }).filter({ hasText: 'Đang hiệu lực' });
      await row101.click();
      await waitVisible(inspector);
      await waitVisible(inspector.getByText('Đối soát ký số'));
      await inspector.getByRole('button', { name: 'Gia hạn', exact: true }).click();
      const detailDialog = page.locator('dialog[open]').first();
      await waitVisible(detailDialog);
      assert.equal(await detailDialog.getByLabel('Bắt đầu hiệu lực').count(), 0, 'ACTIVE effectiveFrom must remain read-only');
      assert.equal(await detailDialog.getByRole('button', { name: 'Lưu điều chỉnh' }).count(), 0);

      // Toggle clearEffectiveTo -> PATCH keeps DENY
      await detailDialog.getByLabel(/Không giới hạn thời gian/).check();
      assert.equal(await detailDialog.getByLabel('Kết thúc hiệu lực').isDisabled(), true);
      await detailDialog.getByLabel(/Lý do thực hiện/).fill('Gia hạn vô thời hạn giữ DENY');
      await detailDialog.getByRole('button', { name: 'Lưu thời hạn', exact: true }).click();
      assert.equal(await page.locator('dialog[open]').count(), 1);
      await waitVisible(detailDialog.getByText(/Đã lưu thay đổi bản cấp quyền thành công/));

      await detailDialog.getByRole('button', { name: 'Đóng', exact: true }).click();
      await inspector.getByRole('button', { name: 'Điều chỉnh quyền' }).click();
      await waitVisible(detailDialog.getByText('drl.legacy.old'));
      assert.equal(await detailDialog.getByLabel('Bắt đầu hiệu lực').count(), 0);
      // Re-tick drl.signing.reconcile -> 412 first -> click Tải lại bản mới nhất -> re-submit succeeds (preserving drl.legacy.old!)
      const reconcile = detailDialog.getByRole('checkbox', { name: /drl\.signing\.reconcile/ });
      await reconcile.check();
      await detailDialog.getByLabel(/Lý do thực hiện/).fill('Khôi phục quyền đối soát ký số');
      await detailDialog.getByRole('button', { name: 'Lưu điều chỉnh', exact: true }).click();
      const freshGrant = page.waitForResponse(r=>r.request().method()==='GET' && r.url().endsWith('/cap-quyen/101'));
      await detailDialog.getByRole('button', { name: 'Tải lại bản mới nhất', exact: true }).click();
      await (await freshGrant).finished();
      await waitVisible(reconcile);
      assert.equal(await reconcile.isChecked(), true, 'Keep the requested exception change after the reload');
      assert.equal(await detailDialog.getByLabel(/Lý do thực hiện/).inputValue(), 'Khôi phục quyền đối soát ký số');
      await detailDialog.getByRole('button', { name: 'Lưu điều chỉnh', exact: true }).click();
      await waitVisible(detailDialog.getByText(/Đã lưu thay đổi bản cấp quyền thành công/));
      await detailDialog.getByRole('button', { name: 'Đóng', exact: true }).click();

      // Verify PUT /ngoai-le-chan preserved inactiveDeniedPermissions (drl.legacy.old) AND parent table synced
      const denyPuts = recordedRequests.filter((r) => r.method === 'PUT' && r.pathname === `${BASE_ADMIN}/cap-quyen/101/ngoai-le-chan`);
      assert.deepEqual(denyPuts[denyPuts.length - 1].body.deniedPermissionCodes, ['drl.legacy.old']);
      await waitVisible(row101.getByText(/Đến: Không giới hạn/));
      await waitVisible(row101.getByText('−1 quyền'));

      // 2) SCHEDULED grant #102 -> verify SCHEDULED Inspector actions -> cancel schedule -> parent row updates
      const row102 = page.locator('tbody tr', { hasText: 'Phó Trưởng phòng CTSV' });
      await row102.click();
      await waitVisible(inspector.getByText('Phó Trưởng phòng CTSV'));
      await waitVisible(inspector.getByRole('button', { name: 'Hủy lịch cấp', exact: true }));
      await inspector.getByRole('button', { name: 'Đổi lịch cấp', exact: true }).click();
      await waitVisible(detailDialog.getByText(/Chưa tới thời gian hiệu lực/));
      assert.equal(await detailDialog.getByLabel('Bắt đầu hiệu lực').isDisabled(), false, 'SCHEDULED effectiveFrom must be editable');
      await detailDialog.getByRole('button', { name: 'Đóng', exact: true }).click();
      await inspector.getByRole('button', { name: 'Hủy lịch cấp', exact: true }).click();
      assert.equal(await page.locator('dialog[open]').count(), 1);
      const confirmDialog = page.locator('dialog[open]').last();
      await confirmDialog.getByLabel(/Lý do thực hiện/).fill('Hủy lịch cấp không còn nhu cầu');
      await confirmDialog.getByRole('button', { name: 'Hủy lịch cấp', exact: true }).click();
      await waitVisible(row102.getByText('Đã kết thúc'));
      await inspector.getByRole('button', { name: 'Xem chi tiết', exact: true }).click();
      await waitVisible(detailDialog.getByText(/Lượt cấp đã kết thúc · Chỉ đọc toàn phần/));
      // Pressing Escape while both <dialog> and SideInspector are open must close ONLY <dialog> and keep SideInspector open
      await page.keyboard.press('Escape');
      assert.equal(await page.locator('dialog[open]').count(), 0, '1st Escape must close GrantDetailModal');
      assert.equal(await inspector.count(), 1, '1st Escape must keep SideInspector open');
      await waitVisible(row102.getByText('Đã kết thúc'));

      // 3) ENDED grant #103 (historical DRL grant) -> single read-only action in Inspector
      const row103 = page.locator('tbody tr', { hasText: 'Chuyên viên CTSV' }).filter({ hasText: 'Đã kết thúc' });
      await row103.click();
      assert.equal(await inspector.getByRole('button', { name: 'Chi tiết bản cấp', exact: true }).count(), 0);
      await inspector.getByRole('button', { name: 'Xem chi tiết', exact: true }).click();
      await waitVisible(detailDialog.getByText(/Lượt cấp đã kết thúc không thể mở lại/));
      assert.equal(await detailDialog.getByRole('button', { name: 'Thu hồi quyền' }).count(), 0);
      await detailDialog.getByRole('button', { name: 'Đóng', exact: true }).click();

      // 4) admin_ctsv grant #100 -> ctsv.roles.manage locked & self-lockout 409 explained cleanly
      const row100 = page.locator('tbody tr', { hasText: 'Quản trị CTSV Gốc' });
      await row100.click();
      await waitVisible(inspector.getByText('Quản trị CTSV Gốc'));
      await inspector.getByRole('button', { name: 'Điều chỉnh quyền', exact: true }).click();
      assert.equal(await detailDialog.getByRole('checkbox', { name: /ctsv\.roles\.manage/ }).isDisabled(), true);
      await detailDialog.getByRole('button', { name: 'Đóng', exact: true }).click();
      await inspector.getByRole('button', { name: 'Thu hồi quyền', exact: true }).click();
      await confirmDialog.getByLabel(/Lý do thực hiện/).fill('Thử tự thu hồi quyền quản trị');
      await confirmDialog.getByRole('button', { name: 'Thu hồi quyền', exact: true }).click();
      await waitVisible(confirmDialog.getByText(/Không thể tự thu hồi hoặc tự khóa quyền quản trị của chính bạn/));
      await confirmDialog.getByRole('button', { name: 'Hủy', exact: true }).click();
      // 5) Account inspector from a grant
      await row101.click();
      await inspector.getByRole('button', { name: 'Quyền của người này' }).click();
      const person = page.locator('aside[aria-label="Quyền trực tiếp của người dùng"]');
      await person.getByText('Quyền hiệu lực theo phân hệ', { exact: true }).click();
      await waitVisible(person.getByText('Quản lý đợt', { exact: true }));
      await page.keyboard.press('Escape');
    },
  );

  // B04: 1,001st Auth account, UUID handoff, completion, first attachment, L1 conflict preservation.
  await runCase(
    'AUTHZ07-B04-l1a-hasnext-auth-handoff-complete-edit',
    {},
    async ({ page, login, fixtures, recordedRequests }) => {
      await login('/quan-tri/phan-quyen');
      assert.equal(await page.getByRole('button', { name: 'Kích hoạt CTSV' }).count(), 0);
      while (fixtures.unactivatedAccounts.length < 1000) {
        const n = fixtures.unactivatedAccounts.length;
        fixtures.unactivatedAccounts.push({
          accountId: `11111111-1111-4111-8111-${String(n).padStart(12, '0')}`,
          username: `bulk.${n}`,
          active: true,
          ctsvAccess: true,
          verifiedProfileLinks: [],
        });
      }
      await page.goto(origin + '/quan-tri/nguoi-dung?tab=system');
      await waitVisible(page.getByText('pending.p1.01', { exact: true }));
      await page.getByRole('button', { name: 'Trang sau', exact: true }).click();
      await waitVisible(page.getByText('bulk.25', { exact: true }));
      assert.ok(recordedRequests.some((r) => r.pathname.endsWith('/nguoi-dung') && r.search.includes('page=1')));
      await page.goto(origin + '/quan-tri/tai-khoan');
      await waitVisible(page.getByRole('heading', { name: 'Quản trị tài khoản', exact: true }));
      assert.equal(
        await page.locator('main#ctsv-main').getAttribute('data-content-skin'),
        'editorial',
        'AuthAdminPage must run under editorial skin',
      );
      await page.getByRole('button', { name: 'Tạo tài khoản', exact: true }).click();
      const createAccDialog = page.locator('dialog[open]').last();
      await waitVisible(createAccDialog);
      await createAccDialog.getByLabel('Tên đăng nhập', { exact: true }).fill('cv.moi.2026');
      await createAccDialog.getByLabel('Mật khẩu', { exact: true }).fill('MatKhauAnToan123!');
      await createAccDialog.getByRole('button', { name: 'Tạo tài khoản', exact: true }).click();
      const authInspector = page.locator('aside[aria-label*="Chi tiết tài khoản"]');
      await waitVisible(authInspector);
      await waitVisible(authInspector.getByRole('button', { name: 'Mở trong Quản lý người dùng', exact: true }));
      if (screenshotDir) {
        await page.screenshot({ path: `${screenshotDir}/authz07-auth-accounts.png`, fullPage: false });
      }
      await authInspector.getByRole('button', { name: 'Mở trong Quản lý người dùng', exact: true }).click();

      // The handoff must target the exact account without walking the directory.
      const activateDialog = page.locator('dialog[open]').last();
      const userInspector = page.locator('aside[aria-label="Chi tiết tài khoản"]');
      await waitVisible(userInspector.getByText('cv.moi.2026'));
      const exactId = fixtures.unactivatedAccounts.at(-1).accountId;
      assert.ok(recordedRequests.some((r) => r.pathname.endsWith('/tai-khoan/' + exactId)));
      assert.equal(await page.locator('dialog[open]').count(), 0);
      await userInspector.getByRole('button', { name: 'Hoàn tất', exact: true }).click();
      assert.equal(await page.locator('dialog[open]').count(), 1);
      await activateDialog.getByLabel('Họ và tên').fill('Chuyên Viên Mới');
      await activateDialog.getByLabel('Email').fill('cv.moi@dut.udn.vn');
      await activateDialog.getByLabel(/Lý do/).fill('Hoàn tất tài khoản chuyên viên mới');
      await activateDialog.getByRole('button', { name: 'Hoàn tất', exact: true }).click();
      await waitVisible(page.getByText('Hoàn tất thành công.'));
      const newRow = page.locator('tbody tr', { hasText: 'Chuyên Viên Mới' });
      await waitVisible(newRow.getByRole('link', { name: 'Đóng chi tiết' }));
      await showB1Tools(userInspector, 'danh tính ctsv');
      await page.getByRole('button', { name: 'Sửa danh tính' }).click();
      const editDialog = page.locator('dialog[open]').last();
      await waitVisible(editDialog.getByText(/Đã gắn Cán bộ #301/));
      await editDialog.getByLabel('Địa chỉ email').fill('duplicate@dut.udn.vn');
      await editDialog.getByLabel(/Lý do cập nhật/).fill('Thử đổi email trùng lặp');
      await editDialog.getByRole('button', { name: 'Lưu thay đổi', exact: true }).click();
      await waitVisible(editDialog.getByText(/Địa chỉ email này đã được sử dụng bởi người dùng CTSV khác/));
      assert.equal(await editDialog.getByLabel('Địa chỉ email').inputValue(), 'duplicate@dut.udn.vn');

      assert.ok(await editDialog.getByRole('button', { name: 'Lưu thay đổi' }).isDisabled());
      await editDialog.getByRole('button', { name: 'Tải lại bản mới nhất' }).click();
      await waitVisible(editDialog.getByLabel('Địa chỉ email'));
      assert.equal(await editDialog.getByLabel('Địa chỉ email').inputValue(), 'duplicate@dut.udn.vn');
      await editDialog.getByLabel('Địa chỉ email').fill('cv.moi.updated@dut.udn.vn');
      await editDialog.getByLabel('Hồ sơ sinh viên').selectOption('401');
      await editDialog.getByRole('button', { name: 'Lưu thay đổi', exact: true }).click();
      await waitVisible(page.getByText('Đã cập nhật danh tính CTSV.'));
      assert.equal(fixtures.identities[0].email, 'cv.moi.updated@dut.udn.vn');
      assert.equal(fixtures.identities[0].studentId, '401');
      await waitVisible(newRow.getByRole('link', { name: 'Đóng chi tiết' }));
      await waitVisible(page.getByText('cv.moi.updated@dut.udn.vn'));
      const before = recordedRequests.filter((r) => r.method === 'POST' && r.pathname.endsWith('/hoan-tat')).length;
      await page.goto(
        origin + '/quan-tri/phan-quyen?tab=grants&activateAccountId=11111111-1111-4111-8111-111111111201',
      );
      await waitVisible(userInspector.getByText('Chưa cấp', { exact: true }));
      assert.equal(await userInspector.count(), 1);
      assert.equal(await page.locator('dialog[open]').count(), 0);
      assert.equal(
        recordedRequests.filter((r) => r.method === 'POST' && r.pathname.endsWith('/hoan-tat')).length,
        before,
      );
    },
  );

  // B05: Tab 2 2D Matrix on real V66 catalog (CTSV + DRL ONLY — zero empty out-of-scope modules!),
  // protected/locked badges, accordion under search, composite ETag + 412 reload + save
  let forceDrl412Once = true;
  await runCase(
    'AUTHZ07-B05-tab2-2d-matrix-v66-ctsv-drl-only-and-412-reload',
    {
      hooks: {
        onRequest: ({ method, pathname, headers }) => {
          if (method === 'PUT' && pathname === `${BASE_ADMIN}/vai-tro/cv_ctsv/phan-he/DRL/quyen`) {
            assert.notEqual(headers['if-match'], '"role-cv_ctsv-v1"', 'MUST send composite template ETag, NEVER role.etag');
            if (forceDrl412Once) {
              forceDrl412Once = false;
              return { status: 412, json: { errorCode: 'ETAG_MISMATCH', authzAction: 'NONE' } };
            }
          }
          return null;
        },
      },
    },
    async ({ page, recordedRequests, login }) => {
      await login('/quan-tri/phan-quyen');
      // Keyboard ArrowRight twice in a row (Tab 1 -> Tab 2 -> Tab 3) keeps focus inside tablist, then ArrowLeft -> Tab 2
      const tab1 = page.getByRole('tab', { name: /1\. Cấp quyền/ });
      await tab1.focus();
      await page.keyboard.press('ArrowRight');
      const tab2 = page.getByRole('tab', { name: /2\. Ma trận quyền/ });
      assert.equal(await tab2.getAttribute('aria-selected'), 'true');
      await page.keyboard.press('ArrowRight');
      const tab3 = page.getByRole('tab', { name: /3\. Tắt \/ Bật khẩn cấp/ });
      assert.equal(await tab3.getAttribute('aria-selected'), 'true', '2nd ArrowRight must retain focus and advance to Tab 3');
      await page.keyboard.press('ArrowLeft');
      assert.equal(await tab2.getAttribute('aria-selected'), 'true');
      const tab2Panel = page.getByRole('tabpanel', { name: /Ma trận quyền/ });
      await waitVisible(tab2Panel.getByText('ctsv.roles.manage'));
      await waitVisible(tab2Panel.getByText('drl.record.adjust'));

      // Real V66 scope invariant: ZERO empty MGHP/HOC_BONG/SHCN groups rendered or fetched!
      for (const emptyMod of ['Miễn giảm học phí', 'Học bổng', 'Sinh hoạt chủ nhiệm']) {
        assert.equal(await tab2Panel.getByText(emptyMod).count(), 0, `Tab 2 must NOT render empty out-of-scope module "${emptyMod}"`);
      }
      const emptyModGets = recordedRequests.filter(
        (r) =>
          r.method === 'GET' &&
          /\/vai-tro\/[^/]+\/phan-he\/(MGHP|HOC_BONG|SHCN)\/quyen$/.test(r.pathname),
      );
      assert.equal(emptyModGets.length, 0, 'Tab 2 must NOT fetch empty out-of-scope modules');

      // Verify 2-level group headers + inline lock icon on admin_ctsv + locked aria-label + ZERO defaultDenied
      await waitVisible(tab2Panel.getByRole('columnheader', { name: /Cấp trực tiếp/ }));
      await waitVisible(tab2Panel.getByRole('columnheader', { name: /Theo phân công/ }));
      const adminHeader = tab2Panel.getByRole('columnheader', { name: /Quản trị hệ thống/ });
      await waitVisible(adminHeader.getByLabel('Có quyền lõi bảo vệ', { exact: true }));
      assert.equal(await tab2Panel.getByText('Chặn mặc định').count(), 0, 'Must NOT render dropped defaultDenied tag');
      await waitVisible(tab2Panel.getByText('Đang tắt khẩn cấp'));
      const lockedAdminPerm = tab2Panel.getByRole('checkbox', {
        name: /ctsv\.roles\.manage.*admin_ctsv.*Quyền bảo vệ bắt buộc/,
      });
      assert.equal(await lockedAdminPerm.isDisabled(), true);
      const usersPerm = tab2Panel.getByRole('checkbox',{name:/ctsv\.users\.manage.*admin_ctsv/});
      assert.equal(await usersPerm.isChecked(),true);
      await adminHeader.getByRole('button',{name:/Chỉnh sửa quyền/}).click();
      assert.equal(await usersPerm.isEnabled(),true);
      assert.equal(await lockedAdminPerm.isDisabled(),true);
      await usersPerm.uncheck();
      await usersPerm.check();

      // Verify accordion collapse remains responsive while searching (single-source-of-truth expandedModules!)
      const searchBox = tab2Panel.getByRole('searchbox', { name: 'Tìm tên quyền hoặc mã quyền' });
      await searchBox.fill('drl.round.read');
      const drlGroupBtn = tab2Panel.locator('table').getByRole('button', { name: /Điểm rèn luyện/ });
      assert.equal(await drlGroupBtn.getAttribute('aria-expanded'), 'true');
      await drlGroupBtn.click();
      assert.equal(await drlGroupBtn.getAttribute('aria-expanded'), 'false', 'Accordion must collapse cleanly even during search');
      await searchBox.fill('');
      await drlGroupBtn.click();
      assert.equal(await drlGroupBtn.getAttribute('aria-expanded'), 'true');

      // Enter edit mode for cv_ctsv -> check drl.round.read -> screenshot -> 412 reload -> save cleanly
      await tab2Panel.getByRole('button', { name: /Chỉnh sửa quyền vai trò Chuyên viên CTSV/ }).click();
      await tab2Panel.getByRole('checkbox', { name: /drl\.round\.read.*cv_ctsv/ }).check();
      await waitVisible(tab2Panel.getByText(/1 thay đổi chưa lưu trên 1 cặp vai trò – phân hệ/));

      if (screenshotDir) {
        await page.screenshot({ path: `${screenshotDir}/authz07-tab2-desktop.png`, fullPage: false });
      }

      await tab2Panel.getByRole('button', { name: 'Lưu ma trận (1)', exact: true }).click();
      const saveModal = page.locator('dialog[open]').last();
      await waitVisible(saveModal.getByText('Xác nhận lưu ma trận quyền vai trò'));
      await saveModal.getByLabel(/Lý do thực hiện/).fill('Bổ sung quyền xem tiến độ đợt cho chuyên viên ĐRL');
      await saveModal.getByRole('button', { name: /Xác nhận lưu \(1 cặp\)/ }).click();
      await waitVisible(saveModal.getByText(/Xung đột phiên bản dữ liệu \(412\)/));
      await saveModal.getByRole('button', { name: 'Tải lại bản mới nhất', exact: true }).click();
      await waitVisible(tab2Panel.getByText('drl.round.read'));

      await tab2Panel.getByRole('button', { name: /Chỉnh sửa quyền vai trò Chuyên viên CTSV/ }).click();
      await tab2Panel.getByRole('checkbox', { name: /drl\.round\.read.*cv_ctsv/ }).check();
      await tab2Panel.getByRole('button', { name: 'Lưu ma trận (1)', exact: true }).click();
      const saveModal2 = page.locator('dialog[open]').last();
      await saveModal2.getByLabel(/Lý do thực hiện/).fill('Lưu mẫu quyền chuyên viên ĐRL sau đồng bộ ETag');
      await saveModal2.getByRole('button', { name: /Xác nhận lưu \(1 cặp\)/ }).click();
      await waitVisible(tab2Panel.getByText(/Đã lưu cập nhật ma trận quyền cho 1 cặp vai trò – phân hệ/));
    },
  );

  // B06: Tab 3 Kill-switch Switchboard — error header recovery, 4-col role cards, ONLY populated CTSV+DRL module tabs (0 empty tabs!), 2-col perm cards
  let failPermsUntilRetry = true;
  await runCase(
    'AUTHZ07-B06-tab3-kill-switch-switchboard-protected-and-sync',
    {
      hooks: {
        onRequest: ({ method, pathname }) => {
          if (failPermsUntilRetry && method === 'GET' && pathname === `${BASE_ADMIN}/quyen`) {
            return { status: 503, json: { errorCode: 'SERVICE_UNAVAILABLE', authzAction: 'NONE' } };
          }
          return null;
        },
      },
    },
    async ({ page, login }) => {
      await login('/quan-tri/phan-quyen?tab=switches');
      await waitVisible(page.getByRole('heading', { name: 'Vai trò hệ thống', exact: true }));

      // Initial GET /quyen error MUST display "Lỗi tải" (NOT stuck on "Đang tải…") and keep "Tất cả" pressed
      const permSection = page.getByRole('region', { name: 'Công tắc khẩn cấp danh mục mã quyền' });
      await waitVisible(permSection.getByText('Lỗi tải'));
      assert.equal(await permSection.getByText('Đang tải…').count(), 0, 'Errored permission header must NOT stick on "Đang tải…"');
      const modTabs = page.getByRole('group', { name: 'Chọn phân hệ mã quyền' });
      assert.equal(await modTabs.getByRole('button', { name: /Tất cả/ }).getAttribute('aria-pressed'), 'true');
      failPermsUntilRetry = false;
      await permSection.getByRole('button', { name: 'Thử lại', exact: true }).click();
      await waitVisible(page.getByText('ctsv.sync.manage'));

      const adminRoleSwitch = page.getByRole('switch', { name: /admin_ctsv/ });
      const rolesPermSwitch = page.getByRole('switch', { name: /ctsv\.roles\.manage/ });
      const syncPermSwitch = page.getByRole('switch', { name: /ctsv\.sync\.manage/ });
      assert.equal(await adminRoleSwitch.isDisabled(), true, 'admin_ctsv role switch must be locked');
      assert.equal(await rolesPermSwitch.isDisabled(), true, 'ctsv.roles.manage switch must be locked');
      assert.equal(await syncPermSwitch.isDisabled(), false, 'ctsv.sync.manage must remain toggleable');
      assert.match(await syncPermSwitch.textContent() ?? '', /Đang bật/, 'Switch must carry explicit visible text label');

      // Module tabs must show ONLY CTSV + DRL + Tất cả (ZERO empty MGHP/HOC_BONG/SHCN tabs!)
      const tabLabels = await modTabs.getByRole('button').allTextContents();
      assert.equal(tabLabels.length, 3, `Expected exactly 3 tabs (CTSV, DRL, Tất cả), got ${tabLabels.join(', ')}`);
      for (const emptyMod of ['Miễn giảm học phí', 'Học bổng', 'Sinh hoạt chủ nhiệm']) {
        assert.equal(await modTabs.getByText(emptyMod).count(), 0, `Tab 3 must NOT render empty tab "${emptyMod}"`);
      }
      const drlModTab = modTabs.getByRole('button', { name: /Điểm rèn luyện/ });
      assert.match(await drlModTab.textContent() ?? '', /1 tắt/);

      if (screenshotDir) {
        await page.screenshot({ path: `${screenshotDir}/authz07-tab3-desktop.png`, fullPage: true });
      }

      await syncPermSwitch.click();
      const confirm = page.locator('dialog[open]').last();
      await waitVisible(confirm.getByText(/không làm mất bảng phân công các đợt/));
      await confirm.getByLabel(/Lý do thực hiện/).fill('Tạm ngưng đồng bộ khẩn cấp để bảo trì');
      await confirm.getByRole('button', { name: 'Xác nhận tắt khẩn cấp', exact: true }).click();
      await waitVisible(page.getByText(/Đã tắt khẩn cấp mã quyền ctsv\.sync\.manage/));
      assert.equal(await syncPermSwitch.getAttribute('aria-checked'), 'false');
      assert.match(await syncPermSwitch.textContent() ?? '', /Đang tắt/);

      // Switch to DRL tab and verify raw permissionCode & off status
      await drlModTab.click();
      await waitVisible(page.getByText('drl.record.adjust'));
      const adjustSwitch = page.getByRole('switch', { name: /drl\.record\.adjust/ });
      assert.equal(await adjustSwitch.getAttribute('aria-checked'), 'false');
      assert.match(await adjustSwitch.textContent() ?? '', /Đang tắt/);
    },
  );

  // B07: Tab 4 Audit log — IDENTITY filter, > 90 day block (0 server calls!), diff modal
  await runCase('AUTHZ07-B07-tab4-audit-filters-90d-and-diff', {}, async ({ page, recordedRequests, login }) => {
    await login('/quan-tri/phan-quyen?tab=audit');
    await waitVisible(page.getByText('Kích hoạt danh tính chuyên viên ĐRL'));

    // Filter IDENTITY
    await page.getByLabel('Loại đối tượng').selectOption('IDENTITY');
    await waitVisible(page.getByText('Kích hoạt danh tính chuyên viên ĐRL'));

    // > 90 days rejected on client without calling server (expand advanced filter drawer first)
    await page.getByRole('button', { name: /Người & thời gian/ }).click();
    const fromResponsePromise = page.waitForResponse(
      (res) => new URL(res.url()).pathname === `${BASE_ADMIN}/nhat-ky` && res.url().includes('from='),
    );
    await page.getByLabel('Từ thời điểm').fill('2026-01-01T00:00');
    await fromResponsePromise;
    const auditCallsBeforeOver90 = recordedRequests.filter((r) => r.pathname === `${BASE_ADMIN}/nhat-ky`).length;
    await page.getByLabel('Đến thời điểm').fill('2026-06-01T00:00');
    await waitVisible(page.getByText(/không được vượt quá 90 ngày/));
    const over90Calls = recordedRequests.filter(
      (r) => r.pathname === `${BASE_ADMIN}/nhat-ky` && r.search.includes('to='),
    );
    assert.equal(over90Calls.length, 0, 'Over-90-day range must NOT call GET /nhat-ky with both bounds');
    assert.equal(
      recordedRequests.filter((r) => r.pathname === `${BASE_ADMIN}/nhat-ky`).length,
      auditCallsBeforeOver90,
      'Setting > 90 day upper bound must not trigger any GET /nhat-ky request',
    );

    // Collapse advanced drawer, then reset via 7-day preset -> drawer MUST stay collapsed!
    await page.getByRole('button', { name: /Người & thời gian/ }).click();
    assert.equal(await page.getByLabel('Từ thời điểm').count(), 0, 'Advanced drawer must close cleanly even with date values');
    await page.getByRole('button', { name: '7 ngày', exact: true }).click();
    assert.equal(await page.getByLabel('Từ thời điểm').count(), 0, 'Quick range preset must NOT pop open advanced drawer');
    await page.getByLabel('Loại đối tượng').selectOption('');
    await waitVisible(page.getByText('Điều chỉnh ngoại lệ'));
    await page.locator('tbody tr', { hasText: 'Điều chỉnh ngoại lệ' }).click();
    const auditInspector = page.locator('aside[aria-label*="Chi tiết nhật ký phân quyền"]');
    await waitVisible(auditInspector);
    await waitVisible(auditInspector.getByText('Đối soát ký số'));
    await waitVisible(auditInspector.getByText(/Chặn riêng/));
    await auditInspector.getByText('Thông tin kỹ thuật').click();
    await waitVisible(auditInspector.getByText(/"deniedPermissionCodes"/).first());
    await waitVisible(auditInspector.getByText('corr-authz-07-2'));
    if (screenshotDir) {
      await page.screenshot({ path: `${screenshotDir}/authz07-tab4-desktop.png`, fullPage: false });
    }
    await page.keyboard.press('Escape');
    assert.equal(await auditInspector.count(), 0, 'Escape must close audit Inspector');
  });

  // B08: WCAG focus return + mobile 390x844 zero horizontal page overflow
  await runCase(
    'AUTHZ07-B08-wcag-focus-return-and-mobile-390',
    { viewport: { width: 390, height: 844 } },
    async ({ page, login }) => {
      await login('/quan-tri/phan-quyen');
      await waitVisible(page.getByRole('heading', { name: 'Phân quyền CTSV', exact: true }));
      const overflow = await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth);
      assert.ok(overflow <= 2, `Expected no horizontal page overflow on 390px mobile, got ${overflow}px`);

      if (screenshotDir) {
        await page.screenshot({ path: `${screenshotDir}/authz07-tab1-mobile390.png`, fullPage: false });
      }

      // Focus return check via keyboard Escape
      const openBtn = page.getByRole('button', { name: 'Cấp quyền mới', exact: true });
      await openBtn.focus();
      await page.keyboard.press('Enter');
      await waitVisible(page.locator('dialog[open]'));
      await page.getByLabel('Vai trò', { exact: true }).selectOption('cv_ctsv');
      await page.getByLabel('Phân hệ áp dụng', { exact: true }).selectOption('DRL');
      const search = page.getByRole('searchbox',{name:'Người nhận quyền'});
      assert.equal(await search.evaluate((el) => el.parentElement.getBoundingClientRect().height), 44);
      await page.keyboard.press('Escape');
      assert.equal(await page.locator('dialog[open]').count(), 0);
      assert.equal(await openBtn.evaluate(el=>el === document.activeElement),true);
    },
  );

  // B09: Zoom 200% equivalent viewport (960x540 CSS pixels for 1920x1080) — Tab 2 layout + Tab 1 Overlay Drawer modal semantics
  await runCase(
    'AUTHZ07-B09-wcag-zoom-200-layout',
    { viewport: { width: 960, height: 540 } },
    async ({ page, login }) => {
      await login('/quan-tri/phan-quyen?tab=templates');
      await waitVisible(page.getByRole('region', { name: 'Bảng ma trận quyền theo vai trò' }));
      const overflow = await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth);
      assert.ok(overflow <= 2, `Expected no horizontal page overflow at 200% zoom viewport (960px), got ${overflow}px`);
      if (screenshotDir) {
        await page.screenshot({ path: `${screenshotDir}/authz07-tab2-zoom200.png`, fullPage: false });
      }

      // Switch to Tab 1 at 960x540 (<1440px): SideInspector opens as accessible Overlay Drawer dialog
      await page.getByRole('tab', { name: /1\. Cấp quyền/ }).click();
      await page.getByRole('row').filter({ hasText: 'Nguyễn Thị Chuyên Viên' })
        .getByRole('button', { name: 'Xem quyền', exact: true }).click();
      const overlayInspector = page.locator('aside[role="dialog"][aria-modal="true"]');
      await waitVisible(overlayInspector);
      await overlayInspector.getByText('Quyền hiệu lực theo phân hệ', { exact: true }).click();
      await waitVisible(overlayInspector.getByText('Quản lý đợt'));
      const drawerOverflow = await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth);
      assert.ok(drawerOverflow <= 2, `Overlay drawer at 960px must not overflow horizontally, got ${drawerOverflow}px`);
      await page.keyboard.press('Escape');
      assert.equal(await overlayInspector.count(), 0, 'Escape must close Overlay Drawer');
    },
  );

  // B10: Framework extensibility proof (generic synthetic 3rd subsystem EXT_DEMO — NOT fake MGHP/HOC_BONG/SHCN!):
  // verifies zero-edit auto-discovery in Tab 2/Tab 3, lazy-load on 3rd group, concurrent PUT #2 guard, and partial-save Hủy + reopen
  let mutateExtConcurrentlyOnce = true;
  let forceExt503Once = true;
  await runCase(
    'AUTHZ07-B10-extensibility-3rd-module-lazy-load-and-rowversion-guard',
    {
      extraSubsystem: 'EXT_DEMO',
      hooks: {
        onRequest: ({ method, pathname, fixtures }) => {
          if (method === 'PUT' && pathname === `${BASE_ADMIN}/vai-tro/cv_ctsv/phan-he/DRL/quyen`) {
            if (mutateExtConcurrentlyOnce) {
              mutateExtConcurrentlyOnce = false;
              const extTpl = fixtures.templates.get('cv_ctsv:EXT_DEMO');
              if (extTpl) {
                extTpl.permissions = extTpl.permissions.map((p) =>
                  p.permissionCode === 'ext.round.manage' ? { ...p, granted: false } : p,
                );
                extTpl.rev += 1;
              }
            }
          }
          if (method === 'PUT' && pathname === `${BASE_ADMIN}/vai-tro/cv_ctsv/phan-he/EXT_DEMO/quyen`) {
            if (forceExt503Once) {
              forceExt503Once = false;
              return { status: 503, json: { errorCode: 'SERVICE_UNAVAILABLE', authzAction: 'NONE' } };
            }
          }
          return null;
        },
      },
    },
    async ({ page, recordedRequests, login }) => {
      await login('/quan-tri/phan-quyen?tab=templates');
      await waitVisible(page.getByText('ctsv.roles.manage'));
      await waitVisible(page.getByText('drl.record.adjust'));

      // EXT_DEMO (3rd module) auto-discovered collapsed ("Mở để tải") with 0 initial GETs
      const extGroupBtn = page.locator('table').getByRole('button', { name: /EXT_DEMO/ });
      await waitVisible(extGroupBtn);
      assert.equal(await extGroupBtn.getAttribute('aria-expanded'), 'false');
      assert.equal(
        recordedRequests.filter((r) => r.method === 'GET' && r.pathname.includes('/phan-he/EXT_DEMO/')).length,
        0,
        '3rd populated module must NOT be fetched until expanded',
      );

      // Expand EXT_DEMO -> triggers lazy-load on demand
      const extResp = page.waitForResponse((res) => res.url().includes('/vai-tro/cv_ctsv/phan-he/EXT_DEMO/quyen'));
      await extGroupBtn.click();
      await extResp;
      await waitVisible(page.getByText('ext.decision.manage'));

      // Batch #1: edit DRL + EXT_DEMO on same role cv_ctsv -> concurrent external mutation on EXT_DEMO aborts PUT #2 with 0 PUTs + pair-specific 412 detail
      await page.getByRole('button', { name: /Chỉnh sửa quyền vai trò Chuyên viên CTSV/ }).click();
      await page.getByRole('checkbox', { name: /drl\.round\.read.*cv_ctsv/ }).check();
      await page.getByRole('checkbox', { name: /ext\.decision\.manage.*cv_ctsv/ }).check();
      await page.getByRole('button', { name: 'Lưu ma trận (2)', exact: true }).click();
      const saveModal = page.locator('dialog[open]').last();
      await saveModal.getByLabel(/Lý do thực hiện/).fill('Kiểm tra chặn ghi đè đồng thời trên phân hệ mở rộng');
      await saveModal.getByRole('button', { name: /Xác nhận lưu \(2 cặp\)/ }).click();
      await waitVisible(saveModal.getByText(/Xung đột phiên bản dữ liệu \(412\)/));
      await waitVisible(saveModal.getByText(/Mẫu quyền Chuyên viên CTSV \(EXT_DEMO\) đã thay đổi từ phiên khác/));
      assert.equal(
        recordedRequests.filter((r) => r.method === 'PUT' && r.pathname.includes('/phan-he/EXT_DEMO/')).length,
        0,
        'Concurrent external edit on EXT_DEMO MUST abort with 0 PUTs sent',
      );
      await saveModal.getByRole('button', { name: 'Tải lại bản mới nhất', exact: true }).click();
      await waitVisible(page.getByText('ext.decision.manage'));

      // Batch #2: partial save (DRL succeeds -> bumps rowversion rv3; EXT_DEMO hits 503 -> Hủy -> reopen modal -> lifted bumpedRoleCodes succeeds with rv3!)
      await page.getByRole('button', { name: /Chỉnh sửa quyền vai trò Chuyên viên CTSV/ }).click();
      await page.getByRole('checkbox', { name: /drl\.round\.read.*cv_ctsv/ }).uncheck();
      await page.getByRole('checkbox', { name: /ext\.decision\.manage.*cv_ctsv/ }).check();
      await page.getByRole('button', { name: 'Lưu ma trận (2)', exact: true }).click();
      const saveModal2 = page.locator('dialog[open]').last();
      await saveModal2.getByLabel(/Lý do thực hiện/).fill('Kiểm tra lưu từng phần khi gặp lỗi mạng tạm thời');
      await saveModal2.getByRole('button', { name: /Xác nhận lưu \(2 cặp\)/ }).click();
      await waitVisible(saveModal2.getByText(/Đã lưu thành công 1 cặp trước đó/));
      await saveModal2.getByRole('button', { name: 'Hủy', exact: true }).click();

      await waitVisible(page.getByRole('button', { name: 'Lưu ma trận (1)', exact: true }));
      await page.getByRole('button', { name: 'Lưu ma trận (1)', exact: true }).click();
      const saveModal3 = page.locator('dialog[open]').last();
      await saveModal3.getByLabel(/Lý do thực hiện/).fill('Lưu tiếp phân hệ EXT_DEMO sau khi mở lại modal');
      await saveModal3.getByRole('button', { name: /Xác nhận lưu \(1 cặp\)/ }).click();
      await waitVisible(page.getByText(/Đã lưu cập nhật ma trận quyền cho 1 cặp vai trò – phân hệ/));

      const extPuts = recordedRequests.filter(
        (r) => r.method === 'PUT' && r.pathname === `${BASE_ADMIN}/vai-tro/cv_ctsv/phan-he/EXT_DEMO/quyen`,
      );
      assert.equal(extPuts.length, 2, 'Expected 1 transient 503 + 1 successful resumed PUT for EXT_DEMO');
      assert.match(extPuts[1].headers['if-match'] ?? '', /_rv3_/, 'Resumed PUT #2 MUST use fresh post-bump composite ETag (rv3)');

      // Tab 3 also auto-discovers EXT_DEMO tab with 0 FE edits
      await page.getByRole('tab', { name: /3\. Tắt \/ Bật khẩn cấp/ }).click();
      const tab3Panel = page.getByRole('tabpanel', { name: /Tắt \/ Bật khẩn cấp/ });
      const modTabs = tab3Panel.getByRole('group', { name: 'Chọn phân hệ mã quyền' });
      await modTabs.getByRole('button', { name: /EXT_DEMO/ }).click();
      await waitVisible(tab3Panel.getByText('ext.decision.manage'));
    },
  );

  // B11: Editorial AuthAdminPage full coverage — interactive row, locked account role revoke via /phan-quyen?accountId=,
  //      412 VERSION_CONFLICT recovery, reset password 204, verified source profile links, Danh mục quyền Auth roleFunctions,
  //      and 960x540 / 390x844 responsive 0px overflow.
  let forceAuth412Once = true;
  await runCase(
    'AUTHZ07-B11-auth-admin-modals-locked-roles-412-rbac-responsive',
    {
      hooks: {
        onRequest: ({ method, pathname }) => {
          if (forceAuth412Once && method === 'DELETE' && pathname.includes('/vai-tro/1')) {
            forceAuth412Once = false;
            return {
              status: 412,
              json: { code: 'VERSION_CONFLICT', detail: 'Tài khoản vừa thay đổi ở phiên khác.' },
            };
          }
          return null;
        },
      },
    },
    async ({ page, recordedRequests, login }) => {
      await login('/quan-tri/tai-khoan');
      await waitVisible(page.getByRole('heading', { name: 'Quản trị tài khoản', exact: true }));
      const targetRow = page.locator('tbody tr', { hasText: 'pending.p1.01' }).first();
      await waitVisible(targetRow);
      // Verify tableRowInteractive class applies cursor: pointer (catches tableRowClickable typo!)
      const rowCursor = await targetRow.evaluate((el) => getComputedStyle(el).cursor);
      assert.equal(rowCursor, 'pointer', `Expected pointer cursor on interactive row, got ${rowCursor}`);

      await targetRow.click();
      const inspector = page.locator('aside[aria-label*="Chi tiết tài khoản"]');
      await waitVisible(inspector);
      await showB1Tools(inspector, 'đăng nhập');
      await waitVisible(inspector.getByText('Người dùng CTSV'));

      // 1. Lock account -> Inspector displays locked note -> Roles modal STILL shows & revokes DB-assigned role!
      await inspector.getByRole('button', { name: 'Khóa tài khoản', exact: true }).click();
      const lockDialog = page.locator('dialog[open]').last();
      await lockDialog.getByRole('button', { name: 'Xác nhận khóa', exact: true }).click();
      await waitVisible(lockDialog.getByText(/Vui lòng nhập lý do/));
      await lockDialog.getByLabel('Lý do thay đổi trạng thái').fill('Khóa tạm để thu hồi vai trò');
      await lockDialog.getByRole('button', { name: 'Xác nhận khóa', exact: true }).click();
      await waitVisible(inspector.getByText(/tạm ngừng hiệu lực do tài khoản bị khóa/));

      // Open Quản lý vai trò on the LOCKED account -> must call GET /phan-quyen?accountId=...
      await showB1Tools(inspector, 'đăng nhập');
      await inspector.getByRole('button', { name: 'Quản lý vai trò', exact: true }).click();
      const rolesDialog = page.locator('dialog[open]').last();
      await waitVisible(rolesDialog.getByText('Vai trò đang gán (1)'));
      await waitVisible(rolesDialog.getByText('Người dùng CTSV'));
      const rbacWithAccountId = recordedRequests.filter(
        (r) => r.pathname === '/api/xac-thuc/phan-quyen' && r.search.includes('accountId='),
      );
      assert.ok(rbacWithAccountId.length >= 1, 'AccountRolesModal MUST query /phan-quyen?accountId=...');

      // First DELETE hits 412 VERSION_CONFLICT -> reload -> second DELETE succeeds!
      await rolesDialog.getByRole('button', { name: 'Thu hồi', exact: true }).click();
      await rolesDialog.getByRole('button', { name: 'Xác nhận thu hồi', exact: true }).click();
      await waitVisible(rolesDialog.getByText(/Xung đột phiên bản dữ liệu \(412\)/));
      await rolesDialog.getByRole('button', { name: 'Tải lại bản mới nhất', exact: true }).click();
      await waitVisible(rolesDialog.getByText('Người dùng CTSV'));
      await rolesDialog.getByRole('button', { name: 'Thu hồi', exact: true }).click();
      await rolesDialog.getByRole('button', { name: 'Xác nhận thu hồi', exact: true }).click();
      await waitVisible(rolesDialog.getByText(/Đã thu hồi vai trò Người dùng CTSV/));
      await waitVisible(rolesDialog.getByText('Vai trò đang gán (0)'));
      await rolesDialog.getByRole('button', { name: 'Đóng', exact: true }).click();

      // 2. Reset password modal (blank password blocked + valid 204 keeps ETag)
      await showB1Tools(inspector, 'đăng nhập');
      await inspector.getByRole('button', { name: 'Đặt lại mật khẩu', exact: true }).click();
      const resetDialog = page.locator('dialog[open]').last();
      await resetDialog.getByLabel('Mật khẩu mới').fill('   ');
      await resetDialog.getByRole('button', { name: 'Đặt lại mật khẩu', exact: true }).click();
      await waitVisible(
        resetDialog.getByRole('alert').filter({ hasText: 'Nhập từ 1 đến 1.024 ký tự Unicode, gồm ít nhất một ký tự khác khoảng trắng.' }),
      );
      await resetDialog.getByLabel('Mật khẩu mới').fill('short');
      await resetDialog.getByLabel('Lý do đặt lại mật khẩu').fill('Yêu cầu cấp lại mật khẩu kiểm thử');
      await resetDialog.getByRole('button', { name: 'Đặt lại mật khẩu', exact: true }).click();
      await waitVisible(page.getByText(/Đã đặt lại mật khẩu cho pending\.p1\.01/));

      // 3. AccountProfilesModal: existing link #1 (CB-701) + add link #2 (SV-101) -> remove #1 (stable key preserves SV-101!) -> checkbox reset -> save PATCH
      await showB1Tools(inspector, 'hồ sơ liên kết');
      await inspector.getByRole('button', { name: 'Hồ sơ nguồn', exact: true }).click();
      const profDialog = page.locator('dialog[open]').last();
      await profDialog.getByRole('button', { name: 'Thêm liên kết hồ sơ', exact: true }).click();
      const link2Select = profDialog.getByLabel('Người liên kết 2', { exact: true });
      await link2Select.locator('option').nth(1).waitFor({ state: 'attached' });
      await link2Select.selectOption({ index: 1 });
      const verifyCheck = profDialog.getByRole('checkbox', { name: /Tôi đã đối chiếu đúng người/ });
      await verifyCheck.check();
      await profDialog.getByRole('button', { name: 'Bỏ liên kết 1', exact: true }).click();
      assert.equal(await verifyCheck.isChecked(), false, 'Removing/changing profile link MUST reset verification checkbox');
      const remainingText = await profDialog
        .getByLabel('Người liên kết 1', { exact: true })
        .locator('option:checked')
        .textContent();
      assert.match(remainingText ?? '', /Lê Minh Khôi/, 'Stable row key MUST preserve selected option after removing row 1');
      await profDialog.getByRole('button', { name: 'Lưu liên kết hồ sơ', exact: true }).click();
      await waitVisible(profDialog.getByText(/Vui lòng xác nhận đã đối chiếu/));
      await verifyCheck.check();
      await profDialog.getByRole('button', { name: 'Lưu liên kết hồ sơ', exact: true }).click();
      await waitVisible(page.getByText(/Đã cập nhật liên kết hồ sơ nguồn/));

      // 4. Danh mục quyền Auth view: verify mapped roleFunctions (ctsv.access, auth.accounts.manage) are visible
      await page.goto(`${origin}/quan-tri/danh-muc-quyen`);
      await waitVisible(page.getByRole('heading', { name: 'Danh mục quyền Auth', exact: true }));
      await waitVisible(page.locator('tbody').getByText('ctsv.access'));
      await waitVisible(page.locator('tbody').getByText('auth.accounts.manage'));

      // 5. Responsive 960x540 (Overlay Drawer) & 390x844 (Mobile) on /quan-tri/tai-khoan — 0px overflow
      await page.setViewportSize({ width: 960, height: 540 });
      await page.goto(`${origin}/quan-tri/tai-khoan`);
      await waitVisible(page.locator('tbody tr', { hasText: 'pending.p1.01' }).first());
      await page.locator('tbody tr', { hasText: 'pending.p1.01' }).first().click();
      await waitVisible(page.locator('aside[role="dialog"][aria-modal="true"]'));
      const ov960 = await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth);
      assert.ok(ov960 <= 2, `AuthAdminPage 960x540 overflowed ${ov960}px`);
      await page.keyboard.press('Escape');

      if (!desktopOnly) {
        await page.setViewportSize({ width: 390, height: 844 });
        const ov390 = await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth);
        assert.ok(ov390 <= 2, `AuthAdminPage 390x844 overflowed ${ov390}px`);
      }
    },
  );

  // B12: Keep-alive regression guards — Browser Back (popstate) closes modal <dialog> & clears SideInspector (zero inert page / zero leaked inspector),
  //      Tab 3 kill-switch refreshes kept-alive Tab 1 GrantInspector + Tab 4 AuditTab, and AuthAccountsView keep-alive does NOT trap Tab at 960x540.
  await runCase(
    'AUTHZ07-B12-keepalive-popstate-dialog-inspector-and-cross-tab-freshness',
    {},
    async ({ page, recordedRequests, login }) => {
      // 1. Browser Back (popstate) with BOTH GrantInspector AND CreateGrantModal open -> neither leaks onto Tab 2 and page stays interactive!
      await login('/quan-tri/phan-quyen?tab=templates');
      const tab2Panel = page.getByRole('tabpanel', { name: /Ma trận quyền/ });
      await waitVisible(tab2Panel.getByText('drl.record.adjust'));

      // Open the grants view through the sidebar and the view switch, then verify both history entries.
      const nav = page.getByRole('navigation', { name: 'Chức năng CTSV', exact: true });
      await nav.getByRole('link', { name: 'Phân quyền CTSV', exact: true }).click();
      const tab1Panel = page.getByRole('tabpanel', { name: /Cấp quyền/ });
      const peopleMode = page.getByRole('button', { name: 'Theo người dùng', exact: true });
      const grantsMode = page.getByRole('button', { name: 'Theo lượt cấp', exact: true });
      await grantsMode.click();
      await waitVisible(tab1Panel.getByRole('button', { name: 'Nguyễn Thị Chuyên Viên', exact: true }).first());
      await tab1Panel.getByRole('button', { name: 'Chuyên viên CTSV', exact: true }).first().click();
      const grantInspector = page.locator('aside[aria-label*="Chi tiết và thao tác nhanh"]');
      await waitVisible(grantInspector);

      await page.getByRole('button', { name: 'Cấp quyền mới', exact: true }).click();
      await waitVisible(page.locator('dialog[open]'));

      await page.goBack();
      await waitVisible(peopleMode);
      assert.equal(await peopleMode.getAttribute('aria-pressed'), 'true');
      assert.equal(await page.locator('dialog[open]').count(), 0, 'Switching view through Browser Back must close the modal');
      assert.equal(await grantInspector.count(), 0, 'Browser Back must clear grant details when returning to the people view');
      await page.goBack();
      await waitVisible(tab2Panel.getByText('drl.record.adjust'));
      assert.equal(await page.locator('dialog[open]').count(), 0, 'Browser Back MUST unmount/close open native <dialog> in hidden tab');
      assert.equal(await grantInspector.count(), 0, 'Browser Back MUST clear GrantInspector so it never leaks onto Tab 2');
      // Verify Tab 2 is NOT inert by clicking Tab 4 cleanly
      await page.getByRole('tab', { name: /4\. Nhật ký/ }).click();
      const tab4Panel = page.getByRole('tabpanel', { name: /Nhật ký/ });
      await waitVisible(tab4Panel.getByText('Kích hoạt danh tính chuyên viên ĐRL'));
      const presetTime = new Date('2026-12-12T01:15:30.000Z');
      await page.clock.setFixedTime(presetTime);
      const preset = page.waitForResponse((r) => r.url().includes('/nhat-ky?') && r.url().includes('to='));
      await tab4Panel.getByRole('button', { name: '24 giờ', exact: true }).click();
      const presetParams = new URL((await preset).url()).searchParams;
      assert.equal(presetParams.get('to'), presetTime.toISOString());
      assert.equal(presetParams.get('from'), '2026-12-11T01:15:30.000Z');
      await page.clock.setFixedTime(new Date('2026-12-12T01:16:10.000Z'));

      // 2. Cross-tab freshness: keep Tab 1 (with GrantInspector open) & Tab 4 mounted -> toggle kill-switch in Tab 3 -> both refresh on return!
      await page.getByRole('tab', { name: /1\. Cấp quyền/ }).click();
      await grantsMode.click();
      await tab1Panel.getByRole('button', { name: 'Chuyên viên CTSV', exact: true }).first().click();
      await waitVisible(grantInspector);
      const grantDetailGetsBefore = recordedRequests.filter(
        (r) => r.method === 'GET' && /\/cap-quyen\/\d+$/.test(r.pathname),
      ).length;
      const auditGetsBefore = recordedRequests.filter(
        (r) => r.method === 'GET' && r.pathname === `${BASE_ADMIN}/nhat-ky`,
      ).length;

      await page.getByRole('tab', { name: /3\. Tắt \/ Bật khẩn cấp/ }).click();
      const tab3Panel = page.getByRole('tabpanel', { name: /Tắt \/ Bật khẩn cấp/ });
      const syncSwitch = tab3Panel.getByRole('switch', { name: /ctsv\.sync\.manage/ });
      await waitVisible(syncSwitch);
      await syncSwitch.click();
      const ksConfirm = page.locator('dialog[open]').last();
      await ksConfirm.getByLabel(/Lý do thực hiện/).fill('Kiểm tra đồng bộ lại Inspector Tab 1 và Audit Tab 4');
      await ksConfirm.getByRole('button', { name: 'Xác nhận tắt khẩn cấp', exact: true }).click();
      await waitVisible(tab3Panel.getByText(/Đã tắt khẩn cấp mã quyền ctsv\.sync\.manage/));

      // Return to Tab 1 -> open GrantInspector MUST silently refetch GET /cap-quyen/{id}
      const refetchGrantP = page.waitForResponse(
        (res) => res.request().method() === 'GET' && /\/cap-quyen\/\d+$/.test(new URL(res.url()).pathname),
      );
      await page.getByRole('tab', { name: /1\. Cấp quyền/ }).click();
      await refetchGrantP;
      const grantDetailGetsAfter = recordedRequests.filter(
        (r) => r.method === 'GET' && /\/cap-quyen\/\d+$/.test(r.pathname),
      ).length;
      assert.ok(grantDetailGetsAfter > grantDetailGetsBefore, 'Kept-alive GrantInspector must refresh after Tab 3 mutation');

      // Return to Tab 4 -> kept-alive AuditTab MUST silently refetch GET /nhat-ky
      const refetchAuditP = page.waitForResponse(
        (res) => res.request().method() === 'GET' && new URL(res.url()).pathname === `${BASE_ADMIN}/nhat-ky`,
      );
      await page.getByRole('tab', { name: /4\. Nhật ký/ }).click();
      const refreshed = new URL((await refetchAuditP).url()).searchParams;
      assert.equal(refreshed.get('to'), '2026-12-12T01:16:10.000Z');
      assert.equal(refreshed.get('from'), '2026-12-11T01:16:10.000Z');
      const auditGetsAfter = recordedRequests.filter(
        (r) => r.method === 'GET' && r.pathname === `${BASE_ADMIN}/nhat-ky`,
      ).length;
      assert.ok(auditGetsAfter > auditGetsBefore, 'Kept-alive AuditTab must refresh after Tab 3 mutation');

      // 3. AuthAdminPage at 960x540: visit /danh-muc-quyen -> /tai-khoan -> open overlay SideInspector -> Browser Back (popstate) -> MUST unmount overlay & NOT trap Tab!
      await page.setViewportSize({ width: 960, height: 540 });
      await page.goto(origin + '/quan-tri/danh-muc-quyen');
      await waitVisible(page.getByRole('heading', { name: 'Danh mục quyền Auth', exact: true }));
      await page.getByRole('tab', { name: 'Tài khoản', exact: true }).click();
      await waitVisible(page.locator('tbody tr', { hasText: 'pending.p1.01' }).first());
      await page.locator('tbody tr', { hasText: 'pending.p1.01' }).first().click();
      const overlayInspector = page.locator('aside[role="dialog"][aria-modal="true"]');
      await waitVisible(overlayInspector);

      await page.goBack();
      await waitVisible(page.getByRole('heading', { name: 'Danh mục quyền Auth', exact: true }));
      assert.equal(await overlayInspector.count(), 0, 'Hidden AuthAccountsView MUST unmount overlay SideInspector');
      const reloadRbacBtn = page.getByRole('button', { name: 'Tải lại', exact: true });
      await reloadRbacBtn.focus();
      const beforeTag = await page.evaluate(() => document.activeElement?.textContent?.trim() ?? '');
      await page.keyboard.press('Tab');
      const afterTag = await page.evaluate(() => document.activeElement?.textContent?.trim() ?? '');
      assert.notEqual(afterTag, beforeTag, 'Keyboard Tab MUST move focus freely on Danh mục quyền Auth (no hidden SideInspector trap)');
    },
  );

  await runCase('AUTHZ07-B13-stop-matrix-after-session-change', {}, async ({ page, recordedRequests, login }) => {
    await login('/quan-tri/phan-quyen?tab=templates');
    await page.getByRole('button', { name: /Chỉnh sửa quyền vai trò Quản trị hệ thống/ }).click();
    await page.getByRole('checkbox', { name: /ctsv\.sync\.manage.*admin_ctsv/ }).uncheck();
    await page.getByRole('button', { name: /Chỉnh sửa quyền vai trò Chuyên viên CTSV/ }).click();
    await page.getByRole('checkbox', { name: /drl\.round\.read.*cv_ctsv/ }).check();
    await page.getByRole('button', { name: 'Lưu ma trận (2)' }).click();
    const modal = page.locator('dialog[open]').last();
    await modal.getByLabel(/Lý do thực hiện/).fill('Kiểm tra thay đổi phiên');
    let first = true;
    await page.route('**/vai-tro/*/phan-he/*/quyen', async (route) => {
      if (first && route.request().method() === 'PUT') {
        first = false;
        await page.evaluate(() => new BroadcastChannel('ctsv-auth-state').postMessage('login-changed'));
        await waitVisible(page.getByLabel('Tên đăng nhập', { exact: true }));
      }
      await route.fallback();
    });
    const refreshCount = () => recordedRequests.filter((r) => r.pathname.endsWith('/lam-moi-token')).length;
    const before = refreshCount();
    const done = page.waitForResponse((r) => r.request().method() === 'PUT' && r.ok());
    await modal.getByRole('button', { name: /Xác nhận lưu/ }).click();
    await (await done).finished();
    await page.evaluate(() => new Promise((resolve) => requestAnimationFrame(() => requestAnimationFrame(resolve))));
    assert.equal(refreshCount(), before, 'Old batch must not try to restore a different session');
    assert.equal(recordedRequests.filter((r) => r.method === 'PUT').length, 1);
  });

  await runCase('AUTHZ07-B14-preserve-draft-etag', {}, async ({ page, fixtures, login }) => {
    await login('/quan-tri/phan-quyen?tab=templates');
    await page.getByRole('button', { name: /Chỉnh sửa quyền vai trò Chuyên viên CTSV/ }).click();
    await page.getByRole('checkbox', { name: /drl\.round\.read.*cv_ctsv/ }).check();
    await page.getByRole('tab', { name: /Tắt \/ Bật khẩn cấp/ }).click();
    const template = fixtures.templates.get('cv_ctsv:DRL');
    template.permissions.find((p) => p.permissionCode === 'drl.round.manage').granted = false;
    template.permissions.find((p) => p.permissionCode === 'drl.signing.reconcile').permissionActive = false;
    template.rev++;
    await page.getByRole('switch', { name: /ctsv\.sync\.manage/ }).click();
    const modal = page.locator('dialog[open]').last();
    await modal.getByLabel(/Lý do thực hiện/).fill('Kiểm tra đồng bộ danh mục');
    await modal.getByRole('button', { name: 'Xác nhận tắt khẩn cấp' }).click();
    await waitVisible(page.getByText(/Đã tắt khẩn cấp mã quyền ctsv\.sync\.manage/));
    const reload = page.waitForResponse((r) => r.url().endsWith('/vai-tro/cv_ctsv/phan-he/DRL/quyen'));
    await page.getByRole('tab', { name: /Ma trận quyền/ }).click();
    await (await reload).finished();
    await waitVisible(page.locator('tr', { hasText: 'drl.signing.reconcile' }).getByText('Đang tắt khẩn cấp'));
    await page.getByRole('button', { name: /Lưu ma trận \(/ }).click();
    await modal.getByLabel(/Lý do thực hiện/).fill('Giữ lựa chọn khi quay lại');
    const response = page.waitForResponse((r) => r.request().method() === 'PUT');
    await modal.getByRole('button', { name: /Xác nhận lưu/ }).click();
    assert.equal((await response).status(), 412);
    assert.equal(template.permissions.find((p) => p.permissionCode === 'drl.round.manage').granted, false);
    await waitVisible(modal.getByText(/Xung đột phiên bản dữ liệu/));
  });

  await runCase('AUTHZ07-B15-failed-profile-lookup', {}, async ({ page, fixtures, login, recordedRequests }) => {
    const a = fixtures.unactivatedAccounts[1];
    const match = (url) => url.pathname.endsWith('/tai-khoan/' + a.accountId);
    await page.route(match, (route) => route.fulfill({ status: 503, json: { errorCode: 'SYNC_IN_PROGRESS' } }));
    await login('/quan-tri/phan-quyen?tab=grants&activateAccountId=' + a.accountId);
    const dialog = page.locator('dialog[open]').last();
    const panel = page.locator('aside[aria-label="Chi tiết tài khoản"]');
    const retry = panel.getByRole('button', { name: 'Thử lại' });
    await waitVisible(retry);
    assert.equal(await panel.getByRole('button', { name: 'Hoàn tất' }).count(), 0);
    await page.unroute(match);
    await retry.click();
    await panel.getByRole('button', { name: 'Hoàn tất' }).click();
    await dialog.getByLabel('Họ và tên').fill('Tài khoản thử');
    await dialog.getByLabel(/Lý do/).fill('Hoàn tất không gắn hồ sơ');
    await dialog.getByRole('button', { name: 'Hoàn tất' }).click();
    await waitVisible(page.getByText('Hoàn tất thành công.'));
    const writes = recordedRequests.filter((r) => r.method === 'POST' && r.pathname.endsWith('/hoan-tat'));
    assert.equal(writes.length, 1);
    assert.deepEqual(writes[0].body.profiles, []);
  });

  await runCase('AUTHZ07-B16-refresh-grants-after-edit', {}, async ({ page, fixtures, login }) => {
    await login(grantsView);
    const uuid = fixtures.identities.find((u) => u.userId === '10').accountIds[0];
    for (const name of ['Chuyên Viên Đã Đổi Tên', 'Chuyên Viên Mới']) {
      await page.goto(origin + '/quan-tri/nguoi-dung?tab=system&accountId=' + uuid);
      await showB1Tools(page.locator('aside[aria-label="Chi tiết tài khoản"]'), 'danh tính ctsv');
      await page.getByRole('button', { name: 'Sửa danh tính' }).click();
      const edit = page.locator('dialog[open]').last();
      await edit.getByLabel('Họ và tên').fill(name);
      await edit.getByLabel(/Lý do cập nhật/).fill('Cập nhật danh tính chuyên viên');
      await edit.getByRole('button', { name: 'Lưu thay đổi' }).click();
      await waitVisible(page.getByText('Đã cập nhật danh tính CTSV.'));
      await page.goto(origin + grantsView);
      await waitVisible(page.getByRole('button', { name, exact: true }).first());
      await page.getByRole('button', { name: 'Chuyên viên CTSV', exact: true }).first().click();
      await waitVisible(page.locator('aside[aria-label*="Chi tiết và thao tác nhanh"]').getByText(name).first());
      await page.getByRole('button', { name: 'Lọc theo người', exact: true }).click();
      await page.getByRole('button', { name: 'Xem danh bạ', exact: true }).click();
      await page.getByRole('list', { name: 'Kết quả danh bạ người dùng' }).getByText(name).click();
      await waitVisible(page.getByText('Đang lọc: ' + name));
    }
  });

  await runCase('AUTHZ07-B17-manual-activation-supersedes-handoff', {}, async ({ page, fixtures, login }) => {
    const [manual, handoff] = fixtures.unactivatedAccounts;
    const isHandoff = (url) => url.pathname.endsWith('/tai-khoan/' + handoff.accountId);
    const held = Promise.withResolvers();
    await page.route(isHandoff, async (route) => {
      await held.promise;
      await route.fallback();
    });
    const lookup = page.waitForRequest((req) => isHandoff(new URL(req.url())));
    await login('/quan-tri/phan-quyen?tab=grants&activateAccountId=' + handoff.accountId);
    await lookup;
    await page.keyboard.press('Escape');
    await page
      .locator('tbody tr', { hasText: manual.username })
      .getByRole('link', { name: /Hoàn tất/ })
      .click();
    const form = page.locator('dialog[open]').last();
    await page.locator('aside[aria-label="Chi tiết tài khoản"]').getByRole('button', { name: 'Hoàn tất' }).click();
    await form.getByLabel('Email').fill('manual@example.org');
    held.resolve();
    await page.waitForURL((url) => url.searchParams.get('accountId') === manual.accountId);
    assert.ok((await form.textContent()).includes(manual.username));
    assert.equal(await form.getByLabel('Email').inputValue(), 'manual@example.org');
    await waitVisible(form.getByText(/Auth đã xác minh/));
  });


  await checkInspectors(runCase, waitVisible);
  await checkGrantModules(runCase, waitVisible);

  const expected = desktopOnly ? 27 : 28;
  assert.equal(passed, expected);
  console.log(`\nALL ${passed}/${expected} AUTHZ admin browser scenarios PASSED.`);
} finally {
  await browser.close();
}
