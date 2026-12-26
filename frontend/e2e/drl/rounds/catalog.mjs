import assert from 'node:assert/strict';
import { test } from 'node:test';
import { VIEWPORTS, button, problem } from '../drl-browser.mjs';
import { DRAFT_ROUND_ID, OPEN_ROUND_ID, PUBLISHED_ROUND_ID, makeRoundDetail } from '../round-fixtures.mjs';
import { dates, scenario, session, specialist, harness, base, path, snapshot, entry, setSchedule, createDialog } from './scenario.mjs';

async function assertCentered(page, field) {
  const panel = await page.getByRole('tabpanel').boundingBox();
  const form = await field.locator('xpath=ancestor::form').boundingBox();
  assert.ok(Math.abs(2*(form.x-panel.x)+form.width-panel.width)<4);
  assert.ok(form.width<=920 && form.width<=panel.width);
}

for (const viewport of [VIEWPORTS[0], { width: 1366, height: 768 }, VIEWPORTS[1]]) {
  test('DRL-103 · thanh điều hướng theo trạng thái và quyền ở ' + viewport.width, async t => {
    const state = scenario();
    state.permissions = specialist;
    const draft = state.rounds.get(DRAFT_ROUND_ID).detail;
    draft.scope = { studentCount: 14000, classCount: 396, facultyCount: 9, missingCount: 8 };
    draft.allowedActions = ['update'];
    const page = await session(t, state, '?roundId=' + DRAFT_ROUND_ID, viewport);
    const tabs = page.getByRole('tablist', { name: 'Quản lý đợt đánh giá' });
    const labels = async () => (await tabs.getByRole('tab').allTextContents()).map(item => item.replace(/\s/g, ''));
    await tabs.waitFor();
    assert.deepEqual(await labels(), ['Danhsáchxét', 'Phâncông', 'Thiếtlập']);
    await button(page, 'Kiểm tra và mở đợt').waitFor();
    await page.getByText(/14\.000 sinh viên · 396 lớp · 9 Khoa/).waitFor();
    await snapshot(page, 'draft-navigation', viewport.width);
    await page.getByRole('tab', { name: 'Thiết lập' }).click();
    const title = page.locator('input[name="title"]');
    await title.waitFor();
    assert.equal(await page.locator('[name="semesterId"],[name="formVersionId"]').count(), 0);
    assert.equal(await button(page, 'Xóa đợt').count(), 0);
    assert.equal(await button(page, 'Lưu thay đổi').count(), 0);
    await page.getByText(/Hạn tự đánh giá đã qua/).waitFor();
    await page.getByRole('link', { name: /Xem biểu mẫu/ }).waitFor();
    await assertCentered(page, title);
    await snapshot(page, 'draft-settings', viewport.width);
    await title.fill('Lịch đợt bổ sung');
    await setSchedule(page);
    assert.equal(await page.getByText(/Hạn tự đánh giá đã qua/).count(), 0);
    await page.getByText('Có thay đổi chưa lưu', { exact: true }).waitFor();
    await snapshot(page, 'draft-edited', viewport.width);
    await button(page, 'Đặt lại').click();
    assert.equal(await title.inputValue(), draft.title);
    assert.equal(await button(page, 'Lưu thay đổi').count(), 0);
    assert.equal(state.writes.length, 0);
    await page.goto(harness.origin + path + '?roundId=' + OPEN_ROUND_ID);
    await tabs.getByRole('tab', { name: 'Hồ sơ lớp', exact: true }).waitFor();
    assert.deepEqual(await labels(), ['Tiếnđộ', 'Danhsáchxét', 'Phâncông', 'Hồsơlớp', 'Điềuchỉnhđiểm', 'Thiếtlập']);
    assert.equal(state.reads.some(url => url.pathname.endsWith('/cong-bo')), false);
    assert.equal(await button(page, 'Kiểm tra và mở đợt').count(), 0);
    assert.equal(await page.getByText(/SV bắt đầu ·/).count(), 0);
    assert.equal(await tabs.getByRole('tab').evaluateAll(nodes =>
      new Set(nodes.map(node => node.getBoundingClientRect().top)).size), 1, 'tabs remain on one line');
    assert.equal(state.reads.some(url => /phan-cong|danh-sach-xet|lop-dieu-chinh|\/lop$/.test(url.pathname)), false);
    await snapshot(page, 'open-navigation', viewport.width);
  });
}

for (const viewport of VIEWPORTS) {
  test(`DRL-103 · danh sách, tạo đợt và lịch ở ${viewport.width}×${viewport.height}`, async t => {
    const state = scenario();
    const page = await session(t, state, '', viewport);
    const link = page.getByRole('link', { name: state.rounds.get(OPEN_ROUND_ID).detail.title });
    await link.waitFor();
    const history = page.getByRole('table', { name: 'Lịch sử đánh giá' });
    await history.waitFor();
    assert.deepEqual(await history.getByRole('columnheader').allTextContents(),
      ['Đợt đánh giá', 'Học kỳ', 'Biểu mẫu', 'Phạm vi xét', 'Ngày công bố']);
    await history.getByText('20/01/2026').waitFor();
    assert.equal(await history.getByRole('link').count(), 1);
    assert.equal(await history.getByRole('button').count(), 0);
    await page.getByRole('link', { name: 'Điều chỉnh lịch' }).waitFor();
    assert.deepEqual(state.reads.map(url => url.searchParams.get('status')).sort(),
      ['DRAFT', 'OPEN', 'PUBLISHED'], 'only status collections, no progress without read permission');
    await snapshot(page, 'list', viewport.width);
    await button(page, 'Tạo đợt').click();
    const modal = createDialog(page);
    await modal.waitFor();
    await modal.locator('[name="semesterId"] option[value="2610"]').waitFor({ state: 'attached' });
    assert.equal(await modal.locator('[name="roundCode"]').count(), 0);
    assert.equal(await modal.locator('[name="semesterId"] option[value="2520"]').isDisabled(), true);
    assert.deepEqual(await modal.locator('input[name^="schedule."]').evaluateAll(entries => entries.map(el => el.value)), ['', '', '', '']);
    await snapshot(page, 'create', viewport.width);
    await button(modal, 'Hủy').click();
    await link.click();
    await page.getByRole('heading', { level: 1, name: state.rounds.get(OPEN_ROUND_ID).detail.title }).waitFor();
    assert.deepEqual(await page.getByRole('tab').allTextContents(), ['Danh sách xét', 'Phân công', 'Thiết lập']);
    await snapshot(page, 'workspace', viewport.width);
    assert.equal(state.reads.some(url => /han-tu-danh-gia|phan-cong|danh-sach-xet/.test(url.pathname)), false);
  });
}

for (const viewport of [VIEWPORTS[0], { width: 1366, height: 768 }, VIEWPORTS[1]]) {
  test('DRL-103 · bảy mốc toàn đợt độc lập với trang lớp ở ' + viewport.width, async t => {
    const state = scenario();
    state.permissions = ['drl.round.manage', 'drl.round.read'];
    state.rounds.delete(DRAFT_ROUND_ID);
    state.rounds.set('2420', { detail: makeRoundDetail({
      roundId: '2420', title: 'Đánh giá ĐRL học kỳ II năm học 2024–2025', status: 'PUBLISHED',
      semesterId: '2420', semesterName: 'Học kỳ II năm học 2024–2025', roundCode: 'DRL-2420-01',
      publishedAt: '2025-06-30T01:00:00Z', scope: { studentCount: 13850, classCount: 395, facultyCount: 9, missingCount: 0 },
    }) });
    state.rounds.get(OPEN_ROUND_ID).detail.schedule = {
      selfStartAt: '2026-05-01T00:00:00Z', commonSelfDeadline: '2026-05-10T16:59:00Z',
      classStartAt: '2026-05-11T00:00:00Z', classDeadline: '2026-05-20T16:59:00Z',
    };
    const page = await session(t, state, '', viewport);
    const card = page.getByRole('article');
    await card.getByText(/350\s*\/\s*396/).waitFor();
    const milestones = card.getByRole('listitem');
    assert.equal(await milestones.count(), 7);
    const steps = (await milestones.allInnerTexts()).map(text => text.replace(/\s/g, ''));
    assert.match(steps[0], /Chuẩnbị/);
    assert.match(steps[1], /SVtựđánhgiá.*13\.800\/14\.000/);
    assert.match(steps[2], /Lớpchốtđiểm.*350\/396/);
    assert.match(steps[3], /Lớpbàngiao.*300\/396/);
    assert.match(steps[4], /Khoaký.*250\/396/);
    assert.match(steps[5], /CTSVxácnhận.*200\/396/);
    assert.match(steps[6], /Côngbố.*Chưađủ/);
    assert.ok(await card.getByText('Vào quản lý').isVisible());
    await page.getByRole('table').getByText('20/01/2026').waitFor();
    assert.deepEqual(await page.getByRole('table').getByText(/^Năm học /).allTextContents(),
      ['Năm học 2025–2026', 'Năm học 2024–2025']);
    assert.deepEqual(state.reads.filter(url => url.pathname !== base).map(url => url.pathname).sort(), [
      base + '/' + OPEN_ROUND_ID + '/cong-bo', base + '/' + OPEN_ROUND_ID + '/tien-do',
    ]);
    assert.equal(state.reads.find(url => url.pathname.endsWith('/tien-do')).searchParams.get('size'), '1');
    assert.ok(await card.evaluate(el => el.scrollWidth <= el.clientWidth), 'no horizontal card scroll');
    await snapshot(page, 'current-round', viewport.width);
    await card.getByRole('link', { name: 'Vào quản lý' }).click();
    await page.getByRole('tab', { name: 'Tiến độ', selected: true }).waitFor();
    const faculties = page.getByRole('table', { name: 'Tiến độ theo Khoa' });
    await faculties.waitFor();
    assert.equal(await faculties.locator('tbody tr').count(), 9);
    await snapshot(page, 'progress-units', viewport.width);
    await button(page, 'Công nghệ thông tin').click();
    await button(page, '23A').click();
    await page.getByText('GVCN đã ký đủ', { exact: false }).first().waitFor();
    await snapshot(page, 'progress-panel', viewport.width);
    await page.keyboard.press('Escape');
    await button(page, 'Xóa bộ lọc').waitFor();
    await page.getByRole('tab', { name: 'Thiết lập' }).click();
    await entry(page, 'classDeadline').waitFor();
    assert.equal(await page.locator('[name="title"],[name="semesterId"],[name="formVersionId"]').count(),0);
    await assertCentered(page,entry(page,'classDeadline'));
    await snapshot(page,'open-settings',viewport.width);
    await page.getByRole('tab', { name: 'Tiến độ' }).click();
    await button(page, 'Xóa bộ lọc').waitFor();
    await button(page, '23A').waitFor();
    const search = page.getByRole('searchbox', {name:'Tìm mã, tên lớp'});
    await search.fill('lop 23t395');
    await button(page, 'Tìm trong toàn đợt').click();
    await button(page, '23T395').waitFor();
    assert.equal(await page.locator('ol[aria-label="Tiến độ đánh giá"] button').count(),0);
    await search.fill('');
    await page.getByRole('combobox',{name:'Tình trạng',exact:true}).selectOption('pending');
    await page.getByText('50 lớp · 1.750 sinh viên', {exact:true}).waitFor();
    await snapshot(page, 'progress-classes', viewport.width);
    await button(page,'Xem điều kiện công bố').click();
    const conditions = page.getByRole('dialog', { name:'Điều kiện công bố' });
    await conditions.getByText('Phiếu có kết quả hợp lệ').waitFor();
    await page.keyboard.press('Escape');
    assert.equal(state.reads.filter(url => url.pathname.endsWith('/tien-do') && url.searchParams.get('size') === '100').length,8);
  });
}

test('DRL-103 · đợt chưa có SV mở đúng luồng chọn khi còn hạn', async t => {
  const state = scenario();
  state.rounds.get(DRAFT_ROUND_ID).detail.schedule = state.rounds.get(OPEN_ROUND_ID).detail.schedule;
  state.rounds.delete(OPEN_ROUND_ID);
  state.rounds.delete(PUBLISHED_ROUND_ID);
  const page = await session(t, state, '', { width: 1366, height: 768 });
  const link = page.getByRole('link', { name: 'Chọn sinh viên' });
  await link.waitFor();
  assert.equal(await page.getByRole('table').count(), 0);
  await snapshot(page, 'draft-round', 1366);
  await link.click();
  await page.getByRole('tab', { name: 'Danh sách xét', selected: true }).waitFor();
  assert.equal(new URL(page.url()).searchParams.get('roundId'), DRAFT_ROUND_ID);
});

test('DRL-103 · mất tiến độ vẫn xem được lịch sử, thử lại chỉ đọc tiến độ', async t => {
  const state = scenario();
  state.permissions = ['drl.round.manage', 'drl.round.read'];
  state.failProgress = true;
  const page = await session(t, state);
  const card = page.getByRole('article', { name: state.rounds.get(OPEN_ROUND_ID).detail.title });
  await page.getByRole('table').getByText('20/01/2026').waitFor();
  await button(card, 'Thử lại').waitFor();
  const reads = () => state.reads.filter(url => url.pathname === base).length;
  const before = reads();
  assert.equal(await card.getByRole('listitem').count(), 0);
  state.failProgress = false;
  await button(card, 'Thử lại').click();
  await card.getByText('350/396').waitFor();
  assert.equal(reads(), before);
  assert.equal(state.writes.length, 0);
});

test('DRL-103 · đợt vừa công bố khi tải tiến độ chuyển sang lịch sử sau thử lại', async t => {
  const state = scenario();
  state.permissions = ['drl.round.manage', 'drl.round.read'];
  const fallback = state.handleApi;
  state.handleApi = async (route, url) => {
    if (url.pathname !== base + '/' + OPEN_ROUND_ID + '/cong-bo') return fallback(route, url);
    return route.fulfill({ json: { roundId: OPEN_ROUND_ID, published: true, classCount: 396,
      sentCount: 396, signedCount: 396, confirmedCount: 396, facultyCount: 9, completedFacultyCount: 9,
      ballotCount: 14000, validResultCount: 14000, allowedActions: [] } });
  };
  const page = await session(t, state);
  const round = state.rounds.get(OPEN_ROUND_ID).detail;
  const card = page.getByRole('article', { name: round.title });
  const retry = button(card, 'Thử lại');
  await retry.waitFor();
  Object.assign(round, { status: 'PUBLISHED', publishedAt: '2026-06-25T00:00:00Z', allowedActions: [] });
  await retry.click();
  await page.getByRole('table').getByRole('link', { name: round.title }).waitFor();
  assert.equal(await card.count(), 0);
  assert.equal(state.writes.length, 0);
});

function addHistory(state, count) {
  const previous = state.rounds.get(PUBLISHED_ROUND_ID).detail;
  for (let i = 1; i <= count; i++) {
    state.rounds.set(String(i), { detail: { ...previous, roundId: String(i), roundCode: 'OLD-' + i,
      title: 'Đợt lịch sử ' + i, publishedAt: null } });
  }
}

test('DRL-103 · đầu trang lịch sử mới phải nhìn thấy sau khi nhấn Trang sau', async t => {
  const state = scenario();
  addHistory(state, 19);
  const page = await session(t, state, '', VIEWPORTS[1]);
  await button(page, 'Trang sau').click();
  const first = page.getByRole('link', { name: 'Đợt lịch sử 10' });
  await first.waitFor();
  const box = await first.boundingBox();
  assert.ok(box.y >= 0 && box.y + box.height <= VIEWPORTS[1].height, 'first row above or below viewport');
});

test('DRL-103 · lịch sử lặp lại nhóm năm khi qua trang, thiếu ngày công bố không lấy ngày lịch', async t => {
  const state = scenario();
  state.rounds.delete(OPEN_ROUND_ID);
  state.rounds.delete(DRAFT_ROUND_ID);
  addHistory(state, 10);
  const page = await session(t, state, '', { width: 1366, height: 768 });
  const table = page.getByRole('table', { name: 'Lịch sử đánh giá' });
  await button(page, 'Trang sau').waitFor();
  assert.equal(await table.getByRole('link').count(), 10);
  assert.equal(await page.getByRole('article').count(), 0);
  await button(page, 'Trang sau').click();
  await table.getByRole('link', { name: 'Đợt lịch sử 10' }).waitFor();
  assert.equal(await table.getByRole('link').count(), 1);
  assert.equal(await table.getByText('Năm học 2025–2026', { exact: true }).count(), 1);
  assert.equal(await table.getByText('—', { exact: true }).count(), 1);
  assert.equal(new URL(page.url()).searchParams.get('page'), '1');
  await snapshot(page, 'published-only', 1366);
});

test('DRL-103 · chưa có đợt chỉ có một hành động tạo, không có bảng hay bộ lọc', async t => {
  const state = scenario();
  state.rounds.clear();
  const page = await session(t, state, '', { width: 1366, height: 768 });
  await page.getByText(/Chưa có đợt đánh giá/).waitFor();
  assert.equal(await button(page, 'Tạo đợt').count(), 1);
  assert.equal(await page.getByRole('table').count(), 0);
  assert.equal(await page.getByRole('combobox', { name: 'Năm học' }).count(), 0);
  await snapshot(page, 'empty-list', 1366);
  await button(page, 'Tạo đợt').click();
  await createDialog(page).waitFor();
});

test('DRL-103 · gợi ý tên theo học kỳ, giữ tên đã sửa và tự chọn mẫu duy nhất', async t => {
  const state = scenario();
  state.rounds.clear();
  const page = await session(t, state, '?mode=new', { width: 1366, height: 768 });
  const modal = createDialog(page);
  const semester = modal.locator('[name="semesterId"]');
  const title = modal.locator('[name="title"]');
  await semester.locator('option[value="2610"]').waitFor({ state: 'attached' });
  assert.equal(await semester.inputValue(), '');
  assert.equal(await modal.locator('[name="formVersionId"]').inputValue(), '41');
  assert.equal(await semester.evaluate(el => document.activeElement === el), true);
  const preview = modal.getByRole('link', { name: 'Xem biểu mẫu' });
  assert.equal(await preview.getAttribute('target'), '_blank');
  assert.equal(await preview.getAttribute('href'), '/quan-ly/drl/bieu-mau?formVersionId=41');
  await semester.selectOption('2610');
  assert.equal(await title.inputValue(), 'Đánh giá rèn luyện học kỳ I năm học 2026–2027');
  await semester.selectOption('2520');
  assert.equal(await title.inputValue(), 'Đánh giá rèn luyện học kỳ II năm học 2025–2026');
  await setSchedule(modal);
  await snapshot(page, 'create-filled', 1366);
  await title.fill('Đợt bổ sung');
  await semester.selectOption('2510');
  assert.equal(await title.inputValue(), 'Đợt bổ sung');
  assert.equal(state.writes.length, 0);
});

test('DRL-103 · nhiều phiên bản phải chọn thủ công, học kỳ đã có đợt không thể tạo thêm', async t => {
  const state = scenario();
  state.terms = state.terms.filter(term => term.semesterId !== '2610');
  state.forms.push({ ...state.forms[0], formVersionId: '42', formVersion: 2 });
  const page = await session(t, state, '?mode=new');
  const modal = createDialog(page);
  const form = modal.locator('[name="formVersionId"]');
  await form.locator('option[value="42"]').waitFor({ state: 'attached' });
  assert.equal(await form.inputValue(), '');
  assert.equal(await modal.getByRole('link', { name: 'Xem biểu mẫu' }).count(), 0);
  assert.equal(await button(modal, 'Tạo đợt').isDisabled(), true);
});

test('DRL-103 · khi chưa có mẫu, có đường dẫn đến Biểu mẫu tiêu chí và chặn tạo đợt', async t => {
  const state = scenario();
  state.forms = [];
  const page = await session(t, state, '?mode=new');
  const modal = createDialog(page);
  await modal.locator('a[href="/quan-ly/drl/bieu-mau"]').waitFor();
  assert.equal(await button(modal, 'Tạo đợt').isDisabled(), true);
});

test('DRL-103 · học kỳ vừa có đợt ở phiên khác, tải lại danh mục và giữ bản nhập', async t => {
  const state = scenario();
  const page = await session(t, state, '?mode=new');
  const modal = createDialog(page);
  const semester = modal.locator('[name="semesterId"]');
  await semester.selectOption('2610');
  await modal.locator('[name="title"]').fill('Tên đã nhập');
  await setSchedule(modal);
  let attempts = 0;
  await page.route('**' + base, route => {
    if (route.request().method() !== 'POST') return route.fallback();
    attempts++;
    state.rounds.set('9007199254740999', { detail: makeRoundDetail({ semesterId: '2610', status: 'DRAFT' }) });
    return problem(route, 409, 'DRL_UNPUBLISHED_ROUND_EXISTS');
  });
  await button(modal, 'Tạo đợt').click();
  await semester.locator('option[value="2610"]:disabled').waitFor({ state: 'attached' });
  assert.equal(await modal.locator('[name="title"]').inputValue(), 'Tên đã nhập');
  assert.equal(await entry(modal, 'classDeadline').inputValue(), dates[3]);
  assert.equal(await button(modal, 'Tạo đợt').isDisabled(), true);
  assert.equal(attempts, 1);
});

test('DRL-103 · sau khi gửi lịch sai, sửa riêng mốc bắt đầu xóa lỗi mốc kết thúc liên quan', async t => {
  const state = scenario();
  const page = await session(t, state, '?mode=new');
  const modal = createDialog(page);
  await modal.locator('[name="semesterId"]').selectOption('2610');
  await setSchedule(modal);
  const start = entry(modal, 'selfStartAt');
  const end = entry(modal, 'commonSelfDeadline');
  await start.fill(dates[1]);
  await button(modal, 'Tạo đợt').click();
  assert.equal(await end.getAttribute('aria-invalid'), 'true');
  await start.fill(dates[0]);
  await start.blur();
  assert.equal(await end.getAttribute('aria-invalid'), 'false');
  assert.equal(await end.inputValue(), dates[1]);
  assert.equal(state.writes.length, 0);
});

test('DRL-103 · nhập nhanh, kiểm tra mốc liền kề, chọn giờ nhanh và giữ nguyên các mốc khác', async t => {
  const state = scenario();
  const page = await session(t, state, '?mode=new', { width: 960, height: 540 });
  const modal = createDialog(page);
  const start = entry(modal, 'selfStartAt');
  const end = entry(modal, 'commonSelfDeadline');
  await start.fill('5/1/2099 8:00');
  await start.press('Tab');
  assert.equal(await start.inputValue(), '05/01/2099 08:00');
  await end.fill('050120990800');
  await end.blur();
  assert.equal(await end.inputValue(), '05/01/2099 08:00');
  assert.equal(await end.getAttribute('aria-invalid'), 'true');
  await end.fill('');
  const trigger = button(modal, 'Chọn lịch · Kết thúc tự đánh giá');
  await trigger.click();
  const picker = page.getByRole('dialog', { name: 'Chọn ngày và giờ' });
  assert.equal(await button(picker, 'Ngày 4 tháng 1 năm 2099').isDisabled(), true);
  await button(picker, 'Ngày 5 tháng 1 năm 2099').click();
  assert.equal(await button(picker, 'Chọn').isDisabled(), true);
  await button(picker, '08:00').click();
  assert.equal(await button(picker, 'Chọn').isDisabled(), true);
  await button(picker, '17:00').click();
  assert.equal(await end.inputValue(), '');
  await snapshot(page, 'calendar', 960);
  await button(picker, 'Chọn').click();
  assert.equal(await end.inputValue(), '05/01/2099 17:00');
  await trigger.click();
  await page.keyboard.press('ArrowRight');
  await page.keyboard.press('Enter');
  assert.equal(await button(picker, 'Ngày 6 tháng 1 năm 2099').getAttribute('aria-pressed'), 'true');
  await picker.getByRole('textbox', { name: 'Giờ' }).fill('14');
  await picker.getByRole('textbox', { name: 'Phút' }).fill('35');
  await page.keyboard.press('Escape');
  await picker.waitFor({ state: 'hidden' });
  assert.equal(await trigger.evaluate(el => el === document.activeElement), true);
  assert.equal(await end.inputValue(), '05/01/2099 17:00');
  assert.equal(await start.inputValue(), '05/01/2099 08:00');
  assert.equal(await entry(modal, 'classStartAt').inputValue(), '');
  assert.equal(await entry(modal, 'classDeadline').inputValue(), '');
  await entry(modal, 'classStartAt').fill('05/01/2099 17:00');
  await entry(modal, 'classStartAt').blur();
  assert.notEqual(await entry(modal, 'classStartAt').getAttribute('aria-invalid'), 'true');
  assert.equal(state.writes.length, 0);
});

test('DRL-103 · chọn ngày và giờ trên điện thoại, hủy chỉ đóng lịch và giữ dữ liệu đã chọn', async t => {
  const state = scenario();
  const page = await session(t, state, '?mode=new', { width: 390, height: 844 });
  const modal = createDialog(page);
  const start = entry(modal, 'selfStartAt');
  await start.fill('01/04/2099 08:00');
  const trigger = button(modal, 'Chọn lịch · Bắt đầu tự đánh giá');
  await trigger.click();
  const picker = page.getByRole('dialog', { name: 'Chọn ngày và giờ' });
  await button(picker, 'Tháng sau').click();
  assert.equal(await button(picker, 'Chọn').isDisabled(), true);
  await button(picker, 'Ngày 5 tháng 5 năm 2099').click();
  await picker.getByRole('textbox', { name: 'Giờ' }).fill('14');
  await picker.getByRole('textbox', { name: 'Phút' }).fill('35');
  await snapshot(page, 'calendar', 390);
  await button(picker, 'Chọn').click();
  assert.equal(await start.inputValue(), '05/05/2099 14:35');
  await trigger.click();
  await button(picker, 'Ngày 8 tháng 5 năm 2099').click();
  await page.keyboard.press('Escape');
  await picker.waitFor({ state: 'hidden' });
  assert.equal(await trigger.evaluate(el => el === document.activeElement), true);
  assert.equal(await start.inputValue(), '05/05/2099 14:35');
  assert.equal(state.writes.length, 0);
});

test('DRL-103 · năm học và kỳ chỉ lọc lịch sử trên máy chủ và giữ nguyên khi trở về', async t => {
  const state = scenario();
  const page = await session(t, state);
  const title = state.rounds.get(PUBLISHED_ROUND_ID).detail.title;
  const history = page.getByRole('table', { name: 'Lịch sử đánh giá' });
  await history.getByText('Năm học 2025–2026', { exact: true }).waitFor();
  const current = page.getByRole('link', { name: state.rounds.get(OPEN_ROUND_ID).detail.title });
  await current.waitFor();
  const currentReads = () => state.reads.filter(url => url.searchParams.get('status') !== 'PUBLISHED').length;
  const before = currentReads();
  await page.getByRole('combobox', { name: 'Năm học' }).selectOption('2025');
  await page.getByRole('combobox', { name: 'Học kỳ' }).selectOption('2');
  await page.getByText(/Không có đợt.*phù hợp/).waitFor();
  assert.ok(await current.isVisible());
  await page.getByRole('combobox', { name: 'Học kỳ' }).selectOption('1');
  await history.getByRole('link', { name: title }).waitFor();
  assert.equal(await history.getByText('Năm học 2025–2026', { exact: true }).count(), 0);
  assert.equal(currentReads(), before);
  await history.getByRole('link', { name: title }).press('Enter');
  await page.getByRole('heading', { level: 1, name: title }).waitFor();
  assert.equal(new URL(page.url()).searchParams.get('roundId'), PUBLISHED_ROUND_ID);
  await page.getByRole('link', { name: 'Đợt đánh giá', exact: true }).click();
  await history.getByRole('link', { name: title }).waitFor();
  assert.equal(await history.locator('tbody tr').count(), 1);
  const query = state.reads.findLast(url => url.searchParams.get('status') === 'PUBLISHED').searchParams;
  assert.deepEqual([query.get('academicYear'), query.get('semesterHalf')], ['2025', '1']);
  await button(page, 'Xóa lọc').click();
  await history.getByText('Năm học 2025–2026', { exact: true }).waitFor();
});

test('DRL-103 · kiểm tra tên trước khi tạo, dùng lại khóa sau 500, chuyển đến Danh sách xét', async t => {
  const state = scenario();
  state.failCreate = true;
  const page = await session(t, state, '?mode=new');
  const modal = createDialog(page);
  await modal.locator('select[name="semesterId"]').selectOption('2610');
  await modal.locator('select[name="formVersionId"]').selectOption('41');
  await modal.locator('input[name="title"]').fill('');
  await setSchedule(modal);
  await button(modal, 'Tạo đợt').click();
  assert.equal(state.writes.length, 0);
  const title = 'Đợt kiểm thử lập mới';
  await modal.locator('input[name="title"]').fill(title);
  await button(modal, 'Tạo đợt').click();
  await button(modal, 'Gửi lại cùng yêu cầu').waitFor();
  assert.equal(state.writes.length, 1);
  await button(modal, 'Gửi lại cùng yêu cầu').click();
  await page.getByRole('heading', { name: title, level: 1 }).waitFor();
  assert.equal(await page.getByRole('tab', { name: 'Danh sách xét' }).getAttribute('aria-selected'), 'true');
  assert.equal(state.writes.length, 2);
  assert.deepEqual(state.writes[0], state.writes[1]);
  assert.ok(state.writes[0].key);
  assert.equal('roundCode' in state.writes[0].body, false);
  assert.equal(state.writes[0].body.schedule.selfStartAt, '2099-04-01T01:00:00.0000000Z');
});
