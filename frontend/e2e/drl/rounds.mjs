// From ctsv/frontend: node --test e2e/drl/rounds.mjs
// Real Chrome and Vite. Only HTTP responses are simulated.
import assert from 'node:assert/strict';
import { after, before, test } from 'node:test';
import {
  MOBILE, VIEWPORTS, assertCleanViewport, assertNoA11yViolations,
  button, collection, openDrlSession, problem, startDrlBrowser,
} from './drl-browser.mjs';
import {
  DRAFT_ROUND_ID, OPEN_ROUND_ID, PUBLISHED_ROUND_ID, createSampleRounds, makeRoundDetail,
} from './round-fixtures.mjs';

const path = '/quan-ly/drl/dot';
const base = '/api/ctsv/drl/quan-ly/dot';
const output = '../target/drl-103-ui';
const fields = ['selfStartAt', 'commonSelfDeadline', 'classStartAt', 'classDeadline'];
const dates = ['01/04/2099 08:00', '10/04/2099 23:59', '11/04/2099 08:00', '20/04/2099 23:59'];
let harness;
before(async () => { harness = await startDrlBrowser(output); });
after(async () => { await harness?.close(); });

function scenario() {
  const rounds = createSampleRounds();
  const empty = { studentCount: 0, classCount: 0, facultyCount: 0, missingCount: 0 };
  for (const entry of rounds.values()) {
    const draft = entry.detail.status === 'DRAFT';
    entry.detail.scope = draft ? empty : { studentCount: 14000, classCount: 396, facultyCount: 9, missingCount: 0 };
    if (draft) entry.detail.allowedActions = ['update', 'delete'];
  }
  const terms = [
    { semesterId: '2610', semesterCode: '2610', semesterName: 'Học kỳ I năm học 2026–2027', allowedActions: [] },
    { semesterId: '2520', semesterCode: '2520', semesterName: 'Học kỳ II năm học 2025–2026', allowedActions: [] },
    { semesterId: '2510', semesterCode: '2510', semesterName: 'Học kỳ I năm học 2025–2026', allowedActions: [] },
  ];
  const form = {
    formVersionId: '41', formCode: 'RL2120', formVersion: 1, baseFormVersionId: null, baseFormVersion: null,
    title: 'Biểu mẫu ĐRL chuẩn RL2120', maxScore: '100.0', allowedActions: ['adjust'],
  };
  const writes = [];
  const reads = [];
  const state = { rounds, writes, reads, failCreate: false, stale: false, permission: 'drl.round.manage' };
  const publishedOrOccupied = semesterId => [...rounds.values()].some(entry =>
    entry.detail.semesterId === semesterId && entry.detail.status !== 'PUBLISHED');
  const view = detail => {
    const result = { ...detail };
    if (state.permission !== 'drl.round.manage') {
      result.allowedActions = [];
      delete result.scope;
      delete result.scheduleTag;
      if (state.permission !== 'drl.round.read') delete result.schedule;
    }
    return result;
  };
  state.handleApi = async (route, url) => {
    const { pathname, searchParams } = url;
    const request = route.request();
    const method = request.method();
    const { 'idempotency-key': key, 'if-match': tag } = request.headers();
    const body = method !== 'GET' ? request.postDataJSON() : null;
    if (method !== 'GET') writes.push({ method, pathname, body, key, tag });
    if (pathname === '/api/ctsv/drl/quan-ly/bieu-mau' && method === 'GET') {
      return route.fulfill({ json: collection(url, [form], ['create']) });
    }
    if (pathname === base + '/hoc-ky' && method === 'GET') {
      const entries = terms.map(term => ({ ...term, occupied: publishedOrOccupied(term.semesterId) }));
      return route.fulfill({ json: collection(url, entries) });
    }
    if (pathname === base && method === 'GET') {
      if (state.failNextList) {
        state.failNextList = false;
        return problem(route, 503, 'DEPENDENCY_UNAVAILABLE', 'Tạm thời chưa đọc được danh sách đợt.');
      }
      const status = searchParams.get('status');
      const half = searchParams.get('semesterHalf');
      const year = searchParams.get('academicYear');
      const items = [...rounds.values()].map(({ detail: { scheduleTag, ...item } }) => view(item))
        .filter(row => (!status || row.status === status) && (!half || row.semesterCode[2] === half)
          && (!year || String(2000 + Number(row.semesterCode.slice(0, 2))) === year));
      return route.fulfill({ json: collection(url, items, state.permission === 'drl.round.manage' ? ['create'] : [],
        { academicYears: [2025] }) });
    }
    if (pathname === base && method === 'POST') {
      if (state.failCreate) {
        state.failCreate = false;
        return problem(route, 500, 'INTERNAL_ERROR');
      }
      const roundId = '9007199254740999';
      rounds.set(roundId, {
        etag: '"created-tag"',
        detail: makeRoundDetail({ ...body, roundId, roundCode: 'AUTO-2610', status: 'DRAFT',
          allowedActions: ['update', 'delete'], scope: empty }),
      });
      return route.fulfill({
        status: 201, headers: { Location: base + '/' + roundId, 'Idempotency-Replayed': 'false' },
        json: { roundId },
      });
    }
    if (!pathname.startsWith(base + '/')) return false;
    const [id, subpath, group] = pathname.slice(base.length + 1).split('/');
    const entry = rounds.get(id);
    if (!entry) return problem(route, 404, 'RESOURCE_NOT_FOUND');
    if (method === 'GET' && subpath === 'danh-sach-xet' && ['tong-hop', 'tong-hop-lop'].includes(group)) {
      return route.fulfill({ json: { roundId: id, groups: [] } });
    }
    if (method === 'GET' && !subpath) {
      if (state.failNextDetail) {
        state.failNextDetail = false;
        return problem(route, 503, 'DEPENDENCY_UNAVAILABLE');
      }
      const headers = state.permission === 'drl.round.manage' && entry.etag ? { ETag: entry.etag } : {};
      return route.fulfill({ headers, json: view(entry.detail) });
    }
    if (method === 'DELETE' && !subpath && tag === entry.etag && entry.detail.allowedActions.includes('delete')) {
      rounds.delete(id);
      return route.fulfill({ status: 204 });
    }
    if (method === 'PATCH' && (entry.detail.status === 'DRAFT' ? !subpath : subpath === 'lich')) {
      if (state.revokeOnWrite) {
        state.permission = 'drl.record.review';
        return problem(route, 403, 'PERMISSION_REVOKED_OR_CHANGED',
          'Bạn không còn quyền chỉnh lịch đợt này.', { authzAction: 'RELOAD_CAPABILITIES' });
      }
      if (state.stale || tag !== entry.detail.scheduleTag) {
        state.stale = false;
        entry.etag = '"newer-version"';
        entry.detail.scheduleTag = '"newer-schedule"';
        return problem(route, 412, 'ETAG_MISMATCH');
      }
      if (body.title !== undefined) entry.detail.title = body.title;
      entry.detail.schedule = body.schedule;
      entry.detail.scheduleTag = '"updated-schedule-' + writes.length + '"';
      entry.etag = '"updated-' + writes.length + '"';
      return route.fulfill({ headers: { ETag: entry.etag }, json: entry.detail });
    }
    return false;
  };
  return state;
}

async function session(t, state, query = '', viewport) {
  const { page } = await openDrlSession(t, { ...harness, output, viewport, login: true,
    permissions: [state.permission], handleApi: state.handleApi });
  // Count completed reads. StrictMode may abort the first mount while Vite is running.
  page.on('requestfinished', request => {
    const url = new URL(request.url());
    if (request.method() === 'GET' && url.pathname.startsWith('/api/ctsv/drl/')) state.reads.push(url);
  });
  await page.goto(harness.origin + path + query);
  return page;
}

const entry = (target, key) => target.locator('[name="schedule.' + key + '"]');
async function setSchedule(target) {
  for (const [i, key] of fields.entries()) await entry(target, key).fill(dates[i]);
}

function createDialog(page) {
  return page.getByRole('dialog', { name: 'Tạo đợt đánh giá' });
}

async function snapshot(page, label, width) {
  const name = label + '-' + width;
  await assertCleanViewport(page, name, output + '/' + name + '.png');
  await assertNoA11yViolations(page, name);
}

for (const viewport of VIEWPORTS) {
  test(`DRL-103 · danh sách, tạo đợt và lịch ở ${viewport.width}×${viewport.height}`, async t => {
    const state = scenario();
    const page = await session(t, state, '', viewport);
    const link = page.getByRole('link', { name: state.rounds.get(OPEN_ROUND_ID).detail.title });
    await link.waitFor();
    assert.equal(await page.locator('table[aria-label="Các đợt đánh giá"] thead th').count(), 7);
    assert.deepEqual(state.reads.map(url => url.pathname), [base], 'one collection, no per-round reads');
    await snapshot(page, 'list', viewport.width);
    await button(page, 'Tạo đợt').click();
    const modal = createDialog(page);
    await modal.waitFor();
    await modal.locator('[name="semesterId"] option[value="2610"]').waitFor({ state: 'attached' });
    assert.equal(await modal.locator('[name="roundCode"]').count(), 0);
    assert.equal(await modal.locator('[name="semesterId"] option[value="2520"]').isDisabled(), true);
    assert.deepEqual(await modal.locator('input[name^="schedule."]').evaluateAll(entries => entries.map(el => el.value)), ['', '', '', '']);
    await snapshot(page, 'create', viewport.width);
    await button(modal, 'Hủy').click();
    await link.click();
    await page.getByRole('heading', { level: 1, name: state.rounds.get(OPEN_ROUND_ID).detail.title }).waitFor();
    assert.deepEqual(await page.getByRole('tab').allTextContents(), ['Thông tin & Lịch', 'Danh sách xét', 'Phân công']);
    await snapshot(page, 'workspace', viewport.width);
    assert.equal(state.reads.some(url => /han-tu-danh-gia|phan-cong|danh-sach-xet/.test(url.pathname)), false);
  });
}

test('DRL-103 · chọn ngày và giờ trên điện thoại, hủy chỉ đóng lịch và giữ dữ liệu đã chọn', async t => {
  const state = scenario();
  const page = await session(t, state, '?mode=new', { width: 390, height: 844 });
  const modal = createDialog(page);
  const start = entry(modal, 'selfStartAt');
  await start.fill('01/04/2099 08:00');
  const trigger = button(modal, 'Chọn lịch · Bắt đầu tự đánh giá');
  await trigger.click();
  const picker = page.getByRole('dialog', { name: 'Chọn ngày và giờ' });
  await button(picker, 'Tháng sau').click();
  assert.equal(await button(picker, 'Chọn').isDisabled(), true);
  await button(picker, 'Ngày 5 tháng 5 năm 2099').click();
  await picker.getByRole('combobox', { name: 'Giờ' }).selectOption('14');
  await picker.getByRole('combobox', { name: 'Phút' }).selectOption('35');
  await snapshot(page, 'calendar', 390);
  await button(picker, 'Chọn').click();
  assert.equal(await start.inputValue(), '05/05/2099 14:35');
  await trigger.click();
  await button(picker, 'Ngày 8 tháng 5 năm 2099').click();
  await page.keyboard.press('Escape');
  await picker.waitFor({ state: 'hidden' });
  assert.equal(await start.inputValue(), '05/05/2099 14:35');
  assert.equal(state.writes.length, 0);
});

test('DRL-103 · năm học, kỳ và trạng thái lọc trên máy chủ và giữ nguyên khi trở về', async t => {
  const state = scenario();
  const page = await session(t, state);
  await page.getByRole('combobox', { name: 'Năm học' }).selectOption('2025');
  await page.getByRole('combobox', { name: 'Học kỳ' }).selectOption('1');
  await page.getByRole('combobox', { name: 'Trạng thái' }).selectOption('DRAFT');
  const title = state.rounds.get(DRAFT_ROUND_ID).detail.title;
  await page.getByRole('link', { name: title }).click();
  await page.getByRole('link', { name: 'Đợt đánh giá', exact: true }).click();
  await page.getByRole('link', { name: title }).waitFor();
  assert.equal(await page.locator('tbody tr').count(), 1);
  const query = state.reads.at(-1).searchParams;
  assert.deepEqual([query.get('academicYear'), query.get('semesterHalf'), query.get('status')], ['2025', '1', 'DRAFT']);
  await button(page, 'Xóa lọc').click();
  await page.getByRole('link', { name: state.rounds.get(PUBLISHED_ROUND_ID).detail.title }).waitFor();
});

test('DRL-103 · kiểm tra tên trước khi tạo, dùng lại khóa sau 500, chuyển đến Danh sách xét', async t => {
  const state = scenario();
  state.failCreate = true;
  const page = await session(t, state, '?mode=new');
  const modal = createDialog(page);
  await modal.locator('select[name="semesterId"]').selectOption('2610');
  await modal.locator('select[name="formVersionId"]').selectOption('41');
  await setSchedule(modal);
  await button(modal, 'Tạo đợt').click();
  assert.equal(state.writes.length, 0);
  const title = 'Đợt kiểm thử lập mới';
  await modal.locator('input[name="title"]').fill(title);
  await button(modal, 'Tạo đợt').click();
  await button(modal, 'Gửi lại cùng yêu cầu').waitFor();
  assert.equal(state.writes.length, 1);
  await button(modal, 'Gửi lại cùng yêu cầu').click();
  await page.getByRole('heading', { name: title, level: 1 }).waitFor();
  assert.equal(await page.getByRole('tab', { name: 'Danh sách xét' }).getAttribute('aria-selected'), 'true');
  assert.equal(state.writes.length, 2);
  assert.deepEqual(state.writes[0], state.writes[1]);
  assert.ok(state.writes[0].key);
  assert.equal('roundCode' in state.writes[0].body, false);
  assert.equal(state.writes[0].body.schedule.selfStartAt, '2099-04-01T01:00:00.0000000Z');
});

test('DRL-103 · nháp và bốn mốc quá hạn vẫn sửa được, giữ khi đổi tab và cảnh báo khi thoát', async t => {
  const state = scenario();
  const page = await session(t, state, '?roundId=' + DRAFT_ROUND_ID);
  const title = page.locator('input[name="title"]');
  await title.fill('Đợt bổ sung đã sửa');
  await setSchedule(page);
  await page.getByRole('tab', { name: 'Phân công' }).click();
  await page.getByRole('tab', { name: /Thông tin & Lịch/ }).click();
  assert.equal(await title.inputValue(), 'Đợt bổ sung đã sửa');
  await page.getByRole('link', { name: 'Đợt đánh giá', exact: true }).click();
  await button(page, 'Tiếp tục chỉnh sửa').click();
  assert.equal(state.writes.length, 0);
  await button(page, 'Lưu thay đổi').click();
  await page.getByRole('heading', { name: 'Đợt bổ sung đã sửa' }).waitFor();
  assert.equal(state.writes.length, 1);
  const update = state.writes[0];
  assert.equal(update.pathname, base + '/' + DRAFT_ROUND_ID);
  assert.equal(update.tag, `"schedule-${DRAFT_ROUND_ID}"`);
  assert.equal(update.body.title, 'Đợt bổ sung đã sửa');
  assert.deepEqual(Object.keys(update.body).sort(), ['schedule', 'title']);
  assert.equal(update.body.schedule.classStartAt, '2099-04-11T01:00:00.0000000Z');
});

test('DRL-103 · xóa đợt trống cần lý do và ETag, tạo lại giữ học kỳ, mẫu và lịch', async t => {
  const state = scenario();
  const { detail, etag } = state.rounds.get(DRAFT_ROUND_ID);
  const page = await session(t, state, '?roundId=' + DRAFT_ROUND_ID);
  await button(page, 'Xóa đợt').click();
  const modal = page.getByRole('dialog', { name: /Xóa đợt đã lập/ });
  const submit = button(modal, 'Xóa đợt');
  await submit.waitFor();
  if (await submit.isEnabled()) await submit.click();
  assert.equal(state.writes.length, 0);
  await modal.locator('[name="reason"]').fill('Đợt thử nghiệm đã kết thúc');
  await submit.click();
  await button(page, 'Tạo lại từ dữ liệu cũ').click();
  assert.equal(state.writes.length, 1);
  assert.equal(state.writes[0].method, 'DELETE');
  assert.equal(state.writes[0].tag, etag);
  assert.equal(state.writes[0].body.reason, 'Đợt thử nghiệm đã kết thúc');
  const create = createDialog(page);
  await create.locator('option[value="2510"]').waitFor({ state: 'attached' });
  assert.equal(await create.locator('[name="title"]').inputValue(), detail.title);
  assert.equal(await create.locator('[name="semesterId"]').inputValue(), '2510');
  assert.equal(await create.locator('[name="formVersionId"]').inputValue(), '41');
  assert.equal(await entry(create, 'selfStartAt').inputValue(), '01/01/2020 07:00');
});

test('DRL-103 · sửa lịch đang mở bảo toàn 100 ns, cần lý do, giữ nhập liệu khi gặp 412', async t => {
  const state = scenario();
  state.stale = true;
  const page = await session(t, state, '?roundId=' + OPEN_ROUND_ID + '&tab=gia-han');
  await entry(page, 'classDeadline').fill('25/03/2099 23:59');
  await button(page, 'Lưu thay đổi').click();
  const modal = page.getByRole('dialog', { name: 'Xác nhận điều chỉnh lịch' });
  await modal.locator('[name="reason"]').fill('Kéo dài hạn chấm lớp do nghỉ lễ');
  await button(modal, 'Xác nhận thay đổi').click();
  await button(page, 'Tải lại').waitFor();
  assert.equal(state.writes.length, 1);
  assert.equal(state.writes[0].body.schedule.selfStartAt, '2099-03-01T17:00:00.1234567Z');
  assert.equal(state.writes[0].body.reason, 'Kéo dài hạn chấm lớp do nghỉ lễ');
  assert.equal(state.writes[0].tag, `"schedule-${OPEN_ROUND_ID}"`);
  assert.equal(await entry(page, 'classDeadline').inputValue(), '25/03/2099 23:59');
  state.failNextDetail = true;
  await button(page, 'Tải lại').click();
  await page.getByText(/Chưa cập nhật được thông tin đợt/).waitFor();
  assert.equal(await entry(page, 'classDeadline').inputValue(), '25/03/2099 23:59');
  assert.equal(await button(page, 'Tải lại').count(), 1);
  assert.equal(await button(page, 'Lưu thay đổi').isDisabled(), true);
  await button(page, 'Tải lại').click();
  await page.waitForFunction(() => document.querySelector('[name="schedule.classDeadline"]')?.value === '20/03/2099 23:59');
  assert.equal(state.writes.length, 1);
  await entry(page, 'classDeadline').fill('25/03/2099 23:59');
  await button(page, 'Lưu thay đổi').click();
  await modal.locator('[name="reason"]').fill('Kéo dài hạn sau khi tải lại');
  await button(modal, 'Xác nhận thay đổi').click();
  await page.getByText('Đã lưu thông tin và lịch.').waitFor();
  assert.equal(state.writes.length, 2);
  assert.equal(state.writes[1].tag, '"newer-schedule"');
  assert.equal(state.writes[1].body.schedule.selfStartAt, '2099-03-01T17:00:00.1234567Z');
});

async function extendClassDeadline(page) {
  await entry(page, 'classDeadline').fill('25/03/2099 23:59');
  await button(page, 'Lưu thay đổi').click();
  const modal = page.getByRole('dialog', { name: 'Xác nhận điều chỉnh lịch' });
  await modal.locator('[name="reason"]').fill('Kéo dài thời gian đánh giá cấp lớp');
  await button(modal, 'Xác nhận thay đổi').click();
}

test('DRL-103 · trên mobile lỗi đọc lại danh sách sau lưu chỉ gửi lại GET, không gửi PATCH lại', async t => {
  const state = scenario();
  const page = await session(t, state, '?roundId=' + OPEN_ROUND_ID, MOBILE);
  const title = state.rounds.get(OPEN_ROUND_ID).detail.title;
  const listReads = () => state.reads.filter(url => url.pathname === base).length;
  await extendClassDeadline(page);
  await page.getByText('Đã lưu thông tin và lịch.', { exact: true }).waitFor();
  assert.equal(await entry(page, 'classDeadline').inputValue(), '25/03/2099 23:59');
  assert.equal(listReads(), 0, 'PATCH returns the saved detail, so the list is loaded only on return');
  state.failNextList = true;
  await Promise.all([
    page.waitForResponse(response => new URL(response.url()).pathname === base && response.status() === 503),
    page.getByRole('link', { name: 'Đợt đánh giá', exact: true }).click(),
  ]);
  await page.getByRole('heading', { name: 'Không thể tải dữ liệu' }).waitFor();
  const before = listReads();
  await button(page, 'Thử lại').click();
  const row = page.locator('tr').filter({ has: page.getByRole('link', { name: title }) });
  await row.getByText('25/03/2099 23:59', { exact: true }).waitFor();
  assert.equal(listReads(), before + 1);
  assert.deepEqual(state.writes.map(w => [w.method, w.pathname]), [['PATCH', base + '/' + OPEN_ROUND_ID + '/lich']]);
});

test('DRL-103 · thu quyền khi lưu đổi giao diện sang quyền đọc phụ trợ trên cùng URL', async t => {
  const state = scenario();
  state.revokeOnWrite = true;
  const page = await session(t, state, '?roundId=' + OPEN_ROUND_ID);
  const title = state.rounds.get(OPEN_ROUND_ID).detail.title;
  const originalUrl = page.url();
  const detailUrl = base + '/' + OPEN_ROUND_ID;
  await entry(page, 'classDeadline').waitFor();
  const detailReads = () => state.reads.filter(url => url.pathname === detailUrl).length;
  const before = detailReads();
  let refreshes = 0;
  await page.route('**/api/ctsv/nen-tang/toi/quyen-han', route => {
    refreshes++;
    return route.fulfill({
      headers: { 'X-Authz-Revision': 'c3-u2' },
      json: {
        authzRevision: 'c3-u2', identity: { userId: '301', studentId: null, staffId: '501' },
        authFunctions: ['ctsv.access'], platformPermissions: [], contextualAreas: {}, degradedModules: [],
        managementPermissions: { DRL: [state.permission] },
      },
    });
  });
  await Promise.all([
    page.waitForResponse(response => new URL(response.url()).pathname === detailUrl + '/lich' && response.status() === 403),
    extendClassDeadline(page),
  ]);
  await entry(page, 'classDeadline').waitFor({ state: 'detached' });
  await page.getByRole('heading', { level: 1, name: title }).waitFor();
  assert.equal(page.url(), originalUrl);
  assert.ok(refreshes > 0);
  assert.ok(detailReads() > before, 'reload round under the reduced permissions');
  assert.deepEqual(await page.getByRole('tab').allTextContents(), ['Thông tin & Lịch', 'Hồ sơ bàn giao']);
  assert.equal(await page.locator('time, [name^="schedule."], input:read-write, textarea:read-write').count(), 0);
  assert.equal(await button(page, 'Tạo đợt').count(), 0);
  assert.equal(await button(page, 'Lưu thay đổi').count(), 0);
  assert.equal(await page.getByRole('link', { name: 'Xem biểu mẫu' }).count(), 0);
  assert.deepEqual(state.writes.map(w => [w.method, w.pathname]), [['PATCH', detailUrl + '/lich']]);
});

test('DRL-103 · phản hồi chậm của đợt cũ không đè lên đợt vừa chọn', { timeout: 30000 }, async t => {
  const state = scenario();
  const requested = Promise.withResolvers();
  const held = Promise.withResolvers();
  const settled = Promise.withResolvers();
  t.after(() => held.resolve());
  const respond = state.handleApi;
  state.handleApi = async (route, url) => {
    if (url.pathname !== base + '/' + OPEN_ROUND_ID || route.request().method() !== 'GET') return respond(route, url);
    requested.resolve();
    await held.promise;
    try {
      return await respond(route, url);
    } finally {
      settled.resolve();
    }
  };
  const page = await session(t, state);
  const first = state.rounds.get(OPEN_ROUND_ID).detail.title;
  const second = state.rounds.get(PUBLISHED_ROUND_ID).detail.title;
  await page.getByRole('link', { name: first }).click();
  await requested.promise;
  await page.getByRole('link', { name: 'Đợt đánh giá', exact: true }).click();
  await page.getByRole('link', { name: second }).click();
  await page.getByRole('heading', { level: 1, name: second }).waitFor();
  held.resolve();
  await settled.promise;
  await page.evaluate(() => new Promise(resolve => requestAnimationFrame(() => requestAnimationFrame(resolve))));
  assert.equal(new URL(page.url()).searchParams.get('roundId'), PUBLISHED_ROUND_ID);
  assert.equal(await page.getByRole('heading', { level: 1, name: first }).count(), 0);
  assert.equal(await page.locator('input[name="title"]').inputValue(), second);
  assert.equal(await entry(page, 'classDeadline').inputValue(), '20/12/2025 23:59');
  assert.equal(await button(page, 'Lưu thay đổi').count(), 0);
  assert.equal(state.writes.length, 0);
});

test('DRL-103 · sau khi lớp bắt đầu chỉ mở hạn cuối và giữ 3 mốc trước', async t => {
  const state = scenario();
  const round = state.rounds.get(OPEN_ROUND_ID).detail;
  round.schedule = state.rounds.get(DRAFT_ROUND_ID).detail.schedule;
  const page = await session(t, state, '?roundId=' + OPEN_ROUND_ID);
  await entry(page, 'classDeadline').waitFor();
  assert.deepEqual(await page.locator('[name^="schedule."]').evaluateAll(inputs => inputs.map(e => e.disabled || e.readOnly)),
    [true, true, true, false]);
  assert.equal(await button(page, 'Xóa đợt').count(), 0);
});

test('DRL-103 · quản lý xem biểu mẫu đã ghim của đợt công bố và không thể sửa lịch', async t => {
  const state = scenario();
  const page = await session(t, state, '?roundId=' + PUBLISHED_ROUND_ID);
  const link = page.getByRole('link', { name: 'Xem biểu mẫu' });
  assert.equal(await link.getAttribute('href'), '/quan-ly/drl/bieu-mau?formVersionId=41');
  assert.equal(await page.locator('input:read-write, textarea:read-write').count(), 0);
  assert.equal(await button(page, 'Lưu thay đổi').count(), 0);
  assert.equal(await button(page, 'Xóa đợt').count(), 0);
  assert.equal(state.writes.length, 0);
});

for (const permission of ['drl.round.read', 'drl.record.review']) {
  test(`DRL-103 · liên kết trực tiếp chỉ hiển thị phạm vi của ${permission}`, async t => {
    const state = scenario();
    state.permission = permission;
    const page = await session(t, state, '?mode=new');
    const title = state.rounds.get(OPEN_ROUND_ID).detail.title;
    await page.getByRole('link', { name: title }).waitFor();
    assert.equal(await button(page, 'Tạo đợt').count(), 0);
    assert.equal(await page.getByRole('dialog').count(), 0);
    await page.goto(harness.origin + path + '?roundId=' + OPEN_ROUND_ID + '&tab=phan-cong');
    await page.getByRole('heading', { name: title }).waitFor();
    assert.deepEqual(await page.getByRole('tab').allTextContents(),
      permission === 'drl.record.review' ? ['Thông tin & Lịch', 'Hồ sơ bàn giao'] : ['Thông tin & Lịch', 'Tiến độ công bố']);
    assert.equal(await page.locator('input:read-write, textarea:read-write').count(), 0);
    assert.equal(await page.getByRole('link', { name: 'Xem biểu mẫu' }).count(), 0);
    assert.equal(await button(page, 'Kiểm tra và mở đợt').count(), 0);
    assert.equal(state.reads.some(url => /han-tu-danh-gia|phan-cong|danh-sach-xet/.test(url.pathname)), false);
    if (permission === 'drl.record.review') assert.equal(await page.getByText(/2099/).count(), 0);
  });
}

test('DRL-114 · quản lý đợt không tự có quyền bàn giao qua liên kết trực tiếp', async t => {
  const state = scenario();
  const page = await session(t, state, '?roundId=' + OPEN_ROUND_ID + '&tab=ban-giao');
  await page.getByRole('tab', { name: 'Thông tin & Lịch' }).waitFor();
  assert.equal(await page.getByRole('tab', { name: 'Hồ sơ bàn giao' }).count(), 0);
  assert.equal(state.reads.some(url => url.pathname.endsWith('/lop')), false);
});

for (const viewport of VIEWPORTS) {
  test('DRL-114 · xác nhận lớp tại ' + viewport.width, async t => {
    const state = scenario();
    state.permission = 'drl.record.review';
    const fallback = state.handleApi;
    const list = base + '/' + OPEN_ROUND_ID + '/lop';
    const row = {
      roundId: OPEN_ROUND_ID, classRoundId: '9', classCode: '23A', className: 'Lớp 23A',
      facultySignedAt: '2026-12-22T10:00:00Z', confirmedAt: null, confirmerId: null, allowedActions: [],
    };
    const pdf = { documentId: '11', fileId: '21', fileName: 'signed.pdf', size: '1024', sha256: 'a'.repeat(64),
      pageCount: 1, contentType: 'application/pdf', allowedActions: ['viewAttachment', 'downloadPdf'] };
    let posts = 0;
    const lostResponse = viewport.width === 960;
    state.handleApi = async (route, url) => {
      if (url.pathname === list) return route.fulfill({ json: collection(url, [row]) });
      if (url.pathname === list + '/9/ho-so') {
        return route.fulfill({ json: { ...row, minutes: pdf, summary: { ...pdf, documentId: '12', fileId: '22' },
          signedCount: 5, expectedSignedCount: 5, allowedActions: row.confirmedAt ? [] : ['review'] } });
      }
      if (url.pathname === list + '/9/xac-nhan') {
        assert.equal(route.request().method(), 'POST');
        posts++;
        row.confirmedAt = '2026-12-23T10:00:00Z';
        row.confirmerId = '301';
        if (lostResponse) return problem(route, 503, 'DEPENDENCY_UNAVAILABLE');
        return route.fulfill({ json: { classRoundId: '9', confirmedAt: row.confirmedAt, confirmerId: '301', replayed: false } });
      }
      return fallback(route, url);
    };
    const page = await session(t, state, '?roundId=' + OPEN_ROUND_ID + '&tab=ban-giao', viewport);
    await button(page, 'Xem chi tiết').waitFor();
    await snapshot(page, 'review-list', viewport.width);
    await button(page, 'Xem chi tiết').click();
    const dialog = page.getByRole('dialog', { name: 'Hồ sơ lớp 23A' });
    await button(dialog, 'Xác nhận hồ sơ').waitFor();
    await snapshot(page, 'review-detail', viewport.width);
    await button(dialog, 'Xác nhận hồ sơ').click();
    if (lostResponse) {
      await dialog.getByText(/CTSV đã xác nhận lúc/).waitFor();
      assert.equal(await button(dialog, 'Xác nhận hồ sơ').count(), 0);
      await button(dialog, 'Đóng').click();
    }
    await page.getByRole('table').getByText(/2026/).waitFor();
    assert.equal(await page.getByText('Chờ xác nhận').count(), 0);
    assert.equal(posts, 1);
  });
}

for (const viewport of VIEWPORTS) {
  test('DRL-115 · đổi điểm về 0, chỉ đọc lại khi lỗi tại ' + viewport.width, async t => {
    const state = scenario();
    state.permission = 'drl.record.adjust';
    const fallback = state.handleApi;
    const prefix = base + '/' + OPEN_ROUND_ID;
    const meta = { roundId: OPEN_ROUND_ID };
    const row = { ...meta, classRoundId: '7', classCode: '23A', className: 'Lớp 23A',
      facultySignedAt: '2026-12-23T08:00:00Z', allowedActions: [] };
    const score = {
      classRoundId: '7', ballotId: '81', studentId: '19', studentCode: 'SV01', studentName: 'Sinh viên thử nghiệm',
      classTotal: '80.0', lockedClassTotal: '80.0', lockedClassScoreSource: 'LT_CHAM', classRating: 'Tốt', officeTotal: null,
      finalScore: '80.0', finalRating: 'Tốt', published: false, allowedActions: ['adjust', 'uploadDocument'],
    };
    const history = [];
    let uploads = 0;
    let writes = 0;
    let failedRead = false;
    state.handleApi = async (route, url) => {
      const path = url.pathname;
      if (path === prefix + '/lop-dieu-chinh') return route.fulfill({ json: collection(url, [row], [], meta) });
      if (path === prefix + '/lop/7/phieu') {
        if (viewport.width === 960 && writes && !failedRead) {
          failedRead = true;
          return problem(route, 503, 'DEPENDENCY_UNAVAILABLE');
        }
        return route.fulfill({ json: collection(url, [score], [], meta) });
      }
      if (path === prefix + '/lop/7/phieu/81/lich-su-dieu-chinh') {
        return route.fulfill({ json: collection(url, history, [], meta) });
      }
      if (path === prefix + '/lop/7/to-trinh') {
        uploads++;
        assert.match(route.request().headers()['content-type'], /^multipart\/form-data/);
        return route.fulfill({ json: { supportingFileId: '61', fileName: 'a.pdf', size: '4', contentType: 'application/pdf', sha256: 'a'.repeat(64) } });
      }
      if (path === prefix + '/lop/7/phieu/81/dieu-chinh') {
        writes++;
        assert.equal(route.request().method(), 'POST');
        assert.deepEqual(route.request().postDataJSON(), { officeTotal: viewport.width === 390 ? '0.04' : '0', reason: 'Theo tờ trình', supportingFileId: '61' });
        assert.ok(route.request().headers()['idempotency-key']);
        Object.assign(score, { officeTotal: '0.0', finalScore: '0.0', finalRating: 'Kém',
          allowedActions: ['adjust', 'correctAdjustment', 'uploadDocument'] });
        history.push({ adjustmentId: '1', adjustmentNumber: 1, previousScore: '80.0', finalScore: '0.0', finalRating: 'Kém',
          ballotId: '81', supportingFileId: '61', actorId: '4', reason: 'Theo tờ trình',
          adjustedAt: '2026-12-23T10:00:00Z', allowedActions: ['downloadPdf'] });
        return route.fulfill({ headers: { 'Idempotency-Replayed': 'false' }, json: history[0] });
      }
      return fallback(route, url);
    };
    const page = await session(t, state, '?roundId=' + OPEN_ROUND_ID + '&tab=dieu-chinh', viewport);
    await button(page, 'Xem điểm').click();
    assert.equal(await page.getByRole('tab', { name: 'Hồ sơ bàn giao' }).count(), 0);
    await button(page, 'Điều chỉnh').waitFor();
    await snapshot(page, 'adjustment-table', viewport.width);
    await button(page, 'Điều chỉnh').click();
    const dialog = page.getByRole('dialog');
    const total = dialog.getByLabel('Tổng điểm CTSV');
    await total.fill('79,95');
    await total.blur();
    assert.equal(await total.inputValue(), '80,0');
    await total.focus();
    assert.equal(await total.inputValue(), '79,95');
    await total.fill(viewport.width === 390 ? '0,04' : '0');
    await dialog.getByLabel('Lý do').fill('Theo tờ trình');
    assert.equal(await total.inputValue(), '0,0');
    await dialog.locator('input[type=file]').setInputFiles({ name: 'a.pdf', mimeType: 'application/pdf', buffer: Buffer.from('%PDF') });
    await snapshot(page, 'adjustment-dialog', viewport.width);
    await button(dialog, 'Lưu điều chỉnh').click();
    if (viewport.width === 960) await page.getByRole('button', { name: /Thử lại|Tải lại/ }).click();
    await page.getByText('0.0 · Kém', { exact: true }).waitFor();
    assert.equal(writes, 1);
    assert.equal(uploads, 1);
    assert.equal(state.reads.some(url => url.pathname === prefix + '/lop'), false);
  });
}

async function conflictSession(t, outcome) {
  const state = scenario();
  state.permission = 'drl.record.adjust';
  const fallback = state.handleApi;
  const prefix = base + '/' + OPEN_ROUND_ID;
  const meta = { roundId: OPEN_ROUND_ID };
  const classroom = { ...meta, classRoundId: '7', classCode: '23A', className: 'Lớp 23A',
    facultySignedAt: '2026-12-23T08:00:00Z', allowedActions: [] };
  const score = {
    classRoundId: '7', ballotId: '81', studentId: '19', studentCode: 'SV01', studentName: 'Sinh viên thử nghiệm',
    classTotal: '80.0', lockedClassTotal: '80.0', lockedClassScoreSource: 'LT_CHAM', classRating: 'Tốt',
    officeTotal: '79.0', finalScore: '79.0', finalRating: 'Khá', published: false,
    allowedActions: ['adjust', 'uploadDocument', 'correctAdjustment'],
  };
  let writes = 0;
  let failedRead = false;
  state.handleApi = async (route, url) => {
    const path = url.pathname;
    if (path === prefix + '/lop-dieu-chinh') return route.fulfill({ json: collection(url, [classroom], [], meta) });
    if (path === prefix + '/lop/7/phieu') {
      if (writes && outcome === 'revoked') return problem(route, 403, 'PERMISSION_DENIED');
      if (writes && !failedRead && outcome === 'published') {
        failedRead = true;
        return problem(route, 503, 'DEPENDENCY_UNAVAILABLE');
      }
      return route.fulfill({ json: collection(url, [score], [], meta) });
    }
    if (path === prefix + '/lop/7/phieu/81/lich-su-dieu-chinh') {
      return route.fulfill({ json: collection(url, [{
        adjustmentId: '1', adjustmentNumber: 1, previousScore: '80.0', finalScore: '79.0', finalRating: 'Khá',
        ballotId: '81', supportingFileId: '61', actorId: '4', reason: 'Tờ trình lần đầu',
        adjustedAt: '2026-12-23T10:00:00Z', allowedActions: ['downloadPdf'],
      }], [], meta) });
    }
    if (path === prefix + '/lop/7/phieu/81/dieu-chinh') {
      writes++;
      if (outcome === 'revoked') return problem(route, 403, 'PERMISSION_DENIED');
      if (outcome === 'published') {
        state.rounds.get(OPEN_ROUND_ID).detail.status = 'PUBLISHED';
        Object.assign(score, { published: true, allowedActions: [] });
      } else {
        Object.assign(score, { finalScore: '75.0', officeTotal: '75.0' });
      }
      return problem(route, 409, 'DRL_ADJUSTMENT_STATE_CONFLICT');
    }
    return fallback(route, url);
  };
  const page = await session(t, state, '?roundId=' + OPEN_ROUND_ID + '&tab=dieu-chinh', VIEWPORTS[0]);
  await button(page, 'Xem điểm').click();
  await button(page, 'Điều chỉnh').click();
  const dialog = page.getByRole('dialog');
  await dialog.getByLabel('Tổng điểm CTSV').fill('75');
  await dialog.getByLabel('Lý do', { exact: true }).fill('Theo tờ trình');
  await button(dialog, 'Dùng lại tờ trình này').click();
  await button(dialog, 'Lưu điều chỉnh').click();
  return { page, dialog, writes: () => writes };
}

test('DRL-115 · xung đột do công bố ở phiên khác chỉ cho đọc lại điểm và đợt', async t => {
  const { page, dialog, writes } = await conflictSession(t, 'published');
  const retry = dialog.getByRole('button', { name: /Thử lại|Tải lại|Thử đọc lại/ });
  await retry.waitFor({ timeout: 5000 });
  assert.equal(await dialog.getByRole('button', { name: 'Lưu điều chỉnh', disabled: false }).count(), 0);
  await retry.click();
  await dialog.getByText('Tờ trình lần đầu', { exact: true }).waitFor();
  assert.equal(await button(dialog, 'Lưu điều chỉnh').count(), 0);
  await button(dialog, 'Đóng').click();
  await page.getByText('Đã công bố', { exact: true }).waitFor();
  await button(page, 'Xem lịch sử').waitFor();
  assert.equal(await button(page, 'Điều chỉnh').count(), 0);
  assert.equal(await page.getByText('Chưa chính thức', { exact: true }).count(), 0);
  assert.equal(writes(), 1);
});

test('DRL-115 · xung đột điểm giữ nội dung đang nhập và đọc lại kết quả mới', async t => {
  const { page, dialog, writes } = await conflictSession(t, 'changed');
  await dialog.getByText(/Điểm cuối 75\.0/).waitFor();
  assert.equal(await dialog.getByRole('textbox', { name: 'Lý do', exact: true }).inputValue(), 'Theo tờ trình');
  await button(dialog, 'Đóng').click();
  await button(page, 'Điều chỉnh').click();
  await dialog.getByText(/Điểm cuối 75\.0/).waitFor();
  assert.equal(writes(), 1);
});

test('DRL-115 · thu hồi quyền khi lưu dọn cả phiếu và điểm của lớp', async t => {
  const { page, dialog, writes } = await conflictSession(t, 'revoked');
  await page.getByRole('heading', { name: 'Không đủ quyền truy cập' }).waitFor();
  assert.equal(await dialog.count(), 0);
  assert.equal(await page.getByText(/Sinh viên thử nghiệm/).count(), 0);
  await button(page, 'Chọn lớp khác').waitFor({ timeout: 3000 });
  assert.equal(writes(), 1);
});

for (const viewport of VIEWPORTS) {
  test('DRL-116 · công bố một lần tại ' + viewport.width, async t => {
    const state = scenario();
    state.permission = 'drl.round.approve';
    const fallback = state.handleApi;
    const prefix = base + '/' + OPEN_ROUND_ID + '/cong-bo';
    let writes = 0;
    state.handleApi = async (route, url) => {
      if (url.pathname === prefix + '/lop') {
        return route.fulfill({ json: collection(url, [{
          roundId: OPEN_ROUND_ID, classRoundId: '7', classCode: '23A', className: 'Lớp 23A',
          facultySignedAt: '2026-12-23T08:00:00Z', confirmedAt: '2026-12-23T09:00:00Z',
          confirmerId: '4', allowedActions: [],
        }]) });
      }
      if (url.pathname !== prefix) return fallback(route, url);
      if (route.request().method() === 'POST') {
        writes++;
        state.rounds.get(OPEN_ROUND_ID).detail.status = 'PUBLISHED';
        if (viewport.width === 960) return problem(route, 502, 'DEPENDENCY_UNAVAILABLE');
        return route.fulfill({ json: { roundId: OPEN_ROUND_ID, resultRevision: '0', published: true, allowedActions: [] } });
      }
      return route.fulfill({ json: { roundId: OPEN_ROUND_ID, published: !!writes, classCount: 1,
        sentCount: 1, signedCount: 1, confirmedCount: 1, facultyCount: 1, completedFacultyCount: 1,
        ballotCount: 2, validResultCount: 2, allowedActions: writes ? [] : ['publish'] } });
    };
    const page = await session(t, state, '?roundId=' + OPEN_ROUND_ID + '&tab=cong-bo', viewport);
    await button(page, 'Rà soát lớp 23A').waitFor();
    await snapshot(page, 'publication', viewport.width);
    await button(page, 'Công bố kết quả').click();
    await button(page, 'Xác nhận công bố').click();
    await page.getByText('Đã công bố kết quả toàn đợt.').waitFor();
    assert.equal(await button(page, 'Công bố kết quả').count(), 0);
    assert.equal(writes, 1);
  });
}

for (const viewport of VIEWPORTS) {
  test('DRL-117 · thống kê đã công bố và tiến độ chỉ đọc tại ' + viewport.width, async t => {
    const state = scenario();
    state.permission = 'drl.round.read';
    const fallback = state.handleApi;
    const terms = '/api/ctsv/drl/quan-ly/ket-qua/hoc-ky';
    const root = base + '/' + OPEN_ROUND_ID;
    const distribution = ['Kém', 'Yếu', 'Trung bình', 'Khá', 'Tốt', 'Xuất sắc'].map((label, index) => ({
      label, count: index === 0 || index === 3 ? 1 : 0, denominator: 2,
      percentage: index === 0 || index === 3 ? '50.0' : '0.0', roundingNote: 'HALF_UP một chữ số',
    }));
    state.handleApi = async (route, url) => {
      const path = url.pathname;
      if (path === terms) return route.fulfill({ json: collection(url, [{
        semesterId: '7', semesterCode: '2510', semesterName: 'Học kỳ 2510', allowedActions: [],
      }]) });
      if (path === terms + '/7') return route.fulfill({ json: collection(url, [{
        roundId: OPEN_ROUND_ID, classRoundId: '7', classCode: '23A', studentCode: 'SV01', studentName: 'Demo',
        studentId: '8', finalScore: '0.0', finalRating: 'Kém', published: true, allowedActions: [],
      }, {
        roundId: OPEN_ROUND_ID, classRoundId: '7', classCode: '23A', studentCode: 'SV02', studentName: 'Lịch sử',
        studentId: '10', finalScore: '71.5', finalRating: 'Khá', published: true, allowedActions: [],
      }], [], { semesterId: '7', distribution }) });
      if (path === root + '/cong-bo') return route.fulfill({ json: { roundId: OPEN_ROUND_ID, published: false,
        classCount: 1, sentCount: 0, signedCount: 0, confirmedCount: 0, facultyCount: 1, completedFacultyCount: 0,
        ballotCount: 2, validResultCount: 0, allowedActions: [] } });
      if (path === root + '/tien-do') {
        const totals = { studentCount: 2, selfConfirmedCount: 1, classScoredCount: 0, signedCount: 0, confirmedClassCount: 0 };
        return route.fulfill({ json: collection(url, [{ ...totals, roundId: OPEN_ROUND_ID, roundCode: 'TEST',
          facultyRoundId: '4', facultyName: 'Khoa thử nghiệm', classRoundId: '7', classCode: '23A',
          locked: false, submittedAt: null, facultySignedAt: null, confirmedAt: null, allowedActions: [],
        }], [], totals) });
      }
      return fallback(route, url);
    };
    const page = await session(t, state, '?roundId=' + OPEN_ROUND_ID + '&tab=cong-bo', viewport);
    await button(page, '23A').click();
    await button(page, 'Xóa bộ lọc').waitFor();
    assert.equal(await button(page, 'Xem điểm').count(), 0);
    assert.equal(await button(page, 'Công bố kết quả').count(), 0);
    await page.goto(harness.origin + '/quan-ly/drl/ket-qua');
    await page.getByText('SV01 · Demo').waitFor();
    const results = page.getByRole('table', { name: 'Kết quả rèn luyện' });
    assert.deepEqual(await results.getByRole('columnheader').allTextContents(), ['Sinh viên', 'Lớp', 'Điểm cuối', 'Xếp loại']);
    assert.deepEqual(await results.locator('tbody tr').first().locator('th, td').allTextContents(), ['SV01 · Demo', '23A', '0,0', 'Kém']);
    assert.deepEqual(await results.locator('tbody tr').last().locator('th, td').allTextContents(), ['SV02 · Lịch sử', '23A', '71,5', 'Khá']);
    assert.equal(await results.getByRole('button').count(), 0);
    assert.equal(await page.getByRole('table', { name: 'Phân bố xếp loại' }).locator('tbody tr').count(), 6);
    await snapshot(page, 'semester-results', viewport.width);
  });
}
