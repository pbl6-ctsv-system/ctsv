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
const formPage = page => page.getByRole('region', { name: 'Chi tiết biểu mẫu' });
const back = page => button(formPage(page), 'Biểu mẫu tiêu chí');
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
  if (options.legacyScore) {
    forms[0].groups[0].criteria[0].maxScore = '7.25';
  }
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
      if (options.listDelay?.pending) await options.listDelay.pending;
      const code = url.searchParams.get('formCode');
      const fold = value => value.normalize('NFD').replace(/\p{Diacritic}/gu, '').replace(/đ/gi,'d').toLowerCase();
      const keyword = fold(url.searchParams.get('keyword') || '');
      const filtered = forms.filter(form => [form.formCode, form.title].some(value => fold(value).includes(keyword))).filter(form => !code || form.formCode === code)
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
      return false;
    }
    const headers = request.headers();
    const body = request.postDataJSON();
    posts.push({ path: url.pathname, key: headers['idempotency-key'], ifMatch: headers['if-match'], body });
    if (options.conflictingCode && posts.length === 1) return problem(route, 409, 'DRL_FORM_CODE_EXISTS');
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

test('DRL-102 · lọc mã hoặc tên không dấu giữ focus khi nhập chậm và bỏ lọc hiển thị lại các phiên bản', async t => {
  const { page } = await session(t, { second: true });
  await page.goto(origin + path);
  await view(page, 'RL2999').waitFor();
  const initialHistory = await page.evaluate(() => history.length);
  const search = page.getByRole('searchbox', { name: 'Mã hoặc tên biểu mẫu' });
  await search.fill('XX');
  await page.getByRole('heading', { name: 'Không tìm thấy biểu mẫu' }).waitFor();
  assert.equal(await button(page, 'Xóa bộ lọc').count(), 1);
  assert.equal(await search.evaluate(input => input === document.activeElement), true);
  assert.equal(await page.evaluate(() => history.length), initialHistory);
  await search.fill('RL21');
  await view(page).waitFor();
  await page.keyboard.type('20');
  await view(page).waitFor();
  await page.waitForURL(url => url.searchParams.get('keyword') === 'RL2120');
  assert.equal(new URL(page.url()).searchParams.get('keyword'), 'RL2120');
  assert.equal(await view(page, 'RL2999').count(), 0);
  assert.equal(await page.evaluate(() => history.length), initialHistory);
  await button(page, 'Xóa mã hoặc tên biểu mẫu').click();
  await view(page, 'RL2999').waitFor();
  assert.equal(new URL(page.url()).searchParams.has('keyword'), false);
  assert.equal(await page.evaluate(() => history.length), initialHistory);
  // Empty-state "Xóa bộ lọc" button also clears the filter cleanly with replace: true.
  await search.fill('bo sung');
  await search.press('Enter');
  await view(page).waitFor({state:'detached'});
  await view(page, 'RL2999').waitFor();
  await search.fill('NOPE');
  await page.getByRole('heading', { name: 'Không tìm thấy biểu mẫu' }).waitFor();
  await button(page, 'Xóa bộ lọc').click();
  await view(page, 'RL2999').waitFor();
  assert.equal(new URL(page.url()).searchParams.has('keyword'), false);
  assert.equal(await page.evaluate(() => history.length), initialHistory);
});

test('DRL-102 · phân trang phía máy chủ và giữ trang khi quay lại chi tiết', async t => {
  const listDelay = {};
  const { page, calls } = await session(t, { paged: true, listDelay });
  await page.goto(origin + path);
  await view(page).waitFor();
  assert.equal(await view(page, 'RL3020').count(), 0);
  await button(page, 'Trang sau').click();
  await view(page, 'RL3020').click();
  await formPage(page).getByText(reference.title, { exact: true }).waitFor();
  assert.equal(await page.getByRole('table', { name: 'Các phiên bản biểu mẫu' }).count(), 0);
  assert.equal(new URL(page.url()).searchParams.get('page'), '1');
  const listReads = calls.filter(url => url === api).length;
  await page.reload();
  await formPage(page).getByText(reference.title, { exact: true }).waitFor();
  assert.equal(calls.filter(url => url === api).length, listReads);
  await back(page).click();
  await view(page, 'RL3020').click();
  await page.goBack();
  await formPage(page).waitFor({ state: 'detached' });
  await view(page, 'RL3020').waitFor();
  const size = page.getByRole('combobox', { name: 'Số dòng mỗi trang' });
  assert.equal(await size.count(), 1);
  await size.selectOption('50');
  await view(page).waitFor();
  await view(page, 'RL3020').waitFor();
  await page.reload();
  assert.equal(await size.inputValue(), '50');
  await view(page, 'RL3020').click();
  const pending = Promise.withResolvers();
  listDelay.pending = pending.promise;
  const filter = page.getByRole('searchbox', { name: 'Mã hoặc tên biểu mẫu' });
  try {
    await back(page).click();
    await filter.focus();
  } finally {
    pending.resolve();
  }
  await view(page, 'RL3020').waitFor();
  assert.ok(await filter.evaluate(el => el === document.activeElement));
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
  await formPage(page).getByText(reference.title, { exact: true }).waitFor();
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
    if (viewport.width === 960) {
      await button(page, 'Tạo biểu mẫu').click();
      await capture(page, 'create');
      await button(page, 'Hủy').click();
    }
    await view(page).focus();
    await page.keyboard.press('Enter');
    await formPage(page).getByText(reference.title, { exact: true }).waitFor();
    await button(formPage(page), 'Tạo phiên bản mới').waitFor();
    assert.equal(await view(page).count(), 0);
    const thresholds = formPage(page).locator('dl');
    assert.ok(await thresholds.isVisible());
    assert.deepEqual(await thresholds.locator('dt').allTextContents(), reference.ratingThresholds.map(t => t.label));
    const table = formPage(page).getByRole('table', { name: 'Tiêu chí đánh giá' });
    assert.equal(await table.count(), 1);
    const positions = await formPage(page).locator('h1, dl, table').evaluateAll(els => els.map(el => el.tagName));
    assert.deepEqual(positions, ['H1', 'DL', 'TABLE']);
    const groups = table.locator('tbody');
    assert.equal(await groups.count(), reference.groups.length);
    for (const [index, group] of reference.groups.entries()) {
      const section = groups.nth(index);
      const criteria = group.criteria.filter(row => row.kind === 'SCORING');
      assert.deepEqual(await section.getByRole('rowheader').allTextContents(),
        criteria.map(row => row.outlineLabel + '.'));
      assert.deepEqual(await section.locator('li').allTextContents(),
        group.criteria.filter(row => row.kind === 'GUIDANCE').map(row => row.content));
    }
    const [first, note] = reference.groups[0].criteria;
    assert.equal(await table.getByText(first.criterionCode, { exact: false }).count(), 0);
    const firstRow = groups.first().getByRole('row').nth(1);
    const firstNote = firstRow.getByText(note.content, { exact: true });
    assert.ok(await firstNote.isHidden());
    await button(page, 'Thu gọn tất cả').click();
    await button(page, 'Mở tất cả').click();
    await page.getByRole('checkbox', {name:'Hiện hướng dẫn'}).check();
    assert.ok(await firstNote.isVisible());
    await firstRow.locator('summary').click();
    assert.ok(await firstNote.isHidden());
    assert.ok(await firstRow.getByText(first.content, { exact: true }).isVisible());
    await firstRow.locator('summary').click();
    const toggle = groups.first().getByRole('button', { name: 'Nhóm 1. ' + reference.groups[0].name });
    await toggle.click();
    assert.equal(await toggle.getAttribute('aria-expanded'), 'false');
    assert.equal(await groups.first().getByRole('row').count(), 1);
    assert.ok(await groups.nth(1).getByRole('row').nth(1).isVisible());
    await toggle.click();
    assert.ok(await firstNote.isVisible());
    await back(page).scrollIntoViewIfNeeded();
    const bounds = await back(page).boundingBox();
    assert.ok(bounds.y >= 0 && bounds.y < viewport.height / 2);
    await capture(page, 'criteria');
    if (checkA11y) await assertNoA11yViolations(page, `forms-criteria-${size}`);
    await back(page).click();
    await page.waitForFunction(() => document.activeElement?.getAttribute('aria-label')?.startsWith('Xem RL2120 phiên bản 1 · '));
    await view(page).click();
    await button(formPage(page), 'Tạo phiên bản mới').click();
    const title = field(page, 'title');
    await title.waitFor();
    assert.equal(await title.inputValue(), reference.title);
    assert.equal(await page.getByRole('heading', { name: 'Tạo phiên bản mới', exact: true }).count(), 1);
    assert.equal(await field(page, 'formCode').count(), 0);
    const headings = await page.locator('form h2').allTextContents();
    assert.deepEqual(headings, ['Thông tin chung', 'Ngưỡng xếp loại', 'Nhóm tiêu chí']);
    await capture(page, 'editor');
    assert.equal(await page.locator('form [name$=".criterionCode"], form select').count(), 0);
    await openGroups(page);
    const firstCriterion = page.getByRole('group', { name: 'Tiêu chí 1', exact: true }).first();
    assert.equal(await firstCriterion.locator('textarea').count(), 3);
    assert.equal(await firstCriterion.getByLabel('Hướng dẫn 1', { exact: true }).inputValue(), note.content);
    assert.equal(await firstCriterion.locator('[name$=".maxScore"]').count(), 1);
    const firstGroup = page.locator('form details').first();
    await firstGroup.locator(':scope > summary').evaluate(el => el.scrollIntoView({ block: 'center' }));
    await capture(page, 'group');
    await firstGroup.locator(':scope > summary').click();
    assert.ok(await field(page, 'groups[0].name').isHidden());
    await firstGroup.locator(':scope > summary').click();
    assert.equal(await field(page, 'groups[0].name').inputValue(), reference.groups[0].name);
    await button(page, 'Thêm tiêu chí').first().evaluate(el => el.scrollIntoView({ block: 'center' }));
    for (const name of ['Quay lại', 'Kiểm tra và xem trước']) {
      const target = await button(page, name).evaluate(el => {
        const b = el.getBoundingClientRect();
        const hit = document.elementFromPoint(b.x + b.width / 2, b.y + b.height / 2);
        return { clickable: el.contains(hit), y: b.y, x: b.x, cover: hit?.tagName };
      });
      assert.ok(target.clickable, name + ' ' + JSON.stringify(target));
    }
    const submitBounds = await button(page, 'Kiểm tra và xem trước').boundingBox();
    assert.ok(submitBounds.y >= 0 && submitBounds.y + submitBounds.height <= viewport.height,
      `Keep the submit button visible after scrolling: ${JSON.stringify(submitBounds)}`);
    if (checkA11y) await assertNoA11yViolations(page, `forms-editor-${size}`);
    await button(page, 'Kiểm tra và xem trước').click();
    await capture(page, 'preview');
    await button(page, 'Xác nhận tạo').click();
    await page.getByRole('dialog').getByRole('button', {name:/^Tạo (phiên bản|biểu mẫu)$/}).waitFor();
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
    await back(page).click();
    await view(page, 'RL2999').click();
    await formPage(page).getByText('Phiếu đánh giá bổ sung', { exact: true }).waitFor();
  } finally {
    slow.resolve();
  }
  const response = await first.response();
  if (response) await response.finished();
  await button(formPage(page), 'Tạo phiên bản mới').click();
  assert.equal(await field(page, 'title').inputValue(), 'Phiếu đánh giá bổ sung');
});

const tab = (page, name) => page.getByRole('tab', { name, exact: true });
async function openGroups(page) {
  await tab(page, 'Nhóm tiêu chí').click();
  const group = page.locator('form details').first();
  await group.locator(':scope > summary').click();
  await group.locator('details').first().locator('summary').click();
}

async function submit(page) {
  await tab(page, 'Xem trước').click();
  await button(page, 'Xác nhận tạo').click();
  await page.getByRole('dialog').getByRole('button', {name:/^Tạo (phiên bản|biểu mẫu)$/}).click();
}

async function fillFields(page, values) {
  for (const [name, value] of Object.entries(values)) {
    await tab(page, name.startsWith('groups') ? 'Nhóm tiêu chí' : 'Thông tin chung').click();
    await field(page, name).fill(value);
  }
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

test('DRL-102 · báo lỗi ngay khi rời ô điểm, giữ nguyên chuỗi sai và chỉ gửi sau khi sửa', async t => {
  const { page, posts } = await session(t);
  await page.goto(origin + path);
  await view(page).click();
  await button(formPage(page), 'Tạo phiên bản mới').click();
  const threshold = field(page, 'ratingThresholds[1].minScore');
  await threshold.fill('2.30');
  await threshold.press('Tab');
  assert.equal(await threshold.inputValue(), '2.30');
  assert.equal(await threshold.getAttribute('aria-invalid'), 'true');
  assert.equal(await field(page, 'maxScore').getAttribute('aria-invalid'), null);
  assert.equal(posts.length, 0);
  await threshold.fill('2,3');
  const zero = field(page, 'ratingThresholds[0].minScore');
  await zero.fill('0.00');
  await zero.press('Enter');
  await page.waitForFunction(() => document.activeElement?.getAttribute('name') === 'ratingThresholds[0].minScore'
    && document.activeElement.getAttribute('aria-invalid') === 'true');
  assert.equal(await zero.inputValue(), '0.00');
  assert.equal(await page.getByText('Cần có ngưỡng xếp loại 0.', { exact: true }).count(), 0);
  assert.equal(posts.length, 0);
  await zero.fill('0');
  await threshold.press('Enter');
  await button(page, 'Xác nhận tạo').click();
  await page.getByRole('dialog').getByRole('button', {name:/^Tạo (phiên bản|biểu mẫu)$/}).click();
  await formPage(page).getByText(/Đã tạo RL2120 phiên bản 2/).waitFor();
  assert.equal(posts.length, 1);
  assert.equal(posts[0].body.ratingThresholds[1].minScore, '2.3');
  await formPage(page).getByText('Từ 2,3 điểm', { exact: true }).waitFor();
});

test('DRL-102 · giữ trần cũ khi kế thừa, chỉ định dạng điểm hợp lệ và chặn gửi trực tiếp khi dư chữ số', async t => {
  const { page, posts } = await session(t, { legacyScore: true });
  await page.goto(origin + path);
  await view(page).click();
  await formPage(page).getByText('Tối đa 100,0 điểm', { exact: true }).waitFor();
  await formPage(page).getByText('Từ 0,0 điểm', { exact: true }).waitFor();
  await formPage(page).getByText('7,25 điểm', { exact: true }).waitFor();
  await button(formPage(page), 'Tạo phiên bản mới').click();
  const cap = field(page, 'groups[0].criteria[0].maxScore');
  await tab(page, 'Xem trước').click();
  assert.equal(await cap.inputValue(), '7,25');
  assert.equal(await cap.getAttribute('aria-invalid'), 'true');
  assert.equal(await cap.evaluate(input => input === document.activeElement), true);
  assert.equal(posts.length, 0);
  await cap.fill('2');
  await cap.press('Tab');
  assert.equal(await cap.inputValue(), '2,0');
  assert.equal(await cap.getAttribute('aria-invalid'), null);
  await cap.fill('2.35');
  await cap.press('Tab');
  assert.equal(await cap.inputValue(), '2.35');
  assert.equal(await cap.getAttribute('aria-invalid'), 'true');
  await cap.fill('2,30');
  await cap.press('Enter');
  assert.equal(await cap.inputValue(), '2,30');
  assert.equal(await cap.getAttribute('aria-invalid'), 'true');
  assert.equal(await page.getByRole('dialog').count(), 0);
  assert.equal(posts.length, 0);
  await cap.fill('2.3');
  await cap.press('Tab');
  assert.equal(await cap.inputValue(), '2,3');
  await submit(page);
  await formPage(page).getByText(/Đã tạo RL2120 phiên bản 2/).waitFor();
  assert.equal(posts.length, 1);
  assertPost(posts[0], api + '/' + originalId + '/phien-ban');
  assert.equal(posts[0].body.groups[0].criteria[0].maxScore, '2.3');
});

test('DRL-102 · thêm và bỏ nhóm, dòng, ngưỡng giữ liên kết và cấp lại mã khi trùng', async t => {
  const { page, posts } = await session(t, { conflictingCode: true });
  await page.goto(origin + path);
  await button(page, 'Tạo biểu mẫu').click();
  assert.equal(await page.getByRole('heading', { name: 'Tạo biểu mẫu tiêu chí', exact: true }).count(), 1);
  assert.equal(await field(page, 'formCode').count(), 0);
  assert.equal(await page.getByText('Mã dòng', { exact: true }).count(), 0);
  await capture(page, 'create');
  const title = 'Đánh giá học tập và hoạt động xã hội';
  await fillFields(page, {
    title, maxScore: '10',
    'groups[0].name': 'Học tập', 'groups[0].maxScore': '8',
    'groups[0].criteria[0].maxScore': '8',
    'groups[0].criteria[0].content': 'Tham gia học tập.',
    'ratingThresholds[0].label': 'Cần cải thiện',
  });
  await tab(page, 'Nhóm tiêu chí').click();
  await button(page, 'Hướng dẫn').click();
  await fillFields(page, {
    'groups[0].criteria[1].content': 'Tham gia đầy đủ các buổi thực hành.',
  });
  assert.equal(await field(page, 'groups[0].criteria[1].parentCriterionCode').count(), 0);
  await button(page, 'Thêm tiêu chí').click();
  await field(page, 'groups[0].criteria[2].content').fill('Tiêu chí thêm nhầm');
  await removeLast(page, 'Bỏ tiêu chí');
  await button(page, 'Thêm nhóm').click();
  await fillFields(page, {
    'groups[1].name': 'Hoạt động xã hội', 'groups[1].maxScore': '2',
    'groups[1].criteria[0].maxScore': '2',
    'groups[1].criteria[0].content': 'Tham gia hoạt động cộng đồng.',
  });
  await button(page, 'Thêm nhóm').click();
  await field(page, 'groups[2].name').fill('Nhóm thêm nhầm');
  await removeLast(page, 'Bỏ nhóm');
  await tab(page, 'Thông tin chung').click();
  await button(page, 'Thêm ngưỡng').click();
  await fillFields(page, { 'ratingThresholds[1].label': 'Đạt', 'ratingThresholds[1].minScore': '0.0' });
  await button(page, 'Thêm ngưỡng').click();
  await field(page, 'ratingThresholds[2].label').fill('Ngưỡng thêm nhầm');
  await removeLast(page, 'Bỏ ngưỡng');
  await tab(page, 'Xem trước').click();
  const duplicate = field(page, 'ratingThresholds[1].minScore');
  await page.waitForFunction(() => document.activeElement?.getAttribute('name') === 'ratingThresholds[1].minScore');
  assert.equal(await duplicate.getAttribute('aria-invalid'), 'true');
  assert.equal(posts.length, 0);
  await duplicate.fill('5');
  await submit(page);
  await page.getByText(/đã cấp mã khác/).waitFor();
  assert.equal(posts.length, 1);
  await submit(page);
  await formPage(page).getByText(title, { exact: true }).waitFor();
  assert.equal(posts.length, 2);
  assert.notEqual(posts[0].key, posts[1].key);
  assert.notEqual(posts[0].body.formCode, posts[1].body.formCode);
  assert.deepEqual(posts[1].body, { ...posts[0].body, formCode: posts[1].body.formCode });
  const { groups, ratingThresholds } = posts[1].body;
  assert.deepEqual(groups.map(group => group.criteria.map(c => c.criterionCode)), [['D001', 'D002'], ['D001']]);
  const guidance = groups[0].criteria[1];
  assert.equal(guidance.kind, 'GUIDANCE');
  assert.equal(guidance.parentCriterionCode, 'D001');
  assert.equal(guidance.maxScore, null);
  assert.deepEqual(ratingThresholds, [{ minScore: '0.0', label: 'Cần cải thiện' }, { minScore: '5.0', label: 'Đạt' }]);
});

test('DRL-102 · giữ các ô lỗi còn lại, không cướp focus khi gõ và cảnh báo trước khi bỏ dữ liệu', async t => {
  const { page, posts } = await session(t);
  await page.goto(origin + path);
  await button(page, 'Tạo biểu mẫu').click();
  await tab(page, 'Xem trước').click();
  const title = field(page, 'title');
  await page.waitForFunction(() => document.activeElement?.getAttribute('name') === 'title');
  assert.equal(await title.getAttribute('aria-invalid'), 'true');
  await title.pressSequentially('PBL6');
  assert.equal(await title.evaluate(input => input === document.activeElement), true);
  assert.equal(await title.inputValue(), 'PBL6');
  assert.equal(await field(page, 'maxScore').getAttribute('aria-invalid'), 'true');
  assert.equal(await title.getAttribute('aria-invalid'), null);
  // Cross-field client validation clears immediately when fixing a sibling field.
  await field(page, 'maxScore').fill('10');
  await tab(page, 'Nhóm tiêu chí').click();
  await field(page, 'groups[0].maxScore').fill('10');
  assert.equal(await field(page, 'maxScore').getAttribute('aria-invalid'), null);
  page.once('dialog', dialog => dialog.dismiss());
  await button(page, 'Hủy').click();
  assert.equal(await title.inputValue(), 'PBL6');
  assert.equal(posts.length, 0);
});

test('DRL-102 · khóa gửi khi quyền ghi bị thu hồi trong lúc nhập', async t => {
  const { page, posts } = await session(t, { postDenied: true });
  await page.goto(origin + path);
  await view(page).click();
  await button(formPage(page), 'Tạo phiên bản mới').click();
  await submit(page);
  await page.getByRole('alert').filter({ hasText: /không có quyền/i }).waitFor();
  assert.equal(await field(page, 'title').isDisabled(), true);
  assert.equal(await button(page, 'Xác nhận lại').count(), 0);
  assert.equal(await button(page, 'Xác nhận tạo').count(), 0);
  assert.equal(posts.length, 1);
});

test('DRL-102 · 409 đang xử lý chỉ gửi lại theo yêu cầu với cùng dữ liệu và khóa kể cả khi mất nội dung lỗi', async t => {
  const { page, posts } = await session(t, { inProgress: true });
  await page.goto(origin + path);
  await view(page).click();
  await button(formPage(page), 'Tạo phiên bản mới').click();
  await submit(page);
  for (const attempt of [1, 2]) {
    await button(page, 'Xác nhận lại').waitFor();
    assert.equal(posts.length, attempt);
    assert.equal(await field(page, 'title').isDisabled(), true);
    await button(page, 'Xác nhận lại').click();
  }
  await formPage(page).getByText(/Đã tạo RL2120 phiên bản 2/).waitFor();
  assert.equal(posts.length, 3);
  assertPost(posts[0], api + '/' + originalId + '/phien-ban');
  assert.deepEqual(posts[1], posts[0]);
  assert.deepEqual(posts[2], posts[0]);
});

test('DRL-102 · bản cũ thiếu nhóm hiển thị đúng lỗi và đưa focus đến nơi bổ sung', async t => {
  const { page, posts } = await session(t, { legacy: true });
  await page.goto(origin + path);
  await view(page).click();
  await button(formPage(page), 'Tạo phiên bản mới').click();
  await tab(page, 'Xem trước').click();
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
  const search = page.getByRole('searchbox', { name: 'Mã hoặc tên biểu mẫu' });
  await page.clock.install();
  await page.clock.pauseAt(new Date(Date.now() + 1000));
  await search.fill('RL2');
  await view(page).click();
  await formPage(page).getByText(reference.title, { exact: true }).waitFor();
  // The outstanding debounced filter must never close a newer selection.
  await page.clock.fastForward(1000);
  assert.equal(new URL(page.url()).searchParams.get('formVersionId'), originalId);
  await page.keyboard.press('Escape');
  assert.equal(await view(page).getAttribute('aria-label'), 'Xem RL2120 phiên bản 1 · ' + reference.title);
  assert.equal(await search.inputValue(), '');
});

test('DRL-102 · thêm hướng dẫn đúng tiêu chí và chỉ bỏ các hướng dẫn đi kèm khi đã xác nhận', async t => {
  const { page, posts } = await session(t);
  await page.goto(origin + path);
  await view(page).click();
  await button(formPage(page), 'Tạo phiên bản mới').click();
  await openGroups(page);
  const first = page.getByRole('group', { name: 'Tiêu chí 1', exact: true }).first();
  const second = page.getByRole('group', { name: 'Tiêu chí 2', exact: true }).first();
  const note = 'Hướng dẫn thêm cho tiêu chí thứ hai';
  await button(second, 'Hướng dẫn').click();
  const added = second.locator('textarea').last();
  assert.ok(await added.evaluate(el => el === document.activeElement));
  await added.fill(note);
  page.once('dialog', dialog => dialog.dismiss());
  await button(first, 'Bỏ tiêu chí').click();
  assert.equal(await first.locator('textarea').count(), 3);
  const confirm = page.waitForEvent('dialog').then(async dialog => {
    const message = dialog.message();
    await dialog.accept();
    assert.match(message, /2 hướng dẫn/);
  });
  await Promise.all([confirm, button(first, 'Bỏ tiêu chí').click()]);
  assert.equal(await first.locator('textarea').last().inputValue(), note);
  assert.equal(posts.length, 0);
  await submit(page);
  await formPage(page).getByRole('checkbox', { name: 'Hiện hướng dẫn' }).check();
  await formPage(page).getByText(note, { exact: true }).waitFor();
  const original = reference.groups[0].criteria;
  const rows = posts[0].body.groups[0].criteria;
  assert.deepEqual(rows.slice(0, -1), original.slice(3));
  assert.equal(rows.at(-1).parentCriterionCode, original[3].criterionCode);
  assert.equal(rows.at(-1).maxScore, null);
});

test('DRL-102 · đánh số liên tục khi xóa rồi thêm tiêu chí, giữ nguyên dữ liệu kế thừa', async t => {
  const { page, posts } = await session(t);
  await page.goto(origin + path);
  await view(page).click();
  await button(formPage(page), 'Tạo phiên bản mới').click();
  await openGroups(page);
  const group = page.locator('form details').first();
  const count = reference.groups.flatMap(g => g.criteria).filter(row => row.kind === 'SCORING').length;
  const expected = Array.from({ length: count }, (_, i) => String(i + 1));
  page.once('dialog', dialog => dialog.accept());
  await button(group.getByRole('group').first(), 'Bỏ tiêu chí').click();
  assert.deepEqual(await page.locator('form details fieldset legend').allTextContents(),
    expected.slice(0, -1).map(number => 'Tiêu chí ' + number));
  await button(group, 'Thêm tiêu chí').click();
  const added = group.getByRole('group').last();
  const content = 'Tiêu chí mới sau khi bỏ tiêu chí đầu tiên';
  await added.locator('textarea').fill(content);
  await added.getByLabel('Điểm tối đa', { exact: true }).fill('1');
  assert.deepEqual(await page.locator('form details fieldset legend').allTextContents(),
    expected.map(number => 'Tiêu chí ' + number));
  await submit(page);
  await formPage(page).getByText(content, { exact: true }).waitFor();
  assert.equal(posts.length, 1);
  assert.deepEqual(posts[0].body.groups[0].criteria.slice(0, -1), reference.groups[0].criteria.slice(3));
  assert.deepEqual(posts[0].body.groups.slice(1), reference.groups.slice(1));
  const headers = formPage(page).getByRole('rowheader');
  assert.deepEqual(await headers.allTextContents(), expected.map(number => number + '.'));
  await page.reload();
  await formPage(page).getByText(content, { exact: true }).waitFor();
  assert.deepEqual(await headers.allTextContents(), expected.map(number => number + '.'));
});

test('DRL-102 · bỏ hướng dẫn trống không hỏi, hướng dẫn có nội dung vẫn cần xác nhận', async t => {
  const { page, posts } = await session(t);
  await page.goto(origin + path);
  await view(page).click();
  await button(formPage(page), 'Tạo phiên bản mới').click();
  await openGroups(page);
  const criterion = page.getByRole('group', { name: 'Tiêu chí 1', exact: true }).first();
  let dialogs = 0;
  let accept = false;
  page.on('dialog', async dialog => {
    dialogs++;
    await (accept ? dialog.accept() : dialog.dismiss());
  });
  for (const text of ['', '  \n  ']) {
    await button(criterion, 'Hướng dẫn').click();
    await criterion.locator('textarea').last().fill(text);
    await button(criterion, 'Bỏ hướng dẫn').last().click();
    assert.equal(dialogs, 0);
    assert.equal(await criterion.locator('textarea').count(), 3);
  }
  await button(criterion, 'Hướng dẫn').click();
  const note = criterion.locator('textarea').last();
  await note.fill('Giữ hướng dẫn đã nhập khi hủy xóa');
  await button(criterion, 'Bỏ hướng dẫn').last().click();
  assert.equal(dialogs, 1);
  assert.equal(await note.inputValue(), 'Giữ hướng dẫn đã nhập khi hủy xóa');
  accept = true;
  await button(criterion, 'Bỏ hướng dẫn').last().click();
  assert.equal(dialogs, 2);
  assert.equal(await criterion.locator('textarea').count(), 3);
  assert.equal(posts.length, 0);
});

test('DRL-102 · đọc lại trả 404 sau khi có biên nhận vẫn cho thử GET', async t => {
  const { page, posts, calls } = await session(t, { failRead: 404 });
  await page.goto(origin + path);
  await view(page).click();
  await button(formPage(page), 'Tạo phiên bản mới').click();
  await submit(page);
  await button(formPage(page), 'Thử lại').click();
  await formPage(page).getByText(reference.title, { exact: true }).waitFor();
  assert.equal(posts.length, 1);
  assert.equal(calls.filter(url => url === api + '/' + nextId).length, 2);
});

test('DRL-102 · lỗi đọc danh sách sau khi tạo chỉ thử lại GET danh sách', async t => {
  const { page, posts, calls } = await session(t);
  await page.goto(origin + path);
  await view(page).click();
  await button(formPage(page), 'Tạo phiên bản mới').click();
  await page.route(url => url.pathname === api && url.searchParams.get('formCode') === 'RL2120',
    route => problem(route, 500, 'INTERNAL_ERROR'), { times: 1 });
  await submit(page);
  await formPage(page).getByText(reference.title, { exact: true }).waitFor();
  await formPage(page).getByText(/Đã tạo RL2120 phiên bản 2/).waitFor();
  assert.equal(calls.filter(url => url === api).length, 1);
  await back(page).click();
  await button(page, 'Thử lại').click();
  await view(page, 'RL2120', 2).waitFor();
  assert.equal(posts.length, 1);
  assert.equal(calls.filter(url => url === api + '/' + nextId).length, 1);
});

test('DRL-102 · lỗi ở nhóm khác mở đúng dòng và giữ cây, lỗi đọc lại sau 201 chỉ thử lại GET', async t => {
  const validation = 'groups[3].criteria[1].content';
  const { page, posts, calls } = await session(t, { validation, failRead: true });
  await page.goto(origin + path);
  await view(page).click();
  await button(formPage(page), 'Tạo phiên bản mới').click();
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
  await tab(page, 'Xem trước').click();
  const changes = page.locator('details').filter({ hasText: 'Thay đổi so với phiên bản 1 (2)' });
  await changes.locator('summary').click();
  await changes.getByText(correction, { exact: false }).waitFor();
  await capture(page, 'changes');
  await button(page, 'Tiếp tục chỉnh sửa').click();
  assert.equal(await target.inputValue(), correction);
  assert.equal(posts.length, 1);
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
  await formPage(page).getByText(title, { exact: true }).waitFor();
  await formPage(page).getByText(/Đã tạo RL2120 phiên bản 2/).waitFor();
  assert.equal(posts.length, 2);
  assert.equal(calls.filter(url => url === api + '/' + nextId).length, 2);
  // Derived version shows "Kế thừa từ phiên bản 1" and clicking navigates back to the base version.
  await formPage(page).getByText('Kế thừa từ phiên bản 1').waitFor();
  await button(formPage(page), 'phiên bản 1').click();
  await formPage(page).getByText(reference.title, { exact: true }).waitFor();
  assert.equal(new URL(page.url()).searchParams.get('formVersionId'), originalId);
  await page.goBack();
  await formPage(page).getByText(title, { exact: true }).waitFor();
  await page.goForward();
  await formPage(page).getByText(reference.title, { exact: true }).waitFor();
});

test('DRL-102 · tạo mới mất phản hồi cần xác nhận lại cùng khóa và cùng cây', async t => {
  const hold = Promise.withResolvers();
  const { page, posts } = await session(t, {
    viewport: MOBILE, dropResponse: true, holdPost: hold.promise,
  });
  await page.goto(origin + path);
  await button(page, 'Tạo biểu mẫu').click();
  await capture(page, 'create');
  const title = 'Phiếu đánh giá thực hành';
  const fields = {
    title, maxScore: '9,2',
    'groups[0].name': 'Tham gia học tập', 'groups[0].maxScore': '9,2',
    'groups[0].criteria[0].maxScore': '9,2',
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
  assert.equal(posts[0].body.maxScore, '9.2');
  assert.match(posts[0].body.formCode, /^RL-[0-9A-F]{12}$/);
  assert.equal(posts[0].body.groups[0].criteria[0].content, 'Đi học đúng giờ.');
  await button(page, 'Xác nhận lại').click();
  await formPage(page).getByText(title, { exact: true }).waitFor();
  await page.keyboard.press('Escape');
  await view(page, posts[0].body.formCode).waitFor();
  assert.equal(posts.length, 2);
  assert.deepEqual(posts[1], posts[0]);
});
