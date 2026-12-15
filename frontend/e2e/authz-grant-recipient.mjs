import assert from 'node:assert/strict';
import { chromium } from 'playwright-core';
import { createAdminFixtures, registerAdminStubRoutes } from './authz-admin-stub.mjs';

const origin = new URL(process.env.CTSV_FRONTEND_ORIGIN ?? 'http://127.0.0.1:5179');
assert.ok(['127.0.0.1', 'localhost'].includes(origin.hostname));
const rolesPath = '/quan-tri/phan-quyen?tab=grants';
const identitiesPath = '/api/ctsv/nen-tang/quan-tri/phan-quyen/nguoi-dung';
const exact = { exact: true };
const browser = await chromium.launch({ channel: 'chrome', headless: true });

try {
  const context = await browser.newContext({ serviceWorkers: 'block', viewport: { width: 1920, height: 1080 } });
  try {
    const page = await context.newPage();
    page.setDefaultTimeout(6000);
    const fixtures = createAdminFixtures('HOC_BONG');
    const staff = fixtures.identities.find((user) => user.userId === '10');
    const deputy = { ...staff, userId: '13', fullName: 'Phó Trưởng phòng Mẫu', staffId: '202' };
    fixtures.identities.push(deputy);
    const requests = [];
    let needsConfirmation = true;
    const profile = await registerAdminStubRoutes({
      page, fixtures, isAdmin: true, authAdmin: false, recordedRequests: requests,
      hooks: {
        onRequest({ method, pathname, url, body }) {
          if (method === 'POST' && pathname.endsWith('/cap-quyen') && !body.confirmEmployment) {
            needsConfirmation = true;
            return { status: 422, json: { errorCode: 'EMPLOYMENT_CONFIRMATION_REQUIRED' } };
          }
          if (method !== 'GET' || pathname !== identitiesPath || !url.searchParams.has('roleCode')) return null;
          const role = url.searchParams.get('roleCode');
          const target = url.searchParams.get('userId');
          const eligible = role === 'pho_truong_phong' ? deputy : staff;
          const items = target && target !== eligible.userId ? [] : [
            { ...eligible, employmentConfirmationRequired: role === 'cv_ctsv' && needsConfirmation },
          ];
          return { json: { items, page: { number: 0, size: 8, totalElements: items.length, totalPages: 1 } } };
        },
      },
    });
    await page.goto(origin.href);
    await page.getByLabel('Tên đăng nhập', exact).fill(profile.username);
    await page.getByLabel('Mật khẩu', exact).fill('synthetic-pass');
    await page.getByRole('button', { name: 'Đăng nhập', ...exact }).click();
    await page.getByRole('heading', { name: 'Tổng quan', ...exact }).waitFor();
    await page.goto(new URL(`${rolesPath}&view=grants`, origin).href);
    await page.getByRole('button', { name: 'Cấp quyền mới', ...exact }).click();
    const dialog = page.getByRole('dialog', { name: 'Cấp quyền mới', ...exact });
    const roleSelect = dialog.getByLabel('Vai trò', exact);
    const moduleSelect = dialog.getByLabel('Phân hệ áp dụng', exact);
    const submit = dialog.getByRole('button', { name: 'Xác nhận cấp quyền', ...exact });
    const confirm = dialog.getByRole('checkbox', { name: /xác nhận cán bộ này hiện còn công tác/i });
    await roleSelect.selectOption('cv_ctsv');
    await moduleSelect.selectOption('HOC_BONG');
    await dialog.getByRole('button', { name: /Nguyễn Thị Chuyên Viên/ }).click();
    await confirm.waitFor();
    assert.equal(await submit.isDisabled(), true, 'The grant requires explicit confirmation');
    await confirm.check();
    assert.equal(await submit.isEnabled(), true);
    await roleSelect.selectOption('pho_truong_phong');
    await moduleSelect.selectOption('DRL');
    await dialog.getByText(/Người nhận không đủ điều kiện cho vai trò và phân hệ đã chọn/).waitFor();
    assert.equal(await submit.isDisabled(), true, 'Changing the role must invalidate the old recipient');
    assert.equal(await confirm.count(), 0);
    await dialog.getByRole('button', { name: 'Đổi người', ...exact }).click();
    await dialog.getByRole('button', { name: /Phó Trưởng phòng Mẫu/ }).waitFor();
    assert.equal(await dialog.getByRole('button', { name: /Nguyễn Thị Chuyên Viên/ }).count(), 0);
    await dialog.getByRole('button', { name: 'Hủy', ...exact }).click();

    needsConfirmation = false;
    await page.goto(new URL(`${rolesPath}&userId=10`, origin).href);
    await page.getByRole('button', { name: 'Cấp thêm vai trò', ...exact }).click();
    await roleSelect.selectOption('pho_truong_phong');
    await moduleSelect.selectOption('DRL');
    await dialog.getByText(/Người nhận không đủ điều kiện cho vai trò và phân hệ đã chọn/).waitFor();
    assert.equal(await dialog.getByRole('button', { name: 'Đổi người', ...exact }).count(), 0);
    assert.equal(await submit.isDisabled(), true, 'A fixed recipient may never bypass the role filter');
    await roleSelect.selectOption('cv_ctsv');
    await moduleSelect.selectOption('HOC_BONG');
    await dialog.getByLabel(/Lý do cấp quyền/).fill('Kiểm thử cấp vai trò cho cán bộ đang công tác');
    const grantResponse = () => page.waitForResponse((r) => r.request().method() === 'POST' && r.url().endsWith('/cap-quyen'));
    const rejected = grantResponse();
    await submit.click();
    assert.equal((await rejected).status(), 422);
    await confirm.waitFor();
    assert.equal(await confirm.isChecked(), false, 'A changed source status requires a new confirmation');
    assert.equal(await submit.isDisabled(), true);
    const grantWrites = () => requests.filter((request) => request.method === 'POST' && request.pathname.endsWith('/cap-quyen'));
    assert.equal(grantWrites().length, 1, 'The application must only recheck the recipient after a rejected grant');
    await confirm.check();
    const saved = grantResponse();
    await submit.click();
    assert.equal((await saved).status(), 201);
    const [firstPost, post] = grantWrites();
    assert.equal(firstPost.body.confirmEmployment, undefined);
    assert.notEqual(firstPost.headers['idempotency-key'], post.headers['idempotency-key']);
    assert.equal(post.body.confirmEmployment, true);
    assert.equal(post.body.userId, '10');
    assert.equal(post.body.roleCode, 'cv_ctsv');
    assert.equal(post.body.moduleCode, 'HOC_BONG');
    const queries = requests.filter(({ method, pathname }) => method === 'GET' && pathname === identitiesPath)
      .map(({ search }) => new URLSearchParams(search));
    assert.ok(queries.some((q) => q.get('roleCode') === 'cv_ctsv' && q.get('moduleCode') === 'HOC_BONG' && !q.has('userId')));
    assert.ok(queries.some((q) => q.get('roleCode') === 'pho_truong_phong' && q.get('moduleCode') === 'DRL' && q.get('userId') === '10'));
    console.log('PASS chọn người theo vai trò, xác nhận còn công tác và kiểm tra người cố định B1 (HTTP STUB).');
  } finally {
    await context.close();
  }
} finally {
  await browser.close();
}
