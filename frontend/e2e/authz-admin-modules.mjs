import assert from 'node:assert/strict';
import { BASE_ADMIN } from './authz-admin-stub.mjs';

async function openForm(page, login) {
  await login('/quan-tri/phan-quyen?tab=grants&view=grants');
  await page.getByRole('button', { name: 'Cấp quyền mới', exact: true }).click();
  const form = page.locator('dialog[open]');
  return {
    form,
    role: form.getByLabel('Vai trò', { exact: true }),
    module: form.getByLabel('Phân hệ áp dụng'),
    submit: form.getByRole('button', { name: 'Xác nhận cấp quyền' }),
  };
}

async function openPermissionOptions(form) {
  const section = form.locator('summary').filter({ hasText: 'Xem quyền và ngoại lệ' });
  await section.waitFor();
  if (!await section.evaluate((element) => element.parentElement.open)) await section.click();
}

export async function checkGrantModules(runCase, waitVisible) {
  await runCase('AUTHZ07-B22-change-grant-module', { extraSubsystem: 'SHCN' },
    async ({ page, login, recordedRequests, fixtures }) => {
      const { form, role, module, submit } = await openForm(page, login);
      await role.selectOption('admin_ctsv');
      await openPermissionOptions(form);
      await waitVisible(form.getByText('ctsv.roles.manage'));
      assert.equal(await module.inputValue(), 'CTSV');
      assert.equal(await module.isDisabled(), true);

      await role.selectOption('cv_ctsv');
      assert.equal(await module.inputValue(), '');
      assert.deepEqual(await module.locator('option').evaluateAll((opts) => opts.map((o) => o.value)), ['', 'DRL', 'SHCN']);
      const reconcile = form.getByRole('checkbox', { name: /drl\.signing\.reconcile/ });
      await module.selectOption('DRL');
      await form.getByRole('button', { name: /Nguyễn Thị Chuyên Viên/ }).click();
      await openPermissionOptions(form);
      await reconcile.uncheck();
      const changePerson = form.getByRole('button', { name: 'Đổi người' });
      await changePerson.click();
      assert.equal(await module.inputValue(), 'DRL');
      assert.equal(await role.inputValue(), 'cv_ctsv');
      assert.equal(await submit.isDisabled(), true);
      await form.getByRole('button', { name: /Nguyễn Thị Chuyên Viên/ }).click();
      assert.equal(await reconcile.isChecked(), false);
      await form.getByLabel(/Lý do cấp quyền/).fill('Bổ sung quyền cho phân hệ thứ hai');

      // A slow response for the previous choice must not replace the current template.
      const release = Promise.withResolvers();
      await page.route('**/phan-he/SHCN/quyen', async (route) => {
        await release.promise;
        await route.fallback();
      }, { times: 1 });
      const started = page.waitForRequest('**/phan-he/SHCN/quyen');
      await module.selectOption('SHCN');
      await started;
      assert.equal(await submit.isDisabled(), true);
      assert.equal(await reconcile.count(), 0);
      await module.selectOption('DRL');
      await openPermissionOptions(form);
      await waitVisible(reconcile);
      release.resolve();
      assert.equal(await reconcile.isChecked(), true);
      await reconcile.uncheck();
      await module.selectOption('SHCN');
      await openPermissionOptions(form);
      await waitVisible(form.getByText('ext.round.manage'));
      assert.equal(await reconcile.count(), 0);
      assert.equal(await form.getByText(/Thời hạn chồng lấn/).count(), 0);
      assert.equal(await form.getByLabel(/Lý do cấp quyền/).inputValue(), 'Bổ sung quyền cho phân hệ thứ hai');
      await submit.click();
      await waitVisible(page.getByText(/Đã cấp quyền Chuyên viên CTSV.*SHCN/));
      const writes = recordedRequests.filter((r) => r.method === 'POST' && r.pathname === BASE_ADMIN + '/cap-quyen');
      assert.equal(writes.length, 1);
      assert.equal(writes[0].body.moduleCode, 'SHCN');
      assert.deepEqual(writes[0].body.deniedPermissionCodes, []);
      assert.deepEqual(fixtures.toGrantDetail(fixtures.grants[0]).effectiveBreakdown.effectivePermissions, ['ext.round.manage']);
    });

  let catalogState = 'failed';
  await runCase('AUTHZ07-B23-missing-catalog-and-empty-template', {
    hooks: {
      onRequest: ({ pathname }) => {
        if (pathname !== BASE_ADMIN + '/quyen') return null;
        if (catalogState === 'failed') return { status: 503, json: { errorCode: 'SERVICE_UNAVAILABLE' } };
        if (catalogState === 'empty') return { json: [] };
        return null;
      },
    },
  }, async ({ page, login, fixtures, recordedRequests }) => {
    const { form, role, module, submit } = await openForm(page, login);
    await role.selectOption('cv_ctsv');
    const retry = form.getByRole('button', { name: 'Tải lại phân hệ' });
    await waitVisible(retry);
    assert.equal(await module.isDisabled(), true);
    catalogState = 'empty';
    await retry.click();
    await waitVisible(form.getByText('Vai trò này chưa có phân hệ được cấu hình.'));
    assert.equal(await module.locator('option').count(), 1);
    assert.equal(await submit.isDisabled(), true);
    assert.equal(recordedRequests.filter((r) => r.pathname.includes('/phan-he/')).length, 0);

    catalogState = 'ready';
    await retry.click();
    await module.selectOption('DRL');
    await form.getByRole('button', { name: /Nguyễn Thị Chuyên Viên/ }).click();
    await openPermissionOptions(form);
    await waitVisible(form.getByText('drl.signing.reconcile'));
    const template = fixtures.templates.get('cv_ctsv:DRL');
    for (const item of template.permissions) item.granted = false;
    await form.getByLabel(/Lý do cấp quyền/).fill('Kiểm tra mẫu vừa thay đổi');
    await form.getByLabel('Có hiệu lực ngay').uncheck();
    await form.getByLabel('Bắt đầu hiệu lực').fill('2030-01-01T08:00');
    await submit.click();
    await waitVisible(form.getByText(/Vai trò chưa có quyền nào trong mẫu/));
    assert.equal(await form.getByLabel(/Lý do cấp quyền/).inputValue(), 'Kiểm tra mẫu vừa thay đổi');
    await waitVisible(form.getByText(/Mẫu chưa bật quyền nào/));
    assert.equal(await submit.isDisabled(), true);
    assert.equal(recordedRequests.filter((r) => r.method === 'POST' && r.pathname === BASE_ADMIN + '/cap-quyen').length, 1);
    assert.equal(await page.evaluate(() => document.documentElement.scrollWidth - innerWidth), 0);
  });

  await runCase('AUTHZ07-B24-immediate-retry-after-conflict-and-network-loss', {},
    async ({ page, login, fixtures }) => {
      fixtures.grants.find((g) => g.grantId === '101').effectiveTo = '2026-12-12T03:02:00Z';
      await page.clock.setFixedTime(new Date('2026-12-12T03:01:00Z'));
      const { form, role, module, submit } = await openForm(page, login);
      await role.selectOption('cv_ctsv');
      await module.selectOption('DRL');
      await form.getByRole('button', { name: /Nguyễn Thị Chuyên Viên/ }).click();
      await form.getByLabel(/Lý do cấp quyền/).fill('Cấp ngay sau khi lượt cũ kết thúc');
      async function send() {
        const sent = page.waitForRequest((req) =>
          req.method() === 'POST' && new URL(req.url()).pathname === BASE_ADMIN + '/cap-quyen');
        await submit.click();
        const request = await sent;
        return { key: request.headers()['idempotency-key'], body: request.postDataJSON() };
      }
      const rejected = await send();
      await waitVisible(form.getByText(/Khoảng thời gian cấp quyền bị chồng lấn/));
      await page.clock.setFixedTime(new Date('2026-12-12T03:03:00Z'));
      await page.route('**/cap-quyen', (route) => route.abort('failed'), { times: 1 });
      const uncertain = await send();
      await waitVisible(form.getByText('Không thể tạo bản cấp quyền'));
      assert.equal(uncertain.body.effectiveFrom, '2026-12-12T03:03:00.000Z');
      assert.notEqual(uncertain.key, rejected.key);
      await page.clock.setFixedTime(new Date('2026-12-12T03:04:00Z'));
      assert.deepEqual(await send(), uncertain, 'Network loss must preserve the complete request and key');
      await waitVisible(page.getByText(/Đã cấp quyền Chuyên viên CTSV/));
    });

  let rolesUnavailable = true;
  await runCase('AUTHZ07-B25-retry-role-catalog-from-user', {
    hooks: {
      onRequest: ({ pathname }) => rolesUnavailable && pathname === BASE_ADMIN + '/vai-tro'
        ? { status: 503, json: { errorCode: 'SERVICE_UNAVAILABLE' } }
        : null,
    },
  }, async ({ page, login, recordedRequests }) => {
    await login('/quan-tri/phan-quyen');
    await page.getByRole('row').filter({ hasText: 'Nguyễn Thị Chuyên Viên' })
      .getByRole('button', { name: 'Xem quyền', exact: true }).click();
    await page.getByRole('button', { name: 'Cấp thêm vai trò' }).click();
    const form = page.locator('dialog[open]');
    const role = form.getByLabel('Vai trò', { exact: true });
    assert.equal(await role.isDisabled(), true);
    assert.equal(await form.getByRole('button', { name: 'Xác nhận cấp quyền' }).isDisabled(), true);
    await form.getByLabel(/Lý do cấp quyền/).fill('Bổ sung vai trò cho cán bộ');
    await waitVisible(form.getByRole('button', { name: 'Tải lại vai trò' }));
    rolesUnavailable = false;
    await form.getByRole('button', { name: 'Tải lại vai trò' }).click();
    await role.selectOption('cv_ctsv');
    await form.getByLabel('Phân hệ áp dụng').selectOption('DRL');
    await openPermissionOptions(form);
    await waitVisible(form.getByText('drl.signing.reconcile'));
    await waitVisible(form.getByText('Nguyễn Thị Chuyên Viên'));
    assert.equal(await form.getByLabel(/Lý do cấp quyền/).inputValue(), 'Bổ sung vai trò cho cán bộ');
    assert.equal(recordedRequests.filter((r) => r.method === 'POST' && r.pathname === BASE_ADMIN + '/cap-quyen').length, 0);
  });
}
