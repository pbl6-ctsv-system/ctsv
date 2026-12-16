import assert from "node:assert/strict";
import { createUserRunner, screenshots, path, users, authAccounts, exact, inspect, provision, btn, staffFilter, show, reason, openFilters, accessTools } from './support.mjs';
import { createAdminCaseRunner, waitVisible, screenshotDir } from '../admin-browser.mjs';

export async function checkAccounts({ browser, origin, t }) {
  const run = createUserRunner(browser, origin, t);
  await run('B1 directory separates the linked profile in four columns', async ({ page, accountId, user }) => {
    const table = page.getByRole('table', { name: 'Danh sách tài khoản' });
    await show(table);
    assert.deepEqual(await table.getByRole('columnheader').allTextContents(), [
      'Người dùng', 'Hồ sơ liên kết', 'Trạng thái', 'Thao tác',
    ]);
    const account = table.getByRole('row', { name: /canbo\.01/ });
    const person = account.getByRole('cell').first();
    await show(person.getByText(user.fullName, exact));
    await show(person.getByText('canbo.01', exact));
    const source = account.getByRole('cell').nth(1);
    await show(source);
    assert.equal(await source.innerText(), 'Độc lập');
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
    row.profiles = [{
      profileId: '81', profileType: 'staff', code: '00081',
      authVerified: true, identityLinked: true, sourcePresent: true
    }];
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
      assert.deepEqual(await page.getByRole('tab').allTextContents(), ['Tài khoản', 'Cấp từ hồ sơ']);
      assert.equal(await page.getByRole('tab', { name: 'Vai trò đăng nhập', exact: true }).count(), 0);
      assert.equal(await page.getByRole('table', { name: 'Danh sách vai trò đăng nhập', exact: true }).count(), 0);
      assert.equal(state.received.some(({ pathname }) => pathname === '/api/xac-thuc/phan-quyen'), false,
        'Quản lý người dùng không tải danh mục vai trò đăng nhập đã có màn riêng');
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
    const table = page.getByRole('table', { name: 'Danh sách tài khoản' });
    assert.ok(await table.isVisible(), 'A temporary directory error must retain the previous table');
    assert.ok(await btn(table, 'canbo.01').isDisabled(), 'Previous account rows must be inactive until the next read');
    assert.equal(await table.getByRole('link', { name: 'Chi tiết' }).count(), 0);
    await btn(page, 'Xem tài khoản độc lập').click();
    await page.getByText(/Nguồn đang đồng bộ/).waitFor({ state: 'hidden' });
    await table.getByText('auth.root', exact).waitFor({ state: 'hidden' });
    await show(page.getByText('canbo.01', exact));
    assert.ok(await btn(table, 'canbo.01').isEnabled());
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
        const provisionTable = page.getByRole('table', { name: 'Hồ sơ chưa có tài khoản' });
        assert.equal(await provisionTable.getByRole('columnheader').count(), 6);
        const studentCell = provisionTable.getByRole('row').filter({ hasText: '000000001' }).getByRole('cell').nth(1);
        await show(studentCell.getByText('000000001', exact));
        await show(studentCell.getByText('Nguyễn Minh Anh', exact));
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
        await show(btn(page, 'Đơn vị'));
        assert.equal(await btn(page, 'Bộ lọc khác').getAttribute('aria-expanded'), 'false');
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
    const stale = page.getByRole('row').filter({ hasText: '000000001' });
    assert.ok(await stale.isVisible(), 'After a failed refresh the previous profile should remain visible');
    assert.ok(await btn(stale, /Tạo tài khoản/).isDisabled(), 'Never repeat a write against stale data');
    assert.ok(await stale.getByRole('checkbox').isDisabled());
    assert.equal(state.writes, 1);
    state.failList = false;
    await btn(page, 'Thử lại').click();
    await stale.waitFor({ state: 'detached' });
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
    await show(btn(page, 'Khoa'));
    await show(btn(page, 'Lớp'));
    assert.equal(await btn(page, 'Bộ lọc khác').getAttribute('aria-expanded'), 'false');
    assert.deepEqual(state.lookups, []);
  });

  await run('Restored filters distinguish a missing option from a failed request', async ({ page, state }) => {
    await show(page.getByRole('table', { name: 'Danh sách tài khoản' }));
    await page.goto(origin + path + '?tab=provision&profile=student&classId=999');
    await show(page.getByText('Không tìm thấy lớp đã chọn.', exact));
    await btn(page, /^Bỏ lọc lớp/i).click();
    await page.waitForURL((url) => !url.searchParams.has('classId'));
    state.lookupFailed = true;
    await btn(page, 'Khoa').click();
    await show(btn(page, 'Thử tải lại khoa'));
    state.lookupFailed = false;
    await btn(page, 'Thử tải lại khoa').click();
    await page.getByLabel('Khoa', exact).selectOption('9');
    await page.waitForURL((url) => url.searchParams.get('facultyId') === '9');
    await show(btn(page, /^Bỏ lọc khoa/i));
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
    await show(page.getByRole('table', { name: 'Danh sách tài khoản' }));
    await provision(page);
    await btn(page, /Chọn mọi kết quả/).click();
    await page.getByRole('searchbox', { name: 'Tìm người dùng' }).fill('Nguyễn');
    assert.ok(await btn(page, /Xem trước tạo tài khoản/).isDisabled());
    await page.waitForURL((url) => url.searchParams.has('keyword'));
    await openFilters(page);
    await page.getByLabel('Tình trạng học', exact).selectOption('STUDYING');
    await btn(page, /Chọn mọi kết quả/).click();
    await btn(page, /Xem trước tạo tài khoản/).click();
    await show(btn(dialog, 'Xác nhận tạo 101 tài khoản'));
    await page.goBack();
    await dialog.waitFor({ state: 'hidden' });
    await show(page.getByRole('tab', { name: 'Tài khoản', selected: true, ...exact }));
    assert.equal(state.attempts.length, 0);
    const before = state.reads;
    await provision(page);
    await show(page.getByRole('table', { name: 'Hồ sơ chưa có tài khoản' }));
    assert.equal(await page.getByRole('searchbox', { name: 'Tìm người dùng' }).inputValue(), 'Nguyễn');
    await openFilters(page);
    assert.equal(await page.getByLabel('Tình trạng học', exact).inputValue(), 'STUDYING');
    assert.equal(state.reads, before, 'Back and returning to a filtered workspace should not re-fetch it');
    assert.equal(await dialog.count(), 0);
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
    async ({ page, state, dialog }) => {
      await show(page.getByRole('link', { name: /Hoàn tất/ }));
      await provision(page);
      await show(page.getByRole('table', { name: 'Hồ sơ chưa có tài khoản' }));
      const before = state.reads;
      await page.getByRole('tab', { name: 'Tài khoản', exact: true }).click();
      await page.getByRole('link', { name: /Hoàn tất/ }).click();
      await btn(inspect(page), 'Hoàn tất').click();
      assert.equal(state.reads, before, 'Returning to a visited directory must reuse the cached page');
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
    { incomplete: true },
  );
}

export async function checkAccountHandoff({ browser, origin, t }) {
  const runCase = createAdminCaseRunner(browser, origin, t);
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
      const editIdentity = userInspector.getByRole('button', { name: 'Sửa danh tính', exact: true });
      await waitVisible(editIdentity);
      await editIdentity.click();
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
    await waitVisible(form.getByText(/Đã xác minh đăng nhập/));
  });
}
