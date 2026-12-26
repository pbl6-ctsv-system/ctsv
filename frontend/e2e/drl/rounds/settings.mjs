import assert from 'node:assert/strict';
import { test } from 'node:test';
import { VIEWPORTS, button, problem } from '../drl-browser.mjs';
import { DRAFT_ROUND_ID, OPEN_ROUND_ID, PUBLISHED_ROUND_ID } from '../round-fixtures.mjs';
import { scenario, session, harness, base, path, snapshot, entry, setSchedule, createDialog } from './scenario.mjs';

test('TL · sửa riêng tên khi đã hết hạn, mất phản hồi chỉ đọc lại và giữ độ chính xác lịch', async t => {
  const state = scenario();
  state.loseUpdate = true;
  const draft = state.rounds.get(DRAFT_ROUND_ID).detail;
  draft.schedule.selfStartAt = '2020-01-01T00:00:00.1234567Z';
  const schedule = { ...draft.schedule };
  const page = await session(t, state, '?roundId=' + DRAFT_ROUND_ID);
  const title = page.locator('input[name="title"]');
  await title.fill('   Đợt    chỉnh sửa  ');
  await button(page, 'Lưu thay đổi').click();
  await button(page, 'Tải lại').waitFor();
  assert.equal(await button(page, 'Lưu thay đổi').isDisabled(), true);
  assert.deepEqual(state.writes[0].body, { title: 'Đợt chỉnh sửa', schedule });
  await button(page, 'Tải lại').click();
  await page.getByRole('heading', { name: 'Đợt chỉnh sửa' }).waitFor();
  assert.equal(await title.inputValue(), 'Đợt chỉnh sửa');
  assert.equal(state.writes.length, 1);
});

test('TL · mất phản hồi xóa vẫn khóa lệnh qua chuyển tab, đọc lại không gửi DELETE lần hai', async t => {
  const state = scenario();
  state.loseDelete = true;
  const page = await session(t, state, '?roundId=' + DRAFT_ROUND_ID);
  await button(page, 'Xóa đợt').click();
  const dialog = page.getByRole('dialog', { name: /Xóa đợt đã lập/ });
  await dialog.locator('[name="reason"]').fill('Xóa đợt thiết lập nhầm');
  await button(dialog, 'Xóa đợt').click();
  await button(page, 'Tải lại').waitFor();
  await page.getByRole('tab', { name: 'Phân công' }).click();
  await page.getByRole('tab', { name: 'Thiết lập' }).click();
  assert.equal(await button(page, 'Xóa đợt').isDisabled(), true);
  const response = page.waitForResponse(r => r.url().endsWith(base + '/' + DRAFT_ROUND_ID) && r.request().method() === 'GET');
  await button(page, 'Tải lại').click();
  assert.equal((await response).status(), 404);
  await button(page, 'Xóa đợt').waitFor({ state: 'hidden' });
  assert.deepEqual(state.writes.map(w => w.method), ['DELETE']);
});

test('TL · sai thứ tự lịch đưa về ô lỗi, cho phép hai giai đoạn tiếp giáp', async t => {
  const state = scenario();
  const page = await session(t, state, '?roundId=' + DRAFT_ROUND_ID, VIEWPORTS[1]);
  await setSchedule(page);
  const start = entry(page, 'classStartAt');
  await start.fill('100420992358');
  await button(page, 'Lưu thay đổi').click();
  await page.locator('[name="schedule.classStartAt"]:focus[aria-invalid=true]').waitFor();
  assert.equal(state.writes.length, 0);
  await start.fill('100420992359');
  await button(page, 'Lưu thay đổi').click();
  await page.getByText('Đã lưu thông tin và lịch.').waitFor();
  assert.equal(state.writes.length, 1);
  const { schedule } = state.writes[0].body;
  assert.equal(schedule.commonSelfDeadline, schedule.classStartAt);
});

test('DRL-103 · nháp và bốn mốc quá hạn vẫn sửa được, giữ khi đổi tab và cảnh báo khi thoát', async t => {
  const state = scenario();
  const page = await session(t, state, '?roundId=' + DRAFT_ROUND_ID);
  const title = page.locator('input[name="title"]');
  await title.fill('Đợt bổ sung đã sửa');
  assert.equal(await button(page, 'Xóa đợt').count(), 0);
  await title.fill(state.rounds.get(DRAFT_ROUND_ID).detail.title);
  await button(page, 'Xóa đợt').waitFor();
  assert.equal(await button(page, 'Lưu thay đổi').count(), 0);
  await title.fill('Đợt bổ sung đã sửa');
  await setSchedule(page);
  await page.getByRole('tab', { name: 'Phân công' }).click();
  const setup = page.getByRole('tab', { name: /Thiết lập/ });
  assert.match(await setup.getAttribute('title'), /chưa lưu/);
  await button(page, 'Kiểm tra và mở đợt').click();
  const issues = page.getByRole('dialog', { name: 'Chưa thể mở đợt' });
  await button(issues, 'Chọn sinh viên').waitFor();
  await button(issues, 'Tiếp tục chỉnh sửa').click();
  await title.waitFor();
  assert.equal(await setup.getAttribute('aria-selected'), 'true');
  await page.getByRole('tab', { name: 'Phân công' }).click();
  await setup.click();
  assert.equal(await title.inputValue(), 'Đợt bổ sung đã sửa');
  await page.getByRole('link', { name: 'Đợt đánh giá', exact: true }).click();
  await button(page, 'Tiếp tục chỉnh sửa').click();
  assert.equal(state.writes.length, 0);
  await button(page, 'Lưu thay đổi').click();
  await page.getByRole('heading', { name: 'Đợt bổ sung đã sửa' }).waitFor();
  assert.doesNotMatch(await setup.getAttribute('title') ?? '', /chưa lưu/);
  await button(page, 'Kiểm tra và mở đợt').click();
  await button(issues, 'Chọn sinh viên').waitFor();
  assert.equal(await button(issues, 'Tiếp tục chỉnh sửa').count(), 0);
  await button(issues, 'Đóng').click();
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
  await button(page, 'Chọn lịch · Bắt đầu tự đánh giá').click();
  await button(page.getByRole('dialog', { name: 'Chọn ngày và giờ' }), 'Chọn').click();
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
  await page.getByText('Đã cập nhật lịch đánh giá.').waitFor();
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

test('DRL-103 · lỗi đọc lại danh sách sau lưu chỉ gửi lại GET, không gửi PATCH lại', async t => {
  const state = scenario();
  const page = await session(t, state, '?roundId=' + OPEN_ROUND_ID, VIEWPORTS[1]);
  const title = state.rounds.get(OPEN_ROUND_ID).detail.title;
  const listReads = () => state.reads.filter(url => url.pathname === base).length;
  await extendClassDeadline(page);
  await page.getByText('Đã cập nhật lịch đánh giá.', { exact: true }).waitFor();
  assert.equal(await entry(page, 'classDeadline').inputValue(), '25/03/2099 23:59');
  assert.equal(listReads(), 0, 'PATCH returns the saved detail, so the list is loaded only on return');
  state.failNextList = true;
  await Promise.all([
    page.waitForResponse(response => new URL(response.url()).pathname === base && response.status() === 503),
    page.getByRole('link', { name: 'Đợt đánh giá', exact: true }).click(),
  ]);
  await page.getByRole('heading', { name: 'Không thể tải dữ liệu' }).waitFor();
  await page.getByRole('table', { name: 'Lịch sử đánh giá' }).waitFor();
  const before = state.reads.length;
  await button(page, 'Thử lại').click();
  const row = page.getByRole('article', { name: title });
  await row.getByText('25/03/2099 23:59', { exact: true }).waitFor();
  assert.deepEqual(state.reads.slice(before).map(url => url.searchParams.get('status')).sort(), ['DRAFT', 'OPEN']);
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
  assert.deepEqual(await page.getByRole('tab').allTextContents(), ['Hồ sơ lớp', 'Thiết lập']);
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
  await page.getByRole('heading',{name:second,level:1}).waitFor();
  await page.getByRole('tab',{name:'Thông tin đợt'}).click();
  await page.locator('form time').getByText('20/12/2025 23:59').waitFor();
  assert.equal(await button(page, 'Lưu thay đổi').count(), 0);
  assert.equal(state.writes.length, 0);
});

test('DRL-103 · sau khi lớp bắt đầu chỉ mở hạn cuối và giữ 3 mốc trước', async t => {
  const state = scenario();
  const round = state.rounds.get(OPEN_ROUND_ID).detail;
  round.schedule = state.rounds.get(DRAFT_ROUND_ID).detail.schedule;
  const page = await session(t, state, '?roundId=' + OPEN_ROUND_ID);
  await entry(page, 'classDeadline').waitFor();
  assert.equal(await page.locator('[name^="schedule."]').count(), 1);
  assert.equal(await entry(page,'classDeadline').isEditable(),true);
  assert.deepEqual(await page.locator('form time').allTextContents(), ['01/01/2020 07:00','05/01/2020 23:59','06/01/2020 07:00']);
  assert.equal(await page.getByRole('button', { name: /^Chọn lịch ·/ }).count(), 1);
  assert.equal(await button(page, 'Xóa đợt').count(), 0);
});

test('DRL-103 · quản lý xem biểu mẫu đã ghim của đợt công bố và không thể sửa lịch', async t => {
  const state = scenario();
  const page = await session(t, state, '?roundId=' + PUBLISHED_ROUND_ID);
  await page.getByRole('tab',{name:'Thông tin đợt'}).click();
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
    const history = page.getByRole('table', { name: 'Lịch sử đánh giá' });
    await history.waitFor();
    assert.equal(await history.getByRole('columnheader', { name: 'Phạm vi xét' }).count(), 0);
    assert.equal(await page.getByRole('link', { name: 'Vào quản lý' }).count(), 0);
    if (permission === 'drl.record.review') {
      assert.equal(await page.getByRole('article').locator('time').count(), 0);
      assert.equal(state.reads.some(url => /tien-do|cong-bo/.test(url.pathname)), false);
    }
    assert.equal(await button(page, 'Tạo đợt').count(), 0);
    assert.equal(await page.getByRole('dialog').count(), 0);
    await page.goto(harness.origin + path + '?roundId=' + OPEN_ROUND_ID + '&tab=phan-cong');
    await page.getByRole('heading', { name: title }).waitFor();
    assert.deepEqual(await page.getByRole('tab').allTextContents(),
      permission === 'drl.record.review' ? ['Hồ sơ lớp', 'Thiết lập'] : ['Tiến độ', 'Thông tin đợt']);
    assert.equal(await page.locator('input:read-write, textarea:read-write').count(), 0);
    assert.equal(await page.getByRole('link', { name: 'Xem biểu mẫu' }).count(), 0);
    assert.equal(await button(page, 'Kiểm tra và mở đợt').count(), 0);
    assert.equal(state.reads.some(url => /han-tu-danh-gia|phan-cong|danh-sach-xet/.test(url.pathname)), false);
    if (permission === 'drl.record.review') assert.equal(await page.getByText(/2099/).count(), 0);
  });
}


test('TLM · giữ lý do, cảnh báo rút ngắn, khóa khi đến giờ và đặt lại', async t => {
  const state=scenario();
  const page=await session(t,state,'?roundId='+OPEN_ROUND_ID,{width:1366,height:768});
  await entry(page,'classDeadline').waitFor();
  assert.equal(await button(page,'Lưu thay đổi').count(),0);
  await page.clock.install({time:new Date('2099-03-09T16:58:00Z')});
  await page.reload();
  await entry(page,'commonSelfDeadline').fill('09/03/2099 23:59');
  await button(page,'Lưu thay đổi').click();
  const modal=page.getByRole('dialog');
  await modal.getByText(/rút ngắn/).waitFor({timeout:4000});
  await modal.locator('textarea').fill('Theo lịch đã thống nhất');
  await button(modal,'Quay lại').click();
  await button(page,'Lưu thay đổi').click();
  assert.equal(await modal.locator('textarea').inputValue(),'Theo lịch đã thống nhất');
  await page.clock.fastForward(32*60*60*1000);
  await button(modal,'Xác nhận thay đổi').locator('xpath=self::*[@disabled]').waitFor({timeout:4000});
  await button(modal,'Quay lại').click();
  await button(page,'Đặt lại').click();
  assert.equal(await page.locator('form time').count(),3);
  await snapshot(page,'locked-settings',1366);
  assert.equal(state.writes.length,0);
});

test('TLM · xung đột hạn riêng giữ lịch khi xem Danh sách xét, công bố khóa ghi', async t => {
  const state = scenario();
  const fallback = state.handleApi;
  const detail = state.rounds.get(OPEN_ROUND_ID).detail;
  let attempts = 0;
  state.handleApi = async (route, url) => {
    if (url.pathname !== base + '/' + OPEN_ROUND_ID + '/lich' || route.request().method() !== 'PATCH')
      return fallback(route, url);
    if (++attempts === 1)
      return problem(route, 409, 'DRL_PERSONAL_DEADLINE_CONFLICT', 'Lịch mới cắt thời gian tự đánh giá của phiếu có hạn riêng đang hiệu lực.');
    detail.status = 'PUBLISHED';
    detail.allowedActions = [];
    delete detail.scheduleTag;
    return problem(route, 409, 'DRL_ROUND_CHANGE_FORBIDDEN', 'Đợt đã công bố.');
  };
  const page = await session(t, state, '?roundId=' + OPEN_ROUND_ID + '&tab=lich');
  await entry(page,'classDeadline').fill('18/03/2099 23:59');
  await button(page,'Lưu thay đổi').click();
  const modal = page.getByRole('dialog');
  await modal.locator('textarea').fill('Cập nhật thời gian họp lớp');
  await button(modal,'Xác nhận thay đổi').click();
  await button(page,'Xem Danh sách xét →').click({timeout:5000});
  await page.getByRole('tab',{name:'Danh sách xét',selected:true}).waitFor({timeout:5000});
  await page.getByRole('tab',{name:'Thiết lập'}).click();
  assert.equal(await entry(page,'classDeadline').inputValue(),'18/03/2099 23:59');
  await button(page,'Lưu thay đổi').click();
  assert.equal(await modal.locator('textarea').inputValue(),'Cập nhật thời gian họp lớp');
  await button(modal,'Xác nhận thay đổi').click();
  await page.getByText('Đã công bố',{exact:true}).waitFor({timeout:5000});
  assert.equal(await button(page,'Lưu thay đổi').count(),0);
  assert.equal(await entry(page,'classDeadline').count(),0);
  assert.equal(await page.locator('form time').count(),4);
  assert.equal(attempts,2);
});
