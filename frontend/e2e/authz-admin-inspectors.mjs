import assert from 'node:assert/strict';
import { BASE_ADMIN } from './authz-admin-stub.mjs';

export async function checkInspectors(runCase, waitVisible) {
  await runCase('AUTHZ07-B18-account-and-grant-history', {}, async ({ page, login, recordedRequests }) => {
    await login('/quan-tri/phan-quyen');
    const row = page.locator('tbody tr').filter({ hasText: 'Chuyên viên CTSV' }).filter({ hasText: 'Đang hiệu lực' });
    await row.getByRole('button', { name: 'Nguyễn Thị Chuyên Viên' }).click();
    const person = page.locator('aside[aria-label="Quyền trực tiếp của người dùng"]');
    await waitVisible(person.getByText('Quản lý đợt', { exact: true }));
    assert.equal(await person.locator('li button').count(), 3);
    await person.getByRole('button', { name: 'Cấp thêm vai trò' }).click();
    const form = page.locator('dialog[open]');
    await waitVisible(form.getByText('Nguyễn Thị Chuyên Viên'));
    assert.equal(await form.getByLabel('Vai trò', { exact: true }).inputValue(), '');
    await page.keyboard.press('Escape');
    await row.getByRole('button', { name: 'Chuyên viên CTSV' }).click();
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
    await login('/quan-tri/phan-quyen');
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
    await page.locator('aside li').filter({ hasText: 'Đang hiệu lực' }).getByRole('button').click();
    await inspector.getByRole('button', { name: 'Gia hạn' }).click();
    await dialog.getByLabel('Không giới hạn thời gian').check();
    await dialog.getByRole('button', { name: 'Lưu thời hạn' }).click();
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
    for (let i = 0; i < 8; i++) fixtures.grants.push({ ...ended, grantId: String(400 + i) });
    await login('/quan-tri/phan-quyen');
    const row = page.locator('tbody tr').filter({ hasText: 'Chuyên viên CTSV' }).filter({ hasText: 'Đang hiệu lực' });
    await row.getByRole('button', { name: 'Nguyễn Thị Chuyên Viên' }).click();
    const person = page.locator('aside[aria-label="Quyền trực tiếp của người dùng"]');
    const next = person.getByRole('button', { name: 'Trang sau' });
    await next.click();
    await waitVisible(person.locator('li:only-child'));
    const reads = () => recordedRequests.filter((r) => r.pathname.endsWith('/hieu-luc') ||
      (r.pathname.endsWith('/cap-quyen') && r.search.includes('userId=10'))).length;
    const initial = reads();
    await page.getByRole('tab', { name: /4\. Nhật ký/ }).click();
    await waitVisible(page.getByRole('table', { name: 'Danh sách nhật ký phân quyền' }));
    await page.getByRole('tab', { name: /1\. Cấp quyền/ }).click();
    await waitVisible(next);
    assert.equal(await next.isDisabled(), true);
    assert.equal(reads(), initial);
    await page.locator('tbody').getByRole('button', { name: 'Quản trị CTSV Gốc' }).click();
    await waitVisible(person.getByText('Các lượt cấp (1)'));
    assert.equal(await person.getByText('Quản lý đợt').count(), 0);
    assert.equal(await next.count(), 0);
  });
}
