import assert from "node:assert/strict";
import { mkdir } from "node:fs/promises";
import { join } from "node:path";
import AxeBuilder from "@axe-core/playwright";
import { createAdminFixtures, registerAdminStubRoutes } from "../authz-admin-stub.mjs";
import { loginToOverview } from '../admin-browser.mjs';

export async function checkUserFilters({ browser, origin: suiteOrigin }) {
  const origin = new URL(suiteOrigin);

  assert.ok(['127.0.0.1', 'localhost'].includes(origin.hostname));

  const route = '/quan-tri/nguoi-dung';

  const users = '/api/ctsv/nen-tang' + route;

  const lookups = users + '/bo-loc';

  const faculty = [{ id: '5', name: 'Công nghệ thông tin' }, { id: '6', name: 'Cơ khí' }];

  const classes = [{ id: '21', code: '22T2', facultyId: '5' }, { id: '22', code: '22C1', facultyId: '6' }];

  const context = await browser.newContext({ viewport: { width: 1920, height: 1080 }, serviceWorkers: 'block' });

  const page = await context.newPage();

  page.setDefaultTimeout(6000);

  const seen = [];

  let forbidCohorts = false;

  const errors = [];

  page.on('pageerror', (error) => errors.push(error.name));

  const exact = { exact: true };

  const byRole = (role, name) => page.getByRole(role, { name, ...exact });

  const button = (name) => byRole('button', name);

  const combo = (name) => byRole('combobox', name);

  const extras = button('Bộ lọc khác');

  const chips = byRole('group', 'Bộ lọc đang áp dụng');

  async function assertProfileToolbar(width) {
    const search = byRole('searchbox', 'Tìm người dùng');
    const [searchBox, extraBox, switchBox] = await Promise.all([
      search.locator('..').boundingBox(), extras.boundingBox(), byRole('group', 'Loại hồ sơ').boundingBox(),
    ]);
    const centers = [searchBox, extraBox, switchBox].map((box) => box.y + box.height / 2);
    assert.ok(Math.max(...centers) - Math.min(...centers) <= 1,
      'Sinh viên / Cán bộ phải cùng hàng với bộ lọc');
    assert.ok(switchBox.x > extraBox.x + extraBox.width, 'Loại hồ sơ nằm bên phải bộ lọc');
    const rightGroup = await search.evaluate((node) =>
      node.parentElement.parentElement.parentElement.lastElementChild.getBoundingClientRect().left);
    assert.ok(extraBox.x + extraBox.width + 8 <= rightGroup,
      'Bộ lọc không được đè lên mô tả hoặc nút chuyển loại hồ sơ');
    const end = await search.evaluate((node) => node.parentElement.parentElement.parentElement.getBoundingClientRect().right);
    assert.ok(Math.abs(switchBox.x + switchBox.width - end) <= 1, 'Loại hồ sơ sát mép phải');
    if (width === 1920) {
      assert.ok(searchBox.width <= 260, 'Tìm kiếm gọn, không kéo giãn hàng');
      assert.ok(switchBox.x - extraBox.x - extraBox.width >= 80, 'Giữ khoảng trống giữa hai nhóm');
    }
  }

  const waitFilter = (name, value) => page.waitForURL((url) => url.searchParams.get(name) === value);

  const waitOptions = (name, id) => combo(name).locator('option[value="' + id + '"]').waitFor({ state: 'attached' });

  const filters = (kind) => seen.filter((p) => p.get('kind') === kind);

  const open = (query) => page.goto(new URL(route + '?tab=provision&profile=student' + query, origin).href);

  const hooks = {
    onRequest({ pathname, url, method }) {
      if (pathname !== users && pathname !== lookups) return null;
      assert.equal(method, 'GET');
      const p = url.searchParams;
      seen.push(p);
      if (pathname === users) {
        return {
          json: {
            items: [], counts: { ACTIVE: 0, LOCKED: 0, INCOMPLETE: 0, NO_ACCOUNT: 0 },
            page: { number: 0, size: 20, hasNext: false }
          }
        };
      }
      const selected = p.get('facultyId');
      const kind = p.get('kind');
      if (kind !== 'classes') assert.equal(selected, null);
      if (kind === 'cohorts' && forbidCohorts) {
        return { status: 403, json: { errorCode: 'PERMISSION_DENIED', authzAction: 'NONE' } };
      }
      const rows = kind === 'units' ? faculty : kind === 'classes'
        ? classes.filter((item) => !selected || item.facultyId === selected) : [];
      const items = rows.filter((item) => (!p.has('id') || p.get('id') === item.id)
        && (!p.has('keyword') || item.code?.includes(p.get('keyword'))));
      return { json: { items, page: { number: 0, size: 20, hasNext: false } } };
    },
  };

  const profile = await registerAdminStubRoutes({
    page, fixtures: createAdminFixtures(), hooks, recordedRequests: [], isAdmin: true, authAdmin: true,
  });
  await page.goto(origin.href);
  await page.getByLabel('Tên đăng nhập', exact).fill(profile.username);
  await page.getByLabel('Mật khẩu', exact).fill('synthetic-pass');
  await button('Đăng nhập').click();
  await byRole('heading', 'Tổng quan').waitFor();
  const restored = page.waitForResponse((res) => {
    const url = new URL(res.url());
    return url.pathname === lookups && url.searchParams.get('kind') === 'classes';
  });
  await open('&facultyId=5&classId=21');
  await restored;
  assert.equal(filters('classes')[0].get('id'), '21');
  assert.equal(filters('classes')[0].get('facultyId'), '5', 'Phải tra lớp đã chọn trong đúng khoa');
  assert.equal(seen.length, 2, 'Chỉ tải danh sách và lớp cần khôi phục khi mở URL');
  assert.deepEqual(errors, []);
  await assertProfileToolbar(1920);
  console.log('PASS 1. Khôi phục lớp theo đúng khoa với tối đa hai lượt đọc (HTTP STUB).');
  await chips.getByRole('button', { name: /Bỏ lọc Lớp.*22T2/ }).waitFor();
  assert.equal(await extras.getAttribute('aria-expanded'), 'false');
  assert.ok(await button('Khoa').isVisible(), 'Sinh viên lọc khoa ngay trên thanh chính');
  assert.ok(await button('Lớp').isVisible(), 'Sinh viên lọc lớp ngay trên thanh chính');
  assert.equal(await combo('Tình trạng học').count(), 0);
  assert.equal(await extras.getAttribute('aria-description'), null);
  assert.equal(await button('Xóa bộ lọc').count(), 1);
  await button('Khoa').click();
  await combo('Khoa').selectOption('6');
  await waitFilter('facultyId', '6');
  assert.equal(new URL(page.url()).searchParams.has('classId'), false, 'Đổi khoa phải bỏ lớp cũ cùng lúc');
  assert.equal(seen.some((p) => p.get('facultyId') === '6' && p.get('classId') === '21'), false);
  await button('Lớp').click();
  await waitOptions('Lớp', '22');
  assert.equal(filters('classes').at(-1).get('facultyId'), '6');
  assert.equal(await combo('Lớp').locator('option[value="21"]').count(), 0);
  const term = byRole('searchbox', 'Tìm lớp');
  const prior = filters('classes').length;
  await term.fill('2');
  await term.fill('22C');
  await waitOptions('Lớp', '22');
  assert.equal(filters('classes').length, prior + 1);
  assert.equal(filters('classes').at(-1).get('keyword'), '22C');
  assert.equal(filters('classes').at(-1).get('facultyId'), '6');
  await combo('Lớp').selectOption('22');
  await waitFilter('classId', '22');
  await chips.getByRole('button', { name: /Bỏ lọc Lớp.*22C1/ }).waitFor();
  await button('Lớp').click();
  await combo('Lớp').focus();
  await page.keyboard.press('Escape');
  assert.equal(await button('Lớp').getAttribute('aria-expanded'), 'false');
  assert.equal(await button('Lớp').evaluate((node) => node === document.activeElement), true);
  await extras.click();
  await combo('Tình trạng học').selectOption('STUDYING');
  await waitFilter('studyStatus', 'STUDYING');
  assert.match(await extras.getAttribute('aria-description'), /^1 /);
  assert.equal(await extras.evaluate((control) => [...control.children].some((node) =>
    getComputedStyle(node, '::before').content === '"1"' || node.innerText === '1')), true);
  await page.keyboard.press('Escape');
  assert.equal(await extras.getAttribute('aria-expanded'), 'false');
  assert.equal(await extras.evaluate((node) => node === document.activeElement), true);
  console.log('PASS 2. Đổi khoa bỏ lớp cũ, tìm lớp một lần, Escape trả focus và giữ lựa chọn (HTTP STUB).');

  assert.deepEqual(await page.getByRole('tab').allTextContents(), ['Tài khoản', 'Cấp từ hồ sơ']);
  assert.equal(await byRole('tab', 'Vai trò đăng nhập').count(), 0);
  const beforeSwitch = filters('classes').length;
  const accountsReady = page.waitForResponse((response) => {
    const url = new URL(response.url());
    return url.pathname === users && url.searchParams.get('tab') === 'accounts';
  });
  await byRole('tab', 'Tài khoản').click();
  await accountsReady;
  const beforeReturn = seen.length;
  await byRole('tab', 'Cấp từ hồ sơ').click();
  await chips.getByRole('button', { name: /Bỏ lọc Lớp.*22C1/ }).waitFor();
  assert.equal(filters('classes').length, beforeSwitch, 'Đổi hai thẻ không đọc lại lớp đã chọn');
  assert.equal(seen.length, beforeReturn, 'Không đọc lại lớp đã chọn hoặc danh sách khi quay về');
  console.log('PASS 3. Hai thẻ Tài khoản và Cấp từ hồ sơ giữ bộ lọc, không đọc lại lớp khi quay về (HTTP STUB).');

  await extras.click();
  await button('Lớp').click();
  assert.equal(await extras.getAttribute('aria-expanded'), 'false', 'Chỉ cho mở một bộ chọn');
  assert.equal(await combo('Tình trạng học').count(), 0);
  await waitOptions('Lớp', '22');
  const shots = process.env.AUTHZ_SCREENSHOT_DIR;
  if (shots) await mkdir(shots, { recursive: true });
  for (const [width, height] of [[1920, 1080], [1366, 768], [960, 540], [390, 844]]) {
    await page.setViewportSize({ width, height });
    await extras.scrollIntoViewIfNeeded();
    const layout = await byRole('searchbox', 'Tìm người dùng').evaluate((node) => {
      const controls = node.parentElement.parentElement;
      const row = [node.parentElement, ...controls.querySelectorAll('button[aria-expanded]')];
      const sizes = [...controls.querySelectorAll('button, select, input')].filter((field) => field.getClientRects().length);
      return {
        overflow: document.documentElement.scrollWidth - document.documentElement.clientWidth,
        heights: row.map((field) => field.getBoundingClientRect().height),
        lines: new Set(row.map((field) => field.getBoundingClientRect().top)).size,
        touch: sizes.filter((field) => {
          const box = field.getBoundingClientRect();
          return box.height < 44 || box.width < 44
            || (field.matches('select, input') && parseFloat(getComputedStyle(field).fontSize) < 16);
        }).map((field) => field.getAttribute('aria-label') ?? field.tagName),
      };
    });
    assert.equal(layout.overflow, 0);
    if (width > 640) {
      await assertProfileToolbar(width);
      assert.equal(layout.lines, 1);
      assert.deepEqual(layout.heights, [36, 36, 36, 36]);
    } else {
      assert.deepEqual(layout.touch, []);
      const faculty = await button('Khoa').boundingBox();
      const classroom = await button('Lớp').boundingBox();
      const more = await extras.boundingBox();
      assert.ok(faculty.x < classroom.x && classroom.x < more.x, 'Khoa, Lớp và lọc phụ theo thứ tự chọn');
      assert.equal(faculty.y, classroom.y);
      assert.equal(classroom.y, more.y);
    }
    const axe = await new AxeBuilder({ page }).include('[role=tabpanel]:not([hidden])')
      .withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa', 'wcag22aa']).analyze();
    assert.deepEqual(axe.violations.filter((v) => ['serious', 'critical'].includes(v.impact))
      .map((v) => ({ id: v.id, targets: v.nodes.map((node) => node.target) })), []);
    if (shots) await page.screenshot({ path: join(shots, 'user-filters-' + width + 'x' + height + '.png'), fullPage: true });
  }
  const beforeClear = filters('classes').length;
  await button('Xóa bộ lọc').click();
  await waitFilter('facultyId', null);
  assert.equal(new URL(page.url()).searchParams.has('classId'), false);
  assert.equal(await chips.count(), 0);
  assert.equal(await combo('Lớp').count(), 0, 'Không giữ bộ chọn lớp của khoa cũ sau khi xóa bộ lọc');
  assert.equal(filters('classes').length, beforeClear, 'Xóa lọc chỉ cần đọc danh sách người dùng');
  assert.deepEqual(errors, []);
  console.log('PASS 4. Ba viewport, 36 px trên máy tính, 44 px trên điện thoại, axe và xóa lọc (HTTP STUB).');

  forbidCohorts = true;
  await extras.click();
  await button('Khóa học').click();
  await page.getByRole('alert').filter({ hasText: 'Không đủ quyền tra cứu khóa học.' }).waitFor();
  assert.equal(await button('Thử tải lại khóa học').count(), 0);
  assert.ok(await combo('Khóa học').isDisabled());
  assert.equal(await page.getByText('PERMISSION_DENIED').count(), 0);
  assert.deepEqual(errors, []);
  console.log('PASS 5. Từ chối tra cứu có thông báo phù hợp, không mời thử lại khi thiếu quyền (HTTP STUB).');

  await page.setViewportSize({ width: 960, height: 540 });
  await button('Cán bộ').click();
  assert.equal(await extras.getAttribute('aria-expanded'), 'false');
  assert.ok(await button('Đơn vị').isVisible());
  await assertProfileToolbar(960);
  assert.equal(await combo('Tình trạng công tác').count(), 0);
  await button('Đơn vị').click();
  await combo('Đơn vị').selectOption('5');
  await waitFilter('unitId', '5');
  await extras.click();
  await combo('Tình trạng công tác').selectOption('EXCLUDED');
  await waitFilter('employmentStatus', 'EXCLUDED');
  assert.equal(new URL(page.url()).searchParams.has('facultyId'), false);
  const staffRow = await byRole('searchbox', 'Tìm người dùng').evaluate((node) => [
    node.parentElement, ...node.parentElement.parentElement.querySelectorAll('button[aria-expanded]'),
  ].map((field) => field.getBoundingClientRect().top));
  assert.equal(staffRow.length, 3);
  assert.equal(new Set(staffRow).size, 1, 'Lọc cán bộ đã chọn đơn vị vẫn gọn trong một hàng ở 960 px');
  assert.deepEqual(errors, []);
  console.log('PASS 6. Lọc cán bộ theo đơn vị và tình trạng công tác trong một hàng ở 960 px (HTTP STUB).');

  await byRole('tab', 'Tài khoản').click();
  const profileType = combo('Loại hồ sơ');
  await profileType.selectOption({ label: 'Tài khoản độc lập' });
  await waitFilter('profileType', 'system');
  await chips.getByRole('button', { name: 'Bỏ lọc Tài khoản độc lập', exact: true }).waitFor();
  const accountStatus = combo('Trạng thái tài khoản');
  await accountStatus.selectOption('LOCKED');
  await waitFilter('status', 'LOCKED');
  await chips.getByRole('button', { name: 'Bỏ lọc Đã khóa', exact: true }).waitFor();
  const accountFilterRow = await accountStatus.evaluate((status) => {
    const controls = status.parentElement;
    return [controls.querySelector('input[type="search"]').parentElement,
    ...controls.querySelectorAll('select')].map((field) => field.getBoundingClientRect().top);
  });
  assert.equal(accountFilterRow.length, 3);
  assert.equal(new Set(accountFilterRow).size, 1, 'Tìm người dùng, loại hồ sơ và trạng thái nằm cùng một hàng');
  assert.equal(await page.getByRole('group', { name: 'Lọc theo trạng thái', exact: true }).count(), 0);
  assert.equal(await extras.count(), 0);
  assert.equal(await button('Đơn vị').count(), 0);
  assert.deepEqual(errors, []);
  console.log('PASS 7. Tài khoản lọc trực tiếp theo loại hồ sơ, tách khỏi thao tác cấp từ hồ sơ (HTTP STUB).');
}

export async function checkUserDirectory({ browser, origin: suiteOrigin }) {
  const origin = new URL(suiteOrigin);

  assert.ok(['localhost', '127.0.0.1'].includes(origin.hostname));

  const users = '/api/ctsv/nen-tang/quan-tri/nguoi-dung';

  const exact = { exact: true };

  const page = await browser.newPage({ viewport: { width: 1920, height: 1080 }, serviceWorkers: 'block' });
  page.setDefaultTimeout(6000);
  const requests = [];
  const reads = () => requests.filter((r) => r.method === 'GET' && r.pathname === users);
  const params = () => new URL(page.url()).searchParams;
  const profile = await registerAdminStubRoutes({
    page, fixtures: createAdminFixtures(), isAdmin: true, recordedRequests: requests, hooks: {},
  });
  await loginToOverview(page, origin, profile);
  await page.goto(new URL('/quan-tri/nguoi-dung', origin).href);
  const table = page.getByRole('table', { name: 'Danh sách tài khoản' });
  const tab = (name) => page.getByRole('tab', { name, ...exact });
  const search = page.getByRole('searchbox', { name: 'Tìm người dùng', ...exact });
  const response = () => page.waitForResponse((r) => new URL(r.url()).pathname === users);
  const nextFrame = () => page.evaluate(() => new Promise((resolve) => requestAnimationFrame(() => requestAnimationFrame(() => resolve()))));
  await table.waitFor();
  assert.equal(reads().length, 1);
  const initialHistory = await page.evaluate(() => history.length);
  let release;
  const hold = new Promise((resolve) => { release = resolve; });
  await page.route((url) => url.pathname === users && url.searchParams.has('keyword'), async (route) => {
    await hold;
    await route.fallback();
  });
  const issued = page.waitForRequest((r) => new URL(r.url()).pathname === users);
  await search.fill('acc');
  await search.fill('account');
  const request = await issued;
  assert.equal(new URL(request.url()).searchParams.get('keyword'), 'account');
  await nextFrame();
  assert.ok(await table.isVisible(), 'Bảng tài khoản phải tồn tại khi đang lọc');
  assert.ok(await table.locator('tbody tr').count() > 0);
  assert.ok(await table.getByRole('button').first().isDisabled(), 'Không thao tác trên dữ liệu cũ');
  const fetched = response();
  release();
  await fetched;
  await table.locator('button:enabled').first().waitFor();
  assert.equal(reads().length, 2);
  assert.equal(await table.getByRole('columnheader').count(), 4);
  assert.equal(await page.evaluate(() => history.length), initialHistory);
  console.log('PASS Bảng tài khoản giữ dữ liệu, khóa thao tác cũ và chỉ đọc một lần sau khi gõ (HTTP STUB).');

  const size = page.getByRole('combobox', { name: 'Số dòng mỗi trang' });
  await Promise.all([response(), size.selectOption('50')]);
  assert.equal(params().get('size'), '50');
  assert.equal(await page.evaluate(() => history.length), initialHistory);
  await Promise.all([response(), tab('Cấp từ hồ sơ').click()]);
  const provision = page.getByRole('table', { name: 'Hồ sơ chưa có tài khoản' });
  await provision.waitFor();
  assert.equal(await provision.getByRole('columnheader').count(), 6);
  const beforeReturn = reads().length;
  await tab('Tài khoản').click();
  await table.waitFor();
  await nextFrame();
  assert.equal(await search.inputValue(), 'account');
  assert.equal(await size.inputValue(), '50');
  assert.equal(reads().length, beforeReturn, 'Không GET lại tab đã mở');
  await page.goBack();
  await provision.waitFor();
  await page.goForward();
  await table.waitFor();
  await nextFrame();
  assert.equal(reads().length, beforeReturn);
  console.log('PASS Giữ bộ lọc, kích thước trang và cache khi đổi tab, Back và Forward (HTTP STUB).');

  const panel = page.locator('aside[aria-label="Chi tiết tài khoản"]');
  await table.getByRole('button', { name: 'account.10', ...exact }).click();
  await panel.waitFor();
  assert.ok(params().get('accountId'));
  await page.goBack();
  await panel.waitFor({ state: 'hidden' });
  assert.equal(await search.inputValue(), 'account');
  assert.equal(reads().length, beforeReturn);
  console.log('PASS Back đóng chi tiết và giữ nguyên danh sách, không đọc lại (HTTP STUB).');
}

export async function checkUserDialogs({ browser, origin: suiteOrigin }) {
  const origin = new URL(suiteOrigin);

  assert.ok(['127.0.0.1', 'localhost'].includes(origin.hostname));

  const context = await browser.newContext({ viewport: { width: 1920, height: 1080 }, serviceWorkers: 'block' });

  const page = await context.newPage();

  page.setDefaultTimeout(10000);

  const pageErrors = [];

  page.on('pageerror', (error) => pageErrors.push(error.name));

  const exact = { exact: true };

  const button = (root, name) => root.getByRole('button', { name, ...exact });

  const fixtures = createAdminFixtures();

  const requests = [];

  const identity = fixtures.identities.find((item) => item.userId === '10');

  const identityPath = '/api/ctsv/nen-tang/quan-tri/phan-quyen/nguoi-dung/10';

  const editWrites = () => requests.filter((r) => r.pathname === identityPath && r.method === 'PATCH');

  const inspector = page.locator('aside[aria-label="Chi tiết tài khoản"]');

  const edit = page.locator('dialog[open]');

  let invalidIdentity;

  let recheckProfile = false;

  let recheckPending = false;

  async function verifyLayout(view, name, width, height) {
    const target = page.locator(view);
    await target.waitFor();
    await target.evaluate(async (node) => {
      await Promise.all(node.getAnimations().map((animation) => animation.finished));
    });
    const dimensions = await target.evaluate((node) => ({
      pageOverflow: document.documentElement.scrollWidth - innerWidth,
      overflow: node.scrollWidth - node.clientWidth,
      buttons: Array.from(node.querySelectorAll('button, input, select, textarea, a, summary'))
        .filter((item) => item.checkVisibility())
        .map((item) => {
          const { width, height } = item.getBoundingClientRect();
          return { tag: item.tagName, width, height, size: Number.parseFloat(getComputedStyle(item).fontSize) };
        }),
    }));
    assert.equal(dimensions.pageOverflow, 0);
    assert.equal(dimensions.overflow, 0);
    if (width === 390) {
      const small = dimensions.buttons.filter((b) => b.height < 44 || b.width < 44
        || (['INPUT', 'TEXTAREA', 'SELECT'].includes(b.tag) && b.size < 16));
      assert.deepEqual(small, [], 'Vùng chạm và cỡ chữ trong ' + name);
    }
    const axe = await new AxeBuilder({ page }).include(view)
      .withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa', 'wcag22aa']).analyze();
    const severe = axe.violations.filter((item) => ['serious', 'critical'].includes(item.impact));
    assert.deepEqual(severe.map((item) => [item.id, item.nodes.map((n) => n.target)]), [], name);
    if (process.env.AUTHZ_SCREENSHOT_DIR) {
      await mkdir(process.env.AUTHZ_SCREENSHOT_DIR, { recursive: true });
      await page.screenshot({ path: join(process.env.AUTHZ_SCREENSHOT_DIR, name + '-' + width + 'x' + height + '.png') });
    }
  }

  const hooks = {
    onRequest({ pathname, method, url }) {
      if (pathname === users && url.searchParams.get('tab') === 'student') {
        return {
          json: {
            items: [{
              tab: 'student', profileId: '2', code: '00002', fullName: 'Phan Thanh Linh',
              status: 'NO_ACCOUNT', allowedActions: ['create'], eligibleForBatch: true, studyStatus: 'STUDYING',
            }],
            page: { number: 0, size: 20, hasNext: false },
            counts: { NO_ACCOUNT: 1, ACTIVE: 0, LOCKED: 0, INCOMPLETE: 0 },
          }
        };
      }
      if (pathname === users + '/hang-loat/xem-truoc') {
        const etag = '"' + 'b'.repeat(43) + '"';
        return {
          json: {
            total: 1, selectionVersion: etag, eligible: [{ profileId: '2', etag }], excluded: [],
            counts: { ELIGIBLE: 1, EXISTING: 0, MISSING_DATA: 0, OUT_OF_SCOPE: 0, CONFLICT: 0 },
          }
        };
      }
      if (pathname === users + '/tai-khoan' && method === 'POST') {
        return { status: 401, json: { errorCode: 'TOKEN_EXPIRED', authzAction: 'RELOGIN' } };
      }
      if (recheckProfile && pathname.endsWith('/ho-so-chua-gan')) {
        return {
          json: {
            items: [{
              profileId: '808', profileType: 'student', code: 'SV808',
              fullName: 'Nguyễn Minh Đăng', sourceSystem: 'SIS', sourceId: '808'
            }],
            page: { number: 0, size: 50, totalElements: 1, totalPages: 1 }
          }
        };
      }
      if (recheckProfile && pathname === identityPath && method === 'PATCH') {
        recheckPending = true;
        identity.etag = fixtures.nextEtag('profile-update');
        return { status: 412, json: { errorCode: 'ETAG_MISMATCH' } };
      }
      if (pathname === identityPath && method === 'GET' && invalidIdentity) {
        return { headers: { ETag: invalidIdentity.etag }, json: invalidIdentity };
      }
      if (pathname === identityPath && method === 'PATCH' && editWrites().length === 1) {
        identity.etag = fixtures.nextEtag('changed-identity');
        identity.email = 'changed@example.invalid';
        return { status: 412, json: { errorCode: 'ETAG_MISMATCH' } };
      }
      return null;
    },
  };

  const users = '/api/ctsv/nen-tang/quan-tri/nguoi-dung';

  const directory = '/quan-tri/nguoi-dung';

  const openCreate = button(page, 'Tạo tài khoản hệ thống');

  const create = page.getByRole('dialog', { name: 'Tạo tài khoản', ...exact });

  const reason = 'Nhập lý do trong phiên thử nghiệm';

  const decisions = [];

  let approved = false;

  page.on('dialog', async (dialog) => {
    if (dialog.type() === 'beforeunload') throw new Error('Trình duyệt bị yêu cầu tải lại giữa ca thử.');
    decisions.push(dialog.message());
    if (approved) await dialog.accept();
    else await dialog.dismiss();
  });

  const writes = () => requests.filter((r) => r.method !== 'GET' && r.pathname.startsWith(users + '/tai-khoan'));

  try {
    const profile = await registerAdminStubRoutes({
      page, fixtures, recordedRequests: requests, isAdmin: true, authAdmin: false, hooks,
    });
    await page.goto(origin.href);
    await page.getByLabel('Tên đăng nhập', exact).fill(profile.username);
    await page.getByLabel('Mật khẩu', exact).fill('synthetic-pass');
    await button(page, 'Đăng nhập').click();
    await page.getByRole('heading', { name: 'Tổng quan', ...exact }).waitFor();
    await page.goto(new URL(directory, origin).href);
    await openCreate.click();
    const submit = button(create, 'Tạo tài khoản');
    const name = create.getByLabel('Tên đăng nhập', exact);
    const note = create.getByLabel(/Lý do/);
    assert.ok(await submit.isEnabled());
    await submit.click();
    await create.locator('input[aria-invalid="true"]:focus').waitFor();
    assert.equal(await name.evaluate((node) => node === document.activeElement), true);
    await name.fill('kiemthu01');
    await note.fill(reason);
    await page.keyboard.press('Escape');
    await page.waitForFunction(() => document.querySelector('dialog[open]') == null ||
      document.activeElement?.tagName === 'TEXTAREA');
    assert.equal(decisions.length, 1, 'Esc phải xác nhận trước khi bỏ nháp tạo tài khoản');
    assert.equal(await name.inputValue(), 'kiemthu01');
    assert.equal(await note.inputValue(), reason);
    approved = true;
    await button(create, 'Hủy').click();
    await create.waitFor({ state: 'hidden' });
    assert.equal(decisions.length, 2);
    assert.ok(await openCreate.evaluate((node) => document.activeElement === node));
    assert.equal(writes().length, 0);
    console.log('PASS tạo tài khoản cho phép kiểm lỗi, giữ nháp khi Esc và trả focus khi xác nhận hủy (STUB).');
    approved = false;
    await button(page, 'account.10').click();
    await inspector.getByRole('heading', { name: 'Danh tính CTSV', ...exact }).waitFor();
    assert.ok(await button(inspector, 'Sửa danh tính').isVisible(), 'Không cần mở menu ẩn trước khi sửa danh tính');
    await button(inspector, 'Sửa danh tính').click();
    const editName = edit.getByLabel('Họ và tên', exact);
    const editEmail = edit.getByLabel(/Địa chỉ email/);
    const editReason = edit.getByLabel(/Lý do cập nhật/);
    await editName.fill('Nguyễn Minh Đăng');
    await editReason.fill(reason);
    await page.keyboard.press('Escape');
    assert.equal(decisions.length, 3, 'Không được bỏ nháp sửa danh tính khi chưa xác nhận');
    assert.equal(await editName.inputValue(), 'Nguyễn Minh Đăng');
    await editReason.press('Control+Enter');
    await button(edit, 'Tải lại bản mới nhất').click();
    await editName.waitFor();
    assert.equal(await editName.inputValue(), 'Nguyễn Minh Đăng', 'Giữ lại họ tên đã sửa khi gặp 412');
    assert.equal(await editEmail.inputValue(), 'changed@example.invalid', 'Dùng giá trị mới nhất cho trường chưa chỉnh');
    assert.equal(await editReason.inputValue(), reason);
    assert.equal(editWrites().length, 1);
    await button(edit, 'Lưu thay đổi').click();
    await edit.waitFor({ state: 'hidden' });
    await inspector.getByRole('heading', { name: 'Nguyễn Minh Đăng', ...exact }).waitFor();
    assert.equal(editWrites().length, 2);
    assert.deepEqual(editWrites()[1].body, { fullName: 'Nguyễn Minh Đăng', reason });
    assert.equal(decisions.length, 3);
    console.log('PASS sửa trực tiếp, xác nhận Esc, ghép bản mới sau 412 và chỉ ghi trường đã sửa (STUB).');
    for (const mismatch of [{ accountIds: [] }, { userId: '91' }, { etag: 'W/"weak"' }]) {
      invalidIdentity = { ...identity, ...mismatch, fullName: 'Không được hiển thị' };
      await button(inspector, 'Sửa danh tính').click();
      await edit.locator('[role="alert"], form').first().waitFor();
      assert.equal(await edit.locator('form').count(), 0, 'Không cho sửa hồ sơ sai người, sai liên kết hoặc thiếu phiên bản');
      assert.equal(await edit.getByText('Không được hiển thị').count(), 0);
      assert.ok(await button(edit, 'Lưu thay đổi').isDisabled());
      await page.keyboard.press('Escape');
      await edit.waitFor({ state: 'hidden' });
    }
    invalidIdentity = undefined;
    assert.equal(editWrites().length, 2);
    console.log('PASS từ chối sửa khi sai danh tính, mất liên kết tài khoản hoặc thiếu ETag mạnh (STUB).');
    recheckProfile = true;
    await button(inspector, 'Sửa danh tính').click();
    await edit.getByLabel('Hồ sơ sinh viên', exact).selectOption('808');
    await editReason.fill(reason);
    await button(edit, 'Lưu thay đổi').click();
    await button(edit, 'Tải lại bản mới nhất').waitFor();
    assert.ok(recheckPending);
    const pending = Promise.withResolvers();
    const lookup = (url) => url.pathname.endsWith('/ho-so-chua-gan');
    await page.route(lookup, async (route) => {
      await pending.promise;
      await route.fulfill({ json: { items: [], page: { number: 0, size: 50, totalElements: 0, totalPages: 0 } } });
    });
    await Promise.all([page.waitForRequest((r) => lookup(new URL(r.url()))), button(edit, 'Tải lại bản mới nhất').click()]);
    await editName.waitFor();
    const canWrite = await button(edit, 'Lưu thay đổi').isEnabled();
    pending.resolve();
    assert.equal(canWrite, false, 'Khóa ghi hồ sơ đã chọn trong lúc kiểm tra lại liên kết');
    await edit.getByText(/Chưa có hồ sơ sinh viên/).waitFor();
    await button(edit, 'Lưu thay đổi').click();
    await edit.getByText(/Chưa có thay đổi/).waitFor();
    assert.equal(editWrites().length, 3);
    await page.unroute(lookup);
    approved = true;
    await page.keyboard.press('Escape');
    await edit.waitFor({ state: 'hidden' });
    approved = false;
    recheckProfile = false;
    console.log('PASS khóa ghi trong khi xác minh lại hồ sơ sau 412 và bỏ lựa chọn mất liên kết (STUB).');
    await button(inspector, 'Đóng ngăn chi tiết').click();
    await page.getByRole('tab', { name: 'Cấp từ hồ sơ', ...exact }).click();
    const selected = page.getByRole('checkbox', { name: 'Chọn 00002', ...exact });
    await selected.check();
    const preview = button(page, 'Xem trước tạo tài khoản');
    await preview.click();
    const batch = page.getByRole('dialog', { name: 'Tạo tài khoản hàng loạt', ...exact });
    const reasonBatch = batch.getByLabel(/Lý do chung/);
    const createBatch = button(batch, 'Xác nhận tạo 1 tài khoản');
    await createBatch.waitFor();
    assert.ok(await createBatch.isEnabled(), 'Cho phép kiểm lỗi dù chưa nhập lý do');
    await createBatch.click();
    await batch.locator('textarea[aria-invalid=true]:focus').waitFor();
    await reasonBatch.fill(reason);
    await button(batch, 'Hủy').click();
    assert.equal(decisions.length, 5, 'Không đóng bản xem trước có nháp nếu chưa xác nhận');
    assert.equal(await reasonBatch.inputValue(), reason);
    approved = true;
    await page.keyboard.press('Escape');
    await batch.waitFor({ state: 'hidden' });
    assert.equal(decisions.length, 6);
    assert.ok(await selected.isChecked());
    assert.equal(requests.filter((r) => r.pathname === users + '/hang-loat').length, 0);
    console.log('PASS hủy bản xem trước giữ lựa chọn và cảnh báo khi đã nhập lý do, không ghi lô (STUB).');
    await page.getByRole('tab', { name: 'Tài khoản', ...exact }).click();
    for (const [width, height] of [[390, 844], [960, 540], [1920, 1080]]) {
      await page.setViewportSize({ width, height });
      await openCreate.click();
      await verifyLayout('dialog[open]', 'tao-tai-khoan', width, height);
      const inputVisible = await note.evaluate((input) => {
        const footer = input.closest('dialog').querySelector('button[type="submit"]').parentElement;
        return input.getBoundingClientRect().bottom <= footer.getBoundingClientRect().top;
      });
      assert.ok(inputVisible, 'Lý do bị khuất sau dải nút bấm ở ' + width);
      await page.keyboard.press('Escape');
      await create.waitFor({ state: 'hidden' });
      await button(page, 'account.10').click();
      await button(inspector, 'Sửa danh tính').waitFor();
      await verifyLayout('aside[aria-label="Chi tiết tài khoản"]', 'chi-tiet', width, height);
      await button(inspector, 'Sửa danh tính').click();
      await editName.waitFor();
      await verifyLayout('dialog[open]', 'sua-danh-tinh', width, height);
      await page.keyboard.press('Escape');
      await edit.waitFor({ state: 'hidden' });
      await inspector.locator('button:focus').filter({ hasText: 'Sửa danh tính' }).waitFor({ timeout: 1500 }).catch(async () => {
        const active = await page.evaluate(() => document.activeElement.tagName + ' ' + (document.activeElement.getAttribute('aria-label') ?? ''));
        throw new Error('Sai vị trí focus sau khi đóng biểu mẫu ở ' + width + ', focus trên ' + active);
      });
      await page.keyboard.press('Escape');
      await inspector.waitFor({ state: 'hidden' });
      await page.getByRole('tab', { name: 'Cấp từ hồ sơ', ...exact }).click();
      await selected.check();
      await preview.click();
      await createBatch.waitFor();
      await verifyLayout('dialog[open]', 'tao-hang-loat', width, height);
      assert.ok(await reasonBatch.evaluate((input) => {
        const footer = input.closest('dialog').querySelector('button[type="submit"]').parentElement;
        return input.getBoundingClientRect().bottom <= footer.getBoundingClientRect().top;
      }), 'Lý do chung bị che sau dải nút bấm ở ' + width);
      await page.keyboard.press('Escape');
      await batch.waitFor({ state: 'hidden' });
      await page.getByRole('tab', { name: 'Tài khoản', ...exact }).click();
      console.log('PASS bàn phím, tràn ngang và axe ở 4 bề mặt ' + width + ' × ' + height + ' (STUB).');
    }
    assert.equal(decisions.length, 6, 'Không hỏi hủy khi chưa nhập liệu');
    const refreshBefore = requests.filter((r) => r.pathname.endsWith('/lam-moi-token')).length;
    await openCreate.click();
    await name.fill('kiemthu02');
    await create.getByLabel('Họ và tên', exact).fill('Phan Thanh Linh');
    await create.getByLabel('Mật khẩu ban đầu', exact).fill('synthetic-demo');
    await note.fill(reason);
    await note.press('Control+Enter');
    await create.waitFor({ state: 'hidden' });
    await button(page, 'Đăng nhập').waitFor();
    await page.getByLabel('Tên đăng nhập', exact).waitFor();
    assert.equal(writes().length, 1);
    assert.equal(requests.filter((r) => r.pathname.endsWith('/lam-moi-token')).length, refreshBefore);
    assert.deepEqual(pageErrors, []);
    console.log('PASS nhận 401 sau Ctrl+Enter không gửi lại lệnh tạo tài khoản và đóng phiên (STUB).');
  } catch (error) {
    console.error('Trang kiểm thử', new URL(page.url()).pathname, 'lỗi', pageErrors,
      'hộp thoại', await page.locator('dialog[open]').count(),
      'lỗi nạp module', await page.locator('vite-error-overlay').count());
    throw error;
  } finally {
    await browser.close();
  }
}
