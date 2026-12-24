// From ctsv/frontend: node --test e2e/drl/roster.mjs
// Real Chrome / Vite, synthetic students, stubbed HTTP. SQL guarantees have dedicated server tests.
import assert from 'node:assert/strict';
import { after, before, test } from 'node:test';
import {
  DESKTOP, VIEWPORTS, assertCleanViewport, assertNoA11yViolations, button, collection, openDrlSession, problem, startDrlBrowser,
} from './drl-browser.mjs';
import { rosterScenario } from './roster-fixtures.mjs';

const output = '../target/drl-104-ui';
let harness;

before(async () => { harness = await startDrlBrowser(output); });
after(async () => { await harness?.close(); });

async function visit(t, options = {}, viewport = DESKTOP) {
  const scenario = rosterScenario(options);
  const { page } = await openDrlSession(t, { ...harness, output, viewport, handleApi: scenario.handleApi });
  if (options.browserTime) await page.clock.install({ time: new Date(options.browserTime) });
  const tab = options.legacy ? 'chon-sinh-vien' : 'danh-sach-xet';
  await page.goto(harness.origin + '/quan-ly/drl/dot?roundId=' + scenario.roundId + '&tab=' + tab);
  await page.getByRole('tab', { name: 'Danh sách xét', selected: true }).waitFor();
  return { ...scenario, page };
}

const allStudents = page => page.getByRole('button', { name: /Chọn toàn trường/ });
const save = page => button(page, 'Lưu danh sách');
const dialogOf = (page, name) => page.getByRole('dialog', { name, exact: true });
const student = (page, name) => page.getByRole('checkbox', { name });
const rosterCalls = requests => requests.map(r => r.method + ' ' + r.path);

const bulkLabel = 'Gia hạn tự đánh giá';

async function bulkSession(t, viewport, { fullSchool = false, lost = false } = {}) {
  const initial = fullSchool ? Array.from({ length: 14000 }, (_, i) => String(10001 + i))
    : ['10001', '10002', '10003', '10004'];
  const { page, roundId, requests } = await visit(t, { status: 'OPEN', initial, fullSchool }, viewport);
  const calls = [];
  const path = '/api/ctsv/drl/quan-ly/dot/' + roundId + '/han-tu-danh-gia';
  await page.route('**' + path + '**', route => {
    const req = route.request();
    const preview = req.method() === 'POST' && new URL(req.url()).pathname === path + '/kiem-tra';
    const apply = req.method() === 'PATCH' && new URL(req.url()).pathname === path;
    if (!preview && !apply) return route.fallback();
    const body = req.postDataJSON();
    calls.push({ method: req.method(), body });
    if (apply && lost) return problem(route, 503, 'DEPENDENCY_UNAVAILABLE');
    const selectedCount = body.ballotIds.length;
    // One more student has submitted between preview and save. After a lost response the same
    // preview now finds that all remaining students already have this deadline.
    const confirmedCount = Number(body.ballotIds.includes('910001')) + Number(apply);
    const lockedCount = Number(body.ballotIds.includes('910003'));
    const unchangedCount = lost && calls.length > 1 ? selectedCount - confirmedCount - lockedCount : Number(fullSchool);
    const eligibleCount = selectedCount - confirmedCount - lockedCount - unchangedCount;
    return route.fulfill({ json: { roundId, selectedCount, confirmedCount, lockedCount, unchangedCount,
      eligibleCount, updatedCount: apply ? eligibleCount : 0 } });
  });
  await button(page, bulkLabel).click();
  return { page, calls, requests };
}

async function previewBulk(page) {
  await button(page, 'Tiếp tục').click();
  const dialog = dialogOf(page, bulkLabel);
  await dialog.getByLabel('Hạn mới (giờ Việt Nam)').fill('14/03/2099 12:00');
  await dialog.getByLabel('Lý do').fill('Bổ sung minh chứng');
  await button(dialog, 'Xem trước').click();
  await button(dialog, 'Xác nhận gia hạn').waitFor();
  return dialog;
}

for (const viewport of VIEWPORTS) {
  test(`bulk deadline previews 14k saved ballots and applies once at ${viewport.width}px`, async t => {
    const { page, calls, requests } = await bulkSession(t, viewport, { fullSchool: true });
    await allStudents(page).click();
    const dialog = await previewBulk(page);
    assert.equal(calls.length, 1);
    const { ballotIds, ...fields } = calls[0].body;
    assert.equal(calls[0].method, 'POST');
    assert.equal(ballotIds.length, 14000);
    assert.equal(new Set(ballotIds).size, 14000);
    assert.ok(ballotIds.includes('910001') && ballotIds.includes('924000'));
    assert.deepEqual(fields, { extendedSelfDeadline: '2099-03-14T05:00:00.0000000Z', reason: 'Bổ sung minh chứng' });
    assert.deepEqual(rosterCalls(requests), ['GET /tong-hop']);
    assert.match(await dialog.innerText(), /13\.997/);
    await screenshot(page, 'bulk-preview');
    await button(dialog, 'Xác nhận gia hạn').click();
    await dialog.getByText(/Đã gia hạn.*13\.996/).waitFor();
    assert.deepEqual(calls.map(call => call.method), ['POST', 'PATCH']);
    assert.deepEqual(calls[1].body, calls[0].body);
    await button(dialog, 'Đóng').click();
    await button(page, bulkLabel).waitFor();
  });
}

test('bulk deadline keeps individual exclusions and only previews after an uncertain response', async t => {
  const { page, calls } = await bulkSession(t, DESKTOP, { lost: true });
  await student(page, /Chọn Khoa Công nghệ thông tin/).check();
  await openClass(page, 'Công nghệ thông tin', '22T_DT1');
  await student(page, /Phạm Quốc Cường/).uncheck();
  await page.keyboard.press('Escape');
  await student(page, /Chọn Khoa Điện tử Viễn thông/).check();
  const dialog = await previewBulk(page);
  assert.deepEqual([...calls[0].body.ballotIds].sort(), ['910001', '910002', '910004']);
  await button(dialog, 'Xác nhận gia hạn').click();
  await Promise.all([
    page.waitForResponse(res => res.url().endsWith('/han-tu-danh-gia/kiem-tra')),
    button(dialog, 'Kiểm tra lại').click(),
  ]);
  await dialog.getByText('Không còn phiếu nào cần gia hạn.').waitFor();
  assert.deepEqual(calls.map(call => call.method), ['POST', 'PATCH', 'POST']);
  assert.deepEqual(calls[2].body, calls[0].body);
  assert.equal(await button(dialog, 'Xác nhận gia hạn').isDisabled(), true);
});

test('bulk deadline invalidates a preview when the reason or deadline changes', async t => {
  const { page, calls } = await bulkSession(t, DESKTOP);
  await filter(page, 'Khoa', /Công nghệ thông tin/);
  assert.equal(await button(page, 'Xóa bộ lọc').count(), 1);
  await page.getByRole('button', { name: /Chọn 3 SV/ }).click();
  const dialog = await previewBulk(page);
  assert.deepEqual([...calls[0].body.ballotIds].sort(), ['910001', '910002', '910003']);
  await dialog.getByLabel('Lý do').fill('Điều chỉnh lịch họp');
  assert.equal(await button(dialog, 'Xác nhận gia hạn').count(), 0);
  await button(dialog, 'Xem trước').click();
  await button(dialog, 'Xác nhận gia hạn').waitFor();
  assert.equal(calls[1].body.reason, 'Điều chỉnh lịch họp');
  await dialog.getByLabel('Hạn mới (giờ Việt Nam)').fill('20/03/2099 23:59');
  assert.equal(await button(dialog, 'Xác nhận gia hạn').count(), 0);
  await button(dialog, 'Xem trước').click();
  await button(dialog, 'Xác nhận gia hạn').waitFor();
  assert.equal(calls[2].body.extendedSelfDeadline, '2099-03-20T16:59:00.0000000Z');
  assert.deepEqual(calls.map(call => call.method), ['POST', 'POST', 'POST']);
});

test('bulk deadline is inaccessible through a direct roster link without drl.round.manage', async t => {
  const scenario = rosterScenario({ status: 'OPEN', initial: ['10002'] });
  const { page } = await openDrlSession(t, { ...harness, output, permissions: ['drl.round.read'], handleApi: scenario.handleApi });
  await page.goto(harness.origin + '/quan-ly/drl/dot?roundId=' + scenario.roundId + '&tab=danh-sach-xet');
  await page.getByRole('tab', { name: 'Thông tin & Lịch', selected: true }).waitFor();
  assert.equal(await page.getByRole('tab', { name: 'Danh sách xét' }).count(), 0);
  assert.equal(await button(page, bulkLabel).count(), 0);
  assert.deepEqual(scenario.requests, []);
});

async function assertTableWidth(page) {
  const excess = await page.locator('table[aria-label$="theo Khoa và lớp"]').evaluate(table =>
    table.parentElement.scrollWidth - table.parentElement.clientWidth);
  assert.equal(excess, 0, 'faculty counts and class actions must fit within the roster grid');
}

async function openClass(page, facultyName, className) {
  const expand = page.getByRole('button', { name: new RegExp(facultyName + '.*lớp') });
  if ((await expand.getAttribute('aria-expanded')) !== 'true') await expand.click();
  await assertTableWidth(page);
  await button(page, 'Xem SV lớp ' + className).click();
}

async function screenshot(page, name) {
  const { width, height } = page.viewportSize();
  const label = `${name}-${width}x${height}`;
  await assertCleanViewport(page, label, `${output}/${label}.png`);
  await assertNoA11yViolations(page, label);
}

for (const viewport of VIEWPORTS) {
  test(`14k students at ${viewport.width} px, one compact request, lazy class details, keyboard and Axe`, async t => {
    const { page, requests } = await visit(t, { fullSchool: true }, viewport);
    const pick = allStudents(page);
    await pick.waitFor();
    assert.match(await pick.innerText(), /14\.000/);
    assert.equal(await page.getByRole('tab').count(), 4);
    assert.equal(await page.getByRole('searchbox').count(), 0);
    assert.equal(await page.getByRole('checkbox', { name: /^Chọn Khoa / }).count(), 9);
    await pick.click();
    assert.equal(await save(page).isEnabled(), true);
    assert.equal(await save(page).evaluate(el => el.getBoundingClientRect().bottom <= window.innerHeight),
      true, 'the footer must keep the save action visible');
    await assertTableWidth(page);
    await screenshot(page, 'select');
    assert.deepEqual(rosterCalls(requests), ['GET /tong-hop-lop']);
    assert.equal(requests[0].query.compact, 'true');

    await openClass(page, 'Công nghệ thông tin', '22T_DT1');
    const binh = student(page, /Trần Thị Bình/);
    await binh.waitFor();
    assert.equal(await binh.isChecked(), true);
    await binh.uncheck();
    assert.ok(await page.getByRole('checkbox').count() < 100, 'show only the expanded faculty and one class');
    await screenshot(page, 'students');
    await page.keyboard.press('Escape');
    await binh.waitFor({ state: 'hidden' });
    await page.getByText(/13\.999/).first().waitFor();
    assert.deepEqual(rosterCalls(requests), ['GET /tong-hop-lop', 'GET /ung-vien']);
    assert.equal(requests[1].query.evaluationClassId, '801');
    assert.equal(await page.getByRole('checkbox', { name: 'Chọn lớp 22T_DT1' }).evaluate(c => c.indeterminate), true);
    await page.getByRole('tab', { name: 'Thông tin & Lịch' }).click();
    await page.getByRole('tab', { name: /Danh sách xét/ }).click();
    await page.getByText(/13\.999/).first().waitFor();
    assert.equal(requests.length, 2, 'tab switching must preserve the selection and avoid another school-wide query');
    await page.getByRole('link', { name: 'Đợt đánh giá', exact: true }).click();
    await button(dialogOf(page, 'Rời đợt đánh giá?'), 'Tiếp tục chỉnh sửa').click();
    await save(page).click();
    const dialog = dialogOf(page, 'Xác nhận lưu danh sách xét');
    await button(dialog, 'Xác nhận lưu').waitFor();
    await dialog.getByText(/13\.999 SV · 396 lớp · 9 Khoa/).waitFor();
    const payload = requests.find(r => r.path === '/kiem-tra').body.selection;
    assert.equal(payload.mode, 'STUDENTS');
    assert.equal(new Set(payload.studentIds).size, 13999);
    assert.equal(payload.studentIds.includes('10002'), false);
    assert.equal(payload.studentIds.includes('24000'), true);
    if (viewport === DESKTOP) {
      await button(dialog, 'Xác nhận lưu').click();
      await page.getByRole('tab', { name: /Phân công/, selected: true }).waitFor();
      const writes = requests.filter(r => !r.path && r.method === 'POST');
      assert.equal(writes.length, 1);
      assert.deepEqual(writes[0].body.selection, payload);
    } else {
      await button(dialog, 'Quay lại').click();
      assert.equal(requests.some(r => r.path === '' && r.method !== 'GET'), false);
    }
  });

  test(`saved list at ${viewport.width} px, explicit whole-round lookup without fetching active candidates`, async t => {
    const { page, requests } = await visit(t, { status: 'OPEN', initial: ['10001', '10004'] }, viewport);
    await button(page, 'Tra cứu SV').waitFor();
    await assertTableWidth(page);
    await screenshot(page, 'saved');
    await button(page, 'Tra cứu SV').click();
    const search = page.getByRole('searchbox', { name: /MSSV hoặc họ tên/ });
    await search.fill('nguyen van an');
    assert.deepEqual(rosterCalls(requests), ['GET /tong-hop']);
    await search.press('Enter');
    await page.getByText('Nguyễn Văn An', { exact: true }).waitFor();
    await page.getByText('Đã xác nhận', { exact: true }).waitFor();
    assert.equal(requests[1].query.studentOnly, 'true');
    assert.equal(requests[1].query.keyword, 'nguyen van an');
    await screenshot(page, 'lookup');
    await search.fill('999999');
    await button(page, 'Tìm kiếm').click();
    await page.getByText(/Không tìm thấy sinh viên/).waitFor();
    await button(page, 'Đóng ngăn chi tiết').click();
    assert.deepEqual(rosterCalls(requests), ['GET /tong-hop', 'GET ', 'GET ']);
    await button(page, 'Bổ sung sinh viên').click();
    await button(page, 'Hủy').click();
    await button(page, 'Tra cứu SV').waitFor();
  });
}

for (const viewport of VIEWPORTS) {
  test(`individual deadline grant, edit and revoke at ${viewport.width}px`, async t => {
    const { page, roundId } = await visit(t, { status: 'OPEN', initial: ['10002'] }, viewport);
    let extended = null;
    const writes = [];
    const url = '**/dot/' + roundId + '/phieu/910002/han-tu-danh-gia';
    await page.route(url, route => {
      if (route.request().method() === 'PATCH') {
        const body = route.request().postDataJSON();
        writes.push(body);
        extended = body.extendedSelfDeadline;
      }
      const common = '2099-03-10T16:59:00Z';
      return route.fulfill({ json: { roundId, ballotId: '910002', studentId: '10002', classRoundId: '7801',
        evaluationClassId: '801', studentName: 'Trần Thị Bình', studentCode: '102220002', evaluationClassName: '22T_DT1',
        commonSelfDeadline: common, classDeadline: '2099-03-20T16:59:00Z', classLockedAt: null, selfConfirmed: false,
        extendedSelfDeadline: extended, effectiveSelfDeadline: extended ?? common,
        allowedActions: extended ? ['updateDeadline', 'revokeDeadline'] : ['grantDeadline'] } });
    });
    await button(page, 'Tra cứu SV').click();
    const search = page.getByRole('searchbox', { name: /MSSV/ });
    await search.fill('102220002');
    await search.press('Enter');
    await page.getByText('Trần Thị Bình', { exact: true }).waitFor();
    await button(page, 'Gia hạn').click({ timeout: 3500 });
    const dialog = dialogOf(page, 'Hạn tự đánh giá');
    const time = dialog.getByLabel('Hạn mới (giờ Việt Nam)');
    const reason = dialog.getByLabel('Lý do');
    await button(dialog, 'Chọn lịch gia hạn').click();
    await dialogOf(page, 'Chọn ngày và giờ').waitFor();
    await page.keyboard.press('Escape');
    await dialogOf(page, 'Chọn ngày và giờ').waitFor({ state: 'hidden' });
    await time.fill('10/03/2099 23:59');
    await reason.fill('Kiểm tra hạn');
    assert.equal(await button(dialog, 'Lưu hạn').isEnabled(), false);
    await time.fill('21/03/2099 00:00');
    assert.equal(await button(dialog, 'Lưu hạn').isEnabled(), false);
    await reason.fill('abc');
    await time.fill('11/03/2099 09:30');
    assert.equal(await button(dialog, 'Lưu hạn').isEnabled(), false);
    await reason.fill('  Bổ sung minh chứng  ');
    await screenshot(page, 'deadline');
    await button(dialog, 'Lưu hạn').click();
    await button(page, 'Điều chỉnh hạn').click();
    assert.equal(await time.inputValue(), '11/03/2099 09:30');
    await time.fill('12/03/2099 14:15');
    await reason.fill('Điều chỉnh lịch');
    await button(dialog, 'Lưu hạn').click();
    await dialog.waitFor({ state: 'hidden' });
    await button(page, 'Điều chỉnh hạn').click();
    await dialog.getByLabel('Hủy gia hạn').check();
    await reason.fill('Trở về hạn chung');
    await button(dialog, 'Xác nhận hủy').click();
    await button(page, 'Gia hạn').waitFor();
    assert.deepEqual(writes, [
      { extendedSelfDeadline: '2099-03-11T02:30:00.0000000Z', reason: 'Bổ sung minh chứng' },
      { extendedSelfDeadline: '2099-03-12T07:15:00.0000000Z', reason: 'Điều chỉnh lịch' },
      { extendedSelfDeadline: null, reason: 'Trở về hạn chung' },
    ]);
  });
}

test('deadline rechecks a single result on open and recovers an uncertain write without resending', async t => {
  const { page, roundId } = await visit(t, { status: 'OPEN', initial: ['10002'] });
  let reads = 0;
  let writes = 0;
  await page.route('**/dot/' + roundId + '/phieu/910002/han-tu-danh-gia', route => {
    if (route.request().method() === 'PATCH') {
      writes++;
      return route.fulfill({ status: 503, json: { errorCode: 'DEPENDENCY_UNAVAILABLE' } });
    }
    const common = '2099-03-10T16:59:00Z';
    const extended = ++reads === 1 ? null : writes ? '2099-03-14T05:00:00Z' : '2099-03-12T05:00:00Z';
    return route.fulfill({ json: { roundId, ballotId: '910002', studentId: '10002', classRoundId: '7801',
      evaluationClassId: '801', studentName: 'Trần Thị Bình', studentCode: '102220002', evaluationClassName: '22T_DT1',
      commonSelfDeadline: common, classDeadline: '2099-03-20T16:59:00Z', classLockedAt: null, selfConfirmed: false,
      extendedSelfDeadline: extended, effectiveSelfDeadline: extended ?? common,
      allowedActions: extended ? ['updateDeadline', 'revokeDeadline'] : ['grantDeadline'] } });
  });
  await button(page, 'Tra cứu SV').click();
  const search = page.getByRole('searchbox', { name: /MSSV/ });
  await search.fill('102220002');
  await search.press('Enter');
  await button(page, 'Gia hạn').click();
  const dialog = dialogOf(page, 'Hạn tự đánh giá');
  await dialog.getByLabel('Lý do').waitFor();
  assert.equal(reads, 2);
  const time = dialog.getByLabel('Hạn mới (giờ Việt Nam)');
  await time.fill('14/03/2099 12:00');
  await dialog.getByLabel('Lý do').fill('Gia hạn bổ sung');
  await button(dialog, 'Lưu hạn').click();
  await button(dialog, 'Đọc lại hạn').click();
  await dialog.getByText(/Hạn bổ sung · 14\/03\/2099/).waitFor();
  await button(dialog, 'Đóng').click();
  await page.getByText(/Hạn bổ sung · 14\/03\/2099/).waitFor();
  assert.equal(writes, 1);
});

test('class deadline list is scoped, skips confirmed students and respects locked classes', async t => {
  const { page, roundId } = await visit(t, { status: 'OPEN', initial: ['10001', '10002'] });
  const calls = [];
  await page.route('**/dot/' + roundId + '/han-tu-danh-gia?*', route => {
    const url = new URL(route.request().url());
    calls.push(url.searchParams.get('classRoundId'));
    const common = '2099-03-10T16:59:00Z';
    const item = { roundId, ballotId: '910002', studentId: '10002', classRoundId: '7801',
      evaluationClassId: '801', selfConfirmed: false, classLockedAt: '2099-03-11T00:00:00Z',
      commonSelfDeadline: common, classDeadline: '2099-03-20T16:59:00Z',
      extendedSelfDeadline: null, effectiveSelfDeadline: common, allowedActions: [] };
    return route.fulfill({ json: collection(url, [item], [], { roundId }) });
  });
  await openClass(page, 'Công nghệ thông tin', '22T_DT1');
  await page.getByText('Lớp đã chốt điểm').waitFor();
  assert.deepEqual(calls, ['7801']);
  assert.equal(await button(page, 'Gia hạn').count(), 0);
});

async function filter(page, label, name, role = 'checkbox') {
  await page.getByRole('button', { name: new RegExp('^' + label + '(?:$| )') }).first().click();
  const group = page.getByRole('group', { name: label, exact: true });
  // Selecting the single-choice class type closes the menu immediately.
  await group.getByRole(role, { name }).click();
  if (await group.isVisible()) await page.keyboard.press('Escape');
}

test('five cascading filters retain selections and a recovered first save advances to assignments', async t => {
  const { page, requests, writes, failures } = await visit(t, { legacy: true });
  await allStudents(page).waitFor();
  await filter(page, 'Hệ đào tạo', /Chưa xác định hệ/);
  await page.getByRole('button', { name: /Chọn 1 SV/ }).click();
  await button(page, 'Xóa bộ lọc').click();
  await filter(page, 'Loại lớp', /Lớp ghép/, 'radio');
  await filter(page, 'Khoa', /Điện tử Viễn thông/);
  await filter(page, 'Khóa', /22/);
  await filter(page, 'Hệ đào tạo', /Kỹ sư/);
  await filter(page, 'Lớp đánh giá', /22T_GHEP1/);
  await page.getByRole('button', { name: /Chọn (thêm )?1 SV/ }).click();
  assert.deepEqual(rosterCalls(requests), ['GET /tong-hop-lop']);
  await save(page).click();
  const dialog = dialogOf(page, 'Xác nhận lưu danh sách xét');
  await button(dialog, 'Xác nhận lưu').waitFor();
  await screenshot(page, 'confirm-first');
  failures.push(500);
  await button(dialog, 'Xác nhận lưu').click();
  await button(dialog, 'Kiểm tra biên nhận').click();
  await page.getByRole('tab', { name: /Phân công/, selected: true }).waitFor();
  assert.equal(writes.length, 1);
  assert.equal(writes[0].method, 'POST');
  assert.deepEqual(writes[0].body.selection.studentIds.sort(), ['10003', '10004']);
  assert.ok(writes[0].key);
  assert.equal(requests.find(r => r.path === '/bien-nhan').key, writes[0].key);
  assert.equal(writes[0].body.classAssignments, undefined);
  await page.getByRole('tab', { name: 'Danh sách xét' }).click();
  await button(page, 'Điều chỉnh danh sách').waitFor();
});

test('DRAFT preview detects unavailable students and restores only compatible changes after explicit reload', async t => {
  const { page, requests, writes } = await visit(t, { initial: ['10001'], previewDrift: true });
  await button(page, 'Điều chỉnh danh sách').waitFor();
  assert.equal(await button(page, bulkLabel).count(), 0);
  await button(page, 'Điều chỉnh danh sách').click();
  await student(page, /Chọn Khoa Công nghệ thông tin/).check();
  await student(page, /Chọn Khoa Điện tử Viễn thông/).check();
  await button(page, 'Lưu thay đổi').click();
  const dialog = dialogOf(page, 'Xác nhận điều chỉnh danh sách');
  await button(dialog, 'Tải lại danh sách').click();
  await page.getByText(/Các thay đổi còn phù hợp đã được giữ lại/).waitFor();
  assert.equal(writes.length, 0);
  assert.equal(requests.filter(r => r.path === '/tong-hop').length, 2);
  assert.equal(requests.filter(r => r.path === '/tong-hop-lop').length, 2);
  await button(page, 'Lưu thay đổi').click();
  await dialog.getByText('Phạm vi mới', { exact: true }).waitFor();
  await button(dialog, 'Xác nhận lưu').click();
  await button(page, 'Điều chỉnh danh sách').waitFor();
  assert.equal(writes.length, 1);
  assert.deepEqual(writes[0].body, { addStudentIds: ['10002', '10004'], removeBallotIds: [], changeToken: 'a'.repeat(64) });
});

test('DRAFT edits send only changes, warn on orphan scopes and verify the exact receipt after a lost response', async t => {
  const { page, requests, writes, failures } = await visit(t, { initial: ['10001', '10004'] });
  await button(page, 'Điều chỉnh danh sách').click();
  await student(page, /Chọn Khoa Điện tử Viễn thông/).uncheck();
  await student(page, /Chọn Khoa Công nghệ thông tin/).check();
  await button(page, 'Lưu thay đổi').click();
  const dialog = dialogOf(page, 'Xác nhận điều chỉnh danh sách');
  await dialog.getByText('Phạm vi bị gỡ').waitFor();
  await dialog.getByText(/22T_GHEP1/).waitFor();
  const preview = requests.find(r => r.path === '/kiem-tra');
  assert.equal(preview.etag, undefined);
  assert.deepEqual(Object.keys(preview.body).sort(), ['addStudentIds', 'removeBallotIds']);
  assert.deepEqual(preview.body.removeBallotIds, ['910004']);
  assert.deepEqual([...preview.body.addStudentIds].sort(), ['10002', '10003']);
  failures.push(500);
  await button(dialog, 'Xác nhận lưu').click();
  const verify = button(dialog, 'Kiểm tra biên nhận');
  await verify.waitFor();
  assert.equal(writes.length, 1);
  assert.equal(writes[0].etag, undefined);
  assert.equal(writes[0].method, 'PATCH');
  assert.deepEqual(writes[0].body, { ...preview.body, changeToken: 'a'.repeat(64) });
  assert.equal(await button(dialog, 'Thử lại cùng yêu cầu').isDisabled(), true);
  await verify.click();
  await button(page, 'Điều chỉnh danh sách').waitFor();
  const recovered = requests.find(r => r.path === '/bien-nhan');
  assert.equal(recovered.query.operation, 'EDIT_DRAFT');
  assert.equal(recovered.key, writes[0].key);
  assert.ok(recovered.key);
  assert.equal(writes.length, 1);
  assert.equal(await page.getByRole('tab', { name: /Danh sách xét/, selected: true }).count(), 1);
  assert.equal(requests.some(r => r.path === '/phan-cong'), false);
});

for (const openingAt of ['preview', 'commit']) {
  test(`opening during DRAFT ${openingAt} gives the user an explicit reload and discards the unsaved edit`, async t => {
    const { page, requests, writes } = await visit(t, { initial: ['10001'], openingAt });
    await button(page, 'Điều chỉnh danh sách').click();
    await student(page, /Chọn Khoa Điện tử Viễn thông/).check();
    await button(page, 'Lưu thay đổi').click();
    const dialog = dialogOf(page, 'Xác nhận điều chỉnh danh sách');
    if (openingAt === 'commit') await button(dialog, 'Xác nhận lưu').click();
    await dialog.getByText(/sẽ bỏ các chỉnh sửa danh sách chưa lưu/).waitFor();
    await button(dialog, 'Tải lại đợt').click();
    await button(page, 'Bổ sung sinh viên').waitFor();
    await page.getByText('Đang mở', { exact: true }).waitFor();
    assert.equal(writes.length, openingAt === 'commit' ? 1 : 0);
    assert.equal(requests.filter(r => r.path === '/kiem-tra').length, 1);
    assert.equal(requests.filter(r => r.path === '/tong-hop-lop').length, 1);
    assert.equal(await button(page, 'Điều chỉnh danh sách').count(), 0);
  });
}

test('after an unresolved first save, an explicit reload refreshes the round and makes assignments available', async t => {
  const { page, requests, writes, failures } = await visit(t);
  await student(page, /Chọn Khoa Công nghệ thông tin/).check();
  await save(page).click();
  const dialog = dialogOf(page, 'Xác nhận lưu danh sách xét');
  failures.push(500);
  await button(dialog, 'Xác nhận lưu').click();
  await button(dialog, 'Rời xác nhận').click();
  const atExit = requests.length;
  await button(dialog, 'Đã hiểu, tải lại danh sách').click();
  await button(page, 'Điều chỉnh danh sách').waitFor();
  await page.getByRole('tab', { name: /Phân công/ }).click();
  await page.getByRole('table', { name: 'Phân công' }).waitFor();
  assert.equal(writes.length, 1);
  assert.ok(requests.slice(atExit).every(r => r.method === 'GET'));
  assert.equal(requests.filter(r => r.path === '/phan-cong').length, 1);
});

const syncWarning = dialog => dialog.getByText(/Dữ liệu học vụ đang được đồng bộ/);
const uuidV4 = /^[\da-f]{8}-[\da-f]{4}-4[\da-f]{3}-[89ab][\da-f]{3}-[\da-f]{12}$/;

test('SYNC_IN_PROGRESS reuses the identical reviewed PATCH on explicit retry and reopening', async t => {
  const { page, writes, requests, failures } = await visit(t, { initial: ['10001'] });
  await button(page, 'Điều chỉnh danh sách').click();
  await button(page, 'Bỏ chọn tất cả').click();
  await button(page, 'Lưu thay đổi').click();
  const dialog = dialogOf(page, 'Làm trống danh sách xét?');
  const clear = button(dialog, 'Làm trống danh sách');
  failures.push(503, 503);
  await clear.click();
  await syncWarning(dialog).waitFor();
  assert.equal(writes.length, 1);
  assert.deepEqual(writes[0].body, { addStudentIds: [], removeBallotIds: ['910001'], changeToken: 'a'.repeat(64) });
  assert.match(writes[0].key, uuidV4);
  assert.equal(writes[0].method, 'PATCH');
  await clear.click();
  await button(dialog, 'Quay lại').click();
  assert.equal(writes.length, 2);
  assert.deepEqual(writes[1], writes[0]);
  await button(page, 'Lưu thay đổi').click();
  await clear.click();
  await allStudents(page).waitFor();
  assert.equal(writes.length, 3);
  assert.deepEqual(writes[2], writes[0]);
  assert.equal(requests.some(r => r.path === '/bien-nhan'), false);
});

test('SYNC_IN_PROGRESS keeps the key after reopening, but a changed selection gets a new one', async t => {
  const { page, writes, requests, failures } = await visit(t);
  await allStudents(page).click();
  const dialog = dialogOf(page, 'Xác nhận lưu danh sách xét');
  failures.push(503, 503);
  for (let i = 0; i < 2; ++i) {
    await save(page).click();
    await button(dialog, 'Xác nhận lưu').click();
    await syncWarning(dialog).waitFor();
    await button(dialog, 'Quay lại').click();
  }
  assert.equal(writes.length, 2);
  assert.match(writes[0].key, uuidV4);
  assert.deepEqual(writes[1], writes[0]);
  await student(page, /Chọn Khoa Điện tử Viễn thông/).uncheck();
  await save(page).click();
  await button(dialog, 'Xác nhận lưu').click();
  await page.getByRole('tab', { name: /Phân công/, selected: true }).waitFor();
  assert.equal(writes.length, 3);
  assert.equal(requests.filter(r => r.path === '/kiem-tra').length, 3);
  assert.notEqual(writes[2].key, writes[1].key);
  assert.deepEqual(writes[2].body.selection.studentIds, ['10001', '10002', '10003']);
});

test('IDEMPOTENCY_KEY_REUSED discards a conflicting key, never accepting an unrelated receipt', async t => {
  const { page, writes, requests, failures } = await visit(t);
  await allStudents(page).click();
  const dialog = dialogOf(page, 'Xác nhận lưu danh sách xét');
  failures.push('KEY_REUSED');
  await save(page).click();
  await button(dialog, 'Xác nhận lưu').click();
  await dialog.getByText(/đã được dùng cho một lựa chọn khác/).waitFor();
  assert.equal(await button(dialog, 'Thử lại cùng yêu cầu').count(), 0);
  assert.equal(writes.length, 1);
  await button(dialog, 'Quay lại').click();
  await save(page).click();
  await button(dialog, 'Xác nhận lưu').click();
  await page.getByRole('tab', { name: /Phân công/, selected: true }).waitFor();
  assert.equal(writes.length, 2);
  assert.deepEqual(writes[1].body, writes[0].body);
  assert.notEqual(writes[1].key, writes[0].key);
  assert.equal(requests.some(r => r.path === '/bien-nhan'), false);
});

test('clearing DRAFT rechecks the impact after 409 and enables deletion with the fresh round ETag', async t => {
  const { page, writes, failures } = await visit(t, { initial: ['10001', '10004'] });
  await button(page, 'Điều chỉnh danh sách').click();
  await button(page, 'Bỏ chọn tất cả').click();
  await button(page, 'Lưu thay đổi').click();
  const dialog = dialogOf(page, 'Làm trống danh sách xét?');
  const clear = button(dialog, 'Làm trống danh sách');
  await clear.waitFor();
  await dialog.getByText(/Toàn bộ sinh viên và phân công sẽ được gỡ/).waitFor();
  assert.equal(await dialog.getByText('Phạm vi mới').count(), 0);
  assert.equal(await dialog.getByRole('textbox', { name: /Lý do/ }).count(), 0);
  await screenshot(page, 'confirm-clear');
  assert.equal(writes.length, 0);
  failures.push(409);
  await clear.click();
  await dialog.getByText(/Danh sách xét hoặc phân công vừa thay đổi/).waitFor();
  assert.equal(writes.length, 1);
  assert.equal(writes[0].body.reason, undefined);
  assert.equal(writes[0].body.changeToken, 'a'.repeat(64));
  assert.deepEqual([...writes[0].body.removeBallotIds].sort(), ['910001', '910004']);
  assert.equal(await button(dialog, 'Thử lại cùng yêu cầu').count(), 0);
  await button(dialog, 'Tải lại danh sách').click();
  await page.getByText(/Các thay đổi còn phù hợp đã được giữ lại/).waitFor();
  await button(page, 'Lưu thay đổi').click();
  await clear.waitFor();
  assert.equal(writes.length, 1);
  await clear.click();
  await allStudents(page).waitFor();
  assert.equal(writes.length, 2);
  assert.equal(writes[1].body.changeToken, 'b'.repeat(64));
  assert.deepEqual(writes[1].body.removeBallotIds, writes[0].body.removeBallotIds);
  await page.getByRole('tab', { name: 'Thông tin & Lịch' }).click();
  await button(page, 'Xóa đợt').click();
  const deletion = page.getByRole('dialog', { name: /Xóa đợt đã lập/ });
  await deletion.locator('[name="reason"]').fill('Chọn nhầm học kỳ');
  await button(deletion, 'Xóa đợt').click();
  await button(page, 'Tạo lại từ dữ liệu cũ').waitFor();
  await button(page, 'Tạo đợt').waitFor();
  assert.equal(writes.length, 3);
  assert.deepEqual(writes[2], { method: 'DELETE', etag: '"round-empty"', body: { reason: 'Chọn nhầm học kỳ' } });
});

test('DRAFT clear and re-add returns to assignments, retry after a missing receipt keeps the same command', async t => {
  const { page, requests, writes, failures } = await visit(t, { initial: ['10001'] });
  await button(page, 'Điều chỉnh danh sách').click();
  await button(page, 'Bỏ chọn tất cả').click();
  await button(page, 'Lưu thay đổi').click();
  const dialog = dialogOf(page, 'Làm trống danh sách xét?');
  failures.push(408);
  await button(dialog, 'Làm trống danh sách').click();
  const retry = button(dialog, 'Thử lại cùng yêu cầu');
  await retry.waitFor();
  assert.equal(await retry.isDisabled(), true);
  await page.keyboard.press('Escape');
  assert.equal(await dialog.isVisible(), true, 'Esc must not discard the pending request key');
  assert.equal(await button(dialog, 'Đóng hộp thoại').isDisabled(), true);
  assert.equal(await button(dialog, 'Quay lại').count(), 0);
  await button(dialog, 'Rời xác nhận').click();
  await button(page, 'Ở lại').click();
  await button(dialog, 'Kiểm tra biên nhận').click();
  await dialog.getByText(/Chưa tìm thấy biên nhận/).waitFor();
  assert.equal(writes.length, 1);
  assert.equal(requests.find(r => r.path === '/bien-nhan').key, writes[0].key);
  await retry.click();
  await allStudents(page).waitFor();
  assert.deepEqual(writes[0], writes[1]);
  await student(page, /Chọn Khoa Điện tử Viễn thông/).check();
  await save(page).click();
  failures.push('DETAIL_UNAVAILABLE');
  await button(dialogOf(page, 'Xác nhận lưu danh sách xét'), 'Xác nhận lưu').click();
  await page.getByRole('tab', { name: /Phân công/, selected: true }).waitFor();
  await page.getByText(/Chưa cập nhật được thông tin đợt/).waitFor();
  assert.equal(await page.getByText('Chưa có danh sách xét', { exact: true }).count(), 0);
  await button(page, 'Tải lại').click();
  await page.getByRole('table', { name: 'Phân công' }).waitFor();
  assert.equal(writes.length, 3);
  assert.deepEqual(writes[2].body.selection.studentIds, ['10004']);
  assert.equal(requests.filter(r => r.path === '/phan-cong').length, 1);
});

async function openSupplement(t, suggestions = false) {
  const session = await visit(t, { status: 'OPEN', initial: ['10001'], suggestions, splitClass: !suggestions });
  const { page } = session;
  await button(page, 'Bổ sung sinh viên').click();
  await student(page, /Chọn Khoa Điện tử Viễn thông/).check();
  await button(page, 'Lưu bổ sung').click();
  const dialog = dialogOf(page, 'Xác nhận bổ sung sinh viên');
  await button(dialog, 'Xác nhận bổ sung').waitFor();
  return { ...session, dialog };
}

test('OPEN defaults are suggestions, explicitly posted once per new scope alongside additions', async t => {
  const { dialog, writes } = await openSupplement(t, true);
  await dialog.getByText(/Lê Thành Long/).waitFor();
  await button(dialog, 'Xác nhận bổ sung').click();
  await dialog.waitFor({ state: 'hidden' });
  assert.equal(writes.length, 1);
  assert.deepEqual(writes[0].body, {
    selection: { mode: 'STUDENTS', studentIds: ['10004'] },
    facultyAssignments: { '20': { representativeStaffId: '902' } },
    classAssignments: { '802': { leaderStudentId: '10004', advisorStaffId: '802' } },
  });
});

test('leaving an unresolved OPEN receipt uses a fresh read and never repeats the write', async t => {
  const { page, dialog, requests, writes, failures } = await openSupplement(t, true);
  failures.push(500);
  await button(dialog, 'Xác nhận bổ sung').click();
  await button(dialog, 'Rời xác nhận').click();
  const atExit = requests.length;
  await button(page, 'Đã hiểu, tải lại danh sách').click();
  await button(page, 'Bổ sung sinh viên').waitFor();
  assert.equal(writes.length, 1);
  assert.ok(requests.slice(atExit).some(r => r.path === '/tong-hop'));
  assert.ok(requests.slice(atExit).every(r => r.method === 'GET'));
});

test('OPEN keeps selected students across the browser deadline until the server checks the selection', async t => {
  const { page, requests, writes } = await visit(t, {
    status: 'OPEN', initial: ['10001'], suggestions: true, browserTime: '2099-03-10T16:57:00Z',
  });
  await button(page, 'Bổ sung sinh viên').click();
  const faculty = student(page, /Chọn Khoa Điện tử Viễn thông/);
  await faculty.check();
  await page.clock.fastForward('05:00');
  await page.getByText(/^Lớp bắt đầu ·/).waitFor();
  assert.equal(await faculty.isVisible(), true);
  assert.equal(await faculty.isChecked(), true);
  await button(page, 'Lưu bổ sung').click();
  await button(dialogOf(page, 'Xác nhận bổ sung sinh viên'), 'Xác nhận bổ sung').waitFor();
  assert.deepEqual(requests.find(r => r.path === '/kiem-tra').body.selection.studentIds, ['10004']);
  assert.equal(writes.length, 0);
});

test('OPEN lets a fast browser check the window with the server before starting a selection', async t => {
  const { page, requests } = await visit(t, {
    status: 'OPEN', initial: ['10001'], browserTime: '2099-03-10T17:04:00Z',
  });
  await button(page, 'Tra cứu SV').waitFor();
  assert.deepEqual(rosterCalls(requests), ['GET /tong-hop']);
  const verify = button(page, 'Kiểm tra hạn bổ sung');
  assert.equal(await verify.isVisible(), true);
  await verify.click();
  await student(page, /Chọn Khoa Điện tử Viễn thông/).waitFor();
  assert.deepEqual(rosterCalls(requests), ['GET /tong-hop', 'GET /tong-hop-lop']);
});

test('OPEN server refusal at entry returns to the saved list without a write', async t => {
  const { page, requests, writes } = await visit(t, { status: 'OPEN', initial: ['10001'], expired: true });
  await button(page, 'Kiểm tra hạn bổ sung').click();
  await page.getByText(/Đã hết thời gian bổ sung sinh viên/).waitFor();
  assert.equal(await button(page, 'Kiểm tra hạn bổ sung').count(), 0);
  assert.equal(await button(page, 'Tra cứu SV').isVisible(), true);
  assert.deepEqual(rosterCalls(requests), ['GET /tong-hop', 'GET /tong-hop-lop']);
  assert.equal(writes.length, 0);
});

test('a server-closed OPEN window allows additions again when CTSV extends the common deadline', async t => {
  const { page, dialog, failures, writes } = await openSupplement(t, true);
  // Server reaches the deadline while the local clock is still just before it.
  await page.clock.setFixedTime(new Date('2099-03-10T16:58:59Z'));
  failures.push('WINDOW_CLOSED');
  await button(dialog, 'Xác nhận bổ sung').click();
  await page.getByText(/Đã hết thời gian bổ sung sinh viên/).waitFor();
  assert.equal(await button(page, 'Bổ sung sinh viên').count(), 0);
  await page.getByRole('tab', { name: /Thông tin & Lịch/ }).click();
  await page.locator('[name="schedule.commonSelfDeadline"]').fill('11/03/2099 01:00');
  await button(page, 'Lưu thay đổi').click();
  const adjust = dialogOf(page, 'Xác nhận điều chỉnh lịch');
  await adjust.locator('[name="reason"]').fill('Kéo dài hạn tự đánh giá chung');
  await button(adjust, 'Xác nhận thay đổi').click();
  await page.getByText('Đã lưu thông tin và lịch.').waitFor();
  await page.getByRole('tab', { name: /Danh sách xét/ }).click();
  await button(page, 'Bổ sung sinh viên').click();
  await student(page, /Chọn Khoa Điện tử Viễn thông/).waitFor();
  assert.equal(writes.length, 1);
});

test('OPEN missing assignments, keyboard Escape, changed scope, validation drift and receipt recovery', async t => {
  const { page, dialog, requests, writes, failures } = await openSupplement(t);
  const submit = button(dialog, 'Xác nhận bổ sung');
  const rep = dialog.getByRole('combobox', { name: /Đại diện Khoa/ });
  await rep.waitFor();
  if (await submit.isEnabled()) await submit.click();
  assert.equal(writes.length, 0);
  await rep.click();
  await dialog.getByRole('option', { name: /Lê Thành Long/ }).waitFor();
  await assertNoA11yViolations(page, 'supplementary assignment picker');
  await rep.press('Escape');
  assert.equal(await dialog.isVisible(), true);
  assert.equal(await dialog.getByRole('listbox').count(), 0);
  await rep.click();
  await dialog.getByRole('option', { name: /Lê Thành Long/ }).click();
  await dialog.getByRole('combobox', { name: /Lớp trưởng/ }).click();
  await dialog.getByRole('option', { name: /Hoàng Gia Dũng/ }).click();
  await button(dialog, 'Tất cả Khoa').click();
  await dialog.getByRole('option', { name: /Trần Quang Huy/ }).waitFor();
  await dialog.getByRole('option', { name: /Nguyễn Hải Nam.*Theo phân công Đào tạo/ }).click();
  assert.ok(requests.some(r => r.query?.advisorScope === 'ALL_FACULTIES'));
  await screenshot(page, 'confirm-open');

  failures.push(409, 422, 500);
  await submit.click();
  await dialog.getByText(/Danh sách xét hoặc phân công vừa thay đổi/).waitFor();
  await dialog.getByText(/Lê Thành Long/).waitFor();
  await dialog.getByText(/Nguyễn Hải Nam/).waitFor();
  await submit.click();
  await dialog.getByRole('combobox', { name: /Lớp trưởng.*22T_DT2/ }).click();
  await dialog.getByRole('option', { name: /Võ Thành Đạt/ }).click();
  await dialog.getByRole('combobox', { name: /GVCN.*22T_DT2/ }).click();
  await dialog.getByRole('option', { name: /Nguyễn Hải Nam/ }).click();

  await submit.click();
  await button(dialog, 'Kiểm tra biên nhận').click();
  await button(page, 'Bổ sung sinh viên').waitFor();
  assert.equal(writes.length, 3);
  assert.equal(requests.find(r => r.path === '/bien-nhan').key, writes[2].key);
  assert.deepEqual(writes[2].body.classAssignments['802'], { leaderStudentId: '10004', advisorStaffId: '802' });
  assert.deepEqual(writes[2].body.classAssignments['803'], { leaderStudentId: '10005', advisorStaffId: '802' });
});

for (const status of ['OPEN', 'PUBLISHED']) {
  test(`${status} closed to additions stays readable through old selection links, without current-source requests`, async t => {
    const { page, requests } = await visit(t, { status, expired: true, legacy: true, initial: ['10001'] });
    await button(page, 'Tra cứu SV').waitFor();
    assert.equal(await button(page, bulkLabel).count(), status === 'OPEN' ? 1 : 0);
    assert.equal(await button(page, 'Bổ sung sinh viên').count(), 0);
    assert.equal(await button(page, 'Điều chỉnh danh sách').count(), 0);
    await openClass(page, 'Công nghệ thông tin', '22T_DT1');
    await page.getByText('Nguyễn Văn An').waitFor();
    assert.deepEqual(rosterCalls(requests), ['GET /tong-hop', 'GET ']);
    await assertNoA11yViolations(page, status + ' history');
  });
}
