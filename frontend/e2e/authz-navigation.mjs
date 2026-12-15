// Real-browser verification for AUTHZ-06 (Vite DEV + real Chrome via playwright-core + controlled HTTP stubs, 0 DB writes).
import { chromium } from 'playwright-core';
import assert from 'node:assert/strict';

const origin = process.env.CTSV_FRONTEND_ORIGIN ?? 'http://127.0.0.1:5173';
const screenshotDir = process.env.AUTHZ_SCREENSHOT_DIR ?? '';
const browser = await chromium.launch({ channel: 'chrome', headless: true });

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

async function runCase(name, options, fn) {
  const viewport = options.viewport ?? { width: 1920, height: 1080 };
  const context = await browser.newContext({ viewport });
  const page = await context.newPage();
  page.setDefaultTimeout(8000);

  const pageErrors = [];
  const apiCalls = [];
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
    await fn({ page, state, apiCalls, login });
    assert.deepEqual(pageErrors, [], `Unexpected page errors in ${name}: ${pageErrors.join('; ')}`);
    passed++;
    console.log(`PASS ${name} (Chrome + Vite DEV + HTTP STUB, ${viewport.width}x${viewport.height})`);
  } finally {
    await context.close();
  }
}

try {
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
    async ({ page, apiCalls, login }) => {
      await login();
      assert.equal(
        await page.locator('main#ctsv-main').getAttribute('data-content-skin'),
        'editorial',
        'HomePage must render under isolated editorial skin',
      );
      assert.ok(!apiCalls.includes('/api/ctsv/nen-tang/toi/quyen-giao-dien'), 'Must not call legacy probe at login');
      assert.ok(!apiCalls.includes('/api/ctsv/toi/thong-bao'), 'Must not auto-fetch notifications at login');
      assert.equal(apiCalls.filter((p) => p === '/api/ctsv/nen-tang/toi/quyen-han').length, 1);

      const nav = page.getByRole('navigation', { name: 'Chức năng CTSV', exact: true });
      await nav.getByRole('link', { name: 'Điểm rèn luyện', exact: true }).click();
      await waitForUrl(page, /\/ca-nhan\/drl\?roundLifecycle=ACTIVE$/);
      await waitVisible(page.getByRole('heading', { name: 'Điểm rèn luyện của tôi', exact: true }));
      assert.equal(
        await page.locator('main#ctsv-main').getAttribute('data-content-skin'),
        'editorial',
        'DrlAreaPage must render under isolated editorial skin',
      );
      assert.equal(await page.getByRole('tab', { name: 'Đang mở', exact: true }).getAttribute('aria-selected'), 'true');
      await page.getByRole('tab', { name: 'Lịch sử', exact: true }).click();
      await waitForUrl(page, /\/ca-nhan\/drl\?roundLifecycle=HISTORY$/);
    },
  );

  // 2. HISTORY_ONLY badge "Chỉ xem lịch sử" + read-only banner + no ACTIVE tab
  await runCase(
    'AUTHZ06-B02-history-only-badge-and-readonly-banner',
    {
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
    async ({ page, login }) => {
      await login();
      const nav = page.getByRole('navigation', { name: 'Chức năng CTSV', exact: true });
      const historyLink = nav.getByRole('link', { name: /Điểm rèn luyện.*Chỉ xem lịch sử/ });
      await waitVisible(historyLink);
      await historyLink.click();
      await waitForUrl(page, /\/ca-nhan\/drl\?roundLifecycle=HISTORY$/);
      await waitVisible(page.getByText('Chế độ lịch sử · Chỉ đọc', { exact: true }));
      assert.equal(await page.getByRole('tab', { name: 'Đang mở', exact: true }).count(), 0);
    },
  );

  // 3. Multi-role user (all 5 groups, dual-mode LOP, sidebar collapse, notification popover, no topStrip/footer)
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
      for (const groupLabel of ['Cá nhân', 'Lớp', 'Đơn vị', 'Điểm rèn luyện', 'Quản trị hệ thống']) {
        await waitVisible(nav.getByRole('button', { name: groupLabel, exact: true }));
      }
      const drlMgmtBtn = nav.getByRole('button', { name: 'Điểm rèn luyện', exact: true });
      if ((await drlMgmtBtn.getAttribute('aria-expanded')) !== 'true') {
        await drlMgmtBtn.click();
      }
      const drlMgmtPanel = nav.locator('#nav-panel-area-quan-ly-drl');
      assert.equal(await drlMgmtPanel.getByRole('link', { name: 'Điểm rèn luyện', exact: true }).count(), 0);
      for (const subLabel of ['Đợt đánh giá ĐRL', 'Kết quả & Thống kê', 'Biểu mẫu tiêu chí', 'Đối soát ký số']) {
        await waitVisible(drlMgmtPanel.getByRole('link', { name: subLabel, exact: true }));
      }
      if (screenshotDir) {
        await page.screenshot({ path: `${screenshotDir}/authz06-desktop-home.png`, fullPage: false });
      }
      const lopBtn = nav.getByRole('button', { name: 'Lớp', exact: true });
      if ((await lopBtn.getAttribute('aria-expanded')) !== 'true') {
        await lopBtn.click();
      }
      await nav.locator('#nav-panel-area-lop').getByRole('link', { name: 'Điểm rèn luyện', exact: true }).click();
      await waitVisible(page.getByText('Giảng viên chủ nhiệm · Đang mở', { exact: true }));
      await waitVisible(page.getByText('Lớp trưởng · Chỉ xem lịch sử', { exact: true }));
      if (screenshotDir) {
        await page.screenshot({ path: `${screenshotDir}/authz06-desktop-drl-lop.png`, fullPage: false });
      }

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
      assert.equal(
        await page.evaluate(() => document.documentElement.scrollWidth > window.innerWidth + 1),
        false,
        'Collapsed popover must not overflow horizontally',
      );
      await page.keyboard.press('Escape');
      await waitDetached(notifyDialog);
      await expandBtn.click();
      await waitVisible(collapseBtn);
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
      const before = apiCalls.length;
      await page.goto(origin + '/quan-ly/drl');
      await waitVisible(page.getByRole('heading', { name: 'Không có quyền truy cập', exact: true }));
      assert.ok(!apiCalls.slice(before).some((p) => p.includes('/quan-ly/drl')));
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
      await waitVisible(page.getByText('Chưa có khu vực được cấp quyền', { exact: true }));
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
      await waitVisible(nav.getByRole('button', { name: 'Cá nhân', exact: true }));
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
      const nav = page.getByRole('navigation', { name: 'Chức năng CTSV', exact: true });
      await nav.getByRole('link', { name: 'Đối soát ký số', exact: true }).click();
      await waitForUrl(page, /\/quan-ly\/drl\/doi-soat$/);
      await waitVisible(page.getByRole('heading', { name: 'Đối soát ký số', exact: true }));

      // Admin unticks drl.signing.reconcile mid-session -> visibilitychange hot-syncs WITHOUT logout
      state.bootstrapBody = baseSnapshot({
        authzRevision: 'c4-u2',
        managementPermissions: {
          DRL: ['drl.round.read'],
        },
      });
      await page.evaluate(() => document.dispatchEvent(new Event('visibilitychange')));

      await waitDetached(nav.getByRole('link', { name: 'Đối soát ký số', exact: true }));
      await waitForUrl(page, /\/quan-ly\/drl\/dot$/);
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
      const overflow = await page.evaluate(() => document.documentElement.scrollWidth > window.innerWidth + 1);
      assert.equal(overflow, false, 'Mobile 390px must not overflow horizontally');

      const toggle = page.getByRole('button', { name: 'Mở menu', exact: true });
      await waitVisible(toggle);
      await toggle.click();
      const nav = page.getByRole('navigation', { name: 'Chức năng CTSV', exact: true });
      await waitVisible(nav.getByRole('link', { name: /Điểm rèn luyện.*Chỉ xem lịch sử/ }));
      if (screenshotDir) {
        await page.screenshot({ path: `${screenshotDir}/authz06-mobile-drawer.png`, fullPage: false });
      }
      // Opening notification popover inside mobile drawer stays within 390px; 1st Esc closes popover, 2nd Esc closes drawer
      await page.getByRole('button', { name: 'Thông báo', exact: true }).click();
      const mobileNotify = page.getByRole('dialog', { name: 'Thông báo', exact: true });
      await waitVisible(mobileNotify);
      const popoverOverflow = await page.evaluate(() => document.documentElement.scrollWidth > window.innerWidth + 1);
      assert.equal(popoverOverflow, false, 'Mobile 390px popover must not overflow horizontally');
      await page.keyboard.press('Escape');
      await waitDetached(mobileNotify);
      await page.keyboard.press('Escape');
      await page.waitForFunction(() => document.activeElement?.id === 'navigation-toggle', null, { timeout: 5000 });
    },
  );

  console.log(`ALL ${passed}/9 AUTHZ-06 browser scenarios PASSED (Chrome + Vite DEV + HTTP STUB, 0 DB writes)`);
} finally {
  await browser.close();
}
