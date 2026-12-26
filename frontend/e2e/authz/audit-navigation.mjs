import assert from "node:assert/strict";
import { BASE_ADMIN, createAdminFixtures, registerAdminStubRoutes } from "../authz-admin-stub.mjs";
import { mkdir } from "node:fs/promises";
import { join } from "node:path";
import AxeBuilder from "@axe-core/playwright";
import { createAdminCaseRunner, waitVisible, confirmDiscard, screenshotDir } from '../admin-browser.mjs';
import { loginToOverview } from '../admin-browser.mjs';

const shcnNavigationStub = {
  onRequest: ({ pathname }) =>
    pathname === '/api/shcn/lich-cua-toi/quyen' ? { json: { xemLich: false } } : null,
};

export async function checkAuditCommands({ browser, origin, t }) {
  const runCase = createAdminCaseRunner(browser, origin, t);
  await runCase('AUTHZ07-B01-forbidden-direct-url', { isAdmin: false, hooks: shcnNavigationStub }, async ({ page, recordedRequests, login }) => {
    await login('/quan-tri/phan-quyen');
    await waitVisible(page.getByRole('heading', { name: 'Không có quyền truy cập', exact: true }));
    const adminCalls = recordedRequests.filter((r) => r.pathname.startsWith(BASE_ADMIN));
    assert.equal(adminCalls.length, 0, 'Non-admin must not call AUTHZ admin APIs');
  });

  await runCase('AUTHZ07-B07-tab4-audit-filters-90d-and-diff', { hooks: shcnNavigationStub }, async ({ page, recordedRequests, login }) => {
    await page.clock.setFixedTime(new Date('2026-12-12T03:00:00Z'));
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

    // Close and reopen the popup to replace the invalid manual dates with a quick range.
    await page.getByRole('button', { name: /Người & thời gian/ }).click();
    assert.equal(await page.getByLabel('Từ thời điểm').count(), 0, 'Advanced drawer must close cleanly even with date values');
    await page.getByRole('button', { name: /Người & thời gian/ }).click();
    const presetResponse = page.waitForResponse((res) =>
      new URL(res.url()).pathname === `${BASE_ADMIN}/nhat-ky` && res.url().includes('to='));
    await page.getByRole('button', { name: '7 ngày', exact: true }).click();
    const presetBounds = new URL((await presetResponse).url()).searchParams;
    assert.equal(presetBounds.get('from'), '2026-12-05T03:00:00.000Z');
    assert.equal(presetBounds.get('to'), '2026-12-12T03:00:00.000Z');
    assert.equal(await page.getByRole('button', { name: '7 ngày', exact: true }).getAttribute('aria-pressed'), 'true');
    const localDate = (iso) => page.evaluate((value) => {
      const date = new Date(value);
      return new Date(date.getTime() - date.getTimezoneOffset() * 60_000).toISOString().slice(0, 16);
    }, iso);
    assert.equal(await page.getByLabel('Từ thời điểm').inputValue(), await localDate(presetBounds.get('from')));
    assert.equal(await page.getByLabel('Đến thời điểm').inputValue(), await localDate(presetBounds.get('to')));
    assert.equal(await page.getByText(/không được vượt quá 90 ngày/).count(), 0);
    await page.keyboard.press('Escape');
    assert.equal(await page.getByLabel('Từ thời điểm').count(), 0, 'The range update must not reopen a popup closed with Escape');
    await page.getByLabel('Loại đối tượng').selectOption('');
    await waitVisible(page.locator('tbody').getByText('Điều chỉnh ngoại lệ'));
    await page.locator('tbody tr', { hasText: 'Điều chỉnh ngoại lệ' }).click();
    const auditInspector = page.locator('aside[aria-label*="Chi tiết nhật ký phân quyền"]');
    await waitVisible(auditInspector);
    await waitVisible(auditInspector.getByText('Đối soát ký số'));
    await waitVisible(auditInspector.getByText(/Chặn riêng/));
    await auditInspector.getByText('Thông tin kỹ thuật').click();
    const before = auditInspector.getByRole('region', { name: 'Trạng thái trước' });
    const after = auditInspector.getByRole('region', { name: 'Trạng thái sau' });
    await waitVisible(before.getByText('Ngoại lệ chặn', { exact: true }));
    await waitVisible(before.getByText('Không có', { exact: true }));
    await waitVisible(after.getByText('Ngoại lệ chặn', { exact: true }));
    await waitVisible(after.getByText('Đối soát ký số', { exact: true }));
    assert.equal(await auditInspector.getByText(/"deniedPermissionCodes"/).count(), 0);
    await waitVisible(auditInspector.getByText('corr-authz-07-2'));
    if (screenshotDir) {
      await page.screenshot({ path: `${screenshotDir}/authz07-tab4-desktop.png`, fullPage: false });
    }
    await page.keyboard.press('Escape');
    assert.equal(await auditInspector.count(), 0, 'Escape must close audit Inspector');
  });

  await runCase(
    'AUTHZ07-B08-wcag-focus-return-and-mobile-390',
    { viewport: { width: 390, height: 844 }, hooks: shcnNavigationStub },
    async ({ page, login }) => {
      await login('/quan-tri/phan-quyen');
      await waitVisible(page.getByRole('heading', { name: 'Phân quyền CTSV', exact: true }));
      const overflow = await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth);
      assert.equal(overflow, 0, `Expected no horizontal page overflow on 390px mobile, got ${overflow}px`);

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
      const search = page.getByRole('searchbox', { name: 'Người nhận quyền' });
      assert.equal(await search.evaluate((el) => el.getBoundingClientRect().height), 44, 'Ô nhập có vùng chạm 44 px bên trong viền');
      assert.ok(await search.evaluate((el) => parseFloat(getComputedStyle(el).fontSize) >= 16));
      await confirmDiscard(page, () => page.keyboard.press('Escape'));
      assert.equal(await page.locator('dialog[open]').count(), 0);
      assert.equal(await openBtn.evaluate(el => el === document.activeElement), true);
    },
  );

  await runCase(
    'AUTHZ07-B09-wcag-zoom-200-layout',
    { viewport: { width: 960, height: 540 }, hooks: shcnNavigationStub },
    async ({ page, login }) => {
      await login('/quan-tri/phan-quyen?tab=templates');
      await waitVisible(page.getByRole('region', { name: 'Bảng ma trận quyền theo vai trò' }));
      const overflow = await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth);
      assert.equal(overflow, 0, `Expected no horizontal page overflow at 200% zoom viewport (960px), got ${overflow}px`);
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
      assert.equal(drawerOverflow, 0, `Overlay drawer at 960px must not overflow horizontally, got ${drawerOverflow}px`);
      await page.keyboard.press('Escape');
      assert.equal(await overlayInspector.count(), 0, 'Escape must close Overlay Drawer');
    },
  );

  await runCase(
    'AUTHZ07-B12-keepalive-popstate-dialog-inspector-and-cross-tab-freshness',
    { hooks: shcnNavigationStub },
    async ({ page, recordedRequests, login }) => {
      // 1. Browser Back with the grant inspector and its edit dialog open must dismiss both.
      await login('/quan-tri/phan-quyen?tab=templates');
      const tab2Panel = page.getByRole('tabpanel', { name: /Ma trận quyền/ });
      await waitVisible(tab2Panel.getByText('drl.record.adjust'));

      // The sidebar, view switch and selected grant each add a distinct history entry.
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

      await grantInspector.getByRole('button', { name: 'Gia hạn', exact: true }).click();
      await waitVisible(page.locator('dialog[open]'));

      assert.equal(new URL(page.url()).searchParams.get('grantId'), '101');
      await page.goBack();
      await grantInspector.waitFor({ state: 'detached' });
      assert.equal(await grantsMode.getAttribute('aria-pressed'), 'true');
      assert.equal(await page.locator('dialog[open]').count(), 0, 'Browser Back must dismiss forms for the previous grant');
      assert.equal(new URL(page.url()).searchParams.has('grantId'), false);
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
      await tab4Panel.getByRole('button', { name: 'Người & thời gian', exact: true }).click();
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
      await overlayInspector.waitFor({ state: 'detached' });
      await waitVisible(page.getByRole('heading', { name: 'Quản trị tài khoản', exact: true }));
      assert.equal(await page.getByRole('tab', { name: 'Tài khoản', exact: true }).getAttribute('aria-selected'), 'true');
      assert.equal(new URL(page.url()).searchParams.has('accountId'), false);
      const accountSearch = page.getByRole('searchbox', { name: 'Tìm tài khoản đăng nhập', exact: true });
      await accountSearch.focus();
      await accountSearch.and(page.locator(':focus')).waitFor();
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
}

export async function checkAuditFilters({ browser, origin: suiteOrigin }) {
  const origin = new URL(suiteOrigin);

  assert.ok(['127.0.0.1', 'localhost'].includes(origin.hostname));

  const auditPath = BASE_ADMIN + '/nhat-ky';

  const screenshotDir = process.env.AUTHZ_SCREENSHOT_DIR;

  const exact = { exact: true };

  const context = await browser.newContext({ viewport: { width: 1920, height: 1080 }, serviceWorkers: 'block' });
  try {
  const page = await context.newPage();
  page.setDefaultTimeout(7000);
  const pageErrors = [];
  page.on('pageerror', (error) => {
    console.error(error.message);
    pageErrors.push(error.message);
  });
  const fixtures = createAdminFixtures();
  const accountId = '12345678-1234-4abc-bbbb-123456789abc';
  const account = {
    ...fixtures.audits[0], id: '9003', targetType: 'ACCOUNT', targetId: accountId,
    action: 'ACCOUNT_STATUS_CHANGED', reason: 'Tạm khóa tài khoản thử nghiệm',
    correlationId: '426f6280-8474-46fa-870b-93725bde23e4',
    beforeSnapshot: JSON.stringify({
      accountId, authActive: true, status: 'ACTIVE', ctsvAccess: true,
      email: 'khong-hien-thi@example.invalid', fullName: '<REDACTED>'
    }),
    afterSnapshot: JSON.stringify({ accountId, authActive: false, status: 'LOCKED', ctsvAccess: true }),
  };
  fixtures.audits.push(account);
  const requests = [];
  const profile = await registerAdminStubRoutes({ page, fixtures, hooks: shcnNavigationStub, isAdmin: true, recordedRequests: requests });
  const reads = [];
  const hold = Promise.withResolvers();
  const searched = Promise.withResolvers();
  let interrupted = false;
  await page.route((url) => url.pathname === auditPath, async (route) => {
    assert.equal(route.request().method(), 'GET');
    const params = new URL(route.request().url()).searchParams;
    reads.push(params);
    const keyword = params.get('keyword') ?? '';
    if (keyword === 'đối soát') {
      searched.resolve();
      await hold.promise;
    }
    if (keyword === 'mất quyền') {
      return route.fulfill({ status: 403, json: { errorCode: 'PERMISSION_DENIED', authzAction: 'NONE' } });
    }
    if (keyword === 'tạm khóa' && !interrupted) {
      interrupted = true;
      return route.fulfill({ status: 503, json: { errorCode: 'SERVICE_UNAVAILABLE', authzAction: 'NONE' } });
    }
    const filtered = fixtures.audits.filter((item) =>
      (!params.has('action') || item.action === params.get('action')) &&
      (!params.has('targetType') || item.targetType === params.get('targetType')) &&
      (!params.has('targetId') || item.targetId === params.get('targetId')) &&
      item.reason.toLocaleLowerCase('vi-VN').includes(keyword.toLocaleLowerCase('vi-VN')));
    const size = Number(params.get('size'));
    const number = Number(params.get('page'));
    return route.fulfill({
      json: {
        items: filtered.slice(number * size, (number + 1) * size),
        page: { number, size, totalElements: filtered.length, totalPages: Math.ceil(filtered.length / size) },
      }
    });
  });

  await loginToOverview(page, origin, profile);
  await page.goto(new URL('/quan-tri/phan-quyen?tab=audit', origin).href);
  const table = page.getByRole('table', { name: 'Danh sách nhật ký phân quyền' });
  const search = page.getByRole('searchbox', { name: 'Tìm nhật ký', ...exact });
  const actions = page.getByRole('combobox', { name: 'Hành động', ...exact });
  const panel = page.locator('aside[aria-label*="Chi tiết nhật ký"]');
  const clear = page.getByRole('button', { name: 'Xóa bộ lọc', ...exact });
  const params = () => new URL(page.url()).searchParams;
  await table.getByText(account.reason, exact).waitFor();
  assert.equal(reads.length, 1);
  await search.waitFor();
  const initialHistory = await page.evaluate(() => history.length);
  const timeout = AbortSignal.timeout(10000);
  timeout.addEventListener('abort', () => searched.reject(new Error('Không nhận được GET nhật ký sau khi tìm.')), { once: true });
  await search.fill('đối');
  await search.fill('đối soát');
  await searched.promise;
  assert.equal(reads.length, 2);
  assert.equal(reads.at(-1).get('keyword'), 'đối soát');
  assert.equal(await table.locator('tbody tr').count(), 3, 'Danh sách đang xem phải được giữ khi chờ lọc.');
  assert.equal(await table.locator('..').getAttribute('aria-busy'), 'true');
  hold.resolve();
  await table.getByText(account.reason).waitFor({ state: 'hidden' });
  assert.equal(await table.locator('tbody tr').count(), 1);
  await actions.selectOption('GRANT_DENY_UPDATE');
  await page.waitForURL((url) => url.searchParams.get('action') === 'GRANT_DENY_UPDATE');
  await table.locator('..').and(page.locator('[aria-busy]')).waitFor({ state: 'hidden' });
  assert.equal(reads.at(-1).get('action'), 'GRANT_DENY_UPDATE');
  assert.equal(reads.at(-1).get('keyword'), 'đối soát');
  assert.equal(await page.evaluate(() => history.length), initialHistory);
  await page.getByLabel('Số dòng mỗi trang', exact).selectOption('50');
  await page.waitForURL((url) => url.searchParams.get('size') === '50');
  await table.locator('..').and(page.locator('[aria-busy]')).waitFor({ state: 'hidden' });
  assert.equal(reads.at(-1).get('size'), '50');
  console.log('PASS Nhật ký · tìm kiếm gộp một lần, giữ bảng, hành động và cỡ trang đồng bộ URL (HTTP STUB).');

  await table.getByRole('button').first().click();
  await panel.getByText('Đối soát ký số', exact).waitFor();
  assert.equal(params().get('auditId'), '9002');
  await page.goBack();
  await panel.waitFor({ state: 'hidden' });
  assert.equal(params().get('keyword'), 'đối soát');
  await page.reload();
  await table.waitFor();
  assert.equal(await actions.inputValue(), 'GRANT_DENY_UPDATE');
  assert.equal(await search.inputValue(), 'đối soát');
  assert.equal(await page.getByLabel('Số dòng mỗi trang', exact).inputValue(), '50');
  assert.equal(await clear.count(), 1);
  await clear.click();
  await table.getByText(account.reason, exact).waitFor();
  assert.equal(params().has('action'), false);
  assert.equal(params().has('keyword'), false);
  console.log('PASS Nhật ký · Back, tải lại và xóa bộ lọc (HTTP STUB).');

  const tab = page.getByRole('tabpanel', { name: /Nhật ký/ });
  const more = tab.getByRole('button', { name: 'Người & thời gian', ...exact });
  for (const [width, height] of [[1920, 1080], [960, 540], [390, 844]]) {
    await page.setViewportSize({ width, height });
    await page.evaluate(() => new Promise((done) => requestAnimationFrame(() => requestAnimationFrame(done))));
    const overflow = () => page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth);
    assert.equal(await overflow(), 0);
    if (width > 640) {
      const controls = [search.locator('..'), actions, tab.getByLabel('Loại đối tượng', exact), more];
      const boxes = await Promise.all(controls.map((control) => control.boundingBox()));
      assert.equal(new Set(boxes.map((box) => box.y)).size, 1, 'Bộ lọc nằm trên cùng một hàng.');
      assert.ok(boxes.every((box) => box.height === 36), 'Bộ lọc cao 36px.');
    }
    if (screenshotDir) {
      await mkdir(screenshotDir, { recursive: true });
      await page.screenshot({ path: join(screenshotDir, 'audit-' + width + 'x' + height + '.png') });
    }
    await more.click();
    await tab.getByLabel('Từ thời điểm', exact).waitFor();
    assert.equal(await overflow(), 0);
    if (width === 390) {
      const violations = await tab.evaluate((element) => [...element.querySelectorAll('input, select, button')]
        .filter((field) => {
          const rect = field.getBoundingClientRect();
          if (!rect.width || !rect.height) return false;
          return rect.width < 44 || rect.height < 44 ||
            (field.matches('input, select') && Number.parseFloat(getComputedStyle(field).fontSize) < 16);
        }).map((field) => [field.outerHTML.slice(0, 130), field.getBoundingClientRect().height, getComputedStyle(field).fontSize]));
      assert.deepEqual(violations, [], 'Vùng chạm 44px và cỡ chữ 16px trên di động');
    }
    const result = await new AxeBuilder({ page }).include('[role=tabpanel]:not([hidden])')
      .withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa', 'wcag22aa']).analyze();
    const errors = result.violations.filter((v) => ['serious', 'critical'].includes(v.impact))
      .map((v) => ({ id: v.id, targets: v.nodes.map((node) => node.target) }));
    assert.deepEqual(errors, []);
    await tab.getByLabel('Từ thời điểm', exact).focus();
    await page.keyboard.press('Escape');
    assert.equal(await more.evaluate((field) => field === document.activeElement), true);
  }
  console.log('PASS Nhật ký · 3 viewport, vùng chạm, bàn phím và axe không có lỗi nghiêm trọng (HTTP STUB).');

  const accountRow = table.getByRole('row').filter({ hasText: account.reason });
  const beforeInspector = reads.length;
  await accountRow.getByRole('button').click();
  await panel.getByText('Thông tin kỹ thuật', exact).click();
  await panel.getByRole('region', { name: 'Trạng thái sau', ...exact }).getByText('Đã khóa', exact).first().waitFor();
  const summary = await panel.getByRole('region', { name: 'Trước và sau', ...exact }).innerText();
  assert.equal(summary.match(/Đã khóa/g)?.length, 1, 'Tóm tắt không lặp cùng một thay đổi trạng thái đăng nhập.');
  assert.equal(await panel.getByRole('link', { name: 'Xem tài khoản' }).getAttribute('href'),
    '/quan-tri/nguoi-dung?tab=accounts&accountId=' + accountId);
  assert.equal(reads.length, beforeInspector, 'Mở ngăn từ dữ liệu đã có không được tải lại danh sách.');
  assert.doesNotMatch(await panel.innerText(), /[0-9a-f]{8}-[0-9a-f]{4}-|authActive|ACCOUNT_STATUS_CHANGED|LOCKED|CTSV_USER|REDACTED|example\.invalid/i);
  assert.doesNotMatch(await accountRow.innerText(), /[0-9a-f]{8}-[0-9a-f]{4}-/i);
  const inspectorChecks = await new AxeBuilder({ page }).include('aside[aria-label*="Chi tiết nhật ký"]')
    .withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa', 'wcag22aa']).analyze();
  assert.deepEqual(inspectorChecks.violations.filter((v) => ['serious', 'critical'].includes(v.impact))
    .map((v) => ({ id: v.id, targets: v.nodes.map((node) => node.target) })), []);
  if (screenshotDir) await page.screenshot({ path: join(screenshotDir, 'audit-inspector-390x844.png') });
  await page.keyboard.press('Escape');
  await panel.waitFor({ state: 'hidden' });
  assert.equal(await accountRow.getByRole('button').evaluate((field) => field === document.activeElement), true);
  await actions.selectOption('GRANT_DENY_UPDATE');
  await search.fill('đối soát');
  await table.locator('..').and(page.locator('[aria-busy]')).waitFor({ state: 'hidden' });
  const beforeSwitch = reads.length;
  await page.getByRole('tab', { name: /Cấp quyền/ }).click();
  await page.getByRole('tab', { name: /Nhật ký/ }).click();
  await table.waitFor();
  assert.equal(await search.inputValue(), 'đối soát');
  assert.equal(await actions.inputValue(), 'GRANT_DENY_UPDATE');
  assert.equal(reads.length, beforeSwitch, 'Đổi tab đã mở và đóng ngăn không được tải lại nhật ký.');
  console.log('PASS Nhật ký · giữ bộ lọc và không gửi truy vấn khi quay lại tab (HTTP STUB).');
  await search.fill('không có bản ghi');
  await page.getByText('Không có bản ghi nhật ký phù hợp', exact).waitFor();
  assert.equal(await clear.count(), 1);
  await clear.click();
  await table.waitFor();
  await search.fill('tạm khóa');
  await tab.getByText('Không thể tải dữ liệu', exact).waitFor();
  assert.equal(await search.inputValue(), 'tạm khóa');
  assert.equal(await table.locator('tbody tr').count(), 3);
  assert.equal(await table.getByRole('button').first().isDisabled(), true);
  const failedAt = reads.length;
  await tab.getByRole('button', { name: 'Thử lại', ...exact }).click();
  await table.locator('..').and(page.locator('[aria-busy]')).waitFor({ state: 'hidden' });
  assert.equal(reads.length, failedAt + 1);
  assert.equal(await table.locator('tbody tr').count(), 1);
  assert.equal(await accountRow.count(), 1);
  console.log('PASS Nhật ký · lỗi đọc giữ nguyên bộ lọc và bảng, thử lại đúng một lần (HTTP STUB).');
  await search.fill('mất quyền');
  await page.getByText('Không đủ quyền truy cập', exact).waitFor();
  assert.equal(await table.count(), 0);
  assert.equal(await panel.count(), 0);
  assert.deepEqual(pageErrors, []);
  console.log('PASS Nhật ký · dịch trạng thái, ẩn UUID, kết quả rỗng, 403 xóa dữ liệu cũ (HTTP STUB).');
  } finally {
    await context.close();
  }
}

export async function checkNavigation({ browser, origin: suiteOrigin }) {
  const origin = suiteOrigin;

  const screenshotDir = process.env.AUTHZ_SCREENSHOT_DIR ?? '';

  let passed = 0;

  function baseSnapshot(overrides = {}) {
    return {
      authzRevision: 'c3-u1',
      identity: { userId: '101', studentId: '501', staffId: null },
      authFunctions: ['ctsv.access'],
      platformPermissions: [],
      managementPermissions: {},
      contextualAreas: {},
      degradedModules: [],
      ...overrides,
    };
  }

  async function waitVisible(locator) {
    await locator.waitFor({ state: 'visible', timeout: 8000 });
  }

  async function waitDetached(locator) {
    await locator.waitFor({ state: 'detached', timeout: 8000 });
  }

  async function waitForUrl(page, pattern) {
    await page.waitForFunction((src) => new RegExp(src).test(window.location.href), pattern.source, { timeout: 8000 });
  }

  async function assertOnlyPersonalDrlNavigation(page) {
    const nav = page.getByRole('navigation', { name: 'Chức năng CTSV', exact: true });
    assert.equal(await nav.getByRole('button', { name: 'Điểm rèn luyện', exact: true }).count(), 0);
    const drlLinks = page.locator([
      'a[href^="/lop/drl"]',
      'a[href^="/don-vi/drl"]', 'a[href^="/quan-ly/drl"]',
    ].join(','));
    assert.equal(await drlLinks.count(), 0, 'Unreleased DRL routes must not appear in the sidebar or quick access');
    assert.ok(await page.locator('a[href^="/ca-nhan/drl"]').count() > 0,
      'Released personal DRL must appear in the sidebar or quick access');
  }

  async function assertNoHorizontalOverflow(page) {
    const overflow = await page.evaluate(() =>
      document.documentElement.scrollWidth - document.documentElement.clientWidth);
    assert.equal(overflow, 0, 'The screen must not overflow horizontally');
  }

  async function runCase(name, options, fn) {
    const viewport = options.viewport ?? { width: 1920, height: 1080 };
    const context = await browser.newContext({ viewport });
    const page = await context.newPage();
    page.setDefaultTimeout(8000);

    const pageErrors = [];
    const apiCalls = [];
    const personalLifecycles = [];
    page.on('pageerror', (err) => pageErrors.push(err.message));

    const state = {
      authProfile: {
        accountId: 'acc-synth-1',
        username: 'sv.demo',
        displayName: 'Nguyễn Văn Sinh Viên',
        functions: [],
      },
      bootstrapStatus: 200,
      bootstrapBody: baseSnapshot(),
      ...(options.state ?? {}),
    };

    await page.route((url) => url.pathname.startsWith('/api/'), async (route) => {
      const pathname = new URL(route.request().url()).pathname;
      apiCalls.push(pathname);

      if (pathname === '/api/xac-thuc/dang-nhap' || pathname === '/api/xac-thuc/lam-moi-token') {
        return route.fulfill({
          json: {
            accessToken: 'synthetic-memory-jwt',
            expiresIn: 900,
            accountId: state.authProfile.accountId,
          },
        });
      }
      if (pathname === '/api/xac-thuc/dang-xuat') {
        return route.fulfill({ status: 204 });
      }
      if (pathname === '/api/xac-thuc/toi') {
        return route.fulfill({ json: state.authProfile });
      }
      if (pathname === '/api/shcn/lich-cua-toi/quyen') {
        return route.fulfill({ json: { xemLich: false } });
      }
      if (pathname === '/api/ctsv/nen-tang/toi/quyen-han') {
        return route.fulfill({
          status: state.bootstrapStatus,
          headers:
            state.bootstrapStatus === 200 && state.bootstrapBody?.authzRevision
              ? { 'X-Authz-Revision': state.bootstrapBody.authzRevision }
              : {},
          json: state.bootstrapBody,
        });
      }
      if (pathname.startsWith('/api/xac-thuc/tai-khoan') || pathname.startsWith('/api/xac-thuc/quan-tri/')) {
        return route.fulfill({ json: { items: [], page: 0, size: 20, totalElements: 0 } });
      }
      if (pathname === '/api/ctsv/drl/ca-nhan/phieu' && route.request().method() === 'GET'
          && state.bootstrapBody.contextualAreas?.DRL?.CA_NHAN?.navPermissions?.includes('drl.self.read')) {
        const query = new URL(route.request().url()).searchParams;
        personalLifecycles.push(query.get('roundLifecycle'));
        return route.fulfill({ json: {
          items: [], page: { number: Number(query.get('page') ?? 0), size: Number(query.get('size') ?? 20),
            totalElements: 0, totalPages: 0 },
          allowedActions: [], meta: { moduleCode: 'DRL', scope: 'CA_NHAN' },
        } });
      }
      const drl = state.bootstrapBody.managementPermissions?.DRL ?? [];
      if (route.request().method() === 'GET' && (
        (pathname === '/api/ctsv/drl/don-vi/dot' && state.bootstrapBody.contextualAreas?.DRL?.DON_VI?.navPermissions.includes('drl.unit.read')) ||
        (pathname === '/api/ctsv/drl/quan-ly/ket-qua/hoc-ky' && drl.includes('drl.round.read')) ||
        (pathname === '/api/ctsv/drl/quan-ly/doi-soat' && drl.includes('drl.signing.reconcile')))) {
        const query = new URL(route.request().url()).searchParams;
        return route.fulfill({json: {
          items: [], allowedActions: [],
          page: {number: 0, size: Number(query.get('size') ?? 20), totalElements: 0, totalPages: 0},
          meta: pathname.endsWith('/doi-soat') ? {rounds: [], faculties: []}
            : {moduleCode: 'DRL', scope: pathname.endsWith('/dot') ? 'DON_VI' : 'QUAN_LY'},
        }});
      }
      if (pathname === '/api/ctsv/drl/lop/lop-dot' && route.request().method() === 'GET'
          && state.bootstrapBody.contextualAreas?.DRL?.LOP?.navPermissions?.includes('drl.class.read')) {
        const query = new URL(route.request().url()).searchParams;
        return route.fulfill({ json: {
          items: [], page: { number: Number(query.get('page') ?? 0), size: Number(query.get('size') ?? 20),
            totalElements: 0, totalPages: 0 },
          allowedActions: [], meta: { moduleCode: 'DRL', scope: 'LOP' },
        } });
      }
      if (pathname === '/api/ctsv/drl/quan-ly/bieu-mau' && route.request().method() === 'GET'
          && state.bootstrapBody.managementPermissions?.DRL?.includes('drl.round.manage')) {
        return route.fulfill({ json: {
          items: [], page: { number: 0, size: 20, totalElements: 0, totalPages: 0 },
          allowedActions: ['create'], meta: { moduleCode: 'DRL', scope: 'QUAN_LY' },
        } });
      }
      if (pathname === '/api/ctsv/drl/quan-ly/dot' && route.request().method() === 'GET'
          && ['drl.round.read', 'drl.round.manage', 'drl.record.review', 'drl.record.adjust', 'drl.round.approve']
            .some((perm) => state.bootstrapBody.managementPermissions?.DRL?.includes(perm))) {
        const canManage = Boolean(state.bootstrapBody.managementPermissions?.DRL?.includes('drl.round.manage'));
        return route.fulfill({ json: {
          items: [], page: { number: 0, size: Number(new URL(route.request().url()).searchParams.get('size') ?? 20), totalElements: 0, totalPages: 0 },
          allowedActions: canManage ? ['create'] : [], meta: { moduleCode: 'DRL', scope: 'QUAN_LY' },
        } });
      }
      if (pathname === '/api/ctsv/drl/quan-ly/dot/hoc-ky' && route.request().method() === 'GET'
          && state.bootstrapBody.managementPermissions?.DRL?.includes('drl.round.manage')) {
        return route.fulfill({ json: {
          items: [], page: { number: 0, size: 20, totalElements: 0, totalPages: 0 },
          allowedActions: [], meta: { moduleCode: 'DRL', scope: 'QUAN_LY' },
        } });
      }
      return route.fulfill({ status: 404, json: { errorCode: 'RESOURCE_NOT_FOUND', authzAction: 'NONE' } });
    });

    const login = async () => {
      await page.goto(origin);
      await page.getByLabel('Tên đăng nhập', { exact: true }).fill(state.authProfile.username);
      await page.getByLabel('Mật khẩu', { exact: true }).fill('synthetic-pass');
      await page.getByRole('button', { name: 'Đăng nhập', exact: true }).click();
      await waitVisible(page.getByRole('heading', { name: 'Tổng quan', exact: true }));
    };

    try {
      await fn({ page, state, apiCalls, personalLifecycles, login });
      assert.deepEqual(pageErrors, [], `Unexpected page errors in ${name}: ${pageErrors.join('; ')}`);
      passed++;
      console.log(`PASS ${name} (Chrome + Vite DEV + HTTP STUB, ${viewport.width}x${viewport.height})`);
    } finally {
      await context.close();
    }
  }

  // 1. Authorized student (CA_NHAN ACTIVE) + 0 legacy probes at login
  await runCase(
    'AUTHZ06-B01-student-active-zero-legacy-probes',
    {
      state: {
        bootstrapBody: baseSnapshot({
          contextualAreas: {
            DRL: {
              CA_NHAN: {
                mode: 'ACTIVE',
                roleAccess: [{ roleCode: 'sinh_vien', mode: 'ACTIVE' }],
                navPermissions: ['drl.self.read', 'drl.self.interact'],
              },
            },
          },
        }),
      },
    },
    async ({ page, apiCalls, personalLifecycles, login }) => {
      await login();
      assert.equal(
        await page.locator('main#ctsv-main').getAttribute('data-content-skin'),
        'editorial',
        'HomePage must render under isolated editorial skin',
      );
      assert.ok(!apiCalls.includes('/api/ctsv/nen-tang/toi/quyen-giao-dien'), 'Must not call legacy probe at login');
      assert.ok(!apiCalls.includes('/api/ctsv/toi/thong-bao'), 'Must not auto-fetch notifications at login');
      assert.equal(apiCalls.filter((p) => p === '/api/ctsv/nen-tang/toi/quyen-han').length, 1);

      await waitVisible(page.getByText('Đã kết nối', { exact: true }).first());
      await assertOnlyPersonalDrlNavigation(page);
      assert.ok(!apiCalls.some((p) => p.startsWith('/api/ctsv/drl/')), 'Login must not prefetch personal ballots');
      assert.equal(await page.getByText('Chưa có khu vực được cấp quyền', { exact: true }).count(), 0);
      await page.goto(origin + '/ca-nhan/drl?roundLifecycle=ACTIVE');
      await waitVisible(page.getByRole('heading', { name: 'Điểm rèn luyện', exact: true }));
      assert.equal(
        await page.locator('main#ctsv-main').getAttribute('data-content-skin'),
        'editorial',
        'DrlAreaPage must render under isolated editorial skin',
      );
      await waitVisible(page.getByText('Chưa có phiếu đánh giá',{exact:true}));
      assert.equal(await page.locator('main').getByRole('tab').count(), 0);
      assert.ok(apiCalls.includes('/api/ctsv/drl/ca-nhan/phieu'));
      assert.deepEqual(personalLifecycles.sort(), ['ACTIVE','HISTORY']);
      await assertNoHorizontalOverflow(page);
      if (screenshotDir) {
        await page.screenshot({ path: join(screenshotDir, 'drl101-personal-1920x1080.png') });
      }
    },
  );

  // 2. HISTORY_ONLY direct access keeps published history even when the URL asks for ACTIVE.
  await runCase(
    'AUTHZ06-B02-history-only-direct-route-960',
    {
      viewport: { width: 960, height: 540 },
      state: {
        bootstrapBody: baseSnapshot({
          contextualAreas: {
            DRL: {
              CA_NHAN: {
                mode: 'HISTORY_ONLY',
                roleAccess: [{ roleCode: 'sinh_vien', mode: 'HISTORY_ONLY' }],
                navPermissions: ['drl.self.read'],
              },
            },
          },
        }),
      },
    },
    async ({ page, apiCalls, personalLifecycles, login }) => {
      await login();
      await page.goto(origin + '/ca-nhan/drl?roundLifecycle=ACTIVE');
      await waitVisible(page.getByRole('heading', { name: 'Điểm rèn luyện', exact: true }));
      await waitVisible(page.locator('main').getByText('Chỉ xem lịch sử', { exact: true }));
      await assertOnlyPersonalDrlNavigation(page);
      await waitVisible(page.getByText('Chưa có phiếu đánh giá',{exact:true}));
      assert.equal(await page.locator('main').getByRole('tab').count(),0);
      assert.ok(apiCalls.includes('/api/ctsv/drl/ca-nhan/phieu'));
      assert.deepEqual(personalLifecycles, ['HISTORY']);
      await assertNoHorizontalOverflow(page);
      if (screenshotDir) {
        await page.screenshot({ path: join(screenshotDir, 'drl101-history-960x540.png') });
      }
    },
  );

  // 3. Multi-role user keeps authorized direct routes, sees no unreleased menu, and retains shell controls.
  await runCase(
    'AUTHZ06-B03-multi-role-all-areas-and-shell-controls',
    {
      state: {
        authProfile: {
          accountId: 'acc-multi',
          username: 'cb.kiemnhiem',
          displayName: 'Trần Kiêm Nhiệm',
          functions: [{ code: 'auth.accounts.manage', active: true }],
        },
        bootstrapBody: baseSnapshot({
          identity: { userId: '200', studentId: '502', staffId: '801' },
          authFunctions: ['ctsv.access', 'auth.accounts.manage'],
          platformPermissions: ['ctsv.roles.manage', 'ctsv.sync.manage'],
          managementPermissions: {
            DRL: ['drl.round.read', 'drl.round.manage', 'drl.signing.reconcile'],
          },
          contextualAreas: {
            DRL: {
              CA_NHAN: { mode: 'ACTIVE', roleAccess: [{ roleCode: 'sinh_vien', mode: 'ACTIVE' }], navPermissions: ['drl.self.read'] },
              LOP: {
                mode: 'ACTIVE',
                roleAccess: [
                  { roleCode: 'gvcn', mode: 'ACTIVE' },
                  { roleCode: 'lop_truong', mode: 'HISTORY_ONLY' },
                ],
                navPermissions: ['drl.class.read'],
              },
              DON_VI: { mode: 'HISTORY_ONLY', roleAccess: [{ roleCode: 'khoa', mode: 'HISTORY_ONLY' }], navPermissions: ['drl.unit.read'] },
            },
          },
        }),
      },
    },
    async ({ page, apiCalls, login }) => {
      await login();
      // No topStrip breadcrumb, no FunctionSearch trigger, no footer
      assert.equal(await page.getByRole('navigation', { name: 'Đường dẫn', exact: true }).count(), 0);
      assert.equal(await page.getByRole('button', { name: 'Tìm chức năng', exact: true }).count(), 0);
      assert.equal(await page.locator('footer').count(), 0);
      assert.ok(!apiCalls.includes('/api/ctsv/toi/thong-bao'), 'Must not fetch notifications at login');

      const nav = page.getByRole('navigation', { name: 'Chức năng CTSV', exact: true });
      await waitVisible(nav.getByRole('button', { name: 'Quản trị hệ thống', exact: true }));
      await waitVisible(nav.getByRole('button', { name: 'Điểm rèn luyện', exact: true }));
      async function checkDrlLinks() {
        const paths = await page.locator('a[href^="/quan-ly/drl"],a[href^="/don-vi/drl"]').evaluateAll(
          links => [...new Set(links.map(link => link.pathname))].sort());
        assert.deepEqual(paths, ['/don-vi/drl', '/quan-ly/drl/bieu-mau', '/quan-ly/drl/doi-soat',
          '/quan-ly/drl/dot', '/quan-ly/drl/ket-qua']);
      }
      await checkDrlLinks();
      if (screenshotDir) {
        await page.screenshot({ path: `${screenshotDir}/authz06-desktop-home.png`, fullPage: false });
      }
      await page.goto(origin + '/lop/drl?roundLifecycle=ACTIVE');
      await waitVisible(page.getByRole('heading', { name: 'Danh sách lớp được giao', exact: true }));
      assert.ok(apiCalls.includes('/api/ctsv/drl/lop/lop-dot'));
      assert.equal(await page.getByRole('tab').count(), 2);
      assert.ok(await page.locator('a[href^="/lop/drl"]').count() > 0);
      for (const [route, heading] of [
        ['/don-vi/drl', 'Chưa có đợt đánh giá'],
        ['/quan-ly/drl', 'Quản lý Điểm rèn luyện toàn trường'],
        ['/quan-ly/drl/ket-qua', 'Thống kê'],
        ['/quan-ly/drl/doi-soat', 'Đối soát ký số'],
      ]) {
        await page.goto(origin + route);
        await waitVisible(page.getByRole('heading', { name: heading, exact: true }));
        assert.equal(await page.getByRole('heading', { name: 'Chưa mở', exact: true }).count(), route === '/quan-ly/drl' ? 1 : 0);
        await checkDrlLinks();
      }
      assert.equal(await page.locator('main code').count(), 0, 'The status page must not expose raw permission codes');
      if (screenshotDir) {
        await page.screenshot({ path: join(screenshotDir, 'drl101-management-1920x1080.png') });
      }
      for (const route of ['/lop/drl/khong-ton-tai', '/quan-ly/drl/khong-ton-tai', '/quan-ly/drl/dot/1']) {
        await page.goto(origin + route);
        await waitVisible(page.getByRole('heading', { name: 'Không tìm thấy trang', exact: true }));
      }
      assert.deepEqual([...new Set(apiCalls.filter((p) => p.startsWith('/api/ctsv/drl/')))],
        ['/api/ctsv/drl/lop/lop-dot', '/api/ctsv/drl/don-vi/dot', '/api/ctsv/drl/quan-ly/ket-qua/hoc-ky',
          '/api/ctsv/drl/quan-ly/doi-soat'], 'Only the DRL lists opened above may load data');

      // Open/close notification bell popover via click + Esc (focus returns to bell button, 0 backend probe)
      const notifyBtn = page.getByRole('button', { name: 'Thông báo', exact: true });
      await notifyBtn.click();
      const notifyDialog = page.getByRole('dialog', { name: 'Thông báo', exact: true });
      await waitVisible(notifyDialog);
      await waitVisible(notifyDialog.getByText('Hiện chưa có thông báo mới', { exact: true }));
      assert.equal(
        await notifyDialog.getByRole('link', { name: 'Xem tất cả thông báo', exact: true }).getAttribute('href'),
        '/thong-bao',
      );
      if (screenshotDir) {
        await page.screenshot({ path: `${screenshotDir}/authz06-desktop-notify.png`, fullPage: false });
      }
      assert.ok(!apiCalls.includes('/api/ctsv/toi/thong-bao'), 'Opening popover must not auto-probe legacy API');
      await page.keyboard.press('Escape');
      await waitDetached(notifyDialog);
      await page.waitForFunction(
        () => document.activeElement?.getAttribute('aria-label') === 'Thông báo',
        null,
        { timeout: 5000 },
      );

      // Collapse and expand sidebar toggle (persists localStorage and keeps popover usable in collapsed rail)
      const collapseBtn = page.getByRole('button', { name: 'Thu gọn thanh điều hướng', exact: true });
      assert.equal(await collapseBtn.getAttribute('aria-expanded'), 'true');
      await collapseBtn.click();
      const expandBtn = page.getByRole('button', { name: 'Mở rộng thanh điều hướng', exact: true });
      await waitVisible(expandBtn);
      assert.equal(await expandBtn.getAttribute('aria-expanded'), 'false');
      assert.equal(
        await page.evaluate(() => localStorage.getItem('ctsv.ui.sidebar-collapsed')),
        'true',
      );
      await notifyBtn.click();
      await waitVisible(notifyDialog);
      const collapsedOverflow = await page.evaluate(() => document.documentElement.scrollWidth - window.innerWidth);
      assert.equal(
        collapsedOverflow,
        0,
        `Collapsed popover must not overflow horizontally, got ${collapsedOverflow}px`,
      );
      await page.keyboard.press('Escape');
      await waitDetached(notifyDialog);
      await expandBtn.click();
      await waitVisible(collapseBtn);
      await page.goto(origin + '/quan-ly/drl/bieu-mau');
      await waitVisible(page.getByRole('heading', { name: 'Biểu mẫu tiêu chí', exact: true }));
      await waitVisible(page.getByRole('button', { name: 'Tạo biểu mẫu', exact: true }));
      await checkDrlLinks();
      assert.ok(apiCalls.includes('/api/ctsv/drl/quan-ly/bieu-mau'));
      await page.goto(origin + '/quan-ly/drl/dot');
      await waitVisible(page.getByRole('heading', { name: 'Đợt đánh giá', exact: true }));
      await waitVisible(page.getByRole('button', { name: 'Tạo đợt', exact: true }));
      await checkDrlLinks();
      assert.ok(apiCalls.includes('/api/ctsv/drl/quan-ly/dot'));
    },
  );

  // 4. Direct unauthorized deep-link blocked locally (0 wasted backend calls)
  await runCase(
    'AUTHZ06-B04-direct-unauthorized-deeplink-blocked',
    {
      state: {
        bootstrapBody: baseSnapshot({
          contextualAreas: {
            DRL: {
              CA_NHAN: { mode: 'ACTIVE', roleAccess: [{ roleCode: 'sinh_vien', mode: 'ACTIVE' }], navPermissions: ['drl.self.read'] },
            },
          },
        }),
      },
    },
    async ({ page, apiCalls, login }) => {
      await login();
      for (const path of ['/lop/drl', '/don-vi/drl', '/quan-ly/drl']) {
        await page.goto(origin + path);
        await waitVisible(page.getByRole('heading', { name: 'Không có quyền truy cập', exact: true }));
        assert.equal(await page.getByRole('heading', { name: 'Chưa mở', exact: true }).count(), 0, path);
        assert.deepEqual(apiCalls.filter((p) => p.startsWith('/api/ctsv/drl/')), [], path);
      }
    },
  );

  // 5. Empty areas (no active/completed rounds)
  await runCase(
    'AUTHZ06-B05-empty-areas-hides-drl-menus',
    {
      state: {
        bootstrapBody: baseSnapshot(),
      },
    },
    async ({ page, login }) => {
      await login();
      const nav = page.getByRole('navigation', { name: 'Chức năng CTSV', exact: true });
      assert.equal(await nav.getByRole('button', { name: 'Cá nhân', exact: true }).count(), 0);
      await waitVisible(page.getByText('Chưa có chức năng để truy cập', { exact: true }));
    },
  );

  // 6. Pure AUTH_ADMIN with 403 CTSV_ACCESS_DENIED still uses AuthAdminPage
  await runCase(
    'AUTHZ06-B06-pure-auth-admin-independent-of-ctsv-403',
    {
      state: {
        authProfile: {
          accountId: 'acc-auth-admin',
          username: 'auth.only',
          displayName: 'Quản trị Auth thuần',
          functions: [{ code: 'auth.accounts.manage', active: true }],
        },
        bootstrapStatus: 403,
        bootstrapBody: { errorCode: 'CTSV_ACCESS_DENIED', authzAction: 'NONE', detail: 'No L1A user' },
      },
    },
    async ({ page, login }) => {
      await login();
      await waitVisible(page.getByText('Tài khoản chưa được kích hoạt quyền CTSV', { exact: true }));
      const nav = page.getByRole('navigation', { name: 'Chức năng CTSV', exact: true });
      await nav.getByRole('link', { name: 'Quản trị tài khoản', exact: true }).click();
      await waitVisible(page.getByRole('heading', { name: 'Quản trị tài khoản', exact: true }));
      assert.equal(
        await page.locator('main#ctsv-main').getAttribute('data-content-skin'),
        'editorial',
        'AuthAdminPage must run under editorial skin independently of CTSV bootstrap 403',
      );
      await waitVisible(page.getByRole('button', { name: 'Tạo tài khoản', exact: true }));
      assert.equal(await nav.getByRole('link', { name: 'Phân quyền CTSV', exact: true }).count(), 0);
    },
  );

  // 7. degradedModules localized warning + Retry recovery
  await runCase(
    'AUTHZ06-B07-degraded-modules-banner-and-retry',
    {
      state: {
        bootstrapBody: baseSnapshot({
          platformPermissions: ['ctsv.roles.manage'],
          degradedModules: ['DRL'],
        }),
      },
    },
    async ({ page, state, login }) => {
      await login();
      await waitVisible(page.getByText('Phân hệ Điểm rèn luyện tạm thời gián đoạn', { exact: true }));
      const nav = page.getByRole('navigation', { name: 'Chức năng CTSV', exact: true });
      await waitVisible(nav.getByRole('link', { name: 'Phân quyền CTSV', exact: true }));
      await assertOnlyPersonalDrlNavigation(page);
      await page.goto(origin + '/ca-nhan/drl');
      await waitVisible(page.getByText('Phân hệ Điểm rèn luyện tạm thời gián đoạn', { exact: true }));

      state.bootstrapBody = baseSnapshot({
        authzRevision: 'c4-u1',
        platformPermissions: ['ctsv.roles.manage'],
        contextualAreas: {
          DRL: {
            CA_NHAN: { mode: 'ACTIVE', roleAccess: [{ roleCode: 'sinh_vien', mode: 'ACTIVE' }], navPermissions: ['drl.self.read'] },
          },
        },
        degradedModules: [],
      });
      await page.getByRole('button', { name: 'Thử lại', exact: true }).click();
      await waitDetached(page.getByText('Phân hệ Điểm rèn luyện tạm thời gián đoạn', { exact: true }));
      await waitVisible(page.getByRole('heading', { name: 'Điểm rèn luyện', exact: true }));
      await page.waitForFunction(() => document.activeElement?.matches('main h1')
        && document.activeElement.textContent.trim() === 'Điểm rèn luyện');
      await assertOnlyPersonalDrlNavigation(page);
    },
  );

  // 8. Hot mid-session permission revocation without logout (visibilitychange)
  await runCase(
    'AUTHZ06-B08-hot-permission-revocation-no-logout',
    {
      state: {
        bootstrapBody: baseSnapshot({
          authzRevision: 'c4-u1',
          managementPermissions: {
            DRL: ['drl.round.read', 'drl.signing.reconcile'],
          },
        }),
      },
    },
    async ({ page, state, apiCalls, login }) => {
      await login();
      const loginsBefore = apiCalls.filter((p) => p === '/api/xac-thuc/dang-nhap').length;
      await page.goto(origin + '/quan-ly/drl/doi-soat');
      await waitForUrl(page, /\/quan-ly\/drl\/doi-soat$/);
      await waitVisible(page.getByRole('heading', { name: 'Đối soát ký số', exact: true }));
      assert.ok(apiCalls.includes('/api/ctsv/drl/quan-ly/doi-soat'));

      // Admin unticks drl.signing.reconcile mid-session -> visibilitychange hot-syncs WITHOUT logout
      // With /quan-ly/drl/dot released and drl.round.read retained, fallback lands on the surviving sibling /quan-ly/drl/dot.
      state.bootstrapBody = baseSnapshot({
        authzRevision: 'c4-u2',
        managementPermissions: {
          DRL: ['drl.round.read'],
        },
      });
      await page.evaluate(() => document.dispatchEvent(new Event('visibilitychange')));

      await page.waitForURL((url) => url.pathname === '/quan-ly/drl/dot' && !url.search);
      await waitVisible(page.getByRole('heading', { name: 'Đợt đánh giá', exact: true }));
      assert.equal(await page.getByRole('button', { name: 'Tạo đợt', exact: true }).count(), 0);
      assert.equal(
        await page.locator(
          'a[href^="/quan-ly/drl"]:not([href="/quan-ly/drl/dot"]):not([href="/quan-ly/drl/ket-qua"]), '
          + 'a[href^="/ca-nhan/drl"], a[href^="/lop/drl"], a[href^="/don-vi/drl"]',
        ).count(),
        0,
      );
      assert.ok(apiCalls.includes('/api/ctsv/drl/quan-ly/dot'));
      await waitVisible(page.getByText(/Quyền truy cập của bạn vừa được cập nhật/));
      await page.getByRole('button', { name: 'Đóng thông báo', exact: true }).click();
      await waitDetached(page.getByText(/Quyền truy cập của bạn vừa được cập nhật/));
      assert.equal(apiCalls.filter((p) => p === '/api/xac-thuc/dang-nhap').length, loginsBefore, 'Must NOT force re-login');
    },
  );

  // 9. Mobile 390x844 drawer, Escape focus return, zero horizontal overflow
  await runCase(
    'AUTHZ06-B09-mobile-390-drawer-and-no-horizontal-overflow',
    {
      viewport: { width: 390, height: 844 },
      state: {
        bootstrapBody: baseSnapshot({
          contextualAreas: {
            DRL: {
              CA_NHAN: { mode: 'HISTORY_ONLY', roleAccess: [{ roleCode: 'sinh_vien', mode: 'HISTORY_ONLY' }], navPermissions: ['drl.self.read'] },
            },
          },
        }),
      },
    },
    async ({ page, login }) => {
      await login();
      await page.goto(origin + '/ca-nhan/drl?roundLifecycle=HISTORY');
      await waitVisible(page.getByRole('heading', { name: 'Điểm rèn luyện', exact: true }));
      await assertNoHorizontalOverflow(page);
      if (screenshotDir) {
        await page.screenshot({ path: join(screenshotDir, 'drl101-history-390x844.png') });
      }

      const toggle = page.getByRole('button', { name: 'Mở menu', exact: true });
      await waitVisible(toggle);
      await toggle.click();
      await assertOnlyPersonalDrlNavigation(page);
      if (screenshotDir) {
        await page.screenshot({ path: `${screenshotDir}/authz06-mobile-drawer.png`, fullPage: false });
      }
      // Opening notification popover inside mobile drawer stays within 390px; 1st Esc closes popover, 2nd Esc closes drawer
      await page.getByRole('button', { name: 'Thông báo', exact: true }).click();
      const mobileNotify = page.getByRole('dialog', { name: 'Thông báo', exact: true });
      await waitVisible(mobileNotify);
      const popoverOverflow = await page.evaluate(() => document.documentElement.scrollWidth - window.innerWidth);
      assert.equal(popoverOverflow, 0, `Mobile 390px popover must not overflow horizontally, got ${popoverOverflow}px`);
      await page.keyboard.press('Escape');
      await waitDetached(mobileNotify);
      await page.keyboard.press('Escape');
      await page.waitForFunction(() => document.activeElement?.id === 'navigation-toggle', null, { timeout: 5000 });
      await page.getByRole('link', { name: 'DUT · Trang chủ', exact: true }).focus();
      await page.keyboard.press('Enter');
      await waitVisible(page.getByRole('heading', { name: 'Tổng quan', exact: true }));
      await page.waitForURL((url) => url.pathname === '/' && !url.search);
    },
  );

  console.log(`ALL ${passed}/9 AUTHZ-06 browser scenarios PASSED (Chrome + Vite DEV + HTTP STUB, 0 DB writes)`);
}
