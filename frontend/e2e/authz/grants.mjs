import assert from "node:assert/strict";
import { BASE_ADMIN, createAdminFixtures, registerAdminStubRoutes } from "../authz-admin-stub.mjs";
import { toLocalDateTimeInput } from "../../src/features/foundation/authz/authzAdminModel.ts";
import { loginToOverview } from '../admin-browser.mjs';

export async function checkGrantActions({ browser, origin: suiteOrigin }) {
  const origin = new URL(suiteOrigin);

  const exact = { exact: true };

  const rolesPath = '/quan-tri/phan-quyen?tab=grants&view=grants';

  const grantsPath = `${BASE_ADMIN}/cap-quyen`;

  const peoplePath = `${BASE_ADMIN}/nguoi-dung`;

  const templatePath = `${BASE_ADMIN}/vai-tro/cv_ctsv/phan-he/DRL/quyen`;

  assert.ok(['127.0.0.1', 'localhost'].includes(origin.hostname));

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
  await loginToOverview(page, origin, profile);
  await page.goto(new URL(rolesPath, origin).href);
  const table = page.getByRole('table', { name: 'Danh sách bản cấp quyền cố định toàn trường', ...exact });
  await table.waitFor();
  assert.deepEqual(requests.map(({ url }) => url.pathname).sort(), [grantsPath, `${BASE_ADMIN}/vai-tro`].sort(),
    'An idle grant table loads exactly the grant list and the roles for its direct filter, without grant details');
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
  const didWarn = page.waitForEvent('dialog');
  page.once('dialog', (dialog) => dialog.dismiss());
  await page.keyboard.press('Escape');
  assert.equal((await didWarn).type(), 'confirm');
  assert.equal(await why.inputValue(), reason, 'Bỏ qua cảnh báo phải giữ nguyên bản nháp');
  assert.equal(await end.inputValue(), draftEnd);
  assert.equal(started(detailPath, 'PATCH').length, 0);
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
  const refreshedList = response(grantsPath, 'GET', 200);
  const refreshedDetail = response(detailPath, 'GET', 200);
  await enabled(permissions, 'Lưu điều chỉnh').click();
  await Promise.all([denySaved, refreshedList, refreshedDetail]);
  const denyWrites = recordedRequests.filter(({ pathname, method }) => pathname === denyPath && method === 'PUT');
  assert.equal(denyWrites.length, 2);
  assert.deepEqual(denyWrites[1].body.deniedPermissionCodes, ['drl.legacy.old']);
  assert.equal(denyWrites[1].body.reason, permissionReason);
  await permissions.getByText(/Đã lưu thay đổi/).waitFor();
  await permissions.getByRole('button', { name: 'Đóng', ...exact }).click();
  await edit.waitFor();
  await row.getByText('−1 quyền', exact).waitFor();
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
  await role.locator('option[value="cv_ctsv"]').waitFor({ state: 'attached' });
  await enabled(create, 'Xác nhận cấp quyền').click();
  await create.getByText('Vui lòng chọn vai trò.', exact).waitFor();
  assert.equal(await role.evaluate((element) => element === document.activeElement), true);
  assert.equal(started(grantsPath, 'POST').length, 0);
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

  page.once('dialog', (dialog) => dialog.accept());
  await create.getByRole('button', { name: 'Hủy', ...exact }).click();
  await create.waitFor({ state: 'detached' });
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

  page.once('dialog', (dialog) => dialog.accept());
  await create.getByRole('button', { name: 'Hủy', ...exact }).click();
  await create.waitFor({ state: 'detached' });
  await page.getByRole('button', { name: 'Đóng ngăn chi tiết', ...exact }).click();
  await page.getByRole('button', { name: 'Theo lượt cấp', ...exact }).click();
  await page.getByRole('combobox', { name: 'Trạng thái lượt cấp', ...exact }).selectOption('SCHEDULED');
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
}

export async function checkRecipients({ browser, origin: suiteOrigin }) {
  const origin = new URL(suiteOrigin);

  assert.ok(['127.0.0.1', 'localhost'].includes(origin.hostname));

  const rolesPath = '/quan-tri/phan-quyen?tab=grants';

  const identitiesPath = '/api/ctsv/nen-tang/quan-tri/phan-quyen/nguoi-dung';

  const exact = { exact: true };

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
    await loginToOverview(page, origin, profile);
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
    await submit.click();
    await dialog.getByText('Xác nhận cán bộ còn công tác trước khi cấp quyền.', exact).waitFor();
    assert.equal(await confirm.evaluate((input) => input === document.activeElement), true);
    assert.equal(requests.filter(({ method, pathname }) => method === 'POST' && pathname.endsWith('/cap-quyen')).length, 0,
      'Thiếu xác nhận thì chỉ hiển thị lỗi, không gửi lệnh ghi');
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
    page.once('dialog', (dialog) => dialog.accept());
    await dialog.getByRole('button', { name: 'Hủy', ...exact }).click();
    await dialog.waitFor({ state: 'detached' });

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
    await submit.click();
    await dialog.getByText('Xác nhận cán bộ còn công tác trước khi cấp quyền.', exact).waitFor();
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
}

export async function checkGrantHandoff({ browser, origin: suiteOrigin }) {
  const origin = new URL(suiteOrigin);

  assert.ok(['127.0.0.1', 'localhost'].includes(origin.hostname));

  const rolesPath = '/quan-tri/phan-quyen?tab=grants';

  const adminPath = '/quan-tri/nguoi-dung';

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
      await loginToOverview(page, origin, profile);
      await check({ page, fixtures, requests });
    } finally {
      await context.close();
    }
  }

  await run(async ({ page, fixtures, requests }) => {
    const grant = fixtures.grants.find((item) => item.userId === '10' && item.grantStatus === 'ACTIVE');
    fixtures.grants.push({
      ...grant, grantId: '500', moduleCode: 'HOC_BONG', effectiveTo: null, denied: [], inactiveDenied: [],
    });
    for (let index = 1;index < 20;index += 1) {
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
    assert.match(await currentTab.innerText(), /21/);
    await statuses.getByRole('tab', { name: /^Sắp tới.*1/ }).waitFor();
    await statuses.getByRole('tab', { name: /^Đã kết thúc.*1/ }).waitFor();
    assert.equal(await specialist.count(), 1);
    assert.ok(await specialist.getByRole('button', { name: /Điểm rèn luyện/ }).count() > 0);
    assert.equal(await person.evaluate((panel) => panel.scrollWidth > panel.clientWidth), false,
      'Ngăn quyền không tràn ngang ở viewport desktop hẹp');
    const firstReads = [['10', 'ACTIVE', '0']];
    assert.deepEqual(reads(), firstReads, 'Không nạp các trạng thái chưa mở để lấy số lượt');
    assert.equal(requests.filter(({ pathname }) => pathname.endsWith('/nguoi-dung/10/hieu-luc')).length, 1);
    const size = person.getByRole('combobox', { name: 'Số lượt cấp mỗi trang' });
    assert.equal(await size.inputValue(), '20');
    assert.deepEqual(await size.locator('option').evaluateAll((items) => items.map((item) => item.value)), ['20', '50', '100']);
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
    assert.deepEqual(reads(), [
      ...firstReads, ['10', 'ACTIVE', '1'], ['10', 'SCHEDULED', '0'], ['10', 'ENDED', '0'],
    ], 'Chỉ nạp từng trạng thái khi mở và dùng lại trang đầu đã đọc sau khi quay về');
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
    await statuses.getByRole('tab', { name: /^Đang hiệu lực.*20/ }).waitFor();
    assert.equal(await scholarship.count(), 0);

    const locked = fixtures.identities.find(({ userId }) => userId === '12');
    fixtures.grants.push({
      ...grant, grantId: '521', userId: locked.userId, fullName: locked.fullName, email: locked.email,
    });
    await page.goto(new URL(`${rolesPath}&userId=12`, origin).href);
    await person.getByText('Danh tính đã khóa', { exact: true }).waitFor();
    const existing = visibleGrants.getByRole('button', { name: /Chuyên viên CTSV.*Điểm rèn luyện/ });
    await currentTab.press('Tab');
    assert.equal(await existing.evaluate((node) => node === document.activeElement), true);
    await page.keyboard.press('Tab');
    const historyLink = person.getByRole('button', { name: 'Nhật ký lượt cấp #521', exact: true });
    assert.equal(await historyLink.evaluate((node) => node === document.activeElement), true);
    assert.equal(await person.getByRole('button', { name: /Sửa quyền|Thu hồi|Gia hạn/ }).count(), 0);
    await page.keyboard.press('Tab');
    const close = person.getByRole('button', { name: 'Đóng ngăn chi tiết', exact: true });
    assert.equal(await close.evaluate((node) => node === document.activeElement), true);
    await page.keyboard.press('Shift+Tab');
    assert.equal(await historyLink.evaluate((node) => node === document.activeElement), true);
    await page.keyboard.press('Shift+Tab');
    assert.equal(await existing.evaluate((node) => node === document.activeElement), true);
    console.log('PASS B1 mở đúng người, tải theo trạng thái, phục hồi lỗi phân trang và quay lại đúng tài khoản (HTTP STUB).');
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
    await Promise.all([
      page.waitForEvent('dialog').then(async (question) => {
        await question.accept();
        assert.equal(question.type(), 'confirm');
        assert.match(question.message(), /thay đổi chưa lưu/i);
      }),
      page.keyboard.press('Escape'),
    ]);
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
      return {
        json: {
          authzRevision: 'c5-u3', identity: { userId: '1', studentId: null, staffId: null },
          authFunctions: ['ctsv.access'], platformPermissions: ['ctsv.users.manage'],
          managementPermissions: {}, contextualAreas: {}, degradedModules: [],
        }
      };
    },
  });

  await run(async ({ page, fixtures, requests }) => {
    for (const identity of fixtures.identities) {
      delete identity.email;
      delete identity.accountIds;
      delete identity.etag;
    }
    for (const grant of fixtures.grants) delete grant.email;
    const account = adminPath + '?tab=accounts&accountId=00000000-0000-4000-8000-000000000010';
    const link = rolesPath + '&view=grants&returnTo=' + encodeURIComponent(account);
    await page.goto(new URL(link, origin).href);
    const table = page.getByRole('table', { name: /Danh sách bản cấp/ });
    await table.getByRole('button', { name: 'Chuyên viên CTSV', exact: true }).click();
    const detail = page.locator('aside[aria-label*="Chi tiết và thao tác nhanh"]');
    await detail.getByRole('button', { name: 'Điều chỉnh quyền', exact: true }).waitFor();
    const reads = () => requests.filter((r) => r.method === 'GET' && r.pathname.startsWith(BASE_ADMIN));
    assert.deepEqual(reads().map((r) => r.pathname), [
      BASE_ADMIN + '/cap-quyen', BASE_ADMIN + '/vai-tro', BASE_ADMIN + '/cap-quyen/101',
    ]);
    assert.equal(await detail.getByRole('link', { name: /tài khoản/i }).count(), 0);
    await detail.getByRole('button', { name: 'Quyền của người này', exact: true }).click();
    const person = page.locator('aside[aria-label="Quyền trực tiếp của người dùng"]');
    await person.getByRole('heading', { name: 'Nguyễn Thị Chuyên Viên', exact: true }).waitFor();
    await person.getByRole('button', { name: /Chuyên viên CTSV.*Điểm rèn luyện/ }).waitFor();
    assert.equal(reads().filter((r) => r.pathname.endsWith('/nguoi-dung/10/hieu-luc')).length, 1);
    assert.equal(await person.getByRole('link', { name: /tài khoản/i }).count(), 0);
    assert.doesNotMatch(await page.locator('main').innerText(), /@dut\.udn\.vn|00000000-0000-4000-8000-/);
    assert.equal(requests.some((r) => r.pathname.startsWith('/api/ctsv/nen-tang/quan-tri/nguoi-dung')), false);
    console.log('PASS chỉ quản lý phân quyền không tải thông tin tài khoản hoặc mở liên kết quay lại giả (HTTP STUB).');
  }, {
    onRequest({ method, pathname }) {
      if (method !== 'GET' || pathname !== '/api/ctsv/nen-tang/toi/quyen-han') return null;
      return {
        json: {
          authzRevision: 'c5-u3', identity: { userId: '1', studentId: null, staffId: null },
          authFunctions: ['ctsv.access'], platformPermissions: ['ctsv.roles.manage'],
          managementPermissions: {}, contextualAreas: {}, degradedModules: [],
        }
      };
    },
  });
}

export async function checkDirtyNavigation({ browser, origin: suiteOrigin }) {
  const origin = new URL(suiteOrigin);

  assert.ok(['127.0.0.1', 'localhost'].includes(origin.hostname));

  const page = await browser.newPage({ viewport: { width: 1920, height: 1080 }, serviceWorkers: 'block' });
  page.setDefaultTimeout(4000);
  const recordedRequests = [];
  const account = await registerAdminStubRoutes({
    page, fixtures: createAdminFixtures(), recordedRequests, isAdmin: true, hooks: {},
  });
  const exact = { exact: true };
  await loginToOverview(page, origin, account);
  await page.goto(new URL('/quan-tri/phan-quyen', origin).href);
  await page.getByRole('button', { name: 'Theo lượt cấp', ...exact }).click();
  await page.getByRole('button', { name: 'Cấp quyền mới', ...exact }).first().click();
  const form = page.getByRole('dialog', { name: 'Cấp quyền mới', ...exact });
  const reason = form.getByLabel(/Lý do cấp quyền/);
  const draft = 'Đối chiếu cán bộ trước khi ghi';
  await reason.fill(draft);
  const original = page.url();
  const dialogs = [];
  page.on('dialog', async (dialog) => {
    dialogs.push(dialog.message());
    if (dialogs.length === 1) await dialog.dismiss();
    else await dialog.accept();
  });
  await page.goBack();
  await page.waitForURL(original);
  assert.equal(dialogs.length, 1, 'Back phải hỏi trước khi mất nháp');
  assert.equal(await reason.inputValue(), draft);
  await page.goBack();
  await form.waitFor({ state: 'hidden' });
  assert.equal(dialogs.length, 2);
  assert.equal(new URL(page.url()).searchParams.get('view'), null);
  assert.equal(recordedRequests.filter((r) => r.method !== 'GET' && r.pathname.includes('/phan-quyen/')).length, 0);
  console.log('PASS Back hỏi trước khi bỏ nháp, hủy giữ nguyên dữ liệu và lịch sử, đồng ý mới rời màn hình (HTTP STUB).');
}
