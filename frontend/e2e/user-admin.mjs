// Real Chrome against Vite. All HTTP responses and people are synthetic.
import { chromium } from 'playwright-core';
import assert from 'node:assert/strict';
import { createAdminFixtures, registerAdminStubRoutes } from './authz-admin-stub.mjs';

const origin = process.env.CTSV_FRONTEND_ORIGIN ?? 'http://127.0.0.1:5179';
const screenshots = process.env.AUTHZ_SCREENSHOT_DIR;
const path = '/quan-tri/nguoi-dung';
const users = '/api/ctsv/nen-tang/quan-tri/nguoi-dung';
const authAccounts = '/api/xac-thuc/tai-khoan/';
const password = '/api/xac-thuc/toi/mat-khau';
const browser = await chromium.launch({ channel: 'chrome', headless: true });
const tag = '"' + 'a'.repeat(43) + '"';
const exact = { exact: true };
const inspect = (page) => page.locator('aside[aria-label="Chi tiết tài khoản"]');
const provision = (page) => page.getByRole('tab', { name: 'Cấp từ hồ sơ' }).click();
const staffFilter = (page) => page.getByLabel('Loại hồ sơ', exact).selectOption('staff');
const btn = (element, name) => element.getByRole('button', { name, exact: typeof name === 'string' });
const show = (el) => el.waitFor({ state: 'visible' });
const reason = 'Kiểm thử chức năng tài khoản';
let passed = 0;

async function accessTools(panel, branch) {
  const menu = panel.getByLabel('Thao tác ' + branch, exact);
  await show(menu);
  if (!await menu.evaluate((summary) => summary.parentElement.open)) await menu.click();
}

async function run(name, fn, { width = 1920, height = 1080, admin = true, authAdmin = admin, extraAccounts = 0 } = {}) {
  if (process.argv[2] === '--desktop' ? width < 960 : process.argv[2] && !name.startsWith(process.argv[2])) {
    return;
  }
  const context = await browser.newContext({ viewport: { width, height } });
  const page = await context.newPage();
  page.setDefaultTimeout(8000);
  const errors = [];
  page.on('pageerror', (e) => errors.push(e.name));
  const state = { operator: admin, lookups: [], received: [], attempts: [], checks: 0, modes: [], reads: 0, writes: 0, self: 0 };
  const fixtures = createAdminFixtures(null);
  const user = fixtures.identities.find((u) => u.userId === '10');
  const accountId = user.accountIds[0];
  const row = {
    accountId,
    username: 'canbo.01',
    fullName: user.fullName,
    userId: user.userId,
    tab: 'accounts',
    profileTypes: [],
    status: 'ACTIVE',
    authActive: true,
    ctsvAccess: true,
    identityActive: true,
    linkedAccountCount: 2,
    rootAdmin: false,
    profiles: [],
    allowedActions: ['update', 'resetPassword', 'lockAccount', 'lockIdentity'],
  };
  const root = {
    accountId: '00000000-0000-4000-8000-000000000099',
    username: 'auth.root',
    authActive: false,
    tab: 'accounts',
    status: 'LOCKED',
    rootAdmin: true,
    allowedActions: [],
  };
  const students = Array.from({ length: 102 }, (_, index) => ({
    tab: 'student',
    profileId: String(index + 1),
    code: String(index + 1).padStart(9, '0'),
    fullName: ['Nguyễn Minh Anh', 'Trần Khánh Linh', 'Lê Quốc Bảo', 'Võ Thanh Hà'][index % 4],
    suggestedEmail: 'synthetic@example.invalid',
    className: '22T2',
    facultyName: 'Công nghệ thông tin',
    cohortName: '2022',
    studyStatus: 'STUDYING',
    status: 'NO_ACCOUNT',
    allowedActions: ['create'],
    issues: [],
    eligibleForBatch: true,
  }));
  Object.assign(students[101], { eligibleForBatch: false, issues: ['EMAIL_CONFLICT'] });
  const directoryRows = [
    ...students.slice(0, extraAccounts).map((student, index) => ({
      ...row,
      accountId: '00000000-0000-4000-8010-' + String(index).padStart(12, '0'),
      username: student.code,
      fullName: student.fullName,
      profileTypes: ['student'],
      status: ['ACTIVE', 'ACTIVE', 'INCOMPLETE', 'LOCKED'][index % 4],
      allowedActions: index % 4 === 2 ? ['completeAccount'] : [],
    })),
    root,
    row,
  ];
  const staff = [
    {
      tab: 'staff',
      profileId: '81',
      code: '00081',
      fullName: 'Phạm Bảo Châu',
      employmentStatus: 'UNKNOWN',
      unitName: 'Phòng Công tác sinh viên',
      status: 'NO_ACCOUNT',
      allowedActions: ['create'],
      issues: ['STATUS_UNKNOWN'],
      eligibleForBatch: false,
    },
  ];
  const hooks = {
    onRequest({ pathname, method, body, url, headers }) {
      if (pathname.endsWith('/toi/quyen-han') && admin && !state.operator) {
        return {
          json: {
            authzRevision: 'c6-u4',
            identity: { userId: '1' },
            platformPermissions: ['ctsv.roles.manage'],
            authFunctions: ['ctsv.access'],
            managementPermissions: {},
            contextualAreas: {},
            degradedModules: [],
          },
        };
      }
      if (pathname === password) {
        state.self++;
        assert.equal(method, 'PUT');
        assert.equal(headers['x-csrf-protection'], '1');
        assert.ok(headers.authorization?.startsWith('Bearer '));
        assert.deepEqual(Object.keys(body).sort(), ['currentPassword', 'newPassword']);
        assert.ok(body.currentPassword === ' '.repeat(12) && body.newPassword === ' x ');
        return state.self === 1 ? { status: 400, json: { code: 'CURRENT_PASSWORD_INVALID' } } : { status: 204 };
      }
      if (pathname === users + '/bo-loc') {
        state.lookups.push(url.searchParams.get('kind'));
        if (url.searchParams.get('id') === '999') {
          return { json: { items: [], page: { number: 0, size: 20, hasNext: false } } };
        }
        if (state.lookupFailed) {
          return { status: 503, json: { errorCode: 'SYNC_IN_PROGRESS' } };
        }
        return { json: { items: [{ id: '9', code: '22T2', name: 'Lớp thử' }], page: { number: 0, size: 20, hasNext: false } } };
      }
      if (!pathname.startsWith(users)) {
        return null;
      }
      state.received.push({ pathname, method });
      if (!state.operator) {
        return {
          status: 403,
          json: { errorCode: 'PERMISSION_REVOKED_OR_CHANGED', authzAction: 'RELOAD_CAPABILITIES' },
        };
      }
      if (pathname === users) {
        state.reads++;
        if (state.failList || (state.syncBusy && url.searchParams.get('profileType') !== 'system')) {
          return { status: 503, json: { errorCode: 'SYNC_IN_PROGRESS' } };
        }
        const tab = url.searchParams.get('tab');
        state.lastTab = tab;
        const keyword = url.searchParams.get('keyword')?.toLowerCase() || '';
        const profileType = url.searchParams.get('profileType');
        const all =
          tab === 'accounts' || tab === 'system'
            ? directoryRows.filter(
                (item) =>
                  [item.username, item.fullName].some((v) => v?.toLowerCase().startsWith(keyword)) &&
                  (!profileType ||
                    (!item.rootAdmin &&
                      (profileType === 'system'
                        ? !item.profileTypes?.length
                        : item.profileTypes?.includes(profileType)))),
              )
            : tab === 'staff'
              ? staff
              : students;
        const counts = { NO_ACCOUNT: 0, INCOMPLETE: 0, ACTIVE: 0, LOCKED: 0 };
        for (const item of all) {
          counts[item.status]++;
        }
        const filter = url.searchParams.get('status');
        const rows = all.filter((item) => !filter || item.status === filter);
        const number = Number(url.searchParams.get('page'));
        const size = Number(url.searchParams.get('size'));
        return {
          json: {
            counts,
            items: rows.slice(number * size, (number + 1) * size),
            page: { number, size, hasNext: (number + 1) * size < rows.length },
          },
        };
      }
      if (pathname === users + '/tai-khoan/' + accountId) {
        return { headers: { ETag: tag }, json: row };
      }
      if (pathname === users + '/tai-khoan/' + root.accountId) {
        return { json: root };
      }
      if (pathname === users + '/tai-khoan/' + accountId + '/hoan-tat') {
        assert.equal(headers['if-match'], tag);
        if (row.profiles.length) {
          assert.deepEqual(body.profiles, [{ profileType: 'staff', profileId: '81' }]);
          assert.ok(!('fullName' in body));
        } else assert.deepEqual(body.profiles, []);
        state.writes++;
        if (!row.profiles.length && state.writes === 1) {
          return { status: 409, json: { errorCode: 'BUSINESS_STATE_CONFLICT' } };
        }
        Object.assign(row, { status: 'ACTIVE', ctsvAccess: true, identityActive: true, allowedActions: ['update'] });
        return { status: 200, headers: { ETag: tag }, json: row };
      }
      if (pathname === users + '/tai-khoan') {
        assert.ok(headers['idempotency-key']);
        if (body.tab === 'system') {
          state.writes++;
          if (state.writes === 1) {
            state.firstKey = headers['idempotency-key'];
            return { status: 409, json: { errorCode: 'BUSINESS_STATE_CONFLICT' } };
          }
          assert.notEqual(headers['idempotency-key'], state.firstKey);
          assert.equal(body.username, 'cb.test.02');
          return { status: 201, headers: { ETag: tag }, json: { ...row, username: body.username } };
        }
        assert.equal(body.tab, 'student');
        assert.equal(body.profileId, '1');
        assert.ok(body.initialPassword.length === 1 && body.email === null);
        assert.ok(!('username' in body || 'fullName' in body));
        state.writes++;
        if (state.replay) {
          state.firstKey ??= headers['idempotency-key'];
          assert.equal(headers['idempotency-key'], state.firstKey);
          if (state.writes === 1) {
            return { status: 503, json: { errorCode: 'SYNC_IN_PROGRESS' } };
          }
          return { status: 201, headers: { ETag: tag, 'Idempotency-Replayed': 'true' }, json: row };
        }
        state.failList = true;
        const student = students[0];
        Object.assign(row, { username: student.code, fullName: student.fullName, profileTypes: ['student'] });
        Object.assign(student, {
          accountId,
          username: student.code,
          status: 'ACTIVE',
          eligibleForBatch: false,
          allowedActions: ['update'],
        });
        return {
          status: 201,
          headers: { ETag: tag },
          json: { ...row, username: student.code, fullName: student.fullName },
        };
      }
      if (pathname.endsWith('/mat-khau') || pathname.endsWith('/trang-thai')) {
        assert.equal(headers['if-match'], tag);
        state.writes++;
        if (pathname.endsWith('/mat-khau')) {
          assert.ok(body.newPassword.length === 5);
          return { status: 204 };
        }
        assert.equal(body.active, false);
        return { status: 412, json: { errorCode: 'ETAG_MISMATCH' } };
      }
      if (pathname.endsWith('/xem-truoc')) {
        assert.ok(!('sharedPassword' in body));
        state.modes.push(body.passwordMode);
        state.scope = body.selection;
        const ids = body.selection.profileIds ?? students.map((s) => s.profileId);
        const excluded = ids.includes('102') ? 1 : 0;
        assert.equal(body.format, 'compact');
        assert.ok(!('page' in body) && !('size' in body));
        return {
          json: {
            total: ids.length,
            selectionVersion: tag,
            counts: {
              ELIGIBLE: ids.length - excluded,
              CONFLICT: excluded,
              OUT_OF_SCOPE: 0,
              EXISTING: 0,
              MISSING_DATA: 0,
            },
            eligible: ids
              .filter((id) => id !== '102' && !(state.stale && id === '101'))
              .map((profileId) => ({ profileId, etag: tag })),
            excluded: excluded ? [{ profileId: '102', group: 'CONFLICT', issues: ['EMAIL_CONFLICT'] }] : [],
          },
        };
      }
      if (pathname.endsWith('/hang-loat')) {
        assert.equal(body.reason, reason);
        if (body.passwordMode === 'SHARED') {
          assert.ok(body.sharedPassword === ' x ');
        } else {
          assert.ok(!('sharedPassword' in body));
        }
        assert.ok(body.items.length <= 100 && body.items.every((i) => i.etag === tag && i.profileId !== '102'));
        const pairs = body.items.map(({ requestId, profileId }) => ({ requestId, profileId }));
        state.attempts.push(pairs);
        if (state.interrupt && state.attempts.length === 2) {
          return { status: 503, json: { errorCode: 'SYNC_IN_PROGRESS' } };
        }
        return {
          json: {
            created: pairs.length,
            skipped: 0,
            failed: 0,
            results: pairs.map((item) => ({ ...item, outcome: 'CREATED', replayed: false })),
          },
        };
      }
      if (pathname.endsWith('/doi-chieu')) {
        state.checks++;
        assert.deepEqual(Object.keys(body).sort(), ['items', 'tab']);
        assert.deepEqual(body.items, state.attempts.at(-1));
        return {
          json: {
            results: body.items.map((i) =>
              state.checks === 1 ? { ...i, state: 'UNKNOWN' } : { ...i, state: 'RECORDED', outcome: 'CREATED' },
            ),
          },
        };
      }
      throw new Error('Unexpected endpoint ' + pathname);
    },
  };
  const requests = [];
  try {
    await registerAdminStubRoutes({
      page,
      fixtures,
      hooks,
      isAdmin: admin,
      authAdmin,
      loginFixtures: [row, root],
      recordedRequests: requests,
    });
    await page.goto(origin + path);
    await fn({ page, state, requests, dialog: page.locator('dialog[open]').last(), user, accountId, root, row });
    assert.deepEqual(errors, []);
    console.log('PASS ' + name);
    passed++;
  } finally {
    await context.close();
  }
}
try {
  await run('B1 directory keeps account information in three columns', async ({ page, accountId, user }) => {
    const table = page.getByRole('table', { name: 'Danh sách tài khoản' });
    await show(table);
    assert.deepEqual(await table.getByRole('columnheader').allTextContents(), ['Người dùng', 'Trạng thái', 'Thao tác']);
    const account = table.getByRole('row', { name: /canbo\.01/ });
    const person = account.getByRole('cell').first();
    await show(person.getByText(user.fullName, exact));
    await show(person.getByText('Độc lập', exact));
    const link = account.getByRole('link', { name: 'Chi tiết', exact: true });
    assert.equal(new URL(await link.getAttribute('href'), origin).searchParams.get('accountId'), accountId);
    const root = table.getByRole('row', { name: /auth\.root/ });
    assert.equal(await root.getByText('Độc lập', exact).count(), 0);
    await show(root.getByText('Quản trị Auth gốc', exact));
    await link.focus();
    await page.keyboard.press('Enter');
    await page.waitForURL((url) => url.searchParams.get('accountId') === accountId);
  });
  await run('Empty legacy filters keep the selected workspace', async ({ page, state }) => {
    const accounts = page.getByRole('table', { name: 'Danh sách tài khoản' });
    await show(accounts);
    await page.goto(origin + path + '?tab=staff&unitId=%20+');
    await show(accounts);
    assert.equal(state.lastTab, 'accounts');
    assert.equal(await inspect(page).count(), 0);

    const before = state.received.length;
    await page.goto(origin + '/quan-tri/phan-quyen?tab=templates&activateAccountId=%20+');
    await show(page.getByRole('tab', { name: /Ma trận quyền/, selected: true }));
    await show(page.getByText('ctsv.roles.manage'));
    assert.equal(state.received.length, before);
    assert.equal(state.lookups.length, 0);
  });
  await run('B1 Access shows the three checks immediately and treats locks separately', async ({ page, row, requests }) => {
    const panel = inspect(page);
    const open = () => page.getByRole('button', { name: 'canbo.01', exact: true }).click();
    row.profiles = [{ profileId: '81', profileType: 'staff', code: '00081',
      authVerified: true, identityLinked: true, sourcePresent: true }];
    await open();
    await show(panel.getByText('Đủ điều kiện vào cổng', exact));
    for (const name of ['Đăng nhập', 'Danh tính CTSV', 'Hồ sơ liên kết']) {
      await show(panel.getByRole('heading', { name, exact: true }));
    }
    await show(panel.getByText('00081', exact));
    assert.equal(requests.filter(({ pathname }) => pathname.startsWith(authAccounts)).length, 0);
    const loginMenu = panel.getByLabel('Thao tác đăng nhập', exact);
    await loginMenu.press('Enter');
    await show(btn(panel, 'Đặt lại mật khẩu'));
    await page.keyboard.press('Escape');
    assert.ok(await loginMenu.evaluate((element) => document.activeElement === element));
    assert.equal(await btn(panel, 'Đặt lại mật khẩu').count(), 0);
    await loginMenu.press('Enter');
    await btn(panel, 'Khóa đăng nhập').press('Tab');
    const identityMenu = panel.getByLabel('Thao tác danh tính ctsv', exact);
    assert.ok(await identityMenu.evaluate((element) => document.activeElement === element));
    assert.equal(await loginMenu.evaluate((element) => element.parentElement.open), false);
    await btn(panel, 'Đóng ngăn chi tiết').click();

    Object.assign(row, {
      status: 'LOCKED',
      authActive: false,
      identityActive: false,
      allowedActions: ['unlockAccount', 'unlockIdentity', 'resetPassword'],
    });
    await open();
    await show(panel.getByText('Đăng nhập và danh tính đều bị khóa', exact));
    await show(btn(panel, 'Mở khóa đăng nhập'));
    await show(btn(panel, 'Mở khóa danh tính CTSV'));
    assert.equal(await btn(panel, 'Hoàn tất').count(), 0);
  }, { authAdmin: false, width: 960, height: 540 });
  await run('B1 Access reads Auth once without blocking account checks', async ({ page, requests, accountId }) => {
    const isAuthDetail = (url) => url.pathname === authAccounts + accountId;
    const foundationDetail = users + '/tai-khoan/' + accountId;
    const readOrder = [];
    page.on('response', (response) => {
      if (new URL(response.url()).pathname === foundationDetail) readOrder.push('Foundation response');
    });
    page.on('request', (request) => {
      if (isAuthDetail(new URL(request.url()))) readOrder.push('Auth request');
    });
    const release = Promise.withResolvers();
    await page.route(isAuthDetail, async (route) => {
      await release.promise;
      await route.fallback();
    });
    const panel = inspect(page);
    try {
      assert.equal(requests.filter(({ pathname }) => pathname === authAccounts + accountId).length, 0);
      const started = page.waitForRequest((request) => isAuthDetail(new URL(request.url()))).catch((error) => error);
      await page.getByRole('button', { name: 'canbo.01', exact: true }).click();
      await show(panel.getByText('Đủ điều kiện vào cổng', exact));
      await show(panel.getByRole('heading', { name: 'Hồ sơ liên kết', exact: true }));
      const request = await started;
      if (request instanceof Error) throw request;
      assert.deepEqual(readOrder, ['Foundation response', 'Auth request']);
      const menu = panel.getByLabel('Thao tác đăng nhập', exact);
      await menu.click();
      assert.equal(await btn(panel, 'Quản lý vai trò').count(), 0);
      release.resolve();
      await show(btn(panel, 'Quản lý vai trò'));
      await menu.press('Escape');
      assert.deepEqual(requests.filter(({ method, pathname }) =>
        method === 'GET' && (pathname.startsWith(authAccounts) || pathname.startsWith(users + '/tai-khoan/')))
        .map(({ pathname }) => pathname), [foundationDetail, authAccounts + accountId]);
    } finally {
      release.resolve();
    }
  });
  await run(
    'B directory loads detail on demand and preserves filters',
    async ({ page, state, accountId, root }) => {
      await show(page.getByRole('heading', { name: 'Quản lý người dùng' }));
      const table = page.getByRole('table', { name: 'Danh sách tài khoản' });
      await show(table);
      assert.equal(state.lastTab, 'accounts');
      const panel = page.locator('aside[aria-label="Chi tiết tài khoản"]');
      const detailReads = () => state.received.filter((r) => r.pathname.startsWith(users + '/tai-khoan/'));
      assert.equal(detailReads().length, 0);
      assert.equal(await panel.count(), 0);
      assert.equal(await page.getByRole('link', { name: 'Quản trị tài khoản', exact: true }).count(), 0);
      if (screenshots) {
        await page.screenshot({ path: screenshots + '/accounts-list.png' });
      }
      await page.getByRole('searchbox', { name: 'Tìm người dùng' }).fill('canbo');
      await page.waitForURL((url) => url.searchParams.get('keyword') === 'canbo');
      const w = (await table.boundingBox()).width;
      await table.getByText('canbo.01', exact).click();
      await accessTools(panel, 'đăng nhập');
      await show(panel.getByText(/Danh tính dùng chung/));
      assert.equal(detailReads().length, 1);
      assert.ok(detailReads()[0].pathname.endsWith(accountId));
      assert.ok((await table.boundingBox()).width < w);
      await show(btn(panel, 'Quản lý vai trò'));
      assert.equal(await btn(panel, 'Đặt lại mật khẩu').count(), 1);
      if (screenshots) {
        await page.screenshot({ path: screenshots + '/accounts-panel.png' });
      }
      await btn(panel, 'Đóng ngăn chi tiết').click();
      await panel.waitFor({ state: 'detached' });
      assert.equal((await table.boundingBox()).width, w);
      assert.equal(new URL(page.url()).searchParams.get('keyword'), 'canbo');
      assert.equal(await table.getByText('auth.root', exact).count(), 0);
      await btn(page, 'Xóa bộ lọc').click();
      await table.getByText('auth.root', exact).click();
      await show(panel.getByText('Quản trị Auth gốc', exact));
      assert.ok(detailReads().at(-1).pathname.endsWith(root.accountId));
      assert.equal(await btn(panel, 'Sửa danh tính').count(), 0);
      await show(btn(panel, 'Mở khóa đăng nhập'));
      assert.equal(await btn(panel, 'Khóa đăng nhập').count(), 0);
      await page.keyboard.press('Escape');
      await panel.waitFor({ state: 'detached' });
      assert.equal((await table.boundingBox()).width, w);
      assert.equal(new URL(page.url()).searchParams.get('keyword'), null);
      await page.getByRole('tab', { name: 'Vai trò đăng nhập', exact: true }).click();
      await show(page.getByRole('tab', { name: /Vai trò hệ thống/ }));
      assert.equal(state.writes, 0);
    },
    { extraAccounts: 8 },
  );
  await run(
    'B closing detail on the second page keeps the current rows',
    async ({ page, state }) => {
      await btn(page, 'Trang sau').click();
      await show(btn(page, 'canbo.01'));
      const before = state.reads;
      await page.getByRole('row').filter({ hasText: 'canbo.01' }).getByText('Độc lập', exact).click();
      await show(inspect(page).getByText(/Danh tính dùng chung/));
      await page.keyboard.press('Escape');
      await inspect(page).waitFor({ state: 'detached' });
      assert.equal(new URL(page.url()).searchParams.get('page'), '1');
      assert.equal(state.reads, before);
      await show(btn(page, 'canbo.01'));
      assert.equal(await btn(page, '000000001').count(), 0);
    },
    { extraAccounts: 20 },
  );
  await run('B verified profile can supply the name for completion', async ({ page, row, state, dialog }) => {
    Object.assign(row, {
      status: 'INCOMPLETE',
      ctsvAccess: false,
      identityActive: null,
      allowedActions: ['completeAccount'],
      profiles: [
        {
          profileType: 'staff',
          profileId: '81',
          code: '00081',
          authVerified: true,
          identityLinked: false,
          sourcePresent: true,
        },
      ],
    });
    await page.getByRole('button', { name: 'canbo.01', exact: true }).click();
    await btn(inspect(page), 'Hoàn tất').click();
    await dialog.getByLabel(/Lý do/).fill(reason);
    const result = page.waitForResponse((r) => r.url().endsWith('/hoan-tat'), { timeout: 3000 });
    await btn(dialog, 'Hoàn tất').click();
    assert.equal((await result).status(), 200);
    await show(page.getByText('Hoàn tất thành công.', exact));
    assert.equal(state.writes, 1);
  });
  await run('B role writes refresh the directory before leaving the modal', async ({ page, state, dialog }) => {
    await page.getByRole('button', { name: 'canbo.01', exact: true }).click();
    await accessTools(inspect(page), 'đăng nhập');
    await btn(inspect(page), 'Quản lý vai trò').click();
    await btn(dialog, 'Thu hồi').click();
    const before = state.reads;
    await btn(dialog, 'Xác nhận thu hồi').click();
    await show(dialog.getByText(/Đã thu hồi vai trò/));
    await page.goBack();
    await inspect(page).waitFor({ state: 'detached' });
    assert.ok(state.reads > before, 'The list must refresh even if Back unmounts the role editor');
  });
  await run('B fallback when sync is busy', async ({ page, state }) => {
    await show(page.getByText('canbo.01', exact));
    state.syncBusy = true;
    await page.getByRole('searchbox', { name: 'Tìm người dùng' }).fill('canbo');
    await show(page.getByText(/Nguồn đang đồng bộ/));
    await btn(page, 'Xem tài khoản độc lập').click();
    await show(page.getByText('canbo.01', exact));
    assert.equal(new URL(page.url()).searchParams.get('profileType'), 'system');
    assert.equal(new URL(page.url()).searchParams.get('keyword'), 'canbo');
  });
  for (const [width, height] of [
    [1920, 1080],
    [960, 540],
    [390, 844],
  ]) {
    await run(
      'Responsive layout ' + width,
      async ({ page, dialog }) => {
        const trigger = btn(page, 'canbo.01');
        const fitsTable = (name) =>
          page
            .getByRole('table', { name })
            .evaluate((el) => el.getBoundingClientRect().right <= el.parentElement.getBoundingClientRect().right + 1);
        await show(trigger);
        assert.ok(await fitsTable('Danh sách tài khoản'), 'Account actions should fit the table viewport');
        assert.equal(await inspect(page).count(), 0);
        assert.equal(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth), true);
        await trigger.focus();
        await page.keyboard.press('Enter');
        const panel = inspect(page);
        await accessTools(panel, 'đăng nhập');
        await show(btn(panel, 'Quản lý vai trò'));
        assert.equal(await panel.getAttribute('role'), width < 1440 ? 'dialog' : null);
        assert.equal(
          await panel.evaluate(
            (el) => el.scrollWidth <= el.clientWidth && el.getBoundingClientRect().right <= innerWidth,
          ),
          true,
        );
        if (screenshots && width < 1440) {
          await page.screenshot({ path: screenshots + '/account-detail-' + width + '.png' });
        }
        await page.keyboard.press('Escape');
        await show(panel);
        assert.equal(await btn(panel, 'Quản lý vai trò').count(), 0);
        await page.keyboard.press('Escape');
        await panel.waitFor({ state: 'detached' });
        assert.equal(await trigger.evaluate((el) => el === document.activeElement), true);
        await provision(page);
        await show(page.getByText('000000001', exact));
        assert.ok(await fitsTable('Hồ sơ chưa có tài khoản'), 'Provision actions should fit the table viewport');
        assert.equal(
          await page.getByText('000000001', exact).evaluate((el) => {
            const range = document.createRange();
            range.selectNodeContents(el);
            return range.getClientRects().length;
          }),
          1,
          'The student code should fit on one line',
        );
        assert.equal(await page.evaluate(() => Math.max(document.documentElement.scrollWidth - innerWidth, 0)), 0);
        if (screenshots) {
          await page.screenshot({ path: screenshots + '/users-' + width + '.png' });
        }
        await page.getByRole('tab', { name: 'Cấp từ hồ sơ' }).focus();
        await page.keyboard.press('ArrowLeft');
        await show(page.getByRole('table', { name: 'Danh sách tài khoản' }));
        await page.keyboard.press('ArrowRight');
        await staffFilter(page);
        await show(page.getByText('00081', exact));
        assert.equal(await page.getByRole('checkbox', { name: 'Chọn 00081' }).count(), 0);
        await show(page.getByText('Chưa rõ tình trạng'));
        const open = btn(page, /Tạo tài khoản/).first();
        await open.focus();
        await page.keyboard.press('Enter');
        await show(dialog);
        assert.equal(await dialog.evaluate((el) => el.scrollWidth <= el.clientWidth), true);
        await page.keyboard.press('Escape');
        await dialog.waitFor({ state: 'hidden' });
        assert.equal(await open.evaluate((el) => el === document.activeElement), true);
      },
      { width, height },
    );
  }
  await run(
    'Direct access denied',
    async ({ page, state }) => {
      await show(page.getByRole('heading', { name: 'Không có quyền truy cập' }));
      assert.equal(state.received.length, 0);
    },
    { admin: false },
  );
  await run('Create one and recover from failed list refresh', async ({ page, state, dialog }) => {
    await provision(page);
    await btn(page, /Tạo tài khoản/)
      .first()
      .click();
    const mail = dialog.getByLabel(/Email/);
    assert.equal(await mail.inputValue(), 'synthetic@example.invalid');
    await mail.fill('');
    await dialog.getByLabel('Mật khẩu ban đầu').fill(' ');
    await dialog.getByLabel(/Lý do/).fill(reason);
    await btn(dialog, 'Tạo tài khoản').click();
    await show(dialog.getByText(/Nhập từ 1 đến/));
    assert.equal(state.writes, 0);
    await dialog.getByLabel('Mật khẩu ban đầu').fill('x');
    await btn(dialog, 'Tạo tài khoản').dblclick();
    await show(page.getByText(/Chưa tải lại được danh sách/));
    state.failList = false;
    await btn(page, 'Thử lại').click();
    await show(page.getByText('000000002', exact));
    assert.equal(await page.getByText('000000001', exact).count(), 0);
    await page.getByRole('tab', { name: 'Tài khoản', exact: true }).click();
    const saved = page.getByRole('row').filter({ hasText: '000000001' });
    await show(saved.getByText('Đang hoạt động', exact));
    assert.equal(await btn(saved, /Tạo tài khoản/).count(), 0);
    await show(saved.getByRole('link', { name: 'Chi tiết' }));
    assert.equal(state.writes, 1);
  });

  await run('Admin navigation loads only the active directory and returns with a working filter', async ({ page, state }) => {
    await show(page.getByRole('table', { name: 'Danh sách tài khoản' }));
    const reads = state.reads;
    await page.getByRole('link', { name: 'Phân quyền CTSV', exact: true }).click();
    await show(btn(page, 'Cấp quyền mới'));
    assert.equal(state.reads, reads);
    await page.getByRole('link', { name: 'Quản lý người dùng', exact: true }).click();
    await show(page.getByRole('table', { name: 'Danh sách tài khoản' }));
    assert.equal(state.reads, reads + 1);
    await provision(page);
    await show(btn(page, 'Lớp'));
    assert.deepEqual(state.lookups, []);
  });
  await run('Restored filters distinguish a missing option from a failed request', async ({ page, state }) => {
    await show(page.getByRole('table', { name: 'Danh sách tài khoản' }));
    await page.goto(origin + path + '?tab=provision&profile=student&classId=999');
    await show(page.getByText('Không tìm thấy lớp đã chọn.', exact));
    await btn(page, 'Bỏ lọc lớp').click();
    await page.waitForURL((url) => !url.searchParams.has('classId'));
    state.lookupFailed = true;
    await btn(page, 'Khoa').click();
    await show(btn(page, 'Thử tải lại khoa'));
    state.lookupFailed = false;
    await btn(page, 'Thử tải lại khoa').click();
    await page.getByLabel('Khoa', exact).selectOption('9');
    await page.waitForURL((url) => url.searchParams.get('facultyId') === '9');
    await show(btn(page, 'Bỏ lọc khoa'));
    assert.deepEqual(state.lookups, ['classes', 'units', 'units']);
  });
  await run('Whole selection uses a single preview and cancellation keeps the list', async ({ page, state, dialog }) => {
    await provision(page);
    await btn(page, /Chọn mọi kết quả/).click();
    const reads = state.reads;
    await btn(page, /Xem trước tạo tài khoản/).click();
    await show(btn(dialog, 'Xác nhận tạo 101 tài khoản'));
    await btn(dialog, 'Hủy').click();
    await show(btn(page, 'Bỏ chọn'));
    assert.equal(state.reads, reads);
    assert.deepEqual(state.modes, ['PROFILE_CODE']);
    assert.equal(state.attempts.length, 0);
  });
  await run('Multi-page selection, change mode, clear password and filters', async ({ page, state, dialog }) => {
    await provision(page);
    await page.getByRole('checkbox', { name: 'Chọn 000000001' }).check();
    await btn(page, 'Trang sau').click();
    await page.getByRole('checkbox', { name: 'Chọn 000000021' }).check();
    await btn(page, /Xem trước tạo tài khoản/).click();
    await show(btn(dialog, 'Xác nhận tạo 2 tài khoản'));
    assert.deepEqual(state.scope, { profileIds: ['1', '21'] });
    const mode = dialog.getByLabel('Mật khẩu ban đầu');
    await mode.selectOption('SHARED');
    const shared = dialog.getByLabel('Mật khẩu chung', { exact: true });
    await shared.fill(' x ');
    await mode.selectOption('PROFILE_CODE');
    assert.equal(await shared.count(), 0);
    await mode.selectOption('SHARED');
    assert.equal(await shared.inputValue(), '');
    await shared.fill('  ');
    await dialog.getByLabel(/Lý do chung/).fill(reason);
    await btn(dialog, 'Xác nhận tạo 2 tài khoản').click();
    await show(dialog.getByText(/Nhập từ 1 đến/));
    assert.equal(state.attempts.length, 0);
    await shared.fill(' x ');
    await btn(dialog, 'Xác nhận tạo 2 tài khoản').click();
    await show(dialog.getByText('Đã xử lý 2 / 2 hồ sơ'));
    assert.equal(state.attempts.length, 1);
    assert.ok(!(await dialog.textContent()).includes(' x '));
    await btn(dialog, 'Về danh sách').click();
    await btn(page, /Chọn mọi kết quả/).click();
    assert.deepEqual(state.lookups, []);
    await btn(page, 'Lớp').click();
    assert.equal(await page.getByRole('searchbox', { name: 'Tìm lớp' }).getAttribute('maxlength'), '512');
    await page.getByLabel('Lớp', exact).selectOption('9');
    assert.deepEqual(state.lookups, ['classes']);
    await page.waitForURL((url) => url.searchParams.get('classId') === '9');
    assert.ok(await btn(page, /Xem trước tạo tài khoản/).isDisabled());
    await btn(page, /Chọn mọi kết quả/).click();
    await btn(page, /Xem trước tạo tài khoản/).click();
    await show(btn(dialog, 'Xác nhận tạo 101 tài khoản'));
    assert.deepEqual(state.scope, { filters: { classId: '9', status: 'NO_ACCOUNT' } });
    assert.deepEqual(state.lookups, ['classes']);
    assert.ok(state.modes.includes('SHARED') && state.modes.includes('PROFILE_CODE'));
  });
  await run(
    '101 confirmed, stale preview refused, recover lost response without repeating creation',
    async ({ page, state, dialog }) => {
      await provision(page);
      state.stale = true;
      await btn(page, /Chọn mọi kết quả/).click();
      await btn(page, /Xem trước tạo tài khoản/).click();
      await show(dialog.getByText(/Kiểm tra lại bộ lọc/));
      assert.ok(await btn(dialog, /Xác nhận tạo/).isDisabled());
      state.stale = false;
      state.interrupt = true;
      await btn(dialog, 'Thử lại').click();
      await show(btn(dialog, 'Xác nhận tạo 101 tài khoản'));
      await dialog.getByLabel(/Lý do chung/).fill(reason);
      await btn(dialog, 'Xác nhận tạo 101 tài khoản').click();
      await show(dialog.getByText('Lô đã dừng'));
      assert.deepEqual(
        state.attempts.map((a) => a.length),
        [100, 1],
      );
      assert.equal(new Set(state.attempts.flat().map((i) => i.requestId)).size, 101);
      const count = (key) => dialog.locator('dt', { hasText: key }).locator('+ dd').innerText();
      assert.equal(await count('Đã tạo'), '100');
      assert.equal(await count('Bỏ qua'), '1');
      await show(dialog.getByText('Hồ sơ #102 · Bỏ qua · Trùng email', exact));
      assert.equal(await count('Chưa rõ'), '1');
      await btn(dialog, 'Đối chiếu kết quả').click();
      await show(dialog.getByText(/Hồ sơ #101/));
      assert.equal(await count('Chưa rõ'), '1');
      await btn(dialog, 'Về danh sách').click();
      await btn(page, 'Đối chiếu lô trước').click();
      await btn(dialog, 'Đối chiếu kết quả').click();
      await show(dialog.getByText('Đã xử lý 102 / 102 hồ sơ'));
      assert.equal(await count('Đã tạo'), '101');
      assert.equal(state.attempts.length, 2);
      assert.equal(state.checks, 2);
      await btn(dialog, 'Về danh sách').click();
      state.attempts = [];
      state.checks = 0;
      await btn(page, /Chọn mọi kết quả/).click();
      await btn(page, /Xem trước tạo tài khoản/).click();
      await dialog.getByLabel(/Lý do chung/).fill(reason);
      await btn(dialog, 'Xác nhận tạo 101 tài khoản').click();
      await btn(dialog, 'Đối chiếu kết quả').click();
      await show(dialog.getByText(/Hồ sơ #101/));
      await btn(dialog, 'Kết thúc đối chiếu').click();
      await btn(page, /Chọn mọi kết quả/).click();
      assert.ok(await btn(page, /Xem trước tạo tài khoản/).isEnabled());
      assert.equal(state.attempts.length, 2);
    },
  );
  await run(
    '17A, separate ETags, exact account and identity',
    async ({ page, state, user, dialog, root }) => {
      await show(page.getByRole('table', { name: 'Danh sách tài khoản' }));
      await page.goto(origin + path + '?tab=system&accountId=' + root.accountId);
      await show(inspect(page).getByText('Quản trị Auth gốc', exact));
      assert.equal(await inspect(page).getByRole('button').count(), 1);
      assert.equal(await page.getByRole('tab', { name: 'Vai trò đăng nhập' }).count(), 0);
      await page.keyboard.press('Escape');
      const open = page
        .getByRole('row')
        .filter({ hasText: 'canbo.01' })
        .getByRole('link', { name: 'Chi tiết', exact: true });
      await open.click();
      await show(inspect(page).getByText(/Danh tính dùng chung/));
      await accessTools(inspect(page), 'đăng nhập');
      await btn(inspect(page), 'Khóa đăng nhập').click();
      await dialog.getByLabel(/Lý do/).fill(reason);
      await btn(dialog, 'Khóa đăng nhập').click();
      await btn(dialog, 'Tải lại chi tiết').click();
      assert.equal(state.writes, 1);
      await accessTools(inspect(page), 'đăng nhập');
      await btn(inspect(page), 'Đặt lại mật khẩu').click();
      await dialog.getByLabel('Mật khẩu mới').fill('00001');
      await dialog.getByLabel(/Lý do/).fill(reason);
      await btn(dialog, 'Đặt lại mật khẩu').click();
      await show(page.getByText('Đặt lại mật khẩu thành công.'));
      assert.equal(state.writes, 2);
      await accessTools(inspect(page), 'danh tính ctsv');
      await btn(inspect(page), 'Sửa danh tính').click();
      await dialog.getByLabel(/Địa chỉ email/).fill('');
      await dialog.getByLabel(/Lý do cập nhật/).fill(reason);
      await btn(dialog, 'Lưu thay đổi').click();
      await show(page.getByText('Đã cập nhật danh tính CTSV.'));
      assert.equal(user.email, null);
      await accessTools(inspect(page), 'danh tính ctsv');
      await btn(inspect(page), 'Khóa danh tính CTSV').click();
      await dialog.getByLabel(/Lý do/).fill(reason);
      await btn(dialog, 'Khóa danh tính CTSV').click();
      await show(page.getByText('Khóa danh tính CTSV thành công.'));
      assert.equal(user.active, false);
    },
    { authAdmin: false },
  );
  await run('Hot permission loss leaves the page and prevents further requests', async ({ page, state }) => {
    await provision(page);
    await show(page.getByText('000000001', exact));
    state.operator = false;
    await staffFilter(page);
    await page.waitForURL((url) => url.pathname !== path);
    assert.equal(await page.getByRole('link', { name: 'Quản lý người dùng' }).count(), 0);
    assert.equal(state.received.filter((r) => r.method !== 'GET').length, 0);
  });
  await run(
    'Self change, original whitespace, wrong current password and re-login',
    async ({ page, state, dialog }) => {
      await btn(page, 'Đổi mật khẩu').click();
      await dialog.getByLabel('Mật khẩu hiện tại').fill(' '.repeat(12));
      const next = dialog.getByLabel('Mật khẩu mới', exact);
      const confirm = dialog.getByLabel('Xác nhận mật khẩu mới');
      for (const value of ['  ', '😀'.repeat(1025)]) {
        await next.fill(value);
        await confirm.fill(value);
        await btn(dialog, 'Đổi mật khẩu').click();
        await show(dialog.getByText(/Nhập từ 1 đến/));
      }
      assert.equal(state.self, 0);
      await next.fill(' x ');
      await confirm.fill(' x ');
      await btn(dialog, 'Đổi mật khẩu').click();
      await show(dialog.getByText('Mật khẩu hiện tại chưa đúng.'));
      await btn(dialog, 'Đổi mật khẩu').click();
      await show(page.getByLabel('Tên đăng nhập', exact));
      assert.equal(state.self, 2);
    },
  );
  await run('A late write cannot close a newer account dialog', async ({ page, dialog, accountId, root }) => {
    await show(page.getByText('canbo.01', exact));
    await page.goto(origin + path + '?tab=system');
    await page
      .getByRole('row')
      .filter({ hasText: 'canbo.01' })
      .getByRole('link', { name: 'Chi tiết', exact: true })
      .click();
    await accessTools(inspect(page), 'đăng nhập');
    await btn(inspect(page), 'Đặt lại mật khẩu').click();
    await dialog.getByLabel('Mật khẩu mới').fill('00001');
    await dialog.getByLabel(/Lý do/).fill(reason);
    const hold = Promise.withResolvers();
    const sent = Promise.withResolvers();
    await page.route('**/tai-khoan/' + accountId + '/mat-khau', async (route) => {
      sent.resolve();
      await hold.promise;
      await route.fulfill({ status: 204 });
    });
    await btn(dialog, 'Đặt lại mật khẩu').click();
    await sent.promise;
    await page.goBack();
    await dialog.waitFor({ state: 'hidden' });
    await page.evaluate((id) => {
      history.pushState(null, '', '?tab=system&accountId=' + id);
      window.dispatchEvent(new PopStateEvent('popstate'));
    }, root.accountId);
    await show(inspect(page).getByText('Quản trị Auth gốc', exact));
    const response = page.waitForResponse((r) => r.url().endsWith('/mat-khau'));
    hold.resolve();
    await (await response).finished();
    await page.evaluate(() => new Promise((resolve) => requestAnimationFrame(() => requestAnimationFrame(resolve))));
    assert.ok(page.url().includes(root.accountId));
    assert.ok(await inspect(page).getByText('Quản trị Auth gốc', exact).isVisible());
  });
  await run('Changing filter closes old preview and guards debounce', async ({ page, state, dialog }) => {
    await provision(page);
    await btn(page, /Chọn mọi kết quả/).click();
    await page.getByRole('searchbox', { name: 'Tìm người dùng' }).fill('Nguyễn');
    assert.ok(await btn(page, /Xem trước tạo tài khoản/).isDisabled());
    await page.waitForURL((url) => url.searchParams.has('keyword'));
    await page.getByLabel('Tình trạng học', exact).selectOption('STUDYING');
    await btn(page, /Chọn mọi kết quả/).click();
    await btn(page, /Xem trước tạo tài khoản/).click();
    await show(btn(dialog, 'Xác nhận tạo 101 tài khoản'));
    await page.goBack();
    await dialog.waitFor({ state: 'hidden' });
    assert.equal(state.attempts.length, 0);
    assert.ok(await btn(page, /Xem trước tạo tài khoản/).isDisabled());
  });
  await run('Replay uses the original password and reports the receipt', async ({ page, state, dialog }) => {
    await provision(page);
    state.replay = true;
    await btn(page, /Tạo tài khoản/)
      .first()
      .click();
    await dialog.getByLabel(/Email/).fill('');
    await dialog.getByLabel(/Lý do/).fill(reason);
    await dialog.getByLabel('Mật khẩu ban đầu').fill('x');
    await btn(dialog, 'Tạo tài khoản').click();
    await show(dialog.getByText(/đang đồng bộ/i));
    await dialog.getByLabel('Mật khẩu ban đầu').fill('y');
    await btn(dialog, 'Tạo tài khoản').click();
    await show(page.getByText(/Mật khẩu nhập lại không được áp dụng/));
    assert.equal(state.writes, 2);
  });
  await run('Back invalidates single creation and pending search blocks old rows', async ({ page, dialog, state }) => {
    await provision(page);
    await staffFilter(page);
    await show(page.getByText('00081', exact));
    await btn(page, /Tạo tài khoản/)
      .first()
      .click();
    await show(dialog.getByText('00081', exact));
    await page.goBack();
    await show(page.getByText('000000001', exact));
    assert.equal(await dialog.count(), 0, 'Previous profile must close when the tab changes');
    await page.getByRole('searchbox', { name: 'Tìm người dùng' }).fill('Nguyễn');
    assert.ok(
      await btn(page, /Tạo tài khoản/)
        .first()
        .isDisabled(),
    );
    assert.equal(state.writes, 0);
  });
  await run('Conflict reload keeps a non-secret draft for the same system account', async ({ page, state, dialog }) => {
    await page.getByRole('tab', { name: 'Tài khoản', exact: true }).click();
    await show(page.getByText('canbo.01', exact));
    await btn(page, /Tạo tài khoản/).click();
    const username = dialog.getByLabel('Tên đăng nhập', exact);
    const password = dialog.getByLabel('Mật khẩu ban đầu', exact);
    await username.fill('cb.test.01');
    await dialog.getByLabel('Họ và tên', exact).fill('Cán bộ thử');
    await dialog.getByLabel(/Email/).fill('staff@example.invalid');
    await dialog.getByLabel(/Lý do/).fill(reason);
    await password.fill('x');
    await btn(dialog, 'Tạo tài khoản').click();
    await show(btn(dialog, 'Tải lại danh sách'));
    assert.ok(await btn(dialog, 'Tạo tài khoản').isDisabled());
    const before = state.reads;
    await btn(dialog, 'Tải lại danh sách').click();
    await show(dialog.locator('button[type=submit]:enabled'));
    assert.ok(state.reads > before);
    assert.equal(await username.inputValue(), 'cb.test.01');
    assert.equal(await dialog.getByLabel('Họ và tên', exact).inputValue(), 'Cán bộ thử');
    assert.equal(await dialog.getByLabel(/Email/).inputValue(), 'staff@example.invalid');
    assert.equal(await dialog.getByLabel(/Lý do/).inputValue(), reason);
    assert.equal(await password.inputValue(), '');
    await username.fill('cb.test.02');
    await password.fill('y');
    await btn(dialog, 'Tạo tài khoản').click();
    await show(page.getByText('Tạo tài khoản thành công.', exact));
    assert.equal(state.writes, 2);
  });
  await run(
    'Complete one account preserves its draft on conflict and rereads the UUID',
    async ({ page, state, dialog, row }) => {
      await provision(page);
      Object.assign(row, {
        status: 'INCOMPLETE',
        identityActive: null,
        ctsvAccess: false,
        allowedActions: ['completeAccount'],
      });
      await page.getByRole('tab', { name: 'Tài khoản', exact: true }).click();
      await page.getByRole('link', { name: /Hoàn tất/ }).click();
      await btn(inspect(page), 'Hoàn tất').click();
      await dialog.getByLabel('Họ và tên', exact).fill('Hoàn tất thử');
      await dialog.getByLabel(/Lý do/).fill(reason);
      await btn(dialog, 'Hoàn tất').click();
      await btn(dialog, 'Tải lại chi tiết').click();
      await btn(inspect(page), 'Hoàn tất').click();
      assert.equal(await dialog.getByLabel('Họ và tên', exact).inputValue(), 'Hoàn tất thử');
      assert.equal(await dialog.getByLabel(/Lý do/).inputValue(), reason);
      assert.equal(await dialog.locator('input[type=password]').count(), 0);
      await btn(dialog, 'Hoàn tất').click();
      await show(page.getByText('Hoàn tất thành công.', exact));
      await show(page.getByRole('row').filter({ hasText: 'canbo.01' }).getByText('Đang hoạt động', exact));
      assert.equal(state.writes, 2);
    },
  );
  if (process.argv[2] === '--desktop') {
    assert.equal(passed, 27);
  } else if (process.argv[2]) {
    assert.ok(passed > 0);
  } else {
    assert.equal(passed, 28);
  }
  console.log('ALL ' + passed + ' USER ADMIN scenarios passed (Chrome + HTTP stub).');
} finally {
  await browser.close();
}
