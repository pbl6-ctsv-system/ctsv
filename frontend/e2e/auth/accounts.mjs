import assert from "node:assert/strict";
import { createAdminFixtures, registerAdminStubRoutes } from "../authz-admin-stub.mjs";
import { mkdir } from "node:fs/promises";
import { AxeBuilder } from "@axe-core/playwright";
import { createAdminCaseRunner, waitVisible, showB1Tools } from '../admin-browser.mjs';

export async function checkAuthDirectory({ browser, origin: suiteOrigin }) {
  const origin = suiteOrigin;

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
    assert.deepEqual(await table.getByRole('columnheader').allTextContents(), ['Tên đăng nhập', 'Trạng thái', 'Vai trò', 'Thao tác']);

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
    assert.ok(new URL(page.url()).searchParams.get('accountId'));
    assert.doesNotMatch(await inspector.innerText(), /[a-f\d]{8}-(?:[a-f\d]{4}-){3}[a-f\d]{12}/iu);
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

  await verifyAuthDirectory({ width: 1920, height: 1080 });
  await verifyAuthDirectory({ width: 960, height: 540 });
  await verifyAuthDirectory({ width: 390, height: 844 });
}

export async function checkAuthFilters({ browser, origin: suiteOrigin }) {
  const origin = new URL(suiteOrigin);

  assert.ok(['127.0.0.1', 'localhost'].includes(origin.hostname));

  const endpoint = '/api/xac-thuc/tai-khoan';

  const exact = { exact: true };

  const page = await browser.newPage({ viewport: { width: 1920, height: 1080 }, serviceWorkers: 'block' });
  page.setDefaultTimeout(6000);
  const requests = [];
  const reads = () => requests.filter((r) => r.pathname === endpoint && r.method === 'GET');
  const params = () => new URL(page.url()).searchParams;
  const reply = () => page.waitForResponse((res) => new URL(res.url()).pathname === endpoint);
  const table = page.getByRole('table', { name: 'Danh sách tài khoản đăng nhập' });
  const locked = { accountId: '00000000-0000-4000-8000-000000000220', username: 'test.locked', authActive: false };
  let unavailable = false;
  await registerAdminStubRoutes({
    page, fixtures: createAdminFixtures(), isAdmin: true, authAdmin: true, recordedRequests: requests, loginFixtures: [locked],
    hooks: {
      onRequest({ pathname, method }) {
        if (method === 'GET' && pathname === endpoint && unavailable) {
          return { status: 503, json: { errorCode: 'DEPENDENCY_UNAVAILABLE' } };
        }
      }
    },
  });
  await page.goto(new URL('/quan-tri/tai-khoan', origin).href);
  await table.waitFor();
  assert.equal(reads().length, 1, 'Một lần đọc danh sách kể cả trong StrictMode');
  const status = page.getByRole('combobox', { name: 'Trạng thái đăng nhập', ...exact });
  const length = await page.evaluate(() => history.length);
  await Promise.all([reply(), status.selectOption('false')]);
  await table.getByRole('button', { name: locked.username, ...exact }).waitFor();
  assert.equal(params().get('active'), 'false');
  assert.equal(await table.locator('tbody tr').count(), 1);
  assert.equal(await page.evaluate(() => history.length), length);
  console.log('PASS Lọc tài khoản bị khóa tại máy chủ và đồng bộ URL (HTTP STUB).');

  const search = page.getByRole('searchbox', { name: 'Tìm tài khoản đăng nhập' });
  const before = reads().length;
  let release;
  const hold = new Promise((resolve) => { release = resolve; });
  await page.route((url) => url.pathname === endpoint && url.searchParams.has('q'), async (route) => {
    await hold;
    await route.fallback();
  });
  const issued = page.waitForRequest((req) => new URL(req.url()).pathname === endpoint);
  await search.fill('te');
  await search.fill('test');
  const request = await issued;
  assert.equal(new URL(request.url()).searchParams.get('q'), 'test');
  assert.ok(await table.isVisible());
  assert.ok(await table.getByRole('button', { name: locked.username, ...exact }).isDisabled());
  const fetched = reply();
  release();
  await fetched;
  await table.locator('button:enabled').first().waitFor();
  assert.equal(reads().length, before + 1);
  assert.equal(params().get('q'), 'test');
  const pageSize = page.getByRole('combobox', { name: 'Số dòng mỗi trang' });
  await Promise.all([reply(), pageSize.selectOption('50')]);
  await table.locator('button:enabled').first().waitFor();
  assert.equal(params().get('size'), '50');
  assert.equal(await page.evaluate(() => history.length), length);
  console.log('PASS Tìm một lần, giữ hàng cũ và thay trang bằng replaceState (HTTP STUB).');

  const opened = reads().length;
  const row = table.getByRole('button', { name: locked.username, ...exact });
  await row.click();
  const inspector = page.locator('aside[aria-label="Chi tiết tài khoản test.locked"]');
  await inspector.getByText('Đăng nhập đã khóa', exact).waitFor();
  assert.equal(params().get('accountId'), locked.accountId);
  await page.goBack();
  await inspector.waitFor({ state: 'hidden' });
  assert.equal(params().has('accountId'), false);
  await page.getByRole('tab', { name: 'Vai trò đăng nhập', ...exact }).click();
  await page.getByRole('heading', { name: 'Danh mục quyền Auth', ...exact }).waitFor();
  await page.getByRole('tab', { name: 'Tài khoản', ...exact }).click();
  await table.waitFor();
  assert.equal(await search.inputValue(), 'test');
  assert.equal(await status.inputValue(), 'false');
  assert.equal(await pageSize.inputValue(), '50');
  assert.equal(reads().length, opened);
  console.log('PASS Back và trở lại tab cũ giữ đúng điều kiện, không tải lại (HTTP STUB).');

  unavailable = true;
  await page.getByRole('button', { name: 'Xóa bộ lọc', ...exact }).click();
  const retry = page.getByRole('button', { name: 'Thử lại', ...exact });
  await retry.waitFor();
  assert.ok(await table.isVisible());
  assert.ok(await row.isDisabled());
  unavailable = false;
  await Promise.all([reply(), retry.click()]);
  await table.locator('button:enabled').first().waitFor();
  assert.equal(params().has('active'), false);
  assert.equal(await search.inputValue(), '');
  assert.ok(await table.locator('tbody tr').count() > 1);
  console.log('PASS 503 giữ danh sách, khóa dữ liệu cũ và cho phép đọc lại (HTTP STUB).');
}

export async function checkAuthForms({ browser, origin: suiteOrigin }) {
  const origin = new URL(suiteOrigin);

  assert.ok(['127.0.0.1', 'localhost'].includes(origin.hostname));

  const accounts = '/api/xac-thuc/tai-khoan';

  const source = '/api/ctsv/nen-tang/ho-so-nguon';

  const exact = { exact: true };

  const button = (root, name) => root.getByRole('button', { name, ...exact });

  const focused = (locator) => locator.evaluate((element) => element === document.activeElement);

  const nextPaint = (page) => page.evaluate(() => new Promise((done) => requestAnimationFrame(() => requestAnimationFrame(done))));

  if (process.env.CTSV_AUTH_FORMS_SHOTS) await mkdir(process.env.CTSV_AUTH_FORMS_SHOTS, { recursive: true });

  async function fixture(viewport, onRequest = () => undefined) {
    const context = await browser.newContext({ viewport, serviceWorkers: 'block' });
    const page = await context.newPage();
    page.setDefaultTimeout(7000);
    const requests = [];
    const errors = [];
    page.on('pageerror', (error) => errors.push(error.name));
    await registerAdminStubRoutes({
      page, fixtures: createAdminFixtures(), isAdmin: true, authAdmin: true, recordedRequests: requests, hooks: { onRequest },
    });
    await page.goto(new URL('/quan-tri/tai-khoan', origin).href);
    const table = page.getByRole('table', { name: 'Danh sách tài khoản đăng nhập' });
    await table.waitFor();
    const row = table.getByRole('row').filter({ hasText: 'pending.p1.01' });
    const modal = page.locator('dialog[open]').last();
    return { context, page, modal, row, requests, errors };
  }

  async function confirmClose(page, accept = false) {
    const asked = page.waitForEvent('dialog');
    const escape = page.keyboard.press('Escape');
    const dialog = await asked;
    assert.match(dialog.message(), /chưa lưu/);
    if (accept) await dialog.accept();
    else await dialog.dismiss();
    await escape;
  }

  async function checkViewport(page, modal, width) {
    if (process.env.CTSV_AUTH_FORMS_SHOTS) {
      const name = await modal.getByRole('heading', { level: 2 }).innerText();
      const stem = name.includes('Tạo tài khoản') ? 'create' : name.includes('Vai trò') ? 'roles' : 'status';
      await modal.screenshot({ path: process.env.CTSV_AUTH_FORMS_SHOTS + '/' + stem + '-' + width + '.png' });
    }
    const dimensions = await modal.evaluate((dialog) => ({
      overflow: Math.max(document.documentElement.scrollWidth - document.documentElement.clientWidth,
        ...[dialog, ...dialog.querySelectorAll('form, fieldset, div')].filter((node) =>
          node.clientWidth > 0 && getComputedStyle(node).overflowX === 'auto').map((node) => node.scrollWidth - node.clientWidth)),
      small: Array.from(dialog.querySelectorAll('input:not([type="checkbox"]), select, textarea, button, summary, label:has(input[type="checkbox"])'))
        .filter((node) => node.getClientRects().length && (node.offsetHeight < 44 || node.offsetWidth < 44
          || (node.matches('input, select, textarea') && parseFloat(getComputedStyle(node).fontSize) < 16)))
        .map((node) => node.tagName + ' ' + node.offsetWidth + '×' + node.offsetHeight),
    }));
    assert.equal(dimensions.overflow, 0);
    if (width === 390) assert.deepEqual(dimensions.small, []);
    const scan = await new AxeBuilder({ page }).include('dialog[open]')
      .withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa', 'wcag22aa']).analyze();
    assert.deepEqual(scan.violations.filter((item) => ['serious', 'critical'].includes(item.impact))
      .map((item) => [item.id, item.nodes.map((node) => node.target)]), []);
  }

  async function createAndPick(viewport) {
    const { page, context, modal, requests, errors } = await fixture(viewport);
    const opener = button(page, 'Tạo tài khoản');
    try {
      await opener.click();
      const submit = button(modal, 'Tạo tài khoản');
      assert.ok(await submit.isEnabled());
      await submit.click();
      const username = modal.getByLabel('Tên đăng nhập', exact);
      await modal.getByText(/Tên đăng nhập cần/).waitFor();
      assert.equal(await focused(username), true, 'Đưa tiêu điểm tới lỗi đầu tiên');
      assert.equal(requests.filter((r) => r.method === 'POST' && r.pathname === accounts).length, 0);
      await username.fill('auth.form.draft');
      await confirmClose(page);
      assert.equal(await username.inputValue(), 'auth.form.draft');
      await button(modal, 'Thêm liên kết hồ sơ').click();
      const select = modal.getByLabel('Người liên kết 1', exact);
      await select.locator('option').nth(1).waitFor({ state: 'attached' });
      const sourceReads = () => requests.filter((r) => r.method === 'GET' && r.pathname === source);
      assert.equal(sourceReads().length, 1);
      await modal.locator('summary').click();
      const search = modal.getByRole('searchbox');
      const response = page.waitForResponse((r) => new URL(r.url()).pathname === source);
      await search.fill('Ng');
      await search.fill('Ngọc');
      await response;
      await select.locator('option').filter({ hasText: 'Trần Bảo Ngọc' }).waitFor({ state: 'attached' });
      await nextPaint(page);
      assert.equal(sourceReads().length, 2);
      assert.equal(new URLSearchParams(sourceReads().at(-1).search).get('q'), 'Ngọc');
      assert.equal(await select.locator('option').count(), 2);
      await select.selectOption({ index: 1 });
      await modal.getByRole('checkbox').check();
      await checkViewport(page, modal, viewport.width);
      await confirmClose(page, true);
      await modal.waitFor({ state: 'hidden' });
      assert.equal(await focused(opener), true);
      assert.deepEqual(errors, []);
      console.log('PASS tạo tài khoản, tìm hồ sơ, hủy nháp, tiêu điểm và axe ' + viewport.width + ' (HTTP STUB)');
    } finally {
      await context.close();
    }
  }

  async function roleFlow() {
    let readFailed = false;
    let mutated = false;
    const { page, context, modal, row, requests, errors } = await fixture({ width: 390, height: 844 }, ({ pathname, method }) => {
      if (pathname.includes('/vai-tro/') && method === 'PUT') mutated = true;
      if (mutated && pathname === '/api/xac-thuc/phan-quyen' && !readFailed) {
        readFailed = true;
        return { status: 503, json: { code: 'DEPENDENCY_UNAVAILABLE' } };
      }
    });
    try {
      await row.getByRole('button', { name: /Vai trò đăng nhập/ }).click();
      const select = modal.getByLabel('Vai trò hệ thống', exact);
      await select.waitFor();
      const grant = button(modal, 'Cấp vai trò');
      assert.ok(await grant.isEnabled(), 'Cho người dùng bấm để thấy lỗi thiếu lựa chọn');
      await grant.click();
      assert.equal(await focused(select), true);
      assert.equal(await select.getAttribute('aria-invalid'), 'true');
      await select.selectOption('2');
      await grant.click();
      await checkViewport(page, modal, 390);
      const confirm = button(modal, 'Xác nhận cấp vai trò');
      await confirm.click();
      await modal.getByText(/Đã cấp vai trò Quản trị tài khoản/).waitFor();
      await button(modal, 'Thử lại').click();
      await modal.getByText('Vai trò đang gán (2)', exact).waitFor();
      const changes = requests.filter((r) => r.method === 'PUT' && r.pathname.includes('/vai-tro/'));
      assert.equal(changes.length, 1, 'Lỗi đọc lại không được gửi lại lệnh ghi');
      assert.match(changes[0].headers['if-match'], /^"[^"]+"$/);
      assert.deepEqual(errors, []);
      console.log('PASS cấp vai trò, giữ kết quả ghi khi đọc lại lỗi và chỉ thử lại GET (HTTP STUB)');
    } finally {
      await context.close();
    }
  }

  async function lockFlow() {
    let conflict = true;
    const { page, context, modal, row, requests, errors } = await fixture({ width: 960, height: 540 }, ({ pathname, method }) => {
      if (method === 'PUT' && pathname.endsWith('/trang-thai') && conflict) {
        conflict = false;
        return { status: 412, json: { code: 'VERSION_CONFLICT' } };
      }
    });
    try {
      await button(row, 'pending.p1.01').click();
      const inspector = page.locator('aside[aria-label*="Chi tiết tài khoản"]');
      const toggle = inspector.getByRole('button', { name: /Kiểm tra truy cập/ });
      await toggle.waitFor();
      if (await toggle.getAttribute('aria-expanded') === 'false') await toggle.click();
      await button(inspector, 'Thao tác đăng nhập').click();
      await button(inspector, 'Khóa tài khoản').click();
      const reason = modal.getByLabel('Lý do thay đổi trạng thái', exact);
      const note = 'Chờ đối chiếu người dùng';
      await button(modal, 'Xác nhận khóa').click();
      assert.equal(await focused(reason), true);
      await reason.fill(note);
      await checkViewport(page, modal, 960);
      await reason.press('Control+Enter');
      await modal.getByText(/Xung đột phiên bản/).waitFor();
      assert.ok(await button(modal, 'Xác nhận khóa').isDisabled());
      await button(modal, 'Tải lại bản mới nhất').click();
      await modal.locator('button[type=submit]:enabled').waitFor();
      assert.equal(await reason.inputValue(), note, '412 không được làm mất lý do');
      const writes = () => requests.filter((r) => r.method === 'PUT' && r.pathname.endsWith('/trang-thai'));
      assert.equal(writes().length, 1);
      await reason.press('Control+Enter');
      await modal.waitFor({ state: 'hidden' });
      await inspector.getByText(/tạm ngừng hiệu lực do tài khoản bị khóa/).waitFor();
      assert.equal(writes().length, 2);
      assert.deepEqual(errors, []);
      console.log('PASS giữ lý do sau 412, tải phiên bản mới trước khi xác nhận lại (HTTP STUB)');
    } finally {
      await context.close();
    }
  }

  async function noWriteRetry() {
    const { page, context, modal, requests, errors } = await fixture({ width: 1920, height: 1080 }, ({ pathname, method }) => {
      if (method === 'POST' && pathname === accounts) return { status: 401, json: { code: 'TOKEN_EXPIRED' } };
    });
    try {
      await button(page, 'Tạo tài khoản').click();
      await modal.getByLabel('Tên đăng nhập', exact).fill('auth.form.retry');
      await modal.getByLabel('Mật khẩu', exact).fill('synthetic-pass');
      const submit = button(modal, 'Tạo tài khoản');
      const initial = requests.filter((r) => r.pathname.endsWith('/lam-moi-token')).length;
      await submit.evaluate((button) => { button.click(); button.click(); });
      await page.getByLabel('Tên đăng nhập', exact).waitFor();
      assert.equal(requests.filter((r) => r.method === 'POST' && r.pathname === accounts).length, 1);
      assert.equal(requests.filter((r) => r.pathname.endsWith('/lam-moi-token')).length, initial);
      assert.equal(new URL(page.url()).searchParams.has('password'), false);
      assert.deepEqual(errors, []);
      console.log('PASS gửi trùng và 401 chỉ phát một lệnh tạo, không tự làm mới phiên để ghi lại (HTTP STUB)');
    } finally {
      await context.close();
    }
  }

  async function rejectWrongVersion() {
    const { page, context, modal, row, requests, errors } = await fixture({ width: 1920, height: 1080 });
    try {
      await button(row, 'pending.p1.01').click();
      const inspector = page.locator('aside[aria-label*="Chi tiết tài khoản"]');
      const toggle = inspector.getByRole('button', { name: /Kiểm tra truy cập/ });
      await toggle.waitFor();
      if (await toggle.getAttribute('aria-expanded') === 'false') await toggle.click();
      await button(inspector, 'Thao tác đăng nhập').click();
      await button(inspector, 'Đặt lại mật khẩu').click();
      const reason = modal.getByLabel('Lý do đặt lại mật khẩu', exact);
      const note = 'Xác minh người yêu cầu cấp lại';
      const id = requests.find((r) => r.method === 'GET' && r.pathname.startsWith(accounts + '/')).pathname;
      await page.route((url) => url.pathname === id + '/mat-khau', (route) =>
        route.fulfill({ status: 412, json: { code: 'VERSION_CONFLICT' } }));
      await modal.getByLabel('Mật khẩu mới', exact).fill('synthetic-change');
      await reason.fill(note);
      await button(modal, 'Đặt lại mật khẩu').click();
      await modal.getByText(/Xung đột phiên bản/).waitFor();
      await page.route((url) => url.pathname === id, (route) => route.fulfill({
        headers: { ETag: '"bad,value"' },
        json: { accountId: id.split('/').at(-1), username: 'pending.p1.01', active: true },
      }));
      await button(modal, 'Tải lại bản mới nhất').click();
      await modal.getByText(/Không xác minh được phiên bản tài khoản/).waitFor();
      assert.equal(await reason.inputValue(), note);
      assert.ok(await button(modal, 'Đặt lại mật khẩu').isDisabled());
      await confirmClose(page, true);
      assert.deepEqual(errors, []);
      console.log('PASS từ chối phiên bản không hợp lệ sau 412, giữ nguyên lý do (HTTP STUB)');
    } finally {
      await context.close();
    }
  }

  async function ignoreOldCreate() {
    const { page, context, modal, requests, errors } = await fixture({ width: 1920, height: 1080 });
    let release;
    const pending = new Promise((done) => { release = done; });
    let started;
    const received = new Promise((done) => { started = done; });
    try {
      await page.getByRole('tab', { name: 'Vai trò đăng nhập', ...exact }).click();
      await page.getByRole('tab', { name: 'Tài khoản', ...exact }).click();
      await page.route((url) => url.pathname === accounts, async (route) => {
        if (route.request().method() === 'POST') {
          started();
          await pending;
        }
        await route.fallback();
      });
      await button(page, 'Tạo tài khoản').click();
      await modal.getByLabel('Tên đăng nhập', exact).fill('auth.form.old');
      await modal.getByLabel('Mật khẩu', exact).fill('synthetic-pass');
      await button(modal, 'Tạo tài khoản').click();
      await received;
      const prompt = page.waitForEvent('dialog');
      const back = page.goBack();
      const confirm = await prompt;
      assert.match(confirm.message(), /chưa lưu/);
      await confirm.accept();
      await back;
      await modal.waitFor({ state: 'hidden' });
      await page.getByRole('tab', { name: 'Tài khoản', ...exact }).click();
      await button(page, 'Tạo tài khoản').click();
      const username = modal.getByLabel('Tên đăng nhập', exact);
      await username.fill('auth.form.new.draft');
      const response = page.waitForResponse((r) => r.request().method() === 'POST' && new URL(r.url()).pathname === accounts);
      const refreshed = page.waitForResponse((r) => r.request().method() === 'GET' && new URL(r.url()).pathname === accounts);
      release();
      await response;
      await refreshed;
      await nextPaint(page);
      assert.equal(await modal.isVisible(), true, 'Lệnh tạo cũ không được đóng bản nháp mới');
      assert.equal(await username.inputValue(), 'auth.form.new.draft');
      assert.equal(new URL(page.url()).searchParams.has('accountId'), false, 'Lệnh cũ không được mở lại chi tiết');
      assert.equal(requests.filter((r) => r.method === 'POST' && r.pathname === accounts).length, 1);
      await confirmClose(page, true);
      assert.deepEqual(errors, []);
      console.log('PASS Back cảnh báo nháp, phản hồi tạo cũ không đóng nháp mới hay mở lại chi tiết (HTTP STUB)');
    } finally {
      release();
      await context.close();
    }
  }

  async function ignoreOldEmbeddedRole() {
    const { page, context, modal, requests, errors } = await fixture({ width: 1920, height: 1080 });
    const oldId = '00000000-0000-4000-8000-000000000010';
    const nextId = '00000000-0000-4000-8000-000000000011';
    let release;
    const pending = new Promise((done) => { release = done; });
    let started;
    const received = new Promise((done) => { started = done; });
    const inspector = page.locator('aside[aria-label="Chi tiết tài khoản"]');
    async function openRoles(username) {
      await button(page, username).click();
      await inspector.getByLabel('Thao tác đăng nhập', exact).click();
      await button(inspector, 'Quản lý vai trò').click();
      await modal.getByLabel('Vai trò hệ thống', exact).waitFor();
    }
    try {
      await page.goto(new URL('/quan-tri/nguoi-dung?tab=accounts', origin).href);
      await page.route((url) => url.pathname === accounts + '/' + oldId + '/vai-tro/2', async (route) => {
        started();
        await pending;
        await route.fallback();
      });
      await openRoles('account.10');
      await modal.getByLabel('Vai trò hệ thống', exact).selectOption('2');
      await button(modal, 'Cấp vai trò').click();
      await button(modal, 'Xác nhận cấp vai trò').click();
      await received;
      const prompt = page.waitForEvent('dialog');
      const back = page.goBack();
      const confirm = await prompt;
      assert.match(confirm.message(), /chưa lưu/);
      await confirm.accept();
      await back;
      await modal.waitFor({ state: 'hidden' });
      await openRoles('account.11');
      const select = modal.getByLabel('Vai trò hệ thống', exact);
      await select.selectOption('2');
      const response = page.waitForResponse((r) => r.request().method() === 'PUT' && new URL(r.url()).pathname.includes(oldId));
      release();
      await response;
      await nextPaint(page);
      assert.equal(new URL(page.url()).searchParams.get('accountId'), nextId);
      assert.equal(await modal.isVisible(), true);
      assert.equal(await select.inputValue(), '2', 'Lệnh cũ không được xóa lựa chọn của tài khoản mới');
      assert.equal(requests.filter((r) => r.method === 'PUT' && r.pathname.includes('/vai-tro/')).length, 1);
      assert.equal(requests.filter((r) => r.method !== 'GET' && r.pathname.includes(nextId)).length, 0);
      await confirmClose(page, true);
      assert.deepEqual(errors, []);
      console.log('PASS phản hồi cấp vai trò cũ không đổi tài khoản hay nháp mới trong Quản lý người dùng (HTTP STUB)');
    } finally {
      release();
      await context.close();
    }
  }

  const failed = [];

  const cases = [[1920, 1080], [960, 540], [390, 844]].map(([width, height]) => () => createAndPick({ width, height }));
  let ran = 0;
  for (const check of [...cases, roleFlow, lockFlow, noWriteRetry, rejectWrongVersion, ignoreOldCreate, ignoreOldEmbeddedRole]) {
    if (process.env.CTSV_AUTH_FORM_CASE && check.name !== process.env.CTSV_AUTH_FORM_CASE) continue;
    ran += 1;
    try {
      await check();
    } catch (error) {
      failed.push(error);
    }
  }
  assert.ok(ran > 0, 'Phải chạy ít nhất một ca kiểm thử biểu mẫu');
  if (failed.length) throw new AggregateError(failed, 'Kiểm thử biểu mẫu tài khoản đăng nhập thất bại');
}

export async function checkAuthCommands({ browser, origin, t }) {
  const runCase = createAdminCaseRunner(browser, origin, t);
  let forceAuth412Once = true;

  await runCase(
    'AUTHZ07-B11-auth-admin-modals-locked-roles-412-rbac-responsive',
    {
      hooks: {
        onRequest: ({ method, pathname }) => {
          if (forceAuth412Once && method === 'DELETE' && pathname.includes('/vai-tro/1')) {
            forceAuth412Once = false;
            return {
              status: 412,
              json: { code: 'VERSION_CONFLICT', detail: 'Tài khoản vừa thay đổi ở phiên khác.' },
            };
          }
          return null;
        },
      },
    },
    async ({ page, recordedRequests, login }) => {
      await login('/quan-tri/tai-khoan');
      await waitVisible(page.getByRole('heading', { name: 'Quản trị tài khoản', exact: true }));
      const targetRow = page.locator('tbody tr', { hasText: 'pending.p1.01' }).first();
      await waitVisible(targetRow);
      // Verify tableRowInteractive class applies cursor: pointer (catches tableRowClickable typo!)
      const rowCursor = await targetRow.evaluate((el) => getComputedStyle(el).cursor);
      assert.equal(rowCursor, 'pointer', `Expected pointer cursor on interactive row, got ${rowCursor}`);

      await targetRow.click();
      const inspector = page.locator('aside[aria-label*="Chi tiết tài khoản"]');
      await waitVisible(inspector);
      await showB1Tools(inspector, 'đăng nhập');
      await waitVisible(inspector.getByText('Người dùng CTSV'));

      // 1. Lock account -> Inspector displays locked note -> Roles modal STILL shows & revokes DB-assigned role!
      await inspector.getByRole('button', { name: 'Khóa tài khoản', exact: true }).click();
      const lockDialog = page.locator('dialog[open]').last();
      await lockDialog.getByRole('button', { name: 'Xác nhận khóa', exact: true }).click();
      await waitVisible(lockDialog.getByText(/Vui lòng nhập lý do/));
      await lockDialog.getByLabel('Lý do thay đổi trạng thái').fill('Khóa tạm để thu hồi vai trò');
      await lockDialog.getByRole('button', { name: 'Xác nhận khóa', exact: true }).click();
      await waitVisible(inspector.getByText(/tạm ngừng hiệu lực do tài khoản bị khóa/));

      // Open Quản lý vai trò on the LOCKED account -> must call GET /phan-quyen?accountId=...
      await showB1Tools(inspector, 'đăng nhập');
      await inspector.getByRole('button', { name: 'Quản lý vai trò', exact: true }).click();
      const rolesDialog = page.locator('dialog[open]').last();
      await waitVisible(rolesDialog.getByText('Vai trò đang gán (1)'));
      await waitVisible(rolesDialog.getByText('Người dùng CTSV'));
      const rbacWithAccountId = recordedRequests.filter(
        (r) => r.pathname === '/api/xac-thuc/phan-quyen' && r.search.includes('accountId='),
      );
      assert.ok(rbacWithAccountId.length >= 1, 'AccountRolesModal MUST query /phan-quyen?accountId=...');

      // First DELETE hits 412 VERSION_CONFLICT -> reload -> second DELETE succeeds!
      await rolesDialog.getByRole('button', { name: 'Thu hồi', exact: true }).click();
      await rolesDialog.getByRole('button', { name: 'Xác nhận thu hồi', exact: true }).click();
      await waitVisible(rolesDialog.getByText(/Xung đột phiên bản dữ liệu \(412\)/));
      await rolesDialog.getByRole('button', { name: 'Tải lại bản mới nhất', exact: true }).click();
      await waitVisible(rolesDialog.getByText('Người dùng CTSV'));
      await rolesDialog.getByRole('button', { name: 'Thu hồi', exact: true }).click();
      await rolesDialog.getByRole('button', { name: 'Xác nhận thu hồi', exact: true }).click();
      await waitVisible(rolesDialog.getByText(/Đã thu hồi vai trò Người dùng CTSV/));
      await waitVisible(rolesDialog.getByText('Vai trò đang gán (0)'));
      await rolesDialog.getByRole('button', { name: 'Đóng', exact: true }).click();

      // 2. Reset password modal (blank password blocked + valid 204 keeps ETag)
      await showB1Tools(inspector, 'đăng nhập');
      await inspector.getByRole('button', { name: 'Đặt lại mật khẩu', exact: true }).click();
      const resetDialog = page.locator('dialog[open]').last();
      await resetDialog.getByLabel('Mật khẩu mới').fill('   ');
      await resetDialog.getByRole('button', { name: 'Đặt lại mật khẩu', exact: true }).click();
      await waitVisible(
        resetDialog.getByRole('alert').filter({ hasText: 'Nhập từ 1 đến 1.024 ký tự Unicode, gồm ít nhất một ký tự khác khoảng trắng.' }),
      );
      await resetDialog.getByLabel('Mật khẩu mới').fill('short');
      await resetDialog.getByLabel('Lý do đặt lại mật khẩu').fill('Yêu cầu cấp lại mật khẩu kiểm thử');
      await resetDialog.getByRole('button', { name: 'Đặt lại mật khẩu', exact: true }).click();
      await waitVisible(page.getByText(/Đã đặt lại mật khẩu cho pending\.p1\.01/));

      // 3. AccountProfilesModal: existing link #1 (CB-701) + add link #2 (SV-101) -> remove #1 (stable key preserves SV-101!) -> checkbox reset -> save PATCH
      await showB1Tools(inspector, 'hồ sơ liên kết');
      await inspector.getByRole('button', { name: 'Hồ sơ nguồn', exact: true }).click();
      const profDialog = page.locator('dialog[open]').last();
      await profDialog.getByRole('button', { name: 'Thêm liên kết hồ sơ', exact: true }).click();
      const link2Select = profDialog.getByLabel('Người liên kết 2', { exact: true });
      await link2Select.locator('option').nth(1).waitFor({ state: 'attached' });
      await link2Select.selectOption({ index: 1 });
      const verifyCheck = profDialog.getByRole('checkbox', { name: /Tôi đã đối chiếu đúng người/ });
      await verifyCheck.check();
      await profDialog.getByRole('button', { name: 'Bỏ liên kết 1', exact: true }).click();
      assert.equal(await verifyCheck.isChecked(), false, 'Removing/changing profile link MUST reset verification checkbox');
      const remainingText = await profDialog
        .getByLabel('Người liên kết 1', { exact: true })
        .locator('option:checked')
        .textContent();
      assert.match(remainingText ?? '', /Lê Minh Khôi/, 'Stable row key MUST preserve selected option after removing row 1');
      await profDialog.getByRole('button', { name: 'Lưu liên kết hồ sơ', exact: true }).click();
      await waitVisible(profDialog.getByText(/Vui lòng xác nhận đã đối chiếu/));
      await verifyCheck.check();
      await profDialog.getByRole('button', { name: 'Lưu liên kết hồ sơ', exact: true }).click();
      await waitVisible(page.getByText(/Đã cập nhật liên kết hồ sơ nguồn/));

      // 4. Danh mục quyền Auth view: verify mapped roleFunctions (ctsv.access, auth.accounts.manage) are visible
      await page.goto(`${origin}/quan-tri/danh-muc-quyen`);
      await waitVisible(page.getByRole('heading', { name: 'Danh mục quyền Auth', exact: true }));
      await waitVisible(page.locator('tbody').getByText('ctsv.access'));
      await waitVisible(page.locator('tbody').getByText('auth.accounts.manage'));

      // 5. Responsive 960x540 (Overlay Drawer) & 390x844 (Mobile) on /quan-tri/tai-khoan — 0px overflow
      await page.setViewportSize({ width: 960, height: 540 });
      await page.goto(`${origin}/quan-tri/tai-khoan`);
      await waitVisible(page.locator('tbody tr', { hasText: 'pending.p1.01' }).first());
      await page.locator('tbody tr', { hasText: 'pending.p1.01' }).first().click();
      await waitVisible(page.locator('aside[role="dialog"][aria-modal="true"]'));
      const ov960 = await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth);
      assert.equal(ov960, 0, `AuthAdminPage 960x540 overflowed ${ov960}px`);
      await page.keyboard.press('Escape');

      await page.setViewportSize({ width: 390, height: 844 });
      const ov390 = await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth);
      assert.equal(ov390, 0, `AuthAdminPage 390x844 overflowed ${ov390}px`);
    },
  );
}
