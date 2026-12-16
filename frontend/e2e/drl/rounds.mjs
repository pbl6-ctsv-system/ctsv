// From ctsv/frontend: node --test e2e/drl/rounds.mjs
// Chrome and Vite are real. All HTTP API responses use isolated fixtures.
import assert from 'node:assert/strict';
import { mkdir } from 'node:fs/promises';
import { before, after, test } from 'node:test';
import { chromium } from 'playwright-core';
import { createServer } from 'vite';
import { loginToOverview } from '../admin-browser.mjs';

const path = '/quan-ly/drl/dot';
const api = '/api/ctsv/drl/quan-ly/dot';
const formsApi = '/api/ctsv/drl/quan-ly/bieu-mau';
const output = '../target/drl-103-ui';
const desktop = { width: 1920, height: 1080 };
const roundId = '9007199254740993';
const roundCode = 'DRL-2520-A';
const secondId = '9007199254740995';
const createdId = '9007199254740997';
const ballotId = '9007199254740999';
const formVersionId = '9007199254741001';
const studentId = '9007199254741003';
const semesterId = '2520';
const profile = { username: 'cv.demo', accountId: '301', displayName: 'Cán bộ thử nghiệm', functions: [] };
const schedule = {
  selfStartAt: '2099-01-30T17:00:00.1234567Z',
  commonSelfDeadline: '2099-02-01T01:00:00.0000001Z',
  classStartAt: '2099-02-01T01:00:00.0000001Z',
  classDeadline: '2099-02-02T17:00:00.1234567Z',
};
const detail = {
  roundId, roundCode, title: 'Đánh giá học kỳ II', semesterId, formVersionId,
  status: 'OPEN', allowedActions: ['update'], schedule,
};
const second = {
  ...detail, roundId: secondId, roundCode: 'DRL-2520-B', title: 'Đánh giá bổ sung',
  status: 'PUBLISHED', allowedActions: [],
};
const studentName = 'Nguyễn Minh An';
const formCode = 'RL2120';
let server, origin, browser;

function readyGate() {
  let release;
  const promise = new Promise(resolve => { release = resolve; });
  return { promise, release };
}

before(async () => {
  await mkdir(output, { recursive: true });
  server = await createServer({
    configFile: false, cacheDir: output + '/vite',
    server: { host: '127.0.0.1', port: 0, hmr: false },
  });
  await server.listen();
  origin = 'http://127.0.0.1:' + server.httpServer.address().port;
  browser = await chromium.launch({ channel: 'chrome' });
});

after(async () => {
  await browser?.close();
  await server?.close();
});

const button = (scope, name) => scope.getByRole('button', { name, exact: true });
const input = (scope, name) => scope.locator(`[name="${name}"]`);
const roundLink = (page, name = detail.title) => page.getByRole('link', { name, exact: true });
const selectedRound = id => path + '?roundId=' + id;
const roundTag = revision => '"round-' + revision + '"';
const deadlineTag = revision => '"deadline-' + revision + '"';
const deadlineUrl = api + '/' + roundId + '/phieu/' + ballotId + '/han-tu-danh-gia';

function problem(route, status, errorCode, detail = 'Không thể hoàn tất yêu cầu.', authzAction = 'NONE') {
  return route.fulfill({ status, contentType: 'application/problem+json', json: {
    type: 'about:blank', title: 'Lỗi', status, detail, errorCode, errors: [], authzAction,
    traceId: 'tr-drl-synthetic', timestamp: '2026-12-16T00:00:00Z',
  } });
}

function collection(url, items, actions = [], roundId) {
  const number = Number(url.searchParams.get('page') ?? '0');
  const size = Number(url.searchParams.get('size') ?? '20');
  return {
    items: items.slice(number * size, (number + 1) * size), allowedActions: actions,
    page: { number, size, totalElements: items.length, totalPages: Math.ceil(items.length / size) },
    meta: { moduleCode: 'DRL', scope: 'QUAN_LY', ...(roundId ? { roundId } : {}) },
  };
}

function testApi(grants, options) {
  let rounds = [structuredClone(detail), structuredClone(second)];
  const writes = [];
  let firstCreate = null;
  let conflict = options.scheduleConflict;
  let failedReadback = false;
  let listReadFailed = false;
  let dropped = options.dropCreateResponse;
  let roundVersion = 1;
  let deadlineVersion = 1;
  let extension = null;
  let lockedAt = null;

  function deadline(attachName) {
    const window = rounds.find(row => row.roundId === roundId).schedule;
    return {
      roundId, ballotId, studentId, classRoundId: '21', selfConfirmed: false, classLockedAt: lockedAt,
      commonSelfDeadline: window.commonSelfDeadline, classDeadline: window.classDeadline,
      extendedSelfDeadline: extension, effectiveSelfDeadline: extension ?? window.commonSelfDeadline,
      allowedActions: lockedAt === null && grants().includes('drl.round.manage')
        ? (extension === null ? ['grantDeadline'] : ['updateDeadline', 'revokeDeadline']) : [],
      ...(attachName ? { studentCode: '103012345', studentName } : {}),
    };
  }

  async function respond(route, url) {
    const manage = grants().includes('drl.round.manage');
    const full = manage || grants().includes('drl.round.read');
    const pathName = url.pathname;
    const request = route.request();
    const method = request.method();
    if (method === 'GET' && pathName === api) {
      if (options.failListAfterPatch && roundVersion > 1 && !listReadFailed) {
        listReadFailed = true;
        return problem(route, 503, 'DEPENDENCY_UNAVAILABLE', 'Tạm thời chưa đọc được danh sách đợt.');
      }
      const status = url.searchParams.get('status');
      const semester = url.searchParams.get('semesterId');
      const rows = rounds.filter(round => (!status || round.status === status) &&
        (!semester || round.semesterId === semester));
      const items = rows.map(({ schedule, ...round }) => ({
        ...round, allowedActions: manage ? round.allowedActions : [],
      }));
      return route.fulfill({ json: collection(url, items, manage ? ['create'] : []) });
    }
    if (method === 'GET' && pathName === api + '/hoc-ky') {
      if (!manage) return problem(route, 403, 'PERMISSION_DENIED');
      const semesters = [{ semesterId, semesterCode: '2520', semesterName: 'Học kỳ II · 2025–2026', allowedActions: [] }];
      const keyword = url.searchParams.get('keyword');
      const matches = semesters.filter(row => !keyword || row.semesterCode.includes(keyword));
      return route.fulfill({ json: collection(url, matches) });
    }
    if (method === 'GET' && pathName === formsApi) {
      if (!manage) return problem(route, 403, 'PERMISSION_DENIED');
      const forms = [{
        formVersionId, formCode, title: 'Mẫu điểm rèn luyện chuẩn', maxScore: '100.00',
        formVersion: 1, baseFormVersionId: null, allowedActions: ['adjust'],
      }];
      const code = url.searchParams.get('formCode');
      return route.fulfill({ json: collection(url, forms.filter(row => !code || row.formCode === code), ['create']) });
    }
    if (method === 'GET' && pathName === api + '/' + roundId + '/han-tu-danh-gia') {
      if (!manage) return problem(route, 403, 'PERMISSION_DENIED');
      const row = deadline(true);
      const ballot = url.searchParams.get('studentId');
      const classroom = url.searchParams.get('classRoundId');
      return route.fulfill({ json: collection(url,
        (!ballot || ballot === row.studentId) && (!classroom || classroom === row.classRoundId) ? [row] : [],
        [], roundId) });
    }
    if (method === 'GET' && pathName === deadlineUrl) {
      if (!manage) return problem(route, 403, 'PERMISSION_DENIED');
      return route.fulfill({ headers: lockedAt ? {} : { ETag: deadlineTag(deadlineVersion) }, json: deadline(false) });
    }
    const id = pathName.slice(api.length + 1);
    const row = rounds.find(round => round.roundId === id);
    if (method === 'GET' && row) {
      if (id === roundId && options.failFirstConflictRead && roundVersion === 2 && !failedReadback) {
        failedReadback = true;
        return problem(route, 503, 'DEPENDENCY_UNAVAILABLE', 'Tạm thời chưa đọc được lịch hiện hành.');
      }
      if (id === roundId && options.holdRound) {
        options.roundRequested?.release();
        await options.holdRound.promise;
      }
      const { schedule, ...meta } = row;
      const writable = manage && row.status !== 'PUBLISHED';
      return route.fulfill({
        headers: writable ? { ETag: roundTag(roundVersion) } : {},
        json: { ...meta, ...(full ? { schedule } : {}), allowedActions: writable ? ['update'] : [] },
      });
    }
    if (!manage) return problem(route, 403, 'PERMISSION_DENIED');
    if (method === 'POST' && pathName === api) {
      const body = request.postDataJSON();
      const key = request.headers()['idempotency-key'];
      writes.push({ method, path: pathName, key, body });
      if (firstCreate && (firstCreate.key !== key || JSON.stringify(firstCreate.body) !== JSON.stringify(body))) {
        return problem(route, 409, 'IDEMPOTENCY_KEY_REUSED');
      }
      const replayed = firstCreate !== null;
      if (!firstCreate) {
        firstCreate = { key, body };
        rounds = [{
          roundId: createdId, roundCode: body.roundCode, title: body.title, semesterId: body.semesterId,
          formVersionId: body.formVersionId, status: 'DRAFT', allowedActions: ['update'], schedule: body.schedule,
        }, ...rounds];
      }
      if (dropped) {
        dropped = false;
        return route.abort('connectionreset');
      }
      return route.fulfill({ status: 201, json: { roundId: createdId },
        headers: { Location: api + '/' + createdId, 'Idempotency-Replayed': String(replayed) } });
    }
    if (method === 'PATCH' && pathName === api + '/' + roundId + '/lich') {
      const body = request.postDataJSON();
      const tag = request.headers()['if-match'];
      const entry = rounds.find(round => round.roundId === roundId);
      writes.push({ method, path: pathName, tag, body });
      if (options.revokeWrite) {
        options.revokeWrite();
        return problem(route, 403, 'PERMISSION_REVOKED_OR_CHANGED',
          'Bạn không còn quyền chỉnh lịch đợt này.', 'RELOAD_CAPABILITIES');
      }
      if (conflict) {
        conflict = false;
        entry.schedule.classDeadline = '2099-02-02T17:00:00.1234568Z';
        roundVersion++;
      }
      if (tag !== roundTag(roundVersion)) {
        return problem(route, 412, 'ETAG_MISMATCH', 'Hãy tải lại đối tượng trước khi thực hiện thao tác.');
      }
      entry.schedule = body.schedule;
      return route.fulfill({ headers: { ETag: roundTag(++roundVersion) }, json: entry });
    }
    if (method === 'PATCH' && pathName === deadlineUrl) {
      const body = request.postDataJSON();
      const tag = request.headers()['if-match'];
      writes.push({ method, path: pathName, tag, body });
      if (options.closeClassOnDeadlineWrite && lockedAt === null) {
        lockedAt = '2099-02-02T01:00:00.1234567Z';
        return problem(route, 412, 'ETAG_MISMATCH');
      }
      if (tag !== deadlineTag(deadlineVersion)) return problem(route, 412, 'ETAG_MISMATCH');
      extension = body.extendedSelfDeadline;
      return route.fulfill({ headers: { ETag: deadlineTag(++deadlineVersion) }, json: deadline(false) });
    }
    return problem(route, 404, 'RESOURCE_NOT_FOUND');
  }

  return { respond, writes };
}

async function session(t, { viewport = desktop, permissions = ['drl.round.manage', 'drl.round.read'], ...options } = {}) {
  const context = await browser.newContext({ viewport, serviceWorkers: 'block', timezoneId: 'America/Los_Angeles' });
  const page = await context.newPage();
  const errors = [];
  const calls = [];
  let activePermissions = permissions;
  let revision = 'c3-u1';
  let bootstraps = 0;
  const { respond, writes } = testApi(() => activePermissions, {
    ...options, revokeWrite: options.revokeToAuxiliary ? () => {
      activePermissions = ['drl.record.review'];
      revision = 'c3-u2';
    } : undefined,
  });
  t.after(async () => {
    if (!t.passed) {
      const slug = t.name.normalize('NFD').replace(/\p{Diacritic}/gu, '').replace(/[^A-Za-z0-9]+/g, '-');
      await page.screenshot({ path: output + '/failure-' + slug + '.png' }).catch(() => {});
    }
    await context.close();
    assert.deepEqual(errors, []);
  });
  page.setDefaultTimeout(6000);
  page.on('pageerror', error => errors.push(error.message));
  await context.route('**/*', async route => {
    const url = new URL(route.request().url());
    if (url.origin !== origin) return route.abort();
    if (!url.pathname.startsWith('/api/')) return route.continue();
    switch (url.pathname) {
      case '/api/xac-thuc/dang-nhap':
      case '/api/xac-thuc/lam-moi-token':
        return route.fulfill({ json: { accessToken: 'synthetic', expiresIn: 900, accountId: profile.accountId } });
      case '/api/xac-thuc/toi':
        return route.fulfill({ json: profile });
      case '/api/ctsv/nen-tang/toi/quyen-han':
        bootstraps++;
        return route.fulfill({ headers: { 'X-Authz-Revision': revision }, json: {
          authzRevision: revision, identity: { userId: profile.accountId, studentId: null, staffId: '501' },
          authFunctions: ['ctsv.access'], platformPermissions: [], contextualAreas: {}, degradedModules: [],
          managementPermissions: { DRL: activePermissions },
        } });
    }
    calls.push({ path: url.pathname, search: url.search, method: route.request().method() });
    try {
      return await respond(route, url);
    } catch (error) {
      // The real UI aborts reads on navigation. The stub should stop with that request.
      if (!/Target page|Route is already handled|Request is already handled|Invalid InterceptionId/i.test(error.message)) {
        throw error;
      }
    } finally {
      if (url.pathname === api + '/' + roundId && route.request().method() === 'GET') {
        options.roundSettled?.release();
      }
    }
  });
  await loginToOverview(page, origin, profile);
  return { page, calls, writes, bootstrapCount: () => bootstraps };
}

test('DRL-103 · chuyên viên mở danh sách đợt từ menu', async t => {
  const { page, calls } = await session(t);
  const nav = page.getByRole('navigation', { name: 'Chức năng CTSV' });
  const toggle = button(nav, 'Điểm rèn luyện');
  if (await toggle.getAttribute('aria-expanded') === 'false') await toggle.click();
  await nav.locator(`a[href="${path}"]`).click();
  await page.getByRole('heading', { name: 'Đợt đánh giá ĐRL', exact: true }).waitFor();
  await page.getByText(roundCode, { exact: true }).waitFor();
  assert.ok(calls.some(call => call.path === api));
});

async function openRound(page, id = roundId, title = detail.title) {
  await page.goto(origin + selectedRound(id));
  const panel = page.getByLabel('Chi tiết đợt đánh giá', { exact: true });
  await panel.getByText(title, { exact: true }).waitFor();
  return panel;
}

async function chooseOption(page, label, choice) {
  const picker = page.getByLabel(label, { exact: true });
  await picker.locator(`option[value="${choice}"]`).waitFor({ state: 'attached' });
  await picker.selectOption(choice);
}

test('DRL-103 · tạo đợt xác nhận lại với cùng key và dữ liệu khi mất phản hồi', async t => {
  const { page, writes } = await session(t, { dropCreateResponse: true });
  await page.goto(origin + path);
  await button(page, 'Tạo đợt').click();
  await button(page, 'Kiểm tra và tạo').click();
  const code = page.getByLabel('Mã đợt', { exact: true });
  const titleField = page.getByLabel('Tên đợt', { exact: true });
  await page.waitForFunction(() => document.activeElement?.getAttribute('name') === 'roundCode');
  assert.equal(await code.getAttribute('aria-invalid'), 'true');
  assert.equal(await titleField.getAttribute('aria-invalid'), 'true');
  await code.pressSequentially('DRL-2520-NEW');
  assert.equal(await code.inputValue(), 'DRL-2520-NEW');
  assert.equal(await code.evaluate(control => control === document.activeElement), true);
  assert.equal(await titleField.getAttribute('aria-invalid'), 'true');
  const title = 'Đánh giá học kỳ mới';
  await titleField.fill(title);
  await chooseOption(page, 'Học kỳ', semesterId);
  await chooseOption(page, 'Biểu mẫu tiêu chí', formVersionId);
  await input(page, 'schedule.selfStartAt').fill('2099-01-31T00:00');
  await input(page, 'schedule.commonSelfDeadline').fill('2099-02-01T08:00');
  await input(page, 'schedule.classStartAt').fill('2099-02-01T08:00');
  await input(page, 'schedule.classDeadline').fill('2099-02-03T00:00');
  await button(page, 'Kiểm tra và tạo').click();
  await button(page, 'Xác nhận tạo').click();

  const retry = button(page, 'Xác nhận lại');
  await retry.waitFor();
  assert.equal(writes.length, 1);
  assert.equal(await page.getByLabel('Tên đợt', { exact: true }).inputValue(), title);
  assert.match(writes[0].key, /^[\da-f]{8}-[\da-f]{4}-4[\da-f]{3}-[89ab][\da-f]{3}-[\da-f]{12}$/);
  assert.equal(writes[0].body.formVersionId, formVersionId);
  assert.equal(writes[0].body.semesterId, semesterId);
  assert.equal(Date.parse(writes[0].body.schedule.selfStartAt), Date.parse('2099-01-30T17:00:00Z'));
  assert.equal(writes[0].body.schedule.commonSelfDeadline, writes[0].body.schedule.classStartAt);

  await retry.click();
  await page.waitForURL(url => url.searchParams.get('roundId') === createdId);
  await roundLink(page, title).waitFor();
  assert.equal(writes.length, 2);
  assert.deepEqual(writes[1], writes[0]);
});

test('DRL-103 · lịch xung đột giữ draft, đọc phiên bản mới rồi mới cho gửi lại', async t => {
  const { page, writes, calls } = await session(t, { scheduleConflict: true, failFirstConflictRead: true });
  const panel = await openRound(page);
  const firstTime = panel.locator(`time[datetime="${schedule.selfStartAt}"]`);
  assert.match(await firstTime.innerText(), /00:00:00.*31\/0?1\/2099/);
  await button(panel, 'Chỉnh lịch').click();
  const classEnd = input(page, 'schedule.classDeadline');
  const reason = page.getByLabel('Lý do', { exact: true });
  const proposedEnd = '2099-02-06T09:15';
  await classEnd.fill(proposedEnd);
  await reason.fill('Điều chỉnh theo kế hoạch học kỳ');
  await button(page, 'Lưu lịch').click();
  const reload = button(page, 'Đọc lại dữ liệu');
  await reload.waitFor();
  assert.equal(writes.length, 1);
  assert.equal(writes[0].tag, roundTag(1));
  assert.equal(await classEnd.inputValue(), proposedEnd);
  assert.equal(await reason.inputValue(), 'Điều chỉnh theo kế hoạch học kỳ');
  assert.equal(writes[0].body.schedule.selfStartAt, schedule.selfStartAt);
  assert.equal(writes[0].body.schedule.commonSelfDeadline, schedule.commonSelfDeadline);
  assert.equal(writes[0].body.schedule.classStartAt, schedule.classStartAt);
  assert.equal(Date.parse(writes[0].body.schedule.classDeadline), Date.parse('2099-02-06T02:15:00Z'));
  const detailsReads = () => calls.filter(call => call.path === api + '/' + roundId && call.method === 'GET');
  const beforeReload = detailsReads().length;
  await Promise.all([
    page.waitForResponse(response => response.url().endsWith(api + '/' + roundId) && response.status() === 503),
    reload.click(),
  ]);
  assert.equal(writes.length, 1);
  assert.equal(await classEnd.inputValue(), proposedEnd);
  await reload.click();
  const accept = button(page, 'Dùng phiên bản mới');
  await accept.waitFor();
  await page.getByText(/1234568/).waitFor();
  assert.ok(detailsReads().length > beforeReload);
  assert.equal(writes.length, 1);
  assert.equal(await classEnd.inputValue(), proposedEnd);
  await accept.click();
  assert.equal(writes.length, 1);
  assert.equal(await reason.inputValue(), 'Điều chỉnh theo kế hoạch học kỳ');
  await button(page, 'Lưu lịch').click();
  await button(panel, 'Chỉnh lịch').waitFor();
  assert.equal(writes.length, 2);
  assert.equal(writes[1].tag, roundTag(2));
  assert.deepEqual(writes[1].body, writes[0].body);
});

test('DRL-103 · trên mobile lỗi đọc lại sau lưu có nút thử lại trong ngăn và không gửi PATCH lại', async t => {
  const { page, writes, calls } = await session(t, {
    viewport: { width: 390, height: 844 }, failListAfterPatch: true,
  });
  const panel = await openRound(page);
  await button(panel, 'Chỉnh lịch').click();
  await input(page, 'schedule.classDeadline').fill('2099-02-09T09:30');
  await page.getByLabel('Lý do', { exact: true }).fill('Cập nhật lịch vào buổi sáng');
  await button(page, 'Lưu lịch').click();
  await panel.getByText('Đã lưu lịch đánh giá. Chưa tải được dữ liệu mới.', { exact: true }).waitFor();
  const listReads = () => calls.filter(call => call.path === api && call.method === 'GET').length;
  const before = listReads();
  await button(panel, 'Tải lại').click();
  await panel.getByText('Đã lưu lịch đánh giá.', { exact: true }).waitFor();
  assert.ok(listReads() > before);
  assert.equal(writes.length, 1);
});

test('DRL-103 · cấp, sửa và hủy hạn cá nhân với ETag của đúng phiếu', async t => {
  const { page, writes } = await session(t);
  const panel = await openRound(page);
  await panel.getByRole('link', { name: 'Hạn tự đánh giá', exact: true }).click();
  await page.getByRole('link', { name: studentName, exact: true }).click();
  const ballot = page.getByLabel('Chi tiết hạn tự đánh giá', { exact: true });

  await button(ballot, 'Cấp hạn').click();
  await input(page, 'extendedSelfDeadline').fill('2099-02-02T08:00');
  await page.getByLabel('Lý do', { exact: true }).fill('Sinh viên bổ sung minh chứng');
  await button(page, 'Lưu hạn').click();
  await button(ballot, 'Sửa hạn').click();
  await input(page, 'extendedSelfDeadline').fill('2099-02-02T07:30');
  await page.getByLabel('Lý do', { exact: true }).fill('Cập nhật giờ nhận minh chứng');
  await button(page, 'Lưu hạn').click();
  await button(ballot, 'Hủy hạn').click();
  await page.getByLabel('Lý do', { exact: true }).fill('Đã hoàn tất trước hạn chung');
  await button(page, 'Xác nhận hủy hạn').click();
  await button(ballot, 'Cấp hạn').waitFor();

  assert.deepEqual(writes.map(write => [write.path, write.tag]), [
    [deadlineUrl, deadlineTag(1)], [deadlineUrl, deadlineTag(2)], [deadlineUrl, deadlineTag(3)],
  ]);
  assert.equal(Date.parse(writes[0].body.extendedSelfDeadline), Date.parse('2099-02-02T01:00:00Z'));
  assert.equal(Date.parse(writes[1].body.extendedSelfDeadline), Date.parse('2099-02-02T00:30:00Z'));
  assert.deepEqual(writes[2].body, { extendedSelfDeadline: null, reason: 'Đã hoàn tất trước hạn chung' });
});

test('DRL-103 · quyền đọc phụ trợ chỉ xem metadata, URL trái quyền bị chặn', async t => {
  const allowed = await session(t, { permissions: ['drl.record.review'] });
  const panel = await openRound(allowed.page);
  assert.equal(await button(allowed.page, 'Tạo đợt').count(), 0);
  assert.equal(await button(panel, 'Chỉnh lịch').count(), 0);
  assert.equal(await panel.getByRole('link', { name: 'Hạn tự đánh giá', exact: true }).count(), 0);
  assert.equal(await panel.getByRole('heading', { name: 'Lịch đánh giá', exact: true }).count(), 0);
  assert.equal(allowed.writes.length, 0);

  const denied = await session(t, { permissions: ['drl.signing.reconcile'] });
  assert.equal(await denied.page.locator(`a[href="${path}"]`).count(), 0);
  await denied.page.goto(origin + selectedRound(roundId));
  await denied.page.getByRole('heading', { name: 'Không có quyền truy cập' }).waitFor();
  assert.equal(denied.calls.filter(call => call.path.startsWith(api)).length, 0);
});

test('DRL-103 · đọc lại hạn sau xung đột giữ bản nhập và nêu lý do lớp đã chốt', async t => {
  const { page, writes, calls } = await session(t, { closeClassOnDeadlineWrite: true });
  const panel = await openRound(page);
  await panel.getByRole('link', { name: 'Hạn tự đánh giá', exact: true }).click();
  await page.getByRole('link', { name: studentName, exact: true }).click();
  const ballot = page.getByLabel('Chi tiết hạn tự đánh giá', { exact: true });
  await button(ballot, 'Cấp hạn').click();
  await input(page, 'extendedSelfDeadline').fill('2099-02-02T08:00');
  const reason = page.getByLabel('Lý do', { exact: true });
  await reason.fill('Sinh viên bổ sung minh chứng');
  await button(page, 'Lưu hạn').click();
  const reads = () => calls.filter(call => call.method === 'GET' && call.path === deadlineUrl).length;
  const before = reads();
  await button(ballot, 'Đọc lại dữ liệu').click();
  await ballot.getByText('Lớp đã chốt điểm. Hạn cá nhân chỉ cho phép xem.', { exact: true }).waitFor();
  assert.ok(reads() > before);
  assert.equal(await reason.inputValue(), 'Sinh viên bổ sung minh chứng');
  assert.equal(await input(page, 'extendedSelfDeadline').inputValue(), '2099-02-02T08:00');
  assert.equal(await button(page, 'Lưu hạn').count(), 0);
  assert.equal(await button(page, 'Dùng phiên bản mới').count(), 0);
  assert.equal(writes.length, 1);
});

test('DRL-103 · thu quyền khi lưu đổi giao diện sang quyền đọc phụ trợ trên cùng URL', async t => {
  const { page, writes, bootstrapCount } = await session(t, { revokeToAuxiliary: true });
  const panel = await openRound(page);
  const before = bootstrapCount();
  await button(panel, 'Chỉnh lịch').click();
  await input(page, 'schedule.classDeadline').fill('2099-02-08T09:30');
  await page.getByLabel('Lý do', { exact: true }).fill('Cập nhật hạn chấm sau rà soát');
  await button(page, 'Lưu lịch').click();
  await panel.getByText('Quyền hiện tại cho phép xem thông tin đợt.', { exact: true }).waitFor();
  assert.equal(new URL(page.url()).searchParams.get('roundId'), roundId);
  assert.equal(writes.length, 1);
  assert.ok(bootstrapCount() > before);
  assert.equal(await panel.locator('time').count(), 0);
  assert.equal(await button(page, 'Tạo đợt').count(), 0);
  assert.equal(await button(panel, 'Chỉnh lịch').count(), 0);
  assert.equal(await panel.getByRole('link', { name: 'Hạn tự đánh giá', exact: true }).count(), 0);
});

test('DRL-103 · phản hồi chậm của đợt cũ không đè lên đợt vừa chọn', { timeout: 15000 }, async t => {
  const holdRound = readyGate();
  const roundRequested = readyGate();
  const roundSettled = readyGate();
  t.after(holdRound.release);
  const { page } = await session(t, { holdRound, roundRequested, roundSettled });
  await page.goto(origin + path);
  await roundLink(page).click();
  await roundRequested.promise;
  await roundLink(page, second.title).click();
  const panel = page.getByLabel('Chi tiết đợt đánh giá', { exact: true });
  await panel.getByText(second.title, { exact: true }).waitFor();
  holdRound.release();
  await roundSettled.promise;
  await page.evaluate(() => new Promise(resolve => requestAnimationFrame(() => requestAnimationFrame(resolve))));
  assert.equal(new URL(page.url()).searchParams.get('roundId'), secondId);
  assert.equal(await panel.getByText(detail.title, { exact: true }).count(), 0);
  assert.equal(await button(panel, 'Chỉnh lịch').count(), 0);
});

for (const viewport of [desktop, { width: 960, height: 540 }, { width: 390, height: 844 }]) {
  test(`DRL-103 · giao diện ${viewport.width} × ${viewport.height} không tràn ngang`, async t => {
    const { page } = await session(t, { viewport });
    await page.goto(origin + path);
    await roundLink(page).waitFor();
    const width = () => page.evaluate(() => document.documentElement.scrollWidth - window.innerWidth);
    assert.equal(await width(), 0);
    const size = viewport.width + 'x' + viewport.height;
    await page.screenshot({ path: output + '/round-list-' + size + '.png' });
    await roundLink(page).click();
    const panel = page.getByLabel('Chi tiết đợt đánh giá', { exact: true });
    await button(panel, 'Chỉnh lịch').waitFor();
    assert.equal(await width(), 0);
    await page.screenshot({ path: output + '/round-detail-' + size + '.png' });
    await button(panel, 'Chỉnh lịch').click();
    await input(page, 'schedule.classDeadline').waitFor();
    assert.equal(await width(), 0);
    await page.screenshot({ path: output + '/round-schedule-' + size + '.png' });
  });
}
