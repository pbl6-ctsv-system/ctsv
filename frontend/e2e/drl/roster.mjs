// From ctsv/frontend: node --test e2e/drl/roster.mjs
// Real Chrome and Vite, synthetic data and isolated HTTP API stubs.
import assert from 'node:assert/strict';
import { after, before, test } from 'node:test';
import {
  DEFAULT_PROFILE, DESKTOP, MOBILE, VIEWPORTS, assertCleanViewport, assertNoA11yViolations,
  button, collection as makeCollection, openDrlSession, problem, startDrlBrowser,
} from './drl-browser.mjs';

const output = '../target/drl-104-roster-ui';
const roundId = '9007199254740993';
const path = '/quan-ly/drl/dot?roundId=' + roundId;
const roundsApi = '/api/ctsv/drl/quan-ly/dot';
const roundApi = roundsApi + '/' + roundId;
const rosterApi = roundApi + '/danh-sach-xet';
const round = {
  roundId, roundCode: 'DRL-2520-A', title: 'Đánh giá học kỳ II',
  semesterId: '2520', semesterCode: '2520', semesterName: 'Học kỳ II · 2025–2026',
  formVersionId: '9007199254741001', formCode: 'RL2120', formVersion: 1, formTitle: 'Mẫu điểm rèn luyện chuẩn',
  status: 'DRAFT', allowedActions: ['update'],
};
const schedule = {
  selfStartAt: '2026-01-01T00:00:00Z', commonSelfDeadline: '2099-02-01T00:00:00Z',
  classStartAt: '2099-02-01T00:00:00Z', classDeadline: '2099-02-05T00:00:00Z',
};
const first = {
  studentId: '9007199254741003', studentCode: '102230001', studentName: 'Nguyễn Minh Anh',
  trainingClassId: '41', trainingClassName: '23T1', evaluationClassId: '42', evaluationClassName: '23T ghép',
  facultyId: '9', facultyName: 'Công nghệ thông tin', cohortId: '23', curriculumType: 'KS',
  reason: 'ELIGIBLE', allowedActions: [],
};
const second = { ...first, studentId: '9007199254741053', studentCode: '102230051', studentName: 'Lê Ngọc Bích' };
const saved = {
  ballotId: '19', studentId: '9007199254740997', studentCode: '102220889', studentName: 'Đặng Thu Hà',
  classRoundId: '7', evaluationClassId: '38', evaluationClassName: '22T1', facultyId: '8',
  facultyName: 'Khoa học công nghệ tiên tiến', allowedActions: [],
};
const newFaculty = { facultyId: '9', name: first.facultyName, facultyRoundId: null, representativeStaffId: null };
const newClass = {
  evaluationClassId: '42', name: first.evaluationClassName, facultyId: '9',
  classRoundId: null, leaderStudentId: null, advisorStaffId: null,
};
const option = (id, code, name) => ({ id, code, name, allowedActions: [] });
const filters = {
  FACULTY: [option('9', 'CNTT', first.facultyName)],
  EVALUATION_CLASS: [option('42', '23TG', first.evaluationClassName)],
  COHORT: [option('23', 'K23', '2023')],
};
const people = {
  'LEADER-42': [option('801', '102230773', 'Đinh Quỳnh An')],
  'ADVISOR-42': [option('802', 'GV201', 'Đào Văn Hùng')],
  'REPRESENTATIVE-9': [option('803', 'TK104', 'Trần Anh Tú')],
  'LEADER-43': [option('804', '102230888', 'Hồ Quốc Thắng')],
  'ADVISOR-43': [option('805', 'GV202', 'Lý Ngọc Mai')],
};
const checkbox = (page, name) => page.getByRole('checkbox', { name: 'Chọn ' + name, exact: true });
const radio = (page, name) => page.getByRole('radio', { name, exact: true });
const keyPattern = /^[\da-f]{8}-[\da-f]{4}-4[\da-f]{3}-[89ab][\da-f]{3}-[\da-f]{12}$/;
let harness, browser, origin;

before(async () => {
  harness = await startDrlBrowser(output);
  ({ browser, origin } = harness);
});

after(async () => {
  await harness?.close();
});

function collection(url, items, allowedActions = []) {
  return makeCollection(url, items, allowedActions, url.pathname.startsWith(rosterApi) ? { roundId } : {});
}

function rosterStub(options) {
  const writes = [], checks = [], receipts = [], previews = [];
  const rows = [saved];
  let receipt;
  let retryList = options.failRefresh;
  let checked;

  function readList(route, url) {
    if (receipt && retryList) {
      retryList = false;
      return problem(route, 503, 'DEPENDENCY_UNAVAILABLE', 'Tạm thời chưa đọc được danh sách xét.');
    }
    return route.fulfill({ json: collection(url, rows) });
  }

  function preview(route, url) {
    const filter = url.searchParams;
    previews.push(Object.fromEntries(filter));
    const items = (options.candidates ?? [first, second]).filter(item =>
      ['facultyId', 'evaluationClassId', 'cohortId', 'curriculumType'].every(key =>
        !filter.has(key) || item[key] === filter.get(key)));
    const json = collection(url, items, options.readOnlyPreview ? [] : ['create']);
    json.meta.countsByReason = {};
    for (const { reason } of items) {
      json.meta.countsByReason[reason] = (json.meta.countsByReason[reason] ?? 0) + 1;
    }
    return route.fulfill({ json });
  }

  function check(route) {
    checks.push(route.request().postDataJSON());
    const classScopes = [newClass];
    if (options.changedClass && writes.length > 0) {
      classScopes.push({ ...newClass, evaluationClassId: '43', name: '23T2' });
    }
    checked = {
      consideredCount: 2, eligibleCount: 2, skippedCount: 0, skippedByReason: {},
      facultyScopes: [newFaculty], classScopes, ...options.check,
    };
    return route.fulfill({ json: checked });
  }

  async function add(route, key) {
    writes.push({ key, body: route.request().postDataJSON() });
    if (options.holdWrite) {
      await options.holdWrite;
    }
    if (options.syncBusy && writes.length === 1) {
      return problem(route, 503, 'SYNC_IN_PROGRESS', 'Dữ liệu đang được đồng bộ.');
    }
    if (options.keyMismatch) {
      return problem(route, 409, 'IDEMPOTENCY_KEY_REUSED', 'Mã giao dịch đã dùng cho nội dung khác.');
    }
    if (options.changedClass && writes.length === 1) {
      const code = 'DRL_ROSTER_ASSIGNMENT_REQUIRED';
      return problem(route, 422, code, 'Kiểm tra phân công cho lớp hoặc Khoa được nêu.', [
        { scope: 'FIELD', field: 'classAssignments.43.leaderStudentId', code, message: 'Cần chọn lớp trưởng.' },
        { scope: 'FIELD', field: 'classAssignments.43.advisorStaffId', code, message: 'Cần chọn giáo viên chủ nhiệm.' },
      ]);
    }
    const replayed = Boolean(receipt);
    if (!receipt) {
      const { consideredCount, eligibleCount, skippedCount, skippedByReason } = checked;
      receipt = {
        roundId, committedAt: '2026-12-16T00:00:00Z', consideredCount, addedCount: eligibleCount,
        skippedCount, skippedByReason, ...options.receipt,
      };
      for (const student of [first, second].slice(0, receipt.addedCount)) {
        const { studentId, studentCode, studentName, facultyId, facultyName } = student;
        const moved = options.changedClass && student === second;
        rows.push({
          ballotId: String(19 + rows.length), studentId, studentCode, studentName, classRoundId: moved ? '22' : '21',
          evaluationClassId: moved ? '43' : student.evaluationClassId,
          evaluationClassName: moved ? '23T2' : student.evaluationClassName, facultyId, facultyName, allowedActions: [],
        });
      }
      if (options.lostResponse) {
        return route.abort('connectionreset');
      }
    }
    return route.fulfill({ headers: { 'Idempotency-Replayed': String(replayed) }, json: receipt });
  }

  function respond(route, url) {
    const request = route.request();
    const key = request.headers()['idempotency-key'];
    const query = url.searchParams;
    switch (request.method() + ' ' + url.pathname.slice(rosterApi.length)) {
      case 'GET ':
        return readList(route, url);
      case 'GET /tong-hop-lop': {
        const rows = (options.candidates ?? [first, second]).filter(item =>
          ['cohortId', 'curriculumType'].every(key => !query.has(key) || item[key] === query.get(key)));
        const classes = new Map();
        const countsByReason = {};
        for (const row of rows) {
          const { evaluationClassId, evaluationClassName, facultyId, facultyName, reason } = row;
          countsByReason[reason] = (countsByReason[reason] ?? 0) + 1;
          if (!evaluationClassId) continue;
          const group = classes.get(evaluationClassId) ?? {
            evaluationClassId, evaluationClassName,
            facultyId, facultyName, eligibleStudentIds: [], alreadyCount: 0, reviewCount: 0,
          };
          if (reason === 'ELIGIBLE') group.eligibleStudentIds.push(row.studentId);
          else if (reason === 'ALREADY_IN_ROUND') group.alreadyCount++;
          else group.reviewCount++;
          classes.set(evaluationClassId, group);
        }
        return route.fulfill({
          json: {
            roundId, countsByReason, classes: [...classes.values()],
            allowedActions: options.readOnlyPreview ? [] : ['create'],
          },
        });
      }
      case 'GET /ung-vien':
        return preview(route, url);
      case 'GET /bo-loc':
        return route.fulfill({ json: collection(url, filters[query.get('kind')]) });
      case 'GET /lua-chon-phan-cong': {
        const choices = people[query.get('role') + '-' + query.get('scopeId')];
        return route.fulfill({ json: collection(url, choices ?? []) });
      }
      case 'POST /kiem-tra':
        return check(route);
      case 'POST ':
        return add(route, key);
      case 'GET /bien-nhan':
        receipts.push(key);
        if (!receipt || options.missReceipt) {
          return problem(route, 404, 'RESOURCE_NOT_FOUND', 'Chưa thấy biên nhận.');
        }
        return route.fulfill({ json: receipt });
      default:
        return problem(route, 404, 'RESOURCE_NOT_FOUND', 'Không tìm thấy tài nguyên.');
    }
  }
  return { respond, writes, checks, receipts, previews };
}

async function session(t, { viewport = DESKTOP, manage = true, status = 'DRAFT', ...options } = {}) {
  const data = { ...round, status, allowedActions: manage && status !== 'PUBLISHED' ? ['update'] : [] };
  const api = rosterStub(options);
  const requests = [];
  const { page } = await openDrlSession(t, {
    browser,
    origin,
    output,
    viewport,
    timeout: 6000,
    profile: DEFAULT_PROFILE,
    permissions: manage ? ['drl.round.manage', 'drl.round.read'] : ['drl.round.read'],
    login: Boolean(options.login),
    handleApi(route, url) {
      if (url.pathname.startsWith(rosterApi)) {
        requests.push(route.request().method() + ' ' + url.pathname);
        if (!manage) {
          return problem(route, 403, 'PERMISSION_DENIED', 'Bạn không có quyền.');
        }
        return api.respond(route, url);
      }
      if (url.pathname === roundsApi) {
        return route.fulfill({ json: collection(url, [data], manage ? ['create'] : []) });
      }
      if (url.pathname === roundApi) {
        return route.fulfill({
          headers: data.allowedActions.length ? { ETag: '"round-1"' } : {},
          json: { ...data, schedule },
        });
      }
      return false;
    },
  });
  await page.goto(origin + path);
  const panel = page.getByLabel('Chi tiết đợt đánh giá', { exact: true });
  await panel.getByText(round.title, { exact: true }).waitFor();
  return { page, entry: panel.getByRole('link', { name: 'Danh sách xét', exact: true }), requests, ...api };
}

test('DRL-104 · chuyên viên mở đúng danh sách xét từ chi tiết đợt', async t => {
  const { page, entry } = await session(t, { login: true });
  assert.equal(await entry.count(), 1, 'Thiếu liên kết Danh sách xét trong chi tiết đợt');
  await entry.click();
  await page.getByRole('heading', { name: 'Danh sách xét', exact: true }).waitFor();
  assert.equal(page.url(), origin + path + '&view=danh-sach-xet');
  await page.getByText(saved.studentName, { exact: true }).waitFor();
});

async function openRoster(t, options) {
  const state = await session(t, options);
  await state.entry.click();
  await state.page.getByText(saved.studentName, { exact: true }).waitFor();
  return state;
}

async function startSelection(t, options) {
  const state = await openRoster(t, options);
  await button(state.page, 'Thêm sinh viên').click();
  await radio(state.page, 'Từng sinh viên').check();
  await checkbox(state.page, first.studentName).waitFor();
  return state;
}

async function review(page) {
  await button(page, 'Kiểm tra danh sách').click();
  await button(page, 'Xác nhận thêm').waitFor();
}

async function choose(page, label, name) {
  await button(page, 'Chọn ' + label).click();
  const dialog = page.getByRole('dialog');
  await dialog.getByRole('button', { name: new RegExp(name) }).click();
  await dialog.waitFor({ state: 'hidden' });
}

test('DRL-104 · người chỉ đọc đợt không có lối vào và URL trực tiếp không gọi API danh sách', async t => {
  const { page, entry, requests } = await session(t, { manage: false });
  assert.equal(await entry.count(), 0);
  await page.goto(origin + path + '&view=danh-sach-xet');
  const notice = page.getByRole('status').filter({ hasText: 'Không đủ quyền truy cập' });
  await notice.waitFor();
  assert.deepEqual((await notice.innerText()).trim().split(/\n+/), [
    'Không đủ quyền truy cập', 'Tài khoản chưa có quyền quản lý danh sách xét.',
  ]);
  assert.equal(await button(page, 'Thêm sinh viên').count(), 0);
  assert.deepEqual(requests, []);
});

test('DRL-104 · đợt đã công bố chỉ đọc danh sách đã lưu', async t => {
  const { page, requests } = await openRoster(t, { status: 'PUBLISHED' });
  assert.equal(await button(page, 'Thêm sinh viên').count(), 0);
  assert.deepEqual(requests, ['GET ' + rosterApi]);
});

test('B2 · giữ sinh viên đã chọn qua bộ lọc, xem lại và hoàn tác bỏ lớp', async t => {
  const { page, checks } = await startSelection(t);
  const picker = page.getByLabel('Hệ đào tạo', { exact: true });
  await checkbox(page, first.studentName).check();
  await picker.selectOption('CN');
  await page.waitForURL(url => url.searchParams.get('curriculumType') === 'CN');
  await button(page, 'Xem đã chọn').click();
  await button(page, 'Bỏ lớp 23T ghép').click();
  await page.getByText('Chưa chọn sinh viên', { exact: true }).waitFor();
  await button(page, 'Hoàn tác').click();
  await button(page, 'Chọn tiếp').click();
  assert.equal(await picker.inputValue(), 'CN');
  await picker.selectOption('KS');
  await page.waitForURL(url => url.searchParams.get('curriculumType') === 'KS');
  assert.equal(await checkbox(page, first.studentName).isChecked(), true);
  assert.equal(checks.length, 0);
});

test('DRL-104 · quay lại bằng lịch sử từ xác nhận phải rời bộ lọc cũ', async t => {
  const { page, writes } = await startSelection(t);
  const savedListUrl = origin + path + '&view=danh-sach-xet';
  const historyBefore = await page.evaluate(() => history.length);
  const picker = page.getByLabel('Hệ đào tạo', { exact: true });
  await picker.selectOption('KS');
  await page.waitForURL(url => url.searchParams.get('curriculumType') === 'KS');
  // Filter updates use replace: true so browser history is not polluted by filter clicks.
  assert.equal(await page.evaluate(() => history.length), historyBefore);
  await button(page, 'Chọn toàn bộ kết quả lọc').click();
  await button(page, 'Xác nhận chọn').click();
  await review(page);
  const prompt = page.waitForEvent('dialog').then(async dialog => {
    await dialog.accept();
    assert.equal(dialog.type(), 'confirm');
  });
  await Promise.all([prompt, page.goBack()]);
  await page.waitForURL(savedListUrl);
  await button(page, 'Thêm sinh viên').waitFor();
  assert.equal(new URL(page.url()).searchParams.has('curriculumType'), false);
  assert.equal(await button(page, 'Xác nhận thêm').count(), 0);
  // Re-entering selection starts cleanly without leaking the previous filter.
  await button(page, 'Thêm sinh viên').click();
  await radio(page, 'Từng sinh viên').check();
  await picker.waitFor();
  assert.equal(await picker.inputValue(), '');
  assert.deepEqual(writes, []);
});

test('DRL-104 · SYNC_IN_PROGRESS rồi kiểm tra lại cùng nội dung phải giữ nguyên khóa', async t => {
  const { page, checks, writes } = await startSelection(t, { syncBusy: true });
  await button(page, 'Chọn toàn bộ kết quả lọc').click();
  await button(page, 'Xác nhận chọn').click();
  await review(page);
  await button(page, 'Xác nhận thêm').click();
  await button(page, 'Kiểm tra lại').click();
  await button(page, 'Xác nhận thêm').click();
  await page.getByText(second.studentName, { exact: true }).waitFor();
  assert.equal(checks.length, 2);
  assert.equal(writes.length, 2);
  assert.match(writes[0].key, keyPattern);
  assert.deepEqual(writes[1].body, writes[0].body);
  assert.equal(writes[1].key === writes[0].key, true, 'Lệnh giữ nguyên nội dung phải giữ khóa sau lỗi đồng bộ');
});

test('DRL-104 · sau lỗi đồng bộ, quay lại chọn rồi xác nhận cùng nội dung vẫn giữ khóa', async t => {
  const { page, writes } = await startSelection(t, { syncBusy: true });
  await button(page, 'Chọn toàn bộ kết quả lọc').click();
  await button(page, 'Xác nhận chọn').click();
  await review(page);
  await button(page, 'Xác nhận thêm').click();
  await button(page, 'Kiểm tra lại').waitFor();
  await button(page, 'Quay lại chọn').click();
  await review(page);
  await button(page, 'Xác nhận thêm').click();
  await page.getByText(second.studentName, { exact: true }).waitFor();
  assert.equal(writes.length, 2);
  assert.deepEqual(writes[1], writes[0]);
});

test('DRL-104 · xung đột nội dung và biên nhận chưa thấy vẫn chặn gửi lại', async t => {
  const { page, writes, receipts } = await startSelection(t, { keyMismatch: true });
  await button(page, 'Chọn toàn bộ kết quả lọc').click();
  await button(page, 'Xác nhận chọn').click();
  await review(page);
  await button(page, 'Xác nhận thêm').click();
  await button(page, 'Tra biên nhận').waitFor();
  assert.equal(await button(page, 'Gửi lại yêu cầu').count(), 0);
  assert.equal(await button(page, 'Xác nhận thêm').count(), 0);
  assert.equal(writes.length, 1);
  assert.deepEqual(receipts, [writes[0].key]);
});

test('DRL-104 · biên nhận của nội dung khác không xác nhận lệnh mới và phải bỏ khóa xung đột', async t => {
  const { page, writes } = await startSelection(t, { keyMismatch: true });
  await page.route(url => url.pathname === rosterApi + '/bien-nhan', route => route.fulfill({ json: {
    roundId, committedAt: '2026-12-16T00:00:00Z', consideredCount: 1, addedCount: 1, skippedCount: 0, skippedByReason: {},
  } }));
  await button(page, 'Chọn toàn bộ kết quả lọc').click();
  await button(page, 'Xác nhận chọn').click();
  await review(page);
  await button(page, 'Xác nhận thêm').click();
  await page.getByText(/Mã yêu cầu đã dùng cho nội dung khác/).waitFor();
  assert.equal(await page.getByText(/Đã thêm 1 sinh viên/).count(), 0);
  await button(page, 'Quay lại chọn').click();
  await review(page);
  await button(page, 'Xác nhận thêm').click();
  await page.getByText(/Mã yêu cầu đã dùng cho nội dung khác/).waitFor();
  assert.equal(writes.length, 2);
  assert.notEqual(writes[1].key, writes[0].key);
});

test('DRL-104 · danh sách ứng viên thiếu quyền tạo chỉ hiển thị kết quả', async t => {
  const { page, checks, writes } = await openRoster(t, { readOnlyPreview: true });
  await button(page, 'Thêm sinh viên').click();
  await radio(page, 'Từng sinh viên').check();
  await page.getByText(first.studentName, { exact: true }).waitFor();
  await page.getByText('Hiện bạn chỉ có thể xem danh sách.', { exact: true }).waitFor();
  assert.equal(await checkbox(page, first.studentName).count(), 0);
  assert.equal(await button(page, 'Chọn toàn bộ kết quả lọc').count(), 0);
  assert.equal(await button(page, 'Kiểm tra danh sách').count(), 0);
  assert.deepEqual(checks, []);
  assert.deepEqual(writes, []);
});

test('DRL-104 · quay lại chọn phải chờ quyền tạo mới trước khi cho chọn tiếp', async t => {
  const { page, writes } = await startSelection(t);
  await button(page, 'Chọn toàn bộ kết quả lọc').click();
  await button(page, 'Xác nhận chọn').click();
  await review(page);
  const release = Promise.withResolvers();
  const previewUrl = url => url.pathname === rosterApi + '/ung-vien';
  await page.route(previewUrl, async route => {
    await release.promise;
    const json = collection(new URL(route.request().url()), [first, second]);
    json.meta.countsByReason = { ELIGIBLE: 2 };
    await route.fulfill({ json });
  });
  try {
    await Promise.all([
      page.waitForRequest(request => previewUrl(new URL(request.url()))),
      button(page, 'Quay lại chọn').click(),
    ]);
    assert.equal(await button(page, 'Kiểm tra danh sách').count(), 0, 'Đã dùng lại quyền tạo của lần đọc trước');
    assert.equal(await button(page, 'Chọn toàn bộ kết quả lọc').count(), 0);
    assert.equal(await checkbox(page, first.studentName).count(), 0);
  } finally {
    release.resolve();
  }
  await page.getByText('Hiện bạn chỉ có thể xem danh sách.', { exact: true }).waitFor();
  assert.equal(await button(page, 'Kiểm tra danh sách').count(), 0);
  assert.deepEqual(writes, []);
});

test('DRL-104 · phản hồi bộ lọc cũ đến muộn không ghi đè ứng viên hiện tại', async t => {
  const { page, checks } = await startSelection(t, {
    candidates: [first, { ...second, curriculumType: 'CN' }],
    check: { consideredCount: 1, eligibleCount: 1 },
  });
  const release = Promise.withResolvers();
  const settled = Promise.withResolvers();
  const delayed = url => url.pathname === rosterApi + '/ung-vien' && url.searchParams.get('curriculumType') === 'CN';
  await page.route(delayed, async route => {
    await release.promise;
    try {
      await route.fallback();
    } finally {
      settled.resolve();
    }
  });
  const picker = page.getByLabel('Hệ đào tạo', { exact: true });
  try {
    await Promise.all([page.waitForRequest(request => delayed(new URL(request.url()))), picker.selectOption('CN')]);
    await picker.selectOption('KS');
    await page.getByText('1 ứng viên', { exact: true }).waitFor();
    await checkbox(page, first.studentName).check();
  } finally {
    release.resolve();
  }
  await settled.promise;
  await page.evaluate(() => new Promise(resolve => requestAnimationFrame(() => requestAnimationFrame(resolve))));
  assert.equal(await picker.inputValue(), 'KS');
  assert.equal(await checkbox(page, first.studentName).isChecked(), true);
  assert.equal(await page.getByText(second.studentName, { exact: true }).count(), 0);
  await review(page);
  assert.deepEqual(checks, [{ selection: { mode: 'STUDENTS', studentIds: ['9007199254741003'] } }]);
});

test('DRL-104 · giữ lựa chọn qua hai trang server, gửi đúng ID lớn và đọc lại danh sách sau ghi', async t => {
  const other = Array.from({ length: 49 }, (_, index) => ({
    ...first, studentId: String(9007199254741004n + BigInt(index)),
    studentCode: String(102230002 + index), studentName: 'Sinh viên ' + (index + 2),
    reason: 'ACADEMIC_DATA_MISSING',
  }));
  const { page, previews, checks, writes } = await startSelection(t, { candidates: [first, ...other, second] });
  await page.getByText('49 Thiếu dữ liệu học vụ', { exact: true }).waitFor();
  await page.getByText('2 Đủ điều kiện', { exact: true }).waitFor();
  await checkbox(page, first.studentName).check();
  assert.equal(await checkbox(page, second.studentName).count(), 0);
  await button(page, 'Trang sau').click();
  await checkbox(page, second.studentName).check();
  assert.deepEqual(previews.at(-1), { page: '1', size: '50' });
  await review(page);
  const selection = { mode: 'STUDENTS', studentIds: ['9007199254741003', '9007199254741053'] };
  assert.deepEqual(checks, [{ selection }]);
  await button(page, 'Xác nhận thêm').click();
  await page.getByText(second.studentName, { exact: true }).waitFor();
  await page.getByText('Đã thêm 2 sinh viên · Bỏ qua 0', { exact: true }).waitFor();
  assert.equal(writes.length, 1);
  assert.match(writes[0].key, keyPattern);
  assert.deepEqual(writes[0].body, { selection });
});

test('DRL-104 · chọn lớp trong bốn bộ lọc và giữ phân công đã lưu', async t => {
  const { page, previews, checks, writes } = await startSelection(t, {
    status: 'OPEN',
    check: {
      facultyScopes: [{ ...newFaculty, facultyRoundId: '19', representativeStaffId: '803' }],
      classScopes: [{ ...newClass, classRoundId: '21', leaderStudentId: '801', advisorStaffId: '802' }],
    },
  });
  const filter = { facultyId: '9', evaluationClassId: '42', cohortId: '23', curriculumType: 'KS' };
  for (const [label, value] of [
    ['Khoa quản lý', '9'], ['Lớp đánh giá', '42'], ['Khóa tuyển sinh', '23'], ['Hệ đào tạo', 'KS'],
  ]) {
    const loaded = page.waitForResponse(response => {
      const url = new URL(response.url());
      return url.pathname === rosterApi + '/ung-vien' && [...url.searchParams.values()].includes(value);
    });
    await page.getByLabel(label, { exact: true }).selectOption(value);
    await loaded;
  }
  assert.deepEqual(previews.at(-1), { page: '0', size: '50', ...filter });
  await radio(page, 'Theo lớp').check();
  await checkbox(page, 'lớp 23T ghép').check();
  await review(page);
  assert.equal(await page.getByText('Đã phân công', { exact: true }).count(), 3);
  assert.equal(await page.getByRole('button', { name: /^Chọn (lớp trưởng|đại diện|giáo viên chủ nhiệm)/ }).count(), 0);
  const selection = { mode: 'CLASSES_IN_FILTER', filter, evaluationClassIds: ['42'] };
  assert.deepEqual(checks, [{ selection }]);
  await button(page, 'Xác nhận thêm').click();
  await page.getByText(second.studentName, { exact: true }).waitFor();
  assert.deepEqual(writes.map(write => write.body), [{ selection }]);
});

test('DRL-104 · kết quả thực tế thêm 0 vẫn hiển thị biên nhận và lý do bỏ qua', async t => {
  const pending = Promise.withResolvers();
  const { page, writes, receipts } = await startSelection(t, {
    holdWrite: pending.promise,
    receipt: { addedCount: 0, skippedCount: 2, skippedByReason: { NO_REGISTERED_COURSES: 2 } },
  });
  await button(page, 'Chọn toàn bộ kết quả lọc').click();
  await button(page, 'Xác nhận chọn').click();
  await review(page);
  try {
    await Promise.all([
      page.waitForRequest(request => request.method() === 'POST' && request.url() === origin + rosterApi),
      button(page, 'Xác nhận thêm').dblclick(),
    ]);
    assert.equal(await page.getByText(/Đã thêm \d+ sinh viên/).count(), 0);
  } finally {
    pending.resolve();
  }
  await page.getByText('Đã thêm 0 sinh viên · Bỏ qua 2', { exact: true }).waitFor();
  await page.getByText('2 Chưa đăng ký học phần', { exact: true }).waitFor();
  await page.getByText(saved.studentName, { exact: true }).waitFor();
  assert.equal(await page.getByText(first.studentName, { exact: true }).count(), 0);
  assert.equal(writes.length, 1);
  assert.deepEqual(receipts, []);
});

test('DRL-104 · đang mở chặn thiếu người, giữ người đã nhập và bổ sung lớp mới sau 422', async t => {
  const { page, checks, writes } = await startSelection(t, { status: 'OPEN', changedClass: true });
  await button(page, 'Chọn toàn bộ kết quả lọc').click();
  await button(page, 'Xác nhận chọn').click();
  await review(page);
  const selection = { mode: 'ALL_FILTERED', filter: {} };
  assert.deepEqual(checks, [{ selection }]);
  const confirm = button(page, 'Xác nhận thêm');
  await confirm.click();
  for (const field of ['đại diện Khoa Công nghệ thông tin', 'lớp trưởng 23T ghép', 'giáo viên chủ nhiệm 23T ghép']) {
    const control = button(page, 'Chọn ' + field);
    assert.equal(await control.getAttribute('data-invalid'), 'true');
    assert.equal(await control.getAttribute('aria-invalid'), null);
    const describedBy = await control.getAttribute('aria-describedby');
    assert.ok(describedBy, 'Invalid assignment trigger must reference its alert message');
    assert.equal(await page.locator(`[id="${describedBy}"]`).getAttribute('role'), 'alert');
  }
  await assertNoA11yViolations(page, 'roster-review-validation-errors');
  assert.equal(writes.length, 0);
  await choose(page, 'đại diện Khoa Công nghệ thông tin', 'Trần Anh Tú');
  await choose(page, 'lớp trưởng 23T ghép', 'Đinh Quỳnh An');
  await choose(page, 'giáo viên chủ nhiệm 23T ghép', 'Đào Văn Hùng');
  await confirm.click();
  await button(page, 'Kiểm tra lại').click();
  await button(page, 'Chọn lớp trưởng 23T2').waitFor();
  assert.deepEqual(checks, [{ selection }, { selection }]);
  assert.equal(writes.length, 1);
  for (const name of ['Trần Anh Tú', 'Đinh Quỳnh An', 'Đào Văn Hùng']) {
    await page.getByText(name, { exact: false }).waitFor();
  }
  await choose(page, 'lớp trưởng 23T2', 'Hồ Quốc Thắng');
  await choose(page, 'giáo viên chủ nhiệm 23T2', 'Lý Ngọc Mai');
  await confirm.click();
  await page.getByText(second.studentName, { exact: true }).waitFor();
  assert.equal(writes.length, 2);
  assert.match(writes[0].key, keyPattern);
  assert.match(writes[1].key, keyPattern);
  assert.notEqual(writes[0].key, writes[1].key);
  const facultyAssignments = { 9: { representativeStaffId: '803' } };
  const original = { 42: { leaderStudentId: '801', advisorStaffId: '802' } };
  assert.deepEqual(writes[0].body, { selection, facultyAssignments, classAssignments: original });
  assert.deepEqual(writes[1].body, {
    selection, facultyAssignments,
    classAssignments: { ...original, 43: { leaderStudentId: '804', advisorStaffId: '805' } },
  });
});

test('DRL-104 · mất phản hồi, GET có biên nhận, thử đọc danh sách lỗi chỉ gửi GET', async t => {
  const { page, writes, receipts, requests } = await startSelection(t, { lostResponse: true, failRefresh: true });
  await button(page, 'Chọn toàn bộ kết quả lọc').click();
  await button(page, 'Xác nhận chọn').click();
  await review(page);
  await button(page, 'Xác nhận thêm').click();
  await button(page, 'Thử lại').click();
  await page.getByText(second.studentName, { exact: true }).waitFor();
  assert.equal(writes.length, 1);
  assert.match(writes[0].key, keyPattern);
  assert.deepEqual(receipts, [writes[0].key]);
  assert.deepEqual(requests.slice(-4), [
    'POST ' + rosterApi, 'GET ' + rosterApi + '/bien-nhan', 'GET ' + rosterApi, 'GET ' + rosterApi,
  ]);
});

test('DRL-104 · GET biên nhận 404 phải đợi xác nhận, phát lại đúng khóa và nội dung', async t => {
  const { page, writes, receipts } = await startSelection(t, { lostResponse: true, missReceipt: true });
  await button(page, 'Chọn toàn bộ kết quả lọc').click();
  await button(page, 'Xác nhận chọn').click();
  await review(page);
  await choose(page, 'lớp trưởng 23T ghép', 'Đinh Quỳnh An');
  await button(page, 'Xác nhận thêm').click();
  const retry = button(page, 'Gửi lại yêu cầu');
  await retry.waitFor();
  assert.equal(writes.length, 1);
  assert.match(writes[0].key, keyPattern);
  assert.deepEqual(receipts, [writes[0].key]);
  assert.deepEqual(writes[0].body, {
    selection: { mode: 'ALL_FILTERED', filter: {} },
    classAssignments: { 42: { leaderStudentId: '801' } },
  });
  await retry.click();
  await page.getByText(second.studentName, { exact: true }).waitFor();
  assert.equal(writes.length, 2);
  assert.deepEqual(writes[1], writes[0]);
});

for (const viewport of VIEWPORTS) {
  const size = viewport.width + 'x' + viewport.height;
  test('DRL-104 · danh sách, chọn, phân công và hộp chọn người không tràn ngang ' + size, async t => {
    const { page } = await openRoster(t, { viewport });
    const checkA11y = viewport === DESKTOP || viewport === MOBILE;
    async function capture(view) {
      await assertCleanViewport(page, `roster-${view}-${size}`, output + '/' + view + '-' + size + '.png');
    }
    await capture('saved');
    if (checkA11y) await assertNoA11yViolations(page, `roster-saved-${size}`);
    await button(page, 'Thêm sinh viên').click();
    await radio(page, 'Từng sinh viên').check();
    await checkbox(page, first.studentName).check();
    await checkbox(page, second.studentName).check();
    await capture('preview');
    if (viewport === DESKTOP) await assertNoA11yViolations(page, `roster-preview-${size}`);
    await review(page);
    await capture('review');
    if (checkA11y) await assertNoA11yViolations(page, `roster-review-${size}`);
    await button(page, 'Chọn lớp trưởng 23T ghép').click();
    await page.getByRole('dialog').getByRole('button', { name: /Đinh Quỳnh An/ }).waitFor();
    await capture('chooser');
    if (viewport === DESKTOP) await assertNoA11yViolations(page, `roster-chooser-${size}`);
    await page.keyboard.press('Escape');
    await page.getByRole('dialog').waitFor({ state: 'hidden' });
    assert.equal(await button(page, 'Chọn lớp trưởng 23T ghép').evaluate(node => node === document.activeElement), true);
  });
}

test('B2 · tìm trên danh sách đã thêm theo từ khóa ở đầu tập', async t => {
  const { page } = await openRoster(t);
  const search = page.getByRole('searchbox', { name: 'Tìm sinh viên đã thêm' });
  await search.fill('  thu ha  ');
  const sent = page.waitForRequest(request => new URL(request.url()).searchParams.has('keyword'));
  await search.press('Enter');
  const url = new URL((await sent).url());
  assert.equal(url.pathname, rosterApi);
  assert.equal(url.searchParams.get('keyword'), 'thu ha');
  assert.equal(url.searchParams.get('page'), '0');
  await button(page, 'Xóa bộ lọc').click();
  assert.equal(await search.inputValue(), '');
});

for (const viewport of VIEWPORTS) {
  const size = viewport.width + 'x' + viewport.height;
  test('B2 · chọn lớp xuyên trang, kiểm tra toàn bộ và tránh mất phạm vi ' + viewport.width, async t => {
    const candidates = Array.from({ length: 21 }, (_, i) => ({
      ...first, studentId: String(200 + i), evaluationClassId: String(42 + i), evaluationClassName: '23T' + (i + 1),
      facultyId: i < 12 ? '9' : '10', facultyName: i < 12 ? first.facultyName : 'Điện',
    }));
    const { page, checks } = await openRoster(t, {
      viewport, candidates,
      check: {
        facultyScopes: [newFaculty, { ...newFaculty, facultyId: '10', name: 'Điện' }],
        classScopes: [newClass, { ...newClass, evaluationClassId: '54', facultyId: '10' }],
      },
    });
    await button(page, 'Thêm sinh viên').click();
    await checkbox(page, 'lớp 23T1').check();
    await assertCleanViewport(page, `roster-classes-${size}`, output + '/classes-' + viewport.width + '.png');
    if (viewport === DESKTOP) await assertNoA11yViolations(page, `roster-classes-${size}`);
    await button(page, 'Trang sau').click();
    await checkbox(page, 'lớp 23T13').check();
    await button(page, 'Xem đã chọn').click();
    await button(page, 'Bỏ lớp 23T1').waitFor();
    await button(page, 'Bỏ lớp 23T13').waitFor();
    await assertCleanViewport(page, `roster-picked-${size}`, output + '/picked-' + viewport.width + '.png');
    if (viewport === DESKTOP) await assertNoA11yViolations(page, `roster-picked-${size}`);
    await review(page);
    assert.deepEqual(checks, [{ selection: { mode: 'CLASSES_IN_FILTER', filter: {}, evaluationClassIds: ['42', '54'] } }]);
  });
}

test('B2 · hoàn tác bỏ chọn phục hồi cả phân công đã nhập, xóa lọc xóa từ khóa', async t => {
  const { page } = await startSelection(t);
  await checkbox(page, first.studentName).check();
  await checkbox(page, second.studentName).check();
  await review(page);
  await choose(page, 'lớp trưởng 23T ghép', 'Đinh Quỳnh An');
  await button(page, 'Quay lại chọn').click();
  await button(page, 'Xem đã chọn').click();
  await button(page, 'Bỏ lớp 23T ghép').click();
  await button(page, 'Hoàn tác').click();
  await review(page);
  await page.getByText(/Đinh Quỳnh An/).waitFor();
  await button(page, 'Quay lại chọn').click();
  await button(page, 'Chọn tiếp').click();
  const keyword = page.getByRole('searchbox', { name: 'Tìm sinh viên' });
  await keyword.fill('Nguyễn');
  await keyword.press('Enter');
  await button(page, 'Xóa bộ lọc').click();
  assert.equal(await keyword.inputValue(), '');
});

test('B2 · giữ tìm lớp khi đổi Khoa, tránh chọn nhầm toàn bộ Khoa', async t => {
  const { page } = await openRoster(t, {
    candidates: [first, { ...second, evaluationClassId: '43', evaluationClassName: '23T2' }],
  });
  await button(page, 'Thêm sinh viên').click();
  const keyword = page.getByRole('searchbox', { name: 'Tìm lớp' });
  await keyword.fill('ghep');
  await page.getByRole('button', { name: /Công nghệ thông tin.*0 \/ 2/ }).click();
  await page.waitForURL(url => url.searchParams.get('facultyId') === '9');
  assert.equal(await keyword.inputValue(), 'ghep');
  assert.equal(await checkbox(page, 'lớp 23T2').count(), 0);
  await button(page, 'Chọn thêm 1 SV theo bộ lọc').click();
  await button(page, 'Xác nhận chọn').click();
  await button(page, 'Xem đã chọn').click();
  await button(page, 'Chọn tiếp').click();
  assert.equal(await keyword.inputValue(), 'ghep');
});

test('B2 · mở lớp đang chọn chỉ hiện người đã chọn và giữ nguyên bộ lọc khi đóng', async t => {
  const { page } = await startSelection(t);
  await checkbox(page, first.studentName).check();
  await button(page, 'Xem đã chọn').click();
  await button(page, '23T ghép').click();
  const dialog = page.getByRole('dialog');
  await dialog.getByText(first.studentName, { exact: true }).waitFor();
  assert.equal(await dialog.getByText(second.studentName, { exact: true }).count(), 0);
  await dialog.getByRole('button', { name: 'Cả lớp', exact: true }).click();
  await checkbox(page, second.studentName).check();
  await button(page, 'Xong').click();
  await page.getByText('2 / 2', { exact: true }).waitFor();
  await button(page, 'Chọn tiếp').click();
  assert.equal(await checkbox(page, second.studentName).isChecked(), true);
});

test('B2 · nhiều lớp nháp có tổng theo Khoa và không bắt cuộn qua từng phân công', async t => {
  const classes = Array.from({ length: 12 }, (_, index) =>
    ({ ...newClass, evaluationClassId: String(42 + index), name: 'Lớp ' + (index + 1) }));
  const candidates = classes.map((row, i) => ({
    ...first, studentId: String(i + 100),
    evaluationClassId: row.evaluationClassId, evaluationClassName: row.name,
  }));
  const { page } = await openRoster(t, {
    candidates, check: { consideredCount: 12, eligibleCount: 12, classScopes: classes },
  });
  await button(page, 'Thêm sinh viên').click();
  await button(page, 'Chọn thêm 12 SV theo bộ lọc').click();
  await button(page, 'Xác nhận chọn').click();
  await review(page);
  await page.getByText('1 Khoa · 12 lớp', { exact: true }).waitFor();
  assert.equal(await button(page, 'Chọn lớp trưởng Lớp 1').isVisible(), false);
  await button(page, 'Phân công ngay').click();
  await button(page, 'Chọn lớp trưởng Lớp 1').waitFor();
});
