// From ctsv/frontend: node --test e2e/drl/rounds.mjs
// Chrome and Vite are real. All HTTP API responses use isolated fixtures.
import assert from 'node:assert/strict';
import { after, before, test } from 'node:test';
import {
  DEFAULT_PROFILE, DESKTOP, MOBILE, VIEWPORTS, assertCleanViewport, assertNoA11yViolations,
  button, collection, openDrlSession, problem, startDrlBrowser,
} from './drl-browser.mjs';

const path = '/quan-ly/drl/dot';
const api = '/api/ctsv/drl/quan-ly/dot';
const formsApi = '/api/ctsv/drl/quan-ly/bieu-mau';
const output = '../target/drl-103-ui';
const roundId = '9007199254740993';
const roundCode = 'DRL-2520-A';
const secondId = '9007199254740995';
const createdId = '9007199254740997';
const ballotId = '9007199254740999';
const formVersionId = '9007199254741001';
const studentId = '9007199254741003';
const semesterId = '2520';
const previousSemesterId = '2510';
const formCode = 'RL2120';
const formTitle = 'Mẫu điểm rèn luyện chuẩn';
const studentName = 'Nguyễn Minh An';
const semesters = [
  { semesterId, semesterCode: '2520', semesterName: 'Học kỳ II · 2025–2026', allowedActions: [] },
  { semesterId: previousSemesterId, semesterCode: '2510', semesterName: 'Học kỳ I · 2025–2026', allowedActions: [] },
];
const schedule = {
  selfStartAt: '2099-01-30T17:00:00.1234567Z',
  commonSelfDeadline: '2099-02-01T01:00:00.0000001Z',
  classStartAt: '2099-02-01T01:00:00.0000001Z',
  classDeadline: '2099-02-02T17:00:00.1234567Z',
};
const detail = {
  roundId, roundCode, title: 'Đánh giá học kỳ II',
  semesterId, semesterCode: '2520', semesterName: 'Học kỳ II · 2025–2026',
  formVersionId, formCode, formVersion: 1, formTitle,
  status: 'OPEN', allowedActions: ['update'], schedule,
};
const second = {
  ...detail, roundId: secondId, roundCode: 'DRL-2520-B', title: 'Đánh giá bổ sung',
  semesterId: previousSemesterId, semesterCode: '2510', semesterName: 'Học kỳ I · 2025–2026',
  status: 'PUBLISHED', allowedActions: [],
};
let harness, origin, browser;

function readyGate() {
  let release;
  const promise = new Promise(resolve => { release = resolve; });
  return { promise, release };
}

before(async () => {
  harness = await startDrlBrowser(output);
  ({ origin, browser } = harness);
});

after(async () => {
  await harness?.close();
});

const input = (scope, name) => scope.locator(`[name="${name}"]`);
const roundLink = (page, name = detail.title) => page.getByRole('link', { name, exact: true });
const selectedRound = id => path + '?roundId=' + id;
const roundTag = revision => '"round-' + revision + '"';
const deadlineTag = revision => '"deadline-' + revision + '"';
const deadlineUrl = api + '/' + roundId + '/phieu/' + ballotId + '/han-tu-danh-gia';

function assignmentsOverview(targetRound) {
  const status = targetRound.status;
  const actions = status === 'PUBLISHED' ? [] : [status === 'DRAFT' ? 'update' : 'reassign'];
  const person = (id, code, name) => ({ id, code, name, allowedActions: [] });
  const pos = assigned => ({ assigned, suggested: null, issue: null, blockedBy: null, allowedActions: actions });
  return {
    roundId: targetRound.roundId,
    status,
    ballotCount: 2,
    facultyScopes: [{
      roundId: targetRound.roundId, status, facultyRoundId: '31', facultyId: '9',
      name: 'Công nghệ thông tin', representative: pos(person('803', 'TK104', 'Trần Anh Tú')),
      allowedActions: actions,
    }],
    classScopes: [
      {
        roundId: targetRound.roundId, status, facultyRoundId: '31', classRoundId: '21',
        evaluationClassId: '42', name: '23T ghép', ballotCount: 1,
        advisorConfirmed: false, advisorConfirmedAt: null,
        leader: pos(person('801', '102230001', 'Đinh Quỳnh An')),
        advisor: pos(person('802', 'GV201', 'Đào Văn Hùng')),
        allowedActions: actions,
      },
      {
        roundId: targetRound.roundId, status, facultyRoundId: '31', classRoundId: '22',
        evaluationClassId: '43', name: '23T2', ballotCount: 1,
        advisorConfirmed: false, advisorConfirmedAt: null,
        leader: pos(person('804', '102230002', 'Hồ Quốc Thắng')),
        advisor: pos(person('805', 'GV202', 'Lý Ngọc Mai')),
        allowedActions: actions,
      },
    ],
    allowedActions: status === 'DRAFT' ? ['open'] : [],
  };
}

function testApi(grants, options) {
  let rounds = options.rounds ? structuredClone(options.rounds) : [structuredClone(detail), structuredClone(second)];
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
  const failedReads = new Set(options.failOnce ?? []);

  function deadline() {
    const window = rounds.find(row => row.roundId === roundId).schedule;
    return {
      roundId, ballotId, studentId, classRoundId: '21',
      evaluationClassId: '42', evaluationClassName: '23T ghép',
      studentCode: '103012345', studentName,
      selfConfirmed: false, classLockedAt: lockedAt,
      commonSelfDeadline: window.commonSelfDeadline, classDeadline: window.classDeadline,
      extendedSelfDeadline: extension, effectiveSelfDeadline: extension ?? window.commonSelfDeadline,
      allowedActions: lockedAt === null && grants().includes('drl.round.manage')
        ? (extension === null ? ['grantDeadline'] : ['updateDeadline', 'revokeDeadline']) : [],
    };
  }

  async function respond(route, url) {
    const manage = grants().includes('drl.round.manage');
    const full = manage || grants().includes('drl.round.read');
    const pathName = url.pathname;
    const request = route.request();
    const method = request.method();
    if (method === 'GET' && failedReads.delete(pathName)) {
      return problem(route, 503, 'DEPENDENCY_UNAVAILABLE');
    }
    if (method === 'GET' && pathName === api) {
      if (options.failListAfterPatch && roundVersion > 1 && !listReadFailed) {
        listReadFailed = true;
        return problem(route, 503, 'DEPENDENCY_UNAVAILABLE', 'Tạm thời chưa đọc được danh sách đợt.');
      }
      const status = url.searchParams.get('status');
      const semester = url.searchParams.get('semesterId');
      const rows = rounds.filter(round => (!status || round.status === status) &&
        (!semester || round.semesterId === semester));
      const items = rows.map(({ schedule: _s, ...round }) => ({
        ...round, allowedActions: manage ? round.allowedActions : [],
      }));
      if (options.listPageOverride) {
        return route.fulfill({
          json: {
            items,
            allowedActions: manage ? ['create'] : [],
            page: options.listPageOverride,
            meta: { moduleCode: 'DRL', scope: 'QUAN_LY' },
          },
        });
      }
      return route.fulfill({ json: collection(url, items, manage ? ['create'] : []) });
    }
    if (method === 'GET' && pathName === api + '/hoc-ky') {
      if (!manage) return problem(route, 403, 'PERMISSION_DENIED');
      const keyword = url.searchParams.get('keyword');
      const matches = semesters.filter(row => !keyword || row.semesterCode.includes(keyword));
      return route.fulfill({ json: collection(url, matches) });
    }
    if (method === 'GET' && pathName === formsApi) {
      if (!manage) return problem(route, 403, 'PERMISSION_DENIED');
      const forms = [{
        formVersionId, formCode, title: formTitle, maxScore: '100.00',
        formVersion: 1, baseFormVersionId: null, baseFormVersion: null, allowedActions: ['adjust'],
      }];
      const code = url.searchParams.get('formCode');
      return route.fulfill({ json: collection(url, forms.filter(row => !code || row.formCode === code), ['create']) });
    }
    if (method === 'GET' && pathName === api + '/' + roundId + '/phan-cong') {
      if (!manage) return problem(route, 403, 'PERMISSION_DENIED');
      const target = rounds.find(row => row.roundId === roundId);
      if (!target) return problem(route, 404, 'RESOURCE_NOT_FOUND');
      return route.fulfill({ headers: { ETag: '"overview-1"' }, json: assignmentsOverview(target) });
    }
    if (method === 'GET' && pathName === api + '/' + roundId + '/han-tu-danh-gia') {
      if (!manage) return problem(route, 403, 'PERMISSION_DENIED');
      const row = deadline();
      const ballot = url.searchParams.get('studentId');
      const classroom = url.searchParams.get('classRoundId');
      return route.fulfill({
        json: collection(
          url,
          (!ballot || ballot === row.studentId) && (!classroom || classroom === row.classRoundId) ? [row] : [],
          [],
          { roundId },
        ),
      });
    }
    if (method === 'GET' && pathName === deadlineUrl) {
      if (!manage) return problem(route, 403, 'PERMISSION_DENIED');
      return route.fulfill({ headers: lockedAt ? {} : { ETag: deadlineTag(deadlineVersion) }, json: deadline() });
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
      const { schedule: rowSchedule, ...meta } = row;
      const writable = manage && row.status !== 'PUBLISHED';
      return route.fulfill({
        headers: writable ? { ETag: roundTag(roundVersion) } : {},
        json: { ...meta, ...(full ? { schedule: rowSchedule } : {}), allowedActions: writable ? ['update'] : [] },
      });
    }
    if (!manage) return problem(route, 403, 'PERMISSION_DENIED');
    if (method === 'POST' && pathName === api) {
      const body = request.postDataJSON();
      const key = request.headers()['idempotency-key'];
      writes.push({ method, path: pathName, key, body });
      if (options.rejectSemester) return problem(route, 409, 'DRL_SEMESTER_NOT_ELIGIBLE');
      if (firstCreate && (firstCreate.key !== key || JSON.stringify(firstCreate.body) !== JSON.stringify(body))) {
        return problem(route, 409, 'IDEMPOTENCY_KEY_REUSED');
      }
      const replayed = firstCreate !== null;
      if (!firstCreate) {
        firstCreate = { key, body };
        const sem = semesters.find(item => item.semesterId === body.semesterId);
        rounds = [{
          roundId: createdId, roundCode: body.roundCode, title: body.title,
          semesterId: body.semesterId, semesterCode: sem?.semesterCode ?? null, semesterName: sem?.semesterName ?? null,
          formVersionId: body.formVersionId, formCode, formVersion: 1, formTitle,
          status: 'DRAFT', allowedActions: ['update'], schedule: body.schedule,
        }, ...rounds];
      }
      if (dropped) {
        dropped = false;
        return route.abort('connectionreset');
      }
      if (options.dropCreateResponse && writes.length === 2) {
        return route.fulfill({ status: 409, contentType: 'application/problem+json', body: '{"errorCode":' });
      }
      return route.fulfill({
        status: 201,
        json: { roundId: createdId },
        headers: { Location: api + '/' + createdId, 'Idempotency-Replayed': String(replayed) },
      });
    }
    if (method === 'PATCH' && pathName === api + '/' + roundId + '/lich') {
      const body = request.postDataJSON();
      const tag = request.headers()['if-match'];
      const entry = rounds.find(round => round.roundId === roundId);
      writes.push({ method, path: pathName, tag, body });
      if (options.scheduleCutsDeadline) {
        return problem(route, 409, 'DRL_PERSONAL_DEADLINE_CONFLICT', 'Lịch mới cắt hạn riêng đang hiệu lực.');
      }
      if (options.revokeWrite) {
        options.revokeWrite();
        return problem(route, 403, 'PERMISSION_REVOKED_OR_CHANGED',
          'Bạn không còn quyền chỉnh lịch đợt này.', { authzAction: 'RELOAD_CAPABILITIES' });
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
        extension = '2099-02-01T12:00:00Z';
        lockedAt = '2099-02-02T01:00:00.1234567Z';
        return problem(route, 412, 'ETAG_MISMATCH');
      }
      if (tag !== deadlineTag(deadlineVersion)) return problem(route, 412, 'ETAG_MISMATCH');
      extension = body.extendedSelfDeadline;
      return route.fulfill({ headers: { ETag: deadlineTag(++deadlineVersion) }, json: deadline() });
    }
    return false;
  }

  return { respond, writes };
}

async function session(t, {
  viewport = DESKTOP,
  permissions = ['drl.round.manage', 'drl.round.read'],
  login = true,
  ...options
} = {}) {
  const calls = [];
  let activePermissions = permissions;
  let revision = 'c3-u1';
  const { respond, writes } = testApi(() => activePermissions, {
    ...options,
    revokeWrite: options.revokeToAuxiliary ? () => {
      activePermissions = ['drl.record.review'];
      revision = 'c3-u2';
    } : undefined,
  });
  const { page, bootstrapCount } = await openDrlSession(t, {
    browser,
    origin,
    output,
    viewport,
    timezoneId: 'America/Los_Angeles',
    timeout: 6000,
    profile: DEFAULT_PROFILE,
    permissions: () => activePermissions,
    authzRevision: () => revision,
    login,
    async handleApi(route, url) {
      calls.push({ path: url.pathname, search: url.search, method: route.request().method() });
      try {
        return await respond(route, url);
      } finally {
        if (url.pathname === api + '/' + roundId && route.request().method() === 'GET') {
          options.roundSettled?.release();
        }
      }
    },
  });
  return { page, calls, writes, bootstrapCount };
}

test('DRL-103 · chuyên viên mở danh sách đợt từ menu và lọc theo học kỳ', async t => {
  const { page, calls } = await session(t);
  const nav = page.getByRole('navigation', { name: 'Chức năng CTSV' });
  const toggle = button(nav, 'Điểm rèn luyện');
  if (await toggle.getAttribute('aria-expanded') === 'false') await toggle.click();
  await nav.locator(`a[href="${path}"]`).click();
  await page.getByRole('heading', { name: 'Đợt đánh giá ĐRL', exact: true }).waitFor();
  await page.getByText(roundCode, { exact: true }).waitFor();
  await page.getByRole('cell', { name: '2520 · Học kỳ II · 2025–2026', exact: true }).waitFor();
  assert.ok(calls.some(call => call.path === api));
  assert.ok(calls.some(call => call.path === api + '/hoc-ky'));

  // Semester filter uses options from GET /hoc-ky and updates URL with replace: true.
  const semesterSelect = page.getByRole('combobox', { name: 'Học kỳ', exact: true });
  await semesterSelect.locator(`option[value="${previousSemesterId}"]`).waitFor({ state: 'attached' });
  const historyBefore = await page.evaluate(() => history.length);
  await semesterSelect.selectOption(semesterId);
  await page.waitForURL(url => url.searchParams.get('semesterId') === semesterId);
  await roundLink(page, detail.title).waitFor();
  assert.equal(await roundLink(page, second.title).count(), 0);
  assert.equal(await page.evaluate(() => history.length), historyBefore);

  await semesterSelect.selectOption(previousSemesterId);
  await page.waitForURL(url => url.searchParams.get('semesterId') === previousSemesterId);
  await roundLink(page, second.title).waitFor();
  assert.equal(await roundLink(page, detail.title).count(), 0);

  await page.getByRole('link', { name: 'Xóa bộ lọc', exact: true }).click();
  await roundLink(page, detail.title).waitFor();
  await roundLink(page, second.title).waitFor();
  assert.equal(new URL(page.url()).searchParams.has('semesterId'), false);
});

test('DRL-103 · xem nhanh hoặc mở trang đợt giữ đúng ID, trạng thái và trang danh sách', async t => {
  const draftRound = {
    roundId: '9007199254740997', semesterId, semesterCode: '2520', semesterName: 'Học kỳ II · 2025–2026',
    formVersionId: '31', formCode, formVersion: 1, formTitle,
    roundCode: 'RL-2520', title: 'Đánh giá kỳ II', status: 'DRAFT', allowedActions: ['update'], schedule,
  };
  const { page } = await session(t, {
    login: false,
    rounds: [draftRound],
    listPageOverride: { number: 1, size: 20, totalElements: 21, totalPages: 2 },
  });
  const list = path + '?status=DRAFT&page=1';
  const detailHref = list + '&roundId=9007199254740997';
  await page.goto(origin + list);
  const title = roundLink(page, draftRound.title);
  await title.click();
  const panel = page.getByLabel('Chi tiết đợt đánh giá', { exact: true });
  await button(panel, 'Chỉnh lịch').waitFor();
  assert.equal(await page.getByRole('table', { name: 'Danh sách đợt đánh giá' }).count(), 0);
  await panel.getByText('2520 · Học kỳ II · 2025–2026', { exact: true }).waitFor();
  await panel.getByText(`${formCode} · Phiên bản 1 · ${formTitle}`, { exact: true }).waitFor();
  const nav = panel.getByRole('navigation', { name: 'Công việc của đợt' });
  for (const [name, suffix] of [['Cấu hình', ''], ['Danh sách xét', '&view=danh-sach-xet'],
    ['Phân công', '&view=phan-cong'], ['Hạn tự đánh giá', '&view=han']]) {
    const link = nav.getByRole('link', { name, exact: true });
    assert.equal(await link.getAttribute('href'), detailHref + suffix);
    assert.equal(await link.getAttribute('aria-current'), suffix ? null : 'page');
  }
  await panel.getByRole('link', { name: 'Danh sách đợt' }).click();
  await title.waitFor();
  assert.equal(page.url(), origin + list);
  await page.getByRole('button', { name: /Xem nhanh/ }).click();
  const quickPanel = page.getByLabel('Xem nhanh đợt đánh giá', { exact: true });
  await quickPanel.getByText(draftRound.title, { exact: true }).waitFor();
  assert.equal(page.url(), origin + list);
  await assertNoA11yViolations(page, 'rounds-quick-preview');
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

async function submitNewRound(page, title) {
  await page.getByLabel('Tên đợt', { exact: true }).fill(title);
  await chooseOption(page, 'Học kỳ', semesterId);
  await chooseOption(page, 'Biểu mẫu tiêu chí', formVersionId);
  await input(page, 'schedule.selfStartAt').fill('2099-01-31T00:00');
  await input(page, 'schedule.commonSelfDeadline').fill('2099-02-01T08:00');
  await input(page, 'schedule.classStartAt').fill('2099-02-01T08:00');
  await input(page, 'schedule.classDeadline').fill('2099-02-03T00:00');
  await button(page, 'Kiểm tra và tạo').click();
  await button(page, 'Xác nhận tạo').click();
}

test('DRL-103 · học kỳ không hợp lệ khi lưu, giữ dữ liệu và cho chọn lại', async t => {
  const { page, writes } = await session(t, { rejectSemester: true });
  await page.goto(origin + path);
  await button(page, 'Tạo đợt').click();
  await page.getByLabel('Mã đợt', { exact: true }).fill('DRL-TEST');
  await submitNewRound(page, 'Đánh giá học kỳ mới');
  await page.getByText('Chỉ lập đợt cho học kỳ I hoặc học kỳ II.').waitFor();
  assert.equal(await input(page, 'roundCode').inputValue(), 'DRL-TEST');
  await chooseOption(page, 'Học kỳ', previousSemesterId);
  assert.equal(writes.length, 1);
});

test('DRL-103 · tạo đợt xác nhận lại với cùng key và dữ liệu khi mất phản hồi và lỗi 409 bị cắt', async t => {
  const { page, writes } = await session(t, { dropCreateResponse: true });
  await page.goto(origin + path);
  await button(page, 'Tạo đợt').click();
  await assertNoA11yViolations(page, 'rounds-create-editor');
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
  await submitNewRound(page, title);

  const retry = button(page, 'Xác nhận lại');
  await retry.waitFor();
  assert.equal(writes.length, 1);
  assert.equal(await page.getByLabel('Tên đợt', { exact: true }).inputValue(), title);
  assert.match(writes[0].key, /^[\da-f]{8}-[\da-f]{4}-4[\da-f]{3}-[89ab][\da-f]{3}-[\da-f]{12}$/);
  assert.equal(writes[0].body.formVersionId, formVersionId);
  assert.equal(writes[0].body.semesterId, semesterId);
  assert.equal(Date.parse(writes[0].body.schedule.selfStartAt), Date.parse('2099-01-30T17:00:00Z'));
  assert.equal(writes[0].body.schedule.commonSelfDeadline, writes[0].body.schedule.classStartAt);

  await Promise.all([
    page.waitForResponse(response => response.url().endsWith(api) && response.status() === 409),
    retry.click(),
  ]);
  await retry.waitFor();
  assert.equal(writes.length, 2);
  assert.deepEqual(writes[1], writes[0]);
  await retry.click();
  await page.waitForURL(url => url.searchParams.get('roundId') === createdId);
  await roundLink(page, title).waitFor();
  assert.equal(writes.length, 3);
  assert.deepEqual(writes[2], writes[0]);
});

test('DRL-103 · lịch cắt hạn riêng trả 409 cho đọc lại và giữ lý do', async t => {
  const { page, writes } = await session(t, { scheduleCutsDeadline: true });
  const panel = await openRound(page);
  await button(panel, 'Chỉnh lịch').click();
  await input(panel, 'schedule.classDeadline').fill('2099-02-02T09:30');
  const reason = page.getByLabel('Lý do', { exact: true });
  await reason.fill('Đổi lịch theo kế hoạch mới');
  await button(panel, 'Lưu lịch').click();
  await panel.getByText('Lịch mới cắt hạn riêng đang hiệu lực.').waitFor();
  await button(panel, 'Đọc lại dữ liệu').click();
  await button(panel, 'Dùng phiên bản mới').click();
  assert.equal(await reason.inputValue(), 'Đổi lịch theo kế hoạch mới');
  assert.equal(await input(panel, 'schedule.classDeadline').inputValue(), '2099-02-02T09:30');
  assert.equal(writes.length, 1);
});

test('DRL-103 · lịch xung đột giữ draft, đọc phiên bản mới rồi mới cho gửi lại', async t => {
  const { page, writes, calls } = await session(t, { scheduleConflict: true, failFirstConflictRead: true });
  const panel = await openRound(page);
  const firstTime = panel.locator(`time[datetime="${schedule.selfStartAt}"]`);
  const firstTimeText = await firstTime.innerText();
  // displayVietnamTime(value, precise=false) renders in Vietnam timezone and omits ":00" seconds.
  assert.match(firstTimeText, /00:00\b.*31\/0?1\/2099/);
  assert.doesNotMatch(firstTimeText, /00:00:00/);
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
    viewport: MOBILE, failListAfterPatch: true,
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

test('DRL-103 · lỗi bộ lọc và thông tin đợt cho tải lại riêng, giữ danh sách', async t => {
  const { page, calls } = await session(t, { failOnce: [api + '/hoc-ky', api + '/' + roundId,
    api + '/' + roundId + '/phan-cong'] });
  await page.goto(origin + path);
  await roundLink(page).waitFor();
  await button(page, 'Tải lại học kỳ').click();
  await page.getByRole('combobox', { name: 'Học kỳ', exact: true }).waitFor();
  await page.goto(origin + selectedRound(roundId) + '&view=han');
  await page.getByRole('link', { name: studentName, exact: true }).waitFor();
  const readCount = () => calls.filter(call => call.path.endsWith('/han-tu-danh-gia')).length;
  const before = readCount();
  await button(page, 'Tải lại thông tin đợt').click();
  await page.getByText(detail.title, { exact: true }).waitFor();
  await button(page, 'Tải lại lớp').click();
  await page.locator('select[name=classRoundId] option[value="21"]').waitFor({ state: 'attached' });
  assert.equal(readCount(), before);
});

test('DRL-103 · lọc lớp và cấp, sửa, hủy hạn cá nhân với ETag của đúng phiếu', async t => {
  const { page, writes, calls } = await session(t);
  const panel = await openRound(page);
  await panel.getByRole('link', { name: 'Hạn tự đánh giá', exact: true }).click();
  await page.getByRole('link', { name: studentName, exact: true }).waitFor();
  await page.getByRole('cell', { name: '23T ghép', exact: true }).waitFor();
  assert.ok(calls.some(call => call.path === api + '/' + roundId + '/phan-cong'));

  // Class <select> filter populated from GET /phan-cong.
  const classFilter = page.getByRole('combobox', { name: 'Lớp đánh giá', exact: true });
  await classFilter.locator('option[value="21"]').waitFor({ state: 'attached' });
  await classFilter.locator('option[value="22"]').waitFor({ state: 'attached' });
  await assertNoA11yViolations(page, 'rounds-deadlines-list');

  await classFilter.selectOption('22');
  await page.getByRole('heading', { name: 'Không tìm thấy phiếu', exact: true }).waitFor();
  assert.equal(new URL(page.url()).searchParams.get('classRoundId'), '22');

  await classFilter.selectOption('21');
  await page.getByRole('link', { name: studentName, exact: true }).waitFor();
  await page.getByRole('link', { name: studentName, exact: true }).click();
  const ballot = page.getByLabel('Chi tiết hạn tự đánh giá', { exact: true });
  await ballot.getByText('23T ghép', { exact: true }).waitFor();
  await assertNoA11yViolations(page, 'rounds-deadline-detail');

  await button(ballot, 'Cấp hạn').click();
  await assertNoA11yViolations(page, 'rounds-deadline-editor');
  await input(page, 'extendedSelfDeadline').fill('2099-02-02T08:00');
  await page.getByLabel('Lý do', { exact: true }).fill('Sinh viên bổ sung minh chứng');
  page.once('dialog', dialog => dialog.dismiss());
  await classFilter.selectOption('22');
  assert.equal(new URL(page.url()).searchParams.get('classRoundId'), '21');
  assert.equal(await classFilter.inputValue(), '21');
  assert.equal(await input(page, 'extendedSelfDeadline').inputValue(), '2099-02-02T08:00');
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
  page.once('dialog', dialog => dialog.accept());
  await button(ballot, 'Quay lại').click();
  await ballot.getByText('Lớp đã chốt điểm nên hạn tự đánh giá đã khóa.', { exact: true }).waitFor();
  await page.getByRole('row').getByText('Hạn riêng', { exact: true }).waitFor();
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

for (const viewport of VIEWPORTS) {
  test(`DRL-103 · giao diện ${viewport.width} × ${viewport.height} không tràn ngang`, async t => {
    const { page } = await session(t, { viewport });
    const size = viewport.width + 'x' + viewport.height;
    const checkA11y = viewport === DESKTOP || viewport === MOBILE;
    await page.goto(origin + path);
    await roundLink(page).waitFor();
    await assertCleanViewport(page, 'round-list-' + size, output + '/round-list-' + size + '.png');
    if (checkA11y) await assertNoA11yViolations(page, 'rounds-list-' + size);
    await roundLink(page).click();
    const panel = page.getByLabel('Chi tiết đợt đánh giá', { exact: true });
    await button(panel, 'Chỉnh lịch').waitFor();
    await assertCleanViewport(page, 'round-detail-' + size, output + '/round-detail-' + size + '.png');
    if (checkA11y) await assertNoA11yViolations(page, 'rounds-detail-' + size);
    await button(panel, 'Chỉnh lịch').click();
    await input(page, 'schedule.classDeadline').waitFor();
    await assertCleanViewport(page, 'round-schedule-' + size, output + '/round-schedule-' + size + '.png');
    if (viewport === DESKTOP) await assertNoA11yViolations(page, 'rounds-schedule-' + size);
  });
}
