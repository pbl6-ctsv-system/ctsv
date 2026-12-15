import assert from 'node:assert/strict';
import { chromium } from 'playwright-core';
import { createAdminFixtures, registerAdminStubRoutes } from './authz-admin-stub.mjs';

const origin = new URL(process.env.CTSV_FRONTEND_ORIGIN ?? 'http://127.0.0.1:5179');
assert.ok(['127.0.0.1', 'localhost'].includes(origin.hostname));
const rolesPath = '/quan-tri/phan-quyen?tab=grants';
const adminPath = '/quan-tri/nguoi-dung';
const browser = await chromium.launch({ channel: 'chrome', headless: true });

async function run(check, hooks = {}) {
  const context = await browser.newContext({
    ignoreHTTPSErrors: origin.protocol === 'https:',
    serviceWorkers: 'block',
    viewport: { width: 960, height: 540 },
  });
  try {
    const page = await context.newPage();
    page.setDefaultTimeout(8000);
    const fixtures = createAdminFixtures(null);
    const requests = [];
    const profile = await registerAdminStubRoutes({
      page, fixtures, hooks, isAdmin: true, authAdmin: false, recordedRequests: requests,
    });
    await page.goto(origin.href);
    await page.getByLabel('Tên đăng nhập', { exact: true }).fill(profile.username);
    await page.getByLabel('Mật khẩu', { exact: true }).fill('synthetic-pass');
    await page.getByRole('button', { name: 'Đăng nhập', exact: true }).click();
    await page.getByRole('heading', { name: 'Tổng quan', exact: true }).waitFor();
    await check({ page, fixtures, requests });
  } finally {
    await context.close();
  }
}

try {
  await run(async ({ page, fixtures, requests }) => {
    const grant = fixtures.grants.find((item) => item.userId === '10' && item.grantStatus === 'ACTIVE');
    fixtures.grants.push({
      ...grant, grantId: '500', moduleCode: 'HOC_BONG', effectiveTo: null, denied: [], inactiveDenied: [],
    });
    for (let index = 1; index < 10; index += 1) {
      fixtures.grants.push({ ...grant, grantId: String(500 + index) });
    }
    const reads = () => requests.filter((request) => request.method === 'GET' && request.pathname.endsWith('/cap-quyen'))
      .map((request) => {
        const query = new URLSearchParams(request.search);
        return [query.get('userId'), query.get('status'), query.get('page')];
      });
    const uuid = '00000000-0000-4000-8000-000000000010';
    await page.goto(new URL(`${adminPath}?tab=accounts&profileType=staff&status=ACTIVE&page=0&size=20&accountId=${uuid}`, origin).href);
    const account = page.locator('aside[aria-label="Chi tiết tài khoản"]');
    const manage = account.getByRole('link', { name: 'Quản lý quyền CTSV', exact: true });
    await manage.waitFor();
    assert.deepEqual(reads(), []);
    assert.equal(requests.some(({ pathname }) => pathname.endsWith('/hieu-luc')), false);
    await manage.click();
    await page.waitForURL((url) => url.searchParams.get('userId') === '10');
    const person = page.locator('aside[aria-label="Quyền trực tiếp của người dùng"]');
    const statuses = person.getByRole('tablist', { name: 'Trạng thái lượt cấp' });
    const visibleGrants = person.getByRole('tabpanel');
    await person.getByRole('heading', { name: 'Nguyễn Thị Chuyên Viên', exact: true }).waitFor();
    const currentTab = statuses.getByRole('tab', { name: /^Đang hiệu lực/ });
    assert.equal(await currentTab.count(), 1, 'Danh sách lượt cấp dùng tab bàn phím để phân biệt các mốc thời gian');
    assert.equal(await currentTab.getAttribute('aria-selected'), 'true');
    await person.getByText('Danh tính hoạt động', { exact: true }).waitFor();
    const specialist = visibleGrants.getByRole('region', { name: 'Chuyên viên CTSV', exact: true });
    const scholarship = specialist.getByRole('button', { name: /Học bổng.*Xem quyền/ });
    await scholarship.waitFor();
    const effectiveSummary = visibleGrants.getByText('Quyền hiệu lực theo phân hệ', { exact: true });
    await effectiveSummary.click();
    assert.match(await currentTab.innerText(), /11/);
    await statuses.getByRole('tab', { name: /^Sắp tới.*1/ }).waitFor();
    await statuses.getByRole('tab', { name: /^Đã kết thúc.*1/ }).waitFor();
    assert.equal(await specialist.count(), 1);
    assert.ok(await specialist.getByRole('button', { name: /Điểm rèn luyện/ }).count() > 0);
    assert.equal(await person.evaluate((panel) => panel.scrollWidth > panel.clientWidth), false,
      'Ngăn quyền không tràn ngang ở viewport desktop hẹp');
    const firstReads = [['10', 'ACTIVE', '0'], ['10', 'ENDED', '0'], ['10', 'SCHEDULED', '0']];
    assert.deepEqual(reads().sort(), firstReads);
    assert.equal(requests.some(({ pathname }) => /\/cap-quyen\/\d+$/.test(pathname)), false);

    await person.getByRole('button', { name: 'Trang sau' }).click();
    await person.getByRole('alert').waitFor();
    assert.equal(await person.getByRole('button', { name: 'Trang sau' }).isEnabled(), false);
    await person.getByRole('button', { name: 'Trang trước' }).click();
    await visibleGrants.getByRole('button', { name: /Chuyên viên CTSV.*Học bổng/ }).waitFor();
    await currentTab.press('ArrowRight');
    await person.getByRole('button', { name: /Phó Trưởng phòng CTSV/ }).waitFor();
    assert.equal(await statuses.getByRole('tab', { name: /^Sắp tới/ }).getAttribute('aria-selected'), 'true');
    assert.equal(await effectiveSummary.isVisible(), false, 'Quyền hiện tại không hiển thị trong tab Sắp tới');
    await statuses.getByRole('tab', { name: /^Đã kết thúc/ }).click();
    await visibleGrants.getByRole('button', { name: /Chuyên viên CTSV.*Điểm rèn luyện/ }).waitFor();
    assert.equal(await effectiveSummary.isVisible(), false, 'Quyền hiện tại không hiển thị trong tab Đã kết thúc');
    await currentTab.click();
    await visibleGrants.getByRole('button', { name: /Chuyên viên CTSV.*Học bổng/ }).waitFor();
    assert.equal(await visibleGrants.getByText('Quản lý đợt', { exact: true }).isVisible(), true);
    assert.deepEqual(reads().sort(), [...firstReads, ['10', 'ACTIVE', '1']].sort());
    assert.equal(requests.filter(({ pathname }) => pathname.endsWith('/nguoi-dung/10/hieu-luc')).length, 1);

    await person.getByRole('link', { name: 'Quay lại tài khoản', exact: true }).click();
    await account.getByRole('link', { name: 'Quản lý quyền CTSV', exact: true }).waitFor();
    const returned = new URL(page.url());
    assert.equal(returned.pathname, adminPath);
    assert.equal(returned.searchParams.get('accountId'), uuid);
    assert.equal(returned.searchParams.get('profileType'), 'staff');
    assert.equal(returned.searchParams.get('status'), 'ACTIVE');
    fixtures.grants.find(({ grantId }) => grantId === '500').grantStatus = 'ENDED';
    await manage.click();
    await statuses.getByRole('tab', { name: /^Đang hiệu lực.*10/ }).waitFor();
    assert.equal(await scholarship.count(), 0);
    console.log('PASS B1 mở đúng người, tải theo trạng thái, phục hồi lỗi phân trang và quay lại đúng tài khoản (HTTP STUB).');

    const locked = fixtures.identities.find(({ userId }) => userId === '12');
    fixtures.grants.push({
      ...grant, grantId: '510', userId: locked.userId, fullName: locked.fullName, email: locked.email,
    });
    await page.goto(new URL(`${rolesPath}&userId=12`, origin).href);
    await person.getByText('Danh tính đã khóa', { exact: true }).waitFor();
    const existing = visibleGrants.getByRole('button', { name: /Chuyên viên CTSV.*Điểm rèn luyện/ });
    await currentTab.press('Tab');
    assert.equal(await existing.evaluate((node) => node === document.activeElement), true);
    await page.keyboard.press('Tab');
    const close = person.getByRole('button', { name: 'Đóng ngăn chi tiết', exact: true });
    assert.equal(await close.evaluate((node) => node === document.activeElement), true);
    await page.keyboard.press('Shift+Tab');
    assert.equal(await existing.evaluate((node) => node === document.activeElement), true);
  }, {
    onRequest({ pathname, method, url }) {
      if (method === 'GET' && pathname.endsWith('/cap-quyen') && url.searchParams.get('status') === 'ACTIVE' && url.searchParams.get('page') === '1') {
        return { status: 503, json: { errorCode: 'DEPENDENCY_UNAVAILABLE' } };
      }
      return null;
    },
  });

  await run(async ({ page }) => {
    await page.goto(new URL(rolesPath, origin).href);
    await page.getByRole('heading', { name: 'Phân quyền CTSV', exact: true }).waitFor();
    await page.evaluate((url) => {
      history.pushState(history.state, '', url);
      dispatchEvent(new PopStateEvent('popstate', { state: history.state }));
    }, `${rolesPath}&userId=11`);
    const person = page.locator('aside[aria-label="Quyền trực tiếp của người dùng"]');
    await person.getByRole('heading', { name: 'Trần Văn Chưa Có Hồ Sơ CB', exact: true }).waitFor();
    await person.getByRole('button', { name: 'Cấp thêm vai trò', exact: true }).click();
    const dialog = page.getByRole('dialog', { name: 'Cấp quyền mới' });
    await dialog.getByText('Trần Văn Chưa Có Hồ Sơ CB', { exact: true }).waitFor();
    assert.equal(await dialog.getByRole('button', { name: 'Đổi người' }).count(), 0);
    await page.goBack();
    await dialog.waitFor({ state: 'detached' });
    await person.waitFor({ state: 'detached' });
    await page.getByRole('button', { name: 'Theo lượt cấp', exact: true }).click();
    await page.getByRole('button', { name: 'Cấp quyền mới', exact: true }).click();
    await dialog.getByLabel('Vai trò', { exact: true }).selectOption('cv_ctsv');
    await dialog.getByLabel('Phân hệ áp dụng', { exact: true }).selectOption('DRL');
    await dialog.getByRole('searchbox', { name: 'Người nhận quyền' }).waitFor();
    await page.keyboard.press('Escape');
    await dialog.waitFor({ state: 'detached' });
    await page.getByRole('button', { name: 'Theo người dùng', exact: true }).click();
    await page.getByRole('row').filter({ hasText: 'Nguyễn Thị Chuyên Viên' })
      .getByRole('button', { name: 'Xem quyền', exact: true }).click();
    await person.getByRole('button', { name: 'Cấp thêm vai trò', exact: true }).click();
    await dialog.getByText('Nguyễn Thị Chuyên Viên', { exact: true }).waitFor();
    assert.equal(await dialog.getByRole('button', { name: 'Đổi người', exact: true }).count(), 0);
    console.log('PASS B1 giữ người nhận cố định và đóng biểu mẫu khi bỏ phạm vi qua Back (HTTP STUB).');
  });

  await run(async ({ page, requests }) => {
    await page.goto(new URL(`${rolesPath}&userId=10`, origin).href);
    const person = page.locator('aside[aria-label="Quyền trực tiếp của người dùng"]');
    const grantReads = () => requests.filter(({ method, pathname }) => method === 'GET' && /\/cap-quyen\/\d+$/.test(pathname));
    assert.equal(grantReads().length, 0);
    await person.getByRole('button', { name: /Chuyên viên CTSV.*Điểm rèn luyện/ }).click();
    await page.getByRole('button', { name: 'Điều chỉnh quyền', exact: true }).waitFor();
    assert.equal(grantReads().length, 1, 'Chỉ tải chi tiết của lượt vừa chọn');
    await page.getByRole('button', { name: 'Điều chỉnh quyền', exact: true }).click();
    const editor = page.getByRole('dialog', { name: 'Điều chỉnh quyền', exact: true });
    await editor.getByText('Giới hạn quyền của lượt cấp này', { exact: true }).waitFor();
    assert.equal(grantReads().length, 1, 'Form điều chỉnh dùng lại chi tiết từ ngăn quyền');
    await editor.getByRole('button', { name: 'Đóng', exact: true }).click();
    const back = page.getByRole('button', { name: 'Về quyền của người dùng', exact: true });
    await back.click();
    assert.equal(await person.getByRole('tablist', { name: 'Trạng thái lượt cấp' })
      .getByRole('tab', { name: /^Đang hiệu lực/ }).getAttribute('aria-selected'), 'true');
    await person.getByRole('button', { name: /Chuyên viên CTSV.*Điểm rèn luyện/ }).click();
    await page.getByRole('button', { name: 'Nhật ký lượt cấp' }).click();
    const log = page.getByRole('table', { name: 'Danh sách nhật ký phân quyền' });
    await log.getByRole('button').first().click();
    await page.getByRole('button', { name: 'Xem lượt cấp hiện tại' }).click();
    const grant = page.getByRole('dialog', { name: 'Chi tiết bản cấp #101' });
    await grant.waitFor();
    await page.keyboard.press('Escape');
    await grant.waitFor({ state: 'detached' });
    await page.evaluate((url) => {
      history.pushState(history.state, '', url);
      dispatchEvent(new PopStateEvent('popstate', { state: history.state }));
    }, `${rolesPath}&userId=11`);
    await person.getByRole('heading', { name: 'Trần Văn Chưa Có Hồ Sơ CB', exact: true }).waitFor();
    assert.equal(await grant.count(), 0);
    console.log('PASS B1 mở lượt cấp từ nhật ký một lần, rồi đổi sang đúng phạm vi (HTTP STUB).');
  });

  await run(async ({ page, requests }) => {
    const accountId = '00000000-0000-4000-8000-000000000010';
    await page.goto(new URL(`${adminPath}?accountId=${accountId}`, origin).href);
    const account = page.locator('aside[aria-label="Chi tiết tài khoản"]');
    await account.getByRole('heading', { name: 'Nguyễn Thị Chuyên Viên', exact: true }).waitFor();
    assert.equal(await account.getByRole('link', { name: 'Quản lý quyền CTSV', exact: true }).count(), 0);
    await page.goto(new URL(`${rolesPath}&userId=10`, origin).href);
    await page.getByRole('heading', { name: 'Không có quyền truy cập', exact: true }).waitFor();
    assert.equal(requests.some(({ pathname }) => pathname.includes('/quan-tri/phan-quyen')), false);
    console.log('PASS chỉ có quyền quản lý người dùng không thấy lối vào hoặc mở được phân quyền CTSV (HTTP STUB).');
  }, {
    onRequest({ method, pathname }) {
      if (method !== 'GET' || pathname !== '/api/ctsv/nen-tang/toi/quyen-han') return null;
      return { json: {
        authzRevision: 'c5-u3', identity: { userId: '1', studentId: null, staffId: null },
        authFunctions: ['ctsv.access'], platformPermissions: ['ctsv.users.manage'],
        managementPermissions: {}, contextualAreas: {}, degradedModules: [],
      } };
    },
  });
} finally {
  await browser.close();
}
