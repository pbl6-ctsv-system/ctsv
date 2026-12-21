// REAL DEV smoke. Start both standard launchers and verify the selected DEV data before running.
// The manifest contains approved IDs. Passwords arrive only through the process environment.
import assert from 'node:assert/strict';
import { mkdir, readFile, writeFile } from 'node:fs/promises';
import path from 'node:path';
import { chromium } from 'playwright-core';

const endpoint = '/api/ctsv/drl/ca-nhan/phieu';
const manifestPath = process.env.CTSV_DRL_DEV_MANIFEST;
const rawPasswords = process.env.CTSV_DRL_DEV_PASSWORDS;
delete process.env.CTSV_DRL_DEV_PASSWORDS;
if (!manifestPath || !rawPasswords) throw new Error('Supply the verified DEV manifest and in-memory passwords.');
let passwords;
try { passwords = JSON.parse(rawPasswords); }
catch { throw new Error('The in-memory password map is invalid.'); }
let manifest;
try { manifest = JSON.parse((await readFile(manifestPath, 'utf8')).replace(/^\uFEFF/, '')); }
catch { throw new Error('The verified DEV manifest could not be read.'); }
const origin = new URL(manifest.origin ?? 'https://127.0.0.1:5173').origin;
assert.equal(origin, 'https://127.0.0.1:5173', 'Use the standard DEV frontend origin.');
assert.equal(manifest.backendOrigin, 'https://127.0.0.1:8443', 'Use the standard DEV backend origin.');
assert.equal(manifest.verifiedDatabase?.instance, 'DEV2022');
assert.equal(manifest.verifiedDatabase?.database, 'ctsv_dev');
assert.equal(manifest.verifiedDatabase?.roundStatus, 'OPEN');
assert.match(manifest.roundId ?? '', /^[1-9][0-9]*$/);
assert.equal(manifest.roundCode, 'DRL-2510-01');
assert.ok(Array.isArray(manifest.students) && manifest.students.length >= 1 && manifest.students.length <= 2,
  'Select one or two verified student ballots.');
const personas = [...manifest.students, manifest.denied];
for (const persona of personas) {
  assert.ok(persona && typeof persona.key === 'string' && typeof persona.username === 'string');
  assert.ok(typeof passwords[persona.key] === 'string' && passwords[persona.key].length > 0,
    'Every selected persona needs an in-memory password.');
}
for (const student of manifest.students) {
  assert.match(student.ballotId ?? '', /^[1-9][0-9]*$/);
  assert.match(student.studentId ?? '', /^[1-9][0-9]*$/);
}
assert.equal(new Set(manifest.students.map(student => student.ballotId)).size, manifest.students.length);
assert.equal(new Set(personas.map(persona => persona.key)).size, personas.length);
const output = path.resolve(manifest.outputDir ?? '../target/drl-108-dev-real');
await mkdir(output, { recursive: true });
const reportPath = path.join(output, 'browser-result.json');
const report = {
  status: 'RUNNING', startedAt: new Date().toISOString(), origin,
  backendOrigin: manifest.backendOrigin, database: 'DEV2022/ctsv_dev', profile: 'dev',
  roundId: manifest.roundId, roundCode: manifest.roundCode,
  integration: 'REAL Chrome, Auth, Foundation, DRL, SQL Server and verified live SYNC source',
  stubs: false, tlsBypass: false, screenshotsHavePrivacyMasks: true,
  cases: [], observations: [],
};
const sessions = [];
const redactions = [...Object.values(passwords), ...personas.map(persona => persona.username)];
let browser;
function safe(message) {
  let text = String(message).replace(/eyJ[A-Za-z0-9_.-]+/g, '<REDACTED_JWT>')
    .replace(/ctsv_refresh=[A-Za-z0-9_-]+/g, 'ctsv_refresh=<REDACTED>');
  for (const value of redactions) if (typeof value === 'string' && value) text = text.replaceAll(value, '<REDACTED>');
  return text;
}
async function saveReport() {
  report.finishedAt = new Date().toISOString();
  report.counts = {
    run: report.cases.length,
    pass: report.cases.filter(item => item.status === 'PASS').length,
    fail: report.cases.filter(item => item.status === 'FAIL').length,
    error: 0, skip: 0,
  };
  await writeFile(reportPath, JSON.stringify(report, null, 2));
}
async function check(id, run) {
  try {
    await run();
    report.cases.push({ id, status: 'PASS' });
    console.log(`PASS ${id}`);
  } catch (error) {
    report.cases.push({ id, status: 'FAIL', error: safe(error.message) });
    throw error;
  } finally { await saveReport(); }
}
const button = (scope, name) => scope.getByRole('button', { name, exact: true });
function ballotUrl(student) {
  return `${origin}/ca-nhan/drl?roundLifecycle=ACTIVE&ballotId=${student.ballotId}`;
}
async function api(session, resource, method = 'GET', body, contentType = 'application/json') {
  assert.ok(resource.startsWith('/api/'));
  return session.page.evaluate(async ({ resource, method, body, contentType, token }) => {
    const response = await fetch(resource, {
      method, credentials: 'include', cache: 'no-store', redirect: 'error', signal: AbortSignal.timeout(20000),
      headers: { Authorization: 'Bearer ' + token, ...(body === undefined ? {} : { 'Content-Type': contentType }) },
      ...(body === undefined ? {} : { body: typeof body === 'string' ? body : JSON.stringify(body) }),
    });
    let data = null;
    const text = await response.text();
    if (text) data = JSON.parse(text);
    return { status: response.status, data, cacheControl: response.headers.get('cache-control'),
      vary: response.headers.get('vary'), authzRevision: response.headers.get('x-authz-revision') };
  }, { resource, method, body, contentType, token: session.token });
}
async function detail(session, student) {
  const response = await api(session, `${endpoint}/${student.ballotId}`);
  assert.equal(response.status, 200);
  assert.equal(response.data.ballotId, student.ballotId);
  assert.equal(response.data.roundId, manifest.roundId);
  assert.equal(response.data.roundCode, manifest.roundCode);
  assert.equal(response.data.roundStatus, 'OPEN', 'The school-wide round must remain OPEN.');
  assert.match(response.cacheControl ?? '', /no-store/);
  assert.match(response.vary ?? '', /Authorization/);
  if (response.data.studentName) redactions.push(response.data.studentName);
  if (response.data.studentCode) redactions.push(response.data.studentCode);
  return response.data;
}
async function login(persona) {
  const context = await browser.newContext({ ignoreHTTPSErrors: false, viewport: { width: 1920, height: 1080 } });
  const page = await context.newPage();
  page.setDefaultTimeout(15000);
  const session = { page, context, persona, token: null, writes: [], errors: [] };
  sessions.push(session);
  page.on('pageerror', error => session.errors.push(safe(error.message)));
  page.on('request', request => {
    const url = new URL(request.url());
    if (url.origin !== origin || !url.pathname.startsWith(endpoint + '/') || !['PUT', 'POST'].includes(request.method())) return;
    const headers = request.headers();
    session.writes.push({ method: request.method(), path: url.pathname,
      body: headers['content-type']?.startsWith('application/json') ? request.postDataJSON() : null,
      hasIfMatch: 'if-match' in headers, hasIdempotencyKey: 'idempotency-key' in headers });
  });
  await page.goto(origin);
  await page.getByLabel('Tên đăng nhập', { exact: true }).fill(persona.username);
  await page.getByLabel('Mật khẩu', { exact: true }).fill(passwords[persona.key]);
  const responsePromise = page.waitForResponse(response => new URL(response.url()).pathname === '/api/xac-thuc/dang-nhap');
  await button(page, 'Đăng nhập').click();
  const response = await responsePromise;
  assert.equal(response.status(), 200, 'The verified DEV account must log in.');
  const issue = await response.json();
  assert.ok(typeof issue.accessToken === 'string');
  session.token = issue.accessToken;
  redactions.push(issue.accessToken);
  await button(page, 'Đăng xuất').waitFor();
  return session;
}
async function openBallot(session, student) {
  await session.page.goto(ballotUrl(student));
  await session.page.getByRole('table', { name: 'Bảng tự đánh giá', exact: true }).waitFor();
}
async function screenshot(page, filename, { failure = false } = {}) {
  const masks = [page.locator('[aria-label="Tài khoản và đăng xuất"]'),
    page.locator('main section > p[class*="context"]').first(),
    page.getByLabel('Tên đăng nhập', { exact: true }), page.getByLabel('Mật khẩu', { exact: true })];
  if (failure && await page.getByRole('table', { name: 'Bảng tự đánh giá', exact: true }).count() === 0) {
    // Home and login failure states can contain a real name before the ballot context is available.
    masks.push(page.locator('main'));
  }
  await page.screenshot({ path: path.join(output, filename), fullPage: false,
    mask: masks });
}
async function saveDraft(session, student) {
  const responsePromise = session.page.waitForResponse(response =>
    new URL(response.url()).pathname === `${endpoint}/${student.ballotId}/nhap` && response.request().method() === 'PUT');
  await button(session.page, 'Lưu nháp').click();
  assert.equal((await responsePromise).status(), 204);
  await session.page.getByText('Đã lưu nháp.', { exact: true }).waitFor();
  await session.page.getByText('Điểm đang hiển thị là bản nháp đã lưu.', { exact: true }).waitFor();
}
async function confirm(session, student) {
  await button(session.page, 'Xác nhận').click();
  const dialog = session.page.getByRole('dialog', { name: 'Xác nhận tự đánh giá?', exact: true });
  await dialog.waitFor();
  assert.equal(await dialog.getByRole('checkbox').count(), 0);
  const responsePromise = session.page.waitForResponse(response =>
    new URL(response.url()).pathname === `${endpoint}/${student.ballotId}/xac-nhan` && response.request().method() === 'POST');
  await button(dialog, 'Xác nhận').click();
  assert.equal((await responsePromise).status(), 204);
  await session.page.getByText('Đã xác nhận tự đánh giá.', { exact: true }).waitFor();
}

try {
  browser = await chromium.launch({ channel: 'chrome', headless: true });
  report.browser = browser.version();
  const students = [];
  let denied;
  await check('DEV108-01-verified-owners-and-untouched-ballots', async () => {
    // Finish every initial read before the first write, so a partial earlier run cannot be overwritten.
    for (const student of manifest.students) {
      const session = await login(student);
      const bootstrap = await api(session, '/api/ctsv/nen-tang/toi/quyen-han');
      assert.equal(bootstrap.status, 200);
      assert.equal(bootstrap.data.identity.studentId, student.studentId);
      assert.ok(bootstrap.data.contextualAreas?.DRL?.CA_NHAN?.navPermissions?.includes('drl.self.read'));
      // Foundation omits this field when empty through JsonInclude.NON_EMPTY.
      assert.ok(bootstrap.data.degradedModules === undefined || Array.isArray(bootstrap.data.degradedModules));
      assert.ok(!bootstrap.data.degradedModules?.includes('DRL'));
      const before = await detail(session, student);
      assert.equal(before.draftState, 'NOT_SAVED', 'A selected ballot already has saved work. Reconcile it before rerunning.');
      assert.equal(before.selfConfirmed, false);
      assert.equal(before.classLockedAt, null);
      assert.equal(before.draftTotal, null);
      assert.equal(before.selfTotal, null);
      assert.ok(before.allowedActions.includes('update') && before.allowedActions.includes('submit'));
      assert.ok(before.scores.length > 0 && before.scores.every(score => score.selfScore === null));
      assert.equal(before.form.formCode, 'RL2120');
      students.push({ session, student, before });
      report.observations.push({ persona: student.key, ballotId: student.ballotId, roundId: before.roundId,
        formVersionId: before.form.formVersionId, scoringCells: before.scores.length, initialState: before.draftState });
    }
    denied = await login(manifest.denied);
  });
  const primary = students[0];
  const { session, student, before } = primary;
  const page = session.page;
  const chosen = before.form.groups.flatMap(group => group.criteria.map(row => ({ ...row, groupCap: group.maxScore })))
    .find(row => row.kind === 'SCORING' && Number(row.maxScore) >= 2.4 && Number(row.groupCap) >= 2.4);
  assert.ok(chosen, 'The pinned form needs a verified criterion whose cap permits 2.35 → 2.4.');
  const allNull = before.scores.map(score => ({ criterionId: score.criterionId, selfScore: null }));

  await check('DEV108-02-own-list-and-personal-menu', async () => {
    const navigation = page.getByRole('navigation', { name: 'Chức năng CTSV', exact: true });
    const personal = navigation.getByRole('button', { name: 'Cá nhân', exact: true });
    await personal.waitFor();
    if (await personal.getAttribute('aria-expanded') !== 'true') await personal.click();
    await navigation.locator('a[href^="/ca-nhan/drl"]').click();
    await page.getByRole('heading', { name: 'Danh sách phiếu cá nhân', exact: true }).waitFor();
    const ownList = await api(session, `${endpoint}?roundLifecycle=ACTIVE&page=0&size=100`);
    assert.equal(ownList.status, 200);
    assert.ok(ownList.data.items.some(item => item.ballotId === student.ballotId));
    assert.ok(ownList.data.items.every(item => item.roundStatus === 'OPEN' && !Object.hasOwn(item, 'draftTotal')));
    const self = ownList.data.items.find(item => item.ballotId === student.ballotId);
    assert.equal(self.selfTotal, null);
    await page.getByRole('link', { name: 'Mở phiếu', exact: true }).first().waitFor();
  });
  await check('DEV108-03-cross-owner-and-management-denial', async () => {
    if (students.length > 1) {
      const other = students[1].student;
      const read = await api(session, `${endpoint}/${other.ballotId}`);
      assert.equal(read.status, 404);
      assert.equal(read.data.errorCode, 'RESOURCE_NOT_FOUND');
      const malformed = await api(session, `${endpoint}/${other.ballotId}/nhap`, 'PUT', 'invalid-json', 'text/plain');
      assert.equal(malformed.status, 404);
      assert.equal(malformed.data.errorCode, 'RESOURCE_NOT_FOUND');
    } else {
      assert.match(manifest.crossOwnerBallotId ?? '', /^[1-9][0-9]*$/,
        'Supply another verified owner ballot when only one student is selected.');
      const read = await api(session, `${endpoint}/${manifest.crossOwnerBallotId}`);
      assert.equal(read.status, 404);
      assert.equal(read.data.errorCode, 'RESOURCE_NOT_FOUND');
    }
    const management = await api(session, `/api/ctsv/drl/quan-ly/dot/${manifest.roundId}`);
    assert.equal(management.status, 403);
    await page.goto(`${origin}/quan-ly/drl/dot`);
    await page.getByRole('heading', { name: 'Không có quyền truy cập', exact: true }).waitFor();
    assert.equal(await button(page, 'Tạo đợt').count(), 0);
  });
  await check('DEV108-04-missing-permission-and-direct-url', async () => {
    const list = await api(denied, endpoint);
    assert.equal(list.status, 403);
    const own = await api(denied, `${endpoint}/${student.ballotId}`);
    assert.equal(own.status, 404);
    assert.equal(own.data.errorCode, 'RESOURCE_NOT_FOUND');
    assert.equal(await denied.page.locator('a[href^="/ca-nhan/drl"]').count(), 0);
    await denied.page.goto(`${origin}/ca-nhan/drl?roundLifecycle=ACTIVE&ballotId=${student.ballotId}`);
    await denied.page.getByRole('heading', { name: 'Không có quyền truy cập', exact: true }).waitFor();
    assert.equal(await denied.page.getByRole('table', { name: 'Bảng tự đánh giá' }).count(), 0);
  });
  await page.goto(`${origin}/ca-nhan/drl?roundLifecycle=ACTIVE`);
  await page.getByRole('heading', { name: 'Danh sách phiếu cá nhân', exact: true }).waitFor();
  await page.locator(`main a[href*="ballotId=${student.ballotId}"]`).click();
  await page.getByRole('table', { name: 'Bảng tự đánh giá', exact: true }).waitFor();
  await check('DEV108-05-real-pinned-form-three-viewports', async () => {
    assert.equal(await page.getByRole('columnheader').count(), 4);
    assert.equal(await page.getByRole('textbox').count(), before.scores.length);
    for (const viewport of [{ width: 1920, height: 1080 }, { width: 960, height: 540 }, { width: 390, height: 844 }]) {
      await page.setViewportSize(viewport);
      assert.equal(await page.evaluate(() => document.documentElement.scrollWidth - window.innerWidth), 0);
      await screenshot(page, `personal-${viewport.width}.png`);
      const region = page.getByRole('region', { name: 'Bảng tiêu chí, có thể cuộn ngang', exact: true });
      await region.evaluate(node => { node.scrollLeft = node.scrollWidth; });
      await page.locator(`#score-${chosen.criterionId}`).scrollIntoViewIfNeeded();
    }
    await page.setViewportSize({ width: 1920, height: 1080 });
  });
  await check('DEV108-06-invalid-unblurred-input-keeps-form-without-writing', async () => {
    const input = page.locator(`#score-${chosen.criterionId}`);
    const count = session.writes.length;
    await input.fill('2,300');
    await button(page, 'Lưu nháp').click();
    await page.getByText('Có điểm chưa hợp lệ. Hãy kiểm tra các vị trí được đánh dấu.', { exact: true }).waitFor();
    assert.equal(await input.inputValue(), '2,300');
    assert.equal(await input.getAttribute('aria-invalid'), 'true');
    assert.equal(await input.evaluate(node => document.activeElement === node), true);
    assert.equal(session.writes.length, count);
    assert.equal((await detail(session, student)).draftState, 'NOT_SAVED');
    await input.fill('');
  });
  await check('DEV108-07-save-blank-draft-and-reopen', async () => {
    await saveDraft(session, student);
    const saved = await detail(session, student);
    assert.equal(saved.draftState, 'SAVED');
    assert.equal(saved.draftTotal, '0.0');
    assert.equal(saved.selfTotal, null);
    assert.ok(saved.scores.every(score => score.selfScore === null));
    await page.reload();
    await page.getByText('Điểm đang hiển thị là bản nháp đã lưu.', { exact: true }).waitFor();
    assert.equal(await page.locator(`#score-${chosen.criterionId}`).inputValue(), '');
  });
  await check('DEV108-08-raw-decimal-save-and-latest-readback', async () => {
    const input = page.locator(`#score-${chosen.criterionId}`);
    await input.fill('2,35');
    await input.press('Tab');
    assert.equal(await input.inputValue(), '2,4');
    await saveDraft(session, student);
    const sent = session.writes.at(-1);
    assert.equal(sent.body.scores.find(score => score.criterionId === chosen.criterionId).selfScore, '2.35');
    assert.equal(sent.hasIfMatch, false);
    assert.equal(sent.hasIdempotencyKey, false);
    const saved = await detail(session, student);
    assert.equal(saved.scores.find(score => score.criterionId === chosen.criterionId).selfScore, '2.4');
    assert.equal(saved.draftTotal, '2.4');
    assert.equal(saved.selfTotal, null);
    await page.reload();
    await page.getByRole('table', { name: 'Bảng tự đánh giá' }).waitFor();
    assert.equal(await page.locator(`#score-${chosen.criterionId}`).inputValue(), '2,4');
  });
  let stale;
  await check('DEV108-09-confirm-and-block-stale-tab', async () => {
    stale = await session.context.newPage();
    stale.setDefaultTimeout(15000);
    await stale.goto(ballotUrl(student));
    await stale.getByRole('table', { name: 'Bảng tự đánh giá' }).waitFor();
    await stale.locator(`#score-${chosen.criterionId}`).fill('1');
    await confirm(session, student);
    const result = await detail(session, student);
    assert.equal(result.selfConfirmed, true);
    assert.ok(result.selfConfirmedAt);
    assert.equal(result.selfTotal, '2.4');
    assert.equal(result.draftState, 'CONFIRMED');
    assert.ok(result.scores.every(score => score.selfScore !== null));
    assert.deepEqual(result.allowedActions, []);
    const save = button(stale, 'Lưu nháp');
    await stale.waitForFunction(() => {
      const control = [...document.querySelectorAll('button')].find(node => node.textContent.trim() === 'Lưu nháp');
      return !control || !control.disabled;
    });
    let mechanism = 'automatic-read';
    if (await save.count() > 0 && await save.isEnabled()) {
      // Focusing the old tab may refresh it and remove this button before a normal click completes.
      const attempted = stale.waitForResponse(response =>
        new URL(response.url()).pathname === `${endpoint}/${student.ballotId}/nhap`
        && response.request().method() === 'PUT', { timeout: 5000 })
        .then(response => ({ response }), error => ({ error }));
      let clickError;
      try { await save.click({ timeout: 3000 }); }
      catch (error) { clickError = error; }
      const observed = await attempted;
      if (observed.response) {
        assert.equal(observed.response.status(), 409);
        await stale.getByText('Phiếu đã được xác nhận. Hãy đọc lại trạng thái mới nhất.', { exact: true }).waitFor();
        mechanism = 'stale-ui-write-rejected';
      } else {
        if (clickError && clickError.name !== 'TimeoutError') throw clickError;
        assert.equal(await save.count(), 0, 'An old tab must reject the write or adopt the confirmed state.');
      }
    }
    if (mechanism === 'automatic-read') {
      assert.equal(await save.count(), 0);
      assert.equal(await stale.locator(`#score-${chosen.criterionId}`).getAttribute('readonly'), '');
      const oldPayload = { scores: allNull.map(score => ({ ...score,
        selfScore: score.criterionId === chosen.criterionId ? '1.0' : null })) };
      const rejected = await api({ ...session, page: stale }, `${endpoint}/${student.ballotId}/nhap`, 'PUT', oldPayload);
      assert.equal(rejected.status, 409);
      assert.equal(rejected.data.errorCode, 'DRL_INDIVIDUAL_SCORE_CONFIRMED');
    }
    report.observations.push({ case: 'DEV108-09', staleTabMechanism: mechanism });
    assert.equal((await detail(session, student)).selfTotal, '2.4');
    await stale.close();
    stale = null;
    await page.reload();
    await page.getByRole('table', { name: 'Bảng tự đánh giá' }).waitFor();
    assert.equal(await button(page, 'Lưu nháp').count(), 0);
    assert.equal(await button(page, 'Xác nhận').count(), 0);
    await screenshot(page, 'confirmed-1920.png');
  });
  await check('DEV108-10-confirmation-replay-is-rejected', async () => {
    const response = await api(session, `${endpoint}/${student.ballotId}/xac-nhan`, 'POST', { scores: allNull });
    assert.equal(response.status, 409);
    assert.equal(response.data.errorCode, 'DRL_INDIVIDUAL_SCORE_CONFIRMED');
    assert.equal((await detail(session, student)).selfTotal, '2.4');
    await page.getByRole('link', { name: 'Về danh sách', exact: true }).click();
    await page.getByRole('heading', { name: 'Danh sách phiếu cá nhân', exact: true }).waitFor();
    const ownLink = page.locator(`a[href*="ballotId=${student.ballotId}"]`);
    const ownRow = page.getByRole('row').filter({ has: ownLink }).or(
      page.getByRole('region', { name: 'Đợt đánh giá hiện hành', exact: true }).filter({ has: ownLink }));
    await ownRow.getByText('Đã xác nhận', { exact: true }).waitFor();
    const selfTotal = ownRow.locator('td').nth(3).or(ownRow.locator('dl > div')
      .filter({ has: page.getByText('Điểm cá nhân', { exact: true }) }).locator('dd'));
    const classTotal = ownRow.locator('td').nth(4).or(ownRow.locator('dl > div')
      .filter({ has: page.getByText('Điểm lớp', { exact: true }) }).locator('dd'));
    assert.equal(await selfTotal.innerText(), '2,4');
    assert.equal(await classTotal.innerText(), '—');
  });
  if (students.length > 1) await check('DEV108-11-direct-confirmation-without-a-draft', async () => {
    const second = students[1];
    await openBallot(second.session, second.student);
    assert.equal((await detail(second.session, second.student)).draftState, 'NOT_SAVED');
    await confirm(second.session, second.student);
    const result = await detail(second.session, second.student);
    assert.equal(result.selfConfirmed, true);
    assert.equal(result.selfTotal, '0.0');
    assert.ok(result.selfConfirmedAt);
    assert.ok(result.scores.every(score => score.selfScore === '0.0'));
    assert.deepEqual(result.allowedActions, []);
  });
  await check('DEV108-12-final-round-open-and-no-browser-errors', async () => {
    for (const entry of students) {
      const result = await detail(entry.session, entry.student);
      assert.equal(result.roundStatus, 'OPEN');
      assert.equal(result.classLockedAt, null);
      assert.deepEqual(entry.session.errors, []);
    }
    assert.deepEqual(denied.errors, []);
  });
  report.status = 'PASS';
} catch (error) {
  report.status = 'FAIL';
  report.error = safe(error.message);
  process.exitCode = 1;
  console.error('DEV DRL-108 smoke failed. Inspect the sanitized result and retained DEV data before another write.');
  for (let index = 0; index < sessions.length; index++) {
    await screenshot(sessions[index].page, `failure-persona-${index + 1}.png`, { failure: true }).catch(screenshotError => {
      report.observations.push({ screenshotError: safe(screenshotError.message) });
    });
  }
} finally {
  await saveReport();
  for (const session of sessions) {
    session.token = null;
    await session.context.close();
  }
  await browser?.close();
  passwords = null;
}
