import assert from 'node:assert/strict';
import { test } from 'node:test';
import { openDrlSession, drlSuite, checkViewports, assertBallotScroll, releasePreviousRead, capture, button, VIEWPORTS, assertCleanViewport, assertNoA11yViolations } from './drl-browser.mjs';
import { loginToOverview } from '../admin-browser.mjs';
import { classEndpoint, classFixture } from './class-fixtures.mjs';
import { personalFixture } from './personal-fixtures.mjs';
const output = '../target/drl-ui-leader/class';
const harness = drlSuite(output);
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
  await page.getByRole('tab',{name:'Sinh viên'}).or(page.getByRole('heading',{name:'Danh sách lớp được giao'})).waitFor();
  return {page,fixture};
}
async function openOverview(page) {
  const tab=page.getByRole('tab',{name:'Sinh viên'});
  if (!await tab.count()) await page.getByRole('link',{name:/Mở lớp/}).first().click();
  await tab.waitFor();
  if (await tab.getAttribute('aria-selected')!=='true') await tab.click();
  await page.getByRole('table').first().waitFor();
}
test('RF active class stays available when history fails', async t => {
  const { page, fixture } = await session(t, { historyFailure: true });
  await openOverview(page);
  assert.equal(fixture.writes.length, 0);
  await page.getByText('Không tải được lịch sử lớp.', {exact: true}).waitFor();
});

test('RF returning to a class refreshes the roster once', async t => {
  const { page, fixture } = await session(t);
  await openOverview(page);
  const count = () => fixture.calls.filter(c => c.path.endsWith('/801/phieu')).length;
  const before = count();
  const refreshed = page.waitForResponse(r => new URL(r.url()).pathname.endsWith('/801/phieu') && r.ok());
  await page.evaluate(async () => {
    document.dispatchEvent(new Event('visibilitychange'));
    await new Promise(resolve => requestAnimationFrame(resolve));
    window.dispatchEvent(new Event('focus'));
  });
  await refreshed;
  await openOverview(page);
  assert.equal(count()-before,1);
  assert.equal(fixture.writes.length,0);
});

async function openBallot(page) {
  await openOverview(page);
  await page.getByRole('link',{name:/^(Xem phiếu|Chấm điểm|Xem\/Sửa)$/}).first().click();
  await page.getByRole('table', { name: 'Bảng chấm điểm lớp', exact: true }).waitFor();
}

test('compact class context keeps identity inline, statuses beside tabs and the roster visible', async t => {
  const { page, fixture } = await session(t, { context: { classCode: '1012114', className: '23RenLuyen_C1', scoreVisible: false } });
  await openOverview(page);
  await page.getByRole('heading',{name:'23RenLuyen_C1',exact:true}).waitFor();
  assert.equal(await page.getByText('1012114',{exact:true}).count(),0);
  await page.getByText('Chờ đánh giá cấp lớp',{exact:true}).waitFor();
  assert.deepEqual(await page.getByRole('columnheader').allTextContents(),['MSSV','Họ tên','Tự đánh giá']);
  const roster = page.getByRole('region', { name: 'Danh sách sinh viên, có thể cuộn ngang', exact: true });
  assert.ok((await roster.boundingBox()).y < 450, 'Roster should start in the upper half of a desktop viewport');
  await page.getByText('Đã xác nhận 1/2',{exact:true}).waitFor();
  await page.getByText('2 sinh viên',{exact:true}).waitFor();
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
  await page.getByText('2 sinh viên',{exact:true}).waitFor();
  await page.getByText(/Đã xác nhận 1\/2/).waitFor();
  await button(page, 'Xóa bộ lọc').click();
  await page.getByRole('link', { name: /^(Chấm điểm|Xem phiếu|Xem\/Sửa)$/ }).first().waitFor();
  assert.equal(await search.inputValue(), '');
  assert.equal(await status.inputValue(), 'ALL');
  await search.fill('00010001');
  await page.waitForURL(url => url.searchParams.get('keyword') === '00010001');
  await page.getByRole('link', { name: /^(Chấm điểm|Xem phiếu|Xem\/Sửa)$/ }).waitFor();
  assert.equal(fixture.writes.length, 0);
});

test('a pending class search is canceled when leaving the overview', async t => {
  const { page, fixture } = await session(t,{pagedClasses:true});
  await openOverview(page);
  await page.clock.install();
  await page.clock.pauseAt(new Date(Date.now() + 1000));
  await page.getByLabel('Tìm MSSV hoặc họ tên', { exact: true }).fill('không được tự mở lại lớp');
  await page.getByRole('link', { name: 'Về danh sách lớp', exact: true }).click();
  await page.getByRole('heading', { name: 'Danh sách lớp được giao', exact: true }).waitFor();
  await page.clock.fastForward(1000);
  assert.equal(new URL(page.url()).searchParams.get('classRoundId'), null);
  assert.equal(new URL(page.url()).searchParams.get('keyword'), null);
  assert.equal(fixture.writes.length, 0);
});

test('class context separates lifecycle milestones and keeps assessment progress in its tab', async t => {
  const { page, fixture } = await session(t);
  await openOverview(page);
  await page.getByRole('heading',{name:'25T1',exact:true}).waitFor();
  await page.getByText('Đang chấm điểm',{exact:true}).waitFor();
  await page.getByRole('tabpanel').getByText(/Đã xác nhận 1\/2.*Đã chấm 0\/2/).waitFor();
  assert.deepEqual(await page.getByRole('tablist', { name: 'Công việc của lớp', exact: true }).getByRole('tab').allTextContents(), ['Sinh viên', 'Họp lớp', 'Hồ sơ lớp']);
  assert.equal(fixture.writes.length, 0);
});

test('the six-column class roster places confirmation and scoring states beside their scores', async t => {
  const { page, fixture } = await session(t, { ready: true });
  await openOverview(page);
  const table = page.getByRole('region', { name: 'Danh sách sinh viên, có thể cuộn ngang', exact: true });
  assert.deepEqual(await table.getByRole('columnheader').allTextContents(), ['MSSV', 'Họ tên', 'Điểm SV', 'Điểm lớp', 'Trạng thái', 'Thao tác']);
  const confirmed = table.getByRole('row').filter({ hasText: '00010001' }).getByRole('cell');
  assert.equal(await confirmed.count(),6);
  assert.equal(await confirmed.nth(2).innerText(),'4,0');
  assert.equal(await confirmed.nth(3).innerText(),'0,0');
  assert.equal(await confirmed.nth(4).innerText(),'Đã chấm');
  const unconfirmed = table.getByRole('row').filter({ hasText: '00010002' }).getByRole('cell');
  assert.equal(await unconfirmed.nth(2).innerText(),'—');
  assert.equal(await unconfirmed.nth(3).innerText(),'—');
  assert.equal(await unconfirmed.nth(4).innerText(),'Hết hạn tự đánh giá');
  assert.equal(fixture.writes.length, 0);
});

test('class roster empty states distinguish a filtered result from an out-of-range page', async t => {
  const { page, fixture } = await session(t);
  await openOverview(page);
  await page.getByLabel('Tìm MSSV hoặc họ tên', { exact: true }).fill('Không tìm thấy');
  await page.waitForURL(url => url.searchParams.get('keyword') === 'Không tìm thấy');
  await page.getByText('Không có sinh viên khớp bộ lọc', { exact: true }).waitFor();
  await button(page, 'Xóa bộ lọc').click();
  await page.getByRole('link', { name: /^(Chấm điểm|Xem phiếu|Xem\/Sửa)$/ }).first().waitFor();
  assert.equal(new URL(page.url()).searchParams.get('keyword'), null);
  await page.goto(harness.origin + '/lop/drl?roundLifecycle=ACTIVE&classRoundId=801&page=1');
  await page.getByText('Trang sinh viên ngoài phạm vi', { exact: true }).waitFor();
  assert.equal(await button(page, 'Xóa bộ lọc').count(), 0);
  await button(page, 'Về trang đầu').click();
  await page.getByRole('link', { name: /^(Chấm điểm|Xem phiếu|Xem\/Sửa)$/ }).first().waitFor();
  assert.equal(new URL(page.url()).searchParams.get('page'), null);
  assert.equal(fixture.writes.length, 0);
});

test('empty class assignments and an empty class roster do not suggest clearing nonexistent filters', async t => {
  const assignments = await session(t, { empty: true });
  await assignments.page.getByText('Không có lớp được phân công', { exact: true }).waitFor();
  assert.equal(await button(assignments.page, 'Xóa bộ lọc').count(), 0);
  assert.equal(await button(assignments.page, 'Về trang đầu').count(), 0);
  const roster = await session(t, { rows: [] });
  await roster.page.getByText('Chưa có sinh viên trong lớp–đợt', { exact: true }).waitFor();
  assert.equal(await button(roster.page, 'Xóa bộ lọc').count(), 0);
  assert.equal(await roster.page.getByRole('combobox', { name: 'Số dòng mỗi trang', exact: true }).count(), 0);
  assert.equal(assignments.fixture.writes.length + roster.fixture.writes.length, 0);
});
test('class lifecycle tabs support keyboard navigation and label their active content', async t => {
  const { page, fixture } = await session(t,{pagedClasses:true});
  const active = page.getByRole('tab', { name: 'Hiện hành', exact: true });
  const history = page.getByRole('tab', { name: 'Lịch sử', exact: true });
  await active.focus();
  await active.press('End');
  await page.getByRole('tab', { name: 'Lịch sử', selected: true, exact: true }).waitFor();
  await page.getByText('Đợt đã công bố', { exact: true }).first().waitFor();
  const panel = page.getByRole('tabpanel');
  assert.equal(await history.getAttribute('aria-controls'), await panel.getAttribute('id'));
  assert.equal(await panel.getAttribute('aria-labelledby'), await history.getAttribute('id'));
  assert.equal(await active.getAttribute('tabindex'), '-1');
  assert.equal(await history.evaluate(node => node === document.activeElement), true);
  assert.equal(new URL(page.url()).searchParams.get('roundLifecycle'), 'HISTORY');
  await history.press('ArrowLeft');
  await page.getByRole('tab', { name: 'Hiện hành', selected: true, exact: true }).waitFor();
  await page.getByRole('link', { name: /Mở lớp/ }).first().waitFor();
  assert.equal(new URL(page.url()).searchParams.get('roundLifecycle'), 'ACTIVE');
  assert.equal(await active.evaluate(node => node === document.activeElement), true);
  assert.equal(fixture.writes.length, 0);
  await page.getByRole('heading', { name: 'Danh sách lớp được giao', exact: true }).focus();
  for (const viewport of VIEWPORTS) {
    await page.setViewportSize(viewport);
    await assertCleanViewport(page);
    await capture(page, `${output}/class-tabs-${viewport.width}x${viewport.height}.png`, { intermediate: true });
  }
});

test('small class collections omit unnecessary pagination controls', async t => {
  const { page, fixture } = await session(t);
  assert.equal(await page.getByRole('combobox', { name: 'Số dòng mỗi trang', exact: true }).count(), 0);
  assert.equal(await button(page, 'Trang sau').count(), 0);
  await openOverview(page);
  assert.equal(await page.getByRole('link', { name: /^(Chấm điểm|Xem phiếu|Xem\/Sửa)$/ }).count(), 1);
  assert.equal(await page.getByRole('combobox', { name: 'Số dòng mỗi trang', exact: true }).count(), 0);
  assert.equal(await button(page, 'Trang sau').count(), 0);
  await button(page, 'Kiểm tra và chốt điểm').click();
  const dialog = page.getByRole('dialog', { name: 'Chốt điểm lớp?', exact: true });
  await dialog.getByText('Còn 1 phiếu chặn chốt.', { exact: true }).waitFor();
  assert.equal(await dialog.getByRole('listitem').count(), 1);
  assert.equal(await dialog.getByRole('combobox', { name: 'Số dòng mỗi trang', exact: true }).count(), 0);
  assert.equal(await button(dialog, 'Trang sau').count(), 0);
  assert.equal(fixture.writes.length, 0);
});

test('out-of-range assigned class pages retain a route back to the first page', async t => {
  const { page, fixture } = await session(t,{pagedClasses:true});
  await page.goto(harness.origin + '/lop/drl?roundLifecycle=ACTIVE&page=3');
  await page.getByText('Trang lớp ngoài phạm vi', { exact: true }).waitFor();
  await button(page, 'Về trang đầu').click();
  await page.getByRole('link', { name: /Mở lớp/ }).first().waitFor();
  assert.equal(new URL(page.url()).searchParams.get('page'), null);
  assert.equal(await page.getByRole('combobox', { name: 'Số dòng mỗi trang', exact: true }).count(), 1);
  assert.equal(fixture.writes.length, 0);
});

test('class leader opens the assigned class and saves only the original class score strings', async t => {
  const { page, fixture } = await session(t);
  await openOverview(page);
  await page.getByRole('link', { name: /^(Chấm điểm|Xem phiếu|Xem\/Sửa)$/ }).first().click();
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
  await button(page, 'Kiểm tra và chốt điểm').click();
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
  assert.deepEqual(await roster.getByRole('columnheader').allTextContents(),['MSSV','Họ tên','Tự đánh giá']);
  assert.equal(await roster.getByText('Đã xác nhận', { exact: true }).count(), 1);
  assert.equal(await roster.getByText('Chưa xác nhận', { exact: true }).count(), 1);
  assert.equal(await roster.getByText(/^[0-9]+,[0-9]$/).count(), 0);
  assert.equal(await roster.getByText('Đã chấm', { exact: true }).count(), 0);
  assert.equal(await roster.getByText('Chưa chấm', { exact: true }).count(), 0);
  assert.equal(await page.getByRole('option', { name: 'Chờ LT chấm', exact: true }).count(), 0);
  assert.equal(await page.getByRole('link', { name: /^(Chấm điểm|Xem phiếu|Xem\/Sửa)$/ }).count(), 0);
  assert.equal(await button(page, 'Kiểm tra và chốt điểm').count(), 0);
  assert.equal(fixture.calls.some(call => /\/phieu\/\d+$/.test(call.path)), false);
  await page.goto(harness.origin + '/lop/drl?classRoundId=801&ballotId=701');
  await page.getByRole('alert').filter({ hasText: 'Thao tác hiện chưa được phép theo lịch hoặc trạng thái.' }).waitFor();
  assert.equal(await page.getByRole('table', { name: 'Bảng chấm điểm lớp', exact: true }).count(), 0);
});

test('an advisor sees confirmed self scores without suggestions or class write controls', async t => {
  const { page, fixture } = await session(t, { readOnly: true });
  await openOverview(page);
  assert.equal(await button(page, 'Kiểm tra và chốt điểm').count(), 0);
  await page.getByRole('link', { name: 'Xem phiếu', exact: true }).first().click();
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
  await page.getByRole('link', { name: 'Danh sách sinh viên' }).click();
  await page.getByRole('link', { name: 'Xem phiếu', exact: true }).nth(1).click();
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
  assert.equal(await page.getByRole('row').filter({hasText:'00010002'}).getByRole('link').count(),0);
  await page.goto(harness.origin+'/lop/drl?classRoundId=801&ballotId=702');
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
  assert.equal(await button(page, 'Kiểm tra và chốt điểm').count(), 0);
  await page.getByRole('textbox', { name: 'Điểm lớp tiêu chí 1.1', exact: true }).fill('0');
  await page.getByRole('textbox', { name: 'Điểm lớp tiêu chí 2.1', exact: true }).fill('0');
  await button(page, 'Lưu điểm lớp').click();
  await page.getByText('Đã lưu điểm lớp.', { exact: true }).waitFor();
  await page.getByRole('link', { name: 'Danh sách sinh viên', exact: true }).click();
  await button(page, 'Kiểm tra và chốt điểm').click();
  const dialog = page.getByRole('dialog', { name: 'Chốt điểm lớp?', exact: true });
  await dialog.getByText('Đã đủ điều kiện chốt điểm lớp.', { exact: true }).waitFor();
  await button(dialog, 'Chốt điểm lớp').click();
  await page.getByText('Đã chốt điểm lớp.', { exact: true }).waitFor();
  await page.getByText('Đã chốt điểm',{exact:true}).waitFor();
  await page.getByText('1 sinh viên được chấm · 1 sinh viên không tự đánh giá').waitFor();
  const table = page.getByRole('region', { name: 'Danh sách sinh viên, có thể cuộn ngang', exact: true });
  await table.getByText('Không tự đánh giá', { exact: true }).waitFor();
  assert.equal(await table.locator('tbody').getByText('LT chấm', { exact: true }).count(), 1);
  for (const code of ['00010001','00010002']) {
    assert.equal(await table.getByRole('row').filter({hasText:code}).getByRole('cell').nth(3).innerText(),'0,0');
  }
  assert.deepEqual(fixture.writes.map(write => write.method), ['PUT', 'POST']);
  assert.equal(fixture.writes[1].headers['if-match'], undefined);
  assert.equal(fixture.writes[1].headers['idempotency-key'], undefined);
  assert.equal(await button(page, 'Kiểm tra và chốt điểm').count(), 0);
});

for (const deniedStatus of ['BLOCKING', 'ALL']) test(`class access lost while reading ${deniedStatus} clears roster, context and close dialog`, async t => {
  const options = {};
  const { page, fixture } = await session(t, options);
  await openOverview(page);
  assert.equal(await page.getByText('00010002', { exact: true }).count(), 1);
  options.deniedStatus = deniedStatus;
  await button(page, 'Kiểm tra và chốt điểm').click();
  await page.getByText('Không còn quyền xem dữ liệu lớp').waitFor();
  assert.equal(await page.getByRole('dialog', { includeHidden: true }).count(), 0);
  assert.equal(await page.getByRole('heading',{name:'25T1',includeHidden:true}).count(),0);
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
  await button(page, 'Kiểm tra và chốt điểm').click();
  const dialog = page.getByRole('dialog', { name: 'Chốt điểm lớp?', exact: true });
  await dialog.getByText('LT chưa lưu đủ điểm', { exact: true }).waitFor();
  assert.equal(await button(dialog, 'Chốt điểm lớp').isDisabled(), true);
  await dialog.getByRole('link', { name: /^(Chấm điểm|Xem phiếu|Xem\/Sửa)$/ }).click();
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
    await button(page, 'Kiểm tra và chốt điểm').click();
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
  await button(page, 'Kiểm tra và chốt điểm').click();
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
  await button(page, 'Kiểm tra và chốt điểm').click();
  const dialog = page.getByRole('dialog', { name: 'Chốt điểm lớp?', exact: true });
  await dialog.getByText('Đã đủ điều kiện chốt điểm lớp.', { exact: true }).waitFor();
  await button(dialog, 'Chốt điểm lớp').click();
  await page.getByText('Đã chốt điểm',{exact:true}).waitFor();
  await page.getByText('Không tự đánh giá', { exact: true }).waitFor();
  await page.getByText('Lớp đã chốt điểm. Kết quả đã được đối chiếu từ máy chủ.', { exact: true }).waitFor();
  assert.equal(await button(page, 'Kiểm tra và chốt điểm').count(), 0);
  assert.equal(fixture.writes.length, 1);
  assert.ok(fixture.context.classLockedAt);
});

test('a successful close with a read failure retains success and retries only the class read', async t => {
  const { page, fixture } = await session(t, { ready: true, failReadAfterLock: true });
  await openOverview(page);
  await button(page, 'Kiểm tra và chốt điểm').click();
  const dialog = page.getByRole('dialog', { name: 'Chốt điểm lớp?', exact: true });
  await dialog.getByText('Đã đủ điều kiện chốt điểm lớp.', { exact: true }).waitFor();
  await button(dialog, 'Chốt điểm lớp').click();
  await page.getByRole('alert').filter({ hasText: 'Đã chốt thành công, nhưng chưa đọc lại được lớp.' }).waitFor();
  await page.getByText('Đã chốt điểm lớp.', { exact: true }).waitFor();
  fixture.recover();
  await button(page, 'Thử đọc lại').first().click();
  await page.getByText('Đã chốt điểm',{exact:true}).waitFor();
  assert.equal(fixture.writes.length, 1);
  assert.equal(await button(page, 'Kiểm tra và chốt điểm').count(), 0);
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
  await page.getByRole('link', { name: /^(Chấm điểm|Xem phiếu|Xem\/Sửa)$/ }).click();
  await page.getByRole('textbox', { name: 'Điểm lớp tiêu chí 1.1', exact: true }).fill('3,0');
  await page.getByRole('link', { name: 'Danh sách sinh viên', exact: true }).click();
  const dialog = page.getByRole('dialog', { name: 'Rời phiếu?', exact: true });
  await dialog.waitFor();
  await button(dialog, 'Tiếp tục chỉnh sửa').click();
  assert.equal(await page.getByRole('textbox', { name: 'Điểm lớp tiêu chí 1.1', exact: true }).inputValue(), '3,0');
  await page.getByRole('link', { name: 'Danh sách sinh viên', exact: true }).click();
  await button(dialog, 'Bỏ thay đổi và rời').click();
  await page.getByRole('tab',{name:'Sinh viên',selected:true}).waitFor();
  const params = new URL(page.url()).searchParams;
  assert.equal(params.get('keyword'), '00010001');
  assert.equal(params.get('status'), 'WAITING_CLASS');
  assert.equal(params.get('size'), '50');
  assert.equal(params.get('ballotId'), null);
  assert.equal(fixture.writes.length, 0);
});

test('history is selected through its lifecycle query and exposes no class close command', async t => {
  const { page, fixture } = await session(t);
  await button(page,'Đổi lớp').click();
  await page.getByText('Đợt đã công bố', { exact: true }).first().waitFor();
  assert.equal(new URL(page.url()).searchParams.get('roundLifecycle'), 'HISTORY');
  assert.equal(await page.getByRole('tab', { name: 'Lịch sử', exact: true }).getAttribute('aria-selected'), 'true');
  assert.equal(await button(page, 'Kiểm tra và chốt điểm').count(), 0);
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
      await page.getByText(/Đã chấm 1\/2/).waitFor();
    }
    await button(page, 'Kiểm tra và chốt điểm').click();
    const dialog = page.getByRole('dialog', { name: 'Chốt điểm lớp?', exact: true });
    await dialog.getByText('Đã đủ điều kiện chốt điểm lớp.', { exact: true }).waitFor();
    assert.equal(await button(dialog, 'Chốt điểm lớp').isEnabled(), true);
    assert.match(await dialog.innerText(), /Đã chấm 1/);
    assert.equal(fixture.writes.length, 0);
    assert.ok(fixture.calls.filter(call => call.path === classEndpoint + '/801' && call.method === 'GET').length >= 2);
  });
}

test('returning from a class overview keeps the assigned list page and size after changing the roster size', async t => {
  const { page, fixture } = await session(t, { pagedClasses: true, readOnly: true, context:{className:"Z25T1"} });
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
  await button(page, 'Kiểm tra và chốt điểm').click();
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
  await button(page, 'Kiểm tra và chốt điểm').click();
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
  await page.reload();
  await page.getByRole('tab',{name:'Sinh viên'}).waitFor();
  await openOverview(page);
  await button(page, 'Trang sau').click();
  await page.getByText('Hiển thị 21–21 / 21 bản ghi', { exact: true }).waitFor();
  await page.getByRole('link', { name: /^(Chấm điểm|Xem phiếu|Xem\/Sửa)$/ }).click();
  await page.getByRole('table', { name: 'Bảng chấm điểm lớp', exact: true }).waitFor();
  await page.getByRole('link', { name: 'Danh sách sinh viên', exact: true }).click();
  await page.getByText('Hiển thị 21–21 / 21 bản ghi', { exact: true }).waitFor();
  assert.equal(new URL(page.url()).searchParams.get('page'), '1');
  assert.equal(await page.getByRole('link', { name: /^(Chấm điểm|Xem phiếu|Xem\/Sửa)$/ }).count(), 1);
  assert.equal(fixture.writes.length, 0);
});

test('a late class ballot response cannot replace the student selected after navigation', async t => {
  let release;
  const detailReadDelay = new Promise(resolve => { release = resolve; });
  t.after(() => release());
  const { page, fixture } = await session(t, { delayedBallot: '701', detailReadDelay });
  await openOverview(page);
  const firstRead = page.waitForRequest(request => request.url().endsWith('/801/phieu/701'));
  await page.getByRole('link', { name: /^(Chấm điểm|Xem phiếu|Xem\/Sửa)$/ }).first().click();
  await firstRead;
  await page.getByRole('link', { name: 'Danh sách sinh viên', exact: true }).click();
  await page.goto(harness.origin+'/lop/drl?classRoundId=801&ballotId=702');
  await page.getByRole('table', { name: 'Bảng chấm điểm lớp', exact: true }).waitFor();
  const unconfirmed = page.getByText('Sinh viên chưa xác nhận phần tự đánh giá. Chưa thể chấm điểm lớp.', { exact: true });
  await unconfirmed.waitFor();
  await releasePreviousRead(page, firstRead, release);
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
  await button(page, 'Kiểm tra và chốt điểm').click();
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
  await button(page, 'Kiểm tra và chốt điểm').click();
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

for (const viewport of VIEWPORTS) {
  test(`class list, overview, long ballot and close dialog fit ${viewport.width}x${viewport.height} with local table scrolling`, async t => {
    const form = personalFixture({ fullForm: true }).detail.form;
    const { page, fixture } = await session(t, { viewport, form });
    await assertCleanViewport(page, 'class list', `${output}/list-${viewport.width}.png`);
    await assertNoA11yViolations(page, 'class list');
    await openOverview(page);
    await assertCleanViewport(page, 'class overview', `${output}/overview-${viewport.width}.png`);
    await assertNoA11yViolations(page, 'class overview');
    await button(page, 'Kiểm tra và chốt điểm').click();
    const dialog = page.getByRole('dialog', { name: 'Chốt điểm lớp?', exact: true });
    await dialog.getByText('LT chưa lưu đủ điểm', { exact: true }).waitFor();
    await assertCleanViewport(page, 'class close dialog', `${output}/close-${viewport.width}.png`);
    await assertNoA11yViolations(page, 'class close dialog');
    await page.keyboard.press('Escape');
    await page.getByRole('link', { name: /^(Chấm điểm|Xem phiếu|Xem\/Sửa)$/ }).first().click();
    const table = page.getByRole('table', { name: 'Bảng chấm điểm lớp', exact: true });
    await table.waitFor();
    await assertCleanViewport(page, 'long class ballot', `${output}/ballot-${viewport.width}.png`);
    await assertNoA11yViolations(page, 'long class ballot');
    assert.equal(await table.getByRole('textbox').count(), 16);
    await assertBallotScroll(page, table, button(page, 'Lưu điểm lớp'), fixture, output);
    if (viewport.width < 640) {
      const scroll = page.getByRole('region', { name: 'Bảng điểm lớp, có thể cuộn ngang', exact: true });
      assert.equal(await scroll.evaluate(element => element.scrollWidth > element.clientWidth), true);
      await scroll.evaluate(element => { element.scrollLeft = element.scrollWidth; });
      assert.ok(await scroll.evaluate(element => element.scrollLeft) > 0);
      await page.getByRole('textbox', { name: 'Điểm lớp tiêu chí 1.1', exact: true }).focus();
      await capture(page, `${output}/ballot-score-${viewport.width}.png`, { intermediate: true });
    }
  });
}

test('DRL-117 class roster shows final score only for adjustments across viewports', async t => {
  const { page, fixture } = await session(t, { readOnly: true, context: {
    classLockedAt: '2026-12-22T10:00:00Z', classScoredCount: 1, completedCount: 2, blockerCount: 0,
  } });
  fixture.rows = [
    { ...fixture.rows[0], classTotal: '7.5', classRating: 'Khá', classScored: true,
      officeTotal: '0.0', finalScore: '0.0', finalRating: null, blockingReasons: [] },
    { ...fixture.rows[1], classTotal: '0.0', classRating: 'Kém', finalScore: '0.0', finalRating: 'Kém' },
  ];
  await page.reload();
  await page.getByRole('link',{name:'Xem phiếu'}).first().waitFor();
  await checkViewports(page, async viewport => {
    const adjusted = page.getByRole('row').filter({ hasText: '00010001' });
    const unchanged = page.getByRole('row').filter({ hasText: '00010002' });
    assert.equal(await adjusted.getByText('7,5', {exact:true}).count(),1);
    await adjusted.getByText('Khá',{exact:true}).waitFor();
    assert.equal(await adjusted.getByText('CTSV 0,0', { exact: true }).count(), 1);
    assert.equal(await adjusted.getByText('Điểm cuối 0,0', { exact: true }).count(), 1);
    await unchanged.getByText('0,0',{exact:true}).waitFor();
    await unchanged.getByText('Kém',{exact:true}).waitFor();
    assert.equal(await unchanged.getByText(/Điểm cuối/).count(), 0);
    await adjusted.getByText('Điểm cuối 0,0', { exact: true }).scrollIntoViewIfNeeded();
    await assertCleanViewport(page, 'class adjustment', output + '/adjustment-' + viewport.width + '.png');
  });
  assert.equal(fixture.writes.length, 0);
});

test('GVCN · mở thẳng lớp duy nhất và chỉ đọc', async t => {
  const {page} = await session(t,{readOnly:true});
  await page.getByRole('tab',{name:'Sinh viên',selected:true}).waitFor();
  assert.equal(await page.getByRole('tab').count(),3);
  assert.equal(await button(page,'Chốt điểm lớp').count(),0);
  await page.getByRole('link',{name:'Xem phiếu'}).first().click();
  await button(page,'Sinh viên tiếp theo').click();
  await page.getByText('2/2',{exact:true}).waitFor();
});

test('GVCN · trước khung lớp không gọi phiếu, họp hay hồ sơ', async t=>{
  const {page,fixture}=await session(t,{readOnly:true,context:{scoreVisible:false}});
  await page.getByRole('columnheader',{name:'Tự đánh giá'}).waitFor();
  assert.equal(await page.getByRole('link',{name:'Xem phiếu'}).count(),0);
  for(const name of ['Họp lớp','Hồ sơ lớp']){
    await page.getByRole('tab',{name}).click();
    await page.getByText('Chưa đến khung lớp',{exact:true}).waitFor();
  }
  assert.equal(fixture.calls.some(({path})=>/hop$|ho-so$|diem-danh$|phieu\//.test(path)),false);
  assert.equal(fixture.writes.length,0);
});
test('GVCN · chuyển lịch sử và mở kết quả lớp',async t=>{
  const {page,fixture}=await session(t,{readOnly:true,context:{semesterCode:'2510'}});
  await button(page,'Đổi lớp').click();
  await page.getByText('Năm học 2025–2026').waitFor();
  await page.getByRole('combobox',{name:'Học kỳ'}).selectOption('I');
  fixture.context={...fixture.context,roundStatus:'PUBLISHED',classLockedAt:new Date().toISOString(),completedCount:2};
  await page.getByRole('link',{name:'25T1'}).click();
  await page.getByRole('tab',{name:'Kết quả sinh viên'}).waitFor();
  await page.getByRole('columnheader',{name:'Điểm cuối'}).waitFor();
  assert.equal(fixture.writes.length,0);
});

test('GVCN · thu hồi quyền lớp dọn dữ liệu sinh viên',async t=>{
  const options={readOnly:true};
  const {page}=await session(t,options);
  await page.getByText('00010001',{exact:true}).waitFor();
  options.deniedStatus='ALL';
  await button(page,'Làm mới').click();
  await page.getByText('Không còn quyền xem dữ liệu lớp').waitFor();
  assert.equal(await page.getByText('25T1',{exact:true}).count(),0);
  assert.equal(await page.getByRole('table').count(),0);
});
test('GVCN · khôi phục bộ lọc sinh viên sau khi chuyển tab',async t=>{
  const {page}=await session(t,{readOnly:true});
  const search=page.getByRole('searchbox',{name:'Tìm MSSV, họ tên'});
  await search.fill('00010001');
  await page.getByText('00010001',{exact:true}).waitFor();
  await page.getByRole('tab',{name:'Hồ sơ lớp'}).click();
  await page.getByText('Lớp trưởng chưa chốt điểm lớp.').waitFor();
  await button(page,'Xem sinh viên →').click();
  await page.getByText('00010001',{exact:true}).waitFor();
  assert.equal(await search.inputValue(),'00010001');
  assert.equal(await page.getByText('00010002',{exact:true}).count(),0);
  for(const viewport of VIEWPORTS) {
    await page.setViewportSize(viewport);
    const action=await page.getByRole('link',{name:'Xem phiếu'}).boundingBox();
    assert.ok(action && action.x+action.width<=viewport.width,'Xem phiếu phải nằm trong chiều rộng màn hình');
    await assertCleanViewport(page,'GVCN danh sách',output+'/gv-list-'+viewport.width+'.png');
    await assertNoA11yViolations(page,'gv-list-'+viewport.width);
  }
});

test('LT · lưu tại chỗ và chuyển đúng phiếu tiếp theo khi danh sách chờ chấm thu hẹp',async t=>{
  const {page,fixture}=await session(t);
  fixture.rows=[fixture.rows[0],{...fixture.rows[0],ballotId:'702',studentId:'502',studentCode:'00010002',studentName:'Trần Minh Bình'}];
  await page.getByRole('combobox',{name:'Trạng thái'}).selectOption('WAITING_CLASS');
  await page.getByText('00010002',{exact:true}).waitFor();
  await page.getByRole('link',{name:'Chấm điểm',exact:true}).first().click();
  await page.getByText('1/2',{exact:true}).waitFor();
  await button(page,'Lưu điểm lớp').click();
  await page.getByText('Đã lưu điểm lớp.',{exact:true}).waitFor();
  assert.equal(new URL(page.url()).searchParams.get('ballotId'),'701');
  await button(page,'Sinh viên tiếp →').click();
  await page.getByText('MSSV 00010002',{exact:true}).waitFor();
  assert.equal(fixture.writes.length,1);
  assert.equal(new URL(page.url()).searchParams.get('status'),'WAITING_CLASS');
});
