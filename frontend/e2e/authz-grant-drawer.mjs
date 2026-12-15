import assert from 'node:assert/strict';
import { chromium } from 'playwright-core';
import { BASE_ADMIN, createAdminFixtures, registerAdminStubRoutes } from './authz-admin-stub.mjs';
import { toLocalDateTimeInput } from '../src/features/foundation/authz/authzAdminModel.ts';

const origin = new URL(process.env.CTSV_FRONTEND_ORIGIN ?? 'http://127.0.0.1:5179');
const exact = { exact: true };
const rolesPath = '/quan-tri/phan-quyen?tab=grants&view=grants';
const grantsPath = `${BASE_ADMIN}/cap-quyen`;
const peoplePath = `${BASE_ADMIN}/nguoi-dung`;
const templatePath = `${BASE_ADMIN}/vai-tro/cv_ctsv/phan-he/DRL/quyen`;
assert.ok(['127.0.0.1', 'localhost'].includes(origin.hostname));
const browser = await chromium.launch({ channel: 'chrome', headless: true });

try {
  const context = await browser.newContext({ serviceWorkers: 'block', viewport: { width: 1920, height: 1080 } });
  const page = await context.newPage();
  page.setDefaultTimeout(6000);
  const fixtures = createAdminFixtures();
  const recordedRequests = [];
  const profile = await registerAdminStubRoutes({ page, fixtures, isAdmin: true, authAdmin: false, recordedRequests, hooks: {} });
  const requests = [];
  page.on('request', (request) => {
    const url = new URL(request.url());
    if (url.pathname.startsWith(BASE_ADMIN)) requests.push({ method: request.method(), url });
  });
  const started = (pathname, method = 'GET') => requests.filter((r) => r.method === method && r.url.pathname === pathname);
  const response = (pathname, method, status, predicate = () => true) => page.waitForResponse((r) => {
    const url = new URL(r.url());
    return r.request().method() === method && url.pathname === pathname && r.status() === status && predicate(url);
  });
  const enabled = (form, name) => form.getByRole('button', { name, ...exact }).and(form.locator('button:enabled'));
  async function assertDrawer(form) {
    await form.waitFor();
    assert.equal(await page.locator('dialog[open]').count(), 1, 'The action must only open one native dialog');
    assert.equal(await form.evaluate((el) => Math.round(el.getBoundingClientRect().right) >= innerWidth - 25), true,
      'The dialog should display against the right edge on a desktop viewport');
  }
  await page.goto(origin.href);
  await page.getByLabel('Tên đăng nhập', exact).fill(profile.username);
  await page.getByLabel('Mật khẩu', exact).fill('synthetic-pass');
  await page.getByRole('button', { name: 'Đăng nhập', ...exact }).click();
  await page.getByRole('heading', { name: 'Tổng quan', ...exact }).waitFor();
  await page.goto(new URL(rolesPath, origin).href);
  const table = page.getByRole('table', { name: 'Danh sách bản cấp quyền cố định toàn trường', ...exact });
  await table.waitFor();
  assert.deepEqual(requests.map(({ url }) => url.pathname), [grantsPath], 'An idle grant table only loads one list');
  const grant = fixtures.grants.find(({ grantId }) => grantId === '101');
  const detailPath = `${grantsPath}/${grant.grantId}`;
  const previousEnd = grant.effectiveTo;
  const row = table.getByRole('row').filter({ hasText: 'Nguyễn Thị Chuyên Viên' }).filter({ hasText: 'Đang hiệu lực' }).first();
  await row.getByRole('button', { name: 'Chuyên viên CTSV', ...exact }).click();
  await page.getByRole('button', { name: 'Gia hạn', ...exact }).waitFor();
  assert.equal(started(detailPath).length, 1, 'Opening a grant loads one detail snapshot');
  await page.getByRole('button', { name: 'Gia hạn', ...exact }).click();
  const dates = page.getByRole('dialog', { name: 'Điều chỉnh thời hạn', ...exact });
  await assertDrawer(dates);
  const end = dates.getByLabel('Kết thúc hiệu lực', exact);
  await end.waitFor();
  assert.equal(started(detailPath).length, 1, 'Gia hạn must reuse the detail snapshot and ETag already read');
  assert.equal(await end.inputValue(), toLocalDateTimeInput(previousEnd));
  const draftEnd = toLocalDateTimeInput('2031-06-15T10:30:00Z');
  const reason = 'Đề nghị gia hạn do vướng lịch đối chiếu';
  await end.fill(draftEnd);
  const why = dates.getByLabel(/Lý do thực hiện/);
  await why.fill(reason);
  const oldEtag = grant.etag;
  grant.etag = fixtures.nextEtag('concurrent-change');
  const freshEtag = grant.etag;
  grant.effectiveTo = '2030-05-01T10:30:00Z';
  const conflict = response(detailPath, 'PATCH', 412);
  await enabled(dates, 'Lưu thời hạn').click();
  await conflict;
  const reload = dates.getByRole('button', { name: 'Tải lại bản mới nhất', ...exact });
  await reload.waitFor();
  assert.equal(await dates.getByRole('button', { name: 'Lưu thời hạn', ...exact }).isDisabled(), true);
  assert.equal(await why.inputValue(), reason);
  assert.equal(await end.inputValue(), draftEnd);
  const refreshed = response(detailPath, 'GET', 200);
  await reload.click();
  await refreshed;
  await enabled(dates, 'Lưu thời hạn').waitFor();
  assert.equal(started(detailPath).length, 2, 'Only explicit conflict recovery reads the current grant again');
  assert.equal(await why.inputValue(), reason);
  assert.equal(await end.inputValue(), draftEnd);
  const saved = response(detailPath, 'PATCH', 200);
  await enabled(dates, 'Lưu thời hạn').click();
  await saved;
  const dateWrites = recordedRequests.filter((r) => r.pathname === detailPath && r.method === 'PATCH');
  assert.equal(dateWrites.length, 2);
  assert.deepEqual(dateWrites.map((r) => r.headers['if-match']), [oldEtag, freshEtag]);
  assert.ok(dateWrites.every((r) => r.body.reason === reason && !('effectiveFrom' in r.body)));
  assert.equal(grant.effectiveTo, '2031-06-15T10:30:00.000Z');
  console.log('PASS Gia hạn 0 GET khi đã có chi tiết, 412 giữ bản nháp và yêu cầu ETag mới (Chrome HTTP STUB)');

  await dates.getByRole('button', { name: 'Đóng', ...exact }).click();
  const edit = page.getByRole('button', { name: 'Điều chỉnh quyền', ...exact });
  await edit.waitFor();
  const beforeEditReads = started(detailPath).length;
  const loadedTemplate = response(templatePath, 'GET', 200);
  await edit.click();
  const permissions = page.getByRole('dialog', { name: 'Điều chỉnh quyền', ...exact });
  await assertDrawer(permissions);
  await loadedTemplate;
  await permissions.getByRole('checkbox', { name: /drl\.signing\.reconcile/ }).waitFor();
  assert.equal(started(detailPath).length, beforeEditReads, 'Editing DENY should reuse the same grant snapshot');
  assert.equal(started(templatePath).length, 1, 'Editing DENY should only read one role template');
  const editedPermission = permissions.getByRole('checkbox', { name: /drl\.signing\.reconcile/ });
  const permissionReason = 'Khôi phục quyền đối soát sau khi xác minh';
  await editedPermission.check();
  await permissions.getByLabel(/Lý do thực hiện/).fill(permissionReason);
  const denyPath = `${detailPath}/ngoai-le-chan`;
  grant.etag = fixtures.nextEtag('deny-concurrent-change');
  const permissionConflict = response(denyPath, 'PUT', 412);
  await enabled(permissions, 'Lưu điều chỉnh').click();
  await permissionConflict;
  const permissionReload = permissions.getByRole('button', { name: 'Tải lại bản mới nhất', ...exact });
  await permissionReload.waitFor();
  const originalTemplate = fixtures.templates.get('cv_ctsv:DRL');
  // An unrelated bit changed. The edited reconciliation permission remains valid on its own,
  // so only the consistency check can block a potentially stale overwrite.
  const divergentPermissions = originalTemplate.permissions.map((permission) => permission.permissionCode === 'drl.round.manage'
    ? { ...permission, granted: false }
    : permission);
  await page.route((url) => url.pathname === templatePath, (route) => route.fulfill({
    json: { roleCode: 'cv_ctsv', moduleCode: 'DRL', etag: '"racing-template"', permissions: divergentPermissions },
  }), { times: 1 });
  await permissionReload.click();
  await permissions.getByText('Mẫu quyền đã thay đổi', exact).waitFor();
  assert.equal(await permissions.getByRole('button', { name: 'Lưu điều chỉnh', ...exact }).isDisabled(), true);
  assert.equal(await permissions.getByLabel(/Lý do thực hiện/).inputValue(), permissionReason);
  assert.equal(started(denyPath, 'PUT').length, 1, 'A divergent template must never cause an automatic or unsafe retry');
  await permissionReload.click();
  await enabled(permissions, 'Lưu điều chỉnh').waitFor();
  assert.equal(await editedPermission.isChecked(), true);
  const denySaved = response(denyPath, 'PUT', 200);
  await enabled(permissions, 'Lưu điều chỉnh').click();
  await denySaved;
  const denyWrites = recordedRequests.filter(({ pathname, method }) => pathname === denyPath && method === 'PUT');
  assert.equal(denyWrites.length, 2);
  assert.deepEqual(denyWrites[1].body.deniedPermissionCodes, ['drl.legacy.old']);
  assert.equal(denyWrites[1].body.reason, permissionReason);
  await permissions.getByText(/Đã lưu thay đổi/).waitFor();
  await permissions.getByRole('button', { name: 'Đóng', ...exact }).click();
  await edit.waitFor();
  const beforeTabRoundTrip = [started(grantsPath).length, started(detailPath).length];
  await page.getByRole('tab', { name: /Nhật ký phân quyền/ }).click();
  await page.getByRole('table', { name: 'Danh sách nhật ký phân quyền', ...exact }).waitFor();
  await page.getByRole('tab', { name: /Cấp quyền & Ngoại lệ/ }).click();
  await table.waitFor();
  await edit.waitFor();
  assert.deepEqual([started(grantsPath).length, started(detailPath).length], beforeTabRoundTrip,
    'A read-only tab round trip should reuse both current reads');
  await page.getByRole('button', { name: 'Đóng ngăn chi tiết', ...exact }).click();
  console.log('PASS Điều chỉnh quyền chỉ đọc mẫu khi mở, chặn mẫu lệch sau 412, quay tab đọc không lặp GET (Chrome HTTP STUB)');

  await page.getByRole('button', { name: 'Cấp quyền mới', ...exact }).click();
  const create = page.getByRole('dialog', { name: 'Cấp quyền mới', ...exact });
  await assertDrawer(create);
  const role = create.getByLabel('Vai trò', exact);
  const module = create.getByLabel('Phân hệ áp dụng', exact);
  await role.selectOption('cv_ctsv');
  assert.equal(started(peoplePath).length, 0, 'The generic picker must wait for the role and module');
  const scoped = response(peoplePath, 'GET', 200, (url) => url.searchParams.get('moduleCode') === 'DRL');
  await module.selectOption('DRL');
  await scoped;
  assert.equal(started(peoplePath).length, 1);
  await create.getByRole('button', { name: /Nguyễn Thị Chuyên Viên/ }).click();
  await create.getByLabel(/Lý do cấp quyền/).fill('Kiểm số lượt đọc trong ngăn cấp quyền');
  await enabled(create, 'Xác nhận cấp quyền').waitFor();
  assert.equal(started(peoplePath).length, 1, 'An eligible selection from the exact scope needs no redundant lookup');
  assert.equal(started(grantsPath).filter(({ url }) => url.searchParams.has('userId')).length, 0);
  const disclosure = create.locator('summary').filter({ hasText: 'Đối chiếu thời hạn' });
  const compareActive = response(grantsPath, 'GET', 200, (url) => url.searchParams.get('status') === 'ACTIVE');
  const compareScheduled = response(grantsPath, 'GET', 200, (url) => url.searchParams.get('status') === 'SCHEDULED');
  await disclosure.click();
  await Promise.all([compareActive, compareScheduled]);
  const comparisons = started(grantsPath).filter(({ url }) => url.searchParams.has('userId'));
  assert.equal(comparisons.length, 2);
  for (const { url } of comparisons) {
    assert.deepEqual(['userId', 'roleCode', 'moduleCode'].map((key) => url.searchParams.get(key)), ['10', 'cv_ctsv', 'DRL']);
    assert.ok(Number(url.searchParams.get('size')) < 50, 'The optional comparison should fetch a small page');
  }
  assert.equal(started(grantsPath, 'POST').length, 0);
  console.log('PASS Cấp mới chỉ đọc ứng viên đúng phạm vi và đối chiếu thời hạn khi mở (Chrome HTTP STUB)');

  await create.getByRole('button', { name: 'Hủy', ...exact }).click();
  await page.getByRole('button', { name: 'Theo người dùng', ...exact }).click();
  const personRow = page.getByRole('row').filter({ hasText: 'Nguyễn Thị Chuyên Viên' });
  await personRow.getByRole('button', { name: 'Xem quyền', ...exact }).click();
  const add = page.getByRole('button', { name: 'Cấp thêm vai trò', ...exact });
  await add.waitFor();
  const activeRead = started(grantsPath).filter(({ url }) => url.searchParams.get('userId') === '10').length;
  const identityReads = started(peoplePath).length;
  await add.click();
  await assertDrawer(create);
  assert.equal(await create.getByRole('button', { name: 'Đổi người', ...exact }).count(), 0);
  await create.getByText('Nguyễn Thị Chuyên Viên', exact).waitFor();
  await role.selectOption('cv_ctsv');
  const exactCheck = response(peoplePath, 'GET', 200, (url) => url.searchParams.get('userId') === '10');
  await module.selectOption('DRL');
  await exactCheck;
  await create.getByLabel(/Lý do cấp quyền/).fill('Kiểm tra cấp thêm cho đúng người');
  await enabled(create, 'Xác nhận cấp quyền').waitFor();
  assert.equal(started(peoplePath).length, identityReads + 1);
  assert.equal(started(grantsPath).filter(({ url }) => url.searchParams.get('userId') === '10').length, activeRead);
  assert.equal(started(grantsPath, 'POST').length, 0);
  console.log('PASS Cấp thêm chỉ xác minh đúng người và không nạp lại lượt cấp (Chrome HTTP STUB)');

  await create.getByRole('button', { name: 'Hủy', ...exact }).click();
  await page.getByRole('button', { name: 'Đóng ngăn chi tiết', ...exact }).click();
  await page.getByRole('button', { name: 'Theo lượt cấp', ...exact }).click();
  await table.getByRole('row').filter({ hasText: 'Phó Trưởng phòng CTSV' })
    .getByRole('button', { name: 'Phó Trưởng phòng CTSV', ...exact }).click();
  await page.getByRole('button', { name: 'Đổi lịch cấp', ...exact }).click();
  const scheduledGrant = fixtures.grants.find(({ grantId }) => grantId === '102');
  const scheduledPath = `${grantsPath}/${scheduledGrant.grantId}`;
  const newStart = toLocalDateTimeInput('2028-07-18T09:30:00Z');
  const newEnd = toLocalDateTimeInput('2028-07-30T09:30:00Z');
  const scheduleReason = 'Điều chỉnh thời gian theo lịch trực mới';
  await dates.getByLabel('Bắt đầu hiệu lực', exact).fill(newStart);
  await end.fill(newEnd);
  await why.fill(scheduleReason);
  scheduledGrant.grantStatus = 'ACTIVE';
  scheduledGrant.etag = fixtures.nextEtag('became-active');
  const scheduledConflict = response(scheduledPath, 'PATCH', 412);
  await enabled(dates, 'Lưu thời hạn').click();
  await scheduledConflict;
  const scheduledFresh = response(scheduledPath, 'GET', 200);
  await reload.click();
  await scheduledFresh;
  const discardStart = dates.getByRole('button', { name: 'Bỏ mốc bắt đầu đã nhập', ...exact });
  await discardStart.waitFor();
  assert.equal(await dates.getByRole('button', { name: 'Lưu thời hạn', ...exact }).isDisabled(), true);
  assert.equal(await why.inputValue(), scheduleReason);
  assert.equal(await end.inputValue(), newEnd);
  await discardStart.click();
  const scheduledSaved = response(scheduledPath, 'PATCH', 200);
  await enabled(dates, 'Lưu thời hạn').click();
  await scheduledSaved;
  const scheduleWrites = recordedRequests.filter(({ pathname, method }) => pathname === scheduledPath && method === 'PATCH');
  assert.equal(scheduleWrites[0].body.effectiveFrom, '2028-07-18T09:30:00.000Z');
  assert.equal('effectiveFrom' in scheduleWrites[1].body, false, 'The active grant cannot receive the discarded start');
  assert.equal(scheduleWrites[1].body.reason, scheduleReason);
  assert.equal(scheduledGrant.effectiveTo, '2028-07-30T09:30:00.000Z');
  console.log('PASS Đổi lịch giữ bản nháp khi lượt đã bắt đầu và chỉ bỏ mốc theo xác nhận (Chrome HTTP STUB)');
} finally {
  await browser.close();
}
