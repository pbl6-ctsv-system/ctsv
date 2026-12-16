import assert from "node:assert/strict";
import { mkdir } from "node:fs/promises";
import { join } from "node:path";
import AxeBuilder from "@axe-core/playwright";
import { BASE_ADMIN, createAdminFixtures, registerAdminStubRoutes } from "../authz-admin-stub.mjs";
import { loginToOverview } from '../admin-browser.mjs';

export async function checkDirectory({ browser, origin: suiteOrigin }) {
  const origin = new URL(suiteOrigin);

  assert.ok(['localhost', '127.0.0.1'].includes(origin.hostname));

  const context = await browser.newContext({ viewport: { width: 1920, height: 1080 }, serviceWorkers: 'block' });

  const page = await context.newPage();

  page.setDefaultTimeout(5000);

  const requests = [];

  const fixtures = createAdminFixtures();

  fixtures.grants.push({
    ...fixtures.grants.find((grant) => grant.grantId === '101'),
    grantId: '109', moduleCode: 'HOC_BONG', denied: [], inactiveDenied: []
  });

  const exact = { exact: true };

  const directoryPath = BASE_ADMIN + '/nguoi-dung';

  const reads = (path) => requests.filter((r) => r.method === 'GET' && r.pathname === path);

  const lastParams = () => new URLSearchParams(reads(directoryPath).at(-1).search);

  const urlParams = () => new URL(page.url()).searchParams;

  const table = page.getByRole('table', { name: 'Danh sách người dùng phân quyền' });

  const search = page.getByRole('searchbox', { name: 'Tìm người dùng', ...exact });

  const button = (name) => page.getByRole('button', { name, ...exact });

  const waitDirectory = () => page.waitForResponse((r) => new URL(r.url()).pathname === directoryPath);

  const options = (field) => field.locator('option').evaluateAll((opts) => opts.map((o) => o.value).filter(Boolean));

  const more = button('Lọc chi tiết');

  const role = page.getByLabel('Vai trò đã cấp', exact);

  const moduleSelect = page.getByLabel('Phân hệ đã cấp', exact);

  const profileSelect = page.getByRole('combobox', { name: 'Loại hồ sơ', ...exact });

  const viewControl = page.getByRole('group', { name: 'Cách xem tab cấp quyền', ...exact });

  const screenshotDir = process.env.AUTHZ_SCREENSHOT_DIR;

  async function checkLayout(view, controls, secondary = null) {
    for (const [width, height] of [[1920, 1080], [1366, 768], [960, 540], [390, 844]]) {
      await page.setViewportSize({ width, height });
      await page.evaluate(() => new Promise((resolve) => requestAnimationFrame(() => requestAnimationFrame(resolve))));
      const panel = page.locator('[role="tabpanel"]:not([hidden])');
      assert.equal(await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth), 0);
      assert.equal(await panel.getByRole('table').evaluate((t) => t.scrollWidth > t.parentElement.clientWidth), false);
      if (width > 640) {
        const boxes = await Promise.all([...controls, viewControl].map((control) => control.boundingBox()));
        assert.ok(boxes.every((box) => box.height === 36 && box.y === boxes[0].y), JSON.stringify(boxes));
        if (width === 1920) {
          assert.ok(boxes[0].width <= 260, 'Ô tìm kiếm không kéo giãn hết không gian');
          assert.ok(boxes.slice(1, -1).every((box) => box.width <= 260), JSON.stringify(boxes));
          const profileBox = await profileSelect.boundingBox();
          assert.ok(boxes.at(-1).x - profileBox.x - profileBox.width >= 100,
            'Giữ khoảng trống tự nhiên giữa nhóm bộ lọc và cách xem');
        }
        const lastFilter = boxes.at(-2);
        assert.ok(boxes.at(-1).x >= lastFilter.x + lastFilter.width, 'Cách xem nằm cùng hàng bên phải bộ lọc');
        const tableBox = await panel.getByRole('table').boundingBox();
        const switchBox = boxes.at(-1);
        assert.ok(Math.abs(switchBox.x + switchBox.width - tableBox.x - tableBox.width) <= 1,
          'Cách xem sát mép phải của bảng');
      }
      if (screenshotDir) {
        await mkdir(screenshotDir, { recursive: true });
        await page.screenshot({ path: join(screenshotDir, view + '-' + width + 'x' + height + '.png') });
      }
      if (secondary) {
        await more.click();
        await secondary.waitFor();
      } else {
        // Owner removed the two People popup filters; they must not survive as hidden controls.
        assert.equal(await more.count(), 0);
        assert.equal(await page.getByLabel(/Trạng thái danh tính|Có lượt cấp/).count(), 0);
        assert.equal(await search.locator('../..').locator('select').count(), 3, 'People chỉ có ba bộ chọn vai trò, phân hệ và hồ sơ');
        assert.equal(await profileSelect.isVisible(), true);
      }
      assert.equal(await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth), 0);
      if (width === 390) {
        const small = await panel.evaluate((scope) => [...scope.querySelectorAll('button, select, input')].filter((field) => {
          const { width, height } = field.getBoundingClientRect();
          return width && height && (height < 44 || width < 44 ||
            (field.matches('input, select') && Number.parseFloat(getComputedStyle(field).fontSize) < 16));
        }).map((field) => field.outerHTML.slice(0, 130)));
        assert.deepEqual(small, []);
      }
      const axe = await new AxeBuilder({ page }).include('[role="tabpanel"]:not([hidden])')
        .withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa', 'wcag22aa']).analyze();
      assert.deepEqual(axe.violations.filter((item) => ['serious', 'critical'].includes(item.impact))
        .map((item) => [item.id, item.nodes.map((node) => node.target)]), []);
      if (secondary) {
        await secondary.focus();
        await page.keyboard.press('Escape');
        assert.equal(await more.evaluate((field) => field === document.activeElement), true);
      }
    }
    await page.setViewportSize({ width: 1920, height: 1080 });
    console.log('PASS', view, '· 4 viewport, bộ lọc và cách xem 1 hàng, vùng chạm, axe'
      + (secondary ? ', popup đóng bằng Esc' : ', hồ sơ hiển thị trực tiếp') + ' (HTTP STUB).');
  }

  const profile = await registerAdminStubRoutes({
    page, fixtures, isAdmin: true, authAdmin: false, recordedRequests: requests, hooks: {},
  });
  await loginToOverview(page, origin, profile);
  await page.goto(new URL('/quan-tri/phan-quyen', origin).href);
  await table.waitFor();
  assert.equal(lastParams().get('profileType'), 'staff', 'Mặc định tra cán bộ');
  assert.equal(await button('Bộ lọc khác').count(), 0);
  assert.equal(lastParams().has('active'), false, 'People không tự lọc trạng thái danh tính');
  assert.equal(lastParams().has('hasActiveGrant'), false, 'People không tự lọc có lượt cấp');
  assert.equal(reads(directoryPath).length, 1);
  assert.deepEqual(await table.getByRole('columnheader').allTextContents(),
    ['Người dùng', 'Hồ sơ liên kết', 'Vai trò đang được cấp', 'Danh tính CTSV', 'Thao tác']);
  const assignments = table.getByRole('row').filter({ hasText: 'Nguyễn Thị Chuyên Viên' }).getByRole('cell').nth(2);
  assert.equal(await assignments.getByText('Chuyên viên CTSV', exact).count(), 1);
  assert.match(await assignments.innerText(), /Điểm rèn luyện.*Học bổng/);
  assert.doesNotMatch(await assignments.innerText(), /Phó Trưởng phòng CTSV|HOC_BONG|DRL/);
  await role.locator('option[value="admin_ctsv"]').waitFor({ state: 'attached' });
  assert.equal(await moduleSelect.isEnabled(), true);
  assert.equal(await profileSelect.inputValue(), 'staff');
  assert.deepEqual(await profileSelect.locator('option').allTextContents(), ['Tất cả hồ sơ', 'Cán bộ', 'Sinh viên']);
  assert.equal(requests.filter((r) => r.method === 'GET' && r.pathname.startsWith(BASE_ADMIN)).length, 2);
  assert.equal(await page.locator('aside[aria-label="Quyền trực tiếp của người dùng"]').count(), 0);
  console.log('PASS mặc định cán bộ, không lọc ngầm trạng thái hoặc có lượt cấp, không tải chi tiết khi mở (HTTP STUB).');
  await checkLayout('people', [search.locator('..'), role, moduleSelect, profileSelect]);

  let release;
  const hold = new Promise((resolve) => { release = resolve; });
  await page.route((url) => url.pathname === directoryPath && url.searchParams.has('keyword'), async (route) => {
    await hold;
    await route.fallback();
  });
  const lengthBeforeSearch = await page.evaluate(() => history.length);
  const issued = page.waitForRequest((r) => new URL(r.url()).pathname === directoryPath);
  await search.fill('Ng');
  await search.fill('Nguyễn');
  const request = await issued;
  assert.equal(new URL(request.url()).searchParams.get('keyword'), 'Nguyễn');
  assert.ok(await table.isVisible(), 'Không được xóa bảng khi chờ phản hồi');
  assert.ok(await table.locator('tbody tr').count() > 0);
  const response = waitDirectory();
  release();
  await response;
  await table.getByText('Nguyễn Thị Chuyên Viên', exact).waitFor();
  assert.equal(reads(directoryPath).length, 2, 'Một lần tìm sau debounce');
  assert.equal(urlParams().get('keyword'), 'Nguyễn');
  assert.equal(await page.evaluate(() => history.length), lengthBeforeSearch);
  console.log('PASS giữ bảng cũ và chỉ đọc một lần cho cả chuỗi gõ (HTTP STUB).');

  const size = page.getByRole('combobox', { name: 'Số dòng mỗi trang' });
  await Promise.all([waitDirectory(), size.selectOption('50')]);
  assert.equal(lastParams().get('size'), '50');
  assert.equal(urlParams().get('size'), '50');
  await Promise.all([waitDirectory(), moduleSelect.selectOption('DRL')]);
  assert.equal(lastParams().get('grantModuleCode'), 'DRL');
  assert.ok(!(await options(role)).includes('admin_ctsv'));
  assert.ok((await options(role)).includes('cv_ctsv'));
  await Promise.all([waitDirectory(), moduleSelect.selectOption('')]);
  await Promise.all([waitDirectory(), role.selectOption('admin_ctsv')]);
  assert.deepEqual(await options(moduleSelect), ['CTSV']);
  assert.equal(lastParams().get('grantRoleCode'), 'admin_ctsv');
  assert.equal(lastParams().has('roleCode'), false, 'Không dùng bộ lọc điều kiện nhận vai trò');
  assert.equal(await button('Xóa bộ lọc').count(), 1);
  assert.equal(reads(BASE_ADMIN + '/quyen').length, 0, 'Không tải lại danh mục khi lọc');
  await Promise.all([waitDirectory(), button('Xóa bộ lọc').click()]);
  assert.equal(lastParams().has('active'), false);
  assert.equal(lastParams().has('profileType'), false);
  assert.equal(lastParams().has('keyword'), false);
  assert.equal(await search.inputValue(), '');
  console.log('PASS phân trang, lọc chéo vai trò và phân hệ, xóa toàn bộ điều kiện (HTTP STUB).');

  const switchToGrants = button('Theo lượt cấp');
  await switchToGrants.click();
  await page.getByRole('table', { name: /Danh sách bản cấp/ }).waitFor();
  assert.equal(urlParams().get('status'), 'ACTIVE');
  const fixedRole = page.getByLabel('Vai trò cố định', exact);
  const grantStatus = page.getByLabel('Trạng thái lượt cấp', exact);
  await checkLayout('grants', [page.getByLabel('Tìm nhanh cán bộ', exact).locator('..'), grantStatus, fixedRole, profileSelect, more],
    page.getByLabel('Phân hệ', exact));
  assert.equal(reads(BASE_ADMIN + '/quyen').length, 0);
  assert.equal(reads(BASE_ADMIN + '/vai-tro').length, 1);
  await page.goBack();
  await table.waitFor();
  assert.equal(await size.inputValue(), '50');
  assert.equal(reads(directoryPath).length, 7, 'Không đọc lại cùng bộ lọc khi quay về');
  await table.getByRole('row').filter({ hasText: 'Nguyễn Thị Chuyên Viên' }).getByRole('button', { name: 'Xem quyền' }).click();
  const inspector = page.locator('aside[aria-label="Quyền trực tiếp của người dùng"]');
  await inspector.getByRole('heading', { name: 'Nguyễn Thị Chuyên Viên', ...exact }).waitFor();
  assert.equal(urlParams().get('person'), '10');
  await page.goBack();
  await inspector.waitFor({ state: 'hidden' });
  assert.equal(await size.inputValue(), '50');
  console.log('PASS Back khôi phục đúng đối tượng, chế độ và bộ lọc (HTTP STUB).');

  await page.goto(new URL('/quan-tri/phan-quyen?active=false&hasActiveGrant=true', origin).href);
  await table.waitFor();
  await page.waitForURL((url) => !url.searchParams.has('active') && !url.searchParams.has('hasActiveGrant'));
  assert.equal(lastParams().has('active'), false);
  assert.equal(lastParams().has('hasActiveGrant'), false);
  assert.equal(await profileSelect.inputValue(), 'staff');
  await Promise.all([waitDirectory(), profileSelect.selectOption('student')]);
  await table.getByRole('row').filter({ hasText: 'Trần Văn Chưa Có Hồ Sơ CB' }).waitFor();
  assert.equal(lastParams().get('profileType'), 'student');
  assert.equal(urlParams().get('profileType'), 'student');
  assert.equal(await table.getByRole('row').filter({ hasText: 'Nguyễn Thị Chuyên Viên' }).count(), 0);
  await Promise.all([waitDirectory(), profileSelect.selectOption('all')]);
  await table.getByRole('row').filter({ hasText: 'Tài Khoản Đang Khóa' }).waitFor();
  assert.equal(lastParams().has('profileType'), false);
  assert.equal(lastParams().has('active'), false);
  assert.equal(lastParams().has('hasActiveGrant'), false);
  assert.equal(urlParams().get('profileType'), 'all');
  assert.equal(await table.getByRole('row').filter({ hasText: 'Trần Văn Chưa Có Hồ Sơ CB' }).count(), 1);
  assert.equal(await table.getByRole('row').filter({ hasText: 'Nguyễn Thị Chuyên Viên' }).count(), 1);
  console.log('PASS loại hồ sơ lọc trực tiếp cán bộ/sinh viên/tất cả; bỏ điều kiện People cũ khỏi URL và API (HTTP STUB).');


  await button('Theo lượt cấp').click();
  await page.getByRole('table', { name: /Danh sách bản cấp/ }).waitFor();
  const grantReply = () => page.waitForResponse((r) => new URL(r.url()).pathname === BASE_ADMIN + '/cap-quyen');
  await Promise.all([grantReply(), profileSelect.selectOption('student')]);
  assert.equal(new URLSearchParams(reads(BASE_ADMIN + '/cap-quyen').at(-1).search).get('profileType'), 'student');
  assert.equal(urlParams().get('profileType'), 'student');
  await button('Theo người dùng').click();
  assert.equal(await profileSelect.inputValue(), 'all', 'Mỗi cách xem giữ loại hồ sơ riêng');
  await page.goBack();
  assert.equal(await profileSelect.inputValue(), 'student');
  await Promise.all([grantReply(), profileSelect.selectOption('all')]);
  assert.equal(new URLSearchParams(reads(BASE_ADMIN + '/cap-quyen').at(-1).search).has('profileType'), false);
  await button('Theo người dùng').click();
  await table.waitFor();
  console.log('PASS Lọc hồ sơ lượt cấp, đổi cách xem và Back giữ đúng truy vấn (HTTP STUB).');

  // An older or masked DTO omits the summary. It must not be reported as an empty grant list.
  await page.route('**/__authz_summary_test__', (route) => route.fulfill({
    contentType: 'text/html', body: '<!doctype html><html lang="vi"><body><main></main></body></html>',
  }));
  await page.goto(new URL('/__authz_summary_test__', origin).href);
  const summaries = await page.evaluate(async () => {
    const { PeopleTable } = await import('/src/features/foundation/authz/PeopleDirectory.tsx');
    const { default: { act, createElement } } = await import('/node_modules/.vite/deps/react.js');
    const { default: { createRoot } } = await import('/node_modules/.vite/deps/react-dom_client.js');
    globalThis.IS_REACT_ACT_ENVIRONMENT = true;
    const main = document.querySelector('main');
    const root = createRoot(main);
    const person = { fullName: 'Cán bộ thử nghiệm', active: true, staffId: '201', studentId: null };
    await act(async () => root.render(createElement(PeopleTable, {
      people: [{ ...person, userId: '61' }, { ...person, userId: '62', activeGrants: [] }],
      selectedUserId: '', onSelect() { },
    })));
    const cells = [...main.querySelectorAll('td[data-label="Vai trò đang được cấp"]')].map((cell) => cell.textContent);
    await act(async () => root.unmount());
    return cells;
  });
  assert.deepEqual(summaries, ['Chưa có thông tin', 'Chưa cấp vai trò']);
  console.log('PASS phân biệt thiếu thông tin lượt cấp với danh sách lượt cấp rỗng (HTTP STUB).');
}

export async function checkPeople({ browser, origin: suiteOrigin }) {
  const origin = new URL(suiteOrigin);

  assert.ok(['127.0.0.1', 'localhost'].includes(origin.hostname));

  const exact = { exact: true };

  const rolesPath = '/quan-tri/phan-quyen?tab=grants';

  const firstRecipient = 'Phạm Văn Chưa Có Lượt Cấp';

  function addFirstRecipient(fixtures) {
    fixtures.identities.push({
      ...fixtures.identities.find(({ userId }) => userId === '10'),
      userId: '13', staffId: '203', fullName: firstRecipient, email: 'first.grant@dut.udn.vn', accountIds: [],
    });
  }

  async function prepareFirstGrant(page) {
    await page.getByRole('button', { name: 'Cấp thêm vai trò', ...exact }).click();
    const form = page.getByRole('dialog', { name: 'Cấp quyền mới', ...exact });
    await form.getByText(firstRecipient, exact).waitFor();
    assert.equal(await form.getByRole('button', { name: 'Đổi người', ...exact }).count(), 0);
    await form.getByLabel('Vai trò', exact).selectOption('cv_ctsv');
    await form.getByLabel('Phân hệ áp dụng', exact).selectOption('DRL');
    await form.getByLabel(/Lý do cấp quyền/).fill('Cấp quyền lần đầu từ danh sách người dùng');
    const submit = form.getByRole('button', { name: 'Xác nhận cấp quyền', ...exact }).and(form.locator('button:enabled'));
    await submit.waitFor();
    return submit;
  }

  function isCreateRequest(request) {
    return request.method() === 'POST' && new URL(request.url()).pathname === `${BASE_ADMIN}/cap-quyen`;
  }

  async function run(test, { isAdmin = true } = {}) {
    const context = await browser.newContext({ serviceWorkers: 'block', viewport: { width: 1920, height: 1080 } });
    try {
      const page = await context.newPage();
      page.setDefaultTimeout(10000);
      const fixtures = createAdminFixtures();
      const requests = [];
      const profile = await registerAdminStubRoutes({
        page, fixtures, isAdmin, authAdmin: false, recordedRequests: requests,
        hooks: {
          onRequest({ method, pathname, url }) {
            if (method !== 'GET' || pathname !== `${BASE_ADMIN}/nguoi-dung` ||
              url.searchParams.get('userId') !== '13' || url.searchParams.get('roleCode') !== 'cv_ctsv' ||
              url.searchParams.get('moduleCode') !== 'DRL') return null;
            const result = fixtures.identities.find(({ userId }) => userId === '13');
            assert.equal(result.staffId, '203');
            return {
              json: {
                items: [{ ...result, employmentConfirmationRequired: false }], page: {
                  number: 0, size: 8, totalElements: 1, totalPages: 1,
                }
              }
            };
          },
        },
      });
      await loginToOverview(page, origin, profile);
      await test({ page, fixtures, requests });
    } finally {
      await context.close();
    }
  }

  await run(async ({ page, fixtures, requests }) => {
    const active = fixtures.grants.find(({ grantId }) => grantId === '101');
    for (let i = 0;i < 20;i++) fixtures.grants.push({ ...active, grantId: String(510 + i) });
    const pending = Promise.withResolvers();
    const release = Promise.withResolvers();
    const isLaterPage = (url) => url.pathname === `${BASE_ADMIN}/cap-quyen` &&
      url.searchParams.get('userId') === '10' && url.searchParams.get('page') === '1';
    await page.route(isLaterPage, async (route) => {
      pending.resolve();
      await release.promise;
      await route.fallback();
    });
    await page.goto(new URL(`${rolesPath}&userId=10`, origin).href);
    const panel = page.locator('aside[aria-label="Quyền trực tiếp của người dùng"]');
    const rows = panel.locator('[data-grant-id]');
    const size = panel.getByRole('combobox', { name: 'Số lượt cấp mỗi trang', ...exact });
    await rows.first().waitFor();
    assert.equal(await rows.count(), 20);
    assert.deepEqual(await size.locator('option').allTextContents(), ['20', '50', '100']);
    try {
      const started = page.waitForRequest((read) => isLaterPage(new URL(read.url())));
      await panel.getByRole('button', { name: 'Trang sau', ...exact }).click();
      await Promise.all([started, pending.promise]);
      assert.equal(await rows.count(), 20, 'Không xóa danh sách đang xem trong khi chờ trang mới');
      assert.equal(await rows.first().evaluate((row) => Boolean(row.closest('[inert]'))), true,
        'Không cho thao tác trên dữ liệu của trang cũ');
    } finally {
      release.resolve();
    }
    await panel.locator('[data-grant-id="529"]').waitFor();
    assert.equal(await rows.count(), 1);
    await size.selectOption('50');
    await panel.locator('[data-grant-id="101"]').waitFor();
    assert.equal(await rows.count(), 21);
    assert.deepEqual(requests.filter(({ method, pathname }) => method === 'GET' && pathname.endsWith('/cap-quyen'))
      .map(({ search }) => new URLSearchParams(search)).map((q) => [q.get('page'), q.get('size')]),
      [['0', '20'], ['1', '20'], ['0', '50']]);
    console.log('PASS đổi trang và cỡ trang không xóa trắng hoặc cho thao tác trên lượt cấp cũ (HTTP STUB).');
  });

  await run(async ({ page, fixtures, requests }) => {
    addFirstRecipient(fixtures);
    await page.goto(new URL(rolesPath, origin).href);
    await page.clock.setFixedTime(new Date(Date.now() - 60_000));
    const peopleMode = page.getByRole('button', { name: 'Theo người dùng', ...exact });
    const grantsMode = page.getByRole('button', { name: 'Theo lượt cấp', ...exact });
    await peopleMode.waitFor({ timeout: 2500 });
    assert.equal(await peopleMode.getAttribute('aria-pressed'), 'true');
    const noGrant = page.getByRole('row').filter({ hasText: firstRecipient });
    await noGrant.waitFor();
    assert.equal(await page.getByRole('row').filter({ hasText: 'Nguyễn Thị Chuyên Viên' }).count(), 1);
    const reads = () => requests.filter(({ method, pathname }) => method === 'GET' && pathname.startsWith(BASE_ADMIN));
    assert.ok(reads().some(({ pathname }) => pathname === `${BASE_ADMIN}/nguoi-dung`));
    assert.equal(reads().filter(({ pathname }) => pathname.endsWith('/cap-quyen') || pathname.endsWith('/hieu-luc')).length, 0);

    const names = page.getByRole('table', { name: 'Danh sách người dùng phân quyền' });
    const search = page.getByRole('searchbox', { name: 'Tìm người dùng', ...exact });
    await search.fill('Phạm Văn');
    await names.getByRole('row').filter({ hasText: 'Nguyễn Thị Chuyên Viên' }).waitFor({ state: 'detached' });
    await noGrant.waitFor();
    assert.equal(await names.getByRole('row').count(), 2);
    assert.ok(reads().some(({ pathname, search: query }) => {
      const filters = new URLSearchParams(query);
      return pathname === `${BASE_ADMIN}/nguoi-dung` && filters.get('keyword') === 'Phạm Văn' && filters.get('page') === '0';
    }));
    assert.equal(reads().filter(({ pathname }) => pathname.endsWith('/cap-quyen') || pathname.endsWith('/hieu-luc')).length, 0);
    await noGrant.getByRole('button', { name: 'Xem quyền', ...exact }).click();
    const panel = page.locator('aside[aria-label="Quyền trực tiếp của người dùng"]');
    await panel.getByRole('heading', { name: firstRecipient, ...exact }).waitFor();
    await panel.getByText('Chưa có lượt cấp trực tiếp đang hiệu lực', exact).waitFor();
    assert.deepEqual(reads().filter(({ pathname }) => pathname.endsWith('/cap-quyen'))
      .map(({ search }) => new URLSearchParams(search))
      .map((query) => [query.get('userId'), query.get('status')]).sort(),
      [['13', 'ACTIVE']], 'Chỉ đọc lượt cấp của trạng thái đang chọn');
    assert.equal(reads().filter(({ pathname }) => pathname.endsWith('/hieu-luc')).length, 1);
    await panel.getByRole('tab', { name: /^Sắp tới/ }).click();
    await panel.getByText('Chưa có lượt cấp sắp tới', exact).waitFor();
    await panel.getByRole('tab', { name: /^Đã kết thúc/ }).click();
    await panel.getByText('Chưa có lượt cấp đã kết thúc', exact).waitFor();
    await panel.getByRole('tab', { name: /^Đang hiệu lực/ }).click();
    await panel.getByText('Chưa có lượt cấp trực tiếp đang hiệu lực', exact).waitFor();
    assert.deepEqual(reads().filter(({ pathname }) => pathname.endsWith('/cap-quyen'))
      .map(({ search }) => new URLSearchParams(search))
      .map((query) => [query.get('userId'), query.get('status')]),
      [['13', 'ACTIVE'], ['13', 'SCHEDULED'], ['13', 'ENDED']], 'Không đọc lại trạng thái đã xem');
    const submit = await prepareFirstGrant(page);
    const [saved] = await Promise.all([page.waitForResponse((response) => isCreateRequest(response.request())), submit.click()]);
    assert.equal(saved.status(), 201);
    await panel.getByRole('button', { name: /Chuyên viên CTSV.*Điểm rèn luyện/ }).waitFor();
    assert.deepEqual(fixtures.grants.filter(({ userId }) => userId === '13').map(({ roleCode, moduleCode }) =>
      [roleCode, moduleCode]), [['cv_ctsv', 'DRL']]);
    await panel.getByRole('button', { name: 'Đóng ngăn chi tiết', ...exact }).click();
    await grantsMode.click();
    await page.getByRole('columnheader', { name: 'Vai trò và phân hệ', ...exact }).waitFor();
    assert.equal(await grantsMode.getAttribute('aria-pressed'), 'true');
    const status = page.getByRole('combobox', { name: 'Trạng thái lượt cấp', ...exact });
    assert.equal(await status.inputValue(), 'ACTIVE');
    await status.selectOption('all');
    await page.getByRole('row').filter({ hasText: 'Phó Trưởng phòng CTSV' }).waitFor();
    assert.ok((await page.getByRole('row').filter({ hasText: 'Nguyễn Thị Chuyên Viên' }).count()) > 1);
    console.log('PASS danh sách theo danh tính, cấp lần đầu đúng người và chuyển chế độ theo lượt cấp (HTTP STUB).');
  });

  await run(async ({ page, fixtures, requests }) => {
    addFirstRecipient(fixtures);
    await page.goto(new URL(`${rolesPath}&view=grants`, origin).href);
    const peopleMode = page.getByRole('button', { name: 'Theo người dùng', ...exact });
    const grantsMode = page.getByRole('button', { name: 'Theo lượt cấp', ...exact });
    await peopleMode.click();
    const otherPerson = 'Nguyễn Thị Chuyên Viên';
    const otherRow = page.getByRole('row').filter({ hasText: otherPerson });
    await page.getByRole('row').filter({ hasText: firstRecipient })
      .getByRole('button', { name: 'Xem quyền', ...exact }).click();
    await page.clock.setFixedTime(new Date(Date.now() - 60_000));
    const started = Promise.withResolvers();
    const release = Promise.withResolvers();
    await page.route((url) => url.pathname === `${BASE_ADMIN}/cap-quyen`, async (route) => {
      if (isCreateRequest(route.request())) {
        started.resolve();
        await release.promise;
      }
      await route.fallback();
    });

    const submit = await prepareFirstGrant(page);
    const saved = page.waitForResponse((response) => isCreateRequest(response.request()), { timeout: 30000 }).catch((error) => error);
    try {
      await submit.click();
      await started.promise;
      await page.goBack();
      await page.getByRole('dialog', { name: 'Cấp quyền mới', ...exact }).waitFor({ state: 'detached' });
      assert.equal(await peopleMode.getAttribute('aria-pressed'), 'true');
      assert.equal(new URL(page.url()).searchParams.has('person'), false, 'Back khôi phục danh sách trước khi chọn người');
      await page.goBack();
      assert.equal(await grantsMode.getAttribute('aria-pressed'), 'true');
      await peopleMode.click();
      await otherRow.getByRole('button', { name: 'Xem quyền', ...exact }).click();
      const panel = page.locator('aside[aria-label="Quyền trực tiếp của người dùng"]');
      const otherHeading = panel.getByRole('heading', { name: otherPerson, ...exact });
      await otherHeading.waitFor();
      await panel.getByRole('button', { name: /Chuyên viên CTSV.*Điểm rèn luyện/ }).waitFor();
      const refreshed = page.waitForResponse((response) => {
        const url = new URL(response.url());
        return response.request().method() === 'GET' && url.pathname === `${BASE_ADMIN}/cap-quyen` &&
          url.searchParams.get('userId') === '10' && url.searchParams.get('status') === 'ACTIVE';
      }).catch((error) => error);
      release.resolve();
      const response = await saved;
      if (response instanceof Error) throw response;
      assert.equal(response.status(), 201);
      await response.finished();
      await page.evaluate(() => new Promise((resolve) => requestAnimationFrame(() => requestAnimationFrame(resolve))));
      assert.equal(await otherHeading.isVisible(), true, 'A completed write from the departed account must not reopen that person');
      const refresh = await refreshed;
      if (refresh instanceof Error) throw refresh;
      assert.equal(refresh.status(), 200);
      assert.equal(await panel.getByRole('heading', { name: firstRecipient, ...exact }).count(), 0);
      assert.deepEqual(requests.filter(({ method, pathname }) => method === 'POST' && pathname === `${BASE_ADMIN}/cap-quyen`)
        .map(({ body }) => body.userId), ['13']);
      assert.equal(fixtures.grants.filter(({ userId }) => userId === '13').length, 1);
    } finally {
      release.resolve();
    }
    console.log('PASS phản hồi cấp quyền đến muộn sau Back không đổi người đang xem và không gửi lặp (HTTP STUB).');
  });

  await run(async ({ page, requests }) => {
    await page.goto(new URL(`${rolesPath}&userId=10`, origin).href);
    await page.getByRole('heading', { name: 'Không có quyền truy cập', ...exact }).waitFor();
    assert.deepEqual(requests.filter(({ pathname }) => pathname.startsWith(BASE_ADMIN)), []);
    console.log('PASS liên kết quyền theo người từ chối người dùng thiếu quyền (HTTP STUB).');
  }, { isAdmin: false });

  await run(async ({ page, requests }) => {
    const formerFilter = 'Nguyễn Thị Chuyên Viên';
    await page.goto(new URL(`${rolesPath}&view=grants`, origin).href);
    await page.getByRole('button', { name: 'Lọc chi tiết', ...exact }).click();
    await page.getByRole('button', { name: 'Xem danh bạ', ...exact }).click();
    await page.getByRole('list', { name: 'Kết quả danh bạ người dùng', ...exact })
      .getByText(formerFilter, exact).click();
    await page.getByRole('button', { name: 'Bỏ lọc ' + formerFilter, ...exact }).waitFor();
    assert.equal(new URL(page.url()).searchParams.get('filterUser'), '10');
    await page.getByRole('button', { name: 'Theo người dùng', ...exact }).click();
    await page.getByRole('button', { name: 'Cấp quyền mới', ...exact }).click();
    const form = page.getByRole('dialog', { name: 'Cấp quyền mới', ...exact });
    await form.getByLabel('Vai trò', exact).selectOption('cv_ctsv');
    await form.getByLabel('Phân hệ áp dụng', exact).selectOption('DRL');
    await form.getByRole('searchbox', { name: 'Người nhận quyền', ...exact }).waitFor();
    assert.equal(await form.getByRole('button', { name: 'Đổi người', ...exact }).count(), 0);
    const submit = form.getByRole('button', { name: 'Xác nhận cấp quyền', ...exact });
    await submit.click();
    await form.getByText('Vui lòng chọn tài khoản CTSV đang hoạt động từ danh bạ.', exact).waitFor();
    assert.equal(await form.getByRole('searchbox', { name: 'Người nhận quyền', ...exact })
      .evaluate((input) => input === document.activeElement), true);
    assert.equal(requests.some(({ method, pathname }) => method === 'POST' && pathname === `${BASE_ADMIN}/cap-quyen`), false);
    console.log('PASS chuyển từ lọc theo lượt cấp sang người dùng không kế thừa người nhận ẩn (HTTP STUB).');
  });

  await run(async ({ page }) => {
    await page.route((url) => url.pathname === `${BASE_ADMIN}/cap-quyen/102`, (route) =>
      route.fulfill({ status: 503, json: { errorCode: 'SERVICE_UNAVAILABLE' } }));
    await page.goto(new URL(`${rolesPath}&userId=10`, origin).href);
    const person = page.locator('aside[aria-label="Quyền trực tiếp của người dùng"]');
    const scheduled = person.getByRole('tab', { name: /^Sắp tới/ });
    const grant = person.getByRole('button', { name: /Phó Trưởng phòng CTSV.*Điểm rèn luyện/ });
    await scheduled.click();
    await grant.click();
    const detail = page.locator('aside[aria-label*="Chi tiết và thao tác nhanh"]');
    await detail.getByRole('heading', { name: 'Không thể tải chi tiết', ...exact }).waitFor();
    await detail.getByRole('button', { name: 'Đóng ngăn chi tiết', ...exact }).click();
    await person.getByRole('heading', { name: 'Nguyễn Thị Chuyên Viên', ...exact }).waitFor();
    assert.equal(await scheduled.getAttribute('aria-selected'), 'true');
    await grant.waitFor();
    console.log('PASS lỗi đọc chi tiết lượt cấp vẫn quay về đúng người và trạng thái đã chọn (HTTP STUB).');
  });

  await run(async ({ page, fixtures, requests }) => {
    await page.goto(new URL(`${rolesPath}&userId=10`, origin).href);
    const person = page.locator('aside[aria-label="Quyền trực tiếp của người dùng"]');
    const grant = fixtures.grants.find((entry) => entry.grantId === '101');
    const originalTag = grant.etag;
    const revoke = person.getByRole('button', { name: 'Thu hồi lượt cấp #101', ...exact });
    await revoke.click();
    const dialog = page.getByRole('dialog', { name: 'Xác nhận thu hồi quyền', ...exact });
    const submit = dialog.getByRole('button', { name: 'Thu hồi quyền', ...exact });
    const reason = dialog.getByLabel(/Lý do thực hiện/);
    await submit.click();
    await dialog.locator('textarea[aria-invalid=true]').waitFor();
    assert.equal(await reason.evaluate((element) => element === document.activeElement), true);
    assert.equal(requests.filter(({ method }) => method === 'POST').some(({ pathname }) => pathname.endsWith('/thu-hoi')), false);
    await reason.fill('Thu hồi sau khi bàn giao công việc');
    const beforeSave = requests.length;
    await reason.press('Control+Enter');
    await dialog.getByText(/Đã thu hồi/).waitFor();
    const writes = requests.slice(beforeSave).filter(({ method }) => method === 'POST');
    assert.equal(writes.length, 1);
    assert.equal(writes[0].pathname, `${BASE_ADMIN}/cap-quyen/101/thu-hoi`);
    assert.equal(writes[0].headers['if-match'], originalTag);
    assert.equal(writes[0].body.reason, 'Thu hồi sau khi bàn giao công việc');
    await dialog.getByRole('button', { name: 'Đóng', ...exact }).click();
    await person.getByRole('tab', { name: /^Đang hiệu lực/ }).and(page.locator(':focus')).waitFor();
    await person.getByRole('tab', { name: /^Đã kết thúc.*2/ }).click();
    await person.locator('[data-grant-id="101"]').waitFor();
    assert.equal(await revoke.count(), 0);
    console.log('PASS thu hồi trực tiếp đúng lượt cấp từ ngăn người, xác nhận lý do và đọc lại trạng thái (HTTP STUB).');
  });

  await run(async ({ page, fixtures }) => {
    addFirstRecipient(fixtures);
    await page.goto(new URL(rolesPath, origin).href);
    const isOldSchedule = (url) => url.pathname === `${BASE_ADMIN}/cap-quyen` &&
      url.searchParams.get('userId') === '10' && url.searchParams.get('status') === 'SCHEDULED';
    const arrived = Promise.withResolvers();
    const release = Promise.withResolvers();
    await page.route(isOldSchedule, async (route) => {
      arrived.resolve();
      await release.promise;
      await route.fallback();
    });
    const open = (name) => page.getByRole('row').filter({ hasText: name })
      .getByRole('button', { name: 'Xem quyền', ...exact });
    const cancelled = page.waitForEvent('requestfailed', {
      predicate: (request) => isOldSchedule(new URL(request.url())),
    }).catch((error) => error);
    const panel = page.locator('aside[aria-label="Quyền trực tiếp của người dùng"]');
    try {
      await open('Nguyễn Thị Chuyên Viên').click();
      await panel.getByRole('tab', { name: /^Sắp tới/ }).click();
      await Promise.race([arrived.promise, cancelled.then(() => { throw new Error('Lượt tải Sắp tới chưa bắt đầu'); })]);
      await open(firstRecipient).click();
      await panel.getByRole('heading', { name: firstRecipient, ...exact }).waitFor();
      const failed = await cancelled;
      if (failed instanceof Error) throw failed;
      assert.match(failed.failure().errorText, /ERR_ABORTED/);
      release.resolve();
      await panel.getByRole('tab', { name: /^Sắp tới 0$/ }).click();
      await panel.getByText('Chưa có lượt cấp sắp tới', exact).waitFor();
      assert.equal(await panel.getByRole('button', { name: /Phó Trưởng phòng CTSV/ }).count(), 0);
    } finally {
      release.resolve();
    }
    console.log('PASS đổi người hủy lượt tải nền còn chờ và giữ đúng dữ liệu của người mới (HTTP STUB).');
  });
}

export async function checkDirectorySession({ browser, origin: suiteOrigin }) {
  const origin = new URL(suiteOrigin);

  assert.ok(['localhost', '127.0.0.1'].includes(origin.hostname));

  const page = await browser.newPage({ serviceWorkers: 'block' });
  await page.route('**/__authz_directory_test__', (route) => route.fulfill({
    contentType: 'text/html', body: '<!doctype html><html lang="vi"><body><main></main></body></html>',
  }));
  await page.goto(new URL('/__authz_directory_test__', origin).href);
  const result = await page.evaluate(async () => {
    const { useDirectoryPage } = await import('/src/features/foundation/authz/useDirectoryPage.ts');
    const { default: { act, createElement } } = await import('/node_modules/.vite/deps/react.js');
    const { default: { createRoot } } = await import('/node_modules/.vite/deps/react-dom_client.js');
    const main = document.querySelector('main');
    globalThis.IS_REACT_ACT_ENVIRONMENT = true;
    const root = createRoot(main);
    let generation = 1;
    const client = { sessionGeneration: () => generation };
    const reads = [];
    function Directory({ canManageUsers, query }) {
      const { data } = useDirectoryPage(client, true, [query], (signal) => {
        const deferred = Promise.withResolvers();
        reads.push({ ...deferred, signal });
        return deferred.promise;
      }, canManageUsers);
      return createElement('span', null, data?.items[0] ?? 'Đang tải');
    }
    async function render(canManageUsers, query = 'cán bộ') {
      await act(async () => root.render(createElement(Directory, { canManageUsers, query })));
      return main.innerText;
    }
    async function respond(read, text) {
      await act(async () => read.resolve({ items: [text], page: { number: 0, size: 20, totalElements: 1, totalPages: 1 } }));
      return main.innerText;
    }
    await render(true);
    const admin = await respond(reads[0], 'canbo@example.invalid');
    const revoked = await render(false);
    const masked = await respond(reads.at(-1), 'Cán bộ');
    const sameScope = await render(false, 'sinh viên');
    const previous = reads.at(-1);
    generation++;
    const changedSession = await render(false, 'sinh viên');
    const current = await respond(reads.at(-1), 'Sinh viên phiên mới');
    const late = await respond(previous, 'Dữ liệu phiên trước');
    const aborted = previous.signal.aborted;
    await act(async () => root.unmount());
    return { admin, revoked, masked, sameScope, changedSession, current, late, aborted, count: reads.length };
  });
  assert.equal(result.admin, 'canbo@example.invalid');
  assert.equal(result.revoked, 'Đang tải', 'Không giữ email khi mất quyền quản lý người dùng.');
  assert.equal(result.masked, 'Cán bộ');
  assert.equal(result.sameScope, 'Cán bộ', 'Giữ kết quả trước trong cùng phiên và cùng phạm vi.');
  assert.equal(result.changedSession, 'Đang tải', 'Không giữ dữ liệu phiên cũ khi đổi phiên.');
  assert.equal(result.aborted, true);
  assert.equal(result.current, 'Sinh viên phiên mới');
  assert.equal(result.late, result.current, 'Phản hồi cũ bị loại kể cả khi đến sau kết quả mới.');
  assert.equal(result.count, 4);
  console.log('PASS danh sách AUTHZ · đổi quyền, đổi phiên và phản hồi đến trễ (STUB).');
}

export async function checkKeyboard({ browser, origin: suiteOrigin }) {
  const origin = new URL(suiteOrigin);

  assert.ok(['127.0.0.1', 'localhost'].includes(origin.hostname));

  const exact = { exact: true };

  async function checkTarget(locator, label) {
    const box = await locator.boundingBox();
    assert.ok(box && box.width >= 44 && box.height >= 44,
      `${label} nhỏ hơn 44 × 44 px (${box?.width} × ${box?.height})`);
  }

  async function checkMotion(overlay) {
    const duration = await overlay.evaluate((el) => parseFloat(getComputedStyle(el).animationDuration) * 1000);
    assert.ok(duration >= 140 && duration <= 200, `Thời gian mở ngăn ${duration} ms`);
  }

  async function checkLayout(width, height) {
    const context = await browser.newContext({ viewport: { width, height }, serviceWorkers: 'block' });
    try {
      const page = await context.newPage();
      page.setDefaultTimeout(8000);
      const profile = await registerAdminStubRoutes({
        page, fixtures: createAdminFixtures(), isAdmin: true, authAdmin: false, recordedRequests: [], hooks: {},
      });
      await loginToOverview(page, origin, profile);
      await page.goto(new URL('/quan-tri/phan-quyen?tab=grants', origin).href);
      const table = page.getByRole('table', { name: 'Danh sách người dùng phân quyền' });
      const trigger = table.getByRole('button', { name: 'Xem quyền', ...exact }).first();
      await trigger.waitFor();
      const tabs = page.getByRole('tablist').first();
      const search = page.getByRole('searchbox', { name: 'Tìm người dùng', ...exact });
      const inspector = page.locator('aside[aria-label="Quyền trực tiếp của người dùng"]');
      assert.equal(await inspector.count(), 0);
      assert.equal(await page.evaluate(() => document.documentElement.scrollWidth - innerWidth), 0);
      assert.equal(await tabs.evaluate((el) => el.scrollWidth - el.clientWidth), 0, 'Tên thẻ bị khuất');
      assert.equal(await tabs.getByRole('tab').count(), 4);
      const searchHeight = await search.evaluate((input) => input.parentElement.getBoundingClientRect().height);
      if (width === 390) {
        for (const tab of await tabs.getByRole('tab').all()) await checkTarget(tab, 'Thẻ');
        await checkTarget(page.getByRole('button', { name: 'Theo người dùng', ...exact }), 'Chế độ');
        await checkTarget(search, 'Ô tìm kiếm');
        assert.ok(searchHeight <= 48, 'Ô tìm kiếm chiếm quá nhiều dòng');
        assert.ok(await search.evaluate((input) => parseFloat(getComputedStyle(input).fontSize) >= 16));
        await checkTarget(trigger, 'Xem quyền');
        await checkTarget(page.getByRole('button', { name: 'Trang sau', ...exact }), 'Trang sau');
        await search.fill('Nguyễn');
        const clear = page.getByRole('button', { name: 'Xóa tìm người dùng', ...exact });
        await checkTarget(clear, 'Xóa tìm kiếm');
        await clear.click();
      } else {
        assert.equal(searchHeight, 36);
      }
      await trigger.focus();
      await page.keyboard.press('Enter');
      await inspector.getByRole('heading').first().waitFor();
      const close = inspector.getByRole('button', { name: 'Đóng ngăn chi tiết' });
      if (width < 1440) {
        await close.waitFor();
        await checkMotion(inspector);
        assert.equal(await close.evaluate((el) => document.activeElement === el), true);
        await page.keyboard.press('Shift+Tab');
        assert.equal(await inspector.evaluate((el) => el.contains(document.activeElement)), true);
        await page.keyboard.press('Tab');
        assert.equal(await close.evaluate((el) => document.activeElement === el), true);
        if (width === 390) await checkTarget(close, 'Đóng ngăn chi tiết');
      }
      await page.keyboard.press('Escape');
      await inspector.waitFor({ state: 'detached' });
      assert.equal(await trigger.evaluate((el) => document.activeElement === el), true, 'Chưa trả tiêu điểm về dòng đã chọn');
      const create = page.getByRole('button', { name: 'Cấp quyền mới', ...exact });
      const dialog = page.getByRole('dialog', { name: 'Cấp quyền mới', ...exact });
      await create.focus();
      await page.keyboard.press('Enter');
      await dialog.waitFor();
      await checkMotion(dialog);
      assert.equal(await dialog.evaluate((el) => el.scrollWidth - el.clientWidth), 0);
      await page.emulateMedia({ reducedMotion: 'reduce' });
      assert.equal(await dialog.evaluate((el) => getComputedStyle(el).animationDuration), '0s');
      await page.keyboard.press('Escape');
      await dialog.waitFor({ state: 'detached' });
      assert.equal(await create.evaluate((el) => document.activeElement === el), true, 'Chưa trả tiêu điểm về nút mở hộp thoại');
      console.log(`PASS điều khiển, kích thước và tiêu điểm ngăn chi tiết ${width} × ${height} (HTTP STUB).`);
    } finally {
      await context.close();
    }
  }

  for (const [width, height] of [[390, 844], [960, 540], [1920, 1080]]) await checkLayout(width, height);
}
