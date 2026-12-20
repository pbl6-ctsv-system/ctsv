// From ctsv/frontend: node --test e2e/drl/roster.mjs
// Real Chrome / Vite, synthetic students, stubbed HTTP. SQL guarantees have dedicated server tests.
import assert from 'node:assert/strict';
import { after, before, test } from 'node:test';
import {
  DESKTOP, VIEWPORTS, assertCleanViewport, assertNoA11yViolations, button, openDrlSession, startDrlBrowser,
} from './drl-browser.mjs';
import { rosterScenario } from './roster-fixtures.mjs';

const output = '../target/drl-104-ui';
let harness;

before(async () => { harness = await startDrlBrowser(output); });
after(async () => { await harness?.close(); });

async function visit(t, options = {}, viewport = DESKTOP) {
  const scenario = rosterScenario(options);
  const { page } = await openDrlSession(t, { ...harness, output, viewport, handleApi: scenario.handleApi });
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
    assert.equal(await page.getByRole('tab').count(), 3);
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
    assert.equal(await button(page, 'Bổ sung sinh viên').count(), 0);
    assert.equal(await button(page, 'Điều chỉnh danh sách').count(), 0);
    await openClass(page, 'Công nghệ thông tin', '22T_DT1');
    await page.getByText('Nguyễn Văn An').waitFor();
    assert.deepEqual(rosterCalls(requests), ['GET /tong-hop', 'GET ']);
    await assertNoA11yViolations(page, status + ' history');
  });
}
