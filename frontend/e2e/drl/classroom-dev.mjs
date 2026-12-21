// REAL DEV smoke for the approved five-student M2 round. No routes, stubs or TLS bypass.
// Run through tools/dev/drl/Drl.Class.Smoke.ps1 after deploying through the standard launcher.
import assert from 'node:assert/strict';
import { createHash, randomUUID } from 'node:crypto';
import { access, mkdir, readFile, writeFile } from 'node:fs/promises';
import path from 'node:path';
import { chromium } from 'playwright-core';

const classApi = '/api/ctsv/drl/lop/lop-dot';
const personalApi = '/api/ctsv/drl/ca-nhan/phieu';
const roundApi = '/api/ctsv/drl/quan-ly/dot';
const manifestPath = process.env.CTSV_DRL_CLASS_DEV_MANIFEST;
const rawPasswords = process.env.CTSV_DRL_CLASS_DEV_PASSWORDS;
delete process.env.CTSV_DRL_CLASS_DEV_PASSWORDS;
if (!manifestPath || !rawPasswords) throw new Error('Supply the approved private DEV manifest and in-memory passwords.');
let passwords;
let manifest;
try {
  passwords = JSON.parse(rawPasswords);
  manifest = JSON.parse((await readFile(manifestPath, 'utf8')).replace(/^\uFEFF/, ''));
} catch { throw new Error('The private DEV manifest or in-memory password map is invalid.'); }
const origin = new URL(manifest.origin).origin;
assert.equal(origin, 'https://127.0.0.1:5173');
assert.equal(manifest.backendOrigin, 'https://127.0.0.1:8443');
assert.deepEqual(manifest.verifiedDatabase, { instance: 'DEV2022', database: 'ctsv_dev' });
assert.match(manifest.roundId ?? '', /^[1-9][0-9]*$/);
assert.ok(!['3', '10002'].includes(manifest.roundId), 'Only the separately approved M2 round may be written.');
assert.equal(manifest.roundCode, 'DRL-2520-M2');
assert.deepEqual(manifest.students.map(item => item.studentId).sort(), ['2', '72']);
assert.deepEqual(manifest.ballots.map(item => item.studentId).sort(), ['2', '2322', '3', '72', '73']);
assert.deepEqual(manifest.classes.map(item => item.evaluationClassId).sort(), ['12', '21', '82']);
const personas = [...manifest.students, manifest.advisor, manifest.manager, manifest.denied];
for (const persona of personas) {
  assert.ok(persona && typeof persona.key === 'string' && typeof persona.username === 'string');
  assert.ok(typeof passwords[persona.key] === 'string' && passwords[persona.key].length > 0,
    'All five approved personas require in-memory passwords.');
}
assert.equal(new Set(personas.map(item => item.key)).size, 5);
const output = path.resolve(manifest.outputDir);
assert.equal(output, path.resolve('../target/drl-109-dev-real'));
await mkdir(output, { recursive: true });
const reportPath = path.join(output, 'browser-result.json');
const markerPath = path.join(path.dirname(manifestPath), 'drl-class-smoke-browser-started.json');
const report = {
  status: 'RUNNING', startedAt: new Date().toISOString(), origin,
  backendOrigin: manifest.backendOrigin, database: 'DEV2022/ctsv_dev', profile: 'dev',
  roundId: manifest.roundId, roundCode: manifest.roundCode,
  integration: 'REAL Chrome, Auth, Foundation, DRL, SQL Server and verified live SYNC source',
  stubs: false, tlsBypass: false, screenshotsHavePrivacyMasks: true,
  cases: [], observations: [],
};
const sessions = [];
const students = [];
const redactions = [...Object.values(passwords), ...personas.map(persona => persona.username)];
let browser;
let advisor;
let manager;
let denied;
let schoolBefore;
let smallRoundBefore;
let marker;
let resumeMarkerHash;
let reportWritable = false;
const button = (page, name) => page.getByRole('button', { name, exact: true });
const classPath = (student, suffix = '') => `${classApi}/${student.classRoundId}${suffix}`;
const classBallotPath = student => classPath(student, `/phieu/${student.ballotId}`);
const personalPath = student => `${personalApi}/${student.ballotId}`;
const classUrl = (student, detail = false) => `${origin}/lop/drl?roundLifecycle=ACTIVE&classRoundId=${student.classRoundId}${detail ? `&ballotId=${student.ballotId}` : ''}`;
const ownUrl = student => `${origin}/ca-nhan/drl?roundLifecycle=ACTIVE&ballotId=${student.ballotId}`;

function safe(message) {
  let value = String(message).replace(/eyJ[A-Za-z0-9_.-]+/g, '<REDACTED_JWT>')
    .replace(/ctsv_refresh=[A-Za-z0-9_-]+/g, 'ctsv_refresh=<REDACTED>');
  for (const item of redactions) if (typeof item === 'string' && item) value = value.replaceAll(item, '<REDACTED>');
  return value;
}
function rememberNames(value) {
  if (!value || typeof value !== 'object') return;
  for (const [key, item] of Object.entries(value)) {
    if (typeof item === 'string' && /^(studentName|studentCode|classLeaderName|advisorName)$/.test(key)) redactions.push(item);
    else if (item && typeof item === 'object') rememberNames(item);
  }
}
function hash(value) { return createHash('sha256').update(JSON.stringify(value)).digest('hex'); }
async function saveReport() {
  if (!reportWritable) return;
  report.finishedAt = new Date().toISOString();
  report.counts = { run: report.cases.length, pass: report.cases.filter(item => item.status === 'PASS').length,
    fail: report.cases.filter(item => item.status === 'FAIL').length, error: 0, skip: 0 };
  await writeFile(reportPath, JSON.stringify(report, null, 2));
}
async function check(id, run) {
  try { await run(); report.cases.push({ id, status: 'PASS' }); console.log(`PASS ${id}`); }
  catch (error) { report.cases.push({ id, status: 'FAIL', error: safe(error.message) }); throw error; }
  finally { await saveReport(); }
}
async function phase(value) {
  marker.phase = value;
  marker.updatedAt = new Date().toISOString();
  await writeFile(markerPath, JSON.stringify(marker, null, 2));
}
async function preparePreflightResume() {
  const proof = manifest.resumeProof;
  assert.equal(proof?.roundId, manifest.roundId);
  assert.equal(proof.ballotCount, 5);
  assert.equal(proof.scoreDetailCount, 0);
  assert.equal(proof.changedBallotCount, 0);
  assert.equal(proof.classCount, 3);
  assert.equal(proof.changedClassCount, 0);
  assert.equal(proof.scoringAuditCount, 0);
  assert.equal(proof.scheduleUnchanged, true);
  assert.equal(proof.rosterIdsUnchanged, true);
  assert.equal(proof.assignmentsUnchanged, true);
  assert.equal(proof.markerPhase, 'PREFLIGHT_OK');
  assert.ok(Date.now() - Date.parse(proof.capturedAt) >= 0 && Date.now() - Date.parse(proof.capturedAt) < 60000,
    'Read the actual DEV pristine state immediately before this targeted resume.');
  marker = JSON.parse(await readFile(markerPath, 'utf8'));
  assert.equal(marker.version, 1);
  assert.equal(marker.roundId, manifest.roundId);
  assert.equal(marker.phase, 'PREFLIGHT_OK');
  resumeMarkerHash = hash(marker);
  const previousText = await readFile(reportPath, 'utf8');
  const previous = JSON.parse(previousText);
  assert.equal(previous.status, 'FAIL');
  assert.equal(previous.roundId, manifest.roundId);
  assert.deepEqual(previous.counts, { run: 4, pass: 3, fail: 1, error: 0, skip: 0 });
  assert.deepEqual(previous.cases.map(item => [item.id, item.status]), [
    ['DEV109-01-live-personas-and-assignment-scope', 'PASS'],
    ['DEV109-02-pristine-five-student-round-and-replay-guard', 'PASS'],
    ['DEV109-03-class-navigation-and-pre-class-roster-only', 'PASS'],
    ['DEV109-04-cross-class-and-missing-permission-denials', 'FAIL'],
  ]);
  assert.deepEqual(previous.observations, []);
  const archiveName = `browser-result-preflight-failure-${randomUUID()}.json`;
  await writeFile(path.join(output, archiveName), previousText, { flag: 'wx' });
  // One targeted preflight attempt. A second failure requires a new diagnosis, never marker removal.
  await writeFile(path.join(path.dirname(manifestPath), 'drl-class-smoke-browser-resume-preflight.json'), JSON.stringify({
    version: 1, roundId: manifest.roundId, startedAt: report.startedAt, originalMarkerHash: resumeMarkerHash,
    previousReportHash: hash(previous), previousReportArchive: archiveName, pristineProof: proof,
  }, null, 2), { flag: 'wx' });
  report.targetedResume = { fromPhase: 'PREFLIGHT_OK', readOnlyCasesRepeated: ['DEV109-01', 'DEV109-02', 'DEV109-03'],
    previousReportArchive: archiveName, previousReportHash: hash(previous), originalMarkerHash: resumeMarkerHash };
}
async function api(session, resource, method = 'GET', body, extraHeaders = {}) {
  assert.ok(resource.startsWith('/api/'));
  if (!['GET', 'HEAD'].includes(method)) {
    const allowed = [
      `${roundApi}/${manifest.roundId}/lich`,
      ...manifest.students.map(item => personalPath(item) + '/nhap'),
      ...manifest.students.map(item => personalPath(item) + '/xac-nhan'),
      ...manifest.students.map(item => classBallotPath(item) + '/diem'),
      ...manifest.students.map(item => classPath(item, '/chot-diem')),
    ];
    // Cross-class probes still target a class and ballot inside this approved fixture.
    const crossClass = manifest.students.some(item => resource === classPath(item, `/phieu/${manifest.students.find(other => other !== item).ballotId}/diem`));
    assert.ok(allowed.includes(resource) || crossClass, 'A diagnostic write escaped the approved M2 fixture.');
  }
  const result = await session.page.evaluate(async ({ resource, method, body, extraHeaders, token }) => {
    const response = await fetch(resource, {
      method, credentials: 'include', cache: 'no-store', redirect: 'error', signal: AbortSignal.timeout(25000),
      headers: { Authorization: 'Bearer ' + token, Accept: 'application/json',
        ...(!['GET', 'HEAD'].includes(method) ? { 'X-CSRF-Protection': '1' } : {}),
        ...(body === undefined ? {} : { 'Content-Type': 'application/json' }), ...extraHeaders },
      ...(body === undefined ? {} : { body: JSON.stringify(body) }),
    });
    const text = await response.text();
    return { status: response.status, data: text ? JSON.parse(text) : null,
      cacheControl: response.headers.get('cache-control'), vary: response.headers.get('vary'),
      authzRevision: response.headers.get('x-authz-revision'), etag: response.headers.get('etag') };
  }, { resource, method, body, extraHeaders, token: session.token });
  rememberNames(result.data);
  return result;
}
function assertProblem(response, status, code) {
  assert.equal(response.status, status);
  assert.equal(response.data.errorCode ?? response.data.code, code);
}
async function get(session, resource) {
  const response = await api(session, resource);
  assert.equal(response.status, 200);
  return response.data;
}
async function ownDetail(entry) {
  const response = await api(entry.session, personalPath(entry.student));
  assert.equal(response.status, 200);
  assert.equal(response.data.ballotId, entry.student.ballotId);
  assert.equal(response.data.roundId, manifest.roundId);
  assert.equal(response.data.roundStatus, 'OPEN');
  assert.match(response.cacheControl ?? '', /no-store/);
  assert.match(response.vary ?? '', /Authorization/);
  return response.data;
}
function attachPage(session, page) {
  page.setDefaultTimeout(18000);
  page.on('pageerror', error => session.errors.push(safe(error.message)));
  page.on('request', request => {
    const url = new URL(request.url());
    if (url.origin !== origin || !url.pathname.startsWith('/api/ctsv/drl/') || !['PUT', 'PATCH', 'POST', 'DELETE'].includes(request.method())) return;
    const headers = request.headers();
    session.writes.push({ method: request.method(), path: url.pathname,
      body: headers['content-type']?.startsWith('application/json') ? request.postDataJSON() : null,
      hasIfMatch: 'if-match' in headers, hasIdempotencyKey: 'idempotency-key' in headers });
  });
}
async function login(persona) {
  const context = await browser.newContext({ ignoreHTTPSErrors: false, viewport: { width: 1920, height: 1080 } });
  const page = await context.newPage();
  const session = { page, context, persona, token: null, writes: [], errors: [] };
  sessions.push(session);
  attachPage(session, page);
  await page.goto(origin);
  await page.getByLabel('Tên đăng nhập', { exact: true }).fill(persona.username);
  await page.getByLabel('Mật khẩu', { exact: true }).fill(passwords[persona.key]);
  const issuePromise = page.waitForResponse(response => new URL(response.url()).pathname === '/api/xac-thuc/dang-nhap');
  await button(page, 'Đăng nhập').click();
  const response = await issuePromise;
  assert.equal(response.status(), 200, 'The saved DEV persona must authenticate.');
  const issue = await response.json();
  assert.ok(typeof issue.accessToken === 'string');
  session.token = issue.accessToken;
  redactions.push(issue.accessToken);
  await button(page, 'Đăng xuất').waitFor();
  const bootstrap = await get(session, '/api/ctsv/nen-tang/toi/quyen-han');
  assert.ok(bootstrap.degradedModules === undefined || Array.isArray(bootstrap.degradedModules));
  assert.ok(!bootstrap.degradedModules?.includes('DRL'));
  return session;
}
async function preservedRound(roundId) {
  const round = await get(manager, `${roundApi}/${roundId}`);
  const assignments = await get(manager, `${roundApi}/${roundId}/phan-cong`);
  const roster = await get(manager, `${roundApi}/${roundId}/danh-sach-xet/tong-hop`);
  const result = { roundId, roundCode: round.roundCode, status: round.status,
    semesterId: round.semesterId, formVersionId: round.formVersionId,
    schedule: round.schedule, scope: round.scope,
    classes: assignments.classScopes.map(item => ({ classRoundId: item.classRoundId,
      evaluationClassId: item.evaluationClassId, facultyRoundId: item.facultyRoundId, ballotCount: item.ballotCount,
      advisorConfirmed: item.advisorConfirmed, advisorConfirmedAt: item.advisorConfirmedAt,
      leaderId: item.leader.assigned?.id ?? null, advisorId: item.advisor.assigned?.id ?? null })),
    faculties: assignments.facultyScopes.map(item => ({ facultyRoundId: item.facultyRoundId,
      facultyId: item.facultyId, representativeId: item.representative.assigned?.id ?? null })),
    roster: roster.groups.map(item => ({ evaluationClassId: item.evaluationClassId, facultyId: item.facultyId,
      studentIds: item.studentIds, ballotIds: item.ballotIds })),
  };
  if (roundId === '3') {
    const ballots = await get(manager, `${roundApi}/${roundId}/danh-sach-xet?page=0&size=100`);
    assert.equal(ballots.page.totalElements, 1);
    result.ballots = ballots.items.map(item => ({ ballotId: item.ballotId, studentId: item.studentId,
      classRoundId: item.classRoundId, confirmed: item.confirmed }));
  }
  assert.equal(result.status, 'OPEN');
  if (roundId === '10002') {
    assert.equal(round.roundCode, 'DRL-2510-01');
    assert.equal(round.scope.studentCount, 14287);
    assert.equal(round.scope.classCount, 396);
    assert.equal(round.scope.facultyCount, 9);
  }
  return result;
}
async function screenshot(page, filename, failure = false) {
  const masks = [page.locator('[aria-label="Tài khoản và đăng xuất"]'),
    page.locator('p[class*="context"]'), page.getByLabel('Tên đăng nhập', { exact: true }),
    page.getByLabel('Mật khẩu', { exact: true }),
    page.getByRole('region', { name: 'Danh sách sinh viên, có thể cuộn ngang', exact: true }).locator('tbody tr td:nth-child(-n+2)'),
    page.getByRole('dialog').locator('li strong')];
  if (failure) masks.push(page.locator('main'));
  await page.screenshot({ path: path.join(output, filename), fullPage: false, mask: masks });
}
async function openPersonal(entry) {
  await entry.session.page.goto(ownUrl(entry.student));
  await entry.session.page.getByRole('table', { name: 'Bảng tự đánh giá', exact: true }).waitFor();
}
async function openClass(entry, detail = false, session = entry.session) {
  await session.page.goto(classUrl(entry.student, detail));
  await session.page.getByRole('heading', { name: detail ? 'Phiếu chấm điểm lớp' : 'Tổng quan lớp–đợt', exact: true }).waitFor();
  if (detail) await session.page.getByRole('table', { name: 'Bảng chấm điểm lớp', exact: true }).waitFor();
  else await session.page.getByRole('region', { name: 'Danh sách sinh viên, có thể cuộn ngang', exact: true }).waitFor();
}
async function assertBeforeClass(entry, session = entry.session) {
  const context = await get(session, classPath(entry.student));
  assert.equal(context.scoreVisible, false);
  assert.equal(context.studentCount, 2);
  for (const field of ['classScoredCount', 'expiredUnconfirmedCount', 'completedCount', 'blockerCount']) assert.equal(context[field], null);
  assert.equal(context.lockOverviewAvailable, false);
  assert.deepEqual(context.allowedActions, []);
  const roster = await get(session, classPath(entry.student, '/phieu?status=ALL&page=0&size=20'));
  assert.equal(roster.page.totalElements, 2);
  for (const ballot of roster.items) {
    for (const field of ['selfTotal', 'classTotal', 'classScored', 'classScoredAt', 'lockedClassTotal', 'lockedClassScoreSource']) assert.equal(ballot[field], null);
    assert.deepEqual(ballot.blockingReasons, []);
    assert.deepEqual(ballot.allowedActions, []);
  }
  assertProblem(await api(session, classBallotPath(entry.student)), 403, 'ACTION_FORBIDDEN_IN_STATE');
  assertProblem(await api(session, classPath(entry.student, '/phieu?status=CLASS_SAVED')), 403, 'ACTION_FORBIDDEN_IN_STATE');
}
async function changeSchedule(schedule, stage) {
  const current = await get(manager, `${roundApi}/${manifest.roundId}`);
  assert.equal(current.roundCode, manifest.roundCode);
  assert.equal(current.status, 'OPEN');
  assert.ok(typeof current.scheduleTag === 'string');
  await phase(`PLANNED_SCHEDULE_${stage}`);
  const response = await api(manager, `${roundApi}/${manifest.roundId}/lich`, 'PATCH', {
    schedule, reason: `Smoke DEV REAL DRL-109: ${stage}, chỉ đợt M2 riêng đã được duyệt.`,
  }, { 'If-Match': current.scheduleTag });
  assert.equal(response.status, 200);
  for (const key of ['selfStartAt', 'commonSelfDeadline', 'classStartAt', 'classDeadline']) {
    assert.equal(Date.parse(response.data.schedule[key]), Date.parse(schedule[key]));
  }
  await phase(`SCHEDULE_${stage}`);
}
async function confirmPersonal(entry) {
  const page = entry.session.page;
  await button(page, 'Xác nhận').click();
  const dialog = page.getByRole('dialog', { name: 'Xác nhận tự đánh giá?', exact: true });
  await dialog.waitFor();
  const responsePromise = page.waitForResponse(response => new URL(response.url()).pathname === personalPath(entry.student) + '/xac-nhan' && response.request().method() === 'POST');
  await phase(`PLANNED_SELF_CONFIRM_${entry.student.studentId}`);
  await button(dialog, 'Xác nhận').click();
  assert.equal((await responsePromise).status(), 204);
  await page.getByText('Đã xác nhận tự đánh giá.', { exact: true }).waitFor();
  const result = await ownDetail(entry);
  assert.equal(result.selfConfirmed, true);
  assert.equal(result.selfTotal, '2.4');
  await phase(`SELF_CONFIRMED_${entry.student.studentId}`);
}
async function createListTab(entry) {
  const page = await entry.session.context.newPage();
  attachPage(entry.session, page);
  await page.goto(`${origin}/ca-nhan/drl?roundLifecycle=ACTIVE`);
  await page.getByRole('heading', { name: 'Danh sách phiếu cá nhân', exact: true }).waitFor();
  const total = personalListClassTotal(page, entry.student);
  await total.waitFor();
  assert.equal((await total.innerText()).trim(), '—');
  entry.listPage = page;
  entry.listTimeOrigin = await page.evaluate(() => performance.timeOrigin);
}
function personalListClassTotal(page, student) {
  const link = page.locator(`a[href*="ballotId=${student.ballotId}"]`);
  const rowTotal = page.getByRole('row').filter({ has: link }).locator('td').nth(4);
  const summaryTotal = page.getByRole('region', { name: 'Đợt đánh giá hiện hành', exact: true })
    .filter({ has: link }).locator('dl > div').filter({ has: page.getByText('Điểm lớp', { exact: true }) }).locator('dd');
  return rowTotal.or(summaryTotal);
}
async function assertListRefresh(entry, total, source) {
  const page = entry.listPage;
  const responsePromise = page.waitForResponse(response => new URL(response.url()).pathname === personalApi && response.request().method() === 'GET');
  await page.bringToFront();
  await page.evaluate(() => window.dispatchEvent(new Event('focus')));
  assert.equal((await responsePromise).status(), 200);
  const cell = personalListClassTotal(page, entry.student);
  await cell.getByText(total.replace('.', ','), { exact: true }).waitFor();
  await cell.getByText('Chưa chính thức', { exact: true }).waitFor();
  if (source) await cell.getByText(source, { exact: true }).waitFor();
  assert.equal(await page.evaluate(() => performance.timeOrigin), entry.listTimeOrigin, 'The existing personal list must refresh without document navigation or F5.');
  report.observations.push({ persona: entry.student.key, classTotal: total, personalListRefresh: 'existing tab focus; unchanged performance.timeOrigin', ...(source ? { snapshotSourceLabel: source } : {}) });
}
async function saveClass(entry, raw) {
  await openClass(entry, true);
  const page = entry.session.page;
  const fields = page.getByRole('textbox', { name: /^Điểm lớp tiêu chí / });
  for (let index = 0; index < await fields.count(); index++) await fields.nth(index).fill('');
  if (raw !== null) await page.locator(`#class-score-${entry.criterionId}`).fill(raw);
  const before = entry.session.writes.length;
  const responsePromise = page.waitForResponse(response => new URL(response.url()).pathname === classBallotPath(entry.student) + '/diem' && response.request().method() === 'PUT');
  await phase(`PLANNED_CLASS_SAVE_${entry.student.studentId}`);
  await button(page, 'Lưu điểm lớp').click();
  assert.equal((await responsePromise).status(), 204);
  await page.getByText('Đã lưu điểm lớp.', { exact: true }).waitFor();
  await page.getByText(/^Điểm lớp đã lưu lúc /).waitFor();
  const writes = entry.session.writes.slice(before).filter(item => item.method === 'PUT' && item.path === classBallotPath(entry.student) + '/diem');
  assert.equal(writes.length, 1);
  assert.equal(writes[0].hasIfMatch, false);
  assert.equal(writes[0].hasIdempotencyKey, false);
  assert.equal(writes[0].body.scores.find(item => item.criterionId === entry.criterionId).classScore, raw);
  const result = await get(entry.session, classBallotPath(entry.student));
  const total = raw === null ? '0.0' : '2.4';
  assert.equal(result.classScored, true);
  assert.equal(result.classTotal, total);
  assert.equal(result.lockedClassTotal, null);
  assert.ok(result.classScoredAt);
  assert.equal(result.selfTotal, '2.4');
  assert.ok(result.scores.every(item => item.classScore === (item.criterionId === entry.criterionId ? total : '0.0')));
  entry.savedBody = writes[0].body;
  await assertListRefresh(entry, total);
  await phase(`CLASS_SAVED_${entry.student.studentId}`);
}
async function lockClass(entry) {
  await openClass(entry);
  const page = entry.session.page;
  const before = await get(entry.session, classPath(entry.student));
  assert.equal(before.classScoredCount, 1);
  assert.equal(before.expiredUnconfirmedCount, 1);
  assert.equal(before.blockerCount, 0);
  assert.ok(before.allowedActions.includes('lockClassScore'));
  await button(page, 'Chốt điểm lớp').click();
  const dialog = page.getByRole('dialog', { name: 'Chốt điểm lớp?', exact: true });
  await dialog.getByText('Đã đủ điều kiện chốt điểm lớp.', { exact: true }).waitFor();
  const responsePromise = page.waitForResponse(response => new URL(response.url()).pathname === classPath(entry.student, '/chot-diem') && response.request().method() === 'POST');
  await phase(`PLANNED_CLASS_LOCK_${entry.student.studentId}`);
  await button(dialog, 'Chốt điểm lớp').click();
  assert.equal((await responsePromise).status(), 204);
  await page.getByText('Đã chốt điểm lớp.', { exact: true }).waitFor();
  await page.getByText('Đã chốt điểm lớp', { exact: true }).waitFor();
  const result = await get(entry.session, classPath(entry.student));
  assert.ok(result.classLockedAt);
  assert.equal(result.completedCount, 2);
  assert.equal(result.classScoredCount, 1);
  assert.equal(result.blockerCount, 0);
  assert.deepEqual(result.allowedActions, []);
  const roster = await get(entry.session, classPath(entry.student, '/phieu'));
  const scored = roster.items.find(item => item.ballotId === entry.student.ballotId);
  const expired = roster.items.find(item => item.ballotId !== entry.student.ballotId);
  assert.equal(scored.lockedClassScoreSource, 'LT_CHAM');
  assert.equal(scored.lockedClassTotal, entry.student.studentId === '72' ? '0.0' : '2.4');
  assert.equal(scored.classScored, true);
  assert.equal(expired.selfConfirmed, false);
  assert.equal(expired.selfConfirmedAt, null);
  assert.equal(expired.classScored, false);
  assert.equal(expired.classScoredAt, null);
  assert.equal(expired.lockedClassTotal, '0.0');
  assert.equal(expired.lockedClassScoreSource, 'KHONG_TU_DANH_GIA');
  report.observations.push({ classRoundId: entry.student.classRoundId, classLockedAt: result.classLockedAt,
    snapshots: roster.items.map(item => ({ ballotId: item.ballotId, selfConfirmed: item.selfConfirmed,
      classScored: item.classScored, lockedClassTotal: item.lockedClassTotal, lockedClassScoreSource: item.lockedClassScoreSource })) });
  await assertListRefresh(entry, scored.lockedClassTotal, 'LT chấm');
  await phase(`CLASS_LOCKED_${entry.student.studentId}`);
}

try {
  if (manifest.resumePreflight) await preparePreflightResume();
  else {
    let markerExists = true;
    try { await access(markerPath); }
    catch (error) { if (error.code === 'ENOENT') markerExists = false; else throw error; }
    assert.equal(markerExists, false, 'A smoke marker already exists; preserve its result and diagnose before an approved targeted continuation.');
  }
  reportWritable = true;
  browser = await chromium.launch({ channel: 'chrome', headless: true });
  report.browser = browser.version();
  await check('DEV109-01-live-personas-and-assignment-scope', async () => {
    manager = await login(manifest.manager);
    advisor = await login(manifest.advisor);
    denied = await login(manifest.denied);
    for (const student of manifest.students) {
      const session = await login(student);
      const entry = { student, session };
      students.push(entry);
      const list = await get(session, classApi + '?roundLifecycle=ACTIVE&page=0&size=100');
      const selected = list.items.filter(item => item.roundId === manifest.roundId);
      assert.equal(selected.length, 1);
      assert.equal(selected[0].classRoundId, student.classRoundId);
      const own = await ownDetail(entry);
      assert.equal(own.selfConfirmed, false);
      assert.equal(own.draftState, Date.parse(own.serverTime) < Date.parse(own.selfStartAt) ? 'HIDDEN' : 'NOT_SAVED');
      assert.equal(own.draftTotal, null);
      assert.equal(own.classTotal, null);
      assert.equal(own.classLockedAt, null);
      assert.ok(own.scores.every(item => item.selfScore === null));
      entry.criterionId = own.form.groups.flatMap(group => group.criteria).find(item => item.kind === 'SCORING' && Number(item.maxScore) >= 2.4)?.criterionId;
      assert.ok(entry.criterionId, 'The pinned form needs a criterion allowing 2.4 points.');
    }
    const classes = await get(advisor, classApi + '?roundLifecycle=ACTIVE&page=0&size=100');
    assert.deepEqual(classes.items.filter(item => item.roundId === manifest.roundId).map(item => item.classRoundId).sort(), manifest.classes.map(item => item.classRoundId).sort());
    schoolBefore = await preservedRound('10002');
    smallRoundBefore = await preservedRound('3');
  });
  await check('DEV109-02-pristine-five-student-round-and-replay-guard', async () => {
    const round = await get(manager, `${roundApi}/${manifest.roundId}`);
    assert.equal(round.status, 'OPEN');
    assert.equal(round.semesterId, '18');
    assert.equal(round.formVersionId, '1');
    assert.equal(round.scope.studentCount, 5);
    assert.equal(round.scope.classCount, 3);
    assert.equal(round.scope.facultyCount, 2);
    if (manifest.resumePreflight) for (const key of ['selfStartAt', 'commonSelfDeadline', 'classStartAt', 'classDeadline']) {
      assert.equal(Date.parse(round.schedule[key]), Date.parse(manifest.creationSchedule[key]));
    }
    for (const item of manifest.classes) {
      const context = await get(advisor, `${classApi}/${item.classRoundId}`);
      assert.equal(context.scoreVisible, false);
      assert.equal(context.classLockedAt, null);
      assert.equal(context.selfConfirmedCount, 0);
    }
    if (manifest.resumePreflight) {
      const actual = JSON.parse(await readFile(markerPath, 'utf8'));
      assert.equal(hash(actual), resumeMarkerHash, 'The old preflight marker must remain unchanged during read-only checks.');
    } else {
      marker = { version: 1, roundId: manifest.roundId, startedAt: new Date().toISOString(), phase: 'PREFLIGHT_OK' };
      try { await writeFile(markerPath, JSON.stringify(marker, null, 2), { flag: 'wx' }); }
      catch { throw new Error('This smoke already started. Inspect saved server state and the private phase marker before any targeted continuation; do not replay writes.'); }
    }
  });
  await check('DEV109-03-class-navigation-and-pre-class-roster-only', async () => {
    for (const entry of students) {
      await entry.session.page.goto(`${origin}/lop/drl?roundLifecycle=ACTIVE`);
      await entry.session.page.getByRole('heading', { name: 'Danh sách lớp được giao', exact: true }).waitFor();
      const link = entry.session.page.locator(`a[href*="classRoundId=${entry.student.classRoundId}"]`).filter({ hasText: 'Mở lớp' });
      assert.equal(await link.count(), 1);
      await link.click();
      await entry.session.page.getByRole('heading', { name: 'Tổng quan lớp–đợt', exact: true }).waitFor();
      await entry.session.page.getByRole('columnheader', { name: 'SV xác nhận', exact: true }).waitFor();
      assert.equal(await entry.session.page.getByRole('columnheader', { name: 'Điểm lớp', exact: true }).count(), 0);
      assert.equal(await entry.session.page.getByRole('link', { name: 'Mở phiếu', exact: true }).count(), 0);
      assert.equal(await entry.session.page.getByRole('option', { name: 'LT đã chấm', exact: true }).count(), 0);
      assert.equal(await button(entry.session.page, 'Chốt điểm lớp').count(), 0);
      await assertBeforeClass(entry);
      await assertBeforeClass(entry, advisor);
    }
    await openClass(students[0], false, advisor);
    assert.equal(await advisor.page.getByRole('columnheader', { name: 'Điểm lớp', exact: true }).count(), 0);
    await screenshot(students[0].session.page, 'class-before-start-1920.png');
  });
  await check('DEV109-04-cross-class-and-missing-permission-denials', async () => {
    for (const entry of students) {
      const other = students.find(item => item !== entry);
      assertProblem(await api(entry.session, classPath(other.student)), 404, 'RESOURCE_NOT_FOUND');
      assertProblem(await api(entry.session, classPath(entry.student, `/phieu/${other.student.ballotId}`)), 404, 'RESOURCE_NOT_FOUND');
      assertProblem(await api(entry.session, classPath(entry.student, `/phieu/${other.student.ballotId}/diem`), 'PUT', {}), 404, 'RESOURCE_NOT_FOUND');
    }
    assert.equal((await api(denied, classApi)).status, 403);
    await denied.page.goto(classUrl(students[0].student, true));
    await denied.page.getByRole('heading', { name: 'Không có quyền truy cập', exact: true }).waitFor();
    assert.equal(await denied.page.getByRole('table', { name: 'Bảng chấm điểm lớp', exact: true }).count(), 0);
  });
  await check('DEV109-05-open-only-approved-self-window', async () => {
    const now = Date.parse((await get(advisor, classPath(students[0].student))).serverTime);
    const at = delta => new Date(now + delta).toISOString();
    await changeSchedule({ selfStartAt: at(-86400000), commonSelfDeadline: at(7200000), classStartAt: at(10800000), classDeadline: at(21600000) }, 'SELF');
  });
  await check('DEV109-06-own-draft-private-in-class-area', async () => {
    const entry = students.find(item => item.student.studentId === '72');
    await openPersonal(entry);
    await entry.session.page.locator(`#score-${entry.criterionId}`).fill('2.35');
    const responsePromise = entry.session.page.waitForResponse(response => new URL(response.url()).pathname === personalPath(entry.student) + '/nhap' && response.request().method() === 'PUT');
    await phase('PLANNED_SELF_DRAFT_72');
    await button(entry.session.page, 'Lưu nháp').click();
    assert.equal((await responsePromise).status(), 204);
    await entry.session.page.getByText('Đã lưu nháp.', { exact: true }).waitFor();
    const own = await ownDetail(entry);
    assert.equal(own.selfConfirmed, false);
    assert.equal(own.draftState, 'SAVED');
    assert.equal(own.draftTotal, '2.4');
    await assertBeforeClass(entry);
    await assertBeforeClass(entry, advisor);
    await phase('SELF_DRAFT_PRIVATE_72');
  });
  await check('DEV109-07-two-students-confirm-and-pre-class-stays-private', async () => {
    for (const entry of students) {
      await openPersonal(entry);
      if (entry.student.studentId !== '72') await entry.session.page.locator(`#score-${entry.criterionId}`).fill('2.35');
      await confirmPersonal(entry);
      await assertBeforeClass(entry);
      await assertBeforeClass(entry, advisor);
      await createListTab(entry);
    }
  });
  await check('DEV109-08-open-only-approved-class-window', async () => {
    const current = await get(manager, `${roundApi}/${manifest.roundId}`);
    const now = Date.parse((await get(advisor, classPath(students[0].student))).serverTime);
    await changeSchedule({ ...current.schedule, commonSelfDeadline: new Date(now - 120000).toISOString(), classStartAt: new Date(now - 60000).toISOString() }, 'CLASS');
    for (const entry of students) {
      const result = await get(entry.session, classPath(entry.student));
      assert.equal(result.scoreVisible, true);
      assert.equal(result.classScoredCount, 0);
      assert.equal(result.expiredUnconfirmedCount, 1);
      assert.equal(result.blockerCount, 1);
      assert.equal(result.lockOverviewAvailable, true);
      assert.deepEqual(result.allowedActions, []);
    }
  });
  await check('DEV109-09-blocker-dialog-and-advisor-read-only', async () => {
    const entry = students[0];
    await openClass(entry);
    await button(entry.session.page, 'Chốt điểm lớp').click();
    const dialog = entry.session.page.getByRole('dialog', { name: 'Chốt điểm lớp?', exact: true });
    await dialog.getByText('Còn 1 phiếu chặn chốt.', { exact: true }).waitFor();
    assert.equal(await button(dialog, 'Chốt điểm lớp').isDisabled(), true);
    await button(dialog, 'Quay lại').click();
    assertProblem(await api(entry.session, classPath(entry.student, '/chot-diem'), 'POST'), 409, 'DRL_CLASS_LOCK_NOT_READY');
    await openClass(entry, true, advisor);
    const read = await get(advisor, classBallotPath(entry.student));
    assert.equal(read.selfTotal, '2.4');
    assert.equal(read.classTotal, null);
    assert.deepEqual(read.allowedActions, []);
    assert.ok(read.scores.every(item => item.classScore === null));
    assert.equal(await button(advisor.page, 'Lưu điểm lớp').count(), 0);
    assert.equal(await advisor.page.getByText('Chưa có điểm lớp được lưu. Các ô đang gợi ý từ điểm SV đã xác nhận.', { exact: true }).count(), 0);
    assert.ok((await advisor.page.getByRole('textbox', { name: /^Điểm lớp tiêu chí / }).evaluateAll(fields => fields.map(field => field.readOnly))).every(Boolean));
    assert.equal((await api(advisor, classBallotPath(entry.student) + '/diem', 'PUT', {})).status, 403);
    assert.equal((await api(advisor, classPath(entry.student, '/chot-diem'), 'POST')).status, 403);
    await openClass(entry, false, advisor);
    assert.equal(await button(advisor.page, 'Chốt điểm lớp').count(), 0);
  });
  await check('DEV109-10-unsaved-suggestion-and-real-form-three-viewports', async () => {
    const entry = students[0];
    await openClass(entry, true);
    await entry.session.page.getByText('Chưa có điểm lớp được lưu. Các ô đang gợi ý từ điểm SV đã xác nhận.', { exact: true }).waitFor();
    const detail = await get(entry.session, classBallotPath(entry.student));
    assert.equal(detail.classTotal, null);
    assert.equal(detail.classScored, false);
    assert.ok(detail.scores.every(item => item.classScore === null));
    assert.ok(detail.allowedActions.includes('update'));
    assert.equal(await entry.session.page.getByRole('textbox', { name: /^Điểm lớp tiêu chí / }).count(), 16);
    for (const viewport of [{ width: 1920, height: 1080 }, { width: 960, height: 540 }, { width: 390, height: 844 }]) {
      await entry.session.page.setViewportSize(viewport);
      const overflow = await entry.session.page.evaluate(() => document.documentElement.scrollWidth - window.innerWidth);
      assert.ok(overflow <= 0, 'Only the criterion-table region may scroll horizontally.');
      await screenshot(entry.session.page, `class-detail-${viewport.width}.png`);
    }
    await entry.session.page.setViewportSize({ width: 1920, height: 1080 });
  });
  await check('DEV109-11-invalid-unblurred-value-keeps-form-and-does-not-write', async () => {
    const entry = students[0];
    const page = entry.session.page;
    await page.locator(`#class-score-${entry.criterionId}`).fill('999');
    const before = entry.session.writes.length;
    await button(page, 'Lưu điểm lớp').click();
    await page.getByText('Có điểm lớp chưa hợp lệ. Hãy kiểm tra các vị trí được đánh dấu.', { exact: true }).waitFor();
    assert.equal(await page.locator(`#class-score-${entry.criterionId}`).inputValue(), '999');
    assert.equal(entry.session.writes.length, before);
    const detail = await get(entry.session, classBallotPath(entry.student));
    assert.equal(detail.classScored, false);
    assert.equal(detail.classTotal, null);
    await page.getByRole('link', { name: 'Về tổng quan lớp', exact: true }).click();
    const leave = page.getByRole('dialog', { name: 'Rời phiếu?', exact: true });
    await leave.waitFor();
    await button(leave, 'Bỏ thay đổi và rời').click();
    await page.getByRole('heading', { name: 'Tổng quan lớp–đợt', exact: true }).waitFor();
  });
  await check('DEV109-12-save-real-zero-and-refresh-existing-personal-list', async () => {
    await saveClass(students.find(item => item.student.studentId === '72'), null);
  });
  await check('DEV109-13-save-raw-decimal-and-refresh-existing-personal-list', async () => {
    await saveClass(students.find(item => item.student.studentId === '2'), '2.35');
  });
  await check('DEV109-14-close-two-classes-and-preserve-both-zero-sources', async () => {
    for (const entry of students) await lockClass(entry);
    await screenshot(students[0].session.page, 'class-locked-1920.png');
  });
  await check('DEV109-15-close-replay-and-score-writes-rejected', async () => {
    for (const entry of students) {
      assertProblem(await api(entry.session, classPath(entry.student, '/chot-diem'), 'POST'), 409, 'DRL_CLASS_RESULT_LOCKED');
      assertProblem(await api(entry.session, classBallotPath(entry.student) + '/diem', 'PUT', entry.savedBody), 409, 'DRL_CLASS_RESULT_LOCKED');
      await openClass(entry, true);
      await entry.session.page.getByText('Lớp đã chốt điểm và chỉ được xem.', { exact: true }).waitFor();
      assert.equal(await button(entry.session.page, 'Lưu điểm lớp').count(), 0);
      const own = await ownDetail(entry);
      assert.equal(own.lockedClassScoreSource, 'LT_CHAM');
      assert.ok(own.classLockedAt);
    }
  });
  await check('DEV109-16-third-class-open-and-preserved-round-baselines', async () => {
    const third = manifest.classes.find(item => item.evaluationClassId === '82');
    const context = await get(advisor, `${classApi}/${third.classRoundId}`);
    assert.equal(context.classLockedAt, null);
    assert.equal(context.roundStatus, 'OPEN');
    assert.equal(context.studentCount, 1);
    assert.equal(context.selfConfirmedCount, 0);
    assert.equal(context.classScoredCount, 0);
    assert.equal((await get(manager, `${roundApi}/${manifest.roundId}`)).status, 'OPEN');
    const schoolAfter = await preservedRound('10002');
    const smallRoundAfter = await preservedRound('3');
    assert.deepEqual(schoolAfter, schoolBefore);
    assert.deepEqual(smallRoundAfter, smallRoundBefore);
    report.observations.push({ schoolRound: { roundId: '10002', status: 'OPEN', studentCount: 14287,
      classCount: 396, facultyCount: 9, unchanged: true, baselineHash: hash(schoolBefore), finalHash: hash(schoolAfter) },
    oldRepresentativeRound: { roundId: '3', status: 'OPEN', unchanged: true, baselineHash: hash(smallRoundBefore), finalHash: hash(smallRoundAfter) },
    untouchedClassRoundId: third.classRoundId });
    for (const session of sessions) assert.deepEqual(session.errors, []);
    await phase('FINISHED_PASS');
  });
  report.status = 'PASS';
} catch (error) {
  report.status = 'FAIL';
  report.error = safe(error.message);
  process.exitCode = 1;
  console.error('DEV DRL-109 smoke failed. Read the sanitized report and private phase marker; inspect server state before any further write.');
  for (let index = 0; index < sessions.length; index++) {
    await screenshot(sessions[index].page, `failure-persona-${index + 1}.png`, true).catch(() => {
      report.observations.push({ screenshotFailedForPersona: index + 1 });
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
