import assert from 'node:assert/strict';
import { test } from 'node:test';
import { openDrlSession, drlSuite, checkViewports, assertBallotScroll, releasePreviousRead, capture, button, VIEWPORTS, assertCleanViewport, assertNoA11yViolations } from './drl-browser.mjs';
import { loginToOverview } from '../admin-browser.mjs';
import { personalFixture } from './personal-fixtures.mjs';

const output = '../target/drl-ui-q1-q10/personal';
const desktopViewports = VIEWPORTS.filter(viewport => viewport.width >= 960);
const harness = drlSuite(output);
async function session(t, options = {}) {
  const fixture = options.fixture ?? personalFixture(options);
  const mode = options.historyOnly ? 'HISTORY_ONLY' : 'ACTIVE';
  const profile = { username: 'sv.demo', accountId: '301', displayName: 'Nguyễn Minh An', functions: [] };
  const { page } = await openDrlSession(t, { ...harness, output, profile, permissions: [], viewport: options.viewport, handleApi: fixture.respond });
  await page.context().route('**/api/ctsv/nen-tang/toi/quyen-han', route => route.fulfill({ json: {
    authzRevision: 'c3-u1', identity: { userId: '301', studentId: '501', staffId: null }, authFunctions: ['ctsv.access'], platformPermissions: [], managementPermissions: {}, degradedModules: [],
    contextualAreas: { DRL: { CA_NHAN: { mode, roleAccess: [{ roleCode: 'sinh_vien', mode }], navPermissions: options.historyOnly ? ['drl.self.read'] : ['drl.self.read', 'drl.self.interact'] } } },
  } }));
  await loginToOverview(page, harness.origin, profile);
  await page.goto(harness.origin + '/ca-nhan/drl?roundLifecycle=ACTIVE');
  await page.getByRole('heading', { name: 'Điểm rèn luyện', exact: true }).waitFor();
  if (options.open === false) return { page, fixture };
  await page.getByRole('link', { name: /^(Tự đánh giá|Tiếp tục đánh giá|Xem phiếu)$/ }).first().click();
  await page.getByRole('table', { name: 'Bảng tự đánh giá' }).waitFor();
  return { page, fixture };
}

test('personal overview offers direct evaluation beside published history', async t => {
  const {page} = await session(t,{open:false});
  assert.equal(await page.getByRole('tab').count(),0);
  await page.getByRole('link',{name:'Tự đánh giá',exact:true}).waitFor();
  await page.getByRole('link',{name:'Đợt đã công bố'}).waitFor();
});

test('keyboard history filters preserve the selection when returning from a ballot', async t => {
  const { page, fixture } = await session(t, { open: false });
  const half = page.getByRole('combobox',{name:'Học kỳ'});
  await half.selectOption('II');
  await page.getByText('Không có đợt phù hợp với bộ lọc.').waitFor();
  await half.focus();
  await half.press('ArrowUp');
  const past = page.getByRole('link',{name:'Đợt đã công bố'});
  await past.press('Enter');
  await page.getByRole('table',{name:'Bảng tự đánh giá'}).waitFor();
  await page.getByRole('link',{name:'Điểm rèn luyện',exact:true}).last().click();
  await past.waitFor();
  assert.equal(await half.inputValue(),'I');
  assert.equal(fixture.writes.length,0);
  for (const viewport of VIEWPORTS) {
    await page.setViewportSize(viewport);
    await assertCleanViewport(page);
    await capture(page, `${output}/personal-overview-${viewport.width}x${viewport.height}.png`, { intermediate: true });
  }
});

test('personal list shows one active card with both saved totals and no paging controls', async t => {
  const { page, fixture } = await session(t, { open: false, detail: { selfConfirmed:true, draftState:'CONFIRMED', allowedActions:[], selfTotal: '2.4', classTotal: '0.0', officeTotal: '75.0', finalScore: '75.0', finalRating: 'Khá', adjustmentReason: 'Căn cứ tờ trình', adjustedAt: '2026-12-23T10:00:00Z' } });
  const card = page.getByRole('article');
  await card.waitFor();
  for (const label of ['2,4','75,0 · Khá','0,0','Chưa chính thức','CTSV đã điều chỉnh'])
    assert.equal(await card.getByText(label,{exact:true}).count(),1,label);
  assert.equal(await card.getByText('Căn cứ tờ trình').count(),0);
  assert.equal(await button(page,'Trang sau').count(),0);
  await card.getByRole('link').click();
  await page.getByText('Căn cứ tờ trình').waitFor();
  assert.equal(new URL(page.url()).searchParams.get('ballotId'), '701');
  assert.equal(fixture.writes.length, 0);
});

test('personal list retains multiple active rounds without a needless size picker', async t => {
  const { page } = await session(t, { open: false, second: true });
  await page.getByText('Đợt bổ sung', { exact: true }).waitFor();
  assert.equal(await page.getByRole('link', { name: /^(Tự đánh giá|Tiếp tục đánh giá|Xem phiếu)$/ }).count(), 2);
  await page.getByRole('table',{name:'Lịch sử đánh giá'}).waitFor();
  assert.equal(await page.getByRole('combobox').count(), 2);
  assert.equal(await button(page, 'Trang sau').count(), 0);
});

test('personal history groups one published round by year and opens its read-only ballot', async t => {
  const { page, fixture } = await session(t, { open: false });
  const table = page.getByRole('table', { name: 'Lịch sử đánh giá', exact: true });
  await table.getByText('Đợt đã công bố', { exact: true }).waitFor();
  assert.equal(await table.getByRole('row').count(), 3);
  assert.equal(await table.getByText('8,0', { exact: true }).count(), 1);
  assert.equal(await table.getByText('Chưa chính thức', { exact: true }).count(), 0);
  assert.equal(await page.getByRole('combobox').count(), 2);
  for (const viewport of desktopViewports) {
    await page.setViewportSize(viewport);
    await assertCleanViewport(page, 'personal history');
    await capture(page, `${output}/history-${viewport.width}x${viewport.height}.png`, { intermediate: true });
  }
  await table.getByRole('link',{name:'Đợt đã công bố'}).click();
  await page.getByRole('table', { name: 'Bảng tự đánh giá', exact: true }).waitFor();
  assert.equal(await button(page, 'Lưu nháp').count(), 0);
  assert.equal(await button(page, 'Xác nhận').count(), 0);
  assert.equal(fixture.writes.length, 0);
});

test('personal list distinguishes an empty lifecycle from a bookmarked page outside the collection', async t => {
  const { page, fixture } = await session(t, { open: false, empty: true });
  await page.getByRole('heading', { name: 'Chưa có phiếu đánh giá', exact: true }).waitFor();
  assert.equal(await page.getByRole('link', { name: /^(Tự đánh giá|Tiếp tục đánh giá|Xem phiếu)$/ }).count(), 0);
  assert.equal(await button(page, 'Về trang đầu').count(), 0);
  assert.equal(await page.getByRole('combobox').count(), 0);
  assert.equal(fixture.writes.length, 0);
});

test('personal list recovers when a bookmarked page no longer contains any rounds', async t => {
  const { page, fixture } = await session(t, { open: false });
  await page.goto(harness.origin + '/ca-nhan/drl?roundLifecycle=ACTIVE&page=4');
  await page.getByRole('heading', { name: 'Trang này không còn phiếu', exact: true }).waitFor();
  await button(page, 'Về trang đầu').click();
  await page.getByRole('table', { name: 'Lịch sử đánh giá', exact: true }).waitFor();
  assert.equal(new URL(page.url()).searchParams.get('page'), null);
  assert.equal(fixture.writes.length, 0);
});

test('student opens the pinned four-column form and saves original decimal input', async t => {
  const { page, fixture } = await session(t);
  assert.equal(await page.getByRole('columnheader').count(), 4);
  const score = page.getByRole('textbox', { name: 'Tự chấm tiêu chí 1.1', exact: true });
  await score.fill('2,35');
  await score.press('Tab');
  assert.equal(await score.inputValue(), '2,4');
  await button(page, 'Lưu nháp').click();
  await page.getByText('Đã lưu nháp.', { exact: true }).waitFor();
  assert.deepEqual(fixture.writes[0].body, { scores: [{ criterionId: '101', selfScore: '2.35' }, { criterionId: '102', selfScore: null }] });
  assert.equal(fixture.writes[0].headers['idempotency-key'], undefined);
  assert.equal(fixture.writes[0].headers['if-match'], undefined);
  assert.equal(await score.inputValue(), '2,4');
  assert.equal(await button(page,'Lưu nháp').isDisabled(), true);
  await button(page,'Thu gọn tất cả').click();
  assert.equal(await page.getByRole('textbox').count(),0);
  await button(page,'Mở rộng tất cả').click();
  assert.equal(await score.inputValue(),'2,4');
});

test('blank draft is saved as null and direct confirmation fills zeros without requiring draft save', async t => {
  const { page, fixture } = await session(t);
  await button(page, 'Lưu nháp').click();
  await page.getByText('Đã lưu nháp.', { exact: true }).waitFor();
  assert.deepEqual(fixture.writes[0].body.scores.map(row => row.selfScore), [null, null]);
  assert.equal(await page.locator('#personal-total').innerText().then(value => value.includes('0,0')), true);
  const direct = await session(t);
  await button(direct.page, 'Xác nhận').click();
  const dialog = direct.page.getByRole('dialog', { name: 'Xác nhận tự đánh giá?' });
  await dialog.waitFor();
  assert.equal(await dialog.getByText(/ô trống/).count(), 0);
  await button(dialog, 'Xác nhận').click();
  await direct.page.getByText('Đã xác nhận tự đánh giá.', { exact: true }).waitFor();
  assert.equal(direct.fixture.writes.length, 1);
  assert.equal(direct.fixture.writes[0].method, 'POST');
  assert.equal(await direct.page.getByRole('textbox').count(),0);
  await button(direct.page,'Mở rộng tất cả').click();
  assert.match(await direct.page.locator('#personal-total').innerText(),/0,0/);
  assert.equal(await button(direct.page, 'Lưu nháp').count(), 0);
});

test('invalid unblurred raw score is preserved, blocks writing, and receives focus', async t => {
  const { page, fixture } = await session(t);
  const score = page.getByRole('textbox').first();
  await score.fill('2,300');
  await button(page, 'Xác nhận').click();
  await page.getByText('Có điểm chưa hợp lệ. Hãy kiểm tra các vị trí được đánh dấu.', { exact: true }).waitFor();
  assert.equal(await score.inputValue(), '2,300');
  assert.equal(await score.evaluate(node => node === document.activeElement), true);
  assert.equal(await page.getByRole('dialog').count(), 0);
  assert.equal(fixture.writes.length, 0);
});

test('collapsed group retains input, count and total and expands on a server cell error', async t => {
  const { page, fixture } = await session(t, { writeError: true });
  const score = page.getByRole('textbox').first();
  await score.fill('2,35');
  const group = page.getByRole('button', { name: /1. Ý thức học tập/ });
  await group.click();
  assert.equal(await group.getAttribute('aria-expanded'), 'false');
  assert.match(await group.innerText(), /1\/1 tiêu chí/);
  assert.match(await group.locator('xpath=ancestor::tr').innerText(), /2,4/);
  await button(page, 'Lưu nháp').click();
  await page.getByText('Điểm cần điều chỉnh.', { exact: true }).waitFor();
  assert.equal(await group.getAttribute('aria-expanded'), 'true');
  assert.equal(await score.inputValue(), '2,4');
  assert.equal(await score.evaluate(node => node === document.activeElement), true);
  assert.equal(fixture.writes.length, 1);
});

test('after 204 a read failure keeps success and permits read retry without another write', async t => {
  const { page, fixture } = await session(t, { failReadAfterWrite: true });
  await page.getByRole('textbox').first().fill('2');
  await button(page, 'Lưu nháp').click();
  await page.getByText('Đã lưu nháp.', { exact: true }).waitFor();
  await page.getByText(/Đã ghi thành công, nhưng chưa đọc lại được phiếu/).waitFor();
  assert.equal(await button(page, 'Lưu nháp').isDisabled(), true);
  fixture.recover();
  await button(page, 'Thử đọc lại').click();
  await page.getByText('Bạn đã lưu nháp và chưa xác nhận tự đánh giá.', { exact: true }).waitFor();
  assert.equal(fixture.writes.length, 1);
  assert.equal(await page.getByRole('textbox').first().inputValue(), '2,0');
});

for (const afterCommit of [false, true]) test(`lost write response ${afterCommit ? 'after' : 'before'} commit requires reading before another write`, async t => {
  const { page, fixture } = await session(t, afterCommit ? { dropWrite: true } : { dropBeforeCommit: true });
  await page.getByRole('textbox').first().fill('2');
  await button(page, 'Lưu nháp').click();
  await page.getByText('Chưa xác định được kết quả ghi. Hãy đọc lại phiếu trước khi quyết định ghi tiếp.', { exact: true }).waitFor();
  assert.equal(await button(page, 'Lưu nháp').isDisabled(), true);
  assert.equal(await page.getByText('Đã lưu nháp.', { exact: true }).count(), 0);
  await button(page, 'Thử đọc lại').click();
  await button(page, 'Lưu nháp').waitFor({ state: 'visible' });
  assert.equal(fixture.writes.length, 1);
  assert.equal(await page.getByRole('textbox').first().inputValue(), '2,0');
});

for (const [status, committed] of [[500, false], [504, true]]) test(`HTTP ${status} after a write keeps the outcome uncertain until a read`, async t => {
  const { page, fixture } = await session(t, { uncertainStatus: status, commitBeforeError: committed });
  await page.getByRole('textbox').first().fill('2');
  await button(page, 'Lưu nháp').click();
  await page.getByRole('alert').waitFor();
  assert.equal(await button(page, 'Lưu nháp').isDisabled(), true);
  assert.equal(await page.getByText('Đã lưu nháp.', { exact: true }).count(), 0);
  await button(page, 'Thử đọc lại').click();
  await button(page, 'Lưu nháp').waitFor({ state: 'visible' });
  assert.equal(fixture.writes.length, 1);
});

test('expiry retains unsaved input, extension restores writing, and read revocation clears the form', async t => {
  const options = {};
  const fixture = personalFixture(options);
  const { page } = await session(t, { fixture });
  const score = page.getByRole('textbox').first();
  await score.fill('3');
  fixture.detail = { ...fixture.detail, effectiveSelfDeadline: new Date(Date.now() - 1000).toISOString(), allowedActions: [] };
  await page.evaluate(() => window.dispatchEvent(new Event('focus')));
  await page.getByText('Đã hết hạn tự đánh giá', { exact: true }).waitFor();
  assert.equal(await score.inputValue(), '3');
  await page.getByText(/Các thay đổi chưa lưu chưa được ghi nhận/).waitFor();
  fixture.detail = { ...fixture.detail, effectiveSelfDeadline: new Date(Date.now() + 86400000).toISOString(), extendedDeadline: true, allowedActions: ['update', 'submit'] };
  await button(page, 'Thử đọc lại').click();
  await page.getByText('Hạn xác nhận bổ sung', { exact: true }).waitFor();
  assert.equal(await score.inputValue(), '3,0');
  assert.equal(await button(page, 'Lưu nháp').isEnabled(), true);
  options.readDenied = true;
  await page.evaluate(() => window.dispatchEvent(new Event('focus')));
  await page.getByText('Bạn không còn quyền thực hiện thao tác này.', { exact: true }).waitFor();
  assert.equal(await page.getByRole('textbox').count(), 0);
  assert.equal(await page.getByText('Nguyễn Minh An · MSSV 00010001 · 25T_Nhóm thử nghiệm', { exact: true }).count(), 0);
});

test('a stale tab cannot save after another tab confirms', async t => {
  const { page, fixture } = await session(t);
  await page.getByRole('textbox').first().fill('2');
  const second = await page.context().newPage();
  await second.goto(harness.origin + '/ca-nhan/drl?roundLifecycle=ACTIVE&ballotId=701');
  await second.getByRole('table', { name: 'Bảng tự đánh giá' }).waitFor();
  await button(second, 'Xác nhận').click();
  await button(second.getByRole('dialog'), 'Xác nhận').click();
  await second.getByText('Đã xác nhận tự đánh giá.', { exact: true }).waitFor();
  await button(page, 'Lưu nháp').click();
  await page.getByText('Phiếu đã được xác nhận. Hãy đọc lại trạng thái mới nhất.', { exact: true }).waitFor();
  assert.equal(await button(page, 'Lưu nháp').count(), 0);
  assert.equal(fixture.detail.selfConfirmed, true);
  assert.equal(fixture.writes.length, 2);
});

test('confirmation requires a new review when focus refreshes a changed draft', async t => {
  const options = {};
  const fixture = personalFixture(options);
  const { page } = await session(t, { fixture });
  const dialog = page.getByRole('dialog', { name: 'Xác nhận tự đánh giá?' });
  await button(page, 'Xác nhận').click();
  await dialog.waitFor();
  fixture.detail = { ...fixture.detail, draftState: 'SAVED', draftTotal: '4.0', scores: [{ criterionId: '101', selfScore: '4.0' }, { criterionId: '102', selfScore: null }] };
  let release;
  options.readDelay = new Promise(resolve => { release = resolve; });
  t.after(() => release());
  const refreshing = page.waitForRequest(request => request.url().endsWith('/ca-nhan/phieu/701'));
  await page.evaluate(() => window.dispatchEvent(new Event('focus')));
  await refreshing;
  await dialog.waitFor({ state: 'hidden', timeout: 3000 });
  assert.equal(await button(page, 'Xác nhận').isDisabled(), true);
  release();
  await page.getByText('Đã lưu nháp', { exact: true }).waitFor();
  assert.equal(await dialog.count(), 0);
  assert.equal(fixture.writes.length, 0);
  await button(page, 'Xác nhận').click();
  assert.match(await dialog.innerText(), /Tổng tự chấm 4,0/);
  await button(dialog, 'Xác nhận').click();
  await page.getByText('Đã xác nhận tự đánh giá.', { exact: true }).waitFor();
  assert.deepEqual(fixture.writes.map(write => write.body.scores[0].selfScore), ['4.0']);
});

test('expiry dismisses an open confirmation without submitting or discarding local scores', async t => {
  const { page, fixture } = await session(t);
  await page.getByRole('textbox').first().fill('3');
  await button(page, 'Xác nhận').click();
  const dialog = page.getByRole('dialog', { name: 'Xác nhận tự đánh giá?' });
  await dialog.waitFor();
  await page.clock.setFixedTime(new Date(Date.parse(fixture.detail.effectiveSelfDeadline) + 60000));
  await dialog.waitFor({ state: 'hidden' });
  assert.equal(await button(page, 'Xác nhận').isDisabled(), true);
  assert.match(await page.getByRole('textbox').first().inputValue(), /^3(,0)?$/);
  assert.equal(fixture.writes.length, 0);
});

test('a clean tab adopts the newest saved cells when it reads again', async t => {
  const { page, fixture } = await session(t);
  fixture.detail = { ...fixture.detail, draftState: 'SAVED', draftTotal: '4.0', scores: [{ criterionId: '101', selfScore: '4.0' }, { criterionId: '102', selfScore: null }] };
  await page.evaluate(() => window.dispatchEvent(new Event('focus')));
  await page.getByText('Đã lưu nháp', { exact: true }).waitFor();
  assert.equal(await page.getByRole('textbox').first().inputValue(), '4,0');
});

test('a delayed response from a previous ballot cannot overwrite the selected ballot', async t => {
  const options = { second: true };
  const fixture = personalFixture(options);
  const { page } = await session(t, { fixture });
  let release;
  options.readDelay = new Promise(resolve => { release = resolve; });
  t.after(() => release());
  const previousRead = page.waitForRequest(request => request.url().endsWith('/ca-nhan/phieu/701'));
  await page.evaluate(() => window.dispatchEvent(new Event('focus')));
  await previousRead;
  await page.locator('main').getByRole('link', { name: 'Điểm rèn luyện', exact: true }).click();
  await page.getByRole('heading', { name: 'Điểm rèn luyện', exact: true }).waitFor();
  await page.getByRole('article').filter({ hasText: 'Đợt bổ sung' }).getByRole('link').click();
  await page.getByRole('table', { name: 'Bảng tự đánh giá', exact: true }).waitFor();
  await page.getByText('Đã lưu nháp', { exact: true }).waitFor();
  await releasePreviousRead(page, previousRead, release);
  assert.equal(await page.getByRole('heading', { level: 1 }).innerText(), 'Đợt bổ sung');
  assert.equal(await page.getByRole('textbox').first().inputValue(), '4,0');
  assert.equal(await page.getByRole('textbox').nth(1).inputValue(), '');
  assert.equal(await page.getByText('Bạn đã lưu nháp và chưa xác nhận tự đánh giá.', { exact: true }).count(), 1);
  assert.equal(new URL(page.url()).searchParams.get('ballotId'), '702');
  assert.equal(fixture.writes.length, 0);
});

test('pending writes block duplicate activation and navigation until the response arrives', async t => {
  let release;
  const holdWrite = new Promise(resolve => { release = resolve; });
  const { page, fixture } = await session(t, { holdWrite });
  await page.getByRole('textbox').first().fill('2');
  await button(page, 'Lưu nháp').click();
  await button(page, 'Lưu nháp').evaluate(node => { node.click(); node.click(); });
  assert.equal(await page.locator('main').getByRole('link', { name: 'Điểm rèn luyện', exact: true }).getAttribute('aria-disabled'), 'true');
  assert.equal(fixture.writes.length, 1);
  assert.match(page.url(), /ballotId=701/);
  release();
  await page.getByText('Đã lưu nháp.', { exact: true }).waitFor();
});

test('list keeps the saved comparison total separate from a draft', async t => {
  const { page, fixture } = await session(t, { open: false, second: true, detail: { draftState: 'SAVED', draftTotal: '4.0', selfTotal: null } });
  const row = page.getByRole('article').filter({ hasText: 'Đợt đánh giá học kỳ I' });
  await row.waitFor();
  assert.equal(await row.getByText('4,0').count(),0);
  assert.equal(await row.locator('dd').count(),0);
  await row.getByRole('link',{name:'Tiếp tục đánh giá'}).waitFor();
  assert.equal(fixture.writes.length, 0);
  await assertCleanViewport(page, 'personal list', `${output}/list-1920.png`);
});

for (const second of [false, true]) test(`student sees the class zero and snapshot source in the ${second ? 'multiple-round card' : 'single-round card'}`, async t => {
  const { page } = await session(t, { open: false, second, detail: { classTotal: '0.0', lockedClassTotal: '0.0', lockedClassScoreSource: 'KHONG_TU_DANH_GIA' } });
  const row = page.getByRole('article').filter({ hasText: 'Đợt đánh giá học kỳ I' });
  await row.waitFor();
  const total = row.getByRole('region',{name:'Kết quả đánh giá'});
  await total.getByText('0,0', { exact: true }).waitFor();
  await total.getByText('Chưa chính thức', { exact: true }).waitFor();
  await total.getByText('Không tự đánh giá', { exact: true }).waitFor();
});

for (const second of [false, true]) test(`a student ${second ? 'multiple-round card' : 'single-round card'} reads the latest class total on focus without reloading`, async t => {
  const { page, fixture } = await session(t, { open: false, second });
  const row = page.getByRole('article').filter({ hasText: 'Đợt đánh giá học kỳ I' });
  await row.waitFor();
  fixture.detail = { ...fixture.detail, classTotal: '3.0' };
  await page.evaluate(() => window.dispatchEvent(new Event('focus')));
  const total = row.getByRole('region',{name:'Kết quả đánh giá'});
  await total.getByText('3,0', { exact: true }).waitFor();
  assert.equal(fixture.writes.length, 0);
});

test('before the self window the pinned form is visible while every score is hidden', async t => {
  const { page } = await session(t, { detail: { selfStartAt: new Date(Date.now() + 86400000).toISOString(),
    effectiveSelfDeadline: new Date(Date.now() + 172800000).toISOString(), draftState: 'HIDDEN', allowedActions: [], selfTotal: null,
    scores: [{ criterionId: '101', selfScore: null }, { criterionId: '102', selfScore: null }], draftTotal: null } });
  assert.equal(await page.getByRole('textbox').count(),0);
  assert.equal(await page.locator('tbody td:last-child').first().innerText(),'—');
  assert.equal(await button(page, 'Xác nhận').count(), 0);
  assert.match(await page.locator('#personal-total').innerText(), /—/);
});

test('paging uses the collection total and history opens a read-only published ballot', async t => {
  const { page } = await session(t, { open: false, paged: true });
  await page.getByText('Hiển thị 1–20 / 21 bản ghi', { exact: true }).waitFor();
  assert.equal(await page.getByRole('link', { name: /^(Tự đánh giá|Tiếp tục đánh giá|Xem phiếu)$/ }).count(), 20);
  await button(page, 'Trang sau').click();
  await page.getByText('Hiển thị 21–21 / 21 bản ghi', { exact: true }).waitFor();
  assert.equal(await page.getByRole('table', { name: 'Lịch sử đánh giá', exact: true }).count(), 1);
  assert.equal(await page.getByRole('link', { name: /^(Tự đánh giá|Tiếp tục đánh giá|Xem phiếu)$/ }).count(), 1);
  await page.getByText('Đợt đã công bố', { exact: true }).waitFor();
  await page.getByRole('link',{name:'Đợt đã công bố'}).click();
  await page.getByRole('table', { name: 'Bảng tự đánh giá' }).waitFor();
  assert.equal(await button(page, 'Xác nhận').count(), 0);
  await page.locator('main').getByRole('link', { name: 'Điểm rèn luyện', exact: true }).click();
  assert.match(page.url(), /roundLifecycle=HISTORY/);
});

for (const scope of ['GROUP', 'BALLOT']) test(`server ${scope} error focuses the corresponding visible position and preserves every input`, async t => {
  const { page } = await session(t, { issueScope: scope });
  const score = page.getByRole('textbox').first();
  await score.fill('3');
  const group = page.getByRole('button', { name: /1. Ý thức học tập/ });
  await group.click();
  await button(page, 'Lưu nháp').click();
  await page.getByText('Tổng điểm vượt trần. Hãy kiểm tra các vị trí được đánh dấu.', { exact: true }).waitFor();
  if (scope === 'GROUP') {
    assert.equal(await group.getAttribute('aria-expanded'), 'true');
    assert.equal(await group.evaluate(node => node === document.activeElement), true);
  } else assert.equal(await page.locator('#personal-total').evaluate(node => node === document.activeElement), true);
  if (scope === 'BALLOT') await group.click();
  assert.equal(await score.inputValue(), '3,0');
});

test('foreign or missing direct ballot URLs reveal no student or score data', async t => {
  const { page } = await session(t, { open: false });
  await page.goto(harness.origin + '/ca-nhan/drl?roundLifecycle=ACTIVE&ballotId=999');
  await page.getByText('Không tìm thấy phiếu trong phạm vi được phép.', { exact: true }).waitFor();
  assert.equal(await page.getByRole('textbox').count(), 0);
  assert.equal(await page.getByRole('table').count(), 0);
});

test('leaving a dirty form uses the approved modal and keeps input when cancelled', async t => {
  const { page } = await session(t);
  const score = page.getByRole('textbox').first();
  await score.fill('3');
  await page.locator('main').getByRole('link', { name: 'Điểm rèn luyện', exact: true }).click();
  const dialog = page.getByRole('dialog', { name: 'Rời phiếu?' });
  await button(dialog, 'Tiếp tục chỉnh sửa').click();
  assert.equal(await score.inputValue(), '3,0');
  await page.locator('main').getByRole('link', { name: 'Điểm rèn luyện', exact: true }).click();
  await button(page.getByRole('dialog'), 'Bỏ thay đổi và rời').click();
  await page.getByRole('heading', { name: 'Điểm rèn luyện', exact: true }).waitFor();
});

for (const viewport of VIEWPORTS) test(`four-column form and confirmation remain usable at ${viewport.width}x${viewport.height}`, async t => {
  const { page, fixture } = await session(t, { viewport, fullForm: true });
  await assertCleanViewport(page, 'personal ballot');
  await capture(page, output + '/personal-' + viewport.width + '.png', { fullPage: true });
  await assertBallotScroll(page, page.getByRole('table', { name: 'Bảng tự đánh giá', exact: true }),
    button(page, 'Lưu nháp'), fixture, output);
  await assertNoA11yViolations(page, 'personal ballot', { include: 'main' });
  const wrapper = page.getByRole('region', { name: 'Bảng tiêu chí, có thể cuộn ngang' });
  await wrapper.evaluate(node => { node.scrollLeft = node.scrollWidth; });
  const score = page.getByRole('textbox').first();
  await score.fill('2');
  await button(page, 'Xác nhận').click();
  const dialog = page.getByRole('dialog', { name: 'Xác nhận tự đánh giá?' });
  await dialog.waitFor();
  await assertCleanViewport(page, 'confirmation', `${output}/confirm-${viewport.width}.png`);
  await assertNoA11yViolations(page, 'confirmation', { include: 'dialog' });
  await page.keyboard.press('Escape');
  assert.equal(await dialog.count(), 0);
  await page.locator('main').getByRole('link', { name: 'Điểm rèn luyện', exact: true }).click();
  await button(page.getByRole('dialog'), 'Bỏ thay đổi và rời').click();
  await page.getByRole('heading', { name: 'Điểm rèn luyện', exact: true }).waitFor();
  await assertCleanViewport(page, 'personal list', `${output}/list-${viewport.width}.png`);
  await page.getByRole('table', { name: 'Lịch sử đánh giá', exact: true }).waitFor();
  const link = page.getByRole('link', { name: /^(Tự đánh giá|Tiếp tục đánh giá|Xem phiếu)$/ });
  await link.scrollIntoViewIfNeeded();
  assert.equal(await link.evaluate(node => { const rect = node.getBoundingClientRect(); return rect.left >= 0 && rect.right <= window.innerWidth; }), true);
});

test('DRL-117 personal ballot keeps zero and the adjustment time across viewports', async t => {
  const { page, fixture } = await session(t, { open: false, detail: {
    selfTotal: '8.0', selfConfirmed: true, draftState: 'CONFIRMED', allowedActions: [],
    scores: [{ criterionId: '101', selfScore: '4.0' }, { criterionId: '102', selfScore: '4.0' }],
    classTotal: '7.5', lockedClassTotal: '7.5', lockedClassScoreSource: 'LT_CHAM', classRating: 'Khá',
    officeTotal: '0.0', finalScore: '0.0', finalRating: 'Kém', adjustmentReason: 'Căn cứ tờ trình',
    adjustedAt: '2026-12-23T18:05:00Z',
  } });
  const card = page.getByRole('article');
  await card.getByRole('link',{name:'Xem phiếu'}).waitFor();
  assert.equal(await card.getByText('01:05 24/12/26',{exact:true}).count(),0);
  await card.getByRole('link').click();
  await page.getByRole('table', { name: 'Bảng tự đánh giá' }).waitFor();
  const result = page.getByRole('region', { name: 'Kết quả đánh giá', exact: true });
  await checkViewports(page, async viewport => {
    assert.equal(await result.count(), 1);
    assert.match(await page.locator('#personal-total').innerText(), /8,0/);
    assert.equal(await page.getByRole('textbox').count(), 0);
    for (const text of ['Chưa chính thức', '7,5 · Khá', 'LT chấm', 'Điểm CTSV', '0,0', 'Điểm cuối', '0,0 · Kém',
      'Căn cứ tờ trình', '01:05 24/12/26']) {
      assert.equal(await result.getByText(text, { exact: true }).count(), 1, text);
    }
    await assertCleanViewport(page, 'personal adjustment', output + '/adjustment-' + viewport.width + '.png');
  });
  await page.getByRole('link', { name: 'Về danh sách' }).click();
  await page.getByRole('link',{name:'Đợt đã công bố'}).click();
  await page.getByRole('table', { name: 'Bảng tự đánh giá' }).waitFor();
  assert.equal(await page.locator('main').getByText('Đã công bố', { exact: true }).count(), 1);
  assert.equal(await result.getByText('Chưa chính thức', { exact: true }).count(), 0);
  assert.equal(fixture.writes.length, 0);
});

test('expired draft stays separate from comparison zero', async t => {
  const {page,fixture} = await session(t,{detail:{
    draftState:'SAVED', selfTotal:'0.0', draftTotal:'4.0', allowedActions:[],
    effectiveSelfDeadline:new Date(Date.now()-10000).toISOString(),
    scores:[{criterionId:'101',selfScore:'4.0'},{criterionId:'102',selfScore:null}]
  }});
  await page.getByText('Tổng điểm nháp',{exact:true}).waitFor();
  assert.match(await page.locator('#personal-total').innerText(),/4,0/);
  assert.equal(await page.getByRole('region',{name:'Kết quả đánh giá'}).getByText('0,0').count(),1);
  assert.equal(await page.getByRole('textbox').count(),0);
  assert.equal(fixture.writes.length,0);
});

test('history failure leaves the current ballot available',async t => {
  const fixture = personalFixture();
  const respond = fixture.respond.bind(fixture);
  fixture.respond = (route,url) => url.searchParams.get('roundLifecycle')==='HISTORY'
    ? route.fulfill({status:500,json:{}}) : respond(route,url);
  const {page} = await session(t,{fixture,open:false});
  await page.getByText(/Không tải được lịch sử đánh giá/).waitFor();
  await page.getByRole('link',{name:'Tự đánh giá',exact:true}).click();
  await page.getByRole('textbox').first().waitFor();
  assert.equal(fixture.writes.length,0);
});

test('history-only access never reads ACTIVE and tolerates a missing semester reference',async t => {
  const fixture = personalFixture({detail:{semesterCode:null,semesterName:null}});
  const requests = [];
  const respond = fixture.respond.bind(fixture);
  fixture.respond = (route,url) => {
    requests.push(url.searchParams.get('roundLifecycle'));
    return respond(route,url);
  };
  const {page} = await session(t,{fixture,open:false,historyOnly:true});
  await page.getByText('Học kỳ khác',{exact:true}).waitFor();
  assert.deepEqual(requests,['HISTORY']);
  assert.equal(await page.getByRole('article').count(),0);
  await page.getByRole('link',{name:'Đợt đã công bố'}).click();
  await page.getByRole('table',{name:'Bảng tự đánh giá'}).waitFor();
  assert.equal(await page.getByRole('textbox').count(),0);
  assert.equal(await button(page,'Xác nhận').count(),0);
});

test('confirmed zero is distinct from missing confirmation and cannot be edited',async t => {
  const {page} = await session(t,{detail:{
    selfConfirmed:true, selfTotal:'0.0', draftState:'CONFIRMED', allowedActions:[],
    scores:[{criterionId:'101',selfScore:'0.0'},{criterionId:'102',selfScore:'0.0'}]
  }});
  await page.getByText('Đã xác nhận',{exact:true}).waitFor();
  assert.equal(await page.getByText(/chưa xác nhận trước hạn/).count(),0);
  await button(page,'Mở rộng tất cả').click();
  assert.equal(await page.getByRole('textbox').count(),0);
  assert.equal(await page.getByRole('table').getByText('0,0',{exact:true}).count() >= 2,true);
});
