// Chrome + the local CTSV launcher. Only --create-synthetic provisions one independent
// system account. No bulk creation, profile links, grants, screenshots or browser storage exports.
import assert from 'node:assert/strict';
import { randomBytes, randomUUID } from 'node:crypto';
import { chromium } from 'playwright-core';

const origin = 'https://127.0.0.1:5173';
const createSynthetic = process.argv[2] === '--create-synthetic';
const adminPassword = process.env.CTSV_DEV_PASSWORD;
delete process.env.CTSV_DEV_PASSWORD;
if (!adminPassword) {
  throw new Error('The DEV launcher admin password is required in memory.');
}
const users = '/api/ctsv/nen-tang/quan-tri/nguoi-dung';
const accounts = users + '/tai-khoan';
const secret = () => randomBytes(8).toString('base64url');
const exact = { exact: true };
const button = (scope, name) => scope.getByRole('button', { name, exact: typeof name === 'string' });
const visible = (locator) => locator.waitFor({ state: 'visible' });
async function loginAction(scope, name) {
  const action = button(scope, name);
  if (!await action.isVisible()) await scope.getByLabel('Thao tác đăng nhập', exact).click();
  await visible(action);
  return action;
}
const browser = await chromium.launch({ channel: 'chrome', headless: true });
let stage = 'launcher login';
const failures = [];
async function openPage() {
  const page = await browser.newPage({ viewport: { width: 1920, height: 1080 } });
  page.setDefaultTimeout(25000);
  page.on('pageerror', () => failures.push('pageerror'));
  page.on('request', (request) => {
    if (new URL(request.url()).pathname === users + '/hang-loat') {
      failures.push('unexpected batch');
    }
  });
  if (!createSynthetic) await page.route((url) => url.pathname.startsWith('/api/'), async (route) => {
    const request = route.request();
    const path = new URL(request.url()).pathname;
    const session = request.method() === 'POST' && /^\/api\/xac-thuc\/(dang-nhap|dang-xuat|lam-moi-token)$/.test(path);
    if (!['GET', 'HEAD', 'OPTIONS'].includes(request.method()) && !session) {
      failures.push('unexpected business write');
      await route.abort();
      return;
    }
    await route.continue();
  });
  await page.goto(origin);
  return page;
}
function response(page, path, method = 'GET') {
  return page.waitForResponse((r) => new URL(r.url()).pathname === path && r.request().method() === method);
}
async function checkHttp(pending, code) {
  const res = await pending;
  if (res.status() !== code) {
    throw new Error('HTTP ' + res.status());
  }
  return res;
}
async function login(page, username, password) {
  await page.getByLabel('Tên đăng nhập', exact).fill(username);
  await page.getByLabel('Mật khẩu', exact).fill(password);
  const auth = response(page, '/api/xac-thuc/dang-nhap', 'POST');
  const boot = response(page, '/api/ctsv/nen-tang/toi/quyen-han');
  await button(page, 'Đăng nhập').click();
  const [authResult, snapshot] = await Promise.all([auth, boot]);
  await checkHttp(authResult, 200);
  await visible(page.getByRole('heading', { name: 'Tổng quan', exact: true }));
  return (await checkHttp(snapshot, 200)).json();
}
async function checkEmptyProvision(page, data, emptyTitle) {
  assert.equal(data.counts.NO_ACCOUNT, 0);
  assert.equal(data.items.length, 0);
  assert.equal(data.page.number, 0);
  assert.equal(data.page.hasNext, false);
  await visible(page.getByRole('heading', { name: emptyTitle, exact: true }));
  assert.equal(await page.getByRole('table', { name: 'Hồ sơ chưa có tài khoản', exact: true }).count(), 0);
  const preview = button(page, 'Xem trước tạo tài khoản');
  await visible(preview);
  assert.equal(await preview.isDisabled(), true);
  assert.equal(await button(page, /^Tạo tài khoản/).count(), 0);
  assert.equal(await page.getByRole('checkbox', { name: /^Chọn/ }).count(), 0);
  assert.equal(await page.locator('aside[aria-label="Chi tiết tài khoản"]').count(), 0);
  assert.equal(await page.locator('dialog[open]').count(), 0);
}
async function checkDirectory(page) {
  stage = 'live role matrix';
  await page.goto(origin + '/quan-tri/phan-quyen?tab=templates');
  const panel = page.getByRole('tabpanel', { name: /Ma trận quyền/ });
  await visible(panel.getByRole('columnheader', { name: /Quản trị hệ thống/ }));
  for (const permission of ['roles', 'users', 'sync']) {
    const box = panel.getByRole('checkbox', { name: new RegExp('ctsv[.]' + permission + '[.]manage.*admin_ctsv') });
    assert.ok(await box.isChecked());
    if (permission === 'roles') {
      assert.ok(await box.isDisabled());
    }
  }
  console.log('PASS real admin matrix and mandatory permission');
  stage = 'account directory and lazy detail';
  const inspector = page.locator('aside[aria-label="Chi tiết tài khoản"]');
  const reads = [];
  const directoryReads = [];
  page.on('request', (r) => {
    if (new URL(r.url()).pathname === users && r.method() === 'GET') directoryReads.push('GET');
    if (new URL(r.url()).pathname.startsWith(accounts + '/')) {
      reads.push(r.method());
    }
  });
  const initial = response(page, users);
  await page.goto(origin + '/quan-tri/nguoi-dung?tab=student&page=0&size=20');
  const list = await checkHttp(initial, 200);
  stage = 'legacy profile URL opens account directory';
  assert.equal(new URL(list.url()).searchParams.get('tab'), 'accounts');
  const directory = await list.json();
  assert.ok(directory.items.length > 0);
  assert.equal(new Set(directory.items.map((item) => item.accountId)).size, directory.items.length);
  const table = page.getByRole('table', { name: 'Danh sách tài khoản' });
  await visible(table);
  stage = 'directory exposes exactly two tabs';
  const tabs = page.getByRole('tablist', { name: 'Quản lý người dùng', exact: true });
  assert.deepEqual(await tabs.getByRole('tab').allTextContents(), ['Tài khoản', 'Cấp từ hồ sơ']);
  stage = 'directory has no eager inspector reads';
  assert.equal(await inspector.count(), 0);
  assert.deepEqual(reads, []);
  const width = (await table.boundingBox()).width;
  stage = 'root account targeted lookup';
  const rootSearch = response(page, users);
  await page.getByLabel('Tìm người dùng', exact).fill('dev.admin');
  const rootDirectory = await (await checkHttp(rootSearch, 200)).json();
  const own = rootDirectory.items.find((a) => a.username === 'dev.admin');
  stage = 'root account capabilities protected';
  assert.ok(own && own.rootAdmin && own.allowedActions.length === 0);
  const read = response(page, accounts + '/' + own.accountId);
  await table.getByRole('button', { name: 'dev.admin', exact: true }).click();
  await checkHttp(read, 200);
  await visible(inspector.getByText('Quản trị Auth gốc', exact));
  await loginAction(inspector, 'Quản lý vai trò');
  stage = 'inspector split workspace width';
  assert.ok((await table.boundingBox()).width < width);
  assert.deepEqual(reads, ['GET']);
  stage = 'inspector close restores workspace width';
  await button(inspector, 'Đóng ngăn chi tiết').click();
  await inspector.waitFor({ state: 'detached' });
  assert.equal((await table.boundingBox()).width, width);
  console.log('PASS real two-tab directory, on-demand inspector and Auth controls');
  stage = 'live student directory';
  const students = response(page, users);
  await page.getByRole('tab', { name: 'Cấp từ hồ sơ' }).click();
  const studentResponse = await checkHttp(students, 200);
  const studentQuery = new URL(studentResponse.url()).searchParams;
  assert.equal(studentQuery.get('tab'), 'student');
  assert.equal(studentQuery.get('status'), 'NO_ACCOUNT');
  const studentData = await studentResponse.json();
  assert.ok(Number.isSafeInteger(studentData.counts.NO_ACCOUNT) && studentData.counts.NO_ACCOUNT >= 0);
  if (studentData.counts.NO_ACCOUNT === 0) {
    await checkEmptyProvision(page, studentData, 'Chưa có người dùng trên trang này');
    assert.deepEqual(reads, ['GET'], 'An empty profile directory must not read account details');
    console.log('PASS real student empty state (NO_ACCOUNT=0); positive profile path NOT VERIFIED');
  } else {
    assert.ok(studentData.items.length > 0);
    assert.ok(studentData.items.every((a) => a.status === 'NO_ACCOUNT'));
    await visible(page.getByRole('table', { name: 'Hồ sơ chưa có tài khoản' }));
    console.log('PASS real student profiles, all NO_ACCOUNT');
  }
  stage = 'live staff eligibility';
  const staff = response(page, users);
  await button(page, 'Cán bộ').click();
  await checkHttp(staff, 200);
  await button(page, 'Bộ lọc khác').click();
  const unknown = response(page, users);
  await page.getByLabel('Tình trạng công tác', exact).selectOption('UNKNOWN');
  const unknownResponse = await checkHttp(unknown, 200);
  const unknownQuery = new URL(unknownResponse.url()).searchParams;
  assert.equal(unknownQuery.get('tab'), 'staff');
  assert.equal(unknownQuery.get('status'), 'NO_ACCOUNT');
  assert.equal(unknownQuery.get('employmentStatus'), 'UNKNOWN');
  const data = await unknownResponse.json();
  assert.ok(Number.isSafeInteger(data.counts.NO_ACCOUNT) && data.counts.NO_ACCOUNT >= 0);
  if (data.counts.NO_ACCOUNT === 0) {
    await checkEmptyProvision(page, data, 'Không có người dùng phù hợp');
    assert.deepEqual(reads, ['GET'], 'An empty UNKNOWN staff filter must not read account details');
    console.log('PASS real UNKNOWN staff empty state (NO_ACCOUNT=0); positive exclusion path NOT VERIFIED');
  } else {
    assert.ok(data.items.length > 0 && data.items.every((r) => r.employmentStatus === 'UNKNOWN' && !r.eligibleForBatch));
    assert.ok(data.items.every((r) => r.status === 'NO_ACCOUNT'));
    await visible(page.getByRole('table', { name: 'Hồ sơ chưa có tài khoản' }));
    await visible(page.getByText('Chưa rõ tình trạng', exact).first());
    const total = Object.values(data.counts).reduce((a, b) => a + b, 0);
    console.log('PASS real directory, unknown staff excluded, count=' + total);
  }
  assert.equal(await page.locator('tbody input[type=checkbox]').count(), 0);
  await page.keyboard.press('Escape');
  stage = 'live system directory';
  const cachedReadCount = directoryReads.length;
  await page.getByRole('tab', { name: 'Tài khoản', exact: true }).click();
  await visible(page.getByRole('table', { name: 'Danh sách tài khoản' }).getByText('Quản trị Auth gốc', exact).first());
  await page.waitForTimeout(500);
  assert.equal(directoryReads.length, cachedReadCount);
  assert.ok(rootDirectory.items.some((r) => r.rootAdmin && !r.allowedActions.length));
  console.log('PASS cached account return, zero GET and root account protected');
  stage = 'legacy catalog route';
  await page.goto(origin + '/quan-tri/nguoi-dung?tab=login-roles&catalogView=functions');
  await page.waitForURL((url) => url.pathname === '/quan-tri/danh-muc-quyen' && url.searchParams.get('catalogView') === 'functions');
  await visible(page.getByRole('heading', { name: 'Danh mục quyền Auth', exact: true }));
  await visible(page.getByRole('tab', { name: /Chức năng Auth/, selected: true }));
  assert.equal(await page.getByRole('tablist', { name: 'Quản lý người dùng', exact: true }).count(), 0);
  console.log('PASS legacy catalog redirect preserves function view');
  stage = 'standalone Auth catalog';
  await page.goto(origin + '/quan-tri/danh-muc-quyen');
  await visible(page.getByRole('table', { name: 'Danh sách vai trò đăng nhập', exact: true }));
  console.log('PASS standalone Auth catalog');
  await page.goto(origin + '/quan-tri/nguoi-dung');
  await visible(table);
}
async function exerciseAccount(admin) {
  const username = 'authz09.smoke.' + randomUUID().slice(0, 12);
  const temporary = secret(),
    reset = secret(),
    changed = secret();
  const dialog = admin.locator('dialog[open]').last();
  const reason = 'Kiểm thử AUTHZ-09 trên tài khoản hệ thống giả lập';
  stage = 'system account creation';
  await button(admin, /Tạo tài khoản/)
    .first()
    .click();
  await dialog.getByLabel('Tên đăng nhập', exact).fill(username);
  await dialog.getByLabel('Họ và tên', exact).fill('Kiểm thử quản lý người dùng');
  await dialog.getByLabel('Mật khẩu ban đầu', exact).fill(temporary);
  await dialog.getByLabel(/Lý do/).fill(reason);
  const create = response(admin, accounts, 'POST');
  await button(dialog, 'Tạo tài khoản').click();
  const created = await checkHttp(create, 201);
  const body = await created.json();
  assert.ok(body.username === username && !body.rootAdmin && !body.profiles?.length && body.status === 'ACTIVE');
  const path = accounts + '/' + body.accountId;
  const row = admin.getByRole('row').filter({ has: admin.getByText(username, exact) });
  const panel = admin.locator('aside[aria-label="Chi tiết tài khoản"]');
  async function detail() {
    if (await panel.isVisible()) {
      await button(panel, 'Đóng ngăn chi tiết').click();
    }
    const read = response(admin, path);
    await row.getByRole('link', { name: 'Chi tiết', exact: true }).click();
    const info = await (await checkHttp(read, 200)).json();
    assert.ok(info.username === username && info.accountId === body.accountId && !info.rootAdmin);
    await visible(panel.getByText(username, exact));
  }
  async function change(label, endpoint, status, password) {
    await detail();
    await (await loginAction(panel, label)).click();
    if (password) {
      await dialog.getByLabel('Mật khẩu mới', exact).fill(password);
    }
    await dialog.getByLabel(/Lý do/).fill(reason);
    const write = response(admin, path + '/' + endpoint, 'PUT');
    await button(dialog, label).click();
    await checkHttp(write, status);
    await dialog.waitFor({ state: 'hidden' });
    await visible(row);
  }
  try {
    await visible(row.getByText('Đang hoạt động', exact));
    console.log('PASS synthetic system account, null email, no profiles');
    stage = 'administrator reset';
    await change('Đặt lại mật khẩu', 'mat-khau', 204, reset);
    stage = 'unprivileged session';
    const regular = await openPage();
    const snapshot = await login(regular, username, reset);
    assert.deepEqual(snapshot.platformPermissions, []);
    await regular.goto(origin + '/quan-tri/nguoi-dung');
    await visible(regular.getByRole('heading', { name: 'Không có quyền truy cập' }));
    assert.equal(await regular.getByRole('link', { name: 'Quản lý người dùng' }).count(), 0);
    console.log('PASS reset, login, no grant, direct route denied');
    stage = 'voluntary password change';
    await button(regular, 'Đổi mật khẩu').click();
    const form = regular.locator('dialog[open]').last();
    await form.getByLabel('Mật khẩu hiện tại', exact).fill(reset);
    await form.getByLabel('Mật khẩu mới', exact).fill(changed);
    await form.getByLabel('Xác nhận mật khẩu mới', exact).fill(changed);
    const self = response(regular, '/api/xac-thuc/toi/mat-khau', 'PUT');
    await button(form, 'Đổi mật khẩu').click();
    await checkHttp(self, 204);
    await visible(regular.getByLabel('Tên đăng nhập', exact));
    await login(regular, username, changed);
    console.log('PASS voluntary change, sign-out and new login');
  } finally {
    if (await dialog.isVisible()) {
      await admin.keyboard.press('Escape');
    }
    await change('Khóa đăng nhập', 'trang-thai', 200);
    await visible(row.getByText('Đã khóa', exact));
    console.log('PASS smoke account locked and read back');
  }
}
try {
  const admin = await openPage();
  const snapshot = await login(admin, 'dev.admin', adminPassword);
  assert.ok(snapshot.platformPermissions.includes('ctsv.users.manage'));
  await checkDirectory(admin);
  if (createSynthetic) {
    await exerciseAccount(admin);
  }
  assert.deepEqual(failures, []);
  console.log('PASS Chrome HTTPS / real CTSV launcher, no bulk creation');
} catch (err) {
  // Avoid Playwright error dumps, which may include form values and directory rows.
  console.error('FAIL ' + stage + ' ' + (/^HTTP \d+$/.test(err.message) ? err.message : err.name));
  process.exitCode = 1;
} finally {
  await browser.close();
}
