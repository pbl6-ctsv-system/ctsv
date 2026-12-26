// Run from ctsv/frontend with node --test e2e/drl/assignments.mjs
// Real Vite + Chrome with local HTTP stubs. No calls to a running server.
import assert from 'node:assert/strict';
import { test } from 'node:test';
import {
  VIEWPORTS, button, collection, openDrlSession, problem, drlSuite, checkViewports, screenChecks,
} from './drl-browser.mjs';
import { DRAFT_ROUND_ID, makeOverview, makeRoundDetail } from './round-fixtures.mjs';

const output = '../target/drl-105-ui';
const base = '/api/ctsv/drl/quan-ly/dot/' + DRAFT_ROUND_ID;
const path = '/quan-ly/drl/dot?roundId=' + DRAFT_ROUND_ID;
const missingLT = 'Lớp trưởng · Lớp 22T_DT1 · Chọn lớp trưởng';
const check = 'Kiểm tra và mở đợt';
const pick = {
  LEADER: { id: '205', name: 'Bùi Nhật Linh', code: '102220014', description: '22T_DT1 · Ngoài danh sách xét' },
  ADVISOR: { id: '207', name: 'Phạm Huy Hoàng', code: 'CB2034', description: 'Khoa Cơ khí', sourceAssigned: true },
  REPRESENTATIVE: { id: '208', name: 'Hoàng Mỹ An', code: 'CB3039', description: 'Phó trưởng Khoa' },
};
const harness = drlSuite(output);

function scenario({ status = 'DRAFT', missing = false, expired = false, late = false, blocked = false } = {}) {
  const round = makeRoundDetail({ roundId: DRAFT_ROUND_ID, status,
    scope: { studentCount: 35, classCount: 1, facultyCount: 1, missingCount: Number(missing) } });
  if (late || expired) round.schedule.selfStartAt = '2020-01-01T05:00:00.0000000Z';
  if (expired) round.schedule.commonSelfDeadline = '2020-01-10T05:00:00.0000000Z';
  const state = { round, overview: makeOverview(round, { missing }), writes: [], reads: [], failOpening: false };
  const classroom = state.overview.classScopes[0];
  if (blocked) {
    classroom.leader.blockedBy = 'SIGNED';
    classroom.leader.allowedActions = [];
  }
  let overviewVersion = 0;
  state.handleApi = (route, url) => {
    if (!url.pathname.startsWith(base)) return false;
    const endpoint = url.pathname.slice(base.length);
    const method = route.request().method();
    const tag = route.request().headers()['if-match'];
    const { round, overview } = state;
    if (method === 'GET') {
      if (endpoint === '') {
        return route.fulfill({ headers: round.status === 'PUBLISHED' ? {} : { ETag: '"round-1"' }, json: round });
      }
      if (endpoint === '/cong-bo' && round.status === 'OPEN') {
        return route.fulfill({ json: { roundId: round.roundId, published: false, classCount: 1, sentCount: 0,
          signedCount: 0, confirmedCount: 0, facultyCount: 1, completedFacultyCount: 0, ballotCount: 35,
          validResultCount: 0, allowedActions: [] } });
      }
      if (endpoint === '/tien-do' && round.status === 'OPEN') {
        const totals = { studentCount: 35, selfConfirmedCount: 0, classScoredCount: 0, signedCount: 0,
          lockedClassCount: 0, confirmedClassCount: 0 };
        return route.fulfill({ json: collection(url, [{ ...totals, roundId: round.roundId, roundCode: 'TEST',
          facultyRoundId: '5001', facultyName: 'Khoa Công nghệ thông tin', classRoundId: '6001', classCode: '22T_DT1',
          locked: false, submittedAt: null, facultySignedAt: null, confirmedAt: null, allowedActions: [],
        }], [], totals) });
      }
      if (endpoint === '/phan-cong') {
        if (state.failNextOverview) {
          state.failNextOverview = false;
          return problem(route, 503, 'DEPENDENCY_UNAVAILABLE', 'Chưa tải được phân công.');
        }
        const headers = round.status === 'DRAFT' ? { ETag: '"overview-' + (++overviewVersion) + '"' } : {};
        return route.fulfill({ headers, json: overview });
      }
      if (endpoint === '/phan-cong/lop/6001') {
        return route.fulfill({ headers: { ETag: '"class-tag"' }, json: overview.classScopes[0] });
      }
      if (endpoint === '/phan-cong/khoa/5001') {
        return route.fulfill({ headers: { ETag: '"faculty-tag"' }, json: overview.facultyScopes[0] });
      }
      if (endpoint === '/phan-cong/lua-chon') {
        if (state.denyOptions) return problem(route, 403, 'PERMISSION_DENIED');
        const role = url.searchParams.get('role');
        const range = role === 'REPRESENTATIVE' ? { facultyRoundId: '5001' } : { classRoundId: '6001' };
        const rows = [{ ...pick[role], allowedActions: [] }];
        return route.fulfill({ json: collection(url, rows, [], { role, roundId: round.roundId, ...range }) });
      }
      return false;
    }
    if (method === 'POST' && endpoint === '/mo') {
      state.writes.push({ method, endpoint, tag, body: route.request().postData() });
      if (state.failOpening) return problem(route, 412, 'ETAG_MISMATCH');
      round.status = 'OPEN';
      round.scheduleTag = '"opened-schedule"';
      state.overview = makeOverview(round);
      if (state.loseOpenResponse) return route.abort('connectionreset');
      return route.fulfill({ headers: { ETag: '"round-2"' }, json: round });
    }
    if (method !== 'PUT') return false;
    const body = route.request().postDataJSON();
    state.writes.push({ method, endpoint, tag, body });
    if (state.denySave) return problem(route, 403, 'PERMISSION_DENIED');
    if (state.stale) return problem(route, 412, 'ETAG_MISMATCH');
    if (body.leaderStudentId === null || body.advisorStaffId === null || body.representativeStaffId === null) {
      const current = body.representativeStaffId === null ? overview.facultyScopes[0] : overview.classScopes[0];
      const target = body.representativeStaffId === null ? current.representative
        : body.leaderStudentId === null ? current.leader : current.advisor;
      target.assigned = null;
      target.issue = 'MISSING';
      round.scope.missingCount = 1;
      overview.allowedActions = [];
      return route.fulfill({ headers: { ETag: '"cleared"' }, json: current });
    }
    if (endpoint === '/phan-cong/lop/6001') {
      const current = overview.classScopes[0];
      const leader = body.leaderStudentId === pick.LEADER.id;
      const target = leader ? current.leader : current.advisor;
      target.assigned = { ...(leader ? pick.LEADER : pick.ADVISOR), allowedActions: [] };
      target.issue = null;
      round.scope.missingCount = 0;
      overview.allowedActions = round.status === 'DRAFT' ? ['open'] : [];
      if (state.loseSaveResponse) return route.abort('connectionreset');
      return route.fulfill({ headers: { ETag: '"class-next"' }, json: current });
    }
    if (endpoint === '/phan-cong/khoa/5001') {
      const current = overview.facultyScopes[0];
      current.representative.assigned = { ...pick.REPRESENTATIVE, allowedActions: [] };
      return route.fulfill({ headers: { ETag: '"faculty-next"' }, json: current });
    }
    return false;
  };
  return state;
}

async function visit(t, state, query = '&tab=phan-cong', viewport) {
  const { page } = await openDrlSession(t, { ...harness, output, viewport, login: true, handleApi: state.handleApi });
  // In dev StrictMode can cancel a mount read after Playwright has already intercepted it.
  page.on('requestfinished', request => {
    const url = new URL(request.url());
    if (request.method() === 'GET' && url.pathname.startsWith(base)) state.reads.push(url);
  });
  await page.goto(harness.origin + path + query);
  await page.getByRole('tab').first().waitFor();
  return page;
}
const snapshot = screenChecks(output);
const choice = (page, role) => page.getByRole('radio', { name: new RegExp(pick[role].name) });
const openDialog = page => page.getByRole('dialog', { name: 'Xác nhận mở đợt' });
const section = page => page.getByRole('button', { name: /^Khoa Công nghệ thông tin/ });
async function ensureExpanded(page) {
  const faculty = section(page);
  if (await faculty.getAttribute('aria-expanded') === 'false') await faculty.click();
}
const suggestionControls = page => page.getByRole('button', { name: /gợi ý|áp dụng|chấp nhận/i });
const leaderName = 'Lớp trưởng · Lớp 22T_DT1 · Nguyễn An';

async function assertSavedPositions(page) {
  assert.equal(await section(page).getAttribute('aria-expanded'), 'true');
  for (const [label, text] of [
    [leaderName, 'Nguyễn An'],
    ['GVCN · Lớp 22T_DT1 · Trần Văn Linh', 'Trần Văn Linh'],
    ['Đại diện Khoa · Khoa Công nghệ thông tin · Lê Nguyễn Nam', 'Lê Nguyễn Nam'],
  ]) {
    const position = button(page, label);
    assert.equal(await position.isVisible(), true, label);
    assert.equal(await position.innerText(), text);
    assert.equal(await position.locator('svg').isVisible(), true, 'giữ biểu tượng chỉnh sửa ' + text);
  }
  assert.equal(await suggestionControls(page).count(), 0);
}

test('DRL-105 · hiện ngay ba tên đã lưu trên ba kích thước, chỉ đọc lựa chọn khi mở', async t => {
  const state = scenario();
  const page = await visit(t, state, '&tab=phan-cong', VIEWPORTS[0]);
  assert.equal(await section(page).getAttribute('aria-expanded'), 'false');
  await ensureExpanded(page);
  await checkViewports(page, async ({ width }) => {
    await assertSavedPositions(page);
    await snapshot(page, 'assigned', width);
  });
  await section(page).click();
  assert.equal(await button(page, leaderName).count(), 0);
  await ensureExpanded(page);
  await page.getByRole('tab', { name: 'Thiết lập' }).click();
  await page.getByRole('tab', { name: 'Phân công' }).click();
  await assertSavedPositions(page);
  assert.deepEqual(state.reads.map(url => url.pathname), [base, base + '/phan-cong']);
  await page.reload();
  await ensureExpanded(page);
  await assertSavedPositions(page);
  assert.deepEqual(state.reads.map(url => url.pathname), [base, base + '/phan-cong', base, base + '/phan-cong']);
  await button(page, check).click();
  await openDialog(page).waitFor();
  await button(openDialog(page), 'Hủy').click();
  assert.equal(state.reads.some(url => url.pathname.endsWith('/lua-chon')), false);
  await button(page, leaderName).click();
  await choice(page, 'LEADER').waitFor();
  assert.equal(await suggestionControls(page).count(), 0);
  assert.equal(state.reads.filter(url => url.pathname.endsWith('/lua-chon')).length, 1);
  assert.deepEqual(state.writes, []);
});

for (const viewport of VIEWPORTS) {

  test(`DRL-105 · sửa vị trí thiếu và mở đợt bằng phiên bản mới nhất ở ${viewport.width}×${viewport.height}`, async t => {
    const state = scenario({ missing: true });
    const page = await visit(t, state, '&tab=phan-cong', viewport);
    await button(page, missingLT).waitFor();
    assert.equal(await button(page, 'Cần xử lý').getAttribute('aria-pressed'), 'true');
    assert.deepEqual(state.reads.map(url => url.pathname), [base, base + '/phan-cong']);
    await snapshot(page, 'assign', viewport.width);
    await button(page, missingLT).click();
    await choice(page, 'LEADER').waitFor();
    await snapshot(page, 'leader', viewport.width);
    await choice(page, 'LEADER').check();
    await button(page, 'Lưu phân công').click();
    await page.getByText(/Đã phân công đầy đủ/).waitFor();
    assert.equal(await choice(page, 'LEADER').count(), 0, 'close the panel after a successful assignment');
    assert.deepEqual(state.writes, [{
      method: 'PUT', endpoint: '/phan-cong/lop/6001', tag: '"class-tag"',
      body: { leaderStudentId: '205', advisorStaffId: '202', reason: null },
    }]);
    await button(page, check).click();
    const dialog = openDialog(page);
    await dialog.waitFor();
    await dialog.getByText('35 sinh viên · 1 lớp · 1 Khoa').waitFor();
    await snapshot(page, 'open', viewport.width);
    await button(dialog, 'Xác nhận mở đợt').click();
    await page.getByText('Đang mở', { exact: true }).waitFor();
    await page.getByRole('tab', { name: 'Tiến độ', selected: true }).waitFor();
    await page.getByRole('table', { name: 'Tiến độ theo Khoa' }).waitFor();
    await button(page, 'Khoa Công nghệ thông tin').click();
    await page.getByRole('table', { name: 'Tiến độ từng lớp' }).waitFor();
    assert.equal(new URL(page.url()).searchParams.get('tab'), 'cong-bo');
    assert.equal(await button(page, check).count(), 0);
    assert.equal(state.writes.length, 2);
    assert.deepEqual(state.writes[1], { method: 'POST', endpoint: '/mo', tag: '"overview-2"', body: null });
  });
}

test('DRL-105 · bỏ qua gợi ý cũ ở vị trí trống, chỉ lưu người được chọn thủ công', async t => {
  const state = scenario({ missing: true });
  state.overview.facultyScopes[0].representative.suggested = null;
  state.overview.classScopes[0].advisor.suggested = null;
  state.overview.classScopes[0].leader.suggested = {
    id: '999', code: '102220099', name: 'Lê Minh Nhật', allowedActions: [],
  };
  const page = await visit(t, state);
  await button(page, missingLT).click();
  const manual = choice(page, 'LEADER');
  await manual.waitFor();
  assert.equal(await suggestionControls(page).count(), 0);
  assert.equal(await page.getByText(/Lê Minh Nhật/).count(), 0);
  assert.equal(await manual.isChecked(), false);
  assert.equal(await button(page, 'Lưu phân công').isDisabled(), true);
  assert.deepEqual(state.writes, []);
  await manual.check();
  await button(page, 'Lưu phân công').click();
  await page.getByText('Đã lưu phân công.').waitFor();
  assert.deepEqual(state.writes.map(write => write.body.leaderStudentId), [pick.LEADER.id]);
});

test('DRL-105 · một nhóm thiếu vẫn cho chọn Hoàn thiện trước khi chuyển đến danh sách cần xử lý', async t => {
  const state = scenario({ missing: true });
  const page = await visit(t, state, '');
  assert.deepEqual(state.reads.map(url => url.pathname), [base]);
  await button(page, check).click();
  const dialog = page.getByRole('dialog', { name: 'Chưa thể mở đợt' });
  await dialog.getByText('Còn 1 vị trí cần phân công hợp lệ.').waitFor();
  assert.equal(await page.getByRole('tab', { name: 'Thiết lập', selected: true }).count(), 1);
  await button(dialog, 'Hoàn thiện').click();
  await button(page, missingLT).waitFor();
  assert.equal(await page.getByRole('tab', { name: /Phân công/ }).getAttribute('aria-selected'), 'true');
  assert.equal(await page.getByRole('dialog').count(), 0);
  assert.equal(state.writes.length, 0);
});

test('DRL-105 · nhiều nhóm lỗi đồng thời đưa tới đúng tab, không mở khi hết hạn', async t => {
  const state = scenario({ missing: true, expired: true });
  const page = await visit(t, state, '');
  await button(page, check).click();
  const modal = page.getByRole('dialog', { name: 'Chưa thể mở đợt' });
  await modal.getByText(/Đã hết thời gian/).waitFor();
  await modal.getByText(/Còn 1 vị trí/).waitFor();
  await button(modal, 'Điều chỉnh lịch').waitFor();
  await button(modal, 'Hoàn thiện').click();
  await button(page, missingLT).waitFor();
  assert.equal(state.writes.length, 0);
});

test('DRL-105 · mở muộn có cảnh báo, 412 không tự gửi lại và yêu cầu kiểm tra mới', async t => {
  const state = scenario({ late: true });
  state.failOpening = true;
  const page = await visit(t, state, '&tab=phan-cong&check=1');
  const dialog = openDialog(page);
  await dialog.getByText(/Khung sinh viên đã bắt đầu/).waitFor();
  await button(dialog, 'Xác nhận mở đợt').click();
  await page.getByRole('alert').waitFor();
  assert.equal(state.writes.length, 1);
  assert.equal(state.writes[0].tag, '"overview-1"');
  assert.equal(await openDialog(page).count(), 0);
  await button(page, check).click();
  await openDialog(page).waitFor();
  assert.equal(state.writes.length, 1);
});

for (const [role, label, body, viewport] of [
  ['LEADER', /^Lớp trưởng ·/, { leaderStudentId: null, advisorStaffId: '202', reason: null }, VIEWPORTS[0]],
  ['ADVISOR', /^GVCN ·/, { leaderStudentId: '203', advisorStaffId: null, reason: null }, VIEWPORTS[1]],
  ['REPRESENTATIVE', /^Đại diện Khoa ·/, { representativeStaffId: null, reason: null }, { width: 1366, height: 768 }],
]) {
  test(`DRL-105 · gỡ phân công ${role} ở đợt đã lập chỉ xóa đúng vị trí và chặn mở`, async t => {
    const state = scenario();
    const page = await visit(t, state, '&tab=phan-cong', viewport);
    await ensureExpanded(page);
    await page.getByRole('button', { name: label }).click();
    await choice(page, role).waitFor();
    const clear = button(page, 'Gỡ phân công');
    assert.equal(await clear.isVisible(), true);
    await clear.click();
    await snapshot(page, 'clear', viewport.width);
    assert.equal(state.writes.length, 0);
    await button(page, 'Gỡ phân công').click();
    await page.getByText('Đã lưu phân công.').waitFor();
    const faculty = role === 'REPRESENTATIVE';
    assert.deepEqual(state.writes, [{
      method: 'PUT', endpoint: faculty ? '/phan-cong/khoa/5001' : '/phan-cong/lop/6001',
      tag: faculty ? '"faculty-tag"' : '"class-tag"', body,
    }]);
    await button(page, check).click();
    await page.getByText('Còn 1 vị trí cần phân công hợp lệ.').waitFor();
    assert.equal(await openDialog(page).count(), 0);
  });
}

test('DRL-105 · khóa người đã ký, thay GVCN riêng với lý do và giữ nguyên LT', async t => {
  const state = scenario({ status: 'OPEN', blocked: true });
  const page = await visit(t, state);
  await ensureExpanded(page);
  const lock = page.getByLabel('Lớp trưởng · Đã khóa ký');
  await lock.focus();
  await lock.press('Enter');
  await page.getByText(/Không thể thay Lớp trưởng/).waitFor();
  await lock.press('Enter');
  assert.equal(await page.getByRole('button', { name: /^Lớp trưởng ·/ }).count(), 0);
  await page.getByRole('button', { name: /^GVCN ·/ }).click();
  assert.equal(await page.getByLabel(/Lý do thay đổi/).count(), 0);
  await button(page, 'Tất cả Khoa').click();
  await choice(page, 'ADVISOR').check();
  assert.equal(await page.getByRole('radio', { name: 'Gỡ phân công' }).count(), 0);
  const save = button(page, 'Lưu thay đổi');
  if (await save.isEnabled()) await save.click();
  assert.equal(state.writes.length, 0);
  const reason = page.getByLabel(/Lý do thay đổi/);
  await reason.fill('Đổi');
  await save.click();
  await page.getByText('Nhập lý do thay đổi từ 5 đến 500 ký tự.').waitFor();
  assert.equal(state.writes.length, 0);
  assert.equal(await reason.evaluate(node => node === document.activeElement), true);
  assert.equal(await reason.getAttribute('aria-invalid'), 'true');
  await reason.fill('Điều chỉnh người phụ trách');
  await save.click();
  await page.getByText('Đã thay GVCN · Lớp 22T_DT1.').waitFor();
  assert.ok(state.reads.some(url => url.searchParams.get('advisorScope') === 'ALL_FACULTIES'));
  assert.deepEqual(state.writes, [{
    method: 'PUT', endpoint: '/phan-cong/lop/6001', tag: '"class-tag"',
    body: { leaderStudentId: '203', advisorStaffId: '207', reason: 'Điều chỉnh người phụ trách' },
  }]);
});

test('DRL-105 · đổi đại diện dùng phiên bản riêng của Khoa', async t => {
  const state = scenario();
  const page = await visit(t, state);
  await page.getByRole('button', { name: /^Đại diện Khoa ·/ }).click();
  await choice(page, 'REPRESENTATIVE').check();
  await button(page, 'Lưu thay đổi').click();
  await page.getByText('Đã lưu phân công.').waitFor();
  assert.deepEqual(state.writes, [{
    method: 'PUT', endpoint: '/phan-cong/khoa/5001', tag: '"faculty-tag"',
    body: { representativeStaffId: '208', reason: null },
  }]);
});

test('DRL-105 · phân công đang sửa chặn mở, xung đột giữ tên đã chọn cho tới khi tải lại', async t => {
  const state = scenario({ missing: true });
  const page = await visit(t, state);
  await button(page, missingLT).click();
  await choice(page, 'LEADER').check();
  await button(page, check).click();
  await page.getByText('Phân công đang chỉnh sửa chưa lưu.').waitFor();
  await button(page.getByRole('dialog', { name: 'Chưa thể mở đợt' }), 'Tiếp tục chỉnh sửa').click();
  assert.equal(await choice(page, 'LEADER').isChecked(), true);
  assert.equal(await openDialog(page).count(), 0);
  assert.equal(state.writes.length, 0);
  state.stale = true;
  await button(page, 'Lưu phân công').click();
  await button(page, 'Tải lại phân công').waitFor();
  assert.equal(await choice(page, 'LEADER').isChecked(), true);
  assert.equal(await choice(page, 'LEADER').isDisabled(), true);
  const refreshed = page.waitForResponse(response => response.url().endsWith(base + '/phan-cong'));
  await button(page, 'Tải lại phân công').click();
  await refreshed;
  await button(page, missingLT).waitFor();
  assert.equal(state.writes.length, 1);
});

test('DRL-105 · đủ người vẫn phải có quyền theo từng vị trí và quyền mở trên tổng quan', async t => {
  const state = scenario();
  state.overview.allowedActions = [];
  state.overview.classScopes[0].advisor.allowedActions = [];
  const page = await visit(t, state);
  await ensureExpanded(page);
  await page.getByText('Trần Văn Linh', { exact: true }).waitFor();
  assert.equal(await page.getByRole('button', { name: /^GVCN ·/ }).count(), 0);
  await button(page, check).click();
  await page.getByText(/Chưa đủ điều kiện mở đợt/).waitFor();
  assert.equal(await openDialog(page).count(), 0);
  assert.equal(state.writes.length, 0);
});

test('DRL-105 · đợt đã công bố chỉ đọc và không nạp danh sách người thay', async t => {
  const state = scenario({ status: 'PUBLISHED' });
  const page = await visit(t, state);
  await ensureExpanded(page);
  await page.getByText('Nguyễn An', { exact: true }).waitFor();
  assert.equal(await page.getByRole('button', { name: /^(GVCN|Đại diện Khoa|Lớp trưởng) ·/ }).count(), 0);
  assert.equal(await button(page, check).count(), 0);
  assert.deepEqual(state.reads.map(url => url.pathname), [base, base + '/phan-cong']);
  assert.equal(state.writes.length, 0);
});

for (const deniedAt of ['chọn người', 'lưu']) {
  test(`DRL-105 · thu hồi quyền khi ${deniedAt} đóng ngăn và ẩn phân công cũ`, async t => {
    const state = scenario({ missing: true });
    const page = await visit(t, state);
    await button(page, missingLT).waitFor();
    const onSave = deniedAt === 'lưu';
    state.denyOptions = !onSave;
    state.denySave = onSave;
    await button(page, missingLT).click();
    if (onSave) {
      await choice(page, 'LEADER').check();
      await button(page, 'Lưu phân công').click();
    }
    await page.getByRole('heading', { name: 'Không đủ quyền truy cập' }).waitFor();
    assert.equal(await page.getByText(/Trần Văn Linh|Bùi Nhật Linh/).count(), 0);
    assert.equal(await page.getByRole('searchbox', { name: 'Tìm lớp, Khoa, người phụ trách' }).count(), 0);
    assert.equal(await button(page, missingLT).count(), 0);
    assert.equal(await button(page, 'Lưu phân công').count(), 0);
    assert.equal(await button(page, check).count(), 0);
    assert.equal(await button(page, 'Thử lại').count(), 0);
    assert.equal(state.reads.filter(url => url.pathname === base).length, 1);
    assert.equal(state.reads.filter(url => url.pathname.endsWith('/lua-chon')).length, 1);
    assert.equal(state.reads.filter(url => url.pathname === base + '/phan-cong').length, 1);
    assert.deepEqual(state.writes.map(w => w.method), onSave ? ['PUT'] : []);
    assert.equal(state.overview.classScopes[0].leader.assigned, null);
  });
}

test('DRL-105 · mất phản hồi mở đợt chỉ đối chiếu bằng GET sau một POST', async t => {
  const state = scenario();
  state.loseOpenResponse = true;
  const page = await visit(t, state, '&tab=phan-cong&check=1');
  const dialog = openDialog(page);
  await dialog.waitFor();
  state.reads.length = 0;
  await button(dialog, 'Xác nhận mở đợt').click();
  await page.getByText('Đang mở', { exact: true }).waitFor();
  await ensureExpanded(page);
  await page.getByRole('button', { name: /^GVCN ·/ }).waitFor();
  assert.equal(await openDialog(page).count(), 0);
  assert.equal(await button(page, check).count(), 0);
  assert.deepEqual(state.reads.map(url => url.pathname).sort(), [base, base + '/phan-cong']);
  assert.deepEqual(state.writes, [{ method: 'POST', endpoint: '/mo', tag: '"overview-1"', body: null }]);
});

for (const lost of [false, true]) {
  test(`DRL-105 · ${lost ? 'mất phản hồi PUT' : 'đã lưu phân công'} rồi GET lỗi, thử lại chỉ đọc`, async t => {
    const state = scenario({ missing: true });
    const page = await visit(t, state);
    await button(page, missingLT).click();
    await choice(page, 'LEADER').check();
    state.reads.length = 0;
    state.loseSaveResponse = lost;
    state.failNextOverview = true;
    await button(page, 'Lưu phân công').click();
    if (lost) {
      await button(page, 'Tải lại phân công').waitFor();
      assert.equal(await choice(page, 'LEADER').isDisabled(), true);
      assert.equal(await button(page, 'Lưu phân công').count(), 0);
      await button(page, 'Tải lại phân công').click();
    } else {
      // A successful PUT updates its own row. The next fresh overview is requested at preflight.
      await page.getByText('Đã lưu phân công.').waitFor();
      await button(page, check).click();
    }
    await button(page, 'Thử lại').waitFor();
    assert.equal(await openDialog(page).count(), 0);
    assert.equal(state.writes.length, 1);
    await button(page, 'Thử lại').click();
    await ensureExpanded(page);
    await page.getByText(pick.LEADER.name, { exact: true }).waitFor();
    assert.deepEqual(state.reads.map(url => url.pathname), [base + '/phan-cong', base + '/phan-cong']);
    assert.deepEqual(state.writes, [{
      method: 'PUT', endpoint: '/phan-cong/lop/6001', tag: '"class-tag"',
      body: { leaderStudentId: '205', advisorStaffId: '202', reason: null },
    }]);
  });
}

test('PC · lọc vai trò, tìm toàn đợt, giữ bộ lọc và lưu liên tục', async t => {
  const state = scenario({ missing: true });
  state.overview.classScopes[0].advisor.issue = 'INVALID';
  const page = await visit(t, state, '&tab=phan-cong', { width: 1366, height: 768 });
  await button(page, 'Lớp trưởng 1').click();
  assert.equal(await page.getByRole('tab', { name: 'Phân công', exact: true }).innerText(), 'Phân công');
  await button(page, 'Khoa').click();
  await page.getByRole('checkbox', { name: /Công nghệ thông tin/ }).check();
  await page.keyboard.press('Escape');
  const search = page.getByRole('searchbox', { name: /Tìm lớp/ });
  await search.fill('tran van linh');
  await button(page, 'Danh sách').waitFor();
  await search.press('Escape');
  assert.equal(await button(page, 'Lớp trưởng 1').getAttribute('aria-pressed'), 'true');
  await button(page, 'Cần xử lý').click();
  await button(page, missingLT).click();
  await choice(page, 'LEADER').check();
  await page.keyboard.press('Escape');
  await button(page, 'Tiếp tục chỉnh sửa').click();
  await button(page, 'Lưu và tiếp tục').click();
  await choice(page, 'ADVISOR').waitFor();
  assert.equal(await choice(page, 'ADVISOR').isChecked(), false);
  assert.equal(state.writes.length, 1);
  assert.equal(state.writes[0].body.advisorStaffId, '202');
  await snapshot(page, 'next', 1366);
});

test('PC · 396 lớp, 9 Khoa, lọc cục bộ và ghim đúng Khoa ở 960px', async t => {
  const state = scenario({ missing: true });
  const data = state.overview;
  const [faculty] = data.facultyScopes;
  const [room] = data.classScopes;
  const complete = makeOverview(state.round).classScopes[0].leader;
  const names = ['Công nghệ thông tin', 'Cơ khí', 'Điện', 'Điện tử Viễn thông', 'Xây dựng', 'Hóa', 'Môi trường', 'Kiến trúc', 'Cầu đường'];
  data.facultyScopes = names.map((name, i) => ({ ...faculty, name, facultyRoundId: String(5001+i), facultyId: String(101+i),
    representative: i === 1 ? room.leader : faculty.representative }));
  data.classScopes = Array.from({ length: 396 }, (_, i) => ({
    ...room, classRoundId: String(6001+i), evaluationClassId: String(301+i), name: '22T' + (i+1),
    ballotCount: i < 140 ? 36 : 35, facultyRoundId: String(5001 + Math.floor(i/44)),
    leader: i < 44 ? room.leader : complete, advisor: i === 90 ? room.leader : room.advisor,
  }));
  data.ballotCount = 14000;
  Object.assign(state.round.scope, { studentCount: 14000, classCount: 396, facultyCount: 9, missingCount: 46 });
  const page = await visit(t, state, '&tab=phan-cong', VIEWPORTS[1]);
  await button(page, 'Lớp trưởng 44').waitFor();
  await snapshot(page, 'school', 960);
  const controls = [page.getByRole('searchbox', { name: /Tìm lớp/ }), button(page, 'Khoa'),
    button(page, 'Lớp đánh giá'), page.getByRole('combobox', { name: 'Tình trạng' })];
  const boxes = await Promise.all(controls.map(control => control.boundingBox()));
  assert.ok(boxes.every(b => Math.abs(b.y - boxes[0].y) < 5));
  await button(page, 'Lớp đánh giá').click();
  await page.getByRole('searchbox', { name: 'Tìm lớp', exact: true }).fill('22T38');
  await page.getByRole('checkbox', { name: '22T38', exact: true }).check();
  await page.keyboard.press('Escape');
  await button(page, 'Lớp trưởng 1').waitFor();
  assert.equal(await page.getByRole('button', { name: /^Lớp trưởng ·/ }).count(), 1);
  await button(page, 'Xóa bộ lọc').click();
  await button(page, 'Đại diện Khoa 1').click();
  assert.equal(await page.getByRole('button', { name: /^Lớp trưởng ·/ }).count(), 0);
  await button(page, 'Tất cả').click();
  assert.equal(await page.getByRole('button', { name: /^Khoa .*lớp/ }).count(), 9);
  await ensureExpanded(page);
  const deep = page.getByRole('button', { name: /^Lớp trưởng · Lớp 22T38 ·/ });
  await deep.evaluate(node => node.scrollIntoView({block:'center'}));
  const pinned = await section(page).boundingBox();
  assert.ok(pinned.y >= 39 && pinned.y < 55);
  await section(page).click();
  assert.equal(await deep.count(), 0);
  const search = page.getByRole('searchbox', { name: /Tìm lớp/ });
  await search.fill('22T391');
  await page.getByText('22T391', {exact: true}).waitFor();
  await search.press('Escape');
  assert.equal(await deep.count(), 0);
  assert.deepEqual(state.reads.map(url => url.pathname), [base, base + '/phan-cong']);
});

test('PCM · Tiến độ mở đúng lớp ở chế độ Tất cả, giữ ngữ cảnh khi quay lại', async t => {
  const state = scenario({status:'OPEN'});
  const room = state.overview.classScopes[0];
  state.overview.classScopes.push({...room, classRoundId:'6002', evaluationClassId:'302', name:'22T_DT2',
    advisor:{...room.advisor, issue:'INVALID'}});
  const page = await visit(t, state, '&tab=cong-bo', {width:1366,height:768});
  await button(page, 'Khoa Công nghệ thông tin').click();
  await button(page, '22T_DT1').click();
  await button(page, 'Xem phân công').click();
  await page.getByRole('tab', {name:'Phân công',selected:true}).waitFor();
  await button(page, leaderName).waitFor();
  assert.equal(await page.getByText('22T_DT2').count(), 0);
  assert.equal(await button(page,'Tất cả').getAttribute('aria-pressed'),'true');
  await button(page, 'Xóa bộ lọc').waitFor();
  assert.equal(state.reads.some(url => url.pathname.endsWith('/lua-chon')), false);
  await snapshot(page,'progress-assignment',1366);
  await page.getByRole('tab',{name:'Tiến độ'}).click();
  await button(page,'22T_DT1').waitFor();
  assert.equal(state.writes.length,0);
});

for (const viewport of VIEWPORTS) {
  test('PCM · khóa độc lập, lọc cục bộ, hủy và thay LT tại ' + viewport.width, async t => {
    const state = scenario({ status: 'OPEN' });
    const row = state.overview.classScopes[0];
    row.advisor = { ...row.advisor, issue: 'INVALID', blockedBy: 'SIGNING_UNVERIFIED', allowedActions: [] };
    const page = await visit(t, state, '&tab=phan-cong', viewport);
    await button(page, 'GVCN 1').waitFor();
    const status = page.getByRole('combobox', { name: 'Tình trạng' });
    await status.selectOption('SIGNING_UNVERIFIED');
    await page.getByLabel('GVCN · Chờ xác minh ký số').waitFor();
    assert.equal(await page.getByRole('button',{name:/^GVCN ·/}).count(),0);
    await snapshot(page, 'pending', viewport.width);
    await status.selectOption('reassign');
    await page.getByText(/Không còn vị trí cần xử lý/).waitFor();
    await button(page, 'Tất cả').click();
    const search = page.getByRole('searchbox',{name:/Tìm lớp/});
    await search.fill('nguyen an');
    await button(page, leaderName).waitFor();
    await search.press('Escape');
    assert.equal(await status.inputValue(),'reassign');
    assert.deepEqual(state.reads.map(url => url.pathname), [base, base + '/phan-cong']);
    await button(page, leaderName).click();
    await choice(page,'LEADER').check();
    const reason = page.getByLabel(/Lý do thay đổi/);
    await reason.fill('Thay lớp trưởng theo đề nghị của lớp');
    await snapshot(page, 'change', viewport.width);
    await button(page, 'Hủy').click();
    await button(page, 'Tiếp tục chỉnh sửa').click();
    assert.equal(await button(page,'Lưu và tiếp tục').count(),0);
    await button(page,'Lưu thay đổi').click();
    await page.getByText('Đã thay Lớp trưởng · Lớp 22T_DT1.').waitFor();
    assert.deepEqual(state.writes,[{method:'PUT', endpoint:'/phan-cong/lop/6001', tag:'"class-tag"',
      body:{leaderStudentId:'205',advisorStaffId:'202',reason:'Thay lớp trưởng theo đề nghị của lớp'}}]);
  });
}

test('PCM · đổi đại diện đúng phiên bản Khoa và giữ thay đổi khi chuyển tab', async t => {
  const state = scenario({ status:'OPEN' });
  const page = await visit(t,state);
  await page.getByRole('button',{name:/^Đại diện Khoa ·/}).click();
  await choice(page,'REPRESENTATIVE').check();
  const reason = page.getByLabel(/Lý do thay đổi/);
  await reason.fill('Điều chỉnh đại diện Khoa');
  await page.getByText(/toàn bộ 1 lớp/).waitFor();
  await page.getByRole('tab',{name:'Tiến độ'}).click();
  await button(page,'Khoa Công nghệ thông tin').click();
  await button(page,'22T_DT1').click();
  await page.getByText('Tiến độ lớp 22T_DT1').waitFor();
  assert.equal(await button(page,'Xem phân công').count(),0);
  await page.keyboard.press('Escape');
  await page.getByRole('tab',{name:'Phân công'}).click();
  assert.equal(await reason.inputValue(),'Điều chỉnh đại diện Khoa');
  await button(page,'Lưu thay đổi').click();
  await page.getByText(/Đã thay Đại diện Khoa/).waitFor();
  assert.deepEqual(state.writes,[{method:'PUT',endpoint:'/phan-cong/khoa/5001',tag:'"faculty-tag"',
    body:{representativeStaffId:'208',reason:'Điều chỉnh đại diện Khoa'}}]);
});

test('PCM · toàn đợt 396 lớp, đếm đúng các vị trí lỗi và tìm theo mã trên nhiều Khoa', async t => {
  const state = scenario({ status: 'OPEN' });
  const data = state.overview;
  const [faculty] = data.facultyScopes;
  const [room] = data.classScopes;
  data.facultyScopes = Array.from({ length: 9 }, (_, i) => ({ ...faculty, name: 'Khoa ' + (i + 1),
    facultyRoundId: String(5001 + i), facultyId: String(101 + i) }));
  data.classScopes = Array.from({ length: 396 }, (_, i) => ({
    ...room, classRoundId: String(6001 + i), evaluationClassId: String(301 + i), name: 'K' + String(i + 1).padStart(3, '0') + 'T',
    ballotCount: i < 140 ? 36 : 35, facultyRoundId: String(5001 + Math.floor(i / 44)),
    leader: { ...room.leader, blockedBy: 'SIGNED', allowedActions: [] },
    advisor: i % 99 === 0 ? { ...room.advisor, issue: 'INVALID', assigned: { ...room.advisor.assigned, code:'CB202X' } }
      : { ...room.advisor, assigned: { ...room.advisor.assigned, code: 'CB' + (500 + i) } },
  }));
  data.ballotCount = 14000;
  Object.assign(state.round.scope, {studentCount:14000, classCount:396, facultyCount:9});
  const page = await visit(t, state, '&tab=phan-cong', {width:1366,height:768});
  await button(page,'GVCN 4').click();
  await snapshot(page,'open-school',1366);
  const search = page.getByRole('searchbox',{ name:/Tìm lớp/ });
  await search.fill('CB202X');
  await page.getByText('4 lớp · 4 Khoa phù hợp trong toàn đợt').waitFor();
  await search.press('Escape');
  assert.equal(await button(page,'GVCN 4').getAttribute('aria-pressed'),'true');
  assert.deepEqual(state.reads.map(url => url.pathname), [base, base + '/phan-cong']);
});
