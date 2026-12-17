// From ctsv/frontend: node --test e2e/drl/assignments.mjs
// Real Chrome, isolated HTTP stubs and synthetic data.
import assert from 'node:assert/strict';
import { after, before, test } from 'node:test';
import {
  AUTHZ_API, DEFAULT_PROFILE, DESKTOP, MOBILE, VIEWPORTS, assertCleanViewport,
  assertNoA11yViolations, button, collection as makeCollection, openDrlSession, problem,
  startDrlBrowser,
} from './drl-browser.mjs';

const output = '../target/drl-105-assignments-ui';
const roundId = '9007199254740993';
const path = '/quan-ly/drl/dot?roundId=' + roundId;
const roundsApi = '/api/ctsv/drl/quan-ly/dot';
const roundApi = roundsApi + '/' + roundId;
const assignments = roundApi + '/phan-cong';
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
let harness, browser, origin;

before(async () => {
  harness = await startDrlBrowser(output);
  ({ browser, origin } = harness);
});

after(async () => {
  await harness?.close();
});

function collection(url, items, meta = {}) {
  return makeCollection(url, items, [], meta);
}

const classApi = assignments + '/lop/71';
const facultyApi = assignments + '/khoa/31';
const person = (id, code, name) => ({ id, code, name, allowedActions: [] });
const leader = person('801', '102200381', 'Trần Ngọc Anh');
const advisor = person('802', 'GV201', 'Đào Văn Hùng');
const representative = person('803', 'TK104', 'Trần Anh Tú');
const replacement = person('804', 'GV202', 'Vũ Hoàng Mai');

function assignmentStub(data, options, writes) {
  const ready = options.ready || data.status !== 'DRAFT';
  let savedLeader = ready ? leader : null;
  let savedAdvisor = ready ? advisor : null;
  let savedRep = ready ? representative : null;
  let failRefresh = options.failRefresh;
  function snapshot() {
    const { status } = data;
    const allowedActions = options.readOnly || status === 'PUBLISHED' ? [] :
      [status === 'DRAFT' ? 'update' : 'reassign'];
    function position(assigned, suggestion, blockedBy = null) {
      return {
        assigned, suggested: assigned ? null : suggestion, issue: assigned ? null : 'MISSING',
        blockedBy, allowedActions: blockedBy ? [] : allowedActions,
      };
    }
    const base = { roundId, status, facultyRoundId: '31', allowedActions };
    const faculty = { ...base, facultyId: '9', name: 'Công nghệ', representative: position(savedRep, representative) };
    const group = {
      ...base, classRoundId: '71', evaluationClassId: '62', name: '20KT', ballotCount: 11,
      advisorConfirmed: false, advisorConfirmedAt: null,
      leader: position(savedLeader, leader, status === 'OPEN' ? 'SIGNED' : null),
      advisor: position(savedAdvisor, advisor),
    };
    const canOpen = status === 'DRAFT' && !options.readOnly && savedRep && savedLeader && savedAdvisor;
    if (options.many) {
      const facultyScopes = [faculty, { ...faculty, facultyRoundId: '32', facultyId: '10', name: 'Điện' }];
      const classScopes = [group, ...Array.from({ length: 11 }, (_, index) => ({
        ...group, classRoundId: String(72 + index), evaluationClassId: String(63 + index),
        facultyRoundId: index >= 7 ? '32' : '31', name: index >= 7 ? '22Đ' + (index - 6) : '23T' + (index + 1),
      }))];
      return { roundId, status, ballotCount: 132, facultyScopes, classScopes, allowedActions: [] };
    }
    return {
      roundId, status, ballotCount: 11, facultyScopes: [faculty], classScopes: [group],
      allowedActions: canOpen ? ['open'] : [],
    };
  }
  return (route, url) => {
    const request = route.request();
    const endpoint = url.pathname;
    const scope = () => endpoint === classApi ? snapshot().classScopes[0] : snapshot().facultyScopes[0];
    const version = () => endpoint === assignments ? writes.length : writes.filter(w => w.endpoint === endpoint).length;
    const tagged = (json, name) => route.fulfill({ headers: { ETag: '"' + name + '-' + version() + '"' }, json });
    if (endpoint === assignments) {
      if (options.missingSemester) return problem(route, 409, 'DRL_SEMESTER_NOT_PRESENT', 'Học kỳ không còn ở nguồn.');
      if (writes.length && failRefresh) {
        failRefresh = false;
        return problem(route, 503, 'DEPENDENCY_UNAVAILABLE', 'Chưa tải được phân công.');
      }
      return tagged(snapshot(), 'overview');
    }
    if (endpoint === assignments + '/lua-chon') {
      if (options.signing) {
        return problem(route, 409, 'DRL_REASSIGNMENT_BLOCKED', 'Không thể thay người.',
          [{ scope: 'FIELD', field: 'advisorStaffId', code: 'SIGNING_PENDING', message: 'Không thể thay người.' }]);
      }
      if (options.revoked) return problem(route, 403, 'PERMISSION_DENIED', 'Không đủ quyền.');
      const q = url.searchParams;
      const choices = q.get('role') === 'ADVISOR' && q.get('classRoundId') === '71' ? [replacement] : [];
      const items = choices.filter(item => item.name.includes(q.get('keyword') ?? ''));
      return route.fulfill({ json: collection(url, items, { roundId, role: q.get('role'), classRoundId: '71' }) });
    }
    const kind = endpoint === classApi ? 'class' : 'faculty';
    if (options.openedElsewhere && endpoint === classApi) data.status = 'OPEN';
    if (request.method() === 'GET') return tagged(scope(), kind);
    const body = request.postData() ? request.postDataJSON() : null;
    writes.push({ method: request.method(), endpoint, tag: request.headers()['if-match'], body });
    if (options.stale) return problem(route, 412, 'ETAG_MISMATCH', 'Dữ liệu đã thay đổi.');
    if (endpoint === roundApi + '/mo') {
      if (options.invalidLeader) {
        return problem(route, 422, 'DRL_ROSTER_ASSIGNMENT_INVALID', 'Phân công chưa hợp lệ.',
          [{ scope: 'FIELD', field: 'classAssignments.62.leaderStudentId', code: 'INVALID', message: 'Sinh viên đã chuyển lớp.' }]);
      }
      data.status = 'OPEN';
      if (options.lostResponse) return route.abort('connectionreset');
      return tagged({ ...data, schedule }, 'schedule');
    }
    if (endpoint === classApi) {
      savedLeader = body.leaderStudentId ? leader : null;
      savedAdvisor = [advisor, replacement].find(item => item.id === body.advisorStaffId) ?? null;
    } else {
      savedRep = body.representativeStaffId ? representative : null;
    }
    if (options.lostResponse) return route.abort('connectionreset');
    return tagged(scope(), kind);
  };
}

async function session(t, { viewport = DESKTOP, manage = true, login = false, ...options } = {}) {
  const reads = [], writes = [];
  const data = { ...round, status: options.status ?? 'DRAFT' };
  if (!manage || data.status === 'PUBLISHED') data.allowedActions = [];
  const respond = assignmentStub(data, options, writes);
  const { page } = await openDrlSession(t, {
    browser,
    origin,
    output,
    viewport,
    timeout: 7000,
    profile: DEFAULT_PROFILE,
    permissions: manage ? ['drl.round.manage', 'drl.round.read'] : ['drl.round.read'],
    login,
    onApiRequest(route, url) {
      if (route.request().method() === 'GET') reads.push(url.pathname);
    },
    handleApi(route, url) {
      if ([assignments, assignments + '/lua-chon', classApi, facultyApi, roundApi + '/mo'].includes(url.pathname)) {
        if (!manage) return problem(route, 403, 'PERMISSION_DENIED', 'Không đủ quyền.');
        return respond(route, url);
      }
      if (url.pathname === roundsApi) {
        return route.fulfill({ json: collection(url, [data]) });
      }
      if (url.pathname === roundApi) {
        return route.fulfill({ headers: { ETag: '"schedule"' }, json: { ...data, schedule } });
      }
      return false;
    },
  });
  await page.goto(origin + path);
  const panel = page.getByLabel('Chi tiết đợt đánh giá', { exact: true });
  await panel.getByText(round.title, { exact: true }).waitFor();
  return { page, entry: panel.getByRole('link', { name: 'Phân công', exact: true }), reads, writes };
}

test('DRL-105 · chuyên viên vào phân công đúng đợt từ chi tiết', async t => {
  const { page, entry } = await session(t, { login: true });
  assert.equal(await entry.count(), 1, 'Thiếu liên kết Phân công trong chi tiết đợt');
  await entry.click();
  await page.getByRole('heading', { name: 'Phân công', exact: true }).waitFor();
  assert.equal(page.url(), origin + path + '&view=phan-cong');
  await button(page, 'Phân công lớp 20KT').waitFor();
});

async function enter(t, options) {
  const state = await session(t, options);
  await state.entry.click();
  await state.page.getByText(/Trần Ngọc Anh/).first().waitFor();
  return state;
}

async function chooseAdvisor(page) {
  await button(page, 'Chọn giáo viên chủ nhiệm').click();
  const search = page.getByLabel('Tìm theo tên hoặc mã', { exact: true });
  await search.fill('Mai');
  await button(page, 'Chọn Vũ Hoàng Mai (GV202)').click();
  await search.waitFor({ state: 'hidden' });
}

const closeInspector = page => button(page, 'Đóng ngăn chi tiết').click();
const save = page => button(page, 'Lưu phân công');
const editClass = page => button(page, 'Phân công lớp 20KT').click();

test('B2 · chuyển trang, lọc Khoa, tìm lớp và quay lại bản nhập chưa lưu', async t => {
  const { page, writes } = await enter(t, { many: true });
  const nav = page.getByRole('navigation', { name: 'Công việc của đợt' });
  assert.equal(await nav.getByRole('link', { name: 'Phân công' }).getAttribute('aria-current', { timeout: 1500 }), 'page');
  assert.equal(await page.getByRole('button', { name: /^Phân công lớp/ }).count(), 10);
  await assertCleanViewport(page, 'assignments-b2-overview', output + '/b2-overview.png');
  await editClass(page);
  await chooseAdvisor(page);
  await closeInspector(page);
  await button(page, 'Trang sau').click();
  assert.equal(await page.getByRole('button', { name: /^Phân công lớp/ }).count(), 2);
  await page.getByRole('searchbox', { name: 'Tìm Khoa' }).fill('dien');
  await page.getByRole('button', { name: /Khoa Điện 0/ }).click();
  assert.equal(await page.getByRole('button', { name: /^Phân công lớp/ }).count(), 4);
  await page.getByRole('searchbox', { name: /Tìm lớp/ }).fill('22d4');
  assert.equal(await button(page, 'Phân công lớp 22Đ4').count(), 1);
  assert.equal(await page.getByRole('button', { name: /^Phân công lớp/ }).count(), 1);
  await button(page, 'Xóa lọc').click();
  await page.getByRole('combobox', { name: 'Trạng thái phân công' }).selectOption('draft');
  await button(page, 'Xem bản nhập lớp 20KT').click();
  await page.getByText(/Vũ Hoàng Mai/).first().waitFor();
  assert.deepEqual(writes, []);
});

test('DRL-105 · người chỉ đọc không thấy lối vào và URL trực tiếp không đọc phân công', async t => {
  const { page, entry, reads } = await session(t, { manage: false });
  assert.equal(await entry.count(), 0);
  await page.goto(origin + path + '&view=phan-cong');
  await page.getByText('Không đủ quyền truy cập', { exact: true }).waitFor();
  assert.equal(reads.some(url => url.startsWith(assignments)), false);
});

test('DRL-105 · thiếu action dù đủ người thì không mở hoặc sửa được', async t => {
  const { page, writes } = await enter(t, { ready: true, readOnly: true });
  assert.equal(await button(page, 'Mở đợt').count(), 0);
  assert.equal(await button(page, 'Phân công lớp 20KT').count(), 0);
  assert.equal(await button(page, 'Phân công Khoa Công nghệ').count(), 0);
  assert.deepEqual(writes, []);
});

test('DRL-105 · đã công bố chỉ xem người được giao, không tra người', async t => {
  const { page, reads, writes } = await enter(t, { status: 'PUBLISHED' });
  await page.getByText('Đã công bố', { exact: true }).waitFor();
  assert.equal(await button(page, 'Thay người lớp 20KT').count(), 0);
  assert.equal(await button(page, 'Mở đợt').count(), 0);
  assert.equal(reads.some(url => url.startsWith(assignments + '/')), false);
  assert.deepEqual(writes, []);
});

test('DRL-105 · chỉ rõ lớp và vị trí không hợp lệ khi mở đợt', async t => {
  const { page, writes } = await enter(t, { ready: true, invalidLeader: true });
  await button(page, 'Mở đợt').click();
  await button(page, 'Xác nhận mở').click();
  await page.getByText(/Lớp 20KT · Lớp trưởng · Sinh viên đã chuyển lớp/).waitFor();
  await button(page, 'Tải lại').click();
  await button(page, 'Phân công lớp 20KT').waitFor();
  assert.equal(writes.length, 1);
});

test('DRL-105 · mất quyền khi chọn người thì đóng ngăn và ẩn dữ liệu cũ', async t => {
  const { page, writes } = await enter(t, { revoked: true });
  await editClass(page);
  await button(page, 'Chọn giáo viên chủ nhiệm').click();
  await page.getByText('Không đủ quyền truy cập', { exact: true }).waitFor();
  assert.equal(await page.getByText(/Trần Ngọc Anh/).count(), 0);
  assert.equal(await save(page).count(), 0);
  assert.deepEqual(writes, []);
});

test('DRL-105 · giữ lựa chọn khi lưu Khoa, dùng đúng phiên bản lớp, Khoa và tổng quan rồi mở', async t => {
  const { page, reads, writes } = await enter(t);
  const open = button(page, 'Mở đợt');
  assert.equal(await open.count(), 0);
  await editClass(page);
  await chooseAdvisor(page);
  await closeInspector(page);
  await button(page, 'Phân công Khoa Công nghệ').click();
  await save(page).click();
  await button(page, 'Đóng ngăn chi tiết').waitFor({ state: 'hidden' });
  await button(page, 'Xem bản nhập lớp 20KT').click();
  await page.getByText(/Vũ Hoàng Mai/).first().waitFor();
  reads.length = 0;
  await save(page).click();
  await open.waitFor();
  for (const url of [classApi, assignments, roundsApi, roundApi, AUTHZ_API]) {
    assert.ok(reads.includes(url), 'Cần đọc lại sau khi lưu lớp ' + url);
  }
  await open.click();
  await page.getByRole('dialog', { name: 'Xác nhận mở đợt' }).waitFor();
  await assertNoA11yViolations(page, 'assignments-confirm-open');
  assert.equal(writes.length, 2);
  reads.length = 0;
  await button(page, 'Xác nhận mở').click();
  await button(page, 'Thay người lớp 20KT').waitFor();
  assert.equal(await open.count(), 0);
  for (const url of [assignments, roundsApi, roundApi, AUTHZ_API]) {
    assert.ok(reads.includes(url), 'Cần đọc lại sau khi mở ' + url);
  }
  assert.deepEqual(writes, [
    { method: 'PUT', endpoint: facultyApi, tag: '"faculty-0"', body: { representativeStaffId: '803' } },
    { method: 'PUT', endpoint: classApi, tag: '"class-0"', body: { leaderStudentId: '801', advisorStaffId: '804' } },
    { method: 'POST', endpoint: roundApi + '/mo', tag: '"overview-2"', body: null },
  ]);
});

test('DRL-105 · bản nhập chưa lưu chặn mở cho tới khi bỏ thay đổi', async t => {
  const { page, writes } = await enter(t, { ready: true });
  await editClass(page);
  await chooseAdvisor(page);
  await closeInspector(page);
  assert.equal(await button(page, 'Mở đợt').isDisabled(), true);
  await button(page, 'Xem bản nhập lớp 20KT').click();
  await button(page, 'Bỏ thay đổi').click();
  await button(page, 'Mở đợt').click();
  await page.getByRole('dialog', { name: 'Xác nhận mở đợt' }).waitFor();
  await page.keyboard.press('Escape');
  assert.deepEqual(writes, []);
});

test('DRL-105 · báo học kỳ vắng nguồn ngay khi đọc tổng quan', async t => {
  const { page, entry, writes } = await session(t, { missingSemester: true });
  await entry.click();
  await page.getByText(/Học kỳ không còn ở nguồn/).waitFor();
  assert.equal(writes.length, 0);
});

test('DRL-105 · báo lượt ký phát sinh trong khi chọn người và khóa ghi', async t => {
  const { page, writes } = await enter(t, { status: 'OPEN', signing: true });
  await button(page, 'Thay người lớp 20KT').click();
  await button(page, 'Chọn giáo viên chủ nhiệm').click();
  await page.getByText(/Đang có lượt ký chưa hoàn tất/).first().waitFor();
  assert.equal(await button(page, 'Lưu thay đổi').count(), 0);
  assert.equal(writes.length, 0);
});

test('DRL-105 · chặn mở và tải lại khi chi tiết mới hơn tổng quan', async t => {
  const { page, writes } = await enter(t, { ready: true, openedElsewhere: true });
  await editClass(page);
  await page.getByText(/Trạng thái đợt đã thay đổi/).first().waitFor();
  assert.equal(await button(page, 'Mở đợt').count(), 0);
  await button(page, 'Tải lại').click();
  await button(page, 'Chọn giáo viên chủ nhiệm').waitFor();
  await closeInspector(page);
  await button(page, 'Thay người lớp 20KT').waitFor();
  assert.equal(writes.length, 0);
});

test('DRL-105 · đối chiếu khi mất phản hồi mở đợt chỉ gửi một POST', async t => {
  const { page, writes } = await enter(t, { ready: true, lostResponse: true });
  await button(page, 'Mở đợt').click();
  await button(page, 'Xác nhận mở').click();
  await button(page, 'Tải lại').click();
  await button(page, 'Thay người lớp 20KT').waitFor();
  assert.deepEqual(writes.map(w => w.method), ['POST']);
});

test('DRL-105 · lỗi 412 giữ người vừa chọn, đối chiếu không ghép phiên bản mới vào bản cũ', async t => {
  const { page, reads, writes } = await enter(t, { ready: true, stale: true });
  await editClass(page);
  await chooseAdvisor(page);
  reads.length = 0;
  await save(page).click();
  await button(page, 'Tải lại').click();
  await page.getByText(/Vũ Hoàng Mai/).first().waitFor();
  assert.equal(await save(page).count(), 0);
  await button(page, 'Bỏ thay đổi').click();
  await button(page, 'Đóng ngăn chi tiết').waitFor({ state: 'hidden' });
  assert.equal(await page.getByText(/Vũ Hoàng Mai/).count(), 0);
  assert.ok(reads.includes(classApi));
  assert.equal(writes.length, 1);
});

test('DRL-105 · đã lưu nhưng lỗi tải lại thì thử lại không phát sinh PUT mới', async t => {
  const { page, writes } = await enter(t, { failRefresh: true });
  await editClass(page);
  await chooseAdvisor(page);
  await save(page).click();
  await button(page, 'Tải lại').click();
  await page.getByText(/Vũ Hoàng Mai/).first().waitFor();
  assert.equal(writes.length, 1);
});

test('DRL-105 · mất phản hồi và lỗi tải lại chỉ đối chiếu bằng GET', async t => {
  const { page, reads, writes } = await enter(t, { lostResponse: true, failRefresh: true });
  await editClass(page);
  await chooseAdvisor(page);
  reads.length = 0;
  await save(page).click();
  await button(page, 'Tải lại').click();
  await button(page, 'Tải lại').click();
  await button(page, 'Bỏ thay đổi').click();
  await button(page, 'Đóng ngăn chi tiết').waitFor({ state: 'hidden' });
  await page.getByText(/Vũ Hoàng Mai/).first().waitFor();
  assert.equal(reads.filter(url => url === assignments).length, 2);
  assert.equal(writes.length, 1);
});

test('DRL-105 · lớp trưởng đã ký, chỉ thay giáo viên chủ nhiệm và ghi lý do', async t => {
  const { page, writes } = await enter(t, { status: 'OPEN' });
  await button(page, 'Thay người lớp 20KT').click();
  await button(page, 'Chọn giáo viên chủ nhiệm').waitFor();
  assert.equal(await button(page, 'Chọn lớp trưởng').count(), 0);
  await page.getByText(/đã ký/i).first().waitFor();
  await chooseAdvisor(page);
  const reason = page.getByRole('textbox', { name: /Lý do thay người/ });
  await reason.fill('   Ngắn   ');
  const submit = button(page, 'Lưu thay đổi');
  await submit.click();
  await page.getByText(/Nhập lý do từ 5 đến 500/).waitFor();
  assert.equal(await reason.getAttribute('aria-invalid'), 'true');
  await assertNoA11yViolations(page, 'assignments-reassign-editor');
  assert.equal(writes.length, 0);
  await reason.fill('  Thay đổi công tác  ');
  await submit.click();
  await button(page, 'Đóng ngăn chi tiết').waitFor({ state: 'hidden' });
  await page.getByText(/Vũ Hoàng Mai/).first().waitFor();
  assert.deepEqual(writes, [{
    method: 'PUT', endpoint: classApi, tag: '"class-0"',
    body: { leaderStudentId: '801', advisorStaffId: '804', reason: 'Thay đổi công tác' },
  }]);
});

for (const viewport of VIEWPORTS) {
  const size = viewport.width + 'x' + viewport.height;
  test('DRL-105 · phân công, chọn người và trả tiêu điểm không tràn ngang ' + size, async t => {
    const { page } = await enter(t, { viewport });
    const checkA11y = viewport === DESKTOP || viewport === MOBILE;
    async function capture(view) {
      await assertCleanViewport(page, `assignments-${view}-${size}`, output + '/' + view + '-' + size + '.png');
    }
    await capture('overview');
    if (checkA11y) await assertNoA11yViolations(page, `assignments-overview-${size}`);
    await editClass(page);
    const choose = button(page, 'Chọn giáo viên chủ nhiệm');
    await choose.waitFor();
    // Save button lives in sticky SideInspector.footer linked via form={editorFormId}.
    const saveBtn = save(page);
    const formId = await saveBtn.getAttribute('form');
    assert.ok(formId, 'Save button in SideInspector.footer must bind via form attribute');
    assert.equal(await page.locator(`form[id="${formId}"]`).count(), 1);
    const saveBox = await saveBtn.boundingBox();
    assert.ok(saveBox && saveBox.y >= 0 && saveBox.y + saveBox.height <= viewport.height,
      'Sticky footer save button must remain visible inside the viewport');
    await capture('editor');
    if (checkA11y) await assertNoA11yViolations(page, `assignments-editor-${size}`);
    await choose.click();
    await button(page, 'Chọn Vũ Hoàng Mai (GV202)').waitFor();
    await capture('chooser');
    if (viewport === DESKTOP) await assertNoA11yViolations(page, `assignments-chooser-${size}`);
    await page.keyboard.press('Escape');
    await page.getByLabel('Tìm theo tên hoặc mã', { exact: true }).waitFor({ state: 'hidden' });
    assert.equal(await choose.evaluate(node => node === document.activeElement), true);
    // Closing the inspector restores focus to the edited scope trigger button.
    await closeInspector(page);
    await button(page, 'Đóng ngăn chi tiết').waitFor({ state: 'hidden' });
    assert.equal(await button(page, 'Phân công lớp 20KT').evaluate(node => node === document.activeElement), true);
    // Reopen and save: inspector closes cleanly and updated list renders.
    await editClass(page);
    await save(page).click();
    await button(page, 'Đóng ngăn chi tiết').waitFor({ state: 'hidden' });
    await button(page, 'Phân công lớp 20KT').waitFor();
  });
}
