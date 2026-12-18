// From ctsv/frontend: node --test e2e/drl/forms.mjs
// Chrome and Vite are real. Auth, bootstrap and every API request run against in-memory fixtures.
import assert from 'node:assert/strict';
import { execFileSync } from 'node:child_process';
import { after, before, test } from 'node:test';
import {
  DESKTOP, MOBILE, VIEWPORTS, assertCleanViewport, assertNoA11yViolations, button,
  collection, openDrlSession, problem, startDrlBrowser,
} from './drl-browser.mjs';

const path = '/quan-ly/drl/bieu-mau';
const api = '/api/ctsv/drl/quan-ly/bieu-mau';
const output = '../target/drl-102-ui';
let harness, origin, browser, reference;

before(async () => {
  reference = JSON.parse(execFileSync('pwsh', [
    '-NoProfile', '-NonInteractive', '-File', '../tools/dev/drl/Drl.Forms.ps1', '-Action', 'Export',
  ], { encoding: 'utf8' }));
  assert.equal(reference.groups.flatMap(group => group.criteria).length, 52);
  harness = await startDrlBrowser(output);
  ({ origin, browser } = harness);
});

after(async () => {
  await harness?.close();
});

// Keep the IDs outside JS's safe integer range to catch any conversion to Number.
const originalId = '9007199254740993';
const nextId = '9007199254740995';
const secondId = '9007199254740997';
const inspect = page => page.locator('aside[aria-label="Chi tiết biểu mẫu"]');
const view = (page, code = 'RL2120', version = 1) =>
  page.getByRole('link', { name: new RegExp(`^Xem ${code} phiên bản ${version}(?: · |$)`) });
const field = (page, name) => page.locator(`[name="${name}"]`);

function detail(payload, receipt, allowed) {
  const groups = payload.groups.map((group, g) => {
    const groupId = receipt.formVersionId.slice(-3) + String(g + 1);
    const ids = new Map(group.criteria.map((c, i) => [c.criterionCode, groupId + String(i).padStart(2, '0')]));
    const criteria = group.criteria.map(({ parentCriterionCode, ...c }) => ({
      ...c, criterionId: ids.get(c.criterionCode), parentCriterionId: ids.get(parentCriterionCode) ?? null,
    }));
    return { ...group, groupId, criteria };
  });
  return { ...payload, ...receipt, groups, allowedActions: allowed ? ['adjust'] : [] };
}

function formsApi(options) {
  const initial = {
    formVersionId: originalId, formCode: 'RL2120', formVersion: 1,
    baseFormVersionId: null, baseFormVersion: null,
  };
  const forms = [detail(reference, initial, !options.readOnly)];
  if (options.legacy) forms[0].groups = [];
  if (options.paged) {
    for (let n = 1; n <= 20; n++) {
      forms.push({ ...forms[0], formVersionId: String(n), formCode: 'RL' + (3000 + n) });
    }
  }
  if (options.second) {
    forms.push(detail({ ...reference, title: 'Phiếu đánh giá bổ sung' },
      { ...initial, formVersionId: secondId, formCode: 'RL2999' }, true));
  }
  const posts = [];
  let receipt;
  let failedRead = false;
  async function respond(route, url) {
    const request = route.request();
    if (request.method() === 'GET' && url.pathname === api) {
      const code = url.searchParams.get('formCode');
      const filtered = forms.filter(form => !code || form.formCode === code)
        .map(({ groups, generalInstructions, ratingThresholds, ...item }) => item);
      return route.fulfill({ json: collection(url, filtered, options.readOnly ? [] : ['create']) });
    }
    if (request.method() === 'GET') {
      const found = forms.find(item => url.pathname === api + '/' + item.formVersionId);
      if (!found) return problem(route, 404, 'RESOURCE_NOT_FOUND');
      if (found.formVersionId === originalId && options.delay) await options.delay;
      if (found.formVersionId === nextId && options.failRead && !failedRead) {
        failedRead = true;
        return options.failRead === 404
          ? problem(route, 404, 'RESOURCE_NOT_FOUND')
          : problem(route, 500, 'INTERNAL_ERROR');
      }
      return route.fulfill({ json: found });
    }
    const derive = url.pathname === api + '/' + originalId + '/phien-ban';
    if (request.method() !== 'POST' || !(derive || url.pathname === api)) {
      return problem(route, 404, 'RESOURCE_NOT_FOUND');
    }
    const headers = request.headers();
    const body = request.postDataJSON();
    posts.push({ path: url.pathname, key: headers['idempotency-key'], ifMatch: headers['if-match'], body });
    if (options.postDenied) return problem(route, 403, 'PERMISSION_DENIED');
    if (options.inProgress && posts.length === 1) return problem(route, 409, 'IDEMPOTENCY_IN_PROGRESS');
    if (options.inProgress && posts.length === 2) {
      return route.fulfill({ status: 409, contentType: 'application/problem+json', body: '{"errorCode":"IDEMPOTENCY_IN_' });
    }
    if (options.holdPost && posts.length === 1) await options.holdPost;
    if (options.validation && posts.length === 1) {
      return problem(route, 400, 'VALIDATION_ERROR', 'Không thể hoàn tất yêu cầu.', [{
        field: options.validation, message: 'Nội dung tiêu chí cần điều chỉnh.', scope: 'FIELD', code: 'VALIDATION_ERROR',
      }]);
    }
    const replay = Boolean(receipt);
    if (!replay) {
      receipt = {
        formVersionId: nextId, formCode: derive ? 'RL2120' : body.formCode,
        formVersion: derive ? 2 : 1, baseFormVersionId: derive ? originalId : null,
      };
      forms.unshift(detail(body, { ...receipt, baseFormVersion: derive ? 1 : null }, true));
      if (options.dropResponse) return route.abort('connectionreset');
    }
    return route.fulfill({
      status: 201,
      json: receipt,
      headers: { Location: api + '/' + nextId, 'Idempotency-Replayed': String(replay) },
    });
  }
  return { respond, posts };
}

async function session(t, { manage = true, viewport = DESKTOP, ...options } = {}) {
  const calls = [];
  const { respond, posts } = formsApi(options);
  const profile = {
    username: manage ? 'cv.demo' : 'cb.demo',
    accountId: manage ? '301' : '302',
    displayName: 'Cán bộ thử nghiệm',
    functions: [],
  };
  const { page } = await openDrlSession(t, {
    browser,
    origin,
    output,
    viewport,
    profile,
    permissions: manage ? ['drl.round.read', 'drl.round.manage'] : ['drl.round.read'],
    login: true,
    handleApi(route, url) {
      calls.push(url.pathname);
      if (url.pathname.startsWith(api)) return respond(route, url);
      return false;
    },
  });
  return { page, calls, posts };
}

test('DRL-102 · chuyên viên chỉ đọc đợt không có menu hay quyền mở URL biểu mẫu', async t => {
  const { page, calls } = await session(t, { manage: false });
  assert.equal(await page.locator(`a[href="${path}"]`).count(), 0);
  await page.goto(origin + path);
  await page.getByRole('heading', { name: 'Không có quyền truy cập' }).waitFor();
  assert.equal(calls.filter(url => url.startsWith(api)).length, 0);
});

test('DRL-102 · chuyên viên có quyền mở danh sách từ thanh điều hướng', async t => {
  const { page } = await session(t);
  const nav = page.getByRole('navigation', { name: 'Chức năng CTSV' });
  const toggle = button(nav, 'Điểm rèn luyện');
  if (await toggle.getAttribute('aria-expanded') === 'false') await toggle.click();
  await nav.locator(`a[href="${path}"]`).click();
  await page.getByRole('heading', { name: 'Biểu mẫu tiêu chí', exact: true }).waitFor();
  await button(page, 'Tạo biểu mẫu').waitFor();
  await view(page).waitFor();
});

test('DRL-102 · lọc mã giữ focus khi nhập chậm và bỏ lọc hiển thị lại các phiên bản', async t => {
  const { page } = await session(t, { second: true });
  await page.goto(origin + path);
  await view(page, 'RL2999').waitFor();
  const initialHistory = await page.evaluate(() => history.length);
  const search = page.getByRole('searchbox', { name: 'Mã biểu mẫu' });
  await search.fill('RL21');
  await page.getByRole('heading', { name: 'Không tìm thấy mã biểu mẫu' }).waitFor();
  assert.equal(await button(page, 'Xóa bộ lọc').count(), 1);
  assert.equal(await search.evaluate(input => input === document.activeElement), true);
  assert.equal(await page.evaluate(() => history.length), initialHistory);
  await page.keyboard.type('20');
  await view(page).waitFor();
  assert.equal(new URL(page.url()).searchParams.get('formCode'), 'RL2120');
  assert.equal(await view(page, 'RL2999').count(), 0);
  assert.equal(await page.evaluate(() => history.length), initialHistory);
  await button(page, 'Xóa mã biểu mẫu').click();
  await view(page, 'RL2999').waitFor();
  assert.equal(new URL(page.url()).searchParams.has('formCode'), false);
  assert.equal(await page.evaluate(() => history.length), initialHistory);
  // Empty-state "Xóa bộ lọc" button also clears the filter cleanly with replace: true.
  await search.fill('NOPE');
  await page.getByRole('heading', { name: 'Không tìm thấy mã biểu mẫu' }).waitFor();
  await button(page, 'Xóa bộ lọc').click();
  await view(page, 'RL2999').waitFor();
  assert.equal(new URL(page.url()).searchParams.has('formCode'), false);
  assert.equal(await page.evaluate(() => history.length), initialHistory);
});

test('DRL-102 · phân trang phía máy chủ và giữ trang khi quay lại chi tiết', async t => {
  const { page } = await session(t, { paged: true });
  await page.goto(origin + path);
  await view(page).waitFor();
  assert.equal(await view(page, 'RL3020').count(), 0);
  await button(page, 'Trang sau').click();
  await view(page, 'RL3020').click();
  await inspect(page).getByText(reference.title, { exact: true }).waitFor();
  assert.equal(new URL(page.url()).searchParams.get('page'), '1');
  await page.goBack();
  await inspect(page).waitFor({ state: 'detached' });
  await view(page, 'RL3020').waitFor();
  const size = page.getByRole('combobox', { name: 'Số dòng mỗi trang' });
  assert.equal(await size.count(), 1);
  await size.selectOption('50');
  await view(page).waitFor();
  await view(page, 'RL3020').waitFor();
  await page.reload();
  await view(page, 'RL3020').waitFor();
  assert.equal(await size.inputValue(), '50');
  assert.equal(new URL(page.url()).searchParams.has('page'), false);
});

async function capture(page, state) {
  const { width, height } = page.viewportSize();
  await assertCleanViewport(page, `forms-${state}-${width}x${height}`, `${output}/forms-${state}-${width}x${height}.png`);
}

test('DRL-102 · không hiện nút tạo hoặc kế thừa khi thiếu allowedActions', async t => {
  const { page } = await session(t, { readOnly: true });
  await page.goto(origin + path);
  await view(page).click();
  await inspect(page).getByText(reference.title, { exact: true }).waitFor();
  assert.equal(await button(page, 'Tạo biểu mẫu').count(), 0);
  assert.equal(await button(page, 'Tạo phiên bản mới').count(), 0);
});

for (const viewport of VIEWPORTS) {
  test(`DRL-102 · danh sách, chi tiết, bàn phím và kế thừa ${viewport.width}×${viewport.height}`, async t => {
    const { page } = await session(t, { viewport, second: true });
    const checkA11y = viewport === DESKTOP || viewport === MOBILE;
    const size = `${viewport.width}x${viewport.height}`;
    await page.goto(origin + path);
    await view(page).waitFor();
    await capture(page, 'list');
    if (checkA11y) await assertNoA11yViolations(page, `forms-list-${size}`);
    await view(page).focus();
    await page.keyboard.press('Enter');
    await inspect(page).getByText(reference.title, { exact: true }).waitFor();
    await button(inspect(page), 'Tạo phiên bản mới').waitFor();
    await capture(page, 'detail');
    if (checkA11y) await assertNoA11yViolations(page, `forms-detail-${size}`);
    const group = inspect(page).locator('details').filter({ hasText: reference.groups[0].name }).first();
    await group.locator('summary').click();
    const firstCode = reference.groups[0].criteria[0].criterionCode;
    await group.getByText('Hướng dẫn cho ' + firstCode, { exact: true }).first().waitFor();
    await capture(page, 'criteria');
    if (viewport === DESKTOP) await assertNoA11yViolations(page, `forms-criteria-${size}`);
    await page.keyboard.press('Escape');
    await inspect(page).waitFor({ state: 'detached' });
    if (viewport.width < 1440) {
      await page.waitForFunction(() => document.activeElement?.getAttribute('aria-label')?.startsWith('Xem RL2120 phiên bản 1 · '));
    }
    await view(page).click();
    await button(inspect(page), 'Tạo phiên bản mới').click();
    const title = field(page, 'title');
    await title.waitFor();
    assert.equal(await title.inputValue(), reference.title);
    await capture(page, 'editor');
    if (viewport === DESKTOP) await assertNoA11yViolations(page, `forms-editor-${size}`);
    const submitBounds = await button(page, 'Kiểm tra và tạo').boundingBox();
    assert.ok(submitBounds.y >= 0 && submitBounds.y + submitBounds.height <= viewport.height,
      'Long forms keep the action visible before scrolling');
    await button(page, 'Kiểm tra và tạo').click();
    await button(page.getByRole('dialog'), 'Xác nhận tạo').waitFor();
    await capture(page, 'confirm');
    if (viewport === DESKTOP) await assertNoA11yViolations(page, `forms-confirm-${size}`);
  });
}

test('DRL-102 · phản hồi chậm của mẫu cũ không thay nội dung mẫu vừa mở', async t => {
  const slow = Promise.withResolvers();
  const { page } = await session(t, { second: true, delay: slow.promise });
  const old = request => request.url() === origin + api + '/' + originalId;
  await page.goto(origin + path);
  let first;
  try {
    [first] = await Promise.all([page.waitForRequest(old), view(page).click()]);
    await view(page, 'RL2999').click();
    await inspect(page).getByText('Phiếu đánh giá bổ sung', { exact: true }).waitFor();
  } finally {
    slow.resolve();
  }
  const response = await first.response();
  if (response) await response.finished();
  await button(inspect(page), 'Tạo phiên bản mới').click();
  assert.equal(await field(page, 'title').inputValue(), 'Phiếu đánh giá bổ sung');
});

async function submit(page) {
  await button(page, 'Kiểm tra và tạo').click();
  await button(page.getByRole('dialog'), 'Xác nhận tạo').click();
}

async function fillFields(page, values) {
  for (const [name, value] of Object.entries(values)) await field(page, name).fill(value);
}

function assertPost(post, expectedPath) {
  assert.equal(post.path, expectedPath);
  assert.match(post.key, /^[a-f0-9]{8}-[a-f0-9]{4}-4[a-f0-9]{3}-[89ab][a-f0-9]{3}-[a-f0-9]{12}$/);
  assert.equal(post.ifMatch, undefined);
}

async function removeLast(page, name) {
  const waiting = page.waitForEvent('dialog').then(async dialog => {
    await dialog.accept();
    assert.equal(dialog.type(), 'confirm');
  });
  await Promise.all([waiting, button(page, name).last().click()]);
}

test('DRL-102 · thêm và bỏ nhóm, dòng, ngưỡng giữ đúng liên kết hướng dẫn khi gửi', async t => {
  const { page, posts } = await session(t);
  await page.goto(origin + path);
  await button(page, 'Tạo biểu mẫu').click();
  const title = 'Đánh giá học tập và hoạt động xã hội';
  await fillFields(page, {
    formCode: 'RL3002', title, maxScore: '10',
    'groups[0].name': 'Học tập', 'groups[0].maxScore': '8',
    'groups[0].criteria[0].criterionCode': 'HT01',
    'groups[0].criteria[0].maxScore': '8',
    'groups[0].criteria[0].content': 'Tham gia học tập.',
    'ratingThresholds[0].label': 'Cần cải thiện',
  });
  await button(page, 'Thêm dòng').click();
  await field(page, 'groups[0].criteria[1].kind').selectOption('GUIDANCE');
  await fillFields(page, {
    'groups[0].criteria[1].criterionCode': 'HD01',
    'groups[0].criteria[1].content': 'Tham gia đầy đủ các buổi thực hành.',
  });
  await field(page, 'groups[0].criteria[1].parentCriterionCode').selectOption('HT01');
  await button(page, 'Thêm dòng').click();
  await field(page, 'groups[0].criteria[2].content').fill('Tiêu chí thêm nhầm');
  await removeLast(page, 'Bỏ dòng');
  await button(page, 'Thêm nhóm').click();
  await fillFields(page, {
    'groups[1].name': 'Hoạt động xã hội', 'groups[1].maxScore': '2',
    'groups[1].criteria[0].criterionCode': 'XH01',
    'groups[1].criteria[0].maxScore': '2',
    'groups[1].criteria[0].content': 'Tham gia hoạt động cộng đồng.',
  });
  await button(page, 'Thêm nhóm').click();
  await field(page, 'groups[2].name').fill('Nhóm thêm nhầm');
  await removeLast(page, 'Bỏ nhóm');
  await button(page, 'Thêm ngưỡng').click();
  await fillFields(page, { 'ratingThresholds[1].label': 'Đạt', 'ratingThresholds[1].minScore': '0.00' });
  await button(page, 'Thêm ngưỡng').click();
  await field(page, 'ratingThresholds[2].label').fill('Ngưỡng thêm nhầm');
  await removeLast(page, 'Bỏ ngưỡng');
  await button(page, 'Kiểm tra và tạo').click();
  const duplicate = field(page, 'ratingThresholds[1].minScore');
  await page.waitForFunction(() => document.activeElement?.getAttribute('name') === 'ratingThresholds[1].minScore');
  assert.equal(await duplicate.getAttribute('aria-invalid'), 'true');
  assert.equal(posts.length, 0);
  await duplicate.fill('5');
  await submit(page);
  await inspect(page).getByText(title, { exact: true }).waitFor();
  assert.equal(posts.length, 1);
  const { groups, ratingThresholds } = posts[0].body;
  assert.deepEqual(groups.map(group => group.criteria.map(c => c.criterionCode)), [['HT01', 'HD01'], ['XH01']]);
  const guidance = groups[0].criteria[1];
  assert.equal(guidance.kind, 'GUIDANCE');
  assert.equal(guidance.parentCriterionCode, 'HT01');
  assert.equal(guidance.maxScore, null);
  assert.deepEqual(ratingThresholds, [{ minScore: '0', label: 'Cần cải thiện' }, { minScore: '5', label: 'Đạt' }]);
});

test('DRL-102 · giữ các ô lỗi còn lại, không cướp focus khi gõ và cảnh báo trước khi bỏ dữ liệu', async t => {
  const { page, posts } = await session(t);
  await page.goto(origin + path);
  await button(page, 'Tạo biểu mẫu').click();
  await button(page, 'Kiểm tra và tạo').click();
  const code = field(page, 'formCode');
  await page.waitForFunction(() => document.activeElement?.getAttribute('name') === 'formCode');
  assert.equal(await field(page, 'title').getAttribute('aria-invalid'), 'true');
  // Type sequentially to verify editing one invalid field never hijacks focus to the next invalid field.
  await code.pressSequentially('RL1030');
  assert.equal(await code.evaluate(input => input === document.activeElement), true);
  assert.equal(await code.inputValue(), 'RL1030');
  assert.equal(await field(page, 'title').getAttribute('aria-invalid'), 'true');
  assert.equal(await code.getAttribute('aria-invalid'), null);
  // Cross-field client validation clears immediately when fixing a sibling field.
  await field(page, 'maxScore').fill('10');
  await field(page, 'groups[0].maxScore').fill('10');
  assert.equal(await field(page, 'maxScore').getAttribute('aria-invalid'), null);
  page.once('dialog', dialog => dialog.dismiss());
  await button(page, 'Quay lại').click();
  assert.equal(await code.inputValue(), 'RL1030');
  assert.equal(posts.length, 0);
});

test('DRL-102 · khóa gửi khi quyền ghi bị thu hồi trong lúc nhập', async t => {
  const { page, posts } = await session(t, { postDenied: true });
  await page.goto(origin + path);
  await view(page).click();
  await button(inspect(page), 'Tạo phiên bản mới').click();
  await submit(page);
  await page.getByRole('alert').filter({ hasText: /không có quyền/i }).waitFor();
  assert.equal(await field(page, 'title').isDisabled(), true);
  assert.equal(await button(page, 'Xác nhận lại').count(), 0);
  assert.equal(await button(page, 'Kiểm tra và tạo').count(), 0);
  assert.equal(posts.length, 1);
});

test('DRL-102 · 409 đang xử lý chỉ gửi lại theo yêu cầu với cùng dữ liệu và khóa kể cả khi mất nội dung lỗi', async t => {
  const { page, posts } = await session(t, { inProgress: true });
  await page.goto(origin + path);
  await view(page).click();
  await button(inspect(page), 'Tạo phiên bản mới').click();
  await submit(page);
  for (const attempt of [1, 2]) {
    await button(page, 'Xác nhận lại').waitFor();
    assert.equal(posts.length, attempt);
    assert.equal(await field(page, 'title').isDisabled(), true);
    await button(page, 'Xác nhận lại').click();
  }
  await view(page, 'RL2120', 2).waitFor();
  assert.equal(posts.length, 3);
  assertPost(posts[0], api + '/' + originalId + '/phien-ban');
  assert.deepEqual(posts[1], posts[0]);
  assert.deepEqual(posts[2], posts[0]);
});

test('DRL-102 · bản cũ thiếu nhóm hiển thị đúng lỗi và đưa focus đến nơi bổ sung', async t => {
  const { page, posts } = await session(t, { legacy: true });
  await page.goto(origin + path);
  await view(page).click();
  await button(inspect(page), 'Tạo phiên bản mới').click();
  await button(page, 'Kiểm tra và tạo').click();
  const error = page.getByText('Thêm ít nhất một nhóm tiêu chí.', { exact: true });
  assert.equal(await error.count(), 1);
  assert.equal(await error.getAttribute('role'), 'alert');
  assert.equal(await error.getAttribute('data-invalid'), 'true');
  assert.equal(await error.getAttribute('aria-invalid'), null);
  assert.equal(await error.evaluate(element => element === document.activeElement), true);
  await assertNoA11yViolations(page, 'forms-legacy-missing-groups');
  await button(page, 'Thêm nhóm').click();
  assert.equal(await field(page, 'groups[0].name').isVisible(), true);
  assert.equal(posts.length, 0);
});

test('DRL-102 · chờ lọc không thay trang khi đã chọn một phiên bản', async t => {
  const { page } = await session(t);
  await page.goto(origin + path);
  await view(page).waitFor();
  const search = page.getByRole('searchbox', { name: 'Mã biểu mẫu' });
  await search.fill('RL2');
  await view(page).click();
  await inspect(page).getByText(reference.title, { exact: true }).waitFor();
  // The outstanding 300 ms filter must never close a newer selection.
  await page.waitForTimeout(450);
  assert.equal(new URL(page.url()).searchParams.get('formVersionId'), originalId);
  assert.equal(await view(page).getAttribute('aria-label'), 'Xem RL2120 phiên bản 1 · ' + reference.title);
  await page.keyboard.press('Escape');
  assert.equal(await search.inputValue(), '');
});

test('DRL-102 · không nối hướng dẫn sang dòng khác vô tình dùng lại mã cũ', async t => {
  const { page, posts } = await session(t);
  await page.goto(origin + path);
  await view(page).click();
  await button(inspect(page), 'Tạo phiên bản mới').click();
  const parent = field(page, 'groups[0].criteria[1].parentCriterionCode');
  const original = await parent.inputValue();
  assert.ok(original);
  await field(page, 'groups[0].criteria[0].criterionCode').fill('NEW');
  await field(page, 'groups[0].criteria[2].kind').selectOption('SCORING');
  await field(page, 'groups[0].criteria[2].criterionCode').fill(original);
  assert.notEqual(await parent.inputValue(), original);
  assert.equal(posts.length, 0);
});

test('DRL-102 · đọc lại trả 404 sau khi có biên nhận vẫn cho thử GET', async t => {
  const { page, posts, calls } = await session(t, { failRead: 404 });
  await page.goto(origin + path);
  await view(page).click();
  await button(inspect(page), 'Tạo phiên bản mới').click();
  await submit(page);
  await view(page, 'RL2120', 2).waitFor();
  await button(inspect(page), 'Thử lại').click();
  await inspect(page).getByText(reference.title, { exact: true }).waitFor();
  assert.equal(posts.length, 1);
  assert.equal(calls.filter(url => url === api + '/' + nextId).length, 2);
});

test('DRL-102 · lỗi đọc danh sách sau khi tạo chỉ thử lại GET danh sách', async t => {
  const { page, posts, calls } = await session(t);
  await page.goto(origin + path);
  await view(page).click();
  await button(inspect(page), 'Tạo phiên bản mới').click();
  await page.route(url => url.pathname === api && url.searchParams.get('formCode') === 'RL2120',
    route => problem(route, 500, 'INTERNAL_ERROR'), { times: 1 });
  await submit(page);
  await inspect(page).getByText(reference.title, { exact: true }).waitFor();
  assert.equal(await inspect(page).getByText(/Đã tạo RL2120/).count(), 0);
  await button(inspect(page), 'Thử lại').click();
  await view(page, 'RL2120', 2).waitFor();
  await inspect(page).getByText(/Đã tạo RL2120 phiên bản 2/).waitFor();
  assert.equal(posts.length, 1);
  assert.equal(calls.filter(url => url === api + '/' + nextId).length, 1);
});

test('DRL-102 · lỗi ở nhóm khác mở đúng dòng và giữ cây, lỗi đọc lại sau 201 chỉ thử lại GET', async t => {
  const validation = 'groups[3].criteria[1].content';
  const { page, posts, calls } = await session(t, { validation, failRead: true });
  await page.goto(origin + path);
  await view(page).click();
  await button(inspect(page), 'Tạo phiên bản mới').click();
  const title = 'Đánh giá kết quả rèn luyện đợt bổ sung';
  await field(page, 'title').fill(title);
  await submit(page);
  await page.waitForFunction(name => document.activeElement?.getAttribute('name') === name, validation);
  const target = field(page, validation);
  assert.equal(await target.getAttribute('aria-invalid'), 'true');
  assert.equal(await target.inputValue(), reference.groups[3].criteria[1].content);
  assert.equal(await field(page, 'title').inputValue(), title);
  assert.equal(posts.length, 1);
  await capture(page, 'field-error');
  await assertNoA11yViolations(page, 'forms-field-error');
  const correction = 'Tham gia bảo hiểm y tế theo quy định của nhà trường.';
  await target.fill(correction);
  await submit(page);
  const retry = button(page, 'Thử lại');
  await retry.waitFor();
  assert.equal(posts.length, 2);
  assertPost(posts[1], api + '/' + originalId + '/phien-ban');
  assert.notEqual(posts[0].key, posts[1].key);
  const { formCode, ...copy } = structuredClone(reference);
  copy.groups[3].criteria[1].content = correction;
  assert.deepEqual(posts[1].body, { ...copy, title });
  assert.equal(calls.filter(url => url === api + '/' + nextId).length, 1);
  await retry.click();
  await inspect(page).getByText(title, { exact: true }).waitFor();
  await view(page, 'RL2120', 2).waitFor();
  assert.equal(posts.length, 2);
  assert.equal(calls.filter(url => url === api + '/' + nextId).length, 2);
  // Derived version shows "Kế thừa từ phiên bản 1" and clicking navigates back to the base version.
  await inspect(page).getByText('Kế thừa từ phiên bản 1').waitFor();
  await button(inspect(page), 'phiên bản 1').click();
  await inspect(page).getByText(reference.title, { exact: true }).waitFor();
  assert.equal(new URL(page.url()).searchParams.get('formVersionId'), originalId);
  await view(page, 'RL2120', 2).click();
  await inspect(page).getByText(title, { exact: true }).waitFor();
  await view(page).click();
  await inspect(page).getByText(reference.title, { exact: true }).waitFor();
});

test('DRL-102 · tạo mới mất phản hồi cần xác nhận lại cùng khóa và cùng cây', async t => {
  const hold = Promise.withResolvers();
  const { page, posts } = await session(t, {
    viewport: MOBILE, dropResponse: true, holdPost: hold.promise,
  });
  await page.goto(origin + path);
  await button(page, 'Tạo biểu mẫu').click();
  const title = 'Phiếu đánh giá thực hành';
  const fields = {
    formCode: 'RL3001', title, maxScore: '9,25',
    'groups[0].name': 'Tham gia học tập', 'groups[0].maxScore': '9,25',
    'groups[0].criteria[0].criterionCode': 'HT01',
    'groups[0].criteria[0].maxScore': '9,25',
    'groups[0].criteria[0].content': 'Đi học đúng giờ.',
    'ratingThresholds[0].label': 'Đạt',
  };
  await fillFields(page, fields);
  try {
    await Promise.all([page.waitForRequest(r => r.method() === 'POST' && r.url() === origin + api), submit(page)]);
    const busy = button(page.getByRole('dialog'), 'Đang tạo…');
    await busy.waitFor();
    assert.equal(await busy.isDisabled(), true);
    await page.keyboard.press('Enter');
    assert.equal(posts.length, 1);
  } finally {
    hold.resolve();
  }
  await button(page, 'Xác nhận lại').waitFor();
  await capture(page, 'unknown');
  assert.equal(await field(page, 'title').isDisabled(), true);
  assert.equal(posts.length, 1);
  assertPost(posts[0], api);
  assert.equal(posts[0].body.maxScore, '9.25');
  assert.equal(posts[0].body.formCode, 'RL3001');
  assert.equal(posts[0].body.groups[0].criteria[0].content, 'Đi học đúng giờ.');
  await button(page, 'Xác nhận lại').click();
  await inspect(page).getByText(title, { exact: true }).waitFor();
  await page.keyboard.press('Escape');
  await view(page, 'RL3001').waitFor();
  assert.equal(posts.length, 2);
  assert.deepEqual(posts[1], posts[0]);
});
