import assert from 'node:assert/strict';
import { BASE_ADMIN } from './authz-admin-stub.mjs';

export async function checkInspectors(runCase, waitVisible) {
  await runCase('person-role-first-and-empty-grant', { viewport: { width: 960, height: 540 } }, async ({ page, login, fixtures, recordedRequests }) => {
    const active = fixtures.grants.find(({ grantId }) => grantId === '101');
    fixtures.grants.push(
      { ...active, grantId: '201', roleCode: 'pho_truong_phong', roleName: 'Phó Trưởng phòng CTSV', effectiveTo: null },
      { ...active, grantId: '202', moduleCode: 'HOC_BONG' },
    );
    await login('/quan-tri/phan-quyen');
    const opener = page.getByRole('row').filter({ hasText: 'Nguyễn Thị Chuyên Viên' })
      .getByRole('button', { name: 'Xem quyền', exact: true });
    await opener.press('Enter');
    const person = page.locator('aside[aria-label="Quyền trực tiếp của người dùng"]');
    const activeTab = person.getByRole('tabpanel');
    const group = activeTab.getByRole('region', { name: 'Chuyên viên CTSV', exact: true });
    const specialist = group.getByRole('button', { name: /Điểm rèn luyện.*Xem quyền/ });
    await waitVisible(specialist);
    await waitVisible(group.getByRole('button', { name: /Học bổng.*Xem quyền/ }));
    const deputy = activeTab.getByRole('region', { name: 'Phó Trưởng phòng CTSV', exact: true });
    await waitVisible(deputy.getByRole('button', { name: /Điểm rèn luyện.*Không thời hạn.*Xem quyền/ }));
    assert.equal(await group.count(), 1, 'Một vai trò chứa các phân hệ của chính vai trò đó');
    assert.equal(recordedRequests.filter(({ pathname }) => /\/cap-quyen\/\d+$/.test(pathname)).length, 0);
    await specialist.press('Enter');
    const detail = page.locator('aside[aria-label*="Chi tiết và thao tác nhanh"]');
    await waitVisible(detail.getByRole('button', { name: 'Điều chỉnh quyền', exact: true }));
    assert.deepEqual(recordedRequests.filter(({ pathname }) => /\/cap-quyen\/\d+$/.test(pathname))
      .map(({ pathname }) => pathname), [`${BASE_ADMIN}/cap-quyen/101`]);
    await detail.getByRole('button', { name: 'Về quyền của người dùng', exact: true }).click();
    await specialist.and(page.locator(':focus')).waitFor();
    const summary = activeTab.getByText('Quyền hiệu lực theo phân hệ', { exact: true });
    const permission = activeTab.getByText('Quản lý đợt', { exact: true });
    assert.equal(await permission.isVisible(), false);
    await summary.click();
    await waitVisible(permission);
    assert.equal(await permission.count(), 1);
    await page.keyboard.press('Escape');
    await opener.and(page.locator(':focus')).waitFor();
  });

  await runCase('person-warms-other-tabs-with-independent-failure', {}, async ({ page, login, fixtures }) => {
    const scheduledGrant = fixtures.grants.find(({ grantId }) => grantId === '102');
    fixtures.grants.push({ ...scheduledGrant, grantId: '203', grantStatus: 'ENDED', effectiveTo: scheduledGrant.effectiveFrom });
    const isGrantRead = (url, status) => url.pathname === `${BASE_ADMIN}/cap-quyen` &&
      url.searchParams.get('status') === status && url.searchParams.get('userId') === '10';
    const releaseActive = Promise.withResolvers();
    const release = Promise.withResolvers();
    let scheduledReads = 0;
    await page.route((url) => isGrantRead(url, 'ACTIVE'), async (route) => {
      await releaseActive.promise;
      await route.fallback();
    });
    await page.route((url) => isGrantRead(url, 'SCHEDULED'), async (route) => {
      scheduledReads++;
      await release.promise;
      await route.fallback();
    });
    await page.route((url) => isGrantRead(url, 'ENDED'), (route) =>
      route.fulfill({ status: 503, json: { errorCode: 'DEPENDENCY_UNAVAILABLE' } }), { times: 1 });
    try {
      const started = Promise.all(['ACTIVE', 'SCHEDULED', 'ENDED'].map((status) =>
        page.waitForRequest((request) => isGrantRead(new URL(request.url()), status)))).catch((error) => error);
      await login('/quan-tri/phan-quyen?userId=10');
      const startedReads = await started;
      if (startedReads instanceof Error) throw startedReads;
      releaseActive.resolve();
      const person = page.locator('aside[aria-label="Quyền trực tiếp của người dùng"]');
      const tab = person.getByRole('tabpanel');
      await waitVisible(tab.getByRole('button', { name: /Chuyên viên CTSV.*Điểm rèn luyện/ }));
      assert.equal(await tab.getByRole('alert').count(), 0);
      await person.getByRole('tab', { name: /^Sắp tới/ }).click();
      await waitVisible(tab.getByRole('status', { name: 'Đang tải dữ liệu' }));
      release.resolve();
      await waitVisible(tab.getByRole('button', { name: /Phó Trưởng phòng CTSV.*Điểm rèn luyện/ }));
      assert.equal(scheduledReads, 1, 'Chuyển tab trong lúc tải không gửi lại GET');
      assert.equal(await tab.getByText('Quyền hiệu lực theo phân hệ', { exact: true }).count(), 0);
      await person.getByRole('tab', { name: /^Đã kết thúc/ }).click();
      await tab.getByRole('button', { name: 'Thử lại', exact: true }).click();
      const cancelledRow = tab.getByRole('button', { name: /Đã hủy lịch · Dự kiến bắt đầu/ });
      const endedRow = tab.getByRole('button', { name: /Đã kết thúc/ });
      await waitVisible(cancelledRow);
      await waitVisible(endedRow);
      assert.equal(await cancelledRow.locator('time').getAttribute('datetime'), '2027-01-01T00:00:00Z');
      assert.equal(await endedRow.locator('time').getAttribute('datetime'), '2025-12-31T00:00:00Z');
      assert.equal(await tab.getByRole('listitem').count(), 2);
      assert.equal(await tab.getByText('Quản lý đợt', { exact: true }).count(), 0);

      await person.getByRole('tab', { name: /^Đang hiệu lực/ }).click();
      const specialist = tab.getByRole('button', { name: /Chuyên viên CTSV.*Điểm rèn luyện/ });
      await specialist.click();
      const detail = page.locator('aside[aria-label*="Chi tiết và thao tác nhanh"]');
      await detail.getByRole('button', { name: 'Thu hồi quyền', exact: true }).click();
      const confirm = page.getByRole('dialog', { name: 'Xác nhận thu hồi quyền', exact: true });
      await confirm.getByLabel(/Lý do thực hiện/).fill('Kiểm tra lượt thu hồi chuyển sang Đã kết thúc');
      await confirm.getByRole('button', { name: 'Thu hồi quyền', exact: true }).click();
      await waitVisible(detail.getByRole('button', { name: 'Xem chi tiết', exact: true }));
      await detail.getByRole('button', { name: 'Về quyền của người dùng', exact: true }).click();
      await waitVisible(tab.getByText('Chưa có lượt cấp trực tiếp đang hiệu lực', { exact: true }));
      await person.getByRole('tab', { name: /^Đã kết thúc.*3/ }).click();
      const revoked = tab.getByRole('button', { name: /Đã kết thúc/ }).and(tab.locator('[data-grant-id="101"]'));
      await waitVisible(revoked);
      const grant = fixtures.grants.find(({ grantId }) => grantId === '101');
      assert.equal(await revoked.locator('time').getAttribute('datetime'), grant.effectiveTo);
      assert.ok(Date.parse(grant.effectiveTo) > Date.parse(grant.effectiveFrom));
      assert.equal(await tab.getByRole('listitem').count(), 3);
    } finally {
      releaseActive.resolve();
      release.resolve();
    }
  });

  await runCase('AUTHZ07-B18-account-and-grant-history', {}, async ({ page, login, recordedRequests }) => {
    await login('/quan-tri/phan-quyen');
    const row = page.getByRole('row').filter({ hasText: 'Nguyễn Thị Chuyên Viên' });
    await row.getByRole('button', { name: 'Xem quyền', exact: true }).click();
    const person = page.locator('aside[aria-label="Quyền trực tiếp của người dùng"]');
    const effectiveSummary = person.getByText('Quyền hiệu lực theo phân hệ', { exact: true });
    const effectivePermission = person.getByText('Quản lý đợt', { exact: true });
    await waitVisible(effectiveSummary);
    assert.equal(await effectivePermission.isVisible(), false);
    await effectiveSummary.click();
    await waitVisible(effectivePermission);
    assert.equal(recordedRequests.filter(({ pathname }) => pathname.endsWith('/nguoi-dung/10/hieu-luc')).length, 1);
    assert.equal(recordedRequests.some(({ pathname }) => /\/cap-quyen\/\d+$/.test(pathname)), false);
    const statuses = person.getByRole('tablist', { name: 'Trạng thái lượt cấp' });
    const visibleGrants = person.getByRole('tabpanel');
    const specialist = person.getByRole('button', { name: /Chuyên viên CTSV.*Điểm rèn luyện/ });
    await waitVisible(specialist);
    assert.equal(await visibleGrants.getByRole('button').count(), 1);
    await statuses.getByRole('tab', { name: /^Sắp tới/ }).click();
    await waitVisible(person.getByRole('button', { name: /Phó Trưởng phòng CTSV.*Điểm rèn luyện/ }));
    assert.equal(await visibleGrants.getByRole('listitem').getByRole('button').count(), 1);
    await statuses.getByRole('tab', { name: /^Đã kết thúc/ }).click();
    await waitVisible(specialist);
    assert.equal(await visibleGrants.getByRole('listitem').getByRole('button').count(), 1);
    await statuses.getByRole('tab', { name: /^Đang hiệu lực/ }).click();
    await waitVisible(specialist);
    await person.getByRole('button', { name: 'Cấp thêm vai trò' }).click();
    const form = page.locator('dialog[open]');
    await waitVisible(form.getByText('Nguyễn Thị Chuyên Viên'));
    assert.equal(await form.getByLabel('Vai trò', { exact: true }).inputValue(), '');
    await page.keyboard.press('Escape');
    await specialist.click();
    await page.getByRole('button', { name: 'Nhật ký lượt cấp' }).click();
    const log = page.getByRole('table', { name: 'Danh sách nhật ký phân quyền' });
    await waitVisible(log.getByText('Quản trị CTSV Gốc'));
    assert.equal(await log.locator('tbody tr').count(), 1);
    const query = new URLSearchParams(recordedRequests.filter((r) => r.pathname.endsWith('/nhat-ky')).at(-1).search);
    assert.equal(query.get('targetType'), 'GRANT');
    assert.equal(query.get('targetId'), '101');
    await log.getByRole('button').first().click();
    await waitVisible(page.getByRole('region', { name: 'Trước và sau' }).getByText(/Chặn riêng/));
    await page.getByRole('button', { name: 'Xem lượt cấp hiện tại' }).click();
    await waitVisible(page.getByRole('heading', { name: /Chi tiết bản cấp #101/ }));
    assert.equal(recordedRequests.filter((r) => r.pathname.startsWith(BASE_ADMIN) && r.method !== 'GET').length, 0);
  });

  await runCase('AUTHZ07-B19-restore-and-off-page-expiry', {}, async ({ page, login, fixtures, recordedRequests }) => {
    await login('/quan-tri/phan-quyen?tab=grants&view=grants');
    const row = page.locator('tbody tr').filter({ hasText: 'Chuyên viên CTSV' }).filter({ hasText: 'Đang hiệu lực' });
    await row.getByRole('button', { name: 'Chuyên viên CTSV' }).click();
    const inspector = page.locator('aside[aria-label*="Chi tiết và thao tác nhanh"]');
    const undo = inspector.getByRole('button', { name: 'Bỏ chặn riêng Đối soát ký số' });
    const grant = fixtures.grants.find((item) => item.grantId === '101');
    const etag = grant.etag;
    await undo.click();
    const dialog = page.locator('dialog[open]').last();
    await dialog.getByLabel(/Lý do thực hiện/).fill('Khôi phục theo mẫu hiện hành');
    await dialog.getByRole('button', { name: 'Bỏ chặn riêng' }).click();
    await waitVisible(row.getByText('−1 quyền'));
    await waitVisible(inspector.getByText('Ngoài mẫu'));
    assert.equal(await undo.count(), 0);
    const writes = recordedRequests.filter((r) => r.method === 'PUT' && r.pathname.endsWith('/ngoai-le-chan'));
    assert.equal(writes.length, 1);
    assert.equal(writes[0].headers['if-match'], etag);
    assert.deepEqual(writes[0].body.deniedPermissionCodes, ['drl.legacy.old']);

    await page.getByRole('button', { name: 'Hẹn giờ', exact: true }).click();
    await row.waitFor({ state: 'hidden' });
    await page.locator('tbody').getByRole('button', { name: 'Nguyễn Thị Chuyên Viên' }).click();
    const person = page.locator('aside[aria-label="Quyền trực tiếp của người dùng"]');
    await person.getByRole('button', { name: /Chuyên viên CTSV.*Điểm rèn luyện/ }).click();
    await inspector.getByRole('button', { name: 'Gia hạn' }).click();
    await dialog.getByLabel('Không giới hạn thời gian').check();
    await dialog.getByLabel(/Lý do thực hiện/).fill('Chuyển sang thời hạn không giới hạn');
    await dialog.getByRole('button', { name: 'Lưu thời hạn' }).click();
    await waitVisible(dialog.getByText(/Đã lưu thay đổi/));
    await dialog.getByRole('button', { name: 'Đóng', exact: true }).click();
    await waitVisible(inspector.getByText('Không giới hạn', { exact: true }));
    assert.equal(await row.count(), 0);
  });

  await runCase('AUTHZ07-B20-audit-keyboard-and-fallback', { viewport: { width: 960, height: 540 } },
    async ({ page, login, fixtures }) => {
      fixtures.audits[0].actorDisplayName = null;
      await login('/quan-tri/phan-quyen?tab=audit');
      const identity = page.locator('tbody tr', { hasText: 'Hồ sơ CTSV #10' });
      await waitVisible(identity.getByText('Người dùng #1'));
      await identity.getByRole('button').click();
      const panel = page.locator('aside[aria-label*="Chi tiết nhật ký"]');
      await waitVisible(panel);
      await page.keyboard.press('Tab');
      assert.equal(await page.evaluate(() => document.activeElement?.tagName), 'SUMMARY');
      await page.keyboard.press('Enter');
      await waitVisible(panel.getByText('corr-authz-07-1'));
      await page.keyboard.press('Escape');
      await panel.waitFor({ state: 'hidden' });
    });

  await runCase('AUTHZ07-B21-person-keep-alive', {}, async ({ page, login, fixtures, recordedRequests }) => {
    const ended = fixtures.grants.find((g) => g.grantId === '103');
    for (let i = 0; i < 10; i++) fixtures.grants.push({ ...ended, grantId: String(400 + i) });
    await login('/quan-tri/phan-quyen');
    const row = page.getByRole('row').filter({ hasText: 'Nguyễn Thị Chuyên Viên' });
    await row.getByRole('button', { name: 'Xem quyền', exact: true }).click();
    const person = page.locator('aside[aria-label="Quyền trực tiếp của người dùng"]');
    const statuses = person.getByRole('tablist', { name: 'Trạng thái lượt cấp' });
    const summary = person.getByText('Quyền hiệu lực theo phân hệ', { exact: true });
    await summary.click();
    await waitVisible(person.getByText('Quản lý đợt', { exact: true }));
    const endedStatus = statuses.getByRole('tab', { name: /^Đã kết thúc/ });
    await endedStatus.click();
    const next = person.getByRole('button', { name: 'Trang sau' });
    await next.click();
    await waitVisible(person.getByRole('tabpanel').locator('li:only-child'));
    const reads = () => recordedRequests.filter((r) => r.pathname.endsWith('/hieu-luc') ||
      (r.pathname.endsWith('/cap-quyen') && r.search.includes('userId=10'))).length;
    const initial = reads();
    await page.getByRole('tab', { name: /4\. Nhật ký/ }).click();
    await waitVisible(page.getByRole('table', { name: 'Danh sách nhật ký phân quyền' }));
    await page.getByRole('tab', { name: /1\. Cấp quyền/ }).click();
    await waitVisible(next);
    assert.equal(await endedStatus.getAttribute('aria-selected'), 'true');
    assert.equal(await next.isDisabled(), true);
    assert.equal(reads(), initial);
    await page.getByRole('row').filter({ hasText: 'Quản trị CTSV Gốc' })
      .getByRole('button', { name: 'Xem quyền', exact: true }).click();
    await waitVisible(person.getByRole('button', { name: /Quản trị hệ thống.*Nền tảng CTSV/ }));
    await waitVisible(summary);
    assert.equal(await summary.evaluate((element) => element.parentElement.open), false);
    assert.equal(await statuses.getByRole('tab', { name: /^Đang hiệu lực/ }).getAttribute('aria-selected'), 'true');
    assert.equal(await person.getByText('Quản lý đợt').count(), 0);
    assert.equal(await next.count(), 0);
    await page.getByRole('row').filter({ hasText: 'Tài Khoản Đang Khóa' })
      .getByRole('button', { name: 'Xem quyền', exact: true }).click();
    await waitVisible(person.getByText('Danh tính đã khóa', { exact: true }));
    assert.equal(await person.getByRole('button', { name: 'Cấp thêm vai trò', exact: true }).count(), 0);
  });
}
