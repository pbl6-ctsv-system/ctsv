import assert from "node:assert/strict";
import { mkdir } from "node:fs/promises";
import { AxeBuilder } from "@axe-core/playwright";
import { createAdminFixtures, registerAdminStubRoutes } from "../authz-admin-stub.mjs";

export async function checkAuthCatalog({ browser, origin: suiteOrigin }) {
  const origin = new URL(suiteOrigin);

  assert.ok(['localhost', '127.0.0.1'].includes(origin.hostname));

  const context = await browser.newContext({ viewport: { width: 1920, height: 1080 }, serviceWorkers: 'block' });

  const page = await context.newPage();

  page.setDefaultTimeout(6500);

  const api = '/api/xac-thuc/phan-quyen';

  const path = '/quan-tri/danh-muc-quyen';

  const requests = [];

  const errors = [];

  const reads = () => requests.filter((r) => r.pathname === api && r.method === 'GET');

  const params = () => new URL(page.url()).searchParams;

  const exact = { exact: true };

  const button = (name) => page.getByRole('button', { name, ...exact });

  const tab = (name) => page.getByRole('tab', { name });

  const roleTable = page.getByRole('table', { name: 'Danh sách vai trò đăng nhập' });

  const fnTable = page.getByRole('table', { name: 'Danh sách chức năng Auth' });

  const search = page.getByRole('searchbox', { name: 'Tìm vai trò hoặc mã chức năng' });

  const status = page.getByRole('combobox', { name: 'Trạng thái sử dụng' });

  const frame = () => page.evaluate(() => new Promise((resolve) => requestAnimationFrame(() => requestAnimationFrame(() => resolve()))));

  const screenshots = process.env.CTSV_AUTH_CATALOG_SCREENSHOTS;

  page.on('pageerror', (error) => errors.push(error.name));

  const sample = {
    roles: [
      { id: '2', code: 'AUTH_ADMIN', name: 'Quản trị tài khoản', active: true },
      { id: '1', code: 'CTSV_USER', name: 'Người dùng CTSV', active: true },
      { id: '3', code: 'LEGACY_ARCHIVED', name: 'Vai trò lưu trữ cũ', active: false },
    ],
    functions: [
      { id: '51', code: 'auth.accounts.manage', name: 'Quản trị tài khoản đăng nhập', active: true },
      { id: '52', code: 'ctsv.access', name: 'Truy cập cổng CTSV', active: true },
      ...Array.from({ length: 20 }, (_, index) => ({
        id: String(index + 100), code: 'ctsv.lookup.' + index, name: 'Tra cứu hồ sơ ' + (index + 1), active: true,
      })),
    ],
    roleFunctions: [{ roleId: '2', functionId: '51' }, { roleId: '1', functionId: '52' }],
  };

  let failure = 0;
  let readOnly = false;
  await registerAdminStubRoutes({
    page, fixtures: createAdminFixtures(), isAdmin: true, authAdmin: true, recordedRequests: requests,
    hooks: {
      onRequest({ method, pathname }) {
        if (readOnly && pathname === '/api/xac-thuc/toi') return {
          json: {
            accountId: '00000000-0000-4000-8000-000000000001', username: 'catalog.viewer', displayName: 'Người tra cứu',
            functions: [{ code: 'auth.rbac.read', active: true }],
          }
        };
        if (readOnly && pathname === '/api/ctsv/nen-tang/toi/quyen-han') {
          return { status: 403, json: { errorCode: 'CTSV_ACCESS_DENIED' } };
        }
        if (pathname !== api || method !== 'GET') return;
        if (failure) return { status: failure, json: { code: failure === 403 ? 'PERMISSION_DENIED' : 'SERVICE_UNAVAILABLE' } };
        return { json: sample };
      }
    },
  });
  await page.goto(new URL(path, origin).href);
  await roleTable.waitFor();
  assert.equal(reads().length, 1, 'Chỉ đọc một lần khi mở danh mục');
  assert.equal(await roleTable.getByRole('columnheader').count(), 5);
  await roleTable.getByRole('button', { name: 'Xem tài khoản có vai trò Quản trị tài khoản' }).waitFor();
  assert.equal(await roleTable.getByText('ctsv.access', exact).getAttribute('translate'), 'no');
  const initial = await page.evaluate(() => history.length);
  await search.fill('auth.accounts.manage');
  await page.waitForURL((url) => url.searchParams.get('keyword') === 'auth.accounts.manage');
  assert.equal(await roleTable.locator('tbody tr').count(), 1);
  await roleTable.getByText('Quản trị tài khoản', exact).waitFor();
  assert.equal(await page.evaluate(() => history.length), initial);
  await button('Xóa bộ lọc').click();
  await page.getByLabel('Chức năng gắn kèm', exact).selectOption('51');
  assert.equal(await roleTable.locator('tbody tr').count(), 1);
  await roleTable.getByText('Quản trị tài khoản', exact).waitFor();
  assert.equal(params().get('functionId'), '51');
  await button('Xóa bộ lọc').click();
  await status.selectOption('false');
  await roleTable.getByText('Vai trò lưu trữ cũ', exact).waitFor();
  assert.equal(await roleTable.locator('tbody tr').count(), 1);
  assert.equal(params().get('active'), 'false');
  await button('Bộ lọc khác').click();
  const links = page.getByLabel('Liên kết trong danh mục', exact);
  await links.selectOption('true');
  await page.getByText('Không tìm thấy vai trò phù hợp', exact).waitFor();
  await page.keyboard.press('Escape');
  assert.equal(await button('Bộ lọc khác').evaluate((el) => el === document.activeElement), true);
  assert.equal(await button('Xóa bộ lọc').count(), 1);
  await button('Xóa bộ lọc').click();
  await roleTable.waitFor();
  assert.equal(reads().length, 1);
  console.log('PASS Danh mục chỉ đọc một lần, lọc cả tên và mã liên kết, Esc và xóa mọi điều kiện (HTTP STUB).');

  await search.fill('Người dùng');
  await page.waitForURL((url) => url.searchParams.get('keyword') === 'Người dùng');
  await tab(/Vai trò hệ thống/).focus();
  await page.keyboard.press('ArrowRight');
  await fnTable.waitFor();
  assert.equal(await search.inputValue(), '');
  assert.equal(params().get('catalogView'), 'functions');
  assert.equal(await fnTable.locator('tbody tr').count(), 20);
  await button('Trang sau').click();
  await fnTable.getByText('Tra cứu hồ sơ 20', exact).waitFor();
  assert.equal(params().get('page'), '1');
  await page.getByLabel('Số dòng mỗi trang').selectOption('50');
  assert.equal(await fnTable.locator('tbody tr').count(), 22);
  assert.equal(params().get('size'), '50');
  await page.getByLabel('Số dòng mỗi trang').selectOption('100');
  assert.equal(await fnTable.locator('tbody tr').count(), 22);
  assert.equal(params().get('size'), '100');
  await page.getByLabel('Số dòng mỗi trang').selectOption('50');
  await page.goBack();
  await roleTable.waitFor();
  assert.equal(await search.inputValue(), 'Người dùng');
  await page.goForward();
  await fnTable.waitFor();
  assert.equal(await page.getByLabel('Số dòng mỗi trang').inputValue(), '50');
  await page.getByLabel('Vai trò sử dụng', exact).selectOption('1');
  assert.equal(await fnTable.locator('tbody tr').count(), 1);
  assert.equal(params().get('roleId'), '1');
  await fnTable.getByText('Truy cập cổng CTSV', exact).waitFor();
  await button('Xóa bộ lọc').click();
  await search.fill('CTSV_USER');
  await page.waitForURL((url) => url.searchParams.get('keyword') === 'CTSV_USER');
  assert.equal(await fnTable.locator('tbody tr').count(), 1);
  await fnTable.getByText('Truy cập cổng CTSV', exact).waitFor();
  await tab(/Vai trò hệ thống/).click();
  assert.equal(await search.inputValue(), 'Người dùng');
  await button('Xóa bộ lọc').click();
  assert.equal(reads().length, 1);
  console.log('PASS Đổi thẻ, phân trang và Back/Forward giữ từng truy vấn, không phát sinh GET (HTTP STUB).');

  if (screenshots) await mkdir(screenshots, { recursive: true });
  for (const [width, height] of [[1920, 1080], [960, 540], [390, 844]]) {
    await page.setViewportSize({ width, height });
    await frame();
    await roleTable.waitFor();
    assert.equal(await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth), 0);
    const section = page.locator('section[aria-label="Tra cứu quyền đăng nhập"]');
    assert.equal(await roleTable.evaluate((table) => table.parentElement.scrollWidth - table.parentElement.clientWidth), 0);
    const bounds = await search.evaluate((el) => el.parentElement.getBoundingClientRect().height);
    if (width === 390) {
      assert.ok(bounds >= 44 && bounds <= 48);
      const small = await section.locator('button:visible, input:visible, select:visible').evaluateAll((els) => els.filter((el) => {
        const box = el.getBoundingClientRect();
        return box.width < 44 || box.height < 44 || (el.matches('input,select') && parseFloat(getComputedStyle(el).fontSize) < 16);
      }).map((el) => el.getAttribute('aria-label') || el.textContent));
      assert.deepEqual(small, []);
    } else {
      assert.equal(bounds, 36);
      const top = await search.evaluate((el) => el.parentElement.getBoundingClientRect().top);
      assert.equal((await status.boundingBox()).y, top);
      assert.equal((await button('Bộ lọc khác').boundingBox()).y, top);
    }
    const findings = await new AxeBuilder({ page }).include('section[aria-label="Tra cứu quyền đăng nhập"]')
      .withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa', 'wcag22aa']).analyze();
    assert.deepEqual(findings.violations.filter((issue) => ['critical', 'serious'].includes(issue.impact))
      .map((issue) => [issue.id, issue.nodes.map((node) => node.target)]), []);
    if (screenshots) await page.screenshot({ path: screenshots + '/catalog-' + width + '.png' });
    console.log('PASS ' + width + ' × ' + height + ' không tràn ngang, kích cỡ và axe trong danh mục (HTTP STUB).');
  }

  await search.fill('Người dùng');
  await page.waitForURL((url) => url.searchParams.get('keyword') === 'Người dùng');
  failure = 503;
  await button('Tải lại').click();
  await button('Thử lại').waitFor();
  assert.equal(await search.inputValue(), 'Người dùng');
  assert.equal(await roleTable.locator('tbody tr').count(), 1);
  failure = 0;
  await button('Thử lại').click();
  await button('Thử lại').waitFor({ state: 'hidden' });
  await roleTable.waitFor();
  failure = 403;
  await button('Tải lại').click();
  await page.getByText('Không đủ quyền truy cập', exact).waitFor();
  assert.equal(await roleTable.count(), 0);
  assert.equal(reads().length, 4);
  console.log('PASS Giữ bảng và truy vấn khi 503, xóa dữ liệu ngay khi 403 (HTTP STUB).');

  failure = 0;
  await page.goto(new URL('/quan-tri/nguoi-dung?tab=login-roles&catalogView=functions&keyword=ctsv.access', origin).href);
  await page.waitForURL((url) => url.pathname === path && !url.searchParams.has('tab'));
  await fnTable.waitFor();
  assert.equal(params().get('catalogView'), 'functions');
  assert.equal(params().get('keyword'), 'ctsv.access');
  assert.equal(await page.getByRole('tablist', { name: 'Quản lý người dùng', exact: true }).count(), 0);
  await page.getByRole('heading', { name: 'Danh mục quyền Auth', exact: true }).waitFor();
  assert.equal(await fnTable.locator('tbody tr').count(), 1);
  await button('Xóa bộ lọc').click();
  assert.equal(new URL(page.url()).pathname, path);
  assert.equal(params().has('tab'), false);
  await tab(/Vai trò hệ thống/).click();
  await roleTable.waitFor();
  assert.equal(new URL(page.url()).pathname, path);
  assert.equal(params().has('tab'), false);
  assert.equal(reads().length, 5);
  assert.equal(requests.filter((r) => r.pathname === api && r.method !== 'GET').length, 0);
  const catalogReadsBeforeAccounts = reads().length;
  await roleTable.getByRole('button', { name: 'Xem tài khoản có vai trò Quản trị tài khoản' }).click();
  await page.waitForURL((url) => url.pathname === '/quan-tri/tai-khoan' && url.searchParams.get('roleId') === '2');
  await page.getByRole('heading', { name: 'Quản trị tài khoản', ...exact }).waitFor();
  await page.getByRole('table', { name: 'Danh sách tài khoản đăng nhập' }).waitFor();
  assert.ok(requests.some((r) => r.pathname === '/api/xac-thuc/tai-khoan' && new URLSearchParams(r.search).get('roleId') === '2'));
  await page.goBack();
  await roleTable.waitFor();
  assert.equal(new URL(page.url()).pathname, path);
  assert.equal(params().has('tab'), false);
  assert.equal(reads().length, catalogReadsBeforeAccounts, 'Quay lại danh mục đã mở không đọc lại');
  await page.goto(new URL(path, origin).href);
  const archivedAccounts = page.waitForResponse((response) => {
    const url = new URL(response.url());
    return response.request().method() === 'GET' && url.pathname === '/api/xac-thuc/tai-khoan' && url.searchParams.get('roleId') === '3';
  });
  await roleTable.getByRole('button', { name: 'Xem tài khoản có vai trò Vai trò lưu trữ cũ' }).click();
  await page.waitForURL((url) => url.pathname === '/quan-tri/tai-khoan' && url.searchParams.get('roleId') === '3');
  assert.equal((await archivedAccounts).status(), 200);
  assert.ok(requests.some((r) => r.pathname === '/api/xac-thuc/tai-khoan' && new URLSearchParams(r.search).get('roleId') === '3'));
  assert.deepEqual(errors, []);
  console.log('PASS Đường vào cũ chuyển sang danh mục riêng giữ bộ lọc, xem tài khoản theo vai trò và quay lại không đọc thêm (HTTP STUB).');

  readOnly = true;
  const saved = requests.length;
  await page.goto(new URL(path, origin).href);
  await roleTable.waitFor();
  assert.equal(await roleTable.getByRole('columnheader').count(), 4);
  assert.equal(await roleTable.getByRole('button', { name: /Xem tài khoản/ }).count(), 0);
  assert.equal(requests.slice(saved).filter((r) => r.pathname.startsWith('/api/xac-thuc/tai-khoan')).length, 0);
  assert.deepEqual(errors, []);
  console.log('PASS Tài khoản chỉ có quyền đọc danh mục không thấy lệnh và không gọi API quản lý tài khoản (HTTP STUB).');

  const sessionPage = await context.newPage();
  await sessionPage.route('**/__auth_catalog_session__', (route) => route.fulfill({
    contentType: 'text/html', body: '<!doctype html><html lang="vi"><body><main></main></body></html>',
  }));
  await sessionPage.goto(new URL('/__auth_catalog_session__', origin).href);
  const session = await sessionPage.evaluate(async () => {
    const { AuthRbacCatalogView } = await import('/src/features/auth/pages/AuthRbacCatalogView.tsx');
    const { default: { act, createElement } } = await import('/node_modules/.vite/deps/react.js');
    const { default: { createRoot } } = await import('/node_modules/.vite/deps/react-dom_client.js');
    globalThis.IS_REACT_ACT_ENVIRONMENT = true;
    const main = document.querySelector('main');
    let root = createRoot(main);
    let generation = 1;
    const calls = [];
    const client = {
      sessionGeneration: () => generation,
      request(_path, { signal }) {
        const pending = Promise.withResolvers();
        calls.push({ ...pending, signal });
        return pending.promise;
      },
    };
    const render = () => act(async () => root.render(createElement(AuthRbacCatalogView, {
      client, currentUrl: '/quan-tri/danh-muc-quyen', onNavigate() { },
    })));
    async function reply(name) {
      await act(async () => calls.at(-1).resolve(new Response(JSON.stringify({
        roles: [{ id: '1', code: 'ROLE', name, active: true }], functions: [], roleFunctions: [],
      }))));
      return main.innerText;
    }
    await render();
    const first = await reply('Vai trò phiên một');
    await act(async () => root.unmount());
    root = createRoot(main);
    await render();
    const returning = { text: main.innerText, count: calls.length };
    generation++;
    await render();
    const changed = main.innerText;
    const current = await reply('Vai trò phiên hai');
    const count = calls.length;
    await act(async () => root.unmount());
    return { first, returning, changed, current, count };
  });
  assert.ok(session.first.includes('Vai trò phiên một'));
  assert.ok(session.returning.text.includes('Vai trò phiên một'));
  assert.equal(session.returning.count, 1, 'Mở lại trong cùng phiên dùng danh mục đã tải');
  assert.equal(session.changed.includes('Vai trò phiên một'), false, 'Đổi phiên loại dữ liệu cũ ngay trước phản hồi mới');
  assert.ok(session.current.includes('Vai trò phiên hai'));
  assert.equal(session.current.includes('Vai trò phiên một'), false);
  assert.equal(session.count, 2);
  await sessionPage.close();
  console.log('PASS Danh mục lưu trong RAM theo AuthClient và phiên, loại dữ liệu cũ ngay khi đổi phiên (HTTP STUB).');
}
