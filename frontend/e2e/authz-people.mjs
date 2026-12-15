import assert from 'node:assert/strict';
import { chromium } from 'playwright-core';
import { BASE_ADMIN, createAdminFixtures, registerAdminStubRoutes } from './authz-admin-stub.mjs';

const origin = new URL(process.env.CTSV_FRONTEND_ORIGIN ?? 'http://127.0.0.1:5179');
assert.ok(['127.0.0.1', 'localhost'].includes(origin.hostname));
const exact = { exact: true };
const rolesPath = '/quan-tri/phan-quyen?tab=grants';
const firstRecipient = 'Phạm Văn Chưa Có Lượt Cấp';
const browser = await chromium.launch({ channel: 'chrome', headless: true });

function addFirstRecipient(fixtures) {
  fixtures.identities.push({
    ...fixtures.identities.find(({ userId }) => userId === '10'),
    userId: '13', staffId: '203', fullName: firstRecipient, email: 'first.grant@dut.udn.vn', accountIds: [],
  });
}

async function prepareFirstGrant(page) {
  await page.getByRole('button', { name: 'Cấp thêm vai trò', ...exact }).click();
  const form = page.getByRole('dialog', { name: 'Cấp quyền mới', ...exact });
  await form.getByText(firstRecipient, exact).waitFor();
  assert.equal(await form.getByRole('button', { name: 'Đổi người', ...exact }).count(), 0);
  await form.getByLabel('Vai trò', exact).selectOption('cv_ctsv');
  await form.getByLabel('Phân hệ áp dụng', exact).selectOption('DRL');
  await form.getByLabel(/Lý do cấp quyền/).fill('Cấp quyền lần đầu từ danh sách người dùng');
  const submit = form.getByRole('button', { name: 'Xác nhận cấp quyền', ...exact }).and(form.locator('button:enabled'));
  await submit.waitFor();
  return submit;
}

function isCreateRequest(request) {
  return request.method() === 'POST' && new URL(request.url()).pathname === `${BASE_ADMIN}/cap-quyen`;
}

async function run(test, { isAdmin = true } = {}) {
  const context = await browser.newContext({ serviceWorkers: 'block', viewport: { width: 1920, height: 1080 } });
  try {
    const page = await context.newPage();
    page.setDefaultTimeout(4500);
    const fixtures = createAdminFixtures();
    const requests = [];
    const profile = await registerAdminStubRoutes({
      page, fixtures, isAdmin, authAdmin: false, recordedRequests: requests,
      hooks: {
        onRequest({ method, pathname, url }) {
          if (method !== 'GET' || pathname !== `${BASE_ADMIN}/nguoi-dung` ||
              url.searchParams.get('userId') !== '13' || url.searchParams.get('roleCode') !== 'cv_ctsv' ||
              url.searchParams.get('moduleCode') !== 'DRL') return null;
          const result = fixtures.identities.find(({ userId }) => userId === '13');
          assert.equal(result.staffId, '203');
          return { json: { items: [{ ...result, employmentConfirmationRequired: false }], page: {
            number: 0, size: 8, totalElements: 1, totalPages: 1,
          } } };
        },
      },
    });
    await page.goto(origin.href);
    await page.getByLabel('Tên đăng nhập', exact).fill(profile.username);
    await page.getByLabel('Mật khẩu', exact).fill('synthetic-pass');
    await page.getByRole('button', { name: 'Đăng nhập', ...exact }).click();
    await page.getByRole('heading', { name: 'Tổng quan', ...exact }).waitFor();
    await test({ page, fixtures, requests });
  } finally {
    await context.close();
  }
}

try {
  await run(async ({ page, fixtures, requests }) => {
    addFirstRecipient(fixtures);
    await page.goto(new URL(rolesPath, origin).href);
    await page.clock.setFixedTime(new Date(Date.now() - 60_000));
    const peopleMode = page.getByRole('button', { name: 'Theo người dùng', ...exact });
    const grantsMode = page.getByRole('button', { name: 'Theo lượt cấp', ...exact });
    await peopleMode.waitFor({ timeout: 2500 });
    assert.equal(await peopleMode.getAttribute('aria-pressed'), 'true');
    const noGrant = page.getByRole('row').filter({ hasText: firstRecipient });
    await noGrant.waitFor();
    assert.equal(await page.getByRole('row').filter({ hasText: 'Nguyễn Thị Chuyên Viên' }).count(), 1);
    const reads = () => requests.filter(({ method, pathname }) => method === 'GET' && pathname.startsWith(BASE_ADMIN));
    assert.ok(reads().some(({ pathname }) => pathname === `${BASE_ADMIN}/nguoi-dung`));
    assert.equal(reads().filter(({ pathname }) => pathname.endsWith('/cap-quyen') || pathname.endsWith('/hieu-luc')).length, 0);

    const names = page.getByRole('table', { name: 'Danh sách người dùng phân quyền' });
    const search = page.getByRole('searchbox', { name: 'Tìm người dùng', ...exact });
    await search.fill('Phạm Văn');
    await noGrant.waitFor();
    assert.equal(await names.getByRole('row').count(), 2);
    assert.ok(reads().some(({ pathname, search: query }) => {
      const filters = new URLSearchParams(query);
      return pathname === `${BASE_ADMIN}/nguoi-dung` && filters.get('keyword') === 'Phạm Văn' && filters.get('page') === '0';
    }));
    assert.equal(reads().filter(({ pathname }) => pathname.endsWith('/cap-quyen') || pathname.endsWith('/hieu-luc')).length, 0);
    await noGrant.getByRole('button', { name: 'Xem quyền', ...exact }).click();
    const panel = page.locator('aside[aria-label="Quyền trực tiếp của người dùng"]');
    await panel.getByRole('heading', { name: firstRecipient, ...exact }).waitFor();
    assert.deepEqual(reads().filter(({ pathname }) => pathname.endsWith('/cap-quyen'))
      .map(({ search }) => new URLSearchParams(search))
      .map((query) => [query.get('userId'), query.get('status')]).sort(),
    [['13', 'ACTIVE'], ['13', 'ENDED'], ['13', 'SCHEDULED']]);
    const submit = await prepareFirstGrant(page);
    const [saved] = await Promise.all([page.waitForResponse((response) => isCreateRequest(response.request())), submit.click()]);
    assert.equal(saved.status(), 201);
    await panel.getByRole('button', { name: /Chuyên viên CTSV.*Điểm rèn luyện/ }).waitFor();
    assert.deepEqual(fixtures.grants.filter(({ userId }) => userId === '13').map(({ roleCode, moduleCode }) =>
      [roleCode, moduleCode]), [['cv_ctsv', 'DRL']]);
    await panel.getByRole('button', { name: 'Đóng ngăn chi tiết', ...exact }).click();
    await grantsMode.click();
    await page.getByRole('columnheader', { name: 'Vai trò & Phân hệ', ...exact }).waitFor();
    assert.equal(await grantsMode.getAttribute('aria-pressed'), 'true');
    assert.ok((await page.getByRole('row').filter({ hasText: 'Nguyễn Thị Chuyên Viên' }).count()) > 1);
    console.log('PASS danh sách theo danh tính, cấp lần đầu đúng người và chuyển chế độ theo lượt cấp (HTTP STUB).');
  });

  await run(async ({ page, fixtures, requests }) => {
    addFirstRecipient(fixtures);
    await page.goto(new URL(`${rolesPath}&view=grants`, origin).href);
    const peopleMode = page.getByRole('button', { name: 'Theo người dùng', ...exact });
    const grantsMode = page.getByRole('button', { name: 'Theo lượt cấp', ...exact });
    await peopleMode.click();
    const otherPerson = 'Nguyễn Thị Chuyên Viên';
    const otherRow = page.getByRole('row').filter({ hasText: otherPerson });
    await page.getByRole('row').filter({ hasText: firstRecipient })
      .getByRole('button', { name: 'Xem quyền', ...exact }).click();
    await page.clock.setFixedTime(new Date(Date.now() - 60_000));
    const started = Promise.withResolvers();
    const release = Promise.withResolvers();
    await page.route((url) => url.pathname === `${BASE_ADMIN}/cap-quyen`, async (route) => {
      if (isCreateRequest(route.request())) {
        started.resolve();
        await release.promise;
      }
      await route.fallback();
    });

    const submit = await prepareFirstGrant(page);
    const saved = page.waitForResponse((response) => isCreateRequest(response.request())).catch((error) => error);
    try {
      await submit.click();
      await started.promise;
      await page.goBack();
      await page.getByRole('dialog', { name: 'Cấp quyền mới', ...exact }).waitFor({ state: 'detached' });
      assert.equal(await grantsMode.getAttribute('aria-pressed'), 'true');
      await peopleMode.click();
      await otherRow.getByRole('button', { name: 'Xem quyền', ...exact }).click();
      const panel = page.locator('aside[aria-label="Quyền trực tiếp của người dùng"]');
      const otherHeading = panel.getByRole('heading', { name: otherPerson, ...exact });
      await otherHeading.waitFor();
      await panel.getByRole('button', { name: /Chuyên viên CTSV.*Điểm rèn luyện/ }).waitFor();
      const refreshed = page.waitForResponse((response) => {
        const url = new URL(response.url());
        return response.request().method() === 'GET' && url.pathname === `${BASE_ADMIN}/cap-quyen` &&
          url.searchParams.get('userId') === '10' && url.searchParams.get('status') === 'ACTIVE';
      }).catch((error) => error);
      release.resolve();
      const response = await saved;
      if (response instanceof Error) throw response;
      assert.equal(response.status(), 201);
      await response.finished();
      await page.evaluate(() => new Promise((resolve) => requestAnimationFrame(() => requestAnimationFrame(resolve))));
      assert.equal(await otherHeading.isVisible(), true, 'A completed write from the departed account must not reopen that person');
      const refresh = await refreshed;
      if (refresh instanceof Error) throw refresh;
      assert.equal(refresh.status(), 200);
      assert.equal(await panel.getByRole('heading', { name: firstRecipient, ...exact }).count(), 0);
      assert.deepEqual(requests.filter(({ method, pathname }) => method === 'POST' && pathname === `${BASE_ADMIN}/cap-quyen`)
        .map(({ body }) => body.userId), ['13']);
      assert.equal(fixtures.grants.filter(({ userId }) => userId === '13').length, 1);
    } finally {
      release.resolve();
    }
    console.log('PASS phản hồi cấp quyền đến muộn sau Back không đổi người đang xem và không gửi lặp (HTTP STUB).');
  });

  await run(async ({ page, requests }) => {
    await page.goto(new URL(`${rolesPath}&userId=10`, origin).href);
    await page.getByRole('heading', { name: 'Không có quyền truy cập', ...exact }).waitFor();
    assert.deepEqual(requests.filter(({ pathname }) => pathname.startsWith(BASE_ADMIN)), []);
    console.log('PASS liên kết quyền theo người từ chối người dùng thiếu quyền (HTTP STUB).');
  }, { isAdmin: false });

  await run(async ({ page, requests }) => {
    const formerFilter = 'Nguyễn Thị Chuyên Viên';
    await page.goto(new URL(`${rolesPath}&view=grants`, origin).href);
    await page.getByRole('button', { name: 'Lọc theo người', ...exact }).click();
    await page.getByRole('button', { name: 'Xem danh bạ', ...exact }).click();
    await page.getByRole('list', { name: 'Kết quả danh bạ người dùng', ...exact })
      .getByText(formerFilter, exact).click();
    await page.getByText('Đang lọc: ' + formerFilter, exact).waitFor();
    await page.getByRole('button', { name: 'Theo người dùng', ...exact }).click();
    await page.getByRole('button', { name: 'Cấp quyền mới', ...exact }).click();
    const form = page.getByRole('dialog', { name: 'Cấp quyền mới', ...exact });
    await form.getByLabel('Vai trò', exact).selectOption('cv_ctsv');
    await form.getByLabel('Phân hệ áp dụng', exact).selectOption('DRL');
    await form.getByRole('searchbox', { name: 'Người nhận quyền', ...exact }).waitFor();
    assert.equal(await form.getByRole('button', { name: 'Đổi người', ...exact }).count(), 0);
    assert.equal(await form.getByRole('button', { name: 'Xác nhận cấp quyền', ...exact }).isDisabled(), true);
    assert.equal(requests.some(({ method, pathname }) => method === 'POST' && pathname === `${BASE_ADMIN}/cap-quyen`), false);
    console.log('PASS chuyển từ lọc theo lượt cấp sang người dùng không kế thừa người nhận ẩn (HTTP STUB).');
  });

  await run(async ({ page }) => {
    await page.route((url) => url.pathname === `${BASE_ADMIN}/cap-quyen/102`, (route) =>
      route.fulfill({ status: 503, json: { errorCode: 'SERVICE_UNAVAILABLE' } }));
    await page.goto(new URL(`${rolesPath}&userId=10`, origin).href);
    const person = page.locator('aside[aria-label="Quyền trực tiếp của người dùng"]');
    const scheduled = person.getByRole('tab', { name: /^Sắp tới/ });
    const grant = person.getByRole('button', { name: /Phó Trưởng phòng CTSV.*Điểm rèn luyện/ });
    await scheduled.click();
    await grant.click();
    const detail = page.locator('aside[aria-label*="Chi tiết và thao tác nhanh"]');
    await detail.getByRole('heading', { name: 'Không thể tải chi tiết', ...exact }).waitFor();
    await detail.getByRole('button', { name: 'Đóng ngăn chi tiết', ...exact }).click();
    await person.getByRole('heading', { name: 'Nguyễn Thị Chuyên Viên', ...exact }).waitFor();
    assert.equal(await scheduled.getAttribute('aria-selected'), 'true');
    await grant.waitFor();
    console.log('PASS lỗi đọc chi tiết lượt cấp vẫn quay về đúng người và trạng thái đã chọn (HTTP STUB).');
  });

  await run(async ({ page }) => {
    await page.goto(new URL(rolesPath, origin).href);
    const isOldSchedule = (url) => url.pathname === `${BASE_ADMIN}/cap-quyen` &&
      url.searchParams.get('userId') === '10' && url.searchParams.get('status') === 'SCHEDULED';
    const arrived = Promise.withResolvers();
    const release = Promise.withResolvers();
    await page.route(isOldSchedule, async (route) => {
      arrived.resolve();
      await release.promise;
      await route.fallback();
    });
    const open = (name) => page.getByRole('row').filter({ hasText: name })
      .getByRole('button', { name: 'Xem quyền', ...exact });
    const cancelled = page.waitForEvent('requestfailed', {
      predicate: (request) => isOldSchedule(new URL(request.url())),
    }).catch((error) => error);
    const panel = page.locator('aside[aria-label="Quyền trực tiếp của người dùng"]');
    try {
      await open('Nguyễn Thị Chuyên Viên').click();
      await Promise.race([arrived.promise, cancelled.then(() => { throw new Error('Lượt tải Sắp tới chưa bắt đầu'); })]);
      await open('Quản trị CTSV Gốc').click();
      await panel.getByRole('heading', { name: 'Quản trị CTSV Gốc', ...exact }).waitFor();
      const failed = await cancelled;
      if (failed instanceof Error) throw failed;
      assert.match(failed.failure().errorText, /ERR_ABORTED/);
      release.resolve();
      await panel.getByRole('tab', { name: /^Sắp tới 0$/ }).click();
      await panel.getByText('Chưa có lượt cấp sắp tới', exact).waitFor();
      assert.equal(await panel.getByRole('button', { name: /Phó Trưởng phòng CTSV/ }).count(), 0);
    } finally {
      release.resolve();
    }
    console.log('PASS đổi người hủy lượt tải nền còn chờ và giữ đúng dữ liệu của người mới (HTTP STUB).');
  });
} finally {
  await browser.close();
}
