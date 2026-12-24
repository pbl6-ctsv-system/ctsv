import assert from 'node:assert/strict';
import { after, before, test } from 'node:test';
import { openDrlSession, startDrlBrowser, button, VIEWPORTS, assertCleanViewport, assertNoA11yViolations } from './drl-browser.mjs';
import { loginToOverview } from '../admin-browser.mjs';
import { classEndpoint, classFixture } from './class-fixtures.mjs';
import { personalFixture } from './personal-fixtures.mjs';
const output = '../target/drl-ui-compact/class';
let harness;
before(async () => { harness = await startDrlBrowser(output); });
after(async () => { await harness?.close(); });
async function session(t, options = {}) {
  const fixture = classFixture(options);
  const profile = { username: 'lt.demo', accountId: '301', displayName: 'Nguyễn Minh An', functions: [] };
  const { page } = await openDrlSession(t, { ...harness, output, profile, permissions: [], viewport: options.viewport, handleApi: fixture.respond });
  await page.route('**/api/ctsv/nen-tang/toi/quyen-han', route => route.fulfill({ json: {
    authzRevision: 'c3-u1', identity: { userId: '301', studentId: '501', staffId: options.readOnly ? '901' : null }, authFunctions: ['ctsv.access'], platformPermissions: [], managementPermissions: {}, degradedModules: [],
    contextualAreas: { DRL: { LOP: { mode: 'ACTIVE', roleAccess: [{ roleCode: options.readOnly ? 'gvcn' : 'lop_truong', mode: 'ACTIVE' }], navPermissions: ['drl.class.read', ...(options.readOnly ? [] : ['drl.class.manage'])] } } },
  } }));
  await loginToOverview(page, harness.origin, profile);
  await page.goto(harness.origin + '/lop/drl?roundLifecycle=ACTIVE');
  await page.getByRole('heading', { name: 'Danh sách lớp được giao', exact: true }).waitFor();
  return { page, fixture };
}
async function openOverview(page) {
  await page.getByRole('link', { name: 'Mở lớp', exact: true }).click();
  await page.getByRole('heading', { name: 'Tổng quan lớp–đợt', exact: true }).waitFor();
  await page.getByRole('region', { name: 'Danh sách sinh viên, có thể cuộn ngang', exact: true }).waitFor();
}
async function openBallot(page) {
  await openOverview(page);
  await page.getByRole('link', { name: 'Mở phiếu', exact: true }).first().click();
  await page.getByRole('table', { name: 'Bảng chấm điểm lớp', exact: true }).waitFor();
}

test('compact class context keeps identity inline, statuses beside tabs and the roster visible', async t => {
  const { page, fixture } = await session(t, { context: { classCode: '1012114', className: '23RenLuyen_C1', scoreVisible: false } });
  await openOverview(page);
  const context = page.getByRole('region', { name: 'Ngữ cảnh lớp–đợt', exact: true });
  const classFact = context.getByText('Lớp', { exact: true }).locator('..');
  assert.match(await classFact.innerText(), /23RenLuyen_C1.*1012114/);
  const labelBox = await classFact.getByRole('term').boundingBox();
  const valueBox = await classFact.getByRole('definition').boundingBox();
  assert.ok(Math.abs(labelBox.y - valueBox.y) < 6, 'Identity labels and values should share a line');
  const tabBox = await page.getByRole('tab', { name: 'Chấm điểm', exact: true }).boundingBox();
  const statusBox = await context.getByText('Chưa chốt', { exact: true }).boundingBox();
  assert.ok(Math.abs(tabBox.y - statusBox.y) < 20, 'Milestones should share the tab row');
  const roster = page.getByRole('region', { name: 'Danh sách sinh viên, có thể cuộn ngang', exact: true });
  assert.ok((await roster.boundingBox()).y < 450, 'Roster should start in the upper half of a desktop viewport');
  const filters = page.getByRole('search', { name: 'Lọc sinh viên trong lớp', exact: true });
  assert.equal(await filters.getByText('Sĩ số', { exact: true }).count(), 1);
  assert.equal(await filters.getByText('SV đã xác nhận', { exact: true }).count(), 1);
  assert.equal(await button(page, 'Tìm kiếm').count(), 0);
  await assertCleanViewport(page, 'compact overview', output + '/compact-1920.png');
  assert.equal(fixture.writes.length, 0);
});

test('class search filters while typing, preserves status and keeps full-class totals', async t => {
  const { page, fixture } = await session(t);
  await openOverview(page);
  const search = page.getByLabel('Tìm MSSV hoặc họ tên', { exact: true });
  const status = page.getByRole('combobox', { name: 'Trạng thái', exact: true });
  await status.selectOption('WAITING_SELF');
  await search.fill('không tìm thấy');
  await page.waitForURL(url => url.searchParams.get('keyword') === 'không tìm thấy');
  await page.getByText('Không có sinh viên khớp bộ lọc', { exact: true }).waitFor();
  assert.equal(new URL(page.url()).searchParams.get('status'), 'WAITING_SELF');
  const filters = page.getByRole('search', { name: 'Lọc sinh viên trong lớp', exact: true });
  assert.equal(await filters.getByText('Sĩ số', { exact: true }).locator('..').getByRole('definition').innerText(), '2');
  assert.equal(await filters.getByText('SV đã xác nhận', { exact: true }).locator('..').getByRole('definition').innerText(), '1 / 2');
  await button(page, 'Xóa bộ lọc').click();
  await page.getByRole('link', { name: 'Mở phiếu', exact: true }).first().waitFor();
  assert.equal(await search.inputValue(), '');
  assert.equal(await status.inputValue(), 'ALL');
  await search.fill('00010001');
  await page.waitForURL(url => url.searchParams.get('keyword') === '00010001');
  await page.getByRole('link', { name: 'Mở phiếu', exact: true }).waitFor();
  assert.equal(fixture.writes.length, 0);
});

test('a pending class search is canceled when leaving the overview', async t => {
  const { page, fixture } = await session(t);
  await openOverview(page);
  await page.getByLabel('Tìm MSSV hoặc họ tên', { exact: true }).fill('không được tự mở lại lớp');
  await page.getByRole('link', { name: 'Về danh sách lớp', exact: true }).click();
  await page.getByRole('heading', { name: 'Danh sách lớp được giao', exact: true }).waitFor();
  await page.waitForTimeout(400);
  assert.equal(new URL(page.url()).searchParams.get('classRoundId'), null);
  assert.equal(new URL(page.url()).searchParams.get('keyword'), null);
  assert.equal(fixture.writes.length, 0);
});

test('class context separates lifecycle milestones and keeps assessment progress in its tab', async t => {
  const { page, fixture } = await session(t);
  await openOverview(page);
  const context = page.getByRole('region', { name: 'Ngữ cảnh lớp–đợt', exact: true });
  await context.waitFor();
  assert.match(await context.innerText(), /25T1[\s\S]*Đợt đánh giá học kỳ I[\s\S]*Học kỳ I năm học 2025–2026/);
  for (const [label, value] of [['Đợt đánh giá', 'Đang mở'], ['Điểm lớp', 'Chưa chốt'], ['Hồ sơ', 'Chưa kiểm tra']]) {
    assert.equal(await context.getByText(label, { exact: true }).locator('..').getByRole('definition').innerText(), value);
  }
  assert.equal(await context.getByText('SV đã xác nhận', { exact: true }).count(), 0);
  const panel = page.getByRole('tabpanel', { name: 'Chấm điểm', exact: true });
  assert.equal(await panel.getByText('SV đã xác nhận', { exact: true }).count(), 1);
  assert.equal(await panel.getByText('LT thực sự đã chấm', { exact: true }).count(), 1);
  assert.deepEqual(await page.getByRole('tablist', { name: 'Công việc của lớp', exact: true }).getByRole('tab').allTextContents(), ['Chấm điểm', 'Họp lớp', 'Hồ sơ']);
  assert.equal(fixture.writes.length, 0);
});

test('the five-column class roster places confirmation and scoring states beside their scores', async t => {
  const { page, fixture } = await session(t, { ready: true });
  await openOverview(page);
  const table = page.getByRole('region', { name: 'Danh sách sinh viên, có thể cuộn ngang', exact: true });
  assert.deepEqual(await table.getByRole('columnheader').allTextContents(), ['MSSV', 'Họ tên', 'Điểm cá nhân', 'Điểm lớp', 'Thao tác']);
  const confirmed = table.getByRole('row').filter({ hasText: '00010001' }).getByRole('cell');
  assert.equal(await confirmed.count(), 5);
  assert.match(await confirmed.nth(2).innerText(), /^4,0[\s\S]*Đã xác nhận$/);
  assert.match(await confirmed.nth(3).innerText(), /^0,0[\s\S]*Đã chấm[\s\S]*Chưa chính thức$/);
  const unconfirmed = table.getByRole('row').filter({ hasText: '00010002' }).getByRole('cell');
  assert.match(await unconfirmed.nth(2).innerText(), /^0,0[\s\S]*Chưa xác nhận[\s\S]*Đã hết hạn$/);
  assert.match(await unconfirmed.nth(3).innerText(), /^—[\s\S]*Chưa chấm$/);
  assert.equal(fixture.writes.length, 0);
});

test('class roster empty states distinguish a filtered result from an out-of-range page', async t => {
  const { page, fixture } = await session(t);
  await openOverview(page);
  await page.getByLabel('Tìm MSSV hoặc họ tên', { exact: true }).fill('Không tìm thấy');
  await page.waitForURL(url => url.searchParams.get('keyword') === 'Không tìm thấy');
  await page.getByText('Không có sinh viên khớp bộ lọc', { exact: true }).waitFor();
  await button(page, 'Xóa bộ lọc').click();
  await page.getByRole('link', { name: 'Mở phiếu', exact: true }).first().waitFor();
  assert.equal(new URL(page.url()).searchParams.get('keyword'), null);
  await page.goto(harness.origin + '/lop/drl?roundLifecycle=ACTIVE&classRoundId=801&page=1');
  await page.getByText('Trang sinh viên ngoài phạm vi', { exact: true }).waitFor();
  assert.equal(await button(page, 'Xóa bộ lọc').count(), 0);
  await button(page, 'Về trang đầu').click();
  await page.getByRole('link', { name: 'Mở phiếu', exact: true }).first().waitFor();
  assert.equal(new URL(page.url()).searchParams.get('page'), null);
  assert.equal(fixture.writes.length, 0);
});

test('empty class assignments and an empty class roster do not suggest clearing nonexistent filters', async t => {
  const assignments = await session(t, { empty: true });
  await assignments.page.getByText('Chưa có lớp được giao', { exact: true }).waitFor();
  assert.equal(await button(assignments.page, 'Xóa bộ lọc').count(), 0);
  assert.equal(await button(assignments.page, 'Về trang đầu').count(), 0);
  const roster = await session(t, { rows: [] });
  await roster.page.getByRole('link', { name: 'Mở lớp', exact: true }).click();
  await roster.page.getByText('Chưa có sinh viên trong lớp–đợt', { exact: true }).waitFor();
  assert.equal(await button(roster.page, 'Xóa bộ lọc').count(), 0);
  assert.equal(await roster.page.getByRole('combobox', { name: 'Số dòng mỗi trang', exact: true }).count(), 0);
  assert.equal(assignments.fixture.writes.length + roster.fixture.writes.length, 0);
});
test('class lifecycle tabs support keyboard navigation and label their active content', async t => {
  const { page, fixture } = await session(t);
  const active = page.getByRole('tab', { name: 'Hiện hành', exact: true });
  const history = page.getByRole('tab', { name: 'Lịch sử', exact: true });
  await active.focus();
  await active.press('End');
  await page.getByRole('tab', { name: 'Lịch sử', selected: true, exact: true }).waitFor();
  await page.getByText('Đợt đã công bố', { exact: true }).waitFor();
  const panel = page.getByRole('tabpanel');
  assert.equal(await history.getAttribute('aria-controls'), await panel.getAttribute('id'));
  assert.equal(await panel.getAttribute('aria-labelledby'), await history.getAttribute('id'));
  assert.equal(await active.getAttribute('tabindex'), '-1');
  assert.equal(await history.evaluate(node => node === document.activeElement), true);
  assert.equal(new URL(page.url()).searchParams.get('roundLifecycle'), 'HISTORY');
  await history.press('ArrowLeft');
  await page.getByRole('tab', { name: 'Hiện hành', selected: true, exact: true }).waitFor();
  await page.getByRole('link', { name: 'Mở lớp', exact: true }).waitFor();
  assert.equal(new URL(page.url()).searchParams.get('roundLifecycle'), 'ACTIVE');
  assert.equal(await active.evaluate(node => node === document.activeElement), true);
  assert.equal(fixture.writes.length, 0);
  await page.getByRole('heading', { name: 'Danh sách lớp được giao', exact: true }).focus();
  for (const viewport of VIEWPORTS) {
    await page.setViewportSize(viewport);
    await assertCleanViewport(page);
    await page.screenshot({ path: `${output}/class-tabs-${viewport.width}x${viewport.height}.png` });
  }
});

test('small class collections omit unnecessary pagination controls', async t => {
  const { page, fixture } = await session(t);
  await page.getByRole('link', { name: 'Mở lớp', exact: true }).waitFor();
  assert.equal(await page.getByRole('combobox', { name: 'Số dòng mỗi trang', exact: true }).count(), 0);
  assert.equal(await button(page, 'Trang sau').count(), 0);
  await openOverview(page);
  assert.equal(await page.getByRole('link', { name: 'Mở phiếu', exact: true }).count(), 2);
  assert.equal(await page.getByRole('combobox', { name: 'Số dòng mỗi trang', exact: true }).count(), 0);
  assert.equal(await button(page, 'Trang sau').count(), 0);
  await button(page, 'Chốt điểm lớp').click();
  const dialog = page.getByRole('dialog', { name: 'Chốt điểm lớp?', exact: true });
  await dialog.getByText('Còn 1 phiếu chặn chốt.', { exact: true }).waitFor();
  assert.equal(await dialog.getByRole('listitem').count(), 1);
  assert.equal(await dialog.getByRole('combobox', { name: 'Số dòng mỗi trang', exact: true }).count(), 0);
  assert.equal(await button(dialog, 'Trang sau').count(), 0);
  assert.equal(fixture.writes.length, 0);
});

test('out-of-range assigned class pages retain a route back to the first page', async t => {
  const { page, fixture } = await session(t);
  await page.goto(harness.origin + '/lop/drl?roundLifecycle=ACTIVE&page=1');
  await page.getByText('Trang lớp ngoài phạm vi', { exact: true }).waitFor();
  await button(page, 'Về trang đầu').click();
  await page.getByRole('link', { name: 'Mở lớp', exact: true }).waitFor();
  assert.equal(new URL(page.url()).searchParams.get('page'), null);
  assert.equal(await page.getByRole('combobox', { name: 'Số dòng mỗi trang', exact: true }).count(), 0);
  assert.equal(fixture.writes.length, 0);
});

test('class leader opens the assigned class and saves only the original class score strings', async t => {
  const { page, fixture } = await session(t);
  await page.getByRole('link', { name: 'Mở lớp', exact: true }).click();
  await page.getByRole('heading', { name: 'Tổng quan lớp–đợt', exact: true }).waitFor();
  await page.getByRole('link', { name: 'Mở phiếu', exact: true }).first().click();
  await page.getByRole('table', { name: 'Bảng chấm điểm lớp', exact: true }).waitFor();
  const score = page.getByRole('textbox', { name: 'Điểm lớp tiêu chí 1.1', exact: true });
  assert.equal(await score.inputValue(), '2,0');
  await score.fill('2,35');
  await score.press('Tab');
  assert.equal(await score.inputValue(), '2,4');
  await button(page, 'Lưu điểm lớp').click();
  await page.getByText('Đã lưu điểm lớp.', { exact: true }).waitFor();
  assert.deepEqual(fixture.writes[0].body, { scores: [{ criterionId: '101', classScore: '2.35' }, { criterionId: '102', classScore: '2.0' }] });
  assert.equal(fixture.writes[0].headers['if-match'], undefined);
  assert.equal(fixture.writes[0].headers['idempotency-key'], undefined);
});

test('a close HTTP 500 reports an uncertain outcome and offers only a read retry until reconciled', async t => {
  const { page, fixture } = await session(t, { ready: true, uncertainLockStatus: 500, failReadAfterLock: true });
  await openOverview(page);
  await button(page, 'Chốt điểm lớp').click();
  const dialog = page.getByRole('dialog', { name: 'Chốt điểm lớp?', exact: true });
  await dialog.getByText('Đã đủ điều kiện chốt điểm lớp.', { exact: true }).waitFor();
  await button(dialog, 'Chốt điểm lớp').click();
  await page.getByText('Chưa xác định được kết quả chốt. Hãy đọc lại lớp trước khi quyết định chốt tiếp.', { exact: true }).waitFor();
  assert.equal(await page.getByRole('button', { name: 'Chốt điểm lớp', exact: true }).count(), 0);
  fixture.recover();
  await button(page, 'Thử đọc lại').first().click();
  await page.getByRole('region', { name: 'Danh sách sinh viên, có thể cuộn ngang', exact: true }).waitFor();
  assert.equal(fixture.writes.length, 1);
});

test('before the class window only the roster and self confirmation progress are exposed', async t => {
  const { page, fixture } = await session(t, { context: { scoreVisible: false, classStartAt: new Date(Date.now() + 3600000).toISOString() } });
  assert.equal(await page.getByText(/LT đã chấm/).count(), 0);
  await openOverview(page);
  const roster = page.getByRole('region', { name: 'Danh sách sinh viên, có thể cuộn ngang', exact: true });
  assert.deepEqual(await roster.getByRole('columnheader').allTextContents(), ['MSSV', 'Họ tên', 'Điểm cá nhân', 'Điểm lớp', 'Thao tác']);
  assert.equal(await roster.getByText('Đã xác nhận', { exact: true }).count(), 1);
  assert.equal(await roster.getByText('Chưa xác nhận', { exact: true }).count(), 1);
  assert.equal(await roster.getByText(/^[0-9]+,[0-9]$/).count(), 0);
  assert.equal(await roster.getByText('Đã chấm', { exact: true }).count(), 0);
  assert.equal(await roster.getByText('Chưa chấm', { exact: true }).count(), 0);
  assert.equal(await page.getByRole('option', { name: 'Chờ LT chấm', exact: true }).count(), 0);
  assert.equal(await page.getByRole('link', { name: 'Mở phiếu', exact: true }).count(), 0);
  assert.equal(await button(page, 'Chốt điểm lớp').count(), 0);
  assert.equal(fixture.calls.some(call => /\/phieu\/\d+$/.test(call.path)), false);
  await page.goto(harness.origin + '/lop/drl?classRoundId=801&ballotId=701');
  await page.getByRole('alert').filter({ hasText: 'Thao tác hiện chưa được phép theo lịch hoặc trạng thái.' }).waitFor();
  assert.equal(await page.getByRole('table', { name: 'Bảng chấm điểm lớp', exact: true }).count(), 0);
});

test('an advisor sees confirmed self scores without suggestions or class write controls', async t => {
  const { page, fixture } = await session(t, { readOnly: true });
  await openOverview(page);
  assert.equal(await button(page, 'Chốt điểm lớp').count(), 0);
  await page.getByRole('link', { name: 'Mở phiếu', exact: true }).first().click();
  const table = page.getByRole('table', { name: 'Bảng chấm điểm lớp', exact: true });
  await table.waitFor();
  assert.equal(await page.getByText(/Các ô đang gợi ý/).count(), 0);
  assert.equal(await button(page, 'Lưu điểm lớp').count(), 0);
  assert.equal(await table.getByRole('textbox').count(), 0);
  assert.equal(await table.getByRole('row').filter({ hasText: 'Chuyên cần và thái độ học tập' }).getByRole('cell').last().getByText('—', { exact: true }).innerText(), '—');
  assert.match(await table.innerText(), /2,0/);
  assert.equal(fixture.writes.length, 0);
});

test('an advisor reads saved class scores as text with zero retained', async t => {
  const { page, fixture } = await session(t, { readOnly: true, ready: true });
  await openBallot(page);
  const table = page.getByRole('table', { name: 'Bảng chấm điểm lớp', exact: true });
  assert.equal(await table.getByRole('textbox').count(), 0);
  assert.equal(await table.getByRole('row').filter({ hasText: 'Chuyên cần và thái độ học tập' }).getByRole('cell').last().getByText('0,0', { exact: true }).innerText(), '0,0');
  assert.equal(await button(page, 'Lưu điểm lớp').count(), 0);
  assert.equal(fixture.writes.length, 0);
});

test('advisor ballot separates the locked class result from a zero adjustment and a non-assessment zero', async t => {
  const { page, fixture } = await session(t, { readOnly: true, context: {
    classLockedAt: new Date().toISOString(), completedCount: 2, classScoredCount: 1, blockerCount: 0,
  } });
  fixture.scores = fixture.scores.map((row, index) => ({ ...row, classScore: index ? '3.5' : '4.0' }));
  fixture.rows = [
    { ...fixture.rows[0], classScored: true, classScoredAt: new Date().toISOString(), blockingReasons: [],
      lockedClassScoreSource: 'LT_CHAM', lockedClassTotal: '7.5', classTotal: '7.5', classRating: 'Khá',
      officeTotal: '0.0', finalScore: '0.0', finalRating: 'Kém' },
    { ...fixture.rows[1], lockedClassScoreSource: 'KHONG_TU_DANH_GIA', lockedClassTotal: '0.0',
      classTotal: '0.0', classRating: 'Kém', finalScore: '0.0', finalRating: 'Kém' },
  ];
  await openBallot(page);
  const result = page.getByRole('region', { name: 'Kết quả đánh giá' });
  assert.equal(await result.count(), 1);
  const value = label => result.getByText(label, { exact: true }).locator('..').getByRole('definition').allTextContents();
  assert.deepEqual(await value('Điểm lớp chốt'), ['7,5 · Khá', 'LT chấm']);
  assert.deepEqual(await value('Điểm CTSV'), ['0,0']);
  assert.deepEqual(await value('Điểm cuối'), ['0,0 · Kém', 'Chưa chính thức']);
  for (const viewport of VIEWPORTS) {
    await page.setViewportSize(viewport);
    await assertCleanViewport(page, 'adjusted class ballot', `${output}/adjusted-ballot-${viewport.width}.png`);
  }
  await page.setViewportSize(VIEWPORTS[0]);
  await page.getByRole('link', { name: 'Về tổng quan lớp' }).click();
  await page.getByRole('link', { name: 'Mở phiếu', exact: true }).nth(1).click();
  await page.getByRole('table', { name: 'Bảng chấm điểm lớp' }).waitFor();
  assert.equal(await page.getByText('MSSV 00010002', { exact: true }).count(), 1);
  assert.deepEqual(await value('Điểm lớp chốt'), ['0,0 · Kém', 'Không tự đánh giá']);
  assert.deepEqual(await value('Điểm CTSV'), ['—']);
  assert.deepEqual(await value('Điểm cuối'), ['0,0 · Kém', 'Chưa chính thức']);
  const totals = page.getByRole('row').filter({ hasText: 'Tổng điểm' }).getByRole('cell');
  assert.deepEqual(await totals.allTextContents(), ['10,0', '0,0', '0,0']);
  const unscored = page.getByRole('row').filter({ hasText: 'Chuyên cần và thái độ học tập' }).getByRole('cell').last();
  assert.equal(await unscored.getByText('—', { exact: true }).count(), 1);
  assert.equal(await button(page, 'Lưu điểm lớp').count(), 0);
  assert.equal(fixture.writes.length, 0);
});

test('an unconfirmed student never exposes personal draft values or a class suggestion', async t => {
  const { page, fixture } = await session(t);
  await openOverview(page);
  await page.getByRole('link', { name: 'Mở phiếu', exact: true }).nth(1).click();
  await page.getByText('Sinh viên chưa xác nhận phần tự đánh giá. Chưa thể chấm điểm lớp.', { exact: true }).waitFor();
  assert.equal(await button(page, 'Lưu điểm lớp').count(), 0);
  const table = page.getByRole('table', { name: 'Bảng chấm điểm lớp', exact: true });
  assert.equal(await table.getByRole('textbox').count(), 0);
  assert.equal(await table.getByRole('row').filter({ hasText: 'Chuyên cần và thái độ học tập' }).getByRole('cell').last().getByText('—', { exact: true }).innerText(), '—');
  assert.equal(await table.getByRole('cell', { name: '2,0', exact: true }).count(), 0);
  assert.equal(fixture.writes.length, 0);
});

test('saving a real zero and closing the class preserves the two zero sources and the real class-scored counter', async t => {
  const { page, fixture } = await session(t);
  await openBallot(page);
  assert.equal(await button(page, 'Chốt điểm lớp').count(), 0);
  await page.getByRole('textbox', { name: 'Điểm lớp tiêu chí 1.1', exact: true }).fill('0');
  await page.getByRole('textbox', { name: 'Điểm lớp tiêu chí 2.1', exact: true }).fill('0');
  await button(page, 'Lưu điểm lớp').click();
  await page.getByText('Đã lưu điểm lớp.', { exact: true }).waitFor();
  await page.getByRole('link', { name: 'Về tổng quan lớp', exact: true }).click();
  await button(page, 'Chốt điểm lớp').click();
  const dialog = page.getByRole('dialog', { name: 'Chốt điểm lớp?', exact: true });
  await dialog.getByText('Đã đủ điều kiện chốt điểm lớp.', { exact: true }).waitFor();
  await button(dialog, 'Chốt điểm lớp').click();
  await page.getByText('Đã chốt điểm lớp.', { exact: true }).waitFor();
  const context = page.getByRole('region', { name: 'Ngữ cảnh lớp–đợt', exact: true });
  assert.equal(await context.getByText('Điểm lớp', { exact: true }).locator('..').getByRole('definition').innerText(), 'Đã chốt');
  assert.equal(await context.getByText('Hồ sơ', { exact: true }).locator('..').getByRole('definition').innerText(), 'Chưa kiểm tra');
  await page.getByText('Hoàn tất sau chốt', { exact: true }).waitFor();
  const table = page.getByRole('region', { name: 'Danh sách sinh viên, có thể cuộn ngang', exact: true });
  await table.getByText('Không tự đánh giá', { exact: true }).waitFor();
  assert.equal(await table.locator('tbody').getByText('LT chấm', { exact: true }).count(), 1);
  assert.match(await table.getByRole('row').filter({ hasText: '00010001' }).getByRole('cell').nth(3).innerText(), /^0,0[\s\S]*Đã chấm[\s\S]*LT chấm$/);
  assert.match(await table.getByRole('row').filter({ hasText: '00010002' }).getByRole('cell').nth(3).innerText(), /^0,0[\s\S]*Chưa chấm[\s\S]*Không tự đánh giá$/);
  assert.equal(await page.getByText('LT thực sự đã chấm', { exact: true }).locator('..').getByRole('definition').innerText(), '1 / 2');
  assert.equal(await page.getByText('Hoàn tất sau chốt', { exact: true }).locator('..').getByRole('definition').innerText(), '2');
  assert.deepEqual(fixture.writes.map(write => write.method), ['PUT', 'POST']);
  assert.equal(fixture.writes[1].headers['if-match'], undefined);
  assert.equal(fixture.writes[1].headers['idempotency-key'], undefined);
  assert.equal(await button(page, 'Chốt điểm lớp').count(), 0);
});

for (const deniedStatus of ['BLOCKING', 'ALL']) test(`class access lost while reading ${deniedStatus} clears roster, context and close dialog`, async t => {
  const options = {};
  const { page, fixture } = await session(t, options);
  await openOverview(page);
  assert.equal(await page.getByText('00010002', { exact: true }).count(), 1);
  options.deniedStatus = deniedStatus;
  await button(page, 'Chốt điểm lớp').click();
  const error = deniedStatus === 'BLOCKING' ? 'Không tìm thấy lớp hoặc phiếu trong phạm vi được phép.' : 'Bạn không còn quyền thực hiện thao tác này.';
  await page.getByText(error).waitFor({ state: 'attached' });
  assert.equal(await page.getByRole('dialog', { includeHidden: true }).count(), 0);
  assert.equal(await page.getByRole('region', { name: 'Ngữ cảnh lớp–đợt', includeHidden: true }).count(), 0);
  assert.doesNotMatch(await page.locator('body').textContent(), /00010001|00010002|Trần Minh Bình/);
  const readsBeforeRetry = fixture.calls.filter(call => call.path === classEndpoint + '/801').length;
  options.deniedStatus = undefined;
  await button(page, 'Thử đọc lại').click();
  await page.getByText('00010002', { exact: true }).waitFor();
  assert.equal(fixture.calls.filter(call => call.path === classEndpoint + '/801').length, readsBeforeRetry + 1);
  assert.equal(await page.getByRole('dialog').count(), 0);
  assert.equal(fixture.writes.length, 0);
});

test('a blocked close dialog explains the blocker and opens its ballot without sending a close command', async t => {
  const { page, fixture } = await session(t);
  await openOverview(page);
  await button(page, 'Chốt điểm lớp').click();
  const dialog = page.getByRole('dialog', { name: 'Chốt điểm lớp?', exact: true });
  await dialog.getByText('LT chưa lưu đủ điểm', { exact: true }).waitFor();
  assert.equal(await button(dialog, 'Chốt điểm lớp').isDisabled(), true);
  await dialog.getByRole('link', { name: 'Mở phiếu', exact: true }).click();
  await page.getByRole('table', { name: 'Bảng chấm điểm lớp', exact: true }).waitFor();
  assert.equal(fixture.writes.length, 0);
  assert.ok(fixture.calls.some(call => call.path === classEndpoint + '/801/phieu' && new URLSearchParams(call.query).get('status') === 'BLOCKING'));
});

for (const ready of [true, false]) {
  test(`a changed blocker count after the overview prevents closing until reread (initially ready: ${ready})`, async t => {
    const { page, fixture } = await session(t, { ready });
    await openOverview(page);
    // The roster has changed since the overview response, even if its total is now zero.
    const latest = classFixture({ ready: !ready });
    fixture.rows = latest.rows;
    await button(page, 'Chốt điểm lớp').click();
    const dialog = page.getByRole('dialog', { name: 'Chốt điểm lớp?', exact: true });
    await dialog.getByRole('alert').waitFor({ timeout: 3000 });
    assert.equal(await button(dialog, 'Chốt điểm lớp').isDisabled(), true);
    assert.doesNotMatch(await dialog.innerText(), /Còn 0 phiếu chặn|Đã đủ điều kiện/);
    fixture.context = latest.context;
    await button(dialog, 'Thử đọc lại').click();
    await dialog.getByText(ready ? 'Còn 1 phiếu chặn chốt.' : 'Đã đủ điều kiện chốt điểm lớp.', { exact: true }).waitFor();
    assert.equal(await button(dialog, 'Chốt điểm lớp').isEnabled(), !ready);
    assert.equal(fixture.writes.length, 0);
  });
}

test('a changing close condition refreshes the overview and keeps a disabled blocker dialog open', async t => {
  const { page, fixture } = await session(t, { ready: true, lockConflict: true });
  await openOverview(page);
  await button(page, 'Chốt điểm lớp').click();
  const dialog = page.getByRole('dialog', { name: 'Chốt điểm lớp?', exact: true });
  await dialog.getByText('Đã đủ điều kiện chốt điểm lớp.', { exact: true }).waitFor();
  const readsBeforeClose = fixture.calls.filter(call => call.path === classEndpoint + '/801' && call.method === 'GET').length;
  await button(dialog, 'Chốt điểm lớp').click();
  await dialog.getByText('LT chưa lưu đủ điểm', { exact: true }).waitFor();
  assert.equal(await button(dialog, 'Chốt điểm lớp').isDisabled(), true);
  assert.equal(fixture.writes.length, 1);
  assert.equal(fixture.calls.filter(call => call.path === classEndpoint + '/801' && call.method === 'GET').length, readsBeforeClose + 1);
});

test('a successful class save followed by a read failure retries only the read and retains the success notice', async t => {
  const { page, fixture } = await session(t, { failReadAfterWrite: true });
  await openBallot(page);
  await button(page, 'Lưu điểm lớp').click();
  await page.getByText(/Đã ghi thành công, nhưng chưa đọc lại được phiếu/).waitFor();
  await page.getByText('Đã lưu điểm lớp.', { exact: true }).waitFor();
  assert.equal(await button(page, 'Lưu điểm lớp').isDisabled(), true);
  assert.equal(await page.getByRole('textbox', { name: 'Điểm lớp tiêu chí 1.1', exact: true }).inputValue(), '2,0');
  fixture.recover();
  await button(page, 'Thử đọc lại').click();
  await page.getByText(/^Điểm lớp đã lưu/).waitFor();
  assert.equal(await button(page, 'Lưu điểm lớp').isEnabled(), true);
  assert.equal(fixture.writes.length, 1);
});

test('another tab saving while this class ballot is dirty offers a comparison and preserves local input', async t => {
  const { page, fixture } = await session(t);
  await openBallot(page);
  const score = page.getByRole('textbox', { name: 'Điểm lớp tiêu chí 1.1', exact: true });
  await score.fill('3,0');
  fixture.scores = [{ criterionId: '101', selfScore: '2.0', classScore: '4.0' }, { criterionId: '102', selfScore: '2.0', classScore: '1.0' }];
  fixture.rows = fixture.rows.map(row => row.ballotId === '701' ? { ...row, classScored: true, classScoredAt: new Date().toISOString(), classTotal: '5.0', blockingReasons: [] } : row);
  await page.evaluate(() => window.dispatchEvent(new Event('focus')));
  await page.getByText('Bản lưu đã thay đổi ở phiên khác. Đối chiếu với phần đang nhập', { exact: true }).waitFor();
  assert.equal(await score.inputValue(), '3,0');
  await page.getByText('Bản lưu đã thay đổi ở phiên khác. Đối chiếu với phần đang nhập', { exact: true }).click();
  await page.getByText('Đang nhập 3,0 · Đã lưu 4,0', { exact: true }).waitFor();
  await button(page, 'Dùng bản đã lưu').click();
  assert.equal(await score.inputValue(), '4,0');
  assert.equal(fixture.writes.length, 0);
});

test('an invalid unblurred class score in a collapsed group is retained, reopened and focused without a write', async t => {
  const { page, fixture } = await session(t);
  await openBallot(page);
  const score = page.getByRole('textbox', { name: 'Điểm lớp tiêu chí 1.1', exact: true });
  await score.fill('2e0');
  await page.getByRole('button', { name: /1\. Ý thức học tập/ }).click();
  await button(page, 'Lưu điểm lớp').click();
  await page.getByRole('alert').filter({ hasText: 'Có điểm lớp chưa hợp lệ.' }).waitFor();
  assert.equal(await score.inputValue(), '2e0');
  assert.equal(await score.isVisible(), true);
  assert.equal(await score.getAttribute('aria-invalid'), 'true');
  assert.equal(await page.evaluate(() => document.activeElement.id), 'class-score-101');
  assert.equal(fixture.writes.length, 0);
});

for (const issueScope of ['CELL', 'GROUP', 'BALLOT']) {
  test(`a server ${issueScope} class error keeps input and focuses its visible location`, async t => {
    const options = issueScope === 'CELL' ? { writeError: true } : { issueScope };
    const { page, fixture } = await session(t, options);
    await openBallot(page);
    const score = page.getByRole('textbox', { name: 'Điểm lớp tiêu chí 1.1', exact: true });
    await score.fill('3,0');
    await page.getByRole('button', { name: /1\. Ý thức học tập/ }).click();
    await button(page, 'Lưu điểm lớp').click();
    await page.getByRole('alert').filter({ hasText: issueScope === 'CELL' ? 'Có điểm lớp chưa hợp lệ.' : 'Tổng điểm vượt trần.' }).waitFor();
    const expectedFocus = issueScope === 'CELL' ? 'class-score-101' : issueScope === 'GROUP' ? 'class-group-11' : 'class-total';
    assert.equal(await page.evaluate(() => document.activeElement.id), expectedFocus);
    if (issueScope !== 'BALLOT') assert.equal(await score.isVisible(), true);
    if (issueScope === 'BALLOT') await page.getByRole('button', { name: /1\. Ý thức học tập/ }).click();
    assert.equal(await score.inputValue(), '3,0');
    assert.equal(fixture.writes.length, 1);
  });
}

for (const [uncertainStatus, commitBeforeError] of [[500, false], [504, true]]) {
  test(`a class save HTTP ${uncertainStatus} ${commitBeforeError ? 'after' : 'before'} commit requires a read before another write`, async t => {
    const { page, fixture } = await session(t, { uncertainStatus, commitBeforeError });
    await openBallot(page);
    const score = page.getByRole('textbox', { name: 'Điểm lớp tiêu chí 1.1', exact: true });
    await score.fill('3,0');
    await button(page, 'Lưu điểm lớp').click();
    await page.getByText('Chưa xác định được kết quả ghi. Hãy đọc lại phiếu trước khi quyết định ghi tiếp.', { exact: true }).waitFor();
    assert.equal(await score.inputValue(), '3,0');
    assert.equal(await button(page, 'Lưu điểm lớp').isDisabled(), true);
    await button(page, 'Thử đọc lại').click();
    await button(page, 'Lưu điểm lớp').waitFor();
    await page.waitForFunction(() => ![...document.querySelectorAll('button')].find(button => button.textContent === 'Lưu điểm lớp').disabled);
    assert.equal(await score.inputValue(), '3,0');
    assert.equal(fixture.rows[0].classScored, commitBeforeError);
    assert.equal(fixture.writes.length, 1);
  });
}

test('a pending class save cannot be submitted a second time', async t => {
  let release;
  const holdWrite = new Promise(resolve => { release = resolve; });
  t.after(() => release());
  const { page, fixture } = await session(t, { holdWrite });
  await openBallot(page);
  const request = page.waitForRequest(request => request.method() === 'PUT' && request.url().endsWith('/701/diem'));
  await button(page, 'Lưu điểm lớp').click();
  await request;
  assert.equal(await button(page, 'Lưu điểm lớp').isDisabled(), true);
  assert.equal(await page.getByRole('textbox', { name: 'Điểm lớp tiêu chí 1.1', exact: true }).isDisabled(), true);
  await page.evaluate(() => [...document.querySelectorAll('button')].find(button => button.textContent === 'Lưu điểm lớp').click());
  release();
  await page.getByText('Đã lưu điểm lớp.', { exact: true }).waitFor();
  assert.equal(fixture.writes.length, 1);
});

test('a close committed before HTTP 504 is reconciled from the lock marker without another POST', async t => {
  const { page, fixture } = await session(t, { ready: true, uncertainLockStatus: 504, commitLockBeforeError: true });
  await openOverview(page);
  await button(page, 'Chốt điểm lớp').click();
  const dialog = page.getByRole('dialog', { name: 'Chốt điểm lớp?', exact: true });
  await dialog.getByText('Đã đủ điều kiện chốt điểm lớp.', { exact: true }).waitFor();
  await button(dialog, 'Chốt điểm lớp').click();
  await page.getByText('Hoàn tất sau chốt', { exact: true }).waitFor();
  await page.getByText('Không tự đánh giá', { exact: true }).waitFor();
  await page.getByText('Lớp đã chốt điểm. Kết quả đã được đối chiếu từ máy chủ.', { exact: true }).waitFor();
  assert.equal(await button(page, 'Chốt điểm lớp').count(), 0);
  assert.equal(fixture.writes.length, 1);
  assert.ok(fixture.context.classLockedAt);
});

test('a successful close with a read failure retains success and retries only the class read', async t => {
  const { page, fixture } = await session(t, { ready: true, failReadAfterLock: true });
  await openOverview(page);
  await button(page, 'Chốt điểm lớp').click();
  const dialog = page.getByRole('dialog', { name: 'Chốt điểm lớp?', exact: true });
  await dialog.getByText('Đã đủ điều kiện chốt điểm lớp.', { exact: true }).waitFor();
  await button(dialog, 'Chốt điểm lớp').click();
  await page.getByRole('alert').filter({ hasText: 'Đã chốt thành công, nhưng chưa đọc lại được lớp.' }).waitFor();
  await page.getByText('Đã chốt điểm lớp.', { exact: true }).waitFor();
  fixture.recover();
  await button(page, 'Thử đọc lại').first().click();
  await page.getByText('Hoàn tất sau chốt', { exact: true }).waitFor();
  assert.equal(fixture.writes.length, 1);
  assert.equal(await button(page, 'Chốt điểm lớp').count(), 0);
});

test('a class ballot reaching its deadline keeps local scores and stops the save command', async t => {
  const options = { context: { classDeadline: new Date(Date.now() + 60000).toISOString() } };
  const { page, fixture } = await session(t, options);
  await openBallot(page);
  const score = page.getByRole('textbox', { name: 'Điểm lớp tiêu chí 1.1', exact: true });
  await score.fill('3,0');
  fixture.context = { ...fixture.context, classDeadline: new Date(Date.now() - 1000).toISOString() };
  await page.evaluate(() => window.dispatchEvent(new Event('focus')));
  await page.getByText(/Các thay đổi chưa lưu chưa được ghi nhận/).waitFor();
  assert.equal(await score.inputValue(), '3,0');
  assert.equal(await button(page, 'Lưu điểm lớp').isDisabled(), true);
  assert.equal(fixture.writes.length, 0);
});

test('losing read permission clears the student and local class scores from the screen', async t => {
  const options = {};
  const { page, fixture } = await session(t, options);
  await openBallot(page);
  const identity = page.getByRole('region', { name: 'Sinh viên được chấm' });
  assert.equal(await identity.getByText('MSSV 00010001', { exact: true }).count(), 1);
  assert.equal(await identity.getByText('Nguyễn Minh An', { exact: true }).count(), 1);
  assert.equal(await identity.getByText('25T1', { exact: true }).count(), 1);
  await page.getByRole('textbox', { name: 'Điểm lớp tiêu chí 1.1', exact: true }).fill('3,0');
  options.readDenied = true;
  await page.evaluate(() => window.dispatchEvent(new Event('focus')));
  await page.getByRole('alert').filter({ hasText: 'Bạn không còn quyền thực hiện thao tác này.' }).waitFor();
  assert.equal(await page.getByRole('table', { name: 'Bảng chấm điểm lớp', exact: true }).count(), 0);
  assert.equal(await page.getByText(/MSSV 00010001/).count(), 0);
  assert.equal(await identity.count(), 0);
  assert.equal(fixture.writes.length, 0);
});

test('a dirty class ballot confirms leaving and returns to the same roster filters', async t => {
  const { page, fixture } = await session(t);
  await page.goto(harness.origin + '/lop/drl?roundLifecycle=ACTIVE&classRoundId=801&keyword=00010001&status=WAITING_CLASS&size=50');
  await page.getByRole('link', { name: 'Mở phiếu', exact: true }).click();
  await page.getByRole('textbox', { name: 'Điểm lớp tiêu chí 1.1', exact: true }).fill('3,0');
  await page.getByRole('link', { name: 'Về tổng quan lớp', exact: true }).click();
  const dialog = page.getByRole('dialog', { name: 'Rời phiếu?', exact: true });
  await dialog.waitFor();
  await button(dialog, 'Tiếp tục chỉnh sửa').click();
  assert.equal(await page.getByRole('textbox', { name: 'Điểm lớp tiêu chí 1.1', exact: true }).inputValue(), '3,0');
  await page.getByRole('link', { name: 'Về tổng quan lớp', exact: true }).click();
  await button(dialog, 'Bỏ thay đổi và rời').click();
  await page.getByRole('heading', { name: 'Tổng quan lớp–đợt', exact: true }).waitFor();
  const params = new URL(page.url()).searchParams;
  assert.equal(params.get('keyword'), '00010001');
  assert.equal(params.get('status'), 'WAITING_CLASS');
  assert.equal(params.get('size'), '50');
  assert.equal(params.get('ballotId'), null);
  assert.equal(fixture.writes.length, 0);
});

test('history is selected through its lifecycle query and exposes no class close command', async t => {
  const { page, fixture } = await session(t);
  await page.getByRole('tab', { name: 'Lịch sử', exact: true }).click();
  await page.getByText('Đợt đã công bố', { exact: true }).waitFor();
  assert.equal(new URL(page.url()).searchParams.get('roundLifecycle'), 'HISTORY');
  assert.equal(await page.getByRole('tab', { name: 'Lịch sử', exact: true }).getAttribute('aria-selected'), 'true');
  assert.equal(await button(page, 'Chốt điểm lớp').count(), 0);
  assert.ok(fixture.calls.some(call => new URLSearchParams(call.query).get('roundLifecycle') === 'HISTORY'));
});

test('a direct blocking-filter URL displays its real selected state', async t => {
  const { page } = await session(t);
  await page.goto(harness.origin + '/lop/drl?classRoundId=801&status=BLOCKING');
  await page.getByRole('region', { name: 'Danh sách sinh viên, có thể cuộn ngang', exact: true }).waitFor();
  assert.equal(await page.getByRole('combobox', { name: /Trạng thái/ }).inputValue(), 'BLOCKING');
});

for (const trigger of ['focus', 'dialog']) {
  test(`an old overview reads the latest class capability on ${trigger} after another tab saves the last blocker`, async t => {
    const { page, fixture } = await session(t);
    await openOverview(page);
    fixture.context = { ...fixture.context, classScoredCount: 1, blockerCount: 0, allowedActions: ['lockClassScore'] };
    fixture.rows = fixture.rows.map(row => row.ballotId === '701' ? { ...row, classScored: true, classScoredAt: new Date().toISOString(), classTotal: '4.0', blockingReasons: [] } : row);
    if (trigger === 'focus') {
      await page.evaluate(() => window.dispatchEvent(new Event('focus')));
      await page.getByText('Phiếu chặn chốt', { exact: true }).locator('..').getByText('0', { exact: true }).waitFor();
    }
    await button(page, 'Chốt điểm lớp').click();
    const dialog = page.getByRole('dialog', { name: 'Chốt điểm lớp?', exact: true });
    await dialog.getByText('Đã đủ điều kiện chốt điểm lớp.', { exact: true }).waitFor();
    assert.equal(await button(dialog, 'Chốt điểm lớp').isEnabled(), true);
    assert.match(await dialog.innerText(), /LT thực sự đã chấm 1/);
    assert.equal(fixture.writes.length, 0);
    assert.ok(fixture.calls.filter(call => call.path === classEndpoint + '/801' && call.method === 'GET').length >= 2);
  });
}

test('returning from a class overview keeps the assigned list page and size after changing the roster size', async t => {
  const { page, fixture } = await session(t, { pagedClasses: true, readOnly: true });
  makeLargeClass(fixture);
  await button(page, 'Trang sau').click();
  await page.getByText('Hiển thị 21–21 / 21 bản ghi', { exact: true }).waitFor();
  await openOverview(page);
  await page.getByRole('combobox', { name: /Số dòng mỗi trang/ }).selectOption('50');
  await page.getByText('Hiển thị 1–21 / 21 bản ghi', { exact: true }).waitFor();
  await page.getByRole('link', { name: 'Về danh sách lớp', exact: true }).click();
  await page.getByRole('heading', { name: 'Danh sách lớp được giao', exact: true }).waitFor();
  await page.getByText('Hiển thị 21–21 / 21 bản ghi', { exact: true }).waitFor();
  assert.equal(new URL(page.url()).searchParams.get('page'), '1');
  assert.equal(await page.getByRole('combobox', { name: /Số dòng mỗi trang/ }).inputValue(), '20');
  assert.equal(await page.getByRole('link', { name: 'Mở lớp', exact: true }).count(), 1);
});

function makeLargeClass(fixture) {
  fixture.rows = Array.from({ length: 21 }, (_, index) => ({ ...fixture.rows[0], ballotId: String(701 + index), studentId: String(501 + index), studentName: 'Sinh viên thử nghiệm ' + (index + 1), studentCode: '000100' + String(index + 1).padStart(2, '0') }));
  fixture.context = { ...fixture.context, studentCount: 21, selfConfirmedCount: 21, expiredUnconfirmedCount: 0, blockerCount: 21 };
}

test('blocker pagination shows server pages while retaining the full class blocker total', async t => {
  const { page, fixture } = await session(t);
  makeLargeClass(fixture);
  await openOverview(page);
  await button(page, 'Chốt điểm lớp').click();
  const dialog = page.getByRole('dialog', { name: 'Chốt điểm lớp?', exact: true });
  await dialog.getByText('Còn 21 phiếu chặn chốt.', { exact: true }).waitFor();
  assert.equal(await dialog.getByRole('listitem').count(), 20);
  await button(dialog, 'Trang sau').click();
  await dialog.getByText('Hiển thị 21–21 / 21 bản ghi', { exact: true }).waitFor();
  assert.equal(await dialog.getByRole('listitem').count(), 1);
  assert.equal(await dialog.getByText('Còn 21 phiếu chặn chốt.', { exact: true }).count(), 1);
  assert.equal(await button(dialog, 'Chốt điểm lớp').isDisabled(), true);
  assert.equal(fixture.writes.length, 0);
  assert.ok(fixture.calls.some(call => { const query = new URLSearchParams(call.query); return query.get('status') === 'BLOCKING' && query.get('page') === '1' && query.get('size') === '20'; }));
  await dialog.getByRole('combobox', { name: /Số dòng mỗi trang/ }).selectOption('50');
  await dialog.getByText('Hiển thị 1–21 / 21 bản ghi', { exact: true }).waitFor();
  assert.equal(await dialog.getByRole('listitem').count(), 21);
  assert.equal(await dialog.getByRole('combobox', { name: /Số dòng mỗi trang/ }).inputValue(), '50');
  assert.ok(fixture.calls.some(call => { const query = new URLSearchParams(call.query); return query.get('status') === 'BLOCKING' && query.get('page') === '0' && query.get('size') === '50'; }));
});

test('a shrinking blocker list retains recovery without declaring the class ready', async t => {
  const { page, fixture } = await session(t);
  makeLargeClass(fixture);
  await openOverview(page);
  await button(page, 'Chốt điểm lớp').click();
  const dialog = page.getByRole('dialog', { name: 'Chốt điểm lớp?', exact: true });
  await dialog.getByText('Còn 21 phiếu chặn chốt.', { exact: true }).waitFor();
  await button(dialog, 'Trang sau').click();
  await dialog.getByText('Hiển thị 21–21 / 21 bản ghi', { exact: true }).waitFor();
  fixture.rows = fixture.rows.slice(0, 20);
  fixture.context = { ...fixture.context, studentCount: 20, selfConfirmedCount: 20, blockerCount: 20 };
  await page.evaluate(() => window.dispatchEvent(new Event('focus')));
  await dialog.getByText('Trang này không có phiếu chặn.', { exact: true }).waitFor();
  assert.equal(await dialog.getByText('Còn 20 phiếu chặn chốt.', { exact: true }).count(), 1);
  assert.equal(await dialog.getByText('Đã đủ điều kiện chốt điểm lớp.', { exact: true }).count(), 0);
  assert.equal(await dialog.getByRole('listitem').count(), 0);
  await button(dialog, 'Về trang đầu').click();
  await dialog.getByRole('listitem').nth(19).waitFor();
  assert.equal(await dialog.getByRole('listitem').count(), 20);
  assert.equal(await dialog.getByRole('combobox', { name: 'Số dòng mỗi trang', exact: true }).count(), 0);
  assert.equal(await button(dialog, 'Chốt điểm lớp').isDisabled(), true);
  assert.equal(fixture.writes.length, 0);
});

test('returning from a ballot restores the exact server roster page', async t => {
  const { page, fixture } = await session(t);
  makeLargeClass(fixture);
  await openOverview(page);
  await button(page, 'Trang sau').click();
  await page.getByText('Hiển thị 21–21 / 21 bản ghi', { exact: true }).waitFor();
  await page.getByRole('link', { name: 'Mở phiếu', exact: true }).click();
  await page.getByRole('table', { name: 'Bảng chấm điểm lớp', exact: true }).waitFor();
  await page.getByRole('link', { name: 'Về tổng quan lớp', exact: true }).click();
  await page.getByText('Hiển thị 21–21 / 21 bản ghi', { exact: true }).waitFor();
  assert.equal(new URL(page.url()).searchParams.get('page'), '1');
  assert.equal(await page.getByRole('link', { name: 'Mở phiếu', exact: true }).count(), 1);
  assert.equal(fixture.writes.length, 0);
});

test('a late class ballot response cannot replace the student selected after navigation', async t => {
  let release;
  const detailReadDelay = new Promise(resolve => { release = resolve; });
  t.after(() => release());
  const { page, fixture } = await session(t, { delayedBallot: '701', detailReadDelay });
  await openOverview(page);
  const firstRead = page.waitForRequest(request => request.url().endsWith('/801/phieu/701'));
  await page.getByRole('link', { name: 'Mở phiếu', exact: true }).first().click();
  await firstRead;
  await page.getByRole('link', { name: 'Về tổng quan lớp', exact: true }).click();
  await page.getByRole('link', { name: 'Mở phiếu', exact: true }).nth(1).click();
  await page.getByRole('table', { name: 'Bảng chấm điểm lớp', exact: true }).waitFor();
  const unconfirmed = page.getByText('Sinh viên chưa xác nhận phần tự đánh giá. Chưa thể chấm điểm lớp.', { exact: true });
  await unconfirmed.waitFor();
  release();
  await page.waitForLoadState('networkidle');
  assert.equal(await unconfirmed.count(), 1);
  assert.equal(await page.getByRole('textbox', { name: /^Điểm lớp tiêu chí / }).count(), 0);
  assert.equal(await button(page, 'Lưu điểm lớp').count(), 0);
  assert.equal(await page.getByText('Chưa có điểm lớp được lưu. Các ô đang gợi ý từ điểm SV đã xác nhận.', { exact: true }).count(), 0);
  assert.equal(new URL(page.url()).searchParams.get('ballotId'), '702');
  assert.equal(fixture.writes.length, 0);
});

test('a clean class ballot adopts the current saved values when its tab becomes active', async t => {
  const { page, fixture } = await session(t);
  await openBallot(page);
  fixture.scores = [{ criterionId: '101', selfScore: '2.0', classScore: '4.0' }, { criterionId: '102', selfScore: '2.0', classScore: '1.0' }];
  fixture.rows = fixture.rows.map(row => row.ballotId === '701' ? { ...row, classScored: true, classScoredAt: new Date().toISOString(), classTotal: '5.0', blockingReasons: [] } : row);
  await page.evaluate(() => window.dispatchEvent(new Event('focus')));
  await page.getByText(/^Điểm lớp đã lưu/).waitFor();
  assert.equal(await page.getByRole('textbox', { name: 'Điểm lớp tiêu chí 1.1', exact: true }).inputValue(), '4,0');
  assert.equal(await page.getByText(/Thay đổi chưa lưu/).count(), 0);
  assert.equal(fixture.writes.length, 0);
});

test('losing only class write capability preserves local input and leaves the ballot readable', async t => {
  const { page, fixture } = await session(t);
  await openBallot(page);
  const score = page.getByRole('textbox', { name: 'Điểm lớp tiêu chí 1.1', exact: true });
  await score.fill('3,0');
  fixture.rows = fixture.rows.map(row => ({ ...row, allowedActions: [] }));
  await page.evaluate(() => window.dispatchEvent(new Event('focus')));
  await page.getByText(/Các thay đổi chưa lưu chưa được ghi nhận/).waitFor();
  const table = page.getByRole('table', { name: 'Bảng chấm điểm lớp', exact: true });
  assert.equal(await table.getByRole('textbox').count(), 0);
  assert.equal(await table.getByRole('row').filter({ hasText: 'Chuyên cần và thái độ học tập' }).getByRole('cell').last().getByText('3,0', { exact: true }).innerText(), '3,0');
  assert.equal(await button(page, 'Lưu điểm lớp').count(), 0);
  assert.equal(fixture.writes.length, 0);
});

test('a ready class can still be closed after the class score deadline', async t => {
  const { page, fixture } = await session(t, { ready: true, context: { classDeadline: new Date(Date.now() - 1000).toISOString() } });
  await openOverview(page);
  await button(page, 'Chốt điểm lớp').click();
  const dialog = page.getByRole('dialog', { name: 'Chốt điểm lớp?', exact: true });
  await dialog.getByText('Đã đủ điều kiện chốt điểm lớp.', { exact: true }).waitFor();
  assert.equal(await button(dialog, 'Chốt điểm lớp').isEnabled(), true);
  await button(dialog, 'Chốt điểm lớp').click();
  await page.getByText('Đã chốt điểm lớp.', { exact: true }).waitFor();
  assert.deepEqual(fixture.writes.map(write => write.method), ['POST']);
});

test('a pending class close disables confirmation and sends exactly one command', async t => {
  let release;
  const holdLock = new Promise(resolve => { release = resolve; });
  t.after(() => release());
  const { page, fixture } = await session(t, { ready: true, holdLock });
  await openOverview(page);
  await button(page, 'Chốt điểm lớp').click();
  const dialog = page.getByRole('dialog', { name: 'Chốt điểm lớp?', exact: true });
  await dialog.getByText('Đã đủ điều kiện chốt điểm lớp.', { exact: true }).waitFor();
  const request = page.waitForRequest(request => request.method() === 'POST' && request.url().endsWith('/801/chot-diem'));
  await button(dialog, 'Chốt điểm lớp').click();
  await request;
  assert.equal(await button(dialog, 'Chốt điểm lớp').isDisabled(), true);
  assert.equal(await button(dialog, 'Quay lại').isDisabled(), true);
  await button(dialog, 'Chốt điểm lớp').evaluate(element => element.click());
  release();
  await page.getByText('Đã chốt điểm lớp.', { exact: true }).waitFor();
  assert.equal(fixture.writes.length, 1);
});

for (const viewport of VIEWPORTS) test(`wheel scrolling reaches the class ballot footer at ${viewport.width}x${viewport.height}`, async t => {
  const form = personalFixture({ fullForm: true }).detail.form;
  const { page, fixture } = await session(t, { viewport, form });
  await openBallot(page);
  const footer = button(page, 'Lưu điểm lớp');
  assert.ok(await footer.evaluate(element => element.getBoundingClientRect().top > innerHeight));
  const point = await page.getByRole('table', { name: 'Bảng chấm điểm lớp', exact: true }).evaluate(element => {
    const rect = element.getBoundingClientRect();
    return { x: Math.min(rect.right - 20, innerWidth - 30), y: Math.min(rect.top + 100, innerHeight - 100) };
  });
  await page.mouse.move(point.x, point.y);
  await page.mouse.wheel(0, 12000);
  await page.waitForFunction(() => {
    const footer = [...document.querySelectorAll('button')].find(element => element.textContent === 'Lưu điểm lớp');
    const rect = footer?.getBoundingClientRect();
    return rect && rect.top >= 0 && rect.bottom <= innerHeight;
  });
  assert.equal(fixture.writes.length, 0);
  await assertCleanViewport(page);
  await page.screenshot({ path: `${output}/wheel-footer-${viewport.width}.png` });
});

for (const viewport of VIEWPORTS) {
  test(`class list, overview, long ballot and close dialog fit ${viewport.width}x${viewport.height} with local table scrolling`, async t => {
    const form = personalFixture({ fullForm: true }).detail.form;
    const { page } = await session(t, { viewport, form });
    await assertCleanViewport(page, 'class list', `${output}/list-${viewport.width}.png`);
    await assertNoA11yViolations(page, 'class list');
    await openOverview(page);
    await assertCleanViewport(page, 'class overview', `${output}/overview-${viewport.width}.png`);
    await assertNoA11yViolations(page, 'class overview');
    await button(page, 'Chốt điểm lớp').click();
    const dialog = page.getByRole('dialog', { name: 'Chốt điểm lớp?', exact: true });
    await dialog.getByText('LT chưa lưu đủ điểm', { exact: true }).waitFor();
    await assertCleanViewport(page, 'class close dialog', `${output}/close-${viewport.width}.png`);
    await assertNoA11yViolations(page, 'class close dialog');
    await page.keyboard.press('Escape');
    await page.getByRole('link', { name: 'Mở phiếu', exact: true }).first().click();
    const table = page.getByRole('table', { name: 'Bảng chấm điểm lớp', exact: true });
    await table.waitFor();
    await assertCleanViewport(page, 'long class ballot', `${output}/ballot-${viewport.width}.png`);
    await assertNoA11yViolations(page, 'long class ballot');
    assert.equal(await table.getByRole('textbox').count(), 16);
    if (viewport.width < 640) {
      const scroll = page.getByRole('region', { name: 'Bảng điểm lớp, có thể cuộn ngang', exact: true });
      assert.equal(await scroll.evaluate(element => element.scrollWidth > element.clientWidth), true);
      await scroll.evaluate(element => { element.scrollLeft = element.scrollWidth; });
      assert.ok(await scroll.evaluate(element => element.scrollLeft) > 0);
      await page.getByRole('textbox', { name: 'Điểm lớp tiêu chí 1.1', exact: true }).focus();
      await page.screenshot({ path: `${output}/ballot-score-${viewport.width}.png` });
    }
  });
}

for (const viewport of VIEWPORTS) test(`DRL-117 class roster shows final score only for adjustments at ${viewport.width}`, async t => {
  const { page, fixture } = await session(t, { viewport, readOnly: true, context: {
    classLockedAt: '2026-12-22T10:00:00Z', classScoredCount: 1, completedCount: 2, blockerCount: 0,
  } });
  fixture.rows = [
    { ...fixture.rows[0], classTotal: '7.5', classRating: 'Khá', classScored: true,
      officeTotal: '0.0', finalScore: '0.0', finalRating: null, blockingReasons: [] },
    { ...fixture.rows[1], classTotal: '0.0', classRating: 'Kém', finalScore: '0.0', finalRating: 'Kém' },
  ];
  await openOverview(page);
  const adjusted = page.getByRole('row').filter({ hasText: '00010001' });
  const unchanged = page.getByRole('row').filter({ hasText: '00010002' });
  assert.equal(await adjusted.getByText('7,5 Khá', { exact: true }).count(), 1);
  assert.equal(await adjusted.getByText('CTSV 0,0', { exact: true }).count(), 1);
  assert.equal(await adjusted.getByText('Điểm cuối 0,0', { exact: true }).count(), 1);
  assert.equal(await unchanged.getByText('0,0 Kém', { exact: true }).count(), 1);
  assert.equal(await unchanged.getByText(/Điểm cuối/).count(), 0);
  await adjusted.getByText('Điểm cuối 0,0', { exact: true }).scrollIntoViewIfNeeded();
  await assertCleanViewport(page, 'class adjustment', output + '/adjustment-' + viewport.width + '.png');
  assert.equal(fixture.writes.length, 0);
});
