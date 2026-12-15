import assert from 'node:assert/strict';
import { chromium } from 'playwright-core';
import { createAdminFixtures, registerAdminStubRoutes } from './authz-admin-stub.mjs';

const origin = process.env.CTSV_FRONTEND_ORIGIN ?? 'http://127.0.0.1:5179';
const browser = await chromium.launch({ channel: 'chrome', headless: true });
async function verifyAuthDirectory(viewport) {
  const context = await browser.newContext({
    viewport,
    ignoreHTTPSErrors: new URL(origin).hostname === '127.0.0.1',
    serviceWorkers: 'block',
  });
  const page = await context.newPage();
  page.setDefaultTimeout(5000);
  const requests = [];
  const locked = {
    accountId: '00000000-0000-4000-8000-000000000200',
    username: 'auth.locked.b1',
    authActive: false,
    ctsvAccess: true,
  };
  await registerAdminStubRoutes({
    page, fixtures: createAdminFixtures(), isAdmin: false, authAdmin: true,
    loginFixtures: [locked], recordedRequests: requests, hooks: {
      onRequest({ pathname }) {
        if (pathname === '/api/ctsv/nen-tang/toi/quyen-han') {
          return { status: 403, json: { errorCode: 'CTSV_ACCESS_DENIED' } };
        }
      },
    },
  });
  await page.goto(`${origin}/quan-tri/tai-khoan`);
  const table = page.getByRole('table', { name: 'Danh sách tài khoản đăng nhập' });
  await table.waitFor();
  assert.deepEqual(await table.getByRole('columnheader').allTextContents(), ['Người dùng', 'Trạng thái', 'Thao tác']);

  const normal = table.getByRole('row').filter({ hasText: 'pending.p1.01' });
  await normal.getByRole('button', { name: 'pending.p1.01', exact: true }).click();
  const inspector = page.locator('aside[aria-label="Chi tiết tài khoản pending.p1.01"]');
  const toggle = inspector.getByRole('button', { name: /Kiểm tra truy cập/ });
  await toggle.waitFor();
  assert.equal(await toggle.getAttribute('aria-expanded'), 'false');
  await inspector.getByText('Đăng nhập đang hoạt động', { exact: true }).waitFor();
  const detailReads = () => requests.filter(({ method, pathname }) =>
    method === 'GET' && pathname.startsWith('/api/xac-thuc/tai-khoan/')).length;
  assert.equal(detailReads(), 1);
  await toggle.click();
  await inspector.getByRole('heading', { name: 'Hồ sơ nguồn', exact: true }).waitFor();
  assert.equal(await inspector.getByRole('heading', { name: 'Danh tính CTSV' }).count(), 0);
  await toggle.click();
  await inspector.getByText('Đăng nhập đang hoạt động', { exact: true }).waitFor();
  assert.equal(detailReads(), 1);

  await inspector.getByRole('button', { name: 'Đóng ngăn chi tiết', exact: true }).click();
  await table.getByRole('button', { name: locked.username, exact: true }).click();
  const lockedInspector = page.locator(`aside[aria-label="Chi tiết tài khoản ${locked.username}"]`);
  const lockedToggle = lockedInspector.getByRole('button', { name: /Kiểm tra truy cập/ });
  await lockedToggle.waitFor();
  assert.equal(await lockedToggle.getAttribute('aria-expanded'), 'true');
  await lockedInspector.getByText('Đăng nhập đã khóa', { exact: true }).waitFor();
  await lockedInspector.getByRole('button', { name: 'Mở khóa tài khoản', exact: true }).waitFor();
  const branchMenu = lockedInspector.getByRole('button', { name: 'Thao tác đăng nhập', exact: true });
  await branchMenu.click();
  await branchMenu.press('Escape');
  assert.equal(await branchMenu.getAttribute('aria-expanded'), 'false');
  assert.equal(await lockedInspector.isVisible(), true);
  await branchMenu.click();
  await lockedInspector.getByRole('button', { name: 'Quản lý vai trò', exact: true }).click();
  await page.locator('dialog[open]').last().getByText('Vai trò đang gán (1)', { exact: true }).waitFor();
  assert.ok(requests.some(({ pathname, search }) =>
    pathname === '/api/xac-thuc/phan-quyen' && new URLSearchParams(search).get('accountId') === locked.accountId));
  assert.equal(requests.filter(({ method, pathname }) => method !== 'GET'
    && !(method === 'POST' && pathname === '/api/xac-thuc/lam-moi-token')).length, 0);
  assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth));
  console.log(`PASS B1 Auth-only ${viewport.width}×${viewport.height} (Chrome + HTTP STUB)`);
  await context.close();
}

try {
  await verifyAuthDirectory({ width: 1920, height: 1080 });
  await verifyAuthDirectory({ width: 960, height: 540 });
} finally {
  await browser.close();
}
